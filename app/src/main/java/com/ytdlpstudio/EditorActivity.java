package com.ytdlpstudio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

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

/** Visual convert & edit: preview, touch timeline with trim/cut handles, effect sliders, batch conversion. */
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
    private TextView emptyFiles, status, destValue, coverValue, timeLbl, resultLbl, placeholder;
    private Button go, playBtn, cropBtn;
    private CropView cropMask;
    private Spinner formatSpin;
    private VideoView video;
    private ImageView cover;
    private TimelineView timeline;
    private MediaPlayer mp;
    private boolean keptOnly = true, loadingTrim, playing;
    private long lastSeek;
    private volatile boolean running, stopRequested;
    private volatile Item current, converting;

    private static final class Item {
        final String id = UUID.randomUUID().toString().substring(0, 8);
        Uri uri;
        String name;
        File local;
        EditEngine.MediaInfo info;
        String state = "Reading…", start = "", end = "", cutFrom = "", cutTo = "";
        double pct, pos;
        boolean done, failed, assetsStarted;
        CropDialog.Crop crop;
        float[] peaks;
        final List<double[]> thumbT = new ArrayList<>();
        final List<Bitmap> thumbs = new ArrayList<>();
        Bitmap coverArt;
        final List<String[]> outputs = new ArrayList<>();
        LinearLayout row;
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
    protected void onPause() {
        pausePlayback();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacks(ticker);
        try {
            video.stopPlayback();
        } catch (Exception ignored) {
        }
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
        tt.addView(Ui.text(this, "Preview · crop · trim · cut · speed · convert", 12, Ui.MUTED, false));
        bar.addView(tt, Ui.lp(0, Ui.WRAP, 1));
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        LinearLayout c = Ui.column(this);
        c.setPadding(dp(14), dp(12), dp(14), dp(24));
        sv.addView(c);
        root.addView(sv, Ui.lp(Ui.MATCH, 0, 1));

        // ── preview
        LinearLayout k = Ui.card(this);
        k.setPadding(dp(10), dp(10), dp(10), dp(12));
        c.addView(k, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 12));
        FrameLayout stage = new FrameLayout(this);
        stage.setBackground(Ui.round(this, 0xFF05070B, 12));
        video = new VideoView(this);
        stage.addView(video, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        cropMask = new CropView(this, false);
        cropMask.rect = null;
        stage.addView(cropMask, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.FIT_CENTER);
        cover.setVisibility(View.GONE);
        stage.addView(cover, new FrameLayout.LayoutParams(dp(170), dp(170), Gravity.CENTER));
        placeholder = Ui.text(this, "Add a file to preview it here", 14, Ui.DIM, false);
        placeholder.setGravity(Gravity.CENTER);
        stage.addView(placeholder, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        stage.setOnClickListener(v -> togglePlay());
        k.addView(stage, Ui.lp(Ui.MATCH, dp(220)));
        video.setOnPreparedListener(p -> {
            mp = p;
            Item it = current;
            if (it != null) seek(it.pos, true);
        });
        video.setOnCompletionListener(p -> {
            playing = false;
            playBtn.setText("▶");
        });
        video.setOnErrorListener((p, what, extra) -> {
            placeholder.setText("This phone can't preview this format —\nediting and converting still work.");
            placeholder.setVisibility(View.VISIBLE);
            playing = false;
            return true;
        });

        LinearLayout tr = Ui.row(this);
        Button back5 = Ui.button(this, "−5s", false);
        back5.setOnClickListener(v -> nudge(-5));
        playBtn = Ui.button(this, "▶", true);
        playBtn.setOnClickListener(v -> togglePlay());
        Button fwd5 = Ui.button(this, "+5s", false);
        fwd5.setOnClickListener(v -> nudge(5));
        tr.addView(back5, Ui.margins(Ui.lp(dp(56), Ui.WRAP), this, 0, 0, 6, 0));
        tr.addView(playBtn, Ui.margins(Ui.lp(dp(64), Ui.WRAP), this, 0, 0, 6, 0));
        tr.addView(fwd5, Ui.margins(Ui.lp(dp(56), Ui.WRAP), this, 0, 0, 10, 0));
        timeLbl = Ui.text(this, "0:00.00 / 0:00.00", 13.5f, Ui.FG, true);
        timeLbl.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        timeLbl.setGravity(Gravity.END);
        tr.addView(timeLbl, Ui.lp(0, Ui.WRAP, 1));
        k.addView(tr, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 8, 0, 0));

        timeline = new TimelineView(this);
        timeline.setListener(new TimelineView.Listener() {
            @Override
            public void onSeek(double t, boolean finished) {
                Item it = current;
                if (it == null) return;
                it.pos = t;
                long now = System.currentTimeMillis();
                if (finished || now - lastSeek > 90) {
                    lastSeek = now;
                    seek(t, finished);
                }
                updateTime();
            }

            @Override
            public void onMark(String kind, double t) {
                String key = kind.equals("cutA") ? "cutFrom" : kind.equals("cutB") ? "cutTo" : kind;
                EditText e = fields.get(key);
                if (e != null) e.setText(fmtMark(key, t));
            }
        });
        k.addView(timeline, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 10, 0, 0));

        LinearLayout mk = Ui.row(this);
        String[][] marks = {{"[ Start", "start"}, {"End ]", "end"}, {"✂ From", "cutFrom"}, {"✂ To", "cutTo"}};
        for (String[] m : marks) {
            Button b = Ui.button(this, m[0], false);
            b.setPadding(dp(8), 0, dp(8), 0);
            b.setOnClickListener(v -> markHere(m[1]));
            mk.addView(b, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 4, 0));
        }
        Button clr = Ui.button(this, "Clear", false);
        clr.setPadding(dp(8), 0, dp(8), 0);
        clr.setOnClickListener(v -> {
            for (String key : new String[]{"start", "end", "cutFrom", "cutTo"}) {
                EditText e = fields.get(key);
                if (e != null) e.setText("");
            }
        });
        mk.addView(clr, Ui.lp(0, Ui.WRAP, 1));
        k.addView(mk, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 8, 0, 0));

        cropBtn = Ui.button(this, "", false);
        cropBtn.setOnClickListener(v -> openCrop());
        k.addView(cropBtn, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 8, 0, 0));

        LinearLayout tf = Ui.row(this);
        tf.addView(trimField("start", "Start"), Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 4, 0));
        tf.addView(trimField("end", "End"), Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 4, 0));
        tf.addView(trimField("cutFrom", "Cut from"), Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 4, 0));
        tf.addView(trimField("cutTo", "Cut to"), Ui.lp(0, Ui.WRAP, 1));
        k.addView(tf, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 8, 0, 0));
        LinearLayout opt = Ui.row(this);
        resultLbl = Ui.text(this, "", 12.5f, Ui.MUTED, false);
        opt.addView(resultLbl, Ui.lp(0, Ui.WRAP, 1));
        Switch ko = new Switch(this);
        Ui.tintSwitch(ko);
        ko.setText("Play kept part  ");
        ko.setTextSize(12.5f);
        ko.setChecked(true);
        ko.setOnCheckedChangeListener((b2, v) -> keptOnly = v);
        opt.addView(ko);
        k.addView(opt, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 8, 0, 0));
        toggle(k, "Fast lossless cut", "No re-encoding: instant, but cuts snap to keyframes and other edits are ignored",
                () -> o.fastCopy, v -> o.fastCopy = v);

        // ── files
        k = section(c, "Files");
        fileList = Ui.column(this);
        k.addView(fileList);
        emptyFiles = Ui.text(this, "No files yet. Add videos or songs, share them to yt-dlp Studio from your gallery, "
                + "or tap ⋯ → Convert / edit on a finished download.", 13, Ui.DIM, false);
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
        note(k, "Tap a file to preview and trim it. Each file keeps its own trim points.");

        // ── output
        k = section(c, "Output");
        String[] fmtLabels = new String[EditEngine.FORMATS.length], fmtKeys = new String[EditEngine.FORMATS.length];
        for (int i = 0; i < fmtKeys.length; i++) {
            fmtKeys[i] = EditEngine.FORMATS[i][0];
            fmtLabels[i] = EditEngine.FORMATS[i][1];
        }
        formatSpin = spinner(k, "Convert to", fmtLabels, fmtKeys, () -> o.format, v -> o.format = v);
        spinner(k, "Audio quality", BITRATES, null, () -> o.aBitrate, v -> o.aBitrate = v);
        spinner(k, "Sample rate", new String[]{"Original", "48000", "44100", "32000", "22050"}, null, () -> o.aRate, v -> o.aRate = v);
        spinner(k, "Channels", new String[]{"Original", "Stereo", "Mono"}, null, () -> o.aChannels, v -> o.aChannels = v);
        slider(k, "Video quality (CRF · lower = better)", 0, 51, 1, "", () -> o.crf, v -> o.crf = v, true);
        spinner(k, "Video speed preset", new String[]{"ultrafast", "superfast", "veryfast", "faster", "fast", "medium", "slow"},
                null, () -> o.preset, v -> o.preset = v);
        note(k, "When nothing changes the picture (e.g. MKV → MP4) the video is copied untouched — instant and lossless.");

        // ── effects
        k = section(c, "Effects");
        slider(k, "Volume", -30, 30, 0.5, "dB", () -> o.volume, v -> o.volume = v, false);
        slider(k, "Speed", 0.25, 4, 0.05, "×", () -> o.speed, v -> o.speed = v, false);
        slider(k, "Fade in", 0, 15, 0.1, "s", () -> o.fadeIn, v -> o.fadeIn = v, false);
        slider(k, "Fade out", 0, 15, 0.1, "s", () -> o.fadeOut, v -> o.fadeOut = v, false);
        toggle(k, "Normalise loudness", "EBU R128 −16 LUFS — every file plays at a similar volume",
                () -> o.normalize, v -> o.normalize = v);

        // ── video
        k = section(c, "Video");
        spinner(k, "Resize to height", new String[]{"Original", "2160", "1920", "1440", "1350", "1080", "720", "480", "360", "240"}, null,
                () -> o.vHeight, v -> o.vHeight = v);
        spinner(k, "Frame rate", new String[]{"Original", "60", "50", "30", "25", "24", "15"}, null, () -> o.vFps, v -> o.vFps = v);
        String[] rot = EditEngine.ROTATE.keySet().toArray(new String[0]);
        spinner(k, "Rotate / flip", rot, null, () -> o.rotate, v -> o.rotate = v);
        toggle(k, "Remove audio", "Silent video", () -> o.mute, v -> o.mute = v);
        slider(k, "GIF width", 120, 1280, 10, "px", () -> o.gifWidth, v -> o.gifWidth = v, true);
        slider(k, "GIF frame rate", 4, 30, 1, "fps", () -> o.gifFps, v -> o.gifFps = v, true);

        // ── tags
        k = section(c, "Tags & cover");
        text(k, "title", "Title", "leave blank to keep each file's own", () -> o.title, v -> o.title = v);
        text(k, "artist", "Artist", "", () -> o.artist, v -> o.artist = v);
        text(k, "album", "Album", "", () -> o.album, v -> o.album = v);
        text(k, "date", "Year / date", "", () -> o.date, v -> o.date = v);
        text(k, "genre", "Genre", "", () -> o.genre, v -> o.genre = v);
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

        // ── save to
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

        // ── bottom bar
        LinearLayout bb = Ui.row(this);
        bb.setBackgroundColor(Ui.PANEL);
        bb.setPadding(dp(14), dp(10), dp(14), dp(10));
        status = Ui.text(this, "", 13, Ui.MUTED, false);
        bb.addView(status, Ui.lp(0, Ui.WRAP, 1));
        go = Ui.button(this, "▶  Convert", true);
        go.setOnClickListener(v -> {
            if (running) stopConverting();
            else startConverting();
        });
        bb.addView(go);
        root.addView(bb);
        updateStatus();
        updateResult();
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

    private Spinner spinner(LinearLayout k, String label, String[] labels, String[] values, Supplier<String> get, Consumer<String> set) {
        String[] vals = values == null ? labels : values;
        label(k, label);
        Spinner s = Ui.spinner(this, labels);
        s.setSelection(Math.max(0, MainActivity.indexOf(vals, get.get())), false);
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                set.accept(vals[pos]);
                refreshRows();
                updateResult();
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });
        k.addView(s, Ui.margins(Ui.lp(Ui.MATCH, dp(44)), this, 0, 0, 0, 4));
        return s;
    }

    /** Label + live value + SeekBar; long-press the label to reset. */
    private void slider(LinearLayout k, String label, double min, double max, double step, String unit,
                        Supplier<String> get, Consumer<String> set, boolean integer) {
        LinearLayout head = Ui.row(this);
        head.setPadding(dp(2), dp(8), 0, 0);
        TextView l = Ui.text(this, label, 13, Ui.MUTED, false);
        head.addView(l, Ui.lp(0, Ui.WRAP, 1));
        TextView val = Ui.text(this, "", 13.5f, Ui.FG, true);
        head.addView(val);
        k.addView(head);
        SeekBar sb = new SeekBar(this);
        int steps = (int) Math.round((max - min) / step);
        sb.setMax(steps);
        sb.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        sb.setThumbTintList(ColorStateList.valueOf(Ui.ACCENT_HI));
        sb.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.BORDER));
        double cur = EditEngine.num(get.get(), min);
        String initial = get.get();
        sb.setProgress((int) Math.round((Math.max(min, Math.min(max, cur)) - min) / step));
        val.setText(fmtVal(cur, integer) + " " + unit);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                double v = min + p * step;
                String str = fmtVal(v, integer);
                val.setText(str + " " + unit);
                if (user) {
                    set.accept(str);
                    updateResult();
                    applyPreviewParams();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        l.setOnLongClickListener(v -> {
            double d = EditEngine.num(initial, min);
            sb.setProgress((int) Math.round((d - min) / step));
            set.accept(fmtVal(d, integer));
            updateResult();
            return true;
        });
        k.addView(sb, Ui.margins(Ui.lp(Ui.MATCH, dp(40)), this, 0, 0, 0, 2));
    }

    private static String fmtVal(double v, boolean integer) {
        return integer ? String.valueOf((int) Math.round(v)) : EditEngine.g(Math.round(v * 100) / 100.0);
    }

    private void text(LinearLayout k, String key, String label, String hint, Supplier<String> get, Consumer<String> set) {
        label(k, label);
        EditText e = Ui.edit(this, hint, false);
        e.setText(get.get());
        e.addTextChangedListener(watcher(s -> set.accept(s)));
        fields.put(key, e);
        k.addView(e, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 4));
    }

    private View trimField(String key, String label) {
        LinearLayout col = Ui.column(this);
        TextView l = Ui.text(this, label, 11.5f, Ui.MUTED, false);
        l.setPadding(dp(2), 0, 0, dp(3));
        col.addView(l);
        EditText e = Ui.edit(this, "—", false);
        e.setTextSize(13);
        e.setPadding(dp(8), dp(8), dp(8), dp(8));
        e.addTextChangedListener(watcher(s -> {
            if (loadingTrim || current == null) return;
            Item it = current;
            switch (key) {
                case "start": it.start = s; break;
                case "end": it.end = s; break;
                case "cutFrom": it.cutFrom = s; break;
                default: it.cutTo = s; break;
            }
            syncTimelineMarks();
            updateResult();
        }));
        fields.put(key, e);
        col.addView(e);
        return col;
    }

    private static TextWatcher watcher(Consumer<String> c) {
        return new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int d) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int d) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                c.accept(s.toString());
            }
        };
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
        sw.setOnCheckedChangeListener((b, v) -> {
            set.accept(v);
            updateResult();
        });
        r.addView(sw);
        r.setOnClickListener(v -> sw.toggle());
        k.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    // ───────────────────────────────────────────── preview & timeline
    private EditEngine.EditOpts optsFor(Item it) {
        EditEngine.EditOpts x = o.copy();
        x.start = it.start;
        x.end = it.end;
        x.cutFrom = it.cutFrom;
        x.cutTo = it.cutTo;
        if (it.crop != null) {
            x.crop = it.crop.rect;
            x.outW = it.crop.outW;
            x.outH = it.crop.outH;
        }
        return x;
    }

    // ───────────────────────────────────────────── crop
    private void openCrop() {
        Item it = current;
        if (it == null || it.info == null) {
            toast("Add a video first");
            return;
        }
        if (!it.info.hasVideo) {
            toast("This file has no picture to crop");
            return;
        }
        pausePlayback();
        CropDialog.show(this, it.local.getAbsolutePath(), it.info, it.pos, it.crop, c -> {
            it.crop = c;
            if (it.done) {                       // changed after converting: make it convertible again
                it.done = false;
                it.pct = 0;
                it.state = "Ready";
            }
            if (c != null && EditEngine.AUDIO_KEYS.contains(EditEngine.resolveKey(o, it.name, it.info))) {
                o.format = "mp4";
                for (int i = 0; i < EditEngine.FORMATS.length; i++) if (EditEngine.FORMATS[i][0].equals("mp4")) formatSpin.setSelection(i);
                toast("Output switched to MP4 video");
            }
            refreshRows();
            updateStatus();
            updateResult();
        });
    }

    private void syncCrop() {
        Item it = current;
        boolean video = it != null && it.info != null && it.info.hasVideo;
        cropBtn.setVisibility(it == null || it.info == null || video ? View.VISIBLE : View.GONE);
        CropDialog.Crop c = video ? it.crop : null;
        if (video) cropMask.setSize(it.info.dispW(), it.info.dispH());
        cropMask.rect = c == null || CropMath.isFull(c.rect) ? null : c.rect;
        cropMask.invalidate();
        cropBtn.setText(c == null ? "⛶  Crop / change shape" : c.outW > 0 ? "⛶  Cropped to " + c.outW + " × " + c.outH
                : "⛶  Cropped" + (c.ratio > 0 ? " to " + c.shape : ""));
        cropBtn.setTextColor(c == null ? Ui.FG : Ui.ACCENT_HI);
    }

    private static Double safeTime(String s) {
        try {
            return EditEngine.parseTime(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String fmtMark(String key, double t) {
        Item it = current;
        Double dur = it != null && it.info != null ? it.info.duration : null;
        if (key.equals("start") && t <= 0.005) return "";
        if (key.equals("end") && dur != null && t >= dur - 0.01) return "";
        return EditEngine.hms(t);
    }

    private void select(Item it) {
        if (it == current) return;
        pausePlayback();
        if (current != null) current.pos = currentPos();
        current = it;
        for (Item x : items) highlight(x);
        loadingTrim = true;
        String[][] kv = {{"start", it.start}, {"end", it.end}, {"cutFrom", it.cutFrom}, {"cutTo", it.cutTo}};
        for (String[] p : kv) {
            EditText e = fields.get(p[0]);
            if (e != null) e.setText(p[1]);
        }
        loadingTrim = false;
        mp = null;
        if (it.info == null || it.local == null) {
            timeline.clear(it.failed ? "Can't read this file" : "Reading file…");
            placeholder.setText(it.failed ? "Can't read this file" : "Reading file…");
            placeholder.setVisibility(View.VISIBLE);
            cover.setVisibility(View.GONE);
            updateResult();
            return;
        }
        timeline.setMedia(it.info.duration, it.info.hasVideo, it.info.hasAudio);
        timeline.requestLayout();
        for (int i = 0; i < it.thumbs.size(); i++) timeline.addThumb(it.thumbT.get(i)[0], it.thumbs.get(i));
        if (it.peaks != null) timeline.setPeaks(it.peaks);
        syncTimelineMarks();
        timeline.setPos(it.pos);
        placeholder.setVisibility(View.GONE);
        if (it.info.hasVideo) {
            cover.setVisibility(View.GONE);
        } else {
            cover.setVisibility(View.VISIBLE);
            if (it.coverArt != null) cover.setImageBitmap(it.coverArt);
            else cover.setImageResource(R.drawable.ic_launcher);
        }
        try {
            video.setVideoPath(it.local.getAbsolutePath());
        } catch (Exception e) {
            placeholder.setText("Preview unavailable");
            placeholder.setVisibility(View.VISIBLE);
        }
        updateTime();
        updateResult();
        if (!it.assetsStarted) loadAssets(it);
    }

    private void highlight(Item it) {
        if (it.row != null)
            it.row.setBackground(Ui.round(this, Ui.CARD2, 12, it == current ? Ui.ACCENT : Ui.CARD2));
    }

    private void loadAssets(Item it) {
        it.assetsStarted = true;
        EditEngine.MediaInfo info = it.info;
        String path = it.local.getAbsolutePath();
        if (!info.hasVideo) {
            try {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                r.setDataSource(path);
                byte[] pic = r.getEmbeddedPicture();
                r.release();
                if (pic != null) {
                    it.coverArt = BitmapFactory.decodeByteArray(pic, 0, pic.length);
                    if (it == current && it.coverArt != null) cover.setImageBitmap(it.coverArt);
                }
            } catch (Exception ignored) {
            }
        }
        new Thread(() -> {
            if (info.hasAudio) {
                try {
                    float[] p = EditEngine.peaks(this, path, 700);
                    main.post(() -> {
                        it.peaks = p;
                        if (it == current) timeline.setPeaks(p);
                    });
                } catch (Exception ignored) {
                }
            }
            if (info.hasVideo && info.duration != null) {
                int n = 10;
                for (int i = 0; i < n; i++) {
                    double t = info.duration * i / n;
                    try {
                        byte[] png = EditEngine.frame(this, path, t + info.duration / n / 2, dp(48));
                        Bitmap b = png.length > 0 ? BitmapFactory.decodeByteArray(png, 0, png.length) : null;
                        if (b == null) continue;
                        main.post(() -> {
                            it.thumbT.add(new double[]{t});
                            it.thumbs.add(b);
                            if (it == current) timeline.addThumb(t, b);
                        });
                    } catch (Exception ignored) {
                    }
                }
            }
        }).start();
    }

    private void syncTimelineMarks() {
        Item it = current;
        if (it == null) return;
        Double a = safeTime(it.cutFrom), b = safeTime(it.cutTo);
        if (a == null || b == null || b <= a) a = b = null;
        timeline.setMarks(safeTime(it.start), safeTime(it.end), a, b);
    }

    private double currentPos() {
        try {
            if (mp != null && (playing || video.isPlaying())) return video.getCurrentPosition() / 1000.0;
        } catch (Exception ignored) {
        }
        return current != null ? current.pos : 0;
    }

    private void seek(double t, boolean exact) {
        if (mp == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) mp.seekTo((long) (t * 1000), exact ? MediaPlayer.SEEK_CLOSEST : MediaPlayer.SEEK_PREVIOUS_SYNC);
            else video.seekTo((int) (t * 1000));
        } catch (Exception ignored) {
        }
    }

    private void togglePlay() {
        Item it = current;
        if (it == null || mp == null) return;
        if (playing) {
            pausePlayback();
            return;
        }
        Double s = safeTime(it.start), e = safeTime(it.end);
        double start = s == null ? 0 : s;
        double dur = it.info.duration == null ? 0 : it.info.duration;
        if (keptOnly && (it.pos < start || (e != null && it.pos >= e - 0.05))) it.pos = start;
        if (dur > 0 && it.pos >= dur - 0.05) it.pos = keptOnly ? start : 0;
        seek(it.pos, true);
        applyPreviewParams();
        video.start();
        playing = true;
        playBtn.setText("⏸");
        main.removeCallbacks(ticker);
        main.postDelayed(ticker, 50);
    }

    private void applyPreviewParams() {
        if (mp == null) return;
        try {
            double db = EditEngine.num(o.volume, 0);
            float v = (float) Math.min(1.0, Math.pow(10, db / 20.0));
            mp.setVolume(v, v);
            if (playing || video.isPlaying()) {
                float sp = (float) Math.min(4.0, Math.max(0.25, EditEngine.num(o.speed, 1.0)));
                mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(sp));
            }
        } catch (Exception ignored) {
        }
    }

    private void pausePlayback() {
        main.removeCallbacks(ticker);
        if (playing) {
            Item it = current;
            if (it != null) it.pos = currentPos();
            try {
                video.pause();
            } catch (Exception ignored) {
            }
        }
        playing = false;
        if (playBtn != null) playBtn.setText("▶");
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            Item it = current;
            if (it == null || !playing) return;
            double t = currentPos();
            it.pos = t;
            if (keptOnly) {
                Double e = safeTime(it.end), a = safeTime(it.cutFrom), b = safeTime(it.cutTo);
                if (e != null && t >= e) {
                    pausePlayback();
                    it.pos = e;
                } else if (a != null && b != null && b > a && t >= a && t < b) {
                    seek(b, false);
                    it.pos = b;
                }
            }
            timeline.setPos(it.pos);
            updateTime();
            if (playing) main.postDelayed(this, 50);
        }
    };

    private void nudge(double d) {
        Item it = current;
        if (it == null || it.info == null) return;
        double dur = it.info.duration == null ? 0 : it.info.duration;
        it.pos = Math.max(0, Math.min(dur, currentPos() + d));
        seek(it.pos, true);
        timeline.setPos(it.pos);
        updateTime();
    }

    private void markHere(String key) {
        Item it = current;
        if (it == null || it.info == null) return;
        double t = currentPos();
        double dur = it.info.duration == null ? t + 5 : it.info.duration;
        if (key.equals("cutFrom") && it.cutTo.trim().isEmpty()) fields.get("cutTo").setText(EditEngine.hms(Math.min(dur, t + 5)));
        if (key.equals("cutTo") && it.cutFrom.trim().isEmpty()) fields.get("cutFrom").setText(EditEngine.hms(Math.max(0, t - 5)));
        fields.get(key).setText(fmtMark(key, t));
    }

    private void updateTime() {
        Item it = current;
        Double dur = it != null && it.info != null ? it.info.duration : null;
        timeLbl.setText(EditEngine.hms(it != null ? it.pos : 0) + " / " + (dur == null ? "?" : EditEngine.hms(dur)));
    }

    private void updateResult() {
        syncCrop();
        Item it = current;
        if (it == null || it.info == null) {
            resultLbl.setText("");
            return;
        }
        try {
            EditEngine.EditOpts x = optsFor(it);
            List<Double[]> segs = EditEngine.keepSegments(x, it.info.duration);
            Double kept = EditEngine.keptDuration(segs, it.info.duration);
            double sp = Math.min(4.0, Math.max(0.25, EditEngine.num(x.speed, 1.0)));
            int[] sz = EditEngine.outSize(x, it.name, it.info);
            resultLbl.setText("Result: " + (kept == null ? "?" : EditEngine.hms(kept / sp)) + (sz == null ? "" : " · " + sz[0] + "×" + sz[1]) + " · " + outName(it));
            resultLbl.setTextColor(Ui.MUTED);
        } catch (IllegalArgumentException e) {
            resultLbl.setText("⚠ " + e.getMessage());
            resultLbl.setTextColor(Ui.RED);
        }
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
        pausePlayback();
        try {
            video.stopPlayback();
        } catch (Exception ignored) {
        }
        mp = null;
        current = null;
        for (Item it : items) if (it.local != null) Storage.deleteTree(it.local.getParentFile());
        items.clear();
        fileList.removeAllViews();
        fileList.addView(emptyFiles);
        timeline.clear("Select a file to see its timeline");
        placeholder.setText("Add a file to preview it here");
        placeholder.setVisibility(View.VISIBLE);
        cover.setVisibility(View.GONE);
        updateStatus();
        updateResult();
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
        if (current == null) select(it);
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
                    it.failed = !(info.hasAudio || info.hasVideo);
                    it.state = it.failed ? "Not a media file" : "Ready";
                    if (items.size() == 1) prefillTags(info);
                    bindRow(it);
                    updateStatus();
                    if (it == current) {
                        current = null;
                        select(it);
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    it.state = "Can't read: " + e.getMessage();
                    it.failed = true;
                    bindRow(it);
                    if (it == current) {
                        current = null;
                        select(it);
                    }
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
        for (String k : new String[]{"title", "artist", "album", "date", "genre"}) {
            EditText e = fields.get(k);
            String v = info.tags.get(k);
            if (e != null && v != null && e.getText().toString().trim().isEmpty()) e.setText(v);
        }
    }

    private void buildRow(Item it) {
        LinearLayout r = Ui.column(this);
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
        it.remove.setOnClickListener(v -> removeItem(it));
        acts.addView(it.open, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 6, 0));
        acts.addView(it.share, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 6, 0));
        acts.addView(it.remove, Ui.lp(0, Ui.WRAP, 1));
        r.addView(acts, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 8, 0, 0));
        r.setOnClickListener(v -> select(it));
        it.row = r;
        fileList.addView(r, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 8));
        highlight(it);
        bindRow(it);
    }

    private void removeItem(Item it) {
        if (it == converting) {
            toast("Converting this one — tap Stop first");
            return;
        }
        if (it == current) {
            pausePlayback();
            try {
                video.stopPlayback();
            } catch (Exception ignored) {
            }
            mp = null;
            current = null;
        }
        items.remove(it);
        fileList.removeView(it.row);
        if (it.local != null) Storage.deleteTree(it.local.getParentFile());
        if (items.isEmpty()) {
            fileList.addView(emptyFiles);
            timeline.clear("Select a file to see its timeline");
            placeholder.setText("Add a file to preview it here");
            placeholder.setVisibility(View.VISIBLE);
            cover.setVisibility(View.GONE);
        } else if (current == null) select(items.get(0));
        updateStatus();
        updateResult();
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
        boolean conv = it == converting && running;
        it.bar.setVisibility(conv || it.done ? View.VISIBLE : View.GONE);
        it.bar.setIndeterminate(conv && it.pct <= 0);
        it.bar.setProgress((int) (it.pct * 10));
        it.bar.setProgressTintList(ColorStateList.valueOf(it.done ? Ui.GREEN : Ui.ACCENT));
        it.open.setVisibility(it.done ? View.VISIBLE : View.GONE);
        it.share.setVisibility(it.done ? View.VISIBLE : View.GONE);
    }

    private void refreshRows() {
        for (Item it : items) bindRow(it);
    }

    private String outName(Item it) {
        if (it.info == null) return "";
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
        Item c = converting;
        if (running && c != null) p.add(0, String.format(Locale.US, "Converting %.0f%%", c.pct));
        status.setText(p.isEmpty() ? "Add files to start" : TextUtils.join("  ·  ", p));
        go.setText(running ? "■  Stop" : "▶  Convert");
    }

    // ───────────────────────────────────────────── convert
    private void startConverting() {
        List<Item> todo = new ArrayList<>();
        for (Item it : items) if (it.info != null && !it.failed && !it.done) todo.add(it);
        if (todo.isEmpty()) for (Item it : items) if (it.done && it.info != null) {
            it.done = false;
            it.state = "Ready";
            todo.add(it);
        }
        if (todo.isEmpty()) {
            toast(items.isEmpty() ? "Add files first" : "Nothing ready to convert yet");
            return;
        }
        for (Item it : todo) {
            try {
                EditEngine.build(optsFor(it), it.local.getAbsolutePath(), "x", it.info);
            } catch (IllegalArgumentException e) {
                new AlertDialog.Builder(this).setTitle(it.name).setMessage(e.getMessage()).setPositiveButton("OK", null).show();
                return;
            }
        }
        pausePlayback();
        running = true;
        stopRequested = false;
        List<EditEngine.EditOpts> snaps = new ArrayList<>();
        for (Item it : todo) snaps.add(optsFor(it));
        String dest = mgr.destUri;
        updateStatus();
        DownloadService.start(this);
        new Thread(() -> {
            for (int idx = 0; idx < todo.size(); idx++) {
                Item it = todo.get(idx);
                EditEngine.EditOpts snap = snaps.get(idx);
                if (stopRequested) break;
                converting = it;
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
            converting = null;
            running = false;
            EditEngine.status = "";
            main.post(() -> {
                updateStatus();
                refreshRows();
                int done = 0;
                for (Item it : items) if (it.done) done++;
                toast(stopRequested ? "Stopped" : "Finished — " + done + " file(s) saved to " + Storage.label(dest));
                if (isFinishing() || isDestroyed())
                    for (Item it : items) if (it.local != null) Storage.deleteTree(it.local.getParentFile());
            });
        }).start();
    }

    private void stopConverting() {
        stopRequested = true;
        Item c = converting;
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
