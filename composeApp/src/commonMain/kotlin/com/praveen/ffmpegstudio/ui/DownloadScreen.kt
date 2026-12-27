package com.praveen.ffmpegstudio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.praveen.ffmpegstudio.core.AppController
import com.praveen.ffmpegstudio.core.AudioFormatOption
import com.praveen.ffmpegstudio.core.CookieBrowsers
import com.praveen.ffmpegstudio.core.DownloadMode
import com.praveen.ffmpegstudio.core.InfoState
import com.praveen.ffmpegstudio.core.MergeContainers
import com.praveen.ffmpegstudio.core.StudioState
import com.praveen.ffmpegstudio.core.Validation
import com.praveen.ffmpegstudio.core.ValidationResult
import com.praveen.ffmpegstudio.core.VideoFormatInfo
import com.praveen.ffmpegstudio.core.VideoInfo
import com.praveen.ffmpegstudio.core.YtAudioFormats
import com.praveen.ffmpegstudio.core.YtDlpCommands
import com.praveen.ffmpegstudio.core.YtDlpSpec
import com.praveen.ffmpegstudio.core.YtQuality
import kotlin.math.roundToInt

private enum class FormatFilter(val label: String) {
    ALL("All"),
    VIDEO("With video"),
    AUDIO("Audio only"),
}

@Composable
fun DownloadScreen(
    controller: AppController,
    state: StudioState,
    actions: PlatformActions,
    workbench: Boolean,
    compact: Boolean,
    onNotice: (String) -> Unit,
) {
    val spec = state.ytSpec
    val validation = remember(spec) { Validation.validateYtDlp(spec) }
    val command = remember(spec, state.outputDir) { ytDlpPreview(controller, spec, state.outputDir) }
    val outputDisplay = state.outputDirLabel.ifBlank { state.outputDir }.ifBlank { "output folder" }
    val ready = state.tools.ytDlpReady && state.tools.ffmpegReady
    val blocking = when {
        state.tools.loading && state.tools.ytDlp == null && state.tools.ffmpeg == null -> "Checking that yt-dlp and FFmpeg are available..."
        !state.tools.ytDlpReady && !state.tools.ffmpegReady -> "yt-dlp and FFmpeg are not ready. Open Settings to install or repair them."
        !state.tools.ytDlpReady -> "yt-dlp is not ready. Open Settings to install or repair it."
        !state.tools.ffmpegReady -> "FFmpeg is not ready. yt-dlp uses it to merge streams and convert audio. Open Settings to install it."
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
                DownloadOptions(controller, state, actions, onNotice)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CommandPreviewCard(
                    command = command,
                    outputDisplay = outputDisplay,
                    caption = "This is the exact command yt-dlp runs when you press Download now.",
                )
                ValidationCard(validation = validation, blockingMessage = blocking)
                PrimaryButton(
                    text = "Download now",
                    onClick = { controller.startYtDlp() },
                    enabled = validation.ok && ready,
                    icon = Icons.Rounded.Download,
                    modifier = Modifier.fillMaxWidth(),
                )
                SectionHint("Downloads run in the background. Progress, log and the saved file appear under Jobs.")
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
            DownloadOptions(controller, state, actions, onNotice)
            CommandPreviewCard(
                command = command,
                outputDisplay = outputDisplay,
                caption = "This is the exact command yt-dlp runs when you press Download now.",
            )
            ValidationCard(validation = validation, blockingMessage = blocking)
            PrimaryButton(
                text = "Download now",
                onClick = { controller.startYtDlp() },
                enabled = validation.ok && ready,
                icon = Icons.Rounded.Download,
                modifier = Modifier.fillMaxWidth(),
            )
            SectionHint("Downloads run in the background. Progress, log and the saved file appear under Jobs.")
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun ytDlpPreview(controller: AppController, spec: YtDlpSpec, outputDir: String): String {
    val previewSpec = spec.copy(
        url = spec.url.trim().ifBlank { "<link>" },
        outputDir = controller.engine.resolvePath(outputDir).ifBlank { "output" },
    )
    return YtDlpCommands.preview(YtDlpCommands.buildArgs(previewSpec))
}

@Composable
private fun DownloadOptions(controller: AppController, state: StudioState, actions: PlatformActions, onNotice: (String) -> Unit) {
    LinkCard(controller, state)
    InfoCard(controller, state)
    RecipeCard(controller, state)
    DestinationCard(controller, state, actions, onNotice)
    DownloadExtrasSection(controller, state)
    PlaylistSection(controller, state)
    NetworkSection(controller, state, actions, onNotice)
    DownloadAdvancedSection(controller, state)
}

@Composable
private fun LinkCard(controller: AppController, state: StudioState) {
    val spec = state.ytSpec
    val tools = state.tools
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Link, "Media link")
        StudioTextField(
            value = spec.url,
            onValueChange = { value ->
                controller.updateYtSpec { it.copy(url = value.replace("\n", "").replace("\r", "").take(2048)) }
            },
            label = "Video or playlist link",
            placeholder = "https://...",
            keyboardType = KeyboardType.Uri,
            modifier = Modifier.fillMaxWidth().testTag("download.url"),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SecondaryButton(
                text = "Fetch formats",
                onClick = { controller.lookupInfo() },
                enabled = tools.ytDlpReady && spec.url.isNotBlank() && state.info !is InfoState.Loading,
                icon = Icons.Rounded.Search,
            )
            if (state.info is InfoState.Ready || state.info is InfoState.Error) {
                QuietButton(
                    text = "Refresh",
                    onClick = { controller.lookupInfo() },
                    enabled = tools.ytDlpReady && spec.url.isNotBlank() && state.info !is InfoState.Loading,
                    icon = Icons.Rounded.Refresh,
                )
            }
            if (spec.url.isNotBlank()) {
                QuietButton(
                    text = "Clear link",
                    onClick = { controller.updateYtSpec { it.copy(url = "") } },
                )
            }
        }
        SectionHint("Fetch formats reads the title and every stream yt-dlp can reach. You can also skip it and download with the quality cap below.")
    }
}

@Composable
private fun InfoCard(controller: AppController, state: StudioState) {
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Info, "Media details")
        when (val info = state.info) {
            InfoState.Idle -> SectionHint("Paste a link and press Fetch formats to see the title, length and available streams.")
            InfoState.Loading -> LoadingRow("Reading the link with yt-dlp. Large playlists can take a few seconds.")
            is InfoState.Error -> {
                BannerSurface(
                    text = info.message,
                    tone = BannerTone.ERROR,
                    modifier = Modifier.fillMaxWidth(),
                )
                SectionHint("Check the link, add cookies under Network and cookies if the site asks you to sign in, or update yt-dlp in Settings.")
                QuietButton(
                    text = "Try again",
                    onClick = { controller.lookupInfo() },
                    enabled = state.tools.ytDlpReady && state.ytSpec.url.isNotBlank(),
                    icon = Icons.Rounded.Refresh,
                )
            }
            is InfoState.Ready -> ReadyInfo(controller, state, info.info)
        }
    }
}

@Composable
private fun ReadyInfo(controller: AppController, state: StudioState, info: VideoInfo) {
    val spec = state.ytSpec
    val colors = MaterialTheme.colorScheme
    Text(info.title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
    val meta = listOfNotNull(
        info.uploader,
        info.extractor,
        info.durationLabel?.let { "Length $it" },
    ).joinToString(" · ")
    if (meta.isNotBlank()) SectionHint(meta)

    if (info.formats.isEmpty()) {
        SectionHint("yt-dlp did not list separate formats for this link. The mode and quality cap still choose the best stream.")
        return
    }

    var filter by remember(info.id) { mutableStateOf(FormatFilter.ALL) }
    val videoCount = info.formats.count { it.hasVideo }
    val audioCount = info.formats.size - videoCount
    ChoiceChipGroup {
        FormatFilter.entries.forEach { option ->
            val count = when (option) {
                FormatFilter.ALL -> info.formats.size
                FormatFilter.VIDEO -> videoCount
                FormatFilter.AUDIO -> audioCount
            }
            StudioChoiceChip(
                label = "${option.label} ($count)",
                selected = filter == option,
                onClick = { filter = option },
            )
        }
    }
    val shown = when (filter) {
        FormatFilter.ALL -> info.formats
        FormatFilter.VIDEO -> info.formats.filter { it.hasVideo }
        FormatFilter.AUDIO -> info.formats.filter { !it.hasVideo }
    }
    HorizontalDivider(color = colors.outlineVariant)
    if (shown.isEmpty()) {
        SectionHint("No streams match this filter.")
    } else {
        SectionHint("Sorted by resolution, frame rate and size. Pick one stream, or leave it unset to use the quality cap.")
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEach { format ->
                FormatRow(
                    format = format,
                    selected = spec.formatId == format.id,
                    onClick = {
                        controller.selectFormat(if (spec.formatId == format.id) null else format)
                    },
                )
            }
        }
    }
    val chosen = info.formats.firstOrNull { it.id == spec.formatId }
    if (chosen != null) {
        HorizontalDivider(color = colors.outlineVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Chosen stream: ${chosen.id}",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = colors.primary,
            )
            QuietButton(
                text = "Use automatic selection",
                onClick = { controller.selectFormat(null) },
            )
        }
        when {
            chosen.needsAudio && spec.mode == DownloadMode.VIDEO_AUDIO ->
                SectionHint("Stream ${chosen.id} has no audio. The command adds the best audio track and merges the two.")
            chosen.needsAudio && spec.mode == DownloadMode.VIDEO_ONLY ->
                SectionHint("Stream ${chosen.id} has no audio. Video only saves it as it is, without sound.")
            !chosen.hasVideo && spec.mode != DownloadMode.AUDIO_ONLY ->
                SectionHint("Stream ${chosen.id} is audio only, so this download saves just that audio.")
        }
    }
}

@Composable
private fun FormatRow(format: VideoFormatInfo, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .focusOutline(shape)
            .clip(shape)
            .background(if (selected) colors.primaryContainer else colors.surfaceContainerLowest)
            .border(1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = format.label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) colors.onPrimaryContainer else colors.onSurface,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RecipeCard(controller: AppController, state: StudioState) {
    val spec = state.ytSpec
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Tune, "Download recipe")
        Text("What to download", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ChoiceChipGroup {
            DownloadMode.entries.forEach { mode ->
                StudioChoiceChip(
                    label = mode.label,
                    selected = spec.mode == mode,
                    onClick = { controller.setDownloadMode(mode) },
                )
            }
        }
        SectionHint(
            when (spec.mode) {
                DownloadMode.VIDEO_AUDIO -> "Best picture and best sound, merged into one file. Choosing a stream from the list replaces the automatic pick."
                DownloadMode.VIDEO_ONLY -> "Saves only the picture stream. No sound is downloaded."
                DownloadMode.AUDIO_ONLY -> "Saves only sound. Pick a format or keep the original audio."
            },
        )
        if (spec.mode == DownloadMode.AUDIO_ONLY) {
            StudioDropdown(
                label = "Audio format",
                selectedId = spec.audioFormat,
                options = YtAudioFormats.all.map { it.id to it.label },
                onSelect = { value -> controller.updateYtSpec { it.copy(audioFormat = value) } },
                supportingText = if (spec.audioFormat == "best") "No conversion. The best audio stream is saved in its original format."
                else "yt-dlp extracts the audio and converts it to ${spec.audioFormat.uppercase()} with FFmpeg.",
                modifier = Modifier.fillMaxWidth(),
            )
            if (spec.audioFormat != "best") {
                SliderRow(
                    label = "Audio quality",
                    valueText = audioQualityLabel(spec.audioQuality),
                    value = spec.audioQuality.toFloat(),
                    valueRange = 0f..10f,
                    onChange = { value -> controller.updateYtSpec { it.copy(audioQuality = value.roundToInt()) } },
                    supporting = "0 is the best available quality, 10 is the lowest bitrate. It only applies when audio is converted.",
                )
            }
        } else {
            StudioDropdown(
                label = "Quality cap",
                selectedId = spec.quality,
                options = YtQuality.entries.map { it.id to it.label },
                onSelect = { value -> controller.updateYtSpec { it.copy(quality = value) } },
                supportingText = when {
                    spec.customFormat.isNotBlank() -> "A custom format selector is set, so the cap is not used."
                    spec.formatId.isNotBlank() -> "A stream is chosen from the list, so the cap is not used."
                    else -> "yt-dlp picks the best stream up to this height. Lower caps download faster."
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (spec.mode == DownloadMode.VIDEO_AUDIO) {
                StudioDropdown(
                    label = "Merge into",
                    selectedId = spec.mergeContainer,
                    options = MergeContainers.all.map { it.id to it.label },
                    onSelect = { value -> controller.updateYtSpec { it.copy(mergeContainer = value) } },
                    supportingText = "Separate picture and sound streams are joined in this container. MP4 plays widely, MKV holds almost any codec pair.",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        StudioTextField(
            value = spec.customFormat,
            onValueChange = { value -> controller.updateYtSpec { it.copy(customFormat = value.take(400)) } },
            label = "Custom format selector",
            placeholder = "bestvideo[height<=1080]+bestaudio/best",
            supportingText = "Optional. Overrides the stream list and quality cap. Leave empty to let the options above decide.",
            monospace = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun audioQualityLabel(value: Int): String = when (value) {
    0 -> "0 (best)"
    10 -> "10 (lowest)"
    else -> value.toString()
}

@Composable
private fun DestinationCard(controller: AppController, state: StudioState, actions: PlatformActions, onNotice: (String) -> Unit) {
    val spec = state.ytSpec
    StudioCard(Modifier.fillMaxWidth()) {
        CardTitle(Icons.Rounded.Folder, "File name and folder")
        OutputFolderRow(controller, state, actions, onNotice = onNotice)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        StudioTextField(
            value = spec.outputTemplate,
            onValueChange = { value -> controller.updateYtSpec { it.copy(outputTemplate = value.take(240)) } },
            label = "Filename template",
            placeholder = "%(title).120B [%(id)s].%(ext)s",
            supportingText = "Placeholders include %(title)s, %(id)s, %(uploader)s and %(ext)s. Keep %(ext)s so files get the right extension.",
            monospace = true,
            modifier = Modifier.fillMaxWidth().testTag("download.template"),
        )
    }
}

@Composable
private fun DownloadExtrasSection(controller: AppController, state: StudioState) {
    var open by remember { mutableStateOf(false) }
    val spec = state.ytSpec
    val subsActive = spec.subtitles || spec.autoSubtitles || spec.embedSubtitles
    OptionSection(
        title = "Subtitles and extras",
        summary = extrasSummary(spec),
        icon = Icons.Rounded.Subtitles,
        expanded = open,
        onToggle = { open = !open },
    ) {
        CheckRow(
            title = "Download subtitles",
            subtitle = "Saves subtitle files written by the uploader next to the media.",
            checked = spec.subtitles,
            onCheckedChange = { value -> controller.updateYtSpec { it.copy(subtitles = value) } },
        )
        CheckRow(
            title = "Include auto-generated subtitles",
            subtitle = "Also saves speech-recognition captions when the site provides them.",
            checked = spec.autoSubtitles,
            onCheckedChange = { value -> controller.updateYtSpec { it.copy(autoSubtitles = value) } },
        )
        CheckRow(
            title = "Embed subtitles in the video",
            subtitle = "Muxes the chosen subtitle languages into the media file itself.",
            checked = spec.embedSubtitles,
            onCheckedChange = { value -> controller.updateYtSpec { it.copy(embedSubtitles = value) } },
        )
        StudioTextField(
            value = spec.subtitleLangs,
            onValueChange = { value -> controller.updateYtSpec { it.copy(subtitleLangs = value.take(120)) } },
            label = "Subtitle languages",
            placeholder = "en",
            supportingText = "Comma separated language codes such as en,hi,te or en.* for every English variant. Used whenever subtitles are on.",
            enabled = subsActive || spec.subtitles || spec.autoSubtitles || spec.embedSubtitles,
            modifier = Modifier.fillMaxWidth(),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        CheckRow(
            title = "Embed thumbnail",
            subtitle = "Uses the cover image as album art or video cover.",
            checked = spec.embedThumbnail,
            onCheckedChange = { value -> controller.updateYtSpec { it.copy(embedThumbnail = value) } },
        )
        CheckRow(
            title = "Embed metadata",
            subtitle = "Writes title, artist, date and description into the file tags where the container supports them.",
            checked = spec.embedMetadata,
            onCheckedChange = { value -> controller.updateYtSpec { it.copy(embedMetadata = value) } },
        )
        CheckRow(
            title = "Save thumbnail as a separate image",
            subtitle = "Keeps the cover image beside the media file.",
            checked = spec.writeThumbnail,
            onCheckedChange = { value -> controller.updateYtSpec { it.copy(writeThumbnail = value) } },
        )
        CheckRow(
            title = "Save description",
            subtitle = "Writes the description text to a file beside the media.",
            checked = spec.writeDescription,
            onCheckedChange = { value -> controller.updateYtSpec { it.copy(writeDescription = value) } },
        )
        CheckRow(
            title = "Save info JSON",
            subtitle = "Saves every metadata field yt-dlp read for the item. Useful for archives.",
            checked = spec.writeInfoJson,
            onCheckedChange = { value -> controller.updateYtSpec { it.copy(writeInfoJson = value) } },
        )
        CheckRow(
            title = "Restrict filenames to ASCII",
            subtitle = "Replaces spaces and non-English characters so files copy cleanly to older drives and players.",
            checked = spec.restrictFilenames,
            onCheckedChange = { value -> controller.updateYtSpec { it.copy(restrictFilenames = value) } },
        )
    }
}

private fun extrasSummary(spec: YtDlpSpec): String {
    val parts = mutableListOf<String>()
    if (spec.subtitles) parts += "subtitles"
    if (spec.autoSubtitles) parts += "auto subtitles"
    if (spec.embedSubtitles) parts += "embedded subtitles"
    if (spec.embedThumbnail) parts += "thumbnail embedded"
    if (spec.embedMetadata) parts += "metadata embedded"
    if (spec.writeThumbnail) parts += "thumbnail file"
    if (spec.writeDescription) parts += "description file"
    if (spec.writeInfoJson) parts += "info JSON"
    if (spec.restrictFilenames) parts += "ASCII filenames"
    if (parts.isEmpty()) return "None. Media only."
    return parts.joinToString(" · ").replaceFirstChar { it.uppercase() }
}

@Composable
private fun PlaylistSection(controller: AppController, state: StudioState) {
    var open by remember { mutableStateOf(false) }
    val spec = state.ytSpec
    val summary = when {
        !spec.playlist -> "Single video only"
        spec.playlistItems.isBlank() -> "Whole playlist"
        else -> "Playlist items ${spec.playlistItems.trim()}"
    }
    OptionSection(
        title = "Playlist",
        summary = summary,
        icon = Icons.AutoMirrored.Rounded.ListAlt,
        expanded = open,
        onToggle = { open = !open },
    ) {
        CheckRow(
            title = "Download the whole playlist",
            subtitle = if (spec.playlist) "If the link points to a playlist, every selected item is downloaded."
            else "If the link points to a playlist, only the video in the link is saved.",
            checked = spec.playlist,
            onCheckedChange = { value -> controller.updateYtSpec { it.copy(playlist = value) } },
        )
        if (spec.playlist) {
            StudioTextField(
                value = spec.playlistItems,
                onValueChange = { value -> controller.updateYtSpec { it.copy(playlistItems = value.take(120)) } },
                label = "Playlist items",
                placeholder = "Leave empty for all",
                supportingText = "Ranges and single items separated by commas, for example 1-3,7. Leave empty to download every item.",
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun NetworkSection(controller: AppController, state: StudioState, actions: PlatformActions, onNotice: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val spec = state.ytSpec
    OptionSection(
        title = "Network and cookies",
        summary = networkSummary(controller, spec),
        icon = Icons.Rounded.Cookie,
        expanded = open,
        onToggle = { open = !open },
    ) {
        SliderRow(
            label = "Concurrent fragments",
            valueText = "${spec.concurrentFragments}",
            value = spec.concurrentFragments.toFloat(),
            valueRange = 1f..16f,
            onChange = { value -> controller.updateYtSpec { it.copy(concurrentFragments = value.roundToInt()) } },
            supporting = "Downloads parts of one file at the same time. Higher is faster on good connections and heavier on the server.",
        )
        SliderRow(
            label = "Retries",
            valueText = "${spec.retries}",
            value = spec.retries.toFloat(),
            valueRange = 0f..50f,
            onChange = { value -> controller.updateYtSpec { it.copy(retries = value.roundToInt()) } },
            supporting = "How many times a failed request or fragment is tried again. 0 turns retries off.",
        )
        StudioTextField(
            value = spec.rateLimit,
            onValueChange = { value -> controller.updateYtSpec { it.copy(rateLimit = value.trim().take(12)) } },
            label = "Speed limit",
            placeholder = "No limit",
            supportingText = "Caps the download speed, for example 500K or 2M. Leave empty for full speed.",
            modifier = Modifier.fillMaxWidth(),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (controller.engine.supportsBrowserCookies) {
            StudioDropdown(
                label = "Cookies from browser",
                selectedId = spec.cookiesFromBrowser,
                options = CookieBrowsers.all.map { it.id to it.label },
                onSelect = { value -> controller.updateYtSpec { it.copy(cookiesFromBrowser = value) } },
                supportingText = "Reads sign-in cookies from a browser installed on this PC. Close that browser if the read fails.",
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            SectionHint("Reading cookies straight from a desktop browser is not available on Android. Save a cookies.txt file exporting the site cookies and choose it below.")
        }
        val cookieText = if (actions.allowsManualPaths) spec.cookiesFile else state.cookieFile?.displayPath.orEmpty()
        StudioTextField(
            value = cookieText,
            onValueChange = { value ->
                if (actions.allowsManualPaths) controller.updateYtSpec { current -> current.copy(cookiesFile = value) }
            },
            label = "Cookies file",
            placeholder = if (actions.allowsManualPaths) "Path to cookies.txt (optional)" else "No cookies file chosen",
            readOnly = !actions.allowsManualPaths,
            supportingText = "A Netscape format cookies.txt file. Useful for age-restricted or members-only media.",
            modifier = Modifier.fillMaxWidth().testTag("download.cookies"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (actions.supportsFilePicker) {
                SecondaryButton(
                    text = "Choose cookies.txt",
                    onClick = {
                        actions.pickFile(
                            kind = PickedFileKind.COOKIES,
                            onPicked = { picked -> controller.setCookieFile(picked) },
                            onError = onNotice,
                        )
                    },
                    icon = Icons.Rounded.FolderOpen,
                )
            }
            if (cookieText.isNotBlank()) {
                QuietButton(
                    text = "Clear cookies file",
                    onClick = {
                        controller.updateYtSpec { it.copy(cookiesFile = "") }
                        controller.setCookieFile(null)
                    },
                )
            }
        }
    }
}

private fun networkSummary(controller: AppController, spec: YtDlpSpec): String {
    val parts = mutableListOf(
        "${spec.concurrentFragments} fragments",
        "${spec.retries} retries",
    )
    if (spec.rateLimit.isNotBlank()) parts += "limit ${spec.rateLimit.trim()}"
    if (spec.cookiesFromBrowser != "none") parts += "cookies from ${spec.cookiesFromBrowser}"
    if (spec.cookiesFile.isNotBlank()) parts += "cookies file"
    return parts.joinToString(" · ")
}

@Composable
private fun DownloadAdvancedSection(controller: AppController, state: StudioState) {
    var open by remember { mutableStateOf(false) }
    val spec = state.ytSpec
    OptionSection(
        title = "Extra arguments",
        summary = if (spec.extraArgs.isBlank()) "None" else spec.extraArgs.trim(),
        icon = Icons.Rounded.Terminal,
        expanded = open,
        onToggle = { open = !open },
    ) {
        StudioTextField(
            value = spec.extraArgs,
            onValueChange = { value -> controller.updateYtSpec { it.copy(extraArgs = value.take(600)) } },
            label = "Extra yt-dlp arguments",
            placeholder = "--no-mtime --sponsorblock-mark all",
            supportingText = "Added just before the link. Quote values that contain spaces.",
            monospace = true,
            singleLine = false,
            minLines = 3,
            modifier = Modifier.fillMaxWidth(),
        )
        SectionHint("Anything here appears in the command preview before Download now.")
    }
}
