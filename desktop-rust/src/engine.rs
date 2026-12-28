use crate::commands::*;
use crate::models::*;
use std::collections::{HashMap, HashSet, VecDeque};
use std::env;
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::{Arc, Mutex};
use std::thread;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

#[cfg(windows)]
use std::os::windows::process::CommandExt;
#[cfg(windows)]
const CREATE_NO_WINDOW: u32 = 0x08000000;

pub fn hide_console(cmd: &mut Command) {
    #[cfg(windows)]
    {
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    #[cfg(not(windows))]
    {
        let _ = cmd;
    }
}

pub fn exe_name(name: &str) -> String {
    if cfg!(windows) { format!("{name}.exe") } else { name.to_string() }
}

pub fn home_dir() -> PathBuf {
    env::var_os("USERPROFILE").or_else(|| env::var_os("HOME")).map(PathBuf::from).unwrap_or_else(|| PathBuf::from("."))
}

pub fn default_output_dir() -> String {
    home_dir().join("Videos").join("FFmpegStudio").to_string_lossy().to_string()
}

pub fn resolve_path(display: &str) -> String {
    let mut value = display.trim().trim_matches('"').trim().to_string();
    if value == "~" {
        value = home_dir().to_string_lossy().to_string();
    } else if value.starts_with("~/") || value.starts_with("~\\") {
        value = home_dir().join(&value[2..]).to_string_lossy().to_string();
    }
    value
}

fn local_tools_dir() -> PathBuf {
    match env::var_os("LOCALAPPDATA") {
        Some(v) if !v.is_empty() => PathBuf::from(v).join("FFmpegStudio").join("tools"),
        _ => home_dir().join(".local").join("share").join("FFmpegStudio").join("tools"),
    }
}

pub fn tools_dirs() -> Vec<PathBuf> {
    let mut dirs = Vec::new();
    if let Ok(v) = env::var("FFMPEG_STUDIO_TOOLS_DIR") {
        if !v.trim().is_empty() { dirs.push(PathBuf::from(v)); }
    }
    if let Ok(v) = env::var("FFMPEG_STUDIO_ROOT") {
        if !v.trim().is_empty() { dirs.push(PathBuf::from(v).join("tools").join("bin")); }
    }
    if let Ok(cwd) = env::current_dir() {
        dirs.push(cwd.join("tools").join("bin"));
        if let Some(parent) = cwd.parent() {
            dirs.push(parent.join("tools").join("bin"));
        }
    }
    if let Ok(exe) = env::current_exe() {
        if let Some(dir) = exe.parent() {
            dirs.push(dir.join("tools").join("bin"));
        }
    }
    dirs.push(local_tools_dir());
    let mut seen = HashSet::new();
    dirs.retain(|d| seen.insert(d.to_string_lossy().to_lowercase()));
    dirs
}

pub fn install_dir() -> PathBuf {
    if let Ok(v) = env::var("FFMPEG_STUDIO_TOOLS_DIR") {
        if !v.trim().is_empty() { return PathBuf::from(v); }
    }
    local_tools_dir()
}

pub fn find_tool(name: &str) -> Option<PathBuf> {
    let exe = exe_name(name);
    for dir in tools_dirs() {
        let candidate = dir.join(&exe);
        if candidate.is_file() { return Some(candidate); }
    }
    if let Ok(path) = env::var("PATH") {
        for part in env::split_paths(&path) {
            let candidate = part.join(&exe);
            if candidate.is_file() { return Some(candidate); }
        }
    }
    None
}

fn is_inside_tools_dir(file: &Path) -> bool {
    let file_lower = file.to_string_lossy().to_lowercase();
    tools_dirs().iter().any(|d| file_lower.starts_with(&d.to_string_lossy().to_lowercase()))
}

pub fn version_of(exe: &Path, args: &[&str]) -> String {
    match run_capture(exe, args, 20) {
        Ok(capture) if capture.code == 0 || !capture.stdout.trim().is_empty() => {
            capture.stdout.lines().map(|l| l.trim()).find(|l| !l.is_empty()).unwrap_or("version unknown").chars().take(140).collect()
        }
        Ok(_) => "version unknown".into(),
        Err(err) if err.contains("timed out") => "version check timed out".into(),
        Err(_) => "version check failed".into(),
    }
}

pub fn inspect_tools() -> ToolStatus {
    let ffmpeg = find_tool("ffmpeg");
    let ffprobe = find_tool("ffprobe");
    let yt_dlp = find_tool("yt-dlp");
    let ffmpeg_info = ffmpeg.as_ref().map(|p| ToolInfo { path: p.to_string_lossy().to_string(), version: version_of(p, &["-version"]) });
    let ffprobe_info = ffprobe.as_ref().map(|p| ToolInfo { path: p.to_string_lossy().to_string(), version: version_of(p, &["-version"]) });
    let yt_info = yt_dlp.as_ref().map(|p| ToolInfo { path: p.to_string_lossy().to_string(), version: version_of(p, &["--version"]) });
    ToolStatus {
        ffmpeg: ffmpeg_info,
        ffprobe: ffprobe_info,
        yt_dlp: yt_info,
        loading: false,
        error: None,
        can_install: true,
    }
}

pub struct CaptureResult {
    pub code: i32,
    pub stdout: String,
    #[allow(dead_code)]
    pub stderr: String,
}

pub fn run_capture(exe: &Path, args: &[&str], timeout_secs: u64) -> Result<CaptureResult, String> {
    let mut cmd = Command::new(exe);
    cmd.args(args).stdin(Stdio::null()).stdout(Stdio::piped()).stderr(Stdio::piped());
    hide_console(&mut cmd);
    let mut child = cmd.spawn().map_err(|e| format!("Could not start {}: {e}", exe.display()))?;
    let mut out = child.stdout.take();
    let mut err = child.stderr.take();
    let out_thread = thread::spawn(move || {
        let mut buf = String::new();
        if let Some(mut o) = out.take() { let mut bytes = Vec::new(); let _ = o.read_to_end(&mut bytes); buf = String::from_utf8_lossy(&bytes).to_string(); }
        buf
    });
    let err_thread = thread::spawn(move || {
        let mut buf = String::new();
        if let Some(mut e) = err.take() { let mut bytes = Vec::new(); let _ = e.read_to_end(&mut bytes); buf = String::from_utf8_lossy(&bytes).to_string(); }
        buf
    });
    let start = std::time::Instant::now();
    let status = loop {
        match child.try_wait() {
            Ok(Some(status)) => break status,
            Ok(None) => {
                if start.elapsed() > Duration::from_secs(timeout_secs) {
                    let _ = child.kill();
                    let _ = child.wait();
                    return Err("timed out".into());
                }
                thread::sleep(Duration::from_millis(25));
            }
            Err(e) => return Err(format!("Could not wait for process: {e}")),
        }
    };
    let stdout = out_thread.join().unwrap_or_default();
    let stderr = err_thread.join().unwrap_or_default();
    Ok(CaptureResult { code: status.code().unwrap_or(-1), stdout, stderr })
}

pub fn probe_duration(path: &str) -> Option<f64> {
    let ffprobe = find_tool("ffprobe")?;
    let path_owned = path.to_string();
    let result = run_capture(&ffprobe, &["-v", "error", "-show_entries", "format=duration", "-of", "default=noprint_wrappers=1:nokey=1", &path_owned], 15).ok()?;
    result.stdout.lines().map(|l| l.trim()).find_map(|l| l.parse::<f64>().ok()).filter(|v| *v > 0.0)
}

fn readable_error(stderr: &str, fallback: &str) -> String {
    let lines: Vec<&str> = stderr.lines().map(|l| l.trim()).filter(|l| !l.is_empty()).collect();
    if lines.is_empty() { return fallback.to_string(); }
    let error = lines.iter().find(|l| l.to_lowercase().contains("error")).copied();
    let text = match error {
        Some(e) => e.to_string(),
        None => lines[lines.len().saturating_sub(5)..].join("\n"),
    };
    text.chars().take(900).collect()
}

pub fn fetch_info(url: &str) -> Result<VideoInfo, String> {
    let ytdlp = find_tool("yt-dlp").ok_or_else(|| "yt-dlp is not installed. Open Settings to install it.".to_string())?;
    let mut cmd = Command::new(&ytdlp);
    cmd.args(["--dump-single-json", "--skip-download", "--no-playlist", url])
        .env("PYTHONIOENCODING", "utf-8").env("PYTHONUTF8", "1")
        .stdin(Stdio::null()).stdout(Stdio::piped()).stderr(Stdio::piped());
    hide_console(&mut cmd);
    let mut child = cmd.spawn().map_err(|e| format!("Could not start yt-dlp at {}: {e}", ytdlp.display()))?;
    let mut out = child.stdout.take();
    let mut err = child.stderr.take();
    let out_thread = thread::spawn(move || {
        let mut bytes = Vec::new();
        if let Some(mut o) = out.take() { let _ = o.read_to_end(&mut bytes); }
        String::from_utf8_lossy(&bytes).to_string()
    });
    let err_thread = thread::spawn(move || {
        let mut bytes = Vec::new();
        if let Some(mut e) = err.take() { let _ = e.read_to_end(&mut bytes); }
        String::from_utf8_lossy(&bytes).to_string()
    });
    let start = std::time::Instant::now();
    let status = loop {
        match child.try_wait() {
            Ok(Some(status)) => break status,
            Ok(None) => {
                if start.elapsed() > Duration::from_secs(90) {
                    let _ = child.kill();
                    let _ = child.wait();
                    return Err("yt-dlp took too long to read this link.".into());
                }
                thread::sleep(Duration::from_millis(30));
            }
            Err(e) => return Err(format!("Could not wait for yt-dlp: {e}")),
        }
    };
    let stdout = out_thread.join().unwrap_or_default();
    let stderr = err_thread.join().unwrap_or_default();
    if status.code().unwrap_or(-1) != 0 {
        return Err(readable_error(&stderr, "yt-dlp could not read this link."));
    }
    if stdout.trim().is_empty() {
        return Err("yt-dlp did not return any media information for this link.".into());
    }
    parse_lookup_json(&stdout)
}

#[derive(Clone)]
pub enum EngineEvent {
    Line(String),
    Progress(Option<f32>, String),
}

#[derive(Clone, Default)]
pub struct ExecContext {
    pub pids: Arc<Mutex<HashMap<String, u32>>>,
    pub cancelled: Arc<Mutex<HashSet<String>>>,
}

impl ExecContext {
    pub fn new() -> Self { Self::default() }

    pub fn cancel(&self, job_id: &str) -> bool {
        let pid = self.pids.lock().unwrap().get(job_id).copied();
        self.cancelled.lock().unwrap().insert(job_id.to_string());
        if let Some(pid) = pid {
            #[cfg(windows)]
            {
                let mut cmd = Command::new("taskkill");
                cmd.args(["/PID", &pid.to_string(), "/T", "/F"]);
                hide_console(&mut cmd);
                let _ = cmd.output();
            }
            #[cfg(not(windows))]
            {
                let mut cmd = Command::new("kill");
                cmd.args(["-9", &pid.to_string()]);
                let _ = cmd.output();
            }
            true
        } else {
            false
        }
    }
}

#[derive(Clone, Debug, Default)]
pub struct EngineResult {
    pub exit_code: i32,
    pub saved_paths: Vec<String>,
    pub error: Option<String>,
}

impl EngineResult {
    fn error(message: impl Into<String>) -> Self {
        Self { exit_code: -1, saved_paths: vec![], error: Some(message.into()) }
    }
}

struct Tail {
    lines: VecDeque<String>,
    limit: usize,
}

impl Tail {
    fn new(limit: usize) -> Self { Self { lines: VecDeque::new(), limit } }
    fn push(&mut self, line: &str) {
        if line.trim().is_empty() { return; }
        self.lines.push_back(line.to_string());
        while self.lines.len() > self.limit { self.lines.pop_front(); }
    }
    fn last(&self, n: usize) -> Vec<String> {
        let skip = self.lines.len().saturating_sub(n);
        self.lines.iter().skip(skip).cloned().collect()
    }
}

fn reader_loop<R: Read + Send + 'static>(mut reader: R, mut acc: LineAccumulator) {
    let mut buf = [0u8; 2048];
    loop {
        match reader.read(&mut buf) {
            Ok(0) | Err(_) => break,
            Ok(n) => {
                let text = String::from_utf8_lossy(&buf[..n]);
                acc.feed(&text);
            }
        }
    }
    acc.finish();
}

fn path_exists(path: &str) -> bool { Path::new(path).is_file() }

pub fn execute_ffmpeg(
    job_id: &str,
    args: &[String],
    duration_seconds: Option<f64>,
    on_event: Arc<dyn Fn(EngineEvent) + Send + Sync>,
    ctx: &ExecContext,
) -> EngineResult {
    let ffmpeg = match find_tool("ffmpeg") {
        Some(p) => p,
        None => return EngineResult::error("FFmpeg is not installed. Open Settings to install it."),
    };
    let mut cmd = Command::new(&ffmpeg);
    cmd.args(args).env("AV_LOG_FORCE_NOCOLOR", "1").stdin(Stdio::null()).stdout(Stdio::piped()).stderr(Stdio::piped());
    hide_console(&mut cmd);
    let mut child = match cmd.spawn() {
        Ok(c) => c,
        Err(e) => return EngineResult::error(format!("Could not start FFmpeg at {}: {e}", ffmpeg.display())),
    };
    ctx.cancelled.lock().unwrap().remove(job_id);
    if let Some(pid) = child.id().checked_sub(0) {
        ctx.pids.lock().unwrap().insert(job_id.to_string(), pid);
    }
    let tail = Arc::new(Mutex::new(Tail::new(8)));
    let stdout = child.stdout.take();
    let stderr = child.stderr.take();

    let ev_out = on_event.clone();
    let tail_out = tail.clone();
    let out_thread = thread::spawn(move || {
        let ev = ev_out.clone();
        let mut acc = LineAccumulator::new(move |line| {
            if !(line.contains("frame=") && line.contains("time=")) {
                tail_out.lock().unwrap().push(&line);
            }
            ev(EngineEvent::Line(line));
        });
        if let Some(o) = stdout { reader_loop(o, acc); } else { acc.finish(); }
    });
    let ev_err = on_event.clone();
    let tail_err = tail.clone();
    let err_thread = thread::spawn(move || {
        let ev = ev_err.clone();
        let mut acc = LineAccumulator::new(move |line| {
            if !(line.contains("frame=") && line.contains("time=")) {
                tail_err.lock().unwrap().push(&line);
            }
            if let Some((p, t)) = parse_ffmpeg_progress(&line, duration_seconds) {
                ev(EngineEvent::Progress(p, t));
            }
            ev(EngineEvent::Line(line));
        });
        if let Some(e) = stderr { reader_loop(e, acc); } else { acc.finish(); }
    });

    let status = loop {
        match child.try_wait() {
            Ok(Some(status)) => break status,
            Ok(None) => {
                if ctx.cancelled.lock().unwrap().contains(job_id) {
                    let _ = child.kill();
                    let _ = child.wait();
                    // Give the kill a moment to settle.
                    break std::process::ExitStatus::default();
                }
                thread::sleep(Duration::from_millis(30));
            }
            Err(_) => break std::process::ExitStatus::default(),
        }
    };
    let _ = out_thread.join();
    let _ = err_thread.join();
    ctx.pids.lock().unwrap().remove(job_id);
    let was_cancelled = ctx.cancelled.lock().unwrap().remove(job_id);
    if was_cancelled {
        return EngineResult::error("Cancelled");
    }
    let code = status.code().unwrap_or(-1);
    if code == 0 {
        EngineResult { exit_code: 0, saved_paths: args.last().map(|s| vec![s.clone()]).unwrap_or_default(), error: None }
    } else {
        let lines = tail.lock().unwrap().last(6).join("\n");
        let message = if lines.trim().is_empty() { format!("FFmpeg exited with code {code}.") } else { lines };
        EngineResult { exit_code: code, saved_paths: vec![], error: Some(message) }
    }
}

pub fn execute_ytdlp(
    job_id: &str,
    args: &[String],
    on_event: Arc<dyn Fn(EngineEvent) + Send + Sync>,
    ctx: &ExecContext,
) -> EngineResult {
    let ytdlp = match find_tool("yt-dlp") {
        Some(p) => p,
        None => return EngineResult::error("yt-dlp is not installed. Open Settings to install it."),
    };
    let mut cmd = Command::new(&ytdlp);
    cmd.args(args).env("PYTHONIOENCODING", "utf-8").env("PYTHONUTF8", "1")
        .stdin(Stdio::null()).stdout(Stdio::piped()).stderr(Stdio::piped());
    hide_console(&mut cmd);
    let mut child = match cmd.spawn() {
        Ok(c) => c,
        Err(e) => return EngineResult::error(format!("Could not start yt-dlp at {}: {e}", ytdlp.display())),
    };
    ctx.cancelled.lock().unwrap().remove(job_id);
    let pid = child.id();
    ctx.pids.lock().unwrap().insert(job_id.to_string(), pid);
    let tail = Arc::new(Mutex::new(Tail::new(10)));
    let tracker = Arc::new(Mutex::new(YtDlpOutputTracker::new()));
    let stdout = child.stdout.take();
    let stderr = child.stderr.take();

    let make_acc = |ev: Arc<dyn Fn(EngineEvent) + Send + Sync>, tail: Arc<Mutex<Tail>>, tracker: Arc<Mutex<YtDlpOutputTracker>>| {
        LineAccumulator::new(move |line| {
            tracker.lock().unwrap().feed(&line);
            if let Some((p, t)) = parse_ytdlp_progress(&line) {
                ev(EngineEvent::Progress(p, t));
            }
            tail.lock().unwrap().push(&line);
            ev(EngineEvent::Line(line));
        })
    };
    let acc_out = make_acc(on_event.clone(), tail.clone(), tracker.clone());
    let acc_err = make_acc(on_event.clone(), tail.clone(), tracker.clone());
    let out_thread = thread::spawn(move || {
        if let Some(o) = stdout { reader_loop(o, acc_out); } else { let mut a = acc_out; a.finish(); }
    });
    let err_thread = thread::spawn(move || {
        if let Some(e) = stderr { reader_loop(e, acc_err); } else { let mut a = acc_err; a.finish(); }
    });

    let status = loop {
        match child.try_wait() {
            Ok(Some(status)) => break status,
            Ok(None) => {
                if ctx.cancelled.lock().unwrap().contains(job_id) {
                    let _ = child.kill();
                    let _ = child.wait();
                    break std::process::ExitStatus::default();
                }
                thread::sleep(Duration::from_millis(30));
            }
            Err(_) => break std::process::ExitStatus::default(),
        }
    };
    let _ = out_thread.join();
    let _ = err_thread.join();
    ctx.pids.lock().unwrap().remove(job_id);
    let was_cancelled = ctx.cancelled.lock().unwrap().remove(job_id);
    if was_cancelled {
        return EngineResult::error("Cancelled");
    }
    let code = status.code().unwrap_or(-1);
    if code == 0 {
        let saved: Vec<String> = tracker.lock().unwrap().paths().into_iter().filter(|p| path_exists(p)).collect();
        EngineResult { exit_code: 0, saved_paths: saved, error: None }
    } else {
        let lines = tail.lock().unwrap().last(10);
        let error = lines.iter().find(|l| l.to_lowercase().contains("error")).cloned()
            .unwrap_or_else(|| lines[lines.len().saturating_sub(6)..].join("\n"));
        let message = if error.trim().is_empty() { format!("yt-dlp exited with code {code}.") } else { error.chars().take(900).collect() };
        EngineResult { exit_code: code, saved_paths: vec![], error: Some(message) }
    }
}

// ---------------------------------------------------------------- tool installation

pub const YTDLP_URL: &str = "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp.exe";
pub const FALLBACK_FFMPEG_URL: &str = "https://github.com/GyanD/codexffmpeg/releases/download/9.1/ffmpeg-9.1-essentials_build.zip";

fn curl_text(url: &str) -> Option<String> {
    let mut cmd = Command::new("curl");
    cmd.args(["-sL", "--max-time", "30", "-H", "User-Agent: FFmpegStudio/1.0", "-H", "Accept: application/vnd.github+json", url]);
    hide_console(&mut cmd);
    let out = cmd.output().ok()?;
    if !out.status.success() { return None; }
    Some(String::from_utf8_lossy(&out.stdout).to_string())
}

fn resolve_ffmpeg_url(on_line: &dyn Fn(String)) -> String {
    match curl_text("https://api.github.com/repos/GyanD/codexffmpeg/releases/latest") {
        Some(body) => {
            for part in body.split("\"browser_download_url\"") {
                if let Some(start) = part.find('"') {
                    let rest = &part[start + 1..];
                    if let Some(end) = rest.find('"') {
                        let url = &rest[..end];
                        if url.ends_with(".zip") && url.contains("essentials_build") {
                            return url.to_string();
                        }
                    }
                }
            }
            on_line("Release lookup failed, using the known FFmpeg build.".into());
            FALLBACK_FFMPEG_URL.to_string()
        }
        None => {
            on_line("Release lookup failed, using the known FFmpeg build.".into());
            FALLBACK_FFMPEG_URL.to_string()
        }
    }
}

fn download_to_file(url: &str, target: &Path, on_line: &dyn Fn(String)) -> Result<(), String> {
    if let Some(parent) = target.parent() {
        let _ = fs::create_dir_all(parent);
    }
    let mut cmd = Command::new("curl");
    cmd.args(["-L", "--fail", "--silent", "--show-error", "--max-time", "900", "-o"]).arg(target).arg(url);
    hide_console(&mut cmd);
    let out = cmd.output().map_err(|e| format!("Could not start curl: {e}"))?;
    if !out.status.success() {
        let detail = String::from_utf8_lossy(&out.stderr).trim().chars().take(300).collect::<String>();
        let _ = fs::remove_file(target);
        return Err(if detail.is_empty() { "Download failed. Check your connection and try again.".into() } else { format!("Download failed: {detail}") });
    }
    let size = fs::metadata(target).map(|m| m.len() as f64).unwrap_or(0.0);
    on_line(format!("Downloaded {}.", format_bytes(size)));
    Ok(())
}

fn replace_file(source: &Path, target: &Path) -> Result<(), String> {
    if target.exists() {
        let _ = fs::remove_file(target);
    }
    match fs::rename(source, target) {
        Ok(_) => Ok(()),
        Err(_) => {
            fs::copy(source, target).map_err(|e| format!("Could not write {}: {e}", target.display()))?;
            let _ = fs::remove_file(source);
            Ok(())
        }
    }
}

fn find_files_named(dir: &Path, names: &[&str], out: &mut Vec<(String, PathBuf)>) {
    if let Ok(entries) = fs::read_dir(dir) {
        for entry in entries.flatten() {
            let path = entry.path();
            if path.is_dir() {
                find_files_named(&path, names, out);
            } else if let Some(name) = path.file_name().and_then(|n| n.to_str()) {
                let lower = name.to_lowercase();
                if names.iter().any(|n| lower == *n) {
                    out.push((lower, path));
                }
            }
        }
    }
}

fn extract_ffmpeg(zip: &Path, dir: &Path, on_line: &dyn Fn(String)) -> Result<(), String> {
    let stamp = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis()).unwrap_or(0);
    let temp = dir.join(format!("ffmpeg-extract-{stamp}"));
    fs::create_dir_all(&temp).map_err(|e| format!("Could not create a temporary folder: {e}"))?;
    let mut extracted = false;
    if cfg!(windows) {
        let mut cmd = Command::new("tar.exe");
        cmd.arg("-xf").arg(zip).arg("-C").arg(&temp);
        hide_console(&mut cmd);
        if let Ok(out) = cmd.output() {
            extracted = out.status.success();
        }
    }
    if !extracted {
        let mut cmd = Command::new("powershell");
        cmd.args(["-NoProfile", "-NonInteractive", "-Command", "Expand-Archive -LiteralPath"]).arg(zip)
            .arg("-DestinationPath").arg(&temp).arg("-Force");
        hide_console(&mut cmd);
        let ok = cmd.output().map(|o| o.status.success()).unwrap_or(false);
        if !ok {
            let _ = fs::remove_dir_all(&temp);
            return Err("Could not unpack the FFmpeg archive.".into());
        }
    }
    let mut found = Vec::new();
    find_files_named(&temp, &["ffmpeg.exe", "ffprobe.exe"], &mut found);
    let mut got_ffmpeg = false;
    let mut got_probe = false;
    for (name, path) in found {
        let temp_target = dir.join(format!("{name}.tmp-{stamp}"));
        fs::copy(&path, &temp_target).map_err(|e| format!("Could not copy {name}: {e}"))?;
        replace_file(&temp_target, &dir.join(&name))?;
        if name == "ffmpeg.exe" { got_ffmpeg = true; } else { got_probe = true; }
        on_line(format!("Extracted {name}."));
    }
    let _ = fs::remove_dir_all(&temp);
    if !got_ffmpeg || !got_probe {
        return Err("The FFmpeg archive did not contain ffmpeg.exe and ffprobe.exe.".into());
    }
    Ok(())
}

pub fn install_tools(on_line: &dyn Fn(String)) -> Result<ToolStatus, String> {
    let dir = install_dir();
    fs::create_dir_all(&dir).map_err(|e| format!("Could not create the tools folder at {}: {e}", dir.display()))?;
    let stamp = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis()).unwrap_or(0);
    let zip = dir.join(format!("ffmpeg-download-{stamp}.zip"));
    let yt_temp = dir.join(format!("yt-dlp-download-{stamp}.exe"));
    let result = (|| -> Result<(), String> {
        on_line("Looking up the current FFmpeg essentials build...".into());
        let url = resolve_ffmpeg_url(on_line);
        on_line("Downloading FFmpeg essentials...".into());
        download_to_file(&url, &zip, on_line)?;
        on_line("Extracting ffmpeg.exe and ffprobe.exe...".into());
        extract_ffmpeg(&zip, &dir, on_line)?;
        let _ = fs::remove_file(&zip);
        on_line("Downloading yt-dlp...".into());
        download_to_file(YTDLP_URL, &yt_temp, on_line)?;
        replace_file(&yt_temp, &dir.join(exe_name("yt-dlp")))?;
        on_line("Tools installed.".into());
        Ok(())
    })();
    if result.is_err() {
        let _ = fs::remove_file(&zip);
        let _ = fs::remove_file(&yt_temp);
    }
    result.map(|_| inspect_tools())
}

pub fn update_ytdlp(on_line: &dyn Fn(String)) -> Result<ToolStatus, String> {
    let target = find_tool("yt-dlp").filter(|p| is_inside_tools_dir(p)).unwrap_or_else(|| install_dir().join(exe_name("yt-dlp")));
    let parent = target.parent().map(|p| p.to_path_buf()).unwrap_or_else(install_dir);
    fs::create_dir_all(&parent).map_err(|e| format!("Could not create the tools folder at {}: {e}", parent.display()))?;
    let stamp = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis()).unwrap_or(0);
    let temp = parent.join(format!("yt-dlp-update-{stamp}.exe"));
    let result = (|| -> Result<(), String> {
        on_line("Downloading the latest yt-dlp release...".into());
        download_to_file(YTDLP_URL, &temp, on_line)?;
        replace_file(&temp, &target)?;
        on_line("yt-dlp updated.".into());
        Ok(())
    })();
    if result.is_err() { let _ = fs::remove_file(&temp); }
    result.map(|_| inspect_tools())
}

pub fn reveal_in_folder(path: &str) {
    let p = Path::new(path);
    #[cfg(windows)]
    {
        let mut cmd = if p.is_file() {
            let mut c = Command::new("explorer.exe");
            c.raw_arg(format!("/select,\"{}\"", p.display()));
            c
        } else {
            let mut c = Command::new("explorer.exe");
            c.arg(p);
            c
        };
        let _ = cmd.spawn();
    }
    #[cfg(not(windows))]
    {
        let dir = if p.is_file() { p.parent().unwrap_or(p) } else { p };
        let _ = Command::new("xdg-open").arg(dir).spawn();
    }
}

pub fn clock_label() -> String {
    let secs = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    let day = secs % 86400;
    format!("{:02}:{:02}:{:02}", day / 3600, (day % 3600) / 60, day % 60)
}

pub fn create_output_target(kind: &str, output_dir: &str, file_name: &str) -> Result<String, String> {
    let raw = resolve_path(output_dir);
    let dir = if raw.trim().is_empty() { default_output_dir() } else { raw };
    fs::create_dir_all(&dir).map_err(|e| format!("Could not create the output folder at {dir}: {e}"))?;
    if kind == "ffmpeg" {
        Ok(Path::new(&dir).join(file_name).to_string_lossy().to_string())
    } else {
        Ok(Path::new(&dir).to_string_lossy().to_string())
    }
}
