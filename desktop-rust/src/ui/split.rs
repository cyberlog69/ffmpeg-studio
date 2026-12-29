use super::*;
use crate::app::Studio;
use crate::commands::*;
use crate::models::*;
use crate::theme::*;
use eframe::egui::Ui;

impl Studio {
    pub fn split_screen(&mut self, ui: &mut Ui, p: &Palette) {
        let wide = ui.available_width() >= 960.0;
        if wide {
            two_pane(ui, p, "split_left", "split_right", |ui, right| {
                if right {
                    self.split_action_panel(ui, p);
                } else {
                    self.split_options(ui, p);
                }
            });
        } else {
            single_scroll(ui, "split_scroll", |ui| {
                ui.spacing_mut().item_spacing.y = 12.0;
                self.split_options(ui, p);
                ui.add_space(12.0);
                self.split_action_panel(ui, p);
                ui.add_space(24.0);
            });
        }
    }

    fn split_action_panel(&mut self, ui: &mut Ui, p: &Palette) {
        let (command, output) = self.split_preview();
        let validation = validate_split(&self.split);
        let blocking = self.tool_blocking_message();
        let caption = match self.split.mode {
            SplitMode::Segments => "This is the exact command FFmpeg runs when you press Split now. Segments are numbered from 01.",
            SplitMode::Ranges => "These are the exact commands FFmpeg runs when you press Split now, one for each range in order.",
        };
        command_preview_card(ui, p, &command, Some(&output), caption);
        validation_card(ui, p, &validation.errors, &validation.warnings, blocking.as_deref());
        let ready = self.tools.ffmpeg_ready();
        if primary_full(ui, p, "Split now", Some(ICON_CALL_SPLIT), validation.ok() && ready) {
            self.start_split();
        }
        hint(
            ui,
            p,
            "Splitting runs in the background. Progress, commands, log and every saved file appear under Jobs.",
        );
    }

    fn split_options(&mut self, ui: &mut Ui, p: &Palette) {
        self.split_source_card(ui, p);
        self.split_settings_card(ui, p);
        self.split_advanced_section(ui, p);
    }

    fn split_source_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_CALL_SPLIT, "Source file");
            let mut input = self.split.input.clone();
            if text_field(
                ui,
                p,
                "split_input",
                &mut input,
                "File to split",
                "C:/media/recording.mp4",
                None,
                true,
                true,
            ) {
                let cleaned = take_chars(&input, 900);
                self.set_split_input(&cleaned);
                self.probe_split_input(&cleaned);
            }
            ui.horizontal_wrapped(|ui| {
                if secondary_button(ui, p, "Choose file", Some(ICON_FOLDER_OPEN), true) {
                    self.pick_split_input();
                }
                if !self.split.input.trim().is_empty()
                    && quiet_button(ui, p, "Clear file", None, true, p.primary)
                {
                    self.set_split_input("");
                }
                if !self.split.input.trim().is_empty()
                    && !self.split_probing
                    && self.split_duration.is_none()
                    && quiet_button(ui, p, "Read length", Some(ICON_REFRESH), true, p.primary)
                {
                    self.probe_current_split_input();
                }
            });
            if self.split_probing {
                hint(ui, p, "Reading the length with ffprobe...");
            } else if let Some(duration) = self.split_duration {
                hint(
                    ui,
                    p,
                    &format!(
                        "Source length: {}. Progress uses this length while the job runs.",
                        format_clock(duration)
                    ),
                );
            } else {
                hint(
                    ui,
                    p,
                    "FFmpeg reads the file directly. ffprobe only adds the length hint and a more exact progress bar.",
                );
            }
        });
    }

    fn split_settings_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_TUNE, "Split settings");
            output_folder_row(self, ui, p);
            divider(ui, p);
            let mut name = self.split.output_name.clone();
            if text_field(
                ui,
                p,
                "split_name",
                &mut name,
                "Output name prefix",
                "part",
                Some("Each piece gets this prefix plus a number: part-01, part-02 and so on."),
                false,
                true,
            ) {
                self.update_split(|s| s.output_name = take_chars(&name, 120));
            }
            let containers = combine_split_containers();
            let options: Vec<(String, String)> = containers
                .iter()
                .map(|c| (c.id.to_string(), c.label.to_string()))
                .collect();
            if let Some(chosen) = dropdown(
                ui,
                p,
                "split_container",
                "Output container",
                &self.split.container,
                &options,
                Some("Pieces use this container and its extension. Pick one that fits the streams in the source."),
                true,
            ) {
                self.update_split(|s| s.container = chosen);
            }
            ui.label(text("How to split", 13.5, SANS_BOLD, p.on_surface_variant));
            ui.horizontal_wrapped(|ui| {
                for mode in SplitMode::ALL {
                    if chip(ui, p, mode.label(), self.split.mode == *mode, true) {
                        self.update_split(|s| s.mode = *mode);
                    }
                }
            });
            match self.split.mode {
                SplitMode::Segments => {
                    hint(
                        ui,
                        p,
                        "Every piece gets the same length, for example 60 seconds. The last piece holds whatever is left.",
                    );
                    let mut length = self.split.segment_seconds.clone();
                    if text_field(
                        ui,
                        p,
                        "split_segment_seconds",
                        &mut length,
                        "Segment length",
                        "60",
                        Some("Seconds such as 60 or 90, or a clock time such as 01:30. Must be greater than zero."),
                        true,
                        true,
                    ) {
                        self.update_split(|s| s.segment_seconds = take_chars(length.trim(), 16));
                    }
                }
                SplitMode::Ranges => {
                    hint(
                        ui,
                        p,
                        "Write one range per line as start-end, for example 00:00-00:30. Use end as the finish to run to the end of the file. Files are numbered in the order listed.",
                    );
                    let mut ranges = self.split.ranges.clone();
                    if text_field_multiline(
                        ui,
                        p,
                        "split_ranges",
                        &mut ranges,
                        "Ranges",
                        "00:00-00:30\n00:30-01:00\n01:00-end",
                        Some("Times can be seconds such as 90 or clock times such as 01:30. Up to 50 ranges."),
                        4,
                        true,
                    ) {
                        self.update_split(|s| s.ranges = take_chars(&ranges, 1200));
                    }
                }
            }
            divider(ui, p);
            let container = container_by_id(&self.split.container);
            if check_row(
                ui,
                p,
                "Re-encode for exact cuts",
                Some("Off keeps streams untouched and cuts at the nearest keyframe. On encodes new video and audio at the exact split point."),
                self.split.reencode,
                true,
            ) {
                self.update_split(|s| s.reencode = !s.reencode);
            }
            if self.split.reencode {
                if !container.audio_only {
                    let webm = container.id == "webm";
                    let max_quality = if webm { 63 } else { 51 };
                    let mut quality = self.split.quality.clamp(0, max_quality);
                    let quality_text = format!("CRF {quality}. Lower keeps more detail.");
                    if slider_i32(
                        ui,
                        p,
                        "split_quality",
                        "Quality",
                        &mut quality,
                        0,
                        max_quality,
                        &quality_text,
                        Some("23 is a good balance for H.264. Lower values make larger, cleaner files."),
                    ) {
                        self.update_split(|s| s.quality = quality);
                    }
                    if !webm {
                        let presets: Vec<(String, String)> = X264_PRESETS
                            .iter()
                            .map(|v| (v.to_string(), v.to_string()))
                            .collect();
                        if let Some(chosen) = dropdown(
                            ui,
                            p,
                            "split_preset",
                            "Encoding speed",
                            &self.split.preset,
                            &presets,
                            Some("Slower presets compress better for the same quality."),
                            true,
                        ) {
                            self.update_split(|s| s.preset = chosen);
                        }
                    }
                }
                let bitrates: Vec<(String, String)> = AUDIO_BITRATES
                    .iter()
                    .map(|b| (b.to_string(), b.to_string()))
                    .collect();
                if let Some(chosen) = dropdown(
                    ui,
                    p,
                    "split_audio_bitrate",
                    "Audio bitrate",
                    &self.split.audio_bitrate,
                    &bitrates,
                    Some("Used for AAC, Opus, Vorbis and MP3 audio. Lossless audio formats ignore it."),
                    true,
                ) {
                    self.update_split(|s| s.audio_bitrate = chosen);
                }
            }
            divider(ui, p);
            if check_row(
                ui,
                p,
                "Replace existing files",
                Some("When off, FFmpeg stops instead of overwriting a file with the same name."),
                self.split.overwrite,
                true,
            ) {
                self.update_split(|s| s.overwrite = !s.overwrite);
            }
        });
    }

    fn split_advanced_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.c_split;
        let summary = if self.split.extra_args.trim().is_empty() {
            "None".to_string()
        } else {
            self.split.extra_args.trim().to_string()
        };
        option_section(ui, p, ICON_TERMINAL, "Extra arguments", &summary, &mut open, |ui| {
            let mut extra = self.split.extra_args.clone();
            if text_field_multiline(
                ui,
                p,
                "split_extra",
                &mut extra,
                "Extra FFmpeg arguments",
                "-avoid_negative_ts make_zero",
                Some("Added just before the output pattern or path. Quote values that contain spaces."),
                3,
                true,
            ) {
                self.update_split(|s| s.extra_args = take_chars(&extra, 600));
            }
            hint(ui, p, "Anything here appears in the command preview before Split now.");
        });
        self.sections.c_split = open;
    }
}
