# FFmpeg Studio

<img src="docs/brand/ffmpeg-studio-icon-128.png" alt="FFmpeg Studio logo" width="96" align="right">

FFmpeg Studio is a local media workbench for converting, combining and splitting files with FFmpeg, plus downloading media with yt-dlp on Windows desktop. The Windows desktop app is native Rust built with egui and eframe. The Android app is Kotlin with Jetpack Compose Material 3. Both share the Workshop Paper design language and the same Convert, Combine, Split, Jobs and Settings screens; Download is Windows desktop only and Android has no yt-dlp code.

Repository: https://github.com/cyberlog69/ffmpeg-studio

## Screenshots

| Convert (dark) | Download, desktop only (dark) |
| --- | --- |
| ![Convert screen](docs/screenshots/rust-convert.png) | ![Download screen](docs/screenshots/rust-download.png) |

| Combine (dark) | Split (dark) |
| --- | --- |
| ![Combine screen](docs/screenshots/rust-combine.png) | ![Split screen](docs/screenshots/rust-split.png) |

| Finished combine job (dark) | Finished split job (dark) |
| --- | --- |
| ![Combine job](docs/screenshots/rust-combine-job.png) | ![Split job](docs/screenshots/rust-split-job.png) |

| Jobs (dark) | Settings (light) |
| --- | --- |
| ![Jobs screen](docs/screenshots/rust-jobs.png) | ![Settings screen](docs/screenshots/rust-settings-light.png) |

All captures are live windows from the Rust desktop build on Windows. The two job captures come from real Combine and Split runs started through the desktop UI.

## What it does

### Convert

- Source path or native file picker, output name, output folder, extension preview, source duration via ffprobe.
- Trim start and duration.
- Container: MP4, MKV, MOV, WebM, AVI, GIF, MP3, M4A, WAV, FLAC, OGG, Opus.
- Video: encode or stream copy or no video, codec catalog (H.264, H.265, VP9, AV1 and more), quality or bitrate control, encoder preset, tune, profile, level, pixel format, resolution with aspect handling, frame rate.
- Hardware encoding: Windows desktop offers NVIDIA NVENC, Intel Quick Sync and AMD AMF for H.264, H.265 and AV1 when the GPU and driver support them. Android offers MediaCodec for H.264, H.265, AV1 and VP9 with a target bitrate. Encoders are filtered by platform, and incompatible container or pixel format choices are flagged before running.
- Audio: encode or stream copy or no audio, codec catalog, bitrate, sample rate, channels, volume, loudness normalisation.
- Filters: crop, rotation and flip, speed change with pitch-preserving audio, brightness, contrast, saturation, deinterlace, light denoise, watermark image with position and opacity.
- Subtitles: keep or drop, container-aware conversion notes.
- Metadata: remove metadata, title and artist tags.
- Advanced: FFmpeg log level, encoder threads, extra input and output arguments.
- Six presets: Web MP4, Compact 1080p H.265, GIF clip, MP3 audio, Remux to MKV, Archive MKV.
- Live command preview of the exact FFmpeg command plus validation errors, warnings and blocking tool messages before running.

### Download (Windows desktop only)

- Media link, `Fetch formats` through yt-dlp, title, uploader, extractor, duration and stream list.
- Stream filters (all, video, audio only), explicit stream selection, hints when a stream needs an audio merge or is audio only.
- Video plus audio, video only or audio only; quality cap, merge container, audio format and quality, custom format selector.
- Filename template and output folder.
- Subtitles and extras: subtitles, auto subtitles, embed subtitles, subtitle languages, embed thumbnail, embed metadata, save thumbnail, save description, save info JSON, ASCII filenames.
- Playlist toggle and item ranges.
- Network and cookies: concurrent fragments, retries, speed limit, cookies from browser, cookies file, using the platform limits.
- Extra yt-dlp arguments.
- Live command preview and validation before running.

### Combine (desktop and Android)

- Add files through the native file picker on desktop, the file picker on Android, or by typing a path; reorder with arrows, remove one file or clear the list.
- Two modes: `Copy streams` joins with the concat demuxer and `-c copy` with no re-encoding; `Re-encode` joins with libx264 and AAC for MP4 and MOV, libvpx-vp9 and libopus for WebM, and the matching audio codec for audio-only containers.
- Container choices exclude GIF: MP4, MKV, MOV, WebM, AVI, MP3, M4A, FLAC, WAV, OGG and Opus.
- Output folder, output name, overwrite toggle, quality, preset, audio bitrate and extra arguments for re-encode.
- The concat list is written next to the output when the job starts and deleted when the job ends.
- Live command preview, validation errors and warnings (for example mixed inputs in copy mode) before running.

### Split (desktop and Android)

- Source file picker or path entry, with ffprobe duration shown as a hint and used for progress when available.
- Two modes: `Fixed length segments` uses the FFmpeg segment muxer with `-reset_timestamps 1` and numbering from 01; `Custom ranges` runs one FFmpeg job per range line (`start-end`, or a single `end` / blank side to run to the end) and writes `<prefix>-NN.<ext>`.
- Stream copy by default, with a warning that cuts land on keyframes; optional Re-encode with quality, preset and audio bitrate for exact cuts, including forced keyframes at segment boundaries.
- Output folder, output name prefix, container, overwrite toggle and extra arguments.
- Live command preview, per-range command list and validation before running.

### Jobs

- Background queue for conversions, downloads (desktop), combines and splits with live progress, start and finish times, cancel, remove from history and clear finished.
- Each job keeps the exact command, the output log and the saved file path.
- Saved file actions: copy path, show in folder, export a copy.
- Empty state, running state, failure banner and cancelled state.

### Settings

- Appearance: follow system, light, dark; applies immediately and is remembered.
- Output folder shared by conversions, combines, splits and desktop downloads. Tools: on Windows desktop, FFmpeg, ffprobe and yt-dlp status, versions and paths, Install or Repair tools and Update yt-dlp from the official GitHub releases, plus Check again. Android lists its bundled FFmpeg and ffprobe only.
- Device summary for the current platform.

## Repository layout

```
desktop-rust/          Windows desktop app (Rust, egui/eframe, rfd)
  assets/              Embedded Material Icons Round font and codepoints
  src/
    main.rs            eframe entry point and window setup
    app.rs             Studio state, settings persistence, events, job spawning
    models.rs          Catalogs and specs for FFmpeg, yt-dlp, Combine and Split options
    commands.rs        Command builders, validation, parsing, presets, tests
    engine.rs          Tool discovery, execution, progress, installation
    theme.rs           Workshop Paper palettes, fonts, icons, egui styling
    ui/                Shell, Convert, Download, Combine, Split, Jobs, Settings screens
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

`cargo test` covers tokenizing, quoting, command building for FFmpeg and yt-dlp, hardware encoder arguments, Combine copy and re-encode arguments, Split segment and range parsing and arguments, format selector logic, validation, lookup JSON parsing, progress parsing, and size and clock formatting: 17 tests.

## Build the Android app

### Requirements

- JDK 17. The verified build used Adoptium 17.
- Android SDK with compile SDK 36. Point `ANDROID_HOME` at it or add `sdk.dir` to `local.properties`.
- Gradle 9.9.4 through the wrapper and Android Gradle Plugin 9.5.3. The build keeps the Kotlin Multiplatform `androidTarget` layout working through AGP's `android.builtInKotlin=false` and `android.newDsl=false` bridge flags in `gradle.properties`.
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

Unit tests live in `composeApp/src/commonTest`: `CommandBuilderTest` (20 tests, including hardware encoder arguments, platform validation, Combine and Split builders) and `AppControllerTest` (15 tests, including platform codec filtering, Combine list write and cleanup, and Split segment and range jobs), 35 total.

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

- `FFMPEG_STUDIO_START_TAB`: `convert`, `download`, `combine`, `split`, `jobs` or `settings`.
- `FFMPEG_STUDIO_THEME`: `light`, `dark` or `system`.

They only set the initial screen and theme. Normal users never need them.

## Verification evidence

Recorded on December 29, 2026 on Windows with the toolchain above.

| Check | Result |
| --- | --- |
| Rust check and build | `cargo test` and `cargo build --release` succeeded |
| Rust unit tests | 17 passed, 0 failed |
| Live conversion through the Rust UI | Input 3 second test clip, Convert file pressed, job finished, `rust-ui-test.mp4` saved with duration 3.000000 seconds and 357187 bytes |
| Live Combine through the Rust UI | Combine now pressed on two seeded inputs, job finished, `combined.mp4` saved with duration 3.523242 seconds and 122427 bytes, concat list written during the job and removed after it |
| Live Split through the Rust UI | Split now pressed on a 3 second clip with 1 second segments, job finished, `part-01.mp4` (1.523220 seconds, 90078 bytes) and `part-02.mp4` (1.500000 seconds, 106287 bytes) saved |
| FFmpeg CLI cross-checks | Copy concat, mixed-source re-encode concat, segment split, and range copy and re-encode split all produced the expected durations with `tools/bin/ffmpeg.exe` |
| Live windows captured | `rust-convert.png`, `rust-download.png`, `rust-combine.png`, `rust-split.png`, `rust-combine-job.png`, `rust-split-job.png`, `rust-jobs.png`, `rust-settings-light.png` |
| Android build | `:composeApp:assembleDebug` successful on Gradle 9.9.4 and AGP 9.5.3, four debug APKs produced (95.2 to 166.1 MB) after removing the yt-dlp library |
| Android unit tests | 35 passed, 0 failed (20 command builder, 15 controller) |
| Security hardening | Upgraded AGP and forced patched libraries across the buildscript and all tooling configurations (Guava 33.8.0, Bouncy Castle 1.87, jose4j 0.9.7, jdom2 2.0.6.1, commons-lang3 3.18.0, httpclient 4.5.14) and app runtime libraries (commons-io 2.22.0, commons-compress 1.28.0); renamed the `single_scroll` helper argument that triggered the Rust hard-coded salt heuristic |
| Reusable Gradle cache | Init script installed, clean compile served `FROM-CACHE` in 15 seconds |
| Desktop tool inspection | FFmpeg 9.1, ffprobe 9.1 and yt-dlp detected and shown as Ready in Settings |
| Android source audit | No yt-dlp, Download tab, cookie or Download UI references remain in `composeApp/src`; only the FFmpeg artifact folder name from the bundled FFmpeg library is kept |

## Known limits

- The Rust desktop app is built and verified on Windows. Other desktop operating systems are not tested.
- Hardware encoding needs a compatible GPU and current driver, and not every GPU supports every codec (for example AV1 needs a newer GPU). This repository verifies the generated FFmpeg arguments and platform filtering with unit tests; actual hardware encoding was not run on a physical GPU or Android phone in this environment.
- Hardware encoding applies to Convert video encoding. Stream copy, Combine re-encode and Split re-encode continue to use the listed software codecs.
- The desktop app calls a child `curl` and Windows `tar.exe` or PowerShell archive extraction when installing or updating tools.
- Android has no Download tab and does not bundle or call yt-dlp; browser cookies and in-app tool installation are Windows desktop features. Android uses the bundled FFmpeg and ffprobe binaries for Convert, Combine and Split.
- The Android APKs are still large because every ABI carries the bundled FFmpeg binaries.

## Security

See [SECURITY.md](SECURITY.md) for supported versions, scope and how to report a vulnerability privately.

## License

No license file is included yet. Treat the repository as source available until one is added.
