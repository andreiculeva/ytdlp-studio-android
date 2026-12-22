package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Little pictures and waveforms for the timeline, made in the background and kept in memory. */
final class Strips {
    private final Context c;
    private final Runnable changed;
    private final int size;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService sound = Executors.newSingleThreadExecutor();
    private final Thread worker;
    /** Newest request last; what was asked for most recently is what's on screen. */
    private final LinkedHashMap<String, Object[]> wanted = new LinkedHashMap<>();
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(40 << 20) {
        @Override
        protected int sizeOf(String k, Bitmap b) {
            return b.getByteCount();
        }
    };
    private final Map<String, float[]> peaks = new HashMap<>();
    private final Set<String> asked = new HashSet<>();
    private volatile boolean closed;
    private boolean told;

    Strips(Context c, int size, Runnable changed) {
        this.c = c.getApplicationContext();
        this.size = size;
        this.changed = changed;
        worker = new Thread(this::work, "timeline pictures");
        worker.setPriority(Thread.MIN_PRIORITY + 1);
        worker.start();
    }

    /** The picture nearest to time t, or null while it's being made. */
    Bitmap get(String path, boolean image, long t, long step) {
        long at = image ? 0 : t / step * step + step / 2;
        String k = path + "@" + at;
        Bitmap b = cache.get(k);
        if (b != null) return b;
        synchronized (wanted) {
            wanted.remove(k);
            wanted.put(k, new Object[]{path, image, at});
            while (wanted.size() > 80) wanted.remove(wanted.keySet().iterator().next());
            wanted.notify();
        }
        return image ? null : cache.get(path + "@any");
    }

    float[] wave(String path, long dur) {
        float[] p = peaks.get(path);
        if (p != null || !asked.add(path)) return p;
        int n = (int) Math.max(200, Math.min(8000, dur * 25 / 1_000_000));
        sound.execute(() -> {
            float[] r;
            try {
                r = EditEngine.peaks(c, path, n);
            } catch (Exception e) {
                r = new float[0];
            }
            float[] f = r;
            main.post(() -> {
                peaks.put(path, f);
                if (!closed) changed.run();
            });
        });
        return null;
    }

    private void work() {
        MediaMetadataRetriever r = null;
        String open = "";
        while (!closed) {
            String k;
            Object[] w;
            synchronized (wanted) {
                while (wanted.isEmpty() && !closed) try {
                    wanted.wait(1000);
                } catch (InterruptedException e) {
                    return;
                }
                if (closed) break;
                k = null;
                for (String x : wanted.keySet()) k = x;
                w = wanted.remove(k);
            }
            String path = (String) w[0];
            Bitmap b = null;
            try {
                if ((Boolean) w[1]) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(path, o);
                    o.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, Math.min(o.outWidth, o.outHeight) / size)));
                    o.inJustDecodeBounds = false;
                    b = BitmapFactory.decodeFile(path, o);
                } else {
                    if (!open.equals(path)) {
                        if (r != null) r.release();
                        r = new MediaMetadataRetriever();
                        r.setDataSource(path);
                        open = path;
                    }
                    long t = (Long) w[2];
                    int vw = num(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), vh = num(r, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                    float s = Math.min(1, size * 1.2f / Math.max(1, Math.min(vw, vh)));
                    if (Build.VERSION.SDK_INT >= 27 && vw > 0) b = r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, Math.max(2, (int) (vw * s)), Math.max(2, (int) (vh * s)));
                    else {
                        b = r.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (b != null) b = Bitmap.createScaledBitmap(b, Math.max(2, (int) (b.getWidth() * s)), Math.max(2, (int) (b.getHeight() * s)), true);
                    }
                }
            } catch (Exception | OutOfMemoryError e) {
                open = "";
            }
            if (b == null) b = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);        // don't ask again
            cache.put(k, b);
            if (b.getWidth() > 2 && cache.get(path + "@any") == null) cache.put(path + "@any", b);
            synchronized (this) {
                if (told) continue;
                told = true;
            }
            main.postDelayed(() -> {
                synchronized (this) {
                    told = false;
                }
                if (!closed) changed.run();
            }, 60);
        }
        if (r != null) try {
            r.release();
        } catch (Exception ignored) {
        }
    }

    private static int num(MediaMetadataRetriever r, int key) {
        String s = r.extractMetadata(key);
        try {
            return s == null ? 0 : Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    void close() {
        closed = true;
        sound.shutdownNow();
        synchronized (wanted) {
            wanted.notifyAll();
        }
    }
}
