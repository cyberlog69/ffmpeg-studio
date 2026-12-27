package com.praveen.ffmpegstudio

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.praveen.ffmpegstudio.core.AppController
import com.praveen.ffmpegstudio.ui.App
import com.praveen.ffmpegstudio.ui.StudioTheme
import com.praveen.ffmpegstudio.ui.rememberPlatformActions
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import kotlin.math.min

/** Fits the first window inside the usable desktop area so 125% and 150% scaling laptops are not cropped. */
private fun initialWindowSize(): DpSize {
    val bounds = runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    }.getOrNull()
    if (bounds == null || bounds.width <= 0 || bounds.height <= 0) return DpSize(1280.dp, 820.dp)
    val width = min(1320, bounds.width - 48).coerceAtLeast(900)
    val height = min(860, bounds.height - 64).coerceAtLeast(620)
    return DpSize(width.dp, height.dp)
}

fun main() = application {
    val engine = remember { DesktopEngine() }
    val store = remember { PropertiesStore() }
    val scope = rememberCoroutineScope()
    val controller = remember { AppController(engine, store, scope) }
    val actions = rememberPlatformActions(engine)
    val windowState = rememberWindowState(size = initialWindowSize())
    Window(
        onCloseRequest = ::exitApplication,
        state = windowState,
        title = "FFmpeg Studio",
    ) {
        SideEffect {
            window.minimumSize = Dimension(760, 600)
        }
        StudioTheme(controller) {
            App(controller, actions)
        }
    }
}
