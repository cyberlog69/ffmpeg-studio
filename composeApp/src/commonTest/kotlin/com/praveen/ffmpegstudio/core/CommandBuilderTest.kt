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
    fun ytDlpBuildsComprehensiveCommand() {
        val spec = YtDlpSpec(
            url = "https://example.com/watch?v=abc",
            mode = DownloadMode.VIDEO_AUDIO,
            quality = "1080",
            mergeContainer = "mp4",
            outputDir = "C:/out",
            outputTemplate = "%(title).80B [%(id)s].%(ext)s",
            playlist = true,
            playlistItems = "1-3,7",
            subtitles = true,
            autoSubtitles = true,
            subtitleLangs = "en,de",
            embedSubtitles = true,
            embedThumbnail = true,
            embedMetadata = true,
            writeThumbnail = true,
            writeDescription = true,
            writeInfoJson = true,
            restrictFilenames = true,
            concurrentFragments = 8,
            retries = 7,
            rateLimit = "2M",
            cookiesFromBrowser = "firefox",
            cookiesFile = "C:/cookies.txt",
            extraArgs = "--no-mtime --sleep-requests 1.5",
        )
        val args = YtDlpCommands.buildArgs(spec)
        assertEquals(spec.url, args.last())
        assertSequence(args, listOf("--yes-playlist", "--playlist-items", "1-3,7"))
        assertSequence(args, listOf("-f", "bestvideo[ext=mp4][height<=1080]+bestaudio[ext=m4a]/bestvideo[ext=mp4][height<=1080]+bestaudio/bestvideo[height<=1080]+bestaudio/best[height<=1080]/best"))
        assertSequence(args, listOf("--merge-output-format", "mp4"))
        assertSequence(args, listOf("-P", "C:/out", "-o", "%(title).80B [%(id)s].%(ext)s"))
        assertSequence(args, listOf("--write-subs", "--write-auto-subs", "--sub-langs", "en,de", "--embed-subs"))
        assertTrue(args.containsAll(listOf("--embed-thumbnail", "--embed-metadata", "--write-thumbnail", "--write-description", "--write-info-json", "--restrict-filenames")))
        assertSequence(args, listOf("--concurrent-fragments", "8"))
        assertSequence(args, listOf("--retries", "7", "--fragment-retries", "7"))
        assertSequence(args, listOf("--limit-rate", "2M"))
        assertSequence(args, listOf("--cookies-from-browser", "firefox", "--cookies", "C:/cookies.txt"))
        assertSequence(args, listOf("--no-mtime", "--sleep-requests", "1.5"))
    }

    @Test
    fun ytDlpAudioOnlyExtractsConfiguredFormat() {
        val spec = YtDlpSpec(url = "https://example.com/v", mode = DownloadMode.AUDIO_ONLY, audioFormat = "mp3", audioQuality = 2, outputDir = "/tmp/out", outputTemplate = "%(title)s.%(ext)s")
        val args = YtDlpCommands.buildArgs(spec)
        assertSequence(args, listOf("-f", "bestaudio/best", "-x", "--audio-format", "mp3", "--audio-quality", "2"))
        assertFalse(args.contains("--merge-output-format"))
        assertFalse(args.contains("--write-subs"))
    }

    @Test
    fun ytDlpSelectedFormatAddsAudioTrackOnlyWhenNeeded() {
        val base = YtDlpSpec(url = "https://example.com/v", outputDir = "/tmp/out", formatId = "137", formatHasVideo = true, formatNeedsAudio = true)
        val withAudio = YtDlpCommands.buildArgs(base)
        assertSequence(withAudio, listOf("-f", "137+bestaudio/137/best"))
        val muxed = YtDlpCommands.buildArgs(base.copy(formatNeedsAudio = false))
        assertSequence(muxed, listOf("-f", "137"))
        val custom = YtDlpCommands.buildArgs(base.copy(customFormat = "best[height<=480]"))
        assertSequence(custom, listOf("-f", "best[height<=480]"))
        assertEquals("bestvideo[ext=webm][height<=720]+bestaudio[ext=webm]/bestvideo[ext=webm][height<=720]+bestaudio/bestvideo[height<=720]+bestaudio/best[height<=720]/best", YtDlpCommands.formatSelector(base.copy(formatId = "", quality = "720", mergeContainer = "webm")))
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
    fun ytDlpProgressAndOutputTracking() {
        val parser = YtDlpProgressParser()
        val update = parser.parse("[download]  42.5% of 10.00MiB at 1.25MiB/s ETA 00:07")
        assertNotNull(update)
        assertEquals(0.425f, update.progress!!, 0.001f)
        assertEquals("42.5% · 1.25 MiB/s · ETA 00:07", update.text)
        val fragments = parser.parse("[download]  10.1% of ~ 4.00MiB at 2.00MiB/s ETA 00:12 (frag 3/20)")
        assertEquals("Fragment 10.1%", fragments?.text)

        val tracker = YtDlpOutputTracker()
        tracker.feed("[download] Destination: C:\\Users\\me\\Videos\\clip.f137.mp4")
        tracker.feed("[download] Destination: C:\\Users\\me\\Videos\\clip.f140.m4a")
        tracker.feed("[Merger] Merging formats into \"C:\\Users\\me\\Videos\\clip.mp4\"")
        assertEquals("C:\\Users\\me\\Videos\\clip.mp4", tracker.lastPath())
        assertEquals(3, tracker.paths().size)
        tracker.feed("[ExtractAudio] Destination: /storage/emulated/0/song.mp3")
        assertEquals("/storage/emulated/0/song.mp3", tracker.lastPath())
    }

    @Test
    fun ytDlpJsonParserMapsAndSortsFormats() {
        val json = """
            {
              "id": "abc123",
              "title": "Sample clip",
              "uploader": "Channel",
              "duration": 95.5,
              "extractor_key": "Youtube",
              "webpage_url": "https://example.com/watch?v=abc123",
              "formats": [
                {"format_id":"140","ext":"m4a","vcodec":"none","acodec":"mp4a.40.2","filesize":2500000,"abr":128},
                {"format_id":"137","ext":"mp4","width":1920,"height":1080,"fps":30,"vcodec":"avc1.640028","acodec":"none","filesize":30000000,"format_note":"1080p"},
                {"format_id":"18","ext":"mp4","width":640,"height":360,"fps":30,"vcodec":"avc1.42001E","acodec":"mp4a.40.2","filesize_approx":5000000},
                {"format_id":"248","ext":"webm","width":1920,"height":1080,"fps":60,"vcodec":"vp9","acodec":"none"}
              ]
            }
        """.trimIndent()
        val info = YtDlpJsonParser.parse(json)
        assertEquals("Sample clip", info.title)
        assertEquals("Channel", info.uploader)
        assertEquals(95.5, info.durationSeconds)
        assertEquals("01:35", info.durationLabel)
        assertEquals(listOf("248", "137", "18", "140"), info.formats.map { it.id })
        val f248 = info.formats[0]
        assertTrue(f248.hasVideo)
        assertTrue(f248.needsAudio)
        assertEquals("1080p · VP9 · .webm · 60 fps  [248]", f248.label)
        val f18 = info.formats[2]
        assertFalse(f18.needsAudio)
        assertEquals("360p · H.264 + AAC · .mp4 · 30 fps · 4.7 MB  [18]", f18.label)
        val f140 = info.formats[3]
        assertFalse(f140.hasVideo)
        assertEquals("Audio only · AAC · .m4a · 2.3 MB  [140]", f140.label)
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
