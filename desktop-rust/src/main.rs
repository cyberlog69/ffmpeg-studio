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
            .with_icon(eframe::egui::IconData {
                rgba: include_bytes!("../assets/icon_128.rgba").to_vec(),
                width: 128,
                height: 128,
            })
            .with_inner_size([1080.0, 660.0])
            .with_min_inner_size([520.0, 400.0])
            .with_maximized(true),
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
