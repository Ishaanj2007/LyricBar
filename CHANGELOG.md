# Changelog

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

## [2.7.3] - Unreleased

### Configurable Automatic Update Checks
- Added configurable automatic update-check frequency under **Settings → About & Developer → Project & Updates**.
- Available intervals: 12 hours, 24 hours, 2 days, 5 days and 15 days.
- Default interval: 24 hours.
