# Security Policy

FFmpeg Studio is a local desktop and Android workbench that builds FFmpeg and yt-dlp commands from your inputs. The Android app builds FFmpeg commands only and has no yt-dlp download feature. It does not host a server and does not collect telemetry.

## Supported Versions

Security fixes land on the latest `master` branch and on the newest released version. Older snapshots are not maintained.

| Version | Supported |
| --- | --- |
| Latest `master` and 1.x builds | Yes |
| Older snapshots | No |

## Reporting a Vulnerability

Do not open a public issue for a vulnerability.

Use GitHub private vulnerability reporting on this repository: open the **Security** tab, choose **Report a vulnerability**, and describe:

- Which app is affected: Windows desktop (`desktop-rust`) or Android (`composeApp`).
- The version or commit you tested.
- Steps to reproduce, the expected impact and any proof of concept.
- The affected function or file if you already traced it.

If private reporting is not available on the repository, open a minimal public issue that asks for a private channel without disclosing details.

Expect an initial reply on a best effort basis, usually within 7 days. If the report is accepted, a fix is prepared on `master` and the advisory is published once a patched build is available. If it is declined, the reply explains why, for example out of scope or not reproducible.

## Scope

In scope:

- Command construction in `desktop-rust/src/commands.rs` and `composeApp/src/commonMain/.../core/CommandBuilder.kt`, including argument injection through paths, URLs, metadata, filters, concat lists, split ranges or extra arguments.
- Tool discovery and installation in `desktop-rust/src/engine.rs`, including archive extraction and update checks.
- Android engine handling in `composeApp/src/androidMain/.../AndroidEngine.kt` and file picking.
- Local settings persistence and unexpected network requests from either app.

Out of scope:

- Vulnerabilities in FFmpeg, ffprobe, yt-dlp, the Android youtubedl-android library, or the sites yt-dlp downloads from. Report those upstream.
- A user explicitly pasting hostile extra arguments into the Advanced or Extra arguments fields, since those fields are passed through by design.
- Physical access attacks against an unlocked device.

## Safe Defaults

- Tools are downloaded only from official project release URLs configured in the app and setup script.
- The desktop app runs binaries from `FFMPEG_STUDIO_TOOLS_DIR`, the repository `tools/bin`, next to the executable, `%LOCALAPPDATA%\FFmpegStudio\tools` or `PATH`, in that order. Keep those folders writable only by trusted users.
- Downloads (desktop only), conversions, combines and splits run locally. No media or links are sent anywhere by the app itself.

## Build Dependencies

The Android build uses the current Gradle and Android Gradle Plugin releases. `build.gradle.kts` forces patched versions of transitive build-tool and tooling libraries (Guava, Bouncy Castle, jose4j, jdom2, commons-lang3, httpclient, commons-io and commons-compress) so dependency scans see a single patched version. `composeApp/build.gradle.kts` pins commons-io and commons-compress for the FFmpeg runtime dependency. Run `./gradlew :composeApp:dependencies` after changing library versions to confirm the patched versions are resolved.
