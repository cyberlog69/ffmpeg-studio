package com.praveen.ffmpegstudio.ui

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.praveen.ffmpegstudio.AndroidEngine
import com.praveen.ffmpegstudio.core.Engine
import com.praveen.ffmpegstudio.core.PickedFile
import java.io.File
import kotlin.concurrent.thread

private class AndroidPlatformActions(
    private val engine: Engine,
    private val appContext: Context,
) : PlatformActions {
    override val allowsManualPaths: Boolean = false
    override val supportsFilePicker: Boolean = true
    override val supportsDirectoryPicker: Boolean = false
    override val supportsRevealInFolder: Boolean = false
    override val supportsExportCopy: Boolean = true

    private val main = Handler(Looper.getMainLooper())

    var openDocumentLauncher: ((Array<String>) -> Unit)? = null
    var createDocumentLauncher: ((String) -> Unit)? = null

    private var pendingKind: PickedFileKind? = null
    private var pendingPicked: ((PickedFile) -> Unit)? = null
    private var pendingPickError: ((String) -> Unit)? = null

    private var exportSource: String? = null
    private var exportName: String = "file"
    private var pendingExportResult: ((Result<String>?) -> Unit)? = null

    override fun pickFile(kind: PickedFileKind, onPicked: (PickedFile?) -> Unit, onError: (String) -> Unit) {
        val launch = openDocumentLauncher
        if (launch == null) {
            onError("The file picker is not ready yet. Try again in a moment.")
            return
        }
        pendingKind = kind
        pendingPicked = onPicked
        pendingPickError = onError
        try {
            launch(kind.mimeTypes.toTypedArray())
        } catch (t: Throwable) {
            clearPendingPick()
            onError("Could not open the file picker: ${t.message ?: "unknown error"}")
        }
    }

    override fun pickDirectory(title: String, startDir: String, onPicked: (PickedFile?) -> Unit, onError: (String) -> Unit) {
        onError("Choosing a folder is not available on Android. Outputs are saved in app storage.")
    }

    override fun revealInFolder(path: String) {
        // Not offered on Android. Outputs are revealed through Export a copy instead.
    }

    override fun exportCopy(sourcePath: String, suggestedName: String, onResult: (Result<String>?) -> Unit) {
        val launch = createDocumentLauncher
        if (launch == null) {
            onResult(Result.failure(IllegalStateException("The Save dialog is not ready yet. Try again in a moment.")))
            return
        }
        if (!File(sourcePath).isFile) {
            onResult(Result.failure(IllegalStateException("The saved file is no longer in app storage.")))
            return
        }
        exportSource = sourcePath
        exportName = suggestedName.ifBlank { "file" }
        pendingExportResult = onResult
        try {
            launch(exportName)
        } catch (t: Throwable) {
            clearPendingExport()
            onResult(Result.failure(t))
        }
    }

    fun onDocumentPicked(uri: Uri?) {
        val kind = pendingKind
        val onPicked = pendingPicked
        val onError = pendingPickError
        clearPendingPick()
        if (uri == null || kind == null || onPicked == null) return
        val androidEngine = engine as? AndroidEngine
        if (androidEngine == null) {
            main.post { onError?.invoke("Importing files is not available with this engine.") }
            return
        }
        thread(isDaemon = true, name = "ffmpeg-studio-import") {
            try {
                val picked = androidEngine.importUri(uri)
                main.post { onPicked(picked) }
            } catch (t: Throwable) {
                main.post { onError?.invoke("Could not import the chosen file: ${t.message ?: "unknown error"}") }
            }
        }
    }

    fun onExportDestination(uri: Uri?) {
        val source = exportSource
        val name = exportName
        val callback = pendingExportResult
        clearPendingExport()
        if (callback == null) return
        if (uri == null || source == null) {
            callback(null)
            return
        }
        thread(isDaemon = true, name = "ffmpeg-studio-export") {
            try {
                val resolver = appContext.contentResolver
                val output = resolver.openOutputStream(uri) ?: throw IllegalStateException("Could not open the chosen destination.")
                File(source).inputStream().use { input ->
                    output.use { stream -> input.copyTo(stream) }
                }
                main.post { callback(Result.success(name)) }
            } catch (t: Throwable) {
                main.post { callback(Result.failure(t)) }
            }
        }
    }

    private fun clearPendingPick() {
        pendingKind = null
        pendingPicked = null
        pendingPickError = null
    }

    private fun clearPendingExport() {
        exportSource = null
        pendingExportResult = null
    }
}

@Composable
actual fun rememberPlatformActions(engine: Engine): PlatformActions {
    val context = LocalContext.current
    val holder = remember(engine) { AndroidPlatformActions(engine, context.applicationContext) }
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        holder.onDocumentPicked(uri)
    }
    val createDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        holder.onExportDestination(uri)
    }
    SideEffect {
        holder.openDocumentLauncher = { mimeTypes -> openDocument.launch(mimeTypes) }
        holder.createDocumentLauncher = { name -> createDocument.launch(name) }
    }
    return holder
}
