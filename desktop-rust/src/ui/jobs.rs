use super::*;
use crate::app::{AppTab, Job, JobKind, JobStatus, Studio};
use crate::commands::file_name;
use crate::theme::*;
use eframe::egui::{self, Align, Align2, Color32, CursorIcon, Frame, Label, Layout, Margin, Response, Sense, Stroke, Ui};

fn pill_colors(p: &Palette, status: JobStatus) -> (Color32, Color32) {
    match status {
        JobStatus::Running => (p.primary_container, p.on_primary_container),
        JobStatus::Succeeded => (p.tertiary_container, p.on_tertiary_container),
        JobStatus::Failed => (p.error_container, p.on_error_container),
        JobStatus::Cancelled => (p.surface_highest, p.on_surface_variant),
    }
}

fn job_meta(job: &Job) -> String {
    let mut s = job.kind.label().to_string();
    if !job.started_label.is_empty() {
        s.push_str(" \u{b7} Started ");
        s.push_str(&job.started_label);
    }
    if let Some(fin) = &job.finished_label {
        s.push_str(" \u{b7} Finished ");
        s.push_str(fin);
    }
    s
}

impl Studio {
    pub fn jobs_screen(&mut self, ui: &mut Ui, p: &Palette, wide: bool) {
        let jobs = self.jobs.clone();
        if jobs.is_empty() {
            single_scroll(ui, "jobs_empty_scroll", |ui| {
                empty_state(
                    ui,
                    p,
                    ICON_HISTORY,
                    "No jobs yet",
                    "Conversions, combinations, splits and downloads appear here with live progress, the exact command, the full log and every file each one saved.",
                    820.0,
                    |ui| {
                        if secondary_button(ui, p, "Convert a file", Some(ICON_MOVIE), true) {
                            self.select_tab(AppTab::Convert);
                        }
                        if secondary_button(ui, p, "Combine files", Some(ICON_CALL_MERGE), true) {
                            self.select_tab(AppTab::Combine);
                        }
                        if secondary_button(ui, p, "Split a file", Some(ICON_CALL_SPLIT), true) {
                            self.select_tab(AppTab::Split);
                        }
                        if secondary_button(ui, p, "Download media", Some(ICON_DOWNLOAD), true) {
                            self.select_tab(AppTab::Download);
                        }
                    },
                );
            });
            return;
        }
        let running = jobs.iter().filter(|j| j.status == JobStatus::Running).count();
        let finished = jobs.len() - running;
        let summary = if running > 0 && finished > 0 {
            format!("{running} running \u{b7} {finished} finished")
        } else if running > 0 {
            if running == 1 { "1 running".to_string() } else { format!("{running} running") }
        } else if finished == 1 {
            "1 finished job".to_string()
        } else {
            format!("{finished} finished jobs")
        };

        single_scroll(ui, "jobs_scroll", |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            ui.horizontal(|ui| {
                ui.label(text(&summary, 13.5, SANS_BOLD, p.on_surface_variant));
                ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                    if finished > 0
                        && quiet_button(ui, p, "Clear finished", Some(ICON_DELETE), true, p.primary)
                    {
                        self.clear_finished_jobs();
                    }
                });
            });
            ui.add_space(2.0);
            for job in &jobs {
                self.job_card(ui, p, job);
            }
            ui.add_space(26.0);
        });
    }

    fn job_card(&mut self, ui: &mut Ui, p: &Palette, job: &Job) {
        let expanded = self.expanded_job.as_deref() == Some(job.id.as_str());
        let (pill_bg, pill_fg) = pill_colors(p, job.status);
        let stroke = if job.status == JobStatus::Running {
            Stroke::new(1.0_f32, p.primary.gamma_multiply(0.6))
        } else {
            Stroke::new(1.0_f32, p.outline_variant)
        };
        let mut toggle = false;
        Frame::new()
            .fill(p.surface_low)
            .stroke(stroke)
            .corner_radius(16)
            .inner_margin(Margin::same(16))
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.spacing_mut().item_spacing.y = 10.0;

                let header: Response = ui
                    .horizontal(|ui| {
                        let (icon_rect, _) = ui.allocate_exact_size(egui::vec2(36.0, 36.0), Sense::hover());
                        let c = icon_rect.center();
                        ui.painter().circle_filled(c, 18.0, pill_bg);
                        match job.status {
                            JobStatus::Running => {
                                let time = ui.ctx().input(|i| i.time);
                                let phase = (time % 1.2) / 1.2;
                                let angle = (phase * std::f64::consts::TAU) as f32;
                                ui.painter().circle_stroke(c, 8.0, Stroke::new(2.0_f32, p.outline_variant));
                                let dot = c + egui::vec2(angle.cos(), angle.sin()) * 8.0;
                                ui.painter().circle_filled(dot, 2.6, p.primary);
                            }
                            JobStatus::Succeeded => {
                                ui.painter().text(c, Align2::CENTER_CENTER, CHECK, icon_font(20.0), pill_fg);
                            }
                            JobStatus::Failed => {
                                ui.painter().text(c, Align2::CENTER_CENTER, ICON_ERROR, icon_font(20.0), pill_fg);
                            }
                            JobStatus::Cancelled => {
                                ui.painter().text(c, Align2::CENTER_CENTER, ICON_STOP, icon_font(19.0), pill_fg);
                            }
                        }
                        ui.add_space(4.0);
                        ui.vertical(|ui| {
                            ui.spacing_mut().item_spacing.y = 2.0;
                            ui.add(Label::new(text(&job.title, 16.0, SERIF_BOLD, p.on_surface)).wrap());
                            ui.label(text(&job_meta(job), 12.5, SANS, p.on_surface_variant));
                        });
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            ui.label(icon_text(
                                if expanded { ICON_EXPAND_LESS } else { ICON_EXPAND_MORE },
                                22.0,
                                p.on_surface_variant,
                            ));
                            ui.add_space(2.0);
                            status_pill(ui, p, job.status.label(), pill_bg, pill_fg);
                            let kind_icon = match job.kind {
                                JobKind::YtDlp => ICON_DOWNLOAD,
                                JobKind::Ffmpeg => ICON_MOVIE,
                                JobKind::Combine => ICON_CALL_MERGE,
                                JobKind::Split => ICON_CALL_SPLIT,
                            };
                            ui.label(icon_text(kind_icon, 17.0, p.on_surface_variant));
                        });
                    })
                    .response;
                let rect = header.rect;
                let resp = ui
                    .interact(rect, ui.id().with(("job_header", &job.id)), Sense::click())
                    .on_hover_cursor(CursorIcon::PointingHand);
                focus_ring(ui, &resp, rect.expand2(egui::vec2(6.0, 4.0)), 12.0, p);
                if activate_custom(ui, &resp) {
                    toggle = true;
                }

                if job.status == JobStatus::Running {
                    progress_bar(ui, p, job.progress);
                    ui.horizontal(|ui| {
                        ui.label(text(&job.progress_text, 12.5, SANS, p.on_surface_variant));
                        if let Some(pr) = job.progress {
                            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                                ui.label(text(
                                    &format!("{}%", (pr.clamp(0.0, 1.0) * 100.0).round() as i32),
                                    13.0,
                                    MONO_BOLD,
                                    p.primary,
                                ));
                            });
                        }
                    });
                } else if job.status == JobStatus::Failed && !expanded {
                    if let Some(err) = &job.error {
                        ui.add(Label::new(text(err, 12.5, SANS, p.error)).wrap());
                    }
                }

                if expanded {
                    ui.add_space(2.0);
                    divider(ui, p);
                    ui.add_space(2.0);
                    if job.status == JobStatus::Running {
                        ui.horizontal(|ui| {
                            let label = if job.cancel_requested { "Stopping..." } else { "Cancel job" };
                            if secondary_button(ui, p, label, Some(ICON_STOP), !job.cancel_requested) {
                                self.cancel_job(&job.id);
                            }
                            let cancel_hint = if job.cancel_requested {
                                "Asking the process to stop. It may take a moment to clean up."
                            } else {
                                "Stopping a job keeps whatever was already written if the tool allows it."
                            };
                            ui.add(Label::new(text(cancel_hint, 12.5, SANS, p.on_surface_variant)).wrap());
                        });
                    } else if quiet_button(
                        ui,
                        p,
                        "Remove from history",
                        Some(ICON_DELETE),
                        true,
                        p.error,
                    ) {
                        self.remove_job(&job.id);
                        return;
                    }

                    if job.status == JobStatus::Failed {
                        if let Some(err) = &job.error {
                            banner_static(ui, p, BannerTone::Error, err);
                        }
                    }
                    if job.status == JobStatus::Succeeded && job.output_paths.is_empty() {
                        hint(
                            ui,
                            p,
                            "The job finished, but no saved file was reported. Check the log below to see where the output went.",
                        );
                    }
                    for path in &job.output_paths {
                        self.output_row(ui, p, path);
                    }
                    code_block(ui, p, "job_command", "Command", &job.command, "Copy command", None);
                    let log_text = if job.log.is_empty() {
                        "No output yet.".to_string()
                    } else {
                        job.log.join("\n")
                    };
                    code_block(ui, p, "job_log", "Output log", &log_text, "Copy log", Some(280.0));
                }
            });
        if toggle {
            self.toggle_job(&job.id);
        }
    }

    fn output_row(&mut self, ui: &mut Ui, p: &Palette, path: &str) {
        let bg = p.tertiary_container;
        let fg = p.on_tertiary_container;
        Frame::new()
            .fill(bg)
            .stroke(Stroke::new(1.0_f32, p.tertiary.gamma_multiply(0.35)))
            .corner_radius(12)
            .inner_margin(Margin::symmetric(12, 10))
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.spacing_mut().item_spacing.y = 6.0;
                ui.horizontal(|ui| {
                    ui.label(icon_text(ICON_CHECK_CIRCLE, 18.0, fg));
                    ui.label(text("Saved file", 13.5, SANS_BOLD, fg));
                });
                ui.add(Label::new(text(path, 12.5, MONO, fg)).wrap());
                ui.horizontal_wrapped(|ui| {
                    copy_button(ui, p, path, "Copy path", fg);
                    if quiet_button(ui, p, "Show in folder", Some(ICON_FOLDER_OPEN), true, fg) {
                        crate::engine::reveal_in_folder(path);
                    }
                    if quiet_button(ui, p, "Export a copy", Some(ICON_SAVE_ALT), true, fg) {
                        self.export_copy(path);
                    }
                });
                let _ = file_name(path);
            });
    }
}
