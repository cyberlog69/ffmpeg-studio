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
import com.yausername.ffmpeg.FFmpeg
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class AndroidEngine(context: Context) : Engine {
    private val appContext: Context = context.applicationContext
    override val platformName: String = "Android"
    override val supportsDynamicColor: Boolean = true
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

    override fun writeTextFile(actualPath: String, content: String) {
        try {
            val file = File(actualPath)
            file.parentFile?.mkdirs()
            file.writeText(content)
        } catch (t: Throwable) {
            throw EngineException("Could not write ${displayNameFor(actualPath)}: ${t.message ?: t.javaClass.simpleName}", t)
        }
    }

    override fun deleteFile(actualPath: String) {
        runCatching { File(actualPath).delete() }
    }

    override fun listOutputs(dir: String, prefix: String, extension: String): List<String> {
        val folder = File(resolvePath(dir).ifBlank { defaultOutputDir() })
        val files = folder.listFiles() ?: return emptyList()
        return files
            .filter { it.isFile }
            .map { it.name }
            .filter { name ->
                name.startsWith(prefix) &&
                    name.endsWith(extension) &&
                    name.length > prefix.length + extension.length &&
                    name.substring(prefix.length, name.length - extension.length).all { it.isDigit() }
            }
            .map { File(folder, it).absolutePath }
            .sorted()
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

    /**
     * Versioned library names (.so.1/.so.3) cannot be shipped through jniLibs, so the
     * bundled copies use plain names there and are renamed when copied beside the
     * extracted ffmpeg libraries.
     */
    private val bundledRuntimeLibs = listOf(
        "libcxx_shared_bundled.so" to "libc++_shared.so",
        "libcrypto_bundled.so" to "libcrypto.so.3",
        "libexpat_bundled.so" to "libexpat.so.1",
        "libandroid_posix_semaphore_bundled.so" to "libandroid-posix-semaphore.so",
        "libandroid_support_bundled.so" to "libandroid-support.so",
    )

    @Synchronized
    private fun ensureFfmpeg() {
        FFmpeg.init(appContext)
        installBundledRuntimeLibs()
    }

    /**
     * The youtubedl-android ffmpeg package does not ship every library its binaries
     * link against (libc++_shared.so, libcrypto.so.3, libexpat.so.1). The APK packages
     * them per ABI as jniLibs; copy them beside the extracted ffmpeg libraries so the
     * dynamic linker finds them.
     */
    private fun installBundledRuntimeLibs() {
        val libsDir = ffmpegLibsDir()
        if (!libsDir.isDirectory && !libsDir.mkdirs()) return
        val marker = File(libsDir, ".runtime-libs")
        val stamp = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).lastUpdateTime.toString()
        }.getOrDefault("")
        val installed = stamp.isNotBlank() &&
            marker.isFile &&
            marker.readText().trim() == stamp &&
            bundledRuntimeLibs.all { (_, targetName) -> File(libsDir, targetName).isFile }
        if (installed) return

        for ((packagedName, targetName) in bundledRuntimeLibs) {
            val source = File(nativeDir(), packagedName)
            if (!source.isFile) continue
            val target = File(libsDir, targetName)
            val temp = File(libsDir, "$targetName.tmp")
            runCatching {
                source.inputStream().use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                target.setExecutable(true, false)
            }
        }
        if (bundledRuntimeLibs.all { (_, targetName) -> File(libsDir, targetName).isFile }) {
            runCatching { marker.writeText(stamp) }
        }
    }

    private fun applyBinaryEnvironment(builder: ProcessBuilder) {
        val existing = System.getenv("LD_LIBRARY_PATH").orEmpty()
        val libPath = listOf(
            nativeDir().absolutePath,
            ffmpegLibsDir().absolutePath,
            existing
        )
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

        return ToolStatus(
            ffmpeg = ffmpeg,
            ffprobe = ffprobe,
            loading = false,
            error = errors.takeIf { it.isNotEmpty() }?.joinToString(" "),
            canInstall = false,
            bundled = true,
        )
    }

    override suspend fun installTools(onLine: (String) -> Unit): ToolStatus =
        throw EngineException("FFmpeg is bundled with the Android app and updates with app releases.")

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

    override fun cancel(jobId: String): Boolean {
        val direct = directProcesses[jobId] ?: return false
        cancelledJobs.add(jobId)
        direct.destroyForcibly()
        return true
    }
}
