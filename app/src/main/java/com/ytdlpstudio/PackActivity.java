package com.ytdlpstudio;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** One sticker pack: its stickers, their order, sounds and emoji, and adding it to WhatsApp. */
public final class PackActivity extends Activity {
    static final String EXTRA_PACK = "pack", EXTRA_ADD = "add", EXTRA_URIS = "uris";
    private static final int REQ_WHATSAPP = 61, REQ_SEVERAL = 62, REQ_SOUND = 63, REQ_MIC = 64, REQ_PACK = 66;

    private Stickers.Pack p;
    private TextView title, sub, state;
    private LinearLayout page;
    private Btn send;
    private String target = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        String id = b != null ? b.getString("pack") : getIntent().getStringExtra(EXTRA_PACK);
        if (b != null) target = b.getString("target", "");
        p = Stickers.load(this, id);
        setContentView(build());
        List<Uri> in = b == null ? incoming(getIntent()) : Collections.emptyList();
        if (p != null) {
            Stickers.sweep(this, p);
            fill();
            if (!in.isEmpty()) files(in);
            else if (b == null && getIntent().getBooleanExtra(EXTRA_ADD, false)) page.post(this::addSheet);
        } else if (!in.isEmpty()) {                                // shared from another app: which pack?
            Stickers.Pack u = StickerSheet.usual(this, null);
            if (u == null) {
                try {
                    u = Stickers.create(this, "");
                } catch (IOException e) {
                    finish();
                    return;
                }
            }
            p = u;
            fill();
            files(in);
        } else finish();
    }

    /** Another pack, or more pictures shared from another app, while this page is already open. */
    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        String id = i.getStringExtra(EXTRA_PACK);
        Stickers.Pack n = id == null ? null : Stickers.load(this, id);
        if (n != null) p = n;
        if (p == null) return;
        fill();
        List<Uri> in = incoming(i);
        if (!in.isEmpty()) files(in);
        else if (i.getBooleanExtra(EXTRA_ADD, false)) page.post(this::addSheet);
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        if (p != null) b.putString("pack", p.id);
        b.putString("target", target);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (p == null) return;
        Stickers.Pack n = Stickers.load(this, p.id);                 // the editor may have added one
        if (n == null) {
            finish();
            return;
        }
        if (n.version != p.version) {
            p = n;
            fill();
        }
        status();
    }

    @Override
    protected void onPause() {
        super.onPause();
        StickerSheet.hush();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        setContentView(build());
        if (p != null) fill();
    }

    private static List<Uri> incoming(Intent i) {
        List<Uri> l = new ArrayList<>();
        ArrayList<String> s = i.getStringArrayListExtra(EXTRA_URIS);
        if (s != null) for (String u : s) l.add(Uri.parse(u));
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) l.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            ArrayList<Uri> m = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (m != null) l.addAll(m);
        }
        return l;
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    // ───────────────────────────────────────────── the page
    private View build() {
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        LinearLayout top = Ui.row(this);
        top.setPadding(dp(6), dp(6), dp(8), dp(6));
        View back = Ui.iconButton(this, R.drawable.ic_chevron_left, "Back");
        back.setOnClickListener(v -> finish());
        top.addView(back);
        LinearLayout t = Ui.column(this);
        title = Ui.text(this, "", 19, Ui.FG, true);
        Form.ellipsize(title, 1);
        sub = Ui.text(this, "", 13, Ui.MUTED, false);
        sub.setPadding(0, dp(3), 0, 0);
        t.addView(title);
        t.addView(sub);
        t.setOnClickListener(v -> rename());
        top.addView(t, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 6, 0, 8, 0));
        View more = Ui.iconButton(this, R.drawable.ic_ellipsis_vertical, "Pack options");
        more.setOnClickListener(v -> menu());
        top.addView(more);
        root.addView(top);
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        page = Ui.column(this);
        page.setPadding(dp(16), dp(8), dp(16), dp(24));
        s.addView(page);
        root.addView(s, Ui.lp(Ui.MATCH, 0, 1));
        LinearLayout low = Ui.column(this);
        low.setBackgroundColor(Ui.SURFACE);
        low.setPadding(dp(16), dp(12), dp(16), dp(14));
        state = Ui.text(this, "", 13.5f, Ui.MUTED, false);
        state.setLineSpacing(0, 1.25f);
        low.addView(state, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 2, 0, 2, 10));
        LinearLayout r = Ui.row(this);
        Btn add = new Btn(this, "Add sticker", R.drawable.ic_plus, Btn.TONAL);
        add.setOnClickListener(v -> addSheet());
        r.addView(add, Ui.margins(Ui.lp(0, dp(50), 1), this, 0, 0, 10, 0));
        send = new Btn(this, "Add to WhatsApp", 0, Btn.PRIMARY);
        send.setOnClickListener(v -> toWhatsApp());
        r.addView(send, Ui.lp(0, dp(50), 1.25f));
        low.addView(r);
        root.addView(low);
        return root;
    }

    private void fill() {
        title.setText(p.name);
        long b = 0;
        for (Stickers.Sticker s : p.stickers) b += s.bytes;
        int n = p.stickers.size();
        sub.setText(n == 0 ? "Empty" : n + (n == 1 ? " sticker, " : " stickers, ") + (p.moves() ? "moving, " : "") + Fmt.size(b));
        page.removeAllViews();
        if (n == 0) {
            LinearLayout e = Ui.empty(this, R.drawable.ic_sticker, "No stickers yet", "Make them from photos, videos, GIFs or words. Videos can keep their sound.");
            Btn add = new Btn(this, "Make the first one", R.drawable.ic_plus, Btn.PRIMARY);
            add.setOnClickListener(v -> addSheet());
            e.addView(add, Ui.margins(Ui.lp(Ui.WRAP, dp(50)), this, 0, 22, 0, 0));
            page.addView(e, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 60, 0, 0));
        } else {
            page.addView(new StickerGrid(this, p, this::open, (from, to) -> {
                p.stickers.add(to, p.stickers.remove(from));
                Stickers.saved(this, p);
                fill();
            }), Ui.lp(Ui.MATCH, Ui.WRAP));
            if (n > 1) {
                TextView h = Ui.text(this, "Tap a sticker to change it. Hold and drag to change the order.", 13, Ui.DIM, false);
                h.setGravity(Gravity.CENTER);
                page.addView(h, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 10, 18, 10, 0));
            }
        }
        status();
    }

    /** What's between this pack and WhatsApp. */
    private void status() {
        Stickers.Pack q = p;
        new Thread(() -> {                                          // reads every sticker and asks WhatsApp
            String bad = Stickers.problem(this, q);
            List<String> apps = WhatsApp.installed(this);
            int has = 0;
            for (String a : apps) if (WhatsApp.has(this, a, q.id)) has++;
            int n = has, version = q.version;
            runOnUiThread(() -> {
                if (!isDestroyed() && p == q && p.version == version) status(bad, apps, n);
            });
        }, "pack check").start();
    }

    private void status(String bad, List<String> apps, int has) {
        boolean all = has > 0 && has == apps.size();
        if (bad != null) state.setText(bad);
        else if (apps.isEmpty()) state.setText("WhatsApp isn't installed on this phone. You can still save the pack as a file.");
        else if (all) state.setText("In WhatsApp. Changes you make here show up there after a moment.");
        else if (p.sounds() && !soundReady(apps)) state.setText("Your WhatsApp (" + WhatsApp.version(this, apps.get(0)) + ") is too old for sounds. Update it to " + WhatsApp.SOUND_FROM + " or newer first, or the stickers arrive silent.");
        else state.setText(has > 0 ? "In one WhatsApp. You can add it to the other one too." : "Ready for WhatsApp.");
        state.setTextColor(bad != null ? Ui.ACCENT : Ui.MUTED);
        send.setEnabled(bad == null && !apps.isEmpty() && !all);
        send.setText(all ? "In WhatsApp" : "Add to WhatsApp");
    }

    private boolean soundReady(List<String> apps) {
        for (String a : apps) if (WhatsApp.atLeast(WhatsApp.version(this, a), WhatsApp.SOUND_FROM)) return true;
        return false;
    }

    private void toWhatsApp() {
        List<String> open = new ArrayList<>();
        for (String a : WhatsApp.installed(this)) if (!WhatsApp.has(this, a, p.id)) open.add(a);
        if (open.isEmpty()) return;
        if (open.size() == 1) {
            WhatsApp.add(this, p, REQ_WHATSAPP, open.get(0));
            return;
        }
        String[] n = new String[open.size()];
        for (int i = 0; i < n.length; i++) n[i] = WhatsApp.name(open.get(i));
        Sheet.choose(this, "Add to which one?", n, null, -1, i -> WhatsApp.add(this, p, REQ_WHATSAPP, open.get(i)));
    }

    // ───────────────────────────────────────────── the pack
    private void rename() {
        Sheet.input(this, "Pack name", null, "Name", p.name, Sheet.TEXT, "Save", n -> {
            if (n.isEmpty()) return;
            p.name = n.length() > 128 ? n.substring(0, 128) : n;
            Stickers.saved(this, p);
            fill();
        });
    }

    private void menu() {
        Sheet s = new Sheet(this).title(p.name);
        s.item(R.drawable.ic_pencil, "Rename", null, this::rename);
        s.item(R.drawable.ic_user_round, "Author", p.author, () -> Sheet.input(this, "Author", "Shown under the pack's name in WhatsApp.", "Your name", p.author, Sheet.TEXT, "Save", n -> {
            if (n.isEmpty()) return;
            p.author = n.length() > 128 ? n.substring(0, 128) : n;
            getSharedPreferences("stickers", MODE_PRIVATE).edit().putString("author", p.author).apply();
            Stickers.saved(this, p);
            fill();
        }));
        if (!p.stickers.isEmpty()) s.item(R.drawable.ic_download, "Save as a file", "To share it, or as a backup", () -> Work.run(this, "Saving the pack", (pr, st) -> {
            StickerFiles.keep(this, StickerFiles.export(this, p));
            return true;
        }, x -> {
        }));
        s.item(R.drawable.ic_trash_2, "Delete pack", p.stickers.isEmpty() ? null : "With all its stickers. Ones you've already sent stay in your chats.", Ui.RED, false, () ->
                Sheet.confirm(this, "Delete " + p.name + "?", "This can't be undone. If you added the pack to WhatsApp, remove it there too.", "Delete", () -> {
                    Stickers.delete(this, p.id);
                    finish();
                }));
        s.show();
    }

    // ───────────────────────────────────────────── new stickers
    private void addSheet() {
        if (p.stickers.size() >= Stickers.MOST) {
            Snack.show(this, "This pack is full. WhatsApp takes 30 stickers per pack.");
            return;
        }
        Sheet s = new Sheet(this).title("New sticker");
        s.item(R.drawable.ic_images, "Photos, videos or GIFs", "One or several, made right away", () -> pick(REQ_SEVERAL, true, "image/*", "video/*"));
        s.item(R.drawable.ic_clapperboard, "Video in the editor", "Cut it, add words, effects and sound first", () -> studio("video", false));
        s.item(R.drawable.ic_image, "Photo in the editor", "Cut out by hand, combine, draw, add words", () -> studio("photo", false));
        s.item(R.drawable.ic_type, "Just words", null, () -> studio("photo", true));
        s.item(R.drawable.ic_file_archive, "Sticker files or a pack", ".webp, .wastickers or .zip from other apps", () -> pick(REQ_PACK, true, "*/*"));
        s.show();
    }

    private void studio(String kind, boolean words) {
        startActivity(new Intent(this, StudioActivity.class).putExtra(StudioActivity.EXTRA_KIND, kind).putExtra(StudioActivity.EXTRA_STICKER, p.id).putExtra(StudioActivity.EXTRA_WORDS, words));
    }

    @SuppressWarnings("deprecation")
    private void pick(int req, boolean many, String... types) {
        Intent i;
        if (Build.VERSION.SDK_INT >= 33 && types[0].equals("image/*")) {
            i = new Intent(MediaStore.ACTION_PICK_IMAGES);
            if (many) i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 30);
        } else {
            i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(types.length == 1 ? types[0] : "*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many);
            if (types.length > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, types);
        }
        try {
            startActivityForResult(i, req);
        } catch (Exception e) {
            Snack.show(this, "No app on this phone can pick files");
        }
    }

    private static final class Batch {
        int made, bad, over;
        String note = "", why = "";
        Stickers.Sticker last;
    }

    /** Makes one sticker of each file. */
    /** Something added: a file that's made into a sticker as it is, or a video of which only a part is used. */
    private static final class Add {
        Uri uri;
        String name;
        /** Set for videos; only lives until the sticker is made. */
        Project video;
        long start, len;
        boolean sound;
    }

    private void several(List<Uri> l) {
        List<Add> all = new ArrayList<>();
        boolean film = false;
        for (Uri u : l) {
            Add k = new Add();
            k.uri = u;
            k.name = StickerFiles.nameOf(this, u);
            film |= film(k);
            all.add(k);
        }
        if (!film) {
            options(all, null);
            return;
        }
        Work.run(this, "Opening the video", (progress, stop) -> {
            try {
                for (int i = 0; i < all.size(); i++) {
                    Add k = all.get(i);
                    if (!film(k)) continue;
                    int n = i;
                    Project q = new Project();
                    q.id = "tmp" + Project.newId();
                    q.clear = true;
                    k.video = q;
                    try {
                        Projects.Media m = Projects.bring(this, q.id, k.uri, k.name, x -> progress.accept((n + x) / all.size()), stop);
                        if (!m.video) throw new IOException("There's no picture in this file. You can add a sound to a sticker afterwards.");
                        k.sound = m.sound;
                        q.clips.add(Projects.clip(m));
                        k.len = Math.min(q.total(), Stickers.LONGEST_MS * 1000L);
                    } catch (Exporter.Stopped e) {
                        throw e;
                    } catch (Exception e) {
                        if (all.size() == 1) throw e;
                        drop(k);                                          // counted as unreadable later on
                    }
                }
                if (stop.getAsBoolean()) throw new Exporter.Stopped();
            } catch (Exception e) {
                for (Add k : all) drop(k);
                throw e;
            }
            return true;
        }, ok -> ask(all, 0, null));
    }

    private boolean film(Add k) {
        String t = String.valueOf(getContentResolver().getType(k.uri));
        return t.startsWith("video/") || k.name.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(mp4|m4v|mkv|webm|mov|3gp|avi|ts|flv|wmv)");
    }

    private void drop(Add k) {
        if (k.video != null) Projects.delete(this, k.video.id);
        k.video = null;
    }

    /** Which part of each video? With several files, only those that are too long to use whole. */
    private void ask(List<Add> all, int at, Bitmap look) {
        int i = at, asked = 0, count = 0;
        while (i < all.size() && !choice(all, all.get(i))) i++;
        if (i == all.size()) {
            options(all, look);
            return;
        }
        for (int n = 0; n < all.size(); n++) if (choice(all, all.get(n))) {
            count++;
            if (n <= i) asked++;
        }
        int next = i;
        Add k = all.get(i);
        PartDialog.show(this, k.video, (count > 1 ? asked + " of " + count + ": " : "") + k.name, 0, k.len, asked < count ? "Next" : "Use this part", (start, len, first) -> {
            k.start = start;
            k.len = len;
            ask(all, next + 1, all.size() == 1 ? first : null);
        }, () -> {
            for (Add x : all) drop(x);
        });
    }

    private static boolean choice(List<Add> all, Add k) {
        return k.video != null && k.video.total() > (all.size() == 1 ? 600_000 : Stickers.LONGEST_MS * 1000L);
    }

    private void options(List<Add> l, Bitmap look) {
        Stickers.Pack p = this.p;                                    // the page may move on to another pack meanwhile
        boolean moves = false, sound = false;
        for (Add k : l) {
            moves |= k.video != null || !String.valueOf(getContentResolver().getType(k.uri)).matches("image/(jpe?g|png|hei[cf]|bmp)");
            sound |= k.sound;
        }
        StickerSheet.options(this, l.size() == 1 ? "New sticker" : l.size() + " new stickers", look, moves, sound, p, true, Collections.singletonList("🙂"), (o, emoji, pack) ->
                Work.told(this, l.size() == 1 ? "Making the sticker" : "Making " + l.size() + " stickers", (progress, stop, say) -> {
                    try {
                        Batch b = new Batch();
                        for (int i = 0; i < l.size(); i++) {
                            if (p.stickers.size() >= Stickers.MOST) {
                                b.over = l.size() - i;
                                break;
                            }
                            int n = i;
                            try {
                                Add k = l.get(i);
                                java.util.function.DoubleConsumer part = x -> progress.accept((n + x) / l.size());
                                Consumer<String> what = x -> say.accept(l.size() == 1 ? x : "Sticker " + (n + 1) + " of " + l.size() + ". " + x);
                                StickerMaker.Made m = k.video != null ? StickerMaker.of(this, k.video, k.start, k.len, o, part, stop, what) : StickerMaker.from(this, k.uri, k.name, o, part, stop, what);
                                Stickers.Sticker s = new Stickers.Sticker();
                                s.moves = m.moves;
                                s.ms = m.ms;
                                s.emoji.clear();
                                s.emoji.addAll(emoji);
                                b.last = Stickers.add(this, p, s, m.webp, m.sound);
                                b.made++;
                                if (!m.note.isEmpty()) b.note = m.note;
                            } catch (Exporter.Stopped e) {
                                throw e;
                            } catch (Exception e) {
                                b.bad++;
                                b.why = String.valueOf(e.getMessage());
                            }
                        }
                        if (b.made == 0) throw new IOException(b.why);
                        return b;
                    } finally {
                        for (Add k : l) drop(k);
                    }
                }, b -> {
                    fill();
                    if (b.made == 1 && l.size() == 1) StickerSheet.made(this, p, b.last, b.note, () -> {
                    }, null);
                    else Snack.show(this, b.made + (b.made == 1 ? " sticker" : " stickers") + " added" + (b.bad > 0 ? ", " + b.bad + " couldn't be read" : "") + (b.over > 0 ? ". The pack is full, so " + b.over + " were left out." : ""));
                })).onCancel(() -> {
            for (Add k : l) drop(k);
        });
    }

    private void files(List<Uri> l) {
        List<Uri> loose = new ArrayList<>(), packs = new ArrayList<>();
        for (Uri u : l) {
            String n = StickerFiles.nameOf(this, u).toLowerCase(java.util.Locale.ROOT);
            if (n.endsWith(".zip") || n.endsWith(".wastickers") || n.endsWith(".wasticker")) packs.add(u);
            else loose.add(u);
        }
        if (packs.isEmpty()) {
            several(loose);
            return;
        }
        importPacks(this, packs, made -> startActivity(new Intent(this, PackActivity.class).putExtra(EXTRA_PACK, made.get(0).id)));
    }

    static void importPacks(Activity a, List<Uri> l, java.util.function.Consumer<List<Stickers.Pack>> done) {
        Work.told(a, "Opening the pack", (progress, stop, say) -> {
            List<Stickers.Pack> r = new ArrayList<>();
            for (int i = 0; i < l.size(); i++) {
                int n = i;
                r.addAll(StickerFiles.bring(a, l.get(i), StickerFiles.nameOf(a, l.get(i)), x -> progress.accept((n + x) / l.size()), stop, say));
            }
            return r;
        }, done);
    }

    // ───────────────────────────────────────────── one sticker
    private void open(String id) {
        Stickers.Sticker k = p.sticker(id);
        if (k == null) return;
        Sheet s = new Sheet(this);
        StickerView v = new StickerView(this);
        v.show(Stickers.file(this, p, k), Stickers.SIDE);
        s.add(StickerSheet.stage(this, v, k.sound.isEmpty() ? null : Stickers.sound(this, p, k)));
        TextView t = Ui.text(this, StickerSheet.about(k), 13.5f, Ui.MUTED, false);
        t.setGravity(Gravity.CENTER);
        s.add(t);
        s.item(R.drawable.ic_smile, "Emoji", android.text.TextUtils.join(" ", k.emoji), () -> StickerSheet.emoji(this, k.emoji, () -> Stickers.saved(this, p)));
        s.item(R.drawable.ic_volume_2, k.sound.isEmpty() ? "Add a sound" : "Change the sound", k.sound.isEmpty() ? "Plays when someone taps it" : null, () -> soundSheet(k));
        s.item(R.drawable.ic_accessibility, "Description", k.text.isEmpty() ? "Read aloud to people who can't see it" : k.text, () -> Sheet.input(this, "Description", "Read aloud to people who can't see the sticker.", "A cat waving hello", k.text, Sheet.TEXT, "Save", n -> {
            k.text = n;
            Stickers.saved(this, p);
        }));
        if (!k.project.isEmpty() && new File(Projects.dir(this, k.project), "project.json").isFile())
            s.item(R.drawable.ic_scissors, "Edit again", "Opens the project it was made from", () -> startActivity(new Intent(this, StudioActivity.class).putExtra(StudioActivity.EXTRA_PROJECT, k.project).putExtra(StudioActivity.EXTRA_STICKER, p.id).putExtra(StudioActivity.EXTRA_REPLACE, k.id)));
        if (k != p.face()) s.item(R.drawable.ic_star, "Use as the pack's picture", null, () -> {
            p.icon = k.id;
            Stickers.saved(this, p);
            fill();
        });
        s.item(R.drawable.ic_folder_input, "Move or copy to another pack", null, () -> elsewhere(k));
        s.item(R.drawable.ic_download, "Save to phone", null, () -> save(k));
        s.item(R.drawable.ic_trash_2, "Delete", null, Ui.RED, false, () -> delete(k));
        s.onCancel(StickerSheet::hush);
        s.show();
    }

    private void save(Stickers.Sticker k) {
        new Thread(() -> {
            File dir = new File(getCacheDir(), "export"), f = new File(dir, StickerFiles.clean(p.name) + " " + (p.stickers.indexOf(k) + 1) + ".webp");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            try {
                Storage.copy(Stickers.file(this, p, k), new java.io.FileOutputStream(f));
                StickerFiles.keep(this, f);
            } catch (IOException e) {
                runOnUiThread(() -> Snack.show(this, "The sticker couldn't be saved. Is the phone full?"));
            }
        }).start();
    }

    private void elsewhere(Stickers.Sticker k) {
        StickerSheet.choosePack(this, "Which pack?", p.id, q -> Sheet.choose(this, q.name, new String[]{"Move it there", "Copy it there"}, null, -1, i -> {
            try {
                Stickers.copy(this, p, k, q);
                if (i == 0) {
                    Stickers.remove(p, k.id);
                    Stickers.save(this, p);
                    fill();
                }
                Snack.show(this, (i == 0 ? "Moved to " : "Copied to ") + q.name);
            } catch (IOException e) {
                Snack.show(this, "That didn't work. Is the phone full?");
            }
        }));
    }

    private void delete(Stickers.Sticker k) {
        int at = p.stickers.indexOf(k);
        String icon = p.icon;
        Stickers.remove(p, k.id);
        if (!Stickers.saved(this, p)) return;
        fill();
        Snack.show(this, "Sticker deleted", "Undo", () -> {             // its files stay until the pack is opened next time
            p.stickers.add(Math.min(at, p.stickers.size()), k);
            p.icon = icon;
            Stickers.saved(this, p);
            fill();
        }, null);
    }

    // ───────────────────────────────────────────── sound
    private void soundSheet(Stickers.Sticker k) {
        target = k.id;
        Sheet s = new Sheet(this).title(k.sound.isEmpty() ? "Add a sound" : "Change the sound");
        s.item(R.drawable.ic_music, "From a song", null, () -> pick(REQ_SOUND, false, "audio/*", "application/ogg"));
        s.item(R.drawable.ic_film, "From a video", null, () -> pick(REQ_SOUND, false, "video/*"));
        s.item(R.drawable.ic_mic, "Record", null, this::record);
        if (!k.sound.isEmpty()) s.item(R.drawable.ic_volume_x, "Remove the sound", null, Ui.RED, false, () -> {
            k.sound = "";
            Stickers.saved(this, p);
            fill();
        });
        s.show();
    }

    private void record() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        MicSheet.show(this, f -> useSound(f, 0, 10, null));
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] what, int[] got) {
        if (req != REQ_MIC) return;
        if (got.length > 0 && got[0] == PackageManager.PERMISSION_GRANTED) record();
        else Snack.show(this, "Recording needs permission to use the microphone");
    }

    /** Copies the file here first, then asks which part. */
    private void soundFrom(Uri u) {
        Stickers.Sticker k = p.sticker(target);
        long like = k != null && k.moves ? k.ms * 1000L : 5_000_000;         // as long as the sticker moves
        Project q = new Project();
        q.id = "tmp" + Project.newId();
        q.kind = "audio";
        Work.run(this, "Opening the sound", (progress, stop) -> {
            try {
                Projects.Media m = Projects.bring(this, q.id, u, StickerFiles.nameOf(this, u), progress, stop);
                if (!m.sound) throw new IOException("There's no sound in this file.");
                Project.Sound s = new Project.Sound();
                s.path = m.path;
                s.name = m.name;
                s.srcDur = s.out = m.dur;
                q.sounds.add(s);
                return m.name;
            } catch (Exception e) {
                Projects.delete(this, q.id);
                throw e;
            }
        }, name -> {
            File f = new File(q.sounds.get(0).path);
            if (q.total() <= 1_000_000) useSound(f, 0, q.total() / 1e6, q.id);
            else PartDialog.show(this, q, name, 0, like, "Use this part", (start, len, x) -> useSound(f, start / 1e6, len / 1e6, q.id), () -> Projects.delete(this, q.id));
        });
    }

    /** project = the working copy the file is in, or null when it's a file of its own. */
    private void useSound(File f, double start, double len, String project) {
        String id = target;
        Work.run(this, "Adding the sound", (progress, stop) -> {
            try {
                return StickerMaker.opus(this, f.getPath(), start, len, stop);
            } finally {
                if (project != null) Projects.delete(this, project);
                else Storage.deleteTree(f);
            }
        }, o -> {
            Stickers.Sticker k = p.sticker(id);
            if (k == null) return;
            String n = "s" + Project.newId() + ".opus";
            try {
                Stickers.move(o, new File(Stickers.dir(this, p.id), n));
                k.sound = n;
                Stickers.save(this, p);
            } catch (IOException e) {
                Snack.show(this, "The sound couldn't be saved. Is the phone full?");
                return;
            }
            fill();
            open(id);
        });
    }

    // ───────────────────────────────────────────── answers from other apps
    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_WHATSAPP) {
            String bad = data == null ? null : data.getStringExtra("validation_error");
            if (bad != null) new Sheet(this).title("WhatsApp refused the pack").message("Its reason: " + bad).show();
            else if (res == RESULT_OK || WhatsApp.has(this, p.id)) Snack.show(this, p.name + " is in WhatsApp. Find it under stickers in any chat.");
            status();
            return;
        }
        if (res != RESULT_OK || data == null) return;
        List<Uri> l = new ArrayList<>();
        ClipData c = data.getClipData();
        if (c != null) for (int i = 0; i < c.getItemCount(); i++) if (c.getItemAt(i).getUri() != null) l.add(c.getItemAt(i).getUri());
        if (l.isEmpty() && data.getData() != null) l.add(data.getData());
        if (l.isEmpty()) return;
        if (req == REQ_SEVERAL) several(l);
        else if (req == REQ_PACK) files(l);
        else if (req == REQ_SOUND) soundFrom(l.get(0));
    }
}
