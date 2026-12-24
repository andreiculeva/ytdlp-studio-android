package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** Turns pictures into a sticker WhatsApp accepts: 512 x 512, WebP, as sharp and smooth as the size limit allows. */
final class StickerMaker {
    static final int WHOLE = 0, FILL = 1, ROUNDED = 2, CIRCLE = 3;
    static final String[] SHAPES = {"Whole picture", "Square", "Rounded", "Circle"};

    static final class Options {
        int shape;
        /** Keep only the person, animal or thing it's about; a white edge around it; keep the sound. */
        boolean cut, outline, sound = true;
        /** 0 automatic, 1 smoother, 2 sharper. */
        int feel;
    }

    static final class Made {
        File webp, sound;
        boolean moves;
        int ms, frames, quality;
        /** Something worth telling, or empty. */
        String note = "";
    }

    private static final int S = Stickers.SIDE;
    private final Context c;
    private final Options o;
    private final DoubleConsumer progress;
    private final BooleanSupplier stop;
    private final Consumer<String> say;

    StickerMaker(Context c, Options o, DoubleConsumer progress, BooleanSupplier stop, Consumer<String> say) {
        this.c = c.getApplicationContext();
        this.o = o;
        this.progress = progress;
        this.stop = stop;
        this.say = say;
    }

    private void check() throws Exporter.Stopped {
        if (stop.getAsBoolean()) throw new Exporter.Stopped();
    }

    /** One changed area of the sticker at one moment. */
    private static final class Part {
        int at, x, y, w, h, ms;
    }

    /** Makes the picture part. Slow; not on the main thread. */
    Made make(StickerSource src) throws Exception {
        File dir = new File(c.getCacheDir(), "sticker-" + Project.newId());
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        try {
            return make(src, dir);
        } finally {
            Storage.deleteTree(dir);
        }
    }

    private Made make(StickerSource src, File dir) throws Exception {
        if (dir.getUsableSpace() < src.n * 4_000_000L + 50_000_000L) throw new IOException("There isn't enough free space on the phone to make this sticker.");
        Made m = new Made();
        m.note = src.note;
        // 1. Every picture, cut out if asked, kept on disk. Where is there anything to see?
        int n = src.n, w = 0, h = 0;
        int[] box = null;
        say.accept(o.cut ? "Finding the subject" : n > 1 ? "Reading the pictures" : "Drawing");
        try (RandomAccessFile raw = new RandomAccessFile(new File(dir, "a"), "rw"); Cutter.Many cut = o.cut ? Cutter.Many.open(c, say, stop) : null) {
            FileChannel ch = raw.getChannel();
            if (o.cut && cut == null) m.note = "This phone lacks the Google services that recognise subjects, so only a plain background was removed.";
            int[] px = null;
            ByteBuffer buf = null;
            boolean found = !o.cut || cut == null;
            for (int i = 0; i < n; i++) {
                check();
                Bitmap b = src.at(i);
                if (b.getWidth() > 720 && n > 1 || b.getWidth() > 1280 || b.getHeight() > 720 && n > 1 || b.getHeight() > 1280) {
                    float k = (n > 1 ? 720f : 1280f) / Math.max(b.getWidth(), b.getHeight());
                    b = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
                }
                if (px == null) {
                    w = b.getWidth();
                    h = b.getHeight();
                    px = new int[w * h];
                    buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
                }
                b.getPixels(px, 0, w, 0, 0, w, h);
                if (o.cut) {
                    if (cut != null) {
                        float[] k = cut.mask(b);
                        if (k != null) {
                            found = true;
                            for (int p = 0; p < px.length; p++) px[p] = fade(px[p], Math.max(0, Math.min(1, (k[p] - .25f) / .5f)));
                        }
                    } else {
                        byte[] bg = Mask.similar(px, w, h, -1, -1, .28f);
                        Mask.smooth(bg, w, h);
                        for (int p = 0; p < px.length; p++) px[p] = fade(px[p], 1 - (bg[p] & 255) / 255f);
                    }
                }
                box = grow(box, px, w, h);
                buf.clear();
                buf.asIntBuffer().put(px);
                write(ch, buf, (long) i * w * h * 4);
                b.recycle();
                progress.accept((n > 1 ? .45 : .6) * (i + 1) / n);
            }
            if (!found) m.note = "No clear subject was found, so the whole picture was kept.";
            if (box == null) throw new IOException("There is nothing to see in this sticker. Is everything see-through or hidden?");

            // 2. The finished look, at 512 x 512
            say.accept("Drawing");
            try (RandomAccessFile fin = new RandomAccessFile(new File(dir, "b"), "rw")) {
                FileChannel out = fin.getChannel();
                Look look = new Look(box, w, h);
                Bitmap from = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), to = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
                int[] q = new int[S * S];
                ByteBuffer big = ByteBuffer.allocateDirect(S * S * 4).order(ByteOrder.nativeOrder());
                for (int i = 0; i < n; i++) {
                    check();
                    read(ch, buf, (long) i * w * h * 4);
                    buf.asIntBuffer().get(px);
                    from.setPixels(px, 0, w, 0, 0, w, h);
                    look.draw(from, to);
                    to.getPixels(q, 0, S, 0, 0, S, S);
                    big.clear();
                    big.asIntBuffer().put(q);
                    write(out, big, (long) i * S * S * 4);
                    if (n > 1) progress.accept(.45 + .1 * (i + 1) / n);
                }
                // 3. As good as fits
                say.accept("Shrinking it to WhatsApp's size");
                m.webp = new File(c.getCacheDir(), Project.newId() + ".webp");
                List<Part> parts = parts(out, src, 1);
                if (parts.size() < 2) still(out, m);
                else moving(out, src, parts, m);
            }
        }
        progress.accept(1);
        return m;
    }

    private static int fade(int p, float k) {
        return Math.round((p >>> 24) * k) << 24 | p & 0xFFFFFF;
    }

    private static int[] grow(int[] box, int[] px, int w, int h) {
        int l = w, t = h, r = 0, b = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (px[y * w + x] >>> 24 > 12) {
            if (x < l) l = x;
            if (x >= r) r = x + 1;
            if (y < t) t = y;
            b = y + 1;
        }
        if (r <= l) return box;
        return box == null ? new int[]{l, t, r, b} : new int[]{Math.min(l, box[0]), Math.min(t, box[1]), Math.max(r, box[2]), Math.max(b, box[3])};
    }

    private static void write(FileChannel c, ByteBuffer b, long at) throws IOException {
        b.position(0).limit(b.capacity());
        while (b.hasRemaining()) at += c.write(b, at);
    }

    private static void read(FileChannel c, ByteBuffer b, long at) throws IOException {
        b.clear();
        while (b.hasRemaining()) {
            int k = c.read(b, at);
            if (k < 0) throw new IOException("A working file is damaged");
            at += k;
        }
        b.rewind();
    }

    /** Fits, shapes and outlines each picture the same way. */
    private final class Look {
        private final RectF src, dst;
        private final Path shape = new Path();
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG), mask = new Paint(Paint.ANTI_ALIAS_FLAG), white = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Bitmap one = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);

        Look(int[] b, int w, int h) {
            boolean full = o.shape == FILL || o.shape == CIRCLE, cutOut = b[0] > 0 || b[1] > 0 || b[2] < w || b[3] < h;
            float pad = o.outline ? 16 : cutOut && !full ? 8 : 0, room = S - 2 * pad, bw = b[2] - b[0], bh = b[3] - b[1];
            float k = full ? Math.max(room / bw, room / bh) : Math.min(room / bw, room / bh), dw = bw * k, dh = bh * k;
            src = new RectF(b[0], b[1], b[2], b[3]);
            dst = new RectF((S - dw) / 2, (S - dh) / 2, (S + dw) / 2, (S + dh) / 2);
            if (o.shape == CIRCLE) shape.addCircle(S / 2f, S / 2f, room / 2, Path.Direction.CW);
            else if (o.shape == ROUNDED) shape.addRoundRect(dst, 56, 56, Path.Direction.CW);
            else shape.addRect(pad, pad, S - pad, S - pad, Path.Direction.CW);
            mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            white.setColor(0xFFFFFFFF);
        }

        void draw(Bitmap from, Bitmap to) {
            to.eraseColor(0);
            Canvas c = new Canvas(to);
            android.graphics.Matrix m = new android.graphics.Matrix();
            m.setRectToRect(src, dst, android.graphics.Matrix.ScaleToFit.FILL);
            Bitmap on = o.outline ? one : to;
            if (o.outline) one.eraseColor(0);
            Canvas k = o.outline ? new Canvas(one) : c;
            k.save();
            k.clipRect(dst);
            k.drawBitmap(from, m, p);
            k.restore();
            if (o.shape != WHOLE) {
                Bitmap q = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);        // smooth edges, unlike clipping
                new Canvas(q).drawPath(shape, new Paint(Paint.ANTI_ALIAS_FLAG));
                k.drawBitmap(q, 0, 0, mask);
                q.recycle();
            }
            if (!o.outline) return;
            Bitmap a = on.extractAlpha();
            for (int i = 0; i < 28; i++) c.drawBitmap(a, (float) (8 * Math.cos(i * Math.PI / 14)), (float) (8 * Math.sin(i * Math.PI / 14)), white);
            for (int i = 0; i < 12; i++) c.drawBitmap(a, (float) (4 * Math.cos(i * Math.PI / 6)), (float) (4 * Math.sin(i * Math.PI / 6)), white);
            c.drawBitmap(on, 0, 0, null);
            a.recycle();
        }
    }

    /** How one picture would look, without cutting out the subject. For the options sheet. */
    static Bitmap preview(Context c, Bitmap b, Options o) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int[] box = grow(null, px, w, h);
        Bitmap to = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
        if (box != null) new StickerMaker(c, o, x -> {
        }, () -> false, x -> {
        }).new Look(box, w, h).draw(b, to);
        return to;
    }

    // ───────────────────────────────────────────── packing
    private final ThreadLocal<ByteBuffer> room = new ThreadLocal<ByteBuffer>() {
        @Override
        protected ByteBuffer initialValue() {
            return ByteBuffer.allocateDirect(S * S * 4).order(ByteOrder.nativeOrder());
        }
    };

    private int[] frame(FileChannel f, int i) throws IOException {
        ByteBuffer b = room.get();
        read(f, b, (long) i * S * S * 4);
        int[] q = new int[S * S];
        b.asIntBuffer().get(q);
        return q;
    }

    /** What changes from picture to picture, using one in every step (1.5 = two of three). Pictures that look the same become one longer one. */
    private List<Part> parts(FileChannel f, StickerSource src, double step) throws IOException {
        List<Part> l = new ArrayList<>();
        int[] shown = null;
        for (int j = 0, i; (i = (int) Math.round(j * step)) < src.n; j++) {
            check();
            int ms = 0;
            for (int k = i; k < Math.min(src.n, (int) Math.round((j + 1) * step)); k++) ms += src.ms[k];
            int[] now = frame(f, i), r;
            if (shown == null) {
                shown = now;
                r = new int[]{0, 0, S, S};
            } else r = WebP.changed(now, shown, S, S, 5);
            if (r == null) {
                l.get(l.size() - 1).ms += ms;
                continue;
            }
            Part p = new Part();
            p.at = i;
            p.x = r[0];
            p.y = r[1];
            p.w = r[2];
            p.h = r[3];
            p.ms = ms;
            l.add(p);
        }
        return l;
    }

    @SuppressWarnings("deprecation")
    private static byte[] press(Bitmap b, int q) throws IOException {
        ByteArrayOutputStream os = new ByteArrayOutputStream(16384);
        if (!b.compress(Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP, q, os)) throw new IOException("The phone couldn't compress the sticker.");
        return os.toByteArray();
    }

    private WebP.Frame pack(FileChannel f, Part p, int q) throws IOException {
        int[] px = frame(f, p.at);
        Bitmap b = Bitmap.createBitmap(px, p.y * S + p.x, S, p.w, p.h, Bitmap.Config.ARGB_8888);
        WebP.Frame r = WebP.read(press(b, q)).frames.get(0);
        b.recycle();
        r.x = p.x;
        r.y = p.y;
        r.dur = p.ms;
        return r;
    }

    private void still(FileChannel f, Made m) throws IOException {
        Bitmap b = Bitmap.createBitmap(frame(f, 0), S, S, Bitmap.Config.ARGB_8888);
        int lo = 1, hi = 95;
        byte[] best = null;
        while (lo <= hi) {
            check();
            int q = best == null && hi == 95 ? 95 : (lo + hi) / 2;
            byte[] d = WebP.still(WebP.read(press(b, q)).frames.get(0));
            if (d.length <= Stickers.STILL_BYTES - 1024) {
                best = d;
                m.quality = q;
                lo = q + 1;
            } else hi = q - 1;
        }
        if (best == null) throw new IOException("This picture is too detailed for a sticker. Try a simpler one.");
        m.frames = 1;
        Stickers.write(m.webp, best);
    }

    private void moving(FileChannel f, StickerSource src, List<Part> parts, Made m) throws Exception {
        int limit = Stickers.MOVING_BYTES - 6 * 1024;
        double step = 1;
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
        try {
            double seconds = 0;
            for (int x : src.ms) seconds += x / 1000.0;
            int want = o.feel == 1 ? 10 : o.feel == 2 ? 55 : 32;            // below this quality, fewer pictures look better than worse ones
            int q;
            while (true) {
                q = guess(pool, f, parts, limit);
                boolean few = parts.size() / seconds < 9.5 || parts.size() < 6;
                if (q >= want || few && q >= 8) break;
                step *= 1.12;
                List<Part> less = parts(f, src, step);
                if (less.size() < 2) break;
                parts = less;
            }
            for (int round = 0; ; round++) {
                List<WebP.Frame> l = all(pool, f, parts, q, round);
                byte[] d = WebP.animation(l, S, S);
                if (d.length <= limit) {
                    m.quality = q;
                    m.frames = l.size();
                    m.moves = true;
                    m.ms = 0;
                    for (WebP.Frame k : l) m.ms += k.dur;
                    Stickers.write(m.webp, d);
                    return;
                }
                if (q <= 3) {
                    List<Part> less = parts(f, src, step *= 1.5);
                    if (less.size() < 2 || round > 14) throw new IOException("This is too much movement for WhatsApp's 500 KB. Make it shorter.");
                    parts = less;
                    q = 12;
                } else q = Math.max(2, Math.min(q - 2, (int) (q * Math.pow(limit / (double) d.length, 1.3))));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** The best quality that probably fits, judged by a few pictures. */
    private int guess(ExecutorService pool, FileChannel f, List<Part> parts, int limit) throws Exception {
        List<Part> some = new ArrayList<>();
        int k = Math.min(8, parts.size() - 1);
        for (int i = 0; i < k; i++) some.add(parts.get(1 + i * (parts.size() - 1) / k));
        int lo = 2, hi = 90;
        while (lo < hi) {
            check();
            int q = (lo + hi + 1) / 2;
            long sum = 0;
            List<Future<WebP.Frame>> l = new ArrayList<>();
            for (Part p : some) l.add(pool.submit(() -> pack(f, p, q)));
            for (Future<WebP.Frame> x : l) sum += WebP.cost(get(x));
            long all = WebP.cost(pack(f, parts.get(0), q)) + sum * (parts.size() - 1) / some.size() + 100;
            if (all <= limit * .97) lo = q;
            else hi = q - 1;
        }
        return lo;
    }

    private List<WebP.Frame> all(ExecutorService pool, FileChannel f, List<Part> parts, int q, int round) throws Exception {
        List<Future<WebP.Frame>> l = new ArrayList<>();
        for (Part p : parts) l.add(pool.submit(() -> pack(f, p, q)));
        List<WebP.Frame> r = new ArrayList<>();
        for (Future<WebP.Frame> x : l) {
            check();
            r.add(get(x));
            if (round == 0) progress.accept(.6 + .35 * r.size() / parts.size());
        }
        return r;
    }

    private static <T> T get(Future<T> f) throws Exception {
        try {
            return f.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Exception) throw (Exception) e.getCause();
            if (e.getCause() instanceof OutOfMemoryError) throw (OutOfMemoryError) e.getCause();
            throw e;
        }
    }

    // ───────────────────────────────────────────── from the editor
    /** A sticker of a project: a moment of it, start and len in microseconds. Photos ignore the times. */
    static Made of(Context c, Project p, long start, long len, Options o, DoubleConsumer progress, BooleanSupplier stop, Consumer<String> say) throws Exception {
        boolean photo = p.kind.equals("photo");
        len = photo ? 0 : Math.min(len, Math.min(Stickers.LONGEST_MS * 1000L, p.total() - start));
        if (!photo && len < 100_000) throw new IOException("There's nothing to make a sticker of yet.");
        Made m;
        try (StickerSource.Scene s = new StickerSource.Scene(c, p, start, len, StickerSource.rate(len / 1e6, o.feel), photo ? 1024 : 640, stop)) {
            m = new StickerMaker(c, o, x -> progress.accept(x * .94), stop, say).make(s);
        }
        try {
            if (!photo && o.sound) m.sound = sound(c, p, start, len, stop);
        } catch (Exception e) {
            Storage.deleteTree(m.webp);
            throw e;
        }
        progress.accept(1);
        return m;
    }

    /** The project's sound over a stretch of it, or null when it's silent. */
    private static File sound(Context c, Project p, long start, long len, BooleanSupplier stop) throws IOException {
        Mixer x = new Mixer(AudioReader::openOrNull);
        File wav = new File(c.getCacheDir(), Project.newId() + ".wav");
        try {
            x.set(p);
            if (x.empty()) return null;
            long from = Pcm.frames(start), n = Pcm.frames(len);
            float top = 0;
            float[] b = new float[2048];
            ByteBuffer d = ByteBuffer.allocate((int) (44 + n * 4)).order(ByteOrder.LITTLE_ENDIAN);
            d.put("RIFF".getBytes()).putInt((int) (36 + n * 4)).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 2).putInt(Pcm.RATE).putInt(Pcm.RATE * 4)
                    .putShort((short) 4).putShort((short) 16).put("data".getBytes()).putInt((int) (n * 4));
            for (long at = 0; at < n; at += 1024) {
                if (stop.getAsBoolean()) throw new Exporter.Stopped();
                int k = (int) Math.min(1024, n - at);
                x.mix(from + at, b, k);
                for (int i = 0; i < k * 2; i++) {
                    top = Math.max(top, Math.abs(b[i]));
                    d.putShort((short) Math.round(b[i] * 32767));
                }
            }
            if (top < .004f) return null;
            Stickers.write(wav, d.array());
            return opus(c, wav.getPath(), 0, len / 1e6, stop);
        } finally {
            x.close();
            Storage.deleteTree(wav);
        }
    }

    /** Up to ten seconds of any file's sound, in the form WhatsApp takes: mono Opus, evened out in volume. */
    static File opus(Context c, String path, double start, double len, BooleanSupplier stop) throws IOException {
        File out = new File(c.getCacheDir(), Project.newId() + ".opus");
        len = Math.min(9.9, len);
        Object tag = new Object();
        Thread watch = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                if (stop.getAsBoolean()) EditEngine.cancel(tag);
                try {
                    Thread.sleep(150);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        watch.start();
        String err = EditEngine.run(c, tag, Arrays.asList("-y", "-hide_banner", "-loglevel", "error", "-ss", EditEngine.ff(start), "-t", EditEngine.ff(len), "-i", path, "-vn", "-map", "0:a:0", "-ac", "1",
                "-af", "loudnorm=I=-16:TP=-1.5:LRA=11,aresample=48000:async=1:first_pts=0,atrim=0:" + EditEngine.ff(len), "-c:a", "libopus", "-b:a", "48k", "-map_metadata", "-1", "-map_chapters", "-1", out.getPath()), len, x -> {
        });
        watch.interrupt();
        if (stop.getAsBoolean()) err = "Stopped";
        if (err == null && Stickers.soundProblem(out) != null) err = "The sound couldn't be prepared for WhatsApp.";
        if (err == null) return out;
        Storage.deleteTree(out);
        if (stop.getAsBoolean()) throw new Exporter.Stopped();
        throw new IOException(err);
    }

    // ───────────────────────────────────────────── straight from a file
    /** Any picture, GIF, sticker or video, without opening the editor. Ready-made stickers are taken as they are. */
    static Made from(Context c, android.net.Uri u, String name, Options o, DoubleConsumer progress, BooleanSupplier stop, Consumer<String> say) throws Exception {
        File in = new File(c.getCacheDir(), "in-" + Project.newId());
        String type = String.valueOf(c.getContentResolver().getType(u)), low = name.toLowerCase(java.util.Locale.ROOT);
        try {
            byte[] head = new byte[32];
            try (java.io.InputStream s = c.getContentResolver().openInputStream(u)) {
                if (s == null) throw new IOException("The file can't be opened.");
                int k, got = 0;
                while (got < head.length && (k = s.read(head, got, head.length - got)) > 0) got += k;
            }
            boolean gif = head[0] == 'G' && head[1] == 'I' && head[2] == 'F', webp = WebP.isWebP(head);
            if (gif || webp) {
                try (java.io.InputStream s = c.getContentResolver().openInputStream(u); FileOutputStream os = new FileOutputStream(in)) {
                    byte[] b = new byte[1 << 16];
                    int k;
                    long all = 0;
                    while ((k = s.read(b)) > 0) {
                        if ((all += k) > 60_000_000) throw new IOException("This file is too big for a sticker.");
                        os.write(b, 0, k);
                    }
                }
                byte[] d = Stickers.bytes(in);
                if (webp) {
                    WebP.File w = WebP.read(d);
                    boolean plain = o.shape == WHOLE && !o.cut && !o.outline;
                    if (plain && w.w == Stickers.SIDE && w.h == Stickers.SIDE) {
                        Made m = new Made();
                        m.moves = w.animated && w.frames.size() > 1;
                        m.webp = new File(c.getCacheDir(), Project.newId() + ".webp");
                        Stickers.write(m.webp, m.moves ? WebP.animation(w.frames, w.w, w.h) : WebP.still(w.frames.get(0)));      // extras like the maker's name are dropped
                        m.ms = m.moves ? w.total() : 0;
                        m.frames = w.frames.size();
                        if (Stickers.problem(m.webp, m.moves) == null) return m;
                        Storage.deleteTree(m.webp);
                    }
                    try (StickerSource s = new StickerSource.Moving(d)) {
                        return new StickerMaker(c, o, progress, stop, say).make(s);
                    }
                }
                try (StickerSource s = new StickerSource.Gif(d, o.feel)) {
                    return new StickerMaker(c, o, progress, stop, say).make(s);
                }
            }
        } finally {
            Storage.deleteTree(in);
        }
        Project p = new Project();                                   // only lives while this runs
        p.id = "tmp" + Project.newId();
        try {
            Projects.Media m = Projects.bring(c, p.id, u, name, x -> progress.accept(x * .2), stop);
            if (m.image) try (StickerSource s = new StickerSource.Still(PhotoTools.open(m.path, false))) {
                return new StickerMaker(c, o, x -> progress.accept(.2 + x * .8), stop, say).make(s);
            }
            if (!m.video) throw new IOException("A sticker needs a picture or a video. You can add a sound to a sticker afterwards.");
            p.clear = true;
            p.clips.add(Projects.clip(m));
            return of(c, p, 0, p.total(), o, x -> progress.accept(.2 + x * .8), stop, say);
        } finally {
            Projects.delete(c, p.id);
        }
    }
}
