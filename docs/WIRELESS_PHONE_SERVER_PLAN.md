# VIBRA Wireless Phone Music Server — Technical Implementation Plan

Date: 2026-12-29
Target Phone: **vivo Y69 (Model 1714)** — Android 7.0 Nougat (API 24), Funtouch OS 3.2, MediaTek MT6750, 3 GB RAM, 32 GB internal, microSDXC up to 256 GB.

> **GATE:** Per project specification, full implementation of Phases 2–12 begins **only after** the standalone API 24 compatibility test app (`:compatTestApp`) passes all 12 hardware/OS verification checks on the physical vivo Y69.

## 1. Existing VIBRA Architecture (Inspected)

- **Workspace Modules:** `:shared` (KMP: `commonMain`, `androidMain`, `jvmMain`) and `:composeApp` (Compose Multiplatform for Android & Windows desktop).
  - Existing `shared` / `composeApp` target `android-minSdk = 26` — kept **unchanged** so Compose/Media3 are not broken.
  - Dedicated companion Android apps (`:compatTestApp` now, `:phoneServerApp` after gate passes) are standalone **pure Java** modules with `minSdk = 24`.
- **Reusable Desktop Modules:**
  - `VlcjAudioPlayer` (`shared/jvmMain`): streams HTTP/HTTPS audio URLs directly with real-time PCM callback, soft-clipping limiter, EQ, and visualizer FFT.
  - `DirectUrlProvider` / `OnlineMusicRepository`: existing URL-to-`Song` model (`SourceType.ONLINE_URL` — we will add `SourceType.WIRELESS_PHONE` so remote songs behave identically in player, queue, playlists, favourites, and stats).
  - `MusicRepositoryImpl` / `VibraDatabase.sq` (schema `v5`): already tracks `title`, `artistName`, `albumTitle`, `albumArtist`, `genre`, `year`, `trackNumber`, `discNumber`, `composer`, `artworkUri`, `fileFingerprint`, `isAvailable`, `metadataQuality`, plus `Lyrics` (`filePath`, `syncStatus`).
  - `SongInfoEditorDialog` (`SongMenu.kt`) & `LrcCreatorScreen.kt`: reusable desktop UI for editing remote metadata, artwork, and synced `.lrc` lyrics via a pluggable remote sync handler.
  - `SettingsScreen.kt`: host for **Settings > Music Storage > Wireless Phone Server**.
- **Environment Verified:**
  - Node.js `v26.13.0`, npm `11.20.0` (ready for Relay Server).
  - Android SDK `android-35` + `adb.exe` available locally.
  - `com.squareup.okhttp3:okhttp:4.12.0` already cached locally (supports Android API 21+, TLS 1.2+, WebSockets).
  - Zero ADB devices currently connected.

## 2. Three-Component System Architecture

```text
[vivo Y69 (Android 7.0 / API 24, Java)]
   SD Card: VIBRA_MUSIC/{Music,Lyrics,Artwork,Backups,Temporary}
   Local SQLite Index (Songs, Artists, Albums, Lyrics, Artwork, TransferJobs, FileHashes, MetadataBackups)
   Persistent START_STICKY Service + OkHttp Outbound WSS (TLS 1.2+)
              |
              |  Outbound Encrypted WebSocket (works behind CGNAT / carrier NAT)
              v
[VIBRA Relay Server (Node.js + HTTPS/TLS + ws)]
   - Device auth, one-time pairing codes, RBAC, rate limits, audit logs
   - Stateless streaming proxy (bounded chunks + backpressure, NO RAM full-file buffering)
   - Zero permanent storage of songs, artwork, or lyrics
              ^
              |  Authenticated WSS + HTTP Range Streaming Proxy
              |
[VIBRA Desktop (Existing KMP + Compose Desktop + LibVLC)]
   - Local loopback authenticated streaming bridge -> VlcjAudioPlayer (prevents creds in URL query params!)
   - Remote library sync, chunked resumable uploads, metadata/artwork/LRC editing
   - Settings > Music Storage > Wireless Phone Server
```

### Why a Local Loopback Streaming Bridge on Desktop?
To satisfy **"Never transmit authentication credentials in URL parameters"** while still giving LibVLC native **HTTP Range / Partial Content (206)** seeking:
- VIBRA Desktop spawns an ephemeral `127.0.0.1:<random-port>` bridge (protected by a per-process random header/path nonce, bound strictly to loopback — never externally reachable) that attaches `Authorization: Bearer <token>` on upstream HTTPS/WSS requests to the relay and pipes bounded byte-range streams straight to `VlcjAudioPlayer`.

## 3. Hardware & Android 7.0 (API 24) Compatibility Risks & Mitigations

| Risk | Impact on vivo Y69 (API 24 / Funtouch OS 3.2) | Mitigation |
|---|---|---|
| **Let's Encrypt `ISRG Root X1` CA missing on Android 7.0** | Android 7.0 (unlike 7.1.1+) does not ship ISRG Root X1 by default; TLS 1.2 handshakes to Let's Encrypt relays fail with `SSLHandshakeException` | Verify in `:compatTestApp` check #10/#11! If needed, ship an explicit pinned trust store / bundle **ISRG Root X1** (or use a CA already in API 24 trust store like ZeroSSL/DigiCert/custom pinned CA) — **never** disable TLS verification. |
| **Funtouch OS 3.2 aggressive background killing** | OS may stop background services minutes after screen-off unless whitelisted in i Manager | Classic `Service` with `START_STICKY` + `startForeground()` (API 24 notification, no `NotificationChannel`), partial `WakeLock` only while streaming/uploading, `BOOT_COMPLETED` receiver, plus clear Funtouch OS 3.2 *High background power consumption* / *Autostart* setup instructions. |
| **No Android 8+ APIs** | `startForegroundService`, `NotificationChannel`, `java.time.*`, `java.nio.file.*` crash on API 24 | Pure Java module, `minSdk = 24`, guard `NotificationChannel` behind `Build.VERSION.SDK_INT >= 26`, use `android.os.StatFs`, `DocumentsContract`, `Calendar`/`System.currentTimeMillis()`, and bounded `InputStream`/`OutputStream` buffers (32–64 KB). |
| **Removable SD card path variation** | Funtouch OS mounts microSDXC dynamically; raw `File` writes fail on external SD without SAF | Use `StorageManager.getStorageVolumes()` (API 24) to detect removable volumes + `OPEN_DOCUMENT_TREE` SAF + `takePersistableUriPermission(READ | WRITE)`. Pure `DocumentsContract` helper avoids extra dependency bloat and zero hardcoded mount paths. |
| **3 GB RAM / MT6750 CPU** | Large FLAC/WAV buffering or recursive tag parsing causes OOM/ANR | Never load full audio files into RAM; bounded chunk buffers (64 KB streaming / 256 KB–512 KB upload chunks); incremental indexing; limit concurrent transfers (default 1–2); keep all AI processing on VIBRA Desktop. |
| **Embedded metadata editing over SAF** | `jaudiotagger` expects `java.io.File`, not SAF `content://` URIs | Stage a single track copy into app-internal `cache/temp`, back up original metadata/file, apply format-specific adapter (`jaudiotagger` for MP3/FLAC/M4A/OGG/WAV where safe), verify, stream back atomically, or write sidecar `.vibra.meta.json` and report clearly if format isn't safely editable. |
| **Missing `androidx.documentfile` in offline Gradle cache** | Adds network dependency | Pure Android SDK `DocumentsContract` wrapper (`SafDocumentHelper`) requires zero external libraries (only `okhttp:4.12.0`, already cached!). |

## 4. Security Architecture

- **Transport:** TLS 1.2+ only (`ConnectionSpec.MODERN_TLS`), strict certificate verification, never downgraded.
- **Pairing:** Phone displays a CSPRNG one-time 8-character pairing code (5-minute TTL, single use). Relay exchanges code for separate per-device opaque tokens (`phone_token`, `desktop_token`), storing only SHA-256 hashes.
- **Authorization (RBAC):** Scoped tokens supporting:
  1. `PLAYBACK_ONLY`
  2. `READ_LIBRARY`
  3. `UPLOAD_MUSIC`
  4. `EDIT_METADATA`
  5. `DELETE_MUSIC`
  6. `ADMIN`
- **Filesystem Safety:** Clients only pass opaque `songId` / relative logical folder keys — never raw filesystem paths. All paths canonicalized and jailed inside `VIBRA_MUSIC/`.
- **Relay Zero-Storage Policy:** Music bytes, artwork, and lyrics transit strictly via bounded backpressure-aware pipes. No disk writes or DB blobs for media on the relay.

## 5. Phased Implementation Plan

1. **Phase 1 (Current):** Inspect VIBRA, write this plan, build standalone Java API 24 compatibility test app (`:compatTestApp`) and verify compilation.
2. **Gate — Physical Device Test:** Install `:compatTestApp` APK on vivo Y69 (1714), run all 12 checks (including SD card pull/restart persistence, screen-off service test, TLS 1.2 + WSS test), and confirm pass.
3. **Phase 2:** Full `:phoneServerApp` (Java, `minSdk = 24`) with `VIBRA_MUSIC/` directory tree, SQLite schema, SAF indexing, and Dashboard UI.
4. **Phase 3:** Node.js Relay Server (`relay-server/`) with TLS, pairing, RBAC, rate limiting, audit logs, health endpoint, and streaming/chunk proxies.
5. **Phase 4:** Phone ↔ Relay ↔ Desktop authenticated WebSocket connectivity, heartbeats, exponential backoff + jitter reconnect.
6. **Phase 5:** Incremental library indexing, duplicate hashes, paginated sync into Desktop SQLDelight (`SourceType.WIRELESS_PHONE`).
7. **Phase 6:** HTTP Range streaming & seeking via Desktop loopback proxy into `VlcjAudioPlayer`.
8. **Phase 7:** Resumable chunk-based uploads (files & folders), SHA-256 verification, atomic finalize, space checks, duplicate detection.
9. **Phase 8:** Remote metadata editing with backups, format-specific adapters, sidecar fallback, revision increments.
10. **Phase 9:** Remote lyrics (`.lrc` sync/edit/delete) and album artwork management.
11. **Phase 10:** Background service hardening, boot receiver, battery/Funtouch OS 3.2 recovery UX.
12. **Phase 11–12:** Security hardening tests, end-to-end network-switch / SD-removal / revocation tests, desktop UI integration under `Settings > Music Storage > Wireless Phone Server`, and final deployment report.
