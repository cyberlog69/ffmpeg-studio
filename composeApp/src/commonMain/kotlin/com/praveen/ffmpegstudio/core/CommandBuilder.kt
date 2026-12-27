package com.praveen.ffmpegstudio.core

/** Splits and joins command lines for the editable "extra arguments" fields. */
object ShellArgs {
    fun tokenize(input: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var started = false
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (quote != null) {
                if (c == quote) {
                    quote = null
                } else if (c == '\\' && quote == '"' && i + 1 < input.length && (input[i + 1] == '"' || input[i + 1] == '\\')) {
                    current.append(input[i + 1])
                    i++
                } else {
                    current.append(c)
                }
            } else {
                when {
                    c == '"' || c == '\'' -> {
                        quote = c
                        started = true
                    }
                    c.isWhitespace() -> {
                        if (started) {
                            result += current.toString()
                            current.clear()
                            started = false
                        }
                    }
                    else -> {
                        current.append(c)
                        started = true
                    }
                }
            }
            i++
        }
        if (started) result += current.toString()
        return result
    }

    fun join(args: List<String>): String = args.joinToString(" ") { quote(it) }

    fun quote(arg: String): String {
        val safe = arg.isNotEmpty() && arg.all { it.isLetterOrDigit() || it in "-_./:=+,%@\\" }
        if (safe) return arg
        return "\"" + arg.replace("\"", "\\\"") + "\""
    }
}

object PathUtil {
    fun join(dir: String, name: String): String {
        val cleanDir = dir.trim().trimEnd('/', '\\')
        if (cleanDir.isEmpty()) return name
        val separator = if (cleanDir.contains('\\') && !cleanDir.contains('/')) "\\" else "/"
        return cleanDir + separator + name
    }

    fun sanitizeFileName(raw: String): String {
        val mapped = buildString {
            for (c in raw.trim()) {
                append(if (c in "<>:\"/\\|?*" || c.code < 32) '_' else c)
            }
        }
        val cleaned = mapped.trimEnd('.', ' ').trim()
        return cleaned.ifEmpty { "output" }
    }

    fun fileName(path: String): String =
        path.trim().trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')

    fun extension(path: String): String =
        fileName(path).substringAfterLast('.', "").lowercase()
}

object FfmpegCommands {
    fun outputExtension(spec: FfmpegSpec): String = ContainerCatalog.byId(spec.container).extension

    fun preview(args: List<String>): String = ShellArgs.join(listOf("ffmpeg") + args)

    fun buildArgs(spec: FfmpegSpec, inputPath: String, outputPath: String, watermarkPath: String? = null): List<String> {
        val container = ContainerCatalog.byId(spec.container)
        val forceGif = container.gif
        val audioOnly = container.audioOnly

        val videoEncode = !audioOnly && (forceGif || spec.videoMode == VideoMode.ENCODE)
        val audioEncode = !container.gif && if (audioOnly) spec.audioMode != AudioMode.COPY else spec.audioMode == AudioMode.ENCODE
        val audioDisabled = container.gif || (!audioOnly && spec.audioMode == AudioMode.DISABLE)
        val audioCopy = !container.gif && !audioEncode && !audioDisabled
        val watermarkActive = videoEncode && spec.watermarkEnabled && !watermarkPath.isNullOrBlank()
        val args = mutableListOf<String>()

        args += "-hide_banner"
        args += "-nostdin"
        args += if (spec.overwrite) "-y" else "-n"
        args += "-loglevel"
        args += spec.logLevel
        args += ShellArgs.tokenize(spec.extraInputArgs)

        if (spec.startTime.isNotBlank()) {
            args += "-ss"
            args += spec.startTime.trim()
        }
        args += "-i"
        args += inputPath
        if (spec.duration.isNotBlank()) {
            args += "-t"
            args += spec.duration.trim()
        }
        if (watermarkActive) {
            args += "-i"
            args += watermarkPath
        }

        // Video codec selection
        when {
            audioOnly -> args += "-vn"
            forceGif -> {
                args += "-c:v"
                args += "gif"
            }
            spec.videoMode == VideoMode.COPY -> {
                args += "-c:v"
                args += "copy"
            }
            spec.videoMode == VideoMode.DISABLE -> args += "-vn"
            else -> {
                args += "-c:v"
                args += spec.videoCodec
            }
        }

        if (videoEncode) {
            val info = if (forceGif) VideoCodecCatalog.byId("gif") else VideoCodecCatalog.byId(spec.videoCodec)
            if (forceGif) {
                val gifFilters = buildVideoFilters(spec, forceGif = true)
                if (watermarkActive) {
                    appendWatermarkGraph(args, spec, gifFilters, watermarkPath, audioDisabled, forceGif, audioOnly)
                } else if (gifFilters.isNotEmpty()) {
                    args += "-vf"
                    args += gifFilters.joinToString(",")
                }
            } else {
                when (info.qualityFlag) {
                    QualityFlag.CRF -> if (spec.rateControl == RateControl.QUALITY) {
                        args += "-crf"
                        args += spec.quality.toString()
                    } else {
                        appendVideoBitrate(args, spec)
                    }
                    QualityFlag.CQ -> if (spec.rateControl == RateControl.QUALITY) {
                        if (info.presetStyle == PresetStyle.NVENC) args += listOf("-rc", "vbr")
                        args += listOf("-cq", spec.quality.toString(), "-b:v", "0")
                    } else {
                        appendVideoBitrate(args, spec)
                    }
                    QualityFlag.QSCALE -> if (spec.rateControl == RateControl.QUALITY) {
                        args += "-q:v"
                        args += spec.quality.toString()
                    } else {
                        appendVideoBitrate(args, spec)
                    }
                    QualityFlag.NONE -> Unit
                }

                if (info.supportsPreset && spec.preset.isNotBlank() && spec.preset != "auto") {
                    args += "-preset"
                    args += spec.preset
                }
                if (info.supportsTune && spec.tune != "none" && spec.tune.isNotBlank()) {
                    args += "-tune"
                    args += spec.tune
                }
                if (info.supportsProfile && spec.profile != "auto" && spec.profile.isNotBlank()) {
                    args += "-profile:v"
                    args += spec.profile
                }
                if (info.supportsLevel && spec.level != "auto" && spec.level.isNotBlank()) {
                    args += "-level:v"
                    args += spec.level
                }
                if (spec.pixelFormat != "auto" && spec.pixelFormat.isNotBlank()) {
                    args += "-pix_fmt"
                    args += spec.pixelFormat
                }

                val videoFilters = buildVideoFilters(spec, forceGif = false)
                if (watermarkActive) {
                    appendWatermarkGraph(args, spec, videoFilters, watermarkPath, audioDisabled, forceGif, audioOnly)
                } else if (videoFilters.isNotEmpty()) {
                    args += "-vf"
                    args += videoFilters.joinToString(",")
                }
            }
        }

        if (videoEncode && spec.fastStart && container.fastStartCapable) {
            args += "-movflags"
            args += "+faststart"
        }

        // Audio
        when {
            audioDisabled -> args += "-an"
            audioCopy -> {
                args += "-c:a"
                args += "copy"
            }
            audioEncode -> {
                val audio = AudioCodecCatalog.byId(spec.audioCodec)
                args += "-c:a"
                args += spec.audioCodec
                if (audio.supportsBitrate && spec.audioBitrate.isNotBlank()) {
                    args += "-b:a"
                    args += spec.audioBitrate.trim()
                }
                if (spec.audioSampleRate != "auto" && spec.audioSampleRate.isNotBlank()) {
                    args += "-ar"
                    args += spec.audioSampleRate.trim()
                }
                if (spec.audioChannels != "auto" && spec.audioChannels.isNotBlank()) {
                    args += "-ac"
                    args += spec.audioChannels.trim()
                }
                // Audio-only outputs carry the whole result, so a speed change belongs in the audio chain there too.
                val audioFilters = buildAudioFilters(spec, applySpeed = videoEncode || audioOnly)
                if (audioFilters.isNotEmpty()) {
                    args += "-af"
                    args += audioFilters.joinToString(",")
                }
            }
        }

        // Subtitles
        val keepSubtitles = spec.subtitleMode == SubtitleMode.COPY && !audioOnly && !forceGif &&
            spec.videoMode != VideoMode.DISABLE
        if (keepSubtitles) {
            args += "-c:s"
            args += when (container.id) {
                "mp4", "mov" -> "mov_text"
                "webm" -> "webvtt"
                else -> "copy"
            }
        } else {
            args += "-sn"
        }

        if (spec.removeMetadata) {
            args += "-map_metadata"
            args += "-1"
        }
        if (spec.metadataTitle.isNotBlank()) {
            args += "-metadata"
            args += "title=${spec.metadataTitle.trim()}"
        }
        if (spec.metadataArtist.isNotBlank()) {
            args += "-metadata"
            args += "artist=${spec.metadataArtist.trim()}"
        }
        if (spec.threads.isNotBlank()) {
            args += "-threads"
            args += spec.threads.trim()
        }
        args += ShellArgs.tokenize(spec.extraOutputArgs)
        args += outputPath
        return args
    }

    private fun appendVideoBitrate(args: MutableList<String>, spec: FfmpegSpec) {
        if (spec.videoBitrate.isNotBlank()) args += listOf("-b:v", spec.videoBitrate.trim())
        if (spec.videoMinRate.isNotBlank()) args += listOf("-minrate", spec.videoMinRate.trim())
        if (spec.videoMaxRate.isNotBlank()) args += listOf("-maxrate", spec.videoMaxRate.trim())
        if (spec.videoBufferSize.isNotBlank()) args += listOf("-bufsize", spec.videoBufferSize.trim())
    }

    private fun appendWatermarkGraph(
        args: MutableList<String>,
        spec: FfmpegSpec,
        baseFilters: List<String>,
        watermarkPath: String,
        audioDisabled: Boolean,
        forceGif: Boolean,
        audioOnly: Boolean,
    ) {
        val opacity = (spec.watermarkOpacity.coerceIn(0, 100) / 100.0)
        val position = when (spec.watermarkPosition) {
            WatermarkPosition.TOP_LEFT -> "24:24"
            WatermarkPosition.TOP_RIGHT -> "W-w-24:24"
            WatermarkPosition.BOTTOM_LEFT -> "24:H-h-24"
            WatermarkPosition.BOTTOM_RIGHT -> "W-w-24:H-h-24"
            WatermarkPosition.CENTER -> "(W-w)/2:(H-h)/2"
        }
        val base = if (baseFilters.isEmpty()) "[0:v]null" else "[0:v]" + baseFilters.joinToString(",")
        args += "-filter_complex"
        args += "$base[vbase];[1:v]format=rgba,colorchannelmixer=aa=${trimNumber(opacity, 2)}[wm];[vbase][wm]overlay=$position[vout]"
        args += "-map"
        args += "[vout]"
        if (!audioDisabled) {
            args += "-map"
            args += "0:a?"
        }
        if (spec.subtitleMode == SubtitleMode.COPY && !audioOnly && !forceGif) {
            args += "-map"
            args += "0:s?"
        }
    }

    fun buildVideoFilters(spec: FfmpegSpec, forceGif: Boolean = false): List<String> {
        val filters = mutableListOf<String>()
        if (spec.deinterlace) filters += "yadif"
        if (spec.cropEnabled) {
            filters += "crop=${spec.cropWidth.trim()}:${spec.cropHeight.trim()}:${spec.cropX.trim()}:${spec.cropY.trim()}"
        }
        when (spec.resolution) {
            ResolutionMode.KEEP -> Unit
            ResolutionMode.CUSTOM -> {
                val w = spec.customWidth.trim()
                val h = spec.customHeight.trim()
                when (spec.customScaleMode) {
                    CustomScaleMode.FIT -> {
                        filters += "scale=$w:$h:force_original_aspect_ratio=decrease"
                        filters += "pad=$w:$h:(ow-iw)/2:(oh-ih)/2"
                    }
                    CustomScaleMode.FILL -> {
                        filters += "scale=$w:$h:force_original_aspect_ratio=increase"
                        filters += "crop=$w:$h"
                    }
                    CustomScaleMode.STRETCH -> filters += "scale=$w:$h"
                }
            }
            else -> spec.resolution.height?.let { filters += "scale=-2:$it" }
        }
        when (spec.rotation) {
            RotationMode.NONE -> Unit
            RotationMode.ROTATE_90_CW -> filters += "transpose=1"
            RotationMode.ROTATE_90_CCW -> filters += "transpose=2"
            RotationMode.ROTATE_180 -> {
                filters += "hflip"
                filters += "vflip"
            }
            RotationMode.FLIP_HORIZONTAL -> filters += "hflip"
            RotationMode.FLIP_VERTICAL -> filters += "vflip"
        }
        if (spec.fpsMode == FpsMode.SET && spec.fps.isNotBlank()) {
            filters += "fps=${spec.fps.trim()}"
        }
        if (spec.speed != 1.0f && spec.speed > 0f) {
            filters += "setpts=PTS/${trimNumber(spec.speed.toDouble(), 3)}"
        }
        if (spec.brightness != 0 || spec.contrast != 0 || spec.saturation != 100) {
            val contrast = 1.0 + spec.contrast / 100.0
            val brightness = spec.brightness / 100.0
            val saturation = spec.saturation / 100.0
            filters += "eq=contrast=${trimNumber(contrast, 2)}:brightness=${trimNumber(brightness, 2)}:saturation=${trimNumber(saturation, 2)}"
        }
        if (spec.denoise) filters += "hqdn3d"
        return filters
    }

    fun buildAudioFilters(spec: FfmpegSpec, applySpeed: Boolean = true): List<String> {
        val filters = mutableListOf<String>()
        if (spec.audioVolume != 100) {
            filters += "volume=${trimNumber(spec.audioVolume / 100.0, 2)}"
        }
        if (spec.loudnorm) filters += "loudnorm=I=-16:TP=-1.5:LRA=11"
        if (applySpeed && spec.speed != 1.0f && spec.speed > 0f) {
            filters += atempoChain(spec.speed.toDouble())
        }
        return filters
    }

    fun atempoChain(speed: Double): List<String> {
        if (speed <= 0.0 || speed == 1.0) return emptyList()
        val result = mutableListOf<String>()
        var remaining = speed
        while (remaining > 2.0) {
            result += "atempo=2"
            remaining /= 2.0
        }
        while (remaining < 0.5) {
            result += "atempo=0.5"
            remaining /= 0.5
        }
        if (kotlin.math.abs(remaining - 1.0) > 0.0001) {
            result += "atempo=${trimNumber(remaining, 3)}"
        }
        return result
    }
}

object YtDlpCommands {
    fun preview(args: List<String>): String = ShellArgs.join(listOf("yt-dlp") + args)

    fun formatSelector(spec: YtDlpSpec): String {
        val custom = spec.customFormat.trim()
        if (custom.isNotEmpty()) return custom
        val chosen = spec.formatId.trim()
        if (chosen.isNotEmpty()) {
            return if (spec.mode == DownloadMode.VIDEO_AUDIO && spec.formatNeedsAudio) {
                "$chosen+bestaudio/$chosen/best"
            } else {
                chosen
            }
        }
        if (spec.mode == DownloadMode.AUDIO_ONLY) return "bestaudio/best"

        val height = YtQualityCatalog.byId(spec.quality).height
        val cap = height?.let { "[height<=$it]" } ?: ""
        if (spec.mode == DownloadMode.VIDEO_ONLY) {
            return when (spec.mergeContainer) {
                "mp4" -> "bestvideo[ext=mp4]$cap/bestvideo$cap/best$cap/best"
                "webm" -> "bestvideo[ext=webm]$cap/bestvideo$cap/best$cap/best"
                else -> "bestvideo$cap/best$cap/best"
            }
        }
        return when (spec.mergeContainer) {
            "mp4" -> "bestvideo[ext=mp4]$cap+bestaudio[ext=m4a]/bestvideo[ext=mp4]$cap+bestaudio/bestvideo$cap+bestaudio/best$cap/best"
            "webm" -> "bestvideo[ext=webm]$cap+bestaudio[ext=webm]/bestvideo[ext=webm]$cap+bestaudio/bestvideo$cap+bestaudio/best$cap/best"
            else -> "bestvideo$cap+bestaudio/bestvideo$cap+best/best$cap/best"
        }
    }

    fun buildArgs(spec: YtDlpSpec): List<String> {
        val args = mutableListOf<String>()
        args += "--newline"
        args += if (spec.playlist) "--yes-playlist" else "--no-playlist"
        if (spec.playlist && spec.playlistItems.isNotBlank()) {
            args += "--playlist-items"
            args += spec.playlistItems.trim()
        }

        if (spec.mode == DownloadMode.AUDIO_ONLY) {
            args += "-f"
            args += formatSelector(spec)
            if (spec.audioFormat != "best") {
                args += "-x"
                args += "--audio-format"
                args += spec.audioFormat
                args += "--audio-quality"
                args += spec.audioQuality.coerceIn(0, 10).toString()
            }
        } else {
            args += "-f"
            args += formatSelector(spec)
            if (spec.mode == DownloadMode.VIDEO_AUDIO && spec.mergeContainer != "auto") {
                args += "--merge-output-format"
                args += spec.mergeContainer
            }
        }

        args += "-P"
        args += spec.outputDir
        args += "-o"
        args += spec.outputTemplate.ifBlank { "%(title).120B [%(id)s].%(ext)s" }

        val wantSubs = spec.subtitles || spec.autoSubtitles || spec.embedSubtitles
        if (wantSubs) {
            if (spec.subtitles || spec.embedSubtitles) args += "--write-subs"
            if (spec.autoSubtitles) args += "--write-auto-subs"
            args += "--sub-langs"
            args += spec.subtitleLangs.trim().ifBlank { "en" }
            if (spec.embedSubtitles) args += "--embed-subs"
        }
        if (spec.embedThumbnail) args += "--embed-thumbnail"
        if (spec.embedMetadata) args += "--embed-metadata"
        if (spec.writeThumbnail) args += "--write-thumbnail"
        if (spec.writeDescription) args += "--write-description"
        if (spec.writeInfoJson) args += "--write-info-json"
        if (spec.restrictFilenames) args += "--restrict-filenames"
        if (spec.concurrentFragments > 1) {
            args += "--concurrent-fragments"
            args += spec.concurrentFragments.toString()
        }
        if (spec.retries > 0) {
            args += "--retries"
            args += spec.retries.toString()
            args += "--fragment-retries"
            args += spec.retries.toString()
        }
        if (spec.rateLimit.isNotBlank()) {
            args += "--limit-rate"
            args += spec.rateLimit.trim()
        }
        if (spec.cookiesFromBrowser != "none") {
            args += "--cookies-from-browser"
            args += spec.cookiesFromBrowser
        }
        if (spec.cookiesFile.isNotBlank()) {
            args += "--cookies"
            args += spec.cookiesFile.trim()
        }
        args += ShellArgs.tokenize(spec.extraArgs)
        args += spec.url.trim()
        return args
    }
}

data class ValidationResult(val errors: List<String> = emptyList(), val warnings: List<String> = emptyList()) {
    val ok: Boolean get() = errors.isEmpty()
    val hasIssues: Boolean get() = errors.isNotEmpty() || warnings.isNotEmpty()
}

object Validation {
    private val bitrateRegex = Regex("""^\d+(\.\d+)?[kKmMgG]?$""")
    private val numberRegex = Regex("""^\d+$""")

    fun parseTimeToSeconds(value: String): Double? {
        val text = value.trim()
        if (text.isEmpty()) return null
        val parts = text.split(':')
        if (parts.any { it.isEmpty() || !Regex("""^\d+(\.\d+)?$""").matches(it) }) return null
        return when (parts.size) {
            1 -> parts[0].toDoubleOrNull()
            2 -> {
                val m = parts[0].toDoubleOrNull() ?: return null
                val s = parts[1].toDoubleOrNull() ?: return null
                if (s >= 60.0) null else m * 60.0 + s
            }
            3 -> {
                val h = parts[0].toDoubleOrNull() ?: return null
                val m = parts[1].toDoubleOrNull() ?: return null
                val s = parts[2].toDoubleOrNull() ?: return null
                if (m >= 60.0 || s >= 60.0) null else h * 3600.0 + m * 60.0 + s
            }
            else -> null
        }
    }

    fun validateFfmpeg(spec: FfmpegSpec, platformName: String = "Windows"): ValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val container = ContainerCatalog.byId(spec.container)
        val forceGif = container.gif
        val audioOnly = container.audioOnly

        if (spec.input.isBlank()) errors += "Choose an input file or enter its path."
        if (spec.outputDir.isBlank()) errors += "Choose an output folder."
        if (spec.outputName.isBlank()) errors += "Name the output file."
        if (spec.logLevel !in LogLevels.all) errors += "Pick a valid log level."

        val start = spec.startTime.trim()
        if (start.isNotEmpty()) {
            val parsed = parseTimeToSeconds(start)
            if (parsed == null) errors += "Start time must look like 12.5, 01:30 or 00:01:30.5."
        }
        val length = spec.duration.trim()
        if (length.isNotEmpty()) {
            val parsed = parseTimeToSeconds(length)
            if (parsed == null || parsed <= 0.0) errors += "Duration must be a positive time such as 10 or 00:10."
        }

        val videoEncode = !audioOnly && (forceGif || spec.videoMode == VideoMode.ENCODE)
        val audioEncode = !container.gif && if (audioOnly) spec.audioMode != AudioMode.COPY else spec.audioMode == AudioMode.ENCODE
        val audioCopy = !container.gif && !audioEncode && (audioOnly || spec.audioMode != AudioMode.DISABLE)

        if (audioOnly) {
            if (spec.audioMode == AudioMode.DISABLE) errors += "Audio-only containers need an audio stream. Set audio to Encode or Copy."
            val allowed = ContainerCatalog.audioCodecsFor(spec.container)
            if (spec.audioMode != AudioMode.DISABLE && spec.audioCodec !in allowed) {
                errors += "Pick an audio codec that fits ${container.label}: ${allowed.joinToString(", ")}."
            }
        }
        if (spec.audioMode == AudioMode.COPY && (spec.audioVolume != 100 || spec.loudnorm)) {
            warnings += "Volume and loudness filters are skipped while audio is set to Copy."
        }
        if (spec.audioMode != AudioMode.ENCODE && !container.gif && !audioOnly && (spec.audioVolume != 100 || spec.loudnorm)) {
            warnings += "Volume and loudness filters need audio Encode."
        }
        if (spec.speed != 1.0f && (spec.speed < 0.25f || spec.speed > 4.0f)) {
            errors += "Speed must stay between 0.25x and 4x."
        }
        if (spec.speed != 1.0f && !videoEncode && !audioOnly) {
            warnings += "Speed change needs video Encode so picture and sound stay together."
        }
        if (spec.speed != 1.0f && audioCopy) {
            warnings += "Speed change is skipped for audio while audio is set to Copy."
        }

        if (videoEncode && !forceGif) {
            val codec = VideoCodecCatalog.byId(spec.videoCodec)
            if (codec.qualityFlag != QualityFlag.NONE && spec.rateControl == RateControl.QUALITY) {
                if (spec.quality !in codec.minQuality..codec.maxQuality) {
                    errors += "${codec.label} quality must be between ${codec.minQuality} and ${codec.maxQuality}."
                }
            }
            if (spec.rateControl == RateControl.BITRATE || codec.qualityFlag == QualityFlag.NONE) {
                if (spec.videoBitrate.isBlank()) {
                    errors += "Enter a video bitrate such as 4M, or switch rate control to Quality."
                } else if (!bitrateRegex.matches(spec.videoBitrate.trim())) {
                    errors += "Video bitrate must look like 800k, 4M or 6000000."
                }
                for ((label, value) in listOf("Minimum bitrate" to spec.videoMinRate, "Maximum bitrate" to spec.videoMaxRate, "Buffer size" to spec.videoBufferSize)) {
                    if (value.isNotBlank() && !bitrateRegex.matches(value.trim())) {
                        errors += "$label must look like 800k, 4M or 6000000."
                    }
                }
                if (spec.videoMaxRate.isNotBlank() && spec.videoBufferSize.isBlank()) {
                    warnings += "Set a buffer size (for example 8M) when using a maximum bitrate."
                }
            }
            if (platformName == "Android" && codec.id.endsWith("_nvenc")) {
                errors += "NVENC needs a desktop NVIDIA GPU. Pick libx264 or libx265 on Android."
            } else if (codec.id.endsWith("_nvenc")) {
                warnings += "NVENC needs a compatible NVIDIA GPU and driver. FFmpeg will report an error if it is missing."
            }
            if (spec.videoCodec == "gif" && spec.container != "gif") {
                errors += "The GIF codec needs the GIF container."
            }
            if (container.id == "webm" && spec.videoCodec !in listOf("libvpx-vp9", "libvpx", "libaom-av1")) {
                errors += "WebM can hold VP9, VP8 or AV1 video. Pick one of those codecs or switch container."
            }
            if (spec.pixelFormat !in VideoCodecCatalog.pixelFormats) {
                errors += "Pick a valid pixel format."
            }
        }

        if (videoEncode || forceGif) {
            when (spec.resolution) {
                ResolutionMode.CUSTOM -> {
                    val w = spec.customWidth.trim().toIntOrNull()
                    val h = spec.customHeight.trim().toIntOrNull()
                    if (w == null || h == null || w !in 16..16384 || h !in 16..16384) {
                        errors += "Custom width and height must be whole numbers between 16 and 16384."
                    } else if (w % 2 != 0 || h % 2 != 0) {
                        warnings += "Odd dimensions can fail with H.264 and H.265. Even values are safer."
                    }
                }
                else -> Unit
            }
            if (spec.fpsMode == FpsMode.SET) {
                val fps = spec.fps.trim().toDoubleOrNull()
                if (fps == null || fps < 1.0 || fps > 240.0) errors += "Frame rate must be between 1 and 240."
            }
            if (spec.cropEnabled) {
                val w = spec.cropWidth.trim().toIntOrNull()
                val h = spec.cropHeight.trim().toIntOrNull()
                val x = spec.cropX.trim().toIntOrNull()
                val y = spec.cropY.trim().toIntOrNull()
                if (w == null || h == null || w <= 0 || h <= 0) {
                    errors += "Crop width and height must be positive whole numbers."
                }
                if (x == null || y == null || x < 0 || y < 0) {
                    errors += "Crop X and Y must be zero or positive whole numbers."
                }
            }
            if (spec.watermarkEnabled) {
                if (spec.watermarkPath.isBlank()) {
                    errors += "Choose a watermark image, or turn the watermark off."
                }
                if (spec.watermarkOpacity !in 1..100) {
                    errors += "Watermark opacity must be between 1 and 100 percent."
                }
            }
        } else if (!audioOnly) {
            if (spec.watermarkEnabled) {
                errors += "A watermark needs video Encode. Set video to Encode or turn the watermark off."
            } else if (FfmpegSpecRules.hasVideoAdjustments(spec)) {
                warnings += "Video filters are skipped while video is set to Copy or Off."
            }
        }

        if (audioEncode) {
            if (spec.audioBitrate.isNotBlank() && !bitrateRegex.matches(spec.audioBitrate.trim())) {
                errors += "Audio bitrate must look like 128k or 192k."
            }
            if (spec.audioSampleRate != "auto" && spec.audioSampleRate.toIntOrNull() == null) {
                errors += "Pick a valid audio sample rate."
            }
            if (spec.audioChannels != "auto" && spec.audioChannels.toIntOrNull() == null) {
                errors += "Pick a valid channel layout."
            }
        }
        if (spec.audioVolume !in 0..300) errors += "Volume must stay between 0 and 300 percent."
        if (spec.threads.isNotBlank()) {
            val t = spec.threads.trim().toIntOrNull()
            if (t == null || t !in 1..64) errors += "Threads must be a whole number between 1 and 64."
        }
        if (spec.brightness !in -100..100 || spec.contrast !in -100..100) {
            errors += "Brightness and contrast must stay between -100 and 100."
        }
        if (spec.saturation !in 0..300) errors += "Saturation must stay between 0 and 300 percent."

        return ValidationResult(errors, warnings)
    }

    fun validateYtDlp(spec: YtDlpSpec): ValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val url = spec.url.trim()
        if (url.isEmpty()) {
            errors += "Paste a video or playlist link first."
        } else if (url.any { it.isWhitespace() }) {
            errors += "A link cannot contain spaces."
        }
        if (spec.outputDir.isBlank()) errors += "Choose an output folder."
        if (spec.outputTemplate.isBlank()) {
            errors += "Enter an output filename template."
        } else if (!spec.outputTemplate.contains("%(ext)s")) {
            warnings += "Add %(ext)s to the filename template so extensions stay correct."
        }
        if (spec.concurrentFragments !in 1..16) errors += "Concurrent fragments must be between 1 and 16."
        if (spec.retries !in 0..50) errors += "Retries must be between 0 and 50."
        if (spec.audioQuality !in 0..10) errors += "Audio quality must be between 0 and 10."
        if (spec.rateLimit.isNotBlank() && !bitrateRegex.matches(spec.rateLimit.trim())) {
            errors += "Rate limit must look like 500K or 2M, or stay empty."
        }
        if (spec.playlist && spec.playlistItems.isNotBlank() && !Regex("""^[0-9,\-:\s]+$""").matches(spec.playlistItems.trim())) {
            errors += "Playlist items must look like 1-3,7 or leave it empty for all."
        }
        if (spec.customFormat.isNotBlank() && spec.formatId.isNotBlank()) {
            warnings += "Custom format overrides the format chosen from the list."
        }
        if (spec.cookiesFromBrowser !in CookieBrowsers.all.map { it.id }) {
            errors += "Pick a valid browser for cookies."
        }
        if (spec.mode == DownloadMode.AUDIO_ONLY && spec.audioFormat !in YtAudioFormats.all.map { it.id }) {
            errors += "Pick a valid audio format."
        }
        if (spec.mode != DownloadMode.AUDIO_ONLY && spec.mergeContainer !in MergeContainers.all.map { it.id }) {
            errors += "Pick a valid merge container."
        }
        return ValidationResult(errors, warnings)
    }

    fun describeQuality(info: VideoCodecInfo): String = when (info.qualityFlag) {
        QualityFlag.CRF -> "CRF ${info.minQuality} to ${info.maxQuality}. Lower keeps more detail."
        QualityFlag.CQ -> "CQ ${info.minQuality} to ${info.maxQuality}. Lower keeps more detail."
        QualityFlag.QSCALE -> "Quality scale ${info.minQuality} to ${info.maxQuality}. 1 is best."
        QualityFlag.NONE -> "No quality slider for this codec."
    }
}
