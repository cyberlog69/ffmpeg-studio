package com.praveen.ffmpegstudio

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.praveen.ffmpegstudio.core.Engine
import com.praveen.ffmpegstudio.core.EngineException
import com.praveen.ffmpegstudio.core.EngineResult
import com.praveen.ffmpegstudio.core.FfmpegProgressParser
import com.praveen.ffmpegstudio.core.LineAccumulator
import com.praveen.ffmpegstudio.core.OutputTarget
import com.praveen.ffmpegstudio.core.PickedFile
import com.praveen.ffmpegstudio.core.ToolInfo
import com.praveen.ffmpegstudio.core.ToolStatus
import com.praveen.ffmpegstudio.core.VideoFormatInfo
import com.praveen.ffmpegstudio.core.VideoInfo
import com.praveen.ffmpegstudio.core.YtDlpOutputTracker
import com.praveen.ffmpegstudio.core.YtDlpProgressParser
import com.praveen.ffmpegstudio.core.formatBytes
import com.praveen.ffmpegstudio.core.trimNumber
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoFormat
import com.yausername.youtubedl_android.mapper.VideoInfo as MapperVideoInfo
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class AndroidEngine(context: Context) : Engine {
    private val appContext: Context = context.applicationContext
    override val platformName: String = "Android"
    override val supportsDynamicColor: Boolean = true
    override val supportsBrowserCookies: Boolean = false
    override val supportsDirectoryPicker: Boolean = false
    override val supportsToolInstall: Boolean = false
    override val defaultOutputLabel: String = "App storage"

    private val directProcesses = ConcurrentHashMap<String, Process>()
    private val cancelledJobs = ConcurrentHashMap.newKeySet<String>()

    // ------------------------------------------------------------ paths and targets

    private fun externalRoot(): File? = appContext.getExternalFilesDir(null)

    override fun defaultOutputDir(): String {
        val root = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(appContext.filesDir, "media")
        return File(root, "FFmpegStudio").absolutePath
    }

    override fun resolvePath(displayPath: String): String = displayPath.trim().removeSurrounding("\"")

    override fun resolveFilePath(path: String): String = resolvePath(path)

    override fun displayNameFor(path: String): String {
        val file = File(path)
        val root = externalRoot()
        if (root != null) {
            val rootPath = root.absolutePath
            if (file.absolutePath.startsWith(rootPath)) {
                val relative = file.absolutePath.removePrefix(rootPath).trimStart(File.separatorChar).replace(File.separatorChar, '/')
                return "App storage/$relative"
            }
        }
        return "App storage/${file.name}"
    }

    override fun newFfmpegTarget(outputDir: String, fileName: String): OutputTarget {
        val dir = File(resolvePath(outputDir).ifBlank { defaultOutputDir() })
        dir.mkdirs()
        val file = File(dir, fileName).absolutePath
        return OutputTarget(displayPath = displayNameFor(file), actualPath = file)
    }

    override fun newYtDlpTarget(outputDir: String): OutputTarget {
        val dir = File(resolvePath(outputDir).ifBlank { defaultOutputDir() })
        dir.mkdirs()
        return OutputTarget(displayPath = displayNameFor(dir.absolutePath), actualPath = dir.absolutePath)
    }

    /** Copies a document picked through the system picker into app cache so FFmpeg can read a real path. */
    fun importUri(uri: Uri): PickedFile {
        val resolver = appContext.contentResolver
        var displayName = "input"
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                }
            }
        }
        val mime = resolver.getType(uri)
        val extension = displayName.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 8 }
            ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            ?: "bin"
        val inbox = File(appContext.cacheDir, "inbox").apply { mkdirs() }
        val target = File(inbox, "item_${System.currentTimeMillis()}.${extension.lowercase()}")
        val input = resolver.openInputStream(uri) ?: throw EngineException("Could not open the selected file.")
        input.use { source -> target.outputStream().use { dest -> source.copyTo(dest) } }
        if (!displayName.contains('.')) displayName = "$displayName.$extension"
        return PickedFile(displayPath = displayName, actualPath = target.absolutePath)
    }

    // ------------------------------------------------------------ bundled tools

    private fun nativeDir(): File = File(appContext.applicationInfo.nativeLibraryDir)

    private fun ffmpegBinary(): File = File(nativeDir(), "libffmpeg.so")

    private fun ffprobeBinary(): File = File(nativeDir(), "libffprobe.so")

    private fun ffmpegLibsDir(): File =
        File(File(appContext.noBackupFilesDir, "youtubedl-android${File.separator}packages${File.separator}ffmpeg"), "usr${File.separator}lib")

    @Synchronized
    private fun ensureFfmpeg() {
        FFmpeg.init(appContext)
    }

    @Synchronized
    private fun ensureYtDlp() {
        YoutubeDL.getInstance().init(appContext)
    }

    private fun applyBinaryEnvironment(builder: ProcessBuilder) {
        val existing = System.getenv("LD_LIBRARY_PATH").orEmpty()
        val libPath = listOf(ffmpegLibsDir().absolutePath, nativeDir().absolutePath, existing)
            .filter { it.isNotBlank() }
            .joinToString(":")
        builder.environment().apply {
            this["LD_LIBRARY_PATH"] = libPath
            this["HOME"] = appContext.filesDir.absolutePath
            this["TMPDIR"] = appContext.cacheDir.absolutePath
        }
    }

    private fun binaryVersion(binary: File, args: List<String>): String? {
        if (!binary.isFile) return null
        return try {
            val process = ProcessBuilder(listOf(binary.absolutePath) + args)
                .apply { applyBinaryEnvironment(this) }
                .redirectErrorStream(true)
                .start()
            if (!process.waitFor(8, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return "version check timed out"
            }
            val text = process.inputStream.bufferedReader().use { it.readText() }
            text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.take(140) ?: "version unknown"
        } catch (t: Throwable) {
            "version check failed"
        }
    }

    override suspend fun inspectTools(): ToolStatus {
        var ffmpeg: ToolInfo? = null
        var ffprobe: ToolInfo? = null
        var ytDlp: ToolInfo? = null
        val errors = mutableListOf<String>()

        val ffmpegInit = runCatching { ensureFfmpeg() }
        if (ffmpegInit.isSuccess) {
            binaryVersion(ffmpegBinary(), listOf("-version"))?.let { version ->
                if (!version.contains("failed") && !version.contains("timed out")) {
                    ffmpeg = ToolInfo(ffmpegBinary().absolutePath, version)
                }
            }
            binaryVersion(ffprobeBinary(), listOf("-version"))?.let { version ->
                if (!version.contains("failed") && !version.contains("timed out")) {
                    ffprobe = ToolInfo(ffprobeBinary().absolutePath, version)
                }
            }
            if (ffmpeg == null) errors += "FFmpeg could not start from the bundled libraries."
        } else {
            errors += "FFmpeg setup failed: ${ffmpegInit.exceptionOrNull()?.message ?: "unknown error"}"
        }

        val ytInit = runCatching { ensureYtDlp() }
        if (ytInit.isSuccess) {
            val version = runCatching { YoutubeDL.getInstance().version(appContext) }.getOrNull()?.takeIf { it.isNotBlank() } ?: "bundled"
            ytDlp = ToolInfo("Bundled yt-dlp", version)
        } else {
            errors += "yt-dlp setup failed: ${ytInit.exceptionOrNull()?.message ?: "unknown error"}"
        }

        return ToolStatus(
            ffmpeg = ffmpeg,
            ffprobe = ffprobe,
            ytDlp = ytDlp,
            loading = false,
            error = errors.takeIf { it.isNotEmpty() }?.joinToString(" "),
            canInstall = false,
            bundled = true,
        )
    }

    override suspend fun installTools(onLine: (String) -> Unit): ToolStatus =
        throw EngineException("FFmpeg and yt-dlp are bundled with the Android app and update with app releases.")

    override suspend fun updateYtDlp(onLine: (String) -> Unit): ToolStatus =
        throw EngineException("yt-dlp updates with app releases on Android.")

    // ------------------------------------------------------------ inspection

    override suspend fun probeDuration(actualInputPath: String): Double? {
        ensureFfmpeg()
        val binary = ffprobeBinary()
        if (!binary.isFile) return null
        return try {
            val process = ProcessBuilder(
                binary.absolutePath, "-v", "error",
                "-show_entries", "format=duration",
                "-of", "default=noprint_wrappers=1:nokey=1",
                actualInputPath,
            ).apply { applyBinaryEnvironment(this) }.redirectErrorStream(true).start()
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
        ensureYtDlp()
        val request = YoutubeDLRequest(url)
        request.addOption("--skip-download")
        request.addOption("--no-playlist")
        val info = try {
            YoutubeDL.getInstance().getInfo(request)
        } catch (t: Throwable) {
            val message = t.message?.takeIf { it.isNotBlank() }
            val lines = message?.lineSequence()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toList().orEmpty()
            val important = lines.firstOrNull { it.contains("ERROR", ignoreCase = true) } ?: lines.lastOrNull()
            throw EngineException((important ?: "yt-dlp could not read this link.").take(700), t)
        }
        return info.toCommon()
    }

    private fun MapperVideoInfo.toCommon(): VideoInfo {
        val mapped = formats.orEmpty().mapNotNull { format -> format.toCommon() }
        val sorted = mapped.sortedWith(
            compareBy<VideoFormatInfo> { if (it.hasVideo) 0 else 1 }
                .thenByDescending { it.height ?: 0 }
                .thenByDescending { it.fps ?: 0.0 }
                .thenByDescending { it.filesize ?: 0L }
        )
        return VideoInfo(
            id = id.orEmpty(),
            title = fulltitle?.takeIf { it.isNotBlank() } ?: title?.takeIf { it.isNotBlank() } ?: "Untitled media",
            uploader = uploader?.takeIf { it.isNotBlank() },
            durationSeconds = duration.takeIf { it > 0 }?.toDouble(),
            thumbnailUrl = thumbnail,
            webpageUrl = webpageUrl,
            extractor = extractorKey?.takeIf { it.isNotBlank() } ?: extractor,
            formats = sorted,
        )
    }

    private fun VideoFormat.toCommon(): VideoFormatInfo? {
        val formatId = formatId?.takeIf { it.isNotBlank() } ?: return null
        return VideoFormatInfo(
            id = formatId,
            ext = ext.orEmpty(),
            width = width.takeIf { it > 0 },
            height = height.takeIf { it > 0 },
            fps = fps.takeIf { it > 0 }?.toDouble(),
            vcodec = vcodec,
            acodec = acodec,
            filesize = fileSize.takeIf { it > 0 } ?: fileSizeApproximate.takeIf { it > 0 },
            note = formatNote,
            tbr = tbr.takeIf { it > 0 }?.toDouble(),
            protocol = null,
        )
    }

    // ------------------------------------------------------------ execution

    override suspend fun executeFfmpeg(
        jobId: String,
        args: List<String>,
        durationSeconds: Double?,
        onLine: (String) -> Unit,
        onProgress: (Float?, String) -> Unit,
    ): EngineResult {
        ensureFfmpeg()
        val binary = ffmpegBinary()
        if (!binary.isFile) return EngineResult(-1, error = "Bundled FFmpeg is missing from this build.")
        val process = try {
            ProcessBuilder(listOf(binary.absolutePath) + args)
                .apply { applyBinaryEnvironment(this) }
                .start()
        } catch (t: Throwable) {
            return EngineResult(-1, error = "Could not start FFmpeg: ${t.message}")
        }
        cancelledJobs.remove(jobId)
        directProcesses[jobId] = process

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

        val outThread = thread(name = "affmpeg-out-$jobId", isDaemon = true) {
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
        val errThread = thread(name = "affmpeg-err-$jobId", isDaemon = true) {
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
        directProcesses.remove(jobId)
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
        ensureYtDlp()
        if (args.isEmpty()) return EngineResult(-1, error = "No yt-dlp arguments were supplied.")
        val url = args.last()
        val options = args.dropLast(1)
        val request = YoutubeDLRequest(url)
        request.addCommands(options)

        val parser = YtDlpProgressParser()
        val tracker = YtDlpOutputTracker()
        val tail = ArrayDeque<String>()

        return try {
            val response = YoutubeDL.getInstance().execute(request, jobId) { percent, _, line ->
                val clean = line.trim()
                if (clean.isNotEmpty()) {
                    onLine(clean)
                    tracker.feed(clean)
                    val update = parser.parse(clean)
                    val fallbackProgress = if (percent > 0f) (percent / 100f).coerceIn(0f, 1f) else null
                    when {
                        update != null -> onProgress(update.progress ?: fallbackProgress, update.text)
                        fallbackProgress != null -> onProgress(fallbackProgress, "${trimNumber(percent.toDouble(), 1)}%")
                    }
                }
            }
            if (response.exitCode == 0) {
                val saved = tracker.paths().filter { File(it).isFile }
                EngineResult(0, savedPaths = saved)
            } else {
                EngineResult(response.exitCode, error = readableError(response.err).ifBlank { "yt-dlp exited with code ${response.exitCode}." })
            }
        } catch (t: Throwable) {
            if (cancelledJobs.remove(jobId)) {
                EngineResult(-1, error = "Cancelled")
            } else if (t.javaClass.simpleName.contains("Cancel", ignoreCase = true)) {
                EngineResult(-1, error = "Cancelled")
            } else {
                val message = readableError(t.message)
                if (message.isNotBlank()) {
                    onLine(message)
                    EngineResult(1, error = message)
                } else {
                    EngineResult(1, error = "yt-dlp failed: ${t.javaClass.simpleName}")
                }
            }
        }
    }

    private fun readableError(text: String?): String {
        val lines = text.orEmpty().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return ""
        val error = lines.firstOrNull { it.contains("ERROR", ignoreCase = true) }
        return (error ?: lines.takeLast(6).joinToString("\n")).take(900)
    }

    override fun cancel(jobId: String): Boolean {
        val direct = directProcesses[jobId]
        if (direct != null) {
            cancelledJobs.add(jobId)
            direct.destroyForcibly()
            return true
        }
        return runCatching { YoutubeDL.getInstance().destroyProcessById(jobId) }.getOrDefault(false)
    }
}
