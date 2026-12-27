package com.praveen.ffmpegstudio.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.max

expect fun clockLabel(): String

enum class AppTab(val label: String, val title: String) {
    CONVERT("Convert", "Convert files"),
    DOWNLOAD("Download", "Download media"),
    ACTIVITY("Jobs", "Job history"),
    SETTINGS("Settings", "Settings"),
}

enum class JobKind(val label: String) {
    FFMPEG("Convert"),
    YTDLP("Download"),
}

enum class JobStatus(val label: String) {
    RUNNING("Running"),
    SUCCEEDED("Done"),
    FAILED("Failed"),
    CANCELLED("Cancelled"),
}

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

sealed interface InfoState {
    data object Idle : InfoState
    data object Loading : InfoState
    data class Ready(val info: VideoInfo, val lookupUrl: String) : InfoState
    data class Error(val message: String, val lookupUrl: String) : InfoState
}

data class StudioState(
    val tab: AppTab = AppTab.CONVERT,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val ffmpegSpec: FfmpegSpec = FfmpegSpec(),
    val ytSpec: YtDlpSpec = YtDlpSpec(),
    val tools: ToolStatus = ToolStatus(loading = true),
    val inputFile: PickedFile? = null,
    val watermarkFile: PickedFile? = null,
    val cookieFile: PickedFile? = null,
    val inputDurationSeconds: Double? = null,
    val inputProbing: Boolean = false,
    val outputDir: String = "",
    val outputDirLabel: String = "",
    val info: InfoState = InfoState.Idle,
    val jobs: List<JobRecord> = emptyList(),
    val expandedJobId: String? = null,
    val toolMessage: String? = null,
    val toolBusy: Boolean = false,
) {
    val runningJobs: Int get() = jobs.count { it.status == JobStatus.RUNNING }
    val selectedInfo: VideoInfo? get() = (info as? InfoState.Ready)?.info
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
    private var lookupGeneration = 0

    init {
        val savedTheme = runCatching { ThemeMode.valueOf(store.getString(KEY_THEME, ThemeMode.SYSTEM.name)) }
            .getOrDefault(ThemeMode.SYSTEM)
        val savedDynamic = store.getBoolean(KEY_DYNAMIC, engine.supportsDynamicColor) && engine.supportsDynamicColor
        val savedFfmpeg = store.getString(KEY_FFMPEG).takeIf { it.isNotBlank() }
            ?.let { text -> runCatching { json.decodeFromString<FfmpegSpec>(text) }.getOrNull() }
            ?: FfmpegSpec()
        val savedYt = store.getString(KEY_YTDLP).takeIf { it.isNotBlank() }
            ?.let { text -> runCatching { json.decodeFromString<YtDlpSpec>(text) }.getOrNull() }
            ?: YtDlpSpec()
        val defaultDir = engine.defaultOutputDir()
        val dir = store.getString(KEY_OUTPUT_DIR).ifBlank { defaultDir }
        val dirLabel = store.getString(KEY_OUTPUT_LABEL).ifBlank { engine.displayNameFor(dir) }
        val ffmpeg = savedFfmpeg.copy(outputDir = dir)
        val yt = savedYt.copy(outputDir = dir)

        _state.value = StudioState(
            themeMode = savedTheme,
            dynamicColor = savedDynamic,
            ffmpegSpec = ffmpeg,
            ytSpec = yt,
            outputDir = dir,
            outputDirLabel = dirLabel,
            inputFile = ffmpeg.input.takeIf { it.isNotBlank() }?.let { PickedFile(engine.displayNameFor(it), it) },
            watermarkFile = ffmpeg.watermarkPath.takeIf { it.isNotBlank() }?.let { PickedFile(engine.displayNameFor(it), it) },
            cookieFile = yt.cookiesFile.takeIf { it.isNotBlank() }?.let { PickedFile(engine.displayNameFor(it), it) },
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

    // ---------------------------------------------------------------- convert options

    fun updateFfmpeg(transform: (FfmpegSpec) -> FfmpegSpec) {
        val updated = transform(_state.value.ffmpegSpec)
        _state.value = _state.value.copy(ffmpegSpec = updated)
        store.putString(KEY_FFMPEG, json.encodeToString(updated))
    }

    fun availableVideoCodecs(): List<VideoCodecInfo> =
        if (engine.platformName == "Android") VideoCodecCatalog.all.filterNot { it.id.endsWith("_nvenc") }
        else VideoCodecCatalog.all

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
            if (target.id == "webm" && next.videoCodec !in listOf("libvpx-vp9", "libvpx", "libaom-av1")) {
                if (next.videoMode == VideoMode.ENCODE) next = next.copy(videoCodec = "libvpx-vp9")
            }
            if ((target.id == "mp4" || target.id == "mov") &&
                next.videoCodec !in listOf("libx264", "libx265", "h264_nvenc", "hevc_nvenc", "libaom-av1", "libvpx-vp9", "mpeg4")
            ) {
                if (next.videoMode == VideoMode.ENCODE) next = next.copy(videoCodec = "libx264")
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

    // ---------------------------------------------------------------- download options

    fun updateYtSpec(transform: (YtDlpSpec) -> YtDlpSpec) {
        val current = _state.value
        val next = transform(current.ytSpec)
        val urlChanged = next.url.trim() != current.ytSpec.url.trim()
        var newState = current.copy(ytSpec = if (urlChanged) next.copy(formatId = "", formatHasVideo = false, formatNeedsAudio = false) else next)
        if (urlChanged) {
            lookupGeneration++
            newState = newState.copy(info = InfoState.Idle)
        }
        _state.value = newState
        store.putString(KEY_YTDLP, json.encodeToString(newState.ytSpec))
    }

    fun setDownloadMode(mode: DownloadMode) {
        updateYtSpec { it.copy(mode = mode, formatId = "", formatHasVideo = false, formatNeedsAudio = false) }
    }

    fun selectFormat(format: VideoFormatInfo?) {
        updateYtSpec {
            it.copy(
                formatId = format?.id.orEmpty(),
                formatHasVideo = format?.hasVideo == true,
                formatNeedsAudio = format?.needsAudio == true,
            )
        }
    }

    fun setCookieFile(file: PickedFile?) {
        val current = _state.value
        if (file == null) {
            _state.value = current.copy(cookieFile = null)
            updateYtSpec { it.copy(cookiesFile = "") }
            return
        }
        val actual = engine.resolveFilePath(file.actualPath)
        _state.value = current.copy(cookieFile = PickedFile(file.displayPath, actual))
        updateYtSpec { it.copy(cookiesFile = actual) }
    }

    fun lookupInfo() {
        val url = _state.value.ytSpec.url.trim()
        if (url.isEmpty()) return
        val gen = ++lookupGeneration
        _state.value = _state.value.copy(info = InfoState.Loading)
        scope.launch {
            try {
                val info = withContext(Dispatchers.IO) { engine.fetchInfo(url, "info-${++jobCounter}") }
                if (gen == lookupGeneration && _state.value.ytSpec.url.trim() == url) {
                    _state.value = _state.value.copy(
                        info = InfoState.Ready(info, url),
                        ytSpec = _state.value.ytSpec.copy(formatId = "", formatHasVideo = false, formatNeedsAudio = false),
                    )
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (gen == lookupGeneration && _state.value.ytSpec.url.trim() == url) {
                    _state.value = _state.value.copy(info = InfoState.Error(friendlyLookupError(t), url))
                }
            }
        }
    }

    private fun friendlyLookupError(t: Throwable): String {
        val lines = (t.message ?: "").lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val important = lines.firstOrNull { it.contains("ERROR", ignoreCase = true) } ?: lines.lastOrNull()
        return (important ?: "yt-dlp could not read this link.").take(700)
    }

    fun startYtDlp() {
        val st = _state.value
        val spec = st.ytSpec
        if (!st.tools.ytDlpReady || !st.tools.ffmpegReady) return
        if (!Validation.validateYtDlp(spec).ok) return

        val target = engine.newYtDlpTarget(st.outputDir)
        val actualSpec = spec.copy(url = spec.url.trim(), outputDir = target.actualPath)
        val args = YtDlpCommands.buildArgs(actualSpec)
        val command = YtDlpCommands.preview(args)
        val jobId = "job-${++jobCounter}"
        val title = (st.info as? InfoState.Ready)?.takeIf { it.lookupUrl == actualSpec.url }?.info?.title
            ?: "Download from ${hostOf(actualSpec.url)}"
        val job = JobRecord(
            id = jobId,
            kind = JobKind.YTDLP,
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

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    engine.executeYtDlp(
                        jobId = jobId,
                        args = args,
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

    private fun hostOf(url: String): String =
        url.substringAfter("://", url).substringBefore("/").substringBefore("?").ifBlank { url }.take(48)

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
    }

    fun cancelJob(jobId: String) {
        val job = _state.value.jobs.firstOrNull { it.id == jobId } ?: return
        if (job.status != JobStatus.RUNNING) return
        updateJob(jobId) { it.copy(cancelRequested = true, progressText = "Stopping...") }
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
    }

    fun clearFinishedJobs() {
        val current = _state.value
        val jobs = current.jobs.filter { it.status == JobStatus.RUNNING }
        _state.value = current.copy(
            jobs = jobs,
            expandedJobId = current.expandedJobId?.takeIf { id -> jobs.any { it.id == id } } ?: jobs.firstOrNull()?.id,
        )
    }

    // ---------------------------------------------------------------- output folder and tools

    fun setOutputDirectory(target: OutputTarget?) {
        if (target == null || target.actualPath.isBlank()) return
        val current = _state.value
        val ffmpeg = current.ffmpegSpec.copy(outputDir = target.actualPath)
        val yt = current.ytSpec.copy(outputDir = target.actualPath)
        _state.value = current.copy(
            outputDir = target.actualPath,
            outputDirLabel = target.displayPath.ifBlank { engine.displayNameFor(target.actualPath) },
            ffmpegSpec = ffmpeg,
            ytSpec = yt,
        )
        store.putString(KEY_OUTPUT_DIR, target.actualPath)
        store.putString(KEY_OUTPUT_LABEL, target.displayPath.ifBlank { target.actualPath })
        store.putString(KEY_FFMPEG, json.encodeToString(ffmpeg))
        store.putString(KEY_YTDLP, json.encodeToString(yt))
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

    fun updateYtDlp() {
        if (!engine.supportsToolInstall || _state.value.toolBusy) return
        _state.value = _state.value.copy(
            toolBusy = true,
            toolMessage = "Downloading the latest yt-dlp...",
            tools = _state.value.tools.copy(loading = true, error = null),
        )
        scope.launch {
            try {
                val status = withContext(Dispatchers.IO) {
                    engine.updateYtDlp { line -> _state.value = _state.value.copy(toolMessage = line.takeLast(180)) }
                }
                _state.value = _state.value.copy(tools = status)
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    tools = _state.value.tools.copy(loading = false, error = t.message ?: "Updating yt-dlp failed.", canInstall = engine.supportsToolInstall),
                )
            } finally {
                _state.value = _state.value.copy(toolBusy = false, toolMessage = null)
            }
        }
    }

    companion object {
        private const val MAX_LOG_LINES = 900
        private const val KEY_THEME = "theme.mode"
        private const val KEY_DYNAMIC = "theme.dynamic"
        private const val KEY_FFMPEG = "spec.ffmpeg"
        private const val KEY_YTDLP = "spec.ytdlp"
        private const val KEY_OUTPUT_DIR = "output.dir"
        private const val KEY_OUTPUT_LABEL = "output.label"
    }
}
