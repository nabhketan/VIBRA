# VIBRA AI Music Intelligence Engine — Implementation Audit

**Audit Date:** 2026-12-28
**Scope:** Existing VIBRA repository (`c:\Users\ASUS\C-Practice\music_app`, commit `db91434`)
**Constraint:** Read-only inspection — no working application features were modified during this audit.

---

## 1. Existing Architecture

VIBRA is a **Kotlin Multiplatform (KMP)** + **Compose Multiplatform** application targeting **Android** (API 26–35, JVM 17) and **Windows Desktop** (JVM 17). It does **not** target iOS or Kotlin/Native today.

### Gradle Modules & Source Sets
- **`:shared`** (`shared/build.gradle.kts`) — KMP library (`androidTarget` + `jvm`)
  - `commonMain`: Domain models, repository interfaces & SQLDelight implementations, Ktor networking (`UrlValidator`, `DirectUrlProvider`, `InternetArchiveProvider`, `OnlineMusicRepository`), lyrics (`LrcParser`, `LyricsRepositoryImpl`), stats (`StatisticsRepository`, `ListeningSessionTracker`), `PlaybackStateRestorer`, `SleepTimerController`, `FftProcessor`, Koin `commonModule`.
  - `androidMain`: `DatabaseDriverFactory` (`AndroidSqliteDriver`), `Media3AudioPlayer`, `AndroidMediaScanner` (MediaStore + SAF), `AndroidAudioVisualizer`, `ArtworkPaletteExtractor`, `AndroidWidgetController`, `PlatformActions`, Koin `platformModule()`.
  - `jvmMain`: `DatabaseDriverFactory` (`JdbcSqliteDriver`), `VlcjAudioPlayer` (LibVLC PCM callback + `tanh` limiter), `WindowsMediaScanner` (recursive walk + `jaudiotagger`), `WindowsAudioVisualizer`, `ArtworkPaletteExtractor`, `WindowsWidgetController`, `PlatformActions`, Koin `platformModule()`.
  - `commonTest`: `LrcParserTest`, `PaletteColorMathTest`, `FftProcessorTest`.
  - `jvmTest`: `MusicAndPlaylistRepositoryTest`, `StatisticsRepositoryTest`.
- **`:composeApp`** (`composeApp/build.gradle.kts`) — Compose Multiplatform UI + platform entry points (`androidTarget` + `jvm("desktop")`)
  - `commonMain`: `VibraApp`, `VibraDestination` (`HOME`, `LIBRARY`, `SEARCH`, `PLAYLISTS`, `STATS`, `SETTINGS`), `VibraTheme`, screens (`HomeScreen`, `LibraryScreen`, `SearchScreen`, `PlaylistsScreen`, `OnlineMusicScreen`, `StatisticsScreen`, `SettingsScreen`), overlays (`LyricsOverlay`, `VisualizerOverlay`), dialogs (`AddFolderDialog`, `EqualizerDialog`, `QueueDialog`, `SongMenu`).
  - `androidMain`: `MainActivity`, `VibraApplication`, `VibraPlaybackService` (Media3 `MediaSessionService`), `FloatingMiniPlayerService` (overlay window), `VibraWidgetProvider`.
  - `desktopMain`: `Main.kt` (main window, tray icon, always-on-top mini-player window).

### Existing SQLDelight Schema (`VibraDatabase.sq`, version 1)
Tables currently defined:
- `Artist(id, name, artworkUri)`
- `Album(id, title, artistId, year, artworkUri)`
- `Song(id, title, artistId, artistName, albumId, albumTitle, durationMs, genre, year, filePath, normalizedPath UNIQUE, artworkUri, sourceType, streamUrl, mimeType, dateAdded, playCount, lastPlayedAt)`
- `Playlist(id, name, description, artworkUri, isSmart, smartRuleJson, createdAt, updatedAt)`
- `PlaylistTrack(id, playlistId, songId, position, addedAt)`
- `PlaybackHistory(id, songId, playedAt, durationPlayedMs)`
- `Favorite(songId, addedAt)`
- `Lyrics(id, songId, format, content, source, updatedAt)`
- `SavedStream(id, sourceUrl UNIQUE, title, artist, artworkUrl, durationMs, providerName, lastValidationStatus, lastValidatedAt, mimeType)`
- `ThemePreset(...)`
- `UserSettings(key, value)`

### Current Dependency Versions (`gradle/libs.versions.toml`)
| Library / Plugin | Version | Scope |
|---|---|---|
| Kotlin / Compose Compiler | `2.1.0` | All |
| Compose Multiplatform | `1.7.1` | `:composeApp` |
| AGP | `8.7.2` | Android (`minSdk 26`, `compileSdk/targetSdk 35`) |
| `kotlinx-coroutines` | `1.9.0` | Core / Android / Swing |
| `kotlinx-serialization-json` | `1.7.3` | `:shared` |
| `kotlinx-datetime` | `0.6.1` | `:shared` |
| SQLDelight | `2.0.2` | Runtime, Coroutines, Android driver, JDBC SQLite driver |
| Ktor Client | `3.0.1` | Core, OkHttp, Content Negotiation, JSON |
| Koin | `4.0.0` | Core, Android, Compose |
| Coil | `3.0.4` | Compose, Ktor3 network |
| AndroidX Media3 | `1.5.0` | ExoPlayer, Session, UI |
| VLCJ | `4.10.1` | `:shared` `jvmMain` |
| JNA / JNA Platform | `5.15.0` | `:shared` `jvmMain` |
| JAudioTagger | `3.0.1` | `:shared` `jvmMain` |

---

## 2. Existing Reusable Modules

| Module / File | Reuse Plan in AI Engine |
|---|---|
| `shared/.../data/MusicRepositoryImpl.kt` | Source of truth for `Song`, `Artist`, `Album`, `Favorite`, and library CRUD. Extended (not duplicated) with metadata/availability fields. |
| `shared/.../data/PlaylistRepositoryImpl.kt` | Reused directly by `SmartPlaylistGenerator` to save, update, and persist generated playlists (`isSmart`, `smartRuleJson`). |
| `shared/.../data/ThemeRepositoryImpl.kt` | Reused via `UserSettings` key/value storage for AI toggles, LLM opt-in settings, and feature flags (never storing API keys in source). |
| `shared/.../stats/StatisticsRepository.kt` | Source of `PlaybackHistory` and configurable `min_listen_seconds` for `UserPreferenceEngine`. |
| `shared/.../stats/ListeningSessionTracker.kt` | Already avoids double-counting play/pause toggles; can be extended in Stage 5 to emit completion %, skip timing, and session end events. |
| `shared/.../domain/interfaces/AudioPlayer.kt` | Central playback contract consumed by `AutoDJEngine` and `SmartShuffleEngine` via queue APIs (`addToQueue`, `reorderQueue`, `playSong`). |
| `shared/.../scanner/AndroidMediaScanner.kt` | Reused and enriched for Stage 1 metadata extraction (adding track number, size, bitrate, genre, date modified, fingerprint). |
| `shared/.../scanner/WindowsMediaScanner.kt` | Reused and enriched for Stage 1 metadata extraction via `jaudiotagger 3.0.1` (`TRACK`, `bitRate`, `format`, `fileSize`, `lastModified`, fingerprint). |
| `shared/.../online/OnlineMusicRepository.kt` + `UrlValidator.kt` | Reused so online streams keep their validated metadata, MIME type, and URL identity without unauthorized scraping. |
| `shared/.../visualizer/FftProcessor.kt` | Reference only — see pre-existing bug in Section 5 before reusing FFT math. |
| `shared/.../platform/PlatformActions.kt` | Exposes `isOnline: StateFlow<Boolean>` for gating optional online LLM/provider calls and falling back cleanly offline. |
| `composeApp/.../ui/theme/VibraTheme.kt` + `VibraUiKit.kt` | Reused verbatim by the future **VIBRA Intelligence** UI section for full dark/light/dynamic-theme consistency. |

---

## 3. Missing Components

1. **AI Architecture Package (`shared/src/commonMain/kotlin/com/vibra/shared/ai/`)**: None of the 9 subpackages (`analysis`, `classification`, `recommendation`, `playlist`, `shuffle`, `autodj`, `natural_language`, `models`, `repository`) or 11 required interfaces currently exist.
2. **SQLDelight AI Tables & Migration Pipeline**:
   - Missing tables: `TrackAudioFeatures`, `TrackClassification`, `TrackMood`, `TrackGenre`, `UserMusicPreferences`, `TrackFeedback`, `RecommendationHistory`, `PlaylistGenerationHistory`, `AIAnalysisStatus`, `AIModelVersion`.
   - Missing enriched metadata columns on `Song` (`trackNumber`, `fileSizeBytes`, `bitrateKbps`, `audioFormat`, `fileFingerprint`, `lastModifiedMs`, `isAvailable`, `metadataQuality`, `normalizedTitle`, `normalizedArtist`, `normalizedAlbum`).
   - Missing `1.sqm` migration files and JVM `PRAGMA user_version` migration runner.
3. **Metadata Analysis & Identity System (Stage 1)**:
   - Missing `MetadataNormalizer` (Unicode/whitespace/junk-tag stripping, `"<unknown>"` handling, case/diacritic folding).
   - Missing partial-content file fingerprinting (SHA-256 over head/mid/tail chunks + size) to distinguish files even when tags are incomplete or files are renamed/moved.
   - Missing duplicate detection beyond exact `normalizedPath` (fingerprint match + duration/metadata similarity grouping).
   - Missing availability verification (flagging deleted/unreachable local files or broken streams).
4. **Audio Feature Extraction Pipeline (Stage 2)**: No offline PCM decoder or DSP extractor exists for BPM, tempo, energy, loudness (LUFS/RMS), spectral centroid, rolloff, bandwidth, ZCR, rhythm/onset strength, chroma (12-bin pitch class), instrumentalness, danceability, or acousticness.
5. **Classification Engine (Stage 3)**: No hybrid metadata + audio feature + optional ML classifier for moods/genres, confidence tracking, or user manual override storage.
6. **Recommendation & Similarity Engine (Stage 4)**: No normalized feature vector builder, cosine similarity engine, configurable weighting, explanation generator, or artist/album/song similarity queries.
7. **Personalization Signals (Stage 5)**: `PlaybackHistory` does not record `durationTotalMs`, `completionRatio`, or `wasSkipped`; no preference decay or `TrackFeedback` storage exists.
8. **AI Playlist Generator, Smart Shuffle, Auto DJ, Natural-Language Parser (Stages 6–9)**: None implemented yet.
9. **VIBRA Intelligence UI (Stage 14)**: No destination or screens exist for AI analysis progress, pause/resume/cancel, mood explorer, similar songs, Auto DJ controls, smart shuffle mode selector, or natural-language playlist builder.

---

## 4. Dependency Compatibility & Evaluation

No external DSP or ML dependencies are currently declared in `libs.versions.toml`, and builds run cleanly with `--offline`. Only `androidx.media3`, `androidx.sqlite`, and transitive `org.tensorflow` artifacts were observed in the local Gradle cache.

| Candidate | Platforms | License | Build / Offline Compatibility | Audit Recommendation |
|---|---|---|---|---|
| **Pure Kotlin KMP DSP (`shared/ai/analysis`)** | Android + Windows (JVM) + any future KMP target | Project license (zero 3rd-party deps) | Works offline immediately, zero native binaries, deterministic & unit-testable | **Selected** for Stage 2 FFT/spectral/RMS/ZCR/chroma/tempo/onset analysis |
| **Android `MediaExtractor` + `MediaCodec`** | Android API 26+ | Android OS built-in | Zero deps, decodes MP3/AAC/M4A/FLAC/WAV/OGG/OPUS to PCM segments | **Selected** for Stage 2 Android segment decoder |
| **`javax.sound.sampled` + LibVLC (`vlcj 4.10.1`)** | Windows JVM | Built-in JDK / LGPL (external VLC) | Already installed (`vlcj 4.10.1` + VLC at `C:\Program Files\VideoLAN\VLC`); `javax.sound` handles WAV directly; LibVLC handles MP3/FLAC/M4A/OGG/OPUS PCM decode | **Selected** for Stage 2 Windows segment decoder (with clean error handling if LibVLC is unavailable) |
| **`jaudiotagger 3.0.1`** | Windows JVM (already included) | LGPL 2.1+ | Already in `libs.versions.toml` and Gradle cache | **Selected** for Stage 1 Windows metadata extraction |
| **TarsosDSP** | JVM / legacy Android | **GPLv3** | Copyleft conflict if app is closed-source; aging Maven artifacts; `javax.sound` conflicts on Android | **Rejected** |
| **Essentia** | C++ (requires NDK/JNI) | **AGPLv3** (commercial license required otherwise) | High cross-compilation complexity (Android ARM64/x86_64 + Windows x64), not in Gradle cache | **Rejected** |
| **ONNX Runtime** | Android + JVM | MIT | Viable optional backend for Stage 3 ML classification; NOT in Gradle cache; adds ~15–40 MB binary size per platform; requires verified model weights & license | **Deferred (optional plugin interface in Stage 3)** |
| **LiteRT** | Android primary (limited JVM) | Apache 2.0 | Android-focused; NOT in Gradle cache; breaks cross-platform parity without separate JVM runtime | **Deferred (optional Android-only backend in Stage 3)** |

---

## 5. Platform-Specific Limitations & Pre-Existing Issues Discovered

1. **CRITICAL — Windows SQLDelight Migrations Not Invoked (`DatabaseDriverFactory.jvm.kt`)**:
   - Currently runs `VibraDatabase.Schema.create(driver)` **only** when `vibra.db` does not exist. Existing desktop databases at `~/.vibra/vibra.db` will **never** execute schema migrations unless we track `PRAGMA user_version` and invoke `VibraDatabase.Schema.migrate(driver, currentVersion, VibraDatabase.Schema.version)`.
2. **CRITICAL — SQLite Foreign Keys Not Enabled Explicitly**:
   - Neither `DatabaseDriverFactory.android.kt` nor `DatabaseDriverFactory.jvm.kt` executes `PRAGMA foreign_keys = ON;`. Without it, SQLite ignores `ON DELETE CASCADE` / `ON DELETE SET NULL` constraints across both existing and new AI tables.
3. **Pre-Existing Bug — `FftProcessor.kt` line 50**:
   - In `shared/src/commonMain/kotlin/com/vibra/shared/visualizer/FftProcessor.kt`, the butterfly imaginary term computes `wr * imag[oddIdx] + wi * real[evenIdx]` instead of `wr * imag[oddIdx] + wi * real[oddIdx]`, and calls `Math.pow(...)` (JVM-only, not `kotlin.math.pow`). Per audit rules, existing visualizer code is **not** modified here; Stage 2 will implement a verified, multiplatform-safe `DspMath` utility under `shared/ai/analysis/`.
4. **Pre-Existing Quirk — `MusicRepositoryImpl.upsertSongs`**:
   - Generates `artistId` / `albumId` using 32-bit `String.hashCode()` (collision-prone across large libraries).
   - Deduplicates exclusively by `normalizedPath`, so moved/renamed files or SAF-vs-MediaStore dual references produce duplicate rows.
5. **Pre-Existing Quirk — Playback History Double-Entry Risk**:
   - `VibraApp.kt` calls `musicRepository.recordPlayback(song.id, 0L)` immediately on track tap, while `ListeningSessionTracker` independently calls `statisticsRepository.recordNewSession(songId, accumulatedMs)` after `min_listen_seconds`. Stage 5 personalization must filter/ignore `0L`-duration quick-tap rows or unify recording so skips/plays aren't miscounted.
6. **Pre-Existing Quirk — `VlcjAudioPlayer.handleTrackFinished()` Ignores Shuffle**:
   - `skipToNext()` respects `state.isShuffleEnabled`, whereas `handleTrackFinished()` always advances sequentially (`currentIndex + 1`). Smart Shuffle & Auto DJ should manage ordered upcoming queue items directly without breaking existing playback.
7. **Android MediaStore & Scoped Storage**:
   - `AndroidMediaScanner` reads `MediaStore.Audio.Media.DATA` (deprecated on API 29+) and omits `TRACK`, `SIZE`, `BITRATE`, `GENRE` (API 30+), and `DATE_MODIFIED`. SAF URIs (`content://...`) are not seekable `java.io.File` paths — fingerprinting and decoding must read via `ContentResolver.openInputStream` / `openFileDescriptor`.
8. **Leftover Dead Wallpaper Files (Round 3 cleanup note)**:
   - `WallpaperManager.kt`, `AndroidWallpaperManager.kt`, `WindowsWallpaperManager.kt`, and unused imports in `PlatformModule.android.kt` / `PlatformModule.jvm.kt` remain on disk though DI bindings were removed. Left untouched during audit to avoid scope creep.
9. **Windows Hardware/Offline Constraints**:
   - Audio decoding on Windows for compressed formats (MP3/FLAC/M4A/OGG/OPUS) depends on LibVLC being installed on the machine (already detected at `C:\Program Files\VideoLAN\VLC`). Pure Java fallback handles WAV directly.
   - No ADB device or emulator is attached in this environment; Android verification is limited to unit tests (`:shared:testDebugUnitTest`) and APK compilation (`:composeApp:assembleDebug`) until tested on hardware.

---

## 6. Proposed Implementation Architecture

All AI code lives under `shared/src/commonMain/kotlin/com/vibra/shared/ai/` (plus minimal platform adapters in `androidMain` / `jvmMain` under `com.vibra.shared.ai.*`), decoupled via Koin DI:

```text
shared/src/commonMain/kotlin/com/vibra/shared/ai/
├── models/             # TrackIdentity, NormalizedTrackMetadata, AudioFeatures, Classification models,
│                       # RecommendationResult, SmartPlaylistCriteria, ShuffleMode, AutoDJState, etc.
├── analysis/           # MusicAnalysisEngine, AudioFeatureExtractor, MetadataNormalizer,
│                       # DuplicateDetector, MetadataAnalysisPipeline, (Stage 2: DspMath, AudioAnalysisEngine)
├── classification/     # MusicClassifier, MoodClassifier, GenreClassifier (Stage 3)
├── recommendation/     # SimilarityEngine, RecommendationEngine, UserPreferenceEngine (Stages 4–5)
├── playlist/           # SmartPlaylistGenerator (Stage 6)
├── shuffle/            # SmartShuffleEngine (Stage 7)
├── autodj/             # AutoDJEngine (Stage 8)
├── natural_language/   # NaturalLanguageQueryParser + optional LLM adapter (Stage 9)
└── repository/         # AiMetadataRepository, AiAnalysisRepository, AiPreferenceRepository
```

Platform-specific implementations injected via `platformModule()`:
- **Stage 1:** `PlatformMetadataReader` (`AndroidMetadataReader` via `MediaStore` + `MediaMetadataRetriever` + `ContentResolver`; `WindowsMetadataReader` via `jaudiotagger` + `java.io.File` + SHA-256 chunk fingerprint).
- **Stage 2:** `PlatformAudioDecoder` (`AndroidAudioDecoder` via `MediaExtractor`/`MediaCodec`; `WindowsAudioDecoder` via `javax.sound.sampled` + LibVLC).

---

## 7. Development Risks & Mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Existing user DB breaks on schema upgrade | High | Add explicit `1.sqm` migration, `PRAGMA user_version` runner on JVM, `PRAGMA foreign_keys = ON`, and automated migration tests (`v1 -> v2`). |
| OOM / UI lag analyzing large libraries | High | Segment-based decoding (never load full tracks into RAM), bounded coroutine concurrency (`Semaphore`), incremental fingerprinting (skip unchanged files), pause/resume/cancel controls. |
| Misleading AI claims (fake features or emotional claims) | Medium | Mark every unextracted feature honestly (`null` / `UNAVAILABLE`, never fabricated), label moods as musical-characteristic estimates, document exact formulas & heuristics. |
| GPL/AGPL license contamination | High | Reject TarsosDSP (GPLv3) and Essentia (AGPLv3); use pure Kotlin KMP DSP + OS APIs + already-installed LGPL libs. |
| Regressing existing VIBRA playback | High | AI runs as isolated optional module; playback never blocks on AI; wrap AI calls in defensive error handling with fallback queues; run full regression tests after every stage. |
| Privacy & API key exposure | High | Local-first processing; zero audio/history uploads by default; explicit opt-in for optional LLM APIs; never hardcode API keys; local rule-based fallback when offline. |
| Duplicate / noisy personalization signals | Medium | Ignore `0L` quick-tap rows in `UserPreferenceEngine`, keep `ListeningSessionTracker` as authoritative session writer, apply time decay and explicit-vs-implicit weighting. |
