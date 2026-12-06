package com.ytdlpstudio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Convert & edit local files with the bundled FFmpeg: convert, trim, cut, fade, speed, resize, tags, cover. */
public final class EditorActivity extends Activity {
    static final String EXTRA_URIS = "uris";
    private static final int REQ_FILES = 31, REQ_COVER = 32, REQ_TREE = 33;
    private static final String[] BITRATES = {"Best (VBR)", "320k", "256k", "192k", "160k", "128k", "96k", "64k"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Item> items = new ArrayList<>();
    private final Map<String, EditText> fields = new HashMap<>();
    private final EditEngine.EditOpts o = new EditEngine.EditOpts();
    private DownloadManager mgr;
    private LinearLayout fileList;
    private TextView emptyFiles, status, destValue, coverValue;
    private Button go;
    private volatile boolean running, stopRequested;
    private volatile Item current;

    private static final class Item {
        final String id = UUID.randomUUID().toString().substring(0, 8);
        Uri uri;
        String name;
        File local;
        EditEngine.MediaInfo info;
        String state = "Reading…";
        String err = "";
        double pct;
        boolean done, failed;
        final List<String[]> outputs = new ArrayList<>();
        View row;
        TextView title, sub;
        ProgressBar bar;
        Button open, share, remove;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        mgr = DownloadManager.get(this);
        setContentView(build());
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onDestroy() {
        if (!running) for (Item it : items) if (it.local != null) Storage.deleteTree(it.local.getParentFile());
        super.onDestroy();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void handleIntent(Intent in) {
        if (in == null) return;
        List<Uri> uris = new ArrayList<>();
        ArrayList<String> extra = in.getStringArrayListExtra(EXTRA_URIS);
        if (extra != null) for (String s : extra) uris.add(Uri.parse(s));
        if (Intent.ACTION_SEND.equals(in.getAction())) {
            Uri u = in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(in.getAction())) {
            ArrayList<Uri> l = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (l != null) uris.addAll(l);
        }
        for (Uri u : uris) addUri(u);
        setIntent(new Intent(this, EditorActivity.class));
    }

    // ───────────────────────────────────────────── layout
    private View build() {
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        LinearLayout bar = Ui.row(this);
        bar.setBackgroundColor(Ui.PANEL);
        bar.setPadding(dp(8), dp(10), dp(16), dp(10));
        Button back = Ui.button(this, "‹  Back", false);
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        LinearLayout tt = Ui.column(this);
        tt.setPadding(dp(14), 0, 0, 0);
        tt.addView(Ui.text(this, "✂  Convert & Edit", 19, Ui.FG, true));
        tt.addView(Ui.text(this, "FFmpeg on your phone · convert, trim, cut, fade, speed, tags", 12, Ui.MUTED, false));
        bar.addView(tt, Ui.lp(0, Ui.WRAP, 1));
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        LinearLayout c = Ui.column(this);
        c.setPadding(dp(14), dp(12), dp(14), dp(24));
        sv.addView(c);
        root.addView(sv, Ui.lp(Ui.MATCH, 0, 1));

        // files
        LinearLayout k = section(c, "Files");
        fileList = Ui.column(this);
        k.addView(fileList);
        emptyFiles = Ui.text(this, "No files yet. Add videos or audio from your phone, or tap ⋯ → Convert / edit on a finished download.",
                13, Ui.DIM, false);
        emptyFiles.setPadding(0, 0, 0, dp(8));
        fileList.addView(emptyFiles);
        LinearLayout fb = Ui.row(this);
        Button add = Ui.button(this, "＋  Add files", true);
        add.setOnClickListener(v -> pickFiles());
        Button clear = Ui.button(this, "Clear", false);
        clear.setOnClickListener(v -> clearFiles());
        fb.addView(add, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 6, 0));
        fb.addView(clear);
        k.addView(fb, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 6, 0, 0));

        // output
        k = section(c, "Output");
        String[] fmtLabels = new String[EditEngine.FORMATS.length], fmtKeys = new String[EditEngine.FORMATS.length];
        for (int i = 0; i < fmtKeys.length; i++) {
            fmtKeys[i] = EditEngine.FORMATS[i][0];
            fmtLabels[i] = EditEngine.FORMATS[i][1];
        }
        spinner(k, "Convert to", fmtLabels, fmtKeys, () -> o.format, v -> o.format = v);
        spinner(k, "Audio quality", BITRATES, null, () -> o.aBitrate, v -> o.aBitrate = v);
        spinner(k, "Sample rate", new String[]{"Original", "48000", "44100", "32000", "22050"}, null, () -> o.aRate, v -> o.aRate = v);
        spinner(k, "Channels", new String[]{"Original", "Stereo", "Mono"}, null, () -> o.aChannels, v -> o.aChannels = v);
        text(k, "crf", "Video quality (CRF, lower = better)", "23", () -> o.crf, v -> o.crf = v, true);
        spinner(k, "Video speed preset", new String[]{"ultrafast", "superfast", "veryfast", "faster", "fast", "medium", "slow"},
                null, () -> o.preset, v -> o.preset = v);
        note(k, "When nothing changes the picture (e.g. MKV → MP4) the video is copied untouched — instant and lossless.");

        // trim
        k = section(c, "Trim & cut");
        text(k, "start", "Start at", "blank = beginning · 90 · 1:30 · 1:02:30", () -> o.start, v -> o.start = v, false);
        text(k, "end", "End at", "blank = to the end", () -> o.end, v -> o.end = v, false);
        text(k, "cutFrom", "Remove section from", "optional", () -> o.cutFrom, v -> o.cutFrom = v, false);
        text(k, "cutTo", "Remove section to", "optional", () -> o.cutTo, v -> o.cutTo = v, false);
        text(k, "fadeIn", "Fade in (seconds)", "0", () -> o.fadeIn, v -> o.fadeIn = v, true);
        text(k, "fadeOut", "Fade out (seconds)", "0", () -> o.fadeOut, v -> o.fadeOut = v, true);
        toggle(k, "Fast lossless cut", "No re-encoding: instant, but cuts snap to keyframes and other edits are ignored",
                () -> o.fastCopy, v -> o.fastCopy = v);
        note(k, "Times refer to the original file and apply to every file in the list.");

        // audio
        k = section(c, "Audio");
        text(k, "volume", "Volume change (dB)", "0   (+6 ≈ twice as loud)", () -> o.volume, v -> o.volume = v, true);
        toggle(k, "Normalise loudness", "EBU R128 −16 LUFS", () -> o.normalize, v -> o.normalize = v);
        spinner(k, "Speed", new String[]{"0.5", "0.75", "0.9", "1.0", "1.1", "1.25", "1.5", "2.0"}, null, () -> o.speed, v -> o.speed = v);

        // video
        k = section(c, "Video");
        spinner(k, "Resize to height", new String[]{"Original", "2160", "1440", "1080", "720", "480", "360", "240"}, null,
                () -> o.vHeight, v -> o.vHeight = v);
        spinner(k, "Frame rate", new String[]{"Original", "60", "50", "30", "25", "24", "15"}, null, () -> o.vFps, v -> o.vFps = v);
        String[] rot = EditEngine.ROTATE.keySet().toArray(new String[0]);
        spinner(k, "Rotate / flip", rot, null, () -> o.rotate, v -> o.rotate = v);
        toggle(k, "Remove audio", "Silent video", () -> o.mute, v -> o.mute = v);
        spinner(k, "GIF width", new String[]{"240", "320", "480", "640", "800"}, null, () -> o.gifWidth, v -> o.gifWidth = v);
        spinner(k, "GIF frames per second", new String[]{"8", "10", "12", "15", "20", "25"}, null, () -> o.gifFps, v -> o.gifFps = v);

        // tags
        k = section(c, "Tags & cover");
        text(k, "title", "Title", "leave blank to keep the file's own", () -> o.title, v -> o.title = v, false);
        text(k, "artist", "Artist", "", () -> o.artist, v -> o.artist = v, false);
        text(k, "album", "Album", "", () -> o.album, v -> o.album = v, false);
        text(k, "date", "Year / date", "", () -> o.date, v -> o.date = v, false);
        text(k, "genre", "Genre", "", () -> o.genre, v -> o.genre = v, false);
        toggle(k, "Keep the file's other tags", null, () -> o.keepMeta, v -> o.keepMeta = v);
        toggle(k, "Keep existing cover art", "mp3 / m4a / flac", () -> o.keepCover, v -> o.keepCover = v);
        LinearLayout cr = Ui.row(this);
        coverValue = Ui.text(this, "New cover image: none", 13, Ui.MUTED, false);
        cr.addView(coverValue, Ui.lp(0, Ui.WRAP, 1));
        Button pc = Ui.button(this, "Pick image", false);
        pc.setOnClickListener(v -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), REQ_COVER));
        pc.setOnLongClickListener(v -> {
            o.cover = "";
            coverValue.setText("New cover image: none");
            return true;
        });
        cr.addView(pc);
        k.addView(cr, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 6, 0, 0));

        // save to
        k = section(c, "Save to");
        LinearLayout dr = Ui.row(this);
        destValue = Ui.text(this, Storage.label(mgr.destUri), 14, Ui.FG, false);
        dr.addView(destValue, Ui.lp(0, Ui.WRAP, 1));
        Button ch = Ui.button(this, "Change", false);
        ch.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_TREE);
        });
        dr.addView(ch);
        k.addView(dr);
        note(k, "Same folder as your downloads. Temporary copies are deleted after converting.");

        // bottom bar
        LinearLayout bb = Ui.row(this);
        bb.setBackgroundColor(Ui.PANEL);
        bb.setPadding(dp(14), dp(10), dp(14), dp(10));
        status = Ui.text(this, "", 13, Ui.MUTED, false);
        bb.addView(status, Ui.lp(0, Ui.WRAP, 1));
        go = Ui.button(this, "▶  Convert", true);
        go.setOnClickListener(v -> {
            if (running) stop();
            else start();
        });
        bb.addView(go);
        root.addView(bb);
        return root;
    }

    private LinearLayout section(LinearLayout parent, String title) {
        LinearLayout k = Ui.card(this);
        k.addView(Ui.sectionTitle(this, title));
        parent.addView(k, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 12));
        return k;
    }

    private void label(LinearLayout k, String s) {
        TextView t = Ui.text(this, s, 13, Ui.MUTED, false);
        t.setPadding(dp(2), dp(6), 0, dp(4));
        k.addView(t);
    }

    private void note(LinearLayout k, String s) {
        TextView t = Ui.text(this, s, 12, Ui.DIM, false);
        t.setPadding(dp(2), dp(8), 0, 0);
        k.addView(t);
    }

    private void spinner(LinearLayout k, String label, String[] labels, String[] values, Supplier<String> get, Consumer<String> set) {
        String[] vals = values == null ? labels : values;
        label(k, label);
        Spinner s = Ui.spinner(this, labels);
        s.setSelection(Math.max(0, MainActivity.indexOf(vals, get.get())), false);
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                set.accept(vals[pos]);
                refreshRows();
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });
        k.addView(s, Ui.margins(Ui.lp(Ui.MATCH, dp(44)), this, 0, 0, 0, 4));
    }

    private void text(LinearLayout k, String key, String label, String hint, Supplier<String> get, Consumer<String> set, boolean numeric) {
        label(k, label);
        EditText e = Ui.edit(this, hint, false);
        if (numeric) e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        e.setText(get.get().equals("0") && numeric && !key.equals("crf") ? "" : get.get());
        e.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                String v = s.toString();
                set.accept(numeric && v.trim().isEmpty() ? "0" : v);
            }
        });
        fields.put(key, e);
        k.addView(e, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 4));
    }

    private void toggle(LinearLayout k, String label, String hint, Supplier<Boolean> get, Consumer<Boolean> set) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, dp(6), 0, dp(6));
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, label, 14.5f, Ui.FG, false));
        if (hint != null) col.addView(Ui.text(this, hint, 12, Ui.DIM, false));
        r.addView(col, Ui.lp(0, Ui.WRAP, 1));
        Switch sw = new Switch(this);
        Ui.tintSwitch(sw);
        sw.setChecked(get.get());
        sw.setOnCheckedChangeListener((b, v) -> set.accept(v));
        r.addView(sw);
        r.setOnClickListener(v -> sw.toggle());
        k.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    // ───────────────────────────────────────────── files
    private void pickFiles() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*", "image/gif", "application/ogg"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, REQ_FILES);
    }

    private void clearFiles() {
        if (running) {
            toast("Stop converting first");
            return;
        }
        for (Item it : items) if (it.local != null) Storage.deleteTree(it.local.getParentFile());
        items.clear();
        fileList.removeAllViews();
        fileList.addView(emptyFiles);
        updateStatus();
    }

    private String displayName(Uri u) {
        String name = null;
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) {
        }
        if (name == null || name.isEmpty()) name = u.getLastPathSegment();
        if (name == null || name.isEmpty()) name = "file";
        return name.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    private void addUri(Uri u) {
        Item it = new Item();
        it.uri = u;
        it.name = displayName(u);
        items.add(it);
        fileList.removeView(emptyFiles);
        buildRow(it);
        updateStatus();
        new Thread(() -> {
            try {
                File dir = new File(new File(getNoBackupFilesDir(), "edit"), it.id);
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                File f = new File(dir, it.name);
                main.post(() -> {
                    it.state = "Copying…";
                    bindRow(it);
                });
                try (InputStream in = getContentResolver().openInputStream(u); OutputStream os = new FileOutputStream(f)) {
                    if (in == null) throw new Exception("Cannot open file");
                    byte[] buf = new byte[256 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                }
                it.local = f;
                waitForEngine();
                EditEngine.MediaInfo info = EditEngine.probe(this, f.getAbsolutePath());
                main.post(() -> {
                    it.info = info;
                    it.state = (info.hasAudio || info.hasVideo) ? "Ready" : "Not a media file";
                    it.failed = !(info.hasAudio || info.hasVideo);
                    if (items.size() == 1) prefillTags(info);
                    bindRow(it);
                    updateStatus();
                });
            } catch (Exception e) {
                main.post(() -> {
                    it.state = "Can't read: " + e.getMessage();
                    it.failed = true;
                    bindRow(it);
                });
            }
        }).start();
    }

    private void waitForEngine() throws Exception {
        for (int i = 0; i < 600 && !mgr.engineReady; i++) {
            if (!mgr.engineError.isEmpty()) throw new Exception(mgr.engineError);
            Thread.sleep(100);
        }
        if (!mgr.engineReady) throw new Exception("FFmpeg is not ready yet");
    }

    private void prefillTags(EditEngine.MediaInfo info) {
        String[] keys = {"title", "artist", "album", "date", "genre"};
        for (String k : keys) {
            EditText e = fields.get(k);
            String v = info.tags.get(k);
            if (e != null && v != null && e.getText().toString().trim().isEmpty()) e.setText(v);
        }
    }

    private void buildRow(Item it) {
        LinearLayout r = Ui.column(this);
        r.setBackground(Ui.round(this, Ui.CARD2, 12));
        r.setPadding(dp(12), dp(10), dp(12), dp(10));
        it.title = Ui.text(this, it.name, 14, Ui.FG, true);
        it.title.setMaxLines(2);
        it.title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        r.addView(it.title);
        it.sub = Ui.text(this, "", 12.5f, Ui.MUTED, false);
        r.addView(it.sub);
        it.bar = Ui.progress(this);
        r.addView(it.bar, Ui.margins(Ui.lp(Ui.MATCH, dp(6)), this, 0, 6, 0, 0));
        LinearLayout acts = Ui.row(this);
        it.open = Ui.button(this, "Open", false);
        it.share = Ui.button(this, "Share", false);
        it.remove = Ui.button(this, "Remove", false);
        it.open.setOnClickListener(v -> open(it));
        it.share.setOnClickListener(v -> share(it));
        it.remove.setOnClickListener(v -> {
            if (it == current) {
                toast("Converting this one — tap Stop first");
                return;
            }
            items.remove(it);
            fileList.removeView(it.row);
            if (it.local != null) Storage.deleteTree(it.local.getParentFile());
            if (items.isEmpty()) fileList.addView(emptyFiles);
            updateStatus();
        });
        acts.addView(it.open, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 6, 0));
        acts.addView(it.share, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 6, 0));
        acts.addView(it.remove, Ui.lp(0, Ui.WRAP, 1));
        r.addView(acts, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 8, 0, 0));
        it.row = r;
        fileList.addView(r, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 8));
        bindRow(it);
    }

    private void bindRow(Item it) {
        if (it.sub == null) return;
        List<String> p = new ArrayList<>();
        if (it.info != null) {
            p.add(EditEngine.hms(it.info.duration));
            p.add(it.info.describe());
            if (!it.done && !it.failed) p.add("→ " + outName(it));
        }
        p.add(it.state);
        it.sub.setText(TextUtils.join("  ·  ", p));
        it.sub.setTextColor(it.failed ? Ui.RED : it.done ? Ui.GREEN : Ui.MUTED);
        boolean conv = it == current && running;
        it.bar.setVisibility(conv || it.done ? View.VISIBLE : View.GONE);
        it.bar.setIndeterminate(conv && it.pct <= 0);
        it.bar.setProgress((int) (it.pct * 10));
        it.bar.setProgressTintList(android.content.res.ColorStateList.valueOf(it.done ? Ui.GREEN : Ui.ACCENT));
        it.open.setVisibility(it.done ? View.VISIBLE : View.GONE);
        it.share.setVisibility(it.done ? View.VISIBLE : View.GONE);
    }

    private void refreshRows() {
        for (Item it : items) bindRow(it);
    }

    private String outName(Item it) {
        String ext = EditEngine.ext(o, it.local != null ? it.local.getName() : it.name, it.info);
        String n = it.name;
        int dot = n.lastIndexOf('.');
        String stem = dot > 0 ? n.substring(0, dot) : n;
        String out = stem + "." + ext;
        return out.equalsIgnoreCase(n) ? stem + " (edited)." + ext : out;
    }

    private void updateStatus() {
        int ready = 0, done = 0, failed = 0;
        for (Item it : items) {
            if (it.done) done++;
            else if (it.failed) failed++;
            else if (it.info != null) ready++;
        }
        List<String> p = new ArrayList<>();
        if (ready > 0) p.add(ready + " ready");
        if (done > 0) p.add(done + " done");
        if (failed > 0) p.add(failed + " failed");
        if (running && current != null) p.add(0, String.format(Locale.US, "Converting %s %.0f%%", current.name, current.pct));
        status.setText(p.isEmpty() ? "Add files to start" : TextUtils.join("  ·  ", p));
        go.setText(running ? "■  Stop" : "▶  Convert");
    }

    // ───────────────────────────────────────────── convert
    private void start() {
        List<Item> todo = new ArrayList<>();
        for (Item it : items) if (it.info != null && !it.failed && !it.done) todo.add(it);
        if (todo.isEmpty()) {
            boolean anyDone = false;
            for (Item it : items) anyDone |= it.done;
            if (anyDone) {
                for (Item it : items) if (it.done && it.info != null) {
                    it.done = false;
                    it.state = "Ready";
                    todo.add(it);
                }
            }
        }
        if (todo.isEmpty()) {
            toast(items.isEmpty() ? "Add files first" : "Nothing ready to convert yet");
            return;
        }
        for (Item it : todo) {
            try {
                EditEngine.build(o, it.local.getAbsolutePath(), "x", it.info);
            } catch (IllegalArgumentException e) {
                new AlertDialog.Builder(this).setTitle(it.name).setMessage(e.getMessage()).setPositiveButton("OK", null).show();
                return;
            }
        }
        running = true;
        stopRequested = false;
        EditEngine.EditOpts snap = o.copy();
        String dest = mgr.destUri;
        updateStatus();
        DownloadService.start(this);
        new Thread(() -> {
            for (Item it : todo) {
                if (stopRequested) break;
                current = it;
                it.pct = 0;
                main.post(() -> {
                    it.state = "Converting…";
                    bindRow(it);
                    updateStatus();
                });
                File outDir = new File(it.local.getParentFile(), "out");
                //noinspection ResultOfMethodCallIgnored
                outDir.mkdirs();
                File out = new File(outDir, outName(it));
                String err;
                List<String> notes = new ArrayList<>();
                try {
                    EditEngine.Result r = EditEngine.build(snap, it.local.getAbsolutePath(), out.getAbsolutePath(), it.info);
                    notes = r.notes;
                    EditEngine.status = it.name;
                    err = EditEngine.run(this, it, r.args, r.outDur, pct -> {
                        it.pct = pct;
                        EditEngine.statusPct = pct;
                        main.post(() -> {
                            bindRow(it);
                            updateStatus();
                        });
                    });
                } catch (IllegalArgumentException e) {
                    err = e.getMessage();
                }
                if (stopRequested) err = "Stopped";
                String[] saved = null;
                if (err == null) {
                    main.post(() -> {
                        it.state = "Saving…";
                        bindRow(it);
                    });
                    try {
                        saved = Storage.save(this, out, dest);
                    } catch (Exception e) {
                        err = "Saving failed: " + e.getMessage();
                    }
                }
                Storage.deleteTree(outDir);
                String fErr = err;
                String[] fSaved = saved;
                List<String> fNotes = notes;
                main.post(() -> {
                    if (fErr == null) {
                        it.done = true;
                        it.pct = 100;
                        it.outputs.clear();
                        it.outputs.add(fSaved);
                        it.state = "✓ Saved " + fSaved[0] + (fNotes.isEmpty() ? "" : " · " + fNotes.get(0));
                    } else {
                        it.failed = !fErr.equals("Stopped");
                        it.state = fErr.equals("Stopped") ? "Stopped" : "✕ " + fErr;
                    }
                    bindRow(it);
                });
            }
            current = null;
            running = false;
            EditEngine.status = "";
            main.post(() -> {
                updateStatus();
                refreshRows();
                int done = 0;
                for (Item it : items) if (it.done) done++;
                toast(stopRequested ? "Stopped" : "Finished — " + done + " file(s) saved to " + Storage.label(dest));
                if (isFinishing() || isDestroyed()) for (Item it : items) if (it.local != null) Storage.deleteTree(it.local.getParentFile());
            });
        }).start();
    }

    private void stop() {
        stopRequested = true;
        Item c = current;
        if (c != null) EditEngine.cancel(c);
    }

    private void open(Item it) {
        if (it.outputs.isEmpty()) return;
        String[] out = it.outputs.get(0);
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(out[1]), out[2]).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, out[0]));
        } catch (Exception e) {
            toast("No app can open this file");
        }
    }

    private void share(Item it) {
        if (it.outputs.isEmpty()) return;
        String[] out = it.outputs.get(0);
        Intent i = new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, Uri.parse(out[1])).setType(out[2])
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Share"));
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_FILES) {
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) addUri(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) addUri(data.getData());
        } else if (req == REQ_COVER && data.getData() != null) {
            try {
                File f = Storage.importFile(this, data.getData(), "cover-image");
                o.cover = f.getAbsolutePath();
                coverValue.setText("New cover image: " + displayName(data.getData()));
            } catch (Exception e) {
                toast("Couldn't read that image");
            }
        } else if (req == REQ_TREE && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (SecurityException ignored) {
            }
            mgr.setDest(uri.toString());
            destValue.setText(Storage.label(uri.toString()));
        }
    }
}
