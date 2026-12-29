package com.vibra.phoneserver;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Indexes audio files inside Internal Storage/VIBRA_MUSIC/Music incrementally
 * and copy-imports user-selected MediaStore or SAF folders without ever deleting
 * original files.
 */
final class MediaIndexer {

    private static final int COPY_BUFFER = 64 * 1024;
    private static final Set<String> SUPPORTED_EXT = new HashSet<String>();

    static {
        SUPPORTED_EXT.add("mp3");
        SUPPORTED_EXT.add("flac");
        SUPPORTED_EXT.add("wav");
        SUPPORTED_EXT.add("m4a");
        SUPPORTED_EXT.add("aac");
        SUPPORTED_EXT.add("ogg");
        SUPPORTED_EXT.add("opus");
    }

    static final class ScanStats {
        int discovered;
        int added;
        int updated;
        int skippedUnchanged;
        int duplicates;
        int missingMarked;
    }

    static final class ImportStats {
        int copied;
        int duplicates;
        int skippedLowSpace;
        int errors;
    }

    private final Context context;
    private final StorageManagerHelper storage;
    private final ServerDatabaseHelper dbHelper;

    MediaIndexer(Context context, StorageManagerHelper storage, ServerDatabaseHelper dbHelper) {
        this.context = context.getApplicationContext();
        this.storage = storage;
        this.dbHelper = dbHelper;
    }

    static boolean isSupportedAudio(String filename) {
        if (filename == null) return false;
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) return false;
        return SUPPORTED_EXT.contains(filename.substring(dot + 1).toLowerCase(Locale.US));
    }

    static String mimeTypeFor(String filename) {
        if (filename == null) return "application/octet-stream";
        String lower = filename.toLowerCase(Locale.US);
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".flac")) return "audio/flac";
        if (lower.endsWith(".wav")) return "audio/wav";
        if (lower.endsWith(".m4a")) return "audio/mp4";
        if (lower.endsWith(".aac")) return "audio/aac";
        if (lower.endsWith(".ogg")) return "audio/ogg";
        if (lower.endsWith(".opus")) return "audio/opus";
        return "application/octet-stream";
    }

    static String formatFor(String filename) {
        if (filename == null) return "AUDIO";
        int dot = filename.lastIndexOf('.');
        return dot >= 0 && dot < filename.length() - 1
                ? filename.substring(dot + 1).toUpperCase(Locale.US)
                : "AUDIO";
    }

    ScanStats rescanManagedMusic() {
        ScanStats stats = new ScanStats();
        File root = storage.getMusicDir();
        if (!root.exists()) root.mkdirs();

        Set<String> seenRefs = new HashSet<String>();
        List<File> audioFiles = new ArrayList<File>();
        collectAudioFiles(root, audioFiles);
        stats.discovered = audioFiles.size();

        SQLiteDatabase db = dbHelper.getWritableDatabase();
        for (File file : audioFiles) {
            String ref = file.getAbsolutePath();
            seenRefs.add(ref);
            try {
                boolean[] flags = indexSingleManagedFile(db, file, "INTERNAL_MANAGED");
                if (flags[0]) stats.added++;
                else if (flags[1]) stats.updated++;
                else stats.skippedUnchanged++;
                if (flags[2]) stats.duplicates++;
            } catch (IOException ignored) {}
        }

        // Mark managed files missing from disk without discarding records/metadata
        Cursor c = db.rawQuery(
                "SELECT id, storageRef FROM Songs WHERE storageLocation = 'INTERNAL_MANAGED' AND isAvailable = 1",
                null
        );
        List<String> missingIds = new ArrayList<String>();
        try {
            while (c.moveToNext()) {
                String ref = c.getString(1);
                if (!seenRefs.contains(ref)) {
                    missingIds.add(c.getString(0));
                }
            }
        } finally {
            c.close();
        }
        if (!missingIds.isEmpty()) {
            db.beginTransaction();
            try {
                for (String id : missingIds) {
                    ContentValues cv = new ContentValues();
                    cv.put("isAvailable", 0);
                    db.update("Songs", cv, "id = ?", new String[]{id});
                    stats.missingMarked++;
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
        return stats;
    }

    private void collectAudioFiles(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            if (f.isDirectory()) collectAudioFiles(f, out);
            else if (f.isFile() && isSupportedAudio(f.getName())) out.add(f);
        }
    }

    /**
     * Returns [added, updated, isDuplicate].
     * Skips SHA-256 re-hashing when file size and mtime have not changed.
     */
    boolean[] indexSingleManagedFile(SQLiteDatabase db, File file, String storageLocation) throws IOException {
        String ref = file.getAbsolutePath();
        long size = file.length();
        long mtime = file.lastModified();

        Cursor existing = db.rawQuery(
                "SELECT id, fileSize, modifiedAt, sha256 FROM Songs WHERE storageRef = ?",
                new String[]{ref}
        );
        String existingId = null;
        long oldSize = -1L;
        long oldMtime = -1L;
        String oldHash = null;
        try {
            if (existing.moveToFirst()) {
                existingId = existing.getString(0);
                oldSize = existing.getLong(1);
                oldMtime = existing.getLong(2);
                oldHash = existing.getString(3);
            }
        } finally {
            existing.close();
        }

        if (existingId != null && oldSize == size && oldMtime == mtime && oldHash != null) {
            ContentValues avail = new ContentValues();
            avail.put("isAvailable", 1);
            db.update("Songs", avail, "id = ?", new String[]{existingId});
            return new boolean[]{false, false, false};
        }

        String hash = StorageManagerHelper.sha256File(file);
        String dupId = dbHelper.findSongIdByHash(hash);
        boolean isDup = dupId != null && !dupId.equals(existingId);

        String songId = existingId != null ? existingId : "phone_" + StorageManagerHelper.sha256HexShort(ref);
        String filename = file.getName();
        String fallbackTitle = filename.contains(".") ? filename.substring(0, filename.lastIndexOf('.')) : filename;

        String title = fallbackTitle;
        String artist = "Unknown Artist";
        String album = "Unknown Album";
        String albumArtist = null;
        String genre = null;
        Integer year = null;
        Integer trackNo = null;
        Integer discNo = null;
        String composer = null;
        long durationMs = 0L;
        String artworkRef = null;

        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(file.getAbsolutePath());
            String t = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            if (t != null && !t.trim().isEmpty()) title = t.trim();
            String ar = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            if (ar != null && !ar.trim().isEmpty()) artist = ar.trim();
            String al = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            if (al != null && !al.trim().isEmpty()) album = al.trim();
            String aa = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST);
            if (aa != null && !aa.trim().isEmpty()) albumArtist = aa.trim();
            String g = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE);
            if (g != null && !g.trim().isEmpty()) genre = g.trim();
            String yr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR);
            if (yr != null && yr.trim().length() >= 4) {
                try { year = Integer.parseInt(yr.trim().substring(0, 4)); } catch (NumberFormatException ignored) {}
            }
            String tn = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER);
            if (tn != null) {
                String head = tn.split("/")[0].trim();
                try { trackNo = Integer.parseInt(head); } catch (NumberFormatException ignored) {}
            }
            String dn = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER);
            if (dn != null) {
                String head = dn.split("/")[0].trim();
                try { discNo = Integer.parseInt(head); } catch (NumberFormatException ignored) {}
            }
            String comp = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER);
            if (comp != null && !comp.trim().isEmpty()) composer = comp.trim();
            String dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (dur != null) {
                try { durationMs = Long.parseLong(dur.trim()); } catch (NumberFormatException ignored) {}
            }
            byte[] pic = mmr.getEmbeddedPicture();
            if (pic != null && pic.length > 0) {
                if (!storage.getArtworkDir().exists()) storage.getArtworkDir().mkdirs();
                File artFile = new File(storage.getArtworkDir(), "art_" + StorageManagerHelper.sha256HexShort(songId) + ".jpg");
                if (!artFile.exists()) {
                    FileOutputStream fos = new FileOutputStream(artFile);
                    try { fos.write(pic); } finally { fos.close(); }
                }
                artworkRef = artFile.getAbsolutePath();
            }
        } catch (RuntimeException ignored) {
        } finally {
            try { mmr.release(); } catch (RuntimeException ignored) {}
        }

        // Preserve any existing sidecar lyrics association
        File lrcFile = new File(storage.getLyricsDir(), "track_" + StorageManagerHelper.sha256HexShort(songId) + ".lrc");
        String lyricsRef = lrcFile.exists() ? lrcFile.getAbsolutePath() : null;

        ContentValues cv = new ContentValues();
        cv.put("id", songId);
        cv.put("filename", filename);
        cv.put("title", title);
        cv.put("artist", artist);
        cv.put("album", album);
        if (albumArtist != null) cv.put("albumArtist", albumArtist);
        if (genre != null) cv.put("genre", genre);
        if (year != null) cv.put("year", year);
        if (trackNo != null) cv.put("trackNumber", trackNo);
        if (discNo != null) cv.put("discNumber", discNo);
        if (composer != null) cv.put("composer", composer);
        cv.put("format", formatFor(filename));
        cv.put("mimeType", mimeTypeFor(filename));
        cv.put("durationMs", durationMs);
        cv.put("fileSize", size);
        cv.put("storageLocation", storageLocation);
        cv.put("storageRef", ref);
        cv.put("sha256", hash);
        cv.put("modifiedAt", mtime);
        if (artworkRef != null) cv.put("artworkRef", artworkRef);
        if (lyricsRef != null) cv.put("lyricsRef", lyricsRef);
        cv.put("isAvailable", 1);

        db.beginTransaction();
        try {
            if (existingId == null) {
                cv.put("metadataRevision", 1);
                db.insertWithOnConflict("Songs", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            } else {
                db.update("Songs", cv, "id = ?", new String[]{existingId});
            }

            ContentValues hashCv = new ContentValues();
            hashCv.put("sha256", hash);
            hashCv.put("songId", songId);
            hashCv.put("fileSize", size);
            hashCv.put("updatedAt", System.currentTimeMillis());
            db.insertWithOnConflict("FileHashes", null, hashCv, SQLiteDatabase.CONFLICT_REPLACE);

            ContentValues artistCv = new ContentValues();
            artistCv.put("id", "ar_" + StorageManagerHelper.sha256HexShort(artist.toLowerCase(Locale.US)));
            artistCv.put("name", artist);
            db.insertWithOnConflict("Artists", null, artistCv, SQLiteDatabase.CONFLICT_IGNORE);

            ContentValues albumCv = new ContentValues();
            albumCv.put("id", "al_" + StorageManagerHelper.sha256HexShort((album + "|" + artist).toLowerCase(Locale.US)));
            albumCv.put("title", album);
            albumCv.put("artistName", artist);
            if (year != null) albumCv.put("year", year);
            db.insertWithOnConflict("Albums", null, albumCv, SQLiteDatabase.CONFLICT_IGNORE);

            if (genre != null) {
                ContentValues genreCv = new ContentValues();
                genreCv.put("id", "gn_" + StorageManagerHelper.sha256HexShort(genre.toLowerCase(Locale.US)));
                genreCv.put("name", genre);
                db.insertWithOnConflict("Genres", null, genreCv, SQLiteDatabase.CONFLICT_IGNORE);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return new boolean[]{existingId == null, existingId != null, isDup};
    }

    /**
     * Discovers shared audio via MediaStore and copies new files into VIBRA_MUSIC/Music.
     * NEVER deletes the original source file.
     */
    ImportStats importFromMediaStore() {
        ImportStats stats = new ImportStats();
        if (!storage.getMusicDir().exists()) storage.getMusicDir().mkdirs();
        ContentResolver cr = context.getContentResolver();
        String[] projection = new String[]{
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.IS_MUSIC
        };
        Cursor c = cr.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, null, null, null);
        if (c == null) return stats;
        try {
            String musicCanon = storage.getMusicDir().getCanonicalPath();
            while (c.moveToNext()) {
                String path = c.getString(0);
                String name = c.getString(1);
                long size = c.getLong(2);
                int isMusic = c.getInt(3);
                if (path == null || isMusic == 0) continue;
                File src = new File(path);
                if (!src.isFile() || !isSupportedAudio(src.getName())) continue;
                if (src.getCanonicalPath().startsWith(musicCanon)) continue; // Already managed
                if (!storage.hasSpaceForUpload(size)) {
                    stats.skippedLowSpace++;
                    continue;
                }
                copyIntoManagedMusic(src, name != null ? name : src.getName(), stats);
            }
        } catch (IOException e) {
            stats.errors++;
        } finally {
            c.close();
        }
        return stats;
    }

    /**
     * Copy-imports audio files from a user-selected SAF tree URI into VIBRA_MUSIC/Music.
     * NEVER deletes original files.
     */
    ImportStats importFromSafTree(Uri treeUri) {
        ImportStats stats = new ImportStats();
        if (!storage.getMusicDir().exists()) storage.getMusicDir().mkdirs();
        ContentResolver cr = context.getContentResolver();
        String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
        importSafRecursive(cr, treeUri, rootDocId, stats);
        return stats;
    }

    private void importSafRecursive(ContentResolver cr, Uri treeUri, String parentDocId, ImportStats stats) {
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        Cursor c = cr.query(childrenUri, new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
        }, null, null, null);
        if (c == null) return;
        try {
            while (c.moveToNext()) {
                String docId = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                long size = c.getLong(3);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    importSafRecursive(cr, treeUri, docId, stats);
                } else if (isSupportedAudio(name)) {
                    if (!storage.hasSpaceForUpload(size)) {
                        stats.skippedLowSpace++;
                        continue;
                    }
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                    copyStreamIntoManagedMusic(cr, docUri, name, stats);
                }
            }
        } finally {
            c.close();
        }
    }

    private void copyIntoManagedMusic(File src, String displayName, ImportStats stats) {
        try {
            String srcHash = StorageManagerHelper.sha256File(src);
            if (dbHelper.findSongIdByHash(srcHash) != null) {
                stats.duplicates++;
                return;
            }
            File dest = uniqueDestFile(storage.getMusicDir(), StorageManagerHelper.safeFileComponent(displayName));
            File temp = new File(storage.getTempDir(), "import_" + System.currentTimeMillis() + ".part");
            if (!storage.getTempDir().exists()) storage.getTempDir().mkdirs();
            java.io.FileInputStream in = new java.io.FileInputStream(src);
            FileOutputStream out = new FileOutputStream(temp);
            try {
                byte[] buf = new byte[COPY_BUFFER];
                int read;
                while ((read = in.read(buf)) != -1) out.write(buf, 0, read);
                out.flush();
            } finally {
                in.close();
                out.close();
            }
            if (!temp.renameTo(dest)) {
                temp.delete();
                stats.errors++;
                return;
            }
            indexSingleManagedFile(dbHelper.getWritableDatabase(), dest, "INTERNAL_MANAGED");
            stats.copied++;
        } catch (IOException e) {
            stats.errors++;
        }
    }

    private void copyStreamIntoManagedMusic(ContentResolver cr, Uri srcUri, String displayName, ImportStats stats) {
        File temp = null;
        try {
            if (!storage.getTempDir().exists()) storage.getTempDir().mkdirs();
            temp = new File(storage.getTempDir(), "saf_import_" + System.currentTimeMillis() + ".part");
            InputStream in = cr.openInputStream(srcUri);
            if (in == null) { stats.errors++; return; }
            FileOutputStream out = new FileOutputStream(temp);
            try {
                byte[] buf = new byte[COPY_BUFFER];
                int read;
                while ((read = in.read(buf)) != -1) out.write(buf, 0, read);
                out.flush();
            } finally {
                in.close();
                out.close();
            }
            String hash = StorageManagerHelper.sha256File(temp);
            if (dbHelper.findSongIdByHash(hash) != null) {
                temp.delete();
                stats.duplicates++;
                return;
            }
            File dest = uniqueDestFile(storage.getMusicDir(), StorageManagerHelper.safeFileComponent(displayName));
            if (!temp.renameTo(dest)) {
                temp.delete();
                stats.errors++;
                return;
            }
            indexSingleManagedFile(dbHelper.getWritableDatabase(), dest, "INTERNAL_MANAGED");
            stats.copied++;
        } catch (IOException e) {
            if (temp != null && temp.exists()) temp.delete();
            stats.errors++;
        }
    }

    static File uniqueDestFile(File dir, String baseName) {
        File candidate = new File(dir, baseName);
        if (!candidate.exists()) return candidate;
        int dot = baseName.lastIndexOf('.');
        String stem = dot > 0 ? baseName.substring(0, dot) : baseName;
        String ext = dot > 0 ? baseName.substring(dot) : "";
        for (int i = 1; i < 10_000; i++) {
            File alt = new File(dir, stem + " (" + i + ")" + ext);
            if (!alt.exists()) return alt;
        }
        return new File(dir, stem + "_" + System.currentTimeMillis() + ext);
    }
}
