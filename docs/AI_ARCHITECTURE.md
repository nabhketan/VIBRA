# VIBRA AI Music Intelligence Engine — Architecture

## 1. Guiding Principles
1. **Local-First & Privacy-Preserving**: All metadata analysis, DSP feature extraction, classification, similarity scoring, personalization, shuffle, Auto DJ, and rule-based playlist generation run 100% locally. No audio files or listening history leave the device unless the user explicitly enables an optional external API.
2. **Zero Duplication of Core Tables or Player**: Extends existing `VibraDatabase.sq` (`Song`, `Playlist`, `PlaybackHistory`, `Favorite`, `UserSettings`) via versioned migrations and drives playback strictly through the existing `AudioPlayer` interface.
3. **Fault Isolation**: If any AI subsystem fails, crashes, or is disabled in Settings, standard local/online playback, playlists, search, lyrics, and stats continue working unaffected.
4. **Honest Signals**: Every extracted metric tracks its `analysisVersion`, `status`, and `source` (`METADATA`, `AUDIO_DSP`, `ML_MODEL`, `USER_OVERRIDE`). Features that cannot be decoded or extracted remain `null` rather than being fabricated.
5. **Cross-Platform Purity**: All 11 shared interfaces and business logic live in `shared/src/commonMain/kotlin/com/vibra/shared/ai/`, using Kotlin Coroutines and `Flow`. Only file/codec access is delegated to `androidMain` and `jvmMain`.

---

## 2. Package Structure

```text
shared/src/commonMain/kotlin/com/vibra/shared/ai/
├── models/               # Shared immutable DTOs, enums, identity & status types
├── analysis/             # MusicAnalysisEngine, AudioFeatureExtractor, metadata normalization,
│                         # fingerprinting, duplicate detection, DSP primitives
├── classification/       # MusicClassifier, MoodClassifier, GenreClassifier
├── recommendation/       # SimilarityEngine, RecommendationEngine, UserPreferenceEngine
├── playlist/             # SmartPlaylistGenerator
├── shuffle/              # SmartShuffleEngine
├── autodj/               # AutoDJEngine
├── natural_language/     # Structured query parser (local fallback + optional LLM interface)
└── repository/           # SQLDelight-backed AI persistence repositories
```

Platform adapters:
- `shared/src/androidMain/kotlin/com/vibra/shared/ai/` — `AndroidMetadataReader`, (Stage 2: `AndroidAudioDecoder`)
- `shared/src/jvmMain/kotlin/com/vibra/shared/ai/` — `WindowsMetadataReader`, (Stage 2: `WindowsAudioDecoder`)

---

## 3. Core Shared Interfaces (`com.vibra.shared.ai.*`)

| Interface | Package | Responsibility |
|---|---|---|
| `MusicAnalysisEngine` | `ai.analysis` | Orchestrates incremental library analysis (metadata + optional audio DSP), emits progress `StateFlow`, supports pause/resume/cancel & bounded concurrency. |
| `AudioFeatureExtractor` | `ai.analysis` | Extracts real DSP features (BPM, energy, loudness, spectral centroid/rolloff/bandwidth, ZCR, rhythm, chroma, acoustic/instrumental/danceability estimates) from local audio segments. |
| `MusicClassifier` | `ai.classification` | Hybrid orchestrator combining metadata, audio features, optional ML model, and user overrides with confidence scores. |
| `MoodClassifier` | `ai.classification` | Multi-label musical mood characteristic estimator (`Happy`, `Sad`, `Romantic`, `Calm`, `Energetic`, `Motivational`, `Melancholic`, `Focus`, `Party`, `Relaxing`). |
| `GenreClassifier` | `ai.classification` | Multi-label genre classifier (`Pop`, `Rock`, `Hip-hop`, `Electronic`, `Classical`, `Jazz`, `Punjabi`, `Bollywood`, `Indie`, `Instrumental`, `Other`). |
| `SimilarityEngine` | `ai.recommendation` | Normalizes feature vectors and computes weighted cosine similarity between tracks, artists, and albums with factor breakdowns. |
| `RecommendationEngine` | `ai.recommendation` | Ranks Similar Songs/Artists/Albums, Recommended Tracks/Playlists; excludes unavailable/deleted tracks; avoids repeats; produces human-readable explanations. |
| `UserPreferenceEngine` | `ai.recommendation` | Computes local preference profile from `PlaybackHistory` + `Favorite` + `PlaylistTrack` + `TrackFeedback` with time decay and reset/disable controls. |
| `SmartPlaylistGenerator` | `ai.playlist` | Generates predefined (Gym, Study, Relax, Night Drive, Party, Running, Sleep, Daily Mix, Discovery Mix, Favorites Mix) and custom duration-bounded playlists using real library tracks only. |
| `SmartShuffleEngine` | `ai.shuffle` | Implements `NORMAL`, `SMART`, `SIMILAR_SONGS`, and `ARTIST_MIX` shuffle modes with reproducible seed support for tests. |
| `AutoDJEngine` | `ai.autodj` | Proposes upcoming queue candidates without replacing the user's queue; supports enable/disable, accept, skip, reject, explanation, and fallback queue. |

Additional Stage 1 contract:
- `PlatformMetadataReader` (`ai.analysis`) — reads extended file/tag metadata (`trackNumber`, `fileSizeBytes`, `bitrateKbps`, `audioFormat`, `lastModifiedMs`, `fileFingerprint`) safely on Android (`MediaStore`/`MediaMetadataRetriever`/`ContentResolver`) and Windows (`jaudiotagger`/`File`).

---

## 4. Database Schema Extensions (SQLDelight `v1 -> v2`)

### Extended Existing Table (`Song`)
New nullable/defaulted columns added safely via `1.sqm`:
- `trackNumber INTEGER`
- `fileSizeBytes INTEGER`
- `bitrateKbps INTEGER`
- `audioFormat TEXT`
- `fileFingerprint TEXT`
- `lastModifiedMs INTEGER`
- `isAvailable INTEGER NOT NULL DEFAULT 1`
- `normalizedTitle TEXT`
- `normalizedArtist TEXT`
- `normalizedAlbum TEXT`
- `metadataQuality REAL NOT NULL DEFAULT 0.0`

Indexes: `idx_song_fingerprint`, `idx_song_norm_title_artist`.

### New AI Tables (All FK-linked to `Song.id ON DELETE CASCADE` where applicable)
1. `TrackAudioFeatures` — BPM, tempo confidence, energy, loudness, spectral centroid/rolloff/bandwidth, zero-crossing rate, rhythm strength, chroma JSON (12 floats), instrumentalness, danceability, acousticness, sample duration analyzed, analysis version, status, updated timestamp.
2. `TrackClassification` — primary mood/genre, overall confidence, classifier source, user-override lock flag, model version, updated timestamp.
3. `TrackMood` — `(songId, moodLabel)` composite PK, confidence, source, `isUserOverride`.
4. `TrackGenre` — `(songId, genreLabel)` composite PK, confidence, source, `isUserOverride`.
5. `UserMusicPreferences` — key/type/weight/updatedAt table for decayed artist, genre, mood, BPM, energy affinities and global profile settings.
6. `TrackFeedback` — explicit/inferred signals (`FAVORITE`, `PLAYLIST_ADD`, `REPEATED_PLAY`, `FULL_LISTEN`, `EARLY_SKIP`, `RECOMMENDATION_ACCEPT`, `RECOMMENDATION_REJECT`, `DISLIKE`).
7. `RecommendationHistory` — tracks recommended songs, seed song, score, reason, timestamp, and user outcome (to avoid repetition).
8. `PlaylistGenerationHistory` — tracks generated playlist ID, prompt/template, structured criteria JSON, requested vs actual duration, track count, created timestamp.
9. `AIAnalysisStatus` — per-track state (`PENDING`, `ANALYZING`, `COMPLETED`, `FAILED`, `UNAVAILABLE`, `SKIPPED`), stage (`METADATA` / `AUDIO_FEATURES` / `CLASSIFICATION`), file fingerprint/lastModified snapshot for incremental skip, version, retry count, error message, updated timestamp.
10. `AIModelVersion` — registry of active deterministic/DSP/ML analyzer versions, source, license, input format, supported platforms, enabled state.

### Migration Safety
- `DatabaseDriverFactory.jvm.kt` reads `PRAGMA user_version`, runs `VibraDatabase.Schema.create` for new DBs (`version == 0`) or `VibraDatabase.Schema.migrate(driver, current, target)` for existing DBs, updates `PRAGMA user_version`, and executes `PRAGMA foreign_keys = ON`.
- `DatabaseDriverFactory.android.kt` enables `PRAGMA foreign_keys = ON` via `AndroidSqliteDriver.Callback.onConfigure` and automatically executes `1.sqm` via `onUpgrade`.

---

## 5. Track Identity & Deduplication Strategy (Stage 1)
To distinguish files even when tags are missing or files are moved/renamed:
1. **Primary DB key**: existing `Song.id` (preserved across rescans so playlists, favorites, and history stay intact).
2. **Path identity**: normalized canonical path (Windows: lowercase canonical path; Android: lowercase `MediaStore` path or SAF `content://` URI).
3. **Content fingerprint (`fileFingerprint`)**: SHA-256 hex digest computed over `fileSizeBytes` + first 64 KB + middle 64 KB + last 64 KB (or entire file if ≤ 192 KB). Streaming read uses ≤ 64 KB RAM buffer regardless of file size.
4. **Duplicate detection groups**:
   - `EXACT_FINGERPRINT`: identical `fileFingerprint` and `fileSizeBytes > 0` across different paths (true byte-level duplicate or moved/copied file).
   - `NORMALIZED_PATH`: identical normalized path.
   - `METADATA_MATCH`: matching `normalizedTitle` + `normalizedArtist` (excluding `"unknown"`) + duration within ±2,000 ms, flagged as a probable duplicate for review rather than auto-deleted.

---

## 6. Data Flow

```text
Local Files / Online SavedStreams
        │
        ▼
[Stage 1] PlatformMetadataReader ──► MetadataNormalizer ──► FileFingerprint + DuplicateDetector
        │                                                            │
        └──────────────────────────────► Song + AIAnalysisStatus ◄───┘
                                                │
                                                ▼
[Stage 2] PlatformAudioDecoder ──► Pure KMP DSP Feature Extractor ──► TrackAudioFeatures
                                                │
                                                ▼
[Stage 3] Hybrid Classifiers (Metadata + DSP + optional ML + User Overrides) ──► TrackClassification / TrackMood / TrackGenre
                                                │
                                                ▼
[Stages 4–5] UserPreferenceEngine ──► SimilarityEngine ──► RecommendationEngine ──► RecommendationHistory
                                                │
                     ┌──────────────────────────┼──────────────────────────┐
                     ▼                          ▼                          ▼
        [Stage 6] SmartPlaylistGenerator  [Stage 7] SmartShuffle    [Stage 8] AutoDJ
                     ▲                                                     │
                     │                                                     ▼
        [Stage 9] NaturalLanguageParser (local + optional LLM)      AudioPlayer Queue
```

---

## 7. Failure Isolation & Disable Switch
- Global `ai_enabled` toggle in `UserSettings` (defaults to `true` for local-only processing; `ai_external_llm_enabled` defaults to `false`).
- All background analysis runs inside `SupervisorJob()` with bounded concurrency (`Semaphore`) and catches per-track exceptions into `AIAnalysisStatus(status = FAILED, errorMessage = ...)`.
- No AI coroutine ever runs on the UI main thread or audio playback callback thread.
