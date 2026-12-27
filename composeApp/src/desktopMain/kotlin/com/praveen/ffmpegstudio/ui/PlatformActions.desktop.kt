package com.praveen.ffmpegstudio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.praveen.ffmpegstudio.core.Engine
import com.praveen.ffmpegstudio.core.PickedFile
import java.awt.Desktop
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.concurrent.thread

private class DesktopPlatformActions(private val engine: Engine) : PlatformActions {
    override val allowsManualPaths: Boolean = true
    override val supportsFilePicker: Boolean = true
    override val supportsDirectoryPicker: Boolean = true
    override val supportsRevealInFolder: Boolean = true
    override val supportsExportCopy: Boolean = false

    override fun pickFile(kind: PickedFileKind, onPicked: (PickedFile?) -> Unit, onError: (String) -> Unit) {
        SwingUtilities.invokeLater {
            try {
                val chooser = JFileChooser()
                chooser.dialogTitle = "Choose a ${kind.label.lowercase()}"
                chooser.fileSelectionMode = JFileChooser.FILES_ONLY
                chooser.isMultiSelectionEnabled = false
                chooser.isAcceptAllFileFilterUsed = true
                chooser.fileFilter = FileNameExtensionFilter(
                    "${kind.label}s (${kind.extensions.joinToString(", ") { ".$it" }})",
                    *kind.extensions.toTypedArray(),
                )
                chooser.currentDirectory = startDirectory(kind)
                if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                    val file = chooser.selectedFile
                    if (file != null) onPicked(PickedFile(file.absolutePath, file.absolutePath))
                }
            } catch (t: Throwable) {
                onError("Could not open the file picker: ${t.message ?: "unknown error"}")
            }
        }
    }

    override fun pickDirectory(title: String, startDir: String, onPicked: (PickedFile?) -> Unit, onError: (String) -> Unit) {
        SwingUtilities.invokeLater {
            try {
                val chooser = JFileChooser()
                chooser.dialogTitle = title
                chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                chooser.isMultiSelectionEnabled = false
                chooser.isAcceptAllFileFilterUsed = false
                val start = startDir.takeIf { it.isNotBlank() }?.let { File(engine.resolvePath(it)) }
                chooser.currentDirectory = if (start != null && start.isDirectory) start else File(System.getProperty("user.home"))
                if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                    val dir = chooser.selectedFile
                    if (dir != null) onPicked(PickedFile(dir.absolutePath, dir.absolutePath))
                }
            } catch (t: Throwable) {
                onError("Could not open the folder picker: ${t.message ?: "unknown error"}")
            }
        }
    }

    override fun revealInFolder(path: String) {
        val target = File(path)
        thread(isDaemon = true, name = "ffmpeg-studio-reveal") {
            runCatching {
                val folder = if (target.isDirectory) target else target.parentFile ?: return@runCatching
                if (!folder.isDirectory) return@runCatching
                val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
                if (desktop != null && desktop.isSupported(Desktop.Action.OPEN)) {
                    desktop.open(folder)
                } else if (System.getProperty("os.name").lowercase().contains("win")) {
                    ProcessBuilder("explorer.exe", folder.absolutePath).start()
                }
            }
        }
    }

    override fun exportCopy(sourcePath: String, suggestedName: String, onResult: (Result<String>?) -> Unit) {
        onResult(Result.failure(UnsupportedOperationException("Export a copy is only used on Android.")))
    }

    private fun startDirectory(kind: PickedFileKind): File {
        val home = File(System.getProperty("user.home"))
        val candidates = when (kind) {
            PickedFileKind.MEDIA -> listOf(File(home, "Videos"), File(home, "Downloads"), home)
            PickedFileKind.IMAGE -> listOf(File(home, "Pictures"), File(home, "Downloads"), home)
            PickedFileKind.COOKIES -> listOf(home)
        }
        return candidates.firstOrNull { it.isDirectory } ?: home
    }
}

@Composable
actual fun rememberPlatformActions(engine: Engine): PlatformActions =
    remember(engine) { DesktopPlatformActions(engine) }
