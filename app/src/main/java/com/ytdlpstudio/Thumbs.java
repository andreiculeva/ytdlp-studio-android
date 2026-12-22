package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.Size;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Artwork for the download list: from the website while downloading, or from the saved file. */
final class Thumbs {
    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b.getByteCount();
        }
    };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    /** What we already tried, so a missing picture isn't requested three times a second. */
    private static final Map<String, String> TRIED = new HashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Thumbs() {
    }

    private static File file(Context c, String id) {
        File d = new File(c.getCacheDir(), "thumbs");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return new File(d, id + ".jpg");
    }

    /** Returns the picture if it's ready; otherwise starts loading and calls ready later. Main thread. */
    static Bitmap get(Context ctx, Job j, Runnable ready) {
        Bitmap b = MEM.get(j.id);
        if (b != null) return b;
        String out = null, mime = "";
        synchronized (j.outputs) {
            for (String[] o : j.outputs) if (o.length > 2 && (o[2].startsWith("video") || o[2].startsWith("audio") || o[2].startsWith("image"))) {
                out = o[1];
                mime = o[2];
                break;
            }
        }
        String source = j.thumbUrl + "|" + out;
        if (source.equals(TRIED.get(j.id))) return null;
        TRIED.put(j.id, source);
        Context app = ctx.getApplicationContext();
        String url = j.thumbUrl, uri = out, type = mime, id = j.id;
        POOL.execute(() -> {
            Bitmap r = null;
            File f = file(app, id);
            if (f.isFile()) r = BitmapFactory.decodeFile(f.getPath());
            if (r == null && url.startsWith("https://")) r = web(url);
            if (r == null && uri != null) r = local(app, Uri.parse(uri), type);
            if (r == null) return;
            if (!f.isFile()) try (FileOutputStream os = new FileOutputStream(f)) {
                r.compress(Bitmap.CompressFormat.JPEG, 85, os);
            } catch (Exception ignored) {
            }
            Bitmap done = r;
            MAIN.post(() -> {
                MEM.put(id, done);
                ready.run();
            });
        });
        return null;
    }

    static void forget(Context c, Job j) {
        //noinspection ResultOfMethodCallIgnored
        file(c, j.id).delete();
        MEM.remove(j.id);
        TRIED.remove(j.id);
    }

    private static Bitmap web(String url) {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(url).openConnection();
            h.setConnectTimeout(8000);
            h.setReadTimeout(8000);
            if (h.getResponseCode() != 200) return null;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try (InputStream in = h.getInputStream()) {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 6_000_000) return null;
                }
            }
            byte[] d = bo.toByteArray();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            o.inJustDecodeBounds = false;
            o.inSampleSize = 1;
            while (o.outWidth / (o.inSampleSize * 2) >= 480) o.inSampleSize *= 2;
            return BitmapFactory.decodeByteArray(d, 0, d.length, o);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    private static Bitmap local(Context c, Uri u, String type) {
        if (Build.VERSION.SDK_INT >= 29 && "content".equals(u.getScheme())) {
            try {
                return c.getContentResolver().loadThumbnail(u, new Size(480, 270), null);
            } catch (Exception ignored) {
                // fall through: folders picked by the person don't always offer thumbnails
            }
        }
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(c, u);
            byte[] pic = r.getEmbeddedPicture();
            Bitmap b = pic != null ? BitmapFactory.decodeByteArray(pic, 0, pic.length) : type.startsWith("video") ? r.getFrameAtTime(1_000_000) : null;
            if (b != null && b.getWidth() > 960) b = Bitmap.createScaledBitmap(b, 480, 480 * b.getHeight() / b.getWidth(), true);
            return b;
        } catch (Exception | OutOfMemoryError e) {
            return null;
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
    }
}
