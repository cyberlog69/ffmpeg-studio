# FFmpeg Studio

FFmpeg Studio is a local media workbench for converting files with FFmpeg and downloading media with yt-dlp. The Windows desktop app is native Rust built with egui and eframe. The Android app is Kotlin with Jetpack Compose Material 3. Both share the Workshop Paper design language and the same feature set.

Repository: https://github.com/cyberlog69/ffmpeg-studio

## Screenshots

| Convert (dark) | Download (dark) |
| --- | --- |
| ![Convert screen](docs/screenshots/rust-convert.png) | ![Download screen](docs/screenshots/rust-download.png) |

| Jobs (dark) | Settings (light) |
| --- | --- |
| ![Jobs screen](docs/screenshots/rust-jobs.png) | ![Settings screen](docs/screenshots/rust-settings-light.png) |

All four captures are live windows from the Rust desktop build on Windows.

## What it does

### Convert

- Source path or native file picker, output name, output folder, extension preview, source duration via ffprobe.
- Trim start and duration.
- Container: MP4, MKV, MOV, WebM, AVI, GIF, MP3, M4A, WAV, FLAC, OGG, Opus.
- Video: encode or stream copy or no video, codec catalog (H.264, H.265, VP9, AV1 and more), quality or bitrate control, encoder preset, tune, profile, level, pixel format, resolution with aspect handling, frame rate.
- Audio: encode or stream copy or no audio, codec catalog, bitrate, sample rate, channels, volume, loudness normalisation.
- Filters: crop, rotation and flip, speed change with pitch-preserving audio, brightness, contrast, saturation, deinterlace, light denoise, watermark image with position and opacity.
- Subtitles: keep or drop, container-aware conversion notes.
- Metadata: remove metadata, title and artist tags.
- Advanced: FFmpeg log level, encoder threads, extra input and output arguments.
- Six presets: Web MP4, Compact 1080p H.265, GIF clip, MP3 audio, Remux to MKV, Archive MKV.
- Live command preview of the exact FFmpeg command plus validation errors, warnings and blocking tool messages before running.

### Download

- Media link, `Fetch formats` through yt-dlp, title, uploader, extractor, duration and stream list.
- Stream filters (all, video, audio only), explicit stream selection, hints when a stream needs an audio merge or is audio only.
- Video plus audio, video only or audio only; quality cap, merge container, audio format and quality, custom format selector.
- Filename template and output folder.
- Subtitles and extras: subtitles, auto subtitles, embed subtitles, subtitle languages, embed thumbnail, embed metadata, save thumbnail, save description, save info JSON, ASCII filenames.
- Playlist toggle and item ranges.
- Network and cookies: concurrent fragments, retries, speed limit, cookies from browser, cookies file, using the platform limits.
- Extra yt-dlp arguments.
- Live command preview and validation before running.

### Jobs

- Background queue for conversions and downloads with live progress, start and finish times, cancel, remove from history and clear finished.
- Each job keeps the exact command, the output log and the saved file path.
- Saved file actions: copy path, show in folder, export a copy.
- Empty state, running state, failure banner and cancelled state.

### Settings

- Appearance: follow system, light, dark; applies immediately and is remembered.
- Output folder for conversions and downloads.
- Tools: FFmpeg, ffprobe and yt-dlp status, versions and paths; Install or Repair tools and Update yt-dlp download from the official GitHub releases; Check again re-inspects.
- Device summary for the current platform.

## Repository layout

```
desktop-rust/          Windows desktop app (Rust, egui/eframe, rfd)
  assets/              Embedded Material Icons Round font and codepoints
  src/
    main.rs            eframe entry point and window setup
    app.rs             Studio state, settings persistence, events, job spawning
    models.rs          Catalogs and specs for FFmpeg and yt-dlp options
    commands.rs        Command builders, validation, parsing, presets, tests
    engine.rs          Tool discovery, execution, progress, installation
    theme.rs           Workshop Paper palettes, fonts, icons, egui styling
    ui/                Shell, Convert, Download, Jobs, Settings screens
composeApp/            Android app (Kotlin, Compose Material 3)
  src/commonMain       Shared models, command builder, controller and Compose UI
  src/androidMain      Android engine, platform actions, activity, resources
  src/commonTest       Command builder and controller unit tests
docs/screenshots/      Live captures of the Rust desktop app
scripts/               Windows tool setup, reusable Gradle cache, window capture
tools/bin/             Local Windows ffmpeg.exe, ffprobe.exe, yt-dlp.exe (gitignored)
```

The former Compose Desktop JVM target has been removed. Windows desktop is now the Rust crate; Android remains Kotlin Compose.

## Build the Windows desktop app

### Requirements

- Windows 10 or 11.
- Rust stable. The verified build used `rustc 1.101.0` and `cargo 1.101.0`.
- A linker. The simplest setup is the default MSVC toolchain with Visual Studio Build Tools. A GNU toolchain with an LLVM-MinGW linker also works; see the linker note below.
- FFmpeg, ffprobe and yt-dlp. Either run `scripts/setup-windows-tools.ps1` to put them in `tools/bin`, or let the app install them from Settings.

### Build and run

```powershell
cd desktop-rust
cargo build --release
.\target\release\ffmpeg-studio.exe
```

For day to day work:

```powershell
cargo check
cargo test
cargo run
```

### Tool discovery order

The app looks for `ffmpeg.exe`, `ffprobe.exe` and `yt-dlp.exe` in this order:

1. `FFMPEG_STUDIO_TOOLS_DIR`
2. `<FFMPEG_STUDIO_ROOT>/tools/bin`
3. `tools/bin` under the current working directory and its parent
4. `tools/bin` next to the executable
5. `%LOCALAPPDATA%\FFmpegStudio\tools` (the folder used by Settings install and update)
6. `PATH`

### GNU toolchain linker note

The verified GNU build linked with LLVM-MinGW instead of the toolchain's bundled self-contained `libgcc` archives, which crashed eframe binaries at startup in this environment. The working flags were:

```powershell
$env:PATH = "$env:USERPROFILE\.cargo\bin;<LLVM-MinGW>\bin;$env:PATH"
$env:RUSTFLAGS = "-C link-self-contained=no -L native=<compat-dir> -L native=<LLVM-MinGW>\x86_64-w64-mingw32\lib -L native=<LLVM-MinGW>\lib\clang\23\lib\windows"
```

`<compat-dir>` contained `libgcc.a` copied from `libclang_rt.builtins-x86_64.a` and `libgcc_eh.a` copied from LLVM-MinGW's `libunwind.a`. On a normal machine with Visual Studio Build Tools, use the default MSVC toolchain and ignore this note.

### Desktop unit tests

`cargo test` covers tokenizing, quoting, command building for FFmpeg and yt-dlp, format selector logic, validation, lookup JSON parsing, progress parsing, and size and clock formatting: 13 tests.

## Build the Android app

### Requirements

- JDK 17. The verified build used Adoptium 17.
- Android SDK with compile SDK 36. Point `ANDROID_HOME` at it or add `sdk.dir` to `local.properties`.
- Network access on the first build for Gradle dependencies.

### Build and test

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-17"
.\gradlew.bat :composeApp:assembleDebug :composeApp:testDebugUnitTest --console=plain
```

Debug APKs are written to `composeApp/build/outputs/apk/debug/`:

- `composeApp-arm64-v8a-debug.apk`
- `composeApp-armeabi-v7a-debug.apk`
- `composeApp-x86_64-debug.apk`
- `composeApp-universal-debug.apk`

Unit tests live in `composeApp/src/commonTest`: `CommandBuilderTest` (18 tests) and `AppControllerTest` (12 tests).

### Reusable Gradle build cache

`gradle/reusable-cache.init.gradle.kts` enables Gradle build caching and points every project at `~/.gradle/caches/reusable-build-cache`. Install it once for the current user so every Android project on the machine shares the cache:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/install-reusable-cache.ps1
```

The script copies the init script to `%USERPROFILE%\.gradle\init.d\reusable-cache.init.gradle.kts` and creates the shared cache folder. `settings.gradle.kts` also configures the same directory so the checkout stays self-contained before the init script is installed. The build was verified from that cache: after a clean, `:composeApp:compileDebugKotlinAndroid` came back `FROM-CACHE` in 15 seconds.

## Design and accessibility

`DESIGN.md` records the agent-supplied Workshop Paper direction, palette, typography, layout, content rules and contrast checks. The interface follows Antislop mode 1:

- No em dashes in interface text.
- WCAG AA contrast for body, labels, buttons, status pills, error surfaces and code blocks in both themes. Measured ratios are in `DESIGN.md`.
- Empty, loading and error states on every data surface.
- No dead buttons. Every control is wired to a real action.
- Keyboard reachable controls with visible focus rings on custom rows and navigation items.
- Light and dark themes both functional, with the Windows title bar following the selected theme.

### Developer environment hooks

For repeatable screenshots, the desktop app reads two optional environment variables at startup:

- `FFMPEG_STUDIO_START_TAB`: `convert`, `download`, `jobs` or `settings`.
- `FFMPEG_STUDIO_THEME`: `light`, `dark` or `system`.

They only set the initial screen and theme. Normal users never need them.

## Verification evidence

Recorded on December 29, 2026 on Windows with the toolchain above.

| Check | Result |
| --- | --- |
| Rust check and build | `cargo check` and `cargo build` succeeded for the debug profile; release profile built successfully earlier |
| Rust unit tests | 13 passed, 0 failed |
| Live conversion through the Rust UI | Input 3 second test clip, Convert file pressed, job finished, `rust-ui-test.mp4` saved with duration 3.000000 seconds and 357187 bytes |
| Live windows captured | `rust-convert.png`, `rust-download.png`, `rust-jobs.png`, `rust-settings-light.png` |
| Android build | `:composeApp:assembleDebug` successful, four debug APKs produced |
| Android unit tests | 30 passed, 0 failed (18 command builder, 12 controller) |
| Reusable Gradle cache | Init script installed, clean compile served `FROM-CACHE` in 15 seconds |
| Desktop tool inspection | FFmpeg 9.1, ffprobe 9.1 and yt-dlp detected and shown as Ready in Settings |

## Known limits

- The Rust desktop app is built and verified on Windows. Other desktop operating systems are not tested.
- The desktop app calls a child `curl` and Windows `tar.exe` or PowerShell archive extraction when installing or updating tools.
- Android downloads use the bundled youtubedl-android library and its FFmpeg build; browser cookies and in-app tool installation are Windows desktop features. The Android UI hides or explains those options from the engine capabilities.
- The Android APKs are large because every ABI carries FFmpeg and Python based yt-dlp binaries.

## Security

See [SECURITY.md](SECURITY.md) for supported versions, scope and how to report a vulnerability privately.

## License

No license file is included yet. Treat the repository as source available until one is added.
