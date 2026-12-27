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

- One shell for both platforms. A left navigation rail appears at 920 dp and wider; a bottom navigation bar appears below that. The same four destinations exist in both: Convert, Download, Jobs, Settings.
- Screens widen to a 1120 dp reading column. Convert and Download become two-column workbenches at 1000 dp and wider: options on the left, a sticky command preview, validation and primary action on the right. On phones the preview follows the options.
- Surfaces are 16 dp rounded cards with a 1 dp `outlineVariant` border and no shadow, except the command preview which sits one elevation higher through color, not shadow.
- Inputs and dropdowns are 12 dp rounded. Pills are reserved for state chips, never for whole forms.
- Each option group is a collapsible section. Collapsed sections keep a one-line summary of the active settings, so a glance down the column tells the whole recipe.
- Icons are Material Rounded glyphs chosen for literal meaning: folder, film, music note, crop, subtitles, terminal, wrench. No sparkles, stars, lightning or robot icons.

## Content rules

- Primary actions name the real operation: "Convert file", "Fetch formats", "Download now", "Install tools", "Update yt-dlp".
- Every data surface has empty, loading and error states. A missing tool is a banner with a direct path to Settings, not a disabled button with no explanation.
- Every interactive control is wired. There are no "coming soon" controls.
- No em dashes in interface text. Use commas, periods, colons or parentheses.
- No invented counters, performance claims, testimonials or logos. The mark is the product name set in serif type plus an "FS" monogram in the rail.
