pub mod combine;
pub mod convert;
pub mod download;
pub mod jobs;
pub mod settings;
pub mod split;

use crate::app::{AppTab, Studio};
use crate::theme::*;
use eframe::egui::{
    self, Align, Align2, Button, Color32, ComboBox, CursorIcon, Frame, Label, Layout, Margin, Rect,
    Response, RichText, ScrollArea, Sense, Slider, Spinner, Stroke, TextEdit, Ui, UiBuilder,
};

pub const CHECK: &str = "\u{e5ca}";
pub const CLOSE: &str = "\u{e5cd}";
pub const COPY: &str = "\u{e14d}";

pub const RAIL_BREAKPOINT: f32 = 1080.0;
pub const TWO_PANE_BREAKPOINT: f32 = 960.0;
pub const WORKBENCH_MAX_WIDTH: f32 = 1560.0;
pub const STACK_FIELDS_BREAKPOINT: f32 = 440.0;

pub fn two_pane_widths(avail_w: f32) -> (f32, f32) {
    let usable = (avail_w - 20.0).max(0.0);
    let left = (usable * 0.56).floor();
    (left, usable - left)
}

pub fn centered_width(avail_w: f32, max_width: f32) -> (f32, f32) {
    let target = avail_w.clamp(0.0, max_width);
    (target, ((avail_w - target) * 0.5).max(0.0))
}

pub fn should_stack_fields(avail_w: f32) -> bool {
    avail_w < STACK_FIELDS_BREAKPOINT
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum BannerTone {
    Info,
    Error,
}

pub fn tone_colors(p: &Palette, tone: BannerTone) -> (Color32, Color32) {
    match tone {
        BannerTone::Info => (p.secondary_container, p.on_secondary_container),
        BannerTone::Error => (p.error_container, p.on_error_container),
    }
}

// ---------------------------------------------------------------- shell

impl Studio {
    pub fn render(&mut self, ctx: &egui::Context) {
        self.handle_events(ctx);
        let dark = self.dark_mode(ctx);
        let p = if dark { &DARK } else { &LIGHT };
        crate::theme::apply(ctx, p);

        let wide = ctx.screen_rect().width() >= RAIL_BREAKPOINT;
        let pad: i8 = if wide { 28 } else { 16 };

        if wide {
            egui::SidePanel::left("studio_rail")
                .resizable(false)
                .show_separator_line(false)
                .exact_width(96.0)
                .frame(Frame::new().fill(p.surface_low).inner_margin(Margin::same(0)))
                .show(ctx, |ui| self.rail(ui, p));
        } else {
            egui::TopBottomPanel::bottom("studio_bottom")
                .resizable(false)
                .show_separator_line(false)
                .exact_height(68.0)
                .frame(Frame::new().fill(p.surface_low).inner_margin(Margin::same(0)))
                .show(ctx, |ui| self.bottom_bar(ui, p));
        }

        egui::CentralPanel::default()
            .frame(Frame::new().fill(p.background).inner_margin(Margin { left: pad, right: pad, top: 0, bottom: 0 }))
            .show(ctx, |ui| self.shell(ui, p, wide));
    }

    fn rail(&mut self, ui: &mut Ui, p: &Palette) {
        let running = self.running_jobs();
        let rect = ui.max_rect();
        ui.painter().vline(rect.right(), rect.y_range(), Stroke::new(1.0_f32, p.outline_variant));
        ui.add_space(18.0);
        ui.vertical_centered(|ui| {
            monogram(ui, p, 44.0);
            ui.add_space(8.0);
            ui.label(text("FFmpeg\nStudio", 13.0, SERIF_BOLD, p.on_surface));
            ui.add_space(14.0);
            for tab in AppTab::ALL {
                if nav_item_vertical(ui, p, tab, self.tab == tab, running) {
                    self.tab = tab;
                }
                ui.add_space(4.0);
            }
        });
    }

    fn bottom_bar(&mut self, ui: &mut Ui, p: &Palette) {
        let running = self.running_jobs();
        let rect = ui.max_rect();
        ui.painter().hline(rect.x_range(), rect.top(), Stroke::new(1.0_f32, p.outline_variant));
        ui.add_space(5.0);
        ui.horizontal(|ui| {
            ui.spacing_mut().item_spacing = egui::vec2(0.0, 0.0);
            let total = ui.available_width();
            let w = total / AppTab::ALL.len() as f32;
            for tab in AppTab::ALL {
                if nav_item_horizontal(ui, p, tab, self.tab == tab, running, w) {
                    self.tab = tab;
                }
            }
        });
    }

    fn shell(&mut self, ui: &mut Ui, p: &Palette, wide: bool) {
        centered_ui(ui, WORKBENCH_MAX_WIDTH, |ui| self.shell_content(ui, p, wide));
    }

    fn shell_content(&mut self, ui: &mut Ui, p: &Palette, wide: bool) {
        ui.add_space(if wide { 20.0 } else { 10.0 });
        self.header(ui, p, wide);

        let tools_banner = match self.tab {
            AppTab::Settings => None,
            AppTab::Download | AppTab::Jobs => {
                if self.tools.loading || self.tools.all_ready() {
                    None
                } else if !self.tools.ffmpeg_ready() && !self.tools.yt_dlp_ready() {
                    Some("FFmpeg and yt-dlp were not found. Install them in Settings to convert, combine, split and download.")
                } else if !self.tools.ffmpeg_ready() {
                    Some("FFmpeg was not found. Install it in Settings to convert, combine, split and download.")
                } else {
                    Some("yt-dlp was not found. Install it in Settings to download media.")
                }
            }
            AppTab::Convert | AppTab::Combine | AppTab::Split => {
                if self.tools.loading || self.tools.ffmpeg_ready() {
                    None
                } else {
                    Some("FFmpeg was not found. Install it in Settings to convert, combine and split files.")
                }
            }
        };
        if let Some(message) = tools_banner {
            ui.add_space(10.0);
            let mut open_settings = false;
            banner_custom(ui, p, BannerTone::Error, |ui| {
                ui.horizontal(|ui| {
                    ui.label(icon_text(ICON_ERROR, 20.0, p.on_error_container));
                    ui.add(Label::new(text(message, 14.0, SANS, p.on_error_container)).wrap());
                });
                ui.horizontal(|ui| {
                    if quiet_button(ui, p, "Open Settings", None, true, p.on_error_container) {
                        open_settings = true;
                    }
                });
            });
            if open_settings {
                self.tab = AppTab::Settings;
            }
        }

        if let Some((message, _)) = self.notice.clone() {
            ui.add_space(10.0);
            let mut dismiss = false;
            banner_custom(ui, p, BannerTone::Info, |ui| {
                ui.horizontal(|ui| {
                    ui.label(icon_text(ICON_INFO, 20.0, p.on_secondary_container));
                    ui.add(Label::new(text(message, 14.0, SANS, p.on_secondary_container)).wrap());
                });
                ui.horizontal(|ui| {
                    if quiet_button(ui, p, "Dismiss", Some(CLOSE), true, p.on_secondary_container) {
                        dismiss = true;
                    }
                });
            });
            if dismiss {
                self.notice = None;
            }
        }

        ui.add_space(if wide { 14.0 } else { 10.0 });
        match self.tab {
            AppTab::Convert => self.convert_screen(ui, p, wide),
            AppTab::Download => self.download_screen(ui, p, wide),
            AppTab::Combine => self.combine_screen(ui, p, wide),
            AppTab::Split => self.split_screen(ui, p, wide),
            AppTab::Jobs => self.jobs_screen(ui, p, wide),
            AppTab::Settings => self.settings_screen(ui, p, wide),
        }
    }

    fn header(&mut self, ui: &mut Ui, p: &Palette, wide: bool) {
        let running = self.running_jobs();
        let avail = ui.available_width();
        ui.horizontal(|ui| {
            if !wide {
                monogram(ui, p, 38.0);
                ui.add_space(2.0);
            }
            let right_w = if running > 0 { 160.0 } else { 52.0 };
            // Use min 180px for left area, but also ensure right_w + left_w + 12 doesn't exceed available
            let left_w = (avail - right_w - 12.0).max(180.0).min(avail - right_w - 12.0);
            ui.allocate_ui_with_layout(egui::vec2(left_w, 0.0), Layout::top_down(Align::LEFT), |ui| {
                if !wide {
                    ui.label(text("FFmpeg Studio", 12.5, SANS_BOLD, p.primary));
                }
                ui.label(text(self.tab.title(), if wide { 27.0 } else { 23.0 }, SERIF_BOLD, p.on_surface));
                ui.add(Label::new(text(self.tab.subtitle(), 12.5, SANS, p.on_surface_variant)).wrap());
            });
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                let icon = match self.theme {
                    crate::models::ThemeMode::System => ICON_BRIGHTNESS_AUTO,
                    crate::models::ThemeMode::Light => ICON_LIGHT_MODE,
                    crate::models::ThemeMode::Dark => ICON_DARK_MODE,
                };
                let next = match self.theme {
                    crate::models::ThemeMode::System => "Light",
                    crate::models::ThemeMode::Light => "Dark",
                    crate::models::ThemeMode::Dark => "Follow system",
                };
                let tip = format!("Theme: {}. Switch to {}.", self.theme.label(), next);
                let resp = ui
                    .add(Button::new(icon_text(icon, 22.0, p.on_surface)).frame(false).min_size(egui::vec2(40.0, 40.0)))
                    .on_hover_text(tip)
                    .on_hover_cursor(CursorIcon::PointingHand);
                if resp.clicked() {
                    self.cycle_theme();
                }
                if running > 0 {
                    let label = format!("{ICON_PLAY}  {running} running");
                    let chip = Button::new(text(label, 12.5, SANS_BOLD, p.on_primary_container))
                        .fill(p.primary_container)
                        .stroke(Stroke::NONE)
                        .corner_radius(10)
                        .min_size(egui::vec2(0.0, 38.0));
                    if ui.add(chip).on_hover_cursor(CursorIcon::PointingHand).clicked() {
                        self.tab = AppTab::Jobs;
                    }
                }
            });
        });
    }
}

fn nav_item_vertical(ui: &mut Ui, p: &Palette, tab: AppTab, selected: bool, running: usize) -> bool {
    let width = ui.available_width().min(84.0);
    let (rect, _) = ui.allocate_exact_size(egui::vec2(width, 62.0), Sense::hover());
    let resp = ui
        .interact(rect, ui.id().with(("rail_tab", tab.label())), Sense::click())
        .on_hover_cursor(CursorIcon::PointingHand);
    if resp.hovered() && !selected {
        ui.painter().rect_filled(rect.shrink2(egui::vec2(6.0, 2.0)), 14.0, p.surface_container);
    }
    let icon_center = egui::pos2(rect.center().x, rect.top() + 21.0);
    let pill = Rect::from_center_size(icon_center, egui::vec2(54.0, 30.0));
    if selected {
        ui.painter().rect_filled(pill, 15.0, p.primary_container);
    }
    ui.painter().text(
        icon_center,
        Align2::CENTER_CENTER,
        tab.icon(),
        icon_font(21.0),
        if selected { p.on_primary_container } else { p.on_surface_variant },
    );
    ui.painter().text(
        egui::pos2(rect.center().x, rect.bottom() - 11.0),
        Align2::CENTER_CENTER,
        tab.label(),
        sans_bold(11.0),
        if selected { p.on_surface } else { p.on_surface_variant },
    );
    if running > 0 && tab == AppTab::Jobs {
        let c = egui::pos2(pill.right() - 2.0, pill.top() + 2.0);
        ui.painter().circle_filled(c, 9.0, p.primary);
        ui.painter().text(c, Align2::CENTER_CENTER, running.to_string(), sans_bold(10.0), p.on_primary);
    }
    focus_ring(ui, &resp, rect.shrink(4.0), 14.0, p);
    activate_custom(ui, &resp)
}

fn nav_item_horizontal(ui: &mut Ui, p: &Palette, tab: AppTab, selected: bool, running: usize, width: f32) -> bool {
    let (rect, _) = ui.allocate_exact_size(egui::vec2(width, 56.0), Sense::hover());
    let resp = ui
        .interact(rect, ui.id().with(("bottom_tab", tab.label())), Sense::click())
        .on_hover_cursor(CursorIcon::PointingHand);
    if resp.hovered() && !selected {
        ui.painter().rect_filled(rect.shrink2(egui::vec2(10.0, 3.0)), 14.0, p.surface_container);
    }
    let icon_center = egui::pos2(rect.center().x, rect.top() + 18.0);
    let pill = Rect::from_center_size(icon_center, egui::vec2(52.0, 28.0));
    if selected {
        ui.painter().rect_filled(pill, 14.0, p.primary_container);
    }
    ui.painter().text(
        icon_center,
        Align2::CENTER_CENTER,
        tab.icon(),
        icon_font(20.0),
        if selected { p.on_primary_container } else { p.on_surface_variant },
    );
    ui.painter().text(
        egui::pos2(rect.center().x, rect.bottom() - 10.0),
        Align2::CENTER_CENTER,
        tab.label(),
        sans_bold(11.0),
        if selected { p.on_surface } else { p.on_surface_variant },
    );
    if running > 0 && tab == AppTab::Jobs {
        let c = egui::pos2(pill.right() - 2.0, pill.top() + 1.0);
        ui.painter().circle_filled(c, 8.0, p.primary);
        ui.painter().text(c, Align2::CENTER_CENTER, running.to_string(), sans_bold(9.5), p.on_primary);
    }
    focus_ring(ui, &resp, rect.shrink2(egui::vec2(8.0, 3.0)), 14.0, p);
    activate_custom(ui, &resp)
}

pub fn activate_custom(ui: &Ui, resp: &Response) -> bool {
    resp.clicked()
        || (resp.has_focus()
            && ui.input(|i| i.key_pressed(egui::Key::Enter) || i.key_pressed(egui::Key::Space)))
}

pub fn focus_ring(ui: &Ui, resp: &Response, rect: Rect, radius: f32, p: &Palette) {
    if resp.has_focus() {
        ui.painter().rect_stroke(rect, radius, Stroke::new(2.0_f32, p.primary), egui::StrokeKind::Inside);
    }
}

// ---------------------------------------------------------------- primitives

pub fn monogram(ui: &mut Ui, p: &Palette, size: f32) {
    let (rect, _) = ui.allocate_exact_size(egui::vec2(size, size), Sense::hover());
    let painter = ui.painter();
    let k = size / 108.0;
    let at = |x: f32, y: f32| egui::pos2(rect.left() + x * k, rect.top() + y * k);
    painter.rect_filled(rect, 27.0 * k, p.primary);
    painter.rect_filled(
        Rect::from_min_max(at(27.0, 35.0), at(81.0, 73.0)),
        6.0 * k,
        p.on_primary,
    );
    for row in [40.5_f32, 51.0, 61.5] {
        for col in [31.0_f32, 73.5] {
            painter.rect_filled(
                Rect::from_min_max(at(col, row), at(col + 3.5, row + 6.0)),
                1.0 * k,
                p.primary,
            );
        }
    }
    let play = vec![
        at(50.91, 45.78), at(49.99, 45.32), at(49.20, 45.07), at(48.53, 45.03),
        at(47.98, 45.20), at(47.55, 45.59), at(47.24, 46.19), at(47.06, 47.00),
        at(47.00, 48.03), at(47.00, 59.97), at(47.06, 61.00), at(47.24, 61.81),
        at(47.55, 62.41), at(47.98, 62.80), at(48.53, 62.97), at(49.20, 62.93),
        at(49.99, 62.68), at(50.91, 62.22), at(61.15, 56.25), at(61.99, 55.68),
        at(62.59, 55.12), at(62.95, 54.56), at(63.08, 54.00), at(62.95, 53.44),
        at(62.59, 52.88), at(61.99, 52.32), at(61.15, 51.75),
    ];
    painter.add(egui::Shape::convex_polygon(play, p.primary, Stroke::NONE));
}

pub fn divider(ui: &mut Ui, p: &Palette) {
    let width = ui.available_width();
    let (rect, _) = ui.allocate_exact_size(egui::vec2(width, 1.0), Sense::hover());
    ui.painter().hline(rect.x_range(), rect.center().y, Stroke::new(1.0_f32, p.outline_variant));
}

pub fn card<R>(ui: &mut Ui, p: &Palette, add: impl FnOnce(&mut Ui) -> R) -> R {
    Frame::new()
        .fill(p.surface_low)
        .stroke(Stroke::new(1.0_f32, p.outline_variant))
        .corner_radius(16)
        .inner_margin(Margin::same(18))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            add(ui)
        })
        .inner
}

pub fn card_title(ui: &mut Ui, p: &Palette, icon: &str, title: &str) {
    ui.horizontal(|ui| {
        ui.label(icon_text(icon, 20.0, p.primary));
        ui.label(text(title, 18.5, SERIF_BOLD, p.on_surface));
    });
}

pub fn hint(ui: &mut Ui, p: &Palette, message: &str) {
    ui.add(Label::new(text(message, 12.5, SANS, p.on_surface_variant)).wrap());
}

pub fn hint_colored(ui: &mut Ui, message: &str, color: Color32) {
    ui.add(Label::new(text(message, 12.5, SANS, color)).wrap());
}

pub fn field_label(ui: &mut Ui, p: &Palette, label: &str) {
    ui.label(text(label, 12.5, SANS_BOLD, p.on_surface_variant));
}

pub fn status_pill(ui: &mut Ui, p: &Palette, label: &str, bg: Color32, fg: Color32) {
    Frame::new()
        .fill(bg)
        .corner_radius(8)
        .inner_margin(Margin::symmetric(8, 3))
        .show(ui, |ui| {
            ui.label(text(label, 11.5, SANS_BOLD, fg));
        });
    let _ = p;
}

pub fn loading_row(ui: &mut Ui, p: &Palette, message: &str) {
    ui.horizontal(|ui| {
        ui.add(Spinner::new().size(16.0).color(p.primary));
        ui.add(Label::new(text(message, 14.0, SANS, p.on_surface_variant)).wrap());
    });
}

pub fn banner_custom<R>(ui: &mut Ui, p: &Palette, tone: BannerTone, add: impl FnOnce(&mut Ui) -> R) -> R {
    let (bg, _fg) = tone_colors(p, tone);
    Frame::new()
        .fill(bg)
        .corner_radius(14)
        .inner_margin(Margin::symmetric(14, 12))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            add(ui)
        })
        .inner
}

pub fn banner_static(ui: &mut Ui, p: &Palette, tone: BannerTone, message: &str) {
    let (bg, fg) = tone_colors(p, tone);
    let icon = match tone {
        BannerTone::Info => ICON_INFO,
        BannerTone::Error => ICON_ERROR,
    };
    Frame::new()
        .fill(bg)
        .corner_radius(14)
        .inner_margin(Margin::symmetric(14, 12))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.horizontal(|ui| {
                ui.label(icon_text(icon, 20.0, fg));
                ui.add(Label::new(text(message, 14.0, SANS, fg)).wrap());
            });
        });
}

// ---------------------------------------------------------------- buttons and chips

fn with_icon(text_: &str, icon: Option<&str>) -> String {
    match icon {
        Some(ic) if !ic.is_empty() => format!("{ic}  {text_}"),
        _ => text_.to_string(),
    }
}

pub fn primary_full(ui: &mut Ui, p: &Palette, label: &str, icon: Option<&str>, enabled: bool) -> bool {
    let fill = if enabled { p.primary } else { p.surface_highest };
    let fg = if enabled { p.on_primary } else { p.on_surface_variant };
    let button = Button::new(text(with_icon(label, icon), 14.0, SANS_BOLD, fg))
        .fill(fill)
        .stroke(Stroke::NONE)
        .corner_radius(12)
        .min_size(egui::vec2(ui.available_width(), 48.0));
    let resp = ui.add_enabled(enabled, button).on_hover_cursor(CursorIcon::PointingHand);
    resp.clicked()
}

pub fn secondary_button(ui: &mut Ui, p: &Palette, label: &str, icon: Option<&str>, enabled: bool) -> bool {
    let fg = if enabled { p.on_surface } else { p.on_surface_variant };
    let stroke = if enabled { p.outline } else { p.outline_variant };
    let button = Button::new(text(with_icon(label, icon), 14.0, SANS_BOLD, fg))
        .fill(Color32::TRANSPARENT)
        .stroke(Stroke::new(1.0_f32, stroke))
        .corner_radius(12)
        .min_size(egui::vec2(0.0, 44.0));
    ui.add_enabled(enabled, button).on_hover_cursor(CursorIcon::PointingHand).clicked()
}

pub fn quiet_button(ui: &mut Ui, p: &Palette, label: &str, icon: Option<&str>, enabled: bool, color: Color32) -> bool {
    let fg = if enabled { color } else { p.on_surface_variant };
    let button = Button::new(text(with_icon(label, icon), 14.0, SANS_BOLD, fg))
        .frame(false)
        .min_size(egui::vec2(0.0, 38.0));
    ui.add_enabled(enabled, button).on_hover_cursor(CursorIcon::PointingHand).clicked()
}

pub fn copy_button(ui: &mut Ui, p: &Palette, value: &str, label: &str, color: Color32) -> bool {
    let icon = if label.starts_with("Copy") { COPY } else { CHECK };
    let button = Button::new(text(with_icon(label, Some(icon)), 12.5, SANS_BOLD, color))
        .frame(false)
        .min_size(egui::vec2(0.0, 34.0));
    let clicked = ui.add(button).on_hover_cursor(CursorIcon::PointingHand).clicked();
    if clicked {
        ui.ctx().copy_text(value.to_string());
    }
    let _ = p;
    clicked
}

pub fn chip(ui: &mut Ui, p: &Palette, label: &str, selected: bool, enabled: bool) -> bool {
    let bg = if !enabled {
        p.surface_container
    } else if selected {
        p.primary_container
    } else {
        p.surface_lowest
    };
    let fg = if !enabled {
        p.on_surface_variant
    } else if selected {
        p.on_primary_container
    } else {
        p.on_surface
    };
    let border = if selected && enabled { p.primary } else { p.outline_variant };
    let button = Button::new(text(label, 13.5, if selected { SANS_BOLD } else { SANS }, fg))
        .fill(bg)
        .stroke(Stroke::new(1.0_f32, border))
        .corner_radius(10)
        .min_size(egui::vec2(0.0, 40.0));
    ui.add_enabled(enabled, button).on_hover_cursor(CursorIcon::PointingHand).clicked()
}

pub fn action_chip(ui: &mut Ui, p: &Palette, label: &str) -> bool {
    let button = Button::new(text(label, 13.5, SANS, p.on_surface))
        .fill(p.surface_lowest)
        .stroke(Stroke::new(1.0_f32, p.outline))
        .corner_radius(10)
        .min_size(egui::vec2(0.0, 40.0));
    ui.add(button).on_hover_cursor(CursorIcon::PointingHand).clicked()
}

// ---------------------------------------------------------------- inputs

pub fn text_field(
    ui: &mut Ui,
    p: &Palette,
    id: &str,
    value: &mut String,
    label: &str,
    placeholder: &str,
    supporting: Option<&str>,
    mono: bool,
    enabled: bool,
) -> bool {
    ui.push_id(id, |ui| {
        ui.spacing_mut().item_spacing.y = 5.0;
        field_label(ui, p, label);
        let edit = TextEdit::singleline(value)
            .id_salt("edit")
            .hint_text(RichText::new(placeholder).font(sans(14.5)).color(p.on_surface_variant.gamma_multiply(0.75)))
            .margin(Margin::symmetric(12, 10))
            .font(if mono { crate::theme::mono(13.0) } else { crate::theme::sans(15.0) })
            .text_color(p.on_surface)
            .background_color(p.surface_lowest)
            .desired_width(ui.available_width());
        let resp = ui.add_enabled(enabled, edit);
        if let Some(s) = supporting {
            hint(ui, p, s);
        }
        resp.changed()
    })
    .inner
}

pub fn text_field_multiline(
    ui: &mut Ui,
    p: &Palette,
    id: &str,
    value: &mut String,
    label: &str,
    placeholder: &str,
    supporting: Option<&str>,
    rows: usize,
    enabled: bool,
) -> bool {
    ui.push_id(id, |ui| {
        ui.spacing_mut().item_spacing.y = 5.0;
        field_label(ui, p, label);
        let edit = TextEdit::multiline(value)
            .id_salt("edit")
            .hint_text(RichText::new(placeholder).font(mono(13.0)).color(p.on_surface_variant.gamma_multiply(0.75)))
            .margin(Margin::symmetric(12, 10))
            .font(mono(13.0))
            .text_color(p.on_surface)
            .background_color(p.surface_lowest)
            .desired_rows(rows)
            .desired_width(ui.available_width());
        let resp = ui.add_enabled(enabled, edit);
        if let Some(s) = supporting {
            hint(ui, p, s);
        }
        resp.changed()
    })
    .inner
}

pub fn dropdown(
    ui: &mut Ui,
    p: &Palette,
    id: &str,
    label: &str,
    selected_id: &str,
    options: &[(String, String)],
    supporting: Option<&str>,
    enabled: bool,
) -> Option<String> {
    ui.push_id(id, |ui| {
        ui.spacing_mut().item_spacing.y = 5.0;
        field_label(ui, p, label);
        let selected_label = options
            .iter()
            .find(|(id_, _)| id_ == selected_id)
            .map(|(_, text_)| text_.clone())
            .unwrap_or_else(|| selected_id.to_string());
        let mut chosen: Option<String> = None;
        ui.add_enabled_ui(enabled, |ui| {
            ComboBox::from_id_salt("combo")
                .selected_text(text(selected_label.clone(), 14.5, SANS, p.on_surface))
                .width((ui.available_width() - 8.0).max(80.0))
                .show_ui(ui, |ui| {
                    ui.set_min_width((ui.available_width() - 12.0).max(160.0));
                    for (id_, text_) in options {
                        let selected = id_ == selected_id;
                        let row = RichText::new(text_.clone())
                            .font(if selected { sans_bold(14.0) } else { sans(14.0) })
                            .color(p.on_surface);
                        if ui.selectable_label(selected, row).clicked() {
                            chosen = Some(id_.clone());
                        }
                    }
                });
        });
        if let Some(s) = supporting {
            hint(ui, p, s);
        }
        chosen
    })
    .inner
}

pub fn dropdown_enum<T: Copy + PartialEq>(
    ui: &mut Ui,
    p: &Palette,
    id: &str,
    label: &str,
    current: T,
    options: &[(T, String)],
    supporting: Option<&str>,
    enabled: bool,
) -> Option<T> {
    ui.push_id(id, |ui| {
        ui.spacing_mut().item_spacing.y = 5.0;
        field_label(ui, p, label);
        let selected_label = options
            .iter()
            .find(|(v, _)| *v == current)
            .map(|(_, text_)| text_.clone())
            .unwrap_or_default();
        let mut chosen: Option<T> = None;
        ui.add_enabled_ui(enabled, |ui| {
            ComboBox::from_id_salt("combo")
                .selected_text(text(selected_label.clone(), 14.5, SANS, p.on_surface))
                .width((ui.available_width() - 8.0).max(80.0))
                .show_ui(ui, |ui| {
                    ui.set_min_width((ui.available_width() - 12.0).max(160.0));
                    for (value, text_) in options {
                        let selected = *value == current;
                        let row = RichText::new(text_.clone())
                            .font(if selected { sans_bold(14.0) } else { sans(14.0) })
                            .color(p.on_surface);
                        if ui.selectable_label(selected, row).clicked() {
                            chosen = Some(*value);
                        }
                    }
                });
        });
        if let Some(s) = supporting {
            hint(ui, p, s);
        }
        chosen
    })
    .inner
}

pub fn string_options(items: &[(&str, &str)]) -> Vec<(String, String)> {
    items.iter().map(|(a, b)| ((*a).to_string(), (*b).to_string())).collect()
}

pub fn check_row(ui: &mut Ui, p: &Palette, title: &str, subtitle: Option<&str>, checked: bool, enabled: bool) -> bool {
    ui.push_id(("check", title), |ui| {
        let height = if subtitle.is_some() { 64.0 } else { 44.0 };
        let (rect, _) = ui.allocate_exact_size(egui::vec2(ui.available_width(), height), Sense::hover());
        let resp = ui
            .interact(rect, ui.id().with("row"), Sense::click())
            .on_hover_cursor(CursorIcon::PointingHand);
        if resp.hovered() && enabled {
            ui.painter().rect_filled(rect.shrink2(egui::vec2(0.0, 1.0)), 10.0, p.surface_container);
        }
        let title_color = if enabled { p.on_surface } else { p.on_surface_variant };
        let text_rect = Rect::from_min_max(rect.min, egui::pos2(rect.right() - 64.0, rect.bottom()));
        ui.scope_builder(
            UiBuilder::new().max_rect(text_rect).layout(Layout::top_down(Align::LEFT)),
            |ui| {
                ui.add_space(if subtitle.is_some() { 6.0 } else { 10.0 });
                ui.label(text(title, 14.5, SANS, title_color));
                if let Some(s) = subtitle {
                    ui.add(Label::new(text(s, 12.0, SANS, p.on_surface_variant)).wrap());
                }
            },
        );
        let switch_rect = Rect::from_center_size(
            egui::pos2(rect.right() - 28.0, rect.center().y),
            egui::vec2(44.0, 24.0),
        );
        let (bg, knob) = if !enabled {
            (p.surface_highest, p.outline_variant)
        } else if checked {
            (p.primary, p.on_primary)
        } else {
            (p.surface_highest, p.outline)
        };
        ui.painter().rect_filled(switch_rect, 12.0, bg);
        let knob_x = if checked {
            switch_rect.right() - 12.0
        } else {
            switch_rect.left() + 12.0
        };
        ui.painter().circle_filled(egui::pos2(knob_x, switch_rect.center().y), 8.5, knob);
        if resp.has_focus() {
            focus_ring(ui, &resp, rect.shrink2(egui::vec2(0.0, 1.0)), 10.0, p);
        }
        enabled && activate_custom(ui, &resp)
    })
    .inner
}

pub fn slider_f64(
    ui: &mut Ui,
    p: &Palette,
    id: &str,
    label: &str,
    value: &mut f64,
    lo: f64,
    hi: f64,
    value_text: &str,
    supporting: Option<&str>,
) -> bool {
    ui.push_id(id, |ui| {
        ui.horizontal(|ui| {
            ui.label(text(label, 14.5, SANS, p.on_surface));
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                ui.label(text(value_text, 13.0, MONO_BOLD, p.primary));
            });
        });
        let clamped = value.clamp(lo, hi);
        if (clamped - *value).abs() > f64::EPSILON {
            *value = clamped;
        }
        ui.spacing_mut().slider_width = (ui.available_width() - 8.0).max(80.0);
        let resp = ui.add(Slider::new(value, lo..=hi).show_value(false).trailing_fill(true));
        if let Some(s) = supporting {
            hint(ui, p, s);
        }
        resp.changed()
    })
    .inner
}

pub fn slider_i32(
    ui: &mut Ui,
    p: &Palette,
    id: &str,
    label: &str,
    value: &mut i32,
    lo: i32,
    hi: i32,
    value_text: &str,
    supporting: Option<&str>,
) -> bool {
    let mut v = *value as f64;
    let changed = slider_f64(ui, p, id, label, &mut v, lo as f64, hi as f64, value_text, supporting);
    if changed {
        let n = (v.round() as i32).clamp(lo, hi);
        if n != *value {
            *value = n;
            return true;
        }
    }
    false
}

pub fn output_folder_row(studio: &mut Studio, ui: &mut Ui, p: &Palette) {
    let dir = studio.output_dir.clone();
    let is_default = dir == crate::engine::default_output_dir();
    ui.horizontal_top(|ui| {
        let avail = ui.available_width();
        ui.label(icon_text(ICON_FOLDER, 20.0, p.primary));
        let trailing_w = 96.0;
        let text_w = (avail - 28.0 - trailing_w - 16.0).max(120.0);
        ui.allocate_ui_with_layout(egui::vec2(text_w, 0.0), Layout::top_down(Align::Min), |ui| {
            ui.set_width(text_w);
            ui.label(text("Output folder", 12.5, SANS_BOLD, p.on_surface_variant));
            let shown = if dir.trim().is_empty() { "Not set".to_string() } else { dir.clone() };
            ui.add(Label::new(text(shown, 14.0, SANS, p.on_surface)).wrap());
        });
        ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
            if secondary_button(ui, p, "Change", None, true) {
                studio.choose_output_folder();
            }
        });
    });
    if !is_default {
        if quiet_button(ui, p, "Use default folder", None, true, p.primary) {
            studio.reset_output_folder();
        }
    }
}

// ---------------------------------------------------------------- sections and rows

pub fn option_section(
    ui: &mut Ui,
    p: &Palette,
    icon: &str,
    title: &str,
    summary: &str,
    open: &mut bool,
    add: impl FnOnce(&mut Ui),
) {
    Frame::new()
        .fill(p.surface_low)
        .stroke(Stroke::new(1.0_f32, p.outline_variant))
        .corner_radius(16)
        .inner_margin(Margin::same(4))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            let header = ui
                .horizontal(|ui| {
                    ui.add_space(6.0);
                    ui.label(icon_text(icon, 22.0, p.primary));
                    ui.with_layout(Layout::right_to_left(Align::Min), |ui| {
                        ui.add_space(6.0);
                        ui.add_space(6.0);
                        ui.label(icon_text(
                            if *open { ICON_EXPAND_LESS } else { ICON_EXPAND_MORE },
                            22.0,
                            p.on_surface_variant,
                        ));
                        ui.with_layout(Layout::top_down(Align::LEFT), |ui| {
                            ui.add_space(10.0);
                            ui.label(text(title, 16.5, SERIF_BOLD, p.on_surface));
                            ui.add(Label::new(text(summary, 12.5, SANS, p.on_surface_variant)).wrap());
                            ui.add_space(10.0);
                        });
                    });
                })
                .response;
            let rect = header.rect;
            let resp = ui
                .interact(rect, ui.id().with(("section_header", title)), Sense::click())
                .on_hover_cursor(CursorIcon::PointingHand);
            if resp.hovered() {
                ui.painter().rect_stroke(rect.shrink(2.0), 12.0, Stroke::new(1.0_f32, p.outline), egui::StrokeKind::Inside);
            }
            if resp.has_focus() {
                ui.painter().rect_stroke(rect.shrink(2.0), 12.0, Stroke::new(2.0_f32, p.primary), egui::StrokeKind::Inside);
            }
            if activate_custom(ui, &resp) {
                *open = !*open;
            }
            if *open {
                let (line_rect, _) = ui.allocate_exact_size(egui::vec2(ui.available_width(), 9.0), Sense::hover());
                ui.painter().hline(
                    line_rect.x_range().shrink(10.0),
                    line_rect.center().y,
                    Stroke::new(1.0_f32, p.outline_variant),
                );
                Frame::new()
                    .inner_margin(Margin { left: 10, right: 10, top: 2, bottom: 12 })
                    .show(ui, |ui| {
                        ui.set_width(ui.available_width());
                        ui.spacing_mut().item_spacing.y = 12.0;
                        add(ui);
                    });
            }
        });
}

pub fn empty_state(
    ui: &mut Ui,
    p: &Palette,
    icon: &str,
    title: &str,
    body: &str,
    max_width: f32,
    add_actions: impl FnOnce(&mut Ui),
) {
    centered_ui(ui, max_width, |ui| {
        ui.add_space(52.0);
        let (rect, _) = ui.allocate_exact_size(egui::vec2(56.0, 56.0), Sense::hover());
        ui.painter().rect_filled(rect, 16.0, p.primary_container);
        ui.painter().text(rect.center(), Align2::CENTER_CENTER, icon, icon_font(28.0), p.on_primary_container);
        ui.add_space(14.0);
        ui.label(text(title, 23.0, SERIF_BOLD, p.on_surface));
        ui.add_space(4.0);
        ui.add(Label::new(text(body, 14.5, SANS, p.on_surface_variant)).wrap());
        ui.add_space(10.0);
        ui.horizontal_wrapped(|ui| {
            add_actions(ui);
        });
    });
}

pub fn radio_row(ui: &mut Ui, p: &Palette, selected: bool, title: &str, description: &str) -> bool {
    let frame = Frame::new()
        .fill(if selected { p.primary_container } else { Color32::TRANSPARENT })
        .corner_radius(12)
        .inner_margin(Margin::symmetric(10, 8))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.horizontal(|ui| {
                let (rect, _) = ui.allocate_exact_size(egui::vec2(24.0, 24.0), Sense::hover());
                let c = rect.center();
                ui.painter().circle_stroke(
                    c,
                    9.0,
                    Stroke::new(2.0_f32, if selected { p.primary } else { p.on_surface_variant }),
                );
                if selected {
                    ui.painter().circle_filled(c, 5.0, p.primary);
                }
                ui.add_space(6.0);
                ui.vertical(|ui| {
                    ui.label(text(
                        title,
                        15.0,
                        if selected { SANS_BOLD } else { SANS },
                        if selected { p.on_primary_container } else { p.on_surface },
                    ));
                    ui.add(Label::new(text(
                        description,
                        12.5,
                        SANS,
                        if selected { p.on_primary_container } else { p.on_surface_variant },
                    ))
                    .wrap());
                });
            });
        });
    let rect = frame.response.rect;
    let resp = ui
        .interact(rect, ui.id().with(("radio", title)), Sense::click())
        .on_hover_cursor(CursorIcon::PointingHand);
    focus_ring(ui, &resp, rect, 12.0, p);
    activate_custom(ui, &resp)
}

pub fn info_row(ui: &mut Ui, p: &Palette, label: &str, value: &str) {
    ui.horizontal_top(|ui| {
        ui.add_sized(
            egui::vec2(150.0, 22.0),
            Label::new(text(label, 13.0, SANS_BOLD, p.on_surface_variant)),
        );
        ui.add(Label::new(text(value, 14.0, SANS, p.on_surface)).wrap());
    });
}

pub fn half_fields(ui: &mut Ui, mut add: impl FnMut(&mut Ui, bool)) {
    let avail = ui.available_width();
    if should_stack_fields(avail) {
        // Stack fields vertically on narrow screens
        ui.vertical(|ui| {
            ui.spacing_mut().item_spacing.y = 8.0;
            ui.set_width(ui.available_width());
            add(ui, false);
            ui.add_space(8.0);
            ui.set_width(ui.available_width());
            add(ui, true);
        });
    } else {
        // Side-by-side on wider screens
        let w = ((avail - 8.0) * 0.5).max(80.0);
        ui.horizontal_top(|ui| {
            ui.spacing_mut().item_spacing.x = 0.0;
            ui.allocate_ui_with_layout(egui::vec2(w, 0.0), Layout::top_down(Align::Min), |ui| {
                ui.set_width(w);
                add(ui, false);
            });
            ui.add_space(8.0);
            ui.allocate_ui_with_layout(egui::vec2(w, 0.0), Layout::top_down(Align::Min), |ui| {
                ui.set_width(w);
                add(ui, true);
            });
        });
    }
}

pub fn two_pane(
    ui: &mut Ui,
    p: &Palette,
    left_salt: &str,
    right_salt: &str,
    mut add: impl FnMut(&mut Ui, bool),
) {
    let _ = p;
    let avail_w = ui.available_width();
    let avail_h = ui.available_height();
    let (left_w, right_w) = two_pane_widths(avail_w);
    ui.horizontal_top(|ui| {
        ui.spacing_mut().item_spacing.x = 0.0;
        ui.allocate_ui_with_layout(egui::vec2(left_w, avail_h), Layout::top_down(Align::Min), |ui| {
            ScrollArea::vertical()
                .id_salt(left_salt)
                .auto_shrink([false, false])
                .show(ui, |ui| {
                    ui.set_width(left_w);
                    ui.with_layout(Layout::top_down(Align::Min), |ui| {
                        ui.spacing_mut().item_spacing.y = 12.0;
                        add(ui, false);
                        ui.add_space(28.0);
                    });
                });
        });
        ui.add_space(20.0);
        ui.allocate_ui_with_layout(egui::vec2(right_w, avail_h), Layout::top_down(Align::Min), |ui| {
            ScrollArea::vertical()
                .id_salt(right_salt)
                .auto_shrink([false, false])
                .show(ui, |ui| {
                    ui.set_width(right_w);
                    ui.with_layout(Layout::top_down(Align::Min), |ui| {
                        ui.spacing_mut().item_spacing.y = 12.0;
                        add(ui, true);
                        ui.add_space(28.0);
                    });
                });
        });
    });
}

pub fn single_scroll(ui: &mut Ui, scroll_id: &str, add: impl FnOnce(&mut Ui)) {
    ScrollArea::vertical()
        .id_salt(scroll_id)
        .auto_shrink([false, false])
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.with_layout(Layout::top_down(Align::Min), |ui| {
                add(ui);
            });
        });
}

// ---------------------------------------------------------------- command, validation and code blocks

pub fn command_preview_card(ui: &mut Ui, p: &Palette, command: &str, output: Option<&str>, caption: &str) {
    card(ui, p, |ui| {
        ui.horizontal(|ui| {
            ui.label(icon_text(ICON_TERMINAL, 20.0, p.primary));
            ui.label(text("Command preview", 18.5, SERIF_BOLD, p.on_surface));
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                copy_button(ui, p, command, "Copy", p.primary);
            });
        });
        hint(ui, p, caption);
        Frame::new()
            .fill(p.code_container)
            .stroke(Stroke::new(1.0_f32, p.code_border))
            .corner_radius(14)
            .inner_margin(Margin::same(14))
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                ui.add(Label::new(text(command, 12.5, MONO, p.code_content)).wrap());
                if let Some(out) = output {
                    let (rect, _) = ui.allocate_exact_size(egui::vec2(ui.available_width(), 10.0), Sense::hover());
                    ui.painter().hline(rect.x_range(), rect.center().y, Stroke::new(1.0_f32, p.code_border));
                    ui.horizontal(|ui| {
                        ui.label(text("Saves to", 12.0, SANS_BOLD, p.code_muted));
                        ui.add(Label::new(text(out, 11.5, MONO, p.code_content)).wrap());
                    });
                }
            });
    });
}

pub fn validation_card(
    ui: &mut Ui,
    p: &Palette,
    errors: &[String],
    warnings: &[String],
    blocking: Option<&str>,
) {
    let mut all_errors: Vec<String> = Vec::new();
    if let Some(block) = blocking {
        all_errors.push(block.to_string());
    }
    all_errors.extend(errors.iter().cloned());
    let status_title = if !all_errors.is_empty() {
        "Fix before running"
    } else if !warnings.is_empty() {
        "Ready with notes"
    } else {
        "Ready to run"
    };
    card(ui, p, |ui| {
        ui.horizontal(|ui| {
            if all_errors.is_empty() {
                ui.label(icon_text(CHECK, 20.0, p.tertiary));
            } else {
                ui.label(icon_text(ICON_ERROR, 20.0, p.error));
            }
            ui.label(text(status_title, 16.0, SERIF_BOLD, p.on_surface));
        });
        if all_errors.is_empty() && warnings.is_empty() {
            hint(ui, p, "The command preview matches these settings, and the tools it needs are ready.");
        }
        for e in &all_errors {
            validation_line(ui, p, e, true);
        }
        for w in warnings {
            validation_line(ui, p, w, false);
        }
    });
}

fn validation_line(ui: &mut Ui, p: &Palette, message: &str, is_error: bool) {
    let (bg, fg, icon) = if is_error {
        (p.error_container, p.on_error_container, ICON_ERROR)
    } else {
        (p.secondary_container, p.on_secondary_container, ICON_INFO)
    };
    Frame::new()
        .fill(bg)
        .corner_radius(10)
        .inner_margin(Margin::symmetric(10, 9))
        .show(ui, |ui| {
            ui.set_width(ui.available_width());
            ui.horizontal(|ui| {
                ui.label(icon_text(icon, 17.0, fg));
                ui.add(Label::new(text(message, 14.0, SANS, fg)).wrap());
            });
        });
}

pub fn code_block(
    ui: &mut Ui,
    p: &Palette,
    id: &str,
    label: &str,
    code: &str,
    copy_label: &str,
    max_height: Option<f32>,
) {
    ui.push_id(id, |ui| {
        ui.horizontal(|ui| {
            ui.label(text(label, 13.5, SANS_BOLD, p.on_surface_variant));
            ui.with_layout(Layout::right_to_left(Align::Center), |ui| {
                if !code.is_empty() {
                    copy_button(ui, p, code, copy_label, p.code_accent);
                }
            });
        });
        Frame::new()
            .fill(p.code_container)
            .stroke(Stroke::new(1.0_f32, p.code_border))
            .corner_radius(14)
            .inner_margin(Margin::same(14))
            .show(ui, |ui| {
                ui.set_width(ui.available_width());
                let mut area = ScrollArea::vertical().id_salt("code_scroll").auto_shrink([false, true]);
                if let Some(h) = max_height {
                    area = area.max_height(h).stick_to_bottom(true);
                }
                area.show(ui, |ui| {
                    ui.add(Label::new(text(code, 12.0, MONO, p.code_content)).wrap());
                });
            });
    });
}

pub fn centered_ui<R>(
    ui: &mut Ui,
    max_width: f32,
    add: impl FnOnce(&mut Ui) -> R,
) -> R {
    let avail = ui.available_width();
    let target = avail.min(max_width);
    let pad = ((avail - target) * 0.5).max(0.0);
    let height = ui.available_height();
    ui.horizontal_top(|ui| {
        ui.add_space(pad);
        ui.allocate_ui_with_layout(egui::vec2(target, height), Layout::top_down(Align::Min), add)
            .inner
    })
    .inner
}

pub fn progress_bar(ui: &mut Ui, p: &Palette, progress: Option<f32>) {
    let width = ui.available_width();
    let (rect, _) = ui.allocate_exact_size(egui::vec2(width, 8.0), Sense::hover());
    ui.painter().rect_filled(rect, 4.0, p.surface_highest);
    if let Some(value) = progress {
        let v = value.clamp(0.0, 1.0);
        if v > 0.0 {
            let fill = Rect::from_min_size(rect.min, egui::vec2(rect.width() * v, rect.height()));
            ui.painter().rect_filled(fill, 4.0, p.primary);
        }
    } else {
        let time = ui.ctx().input(|i| i.time);
        let phase = (time % 1.4 / 1.4) as f32;
        let bar_w = rect.width() * 0.32;
        let x = rect.left() + (rect.width() - bar_w) * phase;
        let fill = Rect::from_min_size(egui::pos2(x, rect.top()), egui::vec2(bar_w, rect.height()));
        ui.painter().rect_filled(fill, 4.0, p.primary);
    }
}

pub fn filter_digits(raw: &str, max: usize) -> String {
    raw.chars().filter(|c| c.is_ascii_digit()).take(max).collect()
}

pub fn filter_decimal(raw: &str, max: usize) -> String {
    raw.chars().filter(|c| c.is_ascii_digit() || *c == '.').take(max).collect()
}

pub fn take_chars(raw: &str, max: usize) -> String {
    raw.chars().take(max).collect()
}
