# VIBRA — System Architecture

## 1. Overview
VIBRA is a private, cross-platform personal music ecosystem built with **Kotlin Multiplatform (KMP)** and **Compose Multiplatform**, targeting:
- **Android** (Jetpack Compose, Media3 ExoPlayer, MediaSession, Foreground Service, MediaStore + SAF, Glance App Widgets, WallpaperManager)
- **Windows Desktop 10/11** (Compose Desktop / JVM, LibVLC via VLCJ, Windows file-system scanner, Desktop Mini-Player, Windows `SystemParametersInfo` wallpaper integration)

All business logic, state management, database persistence, lyrics synchronization, dynamic theme palette generation, and online provider abstractions live in shared KMP code (`composeApp/src/commonMain` and `shared/`), while platform-specific integrations are isolated in `androidMain` and `jvmMain` (desktop).

---

## 2. Module & Source-Set Structure

```text
vibra/
├── gradle/
│   └── libs.versions.toml          # Version catalog (Kotlin, Compose, SQLDelight, Ktor, Koin, Media3, VLCJ, Coil)
├── build.gradle.kts                # Root Gradle configuration
├── settings.gradle.kts             # Module includes (:composeApp, :shared)
├── shared/                         # Pure KMP business logic, domain, data, DI, SQLDelight
│   └── src/
│       ├── commonMain/
│       │   ├── kotlin/com/vibra/shared/
│       │   │   ├── domain/
│       │   │   │   ├── model/      # Song, Album, Artist, Playlist, Lyrics, SavedStream, ThemePreset, UserSettings
│       │   │   │   └── interfaces/ # AudioPlayer, MusicRepository, PlaylistRepository, LyricsRepository,
│       │   │   │                   # OnlineMusicProvider, ThemeRepository, WallpaperManager,
│       │   │   │                   # DeviceMediaScanner, WidgetController
│       │   │   ├── player/         # PlaybackController, QueueManager, ABLoopController, SleepTimer
│       │   │   ├── lyrics/         # LrcParser, LyricsSyncEngine
│       │   │   ├── theme/          # DynamicPaletteExtractor, ThemeEngine, ThemePresets
│       │   │   ├── online/         # UrlValidator, OnlineMusicManager, Providers (DirectUrl, InternetArchive, Jamendo)
│       │   │   ├── data/           # SQLDelight repository implementations & mappers
│       │   │   └── di/             # Koin commonModule + expect platformModule()
│       │   └── sqldelight/com/vibra/db/
│       │       └── VibraDatabase.sq
│       ├── androidMain/            # Android implementations (Media3AudioPlayer, MediaStoreScanner, AndroidWallpaperManager, etc.)
│       └── jvmMain/                # Windows implementations (VlcjAudioPlayer, WindowsFolderScanner, WindowsWallpaperManager, etc.)
├── composeApp/                     # Compose Multiplatform UI + Platform entrypoints
│   └── src/
│       ├── commonMain/
│       │   └── kotlin/com/vibra/ui/
│       │       ├── theme/          # VibraTheme, adaptive tokens, dynamic color transitions
│       │       ├── navigation/     # Home, Library, Search, Playlists, Settings, NowPlaying, Lyrics, Online
│       │       ├── components/     # MiniPlayer, ArtworkCard, TrackRow, LoopControls, EqualizerSheet
│       │       └── screens/        # Adaptive mobile & desktop layouts
│       ├── androidMain/            # MainActivity, PlaybackService (MediaSessionService), Glance Widgets
│       └── jvmMain/                # Desktop Main.kt, MainWindow, Desktop Mini-Player window, System Tray
├── ARCHITECTURE.md
└── TODO.md
```

---

## 3. Core Shared Interfaces (`shared/commonMain`)

| Interface | Responsibility | Android Implementation | Windows (JVM) Implementation |
|---|---|---|---|
| `AudioPlayer` | Unified playback (play/pause, seek, speed, volume, A-B loop, gapless, crossfade, equalizer, state `StateFlow`) | `Media3AudioPlayer` (ExoPlayer + `MediaSessionService`) | `VlcjAudioPlayer` (LibVLC via VLCJ) |
| `DeviceMediaScanner` | Scan local storage for audio & extract metadata + artwork | `AndroidMediaScanner` (MediaStore + SAF) | `WindowsMediaScanner` (Recursive folder scan + JAudioTagger/VLC metadata) |
| `MusicRepository` | CRUD & reactive queries for songs, albums, artists, favorites, history, duplicate detection | Shared SQLDelight implementation | Shared SQLDelight implementation |
| `PlaylistRepository` | Unlimited playlists, track ordering, smart playlists, offline+online tracks | Shared SQLDelight implementation | Shared SQLDelight implementation |
| `LyricsRepository` | LRC import/export, manual editing, legitimate API lookup | Shared SQLDelight + Ktor | Shared SQLDelight + Ktor |
| `OnlineMusicProvider` | Extensible provider contract for search & playable stream resolution | Shared Ktor providers | Shared Ktor providers |
| `ThemeRepository` | Persist theme presets, user appearance settings, cached palettes | Shared SQLDelight implementation | Shared SQLDelight implementation |
| `WallpaperManager` | Apply/restore OS wallpaper from artwork/generated styles | `AndroidWallpaperManager` (`android.app.WallpaperManager`) | `WindowsWallpaperManager` (User32 `SystemParametersInfoW` via JNA) |
| `WidgetController` | Sync now-playing & theme state to widgets / mini-player | `AndroidWidgetController` (`AppWidgetProvider` + PiP) | `WindowsMiniPlayerController` (Draggable floating window + Tray) |
| `AudioVisualizer` | Real-time FFT frequency & waveform analysis | `AndroidAudioVisualizer` (`android.media.audiofx.Visualizer`) | `WindowsAudioVisualizer` (LibVLC PCM `AudioCallback` + `FftProcessor`) |
| `StatisticsRepository` | Meaningful listening session tracking & analytics | Shared SQLDelight implementation | Shared SQLDelight implementation |

---

## 4. Database Schema (SQLDelight)
Entities in `VibraDatabase.sq`:
- `Song` (id, title, artistId, albumId, durationMs, genre, year, filePath, normalizedPath, artworkUri, sourceType, streamUrl, dateAdded, playCount, lastPlayedAt)
- `Artist` (id, name, artworkUri)
- `Album` (id, title, artistId, year, artworkUri)
- `Playlist` (id, name, description, artworkUri, isSmart, smartRuleJson, createdAt, updatedAt)
- `PlaylistTrack` (id, playlistId, songId, position, addedAt)
- `PlaybackHistory` (id, songId, playedAt, durationPlayedMs)
- `Favorite` (songId, addedAt)
- `Lyrics` (id, songId, format, content, source, updatedAt)
- `SavedStream` (id, sourceUrl, title, artist, artworkUrl, durationMs, providerName, lastValidationStatus, lastValidatedAt, mimeType)
- `ThemePreset` (id, name, mode, accentColorHex, backgroundHex, transparency, blurRadius, cornerRadius, artworkSize, fontScale, animationsEnabled, isCustom)
- `UserSettings` (key, value)

---

## 5. Platform Limitations & Design Notes
- **Windows LibVLC**: Requires VLC (`libvlc.dll`) installed (detected at `C:\Program Files\VideoLAN\VLC`) or bundled alongside the distribution.
- **Windows Lock Screen**: Windows does not expose a simple public Win32 `SystemParametersInfo` API for lock screen wallpaper without WinRT `LockScreen` APIs or Group Policy; desktop wallpaper is supported natively via `SystemParametersInfoW(SPI_SETDESKWALLPAPER)`.
- **Windows Widgets**: Windows 11 Widgets Board requires packaged MSIX + Adaptive Cards provider; VIBRA provides a native Compose Desktop **Always-On-Top Mini-Player** and **System Tray** controls instead of claiming native Windows 11 Widget Board integration.
- **Online Music**: Only direct audio streams and authorized/licensed APIs (e.g., Internet Archive, Jamendo, or official user-authorized endpoints) are supported. Webpage URLs are never blindly treated as audio streams; DRM/paywalls are never bypassed.
