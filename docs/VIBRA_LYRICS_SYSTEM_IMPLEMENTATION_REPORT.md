# VIBRA Lyrics System Implementation Report

Date: 2026-12-29

## Overview

Implemented both workflows inside VIBRA's existing lyrics and playback architecture without creating a duplicate audio player or modifying the full-window visualizer behavior:

1. **Fetch Online Lyrics** — opens the system default web browser with a dynamically built, UTF-8 percent-encoded lyrics search query for the currently playing song. No scraping, no fake auto-import, and no hardcoded song names.
2. **Built-In LRC Creator with Live Timestamp Recording** — full in-app editor that keeps VIBRA's existing `AudioPlayer` active in the background, captures real playback positions via `getCurrentPositionMs()`, supports automatic advance to the next unrecorded line, re-recording/clearing, confirmation-guarded `Restart`, missing-timestamp validation, local `.lrc` file persistence, SQLDelight persistence, and automatic reload inside the player lyrics view.

## Files Created

- `shared/src/commonMain/kotlin/com/vibra/shared/lyrics/LyricsSearchHelper.kt`
  - Pure KMP query builder (`buildLyricsSearchQuery`) and UTF-8 RFC 3986 percent-encoder (`encodeQueryComponent`, `buildLyricsSearchUrl`).
  - Handles missing/placeholder artist names (`"Unknown Artist"`, `"<unknown>"`, `"N/A"`, `"Various Artists"`), blank titles (returns `null` so an empty browser is never opened), spaces, and special/Unicode characters.
- `shared/src/commonMain/sqldelight/com/vibra/db/3.sqm`
  - Schema migration `3 -> 4` adding `filePath TEXT` and `syncStatus TEXT NOT NULL DEFAULT 'UNSYNCED'` to the existing `Lyrics` table and backfilling `syncStatus = 'SYNCED'` for existing `LRC` rows.
- `composeApp/src/commonMain/kotlin/com/vibra/ui/components/LrcCreatorScreen.kt`
  - Full-screen dark-themed LRC Creator reusing VIBRA's `AudioPlayer`, `LyricsRepository`, `PlatformActions`, and `VibraColors`.
- `shared/src/jvmTest/kotlin/com/vibra/shared/lyrics/LyricsPersistenceAndSearchTest.kt`
  - SQLite restart persistence, local `.lrc` file creation, and duplicate-title track isolation test.

## Files Modified

- `shared/src/commonMain/kotlin/com/vibra/shared/platform/PlatformActions.kt`
  - Added `openUrlInBrowser(url: String): Result<Boolean>` and `saveLrcFile(songId: String, content: String): Result<String>`.
- `shared/src/androidMain/kotlin/com/vibra/shared/platform/PlatformActions.android.kt`
  - Android `ACTION_VIEW` (`CATEGORY_BROWSABLE`, `FLAG_ACTIVITY_NEW_TASK`) browser launcher (validates `http://`/`https://`).
  - Saves UTF-8 `.lrc` files to `<filesDir>/lyrics/track_<sha256-24>.lrc` keyed by unique track ID.
- `shared/src/jvmMain/kotlin/com/vibra/shared/platform/PlatformActions.jvm.kt`
  - Desktop browser launcher via `Desktop.getDesktop().browse(URI)` with OS fallback (`rundll32.exe url.dll,FileProtocolHandler` on Windows, `open` on macOS, `xdg-open` on Linux).
  - Saves UTF-8 `.lrc` files to `~/.vibra/lyrics/track_<sha256-24>.lrc` keyed by unique track ID.
- `shared/src/commonMain/kotlin/com/vibra/shared/domain/interfaces/AudioPlayer.kt`
  - Added `fun getCurrentPositionMs(): Long = playbackState.value.positionMs`.
- `shared/src/androidMain/kotlin/com/vibra/shared/player/Media3AudioPlayer.kt`
  - Overrode `getCurrentPositionMs()` to read `exoPlayer.currentPosition` directly (fallback to cached state on error) so `Record` captures exact playback milliseconds without 200ms polling lag.
- `shared/src/jvmMain/kotlin/com/vibra/shared/player/VlcjAudioPlayer.kt`
  - Overrode `getCurrentPositionMs()` to read `mediaPlayer?.status()?.time()` directly (fallback to cached state if unavailable).
- `shared/src/commonMain/sqldelight/com/vibra/db/VibraDatabase.sq`
  - Updated `Lyrics` table and `upsertLyrics` query with `filePath` and `syncStatus`.
- `shared/src/commonMain/kotlin/com/vibra/shared/domain/model/DomainModels.kt`
  - Added default-valued `filePath: String? = null` and `syncStatus: String = "UNSYNCED"` to `LyricsData`.
- `shared/src/commonMain/kotlin/com/vibra/shared/domain/interfaces/LyricsRepository.kt`
  - Added `saveSyncedLrc(songId, lrcContent, filePath, source): Result<LyricsData>`.
- `shared/src/commonMain/kotlin/com/vibra/shared/lyrics/LyricsRepositoryImpl.kt`
  - Mapped `filePath` and `syncStatus`, preserved existing `filePath` in `saveLyrics`, and implemented validated `saveSyncedLrc`.
- `shared/src/commonMain/kotlin/com/vibra/shared/lyrics/LrcParser.kt`
  - Added `LrcEditorLine`, `LrcValidationResult`, `splitRawLyrics`, `parseEditableLines` (safe recovery for malformed lines), `formatTimestamp` (`[mm:ss.xx]`, hundredths precision), `nextUnrecordedIndex` (forward + wrap-around without auto-recording), `validateLrcLines` (reports exact missing line numbers + warnings for tied/beyond-duration timestamps), and `buildLrcContent` (standard `[ti:]`/`[ar:]`/`[al:]` tags + stable chronological `[mm:ss.xx]Lyric text` sorting).
- `composeApp/src/commonMain/kotlin/com/vibra/ui/components/LyricsOverlay.kt`
  - Wired **Fetch Online** in `FullWindowLyricsView` to `LyricsSearchHelper.buildLyricsSearchUrl(song)` + `platformActions.openUrlInBrowser(url)` with honest browser-opened feedback (no fake auto-import).
  - Wired **Add / Edit LRC** to open `LrcCreatorScreen`.
  - Restored the `showEditor` dialog in the legacy `LyricsOverlay` composable.
- `composeApp/src/commonMain/kotlin/com/vibra/ui/components/SongMenu.kt`
  - Added optional `onEditLyrics: ((Song) -> Unit)? = null` (`"Add / Edit LRC"` menu item) so existing lyrics can also be edited at any time without cluttering the full-window visualizer/lyrics view.
- `composeApp/src/commonMain/kotlin/com/vibra/ui/VibraApp.kt`
  - Added `lrcEditorSong` state, wired `platformActions` and `onOpenLrcCreator` into `NowPlayingOverlay` / `FullWindowLyricsView` / `SongMoreMenuButton`, and rendered `LrcCreatorScreen` without stopping or restarting `audioPlayer`.
- `shared/src/commonTest/kotlin/com/vibra/shared/lyrics/LrcParserTest.kt`
  - Added 7 unit tests covering timestamp formatting, raw lyrics splitting, validation, chronological stable sorting, round-trip parsing, `nextUnrecordedIndex`, malformed LRC recovery, and dynamic URL-encoded lyrics search query generation.

## Browser Search Implementation

- Constructs `https://www.google.com/search?q=<encoded>` dynamically from the currently playing track's `title` and (when non-blank and not a placeholder) `artistName`, suffixed with `lyrics`.
- Example: `Song("Perfect", "Ed Sheeran")` -> `https://www.google.com/search?q=Perfect%20Ed%20Sheeran%20lyrics`.
- Example (missing artist): `Song("Perfect", "Unknown Artist")` -> `https://www.google.com/search?q=Perfect%20lyrics`.
- Blank title returns `null` and shows an error message instead of launching an empty browser window.
- Displays status text clarifying that the browser search opened so the user can copy lyrics and tap **Add / Edit LRC**.

## LRC Editor Architecture & Live Timestamp Recording

- **Existing lyrics loading:** When opened for a track with saved `LRC` timestamps, loads directly into timestamp-recording mode with existing timestamps preserved. When opened for plain lyrics, pre-fills the text input box.
- **Step A (Paste & Create):** Text editor accepts unsynchronized lyrics (no manual timestamps needed). Clicking **Create LRC** splits every non-empty line into a numbered `LrcEditorLine` entry.
- **Step B (Live Timestamp Recording):**
  - Displays line number, text, timestamp status (`[mm:ss.xx]` or `Not recorded`), **Record** / **Re-rec** button, and **Clear** button for recorded lines.
  - Pressing **Record** calls `audioPlayer.getCurrentPositionMs()` directly on the active ExoPlayer (Android) or LibVLC (Windows) engine, replaces any prior timestamp on that line (no duplicates), updates session state, and automatically selects the next unrecorded line (wrapping to earlier skipped lines without auto-recording).
  - Display clock samples `audioPlayer.getCurrentPositionMs()` every `50ms` while playing purely for smooth `mm:ss.xx` readout.
  - Integrated playback dock provides seekbar, centisecond time readout, total duration, Previous Line, Play/Pause, Next Line, Edit Text, and **Restart** (all driving the existing `audioPlayer`).
- **Restart:** Shows confirmation dialog `"Restart synchronization? All recorded timestamps in this editing session will be cleared."` (**Cancel** / **Restart**). On confirm, pauses playback, seeks to `0L`, clears only unsaved session timestamps, selects Line 1, keeps pasted lyrics intact, and leaves any previously saved `.lrc` file untouched.
- **Done & Auto-Reload:** Validates all non-empty lines have timestamps (lists missing line numbers and selects the first missing line if incomplete). On valid input, writes the local `.lrc` file first, persists it to SQLDelight (`Lyrics` table keyed by `songId`), keeps editor open with all unsaved work on any I/O or DB error, and closes on success so `FullWindowLyricsView`'s `observeLyricsForSong` Flow automatically displays the synced lyrics.
- **Edge-case guards:** Tracks `editingSong` separately from live playback so changing tracks during editing shows a warning banner with a manual **Switch** action instead of silently overwriting the wrong song; prompts before discarding unsaved changes when closing.

## Database & File Storage Changes

- **SQLDelight `Lyrics` table (Schema `v4` via `3.sqm`):** Unique `songId` foreign key (`ON DELETE CASCADE`), `format`, `content`, `source`, `updatedAt`, `filePath`, and `syncStatus`.
- **File naming:** SHA-256 hash prefix (`track_<24 hex chars>.lrc`) derived from the unique `songId` so duplicate song titles never share or overwrite each other's `.lrc` files and renamed audio files do not orphan saved lyrics.
  - Android: `<context.filesDir>/lyrics/track_<hash>.lrc`
  - Windows / Desktop: `<user.home>/.vibra/lyrics/track_<hash>.lrc`
- **Offline persistence:** Everything works fully locally and offline after lyrics are entered.

## Testing & Verification Results

- **Builds & Unit Tests:**
  - `:shared:jvmTest` — **27 tests, 0 failures/errors** (includes all new `LrcParserTest` tests + `LyricsPersistenceAndSearchTest` verifying `.lrc` file creation, duplicate-title isolation, DB close/reopen restart persistence, and non-destructive per-song updates).
  - `:shared:testDebugUnitTest` — **18 tests, 0 failures/errors**.
  - `:composeApp:compileKotlinDesktop` — **Succeeded**.
  - `:composeApp:assembleDebug` — **Succeeded** (updated Android debug APK built).

## Known Limitations

- **No live device / GUI execution in this environment:** No Android device or emulator (ADB) is connected, and interactive desktop playback/browser launching + UI click testing were not executed manually in a running window.
- **Android 12+ vs older `Media3` thread note:** `Media3AudioPlayer.getCurrentPositionMs()` runs safely from Compose's UI/Main thread (`onClick`), with `runCatching` fallback to `_playbackState.value.positionMs` if called off-looper or before player initialization.
- **Legacy `LyricsOverlay` composable:** Retained for compatibility and unchanged in caller behavior; the active player uses `FullWindowLyricsView` + `LrcCreatorScreen`.
- **Search engine choice:** `Fetch Online` uses Google web search (`https://www.google.com/search?q=...`) in the system default browser; no automatic lyrics download/scraping is performed from that button.
