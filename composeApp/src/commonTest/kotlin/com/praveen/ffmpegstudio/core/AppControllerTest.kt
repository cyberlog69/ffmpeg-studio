package com.praveen.ffmpegstudio.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeEngine(override val platformName: String = "Windows") : Engine {
    override val supportsDynamicColor: Boolean = false
    override val supportsDirectoryPicker: Boolean = true
    override val supportsToolInstall: Boolean = true
    override val defaultOutputLabel: String = "Videos/FFmpegStudio"

    val ffmpegCalls = mutableListOf<List<String>>()
    val cancelledIds = mutableListOf<String>()
    val writtenFiles = mutableMapOf<String, String>()
    val deletedFiles = mutableListOf<String>()
    var ffmpegResult = EngineResult(0, savedPaths = listOf("out/output.mp4"))
    var ffmpegReady = true
    var holdFfmpeg = false
    var holdGate = CompletableDeferred<Unit>()
    var duration: Double? = 12.0
    var segmentOutputs: List<String> = emptyList()

    override fun defaultOutputDir(): String = "out"
    override fun newFfmpegTarget(outputDir: String, fileName: String): OutputTarget = OutputTarget("$outputDir/$fileName", "$outputDir/$fileName")
    override fun resolvePath(displayPath: String): String = displayPath.trim().removeSurrounding("\"")
    override fun displayNameFor(path: String): String = path

    override fun writeTextFile(actualPath: String, content: String) {
        writtenFiles[actualPath] = content
    }

    override fun deleteFile(actualPath: String) {
        deletedFiles += actualPath
    }

    override fun listOutputs(dir: String, prefix: String, extension: String): List<String> = segmentOutputs

    override suspend fun inspectTools(): ToolStatus = ToolStatus(
        ffmpeg = if (ffmpegReady) ToolInfo("ffmpeg.exe", "ffmpeg test") else null,
        ffprobe = if (ffmpegReady) ToolInfo("ffprobe.exe", "ffprobe test") else null,
        canInstall = true,
    )

    override suspend fun installTools(onLine: (String) -> Unit): ToolStatus = inspectTools()

    override suspend fun probeDuration(actualInputPath: String): Double? = duration

    override suspend fun executeFfmpeg(
        jobId: String,
        args: List<String>,
        durationSeconds: Double?,
        onLine: (String) -> Unit,
        onProgress: (Float?, String) -> Unit,
    ): EngineResult {
        synchronized(ffmpegCalls) { ffmpegCalls += args }
        onLine("frame= 10 time=00:00:01.00 speed=1x")
        onProgress(0.5f, "00:01 / 00:02")
        if (holdFfmpeg) holdGate.await()
        // Real engines report the output path they passed to FFmpeg.
        return if (ffmpegResult.exitCode == 0) ffmpegResult.copy(savedPaths = listOf(args.last())) else ffmpegResult
    }

    override fun cancel(jobId: String): Boolean {
        cancelledIds += jobId
        holdGate.complete(Unit)
        return true
    }
}

private class Harness(platformName: String = "Windows") {
    val engine = FakeEngine(platformName)
    val store = InMemoryKeyValueStore()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val controller = AppController(engine, store, scope)

    fun close() {
        scope.cancel()
    }
}

class AppControllerTest {
    private fun readyHarness(platformName: String = "Windows"): Harness {
        val h = Harness(platformName)
        runBlocking {
            withTimeout(3000) { h.controller.state.first { !it.tools.loading } }
        }
        return h
    }

    @Test
    fun keepScreenOnPreferencePersists() {
        val h = readyHarness()
        try {
            assertFalse(h.controller.state.value.keepScreenOn)
            h.controller.setKeepScreenOn(true)
            assertTrue(h.controller.state.value.keepScreenOn)
            assertTrue(h.store.getBoolean("jobs.keepScreenOn", false))
        } finally {
            h.close()
        }
    }

    @Test
    fun jobHistoryPersistsAcrossControllers() {
        val h = readyHarness()
        try {
            h.controller.setInputPath("in.mp4")
            h.controller.startFfmpeg()
            runBlocking {
                withTimeout(4000) {
                    h.controller.state.first { s -> s.jobs.isNotEmpty() && s.jobs.first().status == JobStatus.SUCCEEDED }
                }
            }
            val finished = h.controller.state.value.jobs.first()

            val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val second = AppController(FakeEngine(), h.store, secondScope)
                runBlocking { withTimeout(3000) { second.state.first { !it.tools.loading } } }
                val restored = second.state.value.jobs
                assertEquals(1, restored.size)
                assertEquals(finished.id, restored.first().id)
                assertEquals(JobStatus.SUCCEEDED, restored.first().status)
                assertEquals(JobKind.FFMPEG, restored.first().kind)
                assertEquals(finished.title, restored.first().title)
                assertEquals(finished.outputPaths, restored.first().outputPaths)
                assertEquals(finished.command, restored.first().command)
                second.setInputPath("in.mp4")
                second.startFfmpeg()
                runBlocking {
                    withTimeout(4000) {
                        second.state.first { s -> s.jobs.size == 2 && s.jobs.first().status == JobStatus.SUCCEEDED }
                    }
                }
                assertTrue(second.state.value.jobs.map { it.id }.distinct().size == 2)
            } finally {
                secondScope.cancel()
            }
        } finally {
            h.close()
        }
    }

    @Test
    fun runningJobRestoredAsInterrupted() {
        val h = readyHarness()
        try {
            h.engine.holdFfmpeg = true
            h.controller.setInputPath("in.mp4")
            h.controller.startFfmpeg()
            val running = runBlocking {
                withTimeout(3000) { h.controller.state.first { s -> s.jobs.isNotEmpty() && s.jobs.first().status == JobStatus.RUNNING } }
            }
            val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val second = AppController(FakeEngine(), h.store, secondScope)
                runBlocking { withTimeout(3000) { second.state.first { !it.tools.loading } } }
                val restored = second.state.value.jobs.single()
                assertEquals(running.jobs.single().id, restored.id)
                assertEquals(JobStatus.FAILED, restored.status)
                assertEquals("Interrupted", restored.progressText)
            } finally {
                h.controller.cancelJob(running.jobs.single().id)
                secondScope.cancel()
            }
        } finally {
            h.close()
        }
    }

    @Test
    fun refreshToolsPublishesReadyStatus() {
        val h = readyHarness()
        try {
            assertTrue(h.controller.state.value.tools.allReady)
            assertEquals("out", h.controller.state.value.outputDir)
            assertEquals("out", h.controller.state.value.ffmpegSpec.outputDir)
        } finally {
            h.close()
        }
    }

    @Test
    fun successfulConvertBuildsCommandAndRecordsOutput() {
        val h = readyHarness()
        try {
            h.controller.setInputPath("in.mp4")
            h.controller.updateFfmpeg {
                it.copy(outputName = "My: Clip", container = "mp4", audioCodec = "aac", audioBitrate = "160k")
            }
            h.controller.startFfmpeg()
            val done = runBlocking {
                withTimeout(4000) {
                    h.controller.state.first { s -> s.jobs.isNotEmpty() && s.jobs.first().status == JobStatus.SUCCEEDED }
                }
            }
            val job = done.jobs.first()
            assertEquals(AppTab.ACTIVITY, done.tab)
            assertEquals(JobKind.FFMPEG, job.kind)
            assertEquals("My_ Clip.mp4 from in.mp4", job.title)
            assertEquals(1f, job.progress)
            assertEquals(listOf("out/My_ Clip.mp4"), job.outputPaths)
            assertNull(job.error)
            assertTrue(job.command.startsWith("ffmpeg -hide_banner -nostdin -y"))
            assertTrue(job.log.any { it.contains("Saved: out/My_ Clip.mp4") })
            val args = h.engine.ffmpegCalls.single()
            assertEquals("out/My_ Clip.mp4", args.last())
            assertTrue(args.containsAll(listOf("-i", "in.mp4", "-c:a", "aac", "-b:a", "160k")))
        } finally {
            h.close()
        }
    }

    @Test
    fun invalidFormDoesNotStartAJob() {
        val h = readyHarness()
        try {
            h.controller.startFfmpeg()
            assertTrue(h.controller.state.value.jobs.isEmpty())
            h.controller.updateFfmpeg { it.copy(input = "in.mp4", quality = 99) }
            h.controller.startFfmpeg()
            assertTrue(h.controller.state.value.jobs.isEmpty())
            assertTrue(h.engine.ffmpegCalls.isEmpty())
        } finally {
            h.close()
        }
    }

    @Test
    fun missingToolsBlockStart() {
        val engine = FakeEngine().apply { ffmpegReady = false }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = AppController(engine, InMemoryKeyValueStore(), scope)
        try {
            runBlocking { withTimeout(3000) { controller.state.first { !it.tools.loading } } }
            controller.setInputPath("in.mp4")
            controller.startFfmpeg()
            controller.updateCombine { it.copy(inputs = listOf("a.mp4", "b.mp4")) }
            controller.startCombine()
            assertTrue(controller.state.value.jobs.isEmpty())
            assertFalse(controller.state.value.tools.ffmpegReady)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun failedConvertShowsTailError() {
        val h = readyHarness()
        try {
            h.engine.ffmpegResult = EngineResult(1, error = "Unknown encoder 'libx264'")
            h.controller.setInputPath("in.mp4")
            h.controller.startFfmpeg()
            val done = runBlocking {
                withTimeout(4000) {
                    h.controller.state.first { s -> s.jobs.isNotEmpty() && s.jobs.first().status == JobStatus.FAILED }
                }
            }
            assertEquals("Unknown encoder 'libx264'", done.jobs.first().error)
            assertEquals("Failed", done.jobs.first().progressText)
        } finally {
            h.close()
        }
    }

    @Test
    fun cancelMarksRunningJobAsCancelled() {
        val h = readyHarness()
        try {
            h.engine.holdFfmpeg = true
            h.controller.setInputPath("in.mp4")
            h.controller.startFfmpeg()
            val running = runBlocking {
                withTimeout(3000) { h.controller.state.first { it.jobs.isNotEmpty() } }
            }
            val id = running.jobs.first().id
            h.controller.cancelJob(id)
            val done = runBlocking {
                withTimeout(4000) {
                    h.controller.state.first { s -> s.jobs.first().status != JobStatus.RUNNING }
                }
            }
            assertEquals(JobStatus.CANCELLED, done.jobs.first().status)
            assertEquals(listOf(id), h.engine.cancelledIds)
            assertNull(done.jobs.first().error)
            assertEquals("Stopped", done.jobs.first().progressText)
        } finally {
            h.close()
        }
    }

    @Test
    fun successfulCombineWritesListRunsConcatAndCleansUp() {
        val h = readyHarness()
        try {
            h.controller.updateCombine {
                it.copy(inputs = listOf("a.mp4", "b.mp4"), outputName = "Full: Movie", container = "mp4", mode = CombineMode.COPY)
            }
            h.controller.startCombine()
            val done = runBlocking {
                withTimeout(4000) {
                    h.controller.state.first { s -> s.jobs.isNotEmpty() && s.jobs.first().status == JobStatus.SUCCEEDED }
                }
            }
            val job = done.jobs.first()
            assertEquals(JobKind.COMBINE, job.kind)
            assertEquals("Full_ Movie.mp4 from 2 files", job.title)
            assertEquals(listOf("out/Full_ Movie.mp4"), job.outputPaths)
            val args = h.engine.ffmpegCalls.single()
            assertEquals("out/Full_ Movie.mp4", args.last())
            assertTrue(args.containsAll(listOf("-f", "concat", "-safe", "0")))
            assertTrue(args.containsAll(listOf("-c", "copy")))
            val listPath = "out/Full_ Movie.concat.txt"
            val content = h.engine.writtenFiles[listPath]
            assertTrue(content != null && content.contains("file 'a.mp4'") && content.contains("file 'b.mp4'"))
            assertTrue(h.engine.deletedFiles.contains(listPath))
        } finally {
            h.close()
        }
    }

    @Test
    fun combineReencodeUsesLibx264AndRejectsFewerThanTwoInputs() {
        val h = readyHarness()
        try {
            h.controller.updateCombine {
                it.copy(inputs = listOf("a.mp4", "b.mp4"), mode = CombineMode.REENCODE, quality = 23, preset = "medium")
            }
            val spec = h.controller.state.value.combineSpec
            val args = CombineCommands.buildArgs(spec, "out/combined.concat.txt", "out/combined.mp4")
            assertTrue(args.containsAll(listOf("-c:v", "libx264")))
            assertTrue(args.containsAll(listOf("-c:a", "aac")))
            assertTrue(args.containsAll(listOf("-movflags", "+faststart")))

            h.controller.updateCombine { it.copy(inputs = listOf("a.mp4")) }
            h.controller.startCombine()
            assertTrue(h.controller.state.value.jobs.isEmpty())
        } finally {
            h.close()
        }
    }

    @Test
    fun successfulSplitSegmentsReportsScannedOutputs() {
        val h = readyHarness()
        try {
            h.engine.segmentOutputs = listOf("out/part-01.mp4", "out/part-02.mp4")
            h.controller.updateSplit {
                it.copy(input = "in.mp4", outputName = "part", container = "mp4", segmentSeconds = "30", mode = SplitMode.SEGMENTS)
            }
            h.controller.startSplit()
            val done = runBlocking {
                withTimeout(4000) {
                    h.controller.state.first { s -> s.jobs.isNotEmpty() && s.jobs.first().status == JobStatus.SUCCEEDED }
                }
            }
            val job = done.jobs.first()
            assertEquals(JobKind.SPLIT, job.kind)
            assertEquals("Split in.mp4 into 30s segments", job.title)
            assertEquals(listOf("out/part-01.mp4", "out/part-02.mp4"), job.outputPaths)
            val args = h.engine.ffmpegCalls.single()
            assertEquals("out/part-%02d.mp4", args.last())
            assertTrue(args.containsAll(listOf("-f", "segment", "-segment_time", "30", "-reset_timestamps", "1")))
        } finally {
            h.close()
        }
    }

    @Test
    fun splitRangesRunOneCommandPerRange() {
        val h = readyHarness()
        try {
            h.controller.updateSplit {
                it.copy(
                    input = "in.mp4",
                    outputName = "cut",
                    container = "mp4",
                    mode = SplitMode.RANGES,
                    ranges = "00:00-00:30\n00:30-end",
                )
            }
            h.controller.startSplit()
            val done = runBlocking {
                withTimeout(4000) {
                    h.controller.state.first { s -> s.jobs.isNotEmpty() && s.jobs.first().status == JobStatus.SUCCEEDED }
                }
            }
            val job = done.jobs.first()
            assertEquals("Split in.mp4 into 2 parts", job.title)
            assertEquals(listOf("out/cut-01.mp4", "out/cut-02.mp4"), job.outputPaths)
            val calls = h.engine.ffmpegCalls.toList()
            assertEquals(2, calls.size)
            assertEquals("out/cut-01.mp4", calls[0].last())
            assertTrue(calls[0].containsAll(listOf("-ss", "0", "-t", "30")))
            assertEquals("out/cut-02.mp4", calls[1].last())
            assertTrue(calls[1].containsAll(listOf("-ss", "30")))
            assertFalse(calls[1].contains("-t"))
        } finally {
            h.close()
        }
    }

    @Test
    fun splitValidationRejectsBadRangesAndSegmentLengths() {
        val h = readyHarness()
        try {
            h.controller.updateSplit { it.copy(input = "in.mp4", mode = SplitMode.SEGMENTS, segmentSeconds = "0") }
            h.controller.startSplit()
            assertTrue(h.controller.state.value.jobs.isEmpty())
            h.controller.updateSplit { it.copy(mode = SplitMode.RANGES, ranges = "00:30-00:10") }
            h.controller.startSplit()
            assertTrue(h.controller.state.value.jobs.isEmpty())
            assertTrue(h.engine.ffmpegCalls.isEmpty())
        } finally {
            h.close()
        }
    }

    @Test
    fun containerChangesKeepRecipeCoherent() {
        val h = readyHarness()
        try {
            val c = h.controller
            c.setContainer("mp3")
            var spec = c.state.value.ffmpegSpec
            assertEquals("libmp3lame", spec.audioCodec)
            assertEquals(VideoMode.DISABLE, spec.videoMode)
            assertEquals(AudioMode.ENCODE, spec.audioMode)

            c.setContainer("gif")
            spec = c.state.value.ffmpegSpec
            assertEquals("gif", spec.videoCodec)
            assertEquals(VideoMode.ENCODE, spec.videoMode)
            assertEquals(AudioMode.DISABLE, spec.audioMode)
            assertEquals(FpsMode.SET, spec.fpsMode)

            c.setContainer("mp4")
            spec = c.state.value.ffmpegSpec
            assertEquals("libx264", spec.videoCodec)
            assertEquals(VideoMode.ENCODE, spec.videoMode)
            assertEquals(AudioMode.ENCODE, spec.audioMode)
            assertEquals("aac", spec.audioCodec)

            c.setContainer("webm")
            spec = c.state.value.ffmpegSpec
            assertEquals("libvpx-vp9", spec.videoCodec)
            assertTrue(Validation.validateFfmpeg(spec.copy(input = "in.mp4")).ok)
        } finally {
            h.close()
        }
    }

    @Test
    fun settingsAndRecipesPersistAcrossControllers() {
        val h = readyHarness()
        try {
            h.controller.setTheme(ThemeMode.DARK)
            h.controller.setOutputDirectory(OutputTarget("D:/Exports", "D:/Exports"))
            h.controller.setInputPath("in.mov")
            h.controller.updateFfmpeg { it.copy(outputName = "saved-name", quality = 20, startTime = "00:02") }
            h.controller.updateCombine { it.copy(outputName = "movie", container = "mkv") }
            h.controller.updateSplit { it.copy(segmentSeconds = "45", reencode = true) }
            assertEquals("D:/Exports", h.controller.state.value.combineSpec.outputDir)
            assertEquals("D:/Exports", h.controller.state.value.splitSpec.outputDir)

            val second = AppController(FakeEngine(), h.store, CoroutineScope(SupervisorJob() + Dispatchers.Default))
            val state = second.state.value
            assertEquals(ThemeMode.DARK, state.themeMode)
            assertEquals("D:/Exports", state.outputDir)
            assertEquals("D:/Exports", state.outputDirLabel)
            assertEquals("in.mov", state.ffmpegSpec.input)
            assertEquals("saved-name", state.ffmpegSpec.outputName)
            assertEquals(20, state.ffmpegSpec.quality)
            assertEquals("00:02", state.ffmpegSpec.startTime)
            assertEquals("movie", state.combineSpec.outputName)
            assertEquals("mkv", state.combineSpec.container)
            assertEquals("45", state.splitSpec.segmentSeconds)
            assertTrue(state.splitSpec.reencode)
        } finally {
            h.close()
        }
    }

    @Test
    fun videoCodecCatalogFiltersByPlatformAndKeepsHardwareContainerChoices() {
        val desktop = readyHarness("Windows")
        try {
            val ids = desktop.controller.availableVideoCodecs().map { it.id }
            assertTrue("h264_nvenc" in ids)
            assertTrue("hevc_qsv" in ids)
            assertTrue("av1_amf" in ids)
            assertFalse(ids.any { it.endsWith("_mediacodec") })
            desktop.controller.updateFfmpeg { it.copy(videoCodec = "av1_nvenc", preset = "p4") }
            desktop.controller.setContainer("webm")
            assertEquals("av1_nvenc", desktop.controller.state.value.ffmpegSpec.videoCodec)
            desktop.controller.setContainer("mp4")
            assertEquals("av1_nvenc", desktop.controller.state.value.ffmpegSpec.videoCodec)
        } finally {
            desktop.close()
        }

        val android = readyHarness("Android")
        try {
            val ids = android.controller.availableVideoCodecs().map { it.id }
            assertTrue("h264_mediacodec" in ids)
            assertTrue("vp9_mediacodec" in ids)
            assertFalse(ids.any { it.endsWith("_nvenc") || it.endsWith("_qsv") || it.endsWith("_amf") })
            android.controller.updateFfmpeg { it.copy(videoCodec = "vp9_mediacodec", videoBitrate = "4M") }
            android.controller.setContainer("webm")
            assertEquals("vp9_mediacodec", android.controller.state.value.ffmpegSpec.videoCodec)
            android.controller.setContainer("mp4")
            assertEquals("vp9_mediacodec", android.controller.state.value.ffmpegSpec.videoCodec)
        } finally {
            android.close()
        }
    }

    @Test
    fun clearFinishedKeepsRunningJobsAndExpandedSelectionValid() {
        val h = readyHarness()
        try {
            h.controller.setInputPath("in.mp4")
            h.controller.startFfmpeg()
            runBlocking { withTimeout(4000) { h.controller.state.first { s -> s.jobs.isNotEmpty() && s.jobs.first().status == JobStatus.SUCCEEDED } } }
            h.controller.startFfmpeg()
            runBlocking { withTimeout(4000) { h.controller.state.first { s -> s.jobs.size == 2 && s.jobs.first().status == JobStatus.SUCCEEDED } } }
            val firstId = h.controller.state.value.jobs.first().id
            h.controller.toggleJobExpanded(firstId)
            assertNull(h.controller.state.value.expandedJobId)
            h.controller.clearFinishedJobs()
            assertTrue(h.controller.state.value.jobs.isEmpty())
            assertNull(h.controller.state.value.expandedJobId)
        } finally {
            h.close()
        }
    }
}
