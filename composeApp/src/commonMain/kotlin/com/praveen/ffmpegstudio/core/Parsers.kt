package com.praveen.ffmpegstudio.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

data class ProgressUpdate(val progress: Float?, val text: String)

/**
 * Splits stdout/stderr on both \n and \r. FFmpeg and yt-dlp redraw progress with a carriage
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

class YtDlpProgressParser {
    private val percentRegex = Regex("""\[download]\s+(\d+(?:\.\d+)?)%""")
    private val speedRegex = Regex("""\bat\s+~?\s*([0-9.]+)\s*([KMGT]?i?B)/s""")
    private val etaRegex = Regex("""\bETA\s+(\d+(?::\d+)+)""")

    // Fragment downloads print their own line; the outer progress is more useful.
    fun parse(line: String): ProgressUpdate? {
        if (line.contains("[download]") && line.contains("(frag")) {
            val fragPercent = percentRegex.find(line)?.groupValues?.get(1) ?: return null
            return ProgressUpdate(null, "Fragment $fragPercent%")
        }
        val match = percentRegex.find(line) ?: return null
        val percent = match.groupValues[1].toDoubleOrNull() ?: return null
        val speed = speedRegex.find(line)?.let { "${it.groupValues[1]} ${it.groupValues[2]}/s" }
        val eta = etaRegex.find(line)?.groupValues?.get(1)
        val text = buildString {
            append(trimNumber(percent, 1)).append("%")
            if (speed != null) append(" · ").append(speed)
            if (eta != null) append(" · ETA ").append(eta)
        }
        return ProgressUpdate((percent / 100.0).coerceIn(0.0, 1.0).toFloat(), text)
    }
}

/** Follows the lines yt-dlp prints when it writes, merges or extracts each file. */
class YtDlpOutputTracker {
    private val seen = mutableListOf<String>()

    fun feed(line: String) {
        val trimmed = line.trim()
        val value: String? = when {
            trimmed.startsWith("[download] Destination:") ->
                trimmed.removePrefix("[download] Destination:").trim().unquote()
            trimmed.startsWith("[Merger] Merging formats into") ->
                trimmed.substringAfter("into").trim().unquote()
            trimmed.startsWith("[ExtractAudio] Destination:") ->
                trimmed.removePrefix("[ExtractAudio] Destination:").trim().unquote()
            trimmed.startsWith("[download] ") && trimmed.endsWith(" has already been downloaded") ->
                trimmed.removePrefix("[download] ").removeSuffix(" has already been downloaded").trim().unquote()
            else -> null
        }
        if (!value.isNullOrBlank() && looksLikePath(value) && value !in seen) seen += value
    }

    fun lastPath(): String? = seen.lastOrNull()

    fun paths(): List<String> = seen.toList()

    private fun String.unquote(): String = removeSurrounding("\"").removeSurrounding("'")

    private fun looksLikePath(value: String): Boolean =
        value.startsWith("/") || value.startsWith("\\\\") || Regex("""^[A-Za-z]:[\\/]""").containsMatchIn(value) ||
            (value.contains('/') && value.contains('.'))
}

object YtDlpJsonParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): VideoInfo {
        val root = json.parseToJsonElement(text) as? JsonObject
            ?: throw EngineException("yt-dlp returned an unexpected response.")
        val formats = (root["formats"] as? JsonArray)
            ?.mapNotNull { element -> (element as? JsonObject)?.let(::parseFormat) }
            .orEmpty()
        val sorted = formats.sortedWith(
            compareBy<VideoFormatInfo> { if (it.hasVideo) 0 else 1 }
                .thenByDescending { it.height ?: 0 }
                .thenByDescending { it.fps ?: 0.0 }
                .thenByDescending { it.filesize ?: 0L }
        )
        return VideoInfo(
            id = root.string("id").orEmpty(),
            title = root.string("title") ?: root.string("fulltitle") ?: "Untitled media",
            uploader = root.string("uploader") ?: root.string("channel"),
            durationSeconds = root.double("duration"),
            thumbnailUrl = root.string("thumbnail"),
            webpageUrl = root.string("webpage_url"),
            extractor = root.string("extractor_key") ?: root.string("extractor"),
            formats = sorted,
        )
    }

    private fun parseFormat(obj: JsonObject): VideoFormatInfo? {
        val id = obj.string("format_id") ?: return null
        val filesize = obj.long("filesize")?.takeIf { it > 0 } ?: obj.long("filesize_approx")?.takeIf { it > 0 }
        return VideoFormatInfo(
            id = id,
            ext = obj.string("ext") ?: "",
            width = obj.int("width")?.takeIf { it > 0 },
            height = obj.int("height")?.takeIf { it > 0 },
            fps = obj.double("fps")?.takeIf { it > 0 },
            vcodec = obj.string("vcodec"),
            acodec = obj.string("acodec"),
            filesize = filesize,
            note = obj.string("format_note"),
            tbr = obj.double("tbr")?.takeIf { it > 0 },
            protocol = obj.string("protocol"),
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

    private fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
}

/** Splits a JSON-per-line or single JSON document lookup into the first video entry. */
fun parseLookupJson(text: String): VideoInfo {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) throw EngineException("yt-dlp did not return any media information for this link.")
    return YtDlpJsonParser.parse(trimmed)
}

private fun JsonElement.asObjectOrNull(): JsonObject? = this as? JsonObject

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
