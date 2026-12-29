use super::*;
use crate::app::Studio;
use crate::commands::*;
use crate::models::*;
use crate::theme::*;
use eframe::egui::{self, Label, ScrollArea, Ui};

impl Studio {
    pub fn combine_screen(&mut self, ui: &mut Ui, p: &Palette, wide: bool) {
        let wide = wide;
        if wide {
            two_pane(ui, p, "combine_left", "combine_right", |ui, right| {
                if right {
                    self.combine_action_panel(ui, p);
                } else {
                    self.combine_options(ui, p);
                }
            });
        } else {
            single_scroll(ui, "combine_scroll", |ui| {
                ui.spacing_mut().item_spacing.y = 12.0;
                self.combine_options(ui, p);
                ui.add_space(12.0);
                self.combine_action_panel(ui, p);
                ui.add_space(24.0);
            });
        }
    }

    fn combine_action_panel(&mut self, ui: &mut Ui, p: &Palette) {
        let (command, output) = self.combine_preview();
        let validation = validate_combine(&self.combine);
        let blocking = self.tool_blocking_message();
        command_preview_card(
            ui,
            p,
            &command,
            Some(&output),
            "This is the exact command FFmpeg runs when you press Combine now. The file list is written next to the output when the job starts and removed when it ends.",
        );
        validation_card(ui, p, &validation.errors, &validation.warnings, blocking.as_deref());
        let ready = self.tools.ffmpeg_ready();
        if primary_full(ui, p, "Combine now", Some(ICON_CALL_MERGE), validation.ok() && ready) {
            self.start_combine();
        }
        hint(
            ui,
            p,
            "Combining runs in the background. Progress, log and the saved file appear under Jobs.",
        );
    }

    fn combine_options(&mut self, ui: &mut Ui, p: &Palette) {
        self.combine_inputs_card(ui, p);
        self.combine_output_card(ui, p);
        self.combine_advanced_section(ui, p);
    }

    fn combine_inputs_card(&mut self, ui: &mut Ui, p: &Palette) {
        let inputs = self.combine.inputs.clone();
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_CALL_MERGE, "Files to combine");
            if inputs.is_empty() {
                hint(
                    ui,
                    p,
                    "No files yet. Add two or more files. They are joined in the order shown, so put them in the order you want to watch or hear.",
                );
            } else {
                hint(
                    ui,
                    p,
                    "Files are joined top to bottom, end to end. Drag to reorder, or use Auto-sort alphabetically.",
                );
                let max_height = if inputs.len() > 6 { 320.0 } else { 2000.0 };
                ScrollArea::vertical()
                    .id_salt("combine_input_list")
                    .max_height(max_height)
                    .auto_shrink([false, true])
                    .show(ui, |ui| {
                        ui.spacing_mut().item_spacing.y = 6.0;
                        for (idx, path) in inputs.iter().enumerate() {
                            combine_input_row(ui, p, idx, inputs.len(), path);
                        }
                        // Drag source tracking
                        egui::DragSource::new(ui.ctx(), egui::DragKind::none());
                    });
                // Row buttons write their intent to egui temp state, so apply it after the loop.
                let pending_id = egui::Id::new("combine_row_action");
                if let Some((kind, index)) = ui.ctx().data_mut(|d| d.get_temp::<(u8, usize)>(pending_id)) {
                    ui.ctx().data_mut(|d| d.remove::<(u8, usize)>(pending_id));
                    match kind {
                        0 => self.move_combine_input(index, -1),
                        1 => self.move_combine_input(index, 1),
                        _ => self.remove_combine_input(index),
                    }
                }
                // Auto-sort button area
                ui.horizontal_wrapped(|ui| {
                    if ui.button("Aa").on_hover_text("Auto-sort by name").clicked() {
                        self.sort_combine_inputs();
                    }
                    if secondary_button(ui, p, "Clear all", Some(ICON_DELETE), true, p.error) {
                        self.clear_combine_inputs();
                    }
                });
            }
            ui.horizontal_wrapped(|ui| {
                if secondary_button(ui, p, "Add files", Some(ICON_FOLDER_OPEN), true) {
                    self.pick_combine_files();
                }
                if !inputs.is_empty() && quiet_button(ui, p, "Clear all", Some(ICON_DELETE), true, p.error) {
                    self.clear_combine_inputs();
                }
            });
            divider(ui, p);
            let path_id = egui::Id::new("combine_add_path");
            let mut add_path = ui.ctx().data(|d| d.get_temp::<String>(path_id)).unwrap_or_default();
            if text_field(
                ui,
                p,
                "combine_add_path",
                &mut add_path,
                "Add a file by path",
                "C:/media/clip.mp4",
                None,
                true,
                true,
            ) {
                ui.ctx().data_mut(|d| d.insert_temp(path_id, add_path.clone()));
            }
            ui.horizontal_wrapped(|ui| {
                if secondary_button(ui, p, "Add path", None, !add_path.trim().is_empty()) {
                    let path = add_path.trim().to_string();
                    self.add_combine_inputs(&[path]);
                    add_path.clear();
                    ui.ctx().data_mut(|d| d.insert_temp(path_id, add_path.clone()));
                }
            });
        });
    }

    fn combine_output_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_MOVIE, "Combined file");
            output_folder_row(self, ui, p);
            divider(ui, p);
            let mut name = self.combine.output_name.clone();
            if text_field(
                ui,
                p,
                "combine_name",
                &mut name,
                "Output name",
                "combined",
                Some("The extension comes from the container below."),
                false,
                true,
            ) {
                self.update_combine(|s| s.output_name = take_chars(&name, 120));
            }
            let containers = combine_split_containers();
            let options: Vec<(String, String)> = containers
                .iter()
                .map(|c| (c.id.to_string(), c.label.to_string()))
                .collect();
            if let Some(chosen) = dropdown(
                ui,
                p,
                "combine_container",
                "Container",
                &self.combine.container,
                &options,
                Some("The container must hold the streams of every input. MP4 and MKV fit most files. Audio containers join audio only."),
                true,
            ) {
                self.update_combine(|s| s.container = chosen);
            }
            ui.label(text("How to join", 13.5, SANS_BOLD, p.on_surface_variant));
            ui.horizontal_wrapped(|ui| {
                for mode in CombineMode::ALL {
                    if chip(ui, p, mode.label(), self.combine.mode == *mode, true) {
                        self.update_combine(|s| s.mode = *mode);
                    }
                }
            });
            let container = container_by_id(&self.combine.container);
            hint(
                ui,
                p,
                match self.combine.mode {
                    CombineMode::Copy => "Joins files without re-encoding. Fast and lossless. Every file should share the same codecs, size and frame rate.",
                    CombineMode::Reencode => "Decodes every file and encodes one new file. Works with mixed sources and uses the quality settings below.",
                },
            );
            if self.combine.mode == CombineMode::Reencode {
                if !container.audio_only {
                    let webm = container.id == "webm";
                    let max_quality = if webm { 63 } else { 51 };
                    let mut quality = self.combine.quality.clamp(0, max_quality);
                    let quality_text = format!("CRF {quality}. Lower keeps more detail.");
                    if slider_i32(
                        ui,
                        p,
                        "combine_quality",
                        "Quality",
                        &mut quality,
                        0,
                        max_quality,
                        &quality_text,
                        Some("23 is a good balance for H.264. Lower values make larger, cleaner files."),
                    ) {
                        self.update_combine(|s| s.quality = quality);
                    }
                    if !webm {
                        let presets: Vec<(String, String)> = X264_PRESETS
                            .iter()
                            .map(|v| (v.to_string(), v.to_string()))
                            .collect();
                        if let Some(chosen) = dropdown(
                            ui,
                            p,
                            "combine_preset",
                            "Encoding speed",
                            &self.combine.preset,
                            &presets,
                            Some("Slower presets compress better for the same quality."),
                            true,
                        ) {
                            self.update_combine(|s| s.preset = chosen);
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
                    "combine_audio_bitrate",
                    "Audio bitrate",
                    &self.combine.audio_bitrate,
                    &bitrates,
                    Some("Used for AAC, Opus, Vorbis and MP3 audio. Lossless audio formats ignore it."),
                    true,
                ) {
                    self.update_combine(|s| s.audio_bitrate = chosen);
                }
            }
            divider(ui, p);
            if check_row(
                ui,
                p,
                "Replace an existing file",
                Some("When off, FFmpeg stops instead of overwriting a file with the same name."),
                self.combine.overwrite,
                true,
            ) {
                self.update_combine(|s| s.overwrite = !s.overwrite);
            }
        });
    }

    fn combine_advanced_section(&mut self, ui: &mut Ui, p: &Palette) {
        let mut open = self.sections.c_combine;
        let summary = if self.combine.extra_args.trim().is_empty() {
            "None".to_string()
        } else {
            self.combine.extra_args.trim().to_string()
        };
        option_section(ui, p, ICON_TERMINAL, "Extra arguments", &summary, &mut open, |ui| {
            let mut extra = self.combine.extra_args.clone();
            if text_field_multiline(
                ui,
                p,
                "combine_extra",
                &mut extra,
                "Extra FFmpeg arguments",
                "-fflags +genpts",
                Some("Added just before the output path. Quote values that contain spaces."),
                3,
                true,
            ) {
                self.update_combine(|s| s.extra_args = take_chars(&extra, 600));
            }
            hint(ui, p, "Anything here appears in the command preview before Combine now.");
        });
        self.sections.c_combine = open;
    }
}

fn combine_input_row(ui: &mut Ui, p: &Palette, index: usize, count: usize, path: &str) {
    let pending_id = egui::Id::new("combine_row_action");
    let bg = p.surface_lowest;
    Frame::new()
        .fill(bg)
        .stroke(Stroke::new(1.0_f32, p.outline_variant))
        .corner_radius(10)
        .inner_margin(Margin::symmetric(10, 8))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.horizontal(|ui| {
                // Reorder indicator (drag area) - shows grab handle visual
                ui.with_layout(Layout::left_to_right(Align::Center), |ui| {
                    // Drag up button
                    let up_enabled = index > 0;
                    let up_color = if up_enabled { p.on_surface } else { p.outline_variant };
                    if ui
                        .add_enabled(
                            up_enabled,
                            Button::new(icon_text(ICON_EXPAND_LESS, 16.0, up_color)).frame(false).min_size(egui::vec2(24.0, 24.0)),
                        )
                        .on_hover_text("Move up")
                        .on_hover_cursor(CursorIcon::PointingHand)
                        .clicked()
                    {
                        ui.ctx().data_mut(|d| d.insert_temp(pending_id, (0u8, index)));
                    }
                    // Drag down button
                    let down_enabled = index + 1 < count;
                    let down_color = if down_enabled { p.on_surface } else { p.outline_variant };
                    if ui
                        .add_enabled(
                            down_enabled,
                            Button::new(icon_text(ICON_EXPAND_MORE, 16.0, down_color)).frame(false).min_size(egui::vec2(24.0, 24.0)),
                        )
                        .on_hover_text("Move down")
                        .on_hover_cursor(CursorIcon::PointingHand)
                        .clicked()
                    {
                        ui.ctx().data_mut(|d| d.insert_temp(pending_id, (1u8, index)));
                    }
                    // Show reorder hint when multiple items
                    if count > 1 {
                        ui.label(text("↕", 12.0, MONO_BOLD, p.on_surface_variant));
                    }
                });
                ui.add_space(6.0);
                // File name
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if ui
                        .add(Button::new(icon_text(ICON_DELETE, 16.0, p.error)).frame(false).min_size(egui::vec2(28.0, 28.0)))
                        .on_hover_text("Remove this file")
                        .on_hover_cursor(CursorIcon::PointingHand)
                        .clicked()
                    {
                        ui.ctx().data_mut(|d| d.insert_temp(pending_id, (2u8, index)));
                    }
                    ui.with_layout(Layout::top_down(Align::LEFT), |ui| {
                        ui.spacing_mut().item_spacing.y = 1.0;
                        let name = file_name(path);
                        let name = if name.is_empty() { path.to_string() } else { name };
                        ui.add(Label::new(text(&name, 13.0, SANS_BOLD, p.on_surface)).wrap());
                        let parent = path.trim().trim_end_matches(['/', '\\']);
                        let parent = parent.rsplit(['/', '\\']).nth(1).unwrap_or("");
                        if !parent.is_empty() {
                            ui.add(Label::new(text(parent, 11.0, SANS, p.on_surface_variant)).wrap());
                        }
                    });
                });
            });
        });
}
