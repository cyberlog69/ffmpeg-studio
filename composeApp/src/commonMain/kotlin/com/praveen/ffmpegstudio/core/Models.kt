package com.praveen.ffmpegstudio.core

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeMode(val label: String, val description: String) {
    SYSTEM("Follow system", "Match the light or dark setting of this device."),
    LIGHT("Light", "Warm paper surfaces with copper controls."),
    DARK("Dark", "Low-glare ink surfaces for editing in the dark."),
}

data class ContainerInfo(
    val id: String,
    val label: String,
    val extension: String,
    val audioOnly: Boolean = false,
    val gif: Boolean = false,
    val fastStartCapable: Boolean = false,
)

object ContainerCatalog {
    val all = listOf(
        ContainerInfo("mp4", "MP4", "mp4", fastStartCapable = true),
        ContainerInfo("mkv", "MKV (Matroska)", "mkv"),
        ContainerInfo("mov", "MOV (QuickTime)", "mov", fastStartCapable = true),
        ContainerInfo("webm", "WebM", "webm"),
        ContainerInfo("avi", "AVI", "avi"),
        ContainerInfo("gif", "GIF (animated image)", "gif", gif = true),
        ContainerInfo("mp3", "MP3 audio", "mp3", audioOnly = true),
        ContainerInfo("m4a", "M4A audio", "m4a", audioOnly = true),
        ContainerInfo("flac", "FLAC lossless audio", "flac", audioOnly = true),
        ContainerInfo("wav", "WAV uncompressed audio", "wav", audioOnly = true),
        ContainerInfo("opus", "Opus audio", "opus", audioOnly = true),
        ContainerInfo("ogg", "OGG Vorbis audio", "ogg", audioOnly = true),
    )

    fun byId(id: String): ContainerInfo = all.firstOrNull { it.id == id } ?: all.first()

    val extensions: Set<String> = all.map { it.extension }.toSet()

    fun audioCodecsFor(containerId: String): List<String> = when (containerId) {
        "mp3" -> listOf("libmp3lame", "copy")
        "m4a" -> listOf("aac", "alac", "copy")
        "flac" -> listOf("flac", "copy")
        "wav" -> listOf("pcm_s16le", "copy")
        "opus" -> listOf("libopus", "copy")
        "ogg" -> listOf("libvorbis", "libopus", "flac", "copy")
        else -> emptyList()
    }

    fun suggestedAudioCodec(containerId: String): String = when (containerId) {
        "mp3" -> "libmp3lame"
        "m4a" -> "aac"
        "flac" -> "flac"
        "wav" -> "pcm_s16le"
        "opus" -> "libopus"
        "ogg" -> "libvorbis"
        else -> "aac"
    }
}

@Serializable
enum class VideoMode(val label: String) { COPY("Copy"), ENCODE("Encode"), DISABLE("Off") }
@Serializable
enum class AudioMode(val label: String) { COPY("Copy"), ENCODE("Encode"), DISABLE("Off") }
@Serializable
enum class RateControl(val label: String) { QUALITY("Quality"), BITRATE("Bitrate") }
@Serializable
enum class CustomScaleMode(val label: String) { FIT("Fit with letterbox"), FILL("Fill and crop"), STRETCH("Stretch") }
@Serializable
enum class FpsMode(val label: String) { KEEP("Keep source"), SET("Set frame rate") }
@Serializable
enum class SubtitleMode(val label: String) { DISABLE("Drop subtitles"), COPY("Keep subtitles") }
@Serializable
enum class WatermarkPosition(val label: String) {
    TOP_LEFT("Top left"),
    TOP_RIGHT("Top right"),
    BOTTOM_LEFT("Bottom left"),
    BOTTOM_RIGHT("Bottom right"),
    CENTER("Center"),
}

@Serializable
enum class RotationMode(val label: String) {
    NONE("No rotation"),
    ROTATE_90_CW("Rotate 90° clockwise"),
    ROTATE_90_CCW("Rotate 90° counterclockwise"),
    ROTATE_180("Rotate 180°"),
    FLIP_HORIZONTAL("Flip horizontally"),
    FLIP_VERTICAL("Flip vertically"),
}

@Serializable
enum class ResolutionMode(val label: String, val height: Int? = null) {
    KEEP("Original size"),
    P2160("2160p (4K)", 2160),
    P1440("1440p (QHD)", 1440),
    P1080("1080p (Full HD)", 1080),
    P720("720p (HD)", 720),
    P480("480p", 480),
    P360("360p", 360),
    CUSTOM("Custom size"),
}

enum class QualityFlag { CRF, CQ, QSCALE, NONE }
enum class PresetStyle { X264, NVENC, NONE }

data class VideoCodecInfo(
    val id: String,
    val label: String,
    val qualityFlag: QualityFlag,
    val minQuality: Int,
    val maxQuality: Int,
    val defaultQuality: Int,
    val presetStyle: PresetStyle,
    val supportsPreset: Boolean = false,
    val supportsTune: Boolean = false,
    val supportsProfile: Boolean = false,
    val supportsLevel: Boolean = false,
    val supportsBitrate: Boolean = true,
    val note: String = "",
)

object VideoCodecCatalog {
    const val DEFAULT = "libx264"

    val all = listOf(
        VideoCodecInfo(
            id = "libx264",
            label = "H.264 (libx264)",
            qualityFlag = QualityFlag.CRF,
            minQuality = 0,
            maxQuality = 51,
            defaultQuality = 23,
            presetStyle = PresetStyle.X264,
            supportsPreset = true,
            supportsTune = true,
            supportsProfile = true,
            supportsLevel = true,
            note = "Plays almost everywhere. Lower quality values mean higher quality.",
        ),
        VideoCodecInfo(
            id = "libx265",
            label = "H.265 / HEVC (libx265)",
            qualityFlag = QualityFlag.CRF,
            minQuality = 0,
            maxQuality = 51,
            defaultQuality = 28,
            presetStyle = PresetStyle.X264,
            supportsPreset = true,
            supportsTune = true,
            supportsProfile = true,
            note = "Smaller files than H.264, slower to encode and less widely supported.",
        ),
        VideoCodecInfo(
            id = "libvpx-vp9",
            label = "VP9 (libvpx-vp9)",
            qualityFlag = QualityFlag.CRF,
            minQuality = 0,
            maxQuality = 63,
            defaultQuality = 32,
            presetStyle = PresetStyle.NONE,
            note = "Open codec for WebM and MKV. Good compression, slower than H.264.",
        ),
        VideoCodecInfo(
            id = "libvpx",
            label = "VP8 (libvpx)",
            qualityFlag = QualityFlag.CRF,
            minQuality = 4,
            maxQuality = 63,
            defaultQuality = 30,
            presetStyle = PresetStyle.NONE,
            note = "Older WebM codec for broad browser compatibility.",
        ),
        VideoCodecInfo(
            id = "libaom-av1",
            label = "AV1 (libaom-av1)",
            qualityFlag = QualityFlag.CRF,
            minQuality = 0,
            maxQuality = 63,
            defaultQuality = 32,
            presetStyle = PresetStyle.NONE,
            note = "Royalty-free AV1. Very slow in software; use short clips on phones.",
        ),
        VideoCodecInfo(
            id = "h264_nvenc",
            label = "H.264 (NVIDIA NVENC)",
            qualityFlag = QualityFlag.CQ,
            minQuality = 0,
            maxQuality = 51,
            defaultQuality = 23,
            presetStyle = PresetStyle.NVENC,
            supportsPreset = true,
            supportsProfile = true,
            note = "Fast hardware encoding on supported NVIDIA GPUs. Not available on Android.",
        ),
        VideoCodecInfo(
            id = "hevc_nvenc",
            label = "H.265 (NVIDIA NVENC)",
            qualityFlag = QualityFlag.CQ,
            minQuality = 0,
            maxQuality = 51,
            defaultQuality = 28,
            presetStyle = PresetStyle.NVENC,
            supportsPreset = true,
            supportsProfile = true,
            note = "Fast hardware HEVC on supported NVIDIA GPUs. Not available on Android.",
        ),
        VideoCodecInfo(
            id = "mpeg4",
            label = "MPEG-4 Part 2",
            qualityFlag = QualityFlag.QSCALE,
            minQuality = 1,
            maxQuality = 31,
            defaultQuality = 5,
            presetStyle = PresetStyle.NONE,
            note = "Legacy codec for old players. Quality scale runs from 1 (best) to 31.",
        ),
        VideoCodecInfo(
            id = "gif",
            label = "GIF",
            qualityFlag = QualityFlag.NONE,
            minQuality = 0,
            maxQuality = 0,
            defaultQuality = 0,
            presetStyle = PresetStyle.NONE,
            supportsBitrate = false,
            note = "Animated GIF uses its own palette. Frame rate and size matter most.",
        ),
    )

    fun byId(id: String): VideoCodecInfo = all.firstOrNull { it.id == id } ?: all.first()

    val x264Presets = listOf("ultrafast", "superfast", "veryfast", "faster", "fast", "medium", "slow", "slower", "veryslow")
    val nvencPresets = listOf("p1", "p2", "p3", "p4", "p5", "p6", "p7")

    fun presetsFor(codecId: String): List<String> = when (byId(codecId).presetStyle) {
        PresetStyle.X264 -> x264Presets
        PresetStyle.NVENC -> nvencPresets
        PresetStyle.NONE -> emptyList()
    }

    fun defaultPresetFor(codecId: String): String = when (byId(codecId).presetStyle) {
        PresetStyle.X264 -> "medium"
        PresetStyle.NVENC -> "p4"
        PresetStyle.NONE -> ""
    }

    val tunes = listOf("none", "film", "animation", "grain", "stillimage", "fastdecode", "zerolatency")
    val h264Profiles = listOf("auto", "baseline", "main", "high")
    val hevcProfiles = listOf("auto", "main", "main10")
    val h264Levels = listOf("auto", "3.1", "4.0", "4.1", "4.2", "5.1")

    fun profilesFor(codecId: String): List<String> = when (codecId) {
        "libx264", "h264_nvenc" -> h264Profiles
        "libx265", "hevc_nvenc" -> hevcProfiles
        else -> listOf("auto")
    }

    fun levelsFor(codecId: String): List<String> = if (codecId == "libx264") h264Levels else listOf("auto")

    val pixelFormats = listOf("auto", "yuv420p", "yuv422p", "yuv444p", "yuv420p10le", "yuv422p10le", "yuv444p10le")
}

data class AudioCodecInfo(
    val id: String,
    val label: String,
    val lossless: Boolean = false,
    val supportsBitrate: Boolean = true,
)

object AudioCodecCatalog {
    const val DEFAULT = "aac"

    val all = listOf(
        AudioCodecInfo("aac", "AAC"),
        AudioCodecInfo("libmp3lame", "MP3 (libmp3lame)"),
        AudioCodecInfo("libopus", "Opus (libopus)"),
        AudioCodecInfo("libvorbis", "Vorbis (libvorbis)"),
        AudioCodecInfo("ac3", "AC-3 (Dolby Digital)"),
        AudioCodecInfo("flac", "FLAC (lossless)", lossless = true, supportsBitrate = false),
        AudioCodecInfo("alac", "ALAC (lossless)", lossless = true, supportsBitrate = false),
        AudioCodecInfo("pcm_s16le", "PCM 16-bit (WAV)", lossless = true, supportsBitrate = false),
    )

    fun byId(id: String): AudioCodecInfo = all.firstOrNull { it.id == id } ?: all.first()

    val bitrates = listOf("64k", "96k", "128k", "160k", "192k", "256k", "320k")
    val sampleRates = listOf("auto", "32000", "44100", "48000", "96000")
    val channelOptions = listOf("auto", "1", "2", "6")

    fun channelLabel(value: String): String = when (value) {
        "1" -> "Mono"
        "2" -> "Stereo"
        "6" -> "5.1 surround"
        else -> "Same as source"
    }
}

object LogLevels {
    val all = listOf("error", "warning", "info", "verbose", "debug")
}

@Serializable
data class FfmpegSpec(
    // Source and destination
    val input: String = "",
    val outputDir: String = "",
    val outputName: String = "output",
    val overwrite: Boolean = true,

    // Container
    val container: String = "mp4",

    // Video
    val videoMode: VideoMode = VideoMode.ENCODE,
    val videoCodec: String = VideoCodecCatalog.DEFAULT,
    val rateControl: RateControl = RateControl.QUALITY,
    val quality: Int = 23,
    val videoBitrate: String = "4M",
    val videoMinRate: String = "",
    val videoMaxRate: String = "",
    val videoBufferSize: String = "",
    val preset: String = "medium",
    val tune: String = "none",
    val profile: String = "auto",
    val level: String = "auto",
    val pixelFormat: String = "yuv420p",
    val resolution: ResolutionMode = ResolutionMode.KEEP,
    val customWidth: String = "1280",
    val customHeight: String = "720",
    val customScaleMode: CustomScaleMode = CustomScaleMode.FIT,
    val fpsMode: FpsMode = FpsMode.KEEP,
    val fps: String = "30",
    val fastStart: Boolean = true,

    // Audio
    val audioMode: AudioMode = AudioMode.ENCODE,
    val audioCodec: String = AudioCodecCatalog.DEFAULT,
    val audioBitrate: String = "192k",
    val audioSampleRate: String = "auto",
    val audioChannels: String = "auto",
    val audioVolume: Int = 100,
    val loudnorm: Boolean = false,

    // Trim
    val startTime: String = "",
    val duration: String = "",

    // Video filters
    val cropEnabled: Boolean = false,
    val cropWidth: String = "1280",
    val cropHeight: String = "720",
    val cropX: String = "0",
    val cropY: String = "0",
    val rotation: RotationMode = RotationMode.NONE,
    val speed: Float = 1.0f,
    val brightness: Int = 0,
    val contrast: Int = 0,
    val saturation: Int = 100,
    val deinterlace: Boolean = false,
    val denoise: Boolean = false,
    val watermarkEnabled: Boolean = false,
    val watermarkPath: String = "",
    val watermarkPosition: WatermarkPosition = WatermarkPosition.BOTTOM_RIGHT,
    val watermarkOpacity: Int = 100,

    // Advanced
    val subtitleMode: SubtitleMode = SubtitleMode.DISABLE,
    val removeMetadata: Boolean = false,
    val metadataTitle: String = "",
    val metadataArtist: String = "",
    val threads: String = "",
    val logLevel: String = "info",
    val extraInputArgs: String = "",
    val extraOutputArgs: String = "",
)

object FfmpegSpecRules {
    /** Fields that belong to the source and destination rather than the recipe. */
    fun keepSourceFields(current: FfmpegSpec, fresh: FfmpegSpec): FfmpegSpec = fresh.copy(
        input = current.input,
        outputDir = current.outputDir,
        outputName = current.outputName,
        overwrite = current.overwrite,
        startTime = current.startTime,
        duration = current.duration,
    )

    fun hasVideoAdjustments(spec: FfmpegSpec): Boolean =
        spec.cropEnabled ||
            spec.resolution != ResolutionMode.KEEP ||
            spec.fpsMode == FpsMode.SET ||
            spec.rotation != RotationMode.NONE ||
            spec.speed != 1.0f ||
            spec.brightness != 0 ||
            spec.contrast != 0 ||
            spec.saturation != 100 ||
            spec.deinterlace ||
            spec.denoise ||
            spec.watermarkEnabled

    fun hasAudioAdjustments(spec: FfmpegSpec): Boolean =
        spec.audioVolume != 100 || spec.loudnorm || spec.speed != 1.0f
}

@Serializable
enum class DownloadMode(val label: String) {
    VIDEO_AUDIO("Video + audio"),
    VIDEO_ONLY("Video only"),
    AUDIO_ONLY("Audio only"),
}

enum class YtQuality(val id: String, val label: String, val height: Int? = null) {
    BEST("best", "Best available"),
    Q2160("2160", "Up to 2160p (4K)", 2160),
    Q1440("1440", "Up to 1440p (QHD)", 1440),
    Q1080("1080", "Up to 1080p (Full HD)", 1080),
    Q720("720", "Up to 720p (HD)", 720),
    Q480("480", "Up to 480p", 480),
    Q360("360", "Up to 360p", 360),
}

object YtQualityCatalog {
    val all = YtQuality.entries
    fun byId(id: String): YtQuality = all.firstOrNull { it.id == id } ?: YtQuality.BEST
}

data class MergeContainer(val id: String, val label: String)

object MergeContainers {
    val all = listOf(
        MergeContainer("mp4", "MP4"),
        MergeContainer("mkv", "MKV"),
        MergeContainer("webm", "WebM"),
        MergeContainer("auto", "Let yt-dlp choose"),
    )
}

data class AudioFormatOption(val id: String, val label: String)

object YtAudioFormats {
    val all = listOf(
        AudioFormatOption("mp3", "MP3"),
        AudioFormatOption("m4a", "M4A (AAC)"),
        AudioFormatOption("opus", "Opus"),
        AudioFormatOption("flac", "FLAC"),
        AudioFormatOption("wav", "WAV"),
        AudioFormatOption("vorbis", "Vorbis"),
        AudioFormatOption("best", "Keep original audio"),
    )
}

data class CookieBrowser(val id: String, val label: String)

object CookieBrowsers {
    val all = listOf(
        CookieBrowser("none", "None"),
        CookieBrowser("chrome", "Chrome"),
        CookieBrowser("edge", "Edge"),
        CookieBrowser("firefox", "Firefox"),
        CookieBrowser("brave", "Brave"),
    )
}

@Serializable
data class YtDlpSpec(
    val url: String = "",
    val mode: DownloadMode = DownloadMode.VIDEO_AUDIO,
    val quality: String = "best",
    val formatId: String = "",
    val formatHasVideo: Boolean = false,
    val formatNeedsAudio: Boolean = false,
    val customFormat: String = "",
    val mergeContainer: String = "mp4",
    val audioFormat: String = "mp3",
    val audioQuality: Int = 0,
    val outputDir: String = "",
    val outputTemplate: String = "%(title).120B [%(id)s].%(ext)s",
    val playlist: Boolean = false,
    val playlistItems: String = "",
    val subtitles: Boolean = false,
    val autoSubtitles: Boolean = false,
    val subtitleLangs: String = "en",
    val embedSubtitles: Boolean = false,
    val embedThumbnail: Boolean = false,
    val embedMetadata: Boolean = false,
    val writeThumbnail: Boolean = false,
    val writeDescription: Boolean = false,
    val writeInfoJson: Boolean = false,
    val restrictFilenames: Boolean = false,
    val concurrentFragments: Int = 4,
    val retries: Int = 10,
    val rateLimit: String = "",
    val cookiesFromBrowser: String = "none",
    val cookiesFile: String = "",
    val extraArgs: String = "",
)

object YtDlpSpecRules {
    fun keepDestination(current: YtDlpSpec, fresh: YtDlpSpec): YtDlpSpec = fresh.copy(
        url = current.url,
        outputDir = current.outputDir,
    )
}

// Metadata shown in the Download screen after a yt-dlp lookup.

data class VideoFormatInfo(
    val id: String,
    val ext: String,
    val width: Int?,
    val height: Int?,
    val fps: Double?,
    val vcodec: String?,
    val acodec: String?,
    val filesize: Long?,
    val note: String?,
    val tbr: Double?,
    val protocol: String?,
) {
    val hasVideo: Boolean = !vcodec.isNullOrBlank() && vcodec != "none"
    val hasAudio: Boolean = !acodec.isNullOrBlank() && acodec != "none"
    val needsAudio: Boolean = hasVideo && !hasAudio

    val shortCodec: String
        get() {
            val v = when {
                !hasVideo -> null
                vcodec!!.startsWith("avc") || vcodec.startsWith("h264") -> "H.264"
                vcodec.startsWith("hev") || vcodec.startsWith("h265") -> "H.265"
                vcodec.startsWith("vp9") -> "VP9"
                vcodec.startsWith("vp8") -> "VP8"
                vcodec.startsWith("av01") || vcodec.startsWith("av1") -> "AV1"
                else -> vcodec.substringBefore('.').take(8)
            }
            val a = when {
                !hasAudio -> null
                acodec!!.startsWith("mp4a") -> "AAC"
                acodec.startsWith("opus") -> "Opus"
                acodec.startsWith("vorbis") -> "Vorbis"
                acodec.startsWith("mp3") -> "MP3"
                else -> acodec.substringBefore('.').take(8)
            }
            return listOfNotNull(v, a).joinToString(" + ").ifEmpty { "Storyboard / metadata" }
        }

    val label: String
        get() {
            val sizeText = filesize?.let { " · " + formatBytes(it) } ?: ""
            val fpsText = fps?.takeIf { it > 0 }?.let { " · " + trimNumber(it) + " fps" } ?: ""
            val res = when {
                height != null && height > 0 -> "${height}p"
                note != null -> note
                else -> "Audio"
            }
            val prefix = if (hasVideo) res else "Audio only"
            return "$prefix · ${shortCodec} · .$ext$fpsText$sizeText  [${id}]"
        }
}

data class VideoInfo(
    val id: String,
    val title: String,
    val uploader: String?,
    val durationSeconds: Double?,
    val thumbnailUrl: String?,
    val webpageUrl: String?,
    val extractor: String?,
    val formats: List<VideoFormatInfo>,
) {
    val durationLabel: String? get() = durationSeconds?.let { formatClock(it) }
}

data class PickedFile(val displayPath: String, val actualPath: String)

data class ToolInfo(val path: String, val version: String)

data class ToolStatus(
    val ffmpeg: ToolInfo? = null,
    val ffprobe: ToolInfo? = null,
    val ytDlp: ToolInfo? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val canInstall: Boolean = false,
    val bundled: Boolean = false,
) {
    val ffmpegReady: Boolean get() = ffmpeg != null
    val ytDlpReady: Boolean get() = ytDlp != null
    val allReady: Boolean get() = ffmpegReady && ytDlpReady
}

data class OutputTarget(val displayPath: String, val actualPath: String)

data class EngineResult(
    val exitCode: Int,
    val savedPaths: List<String> = emptyList(),
    val error: String? = null,
)

interface Engine {
    val platformName: String
    val supportsDynamicColor: Boolean
    val supportsBrowserCookies: Boolean
    val supportsDirectoryPicker: Boolean
    val supportsToolInstall: Boolean
    val defaultOutputLabel: String

    fun defaultOutputDir(): String
    fun newFfmpegTarget(outputDir: String, fileName: String): OutputTarget
    fun newYtDlpTarget(outputDir: String): OutputTarget
    fun resolvePath(displayPath: String): String
    fun resolveFilePath(path: String): String = resolvePath(path)
    fun displayNameFor(path: String): String = path

    suspend fun inspectTools(): ToolStatus
    suspend fun installTools(onLine: (String) -> Unit): ToolStatus
    suspend fun updateYtDlp(onLine: (String) -> Unit): ToolStatus
    suspend fun fetchInfo(url: String, jobId: String): VideoInfo
    suspend fun probeDuration(actualInputPath: String): Double?

    suspend fun executeFfmpeg(
        jobId: String,
        args: List<String>,
        durationSeconds: Double?,
        onLine: (String) -> Unit,
        onProgress: (Float?, String) -> Unit,
    ): EngineResult

    suspend fun executeYtDlp(
        jobId: String,
        args: List<String>,
        onLine: (String) -> Unit,
        onProgress: (Float?, String) -> Unit,
    ): EngineResult

    fun cancel(jobId: String): Boolean
}

class EngineException(message: String, cause: Throwable? = null) : Exception(message, cause)

interface KeyValueStore {
    fun getString(key: String, defaultValue: String = ""): String
    fun putString(key: String, value: String)
    fun getBoolean(key: String, defaultValue: Boolean = false): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getInt(key: String, defaultValue: Int): Int
    fun putInt(key: String, value: Int)
}

class InMemoryKeyValueStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
    private val values = initial.toMutableMap()
    override fun getString(key: String, defaultValue: String): String = values[key] ?: defaultValue
    override fun putString(key: String, value: String) { values[key] = value }
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = values[key]?.toBooleanStrictOrNull() ?: defaultValue
    override fun putBoolean(key: String, value: Boolean) { values[key] = value.toString() }
    override fun getInt(key: String, defaultValue: Int): Int = values[key]?.toIntOrNull() ?: defaultValue
    override fun putInt(key: String, value: Int) { values[key] = value.toString() }
}

// Strings shared by UI and tests.

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val rounded = if (value >= 100) {
        value.toInt().toString()
    } else {
        val tenths = (value * 10).toInt()
        if (tenths % 10 == 0) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
    }
    return "$rounded ${units[unit]}"
}

fun formatClock(seconds: Double): String {
    val total = seconds.coerceAtLeast(0.0)
    val h = (total / 3600).toInt()
    val m = ((total % 3600) / 60).toInt()
    val s = (total % 60).toInt()
    return if (h > 0) "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
    else "${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}"
}

fun trimNumber(value: Double, decimals: Int = 2): String {
    if (value.isNaN() || value.isInfinite()) return "0"
    val factor = when (decimals) { 0 -> 1.0; 1 -> 10.0; 2 -> 100.0; 3 -> 1000.0; else -> 100.0 }
    val scaled = kotlin.math.round(value * factor).toLong()
    val whole = scaled / factor.toLong()
    val fraction = kotlin.math.abs(scaled % factor.toLong()).toString().trimEnd('0')
    return if (fraction.isEmpty()) whole.toString() else "$whole.$fraction"
}
