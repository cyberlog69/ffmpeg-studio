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
                    QualityFlag.QVBR -> if (spec.rateControl == RateControl.QUALITY) {
                        args += listOf("-rc", "qvbr", "-qvbr_quality_level", spec.quality.toString())
                    } else {
                        appendVideoBitrate(args, spec)
                    }
                    QualityFlag.ICQ -> if (spec.rateControl == RateControl.QUALITY) {
                        args += "-global_quality"
                        args += spec.quality.toString()
                    } else {
                        appendVideoBitrate(args, spec)
                    }
                    QualityFlag.QSCALE -> if (spec.rateControl == RateControl.QUALITY) {
                        args += "-q:v"
                        args += spec.quality.toString()
                    } else {
                        appendVideoBitrate(args, spec)
                    }
                    QualityFlag.BITRATE -> {
                        if (info.id.endsWith("_mediacodec")) args += listOf("-bitrate_mode", "vbr")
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

object CombineCommands {
    fun preview(args: List<String>): String = ShellArgs.join(listOf("ffmpeg") + args)

    fun outputName(spec: CombineSpec): String =
        PathUtil.sanitizeFileName(spec.outputName.ifBlank { "combined" })

    fun outputPath(spec: CombineSpec, dir: String): String {
        val ext = ContainerCatalog.byId(spec.container).extension
        return PathUtil.join(dir, "${outputName(spec)}.$ext")
    }

    fun listPath(spec: CombineSpec, dir: String): String =
        PathUtil.join(dir, "${outputName(spec)}.concat.txt")

    fun concatListContent(inputs: List<String>): String = inputs
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("") { "file '${it.replace("'", "'\\''")}'\n" }

    fun buildArgs(spec: CombineSpec, listPath: String, outputPath: String): List<String> {
        val container = ContainerCatalog.byId(spec.container)
        val args = mutableListOf<String>()
        args += "-hide_banner"
        args += "-nostdin"
        args += if (spec.overwrite) "-y" else "-n"
        args += "-loglevel"
        args += "info"
        args += "-f"
        args += "concat"
        args += "-safe"
        args += "0"
        args += "-i"
        args += listPath
        when (spec.mode) {
            CombineMode.COPY -> {
                args += "-c"
                args += "copy"
            }
            CombineMode.REENCODE -> {
                if (container.audioOnly) {
                    args += "-vn"
                    appendReencodeAudio(args, container.id, spec.audioBitrate)
                } else {
                    appendReencodeVideo(args, container.id, spec.quality, spec.preset.trim())
                    appendReencodeAudio(args, container.id, spec.audioBitrate)
                    if (container.fastStartCapable) {
                        args += "-movflags"
                        args += "+faststart"
                    }
                }
            }
        }
        args += ShellArgs.tokenize(spec.extraArgs)
        args += outputPath
        return args
    }
}

object SplitCommands {
    fun preview(args: List<String>): String = ShellArgs.join(listOf("ffmpeg") + args)

    fun prefix(spec: SplitSpec): String =
        PathUtil.sanitizeFileName(spec.outputName.ifBlank { "part" })

    fun extension(spec: SplitSpec): String = ContainerCatalog.byId(spec.container).extension

    /** A parsed range: start seconds and an optional end (null means to the end of the file). */
    data class Range(val start: Double, val end: Double?)

    fun parseRanges(text: String): List<Range> {
        val ranges = mutableListOf<Range>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val dash = line.indexOf('-')
            if (dash <= 0) throw EngineException("Range \"$line\" needs a dash, for example 00:00-00:30 or 00:30-end.")
            val start = Validation.parseTimeToSeconds(line.substring(0, dash))
                ?: throw EngineException("Start time on \"$line\" must look like 12.5, 01:30 or 00:01:30.5.")
            val endText = line.substring(dash + 1).trim()
            val end = when {
                endText.isEmpty() || endText.equals("end", ignoreCase = true) -> null
                else -> Validation.parseTimeToSeconds(endText)
                    ?: throw EngineException("End time on \"$line\" must look like 12.5, 01:30, 00:01:30.5 or end.")
            }
            if (end != null && end <= start) {
                throw EngineException("Range \"$line\" must end after it starts.")
            }
            ranges += Range(start, end)
        }
        if (ranges.isEmpty()) {
            throw EngineException("Add at least one range, one per line, for example 00:00-00:30.")
        }
        if (ranges.size > 50) {
            throw EngineException("Split into 50 ranges or fewer at a time.")
        }
        return ranges
    }

    fun rangeOutputName(spec: SplitSpec, index: Int): String =
        "${prefix(spec)}-${(index + 1).toString().padStart(2, '0')}.${extension(spec)}"

    fun segmentPattern(spec: SplitSpec, dir: String): String =
        PathUtil.join(dir, "${prefix(spec)}-%02d.${extension(spec)}")

    fun buildSegmentArgs(spec: SplitSpec, inputPath: String, pattern: String, segmentTime: String, segmentSeconds: Double): List<String> {
        val container = ContainerCatalog.byId(spec.container)
        val args = mutableListOf<String>()
        args += "-hide_banner"
        args += "-nostdin"
        args += if (spec.overwrite) "-y" else "-n"
        args += "-loglevel"
        args += "info"
        args += "-i"
        args += inputPath
        appendSplitCodecArgs(args, spec)
        if (spec.reencode && !container.audioOnly) {
            args += "-force_key_frames"
            args += "expr:gte(t,n_forced*${trimNumber(segmentSeconds, 3)})"
        }
        args += ShellArgs.tokenize(spec.extraArgs)
        args += "-f"
        args += "segment"
        args += "-segment_time"
        args += segmentTime
        args += "-reset_timestamps"
        args += "1"
        args += "-segment_start_number"
        args += "1"
        args += pattern
        return args
    }

    fun buildRangeArgs(spec: SplitSpec, inputPath: String, start: Double, end: Double?, outputPath: String): List<String> {
        val args = mutableListOf<String>()
        args += "-hide_banner"
        args += "-nostdin"
        args += if (spec.overwrite) "-y" else "-n"
        args += "-loglevel"
        args += "info"
        args += "-ss"
        args += trimNumber(start, 3)
        args += "-i"
        args += inputPath
        if (end != null) {
            args += "-t"
            args += trimNumber((end - start).coerceAtLeast(0.0), 3)
        }
        appendSplitCodecArgs(args, spec)
        args += ShellArgs.tokenize(spec.extraArgs)
        args += outputPath
        return args
    }

    private fun appendSplitCodecArgs(args: MutableList<String>, spec: SplitSpec) {
        val container = ContainerCatalog.byId(spec.container)
        if (spec.reencode) {
            if (container.audioOnly) {
                args += "-vn"
                appendReencodeAudio(args, container.id, spec.audioBitrate)
            } else {
                appendReencodeVideo(args, container.id, spec.quality, spec.preset.trim())
                appendReencodeAudio(args, container.id, spec.audioBitrate)
            }
        } else {
            args += "-c"
            args += "copy"
        }
    }
}

private fun audioCodecForContainer(containerId: String): String = when (containerId) {
    "mp3" -> "libmp3lame"
    "m4a" -> "aac"
    "flac" -> "flac"
    "wav" -> "pcm_s16le"
    "opus" -> "libopus"
    "ogg" -> "libvorbis"
    "webm" -> "libopus"
    else -> "aac"
}

private fun appendReencodeVideo(args: MutableList<String>, containerId: String, quality: Int, preset: String) {
    if (containerId == "webm") {
        args += "-c:v"
        args += "libvpx-vp9"
        args += "-crf"
        args += quality.coerceIn(0, 63).toString()
        args += "-b:v"
        args += "0"
    } else {
        args += "-c:v"
        args += "libx264"
        args += "-preset"
        args += preset
        args += "-crf"
        args += quality.coerceIn(0, 51).toString()
        args += "-pix_fmt"
        args += "yuv420p"
    }
}

private fun appendReencodeAudio(args: MutableList<String>, containerId: String, bitrate: String) {
    val codec = audioCodecForContainer(containerId)
    args += "-c:a"
    args += codec
    if (AudioCodecCatalog.byId(codec).supportsBitrate && bitrate.isNotBlank()) {
        args += "-b:a"
        args += bitrate.trim()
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
            val hasQuality = codec.qualityFlag != QualityFlag.NONE && codec.qualityFlag != QualityFlag.BITRATE
            if (hasQuality && spec.rateControl == RateControl.QUALITY) {
                if (spec.quality !in codec.minQuality..codec.maxQuality) {
                    errors += "${codec.label} quality must be between ${codec.minQuality} and ${codec.maxQuality}."
                }
            }
            val needsBitrate = codec.qualityFlag == QualityFlag.BITRATE ||
                (spec.rateControl == RateControl.BITRATE && codec.supportsBitrate)
            if (needsBitrate) {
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
            when (codec.platform) {
                CodecPlatform.DESKTOP -> if (platformName == "Android") {
                    errors += "${desktopGpuName(codec.id)} needs a desktop ${desktopGpuRequirement(codec.id)} and is not available on Android. Pick libx264, libx265 or a MediaCodec codec."
                } else {
                    warnings += "${desktopGpuName(codec.id)} needs a compatible ${desktopGpuRequirement(codec.id)} and driver. FFmpeg will report an error if it is missing."
                }
                CodecPlatform.ANDROID -> if (platformName == "Android") {
                    warnings += "Android MediaCodec uses the device hardware encoder. Support varies by phone; FFmpeg will report an error if it is missing."
                } else {
                    errors += "Android MediaCodec encoding is only available on Android. Pick a desktop codec."
                }
                CodecPlatform.ALL -> Unit
            }
            if (spec.videoCodec == "gif" && spec.container != "gif") {
                errors += "The GIF codec needs the GIF container."
            }
            if (container.id == "webm" && !VideoCodecCatalog.fitsContainer(spec.videoCodec, container.id)) {
                errors += "WebM can hold VP9, VP8 or AV1 video. Pick one of those codecs or switch container."
            }
            if (spec.pixelFormat !in VideoCodecCatalog.pixelFormats) {
                errors += "Pick a valid pixel format."
            } else if (spec.videoCodec.endsWith("_mediacodec") && spec.pixelFormat !in listOf("auto", "yuv420p")) {
                errors += "MediaCodec encoders need an 8-bit 4:2:0 pixel format. Pick Auto or yuv420p."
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

    fun validateCombine(spec: CombineSpec): ValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val container = ContainerCatalog.byId(spec.container)
        if (spec.inputs.count { it.isNotBlank() } < 2) {
            errors += "Add at least two files to combine."
        }
        if (spec.inputs.any { it.isBlank() }) {
            errors += "Remove the empty file rows before running."
        }
        if (spec.outputDir.isBlank()) errors += "Choose an output folder."
        if (spec.outputName.isBlank()) errors += "Name the combined file."
        if (container.gif) {
            errors += "GIF is not supported for combining. Pick a video or audio container."
        }
        if (spec.mode == CombineMode.REENCODE) {
            if (!container.audioOnly) {
                val maxQuality = if (container.id == "webm") 63 else 51
                if (spec.quality !in 0..maxQuality) {
                    errors += "Quality must be between 0 and $maxQuality."
                }
                if (container.id != "webm" && spec.preset.trim() !in VideoCodecCatalog.x264Presets) {
                    errors += "Pick a valid preset: ${VideoCodecCatalog.x264Presets.joinToString(", ")}."
                }
            }
            if (spec.audioBitrate.isNotBlank() && !bitrateRegex.matches(spec.audioBitrate.trim())) {
                errors += "Audio bitrate must look like 128k or 192k."
            }
        } else {
            warnings += "Copy mode keeps streams untouched. Every input should use the same codecs, size and frame rate, or playback may break."
        }
        return ValidationResult(errors, warnings)
    }

    fun validateSplit(spec: SplitSpec): ValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val container = ContainerCatalog.byId(spec.container)
        if (spec.input.isBlank()) errors += "Choose a source file or enter its path."
        if (spec.outputDir.isBlank()) errors += "Choose an output folder."
        if (spec.outputName.isBlank()) errors += "Name the output files."
        if (container.gif) {
            errors += "GIF is not supported for splitting. Pick a video or audio container."
        }
        when (spec.mode) {
            SplitMode.SEGMENTS -> {
                val seconds = parseTimeToSeconds(spec.segmentSeconds)
                if (seconds == null || seconds <= 0.0) {
                    errors += "Segment length must be a positive time such as 60 or 01:30."
                }
            }
            SplitMode.RANGES -> {
                try {
                    SplitCommands.parseRanges(spec.ranges)
                } catch (t: EngineException) {
                    errors += t.message ?: "The ranges could not be read."
                }
            }
        }
        if (spec.reencode) {
            if (!container.audioOnly) {
                val maxQuality = if (container.id == "webm") 63 else 51
                if (spec.quality !in 0..maxQuality) {
                    errors += "Quality must be between 0 and $maxQuality."
                }
                if (container.id != "webm" && spec.preset.trim() !in VideoCodecCatalog.x264Presets) {
                    errors += "Pick a valid preset: ${VideoCodecCatalog.x264Presets.joinToString(", ")}."
                }
            }
            if (spec.audioBitrate.isNotBlank() && !bitrateRegex.matches(spec.audioBitrate.trim())) {
                errors += "Audio bitrate must look like 128k or 192k."
            }
        } else {
            warnings += "Stream copy cuts at the nearest keyframe, so segment lengths and range edges can be slightly off. Turn on Re-encode for exact cuts."
        }
        return ValidationResult(errors, warnings)
    }

    private fun desktopGpuName(codecId: String): String = when {
        codecId.endsWith("_nvenc") -> "NVIDIA NVENC"
        codecId.endsWith("_qsv") -> "Intel Quick Sync"
        codecId.endsWith("_amf") -> "AMD AMF"
        else -> "Desktop hardware"
    }

    private fun desktopGpuRequirement(codecId: String): String = when {
        codecId.endsWith("_nvenc") -> "NVIDIA GPU"
        codecId.endsWith("_qsv") -> "Intel GPU"
        codecId.endsWith("_amf") -> "AMD GPU"
        else -> "GPU"
    }

    fun describeQuality(info: VideoCodecInfo): String = when (info.qualityFlag) {
        QualityFlag.CRF -> "CRF ${info.minQuality} to ${info.maxQuality}. Lower keeps more detail."
        QualityFlag.CQ -> "CQ ${info.minQuality} to ${info.maxQuality}. Lower keeps more detail."
        QualityFlag.QVBR -> "QVBR ${info.minQuality} to ${info.maxQuality}. Lower keeps more detail."
        QualityFlag.ICQ -> "ICQ ${info.minQuality} to ${info.maxQuality}. Lower keeps more detail."
        QualityFlag.QSCALE -> "Quality scale ${info.minQuality} to ${info.maxQuality}. 1 is best."
        QualityFlag.BITRATE -> "Uses the video bitrate instead of a quality value."
        QualityFlag.NONE -> "No quality slider for this codec."
    }
}
