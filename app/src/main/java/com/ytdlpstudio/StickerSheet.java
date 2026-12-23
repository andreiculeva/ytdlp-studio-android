package com.ytdlpstudio;

import android.app.Activity;
import android.graphics.Bitmap;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Sheets shared by the editor and the Stickers tab: options for a new sticker, its preview, and small choosers. */
final class StickerSheet {
    private static final String[] EMOJI = ("😀 😂 🤣 😊 😍 😘 😎 🤩 🥳 😜 🤪 🤔 🙄 😏 😴 😭 😢 😱 😡 🤯 🥶 🤢 🤡 👻 💀 😈 🙈 🐶 🐱 🐸 👍 👎 👏 🙏 💪 👋 🤝 👌 ✌️ 🤞 🫶 ❤️ 💔 💕 🔥 ✨ 🎉 🎂 🎁 ⭐ 💯 ✅ ❌ ❓ ❗ ☕ 🍺 🍕 🍝 ⚽ 🎮 🎵 🚗 ✈️ 🌞 🌧️ 💤 💸").split(" ");
    private static MediaPlayer playing;

    private StickerSheet() {
    }

    // ───────────────────────────────────────────── preview
    /** A sticker as it looks in a chat; tap the corner to see it on another background. */
    static View stage(Activity a, View sticker, File sound) {
        FrameLayout f = new FrameLayout(a);
        int[] backs = {0xFF0B141A, 0xFFEFEAE2, 0xFF1F7A5C};
        int[] at = {0};
        f.setBackground(Ui.round(a, backs[0], 16));
        int m = Ui.dp(a, 14);
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(Ui.dp(a, 190), Ui.dp(a, 190), Gravity.CENTER);
        l.setMargins(m, m, m, m);
        f.addView(sticker, l);
        ImageView c = Ui.iconButton(a, R.drawable.ic_contrast, "Other background");
        c.setBackground(Ui.ripple(a, 0xB30C0E10, 21));
        c.setOnClickListener(v -> {
            at[0] = (at[0] + 1) % backs.length;
            f.setBackground(Ui.round(a, backs[at[0]], 16));
        });
        FrameLayout.LayoutParams k = new FrameLayout.LayoutParams(Ui.dp(a, 42), Ui.dp(a, 42), Gravity.BOTTOM | Gravity.START);
        k.setMargins(Ui.dp(a, 10), 0, 0, Ui.dp(a, 10));
        f.addView(c, k);
        if (sound != null) {
            ImageView p = Ui.iconButton(a, R.drawable.ic_volume_2, "Play sound");
            p.setBackground(Ui.ripple(a, Ui.ACCENT, 21));
            Ui.setIcon(p, R.drawable.ic_volume_2, Ui.ON_ACCENT);
            p.setOnClickListener(v -> play(a, sound));
            FrameLayout.LayoutParams q = new FrameLayout.LayoutParams(Ui.dp(a, 42), Ui.dp(a, 42), Gravity.BOTTOM | Gravity.END);
            q.setMargins(0, 0, Ui.dp(a, 10), Ui.dp(a, 10));
            f.addView(p, q);
        }
        return f;
    }

    static void play(Activity a, File f) {
        hush();
        MediaPlayer m = new MediaPlayer();
        try {
            m.setDataSource(f.getPath());
            m.prepare();
            m.setOnCompletionListener(x -> hush());
            m.start();
            playing = m;
        } catch (IOException | RuntimeException e) {
            m.release();
            Snack.show(a, "This sound can't be played");
        }
    }

    static void hush() {
        MediaPlayer m = playing;
        playing = null;
        if (m != null) m.release();
    }

    static String about(Stickers.Sticker s) {
        return (s.moves ? Form.fmt(Math.round(s.ms / 100.0) / 10.0, false) + " s, " : "") + Fmt.size(s.bytes) + (s.sound.isEmpty() ? "" : ", with sound");
    }

    // ───────────────────────────────────────────── making one
    interface Go {
        void make(StickerMaker.Options o, long start, long len, List<String> emoji, Stickers.Pack pack);
    }

    /** Last used choices. */
    static StickerMaker.Options remembered(Activity a) {
        android.content.SharedPreferences p = a.getSharedPreferences("stickers", Activity.MODE_PRIVATE);
        StickerMaker.Options o = new StickerMaker.Options();
        o.shape = p.getInt("shape", 0);
        o.outline = p.getBoolean("outline", false);
        o.sound = p.getBoolean("sound", true);
        o.feel = p.getInt("feel", 0);
        return o;
    }

    private static void remember(Activity a, StickerMaker.Options o, Stickers.Pack p) {
        a.getSharedPreferences("stickers", Activity.MODE_PRIVATE).edit().putInt("shape", o.shape).putBoolean("outline", o.outline).putBoolean("sound", o.sound).putInt("feel", o.feel).putString("pack", p.id).apply();
    }

    /** The pack stickers go to unless another one is chosen; may be null. */
    static Stickers.Pack usual(Activity a, String id) {
        Stickers.Pack p = Stickers.load(a, id);
        if (p == null) p = Stickers.load(a, a.getSharedPreferences("stickers", Activity.MODE_PRIVATE).getString("pack", ""));
        if (p != null && p.stickers.size() < Stickers.MOST) return p;
        for (Stickers.Pack q : Stickers.list(a)) if (q.stickers.size() < Stickers.MOST) return q;
        return null;
    }

    /**
     * @param look   a picture to preview with, or null
     * @param total  length to choose from in microseconds; 0 for still pictures; -1 when it varies (several files)
     * @param from   where to start when it's longer than a sticker can be
     * @param pack   the pack to use, or null to let the person choose; fixed when a sticker is being replaced
     */
    static void options(Activity a, String title, Bitmap look, long total, long from, boolean sound, Stickers.Pack pack, boolean fixed, List<String> emoji, Go go) {
        StickerMaker.Options o = remembered(a);
        double all = total / 1e6;
        double[] t = {all > 10 ? Math.min(from / 1e6, all - 1) : 0, Math.min(all, all > 10 ? 6 : 10)};
        List<String> e = new ArrayList<>(emoji);
        Stickers.Pack[] p = {pack};
        Sheet s = new Sheet(a).title(title);
        ImageView v = new ImageView(a);
        Runnable show = () -> {
            if (look != null) v.setImageBitmap(StickerMaker.preview(a, look, o));
        };
        if (look != null) {
            s.add(stage(a, v, null));
            show.run();
        }
        LinearLayout box = Ui.column(a);
        box.addView(Ui.text(a, "Shape", 14, Ui.MUTED, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 20, 4, 20, 8));
        box.addView(Chips.words(a, StickerMaker.SHAPES, o.shape, null, i -> {
            o.shape = i;
            show.run();
        }));
        s.body.addView(box);
        LinearLayout rows = Ui.column(a);
        s.body.addView(rows, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 8, 0, 0));
        Form f = new Form(a, rows, show);
        f.toggle("Cut out the subject", "Keeps the person, animal or thing and makes the rest see-through", () -> o.cut, x -> o.cut = x);
        f.toggle("White edge", "Makes it stand out on any chat background", () -> o.outline, x -> o.outline = x);
        if (sound) f.toggle("Keep the sound", "Plays when someone taps the sticker", () -> o.sound, x -> o.sound = x);
        if (total > 0) {
            if (all > .6) {
                if (all > 1) f.slider("Starts at", 0, Math.max(.1, all - .5), .1, " s", t[0], false, () -> Form.fmt(t[0], false), x -> t[0] = EditEngine.num(x, 0));
                f.slider("Length", .3, Math.min(10, all), .1, " s", t[1], false, () -> Form.fmt(t[1], false), x -> t[1] = EditEngine.num(x, 3));
                f.note("Shorter stickers look sharper: WhatsApp allows only 500 KB.");
            }
        }
        if (total != 0) {
            LinearLayout m = Ui.column(a);
            m.addView(Ui.text(a, "Movement", 14, Ui.MUTED, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 20, 10, 20, 8));
            m.addView(Chips.words(a, new String[]{"Automatic", "Smoother", "Sharper"}, o.feel, null, i -> o.feel = i));
            s.body.addView(m);
        }
        LinearLayout last = Ui.column(a);
        s.body.addView(last, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 10, 0, 0));
        Form g = new Form(a, last, () -> {
        });
        TextView[] em = {null}, pk = {null};
        em[0] = g.action(R.drawable.ic_smile, "Emoji", android.text.TextUtils.join(" ", e), () -> emoji(a, e, () -> em[0].setText(android.text.TextUtils.join(" ", e))))[1];
        if (!fixed) pk[0] = g.action(R.drawable.ic_sticker, "Pack", p[0] == null ? "New pack: My stickers" : p[0].name, () -> choosePack(a, "Which pack?", null, q -> {
            p[0] = q;
            pk[0].setText(q.name);
        }))[1];
        s.button("Make sticker", R.drawable.ic_sparkles, Btn.PRIMARY, () -> {
            try {
                if (p[0] == null) p[0] = Stickers.create(a, "");
            } catch (IOException x) {
                Snack.show(a, "The pack couldn't be saved. Is the phone full?");
                return;
            }
            remember(a, o, p[0]);
            double start = Math.min(t[0], Math.max(0, all - .3));
            go.make(o, Math.round(start * 1e6), Math.round(Math.min(t[1], all - start) * 1e6), e, p[0]);
        });
        s.show();
    }

    /** Shows a sticker that was just made. */
    static void made(Activity a, Stickers.Pack p, Stickers.Sticker k, String note, Runnable open, Runnable done) {
        Sheet s = new Sheet(a).title("Sticker ready");
        StickerView v = new StickerView(a);
        v.show(Stickers.file(a, p, k), Stickers.SIDE);
        File snd = k.sound.isEmpty() ? null : Stickers.sound(a, p, k);
        s.add(stage(a, v, snd));
        int n = p.stickers.size();
        s.message((note.isEmpty() ? "" : note + "\n") + about(k) + "\nIn " + p.name + ", which has " + n + (n == 1 ? " sticker" : " stickers") + (n < Stickers.LEAST ? ". WhatsApp needs at least " + Stickers.LEAST + "." : "."));
        s.button("Open the pack", R.drawable.ic_sticker, Btn.PRIMARY, () -> {
            hush();
            open.run();
        });
        s.button(done == null ? "Done" : "Keep editing", 0, Btn.TONAL, done);
        s.onCancel(() -> {
            hush();
            if (done != null) done.run();
        });
        s.show();
    }

    // ───────────────────────────────────────────── choosers
    /** Up to three; at least one stays. */
    static void emoji(Activity a, List<String> now, Runnable done) {
        Sheet s = new Sheet(a).title("Emoji").message("Up to three. WhatsApp uses them to suggest the sticker while you type.");
        LinearLayout box = Ui.column(a);
        List<TextView> all = new ArrayList<>();
        List<String> names = new ArrayList<>(now);
        for (String e : EMOJI) if (!names.contains(e)) names.add(e);
        Runnable paint = () -> {
            for (TextView t : all) {
                boolean on = now.contains(t.getText().toString());
                t.setBackground(Ui.ripple(a, on ? Ui.ACCENT : 0, 12));
                t.setSelected(on);
            }
        };
        int cols = 7;
        LinearLayout row = null;
        for (int i = 0; i < names.size() || i % cols != 0; i++) {
            if (i % cols == 0) {
                row = Ui.row(a);
                box.addView(row, Ui.lp(Ui.MATCH, Ui.dp(a, 48)));
            }
            if (i >= names.size()) {
                row.addView(new View(a), Ui.lp(0, 1, 1));
                continue;
            }
            String e = names.get(i);
            TextView t = Ui.text(a, e, 25, Ui.FG, false);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(v -> {
                Ui.tick(v);
                if (now.contains(e)) {
                    if (now.size() > 1) now.remove(e);
                } else {
                    if (now.size() == 3) now.remove(0);
                    now.add(e);
                }
                paint.run();
                done.run();
            });
            all.add(t);
            row.addView(t, Ui.lp(0, Ui.MATCH, 1));
        }
        paint.run();
        s.add(box);
        s.button("Done", 0, Btn.PRIMARY, null);
        s.show();
    }

    /** Any pack with room, or a new one. skip = a pack not to offer. */
    static void choosePack(Activity a, String title, String skip, Consumer<Stickers.Pack> pick) {
        Sheet s = new Sheet(a).title(title);
        List<Stickers.Pack> l = Stickers.list(a);
        for (Stickers.Pack p : l) {
            if (p.id.equals(skip)) continue;
            int n = p.stickers.size();
            if (n >= Stickers.MOST) continue;
            s.item(p.moves() ? R.drawable.ic_image_play : R.drawable.ic_sticker, p.name, n == 0 ? "Empty" : n + (n == 1 ? " sticker" : " stickers"), () -> pick.accept(p));
        }
        s.item(R.drawable.ic_plus, "New pack", null, () -> newPack(a, pick));
        s.show();
    }

    static void newPack(Activity a, Consumer<Stickers.Pack> done) {
        if (Stickers.list(a).size() >= Stickers.PACKS) {
            new Sheet(a).title("Ten packs is the limit").message("WhatsApp takes at most 10 packs from one app. Delete a pack or use an existing one, which can hold up to 30 stickers.").show();
            return;
        }
        Sheet.input(a, "New pack", null, "Name", "", Sheet.TEXT, "Create", n -> {
            try {
                done.accept(Stickers.create(a, n));
            } catch (IOException e) {
                Snack.show(a, "The pack couldn't be saved. Is the phone full?");
            }
        });
    }
}
