package com.praveen.ffmpegstudio.core

data class ProgressUpdate(val progress: Float?, val text: String)

/**
 * Splits stdout/stderr on both \n and \r. FFmpeg redraws progress with a carriage
 * return, so neither readLine() nor line-based readers see those updates until the job ends.
 */
class LineAccumulator(private val onLine: (String) -> Unit) {
    private val buffer = StringBuilder()

    fun feed(text: String) {
        for (c in text) {
            if (c == '\r' || c == '\n') {
                flush()
            } else {
                buffer.append(c)
            }
        }
    }

    fun finish() {
        flush()
    }

    private fun flush() {
        if (buffer.isEmpty()) return
        val line = buffer.toString()
        buffer.clear()
        if (line.isNotBlank()) onLine(line)
    }
}

class FfmpegProgressParser(private val totalSeconds: Double?) {
    private val timeRegex = Regex("""time=\s*(\d+):(\d{2}):(\d{2}(?:\.\d+)?)""")
    private val speedRegex = Regex("""speed=\s*([0-9.]+)x""")
    private val total = totalSeconds?.takeIf { it > 0.0 }

    fun parse(line: String): ProgressUpdate? {
        val match = timeRegex.find(line) ?: return null
        val h = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues[2].toIntOrNull() ?: return null
        val s = match.groupValues[3].toDoubleOrNull() ?: return null
        val seconds = h * 3600.0 + m * 60.0 + s
        val progress = total?.let { (seconds / it).coerceIn(0.0, 1.0).toFloat() }
        val speed = speedRegex.find(line)?.groupValues?.get(1)?.takeIf { it != "N/A" }
        val text = buildString {
            append(formatClock(seconds))
            if (total != null) append(" / ").append(formatClock(total))
            if (speed != null) append(" · ").append(speed).append("x")
        }
        return ProgressUpdate(progress, text)
    }
}

object Presets {
    data class Preset(val id: String, val label: String, val summary: String, val apply: (FfmpegSpec) -> FfmpegSpec)

    val all = listOf(
        Preset("web", "Web MP4", "H.264 + AAC, fast start") { spec ->
            FfmpegSpecRules.keepSourceFields(spec, FfmpegSpec()).copy(
                container = "mp4",
                videoMode = VideoMode.ENCODE,
                videoCodec = "libx264",
                rateControl = RateControl.QUALITY,
                quality = 23,
                preset = "medium",
                pixelFormat = "yuv420p",
                audioMode = AudioMode.ENCODE,
                audioCodec = "aac",
                audioBitrate = "160k",
                fastStart = true,
            )
        },
        Preset("hevc", "Compact 1080p H.265", "HEVC at 1080p with AAC audio") { spec ->
            FfmpegSpecRules.keepSourceFields(spec, FfmpegSpec()).copy(
                container = "mp4",
                videoMode = VideoMode.ENCODE,
                videoCodec = "libx265",
                rateControl = RateControl.QUALITY,
                quality = 28,
                preset = "medium",
                resolution = ResolutionMode.P1080,
                pixelFormat = "yuv420p",
                audioMode = AudioMode.ENCODE,
                audioCodec = "aac",
                audioBitrate = "128k",
                fastStart = true,
            )
        },
        Preset("gif", "GIF clip", "480px wide, 15 fps, no audio") { spec ->
            FfmpegSpecRules.keepSourceFields(spec, FfmpegSpec()).copy(
                container = "gif",
                videoMode = VideoMode.ENCODE,
                videoCodec = "gif",
                resolution = ResolutionMode.P480,
                fpsMode = FpsMode.SET,
                fps = "15",
                audioMode = AudioMode.DISABLE,
                subtitleMode = SubtitleMode.DISABLE,
            )
        },
        Preset("mp3", "MP3 audio", "192 kbps MP3, video off") { spec ->
            FfmpegSpecRules.keepSourceFields(spec, FfmpegSpec()).copy(
                container = "mp3",
                videoMode = VideoMode.DISABLE,
                audioMode = AudioMode.ENCODE,
                audioCodec = "libmp3lame",
                audioBitrate = "192k",
                subtitleMode = SubtitleMode.DISABLE,
            )
        },
        Preset("remux", "Remux to MKV", "Copy video, audio and subtitles") { spec ->
            FfmpegSpecRules.keepSourceFields(spec, FfmpegSpec()).copy(
                container = "mkv",
                videoMode = VideoMode.COPY,
                audioMode = AudioMode.COPY,
                subtitleMode = SubtitleMode.COPY,
            )
        },
        Preset("archive", "Archive MKV", "H.264 CRF 18, slow preset, copy audio") { spec ->
            FfmpegSpecRules.keepSourceFields(spec, FfmpegSpec()).copy(
                container = "mkv",
                videoMode = VideoMode.ENCODE,
                videoCodec = "libx264",
                rateControl = RateControl.QUALITY,
                quality = 18,
                preset = "slow",
                pixelFormat = "yuv420p",
                audioMode = AudioMode.COPY,
                subtitleMode = SubtitleMode.COPY,
            )
        },
    )
}
