# Changelog

## [2.8.0] - 2026-12-21

### Added
- **LastWave Lyrics Provider**: Added LastWave (`https://clashgram.org`) as an LRC-only synchronized lyrics provider at default priority **#3** in Automatic mode (`LRCLIB → lrc.red → LastWave → LyricsPlus → KuGou → Lyrica → LiriQo → Unison`), with single-provider selection, drag-and-drop priority reordering, rate-limit (`HTTP 429` / `Retry-After`) handling, active source attribution, and safe migration (inserts at #3 for legacy default orders while preserving custom provider orders and preventing duplicates). Available in both **Settings** and the **Lyrics** screen provider menu.
- **Horizontal Swipe Navigation**: Swipe left or right inside the safe central screen area to move smoothly between primary destinations with synchronized bottom navigation, subtle boundary feedback, preserved screen state, and system Back gesture priority.
- **Live Frosted HUD Backdrop**: Added real native cross-window blur support for the Frosted HUD backdrop preset, refined Glass Rim (extended `0%–150%` range) and Soft Shadow controls, and removed Glass Refraction for a cleaner frosted surface.
- **Whole App Font**: Added a global app font selector under **Settings → Advanced & Other** directly below the theme presets, featuring **8 curated bundled fonts**: *Inter*, *Poppins*, *Montserrat*, *Outfit Neo-Clean*, *Rubik*, *Plus Jakarta Sans*, *Space Grotesk*, and *Comfortaa Soft*. Applies across app screens, dialogs, menus, buttons, and navigation while keeping HUD lyrics typography completely independent.
- **Bold Titles**: Added an independent **Bold Titles** toggle alongside Whole App Font that visibly strengthens title and heading weights across the application (returning to regular/medium weights when turned off) without affecting body text, labels, sizes, or HUD lyrics typography.

### Improved
- **Redesigned Settings Experience**: Reorganized Settings into collapsible categories with dedicated sub-screens (**HUD Layout**, **Backdrop Adjustments**, **HUD Colors & Dynamic Accent**), improved proportional `180dp` HUD Layout preview with a `30dp` minimum height, moved **HUD Layout** above **2D Drag Reposition Mode**, moved **Single-Line Lyrics** into **Floating HUD & Interaction**, placed the **Animation Style** preview above the selector grid with standardized container sizing across all 6 styles, improved sample preview spacing, centered the **HUD Presets** heading, and streamlined **About** into a single compact card with **LastWave Lyrics** attribution.
- **Navigation & Dropdown Defaults**: Settings category dropdowns, Glass Finish, and Advanced Adjustments now start collapsed when opening or returning to Settings while remembering all selected user preferences.
- **Removed HUD Visibility Switch from Settings UI**: Simplified Floating HUD controls by removing the redundant visibility switch from Settings while preserving underlying overlay visibility functionality.

### Fixed
- **History Saving Disabled Leak**: Prevented automatic playback history writes before initial preferences finish loading on cold start and enforced a persistence-boundary guard so queued or delayed writes cannot add entries when History Saving is turned OFF (existing saved entries remain intact).
- **Dynamic Accent Confirmation Dialog**: Restored the explicit **Dynamic Accent Color** confirmation dialog on the **HUD Colors & Dynamic Accent** sub-screen so it appears reliably when enabling Dynamic Accent Color and enables only after confirmation.
- **Frosted Preset & Glass Invalidation**: Included explicit glass effect intensity defaults in the Frosted preset and added direct invalidation setters for Glass Finish properties so changes redraw immediately.
- **Horizontal Swipe Gesture Handling**: Fixed pointer-event propagation so horizontal swipes between tabs work reliably without hijacking vertical scrolling, sliders, or system Back gestures.

### Typography
- Added **Whole App Font** (8 bundled fonts: Inter, Poppins, Montserrat, Outfit Neo-Clean, Rubik, Plus Jakarta Sans, Space Grotesk, Comfortaa Soft) and **Bold Titles** under **Settings → Advanced & Other**.
- Resolved single-weight bundled TTF bold synthesis and removed hardcoded title font-weight overrides so **Bold Titles** produces a clear visual difference across all 8 font choices without altering body text or HUD lyrics font settings.

### Compatibility
- Minimum Android version remains **Android 8.0 (API 26)**; target SDK **35**.
- Existing HUD lyrics fonts, custom fonts, backup/restore archives, Material/Frosted themes, and user-customized lyrics provider ordering remain fully compatible.
- LastWave integration is **LRC-only** in v2.8.0 (word-level/TTML support from LastWave is deferred).

## [2.7.5] - 2026-12-18

### HUD Visual Presets & Interaction
- Added four curated HUD visual presets (**Minimal**, **Frosted**, **Midnight**, **Karaoke**) under **Settings → Floating Overlay & Timeline → HUD Visual Presets** using existing HUD properties, with automatic transition to **Custom** on manual edits.
- Added persistent **Lock HUD Position & Size** (`hudInteractionLocked`) to prevent accidental dragging/resizing and edit-mode bypass while preserving tap-to-resync, triple-tap app launch, and click-through precedence.
- Hardened edit-mode multi-pointer touch handling to prevent coordinate jumps from secondary pointers.

### Dynamic Accent, Contrast & Theming
- Fixed Dynamic Accent Color contrast overwrite when HUD preferences or backdrops change, and made dynamic accent lightness resolution opacity-aware against the effective Black/Grey backdrop.
- Fixed Dynamic Accent Color fallback so missing, loading, or unsuitable artwork falls back to a neutral backdrop-appropriate default instead of leaking manual or yellow colours.
- Automatically turned off **Enhanced Glow** while Dynamic Accent Color is enabled to keep dynamic accent colours crisp, and updated the **Dynamic Accent Color** dialog to explain this behaviour and require explicit **"OK, got it"** dismissal.
- Standardized the HUD contrast policy (`HudColorSystem.effectiveBackdropColor` and documented contrast floors) and unified curated palette resolution (`resolveThemeScheme` / `resolveThemePrimaryColor`) across Settings and `OverlayService`.

### Security, Reliability & Technical Debt
- Hardened APK update downloads (`ApkDownloader`, `UpdateRepository`) with HTTPS-only URL and redirect enforcement, strict `.apk` filename sanitization, canonical path containment, a 100 MiB streamed byte limit, and partial-file cleanup while preserving `ApkVerifier`.
- Bounded `CompositeLyricsRepository` `triedAutoProviders` miss tracking with a synchronized 256-entry LRU cache.
- Replaced uncontrolled `printStackTrace()` calls in `OverlayService` and `LyricsScreen` with `android.util.Log` and preserved coroutine `CancellationException` propagation.

## [2.7.4] - 2026-12-10

### Settings & History Fixes
- Moved the automatic update check interval selector into a clean dropdown menu in Settings.
- Displayed complete animation speed preset labels in Settings.
- Synchronized the playback history recording toggle cleanly with Settings.

## [2.7.3] - 2026-12-04

### Configurable Automatic Update Checks & Sync Fixes
- Added configurable automatic update-check frequency under **Settings → About & Developer → Project & Updates** (12 hours, 24 hours default, 2 days, 5 days, 15 days).
- Fixed active media session switching to prevent stale lyrics on track/player changes (`8d55315`).
- Eliminated HUD lyric animation jitter by unifying VSYNC timing (`39c1701`).
- Synchronized HUD word-level highlighting with the user's lyrics delay offset (`5a9b9ed`).
- Fixed Resume Live Lyrics button overlap with the mini-player and lyrics list (`39214eb`).
- Dynamically positioned active line timestamps and refined the lyrics loading experience (`83a6dd8`, `015082c`).
- Fixed `AutoUpdateWorkerAndNotificationTest` dispatcher scheduling race and HUD top-inset assertion (`b86d051`, `f076b03`).

## [2.7.2] - 2026-11-28

### Custom Fonts, Provider Priority & Core Reliability
- Added **Custom Font Manager** supporting `.ttf`/`.otf` imports, `.zip` archive import, backup inclusion, and multi-select deletion (`3700cc2`).
- Added customizable **Lyrics Provider** priority with long-press drag reordering and aligned `LyricsScreen` provider menus with user priority (`d591476`, `559267b`).
- Added a **Playback History** recording toggle (`15614d5`) and dynamic rotating lyrics-loading messages (`40f5bb2`).
- Improved Dynamic Accent colour selection and OKLCH glow contrast (`7a314c2`) and added an info dialog when enabling Dynamic Accent Color (`de1ca05`).
- Fixed history timestamps to respect 12h/24h format and current timezone (`78fea87`).
- Raised `minSdk` to `26` (Android 8.0+) and removed pre-Oreo compatibility branches (`bde371e`).
- Fixed delayed/same-track artwork updates (`3e955f4`), background FGS start guards (`4e33f32`), Grey HUD backdrop contrast & cached remote artwork support (`f6af5a2`), paused lyric offset updates (`f8ea3a5`), word-level karaoke timing preservation (`8688062`), and `AUTO` provider priority / LRCLIB fallback (`dd03765`).
- Fixed `lrc.red` offset caching, transient network failure cooldowns, identical consecutive lyric transitions, density-scaled resize touch targets, larger custom font backups, lyrics alignment backup persistence, and window-insets HUD positioning.
- Resolved technical debt items `TD-01` through `TD-09` (removed unused dependencies, `LyricsOvhProvider`, `LIMIT 100` history cap, bounded caches with LRU, and added `LYRICBAR_CONTEXT.md`).

## [2.7.1] - 2026-11-26

### Typography, Glow & Landscape Refinement
- Refined live lyrics auto-scroll and vertical rolling transitions (`47c55d3`).
- Added subtle active-line glow effect on the Lyrics Screen (`610801a`).
- Added optional **Bold Lyrics** typography setting for the HUD (`ff739e7`).
- Refined Apple Karaoke luminous active-word glow, preserved HWUI glow without dark shadow muddying, and added the **Enhanced Glow** toggle (`f50a930`, `8061b74`, `a41c500`).
- Refined landscape layouts across Now Playing, Lyrics, and Settings (`cd674ec`).

## [2.7.0] - 2026-11-25

### App Identity, Signing, R8 & Dynamic Accent
- Migrated `applicationId` to `com.ishaan.lyricbar`, configured release signing rules, R8/ProGuard minification, and CI minification checks (`311ec9a`, `b93b83d`).
- Implemented optional **Dynamic HUD Accent Colour** from album artwork (`d8cc609`) and tap-to-cycle lyrics alignment (`ecb6906`, `2b3cb9c`).
- Configured allowlist Android Auto Backup and device-to-device transfer rules (`2ee491e`), Room schema export with automated migration tests (`2551da6`), and an in-app **Feedback Centre** (`637d248`).
- Modernized `UpdateDialog` UI with Markdown release notes (`8719c4d`), added initial lyrics loading UX (`43fbeb9`), modularized `MinimalOverlayView` (`37486ab`), and fixed HTTP response closing & stale artwork blur (`f92b374`, `8766b5c`).

## [2.6.1] - 2026-11-20

### Backup & Restore & Stability
- Added full local **Backup & Restore** (`BackupZipCodec`) for settings, custom fonts, lyrics cache, and playback history (`ef44e22`).
- Prevented album artwork flickering (`a83d053`, `10337a5`), included version code in app metadata (`1def5b7`), and resolved minor stability issues `MIN-01` through `MIN-05` (`3a438f8`).

## [2.6.0] - 2026-11-16

### Unison Provider & Interactive HUD Gestures
- Added **Unison** lyrics provider with lyrics attribution support (`835ee71`).
- Added **Click-through Overlay** mode (`bdc75ad`), **Triple-Tap** on HUD to open `MainActivity` (`ec0b866`), and strict track metadata validation (`5a42d5a`).

## [2.5.0] - 2026-11-14

### Automated Self-Updater & HUD Positioning
- Implemented automated in-app update checking (`798dd31`).
- Implemented `HudPositioningEngine` with independent Portrait/Landscape profiles (`bf9bb46`), customizable HUD backdrop (`b18738b`), themeable HUD colours (`74830c6`), 1-second hold-to-reposition (`068fa76`), adaptive navigation rail (`0f937c1`), and inactive lyric opacity/glow fixes (`52c74f6`).

## [2.2.0] - 2026-11-10

### Extensible Lyrics Provider System
- Implemented extensible multi-provider lyrics engine (`008559e`) and enhanced `LyricsScreen` back handling and scrolling (`657c65e`, `2780603`).

## [2.1.0] - 2026-11-06

### Artwork Glow, Safety & CI Pipeline
- Implemented album artwork ambient glow and enhanced lyric animations (`2ebb3a6`, `c049ae6`).
- Improved LRC import safety (`eb84a58`), track identity persistence (`195eb2e`), null lyric content handling (`36e7a62`), APK checksum verification (`ac1431f`), and GitHub Actions CI pipeline (`9cb5731`).

## [2.0.0] - 2026-11-04

### Version 2.0 Rewrite & Optimization
- Completed v2.0 architecture with `FileProvider` support, optimized lyric syncing and artwork rendering (`cb0a081`), improved metadata handling and history grouping (`36475e9`), and optimized overlay state updates (`87fb3b3`).

## [1.9.0] - 2026-10-30

### Auto-Fetch & Lyric Handling
- Implemented automatic lyrics fetching and improved lyric handling (`c553bbf`, `755f2eb`).

## [1.5.0] - 2026-10-24

### Artwork Support & History Schema
- Added bitmap support for track artwork (`ddbe100`), updated song history schema and lyrics parsing (`fe11b9c`), and added app source branding to the UI (`88788e0`).

## [1.1.0] - 2026-10-20

### Media Assets & Build Cleanup
- Refactored project structure and build configuration (`701f92b`) and updated application media assets (`e3ae210`).

## [1.0] - 2026-10-20

### Initial Release
- Initialized LyricBar (originally Auralis, renamed to LyricBar in `e80fb1c`) with core lyrics engine, floating overlay animations, and customization (`40c0134`, `a003e58`, `7220470`).
