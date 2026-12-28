use super::*;
use crate::app::{InfoState, Studio};
use crate::commands::*;
use crate::models::*;
use crate::theme::*;
use eframe::egui::{self, Align, Frame, Label, Layout, Margin, ScrollArea, Sense, Stroke, Ui};

impl Studio {
    pub fn download_screen(&mut self, ui: &mut Ui, p: &Palette) {
        let wide = ui.available_width() >= 960.0;
        if wide {
            two_pane(ui, p, "download_left", "download_right", |ui, right| {
                if right {
                    self.download_action_panel(ui, p);
                } else {
                    self.download_options(ui, p);
                }
            });
        } else {
            single_scroll(ui, "download_scroll", |ui| {
                ui.spacing_mut().item_spacing.y = 12.0;
                self.download_options(ui, p);
                ui.add_space(12.0);
                self.download_action_panel(ui, p);
                ui.add_space(24.0);
            });
        }
    }

    fn download_action_panel(&mut self, ui: &mut Ui, p: &Palette) {
        let (command, output) = self.ytdlp_preview();
        let validation = validate_ytdlp(&self.yt);
        let blocking = self.download_blocking_message();
        command_preview_card(
            ui,
            p,
            &command,
            Some(&output),
            "This is the exact command yt-dlp runs when you press Download now.",
        );
        validation_card(ui, p, &validation.errors, &validation.warnings, blocking.as_deref());
        let ready = self.tools.yt_dlp_ready() && self.tools.ffmpeg_ready();
        if primary_full(ui, p, "Download now", Some(ICON_DOWNLOAD), validation.ok() && ready) {
            self.start_ytdlp();
        }
        hint(
            ui,
            p,
            "Downloads run in the background. Progress, log and the saved file appear under Jobs.",
        );
    }

    fn download_options(&mut self, ui: &mut Ui, p: &Palette) {
        self.link_card(ui, p);
        self.info_card(ui, p);
        self.recipe_card(ui, p);
        self.destination_card(ui, p);
        self.extras_section(ui, p);
        self.playlist_section(ui, p);
        self.network_section(ui, p);
        self.advanced_section(ui, p);
    }

    fn link_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_LINK, "Media link");
            let mut url = self.yt.url.clone();
            let changed = text_field(
                ui,
                p,
                "url",
                &mut url,
                "Video or playlist link",
                "https://...",
                None,
                false,
                true,
            );
            if changed {
                let cleaned: String = url.chars().filter(|c| *c != '\n' && *c != '\r').take(2048).collect();
                self.update_yt(|s| s.url = cleaned);
            }
            let loading = self.info_is_loading();
            let can_fetch = self.tools.yt_dlp_ready() && !self.yt.url.trim().is_empty() && !loading;
            ui.horizontal_wrapped(|ui| {
                if secondary_button(ui, p, "Fetch formats", Some(ICON_SEARCH), can_fetch) {
                    self.lookup_info();
                }
                if matches!(self.info, InfoState::Ready(..) | InfoState::Error(..)) {
                    if quiet_button(ui, p, "Refresh", Some(ICON_REFRESH), can_fetch, p.primary) {
                        self.lookup_info();
                    }
                }
                if !self.yt.url.is_empty() && quiet_button(ui, p, "Clear link", None, true, p.primary) {
                    self.update_yt(|s| s.url.clear());
                }
            });
            hint(
                ui,
                p,
                "Fetch formats reads the title and every stream yt-dlp can reach. You can also skip it and download with the quality cap below.",
            );
        });
    }

    fn info_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_INFO, "Media details");
            match self.info.clone() {
                InfoState::Idle => {
                    hint(
                        ui,
                        p,
                        "Paste a link and press Fetch formats to see the title, length and available streams.",
                    );
                }
                InfoState::Loading => {
                    loading_row(ui, p, "Reading the link with yt-dlp. Large playlists can take a few seconds.");
                }
                InfoState::Error(message) => {
                    banner_static(ui, p, BannerTone::Error, &message);
                    hint(
                        ui,
                        p,
                        "Check the link, add cookies under Network and cookies if the site asks you to sign in, or update yt-dlp in Settings.",
                    );
                    let can_retry = self.tools.yt_dlp_ready() && !self.yt.url.trim().is_empty();
                    if quiet_button(ui, p, "Try again", Some(ICON_REFRESH), can_retry, p.primary) {
                        self.lookup_info();
                    }
                }
                InfoState::Ready(info) => self.ready_info(ui, p, &info),
            }
        });
    }

    fn ready_info(&mut self, ui: &mut Ui, p: &Palette, info: &VideoInfo) {
        ui.add(Label::new(text(&info.title, 16.0, SERIF_BOLD, p.on_surface)).wrap());
        let meta_parts: Vec<String> = [
            info.uploader.clone(),
            info.extractor.clone(),
            info.duration_label().map(|d| format!("Length {d}")),
        ]
        .into_iter()
        .flatten()
        .filter(|s| !s.trim().is_empty())
        .collect();
        if !meta_parts.is_empty() {
            hint(ui, p, &meta_parts.join(" \u{b7} "));
        }
        if info.formats.is_empty() {
            hint(
                ui,
                p,
                "yt-dlp did not list separate formats for this link. The mode and quality cap still choose the best stream.",
            );
            return;
        }
        let video_count = info.formats.iter().filter(|f| f.has_video()).count();
        let audio_count = info.formats.len() - video_count;
        ui.horizontal_wrapped(|ui| {
            let labels = [
                ("All", info.formats.len()),
                ("With video", video_count),
                ("Audio only", audio_count),
            ];
            for (idx, (label, count)) in labels.iter().enumerate() {
                if chip(ui, p, &format!("{label} ({count})"), self.format_filter == idx, true) {
                    self.format_filter = idx;
                }
            }
        });
        let shown: Vec<&VideoFormatInfo> = info
            .formats
            .iter()
            .filter(|f| match self.format_filter {
                1 => f.has_video(),
                2 => !f.has_video(),
                _ => true,
            })
            .collect();
        divider(ui, p);
        if shown.is_empty() {
            hint(ui, p, "No streams match this filter.");
        } else {
            hint(
                ui,
                p,
                "Sorted by resolution, frame rate and size. Pick one stream, or leave it unset to use the quality cap.",
            );
            let selected_id = self.yt.format_id.clone();
            let mut toggle: Option<&VideoFormatInfo> = None;
            ScrollArea::vertical()
                .id_salt("format_list")
                .max_height(360.0)
                .auto_shrink([false, true])
                .show(ui, |ui| {
                    ui.spacing_mut().item_spacing.y = 6.0;
                    for format in &shown {
                        let selected = selected_id == format.id;
                        if format_row(ui, p, &format.label(), selected) {
                            toggle = Some(*format);
                        }
                    }
                });
            if let Some(format) = toggle {
                if selected_id == format.id {
                    self.select_format(None);
                } else {
                    self.select_format(Some(format));
                }
            }
        }
        if let Some(chosen) = info.formats.iter().find(|f| f.id == self.yt.format_id) {
            divider(ui, p);
            ui.horizontal(|ui| {
                ui.add(Label::new(text(&format!("Chosen stream: {}", chosen.id), 13.5, SANS_BOLD, p.primary)).wrap());
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if quiet_button(ui, p, "Use automatic selection", None, true, p.primary) {
                        self.select_format(None);
                    }
                });
            });
            if chosen.needs_audio() && self.yt.mode == DownloadMode::VideoAudio {
                hint(
                    ui,
                    p,
                    &format!(
                        "Stream {} has no audio. The command adds the best audio track and merges the two.",
                        chosen.id
                    ),
                );
            } else if chosen.needs_audio() && self.yt.mode == DownloadMode::VideoOnly {
                hint(
                    ui,
                    p,
                    &format!(
                        "Stream {} has no audio. Video only saves it as it is, without sound.",
                        chosen.id
                    ),
                );
            } else if !chosen.has_video() && self.yt.mode != DownloadMode::AudioOnly {
                hint(
                    ui,
                    p,
                    &format!(
                        "Stream {} is audio only, so this download saves just that audio.",
                        chosen.id
                    ),
                );
            }
        }
    }

    fn recipe_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_TUNE, "Download recipe");
            ui.label(text("What to download", 13.5, SANS_BOLD, p.on_surface_variant));
            ui.horizontal_wrapped(|ui| {
                for mode in DownloadMode::ALL {
                    if chip(ui, p, mode.label(), self.yt.mode == *mode, true) {
                        self.set_download_mode(*mode);
                    }
                }
            });
            hint(
                ui,
                p,
                match self.yt.mode {
                    DownloadMode::VideoAudio => "Best picture and best sound, merged into one file. Choosing a stream from the list replaces the automatic pick.",
                    DownloadMode::VideoOnly => "Saves only the picture stream. No sound is downloaded.",
                    DownloadMode::AudioOnly => "Saves only sound. Pick a format or keep the original audio.",
                },
            );
            if self.yt.mode == DownloadMode::AudioOnly {
                let audio_options: Vec<(String, String)> = YT_AUDIO_FORMATS
                    .iter()
                    .map(|(id, label)| (id.to_string(), label.to_string()))
                    .collect();
                let supporting = if self.yt.audio_format == "best" {
                    "No conversion. The best audio stream is saved in its original format.".to_string()
                } else {
                    format!(
                        "yt-dlp extracts the audio and converts it to {} with FFmpeg.",
                        self.yt.audio_format.to_uppercase()
                    )
                };
                if let Some(chosen) = dropdown(
                    ui,
                    p,
                    "audio_format",
                    "Audio format",
                    &self.yt.audio_format,
                    &audio_options,
                    Some(&supporting),
                    true,
                ) {
                    self.update_yt(|s| s.audio_format = chosen);
                }
                if self.yt.audio_format != "best" {
                    let value_text = audio_quality_label(self.yt.audio_quality);
                    let mut q = self.yt.audio_quality;
                    if slider_i32(
                        ui,
                        p,
                        "audio_quality",
                        "Audio quality",
                        &mut q,
                        0,
                        10,
                        &value_text,
                        Some("0 is the best available quality, 10 is the lowest bitrate. It only applies when audio is converted."),
                    ) {
                        self.update_yt(|s| s.audio_quality = q);
                    }
                }
            } else {
                let quality_options: Vec<(String, String)> = YtQuality::ALL
                    .iter()
                    .map(|q| (q.id().to_string(), q.label().to_string()))
                    .collect();
                let supporting = if !self.yt.custom_format.trim().is_empty() {
                    "A custom format selector is set, so the cap is not used."
                } else if !self.yt.format_id.trim().is_empty() {
                    "A stream is chosen from the list, so the cap is not used."
                } else {
                    "yt-dlp picks the best stream up to this height. Lower caps download faster."
                };
                if let Some(chosen) = dropdown(
                    ui,
                    p,
                    "quality",
                    "Quality cap",
                    &self.yt.quality,
                    &quality_options,
                    Some(supporting),
                    true,
                ) {
                    self.update_yt(|s| s.quality = chosen);
                }
                if self.yt.mode == DownloadMode::VideoAudio {
                    let merge_options: Vec<(String, String)> = MERGE_CONTAINERS
                        .iter()
                        .map(|(id, label)| (id.to_string(), label.to_string()))
                        .collect();
                    if let Some(chosen) = dropdown(
                        ui,
                        p,
                        "merge_container",
                        "Merge into",
                        &self.yt.merge_container,
                        &merge_options,
                        Some("Separate picture and sound streams are joined in this container. MP4 plays widely, MKV holds almost any codec pair."),
                        true,
                    ) {
                        self.update_yt(|s| s.merge_container = chosen);
                    }
                }
            }
            let mut custom = self.yt.custom_format.clone();
            if text_field(
                ui,
                p,
                "custom_format",
                &mut custom,
                "Custom format selector",
                "bestvideo[height<=1080]+bestaudio/best",
                Some("Optional. Overrides the stream list and quality cap. Leave empty to let the options above decide."),
                true,
                true,
            ) {
                self.update_yt(|s| s.custom_format = take_chars(&custom, 400));
            }
        });
    }

    fn destination_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_FOLDER, "File name and folder");
            output_folder_row(self, ui, p);
            divider(ui, p);
            let mut template = self.yt.output_template.clone();
            if text_field(
                ui,
                p,
                "output_template",
                &mut template,
                "Filename template",
                "%(title).120B [%(id)s].%(ext)s",
                Some("Placeholders include %(title)s, %(id)s, %(uploader)s and %(ext)s. Keep %(ext)s so files get the right extension."),
                true,
                true,
            ) {
                self.update_yt(|s| s.output_template = take_chars(&template, 240));
            }
        });
    }

    fn extras_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.d_extras;
        let summary = extras_summary(&self.yt);
        option_section(ui, p, ICON_SUBTITLES, "Subtitles and extras", &summary, &mut open, |ui| {
            let toggles: [(&str, &str, fn(&mut YtDlpSpec) -> &mut bool); 9] = [
                (
                    "Download subtitles",
                    "Saves subtitle files written by the uploader next to the media.",
                    |s| &mut s.subtitles,
                ),
                (
                    "Include auto-generated subtitles",
                    "Also saves speech-recognition captions when the site provides them.",
                    |s| &mut s.auto_subtitles,
                ),
                (
                    "Embed subtitles in the video",
                    "Muxes the chosen subtitle languages into the media file itself.",
                    |s| &mut s.embed_subtitles,
                ),
                (
                    "Embed thumbnail",
                    "Uses the cover image as album art or video cover.",
                    |s| &mut s.embed_thumbnail,
                ),
                (
                    "Embed metadata",
                    "Writes title, artist, date and description into the file tags where the container supports them.",
                    |s| &mut s.embed_metadata,
                ),
                (
                    "Save thumbnail as a separate image",
                    "Keeps the cover image beside the media file.",
                    |s| &mut s.write_thumbnail,
                ),
                (
                    "Save description",
                    "Writes the description text to a file beside the media.",
                    |s| &mut s.write_description,
                ),
                (
                    "Save info JSON",
                    "Saves every metadata field yt-dlp read for the item. Useful for archives.",
                    |s| &mut s.write_info_json,
                ),
                (
                    "Restrict filenames to ASCII",
                    "Replaces spaces and non-English characters so files copy cleanly to older drives and players.",
                    |s| &mut s.restrict_filenames,
                ),
            ];
            let mut flip: Option<usize> = None;
            for (idx, (title, subtitle, field)) in toggles.iter().enumerate() {
                let checked = *field(&mut self.yt);
                if check_row(ui, p, title, Some(subtitle), checked, true) {
                    flip = Some(idx);
                }
                if idx == 2 {
                    let subs_active =
                        self.yt.subtitles || self.yt.auto_subtitles || self.yt.embed_subtitles;
                    let mut langs = self.yt.subtitle_langs.clone();
                    if text_field(
                        ui,
                        p,
                        "subtitle_langs",
                        &mut langs,
                        "Subtitle languages",
                        "en",
                        Some("Comma separated language codes such as en,hi,te or en.* for every English variant. Used whenever subtitles are on."),
                        false,
                        subs_active,
                    ) {
                        self.update_yt(|s| s.subtitle_langs = take_chars(&langs, 120));
                    }
                    divider(ui, p);
                }
            }
            if let Some(idx) = flip {
                let field = toggles[idx].2;
                self.update_yt(|s| {
                    let flag = field(s);
                    *flag = !*flag;
                });
            }
        });
        self.sections.d_extras = open;
    }

    fn playlist_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.d_playlist;
        let summary = if !self.yt.playlist {
            "Single video only".to_string()
        } else if self.yt.playlist_items.trim().is_empty() {
            "Whole playlist".to_string()
        } else {
            format!("Playlist items {}", self.yt.playlist_items.trim())
        };
        option_section(ui, p, ICON_LIST_ALT, "Playlist", &summary, &mut open, |ui| {
            let subtitle = if self.yt.playlist {
                "If the link points to a playlist, every selected item is downloaded."
            } else {
                "If the link points to a playlist, only the video in the link is saved."
            };
            if check_row(ui, p, "Download the whole playlist", Some(subtitle), self.yt.playlist, true) {
                self.update_yt(|s| s.playlist = !s.playlist);
            }
            if self.yt.playlist {
                let mut items = self.yt.playlist_items.clone();
                if text_field(
                    ui,
                    p,
                    "playlist_items",
                    &mut items,
                    "Playlist items",
                    "Leave empty for all",
                    Some("Ranges and single items separated by commas, for example 1-3,7. Leave empty to download every item."),
                    false,
                    true,
                ) {
                    self.update_yt(|s| s.playlist_items = take_chars(&items, 120));
                }
            }
        });
        self.sections.d_playlist = open;
    }

    fn network_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.d_network;
        let summary = network_summary(&self.yt);
        option_section(ui, p, ICON_COOKIE, "Network and cookies", &summary, &mut open, |ui| {
            let value_text = self.yt.concurrent_fragments.to_string();
            let mut v = self.yt.concurrent_fragments;
            if slider_i32(
                ui,
                p,
                "fragments",
                "Concurrent fragments",
                &mut v,
                1,
                16,
                &value_text,
                Some("Downloads parts of one file at the same time. Higher is faster on good connections and heavier on the server."),
            ) {
                self.update_yt(|s| s.concurrent_fragments = v);
            }
            let value_text = self.yt.retries.to_string();
            let mut v = self.yt.retries;
            if slider_i32(
                ui,
                p,
                "retries",
                "Retries",
                &mut v,
                0,
                50,
                &value_text,
                Some("How many times a failed request or fragment is tried again. 0 turns retries off."),
            ) {
                self.update_yt(|s| s.retries = v);
            }
            let mut rate = self.yt.rate_limit.clone();
            if text_field(
                ui,
                p,
                "rate_limit",
                &mut rate,
                "Speed limit",
                "No limit",
                Some("Caps the download speed, for example 500K or 2M. Leave empty for full speed."),
                false,
                true,
            ) {
                self.update_yt(|s| s.rate_limit = rate.trim().chars().take(12).collect());
            }
            divider(ui, p);
            let browsers = string_options(&COOKIE_BROWSERS);
            if let Some(chosen) = dropdown(
                ui,
                p,
                "cookies_browser",
                "Cookies from browser",
                &self.yt.cookies_from_browser,
                &browsers,
                Some("Reads sign-in cookies from a browser installed on this PC. Close that browser if the read fails."),
                true,
            ) {
                self.update_yt(|s| s.cookies_from_browser = chosen);
            }
            let mut cookies = self.yt.cookies_file.clone();
            if text_field(
                ui,
                p,
                "cookies_file",
                &mut cookies,
                "Cookies file",
                "Path to cookies.txt (optional)",
                Some("A Netscape format cookies.txt file. Useful for age-restricted or members-only media."),
                false,
                true,
            ) {
                self.update_yt(|s| s.cookies_file = cookies);
            }
            ui.horizontal_wrapped(|ui| {
                if secondary_button(ui, p, "Choose cookies.txt", Some(ICON_FOLDER_OPEN), true) {
                    self.pick_cookies_file();
                }
                if !self.yt.cookies_file.trim().is_empty()
                    && quiet_button(ui, p, "Clear cookies file", None, true, p.primary)
                {
                    self.import_cookies_clear();
                }
            });
        });
        self.sections.d_network = open;
    }

    fn advanced_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.d_advanced;
        let summary = if self.yt.extra_args.trim().is_empty() {
            "None".to_string()
        } else {
            self.yt.extra_args.trim().to_string()
        };
        option_section(ui, p, ICON_TERMINAL, "Extra arguments", &summary, &mut open, |ui| {
            let mut extra = self.yt.extra_args.clone();
            if text_field_multiline(
                ui,
                p,
                "yt_extra",
                &mut extra,
                "Extra yt-dlp arguments",
                "--no-mtime --sponsorblock-mark all",
                Some("Added just before the link. Quote values that contain spaces."),
                3,
                true,
            ) {
                self.update_yt(|s| s.extra_args = take_chars(&extra, 600));
            }
            hint(ui, p, "Anything here appears in the command preview before Download now.");
        });
        self.sections.d_advanced = open;
    }
}

fn format_row(ui: &mut Ui, p: &Palette, label: &str, selected: bool) -> bool {
    let bg = if selected { p.primary_container } else { p.surface_lowest };
    let border = if selected { p.primary } else { p.outline_variant };
    let fg = if selected { p.on_primary_container } else { p.on_surface };
    let frame = Frame::new()
        .fill(bg)
        .stroke(Stroke::new(1.0_f32, border))
        .corner_radius(10)
        .inner_margin(Margin::symmetric(12, 9))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.horizontal(|ui| {
                ui.label(icon_text(
                    if selected { ICON_CHECK_CIRCLE } else { ICON_RADIO_UNCHECKED },
                    19.0,
                    if selected { p.on_primary_container } else { p.on_surface_variant },
                ));
                ui.add(Label::new(text(label, 13.5, if selected { SANS_BOLD } else { SANS }, fg)).wrap());
            });
        });
    let rect = frame.response.rect;
    let resp = ui
        .interact(rect, ui.id().with(("format", label)), Sense::click())
        .on_hover_cursor(egui::CursorIcon::PointingHand);
    focus_ring(ui, &resp, rect, 10.0, p);
    activate_custom(ui, &resp)
}

fn audio_quality_label(value: i32) -> String {
    match value {
        0 => "0 (best)".into(),
        10 => "10 (lowest)".into(),
        other => other.to_string(),
    }
}

fn extras_summary(spec: &YtDlpSpec) -> String {
    let mut parts: Vec<&str> = Vec::new();
    if spec.subtitles {
        parts.push("subtitles");
    }
    if spec.auto_subtitles {
        parts.push("auto subtitles");
    }
    if spec.embed_subtitles {
        parts.push("embedded subtitles");
    }
    if spec.embed_thumbnail {
        parts.push("thumbnail embedded");
    }
    if spec.embed_metadata {
        parts.push("metadata embedded");
    }
    if spec.write_thumbnail {
        parts.push("thumbnail file");
    }
    if spec.write_description {
        parts.push("description file");
    }
    if spec.write_info_json {
        parts.push("info JSON");
    }
    if spec.restrict_filenames {
        parts.push("ASCII filenames");
    }
    if parts.is_empty() {
        return "None. Media only.".into();
    }
    let joined = parts.join(" \u{b7} ");
    let mut chars = joined.chars();
    match chars.next() {
        Some(first) => first.to_uppercase().collect::<String>() + chars.as_str(),
        None => joined,
    }
}

fn network_summary(spec: &YtDlpSpec) -> String {
    let mut parts: Vec<String> = vec![
        format!("{} fragments", spec.concurrent_fragments),
        format!("{} retries", spec.retries),
    ];
    if !spec.rate_limit.trim().is_empty() {
        parts.push(format!("limit {}", spec.rate_limit.trim()));
    }
    if spec.cookies_from_browser != "none" {
        parts.push(format!("cookies from {}", spec.cookies_from_browser));
    }
    if !spec.cookies_file.trim().is_empty() {
        parts.push("cookies file".into());
    }
    parts.join(" \u{b7} ")
}
