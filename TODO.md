# VIBRA — Development TODO & Progress Tracker

## Environment & Prerequisites
- [x] Inspect development environment (Git 2.56.0.4, VLC at `C:\Program Files\VideoLAN\VLC`)
- [x] Install JDK 17 (`17.0.21.1`) and configure `JAVA_HOME`
- [x] Install Android SDK (Command-line tools, Platform 35, Build-Tools 35.0.0 & 34.0.0) and configure `local.properties`

## Phase 1: Project Foundation
- [x] Configure Gradle & `libs.versions.toml` (KMP, Compose Multiplatform, SQLDelight, Ktor, Koin, Coil)
- [x] Set up `:shared` and `:composeApp` modules (`commonMain`, `androidMain`, `jvmMain`)
- [x] Define core shared interfaces (`AudioPlayer`, `MusicRepository`, `PlaylistRepository`, `LyricsRepository`, `OnlineMusicProvider`, `ThemeRepository`, `WallpaperManager`, `DeviceMediaScanner`, `WidgetController`)
- [x] Establish adaptive navigation (Mobile bottom bar / Desktop rail) & base design system
- [x] Compile and run/verify basic app on Windows Desktop (`:composeApp:compileKotlinDesktop`) & Android (`:composeApp:assembleDebug`)

## Phase 2: Offline Music
- [x] Implement SQLDelight database schema & migrations
- [x] Android MediaStore & SAF scanner + metadata/artwork extraction
- [x] Windows recursive folder scanner + metadata/artwork extraction
- [x] Shared `MusicRepository` with duplicate detection & categories (All Songs, Albums, Artists, Folders, Recently Added, Recently Played, Most Played, Favorites)
- [x] Android `Media3AudioPlayer` + `MediaSessionService` background playback
- [x] Windows `VlcjAudioPlayer` via LibVLC

## Phase 3: Playlists & Player Controls
- [x] Queue management, Shuffle, Repeat (Off, One, All)
- [x] Custom A-B looping (set A, set B, adjust +/- 1s, clear)
- [x] Playback speed, volume, sleep timer, playback state persistence across restarts
- [x] Unlimited playlists (create, rename/edit, delete, add/remove/reorder tracks, descriptions, smart playlists)
- [x] Favorites & PlaybackHistory tracking

## Phase 4: Online Music & URL Integration
- [x] Add Music URL screen (input, clipboard paste, MIME/metadata validation, Add/Play/Cancel)
- [x] Saved Online Tracks, Recently Played Online, Online Playlists
- [x] Unified playback for local & online tracks
- [x] Extensible `OnlineMusicProvider` (Direct URL, Internet Archive)

## Phase 5: Synchronized Lyrics
- [x] LRC parser & timestamp synchronization engine
- [x] Plain-text & timed lyrics UI (auto-scroll, highlight, typography, full-screen, tap-to-seek)
- [x] Local `.lrc` import, online LRCLIB sync, and manual lyrics editor

## Phase 6: Dynamic Theme Engine
- [x] Album artwork dominant color extraction & palette caching
- [x] Theme modes (Dynamic Album Art, AMOLED Black, Dark, Light, Custom Color, Gradient, Minimal)
- [x] Appearance customization (accent, background, transparency, blur, typography, animations, corner radius, artwork size)
- [x] Saved custom theme presets

## Phase 7: Widgets
- [x] Android App Widgets (Small, Medium, Large) with playback controls & theme sync
- [x] Windows Desktop Mini-Player (always-on-top, compact layout, theme sync, system tray)

## Phase 8: Dynamic Wallpaper Engine
- [x] Wallpaper style generator (Original, Blurred, Gradient, Artistic, Minimalist, Song Info)
- [x] Android `WallpaperManager` integration & restore
- [x] Windows `SystemParametersInfoW` desktop wallpaper integration & restore

## Phase 9: Advanced Functionality
- [x] Equalizer, Crossfade, Audio Normalization (Android Media3 & Windows LibVLC)
- [x] Sleep timer & Listening statistics

## Phase 10: Testing & Release
- [x] Unit & integration tests (`:shared:jvmTest`, `:shared:testDebugUnitTest`)
- [x] Android APK (`composeApp/build/outputs/apk/debug/composeApp-debug.apk`) & Windows Desktop JAR (`composeApp/build/libs/composeApp-desktop.jar`) built and verified
- [x] Architecture & Progress documentation (`ARCHITECTURE.md`, `TODO.md`)
