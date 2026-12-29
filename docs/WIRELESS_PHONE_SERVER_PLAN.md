# VIBRA Wireless Phone Music Server — Technical Architecture (Internal Storage Primary)

Updated: 2026-12-29
Target Phone: **vivo Y69 (Model 1714)** — Android 7.0 Nougat (API 24), Funtouch OS 3.2, MediaTek MT6750, 3 GB RAM, 32 GB internal storage (no SD card required; removable SD card is optional).

## Storage Architecture (Three Distinct Areas)

1. **Application-Private Storage** (`context.getFilesDir()`):
   - SQLite database (`vibra_server.db`)
   - Config, auth tokens, pairing state
   - Transfer job state & temporary staging
   - Metadata backups (JSON snapshots before edits)
   - Rotating diagnostic logs
2. **Shared Internal Storage** (`Environment.getExternalStorageDirectory()` / `VIBRA_MUSIC/` — **primary music storage**, resolved via Android APIs without hardcoded `/sdcard` strings):
   - `VIBRA_MUSIC/Music/`
   - `VIBRA_MUSIC/Lyrics/`
   - `VIBRA_MUSIC/Artwork/`
   - `VIBRA_MUSIC/Backups/`
   - `VIBRA_MUSIC/Temporary/`
3. **User-Selected Folders** (SAF `ACTION_OPEN_DOCUMENT_TREE` + `DocumentFile` / `DocumentsContract` + persistable URI permissions) & `MediaStore.Audio.Media`:
   - Discovers existing audio files and **copy-imports** them into `VIBRA_MUSIC/Music/`.
   - Original files are **never** deleted automatically.

## Three Components Implemented

1. **`relay-server/`** — Zero-dependency Node.js relay (HTTPS/TLS 1.2+ in production, HTTP loopback for local testing):
   - Built-in RFC 6455 WebSocket server (`ws_server.js`).
   - CSPRNG one-time 8-char pairing code exchange (5-min TTL, single-use) → separate SHA-256-hashed `phoneToken` and `desktopToken`.
   - RBAC scopes: `PLAYBACK_ONLY`, `READ_LIBRARY`, `UPLOAD_MUSIC`, `EDIT_METADATA`, `DELETE_MUSIC`, `ADMIN`.
   - Per-IP rate limiting, token expiration/revocation, metadata-only audit log (never logs tokens/bodies/media).
   - **Zero permanent media storage:** Bounded 64 KB backpressure-aware byte-range streaming proxy (`206 Partial Content`) + chunked resumable upload proxy.
2. **`:phoneServerApp`** — Pure Java Android 7.0 (`minSdk = 24`) companion app (`VIBRA Music Server`):
   - Internal storage primary + optional SAF folders + `MediaStore` discovery.
   - First-time storage self-test (create → write → read → rename → delete → cleanup).
   - SQLite index (`Songs`, `Artists`, `Albums`, `Genres`, `Artwork`, `Lyrics`, `Directories`, `TransferJobs`, `DeviceSessions`, `FileHashes`, `MetadataBackups`).
   - Free-space reserve guard (default 512 MB reserved for Android OS), low-storage warnings, temp/incomplete-upload cleanup.
   - Outbound OkHttp 4.12.0 WebSocket (`TLS 1.2+` verified), exponential backoff + jitter reconnect, `START_STICKY` persistent service, `BOOT_COMPLETED` receiver, wake lock held only during active transfers/streaming.
   - Migration helper detecting any legacy SD references and preserving metadata/records without auto-deleting originals.
3. **VIBRA Desktop Integration (`:shared` + `:composeApp`)**:
   - `SourceType.WIRELESS_PHONE` added cleanly to `DomainModels.kt`.
   - `WirelessPhoneClient` (`shared/jvmMain`): pairing, connect/disconnect, library sync, chunked upload (single file & entire folder), pause/resume/cancel, metadata/artwork/lyrics CRUD, storage dashboard, cleanup, and **loopback streaming proxy** (`127.0.0.1:<port>/<random-nonce>/stream/:songId`) so `VlcjAudioPlayer` gets native HTTP Range seeking while **never placing credentials in URL query params**.
   - **Settings > Music Storage > Wireless Phone Server** in `SettingsScreen.kt`.
   - Storage-location badges (`Local Laptop`, `Wireless Phone`, `Online`) and filter chips in `LibraryScreen.kt`.
