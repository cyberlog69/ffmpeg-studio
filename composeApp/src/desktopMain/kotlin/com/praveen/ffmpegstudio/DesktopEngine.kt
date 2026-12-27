package com.praveen.ffmpegstudio

import com.praveen.ffmpegstudio.core.Engine
import com.praveen.ffmpegstudio.core.EngineException
import com.praveen.ffmpegstudio.core.EngineResult
import com.praveen.ffmpegstudio.core.FfmpegProgressParser
import com.praveen.ffmpegstudio.core.LineAccumulator
import com.praveen.ffmpegstudio.core.OutputTarget
import com.praveen.ffmpegstudio.core.PathUtil
import com.praveen.ffmpegstudio.core.ToolInfo
import com.praveen.ffmpegstudio.core.ToolStatus
import com.praveen.ffmpegstudio.core.VideoInfo
import com.praveen.ffmpegstudio.core.YtDlpOutputTracker
import com.praveen.ffmpegstudio.core.YtDlpProgressParser
import com.praveen.ffmpegstudio.core.parseLookupJson
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlin.concurrent.thread

class DesktopEngine : Engine {
    override val platformName: String = "Windows"
    override val supportsDynamicColor: Boolean = false
    override val supportsBrowserCookies: Boolean = true
    override val supportsDirectoryPicker: Boolean = true
    override val supportsToolInstall: Boolean = true
    override val defaultOutputLabel: String = "Videos/FFmpegStudio"

    private val processes = ConcurrentHashMap<String, Process>()
    private val cancelledJobs = ConcurrentHashMap.newKeySet<String>()

    // ------------------------------------------------------------ paths and targets

    override fun defaultOutputDir(): String =
        File(System.getProperty("user.home"), "Videos${File.separator}FFmpegStudio").absolutePath

    override fun resolvePath(displayPath: String): String {
        var value = displayPath.trim().removeSurrounding("\"").trim()
        if (value == "~") value = System.getProperty("user.home")
        if (value.startsWith("~/") || value.startsWith("~\\")) {
            value = File(System.getProperty("user.home"), value.substring(2)).absolutePath
        }
        return value
    }

    override fun resolveFilePath(path: String): String = resolvePath(path)

    override fun displayNameFor(path: String): String = path

    override fun newFfmpegTarget(outputDir: String, fileName: String): OutputTarget {
        val dir = File(resolvePath(outputDir).ifBlank { defaultOutputDir() })
        dir.mkdirs()
        val file = File(dir, fileName).absolutePath
        return OutputTarget(displayPath = file, actualPath = file)
    }

    override fun newYtDlpTarget(outputDir: String): OutputTarget {
        val dir = File(resolvePath(outputDir).ifBlank { defaultOutputDir() })
        dir.mkdirs()
        return OutputTarget(displayPath = dir.absolutePath, actualPath = dir.absolutePath)
    }

    // ------------------------------------------------------------ tools

    private fun toolsDirs(): List<File> {
        val dirs = mutableListOf<File>()
        System.getenv("FFMPEG_STUDIO_TOOLS_DIR")?.takeIf { it.isNotBlank() }?.let { dirs += File(it) }
        System.getProperty("ffmpeg.studio.tools.dir")?.takeIf { it.isNotBlank() }?.let { dirs += File(it) }
        System.getProperty("ffmpeg.studio.root")?.takeIf { it.isNotBlank() }?.let { dirs += File(it, "tools${File.separator}bin") }
        dirs += File(System.getProperty("user.dir"), "tools${File.separator}bin")
        // `gradlew :composeApp:run` starts inside the module folder, while the repo tools live at the root.
        System.getProperty("user.dir")?.let { cwd -> File(cwd).parentFile?.let { dirs += File(it, "tools${File.separator}bin") } }
        dirs += localToolsDir()
        return dirs.distinctBy { it.absolutePath.lowercase() }
    }

    private fun localToolsDir(): File {
        val localAppData = System.getenv("LOCALAPPDATA")
        return if (!localAppData.isNullOrBlank()) File(localAppData, "FFmpegStudio${File.separator}tools")
        else File(System.getProperty("user.home"), ".local${File.separator}share${File.separator}FFmpegStudio${File.separator}tools")
    }

    private fun installDir(): File {
        System.getenv("FFMPEG_STUDIO_TOOLS_DIR")?.takeIf { it.isNotBlank() }?.let { return File(it) }
        System.getProperty("ffmpeg.studio.tools.dir")?.takeIf { it.isNotBlank() }?.let { return File(it) }
        return localToolsDir()
    }

    private fun exeName(name: String): String =
        if (System.getProperty("os.name").lowercase().contains("win")) "$name.exe" else name

    private fun findTool(name: String): File? {
        val exe = exeName(name)
        for (dir in toolsDirs()) {
            val candidate = File(dir, exe)
            if (candidate.isFile) return candidate
        }
        val path = System.getenv("PATH").orEmpty()
        for (part in path.split(File.pathSeparator)) {
            if (part.isBlank()) continue
            val candidate = File(part, exe)
            if (candidate.isFile) return candidate
        }
        return null
    }

    private fun isInsideToolsDir(file: File): Boolean =
        toolsDirs().any { file.absolutePath.lowercase().startsWith(it.absolutePath.lowercase()) }

    private fun versionOf(exe: File, vararg args: String): String {
        return try {
            val process = ProcessBuilder(listOf(exe.absolutePath) + args).redirectErrorStream(true).start()
            if (!process.waitFor(8, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return "version check timed out"
            }
            val text = process.inputStream.bufferedReader().use { it.readText() }
            val line = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: "version unknown"
            line.take(140)
        } catch (t: Throwable) {
            "version check failed"
        }
    }

    override suspend fun inspectTools(): ToolStatus {
        val ffmpeg = findTool("ffmpeg")
        val ffprobe = findTool("ffprobe")
        val ytDlp = findTool("yt-dlp")
        val ffmpegInfo = ffmpeg?.let { ToolInfo(it.absolutePath, versionOf(it, "-version")) }
        val ffprobeInfo = ffprobe?.let { ToolInfo(it.absolutePath, versionOf(it, "-version")) }
        val ytInfo = ytDlp?.let { ToolInfo(it.absolutePath, versionOf(it, "--version")) }
        val bundled = listOfNotNull(ffmpeg, ffprobe, ytDlp).all { isInsideToolsDir(it) }
        return ToolStatus(
            ffmpeg = ffmpegInfo,
            ffprobe = ffprobeInfo,
            ytDlp = ytInfo,
            loading = false,
            error = null,
            canInstall = true,
            bundled = bundled,
        )
    }

    override suspend fun installTools(onLine: (String) -> Unit): ToolStatus {
        val dir = installDir()
        if (!dir.exists() && !dir.mkdirs()) {
            throw EngineException("Could not create the tools folder at ${dir.absolutePath}.")
        }
        val stamp = System.currentTimeMillis()
        val ffmpegZip = File(dir, "ffmpeg-download-$stamp.zip")
        val ytDlpTemp = File(dir, "yt-dlp-download-$stamp.exe")

        try {
            onLine("Looking up the current FFmpeg essentials build...")
            val ffmpegUrl = resolveFfmpegUrl(onLine)
            onLine("Downloading FFmpeg essentials...")
            downloadToFile(ffmpegUrl, ffmpegZip, onLine)
            onLine("Extracting ffmpeg.exe and ffprobe.exe...")
            extractFfmpeg(ffmpegZip, dir, onLine)
            ffmpegZip.delete()

            onLine("Downloading yt-dlp...")
            downloadToFile(YTDLP_URL, ytDlpTemp, onLine)
            replaceFile(ytDlpTemp, File(dir, exeName("yt-dlp")))
            onLine("Tools installed.")
            return inspectTools()
        } catch (t: Throwable) {
            ffmpegZip.delete()
            ytDlpTemp.delete()
            if (t is EngineException) throw t
            throw EngineException(t.message ?: "Installing tools failed.", t)
        }
    }

    override suspend fun updateYtDlp(onLine: (String) -> Unit): ToolStatus {
        val target = findTool("yt-dlp")?.takeIf { isInsideToolsDir(it) } ?: File(installDir(), exeName("yt-dlp"))
        val parent = target.parentFile ?: installDir()
        if (!parent.exists() && !parent.mkdirs()) {
            throw EngineException("Could not create the tools folder at ${parent.absolutePath}.")
        }
        val temp = File(parent, "yt-dlp-update-${System.currentTimeMillis()}.exe")
        try {
            onLine("Downloading the latest yt-dlp release...")
            downloadToFile(YTDLP_URL, temp, onLine)
            replaceFile(temp, target)
            onLine("yt-dlp updated.")
            return inspectTools()
        } catch (t: Throwable) {
            temp.delete()
            if (t is EngineException) throw t
            throw EngineException(t.message ?: "Updating yt-dlp failed.", t)
        }
    }

    private fun resolveFfmpegUrl(onLine: (String) -> Unit): String {
        return try {
            val body = httpGetText("https://api.github.com/repos/GyanD/codexffmpeg/releases/latest")
            val match = Regex(""""browser_download_url"\s*:\s*"([^"]*essentials_build\.zip)"""").find(body)
            if (match != null) match.groupValues[1] else FALLBACK_FFMPEG_URL
        } catch (t: Throwable) {
            onLine("Release lookup failed, using the known FFmpeg build.")
            FALLBACK_FFMPEG_URL
        }
    }

    private fun httpGetText(url: String): String {
        var current = URI(url).toURL()
        var redirects = 0
        while (true) {
            val connection = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "FFmpegStudio/1.0")
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || ++redirects > 8) throw EngineException("Too many redirects while looking up FFmpeg.")
                current = current.toURI().resolve(location).toURL()
                continue
            }
            try {
                if (code !in 200..299) throw EngineException("Release lookup failed with HTTP $code.")
                return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun downloadToFile(url: String, target: File, onLine: (String) -> Unit) {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        var current = URI(url).toURL()
        var redirects = 0
        while (true) {
            val connection = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = 25_000
                readTimeout = 60_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "FFmpegStudio/1.0")
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || ++redirects > 8) throw EngineException("Too many redirects while downloading.")
                current = current.toURI().resolve(location).toURL()
                continue
            }
            if (code !in 200..299) {
                connection.disconnect()
                throw EngineException("Download failed with HTTP $code. Check your connection and try again.")
            }
            try {
                val total = connection.contentLengthLong
                var downloaded = 0L
                var lastReport = 0L
                connection.inputStream.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReport > 350) {
                                lastReport = now
                                val downloadedMb = downloaded / (1024.0 * 1024.0)
                                val text = if (total > 0) {
                                    val totalMb = total / (1024.0 * 1024.0)
                                    val percent = (downloaded * 100 / total).coerceIn(0, 100)
                                    "${target.name.substringBefore("-download").substringBefore("-update")}: ${trimSize(downloadedMb)} of ${trimSize(totalMb)} MB ($percent%)"
                                } else {
                                    "${target.name.substringBefore("-download").substringBefore("-update")}: ${trimSize(downloadedMb)} MB"
                                }
                                onLine(text)
                            }
                        }
                    }
                }
                if (total > 0 && downloaded != total) {
                    throw EngineException("The download ended early. Check your connection and try again.")
                }
                onLine("Downloaded ${trimSize(downloaded / (1024.0 * 1024.0))} MB.")
            } finally {
                connection.disconnect()
            }
            return
        }
    }

    private fun trimSize(value: Double): String {
        val rounded = kotlin.math.round(value * 10.0) / 10.0
        return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
    }

    private fun extractFfmpeg(zipFile: File, dir: File, onLine: (String) -> Unit) {
        var foundFfmpeg = false
        var foundProbe = false
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val normalized = entry.name.replace('\\', '/')
                val lower = normalized.lowercase()
                val targetName = when {
                    lower.endsWith("/bin/ffmpeg.exe") || lower == "ffmpeg.exe" -> "ffmpeg.exe"
                    lower.endsWith("/bin/ffprobe.exe") || lower == "ffprobe.exe" -> "ffprobe.exe"
                    else -> null
                } ?: continue
                val temp = File(dir, "$targetName.tmp-${System.currentTimeMillis()}")
                zip.getInputStream(entry).use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
                replaceFile(temp, File(dir, targetName))
                if (targetName == "ffmpeg.exe") foundFfmpeg = true else foundProbe = true
                onLine("Extracted $targetName.")
            }
        }
        if (!foundFfmpeg || !foundProbe) {
            throw EngineException("The FFmpeg archive did not contain ffmpeg.exe and ffprobe.exe.")
        }
    }

    private fun replaceFile(source: File, target: File) {
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (t: Throwable) {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    // ------------------------------------------------------------ inspection

    override suspend fun probeDuration(actualInputPath: String): Double? {
        val ffprobe = findTool("ffprobe") ?: return null
        val process = try {
            ProcessBuilder(
                ffprobe.absolutePath, "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                actualInputPath,
            ).redirectErrorStream(true).start()
        } catch (t: Throwable) {
            return null
        }
        return try {
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return null
            }
            val text = process.inputStream.bufferedReader().use { it.readText() }
            text.lineSequence().map { it.trim() }.firstNotNullOfOrNull { it.toDoubleOrNull() }?.takeIf { it > 0.0 }
        } catch (t: Throwable) {
            null
        }
    }

    override suspend fun fetchInfo(url: String, jobId: String): VideoInfo {
        val ytDlp = findTool("yt-dlp") ?: throw EngineException("yt-dlp is not installed. Open Settings to install it.")
        val process = try {
            ProcessBuilder(
                ytDlp.absolutePath,
                "--dump-single-json",
                "--skip-download",
                "--no-playlist",
                url,
            ).apply {
                environment()["PYTHONIOENCODING"] = "utf-8"
                environment()["PYTHONUTF8"] = "1"
            }.start()
        } catch (t: Throwable) {
            throw EngineException("Could not start yt-dlp at ${ytDlp.absolutePath}.", t)
        }
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        val outThread = thread(name = "yt-dlp-info-out", isDaemon = true) {
            process.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach { stdout.appendLine(it) } }
        }
        val errThread = thread(name = "yt-dlp-info-err", isDaemon = true) {
            process.errorStream.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach { stderr.appendLine(it) } }
        }
        val finished = try {
            process.waitFor(90, TimeUnit.SECONDS)
        } catch (t: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw EngineException("Reading the link was interrupted.", t)
        }
        if (!finished) {
            process.destroyForcibly()
            throw EngineException("yt-dlp took too long to read this link.")
        }
        outThread.join(3000)
        errThread.join(3000)
        val code = process.exitValue()
        if (code != 0) throw EngineException(readableError(stderr.toString(), "yt-dlp could not read this link."))
        val text = stdout.toString().trim()
        if (text.isEmpty()) throw EngineException("yt-dlp returned no media information for this link.")
        return parseLookupJson(text)
    }

    private fun readableError(stderr: String, fallback: String): String {
        val lines = stderr.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return fallback
        val error = lines.firstOrNull { it.contains("ERROR", ignoreCase = true) }
        return (error ?: lines.takeLast(5).joinToString("\n")).take(900)
    }

    // ------------------------------------------------------------ execution

    override suspend fun executeFfmpeg(
        jobId: String,
        args: List<String>,
        durationSeconds: Double?,
        onLine: (String) -> Unit,
        onProgress: (Float?, String) -> Unit,
    ): EngineResult {
        val ffmpeg = findTool("ffmpeg") ?: return EngineResult(-1, error = "FFmpeg is not installed. Open Settings to install it.")
        val process = try {
            ProcessBuilder(listOf(ffmpeg.absolutePath) + args)
                .apply { environment()["AV_LOG_FORCE_NOCOLOR"] = "1" }
                .start()
        } catch (t: Throwable) {
            return EngineResult(-1, error = "Could not start FFmpeg at ${ffmpeg.absolutePath}: ${t.message}")
        }
        cancelledJobs.remove(jobId)
        processes[jobId] = process

        val parser = FfmpegProgressParser(durationSeconds)
        val tail = ArrayDeque<String>()
        fun remember(line: String) {
            if (line.isBlank()) return
            if (line.contains("frame=") && line.contains("time=")) return
            synchronized(tail) {
                tail.addLast(line)
                while (tail.size > 8) tail.removeFirst()
            }
        }

        val outThread = thread(name = "ffmpeg-out-$jobId", isDaemon = true) {
            val acc = LineAccumulator { line -> onLine(line); remember(line) }
            process.inputStream.reader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(2048)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    acc.feed(String(buffer, 0, read))
                }
            }
            acc.finish()
        }
        val errThread = thread(name = "ffmpeg-err-$jobId", isDaemon = true) {
            val acc = LineAccumulator { line ->
                onLine(line)
                remember(line)
                parser.parse(line)?.let { onProgress(it.progress, it.text) }
            }
            process.errorStream.reader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(2048)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    acc.feed(String(buffer, 0, read))
                }
            }
            acc.finish()
        }
        val code = try {
            process.waitFor()
        } catch (t: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            -1
        }
        outThread.join(3000)
        errThread.join(3000)
        processes.remove(jobId)
        val wasCancelled = cancelledJobs.remove(jobId) == true
        if (wasCancelled) return EngineResult(-1, error = "Cancelled")

        return if (code == 0) {
            EngineResult(0, savedPaths = listOf(args.last()))
        } else {
            val message = synchronized(tail) { tail.toList() }.takeLast(6).joinToString("\n")
                .ifBlank { "FFmpeg exited with code $code." }
            EngineResult(code, error = message)
        }
    }

    override suspend fun executeYtDlp(
        jobId: String,
        args: List<String>,
        onLine: (String) -> Unit,
        onProgress: (Float?, String) -> Unit,
    ): EngineResult {
        val ytDlp = findTool("yt-dlp") ?: return EngineResult(-1, error = "yt-dlp is not installed. Open Settings to install it.")
        val process = try {
            ProcessBuilder(listOf(ytDlp.absolutePath) + args)
                .apply {
                    environment()["PYTHONIOENCODING"] = "utf-8"
                    environment()["PYTHONUTF8"] = "1"
                }
                .start()
        } catch (t: Throwable) {
            return EngineResult(-1, error = "Could not start yt-dlp at ${ytDlp.absolutePath}: ${t.message}")
        }
        cancelledJobs.remove(jobId)
        processes[jobId] = process

        val parser = YtDlpProgressParser()
        val tracker = YtDlpOutputTracker()
        val tail = ArrayDeque<String>()
        fun handle(line: String) {
            onLine(line)
            tracker.feed(line)
            parser.parse(line)?.let { onProgress(it.progress, it.text) }
            if (line.isNotBlank()) {
                synchronized(tail) {
                    tail.addLast(line)
                    while (tail.size > 10) tail.removeFirst()
                }
            }
        }

        val outThread = thread(name = "yt-dlp-out-$jobId", isDaemon = true) {
            val acc = LineAccumulator(::handle)
            process.inputStream.reader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(2048)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    acc.feed(String(buffer, 0, read))
                }
            }
            acc.finish()
        }
        val errThread = thread(name = "yt-dlp-err-$jobId", isDaemon = true) {
            val acc = LineAccumulator(::handle)
            process.errorStream.reader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(2048)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    acc.feed(String(buffer, 0, read))
                }
            }
            acc.finish()
        }
        val code = try {
            process.waitFor()
        } catch (t: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            -1
        }
        outThread.join(3000)
        errThread.join(3000)
        processes.remove(jobId)
        val wasCancelled = cancelledJobs.remove(jobId) == true
        if (wasCancelled) return EngineResult(-1, error = "Cancelled")

        return if (code == 0) {
            val saved = tracker.paths().filter { File(it).isFile }
            EngineResult(0, savedPaths = saved)
        } else {
            val lines = synchronized(tail) { tail.toList() }
            val error = lines.firstOrNull { it.contains("ERROR", ignoreCase = true) }
                ?: lines.takeLast(6).joinToString("\n").ifBlank { "yt-dlp exited with code $code." }
            EngineResult(code, error = error.take(900))
        }
    }

    override fun cancel(jobId: String): Boolean {
        val process = processes[jobId] ?: return false
        cancelledJobs.add(jobId)
        try {
            process.toHandle().descendants().forEach { it.destroyForcibly() }
        } catch (_: Throwable) {
            // Descendant enumeration is best effort; the parent is killed below.
        }
        process.destroyForcibly()
        return true
    }

    companion object {
        private const val YTDLP_URL = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe"
        private const val FALLBACK_FFMPEG_URL = "https://github.com/GyanD/codexffmpeg/releases/download/9.1/ffmpeg-9.1-essentials_build.zip"
    }
}
