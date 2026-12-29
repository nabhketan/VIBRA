package com.vibra.compattest;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * Pure Android SDK (API 21–24+) Storage Access Framework helper.
 * Avoids androidx.documentfile overhead while supporting full SD card CRUD
 * operations using bounded streaming buffers suitable for 3 GB RAM devices.
 */
final class SafDocumentHelper {

    private static final int BUFFER_SIZE = 8192;

    private SafDocumentHelper() {}

    static Uri getTreeRootDocumentUri(Uri treeUri) {
        String docId = DocumentsContract.getTreeDocumentId(treeUri);
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
    }

    static Uri createTextFile(ContentResolver resolver, Uri treeUri, String displayName) throws IOException {
        Uri parentUri = getTreeRootDocumentUri(treeUri);
        Uri created = DocumentsContract.createDocument(resolver, parentUri, "text/plain", displayName);
        if (created == null) {
            throw new IOException("DocumentsContract.createDocument returned null for " + displayName);
        }
        return created;
    }

    static void writeBytes(ContentResolver resolver, Uri fileUri, byte[] data) throws IOException {
        OutputStream out = resolver.openOutputStream(fileUri, "wt");
        if (out == null) {
            throw new IOException("openOutputStream returned null for " + fileUri);
        }
        try {
            out.write(data);
            out.flush();
        } finally {
            out.close();
        }
    }

    static byte[] readBytesBounded(ContentResolver resolver, Uri fileUri, int maxBytes) throws IOException {
        InputStream in = resolver.openInputStream(fileUri);
        if (in == null) {
            throw new IOException("openInputStream returned null for " + fileUri);
        }
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[BUFFER_SIZE];
            int total = 0;
            int read;
            while ((read = in.read(buf)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException("File exceeded bounded read limit of " + maxBytes + " bytes");
                }
                bos.write(buf, 0, read);
            }
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    static Uri renameFile(ContentResolver resolver, Uri fileUri, String newDisplayName) throws IOException {
        try {
            Uri renamed = DocumentsContract.renameDocument(resolver, fileUri, newDisplayName);
            if (renamed == null) {
                throw new IOException("renameDocument returned null");
            }
            return renamed;
        } catch (RuntimeException e) {
            throw new IOException("renameDocument failed: " + e.getMessage(), e);
        }
    }

    static boolean deleteFile(ContentResolver resolver, Uri fileUri) throws IOException {
        try {
            return DocumentsContract.deleteDocument(resolver, fileUri);
        } catch (RuntimeException e) {
            throw new IOException("deleteDocument failed: " + e.getMessage(), e);
        }
    }

    static boolean childExists(ContentResolver resolver, Uri treeUri, String displayName) {
        String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId);
        String[] projection = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
        };
        Cursor cursor = null;
        try {
            cursor = resolver.query(childrenUri, projection, null, null, null);
            if (cursor == null) return false;
            int nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && displayName.equals(cursor.getString(nameIdx))) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException e) {
            return false;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    static boolean canListChildren(ContentResolver resolver, Uri treeUri, int[] outCount) {
        String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId);
        String[] projection = new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID};
        Cursor cursor = null;
        try {
            cursor = resolver.query(childrenUri, projection, null, null, null);
            if (cursor == null) return false;
            outCount[0] = cursor.getCount();
            return true;
        } catch (RuntimeException e) {
            return false;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    static boolean bytesEqual(byte[] expected, byte[] actual) {
        return Arrays.equals(expected, actual);
    }

    static boolean isDirectoryWritable(ContentResolver resolver, Uri treeUri) {
        Uri rootUri = getTreeRootDocumentUri(treeUri);
        Cursor cursor = null;
        try {
            cursor = resolver.query(
                    rootUri,
                    new String[]{DocumentsContract.Document.COLUMN_FLAGS},
                    null, null, null
            );
            if (cursor != null && cursor.moveToFirst()) {
                int flags = cursor.getInt(0);
                return (flags & DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) != 0;
            }
            return false;
        } catch (RuntimeException e) {
            return false;
        } finally {
            if (cursor != null) cursor.close();
        }
    }
}
