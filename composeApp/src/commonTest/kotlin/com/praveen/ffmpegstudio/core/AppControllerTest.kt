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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeEngine : Engine {
    override val platformName: String = "Windows"
    override val supportsDynamicColor: Boolean = false
    override val supportsBrowserCookies: Boolean = true
    override val supportsDirectoryPicker: Boolean = true
    override val supportsToolInstall: Boolean = true
    override val defaultOutputLabel: String = "Videos/FFmpegStudio"

    val ffmpegCalls = mutableListOf<List<String>>()
    val ytCalls = mutableListOf<List<String>>()
    val cancelledIds = mutableListOf<String>()
    var ffmpegResult = EngineResult(0, savedPaths = listOf("out/output.mp4"))
    var ytResult = EngineResult(0, savedPaths = listOf("out/clip.mp4"))
    var ffmpegReady = true
    var ytReady = true
    var holdFfmpeg = false
    var holdGate = CompletableDeferred<Unit>()
    var fetchResult = VideoInfo(
        id = "abc",
        title = "Sample clip",
        uploader = "Channel",
        durationSeconds = 65.0,
        thumbnailUrl = null,
        webpageUrl = "https://example.com/watch?v=abc",
        extractor = "Youtube",
        formats = listOf(VideoFormatInfo("137", "mp4", 1920, 1080, 30.0, "avc1", "none", 30_000_000, "1080p", 2500.0, null)),
    )
    var fetchFailure: Throwable? = null
    var duration: Double? = 12.0

    override fun defaultOutputDir(): String = "out"
    override fun newFfmpegTarget(outputDir: String, fileName: String): OutputTarget = OutputTarget("$outputDir/$fileName", "$outputDir/$fileName")
    override fun newYtDlpTarget(outputDir: String): OutputTarget = OutputTarget(outputDir, outputDir)
    override fun resolvePath(displayPath: String): String = displayPath.trim().removeSurrounding("\"")
    override fun displayNameFor(path: String): String = path

    override suspend fun inspectTools(): ToolStatus = ToolStatus(
        ffmpeg = if (ffmpegReady) ToolInfo("ffmpeg.exe", "ffmpeg test") else null,
        ffprobe = if (ffmpegReady) ToolInfo("ffprobe.exe", "ffprobe test") else null,
        ytDlp = if (ytReady) ToolInfo("yt-dlp.exe", "yt-dlp test") else null,
        canInstall = true,
    )

    override suspend fun installTools(onLine: (String) -> Unit): ToolStatus = inspectTools()
    override suspend fun updateYtDlp(onLine: (String) -> Unit): ToolStatus = inspectTools()

    override suspend fun fetchInfo(url: String, jobId: String): VideoInfo {
        fetchFailure?.let { throw it }
        return fetchResult
    }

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

    override suspend fun executeYtDlp(
        jobId: String,
        args: List<String>,
        onLine: (String) -> Unit,
        onProgress: (Float?, String) -> Unit,
    ): EngineResult {
        synchronized(ytCalls) { ytCalls += args }
        onLine("[download]  50.0% of 1.00MiB at 1.00MiB/s ETA 00:01")
        return ytResult
    }

    override fun cancel(jobId: String): Boolean {
        cancelledIds += jobId
        holdGate.complete(Unit)
        return true
    }
}

private class Harness {
    val engine = FakeEngine()
    val store = InMemoryKeyValueStore()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val controller = AppController(engine, store, scope)

    fun close() {
        scope.cancel()
    }
}

class AppControllerTest {
    private fun readyHarness(): Harness {
        val h = Harness()
        runBlocking {
            withTimeout(3000) { h.controller.state.first { !it.tools.loading } }
        }
        return h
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
        val engine = FakeEngine().apply { ffmpegReady = false; ytReady = false }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val controller = AppController(engine, InMemoryKeyValueStore(), scope)
        try {
            runBlocking { withTimeout(3000) { controller.state.first { !it.tools.loading } } }
            controller.setInputPath("in.mp4")
            controller.startFfmpeg()
            controller.updateYtSpec { it.copy(url = "https://example.com/v") }
            controller.startYtDlp()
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
    fun downloadLookupThenStartUsesTitleAndActualOutputDir() {
        val h = readyHarness()
        try {
            h.controller.updateYtSpec { it.copy(url = "  https://example.com/watch?v=abc  ", quality = "1080", mergeContainer = "mp4") }
            h.controller.lookupInfo()
            val loaded = runBlocking {
                withTimeout(3000) { h.controller.state.first { it.info is InfoState.Ready } }
            }
            assertEquals("Sample clip", loaded.selectedInfo?.title)
            assertEquals(1, loaded.selectedInfo?.formats?.size)

            val format = loaded.selectedInfo!!.formats.first()
            h.controller.selectFormat(format)
            h.controller.startYtDlp()
            val done = runBlocking {
                withTimeout(4000) {
                    h.controller.state.first { s -> s.jobs.isNotEmpty() && s.jobs.first().status == JobStatus.SUCCEEDED }
                }
            }
            val job = done.jobs.first()
            assertEquals(JobKind.YTDLP, job.kind)
            assertEquals("Sample clip", job.title)
            assertEquals(listOf("out/clip.mp4"), job.outputPaths)
            val args = h.engine.ytCalls.single()
            assertEquals("https://example.com/watch?v=abc", args.last())
            assertTrue(args.containsAll(listOf("-f", "137+bestaudio/137/best")))
            assertTrue(args.containsAll(listOf("-P", "out")))
        } finally {
            h.close()
        }
    }

    @Test
    fun editingUrlClearsLookupAndSelectedFormat() {
        val h = readyHarness()
        try {
            h.controller.updateYtSpec { it.copy(url = "https://example.com/watch?v=abc") }
            h.controller.lookupInfo()
            runBlocking { withTimeout(3000) { h.controller.state.first { it.info is InfoState.Ready } } }
            h.controller.selectFormat(h.controller.state.value.selectedInfo!!.formats.first())
            assertNotNull(h.controller.state.value.ytSpec.formatId.ifEmpty { null })
            h.controller.updateYtSpec { it.copy(url = "https://example.com/watch?v=other") }
            val state = h.controller.state.value
            assertTrue(state.info is InfoState.Idle)
            assertEquals("", state.ytSpec.formatId)
        } finally {
            h.close()
        }
    }

    @Test
    fun lookupFailureBecomesErrorState() {
        val h = readyHarness()
        try {
            h.engine.fetchFailure = EngineException("ERROR: Unsupported URL: https://example.com/nope")
            h.controller.updateYtSpec { it.copy(url = "https://example.com/nope") }
            h.controller.lookupInfo()
            val state = runBlocking {
                withTimeout(3000) { h.controller.state.first { it.info is InfoState.Error } }
            }
            val error = state.info as InfoState.Error
            assertTrue(error.message.contains("Unsupported URL"))
            assertEquals("https://example.com/nope", error.lookupUrl)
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
            h.controller.updateYtSpec { it.copy(audioFormat = "flac", outputTemplate = "%(id)s.%(ext)s") }
            assertEquals("D:/Exports", h.controller.state.value.ytSpec.outputDir)

            val second = AppController(FakeEngine(), h.store, CoroutineScope(SupervisorJob() + Dispatchers.Default))
            val state = second.state.value
            assertEquals(ThemeMode.DARK, state.themeMode)
            assertEquals("D:/Exports", state.outputDir)
            assertEquals("D:/Exports", state.outputDirLabel)
            assertEquals("in.mov", state.ffmpegSpec.input)
            assertEquals("saved-name", state.ffmpegSpec.outputName)
            assertEquals(20, state.ffmpegSpec.quality)
            assertEquals("00:02", state.ffmpegSpec.startTime)
            assertEquals("flac", state.ytSpec.audioFormat)
            assertEquals("%(id)s.%(ext)s", state.ytSpec.outputTemplate)
        } finally {
            h.close()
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
