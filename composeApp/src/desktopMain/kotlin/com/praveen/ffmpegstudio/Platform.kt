package com.praveen.ffmpegstudio

import com.praveen.ffmpegstudio.core.KeyValueStore
import java.io.File
import java.util.Properties

/** Small properties file under %APPDATA% so settings survive restarts without touching the registry. */
class PropertiesStore(private val file: File = defaultFile()) : KeyValueStore {
    private val props = Properties()

    init {
        runCatching {
            if (file.isFile) file.inputStream().use { props.load(it) }
        }
    }

    override fun getString(key: String, defaultValue: String): String = props.getProperty(key) ?: defaultValue

    override fun putString(key: String, value: String) {
        props.setProperty(key, value)
        save()
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        props.getProperty(key)?.toBooleanStrictOrNull() ?: defaultValue

    override fun putBoolean(key: String, value: Boolean) = putString(key, value.toString())

    override fun getInt(key: String, defaultValue: Int): Int =
        props.getProperty(key)?.toIntOrNull() ?: defaultValue

    override fun putInt(key: String, value: Int) = putString(key, value.toString())

    private fun save() {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.outputStream().use { props.store(it, "FFmpeg Studio settings") }
            if (!temp.renameTo(file)) {
                file.outputStream().use { props.store(it, "FFmpeg Studio settings") }
                temp.delete()
            }
        }
    }

    companion object {
        fun defaultFile(): File {
            val appData = System.getenv("APPDATA")
            val base = if (!appData.isNullOrBlank()) File(appData, "FFmpegStudio")
            else File(System.getProperty("user.home"), ".config${File.separator}ffmpeg-studio")
            return File(base, "settings.properties")
        }
    }
}
