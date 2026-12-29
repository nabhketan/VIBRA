# VIBRA Wireless Phone Music Server — Implementation Report

Date: 2026-12-29
Target Phone: **vivo Y69 (Model 1714)** — Android 7.0 Nougat (API 24), Funtouch OS 3.2, MT6750, 3 GB RAM, 32 GB internal storage.
Primary Storage: **Internal Phone Storage (`Internal Storage/VIBRA_MUSIC/`) — NO SD card required.**

## Components Implemented

### 1. Zero-Dependency Node.js Relay Server (`relay-server/`)
- `relay-server/package.json` — zero external npm dependencies (runs directly on Node `v26.13.0`).
- `relay-server/ws_server.js` — RFC 6455 WebSocket server (handshake, masked client frames, fragmentation, binary + text frames, ping/pong, close, max payload bounds).
- `relay-server/server.js` — HTTPS/TLS 1.2+ (`TLS_CERT_PATH` / `TLS_KEY_PATH`) & HTTP dev relay:
  - CSPRNG single-use 8-character pairing code (5-minute TTL) → separate SHA-256-hashed `phoneToken` and `desktopToken`.
  - RBAC enforced per route (`PLAYBACK_ONLY`, `READ_LIBRARY`, `UPLOAD_MUSIC`, `EDIT_METADATA`, `DELETE_MUSIC`, `ADMIN`).
  - Per-IP rate limiting, token expiration & revocation, cross-device `X-Phone-Id` isolation, metadata-only JSON audit log (no tokens/bodies/media).
  - **Zero permanent media storage:** bounded 64 KB binary-framed HTTP Range (`206 Partial Content`) streaming proxy with pause/resume backpressure + stream cancellation, plus chunked upload proxy.
  - Full RPC routes: `/api/health`, `/api/phone/status`, `/api/phone/library`, `/api/phone/folders`, `/api/phone/scan`, `/api/phone/storage/cleanup`, `/api/uploads/{init,chunk,complete,cancel}`, `/api/phone/songs/:id/{metadata,rename,lyrics,artwork}`, `DELETE /api/phone/songs/:id`.
- `relay-server/test/relay.test.js` — automated end-to-end test (**PASS in 53.6 ms**).

### 2. Android 7.0 Pure-Java Music Server (`:phoneServerApp`)
- Built with `minSdk = 24`, `targetSdk = 28`, `compileSdk = 35`, Java 8 source, using cached `okhttp:4.12.0` (`okio:3.9.1`, `kotlin-stdlib:2.1.0`). Zero Android 8+ required APIs.
- Built APK: `phoneServerApp/build/outputs/apk/debug/phoneServerApp-debug.apk` (**1,409,895 bytes / ~1.34 MB**).
- Files:
  - `StorageManagerHelper.java` — app-private storage (`getFilesDir()`), primary shared internal `VIBRA_MUSIC/{Music,Lyrics,Artwork,Backups,Temporary}` (resolved via Android API, no hardcoded `/sdcard`), mandatory first-time CRUD self-test (create → write → read → rename → delete), `StatFs` capacity monitoring, configurable reserve threshold (default `512 MB`), upload space guard, temp cleanup, canonical path-traversal jail.
  - `ServerDatabaseHelper.java` — SQLite schema (`Songs`, `Artists`, `Albums`, `Genres`, `Artwork`, `Lyrics`, `Directories`, `TransferJobs`, `DeviceSessions`, `FileHashes`, `MetadataBackups`), transactional ops, duplicate SHA-256 lookup, largest-files report, legacy `SD_LEGACY` record counter.
  - `MediaIndexer.java` — incremental recursive scan of `VIBRA_MUSIC/Music` (skips unchanged size+mtime), `MediaMetadataRetriever` metadata & artwork extraction, streaming 64 KB SHA-256 hashing, missing-file marking without losing metadata, safe `MediaStore` copy-import & SAF `ACTION_OPEN_DOCUMENT_TREE` copy-import (originals never deleted automatically).
  - `RelayConnectionManager.java` — persistent outbound OkHttp WebSocket (`TLS 1.2+` verified for `wss://`), exponential backoff + jitter reconnect, heartbeats with live battery % & storage stats, bounded 64 KB `RandomAccessFile` HTTP Range streaming (`206 Partial Content`), resumable chunked uploads with SHA-256 verification & atomic finalize (never exposes partial files or silently overwrites), metadata backups + sidecar updates (honestly reports `embeddedModified: false`), rename, delete, sidecar `.lrc` lyrics CRUD, artwork CRUD.
  - `VibraServerService.java` & `BootReceiver.java` — classic `START_STICKY` foreground service (no `NotificationChannel` required on API 24/25), `CONNECTIVITY_ACTION` reconnect, partial `WakeLock` held only during active transfers/streams, boot-completed restart.
  - `MainActivity.java` — dark dashboard UI with server controls, pairing code + RBAC checkboxes, internal storage dashboard + reserve editor + temp cleanup, self-test, rescan, `MediaStore`/SAF copy-import, activity log, and Funtouch OS 3.2 background whitelist guidance.

### 3. VIBRA Desktop Integration (`:shared` + `:composeApp`)
- Added `SourceType.WIRELESS_PHONE` in `DomainModels.kt`.
- Added `WirelessPhoneModels.kt`, `DesktopWirelessPhoneManager` (`WirelessPhoneClient.kt` in `jvmMain`), and `AndroidWirelessPhoneManager` (`androidMain`) wired via Koin.
- **Loopback streaming bridge (`127.0.0.1:<random-port>/<random-nonce>/stream/:songId`):** attaches `Authorization: Bearer <token>` on upstream relay requests so `VlcjAudioPlayer` gets native HTTP Range seeking while **never placing credentials in URL query params**.
- Added `WirelessPhoneSettingsCard.kt` inside **Settings > Music Storage • Wireless Phone Server** (pair, connect, disconnect, remove device, battery/storage dashboard, sync library, upload song, upload folder, clean temp, pause/resume/cancel transfers, error log).
- Added **All Storage / Local Laptop / Wireless Phone / Online** filter chips and source labels inside `LibraryScreen.kt`.
- Forwarded remote metadata edits from `VibraApp.kt` to `wirelessPhoneManager.editRemoteMetadata(savedSong)`.

### 4. Updated Compatibility Test App (`:compatTestApp`)
- Updated `MainActivity.java` to treat SD card as optional (`internal storage supported`).
- Rebuilt `compatTestApp/build/outputs/apk/debug/compatTestApp-debug.apk` (**1,387,959 bytes / ~1.32 MB**).

## Verification Results

- `node --test relay-server/test/relay.test.js`: **PASS (53.6 ms)** — health, register, WSS auth, single-use pairing, invalid token 401, cross-device 403, RBAC delete 403, status/library RPC, HTTP Range `206 Partial Content`, chunked SHA-256 upload (relay stores only `devices.json`), metadata RPC, revoke 401.
- `:shared:jvmTest`: **28 tests, 0 failures/errors**.
- `:shared:testDebugUnitTest`: **18 tests, 0 failures/errors**.
- `:composeApp:compileKotlinDesktop`: **Succeeded**.
- `:composeApp:assembleDebug`: **Succeeded**.
- `:compatTestApp:assembleDebug`: **Succeeded**.
- `:phoneServerApp:assembleDebug`: **Succeeded**.

## Honest Known Limitations & Next Physical Tests

1. **Physical vivo Y69 (Model 1714) NOT connected yet:** `adb devices -l` returned empty in this environment, so live on-device testing (storage setup, Funtouch OS 3.2 screen-off survival, Wi-Fi ↔ mobile data switching, reboot startup, and Let's Encrypt **ISRG Root X1** TLS trust anchor verification on stock Android 7.0) has **not** been executed yet.
2. **Embedded audio tag rewriting on Android 7.0:** `RelayConnectionManager.handleEditMetadata` safely backs up the previous snapshot and saves edits in SQLite + JSON sidecar (`embeddedModified: false`) without risking corrupting original audio files on API 24. Full embedded ID3/FLAC/M4A rewriting via `jaudiotagger` adapter can be added cleanly once verified on-device (avoiding `java.nio.file` API 26 crashes).
3. **Desktop artwork/lyrics remote push:** Metadata edits already sync to the phone; direct remote upload/sync buttons for sidecar `.lrc` lyrics and artwork bytes via the relay RPC routes (`/api/phone/songs/:id/lyrics`, `/artwork`) are ready on the relay + phone server and can be connected directly from `LrcCreatorScreen` / `SongInfoEditorDialog` next.
4. **Relay TLS deployment:** Deploy `relay-server/` behind a real HTTPS domain with `TLS_CERT_PATH` and `TLS_KEY_PATH` (ensure the CA root is trusted by stock Android 7.0 API 24 — or bundle ISRG Root X1 in `:phoneServerApp` `network_security_config` if using Let's Encrypt).

## Deployment Quick Start

1. **Relay Server:**
   ```powershell
   $env:TLS_CERT_PATH="C:\path\to\fullchain.pem"
   $env:TLS_KEY_PATH="C:\path\to\privkey.pem"
   $env:RELAY_PORT="8787"
   node relay-server/server.js
   ```
   Verify `GET https://<your-relay>/api/health`.
2. **Phone (`vivo Y69`):** Install `phoneServerApp/build/outputs/apk/debug/phoneServerApp-debug.apk`, tap **Request Storage Permissions & Setup VIBRA_MUSIC**, enable Autostart + High background power consumption in **i Manager**, enter the Relay URL, tap **Generate One-Time Pairing Code**, and tap **Start Server**.
3. **Desktop (`VIBRA`):** Open **Settings → Music Storage • Wireless Phone Server**, enter the Relay URL and 8-character pairing code, tap **Connect & Pair Phone**, then **Sync Library** and filter **Wireless Phone** inside **Library**.
