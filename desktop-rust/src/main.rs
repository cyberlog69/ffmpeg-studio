#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod app;
mod commands;
mod engine;
mod models;
mod theme;
mod ui;

use app::Studio;

fn main() -> eframe::Result {
    let options = eframe::NativeOptions {
        viewport: eframe::egui::ViewportBuilder::default()
            .with_title("FFmpeg Studio")
            .with_app_id("ffmpeg-studio")
            .with_inner_size([1440.0, 900.0])
            .with_min_inner_size([860.0, 620.0]),
        ..Default::default()
    };
    eframe::run_native(
        "FFmpeg Studio",
        options,
        Box::new(|cc| {
            theme::install_fonts(&cc.egui_ctx);
            Ok(Box::new(Studio::new(cc)))
        }),
    )
}

impl eframe::App for Studio {
    fn update(&mut self, ctx: &eframe::egui::Context, _frame: &mut eframe::Frame) {
        self.render(ctx);
        self.persist_if_dirty();
    }
}
