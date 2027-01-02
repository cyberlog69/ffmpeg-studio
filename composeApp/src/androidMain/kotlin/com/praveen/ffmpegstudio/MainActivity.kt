package com.praveen.ffmpegstudio

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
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
            val notifier = remember { JobNotifier(applicationContext) }
            val state by controller.state.collectAsState()
            val notificationPermission = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission(),
            ) { }
            var askedNotifications by rememberSaveable { mutableStateOf(false) }

            LaunchedEffect(state.runningJobs > 0) {
                if (
                    state.runningJobs > 0 &&
                    !askedNotifications &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    askedNotifications = true
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            LaunchedEffect(state) {
                notifier.update(state)
            }

            DisposableEffect(state.keepScreenOn, state.runningJobs > 0) {
                val keepOn = state.keepScreenOn && state.runningJobs > 0
                if (keepOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }

            StudioTheme(controller) {
                App(controller, actions)
            }
        }
    }
}
