package com.praveen.ffmpegstudio.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

actual fun clockLabel(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
