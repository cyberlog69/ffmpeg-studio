package com.praveen.ffmpegstudio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.praveen.ffmpegstudio.core.AppController
import com.praveen.ffmpegstudio.core.OutputTarget
import com.praveen.ffmpegstudio.core.StudioState
import com.praveen.ffmpegstudio.core.ValidationResult

/**
 * Primary focal card on Convert, Combine and Split: the exact command in a dark ink block,
 * with a copy button and the destination it writes to.
 */
@Composable
fun CommandPreviewCard(
    command: String,
    modifier: Modifier = Modifier,
    outputDisplay: String? = null,
    caption: String? = null,
) {
    val code = LocalCodeColors.current
    val shape = RoundedCornerShape(14.dp)
    StudioCard(modifier = modifier, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Command preview", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            CopyButton(text = command, color = MaterialTheme.colorScheme.primary, label = "Copy")
        }
        if (caption != null) {
            SectionHint(caption)
        }
        Surface(shape = shape, color = code.container, contentColor = code.content, border = BorderStroke(1.dp, code.border)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SelectionContainer {
                    Text(text = command, style = StudioMono.copy(color = code.content))
                }
                if (outputDisplay != null) {
                    HorizontalDivider(color = code.border)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Saves to", style = MaterialTheme.typography.labelMedium, color = code.muted)
                        Text(
                            text = outputDisplay,
                            style = StudioMono.copy(color = code.content, fontSize = 11.5.sp, lineHeight = 17.sp),
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ValidationLine(text: String, isError: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val container = if (isError) colors.errorContainer else colors.secondaryContainer
    val content = if (isError) colors.onErrorContainer else colors.onSecondaryContainer
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp), color = container, contentColor = content) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (isError) Icons.Rounded.Error else Icons.Rounded.Info,
                contentDescription = if (isError) "Error" else "Note",
                modifier = Modifier.size(17.dp),
                tint = content,
            )
            Text(text, style = MaterialTheme.typography.bodyMedium, color = content, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
fun ValidationCard(
    validation: ValidationResult,
    modifier: Modifier = Modifier,
    blockingMessage: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val errors = buildList {
        if (blockingMessage != null) add(blockingMessage)
        addAll(validation.errors)
    }
    val warnings = validation.warnings
    val statusTitle = when {
        errors.isNotEmpty() -> "Fix before running"
        warnings.isNotEmpty() -> "Ready with notes"
        else -> "Ready to run"
    }
    StudioCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (errors.isEmpty()) Icons.Rounded.Check else Icons.Rounded.Error,
                contentDescription = null,
                tint = if (errors.isEmpty()) colors.tertiary else colors.error,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(statusTitle, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        }
        if (errors.isEmpty() && warnings.isEmpty()) {
            SectionHint("The command preview matches these settings, and the tools it needs are ready.")
        }
        errors.forEach { ValidationLine(text = it, isError = true) }
        warnings.forEach { ValidationLine(text = it, isError = false) }
    }
}

/** Shared output folder row for Convert, Combine and Split. */
@Composable
fun OutputFolderRow(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    onNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val isDefault = state.outputDir == controller.engine.defaultOutputDir()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Folder, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Output folder", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text(
                    text = state.outputDirLabel.ifBlank { state.outputDir.ifBlank { "Not set" } },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (actions.supportsDirectoryPicker) {
                Spacer(Modifier.width(8.dp))
                SecondaryButton(
                    text = "Change",
                    onClick = {
                        actions.pickDirectory(
                            title = "Choose output folder",
                            startDir = state.outputDir,
                            onPicked = { picked ->
                                if (picked != null) {
                                    controller.setOutputDirectory(OutputTarget(picked.displayPath, picked.actualPath))
                                }
                            },
                            onError = onNotice,
                        )
                    },
                )
            }
        }
        if (actions.supportsDirectoryPicker) {
            if (!isDefault) {
                QuietButton(text = "Use default folder", onClick = { controller.resetOutputDirectory() })
            }
        } else {
            SectionHint("On Android, outputs stay in the app's storage so FFmpeg can write to them. Use Export a copy on a finished job to save into shared storage.")
        }
    }
}

@Composable
fun MiniFact(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor, fontWeight = FontWeight.Medium)
    }
}
