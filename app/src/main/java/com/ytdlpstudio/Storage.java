package com.ytdlpstudio;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Copies finished files from the private work folder to the folder the user chose. */
final class Storage {
    static final String DEFAULT_SUBDIR = "yt-dlp Studio";

    private Storage() {
    }

    static String mime(String name) {
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (m == null) {
            switch (ext) {
                case "opus":
                case "ogg":
                    return "audio/ogg";
                case "flac":
                    return "audio/flac";
                case "m4a":
                    return "audio/mp4";
                case "mkv":
                    return "video/x-matroska";
                case "srt":
                case "vtt":
                case "ass":
                case "lrc":
                case "description":
                    return "text/plain";
                case "json":
                    return "application/json";
                default:
                    return "application/octet-stream";
            }
        }
        return m;
    }

    /** Human label for the current destination. */
    static String label(String treeUri) {
        if (treeUri == null || treeUri.isEmpty()) return "Download/" + DEFAULT_SUBDIR;
        try {
            String id = DocumentsContract.getTreeDocumentId(Uri.parse(treeUri));
            int c = id.indexOf(':');
            String vol = c >= 0 ? id.substring(0, c) : "";
            String path = c >= 0 ? id.substring(c + 1) : id;
            String root = vol.equals("primary") ? "" : (vol.isEmpty() ? "" : "SD card/");
            return root + (path.isEmpty() ? "(storage root)" : path);
        } catch (Exception e) {
            return treeUri;
        }
    }

    /** Copies src to the destination; returns {displayName, uri, mime}. */
    static String[] save(Context ctx, File src, String treeUri) throws IOException {
        ContentResolver cr = ctx.getContentResolver();
        String name = src.getName();
        String mime = mime(name);
        if (treeUri != null && !treeUri.isEmpty()) {
            Uri tree = Uri.parse(treeUri);
            Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
            Uri doc = DocumentsContract.createDocument(cr, parent, mime, name);
            if (doc == null) throw new IOException("Could not create " + name + " in the chosen folder");
            copy(src, cr.openOutputStream(doc));
            return new String[]{name, doc.toString(), mime};
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + DEFAULT_SUBDIR);
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (u == null) throw new IOException("MediaStore refused " + name);
            try {
                copy(src, cr.openOutputStream(u));
            } catch (IOException e) {
                cr.delete(u, null, null);
                throw e;
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(u, v, null, null);
            return new String[]{name, u.toString(), mime};
        }
        // Android 7–9: plain file in Download/yt-dlp Studio (needs WRITE_EXTERNAL_STORAGE)
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), DEFAULT_SUBDIR);
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
        File out = unique(dir, name);
        copy(src, new java.io.FileOutputStream(out));
        final Uri[] result = {Uri.fromFile(out)};
        CountDownLatch latch = new CountDownLatch(1);
        MediaScannerConnection.scanFile(ctx, new String[]{out.getAbsolutePath()}, new String[]{mime}, (p, uri) -> {
            if (uri != null) result[0] = uri;
            latch.countDown();
        });
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        return new String[]{out.getName(), result[0].toString(), mime};
    }

    private static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; ; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
    }

    static void copy(File src, OutputStream os) throws IOException {
        if (os == null) throw new IOException("No output stream");
        try (InputStream in = new FileInputStream(src); OutputStream out = os) {
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    /** Copies a content:// file (e.g. a picked cookies.txt) into app storage. */
    static File importFile(Context ctx, Uri uri, String targetName) throws IOException {
        File out = new File(ctx.getFilesDir(), targetName);
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             OutputStream os = new java.io.FileOutputStream(out)) {
            if (in == null) throw new IOException("Cannot read file");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
        }
        return out;
    }
}
