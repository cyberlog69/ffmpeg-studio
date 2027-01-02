# FFmpeg Studio design direction

## Identity: Workshop Paper

FFmpeg Studio is a media workbench, not a social app and not a dark neon editor. It should feel like a well-kept edit bay ledger: warm paper on the desk, dark ink for labels, and one copper accent for the action that matters.

This direction was chosen at the start of the build because the brief asked for Material 3 theming on Android and a matching Windows app, without naming a brand. It is agent-supplied direction, recorded here so every screen can be held to it instead of drifting into default AI styling.

## Dials

| Dial | Setting | Meaning here |
| --- | --- | --- |
| ENERGY | 2 / 3 | Confident but quiet. The command preview and primary run button are the only loud moments. |
| RHYTHM | 2 / 3 | The same section grammar on every tool screen, broken by the two-column workbench layout on wide windows and by the different shape of the Download info card. |
| MOTION | 1 / 3 | State changes only: progress bars, spinners, expand and collapse. No decorative entrances, parallax or floating. |

Design Read: a media workbench for people who already know what codec and container they want, in a warm Material 3 "workshop paper" language, dial ENERGY 2 / RHYTHM 2 / MOTION 1.

## Palette

Three core colors plus one accent. All values are the light theme; the dark theme mirrors them on warm ink.

| Role | Light | Dark | Reason |
| --- | --- | --- | --- |
| Paper (background, surfaces) | `#FBF5EA`, `#F1E8DC`, `#EBE1D4` | `#1B130E`, `#281E18`, `#3E322B` | Long option forms read better on warm paper than on sterile white or pure black. Warm ink cuts glare during night edits. |
| Ink (text, icons) | `#251A12`, `#4D443C` | `#EFE0D3`, `#D1C3B7` | Brown-black ink belongs to the paper metaphor and keeps contrast above 7:1 for body text. |
| Copper (primary accent) | `#8A4B1E` on white, `#FFDCC4` container | `#FFB688` on `#4E2608` | Copper is the single accent. It marks the primary run button, selected chips and the active focus ring, nowhere else. |
| Moss (success and status only) | `#3F5F4B` | `#A7CCB1` | A muted green for Done and ready states. It never appears as decoration. |

Errors use the Material error roles. No gradients, no glow, no glass, no background patterns.

## Typography

| Role | Face | Reason |
| --- | --- | --- |
| Brand, screen titles, section titles | Serif, bold | Gives the ledger and workshop feel and separates the app from generic dashboard SaaS. |
| Body, labels, buttons | Sans (platform UI face) | Dense technical labels stay legible at 12 to 14 sp. |
| Commands, logs, technical values | Monospace | Copyable commands need fixed-width alignment and unambiguous characters. |

No all-caps tracking tricks. Log and command blocks are the only places where monospace is used at length.

## Layout and components

- One shell for both platforms. A left navigation rail appears at 1080 px and wider (RAIL_BREAKPOINT); a bottom navigation bar appears below that on narrower windows. Windows desktop has six destinations: Convert, Download, Combine, Split, Jobs, Settings. Android has five: Convert, Combine, Split, Jobs, Settings, because yt-dlp Download is desktop-only.
- Screens become two-column workbenches at 960 px and wider (TWO_PANE_BREAKPOINT): options on the left, a command preview, validation and primary action on the right. On narrow windows the preview follows the options.
- The workbench content is clamped to a maximum width of 1560 px (WORKBENCH_MAX_WIDTH) and centered, with side padding that adapts (28 px wide, 16 px narrow).
- On windows narrower than 440 px available width (STACK_FIELDS_BREAKPOINT), option fields stack vertically instead of side-by-side to prevent overlap.
- The header shows the brand mark on narrow windows; on wide windows the rail shows the brand mark and the header shows the full title and theme button.
- Surfaces are 16 dp rounded cards with a 1 dp `outlineVariant` border and no shadow, except the command preview which sits one elevation higher through color, not shadow.
- Inputs and dropdowns are 12 dp rounded. Pills are reserved for state chips, never for whole forms.
- Each option group is a collapsible section. Collapsed sections keep a one-line summary of the active settings, so a glance down the column tells the whole recipe.
- Icons are Material Rounded glyphs chosen for literal meaning: folder, film, music note, crop, subtitles, terminal, wrench. No sparkles, stars, lightning or robot icons.

## Content rules

- Primary actions name the real operation: "Convert file", "Fetch formats", "Download now", "Combine now", "Split now", "Install tools", "Update yt-dlp".
- Every data surface has empty, loading and error states. A missing tool is a banner with a direct path to Settings, not a disabled button with no explanation.
- Every interactive control is wired. There are no "coming soon" controls.
- No em dashes in interface text. Use commas, periods, colons or parentheses.
- No invented counters, performance claims or testimonials. The brand mark is a chrome-free film frame with a rounded play triangle on a copper tile, drawn from `docs/brand/ffmpeg-studio-mark.svg`; the product name is set in serif type beside it in the rail.

## Platform implementation

- Windows desktop: Rust crate `desktop-rust` using egui and eframe with the palette above hard-coded as `LIGHT` and `DARK` in `theme.rs`. Serif and sans faces come from the Windows font stack (Georgia, Segoe UI, Consolas) and the Material Icons Round font is embedded from `desktop-rust/assets`. The window title bar follows the in-app theme through the viewport theme command.
- Android: Kotlin Compose Material 3 in `composeApp`, with light and dark Workshop Paper schemes, Material Rounded icons and dynamic colour from the wallpaper on Android 12 and later when the user picks Follow system. Dynamic colour is not offered on the Windows desktop build.
- Both builds share the same section grammar, labels, helper text, validation messages and command preview for Convert, Combine, Split, Jobs and Settings. Where a platform does not offer an action (yt-dlp Download on Android, browser cookies, choosing a folder on Android), the UI does not show a dead control.

## Contrast checks

WCAG 2.1 relative luminance ratios computed from the palette values in `desktop-rust/src/theme.rs`. AA needs 4.5:1 for normal text.

| Pair | Light | Dark |
| --- | --- | --- |
| Body ink on background | 15.67:1 | 14.20:1 |
| Body ink on card surface | 15.05:1 | 13.10:1 |
| Muted label on background | 8.77:1 | n/a |
| Muted label on card surface | 8.42:1 | 9.82:1 |
| Primary button label on copper | 6.76:1 | 7.66:1 |
| Selected chip text on copper container | 12.19:1 | 7.15:1 |
| Done pill text on moss container | 11.57:1 | 7.23:1 |
| Error banner text on error container | 13.26:1 | 7.24:1 |
| Error text on card surface | 6.02:1 | 9.95:1 |
| Code text on command background | 13.56:1 | 15.58:1 |
| Muted code text on command background | 9.52:1 | 9.99:1 |
| Accent code text on command background | 9.32:1 | 11.37:1 |

All pairs exceed the AA threshold. Body and card text also exceed AAA (7:1).
