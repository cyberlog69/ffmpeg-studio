use crate::commands::*;
use crate::engine::{self, EngineEvent, EngineResult, ExecContext};
use crate::models::*;
use eframe::egui;
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::Arc;
use std::thread;
use std::time::{Duration, Instant};

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum AppTab { Convert, Download, Jobs, Settings }

impl AppTab {
    pub const ALL: [AppTab; 4] = [AppTab::Convert, AppTab::Download, AppTab::Jobs, AppTab::Settings];
    pub fn label(self) -> &'static str {
        match self { AppTab::Convert => "Convert", AppTab::Download => "Download", AppTab::Jobs => "Jobs", AppTab::Settings => "Settings" }
    }
    pub fn title(self) -> &'static str {
        match self { AppTab::Convert => "Convert files", AppTab::Download => "Download media", AppTab::Jobs => "Job history", AppTab::Settings => "Settings" }
    }
    pub fn subtitle(self) -> &'static str {
        match self {
            AppTab::Convert => "Trim, convert and re-encode with FFmpeg.",
            AppTab::Download => "Fetch formats and save media with yt-dlp.",
            AppTab::Jobs => "Every conversion and download from this session.",
            AppTab::Settings => "Tools, appearance and where finished files land.",
        }
    }
    pub fn icon(self) -> &'static str {
        match self {
            AppTab::Convert => crate::theme::ICON_MOVIE,
            AppTab::Download => crate::theme::ICON_DOWNLOAD,
            AppTab::Jobs => crate::theme::ICON_HISTORY,
            AppTab::Settings => crate::theme::ICON_SETTINGS,
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum JobKind { Ffmpeg, YtDlp }

impl JobKind {
    pub fn label(self) -> &'static str {
        match self { JobKind::Ffmpeg => "Convert", JobKind::YtDlp => "Download" }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum JobStatus { Running, Succeeded, Failed, Cancelled }

impl JobStatus {
    pub fn label(self) -> &'static str {
        match self { JobStatus::Running => "Running", JobStatus::Succeeded => "Done", JobStatus::Failed => "Failed", JobStatus::Cancelled => "Cancelled" }
    }
}

#[derive(Clone, Debug)]
pub struct Job {
    pub id: String,
    pub kind: JobKind,
    pub title: String,
    pub command: String,
    pub status: JobStatus,
    pub progress: Option<f32>,
    pub progress_text: String,
    pub log: Vec<String>,
    pub output_paths: Vec<String>,
    pub error: Option<String>,
    pub started_label: String,
    pub finished_label: Option<String>,
    pub cancel_requested: bool,
}

#[derive(Clone, Debug)]
pub enum InfoState {
    Idle,
    Loading,
    Ready(VideoInfo),
    Error(String),
}

#[derive(Default)]
pub struct Sections {
    pub c_container: bool,
    pub c_video: bool,
    pub c_audio: bool,
    pub c_trim: bool,
    pub c_filters: bool,
    pub c_subtitles: bool,
    pub c_extra: bool,
    pub d_extras: bool,
    pub d_playlist: bool,
    pub d_network: bool,
    pub d_advanced: bool,
}

pub enum Event {
    Log(String, String),
    Progress(String, Option<f32>, String),
    JobDone(String, EngineResult),
    InfoReady(u64, String, VideoInfo),
    InfoError(u64, String, String),
    ProbeDone(String, Option<f64>),
    ToolsFinished(Result<ToolStatus, String>),
    ToolLine(String),
}

#[derive(Serialize, Deserialize, Default)]
struct SavedSettings {
    theme: ThemeMode,
    ffmpeg: FfmpegSpec,
    ytdlp: YtDlpSpec,
    output_dir: String,
}

pub struct Studio {
    pub tab: AppTab,
    pub theme: ThemeMode,
    pub ff: FfmpegSpec,
    pub yt: YtDlpSpec,
    pub tools: ToolStatus,
    pub tool_busy: bool,
    pub tool_message: Option<String>,
    pub tool_error: Option<String>,
    pub input_duration: Option<f64>,
    pub input_probing: bool,
    pub output_dir: String,
    pub info: InfoState,
    pub jobs: Vec<Job>,
    pub expanded_job: Option<String>,
    pub notice: Option<(String, Instant)>,
    pub sections: Sections,
    pub format_filter: usize,
    dirty: bool,
    tx: Sender<Event>,
    rx: Receiver<Event>,
    ctx: ExecContext,
    egui_ctx: egui::Context,
    job_counter: u32,
    lookup_generation: u64,
}

impl Drop for Studio {
    fn drop(&mut self) {
        if self.dirty { self.save(); }
    }
}

fn config_path() -> PathBuf {
    if let Some(appdata) = std::env::var_os("APPDATA") {
        PathBuf::from(appdata).join("FFmpegStudio").join("desktop-settings.json")
    } else if let Some(home) = std::env::var_os("HOME") {
        PathBuf::from(home).join(".config").join("FFmpegStudio").join("desktop-settings.json")
    } else {
        PathBuf::from("desktop-settings.json")
    }
}

impl Studio {
    pub fn new(cc: &eframe::CreationContext<'_>) -> Self {
        let (tx, rx) = mpsc::channel();
        let mut saved = fs::read_to_string(config_path()).ok()
            .and_then(|text| serde_json::from_str::<SavedSettings>(&text).ok())
            .unwrap_or_default();
        let default_dir = engine::default_output_dir();
        if saved.output_dir.trim().is_empty() { saved.output_dir = default_dir; }
        saved.ffmpeg.output_dir = saved.output_dir.clone();
        saved.ytdlp.output_dir = saved.output_dir.clone();
        let start_tab = match std::env::var("FFMPEG_STUDIO_START_TAB").unwrap_or_default().to_ascii_lowercase().as_str() {
            "download" => AppTab::Download,
            "jobs" => AppTab::Jobs,
            "settings" => AppTab::Settings,
            _ => AppTab::Convert,
        };
        let start_theme = match std::env::var("FFMPEG_STUDIO_THEME").unwrap_or_default().to_ascii_lowercase().as_str() {
            "light" => ThemeMode::Light,
            "dark" => ThemeMode::Dark,
            "system" => ThemeMode::System,
            _ => saved.theme,
        };
        let mut studio = Self {
            tab: start_tab,
            theme: start_theme,
            ff: saved.ffmpeg,
            yt: saved.ytdlp,
            tools: ToolStatus { loading: true, can_install: true, ..ToolStatus::default() },
            tool_busy: false,
            tool_message: None,
            tool_error: None,
            input_duration: None,
            input_probing: false,
            output_dir: saved.output_dir,
            info: InfoState::Idle,
            jobs: Vec::new(),
            expanded_job: None,
            notice: None,
            sections: Sections::default(),
            format_filter: 0,
            dirty: false,
            tx,
            rx,
            ctx: ExecContext::new(),
            egui_ctx: cc.egui_ctx.clone(),
            job_counter: 0,
            lookup_generation: 0,
        };
        studio.refresh_tools();
        studio
    }

    fn save(&self) {
        let path = config_path();
        if let Some(parent) = path.parent() { let _ = fs::create_dir_all(parent); }
        let settings = SavedSettings {
            theme: self.theme,
            ffmpeg: self.ff.clone(),
            ytdlp: self.yt.clone(),
            output_dir: self.output_dir.clone(),
        };
        if let Ok(text) = serde_json::to_string_pretty(&settings) {
            let _ = fs::write(path, text);
        }
    }

    pub fn mark_dirty(&mut self) { self.dirty = true; }

    pub fn persist_if_dirty(&mut self) {
        if self.dirty {
            self.save();
            self.dirty = false;
        }
    }

    pub fn notice(&mut self, message: impl Into<String>) {
        self.notice = Some((message.into(), Instant::now() + Duration::from_secs(6)));
    }

    pub fn running_jobs(&self) -> usize {
        self.jobs.iter().filter(|j| j.status == JobStatus::Running).count()
    }

    pub fn select_tab(&mut self, tab: AppTab) { self.tab = tab; }

    pub fn set_theme(&mut self, mode: ThemeMode) {
        self.theme = mode;
        self.dirty = true;
    }

    pub fn cycle_theme(&mut self) {
        let next = match self.theme {
            ThemeMode::System => ThemeMode::Light,
            ThemeMode::Light => ThemeMode::Dark,
            ThemeMode::Dark => ThemeMode::System,
        };
        self.set_theme(next);
    }

    pub fn available_video_codecs(&self) -> Vec<VideoCodecInfo> { VIDEO_CODECS.to_vec() }

    pub fn set_container(&mut self, container_id: &str) {
        let spec = &self.ff;
        let target = container_by_id(container_id);
        let previous = container_by_id(&spec.container);
        let was_restricted = previous.audio_only || previous.gif;
        let mut next = spec.clone();
        next.container = target.id.to_string();

        if target.audio_only {
            if !previous.audio_only {
                next.video_mode = VideoMode::Disable;
                if next.audio_mode == AudioMode::Disable { next.audio_mode = AudioMode::Encode; }
            }
            let allowed = audio_codecs_for(target.id);
            if !allowed.contains(&next.audio_codec.as_str()) {
                next.audio_codec = suggested_audio_codec(target.id).to_string();
            }
            if next.audio_mode == AudioMode::Copy && next.audio_codec != "copy" {
                next.audio_mode = AudioMode::Encode;
            }
        } else if target.gif {
            next.video_mode = VideoMode::Encode;
            next.video_codec = "gif".into();
            next.audio_mode = AudioMode::Disable;
            next.subtitle_mode = SubtitleMode::Disable;
            next.fast_start = false;
            if spec.fps_mode == FpsMode::Keep {
                next.fps_mode = FpsMode::Set;
                next.fps = "15".into();
            }
        } else {
            if was_restricted {
                next.video_mode = VideoMode::Encode;
                next.video_codec = DEFAULT_VIDEO_CODEC.into();
                next.audio_mode = AudioMode::Encode;
                next.audio_codec = "aac".into();
            }
            if next.video_codec == "gif" { next.video_codec = DEFAULT_VIDEO_CODEC.into(); }
            if target.id == "webm" && !["libvpx-vp9", "libvpx", "libaom-av1"].contains(&next.video_codec.as_str()) {
                if next.video_mode == VideoMode::Encode { next.video_codec = "libvpx-vp9".into(); }
            }
            if (target.id == "mp4" || target.id == "mov")
                && !["libx264", "libx265", "h264_nvenc", "hevc_nvenc", "libaom-av1", "libvpx-vp9", "mpeg4"].contains(&next.video_codec.as_str())
                && next.video_mode == VideoMode::Encode
            {
                next.video_codec = "libx264".into();
            }
        }
        self.ff = next;
        self.dirty = true;
    }

    pub fn apply_preset(&mut self, preset: &Preset) {
        self.ff = (preset.apply)(&self.ff);
        self.dirty = true;
    }

    pub fn change_video_codec(&mut self, id: &str) {
        if self.ff.video_codec == id { return; }
        let info = video_codec_by_id(id);
        let current_preset = self.ff.preset.clone();
        self.ff.video_codec = id.to_string();
        self.ff.quality = info.default_quality;
        self.ff.preset = if info.supports_preset {
            if presets_for(id).contains(&current_preset.as_str()) { current_preset } else { default_preset_for(id).to_string() }
        } else { String::new() };
        if !info.supports_tune { self.ff.tune = "none".into(); }
        self.ff.profile = "auto".into();
        self.ff.level = "auto".into();
        self.dirty = true;
    }

    pub fn set_input_path(&mut self, path: &str) {
        let changed = path.trim() != self.ff.input.trim();
        self.ff.input = path.to_string();
        if changed {
            self.input_duration = None;
            self.input_probing = false;
        }
        self.dirty = true;
    }

    pub fn probe_input(&mut self, path: &str) {
        let trimmed = path.trim().to_string();
        if trimmed.is_empty() || self.input_probing { return; }
        self.input_probing = true;
        let tx = self.tx.clone();
        let ctx = self.egui_ctx.clone();
        thread::spawn(move || {
            let duration = engine::probe_duration(&trimmed);
            let _ = tx.send(Event::ProbeDone(trimmed, duration));
            ctx.request_repaint();
        });
    }

    pub fn probe_current_input(&mut self) {
        let path = self.ff.input.trim().to_string();
        self.probe_input(&path);
    }

    pub fn pick_input_file(&mut self) {
        let picked = rfd::FileDialog::new()
            .set_title("Choose a media file")
            .add_filter("Media files", &["mp4", "mkv", "mov", "webm", "avi", "m4v", "mp3", "m4a", "flac", "wav", "ogg", "opus", "aac", "ts", "mts", "gif"])
            .add_filter("All files", &["*"])
            .pick_file();
        if let Some(path) = picked {
            let text = path.to_string_lossy().to_string();
            self.set_input_path(&text);
            self.probe_input(&text);
        }
    }

    pub fn pick_watermark_file(&mut self) {
        let picked = rfd::FileDialog::new()
            .set_title("Choose a watermark image")
            .add_filter("Images", &["png", "jpg", "jpeg", "webp", "bmp"])
            .pick_file();
        if let Some(path) = picked {
            self.ff.watermark_path = path.to_string_lossy().to_string();
            self.dirty = true;
        }
    }

    pub fn pick_cookies_file(&mut self) {
        let picked = rfd::FileDialog::new()
            .set_title("Choose a cookies.txt file")
            .add_filter("Cookies text", &["txt"])
            .add_filter("All files", &["*"])
            .pick_file();
        if let Some(path) = picked {
            self.yt.cookies_file = path.to_string_lossy().to_string();
            self.dirty = true;
        }
    }

    pub fn choose_output_folder(&mut self) {
        let start = engine::resolve_path(&self.output_dir);
        let mut dialog = rfd::FileDialog::new().set_title("Choose output folder");
        if Path::new(&start).is_dir() { dialog = dialog.set_directory(&start); }
        if let Some(dir) = dialog.pick_folder() {
            self.set_output_dir(dir.to_string_lossy().as_ref());
        }
    }

    pub fn set_output_dir(&mut self, dir: &str) {
        let resolved = engine::resolve_path(dir);
        if resolved.trim().is_empty() { return; }
        self.output_dir = resolved.clone();
        self.ff.output_dir = resolved.clone();
        self.yt.output_dir = resolved;
        self.dirty = true;
    }

    pub fn reset_output_folder(&mut self) {
        let dir = engine::default_output_dir();
        self.set_output_dir(&dir);
    }

    pub fn update_yt(&mut self, f: impl FnOnce(&mut YtDlpSpec)) {
        let before_url = self.yt.url.trim().to_string();
        let mut next = self.yt.clone();
        f(&mut next);
        let url_changed = next.url.trim() != before_url;
        if url_changed {
            next.format_id.clear();
            next.format_has_video = false;
            next.format_needs_audio = false;
            self.lookup_generation += 1;
            self.info = InfoState::Idle;
        }
        self.yt = next;
        self.dirty = true;
    }

    pub fn set_download_mode(&mut self, mode: DownloadMode) {
        self.update_yt(|s| {
            s.mode = mode;
            s.format_id.clear();
            s.format_has_video = false;
            s.format_needs_audio = false;
        });
    }

    pub fn select_format(&mut self, format: Option<&VideoFormatInfo>) {
        self.update_yt(|s| {
            s.format_id = format.map(|f| f.id.clone()).unwrap_or_default();
            s.format_has_video = format.map(|f| f.has_video()).unwrap_or(false);
            s.format_needs_audio = format.map(|f| f.needs_audio()).unwrap_or(false);
        });
    }

    pub fn ffmpeg_preview(&self) -> (String, String) {
        let input = engine::resolve_path(&self.ff.input);
        let input = if input.trim().is_empty() { "input".to_string() } else { input };
        let file_name = format!("{}.{}", sanitize_file_name(if self.ff.output_name.trim().is_empty() { "output" } else { &self.ff.output_name }), output_extension(&self.ff));
        let dir = engine::resolve_path(&self.output_dir);
        let dir = if dir.trim().is_empty() { "output".to_string() } else { dir };
        let output = join_path(&dir, &file_name);
        let watermark = if self.ff.watermark_enabled {
            let w = engine::resolve_path(&self.ff.watermark_path);
            Some(if w.trim().is_empty() { "watermark.png".to_string() } else { w })
        } else { None };
        let args = build_ffmpeg_args(&self.ff, &input, &output, watermark.as_deref());
        (ffmpeg_preview(&args), output)
    }

    pub fn ytdlp_preview(&self) -> (String, String) {
        let mut preview = self.yt.clone();
        preview.url = if self.yt.url.trim().is_empty() { "<link>".into() } else { self.yt.url.trim().to_string() };
        let dir = engine::resolve_path(&self.output_dir);
        let display = if dir.trim().is_empty() { "output folder".to_string() } else { dir.clone() };
        preview.output_dir = if dir.trim().is_empty() { "output".into() } else { dir };
        (ytdlp_preview(&build_ytdlp_args(&preview)), display)
    }

    pub fn start_ffmpeg(&mut self) {
        if !self.tools.ffmpeg_ready() { return; }
        if !validate_ffmpeg(&self.ff, "Windows").ok() { return; }
        let input = engine::resolve_path(&self.ff.input);
        let safe_name = sanitize_file_name(&self.ff.output_name);
        let extension = output_extension(&self.ff);
        let file_name = format!("{safe_name}.{extension}");
        let target = match engine::create_output_target("ffmpeg", &self.output_dir, &file_name) {
            Ok(p) => p,
            Err(e) => { self.notice(e); return; }
        };
        let watermark = if self.ff.watermark_enabled { Some(engine::resolve_path(&self.ff.watermark_path)) } else { None };
        let args = build_ffmpeg_args(&self.ff, &input, &target, watermark.as_deref());
        let command = ffmpeg_preview(&args);
        self.job_counter += 1;
        let job_id = format!("job-{}", self.job_counter);
        let source_name = if file_name_name(&input).is_empty() { "input".to_string() } else { file_name_name(&input) };
        let title = format!("{file_name} from {source_name}");
        let duration = self.progress_total_seconds();
        let job = Job {
            id: job_id.clone(), kind: JobKind::Ffmpeg, title, command: command.clone(), status: JobStatus::Running,
            progress: None, progress_text: "Starting...".into(), log: vec![format!("$ {command}")],
            output_paths: vec![], error: None, started_label: engine::clock_label(), finished_label: None, cancel_requested: false,
        };
        self.jobs.insert(0, job);
        self.expanded_job = Some(job_id.clone());
        self.tab = AppTab::Jobs;
        let tx = self.tx.clone();
        let ui_ctx = self.egui_ctx.clone();
        let exec = self.ctx.clone();
        thread::spawn(move || {
            let job_id_ev = job_id.clone();
            let tx_ev = tx.clone();
            let ui_ev = ui_ctx.clone();
            let on_event = Arc::new(move |ev: EngineEvent| {
                match ev {
                    EngineEvent::Line(line) => { let _ = tx_ev.send(Event::Log(job_id_ev.clone(), line)); }
                    EngineEvent::Progress(p, t) => { let _ = tx_ev.send(Event::Progress(job_id_ev.clone(), p, t)); }
                }
                ui_ev.request_repaint();
            });
            let result = engine::execute_ffmpeg(&job_id, &args, duration, on_event, &exec);
            let _ = tx.send(Event::JobDone(job_id, result));
            ui_ctx.request_repaint();
        });
    }

    fn progress_total_seconds(&self) -> Option<f64> {
        if let Some(length) = parse_time_to_seconds(&self.ff.duration) {
            if length > 0.0 { return Some(length); }
        }
        let start = parse_time_to_seconds(&self.ff.start_time).unwrap_or(0.0);
        let source = self.input_duration?;
        let remaining = (source - start).max(0.0);
        if remaining > 0.05 { Some(remaining) } else { None }
    }

    pub fn lookup_info(&mut self) {
        let url = self.yt.url.trim().to_string();
        if url.is_empty() { return; }
        self.lookup_generation += 1;
        let generation = self.lookup_generation;
        self.info = InfoState::Loading;
        let tx = self.tx.clone();
        let ui_ctx = self.egui_ctx.clone();
        thread::spawn(move || {
            match engine::fetch_info(&url) {
                Ok(info) => { let _ = tx.send(Event::InfoReady(generation, url, info)); }
                Err(e) => { let _ = tx.send(Event::InfoError(generation, url, e)); }
            }
            ui_ctx.request_repaint();
        });
    }

    fn host_of(url: &str) -> String {
        let after = url.split("://").nth(1).unwrap_or(url);
        let host = after.split('/').next().unwrap_or(after).split('?').next().unwrap_or(after);
        let s = if host.is_empty() { url } else { host };
        s.chars().take(48).collect()
    }

    pub fn start_ytdlp(&mut self) {
        if !self.tools.yt_dlp_ready() || !self.tools.ffmpeg_ready() { return; }
        if !validate_ytdlp(&self.yt).ok() { return; }
        let target = match engine::create_output_target("ytdlp", &self.output_dir, "") {
            Ok(p) => p,
            Err(e) => { self.notice(e); return; }
        };
        let mut actual = self.yt.clone();
        actual.url = actual.url.trim().to_string();
        actual.output_dir = target;
        let args = build_ytdlp_args(&actual);
        let command = ytdlp_preview(&args);
        self.job_counter += 1;
        let job_id = format!("job-{}", self.job_counter);
        let title = match &self.info {
            InfoState::Ready(info) if !info.title.trim().is_empty() => info.title.clone(),
            _ => format!("Download from {}", Self::host_of(&actual.url)),
        };
        let job = Job {
            id: job_id.clone(), kind: JobKind::YtDlp, title, command: command.clone(), status: JobStatus::Running,
            progress: None, progress_text: "Starting...".into(), log: vec![format!("$ {command}")],
            output_paths: vec![], error: None, started_label: engine::clock_label(), finished_label: None, cancel_requested: false,
        };
        self.jobs.insert(0, job);
        self.expanded_job = Some(job_id.clone());
        self.tab = AppTab::Jobs;
        let tx = self.tx.clone();
        let ui_ctx = self.egui_ctx.clone();
        let exec = self.ctx.clone();
        thread::spawn(move || {
            let job_id_ev = job_id.clone();
            let tx_ev = tx.clone();
            let ui_ev = ui_ctx.clone();
            let on_event = Arc::new(move |ev: EngineEvent| {
                match ev {
                    EngineEvent::Line(line) => { let _ = tx_ev.send(Event::Log(job_id_ev.clone(), line)); }
                    EngineEvent::Progress(p, t) => { let _ = tx_ev.send(Event::Progress(job_id_ev.clone(), p, t)); }
                }
                ui_ev.request_repaint();
            });
            let result = engine::execute_ytdlp(&job_id, &args, on_event, &exec);
            let _ = tx.send(Event::JobDone(job_id, result));
            ui_ctx.request_repaint();
        });
    }

    pub fn cancel_job(&mut self, job_id: &str) {
        let Some(job) = self.jobs.iter_mut().find(|j| j.id == job_id) else { return; };
        if job.status != JobStatus::Running { return; }
        job.cancel_requested = true;
        job.progress_text = "Stopping...".into();
        self.ctx.cancel(job_id);
    }

    pub fn toggle_job(&mut self, job_id: &str) {
        if self.expanded_job.as_deref() == Some(job_id) { self.expanded_job = None; } else { self.expanded_job = Some(job_id.to_string()); }
    }

    pub fn remove_job(&mut self, job_id: &str) {
        self.jobs.retain(|j| j.id != job_id);
        if self.expanded_job.as_deref() == Some(job_id) {
            self.expanded_job = self.jobs.first().map(|j| j.id.clone());
        }
    }

    pub fn clear_finished_jobs(&mut self) {
        self.jobs.retain(|j| j.status == JobStatus::Running);
        if let Some(id) = &self.expanded_job {
            if !self.jobs.iter().any(|j| &j.id == id) {
                self.expanded_job = self.jobs.first().map(|j| j.id.clone());
            }
        }
    }

    fn finish_job(&mut self, job_id: &str, result: EngineResult) {
        let Some(idx) = self.jobs.iter().position(|j| j.id == job_id) else { return; };
        let cancel_requested = self.jobs[idx].cancel_requested;
        let cancelled_by_process = result.error.as_deref() == Some("Cancelled");
        let cancelled = cancel_requested || cancelled_by_process;
        let succeeded = !cancelled && result.exit_code == 0;
        let status = if cancelled { JobStatus::Cancelled } else if succeeded { JobStatus::Succeeded } else { JobStatus::Failed };
        let mut saved: Vec<String> = if succeeded {
            let mut seen = HashSet::new();
            result.saved_paths.into_iter().filter(|p| seen.insert(p.clone())).collect()
        } else { vec![] };
        saved.retain(|p| Path::new(p).exists());
        let error = if status == JobStatus::Failed {
            Some(result.error.clone().filter(|e| !e.trim().is_empty()).unwrap_or_else(|| format!("The process exited with code {}.", result.exit_code)))
        } else { None };
        let job = &mut self.jobs[idx];
        match status {
            JobStatus::Succeeded => {
                if !saved.is_empty() { job.log.push(format!("Saved: {}", saved.join(", "))); }
            }
            JobStatus::Failed => {
                if let Some(err) = &error {
                    if let Some(first) = err.lines().next() { job.log.push(format!("Error: {first}")); }
                }
            }
            JobStatus::Cancelled => job.log.push("Stopped by you.".into()),
            JobStatus::Running => {}
        }
        if job.log.len() > 900 {
            let drain = job.log.len() - 900;
            job.log.drain(0..drain);
        }
        job.status = status;
        if succeeded { job.progress = Some(1.0); }
        job.progress_text = match status {
            JobStatus::Succeeded => "Finished", JobStatus::Cancelled => "Stopped", JobStatus::Failed => "Failed", JobStatus::Running => "Running",
        }.into();
        job.output_paths = if status == JobStatus::Succeeded { saved } else { vec![] };
        job.error = error;
        job.finished_label = Some(engine::clock_label());
    }

    pub fn refresh_tools(&mut self) {
        if self.tool_busy { return; }
        self.tool_error = None;
        self.tools.loading = true;
        self.tools.error = None;
        let tx = self.tx.clone();
        let ui_ctx = self.egui_ctx.clone();
        thread::spawn(move || {
            let result = engine::inspect_tools();
            let _ = tx.send(Event::ToolsFinished(Ok(result)));
            ui_ctx.request_repaint();
        });
    }

    pub fn install_tools(&mut self) {
        if self.tool_busy { return; }
        self.tool_busy = true;
        self.tool_error = None;
        self.tool_message = Some("Preparing download...".into());
        self.tools.loading = true;
        self.tools.error = None;
        let tx = self.tx.clone();
        let ui_ctx = self.egui_ctx.clone();
        thread::spawn(move || {
            let tx_line = tx.clone();
            let ui_line = ui_ctx.clone();
            let result = engine::install_tools(&move |line| {
                let _ = tx_line.send(Event::ToolLine(line));
                ui_line.request_repaint();
            });
            let _ = tx.send(Event::ToolsFinished(result));
            ui_ctx.request_repaint();
        });
    }

    pub fn update_ytdlp(&mut self) {
        if self.tool_busy { return; }
        self.tool_busy = true;
        self.tool_error = None;
        self.tool_message = Some("Downloading the latest yt-dlp...".into());
        self.tools.loading = true;
        self.tools.error = None;
        let tx = self.tx.clone();
        let ui_ctx = self.egui_ctx.clone();
        thread::spawn(move || {
            let tx_line = tx.clone();
            let ui_line = ui_ctx.clone();
            let result = engine::update_ytdlp(&move |line| {
                let _ = tx_line.send(Event::ToolLine(line));
                ui_line.request_repaint();
            });
            let _ = tx.send(Event::ToolsFinished(result));
            ui_ctx.request_repaint();
        });
    }

    pub fn export_copy(&mut self, path: &str) {
        let name = file_name(path);
        if let Some(dest) = rfd::FileDialog::new().set_title("Save a copy").set_file_name(&name).save_file() {
            match fs::copy(path, &dest) {
                Ok(_) => self.notice(format!("Saved a copy as {}.", dest.display())),
                Err(e) => self.notice(format!("Could not save a copy: {e}")),
            }
        }
    }

    pub fn import_cookies_clear(&mut self) {
        self.yt.cookies_file.clear();
        self.dirty = true;
    }

    pub fn handle_events(&mut self, ctx: &egui::Context) {
        if let Some((_, until)) = &self.notice {
            if Instant::now() >= *until { self.notice = None; }
        }
        while let Ok(event) = self.rx.try_recv() {
            match event {
                Event::Log(job_id, line) => {
                    if let Some(job) = self.jobs.iter_mut().find(|j| j.id == job_id) {
                        let text: String = if line.chars().count() > 1500 { format!("{}...", line.chars().take(1500).collect::<String>()) } else { line };
                        job.log.push(text);
                        if job.log.len() > 900 {
                            let drain = job.log.len() - 900;
                            job.log.drain(0..drain);
                        }
                    }
                }
                Event::Progress(job_id, progress, text) => {
                    if let Some(job) = self.jobs.iter_mut().find(|j| j.id == job_id) {
                        if job.status == JobStatus::Running {
                            if let Some(p) = progress { job.progress = Some(p); }
                            job.progress_text = text;
                        }
                    }
                }
                Event::JobDone(job_id, result) => self.finish_job(&job_id, result),
                Event::InfoReady(generation, url, info) => {
                    if generation == self.lookup_generation && self.yt.url.trim() == url {
                        self.info = InfoState::Ready(info);
                        self.yt.format_id.clear();
                        self.yt.format_has_video = false;
                        self.yt.format_needs_audio = false;
                    }
                }
                Event::InfoError(generation, url, message) => {
                    if generation == self.lookup_generation && self.yt.url.trim() == url {
                        let important = message.lines().map(|l| l.trim()).filter(|l| !l.is_empty())
                            .find(|l| l.to_lowercase().contains("error")).map(|s| s.to_string())
                            .unwrap_or_else(|| message.trim().to_string());
                        let text = if important.is_empty() { "yt-dlp could not read this link.".to_string() } else { important };
                        self.info = InfoState::Error(text.chars().take(700).collect());
                    }
                }
                Event::ProbeDone(path, duration) => {
                    if self.ff.input.trim() == path.trim() {
                        self.input_duration = duration.filter(|d| *d > 0.0);
                        self.input_probing = false;
                    }
                }
                Event::ToolLine(line) => {
                    self.tool_message = Some(line.chars().rev().take(180).collect::<Vec<_>>().into_iter().rev().collect());
                }
                Event::ToolsFinished(result) => {
                    self.tool_busy = false;
                    self.tool_message = None;
                    match result {
                        Ok(status) => {
                            self.tools = status;
                            self.tool_error = None;
                        }
                        Err(e) => {
                            self.tool_error = Some(e.clone());
                            self.tools.loading = false;
                            self.tools.error = Some(e);
                            self.tools.can_install = true;
                        }
                    }
                }
            }
        }
        if self.running_jobs() > 0 || self.input_probing || self.tools.loading || self.info_is_loading() {
            ctx.request_repaint_after(Duration::from_millis(120));
        }
        if self.notice.is_some() { ctx.request_repaint_after(Duration::from_millis(250)); }
    }

    pub fn info_is_loading(&self) -> bool { matches!(self.info, InfoState::Loading) }

    pub fn dark_mode(&self, ctx: &egui::Context) -> bool {
        match self.theme {
            ThemeMode::System => ctx.system_theme().map(|t| t == egui::Theme::Dark).unwrap_or(false),
            ThemeMode::Light => false,
            ThemeMode::Dark => true,
        }
    }

    pub fn tool_blocking_message(&self) -> Option<String> {
        if self.tools.loading && self.tools.ffmpeg.is_none() {
            Some("Checking that FFmpeg is available...".into())
        } else if !self.tools.ffmpeg_ready() {
            Some("FFmpeg is not ready. Open Settings to install or repair it.".into())
        } else { None }
    }

    pub fn download_blocking_message(&self) -> Option<String> {
        let t = &self.tools;
        if t.loading && t.yt_dlp.is_none() && t.ffmpeg.is_none() {
            Some("Checking that yt-dlp and FFmpeg are available...".into())
        } else if !t.yt_dlp_ready() && !t.ffmpeg_ready() {
            Some("yt-dlp and FFmpeg are not ready. Open Settings to install or repair them.".into())
        } else if !t.yt_dlp_ready() {
            Some("yt-dlp is not ready. Open Settings to install or repair it.".into())
        } else if !t.ffmpeg_ready() {
            Some("FFmpeg is not ready. yt-dlp uses it to merge streams and convert audio. Open Settings to install it.".into())
        } else { None }
    }
}

fn file_name_name(path: &str) -> String {
    file_name(path)
}
