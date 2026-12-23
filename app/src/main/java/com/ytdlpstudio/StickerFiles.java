package com.ytdlpstudio;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Packs as files: the .wastickers kind other sticker apps use too, with sounds and emoji added for this app. */
final class StickerFiles {
    private StickerFiles() {
    }

    static String nameOf(Context c, Uri u) {
        try (Cursor q = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst() && q.getString(0) != null) return q.getString(0);
        } catch (RuntimeException ignored) {
            // no name to be had
        }
        String s = u.getLastPathSegment();
        return s == null ? "" : s.substring(s.lastIndexOf('/') + 1);
    }

    static String clean(String name) {
        String s = name.replaceAll("[\\\\/:*?\"<>|\\n]", "_").trim();
        return s.isEmpty() ? "Stickers" : s;
    }

    /** One file with the whole pack, in the cache folder. */
    static File export(Context c, Stickers.Pack p) throws IOException {
        File dir = new File(c.getCacheDir(), "export"), f = new File(dir, clean(p.name) + ".wastickers");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            z.setLevel(1);
            put(z, "title.txt", p.name.getBytes(StandardCharsets.UTF_8));
            put(z, "author.txt", p.author.getBytes(StandardCharsets.UTF_8));
            File tray = new File(Stickers.dir(c, p.id), Stickers.tray(p));
            if (tray.isFile()) put(z, "tray.png", Stickers.bytes(tray));
            JSONArray a = new JSONArray();
            for (int i = 0; i < p.stickers.size(); i++) {
                Stickers.Sticker s = p.stickers.get(i);
                String n = String.format(java.util.Locale.US, "%02d", i + 1);
                put(z, n + ".webp", Stickers.bytes(Stickers.file(c, p, s)));
                if (!s.sound.isEmpty()) put(z, n + ".opus", Stickers.bytes(Stickers.sound(c, p, s)));
                a.put(new JSONObject().put("file", n + ".webp").put("text", s.text).put("emoji", new JSONArray(s.emoji)));
            }
            put(z, "stickers.json", new JSONObject().put("stickers", a).toString().getBytes(StandardCharsets.UTF_8));
        } catch (JSONException e) {
            throw new IOException(e);
        }
        return f;
    }

    private static void put(ZipOutputStream z, String name, byte[] d) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(d);
        z.closeEntry();
    }

    /** Saves a copy where downloads go, then offers to open or share it. */
    static void keep(Activity a, File f) throws IOException {
        String[] r = Storage.save(a, f, DownloadManager.get(a).destUri);
        a.runOnUiThread(() -> Snack.show(a, "Saved to " + Storage.label(DownloadManager.get(a).destUri), "Share", () -> share(a, r), null));
    }

    static void share(Activity a, String[] r) {
        a.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, Uri.parse(r[1])).setType(r[2]).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"));
    }

    // ───────────────────────────────────────────── bringing packs in
    /** Reads a pack file into packs of our own. More than 30 stickers are spread over several. */
    static List<Stickers.Pack> bring(Context c, Uri u, String fileName, DoubleConsumer progress, BooleanSupplier stop, Consumer<String> say) throws Exception {
        Map<String, byte[]> pics = new TreeMap<>(), sounds = new TreeMap<>();
        String title = "", author = "";
        JSONObject extra = null;
        long all = 0;
        try (InputStream in = c.getContentResolver().openInputStream(u); ZipInputStream z = new ZipInputStream(in)) {
            ZipEntry e;
            byte[] b = new byte[1 << 16];
            while ((e = z.getNextEntry()) != null) {
                if (stop.getAsBoolean()) throw new Exporter.Stopped();
                String n = new File(e.getName()).getName(), low = n.toLowerCase(java.util.Locale.ROOT);
                boolean pic = low.endsWith(".webp") || low.endsWith(".gif"), snd = low.endsWith(".opus"), words = low.equals("title.txt") || low.equals("author.txt") || low.equals("stickers.json");
                if (e.isDirectory() || !pic && !snd && !words || low.contains("tray")) continue;
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                int k;
                while ((k = z.read(b)) > 0) {
                    if ((all += k) > 150_000_000 || o.size() > 20_000_000) throw new IOException("This file is too big to be a sticker pack.");
                    o.write(b, 0, k);
                }
                if (pic) pics.put(n, o.toByteArray());
                else if (snd) sounds.put(n, o.toByteArray());
                else if (low.equals("title.txt")) title = o.toString("UTF-8").trim();
                else if (low.equals("author.txt")) author = o.toString("UTF-8").trim();
                else extra = new JSONObject(o.toString("UTF-8"));
                if (pics.size() > 120) throw new IOException("This file holds too many stickers.");
            }
        }
        if (pics.isEmpty()) throw new IOException("There are no stickers in this file. Sticker packs usually end in .wastickers or .zip.");
        if (title.isEmpty()) title = fileName.contains(".") ? fileName.substring(0, fileName.lastIndexOf('.')) : fileName;
        if (title.length() > 60) title = title.substring(0, 60);
        int room = Stickers.PACKS - Stickers.list(c).size(), need = (pics.size() + Stickers.MOST - 1) / Stickers.MOST;
        if (need > room) throw new IOException("WhatsApp takes at most 10 packs from one app. Delete a pack first.");
        List<Stickers.Pack> made = new ArrayList<>();
        Stickers.Pack p = null;
        int i = 0, bad = 0;
        try {
            for (Map.Entry<String, byte[]> e : pics.entrySet()) {
                if (stop.getAsBoolean()) throw new Exporter.Stopped();
                say.accept("Sticker " + (i + 1) + " of " + pics.size());
                progress.accept(i++ / (double) pics.size());
                File f = new File(c.getCacheDir(), "in-" + Project.newId());
                Stickers.write(f, e.getValue());
                StickerMaker.Made m;
                try {
                    m = StickerMaker.from(c, Uri.fromFile(f), e.getKey(), new StickerMaker.Options(), x -> {
                    }, stop, x -> {
                    });
                } catch (Exporter.Stopped x) {
                    throw x;
                } catch (Exception x) {
                    bad++;
                    continue;
                } finally {
                    Storage.deleteTree(f);
                }
                if (p == null || p.stickers.size() >= Stickers.MOST) {
                    p = Stickers.create(c, made.isEmpty() ? title : title + " " + (made.size() + 1));
                    if (!author.isEmpty()) p.author = author;
                    made.add(p);
                }
                Stickers.Sticker s = new Stickers.Sticker();
                s.moves = m.moves;
                s.ms = m.ms;
                String stem = e.getKey().substring(0, e.getKey().lastIndexOf('.'));
                File snd = null;
                if (sounds.containsKey(stem + ".opus")) {
                    snd = new File(c.getCacheDir(), Project.newId() + ".opus");
                    Stickers.write(snd, sounds.get(stem + ".opus"));
                    if (Stickers.soundProblem(snd) != null) {
                        Storage.deleteTree(snd);
                        snd = null;
                    }
                }
                describe(s, extra, e.getKey());
                Stickers.add(c, p, s, m.webp, snd);
            }
        } catch (Exception x) {
            for (Stickers.Pack q : made) Stickers.delete(c, q.id);
            throw x;
        }
        if (made.isEmpty()) throw new IOException(bad + " stickers were found, but none could be read.");
        return made;
    }

    private static void describe(Stickers.Sticker s, JSONObject extra, String file) {
        JSONArray a = extra == null ? null : extra.optJSONArray("stickers");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || !file.equals(o.optString("file"))) continue;
            s.text = o.optString("text");
            JSONArray e = o.optJSONArray("emoji");
            List<String> l = new ArrayList<>();
            for (int k = 0; e != null && k < Math.min(3, e.length()); k++) if (!e.optString(k).isEmpty() && e.optString(k).length() < 24) l.add(e.optString(k));
            if (l.isEmpty()) l = Collections.singletonList("🙂");
            s.emoji.clear();
            s.emoji.addAll(l);
        }
    }
}
