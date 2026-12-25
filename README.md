<p align="center">
  <img src="Screenshots/lyricbarlogo.png" alt="LyricBar Logo" width="128" height="128" />
</p>

<h1 align="center">LyricBar</h1>

<p align="center">
  <b>A native Android app for synchronized floating lyrics, adaptive landscape layouts, and customizable ambient music immersion.</b>
</p>

<p align="center">
  <a href="https://github.com/Ishaanj2007/LyricBar/releases/latest"><img src="https://img.shields.io/github/v/release/Ishaanj2007/LyricBar?style=flat-square&logo=android&color=6C5CE7" alt="Latest Release" /></a>
  <a href="https://android.com"><img src="https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026--35)-00B894?style=flat-square&logo=android" alt="Android Version" /></a>
  <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin" alt="Kotlin" /></a>
  <a href="https://developer.android.com/jetpack/compose"><img src="https://img.shields.io/badge/UI-Jetpack%20Compose%20%2B%20M3-4285F4?style=flat-square&logo=jetpackcompose" alt="Jetpack Compose" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-FDCB6E?style=flat-square" alt="License" /></a>
</p>

<p align="center">
  <b>LyricBar</b> — Synchronized Floating Lyrics for Android
</p>

<p align="center">
  <a href="#screenshots-">Screenshots</a> •
  <a href="#features-at-a-glance">Features</a> •
  <a href="#your-music-your-lyrics">Lyrics</a> •
  <a href="#floating-lyrics-experience">Floating HUD</a> •
  <a href="#personalization">Personalization</a> •
  <a href="#backup-restore--updates">Backup &amp; Updates</a> •
  <a href="#download--installation">Download</a> •
  <a href="#requirements--permissions">Permissions</a> •
  <a href="#for-developers">Developers</a>
</p>

---

## Screenshots 📸

| Now Playing | Synchronized Lyrics | Playback History |
| :---: | :---: | :---: |
| <img src="Screenshots/Screenshot1_NowPlaying.jpg" width="210" alt="Now Playing Screen" /> | <img src="Screenshots/Screenshot2_Lyrics.jpg" width="210" alt="Synchronized Lyrics View" /> | <img src="Screenshots/Screenshot3_History.jpg" width="210" alt="Playback History Log" /> |

| Settings & HUD Presets | Floating HUD & Interaction | Lyrics Animation |
| :---: | :---: | :---: |
| <img src="Screenshots/Screenshot4_Settings.jpg" width="210" alt="Settings & HUD Presets" /> | <img src="Screenshots/Screenshot5_HudInteraction.jpg" width="210" alt="Floating HUD & Interaction" /> | <img src="Screenshots/Screenshot6_LyricsAnimation.jpg" width="210" alt="Lyrics Animation Settings" /> |

---

## Demo 🎬

<p align="center">
  <img src="Screenshots/Showcase-vid.gif" width="320" alt="LyricBar Demo" />
</p>

---

## Features at a Glance

- **Floating lyrics over other apps** — Follow along with synced lyrics above Spotify, YouTube Music, Apple Music, or your favorite local player.
- **Smart music detection** — Focuses on real music playback so videos or browser tabs don't interrupt your lyrics or clutter your history.
- **Automatic lyrics search (8 sources)** — Finds synchronized lyrics across 8 catalogs automatically, lets you pick a single preferred source, or lets you drag and drop your own search order.
- **Local `.lrc` import & timing control** — Import your own `.lrc` files when a song isn't online, and nudge lyrics earlier or later per track (`-0.5s`, `-0.1s`, `+0.1s`, `+0.5s`).
- **Interactive floating HUD** — Tap to resync, triple-tap to open LyricBar, hold to reposition, resize freely, lock position & size, or turn on click-through mode, with separate **Portrait** and **Landscape** layouts.
- **HUD presets & Frosted glass look** — Pick from **Minimal**, **Frosted**, **Midnight**, or **Karaoke**, with live native blur, Glass Rim, Soft Shadow, opacity, corner radius, and padding controls.
- **Six lyric animation styles** — Enjoy Karaoke active-word highlighting (with sweep-speed control and optional Enhanced Glow), Smooth Slide, Fade, Blur Reveal, Typewriter, or Instant transitions.
- **Expanded ambient artwork glow & dynamic accents** — Album-art colors diffuse softly behind Now Playing, and **Dynamic Accent Color** adapts lyric colors to your cover art with readable contrast safeguards.
- **Custom fonts & typography** — Customize app-wide fonts (8 bundled fonts + independent **Bold Titles** toggle) separately from HUD fonts (12 bundled fonts, optional bold lyrics, and a **Custom Font Manager** for `.ttf` / `.otf` and `.zip` font packs).
- **Color swatches & alignment** — Choose independent active/inactive lyric colors, save favorite swatches, and set separate alignment for the Lyrics screen and floating HUD.
- **Horizontal swipe navigation & adaptive layout** — Swipe smoothly between **Now Playing**, **Lyrics**, **Settings**, and **History** on phones, or enjoy side-rail and two-pane layouts on tablets and landscape screens.
- **Playback history** — Tracks are grouped by date (*Today*, *Yesterday*, *Earlier This Week*, *Earlier This Month*, *Older*) with artwork thumbnails and an easy toggle to pause recording.
- **Portable backup & restore** — Export and restore settings, HUD layout, custom fonts, playback history, and imported `.lrc` files as a single `.zip` archive.
- **Clean branding & notifications** — Frameless outlined LyricBar branding across the app, paired with a crisp monochrome glyph for overlay and update notifications.
- **Updates with release highlights** — Get notified of new releases with compact **New** / **Fixed** highlights, a **View Changelog** action, a one-time What's New popup after updating, and manual confirmation before installing.
- **Dark-first Material 3 themes** — Curated pastel palettes (*Rose Quartz*, *Lavender Mist*, *Peach Ember*, *Sage Serenity*) plus Android 12+ Material You dynamic wallpaper colors.

---

## Your Music, Your Lyrics

LyricBar automatically looks up synchronized lyrics from 8 sources so you get broad coverage across international and regional tracks:

- **LRCLIB**
- **lrc.red**
- **LastWave** (*LRC-only, credited to [clashgram.org](https://clashgram.org)*)
- **LyricsPlus**
- **KuGou**
- **Lyrica**
- **LiriQo**
- **Unison** (*with clickable song & curator attribution*)

### Automatic or Manual Choice
- **Automatic mode** tries your sources in order and stops at the first matching synchronized lyric. You can drag and drop sources to customize the search order under **Settings → Lyrics Providers**.
- **Manual mode** lets you pick a specific source from either the **Lyrics** screen or **Settings** if you prefer lyrics from one catalog.
- **When lyrics aren't found**, LyricBar lets you search manually or import your own local `.lrc` file. You can also fine-tune timing per track (`-0.5s`, `-0.1s`, `+0.1s`, `+0.5s`) whenever a song feels slightly ahead or behind.

---

## Floating Lyrics Experience

Enjoy smooth, synchronized floating lyrics while browsing, texting, or gaming:

- **Tap & hold gestures** — Tap the HUD to resync, triple-tap to jump back into LyricBar, or hold for one second to reposition it anywhere on screen.
- **2D resize & alignment** — Turn on drag handles to adjust width, height, and placement freely.
- **Separate Portrait & Landscape profiles** — Place the HUD in different spots depending on how you hold your phone or tablet.
- **Lock position & size** — Prevent accidental drags while keeping tap-to-resync and triple-tap launch active.
- **Click-through overlay** — Let every tap pass straight through the lyrics bar to the app underneath.
- **Clean notifications** — Both the running overlay notification and update notifications use a crisp, simplified monochrome LyricBar glyph.

---

## Personalization

Make LyricBar look the way you like:

- **HUD presets** — Pick from **Minimal**, **Frosted**, **Midnight**, or **Karaoke**, or tweak any setting to create your own style.
- **Frosted appearance & backdrops** — Choose between a clean text-only overlay, solid **Black** or **Grey** backdrops, or a native blurred **Frosted** surface with adjustable opacity, corner radius, padding, Glass Rim, and Soft Shadow.
- **Colors & dynamic accents** — Pick independent **Active** and **Inactive** lyric colors, save favorite swatches, or enable **Dynamic Accent Color** to pull balanced accents from the current album cover.
- **Lyric animations** — Select Karaoke (with adjustable sweep speed and optional Enhanced Glow), Smooth Slide, Fade, Blur Reveal, Typewriter, or Instant.
- **Separate app & HUD fonts** — Choose from 8 bundled fonts for the app interface (with an independent **Bold Titles** toggle) and 12 bundled fonts or your own imported `.ttf` / `.otf` files for the floating HUD.
- **Dark-first Material 3 themes** — Pick from curated pastel palettes (*Rose Quartz*, *Lavender Mist*, *Peach Ember*, *Sage Serenity*) or Material You dynamic colors on Android 12+.

---

## Playback & History

- **Now Playing** — Full-screen view with expanded ambient album-art glow, live 3-line lyrics preview, seek bar, playback controls, and a clean **Ready to Sync** state when nothing is playing.
- **Synchronized Lyrics** — Auto-scrolling full lyric view with pause-on-scroll, one-tap resume, source selector, and timing offset controls.
- **Swipe navigation & adaptive layouts** — Swipe between **Now Playing**, **Lyrics**, **Settings**, and **History** in portrait, or use the side navigation rail on landscape and wider screens.
- **Playback History** — Tracks are grouped into *Today*, *Yesterday*, *Earlier This Week*, *Earlier This Month*, and *Older* with cached artwork thumbnails. You can toggle recording on or off anytime in **Settings**.

---

## Backup, Restore & Updates

### Portable Backup & Restore
Save your LyricBar setup as a single `.zip` file containing your app settings, HUD layout, custom fonts, playback history, and imported `.lrc` lyrics. Restore everything easily on the same device or after switching phones.

### Updates on Your Terms
- **Configurable checks** — Automatically check for new stable GitHub releases every 12 hours, 24 hours (default), 2 days, 5 days, or 15 days.
- **Compact release highlights** — Update notifications show short **New** and **Fixed** highlights when expanded, plus a **View Changelog** button to read the full release notes inside LyricBar.
- **One-time What's New popup** — After updating to a newer version, LyricBar shows a short summary once on your next launch (never on fresh installs or repeated launches).
- **Manual confirmation required** — Updates are never downloaded or installed silently. Every download is verified before being passed to Android's package installer.

---

## Download & Installation

👉 **[Download the Latest Release](https://github.com/Ishaanj2007/LyricBar/releases/latest)**

1. Download the `.apk` file from the latest GitHub Release.
2. Open it on your Android device and allow installation from unknown sources if prompted.
3. Launch LyricBar and follow the first-launch screen to enable **Display over other apps** and **Notification access**.
4. Play a song in your favorite music app and enjoy synced floating lyrics.

*You can also check for updates anytime under **Settings → About & Developer → Check for Updates**.*

---

## Requirements & Permissions

- **Android version:** Android 8.0 (API 26) or newer (targets Android 15 / API 35).
- **Internet access:** Needed to fetch online lyrics and check for updates.

| Permission | Why It's Needed |
| :--- | :--- |
| **Display over other apps** | Draws the floating lyrics HUD above other apps. |
| **Notification access** | Reads active media playback info and timing so lyrics stay in sync. |
| **Notifications** *(Android 13+)* | Shows the running overlay control notification and optional update alerts. |
| **Internet** | Looks up lyrics from online sources and checks/downloads GitHub releases. |
| **Install unknown apps** | Only used when you choose to install a verified in-app update. |
| **Vibration** | Provides subtle haptic feedback for hold-to-reposition and controls. |

---

## Known Limitations

- **Dynamic wallpaper colors:** Material You wallpaper theming requires Android 12 or newer. On Android 8.0–11, curated pastel palettes are available instead.
- **App theme:** LyricBar currently uses a dark Material 3 interface across all screens.
- **Battery & popup restrictions:** Some Android skins (MIUI/HyperOS, ColorOS, EMUI) may require manually allowing background popups or disabling aggressive battery optimization so the floating overlay stays running.
- **Unsupported players:** Media apps that don't share standard playback metadata or timestamps with Android cannot be synced automatically.

---

## For Developers

LyricBar is an open-source, single-module Android app written in **Kotlin 2.0.21** with **Jetpack Compose**, **Material 3**, **Haze** frosted blur, **Room**, **DataStore**, **WorkManager**, **OkHttp**, and **Coroutines**.

For detailed architecture notes, component maps, persistence design, and contributor rules, see **[LYRICBAR_CONTEXT.md](LYRICBAR_CONTEXT.md)** and **[CHANGELOG.md](CHANGELOG.md)**.

### Building from Source

```bash
git clone https://github.com/Ishaanj2007/LyricBar.git
cd LyricBar

# Linux / macOS
chmod +x gradlew
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

```bat
:: Windows
gradlew.bat :app:assembleDebug
gradlew.bat :app:testDebugUnitTest
```

### Project Structure

```text
.
├── .github/
│   ├── workflows/
│   │   └── ci.yml                      # Automated GitHub Actions CI workflow
│   └── ISSUE_TEMPLATE/
├── Screenshots/
│   ├── Screenshot1_NowPlaying.jpg      # Now Playing Screen
│   ├── Screenshot2_Lyrics.jpg          # Synchronized Lyrics View
│   ├── Screenshot3_History.jpg         # Playback History Log
│   ├── Screenshot4_Settings.jpg        # Settings & HUD Presets
│   ├── Screenshot5_HudInteraction.jpg  # Floating HUD & Interaction
│   ├── Screenshot6_LyricsAnimation.jpg # Lyrics Animation Settings
│   ├── Showcase-vid.gif                # App Demo GIF
│   └── lyricbarlogo.png                # App Brand Logo
├── app/
│   ├── build.gradle.kts                # App build config & dependencies
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/example/
│       │   │   ├── LyricBarApp.kt
│       │   │   ├── MainActivity.kt
│       │   │   ├── data/               # Storage, repositories, backup, fonts & updater
│       │   │   ├── domain/             # Lyrics timing, parsers & 8 provider clients
│       │   │   ├── service/            # Media listener, overlay service & HUD layout
│       │   │   └── ui/                 # Compose screens, HUD overlay & theme
│       │   └── res/                    # Drawables, bundled fonts & XML resources
│       ├── test/                       # Local unit tests
│       └── androidTest/                # Instrumented Android tests
├── gradle/
│   ├── libs.versions.toml              # Dependency version catalog
│   └── wrapper/
├── build.gradle.kts
├── settings.gradle.kts
├── CHANGELOG.md                        # Version-by-version changelog
├── LYRICBAR_CONTEXT.md                 # Detailed technical & architecture reference
├── LICENSE
└── README.md
```

### Contributing

1. Fork the repository and create a feature branch (`git checkout -b feature/your-change`).
2. Make your changes and run unit tests to verify everything passes.
3. Open a Pull Request with a clear summary of what changed.

---

## License & Credits

Licensed under the [MIT License](LICENSE).

Lyrics are retrieved from public and community-maintained catalogs, including **LastWave Lyrics** ([clashgram.org](https://clashgram.org)) and **Unison**, with attribution shown inside the app.

<p align="center">
  Maintained by <a href="https://github.com/Ishaanj2007">Ishaan</a> • Open source and built with Jetpack Compose.
</p>
