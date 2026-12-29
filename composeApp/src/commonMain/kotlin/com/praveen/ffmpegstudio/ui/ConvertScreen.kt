package com.praveen.ffmpegstudio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.praveen.ffmpegstudio.core.AudioCodecCatalog
import com.praveen.ffmpegstudio.core.AudioMode
import com.praveen.ffmpegstudio.core.AppController
import com.praveen.ffmpegstudio.core.ContainerCatalog
import com.praveen.ffmpegstudio.core.FfmpegCommands
import com.praveen.ffmpegstudio.core.FfmpegSpec
import com.praveen.ffmpegstudio.core.FpsMode
import com.praveen.ffmpegstudio.core.LogLevels
import com.praveen.ffmpegstudio.core.PathUtil
import com.praveen.ffmpegstudio.core.Presets
import com.praveen.ffmpegstudio.core.RateControl
import com.praveen.ffmpegstudio.core.ResolutionMode
import com.praveen.ffmpegstudio.core.RotationMode
import com.praveen.ffmpegstudio.core.StudioState
import com.praveen.ffmpegstudio.core.SubtitleMode
import com.praveen.ffmpegstudio.core.ThemeMode
import com.praveen.ffmpegstudio.core.Validation
import com.praveen.ffmpegstudio.core.ValidationResult
import com.praveen.ffmpegstudio.core.VideoCodecCatalog
import com.praveen.ffmpegstudio.core.VideoMode
import com.praveen.ffmpegstudio.core.WatermarkPosition
import com.praveen.ffmpegstudio.core.formatClock
import com.praveen.ffmpegstudio.core.trimNumber
import kotlin.math.roundToInt

@Composable
fun ConvertScreen(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    workbench: Boolean,
    compact: Boolean,
    onNotice: (String) -> Unit,
) {
    val spec = state.ffmpegSpec
    val validation = remember(spec, controller.engine.platformName) {
        Validation.validateFfmpeg(spec, controller.engine.platformName)
    }
    val command = remember(spec, state.outputDir, state.outputDirLabel) {
        convertPreview(controller, spec, state.outputDir)
    }
    val blocking = when {
        state.tools.loading && state.tools.ffmpeg == null -> "Checking that FFmpeg is available..."
        !state.tools.ffmpegReady -> "FFmpeg is not ready. Open Settings to install or repair it."
        else -> null
    }
    val outputDisplay = outputPreview(spec, state)

    if (workbench) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1.55f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConvertOptions(controller, state, actions, compact = false, onNotice = onNotice)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ConvertActionPanel(
                    controller = controller,
                    state = state,
                    command = command,
                    outputDisplay = outputDisplay,
                    validation = validation,
                    blocking = blocking,
                    compact = false,
                )
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (compact) 16.dp else 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ConvertOptions(controller, state, actions, compact = compact, onNotice = onNotice)
            ConvertActionPanel(
                controller = controller,
                state = state,
                command = command,
                outputDisplay = outputDisplay,
                validation = validation,
                blocking = blocking,
                compact = compact,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun convertPreview(controller: AppController, spec: FfmpegSpec, outputDir: String): String {
    val input = controller.engine.resolvePath(spec.input).ifBlank { "input" }
    val fileName = outputFileName(spec)
    val dir = controller.engine.resolvePath(outputDir).ifBlank { "output" }
    val output = PathUtil.join(dir, fileName)
    val watermark = if (spec.watermarkEnabled) {
        controller.engine.resolvePath(spec.watermarkPath).ifBlank { "watermark.png" }
    } else {
        null
    }
    return FfmpegCommands.preview(FfmpegCommands.buildArgs(spec, input, output, watermark))
}

private fun outputFileName(spec: FfmpegSpec): String =
    PathUtil.sanitizeFileName(spec.outputName.ifBlank { "output" }) + "." + FfmpegCommands.outputExtension(spec)

private fun outputPreview(spec: FfmpegSpec, state: StudioState): String {
    val dir = state.outputDirLabel.ifBlank { state.outputDir }.ifBlank { "output folder" }
    return PathUtil.join(dir, outputFileName(spec))
}

private fun videoCodecLabel(codecId: String): String =
    VideoCodecCatalog.byId(codecId).label.substringBefore(" (")

@Composable
private fun ConvertActionPanel(
    controller: AppController,
    state: StudioState,
    command: String,
    outputDisplay: String,
    validation: ValidationResult,
    blocking: String?,
    compact: Boolean,
) {
    val ready = state.tools.ffmpegReady
    CommandPreviewCard(
        command = command,
        outputDisplay = outputDisplay,
        caption = "This is the exact command FFmpeg runs when you press Convert file.",
    )
    ValidationCard(validation = validation, blockingMessage = blocking)
    PrimaryButton(
        text = "Convert file",
        onClick = { controller.startFfmpeg() },
        enabled = validation.ok && ready,
        icon = Icons.Rounded.PlayArrow,
        modifier = Modifier.fillMaxWidth(),
    )
    SectionHint("Conversions run in the background so you can queue another. Progress and the full log appear under Jobs.")
}

// ------------------------------------------------------------------ options column

@Composable
private fun ConvertOptions(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    compact: Boolean,
    onNotice: (String) -> Unit,
) {
    val spec = state.ffmpegSpec
    SourceCard(controller, state, actions, onNotice)
    PresetRow(controller, onNotice)
    ContainerSection(controller, spec)
    VideoSection(controller, state, spec, compact)
    AudioSection(controller, spec)
    TrimSection(controller, state, spec)
    FiltersSection(controller, state, spec, actions, compact, onNotice)
    SubtitlesSection(controller, spec)
    ExtraArgsSection(controller, spec)
}

@Composable
private fun SourceCard(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    onNotice: (String) -> Unit,
) {
    val spec = state.ffmpegSpec
    val colors = MaterialTheme.colorScheme
    val inputText = if (actions.allowsManualPaths) spec.input else state.inputFile?.displayPath.orEmpty()
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Movie, "Source and output")
        StudioTextField(
            value = inputText,
            onValueChange = { if (actions.allowsManualPaths) controller.setInputPath(it) },
            label = "Input file",
            placeholder = if (actions.allowsManualPaths) "Paste a file path or choose a file" else "No file chosen",
            readOnly = !actions.allowsManualPaths,
            modifier = Modifier.fillMaxWidth().testTag("convert.input"),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (actions.supportsFilePicker) {
                SecondaryButton(
                    text = "Choose file",
                    onClick = {
                        actions.pickFile(
                            kind = PickedFileKind.MEDIA,
                            onPicked = { picked -> controller.setInputFile(picked) },
                            onError = onNotice,
                        )
                    },
                    icon = Icons.Rounded.FolderOpen,
                )
            }
            if (spec.input.isNotBlank() || inputText.isNotBlank()) {
                QuietButton(
                    text = "Clear",
                    onClick = { controller.setInputPath("") },
                )
            }
            if (spec.input.isNotBlank() && !state.inputProbing) {
                QuietButton(
                    text = "Read duration",
                    onClick = { controller.probeCurrentInput() },
                    icon = Icons.Rounded.Timer,
                )
            }
        }
        when {
            state.inputProbing -> LoadingRow("Reading the media duration...")
            state.inputDurationSeconds != null -> SectionHint(
                "Source duration: ${formatClock(state.inputDurationSeconds)}. Trim limits and progress use it.",
            )
            spec.input.isNotBlank() -> SectionHint(
                "Duration was not detected. Trimming and progress still work, but progress is measured from the start time.",
            )
            else -> SectionHint(
                if (actions.allowsManualPaths) "FFmpeg reads the file at the path above, or pick one from disk."
                else "Pick a video or audio file from your device. It is copied into app storage so FFmpeg can read it.",
            )
        }
        HorizontalDivider(color = colors.outlineVariant)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StudioTextField(
                value = spec.outputName,
                onValueChange = { value -> controller.updateFfmpeg { it.copy(outputName = value) } },
                label = "Output name",
                placeholder = "output",
                modifier = Modifier.weight(1f).testTag("convert.output"),
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
            ) {
                Text(
                    text = ".${FfmpegCommands.outputExtension(spec)}",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    style = StudioMono.copy(color = colors.onSurface),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        SectionHint("The container sets the extension. Names are cleaned of characters that file systems reject.")
        HorizontalDivider(color = colors.outlineVariant)
        OutputFolderRow(controller, state, actions, onNotice = onNotice)
    }
}

@Composable
private fun PresetRow(controller: AppController, onNotice: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Start from a preset",
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurfaceVariant,
        )
        ChoiceChipGroup(selectableGroup = false) {
            Presets.all.forEach { preset ->
                StudioActionChip(
                    label = preset.label,
                    onClick = {
                        controller.applyPreset(preset)
                        onNotice("Applied ${preset.label}: ${preset.summary}. Your source, trim and output name were kept.")
                    },
                )
            }
        }
        SectionHint("Presets replace codec, filter and output format settings. Source, trim, output name and folder stay.")
    }
}

@Composable
private fun ContainerSection(controller: AppController, spec: FfmpegSpec) {
    var open by remember { mutableStateOf(false) }
    val container = ContainerCatalog.byId(spec.container)
    OptionSection(
        title = "Container",
        summary = "${container.label} · .${container.extension}${if (container.audioOnly) " · audio only" else ""}",
        icon = Icons.Rounded.FolderZip,
        expanded = open,
        onToggle = { open = !open },
    ) {
        StudioDropdown(
            label = "File format",
            selectedId = spec.container,
            options = ContainerCatalog.all.map { it.id to it.label },
            onSelect = { controller.setContainer(it) },
            supportingText = when {
                container.audioOnly -> "Audio-only container. Video is turned off and the audio codec list narrows to what this format holds."
                container.gif -> "Animated GIF. Video is rebuilt with the GIF palette, audio is off and subtitles are dropped."
                else -> "The container decides which codecs and tracks can be stored."
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (container.fastStartCapable) {
            CheckRow(
                title = "Fast start for web playback",
                subtitle = "Moves the index to the front of the file so players can begin before the whole file has loaded.",
                checked = spec.fastStart,
                onCheckedChange = { value -> controller.updateFfmpeg { it.copy(fastStart = value) } },
                enabled = !container.audioOnly && spec.videoMode != VideoMode.DISABLE,
            )
        }
        CheckRow(
            title = "Overwrite an existing file",
            subtitle = if (spec.overwrite) "A file with the same name in the output folder is replaced."
            else "FFmpeg stops instead of replacing a file with the same name.",
            checked = spec.overwrite,
            onCheckedChange = { value -> controller.updateFfmpeg { it.copy(overwrite = value) } },
        )
    }
}

private fun containerSummary(spec: FfmpegSpec): String {
    val container = ContainerCatalog.byId(spec.container)
    return "${container.label} · .${container.extension}${if (container.audioOnly) " · audio only" else ""}"
}

@Composable
private fun VideoSection(controller: AppController, state: StudioState, spec: FfmpegSpec, compact: Boolean) {
    var open by remember { mutableStateOf(false) }
    val container = ContainerCatalog.byId(spec.container)
    val audioOnly = container.audioOnly
    val isGif = container.gif
    val codec = VideoCodecCatalog.byId(spec.videoCodec)
    OptionSection(
        title = "Video",
        summary = videoSummary(spec),
        icon = Icons.Rounded.MovieFilter,
        expanded = open,
        onToggle = { open = !open },
    ) {
        if (audioOnly) {
            SectionHint("${container.label} holds audio only, so video is off for this container. Pick another container to keep the picture.")
            return@OptionSection
        }
        if (!isGif) {
            Text("Video handling", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ChoiceChipGroup {
                VideoMode.entries.forEach { mode ->
                    StudioChoiceChip(
                        label = mode.label,
                        selected = spec.videoMode == mode,
                        onClick = { controller.updateFfmpeg { it.copy(videoMode = mode) } },
                    )
                }
            }
            SectionHint(
                when (spec.videoMode) {
                    VideoMode.ENCODE -> "Decode and re-encode the picture with the codec and filters below."
                    VideoMode.COPY -> "Keep the original video stream untouched. Codec, quality, size and video filters are skipped."
                    VideoMode.DISABLE -> "Write no video track. Useful for extracting audio into a video container."
                },
            )
        } else {
            SectionHint("Animated GIF: the picture is rebuilt with the GIF palette. Codec and quality do not apply, but size, frame rate and filters still do.")
        }

        val encoding = isGif || spec.videoMode == VideoMode.ENCODE
        if (!isGif && spec.videoMode == VideoMode.ENCODE) {
            StudioDropdown(
                label = "Video codec",
                selectedId = spec.videoCodec,
                options = controller.availableVideoCodecs().map { it.id to it.label },
                onSelect = { id -> changeVideoCodec(controller, id) },
                modifier = Modifier.fillMaxWidth(),
            )
            SectionHint(codec.note)
            val hasQuality = codec.qualityFlag != com.praveen.ffmpegstudio.core.QualityFlag.NONE &&
                codec.qualityFlag != com.praveen.ffmpegstudio.core.QualityFlag.BITRATE
            if (hasQuality) {
                if (codec.supportsBitrate) {
                    ChoiceChipGroup {
                        RateControl.entries.forEach { mode ->
                            StudioChoiceChip(
                                label = mode.label,
                                selected = spec.rateControl == mode,
                                onClick = { controller.updateFfmpeg { it.copy(rateControl = mode) } },
                            )
                        }
                    }
                }
                if (codec.supportsBitrate && spec.rateControl == RateControl.BITRATE) {
                    BitrateFields(controller, spec)
                } else {
                    SliderRow(
                        label = when (codec.qualityFlag) {
                            com.praveen.ffmpegstudio.core.QualityFlag.CRF -> "Quality (CRF)"
                            com.praveen.ffmpegstudio.core.QualityFlag.CQ -> "Quality (CQ)"
                            com.praveen.ffmpegstudio.core.QualityFlag.QVBR -> "Quality (QVBR)"
                            com.praveen.ffmpegstudio.core.QualityFlag.ICQ -> "Quality (ICQ)"
                            com.praveen.ffmpegstudio.core.QualityFlag.QSCALE -> "Quality (q)"
                            com.praveen.ffmpegstudio.core.QualityFlag.BITRATE,
                            com.praveen.ffmpegstudio.core.QualityFlag.NONE -> "Quality"
                        },
                        valueText = "${spec.quality}",
                        value = spec.quality.toFloat(),
                        valueRange = codec.minQuality.toFloat()..codec.maxQuality.toFloat(),
                        onChange = { value -> controller.updateFfmpeg { it.copy(quality = value.roundToInt()) } },
                        supporting = Validation.describeQuality(codec),
                    )
                }
            } else if (codec.qualityFlag == com.praveen.ffmpegstudio.core.QualityFlag.BITRATE) {
                BitrateFields(controller, spec)
            }
            if (codec.supportsPreset) {
                StudioDropdown(
                    label = "Encoder preset",
                    selectedId = spec.preset,
                    options = VideoCodecCatalog.presetsFor(codec.id).map { it to it },
                    onSelect = { value -> controller.updateFfmpeg { it.copy(preset = value) } },
                    supportingText = "Presets trade encoding speed for compression. Slower or higher quality presets take longer and compress better.",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (codec.supportsTune) {
                StudioDropdown(
                    label = "Tune",
                    selectedId = spec.tune,
                    options = VideoCodecCatalog.tunes.map { it to if (it == "none") "None" else it },
                    onSelect = { value -> controller.updateFfmpeg { it.copy(tune = value) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (codec.supportsProfile) {
                StudioDropdown(
                    label = "Profile",
                    selectedId = spec.profile,
                    options = VideoCodecCatalog.profilesFor(codec.id).map { it to if (it == "auto") "Auto" else it },
                    onSelect = { value -> controller.updateFfmpeg { it.copy(profile = value) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (codec.supportsLevel) {
                StudioDropdown(
                    label = "Level",
                    selectedId = spec.level,
                    options = VideoCodecCatalog.levelsFor(codec.id).map { it to if (it == "auto") "Auto" else it },
                    onSelect = { value -> controller.updateFfmpeg { it.copy(level = value) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            StudioDropdown(
                label = "Pixel format",
                selectedId = spec.pixelFormat,
                options = VideoCodecCatalog.pixelFormats.map { it to if (it == "auto") "Auto" else it },
                onSelect = { value -> controller.updateFfmpeg { it.copy(pixelFormat = value) } },
                supportingText = "yuv420p plays on the widest range of devices. 10-bit formats need a player that supports them.",
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (encoding) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            StudioDropdown(
                label = "Resolution",
                selectedId = spec.resolution.name,
                options = ResolutionMode.entries.map { it.name to it.label },
                onSelect = { value -> controller.updateFfmpeg { it.copy(resolution = ResolutionMode.valueOf(value)) } },
                modifier = Modifier.fillMaxWidth(),
            )
            if (spec.resolution == ResolutionMode.CUSTOM) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StudioTextField(
                        value = spec.customWidth,
                        onValueChange = { value -> controller.updateFfmpeg { it.copy(customWidth = value.filter(Char::isDigit).take(5)) } },
                        label = "Width",
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                    StudioTextField(
                        value = spec.customHeight,
                        onValueChange = { value -> controller.updateFfmpeg { it.copy(customHeight = value.filter(Char::isDigit).take(5)) } },
                        label = "Height",
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                }
                StudioDropdown(
                    label = "When the shape differs",
                    selectedId = spec.customScaleMode.name,
                    options = com.praveen.ffmpegstudio.core.CustomScaleMode.entries.map { it.name to it.label },
                    onSelect = { value ->
                        controller.updateFfmpeg { it.copy(customScaleMode = com.praveen.ffmpegstudio.core.CustomScaleMode.valueOf(value)) }
                    },
                    supportingText = "Fit adds bars, fill trims the edges, stretch changes the shape.",
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (spec.resolution != ResolutionMode.KEEP) {
                SectionHint("${spec.resolution.label}: the width is scaled to keep the source shape. One-pixel correction keeps both sides even.")
            }
            Text("Frame rate", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ChoiceChipGroup {
                FpsMode.entries.forEach { mode ->
                    StudioChoiceChip(
                        label = mode.label,
                        selected = spec.fpsMode == mode,
                        onClick = { controller.updateFfmpeg { it.copy(fpsMode = mode) } },
                    )
                }
            }
            if (spec.fpsMode == FpsMode.SET) {
                StudioTextField(
                    value = spec.fps,
                    onValueChange = { value -> controller.updateFfmpeg { it.copy(fps = value.filter { c -> c.isDigit() || c == '.' }.take(6)) } },
                    label = "Frames per second",
                    supportingText = "Between 1 and 240, for example 24, 30 or 60.",
                    keyboardType = KeyboardType.Decimal,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun BitrateFields(controller: AppController, spec: FfmpegSpec) {
    StudioTextField(
        value = spec.videoBitrate,
        onValueChange = { value -> controller.updateFfmpeg { it.copy(videoBitrate = value.trim().take(12)) } },
        label = "Video bitrate",
        placeholder = "4M",
        supportingText = "Target bitrate such as 800k, 4M or 6000000.",
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StudioTextField(
            value = spec.videoMinRate,
            onValueChange = { value -> controller.updateFfmpeg { it.copy(videoMinRate = value.trim().take(12)) } },
            label = "Minimum bitrate",
            placeholder = "Optional",
            modifier = Modifier.weight(1f),
        )
        StudioTextField(
            value = spec.videoMaxRate,
            onValueChange = { value -> controller.updateFfmpeg { it.copy(videoMaxRate = value.trim().take(12)) } },
            label = "Maximum bitrate",
            placeholder = "Optional",
            modifier = Modifier.weight(1f),
        )
    }
    StudioTextField(
        value = spec.videoBufferSize,
        onValueChange = { value -> controller.updateFfmpeg { it.copy(videoBufferSize = value.trim().take(12)) } },
        label = "Buffer size",
        placeholder = "Optional, for example 8M",
        supportingText = "Set a buffer whenever you set a maximum bitrate so the encoder can smooth spikes.",
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun changeVideoCodec(controller: AppController, id: String) {
    controller.updateFfmpeg { current ->
        if (current.videoCodec == id) return@updateFfmpeg current
        val info = VideoCodecCatalog.byId(id)
        current.copy(
            videoCodec = id,
            quality = info.defaultQuality,
            preset = if (info.supportsPreset) {
                if (current.preset in VideoCodecCatalog.presetsFor(id)) current.preset else VideoCodecCatalog.defaultPresetFor(id)
            } else {
                ""
            },
            tune = if (info.supportsTune) current.tune else "none",
            videoBitrate = if (info.qualityFlag == com.praveen.ffmpegstudio.core.QualityFlag.BITRATE && current.videoBitrate.isBlank()) "4M" else current.videoBitrate,
            profile = "auto",
            level = "auto",
        )
    }
}

private fun videoSummary(spec: FfmpegSpec): String {
    val container = ContainerCatalog.byId(spec.container)
    if (container.audioOnly) return "Off for audio-only files"
    if (container.gif) {
        val size = if (spec.resolution == ResolutionMode.KEEP) "source size" else spec.resolution.label
        val fps = if (spec.fpsMode == FpsMode.SET) "${spec.fps} fps" else "source frame rate"
        return "GIF palette · $size · $fps"
    }
    return when (spec.videoMode) {
        VideoMode.COPY -> "Copy the source video without re-encoding"
        VideoMode.DISABLE -> "No video track"
        VideoMode.ENCODE -> {
            val codec = VideoCodecCatalog.byId(spec.videoCodec)
            val parts = mutableListOf<String>()
            parts += videoCodecLabel(codec.id)
            parts += when {
                codec.qualityFlag == com.praveen.ffmpegstudio.core.QualityFlag.NONE ||
                    codec.qualityFlag == com.praveen.ffmpegstudio.core.QualityFlag.BITRATE -> "bitrate ${spec.videoBitrate}"
                spec.rateControl == RateControl.QUALITY -> "${codec.qualityFlag.name.lowercase()} ${spec.quality}"
                else -> "bitrate ${spec.videoBitrate}"
            }
            if (codec.supportsPreset && spec.preset.isNotBlank()) parts += "preset ${spec.preset}"
            if (spec.resolution != ResolutionMode.KEEP) parts += spec.resolution.label
            if (spec.fpsMode == FpsMode.SET) parts += "${spec.fps} fps"
            parts.joinToString(" · ")
        }
    }
}

@Composable
private fun AudioSection(controller: AppController, spec: FfmpegSpec) {
    var open by remember { mutableStateOf(false) }
    val container = ContainerCatalog.byId(spec.container)
    OptionSection(
        title = "Audio",
        summary = audioSummary(spec),
        icon = Icons.Rounded.GraphicEq,
        expanded = open,
        onToggle = { open = !open },
    ) {
        if (container.gif) {
            SectionHint("GIF files have no sound track. Audio is off for this container.")
            return@OptionSection
        }
        val modes = if (container.audioOnly) listOf(AudioMode.ENCODE, AudioMode.COPY) else AudioMode.entries
        ChoiceChipGroup {
            modes.forEach { mode ->
                StudioChoiceChip(
                    label = mode.label,
                    selected = spec.audioMode == mode,
                    onClick = { controller.updateFfmpeg { it.copy(audioMode = mode) } },
                )
            }
        }
        SectionHint(
            when (spec.audioMode) {
                AudioMode.ENCODE -> "Re-encode audio to fit the container. Bitrate, volume and loudness filters apply."
                AudioMode.COPY -> "Keep the original audio stream. Bitrate, volume and loudness filters are skipped."
                AudioMode.DISABLE -> "Write no audio track."
            },
        )
        if (spec.audioMode == AudioMode.ENCODE) {
            val codecOptions = if (container.audioOnly) {
                ContainerCatalog.audioCodecsFor(container.id)
                    .filter { it != "copy" }
                    .map { id -> id to AudioCodecCatalog.byId(id).label }
            } else {
                AudioCodecCatalog.all.map { it.id to it.label }
            }
            StudioDropdown(
                label = "Audio codec",
                selectedId = spec.audioCodec,
                options = codecOptions,
                onSelect = { value -> controller.updateFfmpeg { it.copy(audioCodec = value) } },
                modifier = Modifier.fillMaxWidth(),
            )
            val codec = AudioCodecCatalog.byId(spec.audioCodec)
            if (codec.supportsBitrate) {
                StudioDropdown(
                    label = "Audio bitrate",
                    selectedId = spec.audioBitrate,
                    options = AudioCodecCatalog.bitrates.map { it to it },
                    onSelect = { value -> controller.updateFfmpeg { it.copy(audioBitrate = value) } },
                    supportingText = "192k is transparent for most listening. Raise it for music, lower it to save space.",
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                SectionHint("${codec.label} is lossless, so bitrate does not apply.")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StudioDropdown(
                    label = "Sample rate",
                    selectedId = spec.audioSampleRate,
                    options = listOf("auto" to "Same as source") + AudioCodecCatalog.sampleRates.filter { it != "auto" }.map { it to "$it Hz" },
                    onSelect = { value -> controller.updateFfmpeg { it.copy(audioSampleRate = value) } },
                    modifier = Modifier.weight(1f),
                )
                StudioDropdown(
                    label = "Channels",
                    selectedId = spec.audioChannels,
                    options = AudioCodecCatalog.channelOptions.map { it to AudioCodecCatalog.channelLabel(it) },
                    onSelect = { value -> controller.updateFfmpeg { it.copy(audioChannels = value) } },
                    modifier = Modifier.weight(1f),
                )
            }
            SliderRow(
                label = "Volume",
                valueText = "${spec.audioVolume}%",
                value = spec.audioVolume.toFloat(),
                valueRange = 0f..300f,
                onChange = { value -> controller.updateFfmpeg { it.copy(audioVolume = value.roundToInt()) } },
                supporting = "100% keeps the source level. Values above 100% can clip loud audio.",
            )
            CheckRow(
                title = "Normalise loudness",
                subtitle = "Targets -16 LUFS with a -1.5 dB peak limit, a common level for web and mobile playback.",
                checked = spec.loudnorm,
                onCheckedChange = { value -> controller.updateFfmpeg { it.copy(loudnorm = value) } },
            )
        }
    }
}

private fun audioSummary(spec: FfmpegSpec): String {
    val container = ContainerCatalog.byId(spec.container)
    if (container.gif) return "Off (GIF has no sound)"
    if (spec.audioMode == AudioMode.DISABLE) return "No audio track"
    if (spec.audioMode == AudioMode.COPY) return "Copy the source audio without re-encoding"
    val codec = AudioCodecCatalog.byId(spec.audioCodec)
    val parts = mutableListOf<String>()
    parts += codec.label.substringBefore(" (")
    if (codec.supportsBitrate) parts += spec.audioBitrate
    parts += "${spec.audioVolume}% volume"
    if (spec.loudnorm) parts += "loudness -16 LUFS"
    return parts.joinToString(" · ")
}

@Composable
private fun TrimSection(controller: AppController, state: StudioState, spec: FfmpegSpec) {
    var open by remember { mutableStateOf(false) }
    OptionSection(
        title = "Trim and timing",
        summary = trimSummary(spec),
        icon = Icons.Rounded.ContentCut,
        expanded = open,
        onToggle = { open = !open },
    ) {
        StudioTextField(
            value = spec.startTime,
            onValueChange = { value -> controller.updateFfmpeg { it.copy(startTime = value.take(16)) } },
            label = "Start time",
            placeholder = "Beginning",
            supportingText = "Seconds, MM:SS or HH:MM:SS, for example 12.5 or 00:01:30.5.",
            modifier = Modifier.fillMaxWidth(),
        )
        StudioTextField(
            value = spec.duration,
            onValueChange = { value -> controller.updateFfmpeg { it.copy(duration = value.take(16)) } },
            label = "Duration",
            placeholder = "To the end",
            supportingText = "How much to keep from the start time, for example 10 or 00:30.",
            modifier = Modifier.fillMaxWidth(),
        )
        val known = state.inputDurationSeconds
        if (known != null) {
            SectionHint("The source runs ${formatClock(known)}. Trim is applied before encoding, so the output only contains the selected span.")
        } else {
            SectionHint("Time values accept seconds, MM:SS or HH:MM:SS.5. Both fields can stay empty to convert the whole file.")
        }
    }
}

private fun trimSummary(spec: FfmpegSpec): String {
    val start = spec.startTime.trim()
    val length = spec.duration.trim()
    return when {
        start.isEmpty() && length.isEmpty() -> "Whole file"
        start.isNotEmpty() && length.isEmpty() -> "From $start to the end"
        start.isEmpty() -> "First $length"
        else -> "From $start for $length"
    }
}

@Composable
private fun FiltersSection(
    controller: AppController,
    state: StudioState,
    spec: FfmpegSpec,
    actions: PlatformActions,
    compact: Boolean,
    onNotice: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val container = ContainerCatalog.byId(spec.container)
    val videoActive = !container.audioOnly && (container.gif || spec.videoMode == VideoMode.ENCODE)
    OptionSection(
        title = "Filters and watermark",
        summary = filtersSummary(spec),
        icon = Icons.Rounded.Tune,
        expanded = open,
        onToggle = { open = !open },
    ) {
        if (!videoActive) {
            SectionHint("Filters and the watermark need video Encode. They are skipped for the current video setting.")
        }
        CheckRow(
            title = "Crop the picture",
            subtitle = "Cuts a rectangle before resizing. Odd values can fail with H.264 and H.265.",
            checked = spec.cropEnabled,
            onCheckedChange = { value -> controller.updateFfmpeg { it.copy(cropEnabled = value) } },
        )
        if (spec.cropEnabled) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioTextField(
                    value = spec.cropWidth,
                    onValueChange = { value -> controller.updateFfmpeg { it.copy(cropWidth = value.filter(Char::isDigit).take(5)) } },
                    label = "Crop width",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
                StudioTextField(
                    value = spec.cropHeight,
                    onValueChange = { value -> controller.updateFfmpeg { it.copy(cropHeight = value.filter(Char::isDigit).take(5)) } },
                    label = "Crop height",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioTextField(
                    value = spec.cropX,
                    onValueChange = { value -> controller.updateFfmpeg { it.copy(cropX = value.filter(Char::isDigit).take(5)) } },
                    label = "Left offset",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
                StudioTextField(
                    value = spec.cropY,
                    onValueChange = { value -> controller.updateFfmpeg { it.copy(cropY = value.filter(Char::isDigit).take(5)) } },
                    label = "Top offset",
                    keyboardType = KeyboardType.Number,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        StudioDropdown(
            label = "Rotation and flip",
            selectedId = spec.rotation.name,
            options = RotationMode.entries.map { it.name to it.label },
            onSelect = { value -> controller.updateFfmpeg { it.copy(rotation = RotationMode.valueOf(value)) } },
            modifier = Modifier.fillMaxWidth(),
        )
        SliderRow(
            label = "Speed",
            valueText = "${trimNumber(spec.speed.toDouble(), 2)}x",
            value = spec.speed,
            valueRange = 0.25f..4f,
            onChange = { value -> controller.updateFfmpeg { it.copy(speed = (value * 100).roundToInt() / 100f) } },
            supporting = "Speeds up or slows picture and sound together from 0.25x to 4x. Tone is preserved.",
        )
        SliderRow(
            label = "Brightness",
            valueText = signedPercent(spec.brightness),
            value = spec.brightness.toFloat(),
            valueRange = -100f..100f,
            onChange = { value -> controller.updateFfmpeg { it.copy(brightness = value.roundToInt()) } },
            supporting = "0 leaves brightness unchanged.",
        )
        SliderRow(
            label = "Contrast",
            valueText = signedPercent(spec.contrast),
            value = spec.contrast.toFloat(),
            valueRange = -100f..100f,
            onChange = { value -> controller.updateFfmpeg { it.copy(contrast = value.roundToInt()) } },
            supporting = "0 leaves contrast unchanged. Positive values widen the range between dark and light.",
        )
        SliderRow(
            label = "Saturation",
            valueText = "${spec.saturation}%",
            value = spec.saturation.toFloat(),
            valueRange = 0f..300f,
            onChange = { value -> controller.updateFfmpeg { it.copy(saturation = value.roundToInt()) } },
            supporting = "100% keeps the source colour strength. 0% is greyscale.",
        )
        CheckRow(
            title = "Deinterlace",
            subtitle = "Removes comb lines from interlaced camcorder or broadcast footage.",
            checked = spec.deinterlace,
            onCheckedChange = { value -> controller.updateFfmpeg { it.copy(deinterlace = value) } },
        )
        CheckRow(
            title = "Light denoise",
            subtitle = "Reduces grain and sensor noise. Adds some encoding time.",
            checked = spec.denoise,
            onCheckedChange = { value -> controller.updateFfmpeg { it.copy(denoise = value) } },
        )
        HorizontalDivider(color = colors.outlineVariant)
        CheckRow(
            title = "Watermark image",
            subtitle = "Overlays a PNG or JPEG on every frame. Needs video Encode.",
            checked = spec.watermarkEnabled,
            onCheckedChange = { value -> controller.updateFfmpeg { it.copy(watermarkEnabled = value) } },
        )
        if (spec.watermarkEnabled) {
            val watermarkText = if (actions.allowsManualPaths) spec.watermarkPath else state.watermarkFile?.displayPath.orEmpty()
            StudioTextField(
                value = watermarkText,
                onValueChange = { if (actions.allowsManualPaths) controller.setWatermarkPath(it) },
                label = "Watermark file",
                placeholder = if (actions.allowsManualPaths) "Paste a PNG or JPEG path" else "No image chosen",
                readOnly = !actions.allowsManualPaths,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton(
                    text = "Choose image",
                    onClick = {
                        actions.pickFile(
                            kind = PickedFileKind.IMAGE,
                            onPicked = { picked -> controller.setWatermarkFile(picked) },
                            onError = onNotice,
                        )
                    },
                    icon = Icons.Rounded.Image,
                )
                if (watermarkText.isNotBlank()) {
                    QuietButton(text = "Clear", onClick = { controller.setWatermarkPath("") })
                }
            }
            StudioDropdown(
                label = "Watermark position",
                selectedId = spec.watermarkPosition.name,
                options = WatermarkPosition.entries.map { it.name to it.label },
                onSelect = { value -> controller.updateFfmpeg { it.copy(watermarkPosition = WatermarkPosition.valueOf(value)) } },
                modifier = Modifier.fillMaxWidth(),
            )
            SliderRow(
                label = "Watermark opacity",
                valueText = "${spec.watermarkOpacity}%",
                value = spec.watermarkOpacity.toFloat(),
                valueRange = 1f..100f,
                onChange = { value -> controller.updateFfmpeg { it.copy(watermarkOpacity = value.roundToInt()) } },
                supporting = "100% is solid. Lower values let the picture show through.",
            )
        }
        if (compact) {
            SectionHint("Filters need video Encode to take effect. Audio speed changes need audio Encode.")
        }
    }
}

private fun signedPercent(value: Int): String = if (value > 0) "+$value%" else "$value%"

private fun filtersSummary(spec: FfmpegSpec): String {
    val parts = mutableListOf<String>()
    if (spec.cropEnabled) parts += "Crop"
    if (spec.rotation != RotationMode.NONE) parts += spec.rotation.label
    if (spec.speed != 1.0f) parts += "${trimNumber(spec.speed.toDouble(), 2)}x speed"
    if (spec.brightness != 0 || spec.contrast != 0 || spec.saturation != 100) parts += "Colour adjustment"
    if (spec.deinterlace) parts += "Deinterlace"
    if (spec.denoise) parts += "Denoise"
    if (spec.watermarkEnabled) parts += "Watermark"
    return if (parts.isEmpty()) "None. The picture is left as it is." else parts.joinToString(" · ")
}

@Composable
private fun SubtitlesSection(controller: AppController, spec: FfmpegSpec) {
    var open by remember { mutableStateOf(false) }
    val container = ContainerCatalog.byId(spec.container)
    OptionSection(
        title = "Subtitles and metadata",
        summary = subtitlesSummary(spec),
        icon = Icons.Rounded.Subtitles,
        expanded = open,
        onToggle = { open = !open },
    ) {
        if (container.audioOnly || container.gif) {
            SectionHint("${container.label} is ${if (container.gif) "an image format" else "audio only"}, so subtitle tracks are dropped.")
        } else {
            Text("Subtitle tracks", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ChoiceChipGroup {
                StudioChoiceChip(
                    label = "Keep subtitles",
                    selected = spec.subtitleMode == SubtitleMode.COPY,
                    onClick = { controller.updateFfmpeg { it.copy(subtitleMode = SubtitleMode.COPY) } },
                )
                StudioChoiceChip(
                    label = "Drop subtitles",
                    selected = spec.subtitleMode == SubtitleMode.DISABLE,
                    onClick = { controller.updateFfmpeg { it.copy(subtitleMode = SubtitleMode.DISABLE) } },
                )
            }
            SectionHint(
                when {
                    spec.subtitleMode != SubtitleMode.COPY -> "No subtitle tracks are written."
                    container.id == "mp4" || container.id == "mov" -> "Text subtitles are converted to mov_text so MP4 and MOV players can show them. Image subtitles may not fit."
                    container.id == "webm" -> "Subtitles are converted to WebVTT, the only subtitle format WebM accepts."
                    else -> "Subtitle tracks are copied into the output unchanged."
                },
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        CheckRow(
            title = "Remove metadata",
            subtitle = "Clears existing tags, chapters and encoder notes before the tags below are written.",
            checked = spec.removeMetadata,
            onCheckedChange = { value -> controller.updateFfmpeg { it.copy(removeMetadata = value) } },
        )
        StudioTextField(
            value = spec.metadataTitle,
            onValueChange = { value -> controller.updateFfmpeg { it.copy(metadataTitle = value.take(160)) } },
            label = "Title tag",
            placeholder = "Leave empty to keep the source tag",
            modifier = Modifier.fillMaxWidth(),
        )
        StudioTextField(
            value = spec.metadataArtist,
            onValueChange = { value -> controller.updateFfmpeg { it.copy(metadataArtist = value.take(160)) } },
            label = "Artist tag",
            placeholder = "Leave empty to keep the source tag",
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun subtitlesSummary(spec: FfmpegSpec): String {
    val container = ContainerCatalog.byId(spec.container)
    if (container.audioOnly || container.gif) {
        return if (spec.removeMetadata) "Subtitles dropped · metadata removed" else "Subtitles dropped"
    }
    val parts = mutableListOf<String>()
    parts += if (spec.subtitleMode == SubtitleMode.COPY) "Keep subtitles" else "Drop subtitles"
    if (spec.removeMetadata) parts += "metadata removed"
    if (spec.metadataTitle.isNotBlank() || spec.metadataArtist.isNotBlank()) parts += "custom tags"
    return parts.joinToString(" · ")
}

@Composable
private fun ExtraArgsSection(controller: AppController, spec: FfmpegSpec) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    OptionSection(
        title = "Extra arguments",
        summary = extraSummary(spec),
        icon = Icons.Rounded.Terminal,
        expanded = open,
        onToggle = { open = !open },
    ) {
        StudioDropdown(
            label = "FFmpeg log level",
            selectedId = spec.logLevel,
            options = LogLevels.all.map { it to it },
            onSelect = { value -> controller.updateFfmpeg { it.copy(logLevel = value) } },
            supportingText = "Controls how much FFmpeg writes to the job log. Errors are always shown.",
            modifier = Modifier.fillMaxWidth(),
        )
        StudioTextField(
            value = spec.threads,
            onValueChange = { value -> controller.updateFfmpeg { it.copy(threads = value.filter(Char::isDigit).take(2)) } },
            label = "Encoder threads",
            placeholder = "Auto",
            supportingText = "A whole number from 1 to 64. Leave empty to let FFmpeg choose.",
            keyboardType = KeyboardType.Number,
            modifier = Modifier.fillMaxWidth(),
        )
        StudioTextField(
            value = spec.extraInputArgs,
            onValueChange = { value -> controller.updateFfmpeg { it.copy(extraInputArgs = value.take(600)) } },
            label = "Extra input arguments",
            placeholder = "-probesize 50M",
            supportingText = "Placed before the input file. Quote values that contain spaces.",
            monospace = true,
            modifier = Modifier.fillMaxWidth(),
        )
        StudioTextField(
            value = spec.extraOutputArgs,
            onValueChange = { value -> controller.updateFfmpeg { it.copy(extraOutputArgs = value.take(600)) } },
            label = "Extra output arguments",
            placeholder = "-movflags +faststart",
            supportingText = "Placed just before the output path. Later arguments override earlier ones.",
            monospace = true,
            modifier = Modifier.fillMaxWidth(),
        )
        SectionHint(
            text = "Arguments are split on spaces, and quotes keep values together. Anything you add here is shown in the command preview above the Convert button.",
            color = colors.onSurfaceVariant,
        )
    }
}

private fun extraSummary(spec: FfmpegSpec): String {
    val parts = mutableListOf("Log level ${spec.logLevel}")
    if (spec.threads.isNotBlank()) parts += "${spec.threads} threads"
    if (spec.extraInputArgs.isNotBlank()) parts += "extra input arguments"
    if (spec.extraOutputArgs.isNotBlank()) parts += "extra output arguments"
    return parts.joinToString(" · ")
}
