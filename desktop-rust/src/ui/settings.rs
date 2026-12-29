use super::*;
use crate::app::Studio;
use crate::models::*;
use crate::theme::*;
use eframe::egui::{Align, Frame, Label, Layout, Margin, Stroke, Ui};

impl Studio {
    pub fn settings_screen(&mut self, ui: &mut Ui, p: &Palette, wide: bool) {
        single_scroll(ui, "settings_scroll", |ui| {
            ui.spacing_mut().item_spacing.y = 12.0;
            centered_ui(ui, 920.0, |ui| {
                ui.spacing_mut().item_spacing.y = 12.0;
                self.appearance_card(ui, p);
                self.output_card(ui, p);
                self.tools_card(ui, p);
                self.device_card(ui, p);
                ui.add_space(24.0);
            });
        });
    }

    fn appearance_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_PALETTE, "Appearance");
            hint(
                ui,
                p,
                "Pick how FFmpeg Studio looks. The choice is remembered on this device and applies straight away.",
            );
            for mode in ThemeMode::ALL {
                if radio_row(ui, p, self.theme == mode, mode.label(), mode.description()) {
                    self.set_theme(mode);
                }
            }
            divider(ui, p);
            hint(
                ui,
                p,
                "Dynamic color follows wallpaper colors on Android 12 and later. On this platform the warm Workshop palette is always used.",
            );
        });
    }

    fn output_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_FOLDER, "Output files");
            output_folder_row(self, ui, p);
            divider(ui, p);
            hint(
                ui,
                p,
                "Conversions, combines, splits and downloads all save here by default. The folder must already exist or be creatable by your user account.",
            );
        });
    }

    fn tools_card(&mut self, ui: &mut Ui, p: &Palette) {
        let tools = self.tools.clone();
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_BUILD, "Tools");
            let initial_load =
                tools.loading && tools.ffmpeg.is_none() && tools.yt_dlp.is_none() && !self.tool_busy;
            if initial_load {
                loading_row(ui, p, "Checking FFmpeg and yt-dlp...");
            } else {
                tool_row(
                    ui,
                    p,
                    "FFmpeg",
                    "Converts, filters and muxes media.",
                    tools.ffmpeg.as_ref(),
                    "Not found. Install tools or add ffmpeg to PATH.",
                );
                tool_row(
                    ui,
                    p,
                    "ffprobe",
                    "Reads media duration so progress and trim hints are exact.",
                    tools.ffprobe.as_ref(),
                    "Not found. Duration hints stay hidden until it is installed.",
                );
                tool_row(
                    ui,
                    p,
                    "yt-dlp",
                    "Lists formats and downloads media.",
                    tools.yt_dlp.as_ref(),
                    "Not found. Install tools to download media.",
                );
                if self.tool_busy {
                    loading_row(
                        ui,
                        p,
                        self.tool_message.as_deref().unwrap_or("Working..."),
                    );
                } else if tools.loading {
                    loading_row(ui, p, "Checking the installed tools...");
                }
            }
            if let Some(error) = &tools.error {
                if !error.trim().is_empty() && !initial_load {
                    banner_static(ui, p, BannerTone::Error, error);
                }
            }
            if tools.can_install {
                let missing = !tools.ffmpeg_ready() || !tools.yt_dlp_ready();
                let idle = !self.tool_busy && !tools.loading;
                ui.horizontal_wrapped(|ui| {
                    if missing {
                        let label = if tools.ffmpeg.is_none() && tools.yt_dlp.is_none() {
                            "Install FFmpeg and yt-dlp"
                        } else {
                            "Repair tools"
                        };
                        if secondary_button(ui, p, label, Some(ICON_CLOUD_DOWNLOAD), idle) {
                            self.install_tools();
                        }
                    }
                    if quiet_button(ui, p, "Update yt-dlp", Some(ICON_REFRESH), idle, p.primary) {
                        self.update_ytdlp();
                    }
                    if quiet_button(ui, p, "Check again", Some(ICON_REFRESH), idle, p.primary) {
                        self.refresh_tools();
                    }
                });
                hint(
                    ui,
                    p,
                    "Install downloads the latest FFmpeg essentials build and yt-dlp from their official GitHub releases into your local FFmpegStudio tools folder. Update yt-dlp replaces only yt-dlp. Both need an internet connection.",
                );
                hint(
                    ui,
                    p,
                    &format!(
                        "Tools folder: {}",
                        crate::engine::install_dir().to_string_lossy()
                    ),
                );
            }
        });
    }

    fn device_card(&mut self, ui: &mut Ui, p: &Palette) {
        card(ui, p, |ui| {
            ui.spacing_mut().item_spacing.y = 10.0;
            card_title(ui, p, ICON_MEMORY, "This device");
            info_row(ui, p, "Platform", "Windows");
            info_row(ui, p, "Dynamic color", "Not available on this platform");
            info_row(
                ui,
                p,
                "Browser cookies",
                "Read from Chrome, Edge, Firefox or Brave",
            );
            info_row(ui, p, "Output files", "Any folder you choose on this PC");
            info_row(
                ui,
                p,
                "Tool updates",
                "Installed in the app from official GitHub releases",
            );
            divider(ui, p);
            hint(
                ui,
                p,
                "Every conversion, combine, split and download runs on this device. Nothing is uploaded to a server.",
            );
        });
    }
}

fn tool_row(ui: &mut Ui, p: &Palette, name: &str, role: &str, info: Option<&ToolInfo>, missing: &str) {
    let ready = info.is_some();
    let (pill_bg, pill_fg) = if ready {
        (p.tertiary_container, p.on_tertiary_container)
    } else {
        (p.error_container, p.on_error_container)
    };
    Frame::new()
        .fill(p.surface_lowest)
        .stroke(Stroke::new(1.0_f32, p.outline_variant))
        .corner_radius(12)
        .inner_margin(Margin::symmetric(12, 10))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.spacing_mut().item_spacing.y = 4.0;
            ui.horizontal_top(|ui| {
                ui.label(icon_text(
                    if ready { ICON_CHECK_CIRCLE } else { ICON_ERROR },
                    20.0,
                    if ready { p.tertiary } else { p.error },
                ));
                ui.add_space(2.0);
                ui.vertical(|ui| {
                    ui.spacing_mut().item_spacing.y = 3.0;
                    ui.horizontal(|ui| {
                        ui.label(text(name, 13.5, SANS_BOLD, p.on_surface));
                        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                            status_pill(
                                ui,
                                p,
                                if ready { "Ready" } else { "Missing" },
                                pill_bg,
                                pill_fg,
                            );
                        });
                    });
                    hint(ui, p, role);
                    if let Some(info) = info {
                        ui.add(Label::new(text(&info.version, 12.5, SANS, p.on_surface)).wrap());
                        if !info.path.trim().is_empty() {
                            ui.add(Label::new(text(&info.path, 11.5, MONO, p.on_surface_variant)).wrap());
                        }
                    } else {
                        hint_colored(ui, missing, p.error);
                    }
                });
            });
        });
}
