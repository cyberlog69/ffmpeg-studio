use super::*;
use crate::app::Studio;
use crate::commands::*;
use crate::models::*;
use crate::theme::*;
use eframe::egui::{self, Align, Frame, Layout, Margin, Ui};

impl Studio {
    pub fn convert_screen(&mut self, ui: &mut Ui, p: &Palette) {
        let wide = ui.available_width() >= 960.0;
        if wide {
            two_pane(ui, p, "convert_left", "convert_right", |ui, right| {
                if right {
                    self.convert_action_panel(ui, p);
                } else {
                    self.convert_options(ui, p);
                }
            });
        } else {
            single_scroll(ui, "convert_scroll", |ui| {
                ui.spacing_mut().item_spacing.y = 12.0;
                self.convert_options(ui, p);
                ui.add_space(12.0);
                self.convert_action_panel(ui, p);
                ui.add_space(24.0);
            });
        }
    }

    fn convert_action_panel(&mut self, ui: &mut Ui, p: &Palette) {
        let (command, output) = self.ffmpeg_preview();
        let validation = validate_ffmpeg(&self.ff, "Windows");
        let blocking = self.tool_blocking_message();
        command_preview_card(
            ui,
            p,
            &command,
            Some(&output),
            "This is the exact command FFmpeg runs when you press Convert file.",
        );
        validation_card(ui, p, &validation.errors, &validation.warnings, blocking.as_deref());
        let ready = self.tools.ffmpeg_ready();
        if primary_full(ui, p, "Convert file", Some(ICON_PLAY), validation.ok() && ready) {
            self.start_ffmpeg();
        }
        hint(
            ui,
            p,
            "Conversions run in the background so you can queue another. Progress and the full log appear under Jobs.",
        );
    }

    fn convert_options(&mut self, ui: &mut Ui, p: &Palette) {
        self.source_card(ui, p);
        self.preset_row(ui, p);
        self.container_section(ui, p);
        self.video_section(ui, p);
        self.audio_section(ui, p);
        self.trim_section(ui, p);
        self.filters_section(ui, p);
        self.subtitles_section(ui, p);
        self.extra_section(ui, p);
    }

    fn source_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_MOVIE, "Source and output");

            let mut input = self.ff.input.clone();
            let changed = text_field(
                ui,
                p,
                "input",
                &mut input,
                "Input file",
                "Paste a file path or choose a file",
                None,
                false,
                true,
            );
            if changed {
                self.set_input_path(&input);
            }

            ui.horizontal(|ui| {
                if secondary_button(ui, p, "Choose file", Some(ICON_FOLDER_OPEN), true) {
                    self.pick_input_file();
                }
                if !self.ff.input.trim().is_empty() && quiet_button(ui, p, "Clear", None, true, p.primary) {
                    self.set_input_path("");
                }
                if !self.ff.input.trim().is_empty()
                    && !self.input_probing
                    && quiet_button(ui, p, "Read duration", Some(ICON_TIMER), true, p.primary)
                {
                    self.probe_current_input();
                }
            });

            if self.input_probing {
                loading_row(ui, p, "Reading the media duration...");
            } else if let Some(d) = self.input_duration {
                hint(
                    ui,
                    p,
                    &format!(
                        "Source duration: {}. Trim limits and progress use it.",
                        format_clock(d)
                    ),
                );
            } else if !self.ff.input.trim().is_empty() {
                hint(
                    ui,
                    p,
                    "Duration was not detected. Trimming and progress still work, but progress is measured from the start time.",
                );
            } else {
                hint(
                    ui,
                    p,
                    "FFmpeg reads the file at the path above, or pick one from disk.",
                );
            }

            divider(ui, p);

            let ext = output_extension(&self.ff).to_string();
            ui.horizontal(|ui| {
                let avail = ui.available_width();
                let ext_w = 78.0;
                let field_w = (avail - ext_w - 10.0).max(120.0);
                ui.allocate_ui_with_layout(egui::vec2(field_w, 0.0), Layout::top_down(Align::Min), |ui| {
                    ui.set_width(field_w);
                    let mut out_name = self.ff.output_name.clone();
                    let changed = text_field(ui, p, "output_name", &mut out_name, "Output name", "output", None, false, true);
                    if changed {
                        self.ff.output_name = out_name;
                        self.mark_dirty();
                    }
                });
                ui.add_space(2.0);
                ui.allocate_ui_with_layout(egui::vec2(ext_w, 0.0), Layout::top_down(Align::Min), |ui| {
                    ui.add_space(22.0);
                    Frame::new()
                        .fill(p.surface_high)
                        .corner_radius(10)
                        .inner_margin(Margin::symmetric(12, 10))
                        .show(ui, |ui| {
                            ui.label(text(format!(".{ext}"), 13.0, MONO_BOLD, p.on_surface));
                        });
                });
            });
            hint(
                ui,
                p,
                "The container sets the extension. Names are cleaned of characters that file systems reject.",
            );

            divider(ui, p);
            output_folder_row(self, ui, p);
        });
    }

    fn preset_row(&mut self, ui: &mut Ui, p: &Palette) {
        ui.label(text("Start from a preset", 13.5, SANS_BOLD, p.on_surface_variant));
        let mut clicked: Option<&'static Preset> = None;
        ui.horizontal_wrapped(|ui| {
            for preset in PRESETS.iter() {
                if action_chip(ui, p, preset.label) {
                    clicked = Some(preset);
                }
            }
        });
        if let Some(preset) = clicked {
            self.apply_preset(preset);
            self.notice(format!(
                "Applied {}: {}. Your source, trim and output name were kept.",
                preset.label, preset.summary
            ));
        }
        hint(
            ui,
            p,
            "Presets replace codec, filter and output format settings. Source, trim, output name and folder stay.",
        );
    }

    fn container_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.c_container;
        let container = container_by_id(&self.ff.container);
        let summary = format!(
            "{} \u{b7} .{}{}",
            container.label,
            container.extension,
            if container.audio_only { " \u{b7} audio only" } else { "" }
        );
        option_section(ui, p, ICON_FOLDER_ZIP, "Container", &summary, &mut open, |ui| {
            let options: Vec<(String, String)> = CONTAINERS
                .iter()
                .map(|c| (c.id.to_string(), c.label.to_string()))
                .collect();
            let supporting = if container.audio_only {
                "Audio-only container. Video is turned off and the audio codec list narrows to what this format holds."
            } else if container.gif {
                "Animated GIF. Video is rebuilt with the GIF palette, audio is off and subtitles are dropped."
            } else {
                "The container decides which codecs and tracks can be stored."
            };
            if let Some(chosen) = dropdown(
                ui,
                p,
                "container",
                "File format",
                &self.ff.container,
                &options,
                Some(supporting),
                true,
            ) {
                self.set_container(&chosen);
            }
            if container.fast_start {
                let checked = check_row(
                    ui,
                    p,
                    "Fast start for web playback",
                    Some("Moves the index to the front of the file so players can begin before the whole file has loaded."),
                    self.ff.fast_start,
                    !container.audio_only && self.ff.video_mode != VideoMode::Disable,
                );
                if checked {
                    self.ff.fast_start = !self.ff.fast_start;
                    self.mark_dirty();
                }
            }
            let overwrite_sub = if self.ff.overwrite {
                "A file with the same name in the output folder is replaced."
            } else {
                "FFmpeg stops instead of replacing a file with the same name."
            };
            if check_row(ui, p, "Overwrite an existing file", Some(overwrite_sub), self.ff.overwrite, true) {
                self.ff.overwrite = !self.ff.overwrite;
                self.mark_dirty();
            }
        });
        self.sections.c_container = open;
    }

    fn video_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.c_video;
        let container = container_by_id(&self.ff.container);
        let audio_only = container.audio_only;
        let is_gif = container.gif;
        let summary = video_summary(&self.ff);
        option_section(ui, p, ICON_MOVIE_FILTER, "Video", &summary, &mut open, |ui| {
            if audio_only {
                hint(
                    ui,
                    p,
                    &format!(
                        "{} holds audio only, so video is off for this container. Pick another container to keep the picture.",
                        container.label
                    ),
                );
                return;
            }
            if !is_gif {
                ui.label(text("Video handling", 13.5, SANS_BOLD, p.on_surface_variant));
                ui.horizontal_wrapped(|ui| {
                    for mode in VideoMode::ALL {
                        if chip(ui, p, mode.label(), self.ff.video_mode == *mode, true) {
                            self.ff.video_mode = *mode;
                            self.mark_dirty();
                        }
                    }
                });
                hint(
                    ui,
                    p,
                    match self.ff.video_mode {
                        VideoMode::Encode => "Decode and re-encode the picture with the codec and filters below.",
                        VideoMode::Copy => "Keep the original video stream untouched. Codec, quality, size and video filters are skipped.",
                        VideoMode::Disable => "Write no video track. Useful for extracting audio into a video container.",
                    },
                );
            } else {
                hint(
                    ui,
                    p,
                    "Animated GIF: the picture is rebuilt with the GIF palette. Codec and quality do not apply, but size, frame rate and filters still do.",
                );
            }

            let encoding = is_gif || self.ff.video_mode == VideoMode::Encode;
            if !is_gif && self.ff.video_mode == VideoMode::Encode {
                let codec = video_codec_by_id(&self.ff.video_codec);
                let codec_options: Vec<(String, String)> = self
                    .available_video_codecs()
                    .iter()
                    .map(|c| (c.id.to_string(), c.label.to_string()))
                    .collect();
                if let Some(chosen) = dropdown(
                    ui,
                    p,
                    "video_codec",
                    "Video codec",
                    &self.ff.video_codec,
                    &codec_options,
                    None,
                    true,
                ) {
                    self.change_video_codec(&chosen);
                }
                hint(ui, p, codec.note);
                if codec.quality_flag != QualityFlag::None {
                    if codec.supports_bitrate {
                        ui.horizontal_wrapped(|ui| {
                            for mode in RateControl::ALL {
                                if chip(ui, p, mode.label(), self.ff.rate_control == *mode, true) {
                                    self.ff.rate_control = *mode;
                                    self.mark_dirty();
                                }
                            }
                        });
                    }
                    if codec.supports_bitrate && self.ff.rate_control == RateControl::Bitrate {
                        let mut v = self.ff.video_bitrate.clone();
                        if text_field(
                            ui,
                            p,
                            "video_bitrate",
                            &mut v,
                            "Video bitrate",
                            "4M",
                            Some("Target bitrate such as 800k, 4M or 6000000."),
                            false,
                            true,
                        ) {
                            self.ff.video_bitrate = v.trim().chars().take(12).collect();
                            self.mark_dirty();
                        }
                        half_fields(ui, |ui, right| {
                            if right {
                                let mut v = self.ff.video_max_rate.clone();
                                if text_field(ui, p, "vmax", &mut v, "Maximum bitrate", "Optional", None, false, true) {
                                    self.ff.video_max_rate = v.trim().chars().take(12).collect();
                                    self.mark_dirty();
                                }
                            } else {
                                let mut v = self.ff.video_min_rate.clone();
                                if text_field(ui, p, "vmin", &mut v, "Minimum bitrate", "Optional", None, false, true) {
                                    self.ff.video_min_rate = v.trim().chars().take(12).collect();
                                    self.mark_dirty();
                                }
                            }
                        });
                        let mut v = self.ff.video_buffer_size.clone();
                        if text_field(
                            ui,
                            p,
                            "vbuf",
                            &mut v,
                            "Buffer size",
                            "Optional, for example 8M",
                            Some("Set a buffer whenever you set a maximum bitrate so the encoder can smooth spikes."),
                            false,
                            true,
                        ) {
                            self.ff.video_buffer_size = v.trim().chars().take(12).collect();
                            self.mark_dirty();
                        }
                    } else {
                        let label = match codec.quality_flag {
                            QualityFlag::Crf => "Quality (CRF)",
                            QualityFlag::Cq => "Quality (CQ)",
                            QualityFlag::Qscale => "Quality (q)",
                            QualityFlag::None => "Quality",
                        };
                        let value_text = self.ff.quality.to_string();
                        let supporting = describe_quality(&codec);
                        if slider_i32(
                            ui,
                            p,
                            "quality",
                            label,
                            &mut self.ff.quality,
                            codec.min_quality,
                            codec.max_quality,
                            &value_text,
                            Some(&supporting),
                        ) {
                            self.mark_dirty();
                        }
                    }
                }
                if codec.supports_preset {
                    let options: Vec<(String, String)> =
                        presets_for(codec.id).iter().map(|s| (s.to_string(), s.to_string())).collect();
                    if let Some(chosen) = dropdown(
                        ui,
                        p,
                        "encoder_preset",
                        "Encoder preset",
                        &self.ff.preset,
                        &options,
                        Some("Faster presets finish sooner. Slower presets compress better at the same quality."),
                        true,
                    ) {
                        self.ff.preset = chosen;
                        self.mark_dirty();
                    }
                }
                if codec.supports_tune {
                    let options = string_options(&[
                        ("none", "None"),
                        ("film", "film"),
                        ("animation", "animation"),
                        ("grain", "grain"),
                        ("stillimage", "stillimage"),
                        ("fastdecode", "fastdecode"),
                        ("zerolatency", "zerolatency"),
                    ]);
                    if let Some(chosen) =
                        dropdown(ui, p, "tune", "Tune", &self.ff.tune, &options, None, true)
                    {
                        self.ff.tune = chosen;
                        self.mark_dirty();
                    }
                }
                if codec.supports_profile {
                    let options: Vec<(String, String)> = profiles_for(codec.id)
                        .iter()
                        .map(|s| (s.to_string(), if *s == "auto" { "Auto".to_string() } else { s.to_string() }))
                        .collect();
                    if let Some(chosen) =
                        dropdown(ui, p, "profile", "Profile", &self.ff.profile, &options, None, true)
                    {
                        self.ff.profile = chosen;
                        self.mark_dirty();
                    }
                }
                if codec.supports_level {
                    let options: Vec<(String, String)> = levels_for(codec.id)
                        .iter()
                        .map(|s| (s.to_string(), if *s == "auto" { "Auto".to_string() } else { s.to_string() }))
                        .collect();
                    if let Some(chosen) =
                        dropdown(ui, p, "level", "Level", &self.ff.level, &options, None, true)
                    {
                        self.ff.level = chosen;
                        self.mark_dirty();
                    }
                }
                let pix: Vec<(String, String)> = PIXEL_FORMATS
                    .iter()
                    .map(|s| (s.to_string(), if *s == "auto" { "Auto".to_string() } else { s.to_string() }))
                    .collect();
                if let Some(chosen) = dropdown(
                    ui,
                    p,
                    "pixel_format",
                    "Pixel format",
                    &self.ff.pixel_format,
                    &pix,
                    Some("yuv420p plays on the widest range of devices. 10-bit formats need a player that supports them."),
                    true,
                ) {
                    self.ff.pixel_format = chosen;
                    self.mark_dirty();
                }
            }

            if encoding {
                divider(ui, p);
                let res_options: Vec<(ResolutionMode, String)> =
                    ResolutionMode::ALL.iter().map(|m| (*m, m.label().to_string())).collect();
                if let Some(chosen) = dropdown_enum(
                    ui,
                    p,
                    "resolution",
                    "Resolution",
                    self.ff.resolution,
                    &res_options,
                    None,
                    true,
                ) {
                    self.ff.resolution = chosen;
                    self.mark_dirty();
                }
                if self.ff.resolution == ResolutionMode::Custom {
                    half_fields(ui, |ui, right| {
                        if right {
                            let mut v = self.ff.custom_height.clone();
                            if text_field(ui, p, "ch", &mut v, "Height", "", None, false, true) {
                                self.ff.custom_height = filter_digits(&v, 5);
                                self.mark_dirty();
                            }
                        } else {
                            let mut v = self.ff.custom_width.clone();
                            if text_field(ui, p, "cw", &mut v, "Width", "", None, false, true) {
                                self.ff.custom_width = filter_digits(&v, 5);
                                self.mark_dirty();
                            }
                        }
                    });
                    let scale_options: Vec<(CustomScaleMode, String)> =
                        CustomScaleMode::ALL.iter().map(|m| (*m, m.label().to_string())).collect();
                    if let Some(chosen) = dropdown_enum(
                        ui,
                        p,
                        "custom_scale",
                        "When the shape differs",
                        self.ff.custom_scale_mode,
                        &scale_options,
                        Some("Fit adds bars, fill trims the edges, stretch changes the shape."),
                        true,
                    ) {
                        self.ff.custom_scale_mode = chosen;
                        self.mark_dirty();
                    }
                } else if self.ff.resolution != ResolutionMode::Keep {
                    hint(
                        ui,
                        p,
                        &format!(
                            "{}: the width is scaled to keep the source shape. One-pixel correction keeps both sides even.",
                            self.ff.resolution.label()
                        ),
                    );
                }
                ui.label(text("Frame rate", 13.5, SANS_BOLD, p.on_surface_variant));
                ui.horizontal_wrapped(|ui| {
                    for mode in FpsMode::ALL {
                        if chip(ui, p, mode.label(), self.ff.fps_mode == *mode, true) {
                            self.ff.fps_mode = *mode;
                            self.mark_dirty();
                        }
                    }
                });
                if self.ff.fps_mode == FpsMode::Set {
                    let mut v = self.ff.fps.clone();
                    if text_field(
                        ui,
                        p,
                        "fps",
                        &mut v,
                        "Frames per second",
                        "",
                        Some("Between 1 and 240, for example 24, 30 or 60."),
                        false,
                        true,
                    ) {
                        self.ff.fps = filter_decimal(&v, 6);
                        self.mark_dirty();
                    }
                }
            }
        });
        self.sections.c_video = open;
    }

    fn audio_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.c_audio;
        let container = container_by_id(&self.ff.container);
        let summary = audio_summary(&self.ff);
        option_section(ui, p, ICON_GRAPHIC_EQ, "Audio", &summary, &mut open, |ui| {
            if container.gif {
                hint(ui, p, "GIF files have no sound track. Audio is off for this container.");
                return;
            }
            let modes: &[AudioMode] = if container.audio_only {
                &[AudioMode::Encode, AudioMode::Copy]
            } else {
                AudioMode::ALL
            };
            ui.horizontal_wrapped(|ui| {
                for mode in modes {
                    if chip(ui, p, mode.label(), self.ff.audio_mode == *mode, true) {
                        self.ff.audio_mode = *mode;
                        self.mark_dirty();
                    }
                }
            });
            hint(
                ui,
                p,
                match self.ff.audio_mode {
                    AudioMode::Encode => "Re-encode audio to fit the container. Bitrate, volume and loudness filters apply.",
                    AudioMode::Copy => "Keep the original audio stream. Bitrate, volume and loudness filters are skipped.",
                    AudioMode::Disable => "Write no audio track.",
                },
            );
            if self.ff.audio_mode == AudioMode::Encode {
                let codec = audio_codec_by_id(&self.ff.audio_codec);
                let options: Vec<(String, String)> = if container.audio_only {
                    audio_codecs_for(container.id)
                        .into_iter()
                        .filter(|id| *id != "copy")
                        .map(|id| (id.to_string(), audio_codec_by_id(id).label.to_string()))
                        .collect()
                } else {
                    AUDIO_CODECS
                        .iter()
                        .map(|c| (c.id.to_string(), c.label.to_string()))
                        .collect()
                };
                if let Some(chosen) = dropdown(
                    ui,
                    p,
                    "audio_codec",
                    "Audio codec",
                    &self.ff.audio_codec,
                    &options,
                    None,
                    true,
                ) {
                    self.ff.audio_codec = chosen;
                    self.mark_dirty();
                }
                if codec.supports_bitrate {
                    let bitrates: Vec<(String, String)> =
                        AUDIO_BITRATES.iter().map(|s| (s.to_string(), s.to_string())).collect();
                    if let Some(chosen) = dropdown(
                        ui,
                        p,
                        "audio_bitrate",
                        "Audio bitrate",
                        &self.ff.audio_bitrate,
                        &bitrates,
                        Some("192k is transparent for most listening. Raise it for music, lower it to save space."),
                        true,
                    ) {
                        self.ff.audio_bitrate = chosen;
                        self.mark_dirty();
                    }
                } else {
                    hint(ui, p, &format!("{} is lossless, so bitrate does not apply.", codec.label));
                }
                half_fields(ui, |ui, right| {
                    if right {
                        let channel_options: Vec<(String, String)> = CHANNEL_OPTIONS
                            .iter()
                            .map(|s| (s.to_string(), channel_label(s).to_string()))
                            .collect();
                        if let Some(chosen) = dropdown(
                            ui,
                            p,
                            "channels",
                            "Channels",
                            &self.ff.audio_channels,
                            &channel_options,
                            None,
                            true,
                        ) {
                            self.ff.audio_channels = chosen;
                            self.mark_dirty();
                        }
                    } else {
                        let mut sample_options: Vec<(String, String)> =
                            vec![("auto".to_string(), "Same as source".to_string())];
                        for s in SAMPLE_RATES.iter().filter(|s| **s != "auto") {
                            sample_options.push((s.to_string(), format!("{s} Hz")));
                        }
                        if let Some(chosen) = dropdown(
                            ui,
                            p,
                            "sample_rate",
                            "Sample rate",
                            &self.ff.audio_sample_rate,
                            &sample_options,
                            None,
                            true,
                        ) {
                            self.ff.audio_sample_rate = chosen;
                            self.mark_dirty();
                        }
                    }
                });
                let value_text = format!("{}%", self.ff.audio_volume);
                if slider_i32(
                    ui,
                    p,
                    "volume",
                    "Volume",
                    &mut self.ff.audio_volume,
                    0,
                    300,
                    &value_text,
                    Some("100% keeps the source level. Values above 100% can clip loud audio."),
                ) {
                    self.mark_dirty();
                }
                if check_row(
                    ui,
                    p,
                    "Normalise loudness",
                    Some("Targets -16 LUFS with a -1.5 dB peak limit, a common level for web and mobile playback."),
                    self.ff.loudnorm,
                    true,
                ) {
                    self.ff.loudnorm = !self.ff.loudnorm;
                    self.mark_dirty();
                }
            }
        });
        self.sections.c_audio = open;
    }

    fn trim_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.c_trim;
        let summary = trim_summary(&self.ff);
        option_section(ui, p, ICON_CUT, "Trim and timing", &summary, &mut open, |ui| {
            let mut start = self.ff.start_time.clone();
            if text_field(
                ui,
                p,
                "start_time",
                &mut start,
                "Start time",
                "Beginning",
                Some("Seconds, MM:SS or HH:MM:SS, for example 12.5 or 00:01:30.5."),
                false,
                true,
            ) {
                self.ff.start_time = take_chars(&start, 16);
                self.mark_dirty();
            }
            let mut dur = self.ff.duration.clone();
            if text_field(
                ui,
                p,
                "duration",
                &mut dur,
                "Duration",
                "To the end",
                Some("How much to keep from the start time, for example 10 or 00:30."),
                false,
                true,
            ) {
                self.ff.duration = take_chars(&dur, 16);
                self.mark_dirty();
            }
            if let Some(known) = self.input_duration {
                hint(
                    ui,
                    p,
                    &format!(
                        "The source runs {}. Trim is applied before encoding, so the output only contains the selected span.",
                        format_clock(known)
                    ),
                );
            } else {
                hint(
                    ui,
                    p,
                    "Time values accept seconds, MM:SS or HH:MM:SS.5. Both fields can stay empty to convert the whole file.",
                );
            }
        });
        self.sections.c_trim = open;
    }

    fn filters_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.c_filters;
        let container = container_by_id(&self.ff.container);
        let video_active = !container.audio_only && (container.gif || self.ff.video_mode == VideoMode::Encode);
        let summary = filters_summary(&self.ff);
        option_section(ui, p, ICON_TUNE, "Filters and watermark", &summary, &mut open, |ui| {
            if !video_active {
                hint(
                    ui,
                    p,
                    "Filters and the watermark need video Encode. They are skipped for the current video setting.",
                );
            }
            if check_row(
                ui,
                p,
                "Crop the picture",
                Some("Cuts a rectangle before resizing. Odd values can fail with H.264 and H.265."),
                self.ff.crop_enabled,
                true,
            ) {
                self.ff.crop_enabled = !self.ff.crop_enabled;
                self.mark_dirty();
            }
            if self.ff.crop_enabled {
                half_fields(ui, |ui, right| {
                    if right {
                        let mut v = self.ff.crop_height.clone();
                        if text_field(ui, p, "ch", &mut v, "Crop height", "", None, false, true) {
                            self.ff.crop_height = filter_digits(&v, 5);
                            self.mark_dirty();
                        }
                    } else {
                        let mut v = self.ff.crop_width.clone();
                        if text_field(ui, p, "cw", &mut v, "Crop width", "", None, false, true) {
                            self.ff.crop_width = filter_digits(&v, 5);
                            self.mark_dirty();
                        }
                    }
                });
                half_fields(ui, |ui, right| {
                    if right {
                        let mut v = self.ff.crop_y.clone();
                        if text_field(ui, p, "cy", &mut v, "Top offset", "", None, false, true) {
                            self.ff.crop_y = filter_digits(&v, 5);
                            self.mark_dirty();
                        }
                    } else {
                        let mut v = self.ff.crop_x.clone();
                        if text_field(ui, p, "cx", &mut v, "Left offset", "", None, false, true) {
                            self.ff.crop_x = filter_digits(&v, 5);
                            self.mark_dirty();
                        }
                    }
                });
            }
            let rot_options: Vec<(RotationMode, String)> =
                RotationMode::ALL.iter().map(|m| (*m, m.label().to_string())).collect();
            if let Some(chosen) = dropdown_enum(
                ui,
                p,
                "rotation",
                "Rotation and flip",
                self.ff.rotation,
                &rot_options,
                None,
                true,
            ) {
                self.ff.rotation = chosen;
                self.mark_dirty();
            }
            let speed_text = format!("{}x", trim_number(self.ff.speed as f64, 2));
            let mut speed = self.ff.speed as f64;
            if slider_f64(
                ui,
                p,
                "speed",
                "Speed",
                &mut speed,
                0.25,
                4.0,
                &speed_text,
                Some("Speeds up or slows picture and sound together from 0.25x to 4x. Tone is preserved."),
            ) {
                self.ff.speed = ((speed * 100.0).round() / 100.0) as f32;
                self.mark_dirty();
            }
            let value_text = signed_percent(self.ff.brightness);
            if slider_i32(
                ui,
                p,
                "brightness",
                "Brightness",
                &mut self.ff.brightness,
                -100,
                100,
                &value_text,
                Some("0 leaves brightness unchanged."),
            ) {
                self.mark_dirty();
            }
            let value_text = signed_percent(self.ff.contrast);
            if slider_i32(
                ui,
                p,
                "contrast",
                "Contrast",
                &mut self.ff.contrast,
                -100,
                100,
                &value_text,
                Some("0 leaves contrast unchanged. Positive values widen the range between dark and light."),
            ) {
                self.mark_dirty();
            }
            let value_text = format!("{}%", self.ff.saturation);
            if slider_i32(
                ui,
                p,
                "saturation",
                "Saturation",
                &mut self.ff.saturation,
                0,
                300,
                &value_text,
                Some("100% keeps the source colour strength. 0% is greyscale."),
            ) {
                self.mark_dirty();
            }
            if check_row(
                ui,
                p,
                "Deinterlace",
                Some("Removes comb lines from interlaced camcorder or broadcast footage."),
                self.ff.deinterlace,
                true,
            ) {
                self.ff.deinterlace = !self.ff.deinterlace;
                self.mark_dirty();
            }
            if check_row(
                ui,
                p,
                "Light denoise",
                Some("Reduces grain and sensor noise. Adds some encoding time."),
                self.ff.denoise,
                true,
            ) {
                self.ff.denoise = !self.ff.denoise;
                self.mark_dirty();
            }
            divider(ui, p);
            if check_row(
                ui,
                p,
                "Watermark image",
                Some("Overlays a PNG or JPEG on every frame. Needs video Encode."),
                self.ff.watermark_enabled,
                true,
            ) {
                self.ff.watermark_enabled = !self.ff.watermark_enabled;
                self.mark_dirty();
            }
            if self.ff.watermark_enabled {
                let mut wm = self.ff.watermark_path.clone();
                if text_field(
                    ui,
                    p,
                    "watermark_path",
                    &mut wm,
                    "Watermark file",
                    "Paste a PNG or JPEG path",
                    None,
                    false,
                    true,
                ) {
                    self.ff.watermark_path = wm;
                    self.mark_dirty();
                }
                ui.horizontal(|ui| {
                    if secondary_button(ui, p, "Choose image", Some(ICON_IMAGE), true) {
                        self.pick_watermark_file();
                    }
                    if !self.ff.watermark_path.trim().is_empty()
                        && quiet_button(ui, p, "Clear", None, true, p.primary)
                    {
                        self.ff.watermark_path.clear();
                        self.mark_dirty();
                    }
                });
                let pos_options: Vec<(WatermarkPosition, String)> = WatermarkPosition::ALL
                    .iter()
                    .map(|m| (*m, m.label().to_string()))
                    .collect();
                if let Some(chosen) = dropdown_enum(
                    ui,
                    p,
                    "watermark_pos",
                    "Watermark position",
                    self.ff.watermark_position,
                    &pos_options,
                    None,
                    true,
                ) {
                    self.ff.watermark_position = chosen;
                    self.mark_dirty();
                }
                let value_text = format!("{}%", self.ff.watermark_opacity);
                if slider_i32(
                    ui,
                    p,
                    "watermark_opacity",
                    "Watermark opacity",
                    &mut self.ff.watermark_opacity,
                    1,
                    100,
                    &value_text,
                    Some("100% is solid. Lower values let the picture show through."),
                ) {
                    self.mark_dirty();
                }
            }
        });
        self.sections.c_filters = open;
    }

    fn subtitles_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.c_subtitles;
        let container = container_by_id(&self.ff.container);
        let summary = subtitles_summary(&self.ff);
        option_section(
            ui,
            p,
            ICON_SUBTITLES,
            "Subtitles and metadata",
            &summary,
            &mut open,
            |ui| {
                if container.audio_only || container.gif {
                    hint(
                        ui,
                        p,
                        &format!(
                            "{} is {}, so subtitle tracks are dropped.",
                            container.label,
                            if container.gif { "an image format" } else { "audio only" }
                        ),
                    );
                } else {
                    ui.label(text("Subtitle tracks", 13.5, SANS_BOLD, p.on_surface_variant));
                    ui.horizontal_wrapped(|ui| {
                        if chip(
                            ui,
                            p,
                            "Keep subtitles",
                            self.ff.subtitle_mode == SubtitleMode::Copy,
                            true,
                        ) {
                            self.ff.subtitle_mode = SubtitleMode::Copy;
                            self.mark_dirty();
                        }
                        if chip(
                            ui,
                            p,
                            "Drop subtitles",
                            self.ff.subtitle_mode == SubtitleMode::Disable,
                            true,
                        ) {
                            self.ff.subtitle_mode = SubtitleMode::Disable;
                            self.mark_dirty();
                        }
                    });
                    let text_ = if self.ff.subtitle_mode != SubtitleMode::Copy {
                        "No subtitle tracks are written."
                    } else if container.id == "mp4" || container.id == "mov" {
                        "Text subtitles are converted to mov_text so MP4 and MOV players can show them. Image subtitles may not fit."
                    } else if container.id == "webm" {
                        "Subtitles are converted to WebVTT, the only subtitle format WebM accepts."
                    } else {
                        "Subtitle tracks are copied into the output unchanged."
                    };
                    hint(ui, p, text_);
                }
                divider(ui, p);
                if check_row(
                    ui,
                    p,
                    "Remove metadata",
                    Some("Clears existing tags, chapters and encoder notes before the tags below are written."),
                    self.ff.remove_metadata,
                    true,
                ) {
                    self.ff.remove_metadata = !self.ff.remove_metadata;
                    self.mark_dirty();
                }
                let mut title = self.ff.metadata_title.clone();
                if text_field(
                    ui,
                    p,
                    "meta_title",
                    &mut title,
                    "Title tag",
                    "Leave empty to keep the source tag",
                    None,
                    false,
                    true,
                ) {
                    self.ff.metadata_title = take_chars(&title, 160);
                    self.mark_dirty();
                }
                let mut artist = self.ff.metadata_artist.clone();
                if text_field(
                    ui,
                    p,
                    "meta_artist",
                    &mut artist,
                    "Artist tag",
                    "Leave empty to keep the source tag",
                    None,
                    false,
                    true,
                ) {
                    self.ff.metadata_artist = take_chars(&artist, 160);
                    self.mark_dirty();
                }
            },
        );
        self.sections.c_subtitles = open;
    }

    fn extra_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.c_extra;
        let summary = extra_summary(&self.ff);
        option_section(ui, p, ICON_TERMINAL, "Extra arguments", &summary, &mut open, |ui| {
            let levels: Vec<(String, String)> = LOG_LEVELS.iter().map(|s| (s.to_string(), s.to_string())).collect();
            if let Some(chosen) = dropdown(
                ui,
                p,
                "log_level",
                "FFmpeg log level",
                &self.ff.log_level,
                &levels,
                Some("Controls how much FFmpeg writes to the job log. Errors are always shown."),
                true,
            ) {
                self.ff.log_level = chosen;
                self.mark_dirty();
            }
            let mut threads = self.ff.threads.clone();
            if text_field(
                ui,
                p,
                "threads",
                &mut threads,
                "Encoder threads",
                "Auto",
                Some("A whole number from 1 to 64. Leave empty to let FFmpeg choose."),
                false,
                true,
            ) {
                self.ff.threads = filter_digits(&threads, 2);
                self.mark_dirty();
            }
            let mut extra_in = self.ff.extra_input_args.clone();
            if text_field(
                ui,
                p,
                "extra_in",
                &mut extra_in,
                "Extra input arguments",
                "-probesize 50M",
                Some("Placed before the input file. Quote values that contain spaces."),
                true,
                true,
            ) {
                self.ff.extra_input_args = take_chars(&extra_in, 600);
                self.mark_dirty();
            }
            let mut extra_out = self.ff.extra_output_args.clone();
            if text_field(
                ui,
                p,
                "extra_out",
                &mut extra_out,
                "Extra output arguments",
                "-movflags +faststart",
                Some("Placed just before the output path. Later arguments override earlier ones."),
                true,
                true,
            ) {
                self.ff.extra_output_args = take_chars(&extra_out, 600);
                self.mark_dirty();
            }
            hint(
                ui,
                p,
                "Arguments are split on spaces, and quotes keep values together. Anything you add here is shown in the command preview above the Convert button.",
            );
        });
        self.sections.c_extra = open;
    }
}

fn video_codec_short(id: &str) -> &'static str {
    let label = video_codec_by_id(id).label;
    label.split(" (").next().unwrap_or(label)
}

fn video_summary(spec: &FfmpegSpec) -> String {
    let container = container_by_id(&spec.container);
    if container.audio_only {
        return "Off for audio-only files".into();
    }
    if container.gif {
        let size = if spec.resolution == ResolutionMode::Keep {
            "source size".to_string()
        } else {
            spec.resolution.label().to_string()
        };
        let fps = if spec.fps_mode == FpsMode::Set {
            format!("{} fps", spec.fps)
        } else {
            "source frame rate".to_string()
        };
        return format!("GIF palette \u{b7} {size} \u{b7} {fps}");
    }
    match spec.video_mode {
        VideoMode::Copy => "Copy the source video without re-encoding".into(),
        VideoMode::Disable => "No video track".into(),
        VideoMode::Encode => {
            let codec = video_codec_by_id(&spec.video_codec);
            let mut parts: Vec<String> = Vec::new();
            parts.push(video_codec_short(codec.id).to_string());
            parts.push(match codec.quality_flag {
                QualityFlag::None => format!("bitrate {}", spec.video_bitrate),
                _ if spec.rate_control == RateControl::Quality => {
                    format!("{} {}", quality_name(codec.quality_flag), spec.quality)
                }
                _ => format!("bitrate {}", spec.video_bitrate),
            });
            if codec.supports_preset && !spec.preset.trim().is_empty() {
                parts.push(format!("preset {}", spec.preset));
            }
            if spec.resolution != ResolutionMode::Keep {
                parts.push(spec.resolution.label().to_string());
            }
            if spec.fps_mode == FpsMode::Set {
                parts.push(format!("{} fps", spec.fps));
            }
            parts.join(" \u{b7} ")
        }
    }
}

fn quality_name(flag: QualityFlag) -> &'static str {
    match flag {
        QualityFlag::Crf => "crf",
        QualityFlag::Cq => "cq",
        QualityFlag::Qscale => "q",
        QualityFlag::None => "bitrate",
    }
}

fn audio_summary(spec: &FfmpegSpec) -> String {
    let container = container_by_id(&spec.container);
    if container.gif {
        return "Off (GIF has no sound)".into();
    }
    if spec.audio_mode == AudioMode::Disable {
        return "No audio track".into();
    }
    if spec.audio_mode == AudioMode::Copy {
        return "Copy the source audio without re-encoding".into();
    }
    let codec = audio_codec_by_id(&spec.audio_codec);
    let label = codec.label.split(" (").next().unwrap_or(codec.label);
    let mut parts: Vec<String> = vec![label.to_string()];
    if codec.supports_bitrate {
        parts.push(spec.audio_bitrate.clone());
    }
    parts.push(format!("{}% volume", spec.audio_volume));
    if spec.loudnorm {
        parts.push("loudness -16 LUFS".into());
    }
    parts.join(" \u{b7} ")
}

fn trim_summary(spec: &FfmpegSpec) -> String {
    let start = spec.start_time.trim();
    let length = spec.duration.trim();
    match (start.is_empty(), length.is_empty()) {
        (true, true) => "Whole file".into(),
        (false, true) => format!("From {start} to the end"),
        (true, false) => format!("First {length}"),
        (false, false) => format!("From {start} for {length}"),
    }
}

fn signed_percent(value: i32) -> String {
    if value > 0 {
        format!("+{value}%")
    } else {
        format!("{value}%")
    }
}

fn filters_summary(spec: &FfmpegSpec) -> String {
    let mut parts: Vec<String> = Vec::new();
    if spec.crop_enabled {
        parts.push("Crop".into());
    }
    if spec.rotation != RotationMode::None {
        parts.push(spec.rotation.label().into());
    }
    if (spec.speed - 1.0).abs() > f32::EPSILON {
        parts.push(format!("{}x speed", trim_number(spec.speed as f64, 2)));
    }
    if spec.brightness != 0 || spec.contrast != 0 || spec.saturation != 100 {
        parts.push("Colour adjustment".into());
    }
    if spec.deinterlace {
        parts.push("Deinterlace".into());
    }
    if spec.denoise {
        parts.push("Denoise".into());
    }
    if spec.watermark_enabled {
        parts.push("Watermark".into());
    }
    if parts.is_empty() {
        "None. The picture is left as it is.".into()
    } else {
        parts.join(" \u{b7} ")
    }
}

fn subtitles_summary(spec: &FfmpegSpec) -> String {
    let container = container_by_id(&spec.container);
    if container.audio_only || container.gif {
        return if spec.remove_metadata {
            "Subtitles dropped \u{b7} metadata removed".into()
        } else {
            "Subtitles dropped".into()
        };
    }
    let mut parts: Vec<String> = vec![if spec.subtitle_mode == SubtitleMode::Copy {
        "Keep subtitles".into()
    } else {
        "Drop subtitles".into()
    }];
    if spec.remove_metadata {
        parts.push("metadata removed".into());
    }
    if !spec.metadata_title.trim().is_empty() || !spec.metadata_artist.trim().is_empty() {
        parts.push("custom tags".into());
    }
    parts.join(" \u{b7} ")
}

fn extra_summary(spec: &FfmpegSpec) -> String {
    let mut parts: Vec<String> = vec![format!("Log level {}", spec.log_level)];
    if !spec.threads.trim().is_empty() {
        parts.push(format!("{} threads", spec.threads));
    }
    if !spec.extra_input_args.trim().is_empty() {
        parts.push("extra input arguments".into());
    }
    if !spec.extra_output_args.trim().is_empty() {
        parts.push("extra output arguments".into());
    }
    parts.join(" \u{b7} ")
}
