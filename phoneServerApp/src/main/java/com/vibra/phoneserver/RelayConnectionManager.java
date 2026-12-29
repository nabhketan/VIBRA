package com.vibra.phoneserver;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.ConnectionSpec;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.TlsVersion;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * Persistent outbound OkHttp WebSocket client connecting vivo Y69 to the VIBRA Relay.
 * Handles pairing, heartbeats, exponential backoff + jitter reconnect, bounded 64 KB
 * byte-range audio streaming (no full-file RAM loading), resumable chunked uploads,
 * sidecar metadata backups/edits, lyrics, artwork, rename, delete, and storage cleanup.
 */
final class RelayConnectionManager {

    static final String KEY_RELAY_URL = "relay_url";
    static final String KEY_PHONE_ID = "phone_id";
    static final String KEY_PHONE_TOKEN = "phone_token";
    static final String KEY_PAIR_CODE = "last_pair_code";
    static final String KEY_CONNECTION_STATE = "conn_state";

    private static final int STREAM_CHUNK_BYTES = 64 * 1024;
    private static final MediaType JSON_TYPE = MediaType.parse("application/json; charset=utf-8");

    interface StatusListener {
        void onStatusChanged(String status);
    }

    private final Context context;
    private final StorageManagerHelper storage;
    private final ServerDatabaseHelper dbHelper;
    private final MediaIndexer indexer;
    private final StatusListener statusListener;
    private final OkHttpClient client;
    private final ExecutorService rpcExecutor = Executors.newFixedThreadPool(2);
    private final ExecutorService streamExecutor = Executors.newFixedThreadPool(2);
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final Map<String, AtomicBoolean> streamCancelled = new ConcurrentHashMap<String, AtomicBoolean>();
    private final Map<String, AtomicBoolean> streamPaused = new ConcurrentHashMap<String, AtomicBoolean>();
    private final Random random = new Random();

    private volatile WebSocket activeWs;
    private volatile boolean stopped = false;
    private int reconnectAttempt = 0;
    private PowerManager.WakeLock transferWakeLock;

    RelayConnectionManager(
            Context context,
            StorageManagerHelper storage,
            ServerDatabaseHelper dbHelper,
            MediaIndexer indexer,
            StatusListener statusListener
    ) {
        this.context = context.getApplicationContext();
        this.storage = storage;
        this.dbHelper = dbHelper;
        this.indexer = indexer;
        this.statusListener = statusListener;

        ConnectionSpec modernTls = new ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                .tlsVersions(TlsVersion.TLS_1_2, TlsVersion.TLS_1_3)
                .build();
        this.client = new OkHttpClient.Builder()
                .connectionSpecs(java.util.Arrays.asList(modernTls, ConnectionSpec.CLEARTEXT))
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS) // Keep WS open indefinitely
                .pingInterval(25, TimeUnit.SECONDS)
                .build();
    }

    void start() {
        stopped = false;
        connectNow();
    }

    void stop() {
        stopped = true;
        for (AtomicBoolean flag : streamCancelled.values()) flag.set(true);
        WebSocket ws = activeWs;
        if (ws != null) {
            ws.close(1000, "Server stopped");
            activeWs = null;
        }
        releaseWakeLock();
        updateConnState("Disconnected");
    }

    void shutdown() {
        stop();
        rpcExecutor.shutdownNow();
        streamExecutor.shutdownNow();
        scheduler.shutdownNow();
        client.dispatcher().executorService().shutdown();
    }

    void reconnectAfterNetworkChange() {
        if (stopped) return;
        reconnectAttempt = 0;
        WebSocket ws = activeWs;
        if (ws != null) ws.cancel();
        scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                connectNow();
            }
        }, 1, TimeUnit.SECONDS);
    }

    String registerAndIssuePairingCode(String relayHttpBase, String phoneLabel, JSONArray scopes) throws IOException, JSONException {
        String normalizedBase = relayHttpBase.trim().replaceAll("/+$", "");
        SharedPreferences prefs = context.getSharedPreferences(StorageManagerHelper.PREFS_NAME, Context.MODE_PRIVATE);
        String existingPhoneId = prefs.getString(KEY_PHONE_ID, null);
        String existingToken = prefs.getString(KEY_PHONE_TOKEN, null);

        JSONObject body = new JSONObject();
        if (existingPhoneId != null) body.put("phoneId", existingPhoneId);
        body.put("label", phoneLabel);
        body.put("scopes", scopes);

        Request.Builder rb = new Request.Builder()
                .url(normalizedBase + "/api/phone/register")
                .post(RequestBody.create(body.toString(), JSON_TYPE));
        if (existingToken != null && !existingToken.isEmpty()) {
            rb.header("Authorization", "Bearer " + existingToken);
        }

        Response resp = client.newCall(rb.build()).execute();
        try {
            String respStr = resp.body() != null ? resp.body().string() : "{}";
            if (!resp.isSuccessful()) {
                throw new IOException("Relay registration failed (HTTP " + resp.code() + "): " + respStr);
            }
            JSONObject json = new JSONObject(respStr);
            String phoneId = json.getString("phoneId");
            String pairCode = json.getString("pairCode");
            String newToken = json.isNull("phoneToken") ? existingToken : json.optString("phoneToken", existingToken);

            prefs.edit()
                    .putString(KEY_RELAY_URL, normalizedBase)
                    .putString(KEY_PHONE_ID, phoneId)
                    .putString(KEY_PHONE_TOKEN, newToken)
                    .putString(KEY_PAIR_CODE, pairCode)
                    .apply();

            reconnectAfterNetworkChange();
            return pairCode;
        } finally {
            resp.close();
        }
    }

    private void connectNow() {
        if (stopped) return;
        SharedPreferences prefs = context.getSharedPreferences(StorageManagerHelper.PREFS_NAME, Context.MODE_PRIVATE);
        final String base = prefs.getString(KEY_RELAY_URL, "");
        final String token = prefs.getString(KEY_PHONE_TOKEN, "");
        if (base == null || base.isEmpty() || token == null || token.isEmpty()) {
            updateConnState("Not paired — enter Relay URL and generate pairing code");
            return;
        }
        String wsUrl = base.replaceAll("/+$", "")
                .replaceFirst("^https://", "wss://")
                .replaceFirst("^http://", "ws://") + "/ws/phone";

        updateConnState("Connecting to relay...");
        Request req = new Request.Builder().url(wsUrl).build();
        activeWs = client.newWebSocket(req, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                try {
                    JSONObject auth = new JSONObject();
                    auth.put("type", "auth");
                    auth.put("token", token);
                    auth.put("status", buildStatusJson());
                    webSocket.send(auth.toString());
                } catch (JSONException ignored) {}
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                handleIncomingText(webSocket, text);
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                if (activeWs == webSocket) activeWs = null;
                updateConnState("Disconnected (" + code + ")");
                scheduleReconnect();
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                if (activeWs == webSocket) activeWs = null;
                updateConnState("Connection error: " + t.getClass().getSimpleName());
                scheduleReconnect();
            }
        });
    }

    private void scheduleReconnect() {
        if (stopped) return;
        reconnectAttempt++;
        long baseDelaySec = Math.min(60L, (long) Math.pow(2.0, Math.min(6, reconnectAttempt)));
        long jitterMs = random.nextInt(1500);
        scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                connectNow();
            }
        }, baseDelaySec * 1000L + jitterMs, TimeUnit.MILLISECONDS);
    }

    private void handleIncomingText(final WebSocket ws, String text) {
        try {
            final JSONObject msg = new JSONObject(text);
            String type = msg.optString("type");
            if ("auth_ok".equals(type)) {
                reconnectAttempt = 0;
                updateConnState("Connected (Online)");
                startHeartbeatLoop(ws);
            } else if ("rpc_request".equals(type)) {
                rpcExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        handleRpc(ws, msg);
                    }
                });
            } else if ("stream_open".equals(type)) {
                streamExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        handleStreamOpen(ws, msg);
                    }
                });
            } else if ("stream_cancel".equals(type)) {
                String streamId = msg.optString("streamId");
                AtomicBoolean flag = streamCancelled.get(streamId);
                if (flag != null) flag.set(true);
            } else if ("stream_pause".equals(type)) {
                AtomicBoolean flag = streamPaused.get(msg.optString("streamId"));
                if (flag != null) flag.set(true);
            } else if ("stream_resume".equals(type)) {
                AtomicBoolean flag = streamPaused.get(msg.optString("streamId"));
                if (flag != null) flag.set(false);
            }
        } catch (JSONException ignored) {}
    }

    private void startHeartbeatLoop(final WebSocket ws) {
        scheduler.schedule(new Runnable() {
            @Override
            public void run() {
                if (stopped || activeWs != ws) return;
                try {
                    JSONObject hb = new JSONObject();
                    hb.put("type", "heartbeat");
                    hb.put("status", buildStatusJson());
                    ws.send(hb.toString());
                } catch (JSONException ignored) {}
                startHeartbeatLoop(ws);
            }
        }, 30, TimeUnit.SECONDS);
    }

    private void handleStreamOpen(WebSocket ws, JSONObject msg) {
        String streamId = msg.optString("streamId");
        String songId = msg.optString("songId");
        String rangeHeader = msg.isNull("range") ? null : msg.optString("range", null);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicBoolean paused = new AtomicBoolean(false);
        streamCancelled.put(streamId, cancelled);
        streamPaused.put(streamId, paused);
        acquireWakeLock();

        try {
            String ref = dbHelper.getSongStorageRef(songId);
            if (ref == null) {
                sendStreamError(ws, streamId, 404, "Song not found");
                return;
            }
            File file = new File(ref);
            if (!file.isFile()) {
                sendStreamError(ws, streamId, 404, "Audio file unavailable on internal storage");
                return;
            }
            long totalLen = file.length();
            long start = 0L;
            long end = totalLen - 1L;
            boolean isPartial = false;
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                String spec = rangeHeader.substring(6).trim();
                int dash = spec.indexOf('-');
                if (dash >= 0) {
                    String sPart = spec.substring(0, dash).trim();
                    String ePart = spec.substring(dash + 1).trim();
                    if (!sPart.isEmpty()) start = Long.parseLong(sPart);
                    if (!ePart.isEmpty()) end = Math.min(totalLen - 1L, Long.parseLong(ePart));
                    if (start < 0L || start > end || start >= totalLen) {
                        sendStreamError(ws, streamId, 416, "Requested range not satisfiable");
                        return;
                    }
                    isPartial = true;
                }
            }
            long contentLen = Math.max(0L, end - start + 1L);

            JSONObject hdr = new JSONObject();
            hdr.put("type", "stream_header");
            hdr.put("streamId", streamId);
            hdr.put("statusCode", isPartial ? 206 : 200);
            hdr.put("contentType", MediaIndexer.mimeTypeFor(file.getName()));
            hdr.put("contentLength", contentLen);
            if (isPartial) {
                hdr.put("contentRange", "bytes " + start + "-" + end + "/" + totalLen);
            }
            ws.send(hdr.toString());

            byte[] idBytes = streamId.getBytes(StandardCharsets.US_ASCII);
            RandomAccessFile raf = new RandomAccessFile(file, "r");
            try {
                raf.seek(start);
                long remaining = contentLen;
                byte[] audioBuf = new byte[STREAM_CHUNK_BYTES];
                while (remaining > 0L && !cancelled.get() && !stopped) {
                    while (paused.get() && !cancelled.get() && !stopped) {
                        try { Thread.sleep(25L); } catch (InterruptedException e) { cancelled.set(true); }
                    }
                    if (cancelled.get()) break;
                    int toRead = (int) Math.min(audioBuf.length, remaining);
                    int read = raf.read(audioBuf, 0, toRead);
                    if (read <= 0) break;

                    // Binary frame: [1 byte idLen][idBytes][raw audio chunk]
                    byte[] frame = new byte[1 + idBytes.length + read];
                    frame[0] = (byte) idBytes.length;
                    System.arraycopy(idBytes, 0, frame, 1, idBytes.length);
                    System.arraycopy(audioBuf, 0, frame, 1 + idBytes.length, read);
                    ws.send(ByteString.of(frame));
                    remaining -= read;
                }
            } finally {
                raf.close();
            }

            if (!cancelled.get()) {
                JSONObject endObj = new JSONObject();
                endObj.put("type", "stream_end");
                endObj.put("streamId", streamId);
                ws.send(endObj.toString());
            }
        } catch (Exception e) {
            sendStreamError(ws, streamId, 500, e.getMessage());
        } finally {
            streamCancelled.remove(streamId);
            streamPaused.remove(streamId);
            if (streamCancelled.isEmpty()) releaseWakeLock();
        }
    }

    private void sendStreamError(WebSocket ws, String streamId, int code, String message) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("type", "stream_error");
            obj.put("streamId", streamId);
            obj.put("statusCode", code);
            obj.put("error", message != null ? message : "Stream error");
            ws.send(obj.toString());
        } catch (JSONException ignored) {}
    }

    private void handleRpc(WebSocket ws, JSONObject req) {
        String reqId = req.optString("reqId");
        String action = req.optString("action");
        JSONObject payload = req.optJSONObject("payload");
        if (payload == null) payload = new JSONObject();

        try {
            JSONObject result;
            if ("get_status".equals(action)) {
                result = buildStatusJson();
            } else if ("list_library".equals(action)) {
                String q = payload.optString("query", "");
                int offset = payload.optInt("offset", 0);
                int limit = Math.min(200, payload.optInt("limit", 100));
                result = new JSONObject();
                result.put("songs", dbHelper.listSongsJson(q, offset, limit));
                result.put("totalCount", dbHelper.countSongs());
            } else if ("list_folders".equals(action)) {
                result = listFoldersJson();
            } else if ("rescan_library".equals(action)) {
                MediaIndexer.ScanStats stats = indexer.rescanManagedMusic();
                result = new JSONObject();
                result.put("discovered", stats.discovered);
                result.put("added", stats.added);
                result.put("updated", stats.updated);
                result.put("duplicates", stats.duplicates);
                result.put("missingMarked", stats.missingMarked);
            } else if ("cleanup_temp".equals(action)) {
                int removed = storage.cleanupTempFiles(0L);
                result = new JSONObject().put("removedFiles", removed);
            } else if ("upload_init".equals(action)) {
                result = handleUploadInit(payload);
            } else if ("upload_chunk".equals(action)) {
                result = handleUploadChunk(payload);
            } else if ("upload_complete".equals(action)) {
                result = handleUploadComplete(payload);
            } else if ("upload_cancel".equals(action)) {
                result = handleUploadCancel(payload);
            } else if ("edit_metadata".equals(action)) {
                result = handleEditMetadata(payload);
            } else if ("rename_song".equals(action)) {
                result = handleRenameSong(payload);
            } else if ("delete_song".equals(action)) {
                result = handleDeleteSong(payload);
            } else if ("get_lyrics".equals(action)) {
                result = handleGetLyrics(payload.optString("songId"));
            } else if ("put_lyrics".equals(action)) {
                result = handlePutLyrics(payload);
            } else if ("delete_lyrics".equals(action)) {
                result = handleDeleteLyrics(payload.optString("songId"));
            } else if ("get_artwork".equals(action)) {
                result = handleGetArtwork(payload.optString("songId"));
            } else if ("put_artwork".equals(action)) {
                result = handlePutArtwork(payload);
            } else if ("delete_artwork".equals(action)) {
                result = handleDeleteArtwork(payload.optString("songId"));
            } else {
                sendRpcError(ws, reqId, 400, "Unknown action: " + action);
                return;
            }
            JSONObject resp = new JSONObject();
            resp.put("type", "rpc_response");
            resp.put("reqId", reqId);
            resp.put("ok", true);
            resp.put("data", result);
            ws.send(resp.toString());
        } catch (Exception e) {
            sendRpcError(ws, reqId, 500, e.getMessage());
        }
    }

    private void sendRpcError(WebSocket ws, String reqId, int code, String error) {
        try {
            JSONObject resp = new JSONObject();
            resp.put("type", "rpc_response");
            resp.put("reqId", reqId);
            resp.put("ok", false);
            resp.put("statusCode", code);
            resp.put("error", error != null ? error : "Error");
            ws.send(resp.toString());
        } catch (JSONException ignored) {}
    }

    private JSONObject listFoldersJson() throws JSONException {
        JSONArray folders = new JSONArray();
        collectRelativeFolders(storage.getMusicDir(), "", folders);
        return new JSONObject().put("folders", folders);
    }

    private void collectRelativeFolders(File dir, String prefix, JSONArray out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f.isDirectory()) {
                String rel = prefix.isEmpty() ? f.getName() : prefix + "/" + f.getName();
                out.put(rel);
                collectRelativeFolders(f, rel, out);
            }
        }
    }

    private JSONObject handleUploadInit(JSONObject payload) throws IOException, JSONException {
        String filename = StorageManagerHelper.safeFileComponent(payload.optString("filename"));
        if (!MediaIndexer.isSupportedAudio(filename)) {
            throw new IOException("Unsupported audio format: " + filename);
        }
        String relFolder = payload.optString("folder", "").trim();
        long expectedSize = payload.optLong("size", 0L);
        String expectedSha = payload.optString("sha256", "");

        if (!storage.hasSpaceForUpload(expectedSize)) {
            throw new IOException("Insufficient internal storage (reserved free space threshold reached).");
        }
        if (!expectedSha.isEmpty()) {
            String dupId = dbHelper.findSongIdByHash(expectedSha);
            if (dupId != null) {
                return new JSONObject().put("duplicate", true).put("existingSongId", dupId);
            }
        }

        // Support resuming an incomplete job matching filename + expectedSize + sha256
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        String existingJobId = null;
        if (!expectedSha.isEmpty()) {
            Cursor c = db.rawQuery(
                    "SELECT jobId, receivedBytes, nextChunkIndex, tempPath FROM TransferJobs WHERE expectedSha256 = ? AND status = 'IN_PROGRESS' LIMIT 1",
                    new String[]{expectedSha}
            );
            try {
                if (c.moveToFirst()) {
                    File tf = new File(c.getString(3));
                    if (tf.exists()) {
                        existingJobId = c.getString(0);
                        return new JSONObject()
                                .put("jobId", existingJobId)
                                .put("resumed", true)
                                .put("receivedBytes", tf.length())
                                .put("nextChunkIndex", c.getInt(2));
                    }
                }
            } finally {
                c.close();
            }
        }

        if (!storage.getTempDir().exists()) storage.getTempDir().mkdirs();
        String jobId = "up_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        File tempFile = new File(storage.getTempDir(), jobId + ".part");
        long now = System.currentTimeMillis();
        ContentValues cv = new ContentValues();
        cv.put("jobId", jobId);
        cv.put("filename", filename);
        cv.put("relativeFolder", relFolder);
        cv.put("expectedSize", expectedSize);
        cv.put("expectedSha256", expectedSha);
        cv.put("receivedBytes", 0L);
        cv.put("nextChunkIndex", 0);
        cv.put("tempPath", tempFile.getAbsolutePath());
        cv.put("status", "IN_PROGRESS");
        cv.put("createdAt", now);
        cv.put("updatedAt", now);
        db.insert("TransferJobs", null, cv);

        return new JSONObject()
                .put("jobId", jobId)
                .put("resumed", false)
                .put("receivedBytes", 0L)
                .put("nextChunkIndex", 0);
    }

    private JSONObject handleUploadChunk(JSONObject payload) throws IOException, JSONException {
        String jobId = payload.optString("jobId");
        int chunkIndex = payload.optInt("chunkIndex", 0);
        long offset = payload.optLong("offset", -1L);
        byte[] data = Base64.decode(payload.optString("dataBase64", ""), Base64.DEFAULT);

        SQLiteDatabase db = dbHelper.getWritableDatabase();
        Cursor c = db.rawQuery("SELECT tempPath, expectedSize FROM TransferJobs WHERE jobId = ? AND status = 'IN_PROGRESS'", new String[]{jobId});
        if (!c.moveToFirst()) {
            c.close();
            throw new IOException("Upload job not found or already closed");
        }
        String tempPath = c.getString(0);
        c.close();

        if (!storage.hasSpaceForUpload(data.length)) {
            throw new IOException("Insufficient internal storage for incoming chunk");
        }

        File tempFile = new File(tempPath);
        RandomAccessFile raf = new RandomAccessFile(tempFile, "rw");
        try {
            long writePos = offset >= 0L ? offset : raf.length();
            raf.seek(writePos);
            raf.write(data);
        } finally {
            raf.close();
        }
        long newSize = tempFile.length();
        ContentValues cv = new ContentValues();
        cv.put("receivedBytes", newSize);
        cv.put("nextChunkIndex", chunkIndex + 1);
        cv.put("updatedAt", System.currentTimeMillis());
        db.update("TransferJobs", cv, "jobId = ?", new String[]{jobId});

        return new JSONObject().put("ackChunk", chunkIndex).put("receivedBytes", newSize);
    }

    private JSONObject handleUploadComplete(JSONObject payload) throws IOException, JSONException {
        String jobId = payload.optString("jobId");
        String expectedSha = payload.optString("sha256", "");

        SQLiteDatabase db = dbHelper.getWritableDatabase();
        Cursor c = db.rawQuery(
                "SELECT filename, relativeFolder, tempPath, expectedSha256 FROM TransferJobs WHERE jobId = ?",
                new String[]{jobId}
        );
        if (!c.moveToFirst()) {
            c.close();
            throw new IOException("Upload job not found");
        }
        String filename = c.getString(0);
        String relFolder = c.getString(1);
        String tempPath = c.getString(2);
        if (expectedSha.isEmpty()) expectedSha = c.getString(3);
        c.close();

        File tempFile = new File(tempPath);
        if (!tempFile.exists()) throw new IOException("Temporary upload file missing");
        String actualSha = StorageManagerHelper.sha256File(tempFile);
        if (expectedSha != null && !expectedSha.isEmpty() && !expectedSha.equalsIgnoreCase(actualSha)) {
            throw new IOException("SHA-256 integrity verification failed");
        }

        File targetDir = relFolder == null || relFolder.trim().isEmpty()
                ? storage.getMusicDir()
                : storage.resolveSafeChild(storage.getMusicDir(), relFolder);
        if (!targetDir.exists()) targetDir.mkdirs();

        // Never silently overwrite existing songs
        File destFile = MediaIndexer.uniqueDestFile(targetDir, StorageManagerHelper.safeFileComponent(filename));
        if (!tempFile.renameTo(destFile)) {
            throw new IOException("Failed to finalize uploaded file into VIBRA_MUSIC/Music");
        }

        indexer.indexSingleManagedFile(db, destFile, "INTERNAL_MANAGED");

        ContentValues doneCv = new ContentValues();
        doneCv.put("status", "COMPLETED");
        doneCv.put("updatedAt", System.currentTimeMillis());
        db.update("TransferJobs", doneCv, "jobId = ?", new String[]{jobId});

        String songId = "phone_" + StorageManagerHelper.sha256HexShort(destFile.getAbsolutePath());
        return new JSONObject()
                .put("verified", true)
                .put("sha256", actualSha)
                .put("song", dbHelper.getSongByIdJson(songId));
    }

    private JSONObject handleUploadCancel(JSONObject payload) throws JSONException {
        String jobId = payload.optString("jobId");
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        Cursor c = db.rawQuery("SELECT tempPath FROM TransferJobs WHERE jobId = ?", new String[]{jobId});
        if (c.moveToFirst()) {
            File tf = new File(c.getString(0));
            if (tf.exists()) tf.delete();
        }
        c.close();
        ContentValues cv = new ContentValues();
        cv.put("status", "CANCELLED");
        cv.put("updatedAt", System.currentTimeMillis());
        db.update("TransferJobs", cv, "jobId = ?", new String[]{jobId});
        return new JSONObject().put("cancelled", true);
    }

    private JSONObject handleEditMetadata(JSONObject payload) throws IOException, JSONException {
        String songId = payload.optString("songId");
        JSONObject meta = payload.optJSONObject("metadata");
        if (meta == null) throw new IOException("Missing metadata payload");

        JSONObject existing = dbHelper.getSongByIdJson(songId);
        if (existing == null) throw new IOException("Song not found");
        int newRevision = existing.optInt("metadataRevision", 1) + 1;
        dbHelper.backupMetadataSnapshot(songId, newRevision, existing);

        // Write sidecar metadata JSON inside app-private backups & update SQLite
        // (Preserves original audio file safely without risking tag corruption on API 24.)
        File backupFile = new File(storage.getPrivateBackupsDir(), songId + "_rev" + newRevision + ".json");
        FileOutputStream fos = new FileOutputStream(backupFile);
        try {
            fos.write(meta.toString(2).getBytes(StandardCharsets.UTF_8));
        } finally {
            fos.close();
        }

        ContentValues cv = new ContentValues();
        if (meta.has("title") && !meta.optString("title").trim().isEmpty()) cv.put("title", meta.optString("title").trim());
        if (meta.has("artist")) cv.put("artist", meta.optString("artist", "Unknown Artist").trim());
        if (meta.has("album")) cv.put("album", meta.optString("album", "Unknown Album").trim());
        if (meta.has("albumArtist")) cv.put("albumArtist", meta.isNull("albumArtist") ? null : meta.optString("albumArtist").trim());
        if (meta.has("genre")) cv.put("genre", meta.isNull("genre") ? null : meta.optString("genre").trim());
        if (meta.has("year")) cv.put("year", meta.isNull("year") ? null : meta.optInt("year"));
        if (meta.has("trackNumber")) cv.put("trackNumber", meta.isNull("trackNumber") ? null : meta.optInt("trackNumber"));
        if (meta.has("discNumber")) cv.put("discNumber", meta.isNull("discNumber") ? null : meta.optInt("discNumber"));
        if (meta.has("composer")) cv.put("composer", meta.isNull("composer") ? null : meta.optString("composer").trim());
        cv.put("metadataRevision", newRevision);
        cv.put("embeddedModified", 0);
        dbHelper.getWritableDatabase().update("Songs", cv, "id = ?", new String[]{songId});

        return new JSONObject()
                .put("song", dbHelper.getSongByIdJson(songId))
                .put("embeddedModified", false)
                .put("note", "Saved safely in sidecar/DB backup; original audio file tags preserved.");
    }

    private JSONObject handleRenameSong(JSONObject payload) throws IOException, JSONException {
        String songId = payload.optString("songId");
        String rawNewName = payload.optString("newFilename");
        String ref = dbHelper.getSongStorageRef(songId);
        if (ref == null) throw new IOException("Song not found");
        File oldFile = new File(ref);
        if (!oldFile.isFile()) throw new IOException("Original file missing");
        String safeName = StorageManagerHelper.safeFileComponent(rawNewName);
        if (!MediaIndexer.isSupportedAudio(safeName)) {
            int dot = oldFile.getName().lastIndexOf('.');
            if (dot > 0) safeName = safeName + oldFile.getName().substring(dot);
        }
        File newFile = MediaIndexer.uniqueDestFile(oldFile.getParentFile(), safeName);
        if (!oldFile.renameTo(newFile)) throw new IOException("Rename failed on internal storage");

        ContentValues cv = new ContentValues();
        cv.put("filename", newFile.getName());
        cv.put("storageRef", newFile.getAbsolutePath());
        cv.put("modifiedAt", newFile.lastModified());
        dbHelper.getWritableDatabase().update("Songs", cv, "id = ?", new String[]{songId});
        return new JSONObject().put("song", dbHelper.getSongByIdJson(songId));
    }

    private JSONObject handleDeleteSong(JSONObject payload) throws IOException, JSONException {
        String songId = payload.optString("songId");
        String ref = dbHelper.getSongStorageRef(songId);
        if (ref == null) throw new IOException("Song not found");
        File file = new File(ref);
        boolean deleted = !file.exists() || file.delete();
        if (!deleted) throw new IOException("Failed to delete file from internal storage");
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.delete("Songs", "id = ?", new String[]{songId});
        db.delete("FileHashes", "songId = ?", new String[]{songId});
        return new JSONObject().put("deleted", true).put("songId", songId);
    }

    private JSONObject handleGetLyrics(String songId) throws IOException, JSONException {
        File file = new File(storage.getLyricsDir(), "track_" + StorageManagerHelper.sha256HexShort(songId) + ".lrc");
        if (!file.exists()) return new JSONObject().put("exists", false);
        byte[] bytes = readFileBounded(file, 512 * 1024);
        return new JSONObject()
                .put("exists", true)
                .put("content", new String(bytes, StandardCharsets.UTF_8));
    }

    private JSONObject handlePutLyrics(JSONObject payload) throws IOException, JSONException {
        String songId = payload.optString("songId");
        String content = payload.optString("content", "");
        String format = payload.optString("format", "LRC");
        if (!storage.getLyricsDir().exists()) storage.getLyricsDir().mkdirs();
        File file = new File(storage.getLyricsDir(), "track_" + StorageManagerHelper.sha256HexShort(songId) + ".lrc");
        FileOutputStream fos = new FileOutputStream(file);
        try {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        } finally {
            fos.close();
        }
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("songId", songId);
        cv.put("filePath", file.getAbsolutePath());
        cv.put("format", format);
        cv.put("content", content);
        cv.put("updatedAt", System.currentTimeMillis());
        db.insertWithOnConflict("Lyrics", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        ContentValues songCv = new ContentValues();
        songCv.put("lyricsRef", file.getAbsolutePath());
        db.update("Songs", songCv, "id = ?", new String[]{songId});
        return new JSONObject().put("saved", true).put("lyricsRef", file.getAbsolutePath());
    }

    private JSONObject handleDeleteLyrics(String songId) throws JSONException {
        File file = new File(storage.getLyricsDir(), "track_" + StorageManagerHelper.sha256HexShort(songId) + ".lrc");
        if (file.exists()) file.delete();
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.delete("Lyrics", "songId = ?", new String[]{songId});
        ContentValues songCv = new ContentValues();
        songCv.putNull("lyricsRef");
        db.update("Songs", songCv, "id = ?", new String[]{songId});
        return new JSONObject().put("deleted", true);
    }

    private JSONObject handleGetArtwork(String songId) throws IOException, JSONException {
        JSONObject song = dbHelper.getSongByIdJson(songId);
        if (song == null || song.isNull("artworkRef")) return new JSONObject().put("exists", false);
        File file = new File(song.optString("artworkRef"));
        if (!file.isFile()) return new JSONObject().put("exists", false);
        byte[] bytes = readFileBounded(file, 4 * 1024 * 1024);
        return new JSONObject()
                .put("exists", true)
                .put("mimeType", file.getName().endsWith(".png") ? "image/png" : "image/jpeg")
                .put("dataBase64", Base64.encodeToString(bytes, Base64.NO_WRAP));
    }

    private JSONObject handlePutArtwork(JSONObject payload) throws IOException, JSONException {
        String songId = payload.optString("songId");
        String mime = payload.optString("mimeType", "image/jpeg");
        String ext = mime.contains("png") ? "png" : (mime.contains("webp") ? "webp" : "jpg");
        byte[] data = Base64.decode(payload.optString("dataBase64", ""), Base64.DEFAULT);
        if (!storage.hasSpaceForUpload(data.length)) throw new IOException("Insufficient storage for artwork");
        if (!storage.getArtworkDir().exists()) storage.getArtworkDir().mkdirs();
        File artFile = new File(storage.getArtworkDir(), "art_" + StorageManagerHelper.sha256HexShort(songId) + "." + ext);
        FileOutputStream fos = new FileOutputStream(artFile);
        try { fos.write(data); } finally { fos.close(); }

        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("songId", songId);
        cv.put("filePath", artFile.getAbsolutePath());
        cv.put("mimeType", mime);
        cv.put("updatedAt", System.currentTimeMillis());
        db.insertWithOnConflict("Artwork", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        ContentValues songCv = new ContentValues();
        songCv.put("artworkRef", artFile.getAbsolutePath());
        db.update("Songs", songCv, "id = ?", new String[]{songId});
        return new JSONObject().put("saved", true).put("artworkRef", artFile.getAbsolutePath());
    }

    private JSONObject handleDeleteArtwork(String songId) throws JSONException {
        JSONObject song = dbHelper.getSongByIdJson(songId);
        if (song != null && !song.isNull("artworkRef")) {
            File f = new File(song.optString("artworkRef"));
            if (f.exists()) f.delete();
        }
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.delete("Artwork", "songId = ?", new String[]{songId});
        ContentValues songCv = new ContentValues();
        songCv.putNull("artworkRef");
        db.update("Songs", songCv, "id = ?", new String[]{songId});
        return new JSONObject().put("deleted", true);
    }

    JSONObject buildStatusJson() {
        JSONObject obj = new JSONObject();
        StorageManagerHelper.StorageReport rep = storage.getStorageReport();
        try {
            obj.put("deviceModel", Build.MANUFACTURER + " " + Build.MODEL);
            obj.put("androidApi", Build.VERSION.SDK_INT);
            obj.put("storageMode", "INTERNAL_PRIMARY");
            obj.put("batteryPercent", readBatteryPercent());
            obj.put("internalTotalBytes", rep.internalTotalBytes);
            obj.put("internalFreeBytes", rep.internalFreeBytes);
            obj.put("internalUsedBytes", rep.internalUsedBytes);
            obj.put("vibraMusicBytes", rep.vibraMusicBytes);
            obj.put("vibraTempBytes", rep.vibraTempBytes);
            obj.put("reserveBytes", rep.reserveBytes);
            obj.put("lowStorage", rep.lowStorage);
            obj.put("songCount", dbHelper.countSongs());
            obj.put("legacySdRecords", dbHelper.countLegacySdRecords());
            obj.put("recentTransfers", dbHelper.listRecentTransfers(10));
        } catch (JSONException ignored) {}
        return obj;
    }

    private int readBatteryPercent() {
        Intent sticky = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (sticky == null) return -1;
        int level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) return -1;
        return Math.round((level * 100f) / scale);
    }

    private static byte[] readFileBounded(File file, int maxBytes) throws IOException {
        if (file.length() > maxBytes) throw new IOException("File exceeds limit: " + maxBytes + " bytes");
        FileInputStream fis = new FileInputStream(file);
        try {
            byte[] buf = new byte[(int) file.length()];
            int total = 0;
            int read;
            while (total < buf.length && (read = fis.read(buf, total, buf.length - total)) != -1) {
                total += read;
            }
            return buf;
        } finally {
            fis.close();
        }
    }

    private void acquireWakeLock() {
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        if (pm != null && transferWakeLock == null) {
            transferWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vibra:server_transfer");
            transferWakeLock.setReferenceCounted(false);
            transferWakeLock.acquire(15 * 60 * 1000L);
        }
    }

    private void releaseWakeLock() {
        if (transferWakeLock != null) {
            try { if (transferWakeLock.isHeld()) transferWakeLock.release(); } catch (RuntimeException ignored) {}
            transferWakeLock = null;
        }
    }

    private void updateConnState(String state) {
        context.getSharedPreferences(StorageManagerHelper.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CONNECTION_STATE, state)
                .apply();
        if (statusListener != null) statusListener.onStatusChanged(state);
    }
}
