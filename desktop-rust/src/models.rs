use serde::{Deserialize, Serialize};

#[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug, Default)]
#[serde(rename_all = "snake_case")]
pub enum ThemeMode {
    #[default]
    System,
    Light,
    Dark,
}

impl ThemeMode {
    pub const ALL: [ThemeMode; 3] = [ThemeMode::System, ThemeMode::Light, ThemeMode::Dark];
    pub fn label(self) -> &'static str {
        match self {
            ThemeMode::System => "Follow system",
            ThemeMode::Light => "Light",
            ThemeMode::Dark => "Dark",
        }
    }
    pub fn description(self) -> &'static str {
        match self {
            ThemeMode::System => "Match the light or dark setting of this device.",
            ThemeMode::Light => "Warm paper surfaces with copper controls.",
            ThemeMode::Dark => "Low-glare ink surfaces for editing in the dark.",
        }
    }
}

#[derive(Clone, Copy)]
pub struct ContainerInfo {
    pub id: &'static str,
    pub label: &'static str,
    pub extension: &'static str,
    pub audio_only: bool,
    pub gif: bool,
    pub fast_start: bool,
}

pub const CONTAINERS: [ContainerInfo; 12] = [
    ContainerInfo { id: "mp4", label: "MP4", extension: "mp4", audio_only: false, gif: false, fast_start: true },
    ContainerInfo { id: "mkv", label: "MKV (Matroska)", extension: "mkv", audio_only: false, gif: false, fast_start: false },
    ContainerInfo { id: "mov", label: "MOV (QuickTime)", extension: "mov", audio_only: false, gif: false, fast_start: true },
    ContainerInfo { id: "webm", label: "WebM", extension: "webm", audio_only: false, gif: false, fast_start: false },
    ContainerInfo { id: "avi", label: "AVI", extension: "avi", audio_only: false, gif: false, fast_start: false },
    ContainerInfo { id: "gif", label: "GIF (animated image)", extension: "gif", audio_only: false, gif: true, fast_start: false },
    ContainerInfo { id: "mp3", label: "MP3 audio", extension: "mp3", audio_only: true, gif: false, fast_start: false },
    ContainerInfo { id: "m4a", label: "M4A audio", extension: "m4a", audio_only: true, gif: false, fast_start: false },
    ContainerInfo { id: "flac", label: "FLAC lossless audio", extension: "flac", audio_only: true, gif: false, fast_start: false },
    ContainerInfo { id: "wav", label: "WAV uncompressed audio", extension: "wav", audio_only: true, gif: false, fast_start: false },
    ContainerInfo { id: "opus", label: "Opus audio", extension: "opus", audio_only: true, gif: false, fast_start: false },
    ContainerInfo { id: "ogg", label: "OGG Vorbis audio", extension: "ogg", audio_only: true, gif: false, fast_start: false },
];

pub fn container_by_id(id: &str) -> ContainerInfo {
    CONTAINERS.iter().copied().find(|c| c.id == id).unwrap_or(CONTAINERS[0])
}

pub fn audio_codecs_for(container_id: &str) -> Vec<&'static str> {
    match container_id {
        "mp3" => vec!["libmp3lame", "copy"],
        "m4a" => vec!["aac", "alac", "copy"],
        "flac" => vec!["flac", "copy"],
        "wav" => vec!["pcm_s16le", "copy"],
        "opus" => vec!["libopus", "copy"],
        "ogg" => vec!["libvorbis", "libopus", "flac", "copy"],
        _ => vec![],
    }
}

pub fn suggested_audio_codec(container_id: &str) -> &'static str {
    match container_id {
        "mp3" => "libmp3lame",
        "m4a" => "aac",
        "flac" => "flac",
        "wav" => "pcm_s16le",
        "opus" => "libopus",
        "ogg" => "libvorbis",
        _ => "aac",
    }
}

macro_rules! simple_enum {
    ($name:ident { $($variant:ident => $label:expr),+ $(,)? }) => {
        #[derive(Serialize, Deserialize, Clone, Copy, PartialEq, Eq, Debug)]
        #[serde(rename_all = "snake_case")]
        pub enum $name { $($variant),+ }
        impl $name {
            #[allow(dead_code)]
            pub const ALL: &'static [$name] = &[$($name::$variant),+];
            #[allow(dead_code)]
            pub fn label(self) -> &'static str {
                match self { $($name::$variant => $label),+ }
            }
        }
    };
}

simple_enum!(VideoMode { Copy => "Copy", Encode => "Encode", Disable => "Off" });
simple_enum!(AudioMode { Copy => "Copy", Encode => "Encode", Disable => "Off" });
simple_enum!(RateControl { Quality => "Quality", Bitrate => "Bitrate" });
simple_enum!(CustomScaleMode { Fit => "Fit with letterbox", Fill => "Fill and crop", Stretch => "Stretch" });
simple_enum!(FpsMode { Keep => "Keep source", Set => "Set frame rate" });
simple_enum!(SubtitleMode { Disable => "Drop subtitles", Copy => "Keep subtitles" });
simple_enum!(WatermarkPosition {
    TopLeft => "Top left",
    TopRight => "Top right",
    BottomLeft => "Bottom left",
    BottomRight => "Bottom right",
    Center => "Center",
});
simple_enum!(RotationMode {
    None => "No rotation",
    Rotate90Cw => "Rotate 90° clockwise",
    Rotate90Ccw => "Rotate 90° counterclockwise",
    Rotate180 => "Rotate 180°",
    FlipHorizontal => "Flip horizontally",
    FlipVertical => "Flip vertically",
});
simple_enum!(ResolutionMode {
    Keep => "Original size",
    P2160 => "2160p (4K)",
    P1440 => "1440p (QHD)",
    P1080 => "1080p (Full HD)",
    P720 => "720p (HD)",
    P480 => "480p",
    P360 => "360p",
    Custom => "Custom size",
});

impl ResolutionMode {
    pub fn height(self) -> Option<u32> {
        match self {
            ResolutionMode::P2160 => Some(2160),
            ResolutionMode::P1440 => Some(1440),
            ResolutionMode::P1080 => Some(1080),
            ResolutionMode::P720 => Some(720),
            ResolutionMode::P480 => Some(480),
            ResolutionMode::P360 => Some(360),
            _ => None,
        }
    }
}

simple_enum!(DownloadMode {
    VideoAudio => "Video + audio",
    VideoOnly => "Video only",
    AudioOnly => "Audio only",
});

simple_enum!(YtQuality {
    Best => "Best available",
    Q2160 => "Up to 2160p (4K)",
    Q1440 => "Up to 1440p (QHD)",
    Q1080 => "Up to 1080p (Full HD)",
    Q720 => "Up to 720p (HD)",
    Q480 => "Up to 480p",
    Q360 => "Up to 360p",
});

impl YtQuality {
    pub fn id(self) -> &'static str {
        match self {
            YtQuality::Best => "best",
            YtQuality::Q2160 => "2160",
            YtQuality::Q1440 => "1440",
            YtQuality::Q1080 => "1080",
            YtQuality::Q720 => "720",
            YtQuality::Q480 => "480",
            YtQuality::Q360 => "360",
        }
    }
    pub fn from_id(id: &str) -> Self {
        match id {
            "2160" => YtQuality::Q2160,
            "1440" => YtQuality::Q1440,
            "1080" => YtQuality::Q1080,
            "720" => YtQuality::Q720,
            "480" => YtQuality::Q480,
            "360" => YtQuality::Q360,
            _ => YtQuality::Best,
        }
    }
    pub fn height(self) -> Option<u32> {
        match self {
            YtQuality::Q2160 => Some(2160),
            YtQuality::Q1440 => Some(1440),
            YtQuality::Q1080 => Some(1080),
            YtQuality::Q720 => Some(720),
            YtQuality::Q480 => Some(480),
            YtQuality::Q360 => Some(360),
            YtQuality::Best => None,
        }
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum CodecPlatform { All, Desktop, Android }

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum QualityFlag { Crf, Cq, Qvbr, Icq, Qscale, Bitrate, None }
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum PresetStyle { X264, Nvenc, Qsv, Amf, None }

#[derive(Clone, Copy)]
pub struct VideoCodecInfo {
    pub id: &'static str,
    pub label: &'static str,
    pub quality_flag: QualityFlag,
    pub min_quality: i32,
    pub max_quality: i32,
    pub default_quality: i32,
    pub preset_style: PresetStyle,
    pub supports_preset: bool,
    pub supports_tune: bool,
    pub supports_profile: bool,
    pub supports_level: bool,
    pub supports_bitrate: bool,
    pub platform: CodecPlatform,
    pub note: &'static str,
}

pub const DEFAULT_VIDEO_CODEC: &str = "libx264";
pub const X264_PRESETS: [&str; 9] = ["ultrafast", "superfast", "veryfast", "faster", "fast", "medium", "slow", "slower", "veryslow"];
pub const NVENC_PRESETS: [&str; 7] = ["p1", "p2", "p3", "p4", "p5", "p6", "p7"];
pub const QSV_PRESETS: [&str; 7] = ["veryfast", "faster", "fast", "medium", "slow", "slower", "veryslow"];
pub const AMF_PRESETS: [&str; 4] = ["speed", "balanced", "quality", "high_quality"];
pub const H264_PROFILES: [&str; 4] = ["auto", "baseline", "main", "high"];
pub const HEVC_PROFILES: [&str; 3] = ["auto", "main", "main10"];
pub const H264_LEVELS: [&str; 6] = ["auto", "3.1", "4.0", "4.1", "4.2", "5.1"];
pub const PIXEL_FORMATS: [&str; 7] = ["auto", "yuv420p", "yuv422p", "yuv444p", "yuv420p10le", "yuv422p10le", "yuv444p10le"];
pub const LOG_LEVELS: [&str; 5] = ["error", "warning", "info", "verbose", "debug"];

macro_rules! codec {
    ($id:expr, $label:expr, $qf:expr, $min:expr, $max:expr, $def:expr, $ps:expr, $pre:expr, $tune:expr, $prof:expr, $lvl:expr, $br:expr, $note:expr) => {
        codec!($id, $label, $qf, $min, $max, $def, $ps, $pre, $tune, $prof, $lvl, $br, CodecPlatform::All, $note)
    };
    ($id:expr, $label:expr, $qf:expr, $min:expr, $max:expr, $def:expr, $ps:expr, $pre:expr, $tune:expr, $prof:expr, $lvl:expr, $br:expr, $platform:expr, $note:expr) => {
        VideoCodecInfo {
            id: $id, label: $label, quality_flag: $qf, min_quality: $min, max_quality: $max, default_quality: $def,
            preset_style: $ps, supports_preset: $pre, supports_tune: $tune, supports_profile: $prof,
            supports_level: $lvl, supports_bitrate: $br, platform: $platform, note: $note,
        }
    };
}

pub const VIDEO_CODECS: [VideoCodecInfo; 20] = [
    codec!("libx264", "H.264 (libx264)", QualityFlag::Crf, 0, 51, 23, PresetStyle::X264, true, true, true, true, true, "Plays almost everywhere. Lower quality values mean higher quality."),
    codec!("libx265", "H.265 / HEVC (libx265)", QualityFlag::Crf, 0, 51, 28, PresetStyle::X264, true, true, true, false, true, "Smaller files than H.264, slower to encode and less widely supported."),
    codec!("libvpx-vp9", "VP9 (libvpx-vp9)", QualityFlag::Crf, 0, 63, 32, PresetStyle::None, false, false, false, false, true, "Open codec for WebM and MKV. Good compression, slower than H.264."),
    codec!("libvpx", "VP8 (libvpx)", QualityFlag::Crf, 4, 63, 30, PresetStyle::None, false, false, false, false, true, "Older WebM codec for broad browser compatibility."),
    codec!("libaom-av1", "AV1 (libaom-av1)", QualityFlag::Crf, 0, 63, 32, PresetStyle::None, false, false, false, false, true, "Royalty-free AV1. Very slow in software; use short clips."),
    codec!("h264_nvenc", "H.264 (NVIDIA NVENC)", QualityFlag::Cq, 0, 51, 23, PresetStyle::Nvenc, true, false, true, false, true, CodecPlatform::Desktop, "Fast hardware encoding on supported NVIDIA GPUs."),
    codec!("hevc_nvenc", "H.265 (NVIDIA NVENC)", QualityFlag::Cq, 0, 51, 28, PresetStyle::Nvenc, true, false, true, false, true, CodecPlatform::Desktop, "Fast hardware HEVC on supported NVIDIA GPUs."),
    codec!("av1_nvenc", "AV1 (NVIDIA NVENC)", QualityFlag::Cq, 0, 63, 32, PresetStyle::Nvenc, true, false, false, false, true, CodecPlatform::Desktop, "Hardware AV1 encoding on supported NVIDIA GPUs."),
    codec!("h264_qsv", "H.264 (Intel Quick Sync)", QualityFlag::Icq, 1, 51, 23, PresetStyle::Qsv, true, false, true, false, true, CodecPlatform::Desktop, "Fast hardware encoding on supported Intel GPUs with Quick Sync Video."),
    codec!("hevc_qsv", "H.265 (Intel Quick Sync)", QualityFlag::Icq, 1, 51, 28, PresetStyle::Qsv, true, false, true, false, true, CodecPlatform::Desktop, "Hardware HEVC on supported Intel GPUs with Quick Sync Video."),
    codec!("av1_qsv", "AV1 (Intel Quick Sync)", QualityFlag::Icq, 1, 51, 32, PresetStyle::Qsv, true, false, false, false, true, CodecPlatform::Desktop, "Hardware AV1 on newer Intel GPUs with Quick Sync Video."),
    codec!("h264_amf", "H.264 (AMD AMF)", QualityFlag::Qvbr, 0, 51, 23, PresetStyle::Amf, true, false, false, false, true, CodecPlatform::Desktop, "Fast hardware encoding on supported AMD GPUs with AMF."),
    codec!("hevc_amf", "H.265 (AMD AMF)", QualityFlag::Qvbr, 0, 51, 28, PresetStyle::Amf, true, false, false, false, true, CodecPlatform::Desktop, "Hardware HEVC on supported AMD GPUs with AMF."),
    codec!("av1_amf", "AV1 (AMD AMF)", QualityFlag::Qvbr, 0, 51, 32, PresetStyle::Amf, true, false, false, false, true, CodecPlatform::Desktop, "Hardware AV1 on supported AMD GPUs with AMF."),
    codec!("h264_mediacodec", "H.264 (Android MediaCodec)", QualityFlag::Bitrate, 0, 0, 0, PresetStyle::None, false, false, false, false, true, CodecPlatform::Android, "Fast hardware encoding through Android MediaCodec. Set a bitrate; support varies by phone."),
    codec!("hevc_mediacodec", "H.265 (Android MediaCodec)", QualityFlag::Bitrate, 0, 0, 0, PresetStyle::None, false, false, false, false, true, CodecPlatform::Android, "Hardware HEVC through Android MediaCodec. Set a bitrate; support varies by phone."),
    codec!("av1_mediacodec", "AV1 (Android MediaCodec)", QualityFlag::Bitrate, 0, 0, 0, PresetStyle::None, false, false, false, false, true, CodecPlatform::Android, "Hardware AV1 through Android MediaCodec. Only newer phones have an AV1 encoder."),
    codec!("vp9_mediacodec", "VP9 (Android MediaCodec)", QualityFlag::Bitrate, 0, 0, 0, PresetStyle::None, false, false, false, false, true, CodecPlatform::Android, "Hardware VP9 through Android MediaCodec. Set a bitrate; support varies by phone."),
    codec!("mpeg4", "MPEG-4 Part 2", QualityFlag::Qscale, 1, 31, 5, PresetStyle::None, false, false, false, false, true, "Legacy codec for old players. Quality scale runs from 1 (best) to 31."),
    codec!("gif", "GIF", QualityFlag::None, 0, 0, 0, PresetStyle::None, false, false, false, false, false, "Animated GIF uses its own palette. Frame rate and size matter most."),
];

pub fn video_codec_by_id(id: &str) -> VideoCodecInfo {
    VIDEO_CODECS.iter().copied().find(|c| c.id == id).unwrap_or(VIDEO_CODECS[0])
}

pub fn presets_for(codec_id: &str) -> Vec<&'static str> {
    match video_codec_by_id(codec_id).preset_style {
        PresetStyle::X264 => X264_PRESETS.to_vec(),
        PresetStyle::Nvenc => NVENC_PRESETS.to_vec(),
        PresetStyle::Qsv => QSV_PRESETS.to_vec(),
        PresetStyle::Amf => AMF_PRESETS.to_vec(),
        PresetStyle::None => vec![],
    }
}

pub fn default_preset_for(codec_id: &str) -> &'static str {
    match video_codec_by_id(codec_id).preset_style {
        PresetStyle::X264 => "medium",
        PresetStyle::Nvenc => "p4",
        PresetStyle::Qsv => "medium",
        PresetStyle::Amf => "balanced",
        PresetStyle::None => "",
    }
}

pub fn profiles_for(codec_id: &str) -> Vec<&'static str> {
    match codec_id {
        "libx264" | "h264_nvenc" | "h264_qsv" => H264_PROFILES.to_vec(),
        "libx265" | "hevc_nvenc" | "hevc_qsv" => HEVC_PROFILES.to_vec(),
        _ => vec!["auto"],
    }
}

pub fn codec_fits_container(codec_id: &str, container_id: &str) -> bool {
    let container = container_by_id(container_id);
    if container.audio_only { return false; }
    if container.gif { return codec_id == "gif"; }
    match container_id {
        "webm" => matches!(codec_id, "libvpx-vp9" | "libvpx" | "libaom-av1" | "av1_nvenc" | "av1_qsv" | "av1_amf" | "av1_mediacodec" | "vp9_mediacodec"),
        "mp4" | "mov" => matches!(codec_id, "libx264" | "libx265" | "h264_nvenc" | "hevc_nvenc" | "av1_nvenc" | "h264_qsv" | "hevc_qsv" | "av1_qsv" | "h264_amf" | "hevc_amf" | "av1_amf" | "h264_mediacodec" | "hevc_mediacodec" | "av1_mediacodec" | "vp9_mediacodec" | "libaom-av1" | "libvpx-vp9" | "mpeg4"),
        _ => codec_id != "gif",
    }
}

pub fn levels_for(codec_id: &str) -> Vec<&'static str> {
    if codec_id == "libx264" { H264_LEVELS.to_vec() } else { vec!["auto"] }
}

#[derive(Clone, Copy)]
pub struct AudioCodecInfo {
    pub id: &'static str,
    pub label: &'static str,
    #[allow(dead_code)]
    pub lossless: bool,
    pub supports_bitrate: bool,
}

pub const AUDIO_CODECS: [AudioCodecInfo; 8] = [
    AudioCodecInfo { id: "aac", label: "AAC", lossless: false, supports_bitrate: true },
    AudioCodecInfo { id: "libmp3lame", label: "MP3 (libmp3lame)", lossless: false, supports_bitrate: true },
    AudioCodecInfo { id: "libopus", label: "Opus (libopus)", lossless: false, supports_bitrate: true },
    AudioCodecInfo { id: "libvorbis", label: "Vorbis (libvorbis)", lossless: false, supports_bitrate: true },
    AudioCodecInfo { id: "ac3", label: "AC-3 (Dolby Digital)", lossless: false, supports_bitrate: true },
    AudioCodecInfo { id: "flac", label: "FLAC (lossless)", lossless: true, supports_bitrate: false },
    AudioCodecInfo { id: "alac", label: "ALAC (lossless)", lossless: true, supports_bitrate: false },
    AudioCodecInfo { id: "pcm_s16le", label: "PCM 16-bit (WAV)", lossless: true, supports_bitrate: false },
];

pub fn audio_codec_by_id(id: &str) -> AudioCodecInfo {
    AUDIO_CODECS.iter().copied().find(|c| c.id == id).unwrap_or(AUDIO_CODECS[0])
}

pub const AUDIO_BITRATES: [&str; 7] = ["64k", "96k", "128k", "160k", "192k", "256k", "320k"];
pub const SAMPLE_RATES: [&str; 5] = ["auto", "32000", "44100", "48000", "96000"];
pub const CHANNEL_OPTIONS: [&str; 4] = ["auto", "1", "2", "6"];

pub fn channel_label(value: &str) -> &'static str {
    match value {
        "1" => "Mono",
        "2" => "Stereo",
        "6" => "5.1 surround",
        _ => "Same as source",
    }
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(default)]
pub struct FfmpegSpec {
    pub input: String,
    pub output_dir: String,
    pub output_name: String,
    pub overwrite: bool,
    pub container: String,
    pub video_mode: VideoMode,
    pub video_codec: String,
    pub rate_control: RateControl,
    pub quality: i32,
    pub video_bitrate: String,
    pub video_min_rate: String,
    pub video_max_rate: String,
    pub video_buffer_size: String,
    pub preset: String,
    pub tune: String,
    pub profile: String,
    pub level: String,
    pub pixel_format: String,
    pub resolution: ResolutionMode,
    pub custom_width: String,
    pub custom_height: String,
    pub custom_scale_mode: CustomScaleMode,
    pub fps_mode: FpsMode,
    pub fps: String,
    pub fast_start: bool,
    pub audio_mode: AudioMode,
    pub audio_codec: String,
    pub audio_bitrate: String,
    pub audio_sample_rate: String,
    pub audio_channels: String,
    pub audio_volume: i32,
    pub loudnorm: bool,
    pub start_time: String,
    pub duration: String,
    pub crop_enabled: bool,
    pub crop_width: String,
    pub crop_height: String,
    pub crop_x: String,
    pub crop_y: String,
    pub rotation: RotationMode,
    pub speed: f32,
    pub brightness: i32,
    pub contrast: i32,
    pub saturation: i32,
    pub deinterlace: bool,
    pub denoise: bool,
    pub watermark_enabled: bool,
    pub watermark_path: String,
    pub watermark_position: WatermarkPosition,
    pub watermark_opacity: i32,
    pub subtitle_mode: SubtitleMode,
    pub remove_metadata: bool,
    pub metadata_title: String,
    pub metadata_artist: String,
    pub threads: String,
    pub log_level: String,
    pub extra_input_args: String,
    pub extra_output_args: String,
}

impl Default for FfmpegSpec {
    fn default() -> Self {
        Self {
            input: String::new(), output_dir: String::new(), output_name: "output".into(), overwrite: true,
            container: "mp4".into(), video_mode: VideoMode::Encode, video_codec: "libx264".into(),
            rate_control: RateControl::Quality, quality: 23, video_bitrate: "4M".into(),
            video_min_rate: String::new(), video_max_rate: String::new(), video_buffer_size: String::new(),
            preset: "medium".into(), tune: "none".into(), profile: "auto".into(), level: "auto".into(),
            pixel_format: "yuv420p".into(), resolution: ResolutionMode::Keep, custom_width: "1280".into(),
            custom_height: "720".into(), custom_scale_mode: CustomScaleMode::Fit, fps_mode: FpsMode::Keep,
            fps: "30".into(), fast_start: true, audio_mode: AudioMode::Encode, audio_codec: "aac".into(),
            audio_bitrate: "192k".into(), audio_sample_rate: "auto".into(), audio_channels: "auto".into(),
            audio_volume: 100, loudnorm: false, start_time: String::new(), duration: String::new(),
            crop_enabled: false, crop_width: "1280".into(), crop_height: "720".into(), crop_x: "0".into(),
            crop_y: "0".into(), rotation: RotationMode::None, speed: 1.0, brightness: 0, contrast: 0,
            saturation: 100, deinterlace: false, denoise: false, watermark_enabled: false,
            watermark_path: String::new(), watermark_position: WatermarkPosition::BottomRight,
            watermark_opacity: 100, subtitle_mode: SubtitleMode::Disable, remove_metadata: false,
            metadata_title: String::new(), metadata_artist: String::new(), threads: String::new(),
            log_level: "info".into(), extra_input_args: String::new(), extra_output_args: String::new(),
        }
    }
}

impl FfmpegSpec {
    pub fn keep_source_fields(&self) -> FfmpegSpec {
        FfmpegSpec {
            input: self.input.clone(), output_dir: self.output_dir.clone(), output_name: self.output_name.clone(),
            overwrite: self.overwrite, start_time: self.start_time.clone(), duration: self.duration.clone(),
            ..FfmpegSpec::default()
        }
    }
    pub fn has_video_adjustments(&self) -> bool {
        self.crop_enabled || self.resolution != ResolutionMode::Keep || self.fps_mode == FpsMode::Set
            || self.rotation != RotationMode::None || self.speed != 1.0 || self.brightness != 0
            || self.contrast != 0 || self.saturation != 100 || self.deinterlace || self.denoise
            || self.watermark_enabled
    }
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(default)]
pub struct YtDlpSpec {
    pub url: String,
    pub mode: DownloadMode,
    pub quality: String,
    pub format_id: String,
    pub format_has_video: bool,
    pub format_needs_audio: bool,
    pub custom_format: String,
    pub merge_container: String,
    pub audio_format: String,
    pub audio_quality: i32,
    pub output_dir: String,
    pub output_template: String,
    pub smart_naming_preset: Option<i32>, // 0=Video Title, 1=Title+Channel, 2=ID+Title
    pub playlist: bool,
    pub playlist_items: String,
    pub subtitles: bool,
    pub auto_subtitles: bool,
    pub subtitle_langs: String,
    pub embed_subtitles: bool,
    pub embed_thumbnail: bool,
    pub embed_metadata: bool,
    pub write_thumbnail: bool,
    pub write_description: bool,
    pub write_info_json: bool,
    pub restrict_filenames: bool,
    pub concurrent_fragments: i32,
    pub retries: i32,
    pub rate_limit: String,
    pub cookies_from_browser: String,
    pub cookies_file: String,
    pub extra_args: String,
}

impl Default for YtDlpSpec {
    fn default() -> Self {
        Self {
            url: String::new(), mode: DownloadMode::VideoAudio, quality: "best".into(), format_id: String::new(),
            format_has_video: false, format_needs_audio: false, custom_format: String::new(),
            merge_container: "mp4".into(), audio_format: "mp3".into(), audio_quality: 0, output_dir: String::new(),
            output_template: "%(title).120B [%(id)s].%(ext)s".into(), smart_naming_preset: None,
            playlist: false, playlist_items: String::new(),
            subtitles: false, auto_subtitles: false, subtitle_langs: "en".into(), embed_subtitles: false,
            embed_thumbnail: false, embed_metadata: false, write_thumbnail: false, write_description: false,
            write_info_json: false, restrict_filenames: false, concurrent_fragments: 4, retries: 10,
            rate_limit: String::new(), cookies_from_browser: "none".into(), cookies_file: String::new(),
            extra_args: String::new(),
        }
    }
}

simple_enum!(CombineMode { Copy => "Copy streams", Reencode => "Re-encode" });
simple_enum!(SplitMode { Segments => "Fixed length segments", Ranges => "Custom ranges" });

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(default)]
pub struct CombineSpec {
    pub inputs: Vec<String>,
    pub output_dir: String,
    pub output_name: String,
    pub overwrite: bool,
    pub container: String,
    pub mode: CombineMode,
    pub quality: i32,
    pub preset: String,
    pub audio_bitrate: String,
    pub extra_args: String,
}

impl Default for CombineSpec {
    fn default() -> Self {
        Self {
            inputs: Vec::new(),
            output_dir: String::new(),
            output_name: "combined".into(),
            overwrite: true,
            container: "mp4".into(),
            mode: CombineMode::Copy,
            quality: 23,
            preset: "medium".into(),
            audio_bitrate: "192k".into(),
            extra_args: String::new(),
        }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug)]
#[serde(default)]
pub struct SplitSpec {
    pub input: String,
    pub output_dir: String,
    pub output_name: String,
    pub overwrite: bool,
    pub mode: SplitMode,
    pub segment_seconds: String,
    pub ranges: String,
    pub container: String,
    pub reencode: bool,
    pub quality: i32,
    pub preset: String,
    pub audio_bitrate: String,
    pub extra_args: String,
}

impl Default for SplitSpec {
    fn default() -> Self {
        Self {
            input: String::new(),
            output_dir: String::new(),
            output_name: "part".into(),
            overwrite: true,
            mode: SplitMode::Segments,
            segment_seconds: "60".into(),
            ranges: String::new(),
            container: "mp4".into(),
            reencode: false,
            quality: 23,
            preset: "medium".into(),
            audio_bitrate: "192k".into(),
            extra_args: String::new(),
        }
    }
}

/// Containers offered for Combine and Split. Animated GIF is left out because the
/// concat demuxer and the segment muxer do not produce useful GIF output.
pub fn combine_split_containers() -> Vec<ContainerInfo> {
    CONTAINERS.iter().copied().filter(|c| !c.gif).collect()
}

pub const MERGE_CONTAINERS: [(&str, &str); 4] = [("mp4", "MP4"), ("mkv", "MKV"), ("webm", "WebM"), ("auto", "Let yt-dlp choose")];
pub const YT_AUDIO_FORMATS: [(&str, &str); 7] = [
    ("mp3", "MP3"), ("m4a", "M4A (AAC)"), ("opus", "Opus"), ("flac", "FLAC"), ("wav", "WAV"),
    ("vorbis", "Vorbis"), ("best", "Keep original audio"),
];
pub const COOKIE_BROWSERS: [(&str, &str); 5] = [("none", "None"), ("chrome", "Chrome"), ("edge", "Edge"), ("firefox", "Firefox"), ("brave", "Brave")];

#[derive(Clone, Debug, Default)]
#[allow(dead_code)]
pub struct VideoFormatInfo {
    pub id: String,
    pub ext: String,
    pub width: Option<i64>,
    pub height: Option<i64>,
    pub fps: Option<f64>,
    pub vcodec: Option<String>,
    pub acodec: Option<String>,
    pub filesize: Option<i64>,
    pub note: Option<String>,
    pub tbr: Option<f64>,
    pub protocol: Option<String>,
}

impl VideoFormatInfo {
    pub fn has_video(&self) -> bool {
        self.vcodec.as_deref().map(|v| !v.trim().is_empty() && v != "none").unwrap_or(false)
    }
    pub fn has_audio(&self) -> bool {
        self.acodec.as_deref().map(|v| !v.trim().is_empty() && v != "none").unwrap_or(false)
    }
    pub fn needs_audio(&self) -> bool { self.has_video() && !self.has_audio() }
    pub fn short_codec(&self) -> String {
        let v = if self.has_video() {
            let vc = self.vcodec.clone().unwrap_or_default();
            if vc.starts_with("avc") || vc.starts_with("h264") { Some("H.264".to_string()) }
            else if vc.starts_with("hev") || vc.starts_with("h265") { Some("H.265".to_string()) }
            else if vc.starts_with("vp9") { Some("VP9".to_string()) }
            else if vc.starts_with("vp8") { Some("VP8".to_string()) }
            else if vc.starts_with("av01") || vc.starts_with("av1") { Some("AV1".to_string()) }
            else { Some(vc.split('.').next().unwrap_or("").chars().take(8).collect()) }
        } else { None };
        let a = if self.has_audio() {
            let ac = self.acodec.clone().unwrap_or_default();
            if ac.starts_with("mp4a") { Some("AAC".to_string()) }
            else if ac.starts_with("opus") { Some("Opus".to_string()) }
            else if ac.starts_with("vorbis") { Some("Vorbis".to_string()) }
            else if ac.starts_with("mp3") { Some("MP3".to_string()) }
            else { Some(ac.split('.').next().unwrap_or("").chars().take(8).collect()) }
        } else { None };
        let parts: Vec<String> = [v, a].into_iter().flatten().collect();
        if parts.is_empty() { "Storyboard / metadata".to_string() } else { parts.join(" + ") }
    }
    pub fn label(&self) -> String {
        let size_text = self.filesize.map(|f| format!(" · {}", format_bytes(f as f64))).unwrap_or_default();
        let fps_text = self.fps.filter(|f| *f > 0.0).map(|f| format!(" · {} fps", trim_number(f, 2))).unwrap_or_default();
        let res = match self.height {
            Some(h) if h > 0 => format!("{h}p"),
            _ => self.note.clone().unwrap_or_else(|| "Audio".to_string()),
        };
        let prefix = if self.has_video() { res } else { "Audio only".to_string() };
        format!("{prefix} · {} · .{}{}{}  [{}]", self.short_codec(), self.ext, fps_text, size_text, self.id)
    }
}

#[derive(Clone, Debug, Default)]
#[allow(dead_code)]
pub struct VideoInfo {
    pub id: String,
    pub title: String,
    pub uploader: Option<String>,
    pub duration_seconds: Option<f64>,
    pub thumbnail_url: Option<String>,
    pub webpage_url: Option<String>,
    pub extractor: Option<String>,
    pub formats: Vec<VideoFormatInfo>,
}

impl VideoInfo {
    pub fn duration_label(&self) -> Option<String> {
        self.duration_seconds.map(format_clock)
    }
}

#[derive(Clone, Debug, Default)]
pub struct ToolInfo {
    pub path: String,
    pub version: String,
}

#[derive(Clone, Debug, Default)]
pub struct ToolStatus {
    pub ffmpeg: Option<ToolInfo>,
    pub ffprobe: Option<ToolInfo>,
    pub yt_dlp: Option<ToolInfo>,
    pub loading: bool,
    pub error: Option<String>,
    pub can_install: bool,
}

impl ToolStatus {
    pub fn ffmpeg_ready(&self) -> bool { self.ffmpeg.is_some() }
    pub fn yt_dlp_ready(&self) -> bool { self.yt_dlp.is_some() }
    pub fn all_ready(&self) -> bool { self.ffmpeg_ready() && self.yt_dlp_ready() }
}

use crate::commands::{format_bytes, format_clock, trim_number};
