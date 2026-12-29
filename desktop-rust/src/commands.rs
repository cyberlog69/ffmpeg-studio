use crate::models::*;
use serde_json::Value;

pub fn tokenize(input: &str) -> Vec<String> {
    let mut result = Vec::new();
    let mut current = String::new();
    let mut quote: Option<char> = None;
    let mut started = false;
    let mut chars = input.chars().peekable();
    while let Some(c) = chars.next() {
        if let Some(q) = quote {
            if c == q {
                quote = None;
            } else if c == '\\' && q == '"' && matches!(chars.peek(), Some('"') | Some('\\')) {
                current.push(chars.next().unwrap_or('\\'));
            } else {
                current.push(c);
            }
        } else if c == '"' || c == '\'' {
            quote = Some(c);
            started = true;
        } else if c.is_whitespace() {
            if started {
                result.push(std::mem::take(&mut current));
                started = false;
            }
        } else {
            current.push(c);
            started = true;
        }
    }
    if started {
        result.push(current);
    }
    result
}

pub fn quote_arg(arg: &str) -> String {
    let safe = !arg.is_empty() && arg.chars().all(|c| c.is_alphanumeric() || "-_./:=+,%@\\".contains(c));
    if safe { arg.to_string() } else { format!("\"{}\"", arg.replace('"', "\\\"")) }
}

pub fn join_args(args: &[String]) -> String {
    args.iter().map(|a| quote_arg(a)).collect::<Vec<_>>().join(" ")
}

pub fn join_path(dir: &str, name: &str) -> String {
    let clean = dir.trim().trim_end_matches(['/', '\\']);
    if clean.is_empty() { return name.to_string(); }
    let sep = if clean.contains('\\') && !clean.contains('/') { "\\" } else { "/" };
    format!("{clean}{sep}{name}")
}

pub fn sanitize_file_name(raw: &str) -> String {
    let mapped: String = raw.trim().chars().map(|c| {
        if "<>:\"/\\|?*".contains(c) || (c as u32) < 32 { '_' } else { c }
    }).collect();
    let cleaned = mapped.trim_end_matches(['.', ' ']).trim();
    if cleaned.is_empty() { "output".to_string() } else { cleaned.to_string() }
}

pub fn file_name(path: &str) -> String {
    let trimmed = path.trim().trim_end_matches(['/', '\\']);
    trimmed.rsplit(['/', '\\']).next().unwrap_or("").to_string()
}

pub fn format_bytes(bytes: f64) -> String {
    if bytes < 1024.0 { return format!("{} B", bytes.round() as i64); }
    let units = ["KB", "MB", "GB", "TB"];
    let mut value = bytes / 1024.0;
    let mut unit: usize = 0;
    while value >= 1024.0 && unit < units.len() - 1 {
        value /= 1024.0;
        unit += 1;
    }
    let rounded = if value >= 100.0 {
        format!("{}", value as i64)
    } else {
        let tenths = (value * 10.0) as i64;
        if tenths % 10 == 0 { format!("{}", tenths / 10) } else { format!("{}.{}", tenths / 10, tenths % 10) }
    };
    format!("{rounded} {}", units[unit])
}

pub fn format_clock(seconds: f64) -> String {
    let total = seconds.max(0.0);
    let h = (total / 3600.0) as i64;
    let m = ((total % 3600.0) / 60.0) as i64;
    let s = (total % 60.0) as i64;
    if h > 0 { format!("{h:02}:{m:02}:{s:02}") } else { format!("{m:02}:{s:02}") }
}

pub fn trim_number(value: f64, decimals: usize) -> String {
    if !value.is_finite() { return "0".to_string(); }
    let scale = 10_f64.powi(decimals as i32);
    let rounded = (value * scale).round() / scale;
    if (rounded - rounded.round()).abs() < 1e-9 {
        return format!("{}", rounded.round() as i64);
    }
    let mut text = format!("{rounded:.decimals$}");
    while text.ends_with('0') { text.pop(); }
    if text.ends_with('.') { text.pop(); }
    text
}

pub fn output_extension(spec: &FfmpegSpec) -> &'static str {
    container_by_id(&spec.container).extension
}

pub fn ffmpeg_preview(args: &[String]) -> String {
    let mut all = vec!["ffmpeg".to_string()];
    all.extend_from_slice(args);
    join_args(&all)
}

fn append_video_bitrate(args: &mut Vec<String>, spec: &FfmpegSpec) {
    if !spec.video_bitrate.trim().is_empty() { args.extend(["-b:v".into(), spec.video_bitrate.trim().into()]); }
    if !spec.video_min_rate.trim().is_empty() { args.extend(["-minrate".into(), spec.video_min_rate.trim().into()]); }
    if !spec.video_max_rate.trim().is_empty() { args.extend(["-maxrate".into(), spec.video_max_rate.trim().into()]); }
    if !spec.video_buffer_size.trim().is_empty() { args.extend(["-bufsize".into(), spec.video_buffer_size.trim().into()]); }
}

pub fn build_ffmpeg_args(spec: &FfmpegSpec, input: &str, output: &str, watermark: Option<&str>) -> Vec<String> {
    let container = container_by_id(&spec.container);
    let force_gif = container.gif;
    let audio_only = container.audio_only;
    let video_encode = !audio_only && (force_gif || spec.video_mode == VideoMode::Encode);
    let audio_encode = !container.gif && if audio_only { spec.audio_mode != AudioMode::Copy } else { spec.audio_mode == AudioMode::Encode };
    let audio_disabled = container.gif || (!audio_only && spec.audio_mode == AudioMode::Disable);
    let audio_copy = !container.gif && !audio_encode && !audio_disabled;
    let watermark_active = video_encode && spec.watermark_enabled && watermark.map(|w| !w.trim().is_empty()).unwrap_or(false);
    let watermark_path = watermark.unwrap_or("");

    let mut args: Vec<String> = Vec::new();
    let push = |args: &mut Vec<String>, s: &str| args.push(s.to_string());
    push(&mut args, "-hide_banner");
    push(&mut args, "-nostdin");
    push(&mut args, if spec.overwrite { "-y" } else { "-n" });
    push(&mut args, "-loglevel");
    args.push(spec.log_level.clone());
    args.extend(tokenize(&spec.extra_input_args));

    if !spec.start_time.trim().is_empty() {
        push(&mut args, "-ss");
        args.push(spec.start_time.trim().into());
    }
    push(&mut args, "-i");
    args.push(input.to_string());
    if !spec.duration.trim().is_empty() {
        push(&mut args, "-t");
        args.push(spec.duration.trim().into());
    }
    if watermark_active {
        push(&mut args, "-i");
        args.push(watermark_path.to_string());
    }

    if audio_only {
        push(&mut args, "-vn");
    } else if force_gif {
        args.extend(["-c:v".into(), "gif".into()]);
    } else if spec.video_mode == VideoMode::Copy {
        args.extend(["-c:v".into(), "copy".into()]);
    } else if spec.video_mode == VideoMode::Disable {
        push(&mut args, "-vn");
    } else {
        args.extend(["-c:v".into(), spec.video_codec.clone()]);
    }

    if video_encode {
        let info = if force_gif { video_codec_by_id("gif") } else { video_codec_by_id(&spec.video_codec) };
        if force_gif {
            let filters = build_video_filters(spec, true);
            if watermark_active {
                append_watermark_graph(&mut args, spec, &filters, &watermark_path, audio_disabled, force_gif, audio_only);
            } else if !filters.is_empty() {
                args.push("-vf".into());
                args.push(filters.join(","));
            }
        } else {
            match info.quality_flag {
                QualityFlag::Crf => {
                    if spec.rate_control == RateControl::Quality {
                        args.extend(["-crf".into(), spec.quality.to_string()]);
                    } else { append_video_bitrate(&mut args, spec); }
                }
                QualityFlag::Cq => {
                    if spec.rate_control == RateControl::Quality {
                        if info.preset_style == PresetStyle::Nvenc { args.extend(["-rc".into(), "vbr".into()]); }
                        args.extend(["-cq".into(), spec.quality.to_string(), "-b:v".into(), "0".into()]);
                    } else { append_video_bitrate(&mut args, spec); }
                }
                QualityFlag::Qvbr => {
                    if spec.rate_control == RateControl::Quality {
                        args.extend(["-rc".into(), "qvbr".into(), "-qvbr_quality_level".into(), spec.quality.to_string()]);
                    } else { append_video_bitrate(&mut args, spec); }
                }
                QualityFlag::Icq => {
                    if spec.rate_control == RateControl::Quality {
                        args.extend(["-global_quality".into(), spec.quality.to_string()]);
                    } else { append_video_bitrate(&mut args, spec); }
                }
                QualityFlag::Qscale => {
                    if spec.rate_control == RateControl::Quality {
                        args.extend(["-q:v".into(), spec.quality.to_string()]);
                    } else { append_video_bitrate(&mut args, spec); }
                }
                QualityFlag::Bitrate => {
                    if info.id.ends_with("_mediacodec") { args.extend(["-bitrate_mode".into(), "vbr".into()]); }
                    append_video_bitrate(&mut args, spec);
                }
                QualityFlag::None => {}
            }
            if info.supports_preset && !spec.preset.trim().is_empty() && spec.preset != "auto" {
                args.extend(["-preset".into(), spec.preset.clone()]);
            }
            if info.supports_tune && spec.tune != "none" && !spec.tune.trim().is_empty() {
                args.extend(["-tune".into(), spec.tune.clone()]);
            }
            if info.supports_profile && spec.profile != "auto" && !spec.profile.trim().is_empty() {
                args.extend(["-profile:v".into(), spec.profile.clone()]);
            }
            if info.supports_level && spec.level != "auto" && !spec.level.trim().is_empty() {
                args.extend(["-level:v".into(), spec.level.clone()]);
            }
            if spec.pixel_format != "auto" && !spec.pixel_format.trim().is_empty() {
                args.extend(["-pix_fmt".into(), spec.pixel_format.clone()]);
            }
            let filters = build_video_filters(spec, false);
            if watermark_active {
                append_watermark_graph(&mut args, spec, &filters, &watermark_path, audio_disabled, force_gif, audio_only);
            } else if !filters.is_empty() {
                args.push("-vf".into());
                args.push(filters.join(","));
            }
        }
    }

    if video_encode && spec.fast_start && container.fast_start {
        args.extend(["-movflags".into(), "+faststart".into()]);
    }

    if audio_disabled {
        args.push("-an".into());
    } else if audio_copy {
        args.extend(["-c:a".into(), "copy".into()]);
    } else if audio_encode {
        let audio = audio_codec_by_id(&spec.audio_codec);
        args.extend(["-c:a".into(), spec.audio_codec.clone()]);
        if audio.supports_bitrate && !spec.audio_bitrate.trim().is_empty() {
            args.extend(["-b:a".into(), spec.audio_bitrate.trim().into()]);
        }
        if spec.audio_sample_rate != "auto" && !spec.audio_sample_rate.trim().is_empty() {
            args.extend(["-ar".into(), spec.audio_sample_rate.trim().into()]);
        }
        if spec.audio_channels != "auto" && !spec.audio_channels.trim().is_empty() {
            args.extend(["-ac".into(), spec.audio_channels.trim().into()]);
        }
        let filters = build_audio_filters(spec, video_encode || audio_only);
        if !filters.is_empty() {
            args.push("-af".into());
            args.push(filters.join(","));
        }
    }

    let keep_subtitles = spec.subtitle_mode == SubtitleMode::Copy && !audio_only && !force_gif && spec.video_mode != VideoMode::Disable;
    if keep_subtitles {
        args.extend(["-c:s".into(), match container.id {
            "mp4" | "mov" => "mov_text".into(),
            "webm" => "webvtt".into(),
            _ => "copy".into(),
        }]);
    } else {
        args.push("-sn".into());
    }

    if spec.remove_metadata { args.extend(["-map_metadata".into(), "-1".into()]); }
    if !spec.metadata_title.trim().is_empty() { args.extend(["-metadata".into(), format!("title={}", spec.metadata_title.trim())]); }
    if !spec.metadata_artist.trim().is_empty() { args.extend(["-metadata".into(), format!("artist={}", spec.metadata_artist.trim())]); }
    if !spec.threads.trim().is_empty() { args.extend(["-threads".into(), spec.threads.trim().into()]); }
    args.extend(tokenize(&spec.extra_output_args));
    args.push(output.to_string());
    args
}

fn append_watermark_graph(args: &mut Vec<String>, spec: &FfmpegSpec, base_filters: &[String], watermark: &str, audio_disabled: bool, force_gif: bool, audio_only: bool) {
    let opacity = spec.watermark_opacity.clamp(0, 100) as f64 / 100.0;
    let position = match spec.watermark_position {
        WatermarkPosition::TopLeft => "24:24",
        WatermarkPosition::TopRight => "W-w-24:24",
        WatermarkPosition::BottomLeft => "24:H-h-24",
        WatermarkPosition::BottomRight => "W-w-24:H-h-24",
        WatermarkPosition::Center => "(W-w)/2:(H-h)/2",
    };
    let base = if base_filters.is_empty() { "[0:v]null".to_string() } else { format!("[0:v]{}", base_filters.join(",")) };
    args.push("-filter_complex".into());
    args.push(format!("{base}[vbase];[1:v]format=rgba,colorchannelmixer=aa={}[wm];[vbase][wm]overlay={position}[vout]", trim_number(opacity, 2)));
    args.extend(["-map".into(), "[vout]".into()]);
    if !audio_disabled { args.extend(["-map".into(), "0:a?".into()]); }
    if spec.subtitle_mode == SubtitleMode::Copy && !audio_only && !force_gif {
        args.extend(["-map".into(), "0:s?".into()]);
    }
    let _ = watermark;
}

pub fn build_video_filters(spec: &FfmpegSpec, _force_gif: bool) -> Vec<String> {
    let mut filters = Vec::new();
    if spec.deinterlace { filters.push("yadif".into()); }
    if spec.crop_enabled {
        filters.push(format!("crop={}:{}:{}:{}", spec.crop_width.trim(), spec.crop_height.trim(), spec.crop_x.trim(), spec.crop_y.trim()));
    }
    match spec.resolution {
        ResolutionMode::Keep => {}
        ResolutionMode::Custom => {
            let w = spec.custom_width.trim();
            let h = spec.custom_height.trim();
            match spec.custom_scale_mode {
                CustomScaleMode::Fit => {
                    filters.push(format!("scale={w}:{h}:force_original_aspect_ratio=decrease"));
                    filters.push(format!("pad={w}:{h}:(ow-iw)/2:(oh-ih)/2"));
                }
                CustomScaleMode::Fill => {
                    filters.push(format!("scale={w}:{h}:force_original_aspect_ratio=increase"));
                    filters.push(format!("crop={w}:{h}"));
                }
                CustomScaleMode::Stretch => filters.push(format!("scale={w}:{h}")),
            }
        }
        other => {
            if let Some(h) = other.height() { filters.push(format!("scale=-2:{h}")); }
        }
    }
    match spec.rotation {
        RotationMode::None => {}
        RotationMode::Rotate90Cw => filters.push("transpose=1".into()),
        RotationMode::Rotate90Ccw => filters.push("transpose=2".into()),
        RotationMode::Rotate180 => { filters.push("hflip".into()); filters.push("vflip".into()); }
        RotationMode::FlipHorizontal => filters.push("hflip".into()),
        RotationMode::FlipVertical => filters.push("vflip".into()),
    }
    if spec.fps_mode == FpsMode::Set && !spec.fps.trim().is_empty() {
        filters.push(format!("fps={}", spec.fps.trim()));
    }
    if spec.speed != 1.0 && spec.speed > 0.0 {
        filters.push(format!("setpts=PTS/{}", trim_number(spec.speed as f64, 3)));
    }
    if spec.brightness != 0 || spec.contrast != 0 || spec.saturation != 100 {
        let contrast = 1.0 + spec.contrast as f64 / 100.0;
        let brightness = spec.brightness as f64 / 100.0;
        let saturation = spec.saturation as f64 / 100.0;
        filters.push(format!("eq=contrast={}:brightness={}:saturation={}", trim_number(contrast, 2), trim_number(brightness, 2), trim_number(saturation, 2)));
    }
    if spec.denoise { filters.push("hqdn3d".into()); }
    filters
}

pub fn atempo_chain(speed: f64) -> Vec<String> {
    if speed <= 0.0 || (speed - 1.0).abs() < 1e-9 { return vec![]; }
    let mut result = Vec::new();
    let mut remaining = speed;
    while remaining > 2.0 { result.push("atempo=2".to_string()); remaining /= 2.0; }
    while remaining < 0.5 { result.push("atempo=0.5".to_string()); remaining /= 0.5; }
    if (remaining - 1.0).abs() > 0.0001 {
        result.push(format!("atempo={}", trim_number(remaining, 3)));
    }
    result
}

pub fn build_audio_filters(spec: &FfmpegSpec, apply_speed: bool) -> Vec<String> {
    let mut filters = Vec::new();
    if spec.audio_volume != 100 {
        filters.push(format!("volume={}", trim_number(spec.audio_volume as f64 / 100.0, 2)));
    }
    if spec.loudnorm { filters.push("loudnorm=I=-16:TP=-1.5:LRA=11".into()); }
    if apply_speed && spec.speed != 1.0 && spec.speed > 0.0 {
        filters.extend(atempo_chain(spec.speed as f64));
    }
    filters
}

pub fn ytdlp_preview(args: &[String]) -> String {
    let mut all = vec!["yt-dlp".to_string()];
    all.extend_from_slice(args);
    join_args(&all)
}

pub fn format_selector(spec: &YtDlpSpec) -> String {
    let custom = spec.custom_format.trim();
    if !custom.is_empty() { return custom.to_string(); }
    let chosen = spec.format_id.trim();
    if !chosen.is_empty() {
        return if spec.mode == DownloadMode::VideoAudio && spec.format_needs_audio {
            format!("{chosen}+bestaudio/{chosen}/best")
        } else { chosen.to_string() };
    }
    if spec.mode == DownloadMode::AudioOnly { return "bestaudio/best".into(); }
    let height = YtQuality::from_id(&spec.quality).height();
    let cap = height.map(|h| format!("[height<={h}]")).unwrap_or_default();
    if spec.mode == DownloadMode::VideoOnly {
        return match spec.merge_container.as_str() {
            "mp4" => format!("bestvideo[ext=mp4]{cap}/bestvideo{cap}/best{cap}/best"),
            "webm" => format!("bestvideo[ext=webm]{cap}/bestvideo{cap}/best{cap}/best"),
            _ => format!("bestvideo{cap}/best{cap}/best"),
        };
    }
    match spec.merge_container.as_str() {
        "mp4" => format!("bestvideo[ext=mp4]{cap}+bestaudio[ext=m4a]/bestvideo[ext=mp4]{cap}+bestaudio/bestvideo{cap}+bestaudio/best{cap}/best"),
        "webm" => format!("bestvideo[ext=webm]{cap}+bestaudio[ext=webm]/bestvideo[ext=webm]{cap}+bestaudio/bestvideo{cap}+bestaudio/best{cap}/best"),
        _ => format!("bestvideo{cap}+bestaudio/bestvideo{cap}+best/best{cap}/best"),
    }
}

pub fn build_ytdlp_args(spec: &YtDlpSpec) -> Vec<String> {
    let mut args = vec!["--newline".to_string()];
    args.push(if spec.playlist { "--yes-playlist".into() } else { "--no-playlist".into() });
    if spec.playlist && !spec.playlist_items.trim().is_empty() {
        args.extend(["--playlist-items".into(), spec.playlist_items.trim().into()]);
    }
    args.extend(["-f".into(), format_selector(spec)]);
    if spec.mode == DownloadMode::AudioOnly {
        if spec.audio_format != "best" {
            args.extend(["-x".into(), "--audio-format".into(), spec.audio_format.clone(), "--audio-quality".into(), spec.audio_quality.clamp(0, 10).to_string()]);
        }
    } else if spec.mode == DownloadMode::VideoAudio && spec.merge_container != "auto" {
        args.extend(["--merge-output-format".into(), spec.merge_container.clone()]);
    }
    args.extend(["-P".into(), spec.output_dir.clone(), "-o".into(),
        if spec.output_template.trim().is_empty() { "%(title).120B [%(id)s].%(ext)s".into() } else { spec.output_template.clone() }]);
    if spec.subtitles || spec.auto_subtitles || spec.embed_subtitles {
        if spec.subtitles || spec.embed_subtitles { args.push("--write-subs".into()); }
        if spec.auto_subtitles { args.push("--write-auto-subs".into()); }
        let langs = if spec.subtitle_langs.trim().is_empty() { "en" } else { spec.subtitle_langs.trim() };
        args.extend(["--sub-langs".into(), langs.into()]);
        if spec.embed_subtitles { args.push("--embed-subs".into()); }
    }
    if spec.embed_thumbnail { args.push("--embed-thumbnail".into()); }
    if spec.embed_metadata { args.push("--embed-metadata".into()); }
    if spec.write_thumbnail { args.push("--write-thumbnail".into()); }
    if spec.write_description { args.push("--write-description".into()); }
    if spec.write_info_json { args.push("--write-info-json".into()); }
    if spec.restrict_filenames { args.push("--restrict-filenames".into()); }
    if spec.concurrent_fragments > 1 { args.extend(["--concurrent-fragments".into(), spec.concurrent_fragments.to_string()]); }
    if spec.retries > 0 {
        args.extend(["--retries".into(), spec.retries.to_string(), "--fragment-retries".into(), spec.retries.to_string()]);
    }
    if !spec.rate_limit.trim().is_empty() { args.extend(["--limit-rate".into(), spec.rate_limit.trim().into()]); }
    if spec.cookies_from_browser != "none" { args.extend(["--cookies-from-browser".into(), spec.cookies_from_browser.clone()]); }
    if !spec.cookies_file.trim().is_empty() { args.extend(["--cookies".into(), spec.cookies_file.trim().into()]); }
    args.extend(tokenize(&spec.extra_args));
    args.push(spec.url.trim().to_string());
    args
}

// ---------------------------------------------------------------- combine and split

fn audio_codec_for_container(container_id: &str) -> &'static str {
    match container_id {
        "mp3" => "libmp3lame",
        "m4a" => "aac",
        "flac" => "flac",
        "wav" => "pcm_s16le",
        "opus" => "libopus",
        "ogg" => "libvorbis",
        "webm" => "libopus",
        _ => "aac",
    }
}

fn append_reencode_audio(args: &mut Vec<String>, container_id: &str, bitrate: &str) {
    let codec = audio_codec_for_container(container_id);
    args.extend(["-c:a".into(), codec.into()]);
    if audio_codec_by_id(codec).supports_bitrate && !bitrate.trim().is_empty() {
        args.extend(["-b:a".into(), bitrate.trim().into()]);
    }
}

fn append_reencode_video(args: &mut Vec<String>, container_id: &str, quality: i32, preset: &str) {
    if container_id == "webm" {
        args.extend(["-c:v".into(), "libvpx-vp9".into(), "-crf".into(), quality.clamp(0, 63).to_string(), "-b:v".into(), "0".into()]);
    } else {
        args.extend(["-c:v".into(), "libx264".into(), "-preset".into(), preset.to_string(), "-crf".into(), quality.clamp(0, 51).to_string(), "-pix_fmt".into(), "yuv420p".into()]);
    }
}

pub fn build_combine_args(spec: &CombineSpec, list_path: &str, output: &str) -> Vec<String> {
    let container = container_by_id(&spec.container);
    let mut args: Vec<String> = vec![
        "-hide_banner".into(),
        "-nostdin".into(),
        if spec.overwrite { "-y".into() } else { "-n".into() },
        "-loglevel".into(),
        "info".into(),
        "-f".into(),
        "concat".into(),
        "-safe".into(),
        "0".into(),
        "-i".into(),
        list_path.to_string(),
    ];
    match spec.mode {
        CombineMode::Copy => args.extend(["-c".into(), "copy".into()]),
        CombineMode::Reencode => {
            if container.audio_only {
                args.push("-vn".into());
                append_reencode_audio(&mut args, container.id, &spec.audio_bitrate);
            } else {
                append_reencode_video(&mut args, container.id, spec.quality, spec.preset.trim());
                append_reencode_audio(&mut args, container.id, &spec.audio_bitrate);
                if container.fast_start {
                    args.extend(["-movflags".into(), "+faststart".into()]);
                }
            }
        }
    }
    args.extend(tokenize(&spec.extra_args));
    args.push(output.to_string());
    args
}

pub fn validate_combine(spec: &CombineSpec) -> ValidationResult {
    let mut errors = Vec::new();
    let mut warnings = Vec::new();
    let container = container_by_id(&spec.container);
    if spec.inputs.iter().filter(|p| !p.trim().is_empty()).count() < 2 {
        errors.push("Add at least two files to combine.".into());
    }
    if spec.inputs.iter().any(|p| p.trim().is_empty()) {
        errors.push("Remove the empty file rows before running.".into());
    }
    if spec.output_dir.trim().is_empty() { errors.push("Choose an output folder.".into()); }
    if spec.output_name.trim().is_empty() { errors.push("Name the combined file.".into()); }
    if container.gif {
        errors.push("GIF is not supported for combining. Pick a video or audio container.".into());
    }
    if spec.mode == CombineMode::Reencode {
        if !container.audio_only {
            let max_quality = if container.id == "webm" { 63 } else { 51 };
            if !(0..=max_quality).contains(&spec.quality) {
                errors.push(format!("Quality must be between 0 and {max_quality}."));
            }
            if container.id != "webm" && !X264_PRESETS.contains(&spec.preset.trim()) {
                errors.push(format!("Pick a valid preset: {}.", X264_PRESETS.join(", ")));
            }
        }
        if !spec.audio_bitrate.trim().is_empty() && !valid_bitrate(&spec.audio_bitrate) {
            errors.push("Audio bitrate must look like 128k or 192k.".into());
        }
    } else {
        warnings.push("Copy mode keeps streams untouched. Every input should use the same codecs, size and frame rate, or playback may break.".into());
    }
    ValidationResult { errors, warnings }
}

#[derive(Clone, Debug, PartialEq)]
pub struct SplitRange {
    pub start: f64,
    pub end: Option<f64>,
}

pub fn parse_split_ranges(text: &str) -> Result<Vec<SplitRange>, String> {
    let mut ranges = Vec::new();
    for (idx, raw) in text.lines().enumerate() {
        let line = raw.trim();
        if line.is_empty() { continue; }
        let line_no = idx + 1;
        let Some((start_text, end_text)) = line.split_once('-') else {
            return Err(format!("Range on line {line_no} needs a dash, for example 00:00-00:30 or 00:30-end."));
        };
        let start = parse_time_to_seconds(start_text).ok_or_else(|| {
            format!("Start time on line {line_no} must look like 12.5, 01:30 or 00:01:30.5.")
        })?;
        let end_text = end_text.trim();
        let end = if end_text.is_empty() || end_text.eq_ignore_ascii_case("end") {
            None
        } else {
            Some(parse_time_to_seconds(end_text).ok_or_else(|| {
                format!("End time on line {line_no} must look like 12.5, 01:30, 00:01:30.5 or end.")
            })?)
        };
        if let Some(end_value) = end {
            if end_value <= start {
                return Err(format!("Range on line {line_no} must end after it starts."));
            }
        }
        ranges.push(SplitRange { start, end });
    }
    if ranges.is_empty() {
        return Err("Add at least one range, one per line, for example 00:00-00:30.".into());
    }
    if ranges.len() > 50 {
        return Err("Split into 50 ranges or fewer at a time.".into());
    }
    Ok(ranges)
}

fn append_split_codec_args(args: &mut Vec<String>, spec: &SplitSpec) {
    let container = container_by_id(&spec.container);
    if spec.reencode {
        if container.audio_only {
            args.push("-vn".into());
            append_reencode_audio(args, container.id, &spec.audio_bitrate);
        } else {
            append_reencode_video(args, container.id, spec.quality, spec.preset.trim());
            append_reencode_audio(args, container.id, &spec.audio_bitrate);
        }
    } else {
        args.extend(["-c".into(), "copy".into()]);
    }
}

pub fn build_split_segment_args(spec: &SplitSpec, input: &str, pattern: &str, segment_time: &str, segment_seconds: f64) -> Vec<String> {
    let mut args: Vec<String> = vec![
        "-hide_banner".into(),
        "-nostdin".into(),
        if spec.overwrite { "-y".into() } else { "-n".into() },
        "-loglevel".into(),
        "info".into(),
        "-i".into(),
        input.to_string(),
    ];
    append_split_codec_args(&mut args, spec);
    if spec.reencode && !container_by_id(&spec.container).audio_only {
        args.extend(["-force_key_frames".into(), format!("expr:gte(t,n_forced*{})", trim_number(segment_seconds, 3))]);
    }
    args.extend(tokenize(&spec.extra_args));
    args.extend([
        "-f".into(),
        "segment".into(),
        "-segment_time".into(),
        segment_time.to_string(),
        "-reset_timestamps".into(),
        "1".into(),
        "-segment_start_number".into(),
        "1".into(),
        pattern.to_string(),
    ]);
    args
}

pub fn build_split_range_args(spec: &SplitSpec, input: &str, start: f64, end: Option<f64>, output: &str) -> Vec<String> {
    let mut args: Vec<String> = vec![
        "-hide_banner".into(),
        "-nostdin".into(),
        if spec.overwrite { "-y".into() } else { "-n".into() },
        "-loglevel".into(),
        "info".into(),
        "-ss".into(),
        trim_number(start, 3),
        "-i".into(),
        input.to_string(),
    ];
    if let Some(end_value) = end {
        args.extend(["-t".into(), trim_number((end_value - start).max(0.0), 3)]);
    }
    append_split_codec_args(&mut args, spec);
    args.extend(tokenize(&spec.extra_args));
    args.push(output.to_string());
    args
}

pub fn validate_split(spec: &SplitSpec) -> ValidationResult {
    let mut errors = Vec::new();
    let mut warnings = Vec::new();
    let container = container_by_id(&spec.container);
    if spec.input.trim().is_empty() { errors.push("Choose a source file or enter its path.".into()); }
    if spec.output_dir.trim().is_empty() { errors.push("Choose an output folder.".into()); }
    if spec.output_name.trim().is_empty() { errors.push("Name the output files.".into()); }
    if container.gif {
        errors.push("GIF is not supported for splitting. Pick a video or audio container.".into());
    }
    match spec.mode {
        SplitMode::Segments => {
            match parse_time_to_seconds(&spec.segment_seconds) {
                Some(v) if v > 0.0 => {}
                _ => errors.push("Segment length must be a positive time such as 60 or 01:30.".into()),
            }
        }
        SplitMode::Ranges => {
            if let Err(message) = parse_split_ranges(&spec.ranges) {
                errors.push(message);
            }
        }
    }
    if spec.reencode {
        if !container.audio_only {
            let max_quality = if container.id == "webm" { 63 } else { 51 };
            if !(0..=max_quality).contains(&spec.quality) {
                errors.push(format!("Quality must be between 0 and {max_quality}."));
            }
            if container.id != "webm" && !X264_PRESETS.contains(&spec.preset.trim()) {
                errors.push(format!("Pick a valid preset: {}.", X264_PRESETS.join(", ")));
            }
        }
        if !spec.audio_bitrate.trim().is_empty() && !valid_bitrate(&spec.audio_bitrate) {
            errors.push("Audio bitrate must look like 128k or 192k.".into());
        }
    } else {
        warnings.push("Stream copy cuts at the nearest keyframe, so segment lengths and range edges can be slightly off. Turn on Re-encode for exact cuts.".into());
    }
    ValidationResult { errors, warnings }
}

#[derive(Default, Clone, Debug)]
pub struct ValidationResult {
    pub errors: Vec<String>,
    pub warnings: Vec<String>,
}

impl ValidationResult {
    pub fn ok(&self) -> bool { self.errors.is_empty() }
}

fn desktop_gpu_name(codec_id: &str) -> &'static str {
    if codec_id.ends_with("_nvenc") { "NVIDIA NVENC" }
    else if codec_id.ends_with("_qsv") { "Intel Quick Sync" }
    else if codec_id.ends_with("_amf") { "AMD AMF" }
    else { "Desktop hardware" }
}

fn desktop_gpu_requirement(codec_id: &str) -> &'static str {
    if codec_id.ends_with("_nvenc") { "NVIDIA GPU" }
    else if codec_id.ends_with("_qsv") { "Intel GPU" }
    else if codec_id.ends_with("_amf") { "AMD GPU" }
    else { "GPU" }
}

fn valid_bitrate(value: &str) -> bool {
    let t = value.trim();
    if t.is_empty() { return false; }
    let mut chars = t.chars().peekable();
    let mut digits = 0;
    while let Some(&c) = chars.peek() {
        if c.is_ascii_digit() { digits += 1; chars.next(); } else { break; }
    }
    if digits == 0 { return false; }
    if matches!(chars.peek(), Some('.')) {
        chars.next();
        let mut frac = 0;
        while let Some(&c) = chars.peek() { if c.is_ascii_digit() { frac += 1; chars.next(); } else { break; } }
        if frac == 0 { return false; }
    }
    match chars.next() {
        None => true,
        Some(c) if "kKmMgG".contains(c) => chars.next().is_none(),
        _ => false,
    }
}

pub fn parse_time_to_seconds(value: &str) -> Option<f64> {
    let text = value.trim();
    if text.is_empty() { return None; }
    let parts: Vec<&str> = text.split(':').collect();
    let mut nums = Vec::new();
    for p in &parts {
        if p.is_empty() || p.chars().any(|c| !c.is_ascii_digit() && c != '.') { return None; }
        let v: f64 = p.parse().ok()?;
        if !v.is_finite() { return None; }
        nums.push(v);
    }
    match nums.len() {
        1 => Some(nums[0]),
        2 => { if nums[1] >= 60.0 { None } else { Some(nums[0] * 60.0 + nums[1]) } }
        3 => { if nums[1] >= 60.0 || nums[2] >= 60.0 { None } else { Some(nums[0] * 3600.0 + nums[1] * 60.0 + nums[2]) } }
        _ => None,
    }
}

pub fn validate_ffmpeg(spec: &FfmpegSpec, platform_name: &str) -> ValidationResult {
    let mut errors = Vec::new();
    let mut warnings = Vec::new();
    let container = container_by_id(&spec.container);
    let force_gif = container.gif;
    let audio_only = container.audio_only;

    if spec.input.trim().is_empty() { errors.push("Choose an input file or enter its path.".into()); }
    if spec.output_dir.trim().is_empty() { errors.push("Choose an output folder.".into()); }
    if spec.output_name.trim().is_empty() { errors.push("Name the output file.".into()); }
    if !LOG_LEVELS.contains(&spec.log_level.as_str()) { errors.push("Pick a valid log level.".into()); }

    let start = spec.start_time.trim();
    if !start.is_empty() && parse_time_to_seconds(start).is_none() {
        errors.push("Start time must look like 12.5, 01:30 or 00:01:30.5.".into());
    }
    let length = spec.duration.trim();
    if !length.is_empty() {
        match parse_time_to_seconds(length) {
            Some(v) if v > 0.0 => {}
            _ => errors.push("Duration must be a positive time such as 10 or 00:10.".into()),
        }
    }

    let video_encode = !audio_only && (force_gif || spec.video_mode == VideoMode::Encode);
    let audio_encode = !container.gif && if audio_only { spec.audio_mode != AudioMode::Copy } else { spec.audio_mode == AudioMode::Encode };
    let audio_copy = !container.gif && !audio_encode && (audio_only || spec.audio_mode != AudioMode::Disable);

    if audio_only {
        if spec.audio_mode == AudioMode::Disable {
            errors.push("Audio-only containers need an audio stream. Set audio to Encode or Copy.".into());
        }
        let allowed = audio_codecs_for(&spec.container);
        if spec.audio_mode != AudioMode::Disable && !allowed.contains(&spec.audio_codec.as_str()) {
            errors.push(format!("Pick an audio codec that fits {}: {}.", container.label, allowed.join(", ")));
        }
    }
    if spec.audio_mode == AudioMode::Copy && (spec.audio_volume != 100 || spec.loudnorm) {
        warnings.push("Volume and loudness filters are skipped while audio is set to Copy.".into());
    }
    if spec.audio_mode != AudioMode::Encode && !container.gif && !audio_only && (spec.audio_volume != 100 || spec.loudnorm) {
        warnings.push("Volume and loudness filters need audio Encode.".into());
    }
    if spec.speed != 1.0 && (spec.speed < 0.25 || spec.speed > 4.0) {
        errors.push("Speed must stay between 0.25x and 4x.".into());
    }
    if spec.speed != 1.0 && !video_encode && !audio_only {
        warnings.push("Speed change needs video Encode so picture and sound stay together.".into());
    }
    if spec.speed != 1.0 && audio_copy {
        warnings.push("Speed change is skipped for audio while audio is set to Copy.".into());
    }

    if video_encode && !force_gif {
        let codec = video_codec_by_id(&spec.video_codec);
        let has_quality = !matches!(codec.quality_flag, QualityFlag::None | QualityFlag::Bitrate);
        if has_quality && spec.rate_control == RateControl::Quality {
            if spec.quality < codec.min_quality || spec.quality > codec.max_quality {
                errors.push(format!("{} quality must be between {} and {}.", codec.label, codec.min_quality, codec.max_quality));
            }
        }
        let needs_bitrate = codec.quality_flag == QualityFlag::Bitrate
            || (spec.rate_control == RateControl::Bitrate && codec.supports_bitrate);
        if needs_bitrate {
            if spec.video_bitrate.trim().is_empty() {
                errors.push("Enter a video bitrate such as 4M, or switch rate control to Quality.".into());
            } else if !valid_bitrate(&spec.video_bitrate) {
                errors.push("Video bitrate must look like 800k, 4M or 6000000.".into());
            }
            for (label, value) in [("Minimum bitrate", &spec.video_min_rate), ("Maximum bitrate", &spec.video_max_rate), ("Buffer size", &spec.video_buffer_size)] {
                if !value.trim().is_empty() && !valid_bitrate(value) {
                    errors.push(format!("{label} must look like 800k, 4M or 6000000."));
                }
            }
            if !spec.video_max_rate.trim().is_empty() && spec.video_buffer_size.trim().is_empty() {
                warnings.push("Set a buffer size (for example 8M) when using a maximum bitrate.".into());
            }
        }
        if codec.platform == CodecPlatform::Desktop {
            if platform_name == "Android" {
                errors.push(format!("{} needs a desktop {} and is not available on Android. Pick libx264, libx265 or a MediaCodec codec.", desktop_gpu_name(&codec.id), desktop_gpu_requirement(&codec.id)));
            } else {
                warnings.push(format!("{} needs a compatible {} and driver. FFmpeg will report an error if it is missing.", desktop_gpu_name(&codec.id), desktop_gpu_requirement(&codec.id)));
            }
        } else if codec.platform == CodecPlatform::Android {
            if platform_name == "Android" {
                warnings.push("Android MediaCodec uses the device hardware encoder. Support varies by phone; FFmpeg will report an error if it is missing.".into());
            } else {
                errors.push("Android MediaCodec encoding is only available on Android. Pick a desktop codec.".into());
            }
        }
        if spec.video_codec == "gif" && spec.container != "gif" {
            errors.push("The GIF codec needs the GIF container.".into());
        }
        if container.id == "webm" && !codec_fits_container(&spec.video_codec, container.id) {
            errors.push("WebM can hold VP9, VP8 or AV1 video. Pick one of those codecs or switch container.".into());
        }
        if !PIXEL_FORMATS.contains(&spec.pixel_format.as_str()) {
            errors.push("Pick a valid pixel format.".into());
        } else if spec.video_codec.ends_with("_mediacodec") && !matches!(spec.pixel_format.as_str(), "auto" | "yuv420p") {
            errors.push("MediaCodec encoders need an 8-bit 4:2:0 pixel format. Pick Auto or yuv420p.".into());
        }
    }

    if video_encode || force_gif {
        if spec.resolution == ResolutionMode::Custom {
            let w = spec.custom_width.trim().parse::<i64>().ok();
            let h = spec.custom_height.trim().parse::<i64>().ok();
            match (w, h) {
                (Some(w), Some(h)) if (16..=16384).contains(&w) && (16..=16384).contains(&h) => {
                    if w % 2 != 0 || h % 2 != 0 {
                        warnings.push("Odd dimensions can fail with H.264 and H.265. Even values are safer.".into());
                    }
                }
                _ => errors.push("Custom width and height must be whole numbers between 16 and 16384.".into()),
            }
        }
        if spec.fps_mode == FpsMode::Set {
            match spec.fps.trim().parse::<f64>() {
                Ok(fps) if (1.0..=240.0).contains(&fps) => {}
                _ => errors.push("Frame rate must be between 1 and 240.".into()),
            }
        }
        if spec.crop_enabled {
            let w = spec.crop_width.trim().parse::<i64>().ok();
            let h = spec.crop_height.trim().parse::<i64>().ok();
            let x = spec.crop_x.trim().parse::<i64>().ok();
            let y = spec.crop_y.trim().parse::<i64>().ok();
            if !matches!((w, h), (Some(w), Some(h)) if w > 0 && h > 0) {
                errors.push("Crop width and height must be positive whole numbers.".into());
            }
            if !matches!((x, y), (Some(x), Some(y)) if x >= 0 && y >= 0) {
                errors.push("Crop X and Y must be zero or positive whole numbers.".into());
            }
        }
        if spec.watermark_enabled {
            if spec.watermark_path.trim().is_empty() {
                errors.push("Choose a watermark image, or turn the watermark off.".into());
            }
            if !(1..=100).contains(&spec.watermark_opacity) {
                errors.push("Watermark opacity must be between 1 and 100 percent.".into());
            }
        }
    } else if !audio_only {
        if spec.watermark_enabled {
            errors.push("A watermark needs video Encode. Set video to Encode or turn the watermark off.".into());
        } else if spec.has_video_adjustments() {
            warnings.push("Video filters are skipped while video is set to Copy or Off.".into());
        }
    }

    if audio_encode {
        if !spec.audio_bitrate.trim().is_empty() && !valid_bitrate(&spec.audio_bitrate) {
            errors.push("Audio bitrate must look like 128k or 192k.".into());
        }
        if spec.audio_sample_rate != "auto" && spec.audio_sample_rate.parse::<i64>().is_err() {
            errors.push("Pick a valid audio sample rate.".into());
        }
        if spec.audio_channels != "auto" && spec.audio_channels.parse::<i64>().is_err() {
            errors.push("Pick a valid channel layout.".into());
        }
    }
    if !(0..=300).contains(&spec.audio_volume) { errors.push("Volume must stay between 0 and 300 percent.".into()); }
    if !spec.threads.trim().is_empty() {
        match spec.threads.trim().parse::<i64>() {
            Ok(t) if (1..=64).contains(&t) => {}
            _ => errors.push("Threads must be a whole number between 1 and 64.".into()),
        }
    }
    if !(-100..=100).contains(&spec.brightness) || !(-100..=100).contains(&spec.contrast) {
        errors.push("Brightness and contrast must stay between -100 and 100.".into());
    }
    if !(0..=300).contains(&spec.saturation) { errors.push("Saturation must stay between 0 and 300 percent.".into()); }

    ValidationResult { errors, warnings }
}

pub fn validate_ytdlp(spec: &YtDlpSpec) -> ValidationResult {
    let mut errors = Vec::new();
    let mut warnings = Vec::new();
    let url = spec.url.trim();
    if url.is_empty() {
        errors.push("Paste a video or playlist link first.".into());
    } else if url.chars().any(|c| c.is_whitespace()) {
        errors.push("A link cannot contain spaces.".into());
    }
    if spec.output_dir.trim().is_empty() { errors.push("Choose an output folder.".into()); }
    if spec.output_template.trim().is_empty() {
        errors.push("Enter an output filename template.".into());
    } else if !spec.output_template.contains("%(ext)s") {
        warnings.push("Add %(ext)s to the filename template so extensions stay correct.".into());
    }
    if !(1..=16).contains(&spec.concurrent_fragments) { errors.push("Concurrent fragments must be between 1 and 16.".into()); }
    if !(0..=50).contains(&spec.retries) { errors.push("Retries must be between 0 and 50.".into()); }
    if !(0..=10).contains(&spec.audio_quality) { errors.push("Audio quality must be between 0 and 10.".into()); }
    if !spec.rate_limit.trim().is_empty() && !valid_bitrate(&spec.rate_limit) {
        errors.push("Rate limit must look like 500K or 2M, or stay empty.".into());
    }
    if spec.playlist && !spec.playlist_items.trim().is_empty() {
        let ok = spec.playlist_items.trim().chars().all(|c| c.is_ascii_digit() || matches!(c, ',' | '-' | ':' | ' '));
        if !ok { errors.push("Playlist items must look like 1-3,7 or leave it empty for all.".into()); }
    }
    if !spec.custom_format.trim().is_empty() && !spec.format_id.trim().is_empty() {
        warnings.push("Custom format overrides the format chosen from the list.".into());
    }
    if !COOKIE_BROWSERS.iter().any(|(id, _)| *id == spec.cookies_from_browser) {
        errors.push("Pick a valid browser for cookies.".into());
    }
    if spec.mode == DownloadMode::AudioOnly && !YT_AUDIO_FORMATS.iter().any(|(id, _)| *id == spec.audio_format) {
        errors.push("Pick a valid audio format.".into());
    }
    if spec.mode != DownloadMode::AudioOnly && !MERGE_CONTAINERS.iter().any(|(id, _)| *id == spec.merge_container) {
        errors.push("Pick a valid merge container.".into());
    }
    ValidationResult { errors, warnings }
}

pub fn describe_quality(info: &VideoCodecInfo) -> String {
    match info.quality_flag {
        QualityFlag::Crf => format!("CRF {} to {}. Lower keeps more detail.", info.min_quality, info.max_quality),
        QualityFlag::Cq => format!("CQ {} to {}. Lower keeps more detail.", info.min_quality, info.max_quality),
        QualityFlag::Qvbr => format!("QVBR {} to {}. Lower keeps more detail.", info.min_quality, info.max_quality),
        QualityFlag::Icq => format!("ICQ {} to {}. Lower keeps more detail.", info.min_quality, info.max_quality),
        QualityFlag::Qscale => format!("Quality scale {} to {}. 1 is best.", info.min_quality, info.max_quality),
        QualityFlag::Bitrate => "Uses the video bitrate instead of a quality value.".into(),
        QualityFlag::None => "No quality slider for this codec.".into(),
    }
}

pub fn parse_lookup_json(text: &str) -> Result<VideoInfo, String> {
    let trimmed = text.trim();
    let first_line = trimmed.lines().find(|l| !l.trim().is_empty()).unwrap_or("");
    let value: Value = serde_json::from_str(trimmed)
        .or_else(|_| serde_json::from_str(first_line))
        .map_err(|_| "yt-dlp returned an unexpected response.".to_string())?;
    let root = value.as_object().ok_or_else(|| "yt-dlp returned an unexpected response.".to_string())?;
    let get_str = |key: &str| root.get(key).and_then(|v| v.as_str()).map(|s| s.to_string()).filter(|s| !s.trim().is_empty() && s != "null");
    let mut formats: Vec<VideoFormatInfo> = root.get("formats").and_then(|v| v.as_array()).map(|arr| {
        arr.iter().filter_map(|el| {
            let obj = el.as_object()?;
            let id = obj.get("format_id").and_then(|v| v.as_str())?.to_string();
            let num = |key: &str| obj.get(key).and_then(|v| v.as_f64());
            let filesize = obj.get("filesize").and_then(|v| v.as_f64()).filter(|v| *v > 0.0)
                .or_else(|| obj.get("filesize_approx").and_then(|v| v.as_f64()).filter(|v| *v > 0.0)).map(|v| v as i64);
            let s = |key: &str| obj.get(key).and_then(|v| v.as_str()).map(|s| s.to_string());
            Some(VideoFormatInfo {
                id,
                ext: obj.get("ext").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                width: num("width").filter(|v| *v > 0.0).map(|v| v as i64),
                height: num("height").filter(|v| *v > 0.0).map(|v| v as i64),
                fps: num("fps").filter(|v| *v > 0.0),
                vcodec: s("vcodec"),
                acodec: s("acodec"),
                filesize,
                note: s("format_note").filter(|s| !s.trim().is_empty()),
                tbr: num("tbr").filter(|v| *v > 0.0),
                protocol: s("protocol"),
            })
        }).collect()
    }).unwrap_or_default();
    formats.sort_by(|a, b| {
        let av = if a.has_video() { 0 } else { 1 };
        let bv = if b.has_video() { 0 } else { 1 };
        av.cmp(&bv)
            .then_with(|| b.height.unwrap_or(0).cmp(&a.height.unwrap_or(0)))
            .then_with(|| b.fps.unwrap_or(0.0).partial_cmp(&a.fps.unwrap_or(0.0)).unwrap_or(std::cmp::Ordering::Equal))
            .then_with(|| b.filesize.unwrap_or(0).cmp(&a.filesize.unwrap_or(0)))
    });
    Ok(VideoInfo {
        id: get_str("id").unwrap_or_default(),
        title: get_str("title").or_else(|| get_str("fulltitle")).unwrap_or_else(|| "Untitled media".into()),
        uploader: get_str("uploader").or_else(|| get_str("channel")),
        duration_seconds: root.get("duration").and_then(|v| v.as_f64()),
        thumbnail_url: get_str("thumbnail"),
        webpage_url: get_str("webpage_url"),
        extractor: get_str("extractor_key").or_else(|| get_str("extractor")),
        formats,
    })
}

// ---------------------------------------------------------------- progress parsing

pub struct LineAccumulator {
    buffer: String,
    on_line: Box<dyn FnMut(String) + Send>,
}

impl LineAccumulator {
    pub fn new(on_line: impl FnMut(String) + Send + 'static) -> Self {
        Self { buffer: String::new(), on_line: Box::new(on_line) }
    }
    pub fn feed(&mut self, text: &str) {
        for c in text.chars() {
            if c == '\r' || c == '\n' {
                self.flush();
            } else {
                self.buffer.push(c);
            }
        }
    }
    pub fn finish(&mut self) { self.flush(); }
    fn flush(&mut self) {
        if self.buffer.is_empty() { return; }
        let line = std::mem::take(&mut self.buffer);
        if !line.trim().is_empty() { (self.on_line)(line); }
    }
}

pub fn parse_ffmpeg_progress(line: &str, total_seconds: Option<f64>) -> Option<(Option<f32>, String)> {
    let idx = line.find("time=")?;
    let rest = line[idx + 5..].trim_start();
    let token: String = rest.chars().take_while(|c| !c.is_whitespace()).collect();
    let nums: Vec<&str> = token.split(':').collect();
    if nums.len() != 3 { return None; }
    let h: f64 = nums[0].parse().ok()?;
    let m: f64 = nums[1].parse().ok()?;
    let s: f64 = nums[2].parse().ok()?;
    let seconds = h * 3600.0 + m * 60.0 + s;
    let total = total_seconds.filter(|t| *t > 0.0);
    let progress = total.map(|t| (seconds / t).clamp(0.0, 1.0) as f32);
    let speed = line.find("speed=").and_then(|i| {
        let r = &line[i + 6..];
        let tok: String = r.chars().skip_while(|c| c.is_whitespace()).take_while(|c| !c.is_whitespace()).collect();
        if tok == "N/A" || tok.is_empty() { None } else { Some(tok.trim_end_matches('x').to_string()) }
    });
    let mut text = format_clock(seconds);
    if let Some(t) = total { text.push_str(&format!(" / {}", format_clock(t))); }
    if let Some(sp) = speed { text.push_str(&format!(" · {sp}x")); }
    Some((progress, text))
}

pub fn parse_ytdlp_progress(line: &str) -> Option<(Option<f32>, String)> {
    let idx = line.find("[download]")?;
    let rest = line[idx + 10..].trim_start();
    let pct_end = rest.find('%')?;
    let pct_text = &rest[..pct_end];
    let pct: f64 = pct_text.trim().parse().ok()?;
    if line.contains("(frag") {
        return Some((None, format!("Fragment {}%", trim_number(pct, 1))));
    }
    let speed = line.find(" at ").and_then(|i| {
        let r = line[i + 4..].trim_start().trim_start_matches('~').trim_start();
        let tok: String = r.chars().take_while(|c| !c.is_whitespace()).collect();
        if tok.ends_with("/s") { Some(tok) } else { None }
    });
    let eta = line.find("ETA ").map(|i| line[i + 4..].split_whitespace().next().unwrap_or("").to_string());
    let mut text = format!("{}%", trim_number(pct, 1));
    if let Some(sp) = speed { text.push_str(&format!(" · {sp}")); }
    if let Some(e) = eta.filter(|e| !e.is_empty()) { text.push_str(&format!(" · ETA {e}")); }
    Some((Some((pct / 100.0).clamp(0.0, 1.0) as f32), text))
}

pub struct YtDlpOutputTracker {
    seen: Vec<String>,
}

impl YtDlpOutputTracker {
    pub fn new() -> Self { Self { seen: Vec::new() } }
    pub fn feed(&mut self, line: &str) {
        let trimmed = line.trim();
        let unquote = |s: &str| s.trim().trim_matches('"').trim_matches('\'').to_string();
        let value: Option<String> = if let Some(v) = trimmed.strip_prefix("[download] Destination:") {
            Some(unquote(v))
        } else if let Some(pos) = trimmed.find("[Merger] Merging formats into") {
            let _ = pos;
            trimmed.find("into").map(|i| unquote(&trimmed[i + 4..]))
        } else if let Some(v) = trimmed.strip_prefix("[ExtractAudio] Destination:") {
            Some(unquote(v))
        } else if trimmed.starts_with("[download] ") && trimmed.ends_with(" has already been downloaded") {
            Some(unquote(trimmed.trim_start_matches("[download] ").trim_end_matches(" has already been downloaded")))
        } else { None };
        if let Some(v) = value {
            if !v.trim().is_empty() && looks_like_path(&v) && !self.seen.contains(&v) {
                self.seen.push(v);
            }
        }
    }
    pub fn paths(&self) -> Vec<String> { self.seen.clone() }
}

fn looks_like_path(value: &str) -> bool {
    value.starts_with('/') || value.starts_with("\\\\")
        || (value.len() > 2 && value.as_bytes()[1] == b':' && (value.as_bytes()[2] == b'\\' || value.as_bytes()[2] == b'/'))
        || (value.contains('/') && value.contains('.'))
}

// ---------------------------------------------------------------- presets

pub struct Preset {
    #[allow(dead_code)]
    pub id: &'static str,
    pub label: &'static str,
    pub summary: &'static str,
    pub apply: fn(&FfmpegSpec) -> FfmpegSpec,
}

pub const PRESETS: [Preset; 6] = [
    Preset { id: "web", label: "Web MP4", summary: "H.264 + AAC, fast start", apply: |spec| FfmpegSpec {
        container: "mp4".into(), video_mode: VideoMode::Encode, video_codec: "libx264".into(),
        rate_control: RateControl::Quality, quality: 23, preset: "medium".into(), pixel_format: "yuv420p".into(),
        audio_mode: AudioMode::Encode, audio_codec: "aac".into(), audio_bitrate: "160k".into(), fast_start: true,
        ..spec.keep_source_fields()
    }},
    Preset { id: "hevc", label: "Compact 1080p H.265", summary: "HEVC at 1080p with AAC audio", apply: |spec| FfmpegSpec {
        container: "mp4".into(), video_mode: VideoMode::Encode, video_codec: "libx265".into(),
        rate_control: RateControl::Quality, quality: 28, preset: "medium".into(), resolution: ResolutionMode::P1080,
        pixel_format: "yuv420p".into(), audio_mode: AudioMode::Encode, audio_codec: "aac".into(),
        audio_bitrate: "128k".into(), fast_start: true, ..spec.keep_source_fields()
    }},
    Preset { id: "gif", label: "GIF clip", summary: "480px wide, 15 fps, no audio", apply: |spec| FfmpegSpec {
        container: "gif".into(), video_mode: VideoMode::Encode, video_codec: "gif".into(),
        resolution: ResolutionMode::P480, fps_mode: FpsMode::Set, fps: "15".into(),
        audio_mode: AudioMode::Disable, subtitle_mode: SubtitleMode::Disable, ..spec.keep_source_fields()
    }},
    Preset { id: "mp3", label: "MP3 audio", summary: "192 kbps MP3, video off", apply: |spec| FfmpegSpec {
        container: "mp3".into(), video_mode: VideoMode::Disable, audio_mode: AudioMode::Encode,
        audio_codec: "libmp3lame".into(), audio_bitrate: "192k".into(), subtitle_mode: SubtitleMode::Disable,
        ..spec.keep_source_fields()
    }},
    Preset { id: "remux", label: "Remux to MKV", summary: "Copy video, audio and subtitles", apply: |spec| FfmpegSpec {
        container: "mkv".into(), video_mode: VideoMode::Copy, audio_mode: AudioMode::Copy,
        subtitle_mode: SubtitleMode::Copy, ..spec.keep_source_fields()
    }},
    Preset { id: "archive", label: "Archive MKV", summary: "H.264 CRF 18, slow preset, copy audio", apply: |spec| FfmpegSpec {
        container: "mkv".into(), video_mode: VideoMode::Encode, video_codec: "libx264".into(),
        rate_control: RateControl::Quality, quality: 18, preset: "slow".into(), pixel_format: "yuv420p".into(),
        audio_mode: AudioMode::Copy, subtitle_mode: SubtitleMode::Copy, ..spec.keep_source_fields()
    }},
];

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn shell_tokenize_and_join_round_trip() {
        let args = tokenize("-i \"my clip.mp4\" -vf 'scale=1280:720' -y");
        assert_eq!(args, vec!["-i", "my clip.mp4", "-vf", "scale=1280:720", "-y"]);
        let joined = join_args(&args);
        assert_eq!(tokenize(&joined), args);
    }

    #[test]
    fn default_ffmpeg_command_has_core_flags() {
        let spec = FfmpegSpec::default();
        let args = build_ffmpeg_args(&spec, "input.mp4", "output.mp4", None);
        assert!(args.contains(&"-c:v".to_string()));
        assert!(args.contains(&"libx264".to_string()));
        assert!(args.contains(&"-crf".to_string()));
        assert!(args.contains(&"23".to_string()));
        assert!(args.contains(&"-c:a".to_string()));
        assert!(args.contains(&"aac".to_string()));
        assert!(args.contains(&"-movflags".to_string()));
        assert_eq!(args.last().unwrap(), "output.mp4");
    }

    #[test]
    fn audio_only_mp3_sets_vn_and_codec() {
        let mut spec = FfmpegSpec::default();
        spec.container = "mp3".into();
        spec.video_mode = VideoMode::Disable;
        spec.audio_codec = "libmp3lame".into();
        let args = build_ffmpeg_args(&spec, "in.mp4", "out.mp3", None);
        assert!(args.windows(2).any(|w| w == ["-c:v", "-vn"] || w[0] == "-vn"));
        assert!(args.windows(2).any(|w| w == ["-c:a", "libmp3lame"]));
        assert_eq!(args.last().unwrap(), "out.mp3");
    }

    #[test]
    fn video_filters_cover_scale_rotate_and_speed() {
        let mut spec = FfmpegSpec::default();
        spec.resolution = ResolutionMode::P720;
        spec.rotation = RotationMode::Rotate90Cw;
        spec.fps_mode = FpsMode::Set;
        spec.fps = "24".into();
        spec.speed = 2.0;
        let filters = build_video_filters(&spec, false);
        assert_eq!(filters, vec!["scale=-2:720", "transpose=1", "fps=24", "setpts=PTS/2"]);
        assert_eq!(atempo_chain(4.0), vec!["atempo=2", "atempo=2"]);
        assert_eq!(atempo_chain(0.25), vec!["atempo=0.5", "atempo=0.5"]);
    }

    #[test]
    fn watermark_uses_filter_complex_and_maps_audio() {
        let mut spec = FfmpegSpec::default();
        spec.watermark_enabled = true;
        spec.watermark_path = "logo.png".into();
        spec.watermark_opacity = 50;
        let args = build_ffmpeg_args(&spec, "in.mp4", "out.mp4", Some("logo.png"));
        assert!(args.contains(&"-filter_complex".to_string()));
        let graph = args[args.iter().position(|a| a == "-filter_complex").unwrap() + 1].clone();
        assert!(graph.contains("colorchannelmixer=aa=0.5"));
        assert!(graph.contains("overlay=W-w-24:H-h-24[vout]"));
        assert!(args.windows(2).any(|w| w == ["-map", "0:a?"]));
    }

    #[test]
    fn validation_catches_missing_input_and_bad_times() {
        let mut spec = FfmpegSpec::default();
        spec.output_dir = "out".into();
        let result = validate_ffmpeg(&spec, "Windows");
        assert!(result.errors.iter().any(|e| e.contains("input file")));
        spec.input = "in.mp4".into();
        spec.start_time = "abc".into();
        let result = validate_ffmpeg(&spec, "Windows");
        assert!(result.errors.iter().any(|e| e.contains("Start time")));
    }

    #[test]
    fn validation_webm_codec_and_audio_only_rules() {
        let mut spec = FfmpegSpec::default();
        spec.input = "in.mp4".into();
        spec.output_dir = "out".into();
        spec.container = "webm".into();
        assert!(validate_ffmpeg(&spec, "Windows").errors.iter().any(|e| e.contains("WebM")));
        spec.container = "flac".into();
        spec.audio_codec = "aac".into();
        assert!(validate_ffmpeg(&spec, "Windows").errors.iter().any(|e| e.contains("audio codec")));
    }

    #[test]
    fn ytdlp_selector_respects_quality_and_mode() {
        let mut spec = YtDlpSpec::default();
        spec.quality = "720".into();
        assert_eq!(format_selector(&spec), "bestvideo[ext=mp4][height<=720]+bestaudio[ext=m4a]/bestvideo[ext=mp4][height<=720]+bestaudio/bestvideo[height<=720]+bestaudio/best[height<=720]/best");
        spec.mode = DownloadMode::AudioOnly;
        assert_eq!(format_selector(&spec), "bestaudio/best");
        spec.format_id = "137".into();
        spec.format_needs_audio = true;
        spec.mode = DownloadMode::VideoAudio;
        assert_eq!(format_selector(&spec), "137+bestaudio/137/best");
    }

    #[test]
    fn ytdlp_args_include_network_and_subs() {
        let mut spec = YtDlpSpec::default();
        spec.url = "https://example.com/watch?v=1".into();
        spec.output_dir = "C:/out".into();
        spec.subtitles = true;
        spec.embed_subtitles = true;
        spec.playlist = true;
        spec.playlist_items = "1-3".into();
        spec.cookies_from_browser = "firefox".into();
        spec.concurrent_fragments = 8;
        let args = build_ytdlp_args(&spec);
        assert!(args.windows(2).any(|w| w == ["--playlist-items", "1-3"]));
        assert!(args.contains(&"--write-subs".to_string()));
        assert!(args.contains(&"--embed-subs".to_string()));
        assert!(args.windows(2).any(|w| w == ["--cookies-from-browser", "firefox"]));
        assert!(args.windows(2).any(|w| w == ["--concurrent-fragments", "8"]));
        assert_eq!(args.last().unwrap(), "https://example.com/watch?v=1");
    }

    #[test]
    fn ytdlp_validation_checks_url_template_and_items() {
        let mut spec = YtDlpSpec::default();
        spec.output_dir = "out".into();
        let r = validate_ytdlp(&spec);
        assert!(r.errors.iter().any(|e| e.contains("Paste a video")));
        spec.url = "https://example.com/a b".into();
        spec.output_template = "%(title)s".into();
        spec.playlist = true;
        spec.playlist_items = "abc".into();
        let r = validate_ytdlp(&spec);
        assert!(r.errors.iter().any(|e| e.contains("spaces")));
        assert!(r.errors.iter().any(|e| e.contains("Playlist items")));
        assert!(r.warnings.iter().any(|e| e.contains("%(ext)s")));
    }

    #[test]
    fn combine_copy_and_reencode_args() {
        let mut spec = CombineSpec::default();
        spec.output_dir = "out".into();
        spec.inputs = vec!["a.mp4".into(), "b.mp4".into()];
        let args = build_combine_args(&spec, "out/combined.concat.txt", "out/combined.mp4");
        assert!(args.windows(2).any(|w| w == ["-f", "concat"]));
        assert!(args.windows(2).any(|w| w == ["-safe", "0"]));
        assert!(args.windows(2).any(|w| w == ["-i", "out/combined.concat.txt"]));
        assert!(args.windows(2).any(|w| w == ["-c", "copy"]));
        assert_eq!(args.last().unwrap(), "out/combined.mp4");
        assert!(validate_combine(&spec).ok());

        spec.mode = CombineMode::Reencode;
        let args = build_combine_args(&spec, "list.txt", "out/combined.mp4");
        assert!(args.windows(2).any(|w| w == ["-c:v", "libx264"]));
        assert!(args.windows(2).any(|w| w == ["-c:a", "aac"]));
        assert!(args.windows(2).any(|w| w == ["-movflags", "+faststart"]));
        assert!(validate_combine(&spec).ok());

        spec.inputs = vec!["a.mp4".into()];
        assert!(validate_combine(&spec).errors.iter().any(|e| e.contains("two files")));

        spec.inputs = vec!["a.mp3".into(), "b.mp3".into()];
        spec.container = "mp3".into();
        let args = build_combine_args(&spec, "list.txt", "out/combined.mp3");
        assert!(args.windows(2).any(|w| w == ["-c:a", "libmp3lame"]));
        assert!(args.contains(&"-vn".to_string()));
        assert!(!args.contains(&"-movflags".to_string()));

        spec.container = "webm".into();
        let args = build_combine_args(&spec, "list.txt", "out/combined.webm");
        assert!(args.windows(2).any(|w| w == ["-c:v", "libvpx-vp9"]));
        assert!(args.windows(2).any(|w| w == ["-c:a", "libopus"]));
        assert!(validate_combine(&spec).ok());

        spec.container = "gif".into();
        assert!(validate_combine(&spec).errors.iter().any(|e| e.contains("GIF")));
    }

    #[test]
    fn split_ranges_parse_and_args_build() {
        let ranges = parse_split_ranges("00:00-00:30\n00:30-end\n\n45-1:30").unwrap();
        assert_eq!(ranges.len(), 3);
        assert_eq!(ranges[0], SplitRange { start: 0.0, end: Some(30.0) });
        assert_eq!(ranges[1], SplitRange { start: 30.0, end: None });
        assert_eq!(ranges[2], SplitRange { start: 45.0, end: Some(90.0) });
        assert!(parse_split_ranges("00:30-00:10").is_err());
        assert!(parse_split_ranges("abc").is_err());
        assert!(parse_split_ranges("   ").is_err());

        let mut spec = SplitSpec::default();
        spec.input = "in.mp4".into();
        spec.output_dir = "out".into();
        spec.segment_seconds = "01:00".into();
        let args = build_split_segment_args(&spec, "in.mp4", "out/part-%02d.mp4", "01:00", 60.0);
        assert!(args.windows(2).any(|w| w == ["-f", "segment"]));
        assert!(args.windows(2).any(|w| w == ["-segment_time", "01:00"]));
        assert!(args.windows(2).any(|w| w == ["-segment_start_number", "1"]));
        assert_eq!(args.last().unwrap(), "out/part-%02d.mp4");
        assert!(args.windows(2).any(|w| w == ["-c", "copy"]));
        assert!(validate_split(&spec).ok());
        assert!(!validate_split(&spec).warnings.is_empty());

        spec.mode = SplitMode::Ranges;
        spec.ranges = "0-10\n10-20".into();
        spec.reencode = true;
        let args = build_split_range_args(&spec, "in.mp4", 10.0, Some(20.0), "out/part-02.mp4");
        assert!(args.windows(2).any(|w| w == ["-ss", "10"]));
        assert!(args.windows(2).any(|w| w == ["-t", "10"]));
        assert!(args.windows(2).any(|w| w == ["-c:v", "libx264"]));
        assert_eq!(args.last().unwrap(), "out/part-02.mp4");
        assert!(validate_split(&spec).ok());

        let segment = build_split_segment_args(&spec, "in.mp4", "out/part-%02d.mp4", "60", 60.0);
        assert!(segment.windows(2).any(|w| w == ["-force_key_frames", "expr:gte(t,n_forced*60)"]));

        spec.ranges = "bad".into();
        assert!(validate_split(&spec).errors.iter().any(|e| e.contains("dash")));
        spec.ranges = "0-5".into();
        spec.segment_seconds = "0".into();
        spec.mode = SplitMode::Segments;
        assert!(validate_split(&spec).errors.iter().any(|e| e.contains("Segment length")));
    }

    #[test]
    fn progress_parsers_read_tool_output() {
        let (p, t) = parse_ffmpeg_progress("frame= 10 fps=0.0 q=28.0 size= 1kB time=00:01:30.50 bitrate= 1.0kbits/s speed=2.5x", Some(180.0)).unwrap();
        assert!((p.unwrap() - 0.5028).abs() < 0.01);
        assert!(t.starts_with("01:30 / 03:00"));
        assert!(t.ends_with("2.5x"));

        let (p, t) = parse_ytdlp_progress("[download]  42.5% of 10.00MiB at 1.20MiB/s ETA 00:05").unwrap();
        assert!((p.unwrap() - 0.425).abs() < 0.001);
        assert!(t.contains("42.5%"));
        assert!(t.contains("1.20MiB/s"));
        assert!(t.contains("ETA 00:05"));
    }

    #[test]
    fn lookup_json_sorts_video_formats_first() {
        let json = r#"{"id":"abc","title":"Demo","duration":65,"extractor_key":"Test","formats":[
            {"format_id":"140","ext":"m4a","acodec":"mp4a.40.2","vcodec":"none","height":null,"filesize":1000},
            {"format_id":"137","ext":"mp4","acodec":"none","vcodec":"avc1.640028","height":1080,"fps":30,"filesize":5000}
        ]}"#;
        let info = parse_lookup_json(json).unwrap();
        assert_eq!(info.title, "Demo");
        assert_eq!(info.formats.len(), 2);
        assert_eq!(info.formats[0].id, "137");
        assert!(info.formats[0].needs_audio());
        assert!(!info.formats[1].has_video());
        assert_eq!(info.duration_label().unwrap(), "01:05");
    }

    #[test]
    fn number_and_byte_formatting_match_expectations() {
        assert_eq!(trim_number(1.5, 2), "1.5");
        assert_eq!(trim_number(0.5, 2), "0.5");
        assert_eq!(trim_number(2.0, 3), "2");
        assert_eq!(format_bytes(1024.0), "1 KB");
        assert_eq!(format_bytes(1536.0), "1.5 KB");
        assert_eq!(format_clock(3661.0), "01:01:01");
    }

    #[test]
    fn hardware_encoders_build_expected_quality_args() {
        let mut spec = FfmpegSpec::default();
        spec.video_codec = "h264_nvenc".into();
        spec.preset = default_preset_for("h264_nvenc").into();
        let args = build_ffmpeg_args(&spec, "in.mp4", "out.mp4", None);
        assert!(args.windows(2).any(|w| w == ["-rc", "vbr"]));
        assert!(args.windows(2).any(|w| w == ["-cq", "23"]));
        assert!(args.windows(2).any(|w| w == ["-b:v", "0"]));
        assert!(args.windows(2).any(|w| w == ["-preset", "p4"]));

        spec.video_codec = "hevc_qsv".into();
        spec.quality = 27;
        spec.preset = default_preset_for("hevc_qsv").into();
        let args = build_ffmpeg_args(&spec, "in.mp4", "out.mp4", None);
        assert!(args.windows(2).any(|w| w == ["-c:v", "hevc_qsv"]));
        assert!(args.windows(2).any(|w| w == ["-global_quality", "27"]));
        assert!(args.windows(2).any(|w| w == ["-preset", "medium"]));

        spec.video_codec = "av1_amf".into();
        spec.quality = 30;
        spec.preset = default_preset_for("av1_amf").into();
        let args = build_ffmpeg_args(&spec, "in.mp4", "out.mp4", None);
        assert!(args.windows(2).any(|w| w == ["-rc", "qvbr"]));
        assert!(args.windows(2).any(|w| w == ["-qvbr_quality_level", "30"]));
        assert!(args.windows(2).any(|w| w == ["-preset", "balanced"]));

        spec.video_codec = "h264_mediacodec".into();
        spec.video_bitrate = "5M".into();
        spec.preset = default_preset_for("h264_mediacodec").into();
        let args = build_ffmpeg_args(&spec, "in.mp4", "out.mp4", None);
        assert!(args.windows(2).any(|w| w == ["-c:v", "h264_mediacodec"]));
        assert!(args.windows(2).any(|w| w == ["-bitrate_mode", "vbr"]));
        assert!(args.windows(2).any(|w| w == ["-b:v", "5M"]));
    }

    #[test]
    fn hardware_platform_bitrate_and_container_validation() {
        let mut spec = FfmpegSpec::default();
        spec.input = "in.mp4".into();
        spec.output_dir = "out".into();

        spec.video_codec = "h264_mediacodec".into();
        let result = validate_ffmpeg(&spec, "Windows");
        assert!(result.errors.iter().any(|e| e.contains("only available on Android")));

        spec.video_codec = "hevc_amf".into();
        let result = validate_ffmpeg(&spec, "Android");
        assert!(result.errors.iter().any(|e| e.contains("AMD AMF") && e.contains("not available on Android")));

        spec.video_codec = "h264_mediacodec".into();
        spec.video_bitrate = String::new();
        let result = validate_ffmpeg(&spec, "Android");
        assert!(result.errors.iter().any(|e| e.contains("video bitrate")));

        spec.video_bitrate = "4M".into();
        let result = validate_ffmpeg(&spec, "Android");
        assert!(result.errors.is_empty(), "unexpected errors: {:?}", result.errors);
        assert!(result.warnings.iter().any(|w| w.contains("MediaCodec")));

        spec.pixel_format = "yuv444p".into();
        let result = validate_ffmpeg(&spec, "Android");
        assert!(result.errors.iter().any(|e| e.contains("4:2:0")));

        spec.pixel_format = "auto".into();
        spec.container = "webm".into();
        spec.video_codec = "av1_nvenc".into();
        let result = validate_ffmpeg(&spec, "Windows");
        assert!(result.errors.is_empty(), "unexpected errors: {:?}", result.errors);

        spec.video_codec = "vp9_mediacodec".into();
        let result = validate_ffmpeg(&spec, "Android");
        assert!(result.errors.is_empty(), "unexpected errors: {:?}", result.errors);

        assert!(codec_fits_container("av1_qsv", "webm"));
        assert!(!codec_fits_container("h264_qsv", "webm"));
        assert_eq!(default_preset_for("av1_amf"), "balanced");
        assert_eq!(presets_for("h264_qsv")[0], "veryfast");
    }
}
