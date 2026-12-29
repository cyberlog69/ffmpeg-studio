package com.praveen.ffmpegstudio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.praveen.ffmpegstudio.core.AppController
import com.praveen.ffmpegstudio.core.AudioCodecCatalog
import com.praveen.ffmpegstudio.core.CombineCommands
import com.praveen.ffmpegstudio.core.CombineMode
import com.praveen.ffmpegstudio.core.CombineSpec
import com.praveen.ffmpegstudio.core.ContainerCatalog
import com.praveen.ffmpegstudio.core.PathUtil
import com.praveen.ffmpegstudio.core.StudioState
import com.praveen.ffmpegstudio.core.Validation
import com.praveen.ffmpegstudio.core.ValidationResult
import com.praveen.ffmpegstudio.core.VideoCodecCatalog
import kotlin.math.roundToInt

@Composable
fun CombineScreen(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    workbench: Boolean,
    compact: Boolean,
    onNotice: (String) -> Unit,
) {
    val spec = state.combineSpec
    val validation = remember(spec) { Validation.validateCombine(spec) }
    val command = remember(spec, state.outputDir) { combinePreview(controller, spec, state.outputDir) }
    val outputDisplay = combineOutputPreview(controller, spec, state)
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
                CombineOptions(controller, state, actions, onNotice)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CombineActionPanel(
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
            CombineOptions(controller, state, actions, onNotice)
            CombineActionPanel(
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

private fun combinePreview(controller: AppController, spec: CombineSpec, outputDir: String): String {
    val dir = controller.engine.resolvePath(outputDir).ifBlank { "output" }
    val listPath = CombineCommands.listPath(spec, dir)
    val output = CombineCommands.outputPath(spec, dir)
    return CombineCommands.preview(CombineCommands.buildArgs(spec, listPath, output))
}

private fun combineOutputPreview(controller: AppController, spec: CombineSpec, state: StudioState): String {
    val dir = state.outputDirLabel.ifBlank { state.outputDir }.ifBlank { "output folder" }
    return CombineCommands.outputPath(spec, dir)
}

@Composable
private fun CombineActionPanel(
    controller: AppController,
    state: StudioState,
    command: String,
    outputDisplay: String,
    validation: ValidationResult,
    blocking: String?,
) {
    val ready = state.tools.ffmpegReady
    CommandPreviewCard(
        command = command,
        outputDisplay = outputDisplay,
        caption = "This is the exact command FFmpeg runs when you press Combine now. The file list is written next to the output when the job starts and removed when it ends.",
    )
    ValidationCard(validation = validation, blockingMessage = blocking)
    PrimaryButton(
        text = "Combine now",
        onClick = { controller.startCombine() },
        enabled = validation.ok && ready,
        icon = Icons.AutoMirrored.Rounded.CallMerge,
        modifier = Modifier.fillMaxWidth().testTag("combine.start"),
    )
    SectionHint("Combining runs in the background. Progress, log and the saved file appear under Jobs.")
}

@Composable
private fun CombineOptions(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    onNotice: (String) -> Unit,
) {
    CombineInputsCard(controller, state, actions, onNotice)
    CombineSettingsCard(controller, state)
    CombineExtraArgsSection(controller, state)
}

@Composable
private fun CombineInputsCard(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    onNotice: (String) -> Unit,
) {
    val spec = state.combineSpec
    val colors = MaterialTheme.colorScheme
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.AutoMirrored.Rounded.CallMerge, "Files to combine")
        if (spec.inputs.isEmpty()) {
            SectionHint(
                "No files yet. Add two or more. They are joined in the order shown, so put them in the order you want to watch or hear.",
            )
        } else {
            SectionHint("Files are joined top to bottom, end to end. Use the arrows to change the order.")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                spec.inputs.forEachIndexed { index, path ->
                    CombineInputRow(
                        index = index,
                        count = spec.inputs.size,
                        path = path,
                        displayName = controller.engine.displayNameFor(path),
                        onMoveUp = { controller.moveCombineInput(index, -1) },
                        onMoveDown = { controller.moveCombineInput(index, 1) },
                        onRemove = { controller.removeCombineInput(index) },
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (actions.supportsFilePicker) {
                SecondaryButton(
                    text = "Add file",
                    onClick = {
                        actions.pickFile(
                            kind = PickedFileKind.MEDIA,
                            onPicked = { picked -> if (picked != null) controller.addCombineFile(picked) },
                            onError = onNotice,
                        )
                    },
                    icon = Icons.Rounded.LibraryAdd,
                )
            }
            if (spec.inputs.isNotEmpty()) {
                QuietButton(
                    text = "Clear all",
                    color = MaterialTheme.colorScheme.error,
                    onClick = { controller.clearCombineInputs() },
                    icon = Icons.Rounded.Delete,
                )
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        OutputFolderRow(controller, state, actions, onNotice = onNotice)
    }
}

@Composable
private fun CombineInputRow(
    index: Int,
    count: Int,
    path: String,
    displayName: String,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = colors.surfaceContainerLowest,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = (index + 1).toString().padStart(2, '0'),
                style = StudioMono.copy(fontWeight = FontWeight.Bold, color = colors.primary, fontSize = 12.5.sp),
                modifier = Modifier.width(28.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = PathUtil.fileName(path).ifBlank { displayName },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onMoveUp, enabled = index > 0, modifier = Modifier.size(40.dp).focusOutline(RoundedCornerShape(10.dp), inset = true)) {
                Icon(Icons.Rounded.ExpandLess, contentDescription = "Move ${PathUtil.fileName(path)} up", tint = colors.onSurfaceVariant)
            }
            IconButton(onClick = onMoveDown, enabled = index < count - 1, modifier = Modifier.size(40.dp).focusOutline(RoundedCornerShape(10.dp), inset = true)) {
                Icon(Icons.Rounded.ExpandMore, contentDescription = "Move ${PathUtil.fileName(path)} down", tint = colors.onSurfaceVariant)
            }
            IconButton(onClick = onRemove, modifier = Modifier.size(40.dp).focusOutline(RoundedCornerShape(10.dp), inset = true)) {
                Icon(Icons.Rounded.Delete, contentDescription = "Remove ${PathUtil.fileName(path)}", tint = colors.error)
            }
        }
    }
}

@Composable
private fun CombineSettingsCard(controller: AppController, state: StudioState) {
    val spec = state.combineSpec
    val container = ContainerCatalog.byId(spec.container)
    val colors = MaterialTheme.colorScheme
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Movie, "Combined file")
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StudioTextField(
                value = spec.outputName,
                onValueChange = { value -> controller.updateCombine { it.copy(outputName = value.take(120)) } },
                label = "Output name",
                placeholder = "combined",
                modifier = Modifier.weight(1f).testTag("combine.name"),
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
            ) {
                Text(
                    text = ".${container.extension}",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    style = StudioMono.copy(color = colors.onSurface),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        StudioDropdown(
            label = "Container",
            selectedId = spec.container,
            options = ContainerCatalog.combineSplitContainers.map { it.id to it.label },
            onSelect = { value -> controller.updateCombine { it.copy(container = value) } },
            supportingText = "The container must hold the streams of every input. MP4 and MKV fit most files. Audio containers join audio only.",
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = "How to join",
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
        )
        ChoiceChipGroup {
            CombineMode.entries.forEach { mode ->
                StudioChoiceChip(
                    label = mode.label,
                    selected = spec.mode == mode,
                    onClick = { controller.updateCombine { it.copy(mode = mode) } },
                )
            }
        }
        SectionHint(
            when (spec.mode) {
                CombineMode.COPY -> "Joins files without re-encoding. Fast and lossless. Every file should share the same codecs, size and frame rate."
                CombineMode.REENCODE -> "Decodes every file and encodes one new file. Works with mixed sources and uses the quality settings below."
            },
        )
        if (spec.mode == CombineMode.REENCODE) {
            if (!container.audioOnly) {
                val webm = container.id == "webm"
                val maxQuality = if (webm) 63 else 51
                SliderRow(
                    label = "Quality",
                    valueText = "CRF ${spec.quality.coerceIn(0, maxQuality)}",
                    value = spec.quality.coerceIn(0, maxQuality).toFloat(),
                    valueRange = 0f..maxQuality.toFloat(),
                    onChange = { value -> controller.updateCombine { it.copy(quality = value.roundToInt()) } },
                    supporting = "23 is a good balance for H.264. Lower values make larger, cleaner files.",
                )
                if (!webm) {
                    StudioDropdown(
                        label = "Encoding speed",
                        selectedId = spec.preset,
                        options = VideoCodecCatalog.x264Presets.map { it to it },
                        onSelect = { value -> controller.updateCombine { it.copy(preset = value) } },
                        supportingText = "Slower presets compress better for the same quality.",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            StudioDropdown(
                label = "Audio bitrate",
                selectedId = spec.audioBitrate,
                options = AudioCodecCatalog.bitrates.map { it to it },
                onSelect = { value -> controller.updateCombine { it.copy(audioBitrate = value) } },
                supportingText = "Used for AAC, Opus, Vorbis and MP3 audio. Lossless audio formats ignore it.",
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HorizontalDivider(color = colors.outlineVariant)
        CheckRow(
            title = "Replace an existing file",
            subtitle = "When off, FFmpeg stops instead of overwriting a file with the same name.",
            checked = spec.overwrite,
            onCheckedChange = { value -> controller.updateCombine { it.copy(overwrite = value) } },
        )
    }
}

@Composable
private fun CombineExtraArgsSection(controller: AppController, state: StudioState) {
    var open by remember { mutableStateOf(false) }
    val spec = state.combineSpec
    OptionSection(
        title = "Extra arguments",
        summary = if (spec.extraArgs.isBlank()) "None" else spec.extraArgs.trim(),
        icon = Icons.Rounded.Terminal,
        expanded = open,
        onToggle = { open = !open },
    ) {
        StudioTextField(
            value = spec.extraArgs,
            onValueChange = { value -> controller.updateCombine { it.copy(extraArgs = value.take(600)) } },
            label = "Extra FFmpeg arguments",
            placeholder = "-fflags +genpts",
            supportingText = "Added just before the output path. Quote values that contain spaces.",
            monospace = true,
            singleLine = false,
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
        SectionHint("Anything here appears in the command preview before Combine now.")
    }
}
