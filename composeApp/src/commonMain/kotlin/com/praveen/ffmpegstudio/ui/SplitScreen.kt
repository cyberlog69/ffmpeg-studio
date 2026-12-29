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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.praveen.ffmpegstudio.core.AppController
import com.praveen.ffmpegstudio.core.AudioCodecCatalog
import com.praveen.ffmpegstudio.core.ContainerCatalog
import com.praveen.ffmpegstudio.core.PathUtil
import com.praveen.ffmpegstudio.core.SplitCommands
import com.praveen.ffmpegstudio.core.SplitMode
import com.praveen.ffmpegstudio.core.SplitSpec
import com.praveen.ffmpegstudio.core.StudioState
import com.praveen.ffmpegstudio.core.Validation
import com.praveen.ffmpegstudio.core.ValidationResult
import com.praveen.ffmpegstudio.core.VideoCodecCatalog
import com.praveen.ffmpegstudio.core.formatClock
import kotlin.math.roundToInt

@Composable
fun SplitScreen(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    workbench: Boolean,
    compact: Boolean,
    onNotice: (String) -> Unit,
) {
    val spec = state.splitSpec
    val validation = remember(spec) { Validation.validateSplit(spec) }
    val command = remember(spec, state.outputDir) { splitPreview(controller, spec, state.outputDir) }
    val outputDisplay = splitOutputPreview(controller, spec, state)
    val blocking = when {
        state.tools.loading && state.tools.ffmpeg == null -> "Checking that FFmpeg is available..."
        !state.tools.ffmpegReady -> "FFmpeg is not ready. Open Settings to install or repair it."
        else -> null
    }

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
                SplitOptions(controller, state, actions, onNotice)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SplitActionPanel(
                    controller = controller,
                    state = state,
                    command = command,
                    outputDisplay = outputDisplay,
                    validation = validation,
                    blocking = blocking,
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
            SplitOptions(controller, state, actions, onNotice)
            SplitActionPanel(
                controller = controller,
                state = state,
                command = command,
                outputDisplay = outputDisplay,
                validation = validation,
                blocking = blocking,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun splitPreview(controller: AppController, spec: SplitSpec, outputDir: String): String {
    val dir = controller.engine.resolvePath(outputDir).ifBlank { "output" }
    val input = controller.engine.resolvePath(spec.input).ifBlank { "input" }
    return try {
        when (spec.mode) {
            SplitMode.SEGMENTS -> {
                val pattern = SplitCommands.segmentPattern(spec, dir)
                val segmentSeconds = Validation.parseTimeToSeconds(spec.segmentSeconds) ?: 60.0
                val segmentTime = spec.segmentSeconds.trim().ifBlank { "60" }
                SplitCommands.preview(SplitCommands.buildSegmentArgs(spec, input, pattern, segmentTime, segmentSeconds))
            }
            SplitMode.RANGES -> {
                val ranges = SplitCommands.parseRanges(spec.ranges)
                ranges.mapIndexed { index, range ->
                    val output = PathUtil.join(dir, SplitCommands.rangeOutputName(spec, index))
                    SplitCommands.preview(SplitCommands.buildRangeArgs(spec, input, range.start, range.end, output))
                }.joinToString("\n")
            }
        }
    } catch (t: Exception) {
        // The validation card explains what is wrong; keep the preview close to shape.
        val output = PathUtil.join(dir, SplitCommands.rangeOutputName(spec, 0))
        SplitCommands.preview(SplitCommands.buildRangeArgs(spec, input, 0.0, 30.0, output))
    }
}

private fun splitOutputPreview(controller: AppController, spec: SplitSpec, state: StudioState): String {
    val dir = state.outputDirLabel.ifBlank { state.outputDir }.ifBlank { "output folder" }
    val prefix = SplitCommands.prefix(spec)
    val ext = SplitCommands.extension(spec)
    return when (spec.mode) {
        SplitMode.SEGMENTS -> "$dir ($prefix-01.$ext, $prefix-02.$ext, ...)"
        SplitMode.RANGES -> "$dir ($prefix-01.$ext, $prefix-02.$ext, ...)"
    }
}

@Composable
private fun SplitActionPanel(
    controller: AppController,
    state: StudioState,
    command: String,
    outputDisplay: String,
    validation: ValidationResult,
    blocking: String?,
) {
    val ready = state.tools.ffmpegReady
    val caption = when (state.splitSpec.mode) {
        SplitMode.SEGMENTS -> "This is the exact command FFmpeg runs when you press Split now. Segments are numbered from 01."
        SplitMode.RANGES -> "These are the exact commands FFmpeg runs when you press Split now, one for each range in order."
    }
    CommandPreviewCard(
        command = command,
        outputDisplay = outputDisplay,
        caption = caption,
    )
    ValidationCard(validation = validation, blockingMessage = blocking)
    PrimaryButton(
        text = "Split now",
        onClick = { controller.startSplit() },
        enabled = validation.ok && ready,
        icon = Icons.AutoMirrored.Rounded.CallSplit,
        modifier = Modifier.fillMaxWidth().testTag("split.start"),
    )
    SectionHint("Splitting runs in the background. Progress, commands, log and every saved file appear under Jobs.")
}

@Composable
private fun SplitOptions(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    onNotice: (String) -> Unit,
) {
    SplitSourceCard(controller, state, actions, onNotice)
    SplitSettingsCard(controller, state)
    SplitExtraArgsSection(controller, state)
}

@Composable
private fun SplitSourceCard(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    onNotice: (String) -> Unit,
) {
    val spec = state.splitSpec
    val colors = MaterialTheme.colorScheme
    val inputText = if (actions.allowsManualPaths) spec.input else controller.engine.displayNameFor(spec.input).takeIf { spec.input.isNotBlank() }.orEmpty()
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.AutoMirrored.Rounded.CallSplit, "Source file")
        StudioTextField(
            value = inputText,
            onValueChange = { if (actions.allowsManualPaths) controller.setSplitPath(it) },
            label = "File to split",
            placeholder = if (actions.allowsManualPaths) "Paste a file path or choose a file" else "No file chosen",
            readOnly = !actions.allowsManualPaths,
            modifier = Modifier.fillMaxWidth().testTag("split.input"),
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
                            onPicked = { picked -> controller.setSplitFile(picked) },
                            onError = onNotice,
                        )
                    },
                    icon = Icons.Rounded.FolderOpen,
                )
            }
            if (spec.input.isNotBlank()) {
                QuietButton(
                    text = "Clear",
                    onClick = { controller.setSplitPath("") },
                    icon = Icons.Rounded.ClearAll,
                )
            }
            if (spec.input.isNotBlank() && !state.splitProbing && state.splitDurationSeconds == null) {
                QuietButton(
                    text = "Read length",
                    onClick = { controller.probeCurrentSplitInput() },
                    icon = Icons.Rounded.Timer,
                )
            }
        }
        when {
            state.splitProbing -> LoadingRow("Reading the media length...")
            state.splitDurationSeconds != null -> SectionHint(
                "Source length: ${formatClock(state.splitDurationSeconds)}. Progress uses it while the job runs.",
            )
            else -> SectionHint(
                "FFmpeg reads the file directly. The length only adds a more exact progress bar.",
            )
        }
        HorizontalDivider(color = colors.outlineVariant)
        OutputFolderRow(controller, state, actions, onNotice = onNotice)
    }
}

@Composable
private fun SplitSettingsCard(controller: AppController, state: StudioState) {
    val spec = state.splitSpec
    val container = ContainerCatalog.byId(spec.container)
    val colors = MaterialTheme.colorScheme
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Tune, "Split settings")
        StudioTextField(
            value = spec.outputName,
            onValueChange = { value -> controller.updateSplit { it.copy(outputName = value.take(120)) } },
            label = "Output name prefix",
            placeholder = "part",
            supportingText = "Each piece gets this prefix plus a number: part-01, part-02 and so on.",
            modifier = Modifier.fillMaxWidth().testTag("split.name"),
        )
        StudioDropdown(
            label = "Output container",
            selectedId = spec.container,
            options = ContainerCatalog.combineSplitContainers.map { it.id to it.label },
            onSelect = { value -> controller.updateSplit { it.copy(container = value) } },
            supportingText = "Pieces use this container and its extension. Pick one that fits the streams in the source.",
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "How to split",
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
        )
        ChoiceChipGroup {
            SplitMode.entries.forEach { mode ->
                StudioChoiceChip(
                    label = mode.label,
                    selected = spec.mode == mode,
                    onClick = { controller.updateSplit { it.copy(mode = mode) } },
                )
            }
        }
        when (spec.mode) {
            SplitMode.SEGMENTS -> {
                SectionHint("Every piece gets the same length, for example 60 seconds. The last piece holds whatever is left.")
                StudioTextField(
                    value = spec.segmentSeconds,
                    onValueChange = { value -> controller.updateSplit { it.copy(segmentSeconds = value.trim().take(16)) } },
                    label = "Segment length",
                    placeholder = "60",
                    supportingText = "Seconds such as 60 or 90, or a clock time such as 01:30. Must be greater than zero.",
                    modifier = Modifier.fillMaxWidth().testTag("split.segment"),
                )
            }
            SplitMode.RANGES -> {
                SectionHint(
                    "Write one range per line as start-end, for example 00:00-00:30. Use end as the finish to run to the end of the file. Files are numbered in the order listed.",
                )
                StudioTextField(
                    value = spec.ranges,
                    onValueChange = { value -> controller.updateSplit { it.copy(ranges = value.take(1200)) } },
                    label = "Ranges",
                    placeholder = "00:00-00:30\n00:30-01:00\n01:00-end",
                    supportingText = "Times can be seconds such as 90 or clock times such as 01:30. Up to 50 ranges.",
                    monospace = true,
                    singleLine = false,
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth().testTag("split.ranges"),
                )
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        CheckRow(
            title = "Re-encode for exact cuts",
            subtitle = "Off keeps streams untouched and cuts at the nearest keyframe. On encodes new video and audio at the exact split point.",
            checked = spec.reencode,
            onCheckedChange = { value -> controller.updateSplit { it.copy(reencode = value) } },
        )
        if (spec.reencode) {
            if (!container.audioOnly) {
                val webm = container.id == "webm"
                val maxQuality = if (webm) 63 else 51
                SliderRow(
                    label = "Quality",
                    valueText = "CRF ${spec.quality.coerceIn(0, maxQuality)}",
                    value = spec.quality.coerceIn(0, maxQuality).toFloat(),
                    valueRange = 0f..maxQuality.toFloat(),
                    onChange = { value -> controller.updateSplit { it.copy(quality = value.roundToInt()) } },
                    supporting = "23 is a good balance for H.264. Lower values make larger, cleaner files.",
                )
                if (!webm) {
                    StudioDropdown(
                        label = "Encoding speed",
                        selectedId = spec.preset,
                        options = VideoCodecCatalog.x264Presets.map { it to it },
                        onSelect = { value -> controller.updateSplit { it.copy(preset = value) } },
                        supportingText = "Slower presets compress better for the same quality.",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            StudioDropdown(
                label = "Audio bitrate",
                selectedId = spec.audioBitrate,
                options = AudioCodecCatalog.bitrates.map { it to it },
                onSelect = { value -> controller.updateSplit { it.copy(audioBitrate = value) } },
                supportingText = "Used for AAC, Opus, Vorbis and MP3 audio. Lossless audio formats ignore it.",
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HorizontalDivider(color = colors.outlineVariant)
        CheckRow(
            title = "Replace existing files",
            subtitle = "When off, FFmpeg stops instead of overwriting a file with the same name.",
            checked = spec.overwrite,
            onCheckedChange = { value -> controller.updateSplit { it.copy(overwrite = value) } },
        )
    }
}

@Composable
private fun SplitExtraArgsSection(controller: AppController, state: StudioState) {
    var open by remember { mutableStateOf(false) }
    val spec = state.splitSpec
    OptionSection(
        title = "Extra arguments",
        summary = if (spec.extraArgs.isBlank()) "None" else spec.extraArgs.trim(),
        icon = Icons.Rounded.Terminal,
        expanded = open,
        onToggle = { open = !open },
    ) {
        StudioTextField(
            value = spec.extraArgs,
            onValueChange = { value -> controller.updateSplit { it.copy(extraArgs = value.take(600)) } },
            label = "Extra FFmpeg arguments",
            placeholder = "-avoid_negative_ts make_zero",
            supportingText = "Added just before the output pattern or path. Quote values that contain spaces.",
            monospace = true,
            singleLine = false,
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        SectionHint("Anything here appears in the command preview before Split now.")
    }
}
