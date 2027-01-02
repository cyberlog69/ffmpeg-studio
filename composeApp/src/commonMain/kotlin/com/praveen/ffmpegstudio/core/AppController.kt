package com.praveen.ffmpegstudio.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.max

expect fun clockLabel(): String

enum class AppTab(val label: String, val title: String) {
    CONVERT("Convert", "Convert files"),
    COMBINE("Combine", "Combine files"),
    SPLIT("Split", "Split a file"),
    ACTIVITY("Jobs", "Job history"),
    SETTINGS("Settings", "Settings"),
}

@Serializable
enum class JobKind(val label: String) {
    FFMPEG("Convert"),
    COMBINE("Combine"),
    SPLIT("Split"),
}

@Serializable
enum class JobStatus(val label: String) {
    RUNNING("Running"),
    SUCCEEDED("Done"),
    FAILED("Failed"),
    CANCELLED("Cancelled"),
}

@Serializable
data class JobRecord(
    val id: String,
    val kind: JobKind,
    val title: String,
    val command: String,
    val status: JobStatus = JobStatus.RUNNING,
    val progress: Float? = null,
    val progressText: String = "Starting...",
    val log: List<String> = emptyList(),
    val outputPaths: List<String> = emptyList(),
    val error: String? = null,
    val startedLabel: String = "",
    val finishedLabel: String? = null,
    val cancelRequested: Boolean = false,
)

data class StudioState(
    val tab: AppTab = AppTab.CONVERT,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val keepScreenOn: Boolean = false,
    val ffmpegSpec: FfmpegSpec = FfmpegSpec(),
    val combineSpec: CombineSpec = CombineSpec(),
    val splitSpec: SplitSpec = SplitSpec(),
    val tools: ToolStatus = ToolStatus(loading = true),
    val inputFile: PickedFile? = null,
    val watermarkFile: PickedFile? = null,
    val inputDurationSeconds: Double? = null,
    val inputProbing: Boolean = false,
    val splitDurationSeconds: Double? = null,
    val splitProbing: Boolean = false,
    val outputDir: String = "",
    val outputDirLabel: String = "",
    val jobs: List<JobRecord> = emptyList(),
    val expandedJobId: String? = null,
    val toolMessage: String? = null,
    val toolBusy: Boolean = false,
) {
    val runningJobs: Int get() = jobs.count { it.status == JobStatus.RUNNING }
}

class AppController(
    val engine: Engine,
    private val store: KeyValueStore,
    private val scope: CoroutineScope,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _state = kotlinx.coroutines.flow.MutableStateFlow(StudioState())
    val state: kotlinx.coroutines.flow.StateFlow<StudioState> = _state

    private var jobCounter = 0

    init {
        val savedTheme = runCatching { ThemeMode.valueOf(store.getString(KEY_THEME, ThemeMode.SYSTEM.name)) }
            .getOrDefault(ThemeMode.SYSTEM)
        val savedDynamic = store.getBoolean(KEY_DYNAMIC, engine.supportsDynamicColor) && engine.supportsDynamicColor
        val savedKeepScreenOn = store.getBoolean(KEY_KEEP_SCREEN_ON, false)
        val savedFfmpeg = store.getString(KEY_FFMPEG).takeIf { it.isNotBlank() }
            ?.let { text -> runCatching { json.decodeFromString<FfmpegSpec>(text) }.getOrNull() }
            ?: FfmpegSpec()
        val savedCombine = store.getString(KEY_COMBINE).takeIf { it.isNotBlank() }
            ?.let { text -> runCatching { json.decodeFromString<CombineSpec>(text) }.getOrNull() }
            ?: CombineSpec()
        val savedSplit = store.getString(KEY_SPLIT).takeIf { it.isNotBlank() }
            ?.let { text -> runCatching { json.decodeFromString<SplitSpec>(text) }.getOrNull() }
            ?: SplitSpec()
        val savedJobs = store.getString(KEY_JOBS).takeIf { it.isNotBlank() }
            ?.let { text -> runCatching { json.decodeFromString<List<JobRecord>>(text) }.getOrNull() }
            .orEmpty()
            .map { job ->
                if (job.status == JobStatus.RUNNING) {
                    job.copy(
                        status = JobStatus.FAILED,
                        progressText = "Interrupted",
                        error = job.error ?: "The app closed before this job finished.",
                        cancelRequested = false,
                        log = (job.log + "Interrupted when the app closed.").takeLast(MAX_LOG_LINES),
                    )
                } else {
                    job
                }
            }
        jobCounter = savedJobs.mapNotNull { it.id.removePrefix("job-").toIntOrNull() }.maxOrNull() ?: 0
        val defaultDir = engine.defaultOutputDir()
        val dir = store.getString(KEY_OUTPUT_DIR).ifBlank { defaultDir }
        val dirLabel = store.getString(KEY_OUTPUT_LABEL).ifBlank { engine.displayNameFor(dir) }
        val ffmpeg = savedFfmpeg.copy(outputDir = dir)
        val combine = savedCombine.copy(outputDir = dir)
        val split = savedSplit.copy(outputDir = dir)

        _state.value = StudioState(
            themeMode = savedTheme,
            dynamicColor = savedDynamic,
            keepScreenOn = savedKeepScreenOn,
            ffmpegSpec = ffmpeg,
            combineSpec = combine,
            splitSpec = split,
            outputDir = dir,
            outputDirLabel = dirLabel,
            inputFile = ffmpeg.input.takeIf { it.isNotBlank() }?.let { PickedFile(engine.displayNameFor(it), it) },
            watermarkFile = ffmpeg.watermarkPath.takeIf { it.isNotBlank() }?.let { PickedFile(engine.displayNameFor(it), it) },
            jobs = savedJobs,
            expandedJobId = null,
        )
        refreshTools()
    }

    // ---------------------------------------------------------------- navigation and theme

    fun selectTab(tab: AppTab) {
        _state.value = _state.value.copy(tab = tab)
    }

    fun setTheme(mode: ThemeMode) {
        store.putString(KEY_THEME, mode.name)
        _state.value = _state.value.copy(themeMode = mode)
    }

    fun cycleTheme() {
        val next = when (_state.value.themeMode) {
            ThemeMode.SYSTEM -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.SYSTEM
        }
        setTheme(next)
    }

    fun setDynamicColor(enabled: Boolean) {
        if (!engine.supportsDynamicColor) return
        store.putBoolean(KEY_DYNAMIC, enabled)
        _state.value = _state.value.copy(dynamicColor = enabled)
    }

    fun setKeepScreenOn(enabled: Boolean) {
        store.putBoolean(KEY_KEEP_SCREEN_ON, enabled)
        _state.value = _state.value.copy(keepScreenOn = enabled)
    }

    // ---------------------------------------------------------------- convert options

    fun updateFfmpeg(transform: (FfmpegSpec) -> FfmpegSpec) {
        val updated = transform(_state.value.ffmpegSpec)
        _state.value = _state.value.copy(ffmpegSpec = updated)
        store.putString(KEY_FFMPEG, json.encodeToString(updated))
    }

    fun availableVideoCodecs(): List<VideoCodecInfo> =
        if (engine.platformName == "Android") VideoCodecCatalog.all.filter { it.platform != CodecPlatform.DESKTOP }
        else VideoCodecCatalog.all.filter { it.platform != CodecPlatform.ANDROID }

    fun setContainer(containerId: String) {
        val currentState = _state.value
        val spec = currentState.ffmpegSpec
        val target = ContainerCatalog.byId(containerId)
        val previous = ContainerCatalog.byId(spec.container)
        val wasRestricted = previous.audioOnly || previous.gif
        var next = spec.copy(container = target.id)

        if (target.audioOnly) {
            if (!previous.audioOnly) {
                next = next.copy(
                    videoMode = VideoMode.DISABLE,
                    audioMode = if (spec.audioMode == AudioMode.DISABLE) AudioMode.ENCODE else spec.audioMode,
                )
            }
            val allowed = ContainerCatalog.audioCodecsFor(target.id)
            if (next.audioCodec !in allowed) {
                next = next.copy(audioCodec = ContainerCatalog.suggestedAudioCodec(target.id))
            }
            if (next.audioMode == AudioMode.COPY && next.audioCodec != "copy") {
                // Keep an explicit Copy choice only when it can carry the source stream unchanged.
                next = next.copy(audioMode = AudioMode.ENCODE)
            }
        } else if (target.gif) {
            next = next.copy(
                videoMode = VideoMode.ENCODE,
                videoCodec = "gif",
                audioMode = AudioMode.DISABLE,
                subtitleMode = SubtitleMode.DISABLE,
                fastStart = false,
                fpsMode = if (spec.fpsMode == FpsMode.KEEP) FpsMode.SET else spec.fpsMode,
                fps = if (spec.fpsMode == FpsMode.KEEP) "15" else spec.fps,
            )
        } else {
            if (wasRestricted) {
                val defaultCodec = availableVideoCodecs().firstOrNull { it.id == VideoCodecCatalog.DEFAULT }?.id
                    ?: availableVideoCodecs().first().id
                next = next.copy(
                    videoMode = VideoMode.ENCODE,
                    videoCodec = defaultCodec,
                    audioMode = AudioMode.ENCODE,
                    audioCodec = AudioCodecCatalog.DEFAULT,
                )
            }
            if (next.videoCodec == "gif") {
                next = next.copy(videoCodec = availableVideoCodecs().first().id)
            }
            if (next.videoMode == VideoMode.ENCODE && availableVideoCodecs().none { it.id == next.videoCodec }) {
                val defaultCodec = availableVideoCodecs().firstOrNull { it.id == VideoCodecCatalog.DEFAULT }?.id
                    ?: availableVideoCodecs().first().id
                next = next.copy(videoCodec = defaultCodec)
            }
            if (next.videoMode == VideoMode.ENCODE && !VideoCodecCatalog.fitsContainer(next.videoCodec, target.id)) {
                next = next.copy(videoCodec = if (target.id == "webm") "libvpx-vp9" else VideoCodecCatalog.DEFAULT)
            }
        }
        _state.value = currentState.copy(ffmpegSpec = next)
        store.putString(KEY_FFMPEG, json.encodeToString(next))
    }

    fun applyPreset(preset: Presets.Preset) {
        val next = preset.apply(_state.value.ffmpegSpec)
        _state.value = _state.value.copy(ffmpegSpec = next)
        store.putString(KEY_FFMPEG, json.encodeToString(next))
    }

    fun setInputPath(path: String) {
        val current = _state.value
        val next = current.ffmpegSpec.copy(input = path)
        _state.value = current.copy(
            ffmpegSpec = next,
            inputFile = if (path.isBlank()) null else PickedFile(path, path),
            inputDurationSeconds = if (path == current.ffmpegSpec.input) current.inputDurationSeconds else null,
            inputProbing = false,
        )
        store.putString(KEY_FFMPEG, json.encodeToString(next))
    }

    fun probeCurrentInput() {
        val path = _state.value.ffmpegSpec.input.trim()
        if (path.isEmpty() || _state.value.inputProbing) return
        _state.value = _state.value.copy(inputProbing = true)
        probeInput(path)
    }

    fun setInputFile(file: PickedFile?) {
        if (file == null) return
        val current = _state.value
        val actual = engine.resolveFilePath(file.actualPath)
        val next = current.ffmpegSpec.copy(input = actual)
        _state.value = current.copy(
            ffmpegSpec = next,
            inputFile = PickedFile(file.displayPath, actual),
            inputDurationSeconds = null,
            inputProbing = true,
        )
        store.putString(KEY_FFMPEG, json.encodeToString(next))
        probeInput(actual)
    }

    fun setWatermarkPath(path: String) {
        val current = _state.value
        val next = current.ffmpegSpec.copy(watermarkPath = path)
        _state.value = current.copy(
            ffmpegSpec = next,
            watermarkFile = if (path.isBlank()) null else PickedFile(path, path),
        )
        store.putString(KEY_FFMPEG, json.encodeToString(next))
    }

    fun setWatermarkFile(file: PickedFile?) {
        if (file == null) return
        val current = _state.value
        val actual = engine.resolveFilePath(file.actualPath)
        val next = current.ffmpegSpec.copy(watermarkPath = actual)
        _state.value = current.copy(
            ffmpegSpec = next,
            watermarkFile = PickedFile(file.displayPath, actual),
        )
        store.putString(KEY_FFMPEG, json.encodeToString(next))
    }

    private fun probeInput(actualPath: String) {
        scope.launch {
            val duration = try {
                withContext(Dispatchers.IO) { engine.probeDuration(actualPath) }
            } catch (t: Throwable) {
                null
            }
            val current = _state.value
            if (current.ffmpegSpec.input.trim() == actualPath.trim()) {
                _state.value = current.copy(
                    inputDurationSeconds = duration?.takeIf { it > 0.0 },
                    inputProbing = false,
                )
            }
        }
    }

    fun startFfmpeg() {
        val st = _state.value
        val spec = st.ffmpegSpec
        if (!st.tools.ffmpegReady) return
        if (!Validation.validateFfmpeg(spec, engine.platformName).ok) return

        val input = engine.resolvePath(spec.input)
        val safeName = PathUtil.sanitizeFileName(spec.outputName)
        val extension = FfmpegCommands.outputExtension(spec)
        val target = engine.newFfmpegTarget(st.outputDir, "$safeName.$extension")
        val watermark = if (spec.watermarkEnabled) engine.resolvePath(spec.watermarkPath) else null
        val args = FfmpegCommands.buildArgs(spec, input, target.actualPath, watermark)
        val command = FfmpegCommands.preview(args)
        val jobId = "job-${++jobCounter}"
        val sourceName = PathUtil.fileName(input).ifBlank { "input" }
        val title = "$safeName.$extension from $sourceName"
        val duration = progressTotalSeconds(st, spec)
        val job = JobRecord(
            id = jobId,
            kind = JobKind.FFMPEG,
            title = title,
            command = command,
            progressText = "Starting...",
            log = listOf("$ $command"),
            startedLabel = clockLabel(),
            outputPaths = emptyList(),
        )
        _state.value = st.copy(
            jobs = listOf(job) + st.jobs,
            expandedJobId = jobId,
            tab = AppTab.ACTIVITY,
        )
        persistJobs()

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    engine.executeFfmpeg(
                        jobId = jobId,
                        args = args,
                        durationSeconds = duration,
                        onLine = { line -> appendLog(jobId, line) },
                        onProgress = { progress, text -> updateProgress(jobId, progress, text) },
                    )
                }
                finishJob(jobId, result)
            } catch (t: Throwable) {
                finishJobException(jobId, t)
            }
        }
    }

    private fun progressTotalSeconds(st: StudioState, spec: FfmpegSpec): Double? {
        val length = Validation.parseTimeToSeconds(spec.duration)
        if (length != null && length > 0.0) return length
        val start = Validation.parseTimeToSeconds(spec.startTime) ?: 0.0
        val source = st.inputDurationSeconds ?: return null
        return max(source - start, 0.0).takeIf { it > 0.05 }
    }

    // ---------------------------------------------------------------- combine options

    fun updateCombine(transform: (CombineSpec) -> CombineSpec) {
        val updated = transform(_state.value.combineSpec)
        _state.value = _state.value.copy(combineSpec = updated)
        store.putString(KEY_COMBINE, json.encodeToString(updated))
    }

    fun addCombineFile(file: PickedFile) {
        val actual = engine.resolveFilePath(file.actualPath)
        updateCombine { spec ->
            if (actual.isBlank() || spec.inputs.contains(actual) || spec.inputs.size >= 50) spec
            else spec.copy(inputs = spec.inputs + actual)
        }
    }

    fun removeCombineInput(index: Int) {
        updateCombine { spec ->
            if (index in spec.inputs.indices) spec.copy(inputs = spec.inputs.filterIndexed { i, _ -> i != index }) else spec
        }
    }

    fun moveCombineInput(index: Int, delta: Int) {
        updateCombine { spec ->
            val target = index + delta
            if (index !in spec.inputs.indices || target !in spec.inputs.indices) spec
            else spec.copy(inputs = spec.inputs.toMutableList().apply { set(index, set(target, get(index))) })
        }
    }

    fun clearCombineInputs() {
        updateCombine { it.copy(inputs = emptyList()) }
    }

    fun startCombine() {
        val st = _state.value
        val spec = st.combineSpec
        if (!st.tools.ffmpegReady) return
        if (!Validation.validateCombine(spec).ok) return

        val dir = engine.resolvePath(spec.outputDir).ifBlank { engine.defaultOutputDir() }
        val safeName = CombineCommands.outputName(spec)
        val extension = ContainerCatalog.byId(spec.container).extension
        val target = engine.newFfmpegTarget(dir, "$safeName.$extension")
        val listTarget = engine.newFfmpegTarget(dir, "$safeName.concat.txt")
        val inputs = spec.inputs.map { engine.resolvePath(it) }.filter { it.isNotBlank() }
        val listContent = CombineCommands.concatListContent(inputs)
        val args = CombineCommands.buildArgs(spec, listTarget.actualPath, target.actualPath)
        val command = CombineCommands.preview(args)
        val jobId = "job-${++jobCounter}"
        val title = "$safeName.$extension from ${inputs.size} files"
        val job = JobRecord(
            id = jobId,
            kind = JobKind.COMBINE,
            title = title,
            command = command,
            progressText = "Starting...",
            log = listOf("$ $command"),
            startedLabel = clockLabel(),
        )
        _state.value = st.copy(
            jobs = listOf(job) + st.jobs,
            expandedJobId = jobId,
            tab = AppTab.ACTIVITY,
        )
        persistJobs()

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    engine.writeTextFile(listTarget.actualPath, listContent)
                    val total = inputs.sumOf { engine.probeDuration(it) ?: 0.0 }
                    val duration = total.takeIf { it > 0.05 }
                    try {
                        engine.executeFfmpeg(
                            jobId = jobId,
                            args = args,
                            durationSeconds = duration,
                            onLine = { line -> appendLog(jobId, line) },
                            onProgress = { progress, text -> updateProgress(jobId, progress, text) },
                        )
                    } finally {
                        engine.deleteFile(listTarget.actualPath)
                    }
                }
                finishJob(jobId, result)
            } catch (t: Throwable) {
                finishJobException(jobId, t)
            }
        }
    }

    // ---------------------------------------------------------------- split options

    fun updateSplit(transform: (SplitSpec) -> SplitSpec) {
        val updated = transform(_state.value.splitSpec)
        _state.value = _state.value.copy(splitSpec = updated)
        store.putString(KEY_SPLIT, json.encodeToString(updated))
    }

    fun setSplitPath(path: String) {
        val current = _state.value
        val changed = path.trim() != current.splitSpec.input.trim()
        val next = current.splitSpec.copy(input = path)
        _state.value = current.copy(
            splitSpec = next,
            splitDurationSeconds = if (changed) null else current.splitDurationSeconds,
            splitProbing = false,
        )
        store.putString(KEY_SPLIT, json.encodeToString(next))
    }

    fun setSplitFile(file: PickedFile?) {
        if (file == null) return
        val actual = engine.resolveFilePath(file.actualPath)
        val current = _state.value
        val next = current.splitSpec.copy(input = actual)
        _state.value = current.copy(
            splitSpec = next,
            splitDurationSeconds = null,
            splitProbing = true,
        )
        store.putString(KEY_SPLIT, json.encodeToString(next))
        probeSplitInput(actual)
    }

    fun probeCurrentSplitInput() {
        val path = _state.value.splitSpec.input.trim()
        if (path.isEmpty() || _state.value.splitProbing) return
        _state.value = _state.value.copy(splitProbing = true)
        probeSplitInput(path)
    }

    private fun probeSplitInput(actualPath: String) {
        scope.launch {
            val duration = try {
                withContext(Dispatchers.IO) { engine.probeDuration(actualPath) }
            } catch (t: Throwable) {
                null
            }
            val current = _state.value
            if (current.splitSpec.input.trim() == actualPath.trim()) {
                _state.value = current.copy(
                    splitDurationSeconds = duration?.takeIf { it > 0.0 },
                    splitProbing = false,
                )
            }
        }
    }

    fun startSplit() {
        val st = _state.value
        val spec = st.splitSpec
        if (!st.tools.ffmpegReady) return
        if (!Validation.validateSplit(spec).ok) return

        val dir = engine.resolvePath(spec.outputDir).ifBlank { engine.defaultOutputDir() }
        val input = engine.resolvePath(spec.input)
        val prefix = SplitCommands.prefix(spec)
        val extension = SplitCommands.extension(spec)
        val jobId = "job-${++jobCounter}"
        val sourceName = PathUtil.fileName(input).ifBlank { "input" }

        val (title, command, run: suspend (String) -> EngineResult) = when (spec.mode) {
            SplitMode.SEGMENTS -> {
                val pattern = SplitCommands.segmentPattern(spec, dir)
                val segmentSeconds = Validation.parseTimeToSeconds(spec.segmentSeconds) ?: 60.0
                val segmentTime = spec.segmentSeconds.trim().ifBlank { "60" }
                val args = SplitCommands.buildSegmentArgs(spec, input, pattern, segmentTime, segmentSeconds)
                val commandText = SplitCommands.preview(args)
                val jobTitle = "Split $sourceName into ${segmentTime}s segments"
                val runner: suspend (String) -> EngineResult = { id ->
                    val result = engine.executeFfmpeg(
                        jobId = id,
                        args = args,
                        durationSeconds = st.splitDurationSeconds,
                        onLine = { line -> appendLog(id, line) },
                        onProgress = { progress, text -> updateProgress(id, progress, text) },
                    )
                    if (result.exitCode == 0 && result.error == null) {
                        result.copy(savedPaths = engine.listOutputs(dir, "$prefix-", ".$extension"))
                    } else {
                        result
                    }
                }
                Triple(jobTitle, commandText, runner)
            }
            SplitMode.RANGES -> {
                val ranges = try {
                    SplitCommands.parseRanges(spec.ranges)
                } catch (t: EngineException) {
                    return
                }
                val argsList = ranges.mapIndexed { index, range ->
                    val target = engine.newFfmpegTarget(dir, SplitCommands.rangeOutputName(spec, index))
                    SplitCommands.buildRangeArgs(spec, input, range.start, range.end, target.actualPath)
                }
                val commandText = argsList.joinToString("\n") { SplitCommands.preview(it) }
                val jobTitle = "Split $sourceName into ${ranges.size} parts"
                val total = st.splitDurationSeconds
                val runner: suspend (String) -> EngineResult = { id ->
                    val combined = mutableListOf<String>()
                    var lastResult = EngineResult(0)
                    for ((index, args) in argsList.withIndex()) {
                        val range = ranges[index]
                        val duration = when {
                            range.end != null -> (range.end - range.start).coerceAtLeast(0.0)
                            total != null -> (total - range.start).coerceAtLeast(0.0)
                            else -> null
                        }
                        val partIndex = index
                        val partCount = argsList.size
                        val result = engine.executeFfmpeg(
                            jobId = id,
                            args = args,
                            durationSeconds = duration,
                            onLine = { line -> appendLog(id, line) },
                            onProgress = { progress, text ->
                                val mapped = progress?.let { ((partIndex + it) / partCount).coerceIn(0.0f, 1.0f) }
                                val text2 = if (partCount > 1) "Part ${partIndex + 1}/$partCount · $text" else text
                                updateProgress(id, mapped, text2)
                            },
                        )
                        combined += result.savedPaths
                        lastResult = result
                        if (result.exitCode != 0 || result.error != null) break
                    }
                    if (lastResult.exitCode == 0 && lastResult.error == null) {
                        EngineResult(0, savedPaths = combined.distinct())
                    } else {
                        lastResult
                    }
                }
                Triple(jobTitle, commandText, runner)
            }
        }

        val job = JobRecord(
            id = jobId,
            kind = JobKind.SPLIT,
            title = title,
            command = command,
            progressText = "Starting...",
            log = listOf("$ $command"),
            startedLabel = clockLabel(),
        )
        _state.value = st.copy(
            jobs = listOf(job) + st.jobs,
            expandedJobId = jobId,
            tab = AppTab.ACTIVITY,
        )
        persistJobs()

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { run(jobId) }
                finishJob(jobId, result)
            } catch (t: Throwable) {
                finishJobException(jobId, t)
            }
        }
    }

    // ---------------------------------------------------------------- jobs

    private fun appendLog(jobId: String, line: String) {
        if (line.isBlank()) return
        val text = if (line.length > 1500) line.take(1500) + "..." else line
        updateJob(jobId) { job ->
            val log = job.log + text
            job.copy(log = if (log.size > MAX_LOG_LINES) log.takeLast(MAX_LOG_LINES) else log)
        }
    }

    private fun updateProgress(jobId: String, progress: Float?, text: String) {
        updateJob(jobId) { job ->
            if (job.status != JobStatus.RUNNING) job
            else job.copy(progress = progress ?: job.progress, progressText = text)
        }
    }

    private fun updateJob(jobId: String, transform: (JobRecord) -> JobRecord) {
        val current = _state.value
        var found = false
        val jobs = current.jobs.map { job ->
            if (job.id == jobId) {
                found = true
                transform(job)
            } else {
                job
            }
        }
        if (found) _state.value = current.copy(jobs = jobs)
    }

    private fun finishJob(jobId: String, result: EngineResult) {
        val job = _state.value.jobs.firstOrNull { it.id == jobId }
        val cancelled = job?.cancelRequested == true
        val succeeded = !cancelled && result.exitCode == 0
        val status = when {
            cancelled -> JobStatus.CANCELLED
            succeeded -> JobStatus.SUCCEEDED
            else -> JobStatus.FAILED
        }
        val saved = if (succeeded) result.savedPaths.distinct() else emptyList()
        val error = if (status == JobStatus.FAILED) {
            result.error?.takeIf { it.isNotBlank() } ?: "The process exited with code ${result.exitCode}."
        } else {
            null
        }
        updateJob(jobId) { current ->
            val extraLog = when (status) {
                JobStatus.SUCCEEDED -> if (saved.isNotEmpty()) listOf("Saved: " + saved.joinToString(", ")) else emptyList()
                JobStatus.FAILED -> listOfNotNull(error?.lineSequence()?.firstOrNull()?.let { "Error: $it" })
                JobStatus.CANCELLED -> listOf("Stopped by you.")
                JobStatus.RUNNING -> emptyList()
            }
            val log = (current.log + extraLog).takeLast(MAX_LOG_LINES)
            current.copy(
                status = status,
                progress = if (succeeded) 1f else current.progress,
                progressText = when (status) {
                    JobStatus.SUCCEEDED -> "Finished"
                    JobStatus.CANCELLED -> "Stopped"
                    JobStatus.FAILED -> "Failed"
                    JobStatus.RUNNING -> current.progressText
                },
                log = log,
                outputPaths = saved,
                error = error,
                finishedLabel = clockLabel(),
            )
        }
        persistJobs()
    }

    private fun finishJobException(jobId: String, t: Throwable) {
        val job = _state.value.jobs.firstOrNull { it.id == jobId }
        val cancelled = job?.cancelRequested == true || t.message?.contains("cancel", ignoreCase = true) == true
        val message = t.message?.takeIf { it.isNotBlank() } ?: "The job stopped unexpectedly."
        updateJob(jobId) { current ->
            current.copy(
                status = if (cancelled) JobStatus.CANCELLED else JobStatus.FAILED,
                progressText = if (cancelled) "Stopped" else "Failed",
                error = if (cancelled) null else message,
                log = (current.log + listOf(if (cancelled) "Stopped by you." else "Error: $message")).takeLast(MAX_LOG_LINES),
                finishedLabel = clockLabel(),
            )
        }
        persistJobs()
    }

    fun cancelJob(jobId: String) {
        val job = _state.value.jobs.firstOrNull { it.id == jobId } ?: return
        if (job.status != JobStatus.RUNNING) return
        updateJob(jobId) { it.copy(cancelRequested = true, progressText = "Stopping...") }
        persistJobs()
        val stopped = engine.cancel(jobId)
        if (!stopped) {
            // The process may have already exited between the click and cancel().
            val stillRunning = _state.value.jobs.firstOrNull { it.id == jobId }?.status == JobStatus.RUNNING
            if (stillRunning) {
                scope.launch {
                    kotlinx.coroutines.delay(400)
                    val latest = _state.value.jobs.firstOrNull { it.id == jobId }
                    if (latest != null && latest.status == JobStatus.RUNNING) {
                        updateJob(jobId) { it.copy(progressText = "Waiting for the process to exit...") }
                    }
                }
            }
        }
    }

    fun toggleJobExpanded(jobId: String) {
        val current = _state.value
        _state.value = current.copy(expandedJobId = if (current.expandedJobId == jobId) null else jobId)
    }

    fun removeJob(jobId: String) {
        val current = _state.value
        val jobs = current.jobs.filterNot { it.id == jobId }
        _state.value = current.copy(
            jobs = jobs,
            expandedJobId = if (current.expandedJobId == jobId) jobs.firstOrNull()?.id else current.expandedJobId,
        )
        persistJobs()
    }

    fun clearFinishedJobs() {
        val current = _state.value
        val jobs = current.jobs.filter { it.status == JobStatus.RUNNING }
        _state.value = current.copy(
            jobs = jobs,
            expandedJobId = current.expandedJobId?.takeIf { id -> jobs.any { it.id == id } } ?: jobs.firstOrNull()?.id,
        )
        persistJobs()
    }

    private fun persistJobs() {
        val jobs = _state.value.jobs.take(PERSIST_MAX_JOBS).map { job ->
            if (job.log.size > PERSIST_MAX_LOG_LINES || job.log.any { it.length > PERSIST_MAX_LOG_LINE_CHARS }) {
                job.copy(
                    log = job.log.takeLast(PERSIST_MAX_LOG_LINES).map { it.take(PERSIST_MAX_LOG_LINE_CHARS) },
                )
            } else {
                job
            }
        }
        store.putString(KEY_JOBS, json.encodeToString(jobs))
    }

    // ---------------------------------------------------------------- output folder and tools

    fun setOutputDirectory(target: OutputTarget?) {
        if (target == null || target.actualPath.isBlank()) return
        val current = _state.value
        val ffmpeg = current.ffmpegSpec.copy(outputDir = target.actualPath)
        val combine = current.combineSpec.copy(outputDir = target.actualPath)
        val split = current.splitSpec.copy(outputDir = target.actualPath)
        _state.value = current.copy(
            outputDir = target.actualPath,
            outputDirLabel = target.displayPath.ifBlank { engine.displayNameFor(target.actualPath) },
            ffmpegSpec = ffmpeg,
            combineSpec = combine,
            splitSpec = split,
        )
        store.putString(KEY_OUTPUT_DIR, target.actualPath)
        store.putString(KEY_OUTPUT_LABEL, target.displayPath.ifBlank { target.actualPath })
        store.putString(KEY_FFMPEG, json.encodeToString(ffmpeg))
        store.putString(KEY_COMBINE, json.encodeToString(combine))
        store.putString(KEY_SPLIT, json.encodeToString(split))
    }

    fun resetOutputDirectory() {
        setOutputDirectory(OutputTarget(engine.displayNameFor(engine.defaultOutputDir()), engine.defaultOutputDir()))
    }

    fun refreshTools() {
        if (_state.value.toolBusy) return
        _state.value = _state.value.copy(tools = _state.value.tools.copy(loading = true, error = null))
        scope.launch {
            val result = try {
                withContext(Dispatchers.IO) { engine.inspectTools() }
            } catch (t: Throwable) {
                ToolStatus(error = t.message ?: "Could not check the tools.", canInstall = engine.supportsToolInstall)
            }
            _state.value = _state.value.copy(tools = result)
        }
    }

    fun installTools() {
        if (!engine.supportsToolInstall || _state.value.toolBusy) return
        _state.value = _state.value.copy(
            toolBusy = true,
            toolMessage = "Preparing download...",
            tools = _state.value.tools.copy(loading = true, error = null),
        )
        scope.launch {
            try {
                val status = withContext(Dispatchers.IO) {
                    engine.installTools { line -> _state.value = _state.value.copy(toolMessage = line.takeLast(180)) }
                }
                _state.value = _state.value.copy(tools = status)
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    tools = _state.value.tools.copy(loading = false, error = t.message ?: "Installing tools failed.", canInstall = engine.supportsToolInstall),
                )
            } finally {
                _state.value = _state.value.copy(toolBusy = false, toolMessage = null)
            }
        }
    }

    companion object {
        private const val MAX_LOG_LINES = 900
        private const val PERSIST_MAX_JOBS = 50
        private const val PERSIST_MAX_LOG_LINES = 120
        private const val PERSIST_MAX_LOG_LINE_CHARS = 400
        private const val KEY_JOBS = "jobs.history"
        private const val KEY_THEME = "theme.mode"
        private const val KEY_DYNAMIC = "theme.dynamic"
        private const val KEY_KEEP_SCREEN_ON = "jobs.keepScreenOn"
        private const val KEY_FFMPEG = "spec.ffmpeg"
        private const val KEY_COMBINE = "spec.combine"
        private const val KEY_SPLIT = "spec.split"
        private const val KEY_OUTPUT_DIR = "output.dir"
        private const val KEY_OUTPUT_LABEL = "output.label"
    }
}
