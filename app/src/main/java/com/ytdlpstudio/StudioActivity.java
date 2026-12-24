package com.ytdlpstudio;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** The video editor. */
public final class StudioActivity extends Activity implements TrackView.Host, StageView.Host, Player.Listener {
    static final String EXTRA_PROJECT = "project", EXTRA_URIS = "uris", EXTRA_KIND = "kind", EXTRA_GIF = "gif";
    /** Making a sticker for this pack (its id), starting with just words, or making an existing sticker again. */
    static final String EXTRA_STICKER = "sticker", EXTRA_WORDS = "words", EXTRA_REPLACE = "replace";
    private static final int REQ_MEDIA = 51, REQ_SOUND = 52, REQ_MIC = 53;
    private static final int CLIPS = 0, LAYER = 1, REPLACE = 2, COLLAGE = 4;

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Shared and never stopped, because the last save and cover may still be running when the editor closes. */
    private static final ExecutorService disk = Executors.newSingleThreadExecutor();
    private Project p;
    private Player player;
    private Strips strips;
    private String kind = "", id = "";
    private final ArrayDeque<String> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private String before;
    private int importAs = CLIPS;
    private boolean atEnd;
    private boolean exporting;

    private LinearLayout root, body, side, lower, tools, header;
    private FrameLayout stageBox, area, panel, inspector;
    private HorizontalScrollView toolScroll;
    private SurfaceView surface;
    private StageView stage;
    private TrackView track;
    private LayerStrip layers;
    private SoundStage meter;
    private final PhotoTools photos = new PhotoTools(this);
    private final SoundTools sounds = new SoundTools(this);
    private boolean gif;
    private String sticker, replace;
    private View blank, transport, back;
    private TextView now, all, title;
    private ImageView play, undoBtn, redoBtn, expand;
    private Btn export;
    private boolean full, panelOpen;
    private Runnable panelCancel, panelDone;
    private android.view.Surface window;
    private int winW, winH;
    private AudioManager.OnAudioFocusChangeListener focus;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextArt.init(this);
        String want = b != null ? b.getString("id") : getIntent().getStringExtra(EXTRA_PROJECT);
        p = want == null ? null : Projects.load(this, want);
        boolean fresh = p == null;
        if (fresh) {
            p = new Project();
            String from = getIntent().getComponent() == null ? "" : getIntent().getComponent().getClassName(), k = getIntent().getStringExtra(EXTRA_KIND);
            p.kind = k != null ? k : from.endsWith("PhotoEdit") ? "photo" : from.endsWith("SoundEdit") ? "audio" : "video";
            sticker = getIntent().getStringExtra(EXTRA_STICKER);
            p.clear = photo() || sticker != null;                 // around a sticker there's nothing
            p.name = (sticker != null ? "Sticker " : photo() ? "Photo " : audio() ? "Sound " : "Video ") + new java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(new java.util.Date());
        } else Projects.sweep(this, p);
        gif = getIntent().getBooleanExtra(EXTRA_GIF, false);
        sticker = getIntent().getStringExtra(EXTRA_STICKER);
        replace = getIntent().getStringExtra(EXTRA_REPLACE);
        strips = new Strips(this, dp(60), () -> {
            track.invalidate();
            layers.fill();
            thumbs(inspector);
            thumbs(panel);
        });
        setContentView(build());
        arrange();
        makePlayer();
        refresh();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (b == null) {
            List<Uri> uris = incoming(getIntent());
            if (!uris.isEmpty()) bring(uris, audio() ? SOUND_AS : CLIPS, true);
            else if (fresh && getIntent().getBooleanExtra(EXTRA_WORDS, false)) {
                p.pw = p.ph = 1000;
                refresh();
                root.post(() -> addText(1.9f));
            }
        }
        int gone = Projects.missing(p);
        if (gone > 0) new Sheet(this).title(gone == 1 ? "One file is missing" : gone + " files are missing").message("They were removed from the phone's storage, so those parts stay empty. The rest of the project works as usual.").show();
        track.post(track::fit);
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("id", p.id);
    }

    private static List<Uri> incoming(Intent in) {
        List<Uri> l = new ArrayList<>();
        ArrayList<String> s = in.getStringArrayListExtra(EXTRA_URIS);
        if (s != null) for (String u : s) l.add(Uri.parse(u));
        if (Intent.ACTION_SEND.equals(in.getAction())) {
            Uri u = in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) l.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(in.getAction())) {
            ArrayList<Uri> m = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (m != null) l.addAll(m);
        }
        return l;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (player != null) player.pause();
        save();
        if (player != null && !exporting && any() && !audio()) {
            File f = Projects.cover(this, p.id);
            player.snapshot(b -> {
                if (b != null) disk.execute(() -> {
                    try (OutputStream os = new FileOutputStream(f)) {
                        float k = 480f / Math.max(b.getWidth(), b.getHeight());
                        Bitmap c = Bitmap.createBitmap(Math.max(1, (int) (b.getWidth() * k)), Math.max(1, (int) (b.getHeight() * k)), Bitmap.Config.ARGB_8888);
                        android.graphics.Canvas q = new android.graphics.Canvas(c);
                        q.drawColor(Ui.RAISED);
                        q.drawBitmap(b, null, new android.graphics.RectF(0, 0, c.getWidth(), c.getHeight()), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
                        c.compress(Bitmap.CompressFormat.JPEG, 85, os);
                    } catch (Exception ignored) {
                    }
                });
            });
        }
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (player != null) player.close();
        strips.close();
        if (p.clips.isEmpty() && p.layers.isEmpty() && p.sounds.isEmpty() && undo.isEmpty()) {
            String gone = p.id;
            disk.execute(() -> Projects.delete(getApplicationContext(), gone));
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (full) fullscreen(false);
        else if (panelOpen) closePanel(false);
        else if (!id.isEmpty()) onSelect("", "");
        else super.onBackPressed();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    void say(String s) {
        Snack.show(this, s);
    }

    private boolean photo() {
        return p.kind.equals("photo");
    }

    private boolean audio() {
        return p.kind.equals("audio");
    }

    /** Small pictures arrive one by one; the ones on screen are redrawn. */
    private static void thumbs(View v) {
        if (v instanceof LayerThumb) v.invalidate();
        else if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) thumbs(((ViewGroup) v).getChildAt(i));
    }

    /** Whether there's something to work on yet. */
    private boolean any() {
        return photo() ? p.pw > 0 : audio() ? !p.sounds.isEmpty() : !p.clips.isEmpty();
    }

    // ───────────────────────────────────────────── for the tools in other files
    Player player() {
        return player;
    }

    Strips strips() {
        return strips;
    }

    String selected() {
        return id;
    }

    /** The canvas changed shape. */
    void restage() {
        stageBox.requestLayout();
    }

    /** A change that may come from an open panel (then it's part of the panel's undo step) or stand on its own. */
    void quick(Runnable r) {
        if (panelOpen) {
            set(r);
            touched();
        } else change(r);
    }

    /** Puts a new layer at the playhead. */
    void time(Project.Layer l) {
        if (photo()) {
            l.len = 3 * Project.SEC;
            return;
        }
        l.start = Math.min(time(), Math.max(0, p.total() - Project.SEC));
        l.len = Math.min(3 * Project.SEC, Math.max(Project.SEC, p.total() - l.start));
    }

    /** What the sound controls act on. */
    Project.Look heard() {
        Project.Sound a = sound();
        Project.Layer l = layer();
        return a != null ? a : l != null ? l.hasAudio ? l : null : current() != null && current().hasAudio ? current() : null;
    }

    void pickForCollage() {
        if (panelOpen) closePanel(true);
        pick(COLLAGE);
    }

    // ───────────────────────────────────────────── player
    private void makePlayer() {
        player = new Player(this, this);
        player.blind = audio();
        player.set(p);
        if (window != null) player.window(window, winW, winH);
    }

    @Override
    public void onTime(long t) {
        track.time(t);
        clock(t);
        stage.invalidate();
        if (audio()) meter.push(player.playing() ? player.left : 0, player.playing() ? player.right : 0);
    }

    @Override
    public void onPlaying(boolean on) {
        Ui.setIcon(play, on ? R.drawable.ic_pause : R.drawable.ic_play, Ui.FG);
        Ui.describe(play, on ? "Pause" : "Play");
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (on) {
            focus = f -> {
                if (f < 0 && player != null) player.pause();
            };
            am.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        } else {
            if (focus != null) am.abandonAudioFocus(focus);
            follow();
        }
    }

    @Override
    public void onTrouble(String what) {
        android.util.Log.w("Studio", what);
        say(what);
    }

    private void clock(long t) {
        now.setText(stamp(t));
        all.setText(stamp(p.total()));
    }

    static String stamp(long us) {
        long t = us / 100_000, s = t / 10;
        return s >= 3600 ? String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format(java.util.Locale.US, "%d:%02d.%d", s / 60, s % 60, t % 10);
    }

    // ───────────────────────────────────────────── layout
    private View build() {
        root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);

        header = Ui.row(this);
        header.setPadding(dp(6), dp(5), dp(14), dp(5));
        View x = Ui.iconButton(this, R.drawable.ic_chevron_left, "Back");
        x.setOnClickListener(v -> finish());
        header.addView(x);
        title = Ui.text(this, p.name, 16, Ui.FG, true);
        Form.ellipsize(title, 1);
        title.setPadding(dp(4), dp(12), dp(8), dp(12));
        title.setOnClickListener(v -> Sheet.input(this, "Project name", null, "Name", p.name, Sheet.TEXT, "Save", s -> {
            if (s.isEmpty()) return;
            p.name = s;
            title.setText(s);
            later();
        }));
        header.addView(title, Ui.lp(0, Ui.WRAP, 1));
        undoBtn = Ui.iconButton(this, R.drawable.ic_undo_2, "Undo");
        undoBtn.setOnClickListener(v -> step(undo, redo));
        header.addView(undoBtn);
        redoBtn = Ui.iconButton(this, R.drawable.ic_redo_2, "Redo");
        redoBtn.setOnClickListener(v -> step(redo, undo));
        header.addView(redoBtn);
        export = new Btn(this, getIntent().getStringExtra(EXTRA_STICKER) != null ? "Sticker" : "Export", 0, Btn.PRIMARY).small();
        export.setOnClickListener(v -> {
            if (sticker != null) stickerSheet();
            else exportSheet();
        });
        header.addView(export, Ui.margins(Ui.lp(Ui.WRAP, dp(40)), this, 8, 0, 0, 0));
        root.addView(header);

        // preview
        stageBox = new FrameLayout(this) {
            @Override
            protected void onMeasure(int w, int h) {
                super.onMeasure(w, h);
                float W = getMeasuredWidth() - dp(full ? 0 : 20), H = getMeasuredHeight() - dp(full ? 0 : 8);
                double a = p.aspect();
                int cw = (int) Math.min(W, H * a) / 2 * 2, ch = (int) Math.min(H, W / a) / 2 * 2;
                for (View v : new View[]{surface, stage}) v.measure(MeasureSpec.makeMeasureSpec(Math.max(2, cw), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(Math.max(2, ch), MeasureSpec.EXACTLY));
            }
        };
        surface = new SurfaceView(this);
        surface.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder h) {
            }

            @Override
            public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {
                window = h.getSurface();
                winW = w;
                winH = hh;
                if (player != null) player.window(window, w, hh);
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder h) {
                window = null;
                if (player != null) player.noWindow();
            }
        });
        stageBox.addView(surface, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER));
        stage = new StageView(this, this);
        stageBox.addView(stage, new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.CENTER));
        meter = new SoundStage(this);
        meter.setVisibility(audio() ? View.VISIBLE : View.GONE);
        if (audio()) {
            surface.setVisibility(View.GONE);
            stage.setVisibility(View.GONE);
        }
        stageBox.addView(meter, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        LinearLayout e = photo() ? Ui.empty(this, R.drawable.ic_image, "Start with a photo", "Or with an empty canvas, and put photos, words and shapes on it.")
                : audio() ? Ui.empty(this, R.drawable.ic_audio_lines, "Start with a song or recording", "The sound of a video works too.")
                : Ui.empty(this, gif ? R.drawable.ic_image_play : R.drawable.ic_clapperboard, gif ? "Pick a video for your GIF" : "Start with a video or picture", gif ? "Cut it to the best moment, add words if you like, and export." : "Add as many as you like, then cut, arrange and style them.");
        LinearLayout bs = Ui.row(this);
        Btn add = new Btn(this, photo() ? "Open photos" : audio() ? "Open sound" : "Add media", R.drawable.ic_plus, Btn.PRIMARY);
        add.setOnClickListener(v -> onAdd());
        bs.addView(add, Ui.lp(Ui.WRAP, dp(50)));
        if (photo() || audio()) {
            Btn two = new Btn(this, photo() ? "Empty canvas" : "Record", photo() ? R.drawable.ic_square : R.drawable.ic_mic, Btn.TONAL);
            two.setOnClickListener(v -> {
                if (photo()) blankCanvas();
                else voice();
            });
            bs.addView(two, Ui.margins(Ui.lp(Ui.WRAP, dp(50)), this, 10, 0, 0, 0));
        }
        e.addView(bs, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 22, 0, 0));
        e.setBackgroundColor(Ui.BG);
        e.setClickable(true);
        blank = e;
        stageBox.addView(e, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));

        // playback
        LinearLayout t = Ui.row(this);
        t.setPadding(dp(16), 0, dp(6), 0);
        LinearLayout tl = Ui.row(this);
        now = Ui.text(this, "0:00.0", 13.5f, Ui.FG, true);
        all = Ui.text(this, "0:00.0", 13.5f, Ui.MUTED, false);
        all.setPadding(dp(8), 0, 0, 0);
        tl.addView(now);
        tl.addView(all);
        t.addView(tl, Ui.lp(0, Ui.WRAP, 1));
        View start = Ui.iconButton(this, R.drawable.ic_skip_back, "Go to start");
        start.setOnClickListener(v -> go(0));
        t.addView(start);
        play = Ui.iconButton(this, R.drawable.ic_play, "Play");
        play.setBackground(Ui.ripple(this, Ui.RAISED, 23));
        play.setOnClickListener(v -> toggle());
        t.addView(play, Ui.margins(Ui.lp(dp(46), dp(46)), this, 6, 0, 6, 0));
        View end = Ui.iconButton(this, R.drawable.ic_skip_forward, "Go to end");
        end.setOnClickListener(v -> go(p.total()));
        t.addView(end);
        LinearLayout tr = Ui.row(this);
        tr.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        View cam = Ui.iconButton(this, R.drawable.ic_camera, "Save this picture");
        cam.setOnClickListener(v -> savePicture());
        if (!audio()) tr.addView(cam);
        expand = Ui.iconButton(this, R.drawable.ic_maximize_2, "Full screen");
        expand.setOnClickListener(v -> fullscreen(!full));
        if (!audio()) tr.addView(expand);
        t.addView(tr, Ui.lp(0, Ui.WRAP, 1));
        transport = t;

        // timeline, tools, panels
        track = new TrackView(this, this, strips);
        tools = Ui.row(this);
        toolScroll = new HorizontalScrollView(this);
        toolScroll.setHorizontalScrollBarEnabled(false);
        toolScroll.addView(tools);
        back = Ui.iconButton(this, R.drawable.ic_chevron_down, "Done with this item");
        back.setBackground(Ui.ripple(this, Ui.SURFACE, 12));
        back.setOnClickListener(v -> onSelect("", ""));
        LinearLayout bar = Ui.row(this);
        bar.addView(back, Ui.margins(Ui.lp(dp(40), dp(52)), this, 10, 0, 0, 0));
        bar.addView(toolScroll, Ui.lp(0, Ui.MATCH, 1));
        lower = Ui.column(this);
        layers = new LayerStrip(this, () -> open("Layers", photos.layers(), false), () -> pick(LAYER));
        lower.addView(photo() ? layers : track, Ui.lp(Ui.MATCH, 0, 1));
        lower.addView(Ui.line(this));
        lower.addView(bar, Ui.lp(Ui.MATCH, dp(66)));
        panel = new FrameLayout(this);
        panel.setBackgroundColor(Ui.BG);
        panel.setVisibility(View.GONE);
        panel.setClickable(true);
        area = new FrameLayout(this);
        area.addView(lower);
        area.addView(panel);
        inspector = new FrameLayout(this);
        body = new LinearLayout(this);
        side = Ui.column(this);
        root.addView(body, Ui.lp(Ui.MATCH, 0, 1));
        return root;
    }

    private boolean large() {
        return Ui.large(this);
    }

    private boolean wide() {
        Configuration c = getResources().getConfiguration();
        return c.screenWidthDp > c.screenHeightDp * 1.05f;
    }

    /**
     * Phone: preview, timeline, tools; a tool's panel covers the timeline. Phone on its side: preview left, the rest right.
     * Tablet: everything for the selected item stays open beside or below the timeline.
     */
    private void arrange() {
        Configuration c = getResources().getConfiguration();
        body.removeAllViews();
        side.removeAllViews();
        for (View v : new View[]{side, stageBox, transport, area, inspector}) if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
        boolean l = large(), w = wide(), ph = photo();
        transport.setVisibility(ph ? View.GONE : View.VISIBLE);
        inspector.setVisibility(l && !full ? View.VISIBLE : View.GONE);
        area.setVisibility(full ? View.GONE : View.VISIBLE);
        header.setVisibility(full ? View.GONE : View.VISIBLE);
        if (l && w) {                                   // tablet on its side
            body.setOrientation(LinearLayout.VERTICAL);
            LinearLayout top = Ui.row(this);
            top.setGravity(Gravity.FILL_VERTICAL);
            side.addView(stageBox, Ui.lp(Ui.MATCH, 0, 1));
            side.addView(transport);
            top.addView(side, Ui.lp(0, Ui.MATCH, 1));
            top.addView(inspector, Ui.lp(dp(Math.min(420, c.screenWidthDp * .36f)), Ui.MATCH));
            body.addView(top, Ui.lp(Ui.MATCH, 0, 1));
            body.addView(area, Ui.lp(Ui.MATCH, dp(ph ? 142 : Math.max(210, Math.min(330, c.screenHeightDp * .36f)))));
        } else if (w) {                                 // phone on its side
            body.setOrientation(LinearLayout.HORIZONTAL);
            side.addView(transport);
            side.addView(area, Ui.lp(Ui.MATCH, 0, 1));
            body.addView(stageBox, Ui.lp(0, Ui.MATCH, 1));
            body.addView(side, Ui.lp(full ? Ui.WRAP : 0, Ui.MATCH, full ? 0 : 1.15f));
        } else {
            body.setOrientation(LinearLayout.VERTICAL);
            if (audio()) {                              // the timeline is what matters here
                body.addView(stageBox, Ui.lp(Ui.MATCH, dp(Math.max(130, c.screenHeightDp * .22f))));
                body.addView(transport);
                body.addView(area, Ui.lp(Ui.MATCH, 0, 1));
                if (l) body.addView(inspector, Ui.lp(Ui.MATCH, dp(Math.max(270, c.screenHeightDp * .34f))));
                if (l && panelOpen) closePanel(true);
                inspect();
                return;
            }
            body.addView(stageBox, Ui.lp(Ui.MATCH, 0, 1));
            body.addView(transport);
            if (l) {
                body.addView(area, Ui.lp(Ui.MATCH, dp(ph ? 142 : c.screenHeightDp * .25f)));
                body.addView(inspector, Ui.lp(Ui.MATCH, dp(Math.max(270, c.screenHeightDp * (ph ? .31f : .27f)))));
            } else body.addView(area, Ui.lp(Ui.MATCH, areaHeight(panelOpen)));
        }
        if (l && panelOpen) closePanel(true);
        inspect();
    }

    /** On phones the photo gets the room while no panel is open. */
    private int areaHeight(boolean open) {
        float h = getResources().getConfiguration().screenHeightDp;
        return dp(photo() && !open ? 142 : Math.max(238, Math.min(330, h * .37f)));
    }

    private void roomFor(boolean open) {
        if (!photo() || large() || wide() || area.getLayoutParams() == null) return;
        int h = areaHeight(open);
        if (area.getLayoutParams().height == h) return;
        area.getLayoutParams().height = h;
        area.requestLayout();
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        arrange();
        toolbar();
        // landscape phones lose the side panel in full screen, so it is rebuilt either way
    }

    private void fullscreen(boolean on) {
        full = on;
        Ui.setIcon(expand, on ? R.drawable.ic_minimize_2 : R.drawable.ic_maximize_2, Ui.FG);
        Ui.describe(expand, on ? "Leave full screen" : "Full screen");
        View d = getWindow().getDecorView();
        d.setSystemUiVisibility(on ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION : 0);
        arrange();
        stage.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    // ───────────────────────────────────────────── playing & moving
    private void toggle() {
        if (p.total() == 0 || photo()) return;
        if (player.playing()) player.pause();
        else player.play();
    }

    private void go(long t) {
        player.seek(t);
        track.time(player.position());
        clock(player.position());
        stage.invalidate();
        follow();
    }

    @Override
    public Project project() {
        return p;
    }

    @Override
    public long time() {
        return player == null ? 0 : player.position();
    }

    @Override
    public void onScrub(long t, boolean done) {
        if (player.playing()) player.pause();
        player.seek(t);
        clock(t);
        stage.invalidate();
        if (done) follow();
    }

    /** Tablets show the controls of the clip on screen; when that changes, so do they. */
    private void follow() {
        Project.Clip c = current();
        if (large() && id.isEmpty() && c != null && !c.id.equals(inspected)) inspect();
    }

    private String inspected = "";

    @Override
    public void onTapEmpty() {
        if (!id.isEmpty()) onSelect("", "");
        else toggle();
    }

    // ───────────────────────────────────────────── selection
    @Override
    public void onSelect(String k, String i) {
        if (panelOpen) closePanel(true);
        kind = k;
        id = i;
        track.select(k, i);
        stage.select(k, i);
        Project.Layer l = layer();
        if (l != null && (time() < l.start || time() >= l.end())) go(l.start + Math.min(l.len / 2, 400_000));     // bring it on screen
        Project.Clip c = clip();
        if (c != null) {
            int n = p.clips.indexOf(c);
            long a = p.startOf(n) + p.transAfter(n - 1), b = p.startOf(n) + c.dur() - p.transAfter(n);
            if (time() < a || time() >= b) go(Math.max(a, Math.min(b - 1000, time())));
        }
        toolbar();
        inspect();
    }

    private Project.Clip clip() {
        if (kind.equals("clip")) for (Project.Clip c : p.clips) if (c.id.equals(id)) return c;
        return null;
    }

    Project.Layer layer() {
        if (kind.equals("layer")) for (Project.Layer c : p.layers) if (c.id.equals(id)) return c;
        return null;
    }

    Project.Sound sound() {
        if (kind.equals("sound")) for (Project.Sound c : p.sounds) if (c.id.equals(id)) return c;
        return null;
    }

    /** The selected clip, or the one on screen. */
    private Project.Clip current() {
        Project.Clip c = clip();
        int i = p.clipAt(time());
        return c != null ? c : i < 0 ? null : p.clips.get(i);
    }

    // ───────────────────────────────────────────── changes & undo
    @Override
    public void onBegin() {
        if (player.playing()) player.pause();
        if (before == null) before = p.json();
    }

    @Override
    public void onLive(long show) {
        player.set(p);
        if (show >= 0) {
            player.seek(show);
            clock(show);
        }
        track.invalidate();
        stage.invalidate();
        if (photo()) layers.fill();
    }

    @Override
    public void onCommit() {
        String was = before;
        before = null;
        p.layOut();
        if (was != null && !was.equals(p.json())) {
            undo.push(was);
            while (undo.size() > 80) undo.removeLast();
            redo.clear();
            later();
        }
        refresh();
    }

    /** One complete change. */
    void change(Runnable r) {
        onBegin();
        r.run();
        onCommit();
    }

    private void step(ArrayDeque<String> from, ArrayDeque<String> to) {
        if (panelOpen) closePanel(true);
        if (from.isEmpty()) return;
        String name = p.name;
        to.push(p.json());
        try {
            p = Project.parse(from.pop());
        } catch (org.json.JSONException e) {
            return;
        }
        p.name = name;
        if (clip() == null && layer() == null && sound() == null) onSelect("", "");
        later();
        refresh();
        inspect();
    }

    /** Brings everything on screen in line with the project. */
    private void refresh() {
        player.set(p);
        boolean any = any();
        blank.setVisibility(any ? View.GONE : View.VISIBLE);
        if (!audio()) surface.setVisibility(any ? View.VISIBLE : View.INVISIBLE);
        if (photo()) {
            layers.fill();
            layers.setVisibility(any ? View.VISIBLE : View.INVISIBLE);
        }
        stageBox.requestLayout();
        for (ImageView v : new ImageView[]{undoBtn, redoBtn}) {
            boolean on = !(v == undoBtn ? undo : redo).isEmpty();
            v.setEnabled(on);
            v.setAlpha(on ? 1 : .32f);
        }
        export.setEnabled(any);
        long t = Math.min(time(), p.total());
        track.time(t);
        clock(t);
        track.invalidate();
        stage.invalidate();
        toolbar();
    }

    private void later() {
        main.removeCallbacks(save);
        main.postDelayed(save, 900);
    }

    private final Runnable save = this::save;

    private void save() {
        main.removeCallbacks(save);
        if (p.clips.isEmpty() && p.layers.isEmpty() && p.sounds.isEmpty() && undo.isEmpty()) return;
        Project copy = p.copy();
        disk.execute(() -> {
            try {
                Projects.save(getApplicationContext(), copy);
            } catch (java.io.IOException e) {
                main.post(() -> say("The project couldn't be saved. Is the phone full?"));
            }
        });
    }

    // ───────────────────────────────────────────── toolbar
    private String shown = "-";

    private void tool(int icon, String label, Runnable r) {
        tool(icon, label, Ui.FG, r);
    }

    private void tool(int icon, String label, int color, Runnable r) {
        LinearLayout t = Ui.column(this);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.ripple(this, 0, 12));
        t.addView(Ui.icon(this, icon, color, 22));
        TextView l = Ui.text(this, label, 12, color == Ui.FG ? Ui.MUTED : color, true);
        l.setSingleLine(true);
        l.setPadding(dp(3), dp(6), dp(3), 0);
        t.addView(l, Ui.lp(Ui.WRAP, Ui.WRAP));
        t.setMinimumWidth(dp(66));
        t.setOnClickListener(v -> {
            Ui.tick(v);
            r.run();
        });
        Ui.press(t);
        tools.addView(t, Ui.lp(Ui.WRAP, Ui.MATCH));
    }

    private void toolbar() {
        Project.Clip c = clip();
        Project.Layer l = layer();
        Project.Sound s = sound();
        String want = photo() ? "photo" + (l != null ? l.kind + l.hidden : any()) : audio() && s == null ? "audio" + any() : c != null ? "clip" + c.image + (c.vol == 0) + c.fill + c.hasAudio : l != null ? l.kind : s != null ? "sound" : p.clips.isEmpty() ? "empty" : "root";
        back.setVisibility(c != null || l != null || s != null ? View.VISIBLE : View.GONE);
        tools.setPadding(back.getVisibility() == View.VISIBLE ? 0 : dp(8), 0, dp(8), 0);
        if (want.equals(shown)) return;
        boolean slide = !shown.equals("-") && !want.startsWith("clip") || !shown.startsWith("clip");
        shown = want;
        tools.removeAllViews();
        boolean big = large();
        if (photo()) photoTools(l);
        else if (c != null) {
            tool(R.drawable.ic_split, "Split", this::split);
            tool(R.drawable.ic_arrow_left_to_line, "Cut before", () -> trimHere(true));
            tool(R.drawable.ic_arrow_right_to_line, "Cut after", () -> trimHere(false));
            if (!c.image) tool(R.drawable.ic_gauge, "Speed", () -> open("Speed", speed(), true));
            if (c.hasAudio) tool(c.vol == 0 ? R.drawable.ic_volume_x : R.drawable.ic_volume_2, "Volume", () -> open("Volume", volume(), true));
            if (c.hasAudio) tool(R.drawable.ic_audio_waveform, "Sound", () -> open("Pitch and tone", sounds.tone(), true));
            tool(R.drawable.ic_wand_sparkles, "Filters", () -> open("Filters", filters(), true));
            tool(R.drawable.ic_sliders_horizontal, "Adjust", () -> open("Adjust", adjust(), true));
            tool(R.drawable.ic_palette, "Colours", () -> open("Colours", photos.colours(), true));
            tool(R.drawable.ic_spline, "Curves", () -> open("Curves", photos.curves(), true));
            tool(R.drawable.ic_crop, "Crop", this::crop);
            tool(R.drawable.ic_rotate_cw, "Turn", () -> change(() -> clip().turns = (clip().turns + 1) % 4));
            tool(R.drawable.ic_flip_horizontal_2, "Mirror", () -> change(() -> clip().flipH = !clip().flipH));
            tool(c.fill ? R.drawable.ic_shrink : R.drawable.ic_expand, c.fill ? "Fit" : "Fill", () -> change(() -> {
                Project.Clip k = clip();
                k.fill = !k.fill;
                k.x = k.y = k.angle = 0;
                k.scale = 1;
            }));
            tool(R.drawable.ic_copy, "Duplicate", this::duplicate);
            if (!c.image) {
                tool(R.drawable.ic_snowflake, "Freeze", this::freeze);
                tool(R.drawable.ic_rewind, "Reverse", this::reverse);
            }
            if (c.hasAudio) tool(R.drawable.ic_audio_lines, "Take sound", this::takeSound);
            tool(R.drawable.ic_refresh_cw, "Replace", () -> pick(REPLACE));
            tool(R.drawable.ic_blend, "Opacity", () -> open("Opacity", opacity(), false));
            tool(R.drawable.ic_trash_2, "Delete", Ui.RED, this::onDelete);
        } else if (l != null) {
            if (l.kind.equals("text")) {
                tool(R.drawable.ic_pencil, "Edit", this::onEditText);
                tool(R.drawable.ic_type, "Style", () -> open("Text style", textStyle(), false));
            }
            if (l.kind.equals("shape")) tool(R.drawable.ic_palette, "Colour", () -> open("Shape colour", shapeStyle(), false));
            tool(R.drawable.ic_sparkles, "Animate", () -> open("Animation", animate(), false));
            if (l.kind.equals("video") || l.kind.equals("image")) {
                tool(R.drawable.ic_wand_sparkles, "Filters", () -> open("Filters", filters(), false));
                tool(R.drawable.ic_sliders_horizontal, "Adjust", () -> open("Adjust", adjust(), false));
                tool(R.drawable.ic_palette, "Colours", () -> open("Colours", photos.colours(), false));
                tool(R.drawable.ic_spline, "Curves", () -> open("Curves", photos.curves(), false));
                if (l.kind.equals("image")) {
                    tool(R.drawable.ic_scissors, "Cut out", photos::cutOut);
                    tool(R.drawable.ic_bandage, "Retouch", photos::retouch);
                    tool(R.drawable.ic_crop, "Crop", photos::cropLayer);
                }
                tool(R.drawable.ic_pipette, "Green screen", () -> open("Cut out a colour", cutOut(), false));
                tool(R.drawable.ic_frame, "Frame", () -> open("Frame", photos.frame(), false));
                tool(R.drawable.ic_droplets, "Effects", () -> open("Effects", photos.effects(), false));
                tool(R.drawable.ic_flip_horizontal_2, "Mirror", () -> change(() -> layer().flipH = !layer().flipH));
            }
            if (l.kind.equals("video") && l.hasAudio) tool(R.drawable.ic_volume_2, "Volume", () -> open("Volume", volume(), false));
            if (l.kind.equals("video") && l.hasAudio) tool(R.drawable.ic_audio_waveform, "Sound", () -> open("Pitch and tone", sounds.tone(), false));
            tool(R.drawable.ic_blend, "Blend", () -> open("Blend", photos.blend(), false));
            tool(R.drawable.ic_bring_to_front, "Arrange", photos::arrangeSheet);
            tool(R.drawable.ic_split, "Split", this::split);
            tool(R.drawable.ic_copy, "Duplicate", this::duplicate);
            tool(R.drawable.ic_trash_2, "Delete", Ui.RED, this::onDelete);
        } else if (s != null) {
            tool(R.drawable.ic_volume_2, "Volume", () -> open("Volume", volume(), false));
            tool(R.drawable.ic_split, "Split", this::split);
            tool(R.drawable.ic_arrow_left_to_line, "Cut before", () -> trimHere(true));
            tool(R.drawable.ic_arrow_right_to_line, "Cut after", () -> trimHere(false));
            tool(R.drawable.ic_audio_waveform, "Sound", () -> open("Pitch and tone", sounds.tone(), false));
            tool(R.drawable.ic_gauge, "Speed", () -> open("Speed", speed(), false));
            tool(R.drawable.ic_sparkles, "Clean up", sounds::cleanSheet);
            tool(R.drawable.ic_copy, "Duplicate", this::duplicate);
            if (audio()) tool(R.drawable.ic_fold_horizontal, "Cut and close", Ui.RED, this::closeGap);
            tool(R.drawable.ic_trash_2, "Delete", Ui.RED, this::onDelete);
        } else if (audio()) {
            if (any()) {
                tool(R.drawable.ic_split, "Split", this::split);
                tool(R.drawable.ic_scissors, "Edit", () -> {
                    Project.Sound k = soundHere();
                    if (k != null) onSelect("sound", k.id);
                    else say("Move the playhead over a sound");
                });
            }
            tool(R.drawable.ic_plus, "Add sound", this::onAddSound);
            tool(R.drawable.ic_mic, "Record", this::voice);
        } else if (!p.clips.isEmpty()) {
            tool(R.drawable.ic_scissors, "Edit", () -> {
                Project.Clip k = current();
                if (k != null) onSelect("clip", k.id);
            });
            tool(R.drawable.ic_split, "Split", this::split);
            tool(R.drawable.ic_music, "Music", this::onAddSound);
            tool(R.drawable.ic_type, "Text", this::addText);
            tool(R.drawable.ic_picture_in_picture_2, "Overlay", () -> pick(LAYER));
            tool(R.drawable.ic_shapes, "Shapes", this::shapes);
            tool(R.drawable.ic_brush, "Draw", photos::draw);
            tool(R.drawable.ic_wand_sparkles, "Filters", () -> open("Filters", filters(), true));
            tool(R.drawable.ic_sliders_horizontal, "Adjust", () -> open("Adjust", adjust(), true));
            if (!big) tool(R.drawable.ic_proportions, "Canvas", () -> open("Canvas", canvas(), false));
            tool(R.drawable.ic_mic, "Voice", this::voice);
            tool(R.drawable.ic_plus, "Add clip", () -> pick(CLIPS));
        }
        toolScroll.scrollTo(0, 0);
        if (slide) {
            tools.setAlpha(0);
            tools.setTranslationY(dp(10));
            tools.animate().alpha(1).translationY(0).setDuration(170).setInterpolator(new DecelerateInterpolator()).start();
        }
    }

    private void photoTools(Project.Layer l) {
        if (!any()) {
            tool(R.drawable.ic_images, "Open photos", this::onAdd);
            tool(R.drawable.ic_square, "Empty canvas", this::blankCanvas);
            tool(R.drawable.ic_layout_grid, "Collage", this::pickForCollage);
            return;
        }
        boolean image = l != null && l.kind.equals("image");
        if (l == null) {
            tool(R.drawable.ic_image_plus, "Add photo", () -> pick(LAYER));
            tool(R.drawable.ic_type, "Text", this::addText);
            tool(R.drawable.ic_brush, "Draw", photos::draw);
            tool(R.drawable.ic_shapes, "Shapes", this::shapes);
            tool(R.drawable.ic_crop, "Crop", photos::cropAll);
            tool(R.drawable.ic_wand_sparkles, "Filters", () -> open("Filters", filters(), false));
            tool(R.drawable.ic_sliders_horizontal, "Adjust", () -> open("Adjust", adjust(), false));
            tool(R.drawable.ic_palette, "Colours", () -> open("Colours", photos.colours(), false));
            tool(R.drawable.ic_spline, "Curves", () -> open("Curves", photos.curves(), false));
            tool(R.drawable.ic_proportions, "Canvas", () -> open("Canvas", photos.canvas(), false));
            tool(R.drawable.ic_layout_grid, "Collage", () -> open("Collage", photos.collage(), false));
            tool(R.drawable.ic_rotate_cw, "Turn", () -> change(() -> Frame.turn(p)));
            tool(R.drawable.ic_flip_horizontal_2, "Mirror", () -> change(() -> Frame.mirror(p, false)));
            tool(R.drawable.ic_flip_vertical_2, "Flip", () -> change(() -> Frame.mirror(p, true)));
            return;
        }
        if (l.kind.equals("text")) {
            tool(R.drawable.ic_pencil, "Edit", this::onEditText);
            tool(R.drawable.ic_type, "Style", () -> open("Text style", textStyle(), false));
        }
        if (l.kind.equals("shape")) tool(R.drawable.ic_palette, "Colour", () -> open("Shape colour", shapeStyle(), false));
        if (image) {
            tool(R.drawable.ic_scissors, "Cut out", photos::cutOut);
            tool(R.drawable.ic_bandage, "Retouch", photos::retouch);
            tool(R.drawable.ic_crop, "Crop", photos::cropLayer);
            tool(R.drawable.ic_wand_sparkles, "Filters", () -> open("Filters", filters(), false));
            tool(R.drawable.ic_sliders_horizontal, "Adjust", () -> open("Adjust", adjust(), false));
            tool(R.drawable.ic_palette, "Colours", () -> open("Colours", photos.colours(), false));
            tool(R.drawable.ic_spline, "Curves", () -> open("Curves", photos.curves(), false));
            tool(R.drawable.ic_frame, "Frame", () -> open("Frame", photos.frame(), false));
        }
        tool(R.drawable.ic_blend, "Blend", () -> open("Blend", photos.blend(), false));
        tool(R.drawable.ic_droplets, "Effects", () -> open("Effects", photos.effects(), false));
        if (image) tool(R.drawable.ic_pipette, "Green screen", () -> open("Cut out a colour", cutOut(), false));
        tool(R.drawable.ic_bring_to_front, "Arrange", photos::arrangeSheet);
        tool(R.drawable.ic_rotate_cw, "Turn", () -> change(() -> layer().angle = (layer().angle + 90 + 540) % 360 - 180));
        tool(R.drawable.ic_flip_horizontal_2, "Mirror", () -> change(() -> layer().flipH = !layer().flipH));
        tool(R.drawable.ic_flip_vertical_2, "Flip", () -> change(() -> layer().flipV = !layer().flipV));
        tool(R.drawable.ic_copy, "Duplicate", this::duplicate);
        if (image) tool(R.drawable.ic_refresh_cw, "Replace", () -> pick(REPLACE));
        tool(R.drawable.ic_trash_2, "Delete", Ui.RED, this::onDelete);
    }

    private static final int[][] CANVASES = {{1080, 1080}, {1080, 1350}, {1080, 1920}, {1920, 1080}, {2480, 3508}, {512, 512}};

    private void blankCanvas() {
        String[] n = {"Square", "Portrait post", "Story", "Wide", "A4 page", "Sticker"}, sub = new String[n.length];
        for (int i = 0; i < n.length; i++) sub[i] = CANVASES[i][0] + " × " + CANVASES[i][1];
        Sheet.choose(this, "Empty canvas", n, sub, -1, i -> {
            change(() -> {
                p.pw = CANVASES[i][0];
                p.ph = CANVASES[i][1];
            });
            inspect();
        });
    }

    private Project.Sound soundHere() {
        for (Project.Sound k : p.sounds) if (time() >= k.start && time() < k.end()) return k;
        return null;
    }

    /** Drops everything of the selected item before (or after) the playhead. */
    private void trimHere(boolean before) {
        long t = time();
        Project.Clip c = clip();
        Project.Sound k = sound();
        if (c != null) {
            int i = p.clips.indexOf(c);
            long at = t - p.startOf(i);
            if (at < Project.MIN_CLIP || c.dur() - at < Project.MIN_CLIP) {
                say("Move the playhead to where the cut should be");
                return;
            }
            long src = c.srcAt(at);
            change(() -> {
                if (before) c.in = src;
                else c.out = src;
            });
            go(before ? p.startOf(i) : p.startOf(i) + c.dur() - 1000);
        } else if (k != null) {
            if (t - k.start < Project.MIN_CLIP || k.end() - t < Project.MIN_CLIP) {
                say("Move the playhead to where the cut should be");
                return;
            }
            long src = k.in + Math.round((t - k.start) * (double) k.speed);
            change(() -> {
                if (before) {
                    k.in = src;
                    k.start = t;
                } else k.out = src;
            });
        }
    }

    /** Removes a sound and moves everything after it up. */
    private void closeGap() {
        Project.Sound k = sound();
        if (k == null) return;
        long at = k.start, len = k.dur();
        change(() -> {
            p.sounds.remove(k);
            for (Project.Sound o : p.sounds) if (o.start >= at) o.start = Math.max(at, o.start - len);
            kind = id = "";
        });
        onSelect("", "");
        go(Math.min(at, p.total()));
    }

    // ───────────────────────────────────────────── panels
    /** Shows one tool over the timeline. Its changes are a single undo step; the cross takes them back. */
    private void open(String name, View content, boolean allClips) {
        if (content == null) return;
        if (large()) {                                  // already visible beside the timeline: just point at it
            View v = inspector.findViewWithTag(name);
            if (v != null) {
                reveal(v);
                return;
            }
        }
        if (panelOpen) closePanel(true);
        onBegin();
        String start = before;
        LinearLayout col = Ui.column(this);
        LinearLayout top = Ui.row(this);
        top.setPadding(dp(6), dp(2), dp(6), dp(2));
        View no = Ui.iconButton(this, R.drawable.ic_x, "Cancel " + name.toLowerCase(java.util.Locale.ROOT));
        no.setOnClickListener(v -> closePanel(false));
        top.addView(no);
        TextView t = Ui.text(this, name, 15.5f, Ui.FG, true);
        t.setGravity(Gravity.CENTER);
        top.addView(t, Ui.lp(0, Ui.WRAP, 1));
        View yes = Ui.iconButton(this, R.drawable.ic_check, "Apply " + name.toLowerCase(java.util.Locale.ROOT));
        Ui.setIcon((ImageView) yes, R.drawable.ic_check, Ui.ACCENT);
        yes.setOnClickListener(v -> closePanel(true));
        top.addView(yes);
        col.addView(top);
        col.addView(Ui.line(this));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(content);
        col.addView(sv, Ui.lp(Ui.MATCH, 0, 1));
        if (allClips && p.clips.size() > 1) col.addView(toAll(name), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 16, 4, 16, 10));
        panel.removeAllViews();
        panel.addView(col);
        panel.setVisibility(View.VISIBLE);
        panel.setTranslationY(area.getHeight());
        panel.animate().translationY(0).setDuration(220).setInterpolator(new DecelerateInterpolator(1.8f)).start();
        panelOpen = true;
        roomFor(true);
        panelCancel = () -> {
            try {
                Project q = Project.parse(start);
                q.name = p.name;
                p = q;
            } catch (org.json.JSONException ignored) {
            }
        };
        panelDone = null;
    }

    void closePanel(boolean keep) {
        if (!panelOpen) return;
        panelOpen = false;
        roomFor(false);
        Runnable done = panelDone;
        panelDone = null;
        if (done != null) done.run();
        if (!keep) panelCancel.run();
        onCommit();
        panel.animate().translationY(area.getHeight()).setDuration(160).withEndAction(() -> {
            if (!panelOpen) {
                panel.setVisibility(View.GONE);
                panel.removeAllViews();
            }
        }).start();
    }

    private void reveal(View v) {
        View s = v;
        while (s.getParent() instanceof View && !(s instanceof ScrollView) && !(s instanceof HorizontalScrollView)) s = (View) s.getParent();
        android.graphics.Rect r = new android.graphics.Rect(0, 0, v.getWidth(), v.getHeight());
        v.requestRectangleOnScreen(r);
        v.setBackground(Ui.round(this, Ui.SURFACE, 14, Ui.ACCENT, 1.5f));
        v.postDelayed(() -> v.setBackground(Ui.round(this, Ui.SURFACE, 14)), 700);
    }

    private Btn toAll(String name) {
        Btn b = new Btn(this, "Use on all clips", R.drawable.ic_layers, Btn.TONAL).small();
        b.setOnClickListener(v -> {
            Project.Clip k = current();
            if (k == null) return;
            boolean step = before == null;
            if (step) onBegin();
            for (Project.Clip o : p.clips) if (o != k) switch (name) {
                case "Speed":
                    if (!o.image) o.speed = k.speed;
                    break;
                case "Volume": o.vol = k.vol; break;
                case "Filters":
                    o.filter = k.filter;
                    o.filterAmt = k.filterAmt;
                    break;
                case "Colours": o.hsl = k.hsl.clone(); break;
                case "Curves": o.curve = k.curve.clone(); break;
                case "Pitch and tone": o.tone = k.tone.clone(); break;
                default: o.adj = k.adj.clone();
            }
            if (step) onCommit();
            else onLive(-1);
            say(name + " used on all " + p.clips.size() + " clips");
        });
        return b;
    }

    // ───────────────────────────────────────────── tablets: everything at once
    private void card(LinearLayout into, String name, View v, boolean allClips, boolean across) {
        if (v == null) return;
        LinearLayout c = Ui.column(this);
        c.setTag(name);
        c.setBackground(Ui.round(this, Ui.SURFACE, 14));
        c.setClipToOutline(true);
        TextView t = Ui.text(this, name, 14.5f, Ui.FG, true);
        t.setPadding(dp(16), dp(14), dp(16), dp(6));
        c.addView(t);
        if (across) {
            ScrollView s = new ScrollView(this);
            s.setVerticalScrollBarEnabled(false);
            s.addView(v);
            c.addView(s, Ui.lp(Ui.MATCH, 0, 1));
        } else c.addView(v);
        if (allClips && p.clips.size() > 1) c.addView(toAll(name), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 16, 4, 16, 12));
        into.addView(c, across ? Ui.margins(Ui.lp(dp(330), Ui.MATCH), this, 0, 0, 10, 0) : Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 10));
    }

    void inspect() {
        inspector.removeAllViews();
        Project.Clip cur = current();
        inspected = cur == null ? "" : cur.id;
        if (!large() || full || !any()) return;
        boolean across = !wide();                        // below the timeline: cards in a row; beside the preview: stacked
        LinearLayout l = across ? new LinearLayout(this) : Ui.column(this);
        l.setPadding(dp(12), dp(4), dp(12), dp(12));
        Project.Layer y = layer();
        Project.Sound s = sound();
        Project.Clip k = clip();
        if (photo()) {
            card(l, "Layers", photos.layers(), false, across);
            if (y == null) {
                card(l, "Canvas", photos.canvas(), false, across);
                card(l, "Collage", photos.collage(), false, across);
            } else {
                if (y.kind.equals("text")) card(l, "Text style", textStyle(), false, across);
                if (y.kind.equals("shape")) card(l, "Shape colour", shapeStyle(), false, across);
                card(l, "Blend", photos.blend(), false, across);
            }
            if (y == null || y.kind.equals("image")) {
                card(l, "Filters", filters(), false, across);
                card(l, "Adjust", adjust(), false, across);
                card(l, "Colours", photos.colours(), false, across);
                card(l, "Curves", photos.curves(), false, across);
            }
            if (y != null) {
                if (y.kind.equals("image")) card(l, "Frame", photos.frame(), false, across);
                card(l, "Effects", photos.effects(), false, across);
                if (y.kind.equals("image")) card(l, "Cut out a colour", cutOut(), false, across);
            }
        } else if (y != null) {
            if (y.kind.equals("text")) card(l, "Text style", textStyle(), false, across);
            if (y.kind.equals("shape")) card(l, "Shape colour", shapeStyle(), false, across);
            if (y.kind.equals("image") || y.kind.equals("video")) {
                card(l, "Filters", filters(), false, across);
                card(l, "Adjust", adjust(), false, across);
                card(l, "Colours", photos.colours(), false, across);
                card(l, "Curves", photos.curves(), false, across);
                card(l, "Frame", photos.frame(), false, across);
                card(l, "Effects", photos.effects(), false, across);
                card(l, "Cut out a colour", cutOut(), false, across);
            }
            card(l, "Animation", animate(), false, across);
            if (y.kind.equals("video") && y.hasAudio) card(l, "Volume", volume(), false, across);
            if (y.kind.equals("video") && y.hasAudio) card(l, "Pitch and tone", sounds.tone(), false, across);
            card(l, "Blend", photos.blend(), false, across);
        } else if (s != null) {
            card(l, "Volume", volume(), false, across);
            card(l, "Pitch and tone", sounds.tone(), false, across);
            card(l, "Speed", speed(), false, across);
        } else if (audio()) {
            LinearLayout tip = Ui.column(this);
            tip.addView(Ui.text(this, "Tap a sound to cut it, change its volume, fade it in or out, or give it another tone.", 14.5f, Ui.MUTED, false), Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 16, 4, 16, 16));
            card(l, "Sound", tip, false, across);
        } else {
            if (k == null) card(l, "Canvas", canvas(), false, across);
            card(l, "Filters", filters(), true, across);
            card(l, "Adjust", adjust(), true, across);
            card(l, "Colours", photos.colours(), true, across);
            card(l, "Curves", photos.curves(), true, across);
            Project.Clip n = current();
            if (n != null && !n.image) card(l, "Speed", speed(), true, across);
            if (n != null && n.hasAudio) card(l, "Volume", volume(), true, across);
            if (n != null && n.hasAudio) card(l, "Pitch and tone", sounds.tone(), true, across);
            if (k != null) card(l, "Opacity", opacity(), false, across);
        }
        if (across) {
            HorizontalScrollView h = new HorizontalScrollView(this);
            h.setHorizontalScrollBarEnabled(false);
            h.setFillViewport(true);
            h.addView(l, new FrameLayout.LayoutParams(Ui.WRAP, Ui.MATCH));
            inspector.addView(h);
        } else {
            ScrollView v = new ScrollView(this);
            v.setVerticalScrollBarEnabled(false);
            v.addView(l);
            inspector.addView(v);
        }
    }

    /** A control moved. On a tablet nobody presses a tick, so a short pause ends the undo step. */
    void touched() {
        if (before == null) onBegin();
        onLive(-1);
        if (!panelOpen) {
            main.removeCallbacks(settle);
            main.postDelayed(settle, 500);
        }
    }

    private final Runnable settle = () -> {
        if (!panelOpen && before != null) onCommit();
    };

    // ───────────────────────────────────────────── the controls themselves
    Form form(LinearLayout into) {
        return new Form(this, into, this::touched);
    }

    /** Runs before a control writes its first value, so undo has the state from before it. */
    void ready() {
        if (before == null) onBegin();
    }

    private View speed() {
        Project.Clip c = sound() == null ? current() : null;
        Project.Sound s = sound();
        if (c == null && s == null) return null;
        LinearLayout box = Ui.column(this);
        box.setPadding(0, dp(10), 0, dp(8));
        TextView info = Ui.text(this, "", 14, Ui.MUTED, false);
        Runnable show = () -> {
            float v = c != null ? c.speed : s.speed;
            info.setText(Form.fmt(v, false) + "×, lasts " + stamp(c != null ? c.dur() : s.dur()));
        };
        float[] steps = {.1f, .25f, .5f, .75f, 1, 1.25f, 1.5f, 2, 3, 4, 8};
        String[] names = new String[steps.length];
        int sel = -1;
        for (int i = 0; i < steps.length; i++) {
            names[i] = Form.fmt(steps[i], false) + "×";
            if (Math.abs(steps[i] - (c != null ? c.speed : s.speed)) < .001) sel = i;
        }
        android.widget.SeekBar b = Ui.seek(this);
        b.setMax(1000);
        b.setContentDescription("Speed");
        Consumer<Float> set = v -> {
            ready();
            if (c != null) c.speed = v;
            else s.speed = v;
            show.run();
            touched();
        };
        Runnable place = () -> b.setProgress((int) Math.round(Math.log((c != null ? c.speed : s.speed) / .1) / Math.log(100) * 1000));
        box.addView(Chips.words(this, names, sel, null, i -> {
            set.accept(steps[i]);
            place.run();
        }));
        place.run();
        b.setOnSeekBarChangeListener(new Slide(v -> {
            double x = .1 * Math.pow(100, v / 1000.0);
            set.accept((float) (Math.abs(x - 1) < .04 ? 1 : Math.round(x * 20) / 20.0));
        }));
        box.addView(b, Ui.margins(Ui.lp(Ui.MATCH, dp(40)), this, 6, 12, 6, 0));
        show.run();
        box.addView(info, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 18, 4, 16, 4));
        TextView n = Ui.text(this, "Voices and music keep their natural pitch.", 13, Ui.DIM, false);
        box.addView(n, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 18, 0, 16, 6));
        return box;
    }

    /** SeekBar changes made by a finger. */
    private static final class Slide implements android.widget.SeekBar.OnSeekBarChangeListener {
        private final java.util.function.IntConsumer to;

        Slide(java.util.function.IntConsumer to) {
            this.to = to;
        }

        @Override
        public void onProgressChanged(android.widget.SeekBar s, int v, boolean user) {
            if (user) to.accept(v);
        }

        @Override
        public void onStartTrackingTouch(android.widget.SeekBar s) {
        }

        @Override
        public void onStopTrackingTouch(android.widget.SeekBar s) {
        }
    }

    void set(Runnable r) {
        ready();
        r.run();
    }

    private View volume() {
        Project.Sound s = sound();
        Project.Layer l = layer();
        Project.Clip c = s == null && l == null ? current() : null;
        if (s == null && l == null && (c == null || !c.hasAudio)) return null;
        LinearLayout box = Ui.column(this);
        Form f = form(box);
        f.slider("Volume", 0, 200, 1, "%", 100, true, () -> String.valueOf(Math.round((s != null ? s.vol : l != null ? l.vol : c.vol) * 100)), v -> set(() -> {
            float x = (float) EditEngine.num(v, 100) / 100;
            if (s != null) s.vol = x;
            else if (l != null) l.vol = x;
            else c.vol = x;
        }));
        if (l == null) {
            double most = Math.min(10, (s != null ? s.dur() : c.dur()) / 2e6);
            f.slider("Fade in", 0, Math.max(.5, most), .1, " s", 0, false, () -> String.valueOf((s != null ? s.fadeIn : c.fadeIn) / 1e6), v -> set(() -> {
                long x = Math.round(EditEngine.num(v, 0) * 1e6);
                if (s != null) s.fadeIn = x;
                else c.fadeIn = x;
            }));
            f.slider("Fade out", 0, Math.max(.5, most), .1, " s", 0, false, () -> String.valueOf((s != null ? s.fadeOut : c.fadeOut) / 1e6), v -> set(() -> {
                long x = Math.round(EditEngine.num(v, 0) * 1e6);
                if (s != null) s.fadeOut = x;
                else c.fadeOut = x;
            }));
        }
        return box;
    }

    Project.Look look() {
        Project.Layer l = layer();
        return l != null ? l : photo() ? photos.base() : current();
    }

    private View filters() {
        Project.Look k = look();
        if (k == null) return null;
        List<Filters.F> all = Filters.all(this);
        LinearLayout box = Ui.column(this);
        box.setPadding(0, dp(10), 0, dp(4));
        String[] names = new String[all.size()];
        Bitmap[] art = new Bitmap[names.length];
        int sel = 0;
        String path = k instanceof Project.Clip ? ((Project.Clip) k).path : ((Project.Layer) k).path;
        boolean image = k instanceof Project.Clip ? ((Project.Clip) k).image : ((Project.Layer) k).kind.equals("image");
        long at = k instanceof Project.Clip ? ((Project.Clip) k).srcAt(Math.max(0, time() - p.startOf(p.clips.indexOf(k)))) : ((Project.Layer) k).in;
        Bitmap b = strips.get(path, image, at, 1_000_000), small = null;
        if (b != null && b.getWidth() > 4) {
            int s = Math.min(b.getWidth(), b.getHeight());
            small = Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.getWidth() - s) / 2, (b.getHeight() - s) / 2, s, s).copy(Bitmap.Config.ARGB_8888, false), 96, 96, true);
        }
        for (int i = 0; i < names.length; i++) {
            names[i] = all.get(i).name;
            if (small != null) art[i] = Filters.sample(small, all.get(i));
            if (all.get(i).id.equals(k.filter)) sel = i;
        }
        LinearLayout amount = Ui.column(this);
        form(amount).slider("Strength", 0, 100, 1, "%", 100, true, () -> String.valueOf(Math.round(k.filterAmt * 100)), v -> set(() -> k.filterAmt = (float) EditEngine.num(v, 100) / 100));
        amount.setVisibility(sel == 0 ? View.INVISIBLE : View.VISIBLE);
        box.addView(Chips.pictures(this, names, i -> R.drawable.ic_wand_sparkles, small == null ? null : art, sel, 64, 64, i -> {
            set(() -> k.filter = all.get(i).id);
            amount.setVisibility(i == 0 ? View.INVISIBLE : View.VISIBLE);
            touched();
        }));
        box.addView(amount, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 8, 0, 0));
        if (small == null) main.postDelayed(() -> {                   // the picture is still being made: try once more
            ViewGroup q = (ViewGroup) box.getParent();
            if (q == null || strips.get(path, image, at, 1_000_000) == null) return;
            int n = q.indexOfChild(box);
            ViewGroup.LayoutParams lp = box.getLayoutParams();
            q.removeView(box);
            View again = filters();
            if (again != null) q.addView(again, n, lp);
        }, 700);
        return box;
    }

    private static final int[] ADJ_ICONS = {R.drawable.ic_sun, R.drawable.ic_contrast, R.drawable.ic_droplets, R.drawable.ic_thermometer, R.drawable.ic_pipette, R.drawable.ic_sun_medium,
            R.drawable.ic_moon, R.drawable.ic_triangle, R.drawable.ic_aperture, R.drawable.ic_cloud_fog, R.drawable.ic_grip};

    private View adjust() {
        Project.Look k = look();
        if (k == null) return null;
        LinearLayout box = Ui.column(this);
        if (large()) {                                                 // room for all of them
            Form f = form(box);
            for (int i = 0; i < Project.ADJ.length; i++) {
                int n = i;
                f.slider(Project.ADJ[i], Project.oneWay(i) ? 0 : -100, 100, 1, "", 0, true, () -> String.valueOf(Math.round(k.adj[n] * 100)), v -> set(() -> k.adj[n] = (float) EditEngine.num(v, 0) / 100));
            }
            return box;
        }
        box.setPadding(0, dp(10), 0, 0);
        LinearLayout one = Ui.column(this);
        java.util.function.IntConsumer show = i -> {
            one.removeAllViews();
            form(one).slider(Project.ADJ[i], Project.oneWay(i) ? 0 : -100, 100, 1, "", 0, true, () -> String.valueOf(Math.round(k.adj[i] * 100)), v -> set(() -> k.adj[i] = (float) EditEngine.num(v, 0) / 100));
        };
        box.addView(Chips.pictures(this, Project.ADJ, i -> ADJ_ICONS[i], null, 0, 64, 52, show));
        show.accept(0);
        box.addView(one, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 10, 0, 0));
        Btn r = new Btn(this, "Reset all", R.drawable.ic_undo_2, Btn.GHOST).small();
        r.setOnClickListener(v -> {
            set(() -> k.adj = new float[Project.ADJ.length]);
            show.accept(0);
            touched();
        });
        box.addView(r, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 8, 0, 0, 0));
        return box;
    }

    private View opacity() {
        Project.Layer l = layer();
        Project.Clip c = clip();
        if (l == null && c == null) return null;
        LinearLayout box = Ui.column(this);
        form(box).slider("Opacity", 0, 100, 1, "%", 100, true, () -> String.valueOf(Math.round((l != null ? l.opacity : c.opacity) * 100)), v -> set(() -> {
            float x = (float) EditEngine.num(v, 100) / 100;
            if (l != null) l.opacity = x;
            else c.opacity = x;
        }));
        return box;
    }

    private static final String[] RATIOS = {"Original", "9:16", "16:9", "1:1", "4:5", "3:4", "4:3", "2:3", "21:9"};

    private View canvas() {
        LinearLayout box = Ui.column(this);
        box.setPadding(0, dp(10), 0, dp(10));
        int sel = 0;
        for (int i = 1; i < RATIOS.length; i++) if (RATIOS[i].equals(p.ratioW + ":" + p.ratioH)) sel = i;
        LinearLayout row = Ui.row(this);
        CropDialog.Shape[] all = new CropDialog.Shape[RATIOS.length];
        for (int i = 0; i < all.length; i++) {
            int n = i;
            String[] r = RATIOS[i].split(":");
            all[i] = new CropDialog.Shape(this, RATIOS[i], i == 0 ? -1 : Integer.parseInt(r[0]) / (double) Integer.parseInt(r[1]));
            all[i].setSelected(i == sel);
            all[i].setOnClickListener(v -> {
                Ui.tick(v);
                for (int j = 0; j < all.length; j++) all[j].setSelected(j == n);
                set(() -> {
                    p.ratioW = n == 0 ? 0 : Integer.parseInt(r[0]);
                    p.ratioH = n == 0 ? 0 : Integer.parseInt(r[1]);
                });
                stageBox.requestLayout();
                touched();
            });
            row.addView(all[i], Ui.margins(Ui.lp(dp(66), dp(74)), this, 0, 0, 4, 0));
        }
        HorizontalScrollView h = new HorizontalScrollView(this);
        h.setHorizontalScrollBarEnabled(false);
        h.setClipToPadding(false);
        h.setPadding(dp(12), 0, dp(12), 0);
        h.addView(row);
        box.addView(h);
        box.addView(Ui.text(this, "Background", 14, Ui.MUTED, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 18, 12, 16, 8));
        View[] cols = new View[1];
        box.addView(Chips.words(this, new String[]{"Blurred video", "Colour"}, p.blurBack ? 0 : 1, null, i -> {
            set(() -> p.blurBack = i == 0);
            cols[0].setVisibility(i == 0 ? View.GONE : View.VISIBLE);
            touched();
        }));
        cols[0] = Chips.colors(this, false, p.backColor, c -> {
            set(() -> p.backColor = c);
            touched();
        });
        cols[0].setVisibility(p.blurBack ? View.GONE : View.VISIBLE);
        box.addView(cols[0], Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 10, 0, 0));
        return box;
    }

    private static final String[] ANIMS = {"", "fade", "rise", "drop", "left", "right", "pop", "spin", "type"},
            ANIM_NAMES = {"None", "Fade", "Rise", "Drop", "From left", "From right", "Pop", "Spin", "Typing"};

    private View animate() {
        Project.Layer l = layer();
        if (l == null) return null;
        LinearLayout box = Ui.column(this);
        box.setPadding(0, dp(8), 0, dp(10));
        for (int s = 0; s < 2; s++) {
            boolean in = s == 0;
            int n = in && l.kind.equals("text") ? ANIMS.length : ANIMS.length - 1;
            String[] names = Arrays.copyOf(ANIM_NAMES, n);
            if (!in) {
                names[4] = "To left";
                names[5] = "To right";
            }
            box.addView(Ui.text(this, in ? "Appears with" : "Leaves with", 14, Ui.MUTED, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 18, in ? 4 : 14, 16, 8));
            box.addView(Chips.words(this, names, Math.max(0, MainActivity.indexOf(ANIMS, in ? l.animIn : l.animOut)), null, i -> {
                set(() -> {
                    if (in) l.animIn = ANIMS[i];
                    else l.animOut = ANIMS[i];
                });
                touched();
                preview(in ? l.start : l.end() - 900_000, in ? l.start + 1_100_000 : l.end());
            }));
        }
        return box;
    }

    /** Plays a short stretch so a choice can be seen in motion. */
    private void preview(long from, long to) {
        go(Math.max(0, from));
        player.play();
        long end = Math.min(p.total(), to);
        main.removeCallbacks(halt);
        haltAt = end;
        main.postDelayed(halt, 40);
    }

    private long haltAt;
    private final Runnable halt = new Runnable() {
        @Override
        public void run() {
            if (!player.playing()) return;
            if (time() >= haltAt) player.pause();
            else main.postDelayed(this, 40);
        }
    };

    private View textStyle() {
        Project.Layer l = layer();
        if (l == null) return null;
        LinearLayout box = Ui.column(this);
        box.setPadding(0, dp(10), 0, dp(6));
        Typeface[] faces = new Typeface[TextArt.FONTS.length];
        for (int i = 0; i < faces.length; i++) faces[i] = TextArt.face(TextArt.FONTS[i]);
        box.addView(Chips.words(this, TextArt.FONT_NAMES, Math.max(0, MainActivity.indexOf(TextArt.FONTS, l.font)), faces, i -> {
            set(() -> l.font = TextArt.FONTS[i]);
            touched();
        }));
        colorRow(box, "Text", false, l.color, c -> l.color = c);
        colorRow(box, "Box behind", true, l.back, c -> l.back = c);
        colorRow(box, "Outline", true, l.strokeW > 0 ? l.stroke : 0, c -> {
            if (c == 0) l.strokeW = 0;
            else {
                l.stroke = c;
                if (l.strokeW == 0) l.strokeW = .14f;
            }
        });
        Segmented al = new Segmented(this, new int[]{R.drawable.ic_align_left, R.drawable.ic_align_center, R.drawable.ic_align_right}, new String[]{"Left", "Centre", "Right"}, l.align, i -> {
            set(() -> l.align = i);
            touched();
        });
        al.setBackground(Ui.round(this, large() ? Ui.BG : Ui.SURFACE, 12));
        box.addView(al, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 16, 16, 16, 4));
        Form f = form(box);
        f.slider("Outline width", 0, 40, 1, "", 0, true, () -> String.valueOf(Math.round(l.strokeW * 100)), v -> set(() -> l.strokeW = (float) EditEngine.num(v, 0) / 100));
        f.slider("Shadow", 0, 100, 1, "%", 40, true, () -> String.valueOf(Math.round(l.shadow * 100)), v -> set(() -> l.shadow = (float) EditEngine.num(v, 40) / 100));
        f.slider("Letter spacing", -10, 60, 1, "", 0, true, () -> String.valueOf(Math.round(l.letter * 100)), v -> set(() -> l.letter = (float) EditEngine.num(v, 0) / 100));
        f.slider("Line spacing", 70, 200, 1, "%", 110, true, () -> String.valueOf(Math.round(l.line * 100)), v -> set(() -> l.line = (float) EditEngine.num(v, 110) / 100));
        return box;
    }

    private void colorRow(LinearLayout box, String name, boolean none, int now, java.util.function.IntConsumer to) {
        box.addView(Ui.text(this, name, 14, Ui.MUTED, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 18, 14, 16, 6));
        box.addView(Chips.colors(this, none, now, c -> {
            set(() -> to.accept(c));
            touched();
        }));
    }

    private View shapeStyle() {
        Project.Layer l = layer();
        if (l == null) return null;
        LinearLayout box = Ui.column(this);
        box.setPadding(0, 0, 0, dp(6));
        colorRow(box, "Fill", false, l.color, c -> l.color = c);
        colorRow(box, "Outline", true, l.strokeW > 0 ? l.stroke : 0, c -> {
            if (c == 0) l.strokeW = 0;
            else {
                l.stroke = c;
                if (l.strokeW == 0) l.strokeW = .06f;
            }
        });
        form(box).slider("Outline width", 0, 30, 1, "", 0, true, () -> String.valueOf(Math.round(l.strokeW * 100)), v -> set(() -> l.strokeW = (float) EditEngine.num(v, 0) / 100));
        return box;
    }

    private View cutOut() {
        Project.Layer l = layer();
        if (l == null) return null;
        LinearLayout box = Ui.column(this);
        Form f = form(box);
        f.toggle("Remove a colour", "Makes a green or blue screen see-through", () -> l.key, v -> set(() -> l.key = v));
        View cols = Chips.colors(this, false, l.keyColor, c -> {
            set(() -> {
                l.keyColor = c;
                l.key = true;
            });
            touched();
        });
        box.addView(cols, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 8, 0, 8));
        f.slider("Range", 2, 100, 1, "%", 35, true, () -> String.valueOf(Math.round(l.keyRange * 100)), v -> set(() -> l.keyRange = (float) EditEngine.num(v, 35) / 100));
        return box;
    }

    // ───────────────────────────────────────────── transitions
    @Override
    public void onJoint(int i) {
        if (i + 1 >= p.clips.size()) return;
        Project.Clip k = p.clips.get(i);
        String[] names = new String[Filters.TRANS.length + 1];
        names[0] = "None";
        System.arraycopy(Filters.TRANS_NAMES, 0, names, 1, names.length - 1);
        int[] icons = {R.drawable.ic_ban, R.drawable.ic_blend, R.drawable.ic_moon, R.drawable.ic_sun, R.drawable.ic_arrow_left, R.drawable.ic_arrow_right, R.drawable.ic_arrow_up, R.drawable.ic_arrow_down,
                R.drawable.ic_panel_right, R.drawable.ic_zoom_in, R.drawable.ic_circle_dot, R.drawable.ic_droplet, R.drawable.ic_grip, R.drawable.ic_zap, R.drawable.ic_wind};
        LinearLayout box = Ui.column(this);
        box.setPadding(0, dp(12), 0, dp(6));
        LinearLayout len = Ui.column(this);
        double most = Math.max(.2, Math.min(3, Math.min(k.dur(), p.clips.get(i + 1).dur()) * .45 / 1e6));
        form(len).slider("Length", .1, most, .1, " s", Math.min(.5, most), false, () -> String.valueOf(p.clips.get(i).transLen / 1e6), v -> set(() -> p.clips.get(i).transLen = Math.round(EditEngine.num(v, .5) * 1e6)));
        len.setVisibility(k.trans.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        box.addView(Chips.pictures(this, names, n -> icons[n], null, k.trans.isEmpty() ? 0 : Filters.trans(k.trans) + 1, 64, 56, n -> {
            set(() -> {
                Project.Clip c = p.clips.get(i);
                c.trans = n == 0 ? "" : Filters.TRANS[n - 1];
                c.transLen = Math.min(c.transLen, Math.round(most * 1e6));
            });
            len.setVisibility(n == 0 ? View.INVISIBLE : View.VISIBLE);
            touched();
            if (n > 0) preview(p.startOf(i + 1) - 300_000, p.startOf(i + 1) + p.transAfter(i) + 300_000);
        }));
        box.addView(len, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 10, 0, 0));
        Btn all = new Btn(this, "Use between all clips", R.drawable.ic_layers, Btn.TONAL).small();
        all.setOnClickListener(v -> {
            ready();
            for (Project.Clip c : p.clips) {
                c.trans = p.clips.get(i).trans;
                c.transLen = p.clips.get(i).transLen;
            }
            touched();
            say("Used between all clips");
        });
        if (p.clips.size() > 2) box.addView(all, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 16, 4, 0, 6));
        onSelect("", "");
        open("Transition", box, false);
    }

    // ───────────────────────────────────────────── cutting & copying
    private void split() {
        long t = time();
        Project.Layer l = layer();
        Project.Sound s = sound();
        if (l != null || s != null) {
            long a = l != null ? l.start : s.start, b = l != null ? l.end() : s.end();
            if (t - a < Project.MIN_CLIP || b - t < Project.MIN_CLIP) {
                say("Move the playhead to where it should be split");
                return;
            }
            change(() -> {
                if (l != null) {
                    Project.Layer n = Project.copy(l);
                    n.id = Project.newId();
                    n.start = t;
                    n.len = b - t;
                    n.in += Math.round((t - a) * (double) l.speed);
                    n.animIn = "";
                    l.len = t - a;
                    l.animOut = "";
                    p.layers.add(n);
                } else {
                    Project.Sound n = Project.copy(s);
                    n.id = Project.newId();
                    n.in = s.in + Math.round((t - a) * (double) s.speed);
                    s.out = n.in;
                    n.start = t;
                    n.fadeIn = s.fadeOut = 0;
                    p.sounds.add(n);
                }
            });
            return;
        }
        int[] r = {-1};
        change(() -> r[0] = p.split(t));
        if (r[0] < 0) say("Move the playhead to where the clip should be split");
        else {
            track.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            if (!id.isEmpty()) onSelect("clip", p.clips.get(r[0]).id);
        }
    }

    @Override
    public void onDelete() {
        Project.Clip c = clip();
        Project.Layer l = layer();
        Project.Sound s = sound();
        change(() -> {
            if (c != null) {
                int i = p.clips.indexOf(c);
                p.clips.remove(c);
                if (i > 0 && i == p.clips.size()) p.clips.get(i - 1).trans = "";
            }
            if (l != null) p.layers.remove(l);
            if (s != null) p.sounds.remove(s);
            kind = id = "";
        });
        onSelect("", "");
        go(Math.min(time(), p.total()));
    }

    private void duplicate() {
        Project.Clip c = clip();
        Project.Layer l = layer();
        Project.Sound s = sound();
        String[] n = new String[1];
        String k = kind;
        change(() -> {
            n[0] = Project.newId();
            if (c != null) {
                Project.Clip d = Project.copy(c);
                d.id = n[0];
                c.trans = "";
                p.clips.add(p.clips.indexOf(c) + 1, d);
            } else if (l != null) {
                Project.Layer d = Project.copy(l);
                d.id = n[0];
                d.x += .05f;
                d.y += .05f;
                p.layers.add(d);
            } else if (s != null) {
                Project.Sound d = Project.copy(s);
                d.id = n[0];
                d.start = s.end();
                p.sounds.add(d);
            }
        });
        onSelect(k, n[0]);
    }

    private void takeSound() {
        Project.Clip c = clip();
        if (c == null) return;
        String[] n = new String[1];
        change(() -> {
            Project.Sound s = new Project.Sound();
            s.path = c.path;
            s.name = c.name;
            s.in = c.in;
            s.out = c.out;
            s.srcDur = c.srcDur;
            s.speed = c.speed;
            s.vol = c.vol == 0 ? 1 : c.vol;
            s.start = p.startOf(p.clips.indexOf(c));
            c.vol = 0;
            p.sounds.add(s);
            n[0] = s.id;
        });
        onSelect("sound", n[0]);
    }

    private void crop() {
        Project.Clip c = clip();
        if (c == null) return;
        player.pause();
        EditEngine.MediaInfo m = new EditEngine.MediaInfo();
        m.hasVideo = true;
        m.width = c.w;
        m.height = c.h;
        m.duration = c.image ? null : c.srcDur / 1e6;
        double[] r = {c.crop[0], c.crop[1], c.crop[2], c.crop[3]};
        boolean cut = !CropMath.isFull(r);
        long src = c.srcAt(Math.max(0, time() - p.startOf(p.clips.indexOf(c))));
        CropDialog.show(this, c.path, m, c.image ? 0 : src / 1e6, cut ? new CropDialog.Crop(r, 0, "Free", 0, 0) : null, done -> change(() -> {
            Project.Clip k = clip();
            if (k == null) return;
            double[] q = done == null || done.rect == null ? new double[]{0, 0, 1, 1} : done.rect;
            for (int i = 0; i < 4; i++) k.crop[i] = (float) q[i];
        }));
    }

    private void freeze() {
        Project.Clip c = clip();
        if (c == null) return;
        long src = c.srcAt(Math.max(0, time() - p.startOf(p.clips.indexOf(c)))), t = time();
        work("Freezing this moment", (progress, stop) -> Tricks.still(this, c.path, src, Math.min(c.h, 2160), Projects.media(this, p.id)), f -> change(() -> {
            int at = p.split(t);
            Project.Clip k = clip() == null ? c : clip();
            Project.Clip n = Project.copy(k);
            n.id = Project.newId();
            n.path = f.getAbsolutePath();
            n.image = true;
            n.hasAudio = false;
            n.speed = 1;
            n.in = 0;
            n.out = 2 * Project.SEC;
            n.srcDur = 600 * Project.SEC;
            n.trans = "";
            n.fadeIn = n.fadeOut = 0;
            int i = at > 0 ? at : p.clips.indexOf(k) + (t - p.startOf(p.clips.indexOf(k)) > k.dur() / 2 ? 1 : 0);
            p.clips.add(i, n);
            main.post(() -> onSelect("clip", n.id));
        }));
    }

    private void reverse() {
        Project.Clip c = clip();
        if (c == null) return;
        work("Turning the clip around", (progress, stop) -> Tricks.reverse(this, c, Projects.media(this, p.id), progress, stop), f -> {
            Projects.Media m = Projects.look(f);
            if (m == null) {
                say("The clip couldn't be reversed");
                return;
            }
            change(() -> {
                Project.Clip k = clip();
                if (k == null) return;
                k.path = m.path;
                k.srcDur = m.dur;
                k.w = m.w;
                k.h = m.h;
                k.in = 0;
                k.out = m.dur;
                k.hasAudio = m.sound;
                k.turns = c.turns;
            });
            inspect();
        });
    }

    // ───────────────────────────────────────────── slow work with a progress sheet
    <T> void work(String name, Work.Job<T> job, Consumer<T> done) {
        player.pause();
        Work.run(this, name, job, done);
    }

    // ───────────────────────────────────────────── adding media
    @Override
    public void onAdd() {
        atEnd = true;
        if (audio()) onAddSound();
        else pick(CLIPS);
    }

    private void pick(int as) {
        importAs = as;
        if (photo()) {
            launch(as != REPLACE, REQ_MEDIA, "image/*");
            return;
        }
        Sheet s = new Sheet(this).title(as == CLIPS ? "Add clips" : as == LAYER ? "Add on top" : "Replace with");
        s.item(R.drawable.ic_images, "Photos and videos", "From this phone", () -> {
            Intent i;
            if (Build.VERSION.SDK_INT >= 33) {
                i = new Intent(MediaStore.ACTION_PICK_IMAGES);
                if (as == CLIPS) i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 30);
            } else i = files(as == CLIPS, "video/*", "image/*");
            launch(i, REQ_MEDIA);
        });
        List<String[]> l = downloads(true);
        if (!l.isEmpty()) s.item(R.drawable.ic_download, "From your downloads", l.size() + (l.size() == 1 ? " video" : " videos"), () -> fromDownloads(l, u -> bring(Collections.singletonList(u), as, atEnd)));
        s.item(R.drawable.ic_folder_open, "Browse files", null, () -> launch(files(as == CLIPS, "video/*", "image/*"), REQ_MEDIA));
        if (as == CLIPS) s.item(R.drawable.ic_square, "Plain colour", "For titles and pauses", this::plainClip);
        s.show();
    }

    /** Straight to the phone's photo picker. */
    private void launch(boolean many, int req, String type) {
        Intent i;
        if (Build.VERSION.SDK_INT >= 33) {
            i = new Intent(MediaStore.ACTION_PICK_IMAGES).setType(type);
            if (many) i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 20);
        } else i = files(many, type);
        launch(i, req);
    }

    private static Intent files(boolean many, String... types) {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, types).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many);
    }

    private void launch(Intent i, int req) {
        try {
            startActivityForResult(i, req);
        } catch (ActivityNotFoundException e) {
            if (MediaStore.ACTION_PICK_IMAGES.equals(i.getAction())) launch(photo() ? files(true, "image/*") : files(importAs == CLIPS, "video/*", "image/*"), req);
            else say("This phone has no file picker");
        }
    }

    /** Finished downloads as {name, uri, type}. */
    private List<String[]> downloads(boolean video) {
        List<String[]> l = new ArrayList<>();
        for (com.ytdlpstudio.Job j : DownloadManager.get(this).snapshot()) synchronized (j.outputs) {
            for (String[] o : j.outputs) if (o.length > 2 && (o[2].startsWith("video") || !video && o[2].startsWith("audio"))) l.add(0, o);
        }
        return l;
    }

    private void fromDownloads(List<String[]> l, Consumer<Uri> pick) {
        Sheet s = new Sheet(this).title("From your downloads");
        for (String[] o : l) s.item(o[2].startsWith("video") ? R.drawable.ic_film : R.drawable.ic_music, o[0], null, () -> pick.accept(Uri.parse(o[1])));
        s.show();
    }

    private void plainClip() {
        Chips.picker(this, 0xFF1A1D21, col -> work("Adding", (progress, stop) -> {
            File f = new File(Projects.media(this, p.id), Project.newId() + ".png");
            int[] z = p.clips.isEmpty() ? new int[]{1080, 1920} : p.size(1080);
            Bitmap b = Bitmap.createBitmap(z[0], z[1], Bitmap.Config.ARGB_8888);
            b.eraseColor(col);
            try (OutputStream os = new FileOutputStream(f)) {
                b.compress(Bitmap.CompressFormat.PNG, 100, os);
            }
            Projects.Media m = new Projects.Media();
            m.path = f.getAbsolutePath();
            m.name = "Colour";
            m.image = true;
            m.w = z[0];
            m.h = z[1];
            m.dur = 3 * Project.SEC;
            return Collections.singletonList(m);
        }, this::place));
    }

    private String nameOf(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (Exception ignored) {
        }
        String n = u.getLastPathSegment();
        return n == null ? "file" : n.substring(n.lastIndexOf('/') + 1);
    }

    private void bring(List<Uri> uris, int as, boolean end) {
        importAs = as;
        atEnd = end;
        boolean[] some = {false};
        work(uris.size() == 1 ? "Adding your file" : "Adding " + uris.size() + " files", (progress, stop) -> {
            List<Projects.Media> l = new ArrayList<>();
            Exception bad = null;
            for (int i = 0; i < uris.size(); i++) {
                int n = i;
                try {
                    l.add(Projects.bring(this, p.id, uris.get(i), nameOf(uris.get(i)), x -> progress.accept((n + x) / uris.size()), stop));
                } catch (Exporter.Stopped e) {
                    throw e;
                } catch (Exception e) {
                    bad = e;
                    some[0] = true;
                }
            }
            if (l.isEmpty() && bad != null) throw bad;
            return l;
        }, l -> {
            place(l);
            if (some[0]) say("Some files couldn't be read and were left out");
        });
    }

    /** Puts new media where it was asked for. */
    private void place(List<Projects.Media> l) {
        if (l.isEmpty()) return;
        boolean first = p.clips.isEmpty();
        if (importAs == SOUND_AS) {
            for (Projects.Media m : l) addSound(m, time());
            return;
        }
        l = new ArrayList<>(l);
        boolean dropped = l.removeIf(m -> !m.video && !m.image);
        if (dropped) say("Songs go on the music track. Use Music for those.");
        if (l.isEmpty()) return;
        if (photo()) {
            placePhotos(l);
            return;
        }
        List<Projects.Media> use = l;
        String[] sel = {"", ""};
        long[] show = {-1};
        change(() -> {
            if (importAs == LAYER && !first) {
                Projects.Media m = use.get(0);
                Project.Layer y = new Project.Layer();
                y.kind = m.image ? "image" : "video";
                y.name = m.name;
                y.path = m.path;
                y.w = m.w;
                y.h = m.h;
                y.srcDur = m.dur;
                y.hasAudio = m.sound;
                y.start = Math.min(time(), Math.max(0, p.total() - Project.SEC));
                y.len = m.image ? 3 * Project.SEC : Math.min(m.dur, Math.max(Project.SEC, p.total() - y.start));
                p.layers.add(y);
                sel[0] = "layer";
                sel[1] = y.id;
            } else if (importAs == REPLACE && clip() != null) {
                Project.Clip k = clip(), n = Projects.clip(use.get(0));
                k.path = n.path;
                k.name = n.name;
                k.image = n.image;
                k.hasAudio = n.hasAudio;
                k.w = n.w;
                k.h = n.h;
                k.srcDur = n.srcDur;
                long len = Math.round((k.out - k.in) / (double) (n.image ? k.speed : 1));
                if (n.image) k.speed = 1;
                k.in = 0;
                k.out = Math.min(n.srcDur, len);
                k.crop = new float[]{0, 0, 1, 1};
            } else {
                int at = p.clips.size();
                if (!atEnd && !first) {
                    int i = p.clipAt(time());
                    at = time() - p.startOf(i) > p.clips.get(i).dur() / 2 ? i + 1 : i;
                    at = Math.max(0, at);
                }
                for (Projects.Media m : use) p.clips.add(at++, Projects.clip(m));
                show[0] = p.startOf(at - use.size());
            }
        });
        atEnd = false;
        if (show[0] >= 0) go(show[0]);
        if (!sel[0].isEmpty()) onSelect(sel[0], sel[1]);
        else inspect();
        if (first) track.post(track::fit);
    }

    private void placePhotos(List<Projects.Media> l) {
        l.removeIf(m -> !m.image);
        if (l.isEmpty()) {
            say("Only pictures can go on a photo. Use New video for videos.");
            return;
        }
        int as = importAs;
        boolean first = p.pw == 0;
        String[] last = {""};
        change(() -> {
            Project.Layer now = layer();
            if (as == REPLACE && now != null) {
                Projects.Media m = l.get(0);
                float w = Place.layer(now, p.pw, p.ph).w;
                now.path = m.path;
                now.orig = "";
                now.name = m.name;
                now.w = m.w;
                now.h = m.h;
                now.crop = new float[]{0, 0, 1, 1};
                Frame.width(now, w, p.pw, p.ph);
                last[0] = now.id;
                return;
            }
            if (first) {
                Projects.Media m = l.get(0);
                boolean many = l.size() > 1 || as == COLLAGE;
                p.pw = many ? 2000 : m.w;
                p.ph = many ? 2000 : m.h;
                if (many) {
                    p.clear = false;
                    p.backColor = 0xFFFFFFFF;
                }
            }
            int n = 0;
            for (Projects.Media m : l) {
                Project.Layer y = new Project.Layer();
                y.kind = "image";
                y.name = m.name;
                y.path = m.path;
                y.w = m.w;
                y.h = m.h;
                p.layers.add(y);
                if (first && l.size() == 1) Frame.fit(y, true, p.pw, p.ph);
                else {
                    Frame.fit(y, false, p.pw, p.ph);
                    y.scale *= .62f;
                    y.x = (n % 3) * .04f;
                    y.y = (n % 3) * .04f;
                }
                n++;
                last[0] = y.id;
            }
            if (first && l.size() > 1 || as == COLLAGE) {
                int all = 0;
                for (Project.Layer y : p.layers) if (y.kind.equals("image") && !y.hidden) all++;
                List<String> g = Frame.grids(Math.min(9, all));
                if (!g.isEmpty()) {
                    p.grid = g.get(Math.min(g.size() - 1, all == 3 ? 1 : all == 4 ? 5 : 0));
                    Frame.collage(p);
                }
            }
        });
        restage();
        boolean grid = first && l.size() > 1 || as == COLLAGE;
        if (first || grid) {
            onSelect("", "");
            if (grid) root.post(() -> open("Collage", photos.collage(), false));
        } else onSelect("layer", last[0]);
        inspect();
    }

    // ───────────────────────────────────────────── sound
    private static final int SOUND_AS = 3;

    @Override
    public void onAddSound() {
        Sheet s = new Sheet(this).title("Add sound");
        s.item(R.drawable.ic_music, "Music from this phone", null, () -> launch(files(false, "audio/*", "application/ogg"), REQ_SOUND));
        List<String[]> l = downloads(false);
        if (!l.isEmpty()) s.item(R.drawable.ic_download, "From your downloads", "Songs, and the sound of videos", () -> fromDownloads(l, u -> bring(Collections.singletonList(u), SOUND_AS, false)));
        s.item(R.drawable.ic_film, "Take it from a video", null, () -> launch(files(false, "video/*"), REQ_SOUND));
        s.item(R.drawable.ic_mic, "Record your voice", null, this::voice);
        s.show();
    }

    private void addSound(Projects.Media m, long at) {
        if (!m.sound) {
            say("That file has no sound");
            return;
        }
        String[] n = new String[1];
        change(() -> {
            Project.Sound s = new Project.Sound();
            s.path = m.path;
            s.name = m.name;
            s.srcDur = m.dur;
            s.start = audio() ? p.total() : p.total() > 0 ? Math.min(at, Math.max(0, p.total() - Project.SEC)) : 0;
            s.out = !audio() && p.total() > 0 ? Math.min(m.dur, Math.max(Project.SEC, p.total() - s.start)) : m.dur;     // no longer than the video
            p.sounds.add(s);
            n[0] = s.id;
        });
        onSelect("sound", n[0]);
        if (audio()) track.post(track::fit);
    }

    private MediaRecorder mic;

    private void voice() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        if (!id.isEmpty()) onSelect("", "");
        LinearLayout box = Ui.column(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(16), dp(20), dp(16), dp(16));
        FrameLayout b = new FrameLayout(this);
        b.setBackground(Ui.round(this, Ui.RED, 38));
        ImageView ic = Ui.icon(this, R.drawable.ic_mic, Ui.BG, 30);
        b.addView(ic, new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER));
        Ui.press(b);
        Ui.describe(b, "Record");
        box.addView(b, Ui.lp(dp(76), dp(76)));
        TextView t = Ui.text(this, audio() ? "Tap to start, and tap again to stop. The recording begins at the playhead." : "Recording starts at the playhead, while the video plays silently.", 14, Ui.MUTED, false);
        t.setGravity(Gravity.CENTER);
        box.addView(t, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 20, 16, 20, 0));
        File[] file = new File[1];
        long[] from = new long[2];
        Runnable[] tick = new Runnable[1];
        Runnable stop = () -> {
            if (mic == null) return;
            MediaRecorder m = mic;
            mic = null;
            main.removeCallbacks(tick[0]);
            player.pause();
            player.mute = false;
            b.animate().scaleX(1).scaleY(1).setDuration(120).start();
            Ui.setIcon(ic, R.drawable.ic_mic, Ui.BG);
            boolean ok = true;
            try {
                m.stop();
            } catch (RuntimeException e) {
                ok = false;                                     // stopped before anything was captured
            }
            m.release();
            Projects.Media r = ok ? Projects.look(file[0]) : null;
            if (r == null) {
                t.setText("Nothing was recorded. Hold on a little longer next time.");
                return;
            }
            r.name = "Voice";
            Project.Sound s = new Project.Sound();
            s.path = r.path;
            s.name = "Voice";
            s.srcDur = s.out = r.dur;
            s.start = from[0];
            p.sounds.add(s);
            t.setText("Saved on the timeline. Record another part, or tap the tick.");
            onLive(-1);
        };
        tick[0] = () -> {
            if (mic == null) return;
            long s = (System.currentTimeMillis() - from[1]) / 100;
            t.setText("Recording  " + s / 600 + ":" + String.format(java.util.Locale.US, "%02d.%d", s / 10 % 60, s % 10));
            float loud;
            try {
                loud = Math.min(1, mic.getMaxAmplitude() / 14000f);
            } catch (IllegalStateException e) {
                loud = 0;
            }
            b.animate().scaleX(1 + loud * .16f).scaleY(1 + loud * .16f).setDuration(90).start();
            if (!audio() && !player.playing()) stop.run();
            else {
                if (audio()) meter.push(loud, loud);
                main.postDelayed(tick[0], 100);
            }
        };
        b.setOnClickListener(v -> {
            Ui.tick(v);
            if (mic != null) {
                stop.run();
                return;
            }
            file[0] = new File(Projects.media(this, p.id), Project.newId() + ".m4a");
            MediaRecorder m = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
            try {
                m.setAudioSource(MediaRecorder.AudioSource.MIC);
                m.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                m.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                m.setAudioSamplingRate(48000);
                m.setAudioEncodingBitRate(160_000);
                m.setOutputFile(file[0].getPath());
                m.prepare();
                m.start();
            } catch (Exception e) {
                m.release();
                t.setText("The microphone is busy or unavailable. Close other apps that use it and try again.");
                return;
            }
            mic = m;
            if (!audio() && time() >= p.total() - 200_000) go(0);
            from[0] = time();
            from[1] = System.currentTimeMillis();
            player.mute = true;
            if (time() < p.total() - 200_000) player.play();
            Ui.setIcon(ic, R.drawable.ic_square, Ui.BG);
            main.postDelayed(tick[0], 100);
        });
        open("Record voice", box, false);
        panelDone = stop;
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] names, int[] ok) {
        super.onRequestPermissionsResult(req, names, ok);
        if (req != REQ_MIC) return;
        if (ok.length > 0 && ok[0] == PackageManager.PERMISSION_GRANTED) voice();
        else say("Allow the microphone in the phone's settings to record your voice");
    }

    // ───────────────────────────────────────────── text & shapes
    private void addText() {
        addText(1);
    }

    private void addText(float scale) {
        writeText("", s -> {
            if (s.isEmpty()) return;
            Project.Layer l = new Project.Layer();
            l.scale = scale;
            if (scale > 1) l.color = 0xFFFF4F5E;                  // stands out against a white edge
            l.text = s;
            time(l);
            for (int i = p.layers.size() - 1; i >= 0; i--) if (p.layers.get(i).kind.equals("text")) {      // keep the look of the last one
                Project.Layer o = p.layers.get(i);
                l.font = o.font;
                l.color = o.color;
                l.back = o.back;
                l.stroke = o.stroke;
                l.strokeW = o.strokeW;
                l.shadow = o.shadow;
                break;
            }
            change(() -> p.layers.add(l));
            onSelect("layer", l.id);
        });
    }

    @Override
    public void onEditText() {
        Project.Layer l = layer();
        if (l == null) return;
        writeText(l.text, s -> {
            if (s.isEmpty()) onDelete();
            else change(() -> {
                Project.Layer k = layer();
                if (k != null) k.text = s;
            });
        });
    }

    private void writeText(String start, Consumer<String> done) {
        Sheet s = new Sheet(this).title(start.isEmpty() ? "Add text" : "Edit text");
        EditText e = Ui.edit(this, "Type something", true);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setMaxLines(5);
        e.setMinLines(2);
        e.setGravity(Gravity.TOP | Gravity.START);
        e.setText(start);
        e.setSelection(start.length());
        s.add(e);
        s.button(start.isEmpty() ? "Add" : "Save", 0, Btn.PRIMARY, () -> done.accept(e.getText().toString().trim()));
        s.show();
        s.keyboard(e);
    }

    private void shapes() {
        Sheet s = new Sheet(this).title("Shapes");
        LinearLayout grid = Ui.column(this);
        LinearLayout row = null;
        for (int i = 0; i < TextArt.SHAPES.length; i++) {
            if (i % 4 == 0) {
                row = Ui.row(this);
                grid.addView(row, Ui.margins(Ui.lp(Ui.MATCH, dp(76)), this, 0, 0, 0, 8));
            }
            String k = TextArt.SHAPES[i];
            View v = new View(this) {
                final android.graphics.Paint q = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

                @Override
                protected void onDraw(android.graphics.Canvas c) {
                    float a = TextArt.shapeAspect(k), m = dp(40), w = a >= 1 ? m : m * a, h = a >= 1 ? m / a : m;
                    q.setColor(Ui.FG);
                    c.translate((getWidth() - w) / 2, (getHeight() - h) / 2);
                    c.drawPath(TextArt.shapePath(k, w, h), q);
                }
            };
            v.setBackground(Ui.ripple(this, Ui.RAISED, 12));
            v.setContentDescription(k);
            Ui.press(v);
            v.setOnClickListener(x -> s.close(() -> {
                Project.Layer l = new Project.Layer();
                l.kind = "shape";
                l.shape = k;
                l.color = Ui.ACCENTS[0];
                time(l);
                change(() -> p.layers.add(l));
                onSelect("layer", l.id);
            }));
            row.addView(v, Ui.margins(Ui.lp(0, Ui.MATCH, 1), this, 0, 0, i % 4 == 3 ? 0 : 8, 0));
        }
        s.add(grid).show();
    }

    private void savePicture() {
        if (p.clips.isEmpty()) return;
        player.snapshot(b -> {
            if (b == null) {
                say("The picture couldn't be saved");
                return;
            }
            disk.execute(() -> {
                String m;
                File f = new File(getCacheDir(), p.name.replaceAll("[\\\\/:*?\"<>|]", "_") + " " + stamp(time()).replace(':', '-') + ".png");
                try {
                    try (OutputStream os = new FileOutputStream(f)) {
                        b.compress(Bitmap.CompressFormat.PNG, 100, os);
                    }
                    String to = DownloadManager.get(this).destUri;
                    Storage.save(this, f, to);
                    m = "Picture saved to " + Storage.label(to);
                } catch (Exception e) {
                    m = "The picture couldn't be saved";
                }
                Storage.deleteTree(f);
                String r = m;
                main.post(() -> say(r));
            });
        });
    }

    // ───────────────────────────────────────────── export
    // ───────────────────────────────────────────── stickers
    private boolean hasSound() {
        if (photo()) return false;
        for (Project.Clip k : p.clips) if (k.hasAudio) return true;
        for (Project.Layer k : p.layers) if (k.kind.equals("video") && k.hasAudio) return true;
        return !p.sounds.isEmpty();
    }

    /** Turns what's on screen into a sticker. */
    void stickerSheet() {
        if (panelOpen) closePanel(true);
        player.pause();
        if (!any()) return;
        Stickers.Pack pack = StickerSheet.usual(this, sticker);
        Stickers.Sticker old = replace == null || pack == null ? null : pack.sticker(replace);
        if (photo()) {
            double a = p.aspect();
            int side = 512, w = (int) Math.round(a >= 1 ? side : side * a), h = (int) Math.round(a >= 1 ? side / a : side);
            player.snapshot(Math.max(2, w), Math.max(2, h), b -> stickerSheet(b, 0, 0, pack, old));
            return;
        }
        exporting = true;
        long at = time();
        Project snap = p.copy();
        player.close();                                      // frees the phone's decoders for the next screen
        player = null;
        Runnable home = () -> {
            exporting = false;
            if (isDestroyed()) return;
            makePlayer();
            refresh();
        };
        PartDialog.show(this, snap, "", old != null && old.moves ? old.at : snap.total() > Stickers.LONGEST_MS * 1000L ? at : 0, old != null && old.moves ? old.ms * 1000L : Long.MAX_VALUE, "Use this part", (start, len, first) -> {
            home.run();
            stickerSheet(first, start, len, pack, old);
        }, home);
    }

    private void stickerSheet(Bitmap look, long start, long len, Stickers.Pack pack, Stickers.Sticker old) {
        StickerSheet.options(this, old == null ? "New sticker" : "Make it again", look, !photo(), hasSound(), pack, old != null, old == null ? java.util.Collections.singletonList("🙂") : old.emoji,
                (o, emoji, into) -> makeSticker(o, start, len, emoji, into));
    }

    private void makeSticker(StickerMaker.Options o, long start, long len, List<String> emoji, Stickers.Pack pack) {
        exporting = true;
        save();
        Project snap = p.copy();
        android.content.Context app = getApplicationContext();
        boolean loud = hasSound();
        player.close();                                      // frees the phone's decoders
        player = null;
        String[] note = {""};
        Stickers.Pack[] into = {pack};
        Work.told(this, "Making the sticker", (progress, stop, tell) -> {
            StickerMaker.Made m = StickerMaker.of(app, snap, start, len, o, progress, stop, tell);
            note[0] = m.note;
            Stickers.Pack now = Stickers.load(app, pack.id);
            if (now == null) now = pack;
            into[0] = now;
            Stickers.Sticker k = replace == null ? null : now.sticker(replace);
            if (k == null) k = new Stickers.Sticker();
            else if (loud) k.sound = "";
            k.moves = m.moves;
            k.ms = m.ms;
            k.at = start;
            k.project = snap.id;
            k.emoji.clear();
            k.emoji.addAll(emoji);
            return Stickers.add(app, now, k, m.webp, m.sound);
        }, k -> StickerSheet.made(this, into[0], k, note[0], () -> {
            if (sticker == null) startActivity(new Intent(this, PackActivity.class).putExtra(PackActivity.EXTRA_PACK, into[0].id));
            else {
                if (!into[0].id.equals(sticker)) startActivity(new Intent(this, PackActivity.class).putExtra(PackActivity.EXTRA_PACK, into[0].id));
                finish();
            }
        }, () -> {
        }), () -> {
            exporting = false;
            makePlayer();
            refresh();
        });
    }

    private void exportSheet() {
        if (panelOpen) closePanel(true);
        player.pause();
        if (photo()) {
            photos.export();
            return;
        }
        android.content.SharedPreferences pref = getSharedPreferences("export", MODE_PRIVATE);
        Exporter.Settings o = new Exporter.Settings();
        o.format = pref.getString("format", "mp4");
        o.size = pref.getInt("size", 1080);
        o.fps = pref.getInt("fps", 30);
        o.quality = pref.getInt("quality", 1);
        o.kbps = pref.getInt("kbps", 12000);
        o.sound = pref.getInt("sound", 256);
        o.colors = pref.getInt("colors", 256);
        o.loop = pref.getBoolean("loop", true);
        if (gif) o.format = "gif";
        if (audio()) o.format = pref.getString("audioFormat", "mp3");
        Sheet s = new Sheet(this).title("Export");
        if (!audio()) {
            s.item(R.drawable.ic_sticker, "Make a WhatsApp sticker", "With sound if you like", this::stickerSheet);
            s.divider();
        }
        LinearLayout box = Ui.column(this);
        TextView info = Ui.text(this, "", 14, Ui.MUTED, false);
        LinearLayout pic = Ui.column(this), rate = Ui.column(this), snd = Ui.column(this), gifs = Ui.column(this);
        for (View v : new View[]{pic, snd, gifs}) v.setPadding(0, dp(10), 0, 0);
        Runnable show = () -> {
            int[] z = p.size(o.size);
            boolean g = o.format.equals("gif");
            info.setText((o.soundOnly() ? "" : z[0] + " × " + z[1] + ", ") + stamp(p.total()) + ", about " + Fmt.size(o.guess(p)));
            pic.setVisibility(o.soundOnly() || g ? View.GONE : View.VISIBLE);
            gifs.setVisibility(g ? View.VISIBLE : View.GONE);
            snd.setVisibility(o.soundOnly() && !o.format.equals("wav") && !o.format.equals("flac") ? View.VISIBLE : View.GONE);
            rate.setVisibility(o.quality == 3 ? View.VISIBLE : View.GONE);
        };
        boolean hevc = Exporter.canEncode("video/hevc");
        List<String> keys = new ArrayList<>(Arrays.asList(Exporter.FORMATS)), names = new ArrayList<>(Arrays.asList(Exporter.FORMAT_NAMES));
        if (!hevc) {
            names.remove(keys.indexOf("hevc"));
            keys.remove("hevc");
            if (o.format.equals("hevc")) o.format = "mp4";
        }
        if (audio()) for (int i = keys.size() - 1; i >= 0; i--) {
            if (MainActivity.indexOf(Exporter.FORMATS, keys.get(i)) < 6) {
                keys.remove(i);
                names.remove(i);
            } else names.set(i, names.get(i).replace(", sound only", ""));
        }
        int[] film = {o.size, o.fps}, small = {pref.getInt("gifSize", 360), pref.getInt("gifFps", 15)};        // GIFs keep their own size
        java.util.function.IntConsumer format = i -> {
            boolean was = o.format.equals("gif");
            o.format = keys.get(i);
            boolean is = o.format.equals("gif");
            if (is && !was) {
                o.size = small[0];
                o.fps = small[1];
            } else if (was && !is) {
                o.size = film[0];
                o.fps = film[1];
            }
        };
        if (o.format.equals("gif")) {
            o.size = small[0];
            o.fps = small[1];
        }
        label(box, "Format");
        box.addView(Chips.words(this, names.toArray(new String[0]), Math.max(0, keys.indexOf(o.format)), null, i -> {
            format.accept(i);
            show.run();
        }));
        int[] sizes = {480, 720, 1080, 1440, 2160};
        label(pic, "Resolution");
        pic.addView(Chips.words(this, new String[]{"480p", "720p", "1080p", "2K", "4K"}, at(sizes, film[0]), null, i -> {
            o.size = film[0] = sizes[i];
            show.run();
        }));
        int[] rates = {24, 25, 30, 50, 60};
        label(pic, "Frames per second");
        pic.addView(Chips.words(this, new String[]{"24", "25", "30", "50", "60"}, at(rates, film[1]), null, i -> {
            o.fps = film[1] = rates[i];
            show.run();
        }));
        label(pic, "Quality");
        pic.addView(Chips.words(this, new String[]{"Smaller file", "Balanced", "Best", "Own bitrate"}, o.quality, null, i -> {
            o.quality = i;
            show.run();
        }));
        new Form(this, rate, show).slider("Bitrate", 1, 100, 1, " Mbps", 12, true, () -> String.valueOf(o.kbps / 1000), v -> o.kbps = (int) EditEngine.num(v, 12) * 1000);
        pic.addView(rate);
        box.addView(pic);
        int[] gs = {240, 360, 480, 720}, gf = {8, 10, 12, 15, 20, 25}, gc = {32, 64, 128, 256};
        label(gifs, "Size");
        gifs.addView(Chips.words(this, new String[]{"240", "360", "480", "720"}, at(gs, small[0]), null, i -> {
            o.size = small[0] = gs[i];
            show.run();
        }));
        label(gifs, "Frames per second");
        gifs.addView(Chips.words(this, new String[]{"8", "10", "12", "15", "20", "25"}, at(gf, small[1]), null, i -> {
            o.fps = small[1] = gf[i];
            show.run();
        }));
        label(gifs, "Colours");
        gifs.addView(Chips.words(this, new String[]{"32", "64", "128", "256"}, at(gc, o.colors), null, i -> {
            o.colors = gc[i];
            show.run();
        }));
        label(gifs, "Plays");
        gifs.addView(Chips.words(this, new String[]{"Over and over", "Once"}, o.loop ? 0 : 1, null, i -> o.loop = i == 0));
        box.addView(gifs);
        int[] sb = {96, 128, 192, 256, 320};
        label(snd, "Quality");
        snd.addView(Chips.words(this, new String[]{"96 kbps", "128 kbps", "192 kbps", "256 kbps", "320 kbps"}, at(sb, o.sound), null, i -> {
            o.sound = sb[i];
            show.run();
        }));
        box.addView(snd);
        s.body.addView(box);
        s.body.addView(info, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 20, 18, 20, 4));
        s.body.addView(Ui.text(this, "Saved to " + Storage.label(DownloadManager.get(this).destUri), 14, Ui.MUTED, false), Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 20, 0, 20, 8));
        show.run();
        s.button("Export", R.drawable.ic_upload, Btn.PRIMARY, () -> {
            android.content.SharedPreferences.Editor e = pref.edit();
            if (audio()) e.putString("audioFormat", o.format);
            else if (!gif) e.putString("format", o.format);
            e.putInt("gifSize", small[0]).putInt("gifFps", small[1]).putInt("colors", o.colors).putBoolean("loop", o.loop).putInt("sound", o.sound).putInt("size", film[0]).putInt("fps", film[1]).putInt("quality", o.quality).putInt("kbps", o.kbps).apply();
            runExport(o);
        });
        s.show();
    }

    void label(LinearLayout to, String s) {
        to.addView(Ui.text(this, s, 14, Ui.MUTED, true), Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 20, to.getChildCount() == 0 && to.getParent() == null ? 6 : 16, 20, 9));
    }

    private static int at(int[] a, int v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return i;
        return -1;
    }

    private void runExport(Exporter.Settings o) {
        exporting = true;
        save();
        player.snapshot(b -> {
            player.close();                                  // frees the phone's decoders for the export
            player = null;
            startExport(o, b);
        });
    }

    private void startExport(Exporter.Settings o, Bitmap art) {
        boolean[] stop = {false};
        android.app.Dialog d = new android.app.Dialog(this, R.style.Studio) {
            @Override
            public void onBackPressed() {
                Sheet.confirm(StudioActivity.this, "Stop exporting?", "What's done so far is thrown away. Your project stays as it is.", "Stop", () -> stop[0] = true);
            }
        };
        LinearLayout c = Ui.column(this);
        c.setGravity(Gravity.CENTER);
        c.setBackgroundColor(Ui.BG);
        c.setPadding(dp(28), dp(28), dp(28), dp(28));
        ThumbView v = new ThumbView(this);
        v.setArt(art, o.soundOnly() ? R.drawable.ic_music : R.drawable.ic_film);
        v.setState(0, true, false);
        double a = p.aspect();
        float room = Math.min(getResources().getConfiguration().screenWidthDp - 56, 460), tall = getResources().getConfiguration().screenHeightDp * .46f;
        float w = (float) Math.min(room, tall * a);
        c.addView(v, Ui.lp(dp(w), dp((float) (w / a))));
        TextView pct = Ui.text(this, "Starting", 34, Ui.FG, true);
        pct.setGravity(Gravity.CENTER);
        c.addView(pct, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 24, 0, 6));
        TextView left = Ui.text(this, "You can use other apps. The export carries on.", 14, Ui.MUTED, false);
        left.setGravity(Gravity.CENTER);
        c.addView(left, Ui.lp(Ui.MATCH, Ui.WRAP));
        Btn no = new Btn(this, "Cancel", 0, Btn.TONAL);
        no.setOnClickListener(x -> d.onBackPressed());
        c.addView(no, Ui.margins(Ui.lp(dp(180), dp(48)), this, 0, 26, 0, 0));
        d.setContentView(c);
        d.show();
        EditEngine.hold(true);
        EditEngine.status = p.name;
        EditEngine.statusPct = 0;
        DownloadService.start(this);
        long t0 = System.currentTimeMillis();
        long[] told = {0};
        String dest = DownloadManager.get(this).destUri;
        Project snap = p.copy();
        android.content.Context app = getApplicationContext();
        new Thread(() -> {
            String err = null;
            String[] saved = null;
            File dir = new File(getCacheDir(), "export");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File f = new File(dir, snap.name.replaceAll("[\\\\/:*?\"<>|]", "_").trim() + "." + o.ext());
            try {
                if (dir.getUsableSpace() < o.guess(snap) * 2 + 50_000_000L) throw new java.io.IOException("There isn't enough free space on the phone for this export. Choose a smaller size or free some space.");
                new Exporter(app, snap, o, x -> {
                    EditEngine.statusPct = x * 100;
                    long n = System.currentTimeMillis();
                    if (n - told[0] < 200) return;
                    told[0] = n;
                    main.post(() -> {
                        pct.setText(Math.round(x * 100) + "%");
                        v.setState((float) x, false, true);
                        long rest = x > .04 ? (long) ((n - t0) / x * (1 - x) / 1000) : -1;
                        if (rest >= 0) left.setText(rest < 5 ? "Almost done" : rest < 60 ? "About " + (rest / 5 + 1) * 5 + " seconds left" : "About " + (rest / 60 + 1) + " minutes left");
                    });
                }, () -> stop[0]).run(f);
                main.post(() -> {
                    v.setState(1, false, true);
                    pct.setText("Saving");
                });
                saved = Storage.save(app, f, dest);
            } catch (Exporter.Stopped e) {
                err = "";
            } catch (OutOfMemoryError e) {
                err = "The phone ran out of memory. Try a smaller size.";
            } catch (Throwable e) {
                err = String.valueOf(e.getMessage()).contains("ENOSPC") ? "The phone is full. Free some space and try again." : String.valueOf(e.getMessage());
            }
            Storage.deleteTree(dir);
            EditEngine.hold(false);
            EditEngine.status = "";
            String bad = err;
            String[] ok = saved;
            main.post(() -> {
                exporting = false;
                if (isDestroyed()) return;
                d.dismiss();
                makePlayer();
                refresh();
                if (ok != null) exported(ok, dest);
                else if (bad == null || bad.isEmpty()) say("Export stopped");
                else {
                    Sheet s = new Sheet(this).title("The export didn't finish").message(bad);
                    s.button("Change settings", 0, Btn.PRIMARY, this::exportSheet);
                    s.button("Close", 0, Btn.TONAL, null);
                    s.show();
                }
            });
        }, "export").start();
    }

    void exported(String[] out, String dest) {
        Sheet s = new Sheet(this).title("Saved").message(out[0] + "\nIn " + Storage.label(dest));
        s.button("Open", R.drawable.ic_square_play, Btn.PRIMARY, () -> {
            try {
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(out[1]), out[2]).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), out[0]));
            } catch (Exception e) {
                say("No app on this phone can open this file");
            }
        });
        s.button("Share", R.drawable.ic_share_2, Btn.TONAL, () -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, Uri.parse(out[1])).setType(out[2]).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share")));
        s.show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) {
            atEnd = false;
            return;
        }
        List<Uri> l = new ArrayList<>();
        ClipData c = data.getClipData();
        if (c != null) for (int i = 0; i < c.getItemCount(); i++) if (c.getItemAt(i).getUri() != null) l.add(c.getItemAt(i).getUri());
        if (l.isEmpty() && data.getData() != null) l.add(data.getData());
        if (l.isEmpty()) return;
        bring(l, req == REQ_SOUND ? SOUND_AS : importAs, atEnd);
    }
}
