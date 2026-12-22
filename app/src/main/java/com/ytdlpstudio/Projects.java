package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.system.ErrnoException;
import android.system.Os;

import org.json.JSONException;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/** Saved edits: each has a folder with its settings, a cover picture and copies of the media it uses. */
final class Projects {
    private Projects() {
    }

    static File root(Context c) {
        File f = new File(c.getNoBackupFilesDir(), "projects");
        //noinspection ResultOfMethodCallIgnored
        f.mkdirs();
        return f;
    }

    static File dir(Context c, String id) {
        return new File(root(c), id);
    }

    static File media(Context c, String id) {
        File f = new File(dir(c, id), "media");
        //noinspection ResultOfMethodCallIgnored
        f.mkdirs();
        return f;
    }

    static File cover(Context c, String id) {
        return new File(dir(c, id), "cover.jpg");
    }

    /** Newest first. Damaged ones are skipped, not deleted. */
    static List<Project> list(Context c) {
        List<Project> l = new ArrayList<>();
        File[] kids = root(c).listFiles();
        if (kids != null) for (File f : kids) {
            Project p = load(c, f.getName());
            if (p != null) l.add(p);
        }
        l.sort((a, b) -> Long.compare(b.updated, a.updated));
        return l;
    }

    static Project load(Context c, String id) {
        for (String n : new String[]{"project.json", "project.json.bak"}) {
            File f = new File(dir(c, id), n);
            if (!f.isFile()) continue;
            try (FileInputStream in = new FileInputStream(f)) {
                byte[] b = new byte[(int) f.length()];
                int at = 0, k;
                while (at < b.length && (k = in.read(b, at, b.length - at)) > 0) at += k;
                return settle(c, Project.parse(new String(b, 0, at, StandardCharsets.UTF_8)));
            } catch (IOException | JSONException | RuntimeException ignored) {
                // try the previous save
            }
        }
        return null;
    }

    /** Android can show the same folder under another name (after moving the app, or for another user), so media is found by file name. */
    private static Project settle(Context c, Project p) {
        File m = media(c, p.id);
        for (Project.Clip k : p.clips) k.path = here(m, k.path);
        for (Project.Layer k : p.layers) {
            k.path = here(m, k.path);
            k.orig = here(m, k.orig);
        }
        for (Project.Sound k : p.sounds) k.path = here(m, k.path);
        return p;
    }

    private static String here(File dir, String path) {
        return path.isEmpty() ? path : new File(dir, new File(path).getName()).getAbsolutePath();
    }

    /** How many files the project needs that are gone. */
    static int missing(Project p) {
        Set<String> gone = new HashSet<>();
        for (Project.Clip k : p.clips) if (!new File(k.path).isFile()) gone.add(k.path);
        for (Project.Layer k : p.layers) if (!k.path.isEmpty() && !new File(k.path).isFile()) gone.add(k.path);
        for (Project.Sound k : p.sounds) if (!new File(k.path).isFile()) gone.add(k.path);
        return gone.size();
    }

    static void save(Context c, Project p) throws IOException {
        p.updated = System.currentTimeMillis();
        File d = dir(c, p.id), f = new File(d, "project.json"), t = new File(d, "project.json.tmp"), old = new File(d, "project.json.bak");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        try (FileOutputStream os = new FileOutputStream(t)) {
            os.write(p.json().getBytes(StandardCharsets.UTF_8));
            os.getFD().sync();
        }
        if (f.isFile() && !f.renameTo(old)) throw new IOException("Couldn't save the project");
        if (!t.renameTo(f)) throw new IOException("Couldn't save the project");
    }

    static void delete(Context c, String id) {
        Storage.deleteTree(dir(c, id));
    }

    /** Media nobody refers to any more (after deletes that can no longer be undone). */
    static void sweep(Context c, Project p) {
        Set<String> used = new HashSet<>();
        for (Project.Clip k : p.clips) used.add(new File(k.path).getName());
        for (Project.Layer k : p.layers) {
            used.add(new File(k.path).getName());
            used.add(new File(k.orig).getName());
        }
        for (Project.Sound k : p.sounds) used.add(new File(k.path).getName());
        File[] kids = media(c, p.id).listFiles();
        if (kids != null) for (File f : kids) if (!used.contains(f.getName())) Storage.deleteTree(f);
    }

    static Project duplicate(Context c, Project p) throws IOException {
        Project n = p.copy();
        n.id = Project.newId();
        n.name = p.name + " copy";
        File from = media(c, p.id), to = media(c, n.id);
        File[] kids = from.listFiles();
        if (kids != null) for (File f : kids) {
            File t = new File(to, f.getName());
            try {
                Os.link(f.getAbsolutePath(), t.getAbsolutePath());       // same data, no extra space
            } catch (ErrnoException e) {
                Storage.copy(f, new FileOutputStream(t));
            }
        }
        settle(c, n);
        if (cover(c, p.id).isFile()) Storage.copy(cover(c, p.id), new FileOutputStream(cover(c, n.id)));
        save(c, n);
        return n;
    }

    // ───────────────────────────────────────────── bringing media in
    static final class Media {
        String path = "", name = "";
        boolean video, image, sound;
        int w, h;
        /** Microseconds. */
        long dur;
    }

    /** Copies a file into the project and makes sure the phone can play it. Slow; call off the main thread. */
    static Media bring(Context c, String project, Uri uri, String name, DoubleConsumer progress, BooleanSupplier stop) throws Exception {
        String ext = name.lastIndexOf('.') > 0 ? name.substring(name.lastIndexOf('.')).toLowerCase(Locale.ROOT).replaceAll("[^.a-z0-9]", "") : "";
        String type = String.valueOf(c.getContentResolver().getType(uri));
        File f = new File(media(c, project), Project.newId() + ext);
        try {
            long size = -1;
            try (android.content.res.AssetFileDescriptor d = c.getContentResolver().openAssetFileDescriptor(uri, "r")) {
                if (d != null) size = d.getLength();
            } catch (Exception ignored) {
                // unknown size: just copy
            }
            if (size > 0 && size > f.getParentFile().getUsableSpace() - 100_000_000L)
                throw new IOException("There isn't enough free space on the phone for this file (" + Fmt.size(size) + ").");
            try (InputStream in = c.getContentResolver().openInputStream(uri); OutputStream os = new FileOutputStream(f)) {
                if (in == null) throw new IOException("The file can't be opened.");
                byte[] b = new byte[1 << 18];
                long at = 0;
                int n;
                while ((n = in.read(b)) > 0) {
                    if (stop.getAsBoolean()) throw new Exporter.Stopped();
                    os.write(b, 0, n);
                    at += n;
                    if (size > 0) progress.accept(.5 * at / size);
                }
            }
            Media m = type.startsWith("image/") && !type.equals("image/gif") || ext.matches("\\.(jpe?g|png|webp|heic|heif|bmp|avif)") ? picture(f) : film(c, f, progress, stop);
            m.name = name.lastIndexOf('.') > 0 ? name.substring(0, name.lastIndexOf('.')) : name;
            progress.accept(1);
            return m;
        } catch (Exception e) {
            Storage.deleteTree(f);
            throw e;
        }
    }

    private static Media picture(File f) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        if (o.outWidth <= 0) throw new IOException("This picture can't be read.");
        int s = 1;
        while (Math.max(o.outWidth, o.outHeight) / (s * 2) >= 4000) s *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = s;
        Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
        if (b == null) throw new IOException("This picture can't be read.");
        Matrix m = new Matrix();
        try {
            switch (new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                case 2: m.setScale(-1, 1); break;
                case 3: m.setRotate(180); break;
                case 4: m.setScale(1, -1); break;
                case 5: m.setRotate(90); m.postScale(-1, 1); break;
                case 6: m.setRotate(90); break;
                case 7: m.setRotate(-90); m.postScale(-1, 1); break;
                case 8: m.setRotate(-90); break;
                default:
            }
        } catch (IOException ignored) {
            // no orientation stored
        }
        float k = Math.min(1, 4096f / Math.max(b.getWidth(), b.getHeight()));
        m.postScale(k, k);
        b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        try (OutputStream os = new FileOutputStream(f)) {                         // rewritten upright and at a sensible size
            b.compress(b.hasAlpha() ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 94, os);
        }
        Media r = new Media();
        r.path = f.getAbsolutePath();
        r.image = true;
        r.w = b.getWidth();
        r.h = b.getHeight();
        r.dur = 3 * Project.SEC;
        b.recycle();
        return r;
    }

    private static Media film(Context c, File f, DoubleConsumer progress, BooleanSupplier stop) throws Exception {
        Media m = look(f);
        if (m != null) return m;
        // The phone can't play this file itself: make a copy it can
        EditEngine.MediaInfo i = EditEngine.probe(c, f.getAbsolutePath());
        if (!i.hasVideo && !i.hasAudio) throw new IOException("This isn't a video, picture or song.");
        File t = new File(f.getParentFile(), Project.newId() + (i.hasVideo ? ".mp4" : ".m4a"));
        List<String> a = new ArrayList<>(Arrays.asList("-y", "-hide_banner", "-loglevel", "error", "-progress", "pipe:1", "-nostats", "-i", f.getAbsolutePath()));
        if (i.hasVideo) a.addAll(Arrays.asList("-map", "0:v:0", "-map", "0:a:0?", "-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-pix_fmt", "yuv420p", "-g", "30", "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2"));
        else a.addAll(Arrays.asList("-map", "0:a:0"));
        a.addAll(Arrays.asList("-c:a", "aac", "-b:a", "256k", "-ac", "2", "-movflags", "+faststart", t.getAbsolutePath()));
        String err = EditEngine.run(c, t, a, i.duration, x -> {
            progress.accept(.5 + x / 200);
            if (stop.getAsBoolean()) EditEngine.cancel(t);
        });
        Storage.deleteTree(f);
        if (stop.getAsBoolean()) {
            Storage.deleteTree(t);
            throw new Exporter.Stopped();
        }
        m = err == null ? look(t) : null;
        if (m == null) {
            Storage.deleteTree(t);
            throw new IOException("This file can't be read. It may be damaged or use a format that isn't supported.");
        }
        return m;
    }

    /** What's in a file, or null when the phone can't decode it. */
    static Media look(File f) {
        MediaExtractor e = new MediaExtractor();
        try {
            e.setDataSource(f.getPath());
            MediaCodecList l = new MediaCodecList(MediaCodecList.ALL_CODECS);
            Media m = new Media();
            m.path = f.getAbsolutePath();
            for (int i = 0; i < e.getTrackCount(); i++) {
                MediaFormat t = e.getTrackFormat(i);
                String mime = String.valueOf(t.getString(MediaFormat.KEY_MIME));
                boolean v = mime.startsWith("video/"), a = mime.startsWith("audio/");
                if (!v && !a || v && m.video || a && m.sound) continue;
                MediaFormat ask = new MediaFormat();
                ask.setString(MediaFormat.KEY_MIME, mime);
                if (v) {
                    ask.setInteger(MediaFormat.KEY_WIDTH, t.getInteger(MediaFormat.KEY_WIDTH));
                    ask.setInteger(MediaFormat.KEY_HEIGHT, t.getInteger(MediaFormat.KEY_HEIGHT));
                } else {
                    ask.setInteger(MediaFormat.KEY_SAMPLE_RATE, t.getInteger(MediaFormat.KEY_SAMPLE_RATE));
                    ask.setInteger(MediaFormat.KEY_CHANNEL_COUNT, t.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
                }
                if (l.findDecoderForFormat(ask) == null) return null;
                long d = t.containsKey(MediaFormat.KEY_DURATION) ? t.getLong(MediaFormat.KEY_DURATION) : 0;
                if (v) {
                    int r = t.containsKey(MediaFormat.KEY_ROTATION) ? t.getInteger(MediaFormat.KEY_ROTATION) : 0;
                    boolean side = r % 180 != 0;
                    m.w = t.getInteger(side ? MediaFormat.KEY_HEIGHT : MediaFormat.KEY_WIDTH);
                    m.h = t.getInteger(side ? MediaFormat.KEY_WIDTH : MediaFormat.KEY_HEIGHT);
                    m.video = true;
                    if (d > 0) m.dur = d;                  // the picture decides how long a clip is
                } else {
                    m.sound = true;
                    if (m.dur == 0) m.dur = d;
                }
            }
            return m.dur > 0 && (m.video || m.sound) ? m : null;
        } catch (IOException | RuntimeException x) {
            return null;
        } finally {
            e.release();
        }
    }

    static Project.Clip clip(Media m) {
        Project.Clip k = new Project.Clip();
        k.path = m.path;
        k.name = m.name;
        k.image = m.image;
        k.hasAudio = m.sound;
        k.w = m.w;
        k.h = m.h;
        k.srcDur = m.image ? 600 * Project.SEC : m.dur;
        k.out = m.dur;
        return k;
    }
}
