package com.vibra.phoneserver;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Local SQLite index stored in application-private storage.
 * Includes full metadata, SHA-256 hashes, transfer jobs (resumable),
 * lyrics/artwork references, metadata backups, and legacy SD migration tracking.
 */
final class ServerDatabaseHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "vibra_server.db";
    private static final int DB_VERSION = 1;

    ServerDatabaseHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS Artists (" +
                "id TEXT PRIMARY KEY, name TEXT NOT NULL UNIQUE)");
        db.execSQL("CREATE TABLE IF NOT EXISTS Albums (" +
                "id TEXT PRIMARY KEY, title TEXT NOT NULL, artistName TEXT, year INTEGER)");
        db.execSQL("CREATE TABLE IF NOT EXISTS Genres (" +
                "id TEXT PRIMARY KEY, name TEXT NOT NULL UNIQUE)");
        db.execSQL("CREATE TABLE IF NOT EXISTS Directories (" +
                "id TEXT PRIMARY KEY, label TEXT NOT NULL, uri TEXT NOT NULL UNIQUE, " +
                "storageType TEXT NOT NULL, addedAt INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS Artwork (" +
                "songId TEXT PRIMARY KEY, filePath TEXT, mimeType TEXT, updatedAt INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS Lyrics (" +
                "songId TEXT PRIMARY KEY, filePath TEXT, format TEXT NOT NULL, " +
                "content TEXT NOT NULL, updatedAt INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS FileHashes (" +
                "sha256 TEXT PRIMARY KEY, songId TEXT NOT NULL, fileSize INTEGER NOT NULL, updatedAt INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS MetadataBackups (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, songId TEXT NOT NULL, revision INTEGER NOT NULL, " +
                "snapshotJson TEXT NOT NULL, createdAt INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS DeviceSessions (" +
                "phoneId TEXT PRIMARY KEY, relayUrl TEXT, phoneToken TEXT, lastPairCode TEXT, " +
                "lastConnectedAt INTEGER, updatedAt INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE IF NOT EXISTS TransferJobs (" +
                "jobId TEXT PRIMARY KEY, filename TEXT NOT NULL, relativeFolder TEXT NOT NULL, " +
                "expectedSize INTEGER NOT NULL, expectedSha256 TEXT, receivedBytes INTEGER NOT NULL DEFAULT 0, " +
                "nextChunkIndex INTEGER NOT NULL DEFAULT 0, tempPath TEXT NOT NULL, " +
                "status TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)");

        db.execSQL("CREATE TABLE IF NOT EXISTS Songs (" +
                "id TEXT PRIMARY KEY, filename TEXT NOT NULL, title TEXT NOT NULL, " +
                "artist TEXT NOT NULL, album TEXT NOT NULL, albumArtist TEXT, " +
                "genre TEXT, year INTEGER, trackNumber INTEGER, discNumber INTEGER, composer TEXT, " +
                "format TEXT, mimeType TEXT, durationMs INTEGER NOT NULL DEFAULT 0, " +
                "fileSize INTEGER NOT NULL DEFAULT 0, storageLocation TEXT NOT NULL, " +
                "storageRef TEXT NOT NULL UNIQUE, sha256 TEXT, modifiedAt INTEGER NOT NULL DEFAULT 0, " +
                "metadataRevision INTEGER NOT NULL DEFAULT 1, artworkRef TEXT, lyricsRef TEXT, " +
                "isAvailable INTEGER NOT NULL DEFAULT 1, embeddedModified INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_songs_sha256 ON Songs(sha256)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_songs_title ON Songs(title)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_songs_storage ON Songs(storageLocation)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
    }

    JSONArray listSongsJson(String query, int offset, int limit) {
        SQLiteDatabase db = getReadableDatabase();
        String like = "%" + (query == null ? "" : query.trim()) + "%";
        String sql = (query == null || query.trim().isEmpty())
                ? "SELECT * FROM Songs WHERE isAvailable = 1 ORDER BY title COLLATE NOCASE ASC LIMIT ? OFFSET ?"
                : "SELECT * FROM Songs WHERE isAvailable = 1 AND (title LIKE ? OR artist LIKE ? OR album LIKE ? OR filename LIKE ?) " +
                  "ORDER BY title COLLATE NOCASE ASC LIMIT ? OFFSET ?";
        String[] args = (query == null || query.trim().isEmpty())
                ? new String[]{String.valueOf(limit), String.valueOf(offset)}
                : new String[]{like, like, like, like, String.valueOf(limit), String.valueOf(offset)};

        JSONArray arr = new JSONArray();
        Cursor c = db.rawQuery(sql, args);
        try {
            while (c.moveToNext()) {
                arr.put(cursorToSongJson(c));
            }
        } finally {
            c.close();
        }
        return arr;
    }

    JSONObject getSongByIdJson(String songId) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT * FROM Songs WHERE id = ?", new String[]{songId});
        try {
            if (c.moveToFirst()) return cursorToSongJson(c);
            return null;
        } finally {
            c.close();
        }
    }

    String getSongStorageRef(String songId) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT storageRef FROM Songs WHERE id = ?", new String[]{songId});
        try {
            return c.moveToFirst() ? c.getString(0) : null;
        } finally {
            c.close();
        }
    }

    String findSongIdByHash(String sha256) {
        if (sha256 == null || sha256.isEmpty()) return null;
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT id FROM Songs WHERE sha256 = ? AND isAvailable = 1 LIMIT 1", new String[]{sha256});
        try {
            return c.moveToFirst() ? c.getString(0) : null;
        } finally {
            c.close();
        }
    }

    int countSongs() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM Songs WHERE isAvailable = 1", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    int countLegacySdRecords() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT COUNT(*) FROM Songs WHERE storageLocation = 'SD_LEGACY'", null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    List<String> getLargestFiles(int limit) {
        List<String> out = new ArrayList<String>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT filename, fileSize FROM Songs WHERE isAvailable = 1 ORDER BY fileSize DESC LIMIT ?",
                new String[]{String.valueOf(limit)}
        );
        try {
            while (c.moveToNext()) {
                out.add(c.getString(0) + " (" + StorageManagerHelper.formatMb(c.getLong(1)) + ")");
            }
        } finally {
            c.close();
        }
        return out;
    }

    JSONArray listRecentTransfers(int limit) {
        JSONArray arr = new JSONArray();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT jobId, filename, expectedSize, receivedBytes, status, updatedAt FROM TransferJobs ORDER BY updatedAt DESC LIMIT ?",
                new String[]{String.valueOf(limit)}
        );
        try {
            while (c.moveToNext()) {
                JSONObject obj = new JSONObject();
                try {
                    obj.put("jobId", c.getString(0));
                    obj.put("filename", c.getString(1));
                    obj.put("expectedSize", c.getLong(2));
                    obj.put("receivedBytes", c.getLong(3));
                    obj.put("status", c.getString(4));
                    obj.put("updatedAt", c.getLong(5));
                } catch (JSONException ignored) {}
                arr.put(obj);
            }
        } finally {
            c.close();
        }
        return arr;
    }

    void backupMetadataSnapshot(String songId, int revision, JSONObject snapshot) {
        ContentValues cv = new ContentValues();
        cv.put("songId", songId);
        cv.put("revision", revision);
        cv.put("snapshotJson", snapshot.toString());
        cv.put("createdAt", System.currentTimeMillis());
        getWritableDatabase().insert("MetadataBackups", null, cv);
    }

    static JSONObject cursorToSongJson(Cursor c) {
        JSONObject obj = new JSONObject();
        try {
            obj.put("id", c.getString(c.getColumnIndexOrThrow("id")));
            obj.put("filename", c.getString(c.getColumnIndexOrThrow("filename")));
            obj.put("title", c.getString(c.getColumnIndexOrThrow("title")));
            obj.put("artist", c.getString(c.getColumnIndexOrThrow("artist")));
            obj.put("album", c.getString(c.getColumnIndexOrThrow("album")));
            putNullableString(obj, "albumArtist", c, "albumArtist");
            putNullableString(obj, "genre", c, "genre");
            putNullableInt(obj, "year", c, "year");
            putNullableInt(obj, "trackNumber", c, "trackNumber");
            putNullableInt(obj, "discNumber", c, "discNumber");
            putNullableString(obj, "composer", c, "composer");
            putNullableString(obj, "format", c, "format");
            putNullableString(obj, "mimeType", c, "mimeType");
            obj.put("durationMs", c.getLong(c.getColumnIndexOrThrow("durationMs")));
            obj.put("fileSize", c.getLong(c.getColumnIndexOrThrow("fileSize")));
            obj.put("storageLocation", c.getString(c.getColumnIndexOrThrow("storageLocation")));
            obj.put("sha256", c.getString(c.getColumnIndexOrThrow("sha256")));
            obj.put("modifiedAt", c.getLong(c.getColumnIndexOrThrow("modifiedAt")));
            obj.put("metadataRevision", c.getInt(c.getColumnIndexOrThrow("metadataRevision")));
            putNullableString(obj, "artworkRef", c, "artworkRef");
            putNullableString(obj, "lyricsRef", c, "lyricsRef");
            obj.put("embeddedModified", c.getInt(c.getColumnIndexOrThrow("embeddedModified")) != 0);
        } catch (JSONException ignored) {}
        return obj;
    }

    private static void putNullableString(JSONObject obj, String key, Cursor c, String col) throws JSONException {
        int idx = c.getColumnIndexOrThrow(col);
        if (!c.isNull(idx)) obj.put(key, c.getString(idx));
    }

    private static void putNullableInt(JSONObject obj, String key, Cursor c, String col) throws JSONException {
        int idx = c.getColumnIndexOrThrow(col);
        if (!c.isNull(idx)) obj.put(key, c.getInt(idx));
    }
}
