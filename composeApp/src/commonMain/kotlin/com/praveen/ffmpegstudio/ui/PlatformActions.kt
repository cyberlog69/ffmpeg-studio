package com.praveen.ffmpegstudio.ui

import androidx.compose.runtime.Composable
import com.praveen.ffmpegstudio.core.Engine
import com.praveen.ffmpegstudio.core.PickedFile

enum class PickedFileKind(val label: String, val extensions: List<String>, val mimeTypes: List<String>) {
    MEDIA(
        label = "Media file",
        extensions = listOf(
            "mp4", "mkv", "mov", "webm", "avi", "m4v", "mpg", "mpeg", "ts", "3gp", "wmv", "flv",
            "mp3", "m4a", "wav", "flac", "ogg", "opus", "aac", "wma",
        ),
        mimeTypes = listOf("video/*", "audio/*", "application/octet-stream"),
    ),
    IMAGE(
        label = "Image file",
        extensions = listOf("png", "jpg", "jpeg", "webp", "bmp", "gif"),
        mimeTypes = listOf("image/*", "application/octet-stream"),
    ),
    COOKIES(
        label = "Cookies file",
        extensions = listOf("txt"),
        mimeTypes = listOf("text/*", "application/json", "application/octet-stream"),
    ),
}

/**
 * Platform side effects the shared UI cannot do alone: native file and folder pickers,
 * opening a folder, and exporting a finished file into shared storage on Android.
 */
interface PlatformActions {
    /** True on desktop, where a typed file path is meaningful. False on Android, where files come through the system picker. */
    val allowsManualPaths: Boolean
    val supportsFilePicker: Boolean
    val supportsDirectoryPicker: Boolean
    val supportsRevealInFolder: Boolean
    val supportsExportCopy: Boolean

    fun pickFile(kind: PickedFileKind, onPicked: (PickedFile?) -> Unit, onError: (String) -> Unit)
    fun pickDirectory(title: String, startDir: String, onPicked: (PickedFile?) -> Unit, onError: (String) -> Unit)
    fun revealInFolder(path: String)
    fun exportCopy(sourcePath: String, suggestedName: String, onResult: (Result<String>?) -> Unit)
}

@Composable
expect fun rememberPlatformActions(engine: Engine): PlatformActions
