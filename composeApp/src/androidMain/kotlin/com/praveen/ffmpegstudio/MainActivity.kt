package com.praveen.ffmpegstudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.praveen.ffmpegstudio.core.AppController
import com.praveen.ffmpegstudio.ui.App
import com.praveen.ffmpegstudio.ui.StudioTheme
import com.praveen.ffmpegstudio.ui.rememberPlatformActions

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val engine = remember { AndroidEngine(applicationContext) }
            val store = remember { SharedPrefsStore(applicationContext) }
            val scope = rememberCoroutineScope()
            val controller = remember { AppController(engine, store, scope) }
            val actions = rememberPlatformActions(engine)
            StudioTheme(controller) {
                App(controller, actions)
            }
        }
    }
}
