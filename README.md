# VIBRA — Personal Cross-Platform Music Ecosystem

VIBRA is a private, advertisement-free Kotlin Multiplatform (KMP) and Compose Multiplatform music application targeting **Android** and **Windows Desktop (10/11)**.

## Features
- **Local Music Library**: Android MediaStore + Storage Access Framework (SAF), Windows recursive folder scanning with JAudioTagger metadata & artwork extraction, duplicate detection, and 8 library categories (`All Songs`, `Albums`, `Artists`, `Folders`, `Recently Added`, `Recently Played`, `Most Played`, `Favorites`).
- **Unified Playback Engine**: Media3 ExoPlayer + `MediaSessionService` background playback on Android; LibVLC (`vlcj`) with real-time PCM audio callbacks on Windows. Supports Play/Pause, Seek, Shuffle, Repeat (`OFF`/`ONE`/`ALL`), Queue reordering, A-B looping (`+/- 1s` adjustment), Speed (`0.5x–2.0x`), 5-band Equalizer, Normalization, Sleep Timer, and state persistence across restarts.
- **Real-Time Audio Visualizer**: Cooley-Tukey Radix-2 FFT (`FftProcessor`) + Android `Visualizer` API / Windows LibVLC PCM callback driving 6 styles (`Spectrum Bars`, `Circular Spectrum`, `Waveform`, `Frequency Spectrum`, `Neon Particles`, `Minimalist`) with full-screen mode, theme color sync, and low-power mode.
- **Smart Artwork & Dynamic Theme Engine**: Cached dominant, primary, and secondary palette extraction (`ArtworkPaletteExtractor`), 7 theme modes, custom theme editor, and smooth transitions.
- **Synchronized Lyrics**: LRC parser, auto-scrolling & tap-to-seek lyrics overlay, LRCLIB sync, `.lrc` paste/import, and manual editor.
- **Online Music & URL Integration**: Direct HTTP/HTTPS audio URL validation (MIME-type checks, rejecting HTML webpages), `InternetArchiveProvider`, saved online tracks, metadata editing, and playlist integration.
- **Listening Statistics & Analytics**: Local SQLDelight session tracking with configurable minimum play threshold (preventing play/pause double counting), Bar/Line/30-day Calendar charts, Top 10 Songs/Artists/Genres, Offline vs Online duration, and CSV/JSON export.
- **Widgets, Floating Mini-Player & PiP**: Android Small/Medium/Large `AppWidgetProvider` + Picture-in-Picture (Android O+); Windows draggable Always-On-Top Floating Mini-Player (Compact/Expanded modes, progress, volume, opacity) + System Tray.
- **Dynamic Wallpaper Engine**: 6 wallpaper styles on Windows (`SystemParametersInfoW` + previous wallpaper restore) and Android (`WallpaperManager`).

## Building & Running

### Windows Desktop
```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
& "$env:USERPROFILE\.gradle\manual\gradle-8.11.1\bin\gradle.bat" :composeApp:run --offline --no-daemon
```

### Android
```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
& "$env:USERPROFILE\.gradle\manual\gradle-8.11.1\bin\gradle.bat" :composeApp:assembleDebug --offline --no-daemon
```
Install via ADB:
```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r "composeApp\build\outputs\apk\debug\composeApp-debug.apk"
```

### Tests
```powershell
& "$env:USERPROFILE\.gradle\manual\gradle-8.11.1\bin\gradle.bat" :shared:jvmTest :shared:testDebugUnitTest --offline --no-daemon
```
