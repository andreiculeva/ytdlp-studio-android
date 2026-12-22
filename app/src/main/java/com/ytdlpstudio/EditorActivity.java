package com.ytdlpstudio;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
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
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.VideoView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Visual convert & edit: preview, touch timeline with trim/cut handles, effect sliders, batch conversion. */
public final class EditorActivity extends Activity {
    static final String EXTRA_URIS = "uris";
    private static final int REQ_FILES = 31, REQ_COVER = 32, REQ_TREE = 33;
    private static final String[] RATES_L = {"Best", "320 kbps", "256 kbps", "192 kbps", "160 kbps", "128 kbps", "96 kbps", "64 kbps"};
    private static final String[] RATES_V = {"Best (VBR)", "320k", "256k", "192k", "160k", "128k", "96k", "64k"};
    private static final int TRIM = 0, CROP = 1, ADJUST = 2, FORMAT = 3, TAGS = 4, FILES = 5;
    private static final String[] TOOLS = {"Trim", "Crop", "Adjust", "Format", "Tags", "Files"};
    private static final int[] TOOL_ICONS = {R.drawable.ic_scissors, R.drawable.ic_crop, R.drawable.ic_sliders_horizontal, R.drawable.ic_film, R.drawable.ic_tag, R.drawable.ic_files};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Item> items = new ArrayList<>();
    private final EditEngine.EditOpts o = new EditEngine.EditOpts();
    private DownloadManager mgr;
    private LinearLayout split, controls, toolbar, panel, fileList;
    private ScrollView panelScroll;
    private FrameLayout stage;
    private TextView result, name, timeNow, timeEnd, placeholder, convertPct, convertWhat;
    private View work, blank, convertBox;
    private ImageView playBtn;
    private Btn go;
    private CropView cropMask;
    private VideoView video;
    private ImageView cover;
    private ThumbView convertArt;
    private TimelineView timeline;
    private MediaPlayer mp;
    private int tool = TRIM;
    private boolean keptOnly = true, playing;
    private long lastSeek;
    private volatile boolean running, stopRequested;
    private volatile Item current, converting;

    private static final class Item {
        final String id = UUID.randomUUID().toString().substring(0, 8);
        Uri uri;
        String name;
        File local;
        EditEngine.MediaInfo info;
        String state = "Reading", start = "", end = "", cutFrom = "", cutTo = "";
        double pct, pos;
        /** failed: can't be read at all. problem: the last conversion didn't work, but it can be tried again. */
        boolean done, failed, problem, assetsStarted;
        CropDialog.Crop crop;
        float[] peaks;
        final List<double[]> thumbT = new ArrayList<>();
        final List<Bitmap> thumbs = new ArrayList<>();
        Bitmap coverArt;
        final List<String[]> outputs = new ArrayList<>();
        LinearLayout row;
        TextView sub;
        ThumbView art;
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
        Snack.show(this, s);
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
        bar.setPadding(dp(6), dp(6), dp(14), dp(6));
        View back = Ui.iconButton(this, R.drawable.ic_chevron_left, "Back");
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        LinearLayout tt = Ui.column(this);
        name = Ui.text(this, "Edit and convert", 17, Ui.FG, true);
        Form.ellipsize(name, 1);
        tt.addView(name);
        result = Ui.text(this, "", 13, Ui.MUTED, false);
        Form.ellipsize(result, 1);
        result.setPadding(0, dp(3), 0, 0);
        tt.addView(result);
        bar.addView(tt, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 4, 0, 10, 0));
        go = new Btn(this, "Convert", 0, Btn.PRIMARY).small();
        go.setOnClickListener(v -> {
            if (running) stopConverting();
            else startConverting();
        });
        bar.addView(go, Ui.lp(Ui.WRAP, dp(40)));
        root.addView(bar);

        FrameLayout both = new FrameLayout(this);
        root.addView(both, Ui.lp(Ui.MATCH, 0, 1));
        LinearLayout em = Ui.empty(this, R.drawable.ic_scissors, "Edit a video or song", "Trim, crop, change speed and volume, or turn a video into an MP3. Your original file isn't touched.");
        Btn choose = new Btn(this, "Choose files", R.drawable.ic_folder_open, Btn.PRIMARY);
        choose.setOnClickListener(v -> pickFiles());
        em.addView(choose, Ui.margins(Ui.lp(Ui.WRAP, dp(50)), this, 0, 22, 0, 0));
        blank = em;
        both.addView(em, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        split = new LinearLayout(this);
        work = split;
        both.addView(split, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        split.addView(buildStage());
        controls = Ui.column(this);
        split.addView(controls);

        // playback
        LinearLayout tr = Ui.row(this);
        tr.setPadding(dp(20), dp(4), dp(20), dp(4));
        timeNow = Ui.text(this, "0:00.00", 14, Ui.FG, true);
        tr.addView(timeNow, Ui.lp(0, Ui.WRAP, 1));
        View b5 = skip(R.drawable.ic_rotate_ccw, "Back 5 seconds");
        b5.setOnClickListener(v -> nudge(-5));
        tr.addView(b5);
        playBtn = Ui.iconButton(this, R.drawable.ic_play, "Play");
        playBtn.setBackground(Ui.ripple(this, Ui.RAISED, 23));
        playBtn.setOnClickListener(v -> togglePlay());
        tr.addView(playBtn, Ui.margins(Ui.lp(dp(46), dp(46)), this, 8, 0, 8, 0));
        View f5 = skip(R.drawable.ic_rotate_cw, "Forward 5 seconds");
        f5.setOnClickListener(v -> nudge(5));
        tr.addView(f5);
        timeEnd = Ui.text(this, "0:00.00", 14, Ui.MUTED, false);
        timeEnd.setGravity(Gravity.END);
        tr.addView(timeEnd, Ui.lp(0, Ui.WRAP, 1));
        controls.addView(tr);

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
                setMark(kind.equals("cutA") ? "cutFrom" : kind.equals("cutB") ? "cutTo" : kind, t);
                if (tool == TRIM) syncTiles();
            }
        });
        controls.addView(timeline, Ui.lp(Ui.MATCH, Ui.WRAP));

        panelScroll = new ScrollView(this);
        panelScroll.setVerticalScrollBarEnabled(false);
        panel = Ui.column(this);
        panel.setPadding(0, dp(6), 0, dp(10));
        panelScroll.addView(panel);
        controls.addView(panelScroll);

        fileList = Ui.column(this);
        controls.addView(Ui.line(this));
        toolbar = Ui.row(this);
        toolbar.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (int i = 0; i < TOOLS.length; i++) {
            int n = i;
            LinearLayout t = Ui.column(this);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Ui.ripple(this, 0, 12));
            t.addView(Ui.icon(this, TOOL_ICONS[i], Ui.MUTED, 22));
            TextView l = Ui.text(this, TOOLS[i], 12, Ui.MUTED, true);
            l.setPadding(0, dp(5), 0, 0);
            t.addView(l, Ui.lp(Ui.WRAP, Ui.WRAP));
            t.setOnClickListener(v -> {
                Ui.tick(v);
                if (n == CROP) openCrop();
                else openTool(n);
            });
            Ui.press(t);
            toolbar.addView(t, Ui.lp(0, dp(56), 1));
        }
        controls.addView(toolbar);
        arrange(getResources().getConfiguration());
        openTool(TRIM);
        updateStatus();
        updateResult();
        return root;
    }

    /** A circular arrow with the number of seconds inside. */
    private View skip(int icon, String what) {
        FrameLayout f = new FrameLayout(this);
        f.setLayoutParams(Ui.lp(dp(46), dp(46)));
        f.addView(Ui.icon(this, icon, Ui.FG, 27), new FrameLayout.LayoutParams(dp(27), dp(27), Gravity.CENTER));
        TextView n = Ui.text(this, "5", 10, Ui.FG, true);
        n.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER);
        f.addView(n, p);
        f.setBackground(Ui.ripple(this, 0, 23));
        Ui.describe(f, what);
        Ui.press(f);
        return f;
    }

    private View buildStage() {
        stage = new FrameLayout(this);
        stage.setBackgroundColor(Ui.BLACK);
        video = new VideoView(this);
        stage.addView(video, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        cropMask = new CropView(this, false);
        cropMask.rect = null;
        stage.addView(cropMask, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        cover = new ImageView(this);
        cover.setBackground(Ui.round(this, Ui.SURFACE, 12));
        cover.setClipToOutline(true);
        cover.setVisibility(View.GONE);
        stage.addView(cover, new FrameLayout.LayoutParams(dp(150), dp(150), Gravity.CENTER));
        placeholder = Ui.text(this, "", 14.5f, Ui.MUTED, false);
        placeholder.setGravity(Gravity.CENTER);
        placeholder.setPadding(dp(32), 0, dp(32), 0);
        stage.addView(placeholder, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));

        // while converting, the picture itself fills with colour
        FrameLayout cb = new FrameLayout(this);
        cb.setBackgroundColor(Ui.BLACK);
        cb.setClickable(true);
        convertArt = new ThumbView(this);
        cb.addView(convertArt, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        LinearLayout ct = Ui.column(this);
        ct.setGravity(Gravity.CENTER);
        ct.setBackground(Ui.round(this, 0xCC0C0E10, 14));
        ct.setPadding(dp(22), dp(14), dp(22), dp(14));
        convertPct = Ui.text(this, "", 30, Ui.FG, true);
        convertPct.setGravity(Gravity.CENTER);
        ct.addView(convertPct);
        convertWhat = Ui.text(this, "", 13.5f, Ui.MUTED, false);
        convertWhat.setGravity(Gravity.CENTER);
        convertWhat.setMaxWidth(dp(220));
        Form.ellipsize(convertWhat, 1);
        convertWhat.setPadding(0, dp(4), 0, 0);
        ct.addView(convertWhat);
        cb.addView(ct, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER));
        cb.setVisibility(View.GONE);
        convertBox = cb;
        stage.addView(cb, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        stage.setOnClickListener(v -> togglePlay());
        video.setOnPreparedListener(p -> {
            mp = p;
            Item it = current;
            if (it != null) seek(it.pos, true);
        });
        video.setOnCompletionListener(p -> {
            playing = false;
            showPlaying();
        });
        video.setOnErrorListener((p, what, extra) -> {
            placeholder.setText("This phone can't play this format, but you can still edit and convert it.");
            placeholder.setVisibility(View.VISIBLE);
            playing = false;
            showPlaying();
            return true;
        });
        return stage;
    }

    /** Preview above the controls, or beside them when the phone is sideways. */
    private void arrange(Configuration c) {
        boolean wide = c.screenWidthDp > c.screenHeightDp;
        split.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        stage.setLayoutParams(wide ? Ui.lp(0, Ui.MATCH, 1) : Ui.lp(Ui.MATCH, 0, 1));
        controls.setLayoutParams(wide ? Ui.lp(0, Ui.MATCH, 1) : Ui.lp(Ui.MATCH, Ui.WRAP));
        panelScroll.setLayoutParams(wide ? Ui.lp(Ui.MATCH, 0, 1) : Ui.lp(Ui.MATCH, dp(Math.max(172, Math.min(270, c.screenHeightDp * .27f)))));
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        arrange(c);
    }

    private void showPlaying() {
        Ui.setIcon(playBtn, playing ? R.drawable.ic_pause : R.drawable.ic_play, Ui.FG);
        Ui.describe(playBtn, playing ? "Pause" : "Play");
    }

    // ───────────────────────────────────────────── tools
    private void openTool(int n) {
        tool = n;
        panel.removeAllViews();
        panelScroll.scrollTo(0, 0);
        Form f = new Form(this, panel, this::optionChanged);
        switch (n) {
            case TRIM: trimPanel(f); break;
            case ADJUST: adjustPanel(f); break;
            case FORMAT: formatPanel(f); break;
            case TAGS: tagsPanel(f); break;
            default: filesPanel(f); break;
        }
        panel.setAlpha(0);
        panel.animate().alpha(1).setDuration(160).start();
        syncToolbar();
    }

    private void optionChanged() {
        refreshRows();
        updateResult();
        applyPreviewParams();
        syncToolbar();
    }

    /** The open tool is yellow; a dot marks tools that change something. */
    private void syncToolbar() {
        if (toolbar == null) return;
        Item it = current;
        EditEngine.EditOpts d = new EditEngine.EditOpts();
        boolean[] used = new boolean[TOOLS.length];
        if (it != null) {
            used[TRIM] = !(it.start + it.end + it.cutFrom + it.cutTo).isEmpty();
            used[CROP] = it.crop != null;
        }
        used[ADJUST] = EditEngine.num(o.volume, 0) != 0 || EditEngine.num(o.speed, 1) != 1 || EditEngine.num(o.fadeIn, 0) > 0
                || EditEngine.num(o.fadeOut, 0) > 0 || o.normalize || o.mute || !o.rotate.equals(d.rotate);
        for (int i = 0; i < TOOLS.length; i++) {
            LinearLayout t = (LinearLayout) toolbar.getChildAt(i);
            boolean on = i == tool;
            Ui.setIcon((ImageView) t.getChildAt(0), TOOL_ICONS[i], on ? Ui.ACCENT : used[i] ? Ui.FG : Ui.MUTED);
            TextView l = (TextView) t.getChildAt(1);
            l.setTextColor(on ? Ui.ACCENT : used[i] ? Ui.FG : Ui.MUTED);
            android.graphics.drawable.Drawable dot = null;
            if (used[i]) {
                android.graphics.drawable.GradientDrawable g = Ui.round(this, Ui.ACCENT, 3);
                g.setSize(dp(5), dp(5));
                dot = g;
            }
            android.graphics.drawable.Drawable even = null;
            if (dot != null) {                                  // same room on the left keeps the label centred
                android.graphics.drawable.GradientDrawable g = Ui.round(this, 0, 3);
                g.setSize(dp(5), dp(5));
                even = g;
            }
            l.setCompoundDrawablesWithIntrinsicBounds(even, null, dot, null);
            l.setCompoundDrawablePadding(dp(4));
            t.setSelected(on);
        }
    }

    private Runnable tiles = () -> {
    };

    private void syncTiles() {
        tiles.run();
    }

    private void trimPanel(Form f) {
        LinearLayout box = Ui.column(this);
        panel.addView(box);
        tiles = () -> {
            box.removeAllViews();
            Item it = current;
            boolean cut = it != null && !(it.cutFrom + it.cutTo).isEmpty();
            LinearLayout r = Ui.row(this);
            r.addView(tile("start", "Start", "0:00.00"), Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 10, 0));
            r.addView(tile("end", "End", it != null && it.info != null && it.info.duration != null ? EditEngine.hms(it.info.duration) : "End"), Ui.lp(0, Ui.WRAP, 1));
            box.addView(r, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 16, 4, 16, 0));
            if (cut) {
                LinearLayout c = Ui.row(this);
                c.addView(tile("cutFrom", "Remove from", "Not set"), Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 10, 0));
                c.addView(tile("cutTo", "Remove to", "Not set"), Ui.lp(0, Ui.WRAP, 1));
                box.addView(c, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 16, 10, 16, 0));
            }
            LinearLayout a = Ui.row(this);
            Btn mid = new Btn(this, cut ? "Keep the middle" : "Cut out a middle part", cut ? R.drawable.ic_undo_2 : R.drawable.ic_scissors, Btn.TONAL).small();
            mid.setOnClickListener(v -> {
                if (it == null || it.info == null || it.info.duration == null) return;
                if (cut) it.cutFrom = it.cutTo = "";
                else {
                    double d = it.info.duration, len = Math.max(.2, d * .15), p = currentPos();
                    double at = p < d * .05 || p > d - len ? (d - len) / 2 : p;      // from the playhead, or the middle when it sits at an end
                    it.cutFrom = EditEngine.hms(at);
                    it.cutTo = EditEngine.hms(at + len);
                }
                marksChanged();
            });
            a.addView(mid);
            if (it != null && !(it.start + it.end + it.cutFrom + it.cutTo).isEmpty()) {
                Btn reset = new Btn(this, "Reset", 0, Btn.GHOST).small();
                reset.setOnClickListener(v -> {
                    it.start = it.end = it.cutFrom = it.cutTo = "";
                    marksChanged();
                });
                a.addView(reset, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 8, 0, 0, 0));
            }
            box.addView(a, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 16, 12, 16, 6));
        };
        tiles.run();
        f.toggle("Play only what's kept", null, () -> keptOnly, v -> keptOnly = v);
        f.toggle("Instant cut, no quality loss", "Cuts land on the nearest keyframe and other edits are ignored", () -> o.fastCopy, v -> o.fastCopy = v);
    }

    /** Shows one trim time. Tap to type it, or use the button to take the time under the playhead. */
    private View tile(String key, String label, String fallback) {
        String v = mark(key);
        LinearLayout r = Ui.row(this);
        r.setBackground(Ui.ripple(this, Ui.SURFACE, 12));
        r.setPadding(dp(14), dp(8), dp(4), dp(8));
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, label, 13, Ui.MUTED, false));
        TextView t = Ui.text(this, v.isEmpty() ? fallback : v, 17, v.isEmpty() ? Ui.MUTED : key.startsWith("cut") ? Ui.RED : Ui.ACCENT, true);
        t.setPadding(0, dp(3), 0, 0);
        col.addView(t);
        r.addView(col, Ui.lp(0, Ui.WRAP, 1));
        ImageView here = Ui.iconButton(this, R.drawable.ic_map_pin, label + " at the playhead");
        Ui.setIcon(here, R.drawable.ic_map_pin, Ui.MUTED);
        here.setOnClickListener(x -> {
            Ui.tick(x);
            markHere(key);
        });
        r.addView(here);
        r.setOnClickListener(x -> {
            if (current == null) return;
            Sheet.input(this, label, "Seconds, or minutes and seconds like 1:23.5", "0:00.00", v, Sheet.CODE, "Set", s -> {
                if (!s.isEmpty() && safeTime(s) == null) {
                    toast("That isn't a time. Try 1:23.5");
                    return;
                }
                putMark(key, s);
                marksChanged();
            });
        });
        return r;
    }

    private String mark(String key) {
        Item it = current;
        if (it == null) return "";
        switch (key) {
            case "start": return it.start;
            case "end": return it.end;
            case "cutFrom": return it.cutFrom;
            default: return it.cutTo;
        }
    }

    private void putMark(String key, String v) {
        Item it = current;
        if (it == null) return;
        switch (key) {
            case "start": it.start = v; break;
            case "end": it.end = v; break;
            case "cutFrom": it.cutFrom = v; break;
            default: it.cutTo = v; break;
        }
        edited(it);
    }

    private void setMark(String key, double t) {
        putMark(key, fmtMark(key, t));
        updateResult();
        syncToolbar();
    }

    private void marksChanged() {
        if (current != null) edited(current);
        syncTimelineMarks();
        syncTiles();
        updateResult();
        syncToolbar();
    }

    /** Changed after converting: it can be converted again. */
    private void edited(Item it) {
        if (!it.done && !it.problem) return;
        it.done = it.problem = false;
        it.pct = 0;
        it.state = "Ready";
        bindRow(it);
        updateStatus();
    }

    private void adjustPanel(Form f) {
        f.slider("Volume", -30, 30, 0.5, " dB", 0, false, () -> o.volume, v -> o.volume = v);
        f.slider("Speed", 0.25, 4, 0.05, "×", 1, false, () -> o.speed, v -> o.speed = v);
        f.slider("Fade in", 0, 15, 0.1, " s", 0, false, () -> o.fadeIn, v -> o.fadeIn = v);
        f.slider("Fade out", 0, 15, 0.1, " s", 0, false, () -> o.fadeOut, v -> o.fadeOut = v);
        f.toggle("Even out loudness", "Every file plays at a similar volume", () -> o.normalize, v -> o.normalize = v);
        String[] rot = EditEngine.ROTATE.keySet().toArray(new String[0]);
        f.select("Rotate or flip", new String[]{"No", "90° right", "90° left", "Upside down", "Mirror left and right", "Mirror top and bottom"}, rot, () -> o.rotate, v -> o.rotate = v);
        f.toggle("Remove the sound", null, () -> o.mute, v -> o.mute = v);
    }

    private static final String[] FORMAT_LABELS = {"MP3", "M4A (AAC)", "Opus", "OGG Vorbis", "FLAC (lossless)", "WAV (uncompressed)", "ALAC (Apple lossless)", "AAC", "MP4 (H.264)",
            "MP4 (H.265)", "MKV (H.264)", "WebM (VP9)", "MOV (H.264)", "Animated GIF", "Same as the original"};

    private static String formatLabel(String key) {
        for (int i = 0; i < EditEngine.FORMATS.length; i++) if (EditEngine.FORMATS[i][0].equals(key)) return FORMAT_LABELS[i];
        return key;
    }

    private void pickFormat() {
        Sheet s = new Sheet(this).title("Convert to");
        for (int i = 0; i < EditEngine.FORMATS.length; i++) {
            String k = EditEngine.FORMATS[i][0];
            if (i == 0) s.heading("Audio");
            if (k.equals("mp4")) s.heading("Video");
            if (k.equals("same")) s.divider();
            s.item(0, FORMAT_LABELS[i], null, Ui.FG, k.equals(o.format), () -> {
                o.format = k;
                for (Item it : items) edited(it);
                optionChanged();
                if (tool == FORMAT) openTool(FORMAT);
            });
        }
        s.show();
    }

    /** Only the settings that matter for the chosen format. */
    private void formatPanel(Form f) {
        f.add(new ValueRow(this, 0, "Convert to", formatLabel(o.format), this::pickFormat));
        Item it = current;
        String key = it != null && it.info != null ? EditEngine.resolveKey(o, it.name, it.info) : o.format;
        boolean gif = key.equals("gif"), audio = EditEngine.AUDIO_KEYS.contains(key), lossless = key.equals("flac") || key.equals("wav") || key.equals("alac");
        if (gif) {
            f.slider("Width", 120, 1280, 10, " px", 480, true, () -> o.gifWidth, v -> o.gifWidth = v);
            f.slider("Frames per second", 4, 30, 1, "", 12, true, () -> o.gifFps, v -> o.gifFps = v);
        } else {
            if (!audio) {
                f.select("Height", new String[]{"Original", "2160p (4K)", "1920p", "1440p", "1350p", "1080p", "720p", "480p", "360p", "240p"},
                        new String[]{"Original", "2160", "1920", "1440", "1350", "1080", "720", "480", "360", "240"}, () -> o.vHeight, v -> o.vHeight = v);
                f.select("Frame rate", new String[]{"Original", "60 fps", "50 fps", "30 fps", "25 fps", "24 fps", "15 fps"}, new String[]{"Original", "60", "50", "30", "25", "24", "15"}, () -> o.vFps, v -> o.vFps = v);
                f.slider("Compression", 0, 51, 1, "", 23, true, () -> o.crf, v -> o.crf = v);
                f.select("Encoding speed", java.util.Arrays.copyOf(SettingsActivity.SPEED_L, 7), java.util.Arrays.copyOf(SettingsActivity.SPEED_V, 7), () -> o.preset, v -> o.preset = v);
            }
            if (!lossless) f.select("Audio quality", RATES_L, RATES_V, () -> o.aBitrate, v -> o.aBitrate = v);
            f.select("Sample rate", SettingsActivity.RATE_L, SettingsActivity.RATE_V, () -> o.aRate, v -> o.aRate = v);
            f.select("Channels", new String[]{"Original", "Stereo", "Mono"}, null, () -> o.aChannels, v -> o.aChannels = v);
            if (!audio) f.note("Lower compression looks better and makes a bigger file. When nothing changes the picture, the video is copied as it is.");
        }
    }

    private void tagsPanel(Form f) {
        String same = "Same as file";
        f.text("Title", null, "Title", same, Sheet.TEXT, () -> o.title, v -> o.title = v);
        f.text("Artist", null, "Artist", same, Sheet.TEXT, () -> o.artist, v -> o.artist = v);
        f.text("Album", null, "Album", same, Sheet.TEXT, () -> o.album, v -> o.album = v);
        f.text("Date", null, "2026", same, Sheet.TEXT, () -> o.date, v -> o.date = v);
        f.text("Genre", null, "Genre", same, Sheet.TEXT, () -> o.genre, v -> o.genre = v);
        f.add(new ValueRow(this, 0, "Cover picture", o.cover.isEmpty() ? same : "New picture", () -> {
            Runnable pick = () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), REQ_COVER);
            if (o.cover.isEmpty()) {
                pick.run();
                return;
            }
            new Sheet(this).title("Cover picture").item(R.drawable.ic_image, "Choose another picture", null, pick)
                    .item(R.drawable.ic_undo_2, "Go back to the file's own", null, () -> {
                        o.cover = "";
                        openTool(TAGS);
                    }).show();
        }));
        f.toggle("Keep the file's other tags", null, () -> o.keepMeta, v -> o.keepMeta = v);
        f.toggle("Keep the existing cover", "For MP3, M4A and FLAC", () -> o.keepCover, v -> o.keepCover = v);
    }

    private void filesPanel(Form f) {
        if (fileList.getParent() != null) ((LinearLayout) fileList.getParent()).removeView(fileList);
        panel.addView(fileList);
        f.action(R.drawable.ic_plus, "Add files", null, this::pickFiles);
        f.add(new ValueRow(this, 0, "Save to", Storage.label(mgr.destUri), () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), REQ_TREE)));
        if (items.size() > 1) f.note("Each file keeps its own trim and crop. The other settings apply to all of them.");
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
            toast(it == null ? "Add a video first" : "Still reading the file");
            return;
        }
        if (!it.info.hasVideo) {
            toast("This file has no picture to crop");
            return;
        }
        pausePlayback();
        CropDialog.show(this, it.local.getAbsolutePath(), it.info, it.pos, it.crop, c -> {
            it.crop = c;
            edited(it);
            if (c != null && EditEngine.AUDIO_KEYS.contains(EditEngine.resolveKey(o, it.name, it.info))) {
                o.format = "mp4";
                if (tool == FORMAT) openTool(FORMAT);
                toast("Output switched to MP4 video");
            }
            syncToolbar();
            refreshRows();
            updateStatus();
            updateResult();
        });
    }

    private void syncCrop() {
        Item it = current;
        boolean video = it != null && it.info != null && it.info.hasVideo;
        CropDialog.Crop c = video ? it.crop : null;
        if (video) cropMask.setSize(it.info.dispW(), it.info.dispH());
        cropMask.rect = c == null || CropMath.isFull(c.rect) ? null : c.rect;
        cropMask.invalidate();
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
        name.setText(it.name);
        openTool(tool);
        mp = null;
        if (it.info == null || it.local == null) {
            timeline.clear("");
            placeholder.setText(it.failed ? "This file can't be read. It may be damaged, or not a video or song." : "Reading the file");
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
            showCover(it);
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

    private void showCover(Item it) {
        boolean art = it.coverArt != null;
        if (art) cover.setImageBitmap(it.coverArt);
        else cover.setImageDrawable(Ui.drawable(this, R.drawable.ic_music, Ui.ACCENT));
        cover.setScaleType(art ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        int p = art ? 0 : dp(50);
        cover.setPadding(p, p, p, p);
    }

    private void highlight(Item it) {
        if (it.row != null) it.row.setBackground(Ui.ripple(this, it == current && items.size() > 1 ? Ui.SURFACE : 0, 0));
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
                    if (it == current && it.coverArt != null) showCover(it);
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
                        byte[] png = EditEngine.frame(this, path, t + info.duration / n / 2, dp(80));
                        Bitmap b = png.length > 0 ? BitmapFactory.decodeByteArray(png, 0, png.length) : null;
                        if (b == null) continue;
                        main.post(() -> {
                            it.thumbT.add(new double[]{t});
                            it.thumbs.add(b);
                            if (it == current) timeline.addThumb(t, b);
                            if (it.thumbs.size() == 1) bindRow(it);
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
        showPlaying();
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
        if (playBtn != null) showPlaying();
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
        if (key.equals("cutFrom") && it.cutTo.trim().isEmpty()) it.cutTo = EditEngine.hms(Math.min(dur, t + 5));
        if (key.equals("cutTo") && it.cutFrom.trim().isEmpty()) it.cutFrom = EditEngine.hms(Math.max(0, t - 5));
        putMark(key, fmtMark(key, t));
        marksChanged();
    }

    private void updateTime() {
        Item it = current;
        Double dur = it != null && it.info != null ? it.info.duration : null;
        timeNow.setText(EditEngine.hms(it != null ? it.pos : 0));
        timeEnd.setText(dur == null ? "" : EditEngine.hms(dur));
    }

    private void updateResult() {
        syncCrop();
        Item it = current;
        if (it == null || it.info == null) {
            result.setText(it == null ? "" : it.failed ? "Can't be read" : "Reading the file");
            result.setTextColor(Ui.MUTED);
            return;
        }
        try {
            EditEngine.EditOpts x = optsFor(it);
            List<Double[]> segs = EditEngine.keepSegments(x, it.info.duration);
            Double kept = EditEngine.keptDuration(segs, it.info.duration);
            double sp = Math.min(4.0, Math.max(0.25, EditEngine.num(x.speed, 1.0)));
            int[] sz = EditEngine.outSize(x, it.name, it.info);
            String out = outName(it);
            result.setText("Makes " + out.substring(out.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT).replace("WEBM", "WebM") + (kept == null ? "" : ", " + EditEngine.hms(kept / sp)) + (sz == null ? "" : ", " + sz[0] + " × " + sz[1]));
            result.setTextColor(Ui.MUTED);
        } catch (IllegalArgumentException e) {
            result.setText(e.getMessage());
            result.setTextColor(Ui.RED);
        }
    }

    // ───────────────────────────────────────────── files
    private void pickFiles() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*", "image/gif", "application/ogg"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(i, REQ_FILES);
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
        buildRow(it);
        if (current == null) select(it);
        else if (tool != FILES) openTool(FILES);
        updateStatus();
        new Thread(() -> {
            try {
                File dir = new File(new File(getNoBackupFilesDir(), "edit"), it.id);
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
                File f = new File(dir, it.name);
                main.post(() -> {
                    it.state = "Copying";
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
                    it.state = String.valueOf(e.getMessage()).contains("ENOSPC") ? "The phone is full. Free some space and add it again." : "Can't be opened. It may have been moved or deleted.";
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
        if (o.title.isEmpty()) o.title = info.tags.getOrDefault("title", "");
        if (o.artist.isEmpty()) o.artist = info.tags.getOrDefault("artist", "");
        if (o.album.isEmpty()) o.album = info.tags.getOrDefault("album", "");
        if (o.date.isEmpty()) o.date = info.tags.getOrDefault("date", "");
        if (o.genre.isEmpty()) o.genre = info.tags.getOrDefault("genre", "");
        if (tool == TAGS) openTool(TAGS);
    }

    private void buildRow(Item it) {
        LinearLayout r = Ui.row(this);
        r.setPadding(dp(16), dp(8), dp(6), dp(8));
        it.art = new ThumbView(this);
        r.addView(it.art, Ui.lp(dp(72), dp(44)));
        LinearLayout col = Ui.column(this);
        TextView t = Ui.text(this, it.name, 15, Ui.FG, true);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        col.addView(t);
        it.sub = Ui.text(this, "", 13, Ui.MUTED, false);
        Form.ellipsize(it.sub, 2);
        it.sub.setPadding(0, dp(4), 0, 0);
        col.addView(it.sub);
        r.addView(col, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 12, 0, 4, 0));
        View more = Ui.iconButton(this, R.drawable.ic_ellipsis_vertical, "Actions for " + it.name);
        more.setOnClickListener(v -> fileSheet(it));
        r.addView(more);
        r.setOnClickListener(v -> select(it));
        it.row = r;
        fileList.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP));
        for (Item x : items) highlight(x);
        bindRow(it);
    }

    private void fileSheet(Item it) {
        Sheet s = new Sheet(this).title(it.name);
        if (it.done) {
            s.item(R.drawable.ic_square_play, "Open the result", it.outputs.get(0)[0], () -> open(it));
            s.item(R.drawable.ic_share_2, "Share the result", null, () -> share(it));
        }
        if (it.problem) s.item(R.drawable.ic_triangle_alert, "What went wrong", null, () -> Sheet.log(this, "What went wrong", it.state));
        s.item(R.drawable.ic_x, "Take off the list", "The original file isn't deleted", () -> removeItem(it)).show();
    }

    private void removeItem(Item it) {
        if (it == converting) {
            toast("This file is being converted. Tap Stop first.");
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
            timeline.clear("");
            name.setText("Edit and convert");
        } else if (current == null) select(items.get(0));
        for (Item x : items) highlight(x);
        updateStatus();
        updateResult();
    }

    private void bindRow(Item it) {
        if (it.sub == null) return;
        String d = it.info == null || it.failed || it.problem || it.done || it == converting ? "" : EditEngine.hms(it.info.duration) + ", " + it.info.describe();
        it.sub.setText(d.isEmpty() ? it.state : d);
        it.sub.setTextColor(it.failed || it.problem ? Ui.RED : it.done ? Ui.GREEN : Ui.MUTED);
        boolean conv = it == converting && running;
        it.art.setArt(it.coverArt != null ? it.coverArt : it.thumbs.isEmpty() ? null : it.thumbs.get(0), it.info != null && it.info.hasVideo ? R.drawable.ic_film : R.drawable.ic_music);
        it.art.setState(conv ? (float) it.pct / 100 : 1, conv && it.pct <= 0, true);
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
        int ready = 0;
        for (Item it : items) if (it.info != null && !it.failed && !it.done) ready++;
        boolean any = !items.isEmpty();
        work.setVisibility(any ? View.VISIBLE : View.GONE);
        blank.setVisibility(any ? View.GONE : View.VISIBLE);
        go.setVisibility(any ? View.VISIBLE : View.GONE);
        go.setText(running ? "Stop" : ready > 1 ? "Convert " + ready : "Convert").setStyle(running ? Btn.TONAL : Btn.PRIMARY);
        if (running && stopRequested) go.setText("Stopping");
        go.setEnabled(!(running && stopRequested));
        go.setIcon(running ? R.drawable.ic_x : 0);
        Item c = converting;
        convertBox.setVisibility(running ? View.VISIBLE : View.GONE);
        if (running) {
            boolean known = c != null && c.pct > 0;
            convertPct.setText(known ? Math.round(c.pct) + "%" : "Starting");
            convertWhat.setText(c == null ? "" : outName(c));
            convertArt.setState(known ? (float) c.pct / 100 : 0, !known, true);
        }
    }

    /** Puts the frame you were looking at, cropped like the result, behind the progress. */
    private void showConvertArt(Item it, EditEngine.EditOpts x) {
        Bitmap b = it.coverArt;
        if (it.info.hasVideo) try {
            byte[] png = EditEngine.frame(this, it.local.getAbsolutePath(), Math.min(it.pos, Math.max(0, (it.info.duration == null ? 0 : it.info.duration) - .3)), 540);
            b = png.length > 0 ? BitmapFactory.decodeByteArray(png, 0, png.length) : null;
            if (b != null && x.crop != null) {
                int l = (int) (x.crop[0] * b.getWidth()), t = (int) (x.crop[1] * b.getHeight());
                b = Bitmap.createBitmap(b, l, t, Math.max(1, Math.min(b.getWidth() - l, (int) (x.crop[2] * b.getWidth()))), Math.max(1, Math.min(b.getHeight() - t, (int) (x.crop[3] * b.getHeight()))));
            }
        } catch (Exception ignored) {
            // the percentage is enough on its own
        }
        Bitmap art = b;
        main.post(() -> {
            float w = art == null ? 16 : art.getWidth(), h = art == null ? 9 : art.getHeight(), k = Math.min(stage.getWidth() / w, stage.getHeight() / h);
            convertArt.setLayoutParams(new FrameLayout.LayoutParams(Math.round(w * k), Math.round(h * k), Gravity.CENTER));
            convertArt.setArt(art, it.info.hasVideo ? R.drawable.ic_film : R.drawable.ic_music);
            convertArt.setState(0, true, false);
        });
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
                Sheet s = new Sheet(this).title("Check the settings").message(it.name + "\n\n" + e.getMessage());
                s.button("OK", 0, Btn.PRIMARY, null);
                s.show();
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
                it.problem = false;
                showConvertArt(it, snap);
                if (stopRequested) break;
                main.post(() -> {
                    it.state = "Converting";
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
                        it.state = "Saving";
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
                        it.state = "Saved as " + fSaved[0] + (fNotes.isEmpty() ? "" : ". " + fNotes.get(0));
                    } else {
                        it.problem = !fErr.equals("Stopped");
                        it.state = fErr;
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
                if (stopRequested) toast("Stopped");
                else finished(todo, dest);
                if (isFinishing() || isDestroyed())
                    for (Item it : items) if (it.local != null) Storage.deleteTree(it.local.getParentFile());
            });
        }).start();
    }

    private void finished(List<Item> todo, String dest) {
        Item ok = null, bad = null;
        int n = 0;
        for (Item it : todo) {
            if (it.done) {
                n++;
                ok = it;
            } else if (it.problem) bad = it;
        }
        if (ok == null) {
            if (bad == null) return;
            Sheet s = new Sheet(this).title("Couldn't convert this file").message(bad.name);
            s.add(Sheet.code(this, bad.state));
            s.button("Close", 0, Btn.TONAL, null);
            s.show();
            return;
        }
        Item it = ok;
        Sheet s = new Sheet(this).title(n == 1 ? "Saved" : "Saved " + n + " files")
                .message((n == 1 ? it.outputs.get(0)[0] + "\n" : "") + "In " + Storage.label(dest) + (bad == null ? "" : ".\n" + (todo.size() - n) + " couldn't be converted. See Files."));
        if (n == 1) {
            s.button("Open", R.drawable.ic_square_play, Btn.PRIMARY, () -> open(it));
            s.button("Share", R.drawable.ic_share_2, Btn.TONAL, () -> share(it));
        } else s.button("Show files", R.drawable.ic_files, Btn.PRIMARY, () -> openTool(FILES));
        s.show();
    }

    private void stopConverting() {
        stopRequested = true;
        go.setText("Stopping").setEnabled(false);
        new Thread(() -> {                     // keeps asking, in case FFmpeg was only just starting
            for (int i = 0; i < 100 && running; i++) {
                Item c = converting;
                if (c != null) EditEngine.cancel(c);
                android.os.SystemClock.sleep(100);
            }
        }).start();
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
                openTool(TAGS);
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
            openTool(FILES);
        }
    }
}
