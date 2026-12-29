package com.praveen.ffmpegstudio.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommandBuilderTest {
    @Test
    fun webMp4UsesH264AacAndFastStart() {
        val spec = FfmpegSpec(
            input = "in.mov",
            outputDir = "out",
            outputName = "clip",
            container = "mp4",
            videoCodec = "libx264",
            quality = 23,
            preset = "medium",
            tune = "film",
            pixelFormat = "yuv420p",
            resolution = ResolutionMode.P720,
            fpsMode = FpsMode.SET,
            fps = "30",
            audioCodec = "aac",
            audioBitrate = "192k",
            fastStart = true,
        )
        val args = FfmpegCommands.buildArgs(spec, "C:/media/in.mov", "C:/out/clip.mp4")
        assertEquals("C:/out/clip.mp4", args.last())
        assertEquals("-y", args[args.indexOf("-y")])
        assertSequence(args, listOf("-ss"), absent = true)
        assertSequence(args, listOf("-i", "C:/media/in.mov"))
        assertSequence(args, listOf("-c:v", "libx264"))
        assertSequence(args, listOf("-crf", "23"))
        assertSequence(args, listOf("-preset", "medium"))
        assertSequence(args, listOf("-tune", "film"))
        assertSequence(args, listOf("-pix_fmt", "yuv420p"))
        assertSequence(args, listOf("-preset", "medium"))
        assertSequence(args, listOf("-vf", "scale=-2:720,fps=30"))
        assertSequence(args, listOf("-c:a", "aac", "-b:a", "192k"))
        assertSequence(args, listOf("-movflags", "+faststart"))
        assertSequence(args, listOf("-sn"))
    }

    @Test
    fun trimClipAndWatermarkUseFilterGraphAndMaps() {
        val spec = FfmpegSpec(
            input = "in.mp4",
            startTime = "00:00:02.5",
            duration = "4",
            outputName = "wm",
            cropEnabled = true,
            cropWidth = "640",
            cropHeight = "360",
            cropX = "10",
            cropY = "20",
            videoCodec = "libx264",
            resolution = ResolutionMode.P1080,
            rotation = RotationMode.ROTATE_90_CW,
            speed = 1.25f,
            brightness = 10,
            contrast = -10,
            saturation = 120,
            deinterlace = true,
            denoise = true,
            watermarkEnabled = true,
            watermarkPath = "C:/media/logo.png",
            watermarkPosition = WatermarkPosition.BOTTOM_RIGHT,
            watermarkOpacity = 70,
            audioCodec = "aac",
            audioBitrate = "128k",
            subtitleMode = SubtitleMode.COPY,
        )
        val args = FfmpegCommands.buildArgs(spec, "C:/media/in.mp4", "C:/out/wm.mp4", "C:/media/logo.png")
        assertSequence(args, listOf("-ss", "00:00:02.5"))
        val inputIndex = args.indexOf("-i")
        assertTrue(inputIndex >= 0)
        assertEquals("C:/media/logo.png", args[args.lastIndexOf("-i") + 1])
        assertSequence(args, listOf("-t", "4"))
        val graph = args[args.indexOf("-filter_complex") + 1]
        assertTrue(graph.startsWith("[0:v]yadif,crop=640:360:10:20,scale=-2:1080,transpose=1,setpts=PTS/1.25,eq=contrast=0.9:brightness=0.1:saturation=1.2,hqdn3d[vbase];"))
        assertTrue(graph.contains("colorchannelmixer=aa=0.7"))
        assertTrue(graph.contains("overlay=W-w-24:H-h-24[vout]"))
        assertSequence(args, listOf("-map", "[vout]", "-map", "0:a?", "-map", "0:s?"))
        val af = args[args.indexOf("-af") + 1]
        assertEquals("atempo=1.25", af)
        assertSequence(args, listOf("-c:s", "mov_text"))
    }

    @Test
    fun audioSpeedFiltersApplyTempoWhenOnlyAudioEncoding() {
        val spec = FfmpegSpec(input = "in.mp4", outputDir = "out", outputName = "song", container = "mp3", audioCodec = "libmp3lame", audioBitrate = "192k", audioVolume = 150, loudnorm = true, speed = 1.5f)
        val args = FfmpegCommands.buildArgs(spec, "in.mp4", "out/song.mp3")
        assertSequence(args, listOf("-vn"))
        assertSequence(args, listOf("-c:a", "libmp3lame", "-b:a", "192k"))
        assertSequence(args, listOf("-af", "volume=1.5,loudnorm=I=-16:TP=-1.5:LRA=11,atempo=1.5"))
        assertSequence(args, listOf("-sn"))
        assertFalse(args.contains("-c:v"))
    }

    @Test
    fun gifContainerIgnoresAudioAndQualityControls() {
        val spec = FfmpegSpec(input = "clip.mp4", outputDir = "out", outputName = "anim", container = "gif", videoCodec = "libx264", resolution = ResolutionMode.P480, fpsMode = FpsMode.SET, fps = "12", audioMode = AudioMode.ENCODE)
        val args = FfmpegCommands.buildArgs(spec, "clip.mp4", "out/anim.gif")
        assertSequence(args, listOf("-c:v", "gif"))
        assertSequence(args, listOf("-vf", "scale=-2:480,fps=12"))
        assertSequence(args, listOf("-an"))
        assertFalse(args.contains("-crf"))
        assertFalse(args.contains("-movflags"))
        assertFalse(args.contains("-c:a"))
    }

    @Test
    fun copyRemuxSkipsFiltersAndKeepsAllStreams() {
        val spec = FfmpegSpec(input = "in.mkv", outputDir = "out", outputName = "remux", container = "mkv", videoMode = VideoMode.COPY, audioMode = AudioMode.COPY, subtitleMode = SubtitleMode.COPY, cropEnabled = true, overwrite = false)
        val args = FfmpegCommands.buildArgs(spec, "in.mkv", "out/remux.mkv")
        assertEquals("-n", args[args.indexOf("-n")])
        assertSequence(args, listOf("-c:v", "copy"))
        assertSequence(args, listOf("-c:a", "copy"))
        assertSequence(args, listOf("-c:s", "copy"))
        assertFalse(args.contains("-vf"))
        assertFalse(args.contains("-filter_complex"))
        val validation = Validation.validateFfmpeg(spec)
        assertTrue(validation.ok)
        assertTrue(validation.warnings.any { it.contains("filters are skipped", ignoreCase = true) })
    }

    @Test
    fun bitrateModeWritesRateControlOptions() {
        val spec = FfmpegSpec(input = "a.mp4", outputDir = "out", outputName = "a", videoCodec = "libx264", rateControl = RateControl.BITRATE, videoBitrate = "4M", videoMinRate = "2M", videoMaxRate = "6M", videoBufferSize = "8M")
        val args = FfmpegCommands.buildArgs(spec, "a.mp4", "out/a.mp4")
        assertFalse(args.contains("-crf"))
        assertSequence(args, listOf("-b:v", "4M", "-minrate", "2M", "-maxrate", "6M", "-bufsize", "8M"))
    }

    @Test
    fun audioOnlyContainerForcesNoVideoAndRejectsAudioOff() {
        val spec = FfmpegSpec(input = "a.mp4", outputDir = "out", outputName = "track", container = "mp3", audioMode = AudioMode.ENCODE, audioCodec = "libmp3lame")
        val args = FfmpegCommands.buildArgs(spec, "a.mp4", "out/track.mp3")
        assertSequence(args, listOf("-vn"))
        assertFalse(args.contains("-c:v"))
        val invalid = spec.copy(audioMode = AudioMode.DISABLE)
        assertFalse(Validation.validateFfmpeg(invalid).ok)
    }

    @Test
    fun combineCopyUsesConcatDemuxerAndCopy() {
        val spec = CombineSpec(
            inputs = listOf("a.mp4", "b.mp4"),
            outputDir = "out",
            outputName = "Full: Movie",
            container = "mp4",
            mode = CombineMode.COPY,
        )
        val listPath = CombineCommands.listPath(spec, "out")
        val output = CombineCommands.outputPath(spec, "out")
        assertEquals("out/Full_ Movie.concat.txt", listPath)
        assertEquals("out/Full_ Movie.mp4", output)
        val args = CombineCommands.buildArgs(spec, listPath, output)
        assertEquals(output, args.last())
        assertSequence(args, listOf("-f", "concat", "-safe", "0", "-i", listPath))
        assertSequence(args, listOf("-c", "copy"))
        assertFalse(args.contains("-movflags"))
        val content = CombineCommands.concatListContent(spec.inputs)
        assertEquals("file 'a.mp4'\nfile 'b.mp4'\n", content)
        val quoted = CombineCommands.concatListContent(listOf("it's.mp4"))
        assertEquals("file 'it'\\''s.mp4'\n", quoted)
        val validation = Validation.validateCombine(spec)
        assertTrue(validation.ok)
        assertTrue(validation.warnings.isNotEmpty())
    }

    @Test
    fun combineReencodePicksCodecsPerContainer() {
        val base = CombineSpec(inputs = listOf("a.mp4", "b.mp4"), outputDir = "out", mode = CombineMode.REENCODE, quality = 23, preset = "medium", audioBitrate = "192k")
        val mp4 = CombineCommands.buildArgs(base, "out/l.txt", "out/c.mp4")
        assertSequence(mp4, listOf("-c:v", "libx264", "-preset", "medium", "-crf", "23"))
        assertSequence(mp4, listOf("-c:a", "aac", "-b:a", "192k"))
        assertSequence(mp4, listOf("-movflags", "+faststart"))
        val webm = CombineCommands.buildArgs(base.copy(container = "webm"), "out/l.txt", "out/c.webm")
        assertSequence(webm, listOf("-c:v", "libvpx-vp9", "-crf", "23", "-b:v", "0"))
        assertSequence(webm, listOf("-c:a", "libopus"))
        assertFalse(webm.contains("-movflags"))
        val mp3 = CombineCommands.buildArgs(base.copy(container = "mp3"), "out/l.txt", "out/c.mp3")
        assertSequence(mp3, listOf("-vn"))
        assertSequence(mp3, listOf("-c:a", "libmp3lame", "-b:a", "192k"))
        assertFalse(mp3.contains("-c:v"))
        val flac = CombineCommands.buildArgs(base.copy(container = "flac", audioBitrate = "192k"), "out/l.txt", "out/c.flac")
        assertSequence(flac, listOf("-c:a", "flac"))
        assertFalse(flac.contains("-b:a"))
        assertFalse(Validation.validateCombine(base.copy(inputs = listOf("a.mp4"))).ok)
        assertFalse(Validation.validateCombine(base.copy(container = "gif")).ok)
        assertFalse(Validation.validateCombine(base.copy(preset = "turbo")).ok)
        assertFalse(Validation.validateCombine(base.copy(audioBitrate = "fast")).ok)
        assertTrue(Validation.validateCombine(base).ok)
    }

    @Test
    fun splitRangesParseStrictly() {
        val ranges = SplitCommands.parseRanges("00:00-00:30\n00:30-end\n\n45-1:30")
        assertEquals(3, ranges.size)
        assertEquals(SplitCommands.Range(0.0, 30.0), ranges[0])
        assertEquals(SplitCommands.Range(30.0, null), ranges[1])
        assertEquals(SplitCommands.Range(45.0, 90.0), ranges[2])
        assertFailsWith<EngineException> { SplitCommands.parseRanges("00:30-00:10") }
        assertFailsWith<EngineException> { SplitCommands.parseRanges("abc") }
        assertFailsWith<EngineException> { SplitCommands.parseRanges("   ") }
        assertFailsWith<EngineException> { SplitCommands.parseRanges("0-5\n".repeat(60)) }
    }

    @Test
    fun splitSegmentArgsUseSegmentMuxer() {
        val spec = SplitSpec(input = "in.mp4", outputDir = "out", outputName = "part", container = "mp4", segmentSeconds = "01:00", mode = SplitMode.SEGMENTS, reencode = false)
        val pattern = SplitCommands.segmentPattern(spec, "out")
        assertEquals("out/part-%02d.mp4", pattern)
        val args = SplitCommands.buildSegmentArgs(spec, "in.mp4", pattern, "01:00", 60.0)
        assertEquals(pattern, args.last())
        assertSequence(args, listOf("-f", "segment", "-segment_time", "01:00", "-reset_timestamps", "1", "-segment_start_number", "1"))
        assertSequence(args, listOf("-c", "copy"))
        assertFalse(args.contains("-force_key_frames"))
        val reencoded = spec.copy(reencode = true, quality = 20, preset = "fast")
        val args2 = SplitCommands.buildSegmentArgs(reencoded, "in.mp4", pattern, "60", 60.0)
        assertSequence(args2, listOf("-force_key_frames", "expr:gte(t,n_forced*60)"))
        assertSequence(args2, listOf("-c:v", "libx264", "-preset", "fast", "-crf", "20"))
        val validation = Validation.validateSplit(spec)
        assertTrue(validation.ok)
        assertTrue(validation.warnings.isNotEmpty())
    }

    @Test
    fun splitRangeArgsCutAndConvert() {
        val spec = SplitSpec(input = "in.mp4", outputDir = "out", outputName = "cut", container = "mp4", mode = SplitMode.RANGES, ranges = "0-10\n10-end", reencode = true, quality = 20, preset = "fast")
        assertEquals("cut-01.mp4", SplitCommands.rangeOutputName(spec, 0))
        assertEquals("cut-02.mp4", SplitCommands.rangeOutputName(spec, 1))
        val args = SplitCommands.buildRangeArgs(spec, "in.mp4", 10.0, 20.0, "out/cut-02.mp4")
        assertEquals("out/cut-02.mp4", args.last())
        assertSequence(args, listOf("-ss", "10"))
        assertSequence(args, listOf("-t", "10"))
        assertSequence(args, listOf("-c:v", "libx264"))
        val openEnded = SplitCommands.buildRangeArgs(spec, "in.mp4", 10.0, null, "out/cut-02.mp4")
        assertFalse(openEnded.contains("-t"))
        val audioOnly = spec.copy(container = "mp3", reencode = true)
        val audioArgs = SplitCommands.buildRangeArgs(audioOnly, "in.mp4", 0.0, 5.0, "out/cut-01.mp3")
        assertSequence(audioArgs, listOf("-vn"))
        assertFalse(Validation.validateSplit(spec.copy(segmentSeconds = "", ranges = "bad")).ok)
        assertTrue(Validation.validateSplit(spec).ok)
    }

    @Test
    fun shellTokenizerHandlesQuotesAndSpaces() {
        val tokens = ShellArgs.tokenize("""-vf "scale=1280:720,fps=30" --metadata title='My clip' -shortest""")
        assertEquals(listOf("-vf", "scale=1280:720,fps=30", "--metadata", "title=My clip", "-shortest"), tokens)
        assertEquals(listOf("C:\\My Videos\\a.mp4"), ShellArgs.tokenize("\"C:\\My Videos\\a.mp4\""))
        assertEquals("\"C:\\My Videos\\a.mp4\"", ShellArgs.quote("C:\\My Videos\\a.mp4"))
        assertEquals("C:/out/a.mp4", ShellArgs.quote("C:/out/a.mp4"))
    }

    @Test
    fun tempoChainStaysInsideFilterRange() {
        assertEquals(listOf("atempo=1.5"), FfmpegCommands.atempoChain(1.5))
        assertEquals(listOf("atempo=2", "atempo=2"), FfmpegCommands.atempoChain(4.0))
        assertEquals(listOf("atempo=0.5", "atempo=0.5"), FfmpegCommands.atempoChain(0.25))
        assertEquals(listOf("atempo=2", "atempo=1.75"), FfmpegCommands.atempoChain(3.5))
    }

    @Test
    fun validationCatchesBadTimesBitratesAndWebmCodec() {
        val spec = FfmpegSpec(
            input = "in.mp4",
            outputDir = "out",
            outputName = "x",
            container = "webm",
            videoCodec = "libx264",
            startTime = "1:75",
            duration = "-2",
            rateControl = RateControl.BITRATE,
            videoBitrate = "fast",
        )
        val result = Validation.validateFfmpeg(spec)
        assertFalse(result.ok)
        assertTrue(result.errors.any { it.contains("Start time") })
        assertTrue(result.errors.any { it.contains("Duration") })
        assertTrue(result.errors.any { it.contains("WebM") })
        assertTrue(result.errors.any { it.contains("Video bitrate") })
        assertNotNull(Validation.parseTimeToSeconds("01:02:03.5"))
        assertEquals(5.0, Validation.parseTimeToSeconds("5"))
        assertNull(Validation.parseTimeToSeconds("1:75"))
    }

    @Test
    fun presetsKeepSourceFieldsAndApplyRecipe() {
        val current = FfmpegSpec(input = "in.mov", outputDir = "out", outputName = "my-clip", startTime = "2", duration = "5", container = "mkv", cropEnabled = true)
        val preset = Presets.all.first { it.id == "mp3" }
        val next = preset.apply(current)
        assertEquals("in.mov", next.input)
        assertEquals("out", next.outputDir)
        assertEquals("my-clip", next.outputName)
        assertEquals("2", next.startTime)
        assertEquals("5", next.duration)
        assertEquals("mp3", next.container)
        assertEquals(AudioMode.ENCODE, next.audioMode)
        assertEquals("libmp3lame", next.audioCodec)
        assertTrue(Validation.validateFfmpeg(next).ok)
    }

    @Test
    fun ffmpegParserReadsProgressAndSpeed() {
        val parser = FfmpegProgressParser(20.0)
        val update = parser.parse("frame=  120 fps= 60 q=28.0 size=  256kB time=00:00:05.50 bitrate= 381.2kbits/s speed=1.25x")
        assertNotNull(update)
        assertEquals(0.275f, update.progress!!, 0.001f)
        assertEquals("00:05 / 00:20 · 1.25x", update.text)
        assertNull(parser.parse("frame=  120 fps= 60 q=28.0 size=  256kB time=N/A bitrate=N/A speed=N/A"))
        assertNull(parser.parse("Input #0, mov,mp4,m4a,3gp,3g2,mj2"))
    }

    @Test
    fun hardwareEncodersBuildExpectedQualityArgs() {
        val nvenc = FfmpegSpec(
            input = "in.mp4",
            outputDir = "out",
            outputName = "out",
            videoCodec = "h264_nvenc",
            preset = VideoCodecCatalog.defaultPresetFor("h264_nvenc"),
        )
        val nvencArgs = FfmpegCommands.buildArgs(nvenc, "in.mp4", "out/out.mp4")
        assertSequence(nvencArgs, listOf("-c:v", "h264_nvenc"))
        assertSequence(nvencArgs, listOf("-rc", "vbr"))
        assertSequence(nvencArgs, listOf("-cq", "23"))
        assertSequence(nvencArgs, listOf("-b:v", "0"))
        assertSequence(nvencArgs, listOf("-preset", "p4"))

        val qsv = FfmpegSpec(
            input = "in.mp4",
            outputDir = "out",
            outputName = "out",
            videoCodec = "hevc_qsv",
            quality = 27,
            preset = VideoCodecCatalog.defaultPresetFor("hevc_qsv"),
        )
        val qsvArgs = FfmpegCommands.buildArgs(qsv, "in.mp4", "out/out.mp4")
        assertSequence(qsvArgs, listOf("-c:v", "hevc_qsv"))
        assertSequence(qsvArgs, listOf("-global_quality", "27"))
        assertSequence(qsvArgs, listOf("-preset", "medium"))

        val amf = FfmpegSpec(
            input = "in.mp4",
            outputDir = "out",
            outputName = "out",
            videoCodec = "av1_amf",
            quality = 30,
            preset = VideoCodecCatalog.defaultPresetFor("av1_amf"),
        )
        val amfArgs = FfmpegCommands.buildArgs(amf, "in.mp4", "out/out.mp4")
        assertSequence(amfArgs, listOf("-c:v", "av1_amf"))
        assertSequence(amfArgs, listOf("-rc", "qvbr"))
        assertSequence(amfArgs, listOf("-qvbr_quality_level", "30"))
        assertSequence(amfArgs, listOf("-preset", "balanced"))

        val media = FfmpegSpec(
            input = "in.mp4",
            outputDir = "out",
            outputName = "out",
            videoCodec = "h264_mediacodec",
            videoBitrate = "5M",
        )
        val mediaArgs = FfmpegCommands.buildArgs(media, "in.mp4", "out/out.mp4")
        assertSequence(mediaArgs, listOf("-c:v", "h264_mediacodec"))
        assertSequence(mediaArgs, listOf("-bitrate_mode", "vbr"))
        assertSequence(mediaArgs, listOf("-b:v", "5M"))
    }

    @Test
    fun hardwareValidationChecksPlatformBitratePixelFormatAndContainer() {
        val base = FfmpegSpec(input = "in.mp4", outputDir = "out", outputName = "out", container = "mp4")

        val mediaOnDesktop = Validation.validateFfmpeg(base.copy(videoCodec = "h264_mediacodec"), "Windows")
        assertTrue(mediaOnDesktop.errors.any { it.contains("only available on Android") })

        val nvencOnAndroid = Validation.validateFfmpeg(base.copy(videoCodec = "h264_nvenc", preset = "p4"), "Android")
        assertTrue(nvencOnAndroid.errors.any { it.contains("NVIDIA NVENC") && it.contains("not available on Android") })

        val missingBitrate = Validation.validateFfmpeg(base.copy(videoCodec = "h264_mediacodec", videoBitrate = ""), "Android")
        assertTrue(missingBitrate.errors.any { it.contains("video bitrate") })

        val okMedia = Validation.validateFfmpeg(base.copy(videoCodec = "h264_mediacodec", videoBitrate = "4M"), "Android")
        assertTrue(okMedia.ok)
        assertTrue(okMedia.warnings.any { it.contains("MediaCodec") })

        val badPixel = Validation.validateFfmpeg(base.copy(videoCodec = "h264_mediacodec", videoBitrate = "4M", pixelFormat = "yuv444p"), "Android")
        assertTrue(badPixel.errors.any { it.contains("4:2:0") })

        val av1NvencWebm = Validation.validateFfmpeg(base.copy(container = "webm", videoCodec = "av1_nvenc", preset = "p4"), "Windows")
        assertTrue(av1NvencWebm.ok, "unexpected errors: ${av1NvencWebm.errors}")

        val vp9MediaWebm = Validation.validateFfmpeg(base.copy(container = "webm", videoCodec = "vp9_mediacodec", videoBitrate = "4M"), "Android")
        assertTrue(vp9MediaWebm.ok, "unexpected errors: ${vp9MediaWebm.errors}")

        assertTrue(VideoCodecCatalog.fitsContainer("av1_qsv", "webm"))
        assertFalse(VideoCodecCatalog.fitsContainer("h264_qsv", "webm"))
        assertEquals("balanced", VideoCodecCatalog.defaultPresetFor("av1_amf"))
        assertEquals("veryfast", VideoCodecCatalog.presetsFor("h264_qsv").first())
    }

    @Test
    fun helpersFormatBytesAndClock() {
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.5 KB", formatBytes(1536))
        assertEquals("2 MB", formatBytes(2L * 1024 * 1024))
        assertEquals("01:05", formatClock(65.0))
        assertEquals("01:01:05", formatClock(3665.0))
        assertEquals("bad_name__", PathUtil.sanitizeFileName("  bad:name*?  "))
        assertEquals("output", PathUtil.sanitizeFileName("   "))
        assertEquals("a.b", PathUtil.sanitizeFileName("a.b... "))
        assertEquals("C:\\out\\a.mp4", PathUtil.join("C:\\out\\", "a.mp4"))
        assertEquals("C:/out/a.mp4", PathUtil.join("C:/out/", "a.mp4"))
    }
}

private fun assertSequence(args: List<String>, sequence: List<String>, absent: Boolean = false) {
    if (absent) {
        assertFalse(containsSequence(args, sequence), "Did not expect $sequence in $args")
        return
    }
    assertTrue(containsSequence(args, sequence), "Expected $sequence in $args")
}

private fun containsSequence(args: List<String>, sequence: List<String>): Boolean {
    if (sequence.isEmpty() || sequence.size > args.size) return false
    for (i in 0..(args.size - sequence.size)) {
        var matches = true
        for (j in sequence.indices) {
            if (args[i + j] != sequence[j]) {
                matches = false
                break
            }
        }
        if (matches) return true
    }
    return false
}
