package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Movie;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/** Pictures for a sticker, one after another, all the same size. Used on one thread. */
abstract class StickerSource implements Closeable {
    /** How many pictures, and how long each stays, in milliseconds. */
    int n = 1;
    int[] ms = {0};
    /** Something worth telling, or empty. */
    String note = "";

    abstract Bitmap at(int i) throws IOException;

    @Override
    public void close() {
    }

    private static int[] even(int n, long total) {
        int[] r = new int[n];
        long was = 0;
        for (int i = 0; i < n; i++) {
            long t = total * (i + 1) / n;
            r[i] = (int) (t - was);
            was = t;
        }
        return r;
    }

    /** Pictures a second that suit a length: short ones can be smoother. feel: 0 automatic, 1 smoother, 2 sharper. */
    static double rate(double seconds, int feel) {
        double f = seconds <= 2.5 ? 20 : seconds <= 4 ? 15 : seconds <= 6.5 ? 12 : 10;
        return feel == 1 ? Math.min(24, f * 1.5) : feel == 2 ? f * .66 : f;
    }

    // ───────────────────────────────────────────── a project from the editor
    static final class Scene extends StickerSource {
        private final Gl.Egl egl;
        private final Compositor comp;
        private final long start, len;
        private final int w, h;
        private final BooleanSupplier stop;

        /** Times in microseconds; len = 0 makes a single picture. side = longer side in pixels. */
        Scene(Context c, Project p, long start, long len, double fps, int side, BooleanSupplier stop) throws IOException {
            this.start = start;
            this.len = len;
            this.stop = stop;
            double a = p.aspect();
            w = Math.max(2, (int) Math.round(a >= 1 ? side : side * a));
            h = Math.max(2, (int) Math.round(a >= 1 ? side / a : side));
            if (len > 0) {
                n = Math.max(2, (int) Math.round(len / 1e6 * fps));
                ms = even(n, len / 1000);
            }
            TextArt.init(c);
            egl = new Gl.Egl(false);
            Compositor k = null;
            try {
                k = new Compositor(c);
                k.set(p);
            } catch (RuntimeException | IOException e) {
                egl.close();
                throw e;
            }
            comp = k;
        }

        @Override
        Bitmap at(int i) {
            long t = start + (len > 0 ? len * i / n : 0);
            for (int k = 0; k < (i == 0 ? 3 : 1) && !comp.draw(t, w, h, 6000, true, stop) && !stop.getAsBoolean(); k++) android.util.Log.w("Studio", "sticker picture " + i + " wasn't ready");
            return comp.grab();
        }

        @Override
        public void close() {
            comp.close();
            egl.close();
        }
    }

    // ───────────────────────────────────────────── a single picture
    static final class Still extends StickerSource {
        private final Bitmap b;

        Still(Bitmap b) {
            this.b = b;
        }

        @Override
        Bitmap at(int i) {
            return b.copy(Bitmap.Config.ARGB_8888, true);
        }
    }

    // ───────────────────────────────────────────── a GIF, see-through parts included
    @SuppressWarnings("deprecation")
    static final class Gif extends StickerSource {
        private final Movie m;
        private final Bitmap b;
        private int t;
        private int at = -1;

        Gif(byte[] d, int feel) throws IOException {
            m = Movie.decodeByteArray(d, 0, d.length);
            if (m == null || m.width() <= 0) throw new IOException("This GIF can't be read.");
            b = Bitmap.createBitmap(m.width(), m.height(), Bitmap.Config.ARGB_8888);
            int total = Math.min(Stickers.LONGEST_MS, m.duration());
            if (m.duration() > total) note = "The GIF is longer than 10 seconds, so its first 10 were used.";
            if (total > 40) {
                n = Math.max(2, (int) Math.round(total / 1000.0 * rate(total / 1000.0, feel)));
                ms = even(n, total);
            }
        }

        @Override
        Bitmap at(int i) {
            if (i <= at) t = 0;
            for (; at < i && i > 0 && at >= 0; at++) t += ms[at];
            at = i;
            b.eraseColor(0);
            m.setTime(t);
            m.draw(new Canvas(b), 0, 0);
            return b.copy(Bitmap.Config.ARGB_8888, true);
        }
    }

    // ───────────────────────────────────────────── a moving WebP, such as someone else's sticker
    static final class Moving extends StickerSource {
        private final WebP.File f;
        private final Bitmap b;
        private final Canvas c;
        private int at = -1;

        Moving(byte[] d) throws IOException {
            f = WebP.read(d);
            if ((long) f.w * f.h > 4_200_000) throw new IOException("This WebP picture is too big.");
            b = Bitmap.createBitmap(f.w, f.h, Bitmap.Config.ARGB_8888);
            c = new Canvas(b);
            int total = 0;
            n = 0;
            for (WebP.Frame q : f.frames) {
                if (total >= Stickers.LONGEST_MS) break;
                if (q.dur < 20) q.dur = 100;                           // the usual reading of "as fast as possible"
                q.dur = Math.min(q.dur, Stickers.LONGEST_MS - total);
                total += q.dur;
                n++;
            }
            ms = new int[n];
            for (int i = 0; i < n; i++) ms[i] = f.frames.get(i).dur;
        }

        @Override
        Bitmap at(int i) throws IOException {
            if (i <= at) {
                at = -1;
                b.eraseColor(0);
            }
            Paint wipe = new Paint();
            wipe.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            Bitmap r = null;
            while (at < i) {
                if (at >= 0 && f.frames.get(at).clear) {
                    WebP.Frame q = f.frames.get(at);
                    c.drawRect(q.x, q.y, q.x + q.w, q.y + q.h, wipe);
                }
                WebP.Frame q = f.frames.get(++at);
                byte[] d = WebP.still(q);
                Bitmap k = BitmapFactory.decodeByteArray(d, 0, d.length);
                if (k == null) throw new IOException("This WebP picture is damaged.");
                if (!q.blend) c.drawRect(q.x, q.y, q.x + q.w, q.y + q.h, wipe);
                c.drawBitmap(k, q.x, q.y, null);
                k.recycle();
                if (at == i) r = b.copy(Bitmap.Config.ARGB_8888, true);
            }
            return r;
        }
    }
}
