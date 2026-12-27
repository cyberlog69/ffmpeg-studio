package com.praveen.ffmpegstudio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.praveen.ffmpegstudio.core.StudioState
import com.praveen.ffmpegstudio.core.ThemeMode
import com.praveen.ffmpegstudio.core.ToolInfo

@Composable
fun SettingsScreen(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    compact: Boolean,
    onNotice: (String) -> Unit,
) {
    val horizontal = if (compact) 16.dp else 28.dp
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 920.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontal),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppearanceCard(controller, state)
            OutputCard(controller, state, actions, onNotice)
            ToolsCard(controller, state)
            DeviceCard(controller)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun AppearanceCard(controller: AppController, state: StudioState) {
    val colors = MaterialTheme.colorScheme
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Palette, "Appearance")
        SectionHint("Pick how FFmpeg Studio looks. The choice is remembered on this device and applies straight away.")
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ThemeMode.entries.forEach { mode ->
                ThemeOptionRow(
                    mode = mode,
                    selected = state.themeMode == mode,
                    onSelect = { controller.setTheme(mode) },
                )
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        if (controller.engine.supportsDynamicColor) {
            CheckRow(
                title = "Dynamic color",
                subtitle = "Use wallpaper colors on Android 12 and later. When on, it replaces the warm Workshop palette, including the contrast-tested button colors.",
                checked = state.dynamicColor,
                onCheckedChange = { controller.setDynamicColor(it) },
            )
        } else {
            SectionHint("Dynamic color follows wallpaper colors on Android 12 and later. On this platform the warm Workshop palette is always used.")
        }
    }
}

@Composable
private fun ThemeOptionRow(mode: ThemeMode, selected: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .focusOutline(shape)
            .clip(shape)
            .background(if (selected) colors.primaryContainer else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = colors.primary,
                unselectedColor = colors.onSurfaceVariant,
            ),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = mode.label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            )
            Text(
                text = mode.description,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OutputCard(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    onNotice: (String) -> Unit,
) {
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Folder, "Output files")
        OutputFolderRow(controller, state, actions, onNotice = onNotice)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SectionHint(
            if (actions.supportsDirectoryPicker) "Conversions and downloads both save here. The folder must already exist or be creatable by your user account."
            else "Conversions and downloads save to app storage. To put a finished file in Downloads, Photos or another app, open Jobs and use Export a copy.",
        )
    }
}

@Composable
private fun ToolsCard(controller: AppController, state: StudioState) {
    val colors = MaterialTheme.colorScheme
    val tools = state.tools
    val initialLoad = tools.loading && tools.ffmpeg == null && tools.ytDlp == null && !state.toolBusy
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Build, "Tools")
        if (initialLoad) {
            LoadingRow("Checking FFmpeg and yt-dlp...")
        } else {
            ToolRow(
                name = "FFmpeg",
                role = "Converts, filters and muxes media.",
                info = tools.ffmpeg,
                missingText = if (tools.bundled) "Could not start from the bundled libraries. Reinstall the app." else "Not found. Install tools or add ffmpeg to PATH.",
            )
            ToolRow(
                name = "ffprobe",
                role = "Reads media duration so progress and trim hints are exact.",
                info = tools.ffprobe,
                missingText = if (tools.bundled) "Not present in this build. Duration hints stay hidden." else "Not found. Duration hints stay hidden until it is installed.",
            )
            ToolRow(
                name = "yt-dlp",
                role = "Lists formats and downloads media.",
                info = tools.ytDlp,
                missingText = if (tools.bundled) "Could not start from the bundled copy. Reinstall the app." else "Not found. Install tools to download media.",
            )
            if (state.toolBusy) {
                LoadingRow(state.toolMessage ?: "Working...")
            } else if (tools.loading) {
                LoadingRow("Checking the installed tools...")
            }
        }
        val error = tools.error
        if (!error.isNullOrBlank() && !initialLoad) {
            BannerSurface(text = error, tone = BannerTone.ERROR, modifier = Modifier.fillMaxWidth())
        }
        if (tools.canInstall) {
            val missingTools = !tools.ffmpegReady || !tools.ytDlpReady
            ChoiceChipGroup(selectableGroup = false) {
                if (missingTools) {
                    SecondaryButton(
                        text = if (tools.ffmpeg == null && tools.ytDlp == null) "Install FFmpeg and yt-dlp" else "Repair tools",
                        onClick = { controller.installTools() },
                        enabled = !state.toolBusy && !tools.loading,
                        icon = Icons.Rounded.CloudDownload,
                    )
                }
                QuietButton(
                    text = "Update yt-dlp",
                    onClick = { controller.updateYtDlp() },
                    enabled = !state.toolBusy && !tools.loading,
                    icon = Icons.Rounded.Refresh,
                )
                QuietButton(
                    text = "Check again",
                    onClick = { controller.refreshTools() },
                    enabled = !state.toolBusy && !tools.loading,
                    icon = Icons.Rounded.Refresh,
                )
            }
            SectionHint("Install downloads the latest FFmpeg essentials build and yt-dlp from their official GitHub releases into your local FFmpegStudio tools folder. Update yt-dlp replaces only yt-dlp. Both need an internet connection.")
        } else if (tools.bundled) {
            SectionHint("FFmpeg and yt-dlp are bundled inside this app, so there is nothing to install. They update when you install a new app version.")
        }
        if (tools.bundled && (tools.ffmpegReady || tools.ytDlpReady)) {
            HorizontalDivider(color = colors.outlineVariant)
            SectionHint("Bundled libraries are unpacked on first launch. The first conversion can take a few seconds longer while that finishes.")
        }
    }
}

@Composable
private fun ToolRow(name: String, role: String, info: ToolInfo?, missingText: String) {
    val colors = MaterialTheme.colorScheme
    val ready = info != null
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceContainerLowest)
            .border(1.dp, colors.outlineVariant, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = if (ready) Icons.Rounded.CheckCircle else Icons.Rounded.Error,
            contentDescription = null,
            tint = if (ready) colors.tertiary else colors.error,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface,
                )
                StatusPill(
                    text = if (ready) "Ready" else "Missing",
                    containerColor = if (ready) colors.tertiaryContainer else colors.errorContainer,
                    contentColor = if (ready) colors.onTertiaryContainer else colors.onErrorContainer,
                )
            }
            Text(role, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (info != null) {
                Text(info.version, style = MaterialTheme.typography.bodySmall, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (info.path.isNotBlank() && info.path != "Bundled yt-dlp") {
                    Text(
                        text = info.path,
                        style = StudioMono.copy(color = colors.onSurfaceVariant, fontSize = 11.5.sp, lineHeight = 16.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(missingText, style = MaterialTheme.typography.bodySmall, color = colors.error)
            }
        }
    }
}

@Composable
private fun DeviceCard(controller: AppController) {
    val engine = controller.engine
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Memory, "This device")
        InfoRow("Platform", engine.platformName)
        InfoRow(
            label = "Dynamic color",
            value = if (engine.supportsDynamicColor) "Available on Android 12 and later" else "Not available on this platform",
        )
        InfoRow(
            label = "Browser cookies",
            value = if (engine.supportsBrowserCookies) "Read from Chrome, Edge, Firefox or Brave" else "Not available. Use a cookies.txt file instead",
        )
        InfoRow(
            label = "Output files",
            value = if (engine.supportsDirectoryPicker) "Any folder you choose on this PC" else "App storage, with Export a copy to shared storage",
        )
        InfoRow(
            label = "Tool updates",
            value = if (engine.supportsToolInstall) "Installed in the app from official GitHub releases" else "Bundled with app updates",
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SectionHint("Every conversion and download runs on this device. Nothing is uploaded to a server.")
    }
}
