package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The sticker packs on this phone. Each has a folder with its pictures, sounds and a list of what's in it. */
final class Stickers {
    /** WhatsApp's rules. */
    static final int LEAST = 3, MOST = 30, PACKS = 10, SIDE = 512, STILL_BYTES = 100 * 1024, MOVING_BYTES = 500 * 1024, SOUND_BYTES = 256 * 1024, LONGEST_MS = 10_000;

    static final class Sticker {
        String id = Project.newId();
        /** File names in the pack's folder. sound may be empty. */
        String file = "", sound = "";
        /** What a screen reader says. */
        String text = "";
        /** The editor project it was made from, if that still exists. */
        String project = "";
        final List<String> emoji = new ArrayList<>(Collections.singletonList("🙂"));
        boolean moves;
        int bytes, ms;
        /** Where in the project it starts, in microseconds. */
        long at;
    }

    static final class Pack {
        String id = "p" + Project.newId(), name = "", author = "";
        /** Goes up with every change, so WhatsApp knows to load the pack again. */
        int version = 1;
        long updated;
        /** The sticker used as the pack's own picture; empty = the first. */
        String icon = "";
        final List<Sticker> stickers = new ArrayList<>();

        /** WhatsApp wants packs that are all still or all moving; one moving sticker makes it a moving pack. */
        boolean moves() {
            for (Sticker s : stickers) if (s.moves) return true;
            return false;
        }

        boolean sounds() {
            for (Sticker s : stickers) if (!s.sound.isEmpty()) return true;
            return false;
        }

        Sticker sticker(String id) {
            for (Sticker s : stickers) if (s.id.equals(id)) return s;
            return null;
        }

        Sticker face() {
            Sticker s = sticker(icon);
            return s != null ? s : stickers.isEmpty() ? null : stickers.get(0);
        }
    }

    private static final Object LOCK = new Object();

    private Stickers() {
    }

    static File root(Context c) {
        File f = new File(c.getNoBackupFilesDir(), "stickers");
        //noinspection ResultOfMethodCallIgnored
        f.mkdirs();
        return f;
    }

    static File dir(Context c, String pack) {
        File f = new File(root(c), pack);
        //noinspection ResultOfMethodCallIgnored
        f.mkdirs();
        return f;
    }

    static File file(Context c, Pack p, Sticker s) {
        return new File(dir(c, p.id), s.file);
    }

    static File sound(Context c, Pack p, Sticker s) {
        return new File(dir(c, p.id), s.sound);
    }

    /** The name WhatsApp gets. Still stickers in a moving pack have a second file that counts as moving. */
    static String shipped(Pack p, Sticker s) {
        return p.moves() && !s.moves ? "m_" + s.file : s.file;
    }

    /** The pack's picture; the name changes with the pack, because WhatsApp keeps old ones. */
    static String tray(Pack p) {
        return "tray_" + p.version + ".png";
    }

    static byte[] bytes(File f) throws IOException {
        byte[] b = new byte[(int) f.length()];
        int at = 0, k;
        try (FileInputStream in = new FileInputStream(f)) {
            while (at < b.length && (k = in.read(b, at, b.length - at)) > 0) at += k;
        }
        return at == b.length ? b : Arrays.copyOf(b, at);
    }

    static void write(File f, byte[] b) throws IOException {
        try (FileOutputStream os = new FileOutputStream(f)) {
            os.write(b);
        }
    }

    // ───────────────────────────────────────────── reading and saving
    static List<Pack> list(Context c) {
        List<Pack> l = new ArrayList<>();
        File[] kids = root(c).listFiles();
        if (kids != null) for (File f : kids) {
            Pack p = load(c, f.getName());
            if (p != null) l.add(p);
        }
        l.sort((a, b) -> Long.compare(b.updated, a.updated));
        return l;
    }

    static Pack load(Context c, String id) {
        if (id == null || !id.matches("[A-Za-z0-9]+")) return null;
        synchronized (LOCK) {
            for (String n : new String[]{"pack.json", "pack.json.bak"}) {
                File f = new File(new File(root(c), id), n);
                if (f.isFile()) try {
                    return parse(new String(bytes(f), StandardCharsets.UTF_8));
                } catch (IOException | JSONException e) {
                    // try the previous save
                }
            }
        }
        return null;
    }

    static Pack parse(String s) throws JSONException {
        JSONObject o = new JSONObject(s);
        Pack p = new Pack();
        p.id = o.getString("id");
        p.name = o.optString("name");
        p.author = o.optString("author");
        p.version = o.optInt("version", 1);
        p.updated = o.optLong("updated");
        p.icon = o.optString("icon");
        JSONArray a = o.optJSONArray("stickers");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject q = a.getJSONObject(i);
            Sticker k = new Sticker();
            k.id = q.getString("id");
            k.file = new File(q.getString("file")).getName();
            k.sound = q.optString("sound").isEmpty() ? "" : new File(q.optString("sound")).getName();
            k.text = q.optString("text");
            k.project = q.optString("project");
            k.moves = q.optBoolean("moves");
            k.bytes = q.optInt("bytes");
            k.ms = q.optInt("ms");
            k.at = q.optLong("at");
            JSONArray e = q.optJSONArray("emoji");
            if (e != null && e.length() > 0) {
                k.emoji.clear();
                for (int j = 0; j < Math.min(3, e.length()); j++) k.emoji.add(e.getString(j));
            }
            p.stickers.add(k);
        }
        return p;
    }

    static String json(Pack p) throws JSONException {
        JSONArray a = new JSONArray();
        for (Sticker s : p.stickers) a.put(new JSONObject().put("id", s.id).put("file", s.file).put("sound", s.sound).put("text", s.text).put("project", s.project).put("moves", s.moves)
                .put("bytes", s.bytes).put("ms", s.ms).put("at", s.at).put("emoji", new JSONArray(s.emoji)));
        return new JSONObject().put("id", p.id).put("name", p.name).put("author", p.author).put("version", p.version).put("updated", p.updated).put("icon", p.icon).put("stickers", a).toString();
    }

    /** Writes the pack and everything WhatsApp needs besides the stickers themselves. */
    static void save(Context c, Pack p) throws IOException {
        synchronized (LOCK) {
            File d = dir(c, p.id);
            Storage.deleteTree(new File(d, tray(p)));
            p.version++;
            p.updated = System.currentTimeMillis();
            if (p.moves()) for (Sticker s : p.stickers) if (!s.moves) {
                File t = new File(d, "m_" + s.file);
                if (!t.isFile()) write(t, WebP.pretendMoving(bytes(new File(d, s.file))));
            }
            Sticker f = p.face();
            Bitmap b = f == null ? null : first(new File(d, f.file));
            if (b != null) try (FileOutputStream os = new FileOutputStream(new File(d, tray(p)))) {
                Bitmap t = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
                new Canvas(t).drawBitmap(b, null, new RectF(0, 0, 96, 96), new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
                t.compress(Bitmap.CompressFormat.PNG, 100, os);
            }
            File j = new File(d, "pack.json"), t = new File(d, "pack.json.tmp"), old = new File(d, "pack.json.bak");
            try {
                write(t, json(p).getBytes(StandardCharsets.UTF_8));
            } catch (JSONException e) {
                throw new IOException(e);
            }
            if (j.isFile() && !j.renameTo(old)) throw new IOException("Couldn't save the pack");
            if (!t.renameTo(j)) throw new IOException("Couldn't save the pack");
        }
        StickerProvider.changed(c, p.id);
    }

    /** Saves, and says so when it can't. */
    static boolean saved(android.app.Activity a, Pack p) {
        try {
            save(a, p);
            return true;
        } catch (IOException e) {
            Snack.show(a, "The pack couldn't be saved. Is the phone full?");
            return false;
        }
    }

    static Pack create(Context c, String name) throws IOException {
        Pack p = new Pack();
        p.name = name.isEmpty() ? "My stickers" : name;
        p.author = author(c);
        save(c, p);
        return p;
    }

    static String author(Context c) {
        return c.getSharedPreferences("stickers", Context.MODE_PRIVATE).getString("author", "yt-dlp Studio");
    }

    static void delete(Context c, String id) {
        synchronized (LOCK) {
            Storage.deleteTree(new File(root(c), id));
        }
        StickerProvider.changed(c, id);
    }

    /** Files no sticker uses any more. */
    static void sweep(Context c, Pack p) {
        Set<String> used = new HashSet<>(Arrays.asList("pack.json", "pack.json.bak", "pack.json.tmp", tray(p)));
        for (Sticker s : p.stickers) {
            used.add(s.file);
            used.add("m_" + s.file);
            if (!s.sound.isEmpty()) used.add(s.sound);
        }
        File[] kids = dir(c, p.id).listFiles();
        if (kids != null) for (File f : kids) if (!used.contains(f.getName())) Storage.deleteTree(f);
    }

    // ───────────────────────────────────────────── stickers
    /** Puts a finished sticker into a pack, moving its files there. */
    static Sticker add(Context c, Pack p, Sticker s, File webp, File sound) throws IOException {
        File d = dir(c, p.id);
        String stamp = Project.newId();                                 // a new name each time: WhatsApp keeps files by name
        s.file = "s" + stamp + ".webp";
        move(webp, new File(d, s.file));
        s.bytes = (int) new File(d, s.file).length();
        if (sound != null) {
            s.sound = "s" + stamp + ".opus";
            move(sound, new File(d, s.sound));
        }
        if (p.sticker(s.id) == null) p.stickers.add(s);
        save(c, p);
        return s;
    }

    static void move(File from, File to) throws IOException {
        if (from.renameTo(to)) return;
        Storage.copy(from, new FileOutputStream(to));
        Storage.deleteTree(from);
    }

    /** A copy with its own files, in another pack. */
    static void copy(Context c, Pack from, Sticker s, Pack to) throws IOException {
        Sticker n = new Sticker();
        n.text = s.text;
        n.project = s.project;
        n.moves = s.moves;
        n.ms = s.ms;
        n.emoji.clear();
        n.emoji.addAll(s.emoji);
        File t = new File(c.getCacheDir(), n.id + ".webp"), q = s.sound.isEmpty() ? null : new File(c.getCacheDir(), n.id + ".opus");
        Storage.copy(file(c, from, s), new FileOutputStream(t));
        if (q != null) Storage.copy(sound(c, from, s), new FileOutputStream(q));
        add(c, to, n, t, q);
    }

    static void remove(Pack p, String id) {
        p.stickers.removeIf(s -> s.id.equals(id));
        if (p.icon.equals(id)) p.icon = "";
    }

    /** The first picture of a sticker, moving or not. */
    static Bitmap first(File f) {
        try {
            byte[] b = WebP.still(WebP.read(bytes(f)).frames.get(0));
            return BitmapFactory.decodeByteArray(b, 0, b.length);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ───────────────────────────────────────────── WhatsApp's rules
    /** Why WhatsApp would refuse the pack, or null when all is well. Mirrors the checks it does itself. */
    static String problem(Context c, Pack p) {
        int n = p.stickers.size();
        if (n < LEAST) return "WhatsApp needs at least " + LEAST + " stickers in a pack. Add " + (LEAST - n) + " more.";
        if (n > MOST) return "WhatsApp takes at most " + MOST + " stickers in a pack. Move " + (n - MOST) + " to another one.";
        if (p.name.trim().isEmpty()) return "The pack needs a name.";
        if (p.author.trim().isEmpty()) return "The pack needs an author.";
        boolean m = p.moves();
        for (int i = 0; i < n; i++) {
            Sticker s = p.stickers.get(i);
            String bad = problem(new File(dir(c, p.id), shipped(p, s)), m);
            if (bad == null && !s.sound.isEmpty()) bad = soundProblem(sound(c, p, s));
            if (bad != null) return "Sticker " + (i + 1) + " " + bad;
        }
        return new File(dir(c, p.id), tray(p)).isFile() ? null : "The pack's picture is missing. Choose another one.";
    }

    static String problem(File f, boolean moving) {
        try {
            if (f.length() > (moving ? MOVING_BYTES : STILL_BYTES)) return "is too big. Make it again to shrink it.";
            WebP.File w = WebP.read(bytes(f));
            if (w.w != SIDE || w.h != SIDE) return "has the wrong size. Make it again.";
            if (moving && w.frames.size() < 2 || !moving && w.animated) return "doesn't fit with the others. Make it again.";
            if (w.total() > LONGEST_MS) return "is longer than 10 seconds. Make it shorter.";
            for (WebP.Frame q : w.frames) if (moving && q.dur < 8) return "has frames that are too short. Make it again.";
            return null;
        } catch (IOException e) {
            return "can't be read. Make it again.";
        }
    }

    static String soundProblem(File f) {
        try {
            if (f.length() > SOUND_BYTES) return "has a sound that is too big. Add it again.";
            int ms = opusMs(bytes(f));
            return ms <= 0 ? "has a sound that can't be read. Add it again." : ms > LONGEST_MS ? "has a sound longer than 10 seconds." : null;
        } catch (IOException e) {
            return "has a sound that can't be read. Add it again.";
        }
    }

    /** Length of an Ogg Opus file in milliseconds, worked out the way WhatsApp does; -1 if it isn't one. */
    static int opusMs(byte[] b) {
        if (b.length < 47 || !at(b, 0, "OggS") || !at(b, 28, "OpusHead")) return -1;
        int skip = b[38] & 255 | (b[39] & 255) << 8;
        for (int i = b.length - 27; i >= 0; i--) if (at(b, i, "OggS")) {
            long g = 0;
            for (int k = 7; k >= 0; k--) g = g << 8 | b[i + 6 + k] & 255;
            return g <= skip ? -1 : (int) ((g - skip) * 1000 / 48000);
        }
        return -1;
    }

    private static boolean at(byte[] b, int i, String s) {
        if (i + s.length() > b.length) return false;
        for (int k = 0; k < s.length(); k++) if (b[i + k] != s.charAt(k)) return false;
        return true;
    }
}
