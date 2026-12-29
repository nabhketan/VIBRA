package com.vibra.phoneserver;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.StatFs;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Manages VIBRA's three distinct storage areas with NO external SD card dependency:
 *   A. Application-private storage (DB, config, auth tokens, transfer state, backups, logs).
 *   B. Shared internal storage: <shared>/VIBRA_MUSIC/{Music,Lyrics,Artwork,Backups,Temporary}.
 *   C. User-selected SAF folders (handled separately via ContentResolver/DocumentsContract).
 */
final class StorageManagerHelper {

    static final String PREFS_NAME = "vibra_server_prefs";
    static final String KEY_RESERVE_MB = "min_free_reserve_mb";
    static final long DEFAULT_RESERVE_MB = 512L;
    private static final int IO_BUFFER = 64 * 1024;

    private final Context context;
    private final File privateRoot;
    private final File vibraRoot;
    private final File musicDir;
    private final File lyricsDir;
    private final File artworkDir;
    private final File backupsDir;
    private final File tempDir;

    static final class StorageReport {
        long internalTotalBytes;
        long internalFreeBytes;
        long internalUsedBytes;
        long vibraMusicBytes;
        long vibraTempBytes;
        long reserveBytes;
        boolean lowStorage;
    }

    static final class SelfTestResult {
        boolean ok;
        String summary;
        List<String> steps = new ArrayList<String>();
    }

    StorageManagerHelper(Context context) {
        this.context = context.getApplicationContext();
        this.privateRoot = this.context.getFilesDir();
        // Resolved via Android API — never hardcoded "/sdcard"
        File sharedBase = Environment.getExternalStorageDirectory();
        this.vibraRoot = new File(sharedBase, "VIBRA_MUSIC");
        this.musicDir = new File(vibraRoot, "Music");
        this.lyricsDir = new File(vibraRoot, "Lyrics");
        this.artworkDir = new File(vibraRoot, "Artwork");
        this.backupsDir = new File(vibraRoot, "Backups");
        this.tempDir = new File(vibraRoot, "Temporary");
    }

    File getPrivateRoot() { return privateRoot; }
    File getVibraRoot() { return vibraRoot; }
    File getMusicDir() { return musicDir; }
    File getLyricsDir() { return lyricsDir; }
    File getArtworkDir() { return artworkDir; }
    File getBackupsDir() { return backupsDir; }
    File getTempDir() { return tempDir; }

    File getPrivateBackupsDir() {
        File d = new File(privateRoot, "metadata_backups");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    long getReserveBytes() {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long mb = Math.max(64L, prefs.getLong(KEY_RESERVE_MB, DEFAULT_RESERVE_MB));
        return mb * 1024L * 1024L;
    }

    void setReserveMb(long mb) {
        long clamped = Math.max(64L, mb);
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_RESERVE_MB, clamped)
                .apply();
    }

    boolean hasSpaceForUpload(long incomingBytes) {
        StatFs sf = new StatFs(Environment.getExternalStorageDirectory().getAbsolutePath());
        long avail = sf.getAvailableBlocksLong() * sf.getBlockSizeLong();
        return (avail - Math.max(0L, incomingBytes)) >= getReserveBytes();
    }

    StorageReport getStorageReport() {
        StorageReport r = new StorageReport();
        try {
            StatFs sf = new StatFs(Environment.getExternalStorageDirectory().getAbsolutePath());
            r.internalTotalBytes = sf.getBlockCountLong() * sf.getBlockSizeLong();
            r.internalFreeBytes = sf.getAvailableBlocksLong() * sf.getBlockSizeLong();
            r.internalUsedBytes = Math.max(0L, r.internalTotalBytes - r.internalFreeBytes);
        } catch (RuntimeException ignored) {}
        r.vibraMusicBytes = folderSize(musicDir);
        r.vibraTempBytes = folderSize(tempDir);
        r.reserveBytes = getReserveBytes();
        r.lowStorage = r.internalFreeBytes < (r.reserveBytes * 2L);
        return r;
    }

    private long folderSize(File dir) {
        if (dir == null || !dir.exists()) return 0L;
        long total = 0L;
        File[] children = dir.listFiles();
        if (children == null) return 0L;
        for (File f : children) {
            if (f.isFile()) total += f.length();
            else if (f.isDirectory()) total += folderSize(f);
        }
        return total;
    }

    /**
     * Runs the mandatory first-time storage setup & real CRUD verification.
     * Does NOT claim success unless create, write, read, rename, and delete all succeed.
     */
    SelfTestResult initializeAndVerifyStorage() {
        SelfTestResult result = new SelfTestResult();
        File[] dirs = new File[]{vibraRoot, musicDir, lyricsDir, artworkDir, backupsDir, tempDir};
        for (File d : dirs) {
            if (!d.exists() && !d.mkdirs()) {
                result.ok = false;
                result.summary = "Failed to create directory: " + d.getName();
                result.steps.add("FAIL mkdir: " + d.getAbsolutePath());
                return result;
            }
            result.steps.add("OK dir: " + d.getName());
        }
        getPrivateBackupsDir();

        long ts = System.currentTimeMillis();
        File probe = new File(tempDir, "vibra_init_probe_" + ts + ".tmp");
        File renamed = new File(tempDir, "vibra_init_renamed_" + ts + ".tmp");
        byte[] payload = ("VIBRA_INTERNAL_STORAGE_OK_" + ts).getBytes(StandardCharsets.UTF_8);

        try {
            FileOutputStream fos = new FileOutputStream(probe);
            try {
                fos.write(payload);
                fos.flush();
            } finally {
                fos.close();
            }
            result.steps.add("OK create/write probe file");

            byte[] readBack = readSmallFile(probe, 4096);
            if (!Arrays.equals(payload, readBack)) {
                throw new IOException("Read-back bytes did not match written payload");
            }
            result.steps.add("OK read & verify probe file");

            if (!probe.renameTo(renamed) || !renamed.exists()) {
                throw new IOException("renameTo failed on internal storage");
            }
            result.steps.add("OK rename probe file");

            if (!renamed.delete() || renamed.exists()) {
                throw new IOException("delete failed on probe file");
            }
            result.steps.add("OK delete probe file");

            StorageReport rep = getStorageReport();
            result.ok = true;
            result.summary = "Internal storage ready (" + formatMb(rep.internalFreeBytes) + " free / " + formatMb(rep.internalTotalBytes) + " total)";
        } catch (IOException e) {
            if (probe.exists()) probe.delete();
            if (renamed.exists()) renamed.delete();
            result.ok = false;
            result.summary = "Storage verification failed: " + e.getMessage();
            result.steps.add("FAIL: " + e.getMessage());
        }
        return result;
    }

    int cleanupTempFiles(long olderThanMs) {
        int removed = 0;
        if (!tempDir.exists()) return 0;
        long cutoff = System.currentTimeMillis() - olderThanMs;
        File[] files = tempDir.listFiles();
        if (files == null) return 0;
        for (File f : files) {
            if (f.isFile() && f.lastModified() <= cutoff) {
                if (f.delete()) removed++;
            }
        }
        return removed;
    }

    /**
     * Resolves a relative path strictly jailed inside baseDir to prevent path traversal attacks.
     */
    File resolveSafeChild(File baseDir, String relativeName) throws IOException {
        if (relativeName == null || relativeName.trim().isEmpty()) {
            throw new IOException("Empty filename rejected");
        }
        String sanitized = relativeName.replace('\\', '/');
        if (sanitized.startsWith("/") || sanitized.contains("..") || sanitized.contains("\u0000")) {
            throw new IOException("Unsafe path rejected");
        }
        File target = new File(baseDir, sanitized);
        String baseCanon = baseDir.getCanonicalPath();
        String targetCanon = target.getCanonicalPath();
        if (!targetCanon.equals(baseCanon) && !targetCanon.startsWith(baseCanon + File.separator)) {
            throw new IOException("Path escaped managed storage root");
        }
        return target;
    }

    static String safeFileComponent(String input) {
        if (input == null) return "track";
        String cleaned = input.replaceAll("[^A-Za-z0-9._()\\- ]", "_").trim();
        if (cleaned.isEmpty()) return "track";
        return cleaned.length() > 140 ? cleaned.substring(0, 140) : cleaned;
    }

    static String sha256HexShort(String input) {
        return sha256Hex(input.getBytes(StandardCharsets.UTF_8)).substring(0, 24);
    }

    static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(data);
            return bytesToHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    static String sha256File(File file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[IO_BUFFER];
            FileInputStream fis = new FileInputStream(file);
            try {
                int read;
                while ((read = fis.read(buf)) != -1) {
                    md.update(buf, 0, read);
                }
            } finally {
                fis.close();
            }
            return bytesToHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }

    private static byte[] readSmallFile(File file, int maxBytes) throws IOException {
        FileInputStream fis = new FileInputStream(file);
        try {
            byte[] buf = new byte[Math.min(maxBytes, (int) Math.max(0, file.length()))];
            int total = 0;
            int read;
            while (total < buf.length && (read = fis.read(buf, total, buf.length - total)) != -1) {
                total += read;
            }
            return Arrays.copyOf(buf, total);
        } finally {
            fis.close();
        }
    }

    static String formatMb(long bytes) {
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
