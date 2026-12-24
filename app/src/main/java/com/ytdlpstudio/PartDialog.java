package com.ytdlpstudio;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Full screen: which part of a video or song becomes the sticker? The part plays over and over while it's being chosen. */
final class PartDialog implements Player.Listener, PartView.Host {
    interface Done {
        /** Times in microseconds. first = the first picture, or null for sounds. */
        void use(long start, long len, Bitmap first);
    }

    private final Activity a;
    private final Project p;
    private final Dialog dlg;
    private final Strips strips;
    private final PartView part;
    private final TextView from, length, note;
    private final ImageView play;
    private final FrameLayout stage;
    private final LinearLayout root, low;
    private final Runnable cancel;
    private Player player;
    /** Should be playing, whatever the player does right now; the last jump back hasn't arrived yet. */
    private boolean on = true, jumped, over;

    static void show(Activity a, Project p, String sub, long start, long len, String ok, Done done, Runnable cancel) {
        if (a.isFinishing() || a.isDestroyed()) return;
        new PartDialog(a, p, sub, start, len, ok, done, cancel);
    }

    private PartDialog(Activity a, Project p, String sub, long start, long len, String ok, Done done, Runnable cancel) {
        this.a = a;
        this.p = p;
        this.cancel = cancel;
        boolean sound = p.clips.isEmpty();
        strips = new Strips(a, dp(64), this::redraw);
        part = new PartView(a, p, strips, start, len, Stickers.LONGEST_MS * 1000L, this);
        player = new Player(a, this);
        player.blind = sound;
        player.set(p);

        dlg = new Dialog(a, R.style.Studio) {
            @Override
            public void onBackPressed() {
                leave();
            }
        };
        root = Ui.column(a);
        LinearLayout page = new LinearLayout(a) {
            @Override
            protected void onWindowVisibilityChanged(int v) {
                super.onWindowVisibilityChanged(v);
                if (v == VISIBLE || !on || player == null) return;           // another app is in front
                on = false;
                player.pause();
                face();
            }
        };
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.BG);
        LinearLayout top = Ui.row(a);
        top.setPadding(dp(6), dp(5), dp(14), dp(5));
        View x = Ui.iconButton(a, R.drawable.ic_x, "Cancel");
        x.setOnClickListener(v -> leave());
        top.addView(x);
        LinearLayout names = Ui.column(a);
        names.addView(Ui.text(a, "Which part?", 17, Ui.FG, true));
        TextView s = Ui.text(a, sub, 13, Ui.MUTED, false);
        Form.ellipsize(s, 1);
        s.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
        names.addView(s, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 0, 2, 0, 0));
        top.addView(names, Ui.margins(Ui.lp(0, Ui.WRAP, 1), a, 4, 0, 8, 0));
        page.addView(top);
        page.addView(root, Ui.lp(Ui.MATCH, 0, 1));

        stage = new FrameLayout(a);
        play = Ui.icon(a, R.drawable.ic_play, Ui.FG, 64);
        play.setPadding(dp(20), dp(20), dp(20), dp(20));
        play.setBackground(Ui.round(a, 0xB30C0E10, 32));
        play.setVisibility(View.INVISIBLE);
        if (!sound) {
            SurfaceView view = new SurfaceView(a) {
                @Override
                protected void onMeasure(int w, int h) {
                    float W = MeasureSpec.getSize(w), H = MeasureSpec.getSize(h);
                    double k = p.aspect();
                    setMeasuredDimension(Math.max(2, (int) Math.min(W, H * k) / 2 * 2), Math.max(2, (int) Math.min(H, W / k) / 2 * 2));
                }
            };
            view.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override
                public void surfaceCreated(SurfaceHolder h) {
                }

                @Override
                public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) {
                    if (player != null) player.window(h.getSurface(), w, hh);
                }

                @Override
                public void surfaceDestroyed(SurfaceHolder h) {
                    if (player != null) player.noWindow();
                }
            });
            stage.addView(view, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH, Gravity.CENTER));
        }
        stage.addView(play, new FrameLayout.LayoutParams(dp(64), dp(64), Gravity.CENTER));
        stage.setOnClickListener(v -> toggle());

        low = Ui.column(a);
        low.setPadding(0, dp(14), 0, dp(16));
        low.addView(part, Ui.lp(Ui.MATCH, Ui.WRAP));
        LinearLayout steps = Ui.row(a);
        from = Ui.text(a, "", 16, Ui.FG, true);
        length = Ui.text(a, "", 16, Ui.FG, true);
        steps.addView(step("Starts at", from, "Start earlier", "Start later", (by, end) -> nudge(by, 0, end)), Ui.lp(0, Ui.WRAP, 1));
        steps.addView(step("Length", length, "Shorter", "Longer", (by, end) -> nudge(0, by, end)), Ui.margins(Ui.lp(0, Ui.WRAP, 1), a, 10, 0, 0, 0));
        low.addView(steps, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 16, 14, 16, 0));
        note = Ui.text(a, sound ? "WhatsApp allows 10 seconds at most." : "WhatsApp allows 10 seconds at most. Shorter stickers look sharper.", 13, Ui.MUTED, false);
        note.setGravity(Gravity.CENTER);
        low.addView(note, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 20, 14, 20, 0));
        Btn go = new Btn(a, ok, 0, Btn.PRIMARY);
        go.setOnClickListener(v -> finish(done, sound));
        low.addView(go, Ui.margins(Ui.lp(Ui.MATCH, dp(50)), a, 16, 14, 16, 0));
        root.addView(stage);
        root.addView(low);
        arrange();
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) v.post(this::arrange);
        });
        label();
        dlg.setContentView(page);
        dlg.setOnDismissListener(z -> close());
        dlg.show();
        player.seek(part.start);
        player.play();
        face();
    }

    /** Controls below the picture, or beside it on a phone held sideways. */
    private void arrange() {
        Configuration k = a.getResources().getConfiguration();
        boolean side = k.screenWidthDp > k.screenHeightDp && k.screenHeightDp < 520;
        root.setOrientation(side ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        root.setGravity(side ? Gravity.CENTER_VERTICAL : Gravity.NO_GRAVITY);
        stage.setLayoutParams(side ? Ui.margins(Ui.lp(0, Ui.MATCH, 1), a, 12, 0, 0, 12) : Ui.margins(Ui.lp(Ui.MATCH, 0, 1), a, 12, 4, 12, 0));
        low.setLayoutParams(side ? Ui.lp(0, Ui.WRAP, 1.1f) : Ui.lp(Ui.MATCH, Ui.WRAP));
        note.setVisibility(side ? View.GONE : View.VISIBLE);
    }

    private int dp(float v) {
        return Ui.dp(a, v);
    }

    private interface Step {
        /** done = play it from here now. */
        void by(long us, boolean done);
    }

    /** A value with a button on each side; holding a button keeps going. */
    private View step(String name, TextView value, String less, String more, Step to) {
        LinearLayout box = Ui.row(a);
        box.setBackground(Ui.round(a, Ui.SURFACE, 14));
        box.setPadding(dp(3), dp(7), dp(3), dp(7));
        box.addView(press(R.drawable.ic_minus, less, -1, to));
        LinearLayout mid = Ui.column(a);
        mid.setGravity(Gravity.CENTER);
        mid.addView(Ui.text(a, name, 12.5f, Ui.MUTED, false), Ui.lp(Ui.WRAP, Ui.WRAP));
        value.setSingleLine(true);
        mid.addView(value, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 0, 3, 0, 0));
        box.addView(mid, Ui.lp(0, Ui.WRAP, 1));
        box.addView(press(R.drawable.ic_plus, more, 1, to));
        return box;
    }

    private View press(int icon, String what, int way, Step to) {
        ImageView v = Ui.iconButton(a, icon, what);
        v.setOnClickListener(x -> to.by(way * 100_000L, true));
        v.setOnLongClickListener(x -> {
            x.post(new Runnable() {
                private int n;

                @Override
                public void run() {
                    if (over) return;
                    if (!x.isPressed()) {
                        to.by(0, true);
                        return;
                    }
                    to.by(way * (n++ < 8 ? 100_000L : n < 30 ? 500_000L : 2_000_000L), false);
                    x.postDelayed(this, 110);
                }
            });
            return true;
        });
        return v;
    }

    private void nudge(long start, long len, boolean done) {
        part.set(part.start + start, part.len + len);
        onPart(part.start, done);
    }

    private void label() {
        from.setText(StudioActivity.stamp(part.start + 50_000));
        length.setText(String.format(java.util.Locale.US, "%.1f s", part.len / 1e6));
    }

    private void redraw() {
        part.invalidate();
    }

    // ───────────────────────────────────────────── playing
    @Override
    public void onPart(long at, boolean done) {
        label();
        if (player == null) return;
        if (!done) {
            if (player.playing()) player.pause();
            player.seek(Math.min(at, part.total - 1000));
            part.now(-1);
            return;
        }
        jumped = true;
        player.seek(part.start);
        if (on) player.play();
    }

    private void toggle() {
        if (player == null) return;
        on = !on;
        if (on) player.play();
        else player.pause();
        face();
    }

    private void face() {
        play.setVisibility(on && !p.clips.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        Ui.setIcon(play, on ? R.drawable.ic_pause : R.drawable.ic_play, Ui.FG);
        stage.setContentDescription(on ? "Pause" : "Play");
    }

    @Override
    public void onTime(long t) {
        if (over || player == null) return;
        long end = part.start + part.len;
        if (t >= end - 1000) {
            if (jumped && t < part.total - 1000) return;                 // old news
            jumped = true;
            player.seek(part.start);
            if (on) player.play();
            return;
        }
        jumped = false;
        part.now(t);
    }

    @Override
    public void onPlaying(boolean x) {
    }

    @Override
    public void onTrouble(String what) {
        note.setText(what);
        note.setVisibility(View.VISIBLE);
    }

    // ───────────────────────────────────────────── ending
    private void finish(Done done, boolean sound) {
        if (over || player == null) return;
        over = true;
        long s = part.start, l = part.len;
        player.pause();
        player.seek(s);
        if (sound) {
            dismiss();
            done.use(s, l, null);
            return;
        }
        double k = p.aspect();
        player.snapshot(Math.max(2, (int) (k >= 1 ? 512 : 512 * k)), Math.max(2, (int) (k >= 1 ? 512 / k : 512)), b -> {
            dismiss();
            if (!a.isDestroyed()) done.use(s, l, b);
        });
    }

    private void leave() {
        if (over) return;
        over = true;
        dismiss();
        if (cancel != null) cancel.run();
    }

    private void dismiss() {
        close();
        if (dlg.isShowing() && !a.isDestroyed()) dlg.dismiss();
    }

    /** Lets go of the phone's decoders before anything else needs them. */
    private void close() {
        Player x = player;
        player = null;
        strips.close();
        if (x == null) return;
        x.noWindow();
        x.close();
    }
}
