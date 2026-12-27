package com.praveen.ffmpegstudio

import com.praveen.ffmpegstudio.core.DownloadMode
import com.praveen.ffmpegstudio.core.FfmpegCommands
import com.praveen.ffmpegstudio.core.FfmpegSpec
import com.praveen.ffmpegstudio.core.FpsMode
import com.praveen.ffmpegstudio.core.ResolutionMode
import com.praveen.ffmpegstudio.core.ToolStatus
import com.praveen.ffmpegstudio.core.VideoMode
import com.praveen.ffmpegstudio.core.YtDlpCommands
import com.praveen.ffmpegstudio.core.YtDlpSpec
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Runs the real Windows engine against the verified ffmpeg, ffprobe and yt-dlp binaries in
 * `tools/bin`. Media is generated locally and served from a loopback HTTP server, so the tests
 * need the tools but not an internet connection. They skip cleanly when the tools are absent.
 */
class DesktopEngineIntegrationTest {
    private lateinit var tempDir: File
    private val engine = DesktopEngine()
    private lateinit var tools: ToolStatus
    private lateinit var sample: File

    @Before
    fun setUp() {
        tools = runBlocking { engine.inspectTools() }
        assumeTrue("Windows tools are not installed in tools/bin. Run scripts/setup-windows-tools.ps1.", tools.allReady)
        tempDir = Files.createTempDirectory("ffmpeg-studio-it").toFile()
        sample = generateSample(File(tempDir, "sample.mp4"))
        assertTrue(sample.isFile && sample.length() > 10_000, "Sample video was not generated")
    }

    @After
    fun tearDown() {
        if (::tempDir.isInitialized) tempDir.deleteRecursively()
    }

    private fun generateSample(target: File): File {
        val ffmpeg = tools.ffmpeg!!.path
        val process = ProcessBuilder(
            ffmpeg, "-hide_banner", "-loglevel", "error", "-y",
            "-f", "lavfi", "-i", "testsrc2=size=320x240:rate=24",
            "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=44100",
            "-t", "1.5",
            "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-shortest",
            target.absolutePath,
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "Generating the sample timed out")
        assertEquals(0, process.exitValue(), "Generating the sample failed: $output")
        return target
    }

    private fun ffprobeValue(path: String, vararg args: String): String {
        val process = ProcessBuilder(listOf(tools.ffprobe!!.path, "-v", "error") + args + path)
            .redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().use { it.readText() }.trim()
        assertTrue(process.waitFor(20, TimeUnit.SECONDS))
        return text
    }

    @Test
    fun inspectToolsFindsRepoBinariesAndVersions() {
        assertTrue(tools.ffmpegReady && tools.ytDlpReady)
        assertNotNull(tools.ffprobe)
        assertTrue(tools.ffmpeg!!.path.endsWith("ffmpeg.exe", ignoreCase = true), tools.ffmpeg!!.path)
        assertTrue(tools.ffmpeg!!.version.startsWith("ffmpeg version"), tools.ffmpeg!!.version)
        assertTrue(tools.ytDlp!!.path.endsWith("yt-dlp.exe", ignoreCase = true), tools.ytDlp!!.path)
        assertTrue(Regex("""\d{4}\.\d{2}\.\d{2}""").containsMatchIn(tools.ytDlp!!.version), tools.ytDlp!!.version)
        assertTrue(tools.bundled, "Tools inside tools/bin should be reported as bundled")
    }

    @Test
    fun probeDurationReadsTheGeneratedSample() = runBlocking {
        val duration = engine.probeDuration(sample.absolutePath)
        assertNotNull(duration)
        assertTrue(duration in 1.3..1.7, "Expected about 1.5 seconds, got $duration")
    }

    @Test
    fun ffmpegConvertsSampleWithFiltersAndReportsProgress() = runBlocking {
        val output = File(tempDir, "converted file.mp4")
        val spec = FfmpegSpec(
            input = sample.absolutePath,
            outputDir = tempDir.absolutePath,
            outputName = "converted file",
            container = "mp4",
            videoMode = VideoMode.ENCODE,
            videoCodec = "libx264",
            quality = 28,
            preset = "ultrafast",
            resolution = ResolutionMode.P360,
            fpsMode = FpsMode.SET,
            fps = "15",
            audioMode = com.praveen.ffmpegstudio.core.AudioMode.ENCODE,
            audioCodec = "aac",
            audioBitrate = "96k",
            startTime = "0.2",
            duration = "1",
        )
        val args = FfmpegCommands.buildArgs(spec, sample.absolutePath, output.absolutePath)
        val lines = CopyOnWriteArrayList<String>()
        val progress = CopyOnWriteArrayList<Pair<Float?, String>>()
        val result = engine.executeFfmpeg(
            jobId = "it-convert",
            args = args,
            durationSeconds = 1.0,
            onLine = { lines += it },
            onProgress = { fraction, text -> progress += fraction to text },
        )

        assertEquals(0, result.exitCode, "FFmpeg failed: ${result.error}\n${lines.takeLast(12).joinToString("\n")}")
        assertEquals(listOf(output.absolutePath), result.savedPaths)
        assertTrue(output.isFile && output.length() > 5_000, "Converted file is missing or too small")
        val dims = ffprobeValue(output.absolutePath, "-select_streams", "v:0", "-show_entries", "stream=width,height", "-of", "csv=p=0")
        assertEquals("480,360", dims, "Expected 360p landscape output")
        val audio = ffprobeValue(output.absolutePath, "-select_streams", "a:0", "-show_entries", "stream=codec_name", "-of", "csv=p=0")
        assertEquals("aac", audio)
        val duration = engine.probeDuration(output.absolutePath)
        assertNotNull(duration)
        assertTrue(duration in 0.8..1.3, "Expected about 1 second after trimming, got $duration")
        assertTrue(lines.size >= 5, "Expected FFmpeg output lines, got ${lines.size}")
        assertTrue(progress.any { it.first != null }, "Expected numeric progress updates, got $progress")
        assertTrue(progress.any { it.second.contains("/") }, "Expected progress text with a total, got ${progress.map { it.second }}")
    }

    @Test
    fun ffmpegFailureReturnsTheToolError() = runBlocking {
        val output = File(tempDir, "broken.mp4").absolutePath
        val result = engine.executeFfmpeg(
            jobId = "it-fail",
            args = listOf("-hide_banner", "-nostdin", "-y", "-i", sample.absolutePath, "-c:v", "not_a_real_encoder_xyz", output),
            durationSeconds = 1.5,
            onLine = {},
            onProgress = { _, _ -> },
        )
        assertFalse(result.exitCode == 0)
        val error = result.error.orEmpty()
        assertTrue(error.contains("not_a_real_encoder_xyz", ignoreCase = true) || error.contains("encoder", ignoreCase = true), "Unexpected error: $error")
        assertTrue(result.savedPaths.isEmpty())
        assertFalse(File(output).isFile && File(output).length() > 0)
    }

    @Test
    fun cancelStopsARunningFfmpegJob() = runBlocking {
        val output = File(tempDir, "cancel.mp4").absolutePath
        val args = listOf(
            "-hide_banner", "-nostdin", "-y", "-re",
            "-f", "lavfi", "-i", "testsrc2=size=640x360:rate=30:duration=30",
            "-c:v", "libx264", "-preset", "ultrafast", "-an",
            output,
        )
        var sawProgress = false
        val job = async(Dispatchers.IO) {
            engine.executeFfmpeg(
                jobId = "it-cancel",
                args = args,
                durationSeconds = 30.0,
                onLine = {},
                onProgress = { _, _ -> sawProgress = true },
            )
        }
        withTimeout(12_000) {
            while (!sawProgress) delay(100)
        }
        assertTrue(engine.cancel("it-cancel"), "cancel() should find the running process")
        val result = withTimeout(12_000) { job.await() }
        assertFalse(result.exitCode == 0)
        assertEquals("Cancelled", result.error)
        assertFalse(engine.cancel("it-cancel"), "A finished process should no longer be cancellable")
    }

    @Test
    fun ytDlpDownloadsFromLoopbackServerAndTracksTheSavedFile() = runBlocking {
        withMediaServer { port ->
            val outDir = File(tempDir, "downloads with space").apply { mkdirs() }
            val spec = YtDlpSpec(
                url = "http://127.0.0.1:$port/sample.mp4",
                mode = DownloadMode.VIDEO_AUDIO,
                quality = "best",
                mergeContainer = "mp4",
                outputDir = outDir.absolutePath,
                outputTemplate = "clip.%(ext)s",
                concurrentFragments = 2,
                retries = 2,
            )
            val lines = CopyOnWriteArrayList<String>()
            val progress = CopyOnWriteArrayList<String>()
            val result = engine.executeYtDlp(
                jobId = "it-ytdlp",
                args = YtDlpCommands.buildArgs(spec),
                onLine = { lines += it },
                onProgress = { _, text -> progress += text },
            )
            assertEquals(0, result.exitCode, "yt-dlp failed: ${result.error}\n${lines.joinToString("\n")}")
            val saved = File(outDir, "clip.mp4")
            assertTrue(saved.isFile, "Expected clip.mp4 in $outDir. Log:\n${lines.joinToString("\n")}")
            assertEquals(sample.length(), saved.length())
            assertTrue(
                result.savedPaths.any { File(it).absolutePath.equals(saved.absolutePath, ignoreCase = true) },
                "Saved paths should contain ${saved.absolutePath}, got ${result.savedPaths}",
            )
            assertTrue(lines.any { it.contains("clip.mp4") }, "Log should mention the destination file")
            assertTrue(progress.isNotEmpty(), "Expected yt-dlp progress updates")
        }
    }

    @Test
    fun fetchInfoReadsLoopbackMediaMetadata() = runBlocking {
        withMediaServer { port ->
            val info = engine.fetchInfo("http://127.0.0.1:$port/sample.mp4", "it-info")
            assertTrue(info.title.isNotBlank(), "Title should not be blank")
            assertTrue(info.id.isNotBlank(), "Id should not be blank")
            assertTrue(info.formats.isNotEmpty(), "Expected at least one downloadable format")
        }
    }

    private suspend fun withMediaServer(block: suspend (Int) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/sample.mp4") { exchange ->
            exchange.responseHeaders.add("Content-Type", "video/mp4")
            if (exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
                exchange.responseHeaders.add("Content-Length", sample.length().toString())
                exchange.sendResponseHeaders(200, -1)
                exchange.close()
                return@createContext
            }
            val bytes = sample.readBytes()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            block(server.address.port)
        } finally {
            server.stop(0)
        }
    }
}
