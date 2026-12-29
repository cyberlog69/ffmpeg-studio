use eframe::egui::{
    self, Color32, CornerRadius, FontData, FontDefinitions, FontFamily, FontId, RichText, Shadow, Stroke, TextStyle, Visuals,
};
use std::sync::Arc;

pub const ICON_FONT: &str = "icons";
pub const SERIF: &str = "serif";
pub const SERIF_BOLD: &str = "serif_bold";
pub const SANS: &str = "sans";
pub const SANS_BOLD: &str = "sans_bold";
pub const MONO: &str = "mono";
pub const MONO_BOLD: &str = "mono_bold";

pub const ICON_MOVIE: &str = "\u{e02c}";
pub const ICON_DOWNLOAD: &str = "\u{f090}";
pub const ICON_HISTORY: &str = "\u{e889}";
pub const ICON_SETTINGS: &str = "\u{e8b8}";
pub const ICON_PLAY: &str = "\u{e037}";
pub const ICON_FOLDER_OPEN: &str = "\u{e2c8}";
pub const ICON_FOLDER_ZIP: &str = "\u{eb2c}";
pub const ICON_GRAPHIC_EQ: &str = "\u{e1b8}";
pub const ICON_CUT: &str = "\u{f08b}";
pub const ICON_TUNE: &str = "\u{e429}";
pub const ICON_SUBTITLES: &str = "\u{e048}";
pub const ICON_TERMINAL: &str = "\u{eb8e}";
pub const ICON_TIMER: &str = "\u{e425}";
pub const ICON_IMAGE: &str = "\u{e3f4}";
pub const ICON_LINK: &str = "\u{e157}";
pub const ICON_SEARCH: &str = "\u{e8b6}";
pub const ICON_REFRESH: &str = "\u{e5d5}";
pub const ICON_DELETE: &str = "\u{e872}";
pub const ICON_STOP: &str = "\u{e047}";
pub const ICON_CHECK_CIRCLE: &str = "\u{e86c}";
pub const ICON_ERROR: &str = "\u{e000}";
pub const ICON_EXPAND_MORE: &str = "\u{e5cf}";
pub const ICON_EXPAND_LESS: &str = "\u{e5ce}";
pub const ICON_BRIGHTNESS_AUTO: &str = "\u{e1ab}";
pub const ICON_LIGHT_MODE: &str = "\u{e518}";
pub const ICON_DARK_MODE: &str = "\u{e51c}";
pub const ICON_PALETTE: &str = "\u{e40a}";
pub const ICON_BUILD: &str = "\u{e869}";
pub const ICON_MEMORY: &str = "\u{e322}";
pub const ICON_SAVE_ALT: &str = "\u{e171}";
pub const ICON_LIST_ALT: &str = "\u{e0ee}";
pub const ICON_CLOUD_DOWNLOAD: &str = "\u{e2c0}";
pub const ICON_INFO: &str = "\u{e88e}";
pub const ICON_COOKIE: &str = "\u{eaac}";
pub const ICON_RADIO_UNCHECKED: &str = "\u{e836}";
pub const ICON_FOLDER: &str = "\u{e2c7}";
pub const ICON_MOVIE_FILTER: &str = "\u{e43a}";
pub const ICON_CALL_MERGE: &str = "\u{e0b3}";
pub const ICON_CALL_SPLIT: &str = "\u{e0b4}";

#[derive(Clone, Copy)]
pub struct Palette {
    pub dark: bool,
    pub primary: Color32,
    pub on_primary: Color32,
    pub primary_container: Color32,
    pub on_primary_container: Color32,
    #[allow(dead_code)]
    pub secondary: Color32,
    pub secondary_container: Color32,
    pub on_secondary_container: Color32,
    pub tertiary: Color32,
    pub tertiary_container: Color32,
    pub on_tertiary_container: Color32,
    pub background: Color32,
    pub on_surface: Color32,
    pub on_surface_variant: Color32,
    pub error: Color32,
    pub error_container: Color32,
    pub on_error_container: Color32,
    pub outline: Color32,
    pub outline_variant: Color32,
    pub surface_lowest: Color32,
    pub surface_low: Color32,
    pub surface_container: Color32,
    pub surface_high: Color32,
    pub surface_highest: Color32,
    pub code_container: Color32,
    pub code_content: Color32,
    pub code_muted: Color32,
    pub code_accent: Color32,
    pub code_border: Color32,
}

const fn c(hex: u32) -> Color32 {
    Color32::from_rgb(((hex >> 16) & 0xff) as u8, ((hex >> 8) & 0xff) as u8, (hex & 0xff) as u8)
}

pub const LIGHT: Palette = Palette {
    dark: false,
    primary: c(0x8A4B1E), on_primary: c(0xFFFFFF), primary_container: c(0xFFDCC4), on_primary_container: c(0x3B1A05),
    secondary: c(0x6B5748), secondary_container: c(0xF3DED0), on_secondary_container: c(0x2A1B10),
    tertiary: c(0x3F5F4B), tertiary_container: c(0xC2E8CC), on_tertiary_container: c(0x0B2A17),
    background: c(0xFBF5EA), on_surface: c(0x251A12), on_surface_variant: c(0x4D443C),
    error: c(0xB3261E), error_container: c(0xFFDAD6), on_error_container: c(0x410002),
    outline: c(0x857567), outline_variant: c(0xD8C8B9),
    surface_lowest: c(0xFFFFFF), surface_low: c(0xF8F0E5), surface_container: c(0xF2E9DD),
    surface_high: c(0xECE2D5), surface_highest: c(0xE6DBCE),
    code_container: c(0x2A2019), code_content: c(0xF7EBDD), code_muted: c(0xD8C5B3),
    code_accent: c(0xFFB688), code_border: c(0x4A3D35),
};

pub const DARK: Palette = Palette {
    dark: true,
    primary: c(0xFFB688), on_primary: c(0x4E2608), primary_container: c(0x6E3A15), on_primary_container: c(0xFFDCC4),
    secondary: c(0xDCC3B1), secondary_container: c(0x574434), on_secondary_container: c(0xF8E2D2),
    tertiary: c(0xA7CCB1), tertiary_container: c(0x2A4C3A), on_tertiary_container: c(0xC3E9CE),
    background: c(0x1B130E), on_surface: c(0xEFE0D3), on_surface_variant: c(0xD1C3B7),
    error: c(0xFFB4AB), error_container: c(0x93000A), on_error_container: c(0xFFDAD6),
    outline: c(0x9A8B7E), outline_variant: c(0x4A3D35),
    surface_lowest: c(0x150E0A), surface_low: c(0x241B15), surface_container: c(0x291F19),
    surface_high: c(0x342922), surface_highest: c(0x3F342C),
    code_container: c(0x120C08), code_content: c(0xF2E4D7), code_muted: c(0xC9B7A6),
    code_accent: c(0xFFB688), code_border: c(0x3E322B),
};

fn load_font(path: &str) -> Option<Vec<u8>> {
    std::fs::read(path).ok()
}

fn first_existing(paths: &[&str]) -> Option<Vec<u8>> {
    for p in paths {
        if let Some(data) = load_font(p) {
            if !data.is_empty() { return Some(data); }
        }
    }
    None
}

fn add_family_font(fonts: &mut FontDefinitions, key: &str, candidates: &[String], family: &str, fallback: &str) {
    let mut has_custom = false;
    if let Some(data) = first_existing(&candidates.iter().map(|s| s.as_str()).collect::<Vec<_>>()) {
        fonts.font_data.insert(key.to_string(), Arc::new(FontData::from_owned(data)));
        has_custom = true;
    }
    let list = fonts.families.entry(FontFamily::Name(family.into())).or_default();
    if has_custom {
        list.push(key.to_string());
    }
    if !list.iter().any(|f| f == fallback) {
        list.push(fallback.to_string());
    }
}

pub fn install_fonts(ctx: &egui::Context) {
    let mut fonts = FontDefinitions::default();
    let windir = std::env::var("WINDIR").unwrap_or_else(|_| "C:\\Windows".into());
    let f = |names: &[&str]| names.iter().map(|n| format!("{windir}\\Fonts\\{n}")).collect::<Vec<_>>();

    add_family_font(&mut fonts, "georgia", &f(&["georgia.ttf", "times.ttf"]), SERIF, "Ubuntu-Light");
    add_family_font(&mut fonts, "georgia_bold", &f(&["georgiab.ttf", "georgia.ttf", "timesbd.ttf"]), SERIF_BOLD, "Ubuntu-Light");
    add_family_font(&mut fonts, "segoe", &f(&["segoeui.ttf", "arial.ttf"]), SANS, "Ubuntu-Light");
    add_family_font(&mut fonts, "segoe_bold", &f(&["segoeuib.ttf", "seguisb.ttf", "arialbd.ttf"]), SANS_BOLD, "Ubuntu-Light");
    add_family_font(&mut fonts, "consolas", &f(&["consola.ttf", "cour.ttf"]), MONO, "Hack");
    add_family_font(&mut fonts, "consolas_bold", &f(&["consolab.ttf", "consola.ttf", "courbd.ttf"]), MONO_BOLD, "Hack");

    fonts.font_data.insert("material_icons_round".into(), Arc::new(FontData::from_static(include_bytes!("../assets/MaterialIconsRound-Regular.otf"))));
    fonts.families.insert(FontFamily::Name(ICON_FONT.into()), vec!["material_icons_round".into()]);
    for family in [SERIF, SERIF_BOLD, SANS, SANS_BOLD, MONO, MONO_BOLD] {
        let list = fonts.families.entry(FontFamily::Name(family.into())).or_default();
        if !list.iter().any(|f| f == "material_icons_round") {
            list.push("material_icons_round".into());
        }
    }
    for family in [FontFamily::Proportional, FontFamily::Monospace] {
        let list = fonts.families.entry(family).or_default();
        if !list.iter().any(|f| f == "material_icons_round") {
            list.push("material_icons_round".into());
        }
    }

    ctx.set_fonts(fonts);
}

pub fn font(size: f32, family: &str) -> FontId {
    FontId::new(size, FontFamily::Name(family.into()))
}

pub fn serif(size: f32) -> FontId { font(size, SERIF_BOLD) }
pub fn sans(size: f32) -> FontId { font(size, SANS) }
pub fn sans_bold(size: f32) -> FontId { font(size, SANS_BOLD) }
pub fn mono(size: f32) -> FontId { font(size, MONO) }
pub fn icon_font(size: f32) -> FontId { font(size, ICON_FONT) }

pub fn text(text: impl Into<String>, size: f32, family: &str, color: Color32) -> RichText {
    RichText::new(text.into()).font(font(size, family)).color(color)
}

pub fn icon_text(icon: &str, size: f32, color: Color32) -> RichText {
    RichText::new(icon).font(icon_font(size)).color(color)
}

pub fn apply(ctx: &egui::Context, p: &Palette) {
    let mut v = if p.dark { Visuals::dark() } else { Visuals::light() };
    v.dark_mode = p.dark;
    v.panel_fill = p.background;
    v.window_fill = p.surface_low;
    v.extreme_bg_color = p.surface_lowest;
    v.faint_bg_color = p.surface_container;
    v.override_text_color = Some(p.on_surface);
    v.hyperlink_color = p.primary;
    v.warn_fg_color = p.error;
    v.error_fg_color = p.error;
    v.window_stroke = Stroke::new(1.0_f32, p.outline_variant);
    v.window_corner_radius = CornerRadius::same(12);
    v.menu_corner_radius = CornerRadius::same(10);
    v.popup_shadow = Shadow::NONE;
    v.window_shadow = Shadow::NONE;
    v.selection.bg_fill = p.primary_container;
    v.selection.stroke = Stroke::new(1.0_f32, p.primary);

    v.widgets.noninteractive.bg_fill = p.surface_low;
    v.widgets.noninteractive.weak_bg_fill = p.surface_low;
    v.widgets.noninteractive.bg_stroke = Stroke::new(1.0_f32, p.outline_variant);
    v.widgets.noninteractive.fg_stroke = Stroke::new(1.0_f32, p.on_surface);
    v.widgets.noninteractive.corner_radius = CornerRadius::same(10);

    v.widgets.inactive.bg_fill = p.surface_lowest;
    v.widgets.inactive.weak_bg_fill = p.surface_lowest;
    v.widgets.inactive.bg_stroke = Stroke::new(1.0_f32, p.outline_variant);
    v.widgets.inactive.fg_stroke = Stroke::new(1.0_f32, p.on_surface_variant);
    v.widgets.inactive.corner_radius = CornerRadius::same(10);
    v.widgets.inactive.expansion = 0.0;

    v.widgets.hovered.bg_fill = p.surface_high;
    v.widgets.hovered.weak_bg_fill = p.surface_high;
    v.widgets.hovered.bg_stroke = Stroke::new(1.0_f32, p.primary);
    v.widgets.hovered.fg_stroke = Stroke::new(1.0_f32, p.on_surface);
    v.widgets.hovered.corner_radius = CornerRadius::same(10);
    v.widgets.hovered.expansion = 0.0;

    v.widgets.active.bg_fill = p.primary_container;
    v.widgets.active.weak_bg_fill = p.primary_container;
    v.widgets.active.bg_stroke = Stroke::new(1.0_f32, p.primary);
    v.widgets.active.fg_stroke = Stroke::new(1.0_f32, p.primary);
    v.widgets.active.corner_radius = CornerRadius::same(10);
    v.widgets.active.expansion = 0.0;

    v.widgets.open.bg_fill = p.surface_high;
    v.widgets.open.weak_bg_fill = p.surface_high;
    v.widgets.open.bg_stroke = Stroke::new(1.0_f32, p.primary);
    v.widgets.open.fg_stroke = Stroke::new(1.0_f32, p.on_surface);
    v.widgets.open.corner_radius = CornerRadius::same(10);

    let mut style = (*ctx.style()).clone();
    style.visuals = v;
    style.spacing.item_spacing = egui::vec2(8.0, 8.0);
    style.spacing.button_padding = egui::vec2(12.0, 8.0);
    style.spacing.interact_size = egui::vec2(40.0, 34.0);
    style.spacing.scroll.bar_width = 8.0;
    style.spacing.scroll.floating = false;
    style.text_styles.insert(TextStyle::Body, sans(14.0));
    style.text_styles.insert(TextStyle::Button, sans_bold(14.0));
    style.text_styles.insert(TextStyle::Small, sans(12.0));
    style.text_styles.insert(TextStyle::Heading, serif(27.0));
    style.text_styles.insert(TextStyle::Monospace, mono(12.5));
    ctx.set_style(style);
    let key = egui::Id::new("ffmpeg-studio-titlebar-theme");
    let last: Option<bool> = ctx.data_mut(|d| d.get_temp(key));
    if last != Some(p.dark) {
        ctx.data_mut(|d| d.insert_temp(key, p.dark));
        ctx.send_viewport_cmd(egui::ViewportCommand::SetTheme(if p.dark {
            egui::SystemTheme::Dark
        } else {
            egui::SystemTheme::Light
        }));
    }
}
