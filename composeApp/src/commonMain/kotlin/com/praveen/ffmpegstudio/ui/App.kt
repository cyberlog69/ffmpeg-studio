package com.praveen.ffmpegstudio.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.praveen.ffmpegstudio.core.AppController
import com.praveen.ffmpegstudio.core.AppTab
import com.praveen.ffmpegstudio.core.StudioState
import com.praveen.ffmpegstudio.core.ThemeMode
import kotlinx.coroutines.delay

@Composable
fun App(controller: AppController, actions: PlatformActions) {
    val state by controller.state.collectAsState()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val availableWidth = maxWidth
        val wide = availableWidth >= 920.dp
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                StudioRail(selected = state.tab, running = state.runningJobs, onSelect = controller::selectTab)
                Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Shell(controller, state, actions, compact = false, contentWidth = availableWidth - 97.dp)
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Shell(controller, state, actions, compact = true, contentWidth = availableWidth)
                }
                StudioBottomBar(selected = state.tab, running = state.runningJobs, onSelect = controller::selectTab)
            }
        }
    }
}

private fun tabIcon(tab: AppTab): ImageVector = when (tab) {
    AppTab.CONVERT -> Icons.Rounded.Movie
    AppTab.COMBINE -> Icons.AutoMirrored.Rounded.CallMerge
    AppTab.SPLIT -> Icons.AutoMirrored.Rounded.CallSplit
    AppTab.ACTIVITY -> Icons.Rounded.History
    AppTab.SETTINGS -> Icons.Rounded.Settings
}

private fun tabSubtitle(tab: AppTab): String = when (tab) {
    AppTab.CONVERT -> "Trim, convert and re-encode with FFmpeg."
    AppTab.COMBINE -> "Join several files into one, end to end."
    AppTab.SPLIT -> "Cut one file into segments or custom ranges."
    AppTab.ACTIVITY -> "Every conversion, combine, split from this session."
    AppTab.SETTINGS -> "Tools, appearance and where finished files land."
}

private fun themeIcon(mode: ThemeMode): ImageVector = when (mode) {
    ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
    ThemeMode.LIGHT -> Icons.Rounded.LightMode
    ThemeMode.DARK -> Icons.Rounded.DarkMode
}

private fun nextThemeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> "Light"
    ThemeMode.LIGHT -> "Dark"
    ThemeMode.DARK -> "Follow system"
}

@Composable
private fun Shell(controller: AppController, state: StudioState, actions: PlatformActions, compact: Boolean, contentWidth: Dp) {
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(5500)
            notice = null
        }
    }
    val horizontal = if (compact) 16.dp else 28.dp
    Column(Modifier.fillMaxSize()) {
        TopHeader(state, controller, compact)
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = horizontal),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!state.tools.loading && !state.tools.allReady) {
                MissingToolsBanner(state, controller)
            }
            AnimatedVisibility(visible = notice != null) {
                val message = notice
                if (message != null) {
                    BannerSurface(
                        text = message,
                        tone = BannerTone.INFO,
                        modifier = Modifier.fillMaxWidth(),
                        action = {
                            IconButton(
                                onClick = { notice = null },
                                modifier = Modifier.size(40.dp).focusOutline(CircleShape, inset = true),
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss message", modifier = Modifier.size(18.dp))
                            }
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (state.tab) {
                AppTab.CONVERT -> ConvertScreen(
                    controller = controller,
                    state = state,
                    actions = actions,
                    workbench = contentWidth >= 1000.dp,
                    compact = compact,
                    onNotice = { notice = it },
                )
                AppTab.COMBINE -> CombineScreen(
                    controller = controller,
                    state = state,
                    actions = actions,
                    workbench = contentWidth >= 1000.dp,
                    compact = compact,
                    onNotice = { notice = it },
                )
                AppTab.SPLIT -> SplitScreen(
                    controller = controller,
                    state = state,
                    actions = actions,
                    workbench = contentWidth >= 1000.dp,
                    compact = compact,
                    onNotice = { notice = it },
                )
                AppTab.ACTIVITY -> JobsScreen(
                    controller = controller,
                    state = state,
                    actions = actions,
                    compact = compact,
                    onNotice = { notice = it },
                )
                AppTab.SETTINGS -> SettingsScreen(
                    controller = controller,
                    state = state,
                    actions = actions,
                    compact = compact,
                    onNotice = { notice = it },
                )
            }
        }
    }
}

@Composable
private fun TopHeader(state: StudioState, controller: AppController, compact: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (compact) 16.dp else 28.dp,
                end = if (compact) 8.dp else 20.dp,
                top = if (compact) 10.dp else 20.dp,
                bottom = 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (compact) {
            Monogram(size = 38.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            if (compact) {
                Text(
                    text = "FFmpeg Studio",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = state.tab.title,
                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = tabSubtitle(state.tab),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        if (state.runningJobs > 0) {
            Spacer(Modifier.width(6.dp))
            Row(
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .focusOutline(RoundedCornerShape(10.dp))
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.primaryContainer)
                    .clickable(role = Role.Button, onClickLabel = "Open jobs", onClick = { controller.selectTab(AppTab.ACTIVITY) })
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = colors.onPrimaryContainer,
                )
                Text(
                    text = "${state.runningJobs} running",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        IconButton(
            onClick = { controller.cycleTheme() },
            modifier = Modifier.focusOutline(CircleShape),
        ) {
            Icon(
                imageVector = themeIcon(state.themeMode),
                contentDescription = "Theme: ${state.themeMode.label}. Switch to ${nextThemeLabel(state.themeMode)}.",
                tint = colors.onSurface,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.Rounded.Movie,
            contentDescription = "FFmpeg Studio",
            tint = colors.primary,
        )
    }
}

@Composable
private fun MissingToolsBanner(state: StudioState, controller: AppController) {
    val tools = state.tools
    if (tools.ffmpegReady) return
    val message = if (tools.bundled) {
        "FFmpeg did not start from the bundled libraries. Open Settings to see what is missing."
    } else {
        "FFmpeg was not found. Install it in Settings to convert, combine and split files."
    }
    BannerSurface(
        text = message,
        tone = BannerTone.ERROR,
        modifier = Modifier.fillMaxWidth().focusOutline(RoundedCornerShape(14.dp), inset = true),
        action = { QuietButton(text = "Open Settings", onClick = { controller.selectTab(AppTab.SETTINGS) }) },
    )
}

@Composable
private fun StudioRail(selected: AppTab, running: Int, onSelect: (AppTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        modifier = Modifier.width(96.dp).fillMaxHeight(),
    ) {
        Column(Modifier.fillMaxSize().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Monogram(size = 44.dp)
            Spacer(Modifier.height(8.dp))
            Text(
                text = "FFmpeg Studio",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    textAlign = TextAlign.Center,
                ),
                color = colors.onSurface,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            Spacer(Modifier.height(18.dp))
            AppTab.entries.forEach { tab ->
                NavigationRailItem(
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                    icon = {
                        if (tab == AppTab.ACTIVITY && running > 0) {
                            BadgedBox(badge = { Badge { Text(running.toString()) } }) {
                                Icon(tabIcon(tab), contentDescription = null)
                            }
                        } else {
                            Icon(tabIcon(tab), contentDescription = null)
                        }
                    },
                    label = { Text(tab.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                    alwaysShowLabel = true,
                    modifier = Modifier.focusOutline(RoundedCornerShape(12.dp), inset = true),
                    colors = NavigationRailItemDefaults.colors(
                        selectedIconColor = colors.onPrimaryContainer,
                        selectedTextColor = colors.onSurface,
                        indicatorColor = colors.primaryContainer,
                        unselectedIconColor = colors.onSurfaceVariant,
                        unselectedTextColor = colors.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

@Composable
private fun StudioBottomBar(selected: AppTab, running: Int, onSelect: (AppTab) -> Unit) {
    val colors = MaterialTheme.colorScheme
    NavigationBar(containerColor = colors.surfaceContainerLow, tonalElevation = 0.dp) {
        AppTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                icon = {
                    if (tab == AppTab.ACTIVITY && running > 0) {
                        BadgedBox(badge = { Badge { Text(running.toString()) } }) {
                            Icon(tabIcon(tab), contentDescription = null)
                        }
                    } else {
                        Icon(tabIcon(tab), contentDescription = null)
                    }
                },
                label = { Text(tab.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                alwaysShowLabel = true,
                modifier = Modifier.focusOutline(RoundedCornerShape(12.dp), inset = true),
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.onPrimaryContainer,
                    selectedTextColor = colors.onSurface,
                    indicatorColor = colors.primaryContainer,
                    unselectedIconColor = colors.onSurfaceVariant,
                    unselectedTextColor = colors.onSurfaceVariant,
                ),
            )
        }
    }
}
