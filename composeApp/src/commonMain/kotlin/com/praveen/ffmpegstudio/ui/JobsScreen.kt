package com.praveen.ffmpegstudio.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.praveen.ffmpegstudio.core.AppController
import com.praveen.ffmpegstudio.core.AppTab
import com.praveen.ffmpegstudio.core.JobRecord
import com.praveen.ffmpegstudio.core.JobStatus
import com.praveen.ffmpegstudio.core.PathUtil
import com.praveen.ffmpegstudio.core.StudioState
import kotlin.math.roundToInt

@Composable
fun JobsScreen(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    compact: Boolean,
    onNotice: (String) -> Unit,
) {
    val jobs = state.jobs
    val horizontal = if (compact) 16.dp else 28.dp
    if (jobs.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontal),
        ) {
            EmptyState(
                icon = Icons.Rounded.History,
                title = "No jobs yet",
                body = "Conversions, combinations and splits appear here with live progress, the exact command, the full log and every file each one saved.",
                modifier = Modifier.widthIn(max = 760.dp),
                actions = {
                    SecondaryButton(
                        text = "Convert a file",
                        onClick = { controller.selectTab(AppTab.CONVERT) },
                        icon = Icons.Rounded.Movie,
                    )
                    SecondaryButton(
                        text = "Combine files",
                        onClick = { controller.selectTab(AppTab.COMBINE) },
                        icon = Icons.AutoMirrored.Rounded.CallMerge,
                    )
                    SecondaryButton(
                        text = "Split a file",
                        onClick = { controller.selectTab(AppTab.SPLIT) },
                        icon = Icons.AutoMirrored.Rounded.CallSplit,
                    )
                },
            )
        }
        return
    }

    val running = jobs.count { it.status == JobStatus.RUNNING }
    val finished = jobs.size - running
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 1120.dp)
                .fillMaxWidth()
                .padding(horizontal = horizontal),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        running > 0 && finished > 0 -> "$running running · $finished finished"
                        running > 0 -> if (running == 1) "1 running" else "$running running"
                        finished == 1 -> "1 finished job"
                        else -> "$finished finished jobs"
                    },
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (finished > 0) {
                    QuietButton(
                        text = "Clear finished",
                        onClick = { controller.clearFinishedJobs() },
                        icon = Icons.Rounded.Delete,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 36.dp),
            ) {
                items(jobs, key = { it.id }) { job ->
                    JobCard(controller, state, job, actions, onNotice)
                }
            }
        }
    }
}

private data class PillColors(val container: Color, val content: Color)

@Composable
private fun pillColors(status: JobStatus): PillColors {
    val colors = MaterialTheme.colorScheme
    return when (status) {
        JobStatus.RUNNING -> PillColors(colors.primaryContainer, colors.onPrimaryContainer)
        JobStatus.SUCCEEDED -> PillColors(colors.tertiaryContainer, colors.onTertiaryContainer)
        JobStatus.FAILED -> PillColors(colors.errorContainer, colors.onErrorContainer)
        JobStatus.CANCELLED -> PillColors(colors.surfaceContainerHighest, colors.onSurfaceVariant)
    }
}

private fun jobMeta(job: JobRecord): String = buildString {
    append(job.kind.label)
    if (job.startedLabel.isNotBlank()) append(" · Started ").append(job.startedLabel)
    if (job.finishedLabel != null) append(" · Finished ").append(job.finishedLabel)
}

@Composable
private fun JobCard(
    controller: AppController,
    state: StudioState,
    job: JobRecord,
    actions: PlatformActions,
    onNotice: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val expanded = state.expandedJobId == job.id
    val pill = pillColors(job.status)
    val cardShape = RoundedCornerShape(16.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = cardShape,
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        border = BorderStroke(
            1.dp,
            if (job.status == JobStatus.RUNNING) colors.primary.copy(alpha = 0.6f) else colors.outlineVariant,
        ),
    ) {
        Column {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusOutline(RoundedCornerShape(14.dp), inset = true)
                    .clickable(
                        onClickLabel = if (expanded) "Collapse job details" else "Expand job details",
                        role = Role.Button,
                    ) { controller.toggleJobExpanded(job.id) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(36.dp).clip(CircleShape).background(pill.container),
                        contentAlignment = Alignment.Center,
                    ) {
                        when (job.status) {
                            JobStatus.RUNNING -> CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colors.primary,
                            )
                            JobStatus.SUCCEEDED -> Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = pill.content,
                                modifier = Modifier.size(20.dp),
                            )
                            JobStatus.FAILED -> Icon(
                                Icons.Rounded.Error,
                                contentDescription = null,
                                tint = pill.content,
                                modifier = Modifier.size(20.dp),
                            )
                            JobStatus.CANCELLED -> Icon(
                                Icons.Rounded.Stop,
                                contentDescription = null,
                                tint = pill.content,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(job.title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                        Text(jobMeta(job), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Spacer(Modifier.width(8.dp))
                    StatusPill(text = job.status.label, containerColor = pill.container, contentColor = pill.content)
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                    )
                }
                if (job.status == JobStatus.RUNNING) {
                    StudioProgressBar(progress = job.progress)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = job.progressText,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        val progress = job.progress
                        if (progress != null) {
                            Text(
                                text = "${(progress.coerceIn(0f, 1f) * 100).roundToInt()}%",
                                style = StudioMono.copy(color = colors.primary, fontWeight = FontWeight.Bold),
                            )
                        }
                    }
                } else if (job.status == JobStatus.FAILED && !expanded && job.error != null) {
                    Text(
                        text = job.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (job.status == JobStatus.RUNNING) {
                            SecondaryButton(
                                text = if (job.cancelRequested) "Stopping..." else "Cancel job",
                                onClick = { controller.cancelJob(job.id) },
                                enabled = !job.cancelRequested,
                                icon = Icons.Rounded.Stop,
                            )
                            Spacer(Modifier.width(10.dp))
                            SectionHint(
                                text = if (job.cancelRequested) "Asking the process to stop. It may take a moment to clean up." else "Stopping a job keeps whatever was already written if the tool allows it.",
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            QuietButton(
                                text = "Remove from history",
                                onClick = { controller.removeJob(job.id) },
                                icon = Icons.Rounded.Delete,
                                color = colors.error,
                            )
                        }
                    }
                    if (job.status == JobStatus.FAILED && job.error != null) {
                        BannerSurface(
                            text = job.error,
                            tone = BannerTone.ERROR,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (job.status == JobStatus.SUCCEEDED && job.outputPaths.isEmpty()) {
                        SectionHint("The job finished, but the saved file name was not in the tool output. Check the log below to see where it went.")
                    }
                    job.outputPaths.forEach { path ->
                        OutputRow(path = path, actions = actions, onNotice = onNotice)
                    }
                    CodeBlock(label = "Command", text = job.command, copyLabel = "Copy command")
                    val logScroll = rememberScrollState()
                    LaunchedEffect(job.log.size, expanded) {
                        if (expanded) {
                            withFrameNanos { }
                            logScroll.scrollTo(Int.MAX_VALUE)
                        }
                    }
                    CodeBlock(
                        label = "Output log",
                        text = job.log.joinToString("\n").ifEmpty { "No output yet." },
                        copyLabel = "Copy log",
                        maxHeight = 280.dp,
                        scrollState = logScroll,
                    )
                }
            }
        }
    }
}

@Composable
private fun OutputRow(path: String, actions: PlatformActions, onNotice: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = colors.tertiaryContainer,
        contentColor = colors.onTertiaryContainer,
        border = BorderStroke(1.dp, colors.tertiary.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = colors.onTertiaryContainer,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Saved file",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onTertiaryContainer,
                )
            }
            SelectionContainer {
                Text(path, style = StudioMono.copy(color = colors.onTertiaryContainer))
            }
            ChoiceChipGroup(selectableGroup = false) {
                CopyButton(text = path, color = colors.onTertiaryContainer, label = "Copy path")
                if (actions.supportsRevealInFolder) {
                    QuietButton(
                        text = "Show in folder",
                        onClick = { actions.revealInFolder(path) },
                        icon = Icons.Rounded.FolderOpen,
                        color = colors.onTertiaryContainer,
                    )
                }
                if (actions.supportsExportCopy) {
                    QuietButton(
                        text = "Export a copy",
                        onClick = {
                            actions.exportCopy(path, PathUtil.fileName(path)) { result ->
                                if (result != null) {
                                    result
                                        .onSuccess { onNotice("Saved a copy as $it.") }
                                        .onFailure { onNotice("Could not save a copy: ${it.message ?: "unknown error"}") }
                                }
                            }
                        },
                        icon = Icons.Rounded.SaveAlt,
                        color = colors.onTertiaryContainer,
                    )
                }
            }
        }
    }
}
