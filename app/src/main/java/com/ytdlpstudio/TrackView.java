package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.List;

/**
 * The editing timeline. The playhead stays in the middle and the tracks move under it.
 * Drag to scrub, pinch to zoom, tap to select, drag the yellow grips to trim, hold a clip to reorder.
 */
final class TrackView extends View {
    interface Host {
        Project project();

        void onScrub(long t, boolean done);

        void onSelect(String kind, String id);

        void onJoint(int after);

        /** A change is starting; everything until onCommit is one undo step. */
        void onBegin();

        void onLive(long show);

        void onCommit();

        void onAdd();

        void onAddSound();
    }

    private final Host host;
    private final Strips strips;
    private float pps;
    private long time;
    /** Moment drawn at the centre. Follows the playhead except while the start of a clip is trimmed. */
    private double view;
    String kind = "", id = "";

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG), pic = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final Rect cut = new Rect();
    private final Path path = new Path();
    private final float d;
    private final Drawable plus, mute, join, joined, note;
    private final OverScroller fling;
    private final ScaleGestureDetector pinch;
    private VelocityTracker speed;
    private final int slop;

    // gesture
    private static final int NONE = 0, WAIT = 1, SCRUB = 2, TRIM_L = 3, TRIM_R = 4, MOVE = 5, ORDER = 6, UPDOWN = 7, ZOOM = 8;
    private int mode;
    private float downX, downY, lastX, lastY, scrollY, snapX = -1;
    private long grab0, grab1, grab2;
    private double fixedRight;
    private int dragFrom, dragTo;
    private float dragX, dragLeft;
    private boolean snapped;

    TrackView(Context c, Host host, Strips strips) {
        super(c);
        this.host = host;
        this.strips = strips;
        d = Ui.dp(c, 100) / 100f;
        pps = 62 * d;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        fling = new OverScroller(c);
        fling.setFriction(.04f);
        text.setTextSize(11.5f * d);
        text.setTypeface(Ui.text(c, "", 14, 0, true).getTypeface());
        text.setFontFeatureSettings("tnum");
        line.setStrokeCap(Paint.Cap.ROUND);
        plus = Ui.drawable(c, R.drawable.ic_plus, Ui.ON_ACCENT);
        mute = Ui.drawable(c, R.drawable.ic_volume_x, Ui.FG);
        join = Ui.drawable(c, R.drawable.ic_plus, Ui.BG);
        joined = Ui.drawable(c, R.drawable.ic_blend, Ui.ON_ACCENT);
        note = Ui.drawable(c, R.drawable.ic_music, Ui.MUTED);
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector g) {
                pps = Math.max(5 * d, Math.min(520 * d, pps * g.getScaleFactor()));
                invalidate();
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        Ui.ownEdges(this);
        setContentDescription("Timeline");
    }

    // ───────────────────────────────────────────── from outside
    void time(long t) {
        if (mode != NONE && mode != WAIT) return;
        time = t;
        view = t;
        invalidate();
    }

    void select(String kind, String id) {
        this.kind = kind;
        this.id = id;
        invalidate();
    }

    boolean busy() {
        return mode > WAIT || !fling.isFinished();
    }

    /** Zooms so the whole project fits. */
    void fit() {
        long t = host.project().total();
        if (t > 0 && getWidth() > 0) pps = Math.max(5 * d, Math.min(120 * d, getWidth() * .8f / (t / 1e6f)));
        invalidate();
    }

    // ───────────────────────────────────────────── geometry
    private float x(double t) {
        return (float) (getWidth() / 2.0 + (t - view) * pps / 1e6);
    }

    private double at(float x) {
        return view + (x - getWidth() / 2.0) * 1e6 / pps;
    }

    private float mainY() {
        return 28 * d - scrollY;
    }

    private static final float MAIN = 58, LANE = 32, GAP = 5;

    private boolean onlySound() {
        return host.project().kind.equals("audio");
    }

    private float soundH() {
        return onlySound() ? 62 : 36;
    }

    private float mainH() {
        return onlySound() ? 0 : MAIN + 10;
    }

    private int lanes(boolean sounds) {
        int n = 0;
        Project p = host.project();
        if (sounds) for (Project.Sound s : p.sounds) n = Math.max(n, s.lane + 1);
        else for (Project.Layer l : p.layers) n = Math.max(n, l.lane + 1);
        return n;
    }

    private float layerY(int lane) {
        return mainY() + (mainH() + lane * (LANE + GAP)) * d;
    }

    private float soundY(int lane) {
        int n = lanes(false);
        return mainY() + (mainH() + n * (LANE + GAP) + lane * (soundH() + GAP)) * d;
    }

    private float contentH() {
        return soundY(Math.max(1, lanes(true))) + scrollY + 8 * d;
    }

    /** Where a clip is drawn: neighbours meet in the middle of a transition. */
    private long left(Project p, int i) {
        return p.startOf(i) + p.transAfter(i - 1) / 2;
    }

    private long right(Project p, int i) {
        return p.startOf(i) + p.clips.get(i).dur() - p.transAfter(i) / 2;
    }

    // ───────────────────────────────────────────── drawing
    @Override
    protected void onDraw(Canvas c) {
        Project p = host.project();
        float W = getWidth(), H = getHeight(), y = mainY();
        ruler(c, p, W);
        c.save();
        c.clipRect(0, 22 * d, W, H);
        if (mode == ORDER) order(c, p);
        else {
            for (int i = 0; i < p.clips.size(); i++) {
                float a = x(left(p, i)), b = x(right(p, i));
                if (b < -20 * d || a > W + 20 * d) continue;
                clip(c, p.clips.get(i), i, a + .75f * d, b - .75f * d, y, p);
            }
            for (int i = 0; i + 1 < p.clips.size(); i++) {
                if (kind.equals("clip") && (p.clips.get(i).id.equals(id) || p.clips.get(i + 1).id.equals(id))) continue;
                float j = x(right(p, i));
                boolean on = p.transAfter(i) > 0;
                r.set(j - 11 * d, y + 18 * d, j + 11 * d, y + 40 * d);
                fill.setColor(0x55000000);
                c.drawRoundRect(r.left - d, r.top - d, r.right + d, r.bottom + d, 7 * d, 7 * d, fill);
                fill.setColor(on ? Ui.ACCENT : Ui.FG);
                c.drawRoundRect(r, 6 * d, 6 * d, fill);
                icon(c, on ? joined : join, j, y + 29 * d, on ? 15 : 14);
            }
            if (!p.clips.isEmpty()) {                                              // add more at the end
                float e = x(p.mainEnd()) + (kind.equals("clip") && p.clips.get(p.clips.size() - 1).id.equals(id) ? 26 : 10) * d;
                fill.setColor(Ui.ACCENT);
                c.drawRoundRect(e, y + 11 * d, e + 36 * d, y + 47 * d, 10 * d, 10 * d, fill);
                icon(c, plus, e + 18 * d, y + 29 * d, 20);
            }
        }
        for (Project.Layer l : p.layers) layer(c, l, W);
        for (Project.Sound s : p.sounds) sound(c, s, W);
        if (p.sounds.isEmpty() && !p.clips.isEmpty()) {
            float a = x(0), b = Math.max(a + 150 * d, x(p.total())), t = soundY(0);
            fill.setColor(Ui.SURFACE);
            c.drawRoundRect(a, t, b, t + soundH() * d, 8 * d, 8 * d, fill);
            float tx = Math.max(a, 0) + 12 * d;
            icon(c, note, tx + 7 * d, t + soundH() * d / 2, 15);
            text.setColor(Ui.MUTED);
            text.setTextSize(13 * d);
            c.drawText("Add music", tx + 22 * d, t + soundH() * d / 2 + 4.5f * d, text);
            text.setTextSize(11.5f * d);
        }
        selected(c, p);
        if (snapX >= 0) {
            line.setColor(Ui.ACCENT);
            line.setStrokeWidth(1.5f * d);
            c.drawLine(snapX, 22 * d, snapX, H, line);
        }
        c.restore();
        float m = mode == TRIM_L || mode == TRIM_R || mode == MOVE ? x(time) : W / 2;
        fill.setColor(0x66000000);
        c.drawRoundRect(m - 2 * d, 18 * d, m + 2 * d, H, 2 * d, 2 * d, fill);
        fill.setColor(Ui.FG);
        c.drawRoundRect(m - d, 18 * d, m + d, H, d, d, fill);
        c.drawCircle(m, 19 * d, 3.5f * d, fill);
    }

    private void ruler(Canvas c, Project p, float W) {
        double[] steps = {.1, .2, .5, 1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 1800};
        double step = 3600;
        for (double s : steps) if (s * pps >= 58 * d) {
            step = s;
            break;
        }
        text.setTextAlign(Paint.Align.CENTER);
        double from = Math.max(0, Math.floor(at(0) / 1e6 / step) * step), to = at(W) / 1e6;
        fill.setColor(Ui.LINE);
        for (double s = from; s <= to; s += step) {
            float a = x(s * 1e6);
            text.setColor(s * 1e6 > p.total() + 1000 ? Ui.LINE : Ui.DIM);
            c.drawText(label(s, step), a, 13 * d, text);
            c.drawCircle(x((s + step / 2) * 1e6), 9 * d, 1.2f * d, fill);
        }
        text.setTextAlign(Paint.Align.LEFT);
    }

    static String label(double s, double step) {
        long tenths = Math.round(s * 10);
        String t = (tenths / 600) + ":" + String.format(java.util.Locale.US, "%02d", tenths / 10 % 60);
        return step < 1 ? t + "." + tenths % 10 : t;
    }

    private void icon(Canvas c, Drawable i, float cx, float cy, float size) {
        float h = size * d / 2;
        i.setBounds((int) (cx - h), (int) (cy - h), (int) (cx + h), (int) (cy + h));
        i.draw(c);
    }

    private void clip(Canvas c, Project.Clip k, int index, float a, float b, float y, Project p) {
        float h = MAIN * d;
        c.save();
        r.set(a, y, b, y + h);
        path.reset();
        path.addRoundRect(r, 8 * d, 8 * d, Path.Direction.CW);
        c.clipPath(path);
        c.drawColor(Ui.RAISED);
        float asp = (float) Math.max(.56, Math.min(1.78, k.w / (double) Math.max(1, k.h)));
        float tile = h * asp;
        double perTile = tile / pps * 1e6 * k.speed;                                 // source time one picture stands for
        long step = 250_000;
        while (step * 2 <= perTile) step *= 2;
        double srcLeft = k.in + (at(Math.max(a, 0)) - p.startOf(index)) * k.speed;
        for (long n = (long) Math.floor(srcLeft / perTile); ; n++) {
            float tx = x(p.startOf(index) + (n * perTile - k.in) / k.speed);
            if (tx > Math.min(b, getWidth())) break;
            Bitmap m = strips.get(k.path, k.image, (long) Math.max(0, Math.min(k.srcDur - 1, n * perTile + perTile / 2)), step);
            if (m == null) continue;
            r.set(tx, y, tx + tile + 1, y + h);
            cover(m, r);
            c.drawBitmap(m, cut, r, pic);
        }
        float tx = Math.max(a, 0) + 6 * d;
        if (k.hasAudio && k.vol == 0) {
            chip(c, tx, y + 5 * d, 20 * d);
            icon(c, mute, tx + 10 * d, y + 13 * d, 13);
            tx += 24 * d;
        }
        if (k.speed != 1) tx = tag(c, tx, y, Form.fmt(k.speed, false) + "×");
        if (kind.equals("clip") && k.id.equals(id)) tag(c, tx, y, secs(k.dur()));
        c.restore();
    }

    private static String secs(long us) {
        return String.format(java.util.Locale.US, "%.1f s", us / 1e6);
    }

    private void chip(Canvas c, float x, float y, float w) {
        fill.setColor(0xB31A1D21);
        c.drawRoundRect(x, y, x + w, y + 16 * d, 5 * d, 5 * d, fill);
    }

    private float tag(Canvas c, float x, float y, String s) {
        float w = text.measureText(s) + 10 * d;
        chip(c, x, y + 5 * d, w);
        text.setColor(Ui.FG);
        c.drawText(s, x + 5 * d, y + 17 * d, text);
        return x + w + 4 * d;
    }

    /** Centre-crops m to the shape of box (result in `cut`). */
    private void cover(Bitmap m, RectF box) {
        float k = Math.max(box.width() / m.getWidth(), box.height() / m.getHeight());
        int w = Math.round(box.width() / k), h = Math.round(box.height() / k);
        cut.set((m.getWidth() - w) / 2, (m.getHeight() - h) / 2, (m.getWidth() + w) / 2, (m.getHeight() + h) / 2);
    }

    static final int TEXT_BAR = 0xFF46597A, PICTURE_BAR = 0xFF3E6354, SOUND_BAR = 0xFF4E4630;

    private void layer(Canvas c, Project.Layer l, float W) {
        float a = x(l.start) + .75f * d, b = x(l.end()) - .75f * d, y = layerY(l.lane), h = LANE * d;
        if (b < 0 || a > W) return;
        c.save();
        r.set(a, y, b, y + h);
        path.reset();
        path.addRoundRect(r, 7 * d, 7 * d, Path.Direction.CW);
        c.clipPath(path);
        c.drawColor(l.kind.equals("text") ? TEXT_BAR : PICTURE_BAR);
        float tx = Math.max(a, 0) + 9 * d;
        if (l.kind.equals("image") || l.kind.equals("video")) {
            Bitmap m = strips.get(l.path, l.kind.equals("image"), l.in + 100_000, 1_000_000);
            if (m != null) {
                r.set(tx - 9 * d, y, tx + 31 * d, y + h);
                cover(m, r);
                c.drawBitmap(m, cut, r, pic);
                tx += 38 * d;
            }
        } else if (l.kind.equals("shape")) {
            fill.setColor(l.color);
            float s = 15 * d, asp = TextArt.shapeAspect(l.shape), sw = Math.min(s * asp, 26 * d), sh = sw / asp;
            c.save();
            c.translate(tx, y + (h - sh) / 2);
            c.drawPath(TextArt.shapePath(l.shape, sw, sh), fill);
            c.restore();
            tx += sw + 7 * d;
        }
        text.setColor(Ui.FG);
        text.setTextSize(12.5f * d);
        String s = l.kind.equals("text") ? l.text.replace('\n', ' ') : l.kind.equals("shape") ? "" : l.kind.equals("video") ? "Video" : "Picture";
        c.drawText(s, tx, y + h / 2 + 4.5f * d, text);
        text.setTextSize(11.5f * d);
        c.restore();
    }

    private void sound(Canvas c, Project.Sound s, float W) {
        float a = x(s.start) + .75f * d, b = x(s.end()) - .75f * d, y = soundY(s.lane), h = soundH() * d;
        if (b < 0 || a > W) return;
        c.save();
        r.set(a, y, b, y + h);
        path.reset();
        path.addRoundRect(r, 7 * d, 7 * d, Path.Direction.CW);
        c.clipPath(path);
        c.drawColor(SOUND_BAR);
        float[] w = strips.wave(s.path, s.srcDur);
        if (w != null && w.length > 0) {
            line.setColor(Ui.alpha(Ui.ACCENT, .75f));
            line.setStrokeWidth(1.6f * d);
            float step = 3 * d, mid = y + h * .6f;
            for (float px = a + (float) Math.ceil((Math.max(a, 0) - a) / step) * step + step / 2; px < Math.min(b, W); px += step) {
                double src = s.in + (at(px) - s.start) * s.speed, half = step / pps * 1e6 * s.speed;
                int i0 = (int) (src / s.srcDur * w.length), i1 = Math.max(i0 + 1, (int) ((src + half) / s.srcDur * w.length));
                float v = 0;
                for (int i = Math.max(0, i0); i < Math.min(w.length, i1); i++) v = Math.max(v, w[i]);
                double loc = at(px) - s.start, left = s.end() - at(px);                     // the wave shows the fades
                double g = Math.min(1, s.vol) * (s.fadeIn > 0 ? Math.min(1, loc / s.fadeIn) : 1) * (s.fadeOut > 0 ? Math.min(1, left / s.fadeOut) : 1);
                float k = Math.max(.5f * d, (float) (v * g * h * .36f));
                c.drawLine(px, mid - k, px, mid + k, line);
            }
        }
        text.setColor(Ui.FG);
        c.drawText(s.name, Math.max(a, 0) + 8 * d, y + 13 * d, text);
        c.restore();
    }

    private void selected(Canvas c, Project p) {
        float[] b = selBox(p);
        if (b == null || mode == ORDER) return;
        float g = 15 * d, bar = 2.5f * d, k = 7 * d;
        fill.setColor(Ui.ACCENT);
        c.drawRect(b[0], b[1] - bar, b[2], b[1], fill);
        c.drawRect(b[0], b[3], b[2], b[3] + bar, fill);
        for (int side = 0; side < 2; side++) {
            float x0 = side == 0 ? b[0] - g : b[2], x1 = x0 + g;
            path.reset();
            r.set(x0, b[1] - bar, x1, b[3] + bar);
            path.addRoundRect(r, side == 0 ? new float[]{k, k, 0, 0, 0, 0, k, k} : new float[]{0, 0, k, k, k, k, 0, 0}, Path.Direction.CW);
            fill.setColor(Ui.ACCENT);
            c.drawPath(path, fill);
            line.setColor(Ui.ON_ACCENT);
            line.setStrokeWidth(2 * d);
            float cx = (x0 + x1) / 2, cy = (b[1] + b[3]) / 2;
            c.drawLine(cx, cy - 6 * d, cx, cy + 6 * d, line);
        }
    }

    /** Left, top, right, bottom of the selected item. */
    private float[] selBox(Project p) {
        switch (kind) {
            case "clip":
                for (int i = 0; i < p.clips.size(); i++) if (p.clips.get(i).id.equals(id)) return new float[]{x(left(p, i)), mainY(), x(right(p, i)), mainY() + MAIN * d};
                return null;
            case "layer":
                for (Project.Layer l : p.layers) if (l.id.equals(id)) return new float[]{x(l.start), layerY(l.lane), x(l.end()), layerY(l.lane) + LANE * d};
                return null;
            case "sound":
                for (Project.Sound s : p.sounds) if (s.id.equals(id)) return new float[]{x(s.start), soundY(s.lane), x(s.end()), soundY(s.lane) + soundH() * d};
                return null;
            default: return null;
        }
    }

    /** While reordering, clips become equal squares that make room for the one in hand. */
    private void order(Canvas c, Project p) {
        float s = MAIN * d, slot = s + 7 * d, y = mainY();
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < p.clips.size(); i++) {
            boolean held = i == dragFrom;
            if (held != (pass == 1)) continue;
            int at = i;
            if (!held && i > dragFrom && i <= dragTo) at--;
            else if (!held && i < dragFrom && i >= dragTo) at++;
            float a = held ? dragX - s / 2 : dragLeft + at * slot, top = held ? y - 5 * d : y;
            c.save();
            r.set(a, top, a + s, top + s);
            path.reset();
            path.addRoundRect(r, 9 * d, 9 * d, Path.Direction.CW);
            c.clipPath(path);
            c.drawColor(Ui.RAISED);
            Project.Clip k = p.clips.get(i);
            Bitmap m = strips.get(k.path, k.image, k.in, 250_000);
            if (m != null) {
                cover(m, r);
                c.drawBitmap(m, cut, r, pic);
            }
            c.restore();
            if (held) {
                line.setStyle(Paint.Style.STROKE);
                line.setColor(Ui.ACCENT);
                line.setStrokeWidth(2.5f * d);
                c.drawPath(path, line);
                line.setStyle(Paint.Style.FILL);
            }
        }
    }

    // ───────────────────────────────────────────── touch
    private final Runnable hold = this::held;

    private void held() {
        if (mode != WAIT) return;
        Project p = host.project();
        String[] hit = find(downX, downY);
        if (hit == null) return;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if (hit[0].equals("clip")) {
            if (p.clips.size() < 2) return;
            for (int i = 0; i < p.clips.size(); i++) if (p.clips.get(i).id.equals(hit[1])) dragFrom = dragTo = i;
            dragX = downX;
            dragLeft = downX - (dragFrom + .5f) * (MAIN + 7) * d;
            host.onBegin();
            mode = ORDER;
        } else {
            if (!hit[1].equals(id)) host.onSelect(hit[0], hit[1]);
            beginMove();
        }
        getParent().requestDisallowInterceptTouchEvent(true);
        invalidate();
    }

    private String[] find(float px, float py) {
        Project p = host.project();
        double t = at(px);
        if (!onlySound() && py >= mainY() && py <= mainY() + MAIN * d) {
            for (int i = 0; i < p.clips.size(); i++) if (t >= left(p, i) && t < right(p, i)) return new String[]{"clip", p.clips.get(i).id};
            return null;
        }
        for (Project.Layer l : p.layers) if (py >= layerY(l.lane) - 2 * d && py <= layerY(l.lane) + (LANE + 2) * d && t >= l.start && t < l.end()) return new String[]{"layer", l.id};
        for (Project.Sound s : p.sounds) if (py >= soundY(s.lane) - 2 * d && py <= soundY(s.lane) + (soundH() + 2) * d && t >= s.start && t < s.end()) return new String[]{"sound", s.id};
        return null;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (mode <= SCRUB || mode == ZOOM) pinch.onTouchEvent(e);
        float ex = e.getX(), ey = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                fling.forceFinished(true);
                speed = VelocityTracker.obtain();
                speed.addMovement(e);
                downX = lastX = ex;
                downY = lastY = ey;
                mode = WAIT;
                float[] b = selBox(host.project());
                if (b != null && ey > b[1] - 10 * d && ey < b[3] + 10 * d) {
                    float g = 15 * d, reach = 13 * d;
                    boolean l = ex > b[0] - g - reach && ex < b[0] + Math.min(6 * d, (b[2] - b[0]) / 3), r2 = ex > b[2] - Math.min(6 * d, (b[2] - b[0]) / 3) && ex < b[2] + g + reach;
                    if (l || r2) {
                        beginTrim(l);
                        return true;
                    }
                }
                postDelayed(hold, 380);
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                removeCallbacks(hold);
                if (mode <= SCRUB) mode = ZOOM;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (speed != null) speed.addMovement(e);
                move(ex, ey);
                lastX = ex;
                lastY = ey;
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(hold);
                up(e, ex, ey);
                if (speed != null) speed.recycle();
                speed = null;
                return true;
            default:
                return true;
        }
    }

    private void move(float ex, float ey) {
        switch (mode) {
            case WAIT: {
                float dx = Math.abs(ex - downX), dy = Math.abs(ey - downY);
                if (dx < slop && dy < slop) return;
                removeCallbacks(hold);
                getParent().requestDisallowInterceptTouchEvent(true);
                if (dy > dx && contentH() > getHeight()) {
                    mode = UPDOWN;
                    return;
                }
                String[] hit = find(downX, downY);
                if (hit != null && !hit[0].equals("clip") && hit[1].equals(id)) {
                    beginMove();
                    return;
                }
                mode = SCRUB;
                return;
            }
            case SCRUB: scrub(view - (ex - lastX) * 1e6 / pps, false); break;
            case UPDOWN:
                scrollY = Math.max(0, Math.min(Math.max(0, contentH() - getHeight()), scrollY - (ey - lastY)));
                invalidate();
                break;
            case TRIM_L:
            case TRIM_R: trim(ex); break;
            case MOVE: slide(ex); break;
            case ORDER: {
                dragX = ex;
                float slot = (MAIN + 7) * d;
                if (ex < 50 * d) dragLeft += 9 * d;
                if (ex > getWidth() - 50 * d) dragLeft -= 9 * d;
                int to = Math.max(0, Math.min(host.project().clips.size() - 1, (int) Math.floor((ex - dragLeft) / slot)));
                if (to != dragTo) {
                    dragTo = to;
                    Ui.tick(this);
                }
                invalidate();
                break;
            }
            default:
        }
    }

    private void up(MotionEvent e, float ex, float ey) {
        int was = mode;
        mode = NONE;
        snapX = -1;
        boolean cancel = e.getActionMasked() == MotionEvent.ACTION_CANCEL;
        switch (was) {
            case WAIT:
                if (!cancel) tap(ex, ey);
                break;
            case SCRUB: {
                speed.computeCurrentVelocity(1000);
                float v = speed.getXVelocity();
                if (Math.abs(v) > 250 * d && !cancel) {
                    fling.fling(0, 0, (int) -v, 0, Integer.MIN_VALUE, Integer.MAX_VALUE, 0, 0);
                    flingFrom = view;
                    postInvalidateOnAnimation();
                } else host.onScrub(time, true);
                break;
            }
            case TRIM_L:
            case TRIM_R:
            case MOVE:
                host.project().layOut();
                host.onCommit();
                glide(clampT(time));
                break;
            case ORDER: {
                Project p = host.project();
                if (dragTo != dragFrom && !cancel) {
                    Project.Clip k = p.clips.remove(dragFrom);
                    p.clips.add(dragTo, k);
                    host.onSelect("clip", k.id);
                }
                host.onCommit();
                glide(Math.min(p.startOf(Math.min(dragTo, p.clips.size() - 1)) + 1000, p.total()));
                break;
            }
            default:
        }
        invalidate();
    }

    private double flingFrom;

    @Override
    public void computeScroll() {
        if (fling.computeScrollOffset() && mode == NONE) {
            double t = flingFrom + fling.getCurrX() * 1e6 / pps;
            boolean edge = t <= 0 || t >= host.project().total();
            if (edge) fling.forceFinished(true);
            scrub(t, edge || fling.isFinished());
            postInvalidateOnAnimation();
        }
    }

    private long clampT(double t) {
        return (long) Math.max(0, Math.min(host.project().total(), t));
    }

    private void scrub(double t, boolean done) {
        view = time = clampT(t);
        host.onScrub(time, done);
        invalidate();
    }

    /** Brings the view back over the playhead after a trim. */
    private void glide(long to) {
        double from = view;
        time = to;
        host.onScrub(to, true);
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0, 1).setDuration(200);
        a.addUpdateListener(v -> {
            if (mode != NONE) return;
            view = from + (time - from) * (float) v.getAnimatedValue();
            invalidate();
        });
        a.start();
    }

    private void tap(float ex, float ey) {
        Project p = host.project();
        float y = mainY();
        if (ey >= y - 6 * d && ey <= y + (MAIN + 6) * d) {
            for (int i = 0; i + 1 < p.clips.size(); i++) {
                if (kind.equals("clip") && (p.clips.get(i).id.equals(id) || p.clips.get(i + 1).id.equals(id))) continue;
                if (Math.abs(ex - x(right(p, i))) < 17 * d) {
                    Ui.tick(this);
                    host.onJoint(i);
                    return;
                }
            }
            float e = x(p.mainEnd());
            if (!p.clips.isEmpty() && ex > e + 4 * d && ex < e + 66 * d) {
                Ui.tick(this);
                host.onAdd();
                return;
            }
        }
        if (p.sounds.isEmpty() && ey > soundY(0) && ey < soundY(0) + soundH() * d && ex > x(0)) {
            Ui.tick(this);
            host.onAddSound();
            return;
        }
        String[] hit = find(ex, ey);
        if (hit == null || hit[1].equals(id)) host.onSelect("", "");
        else {
            Ui.tick(this);
            host.onSelect(hit[0], hit[1]);
        }
        performClick();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    // ───────────────────────────────────────────── changing things
    private void beginTrim(boolean left) {
        Project p = host.project();
        mode = left ? TRIM_L : TRIM_R;
        snapped = false;
        getParent().requestDisallowInterceptTouchEvent(true);
        Ui.tick(this);
        host.onBegin();
        switch (kind) {
            case "clip": {
                int i = index(p);
                Project.Clip k = p.clips.get(i);
                grab0 = k.in;
                grab1 = k.out;
                fixedRight = x(right(p, i));
                break;
            }
            case "layer": {
                Project.Layer l = layer(p);
                grab0 = l.start;
                grab1 = l.len;
                grab2 = l.in;
                break;
            }
            default: {
                Project.Sound s = sound(p);
                grab0 = s.in;
                grab1 = s.out;
                grab2 = s.start;
            }
        }
    }

    private void beginMove() {
        Project p = host.project();
        mode = MOVE;
        snapped = false;
        host.onBegin();
        grab0 = kind.equals("layer") ? layer(p).start : sound(p).start;
    }

    private int index(Project p) {
        for (int i = 0; i < p.clips.size(); i++) if (p.clips.get(i).id.equals(id)) return i;
        return -1;
    }

    private Project.Layer layer(Project p) {
        for (Project.Layer l : p.layers) if (l.id.equals(id)) return l;
        return null;
    }

    private Project.Sound sound(Project p) {
        for (Project.Sound s : p.sounds) if (s.id.equals(id)) return s;
        return null;
    }

    private void trim(float ex) {
        Project p = host.project();
        double by = (ex - downX) * 1e6 / pps;
        if (kind.equals("clip")) {
            int i = index(p);
            Project.Clip k = p.clips.get(i);
            long least = Math.round(Project.MIN_CLIP * (double) k.speed);
            if (mode == TRIM_L) {
                k.in = Math.max(0, Math.min(k.out - least, grab0 + Math.round(by * k.speed)));
                if (k.image) {                                         // a picture just gets longer or shorter
                    k.out = Math.max(least, grab1 - Math.round(by));
                    k.in = 0;
                }
                view = right(p, i) - (fixedRight - getWidth() / 2.0) * 1e6 / pps;      // the far end stays put under the finger's clip
                time = Math.min(p.startOf(i) + p.transAfter(i - 1) + 1000, p.total());
            } else {
                long to = grab1 + Math.round(by * k.speed), snap = snapTo(p, p.startOf(i) + Math.round((to - k.in) / (double) k.speed), true);
                k.out = Math.max(k.in + least, Math.min(k.srcDur, snap >= 0 ? k.in + Math.round((snap - p.startOf(i)) * (double) k.speed) : to));
                time = Math.max(0, p.startOf(i) + k.dur() - p.transAfter(i) - 1000);
            }
        } else if (kind.equals("layer")) {
            Project.Layer l = layer(p);
            if (mode == TRIM_L) {
                long s = grab0 + Math.round(by), snap = snapTo(p, s, false);
                s = Math.max(0, Math.min(grab0 + grab1 - Project.MIN_CLIP, snap >= 0 ? snap : s));
                if (l.kind.equals("video")) s = Math.max(s, grab0 - Math.round(grab2 / (double) l.speed));
                l.start = s;
                l.len = grab0 + grab1 - s;
                if (l.kind.equals("video")) l.in = grab2 + Math.round((s - grab0) * (double) l.speed);
                time = s;
            } else {
                long e = grab0 + grab1 + Math.round(by), snap = snapTo(p, e, false);
                l.len = Math.max(Project.MIN_CLIP, (snap >= 0 ? snap : e) - l.start);
                if (l.kind.equals("video")) l.len = Math.min(l.len, Math.round((l.srcDur - l.in) / (double) l.speed));
                time = Math.max(0, l.end() - 1000);
            }
        } else {
            Project.Sound s = sound(p);
            long least = Math.round(Project.MIN_CLIP * (double) s.speed);
            if (mode == TRIM_L) {
                long st = grab2 + Math.round(by), snap = snapTo(p, st, false);
                if (snap >= 0) st = snap;
                long in = grab0 + Math.round((st - grab2) * (double) s.speed);
                in = Math.max(Math.max(0, grab0 - Math.round(grab2 * (double) s.speed)), Math.min(s.out - least, in));
                s.in = in;
                s.start = grab2 + Math.round((in - grab0) / (double) s.speed);
                time = s.start;
            } else {
                long e = grab2 + Math.round((grab1 - grab0) / (double) s.speed) + Math.round(by), snap = snapTo(p, e, false);
                if (snap >= 0) e = snap;
                s.out = Math.max(s.in + least, Math.min(s.srcDur, s.in + Math.round((e - s.start) * (double) s.speed)));
                time = Math.max(0, s.end() - 1000);
            }
        }
        time = clampT(time);
        host.onLive(time);
        invalidate();
    }

    private void slide(float ex) {
        Project p = host.project();
        long s = grab0 + Math.round((ex - downX) * 1e6 / pps), len = kind.equals("layer") ? layer(p).len : sound(p).dur();
        s = Math.max(0, s);
        long a = snapTo(p, s, false);
        if (a < 0) {
            long b = snapTo(p, s + len, false);
            if (b >= len) a = b - len;
        }
        if (a >= 0) s = a;
        if (kind.equals("layer")) layer(p).start = s;
        else sound(p).start = s;
        invalidate();
    }

    /** The nearest edge or the playhead, when close enough to jump to; -1 otherwise. */
    private long snapTo(Project p, long t, boolean clip) {
        List<Long> l = new ArrayList<>();
        l.add(0L);
        l.add((long) grabTime());
        if (!clip) for (int i = 0; i < p.clips.size(); i++) l.add(p.startOf(i) + p.clips.get(i).dur() - p.transAfter(i) / 2);
        for (Project.Layer x : p.layers) if (!x.id.equals(id)) {
            l.add(x.start);
            l.add(x.end());
        }
        for (Project.Sound x : p.sounds) if (!x.id.equals(id)) {
            l.add(x.start);
            l.add(x.end());
        }
        long best = -1;
        double near = 8 * d * 1e6 / pps;
        for (long x : l) if (Math.abs(x - t) < near) {
            near = Math.abs(x - t);
            best = x;
        }
        boolean on = best >= 0;
        if (on && !snapped) Ui.tick(this);
        snapped = on;
        snapX = on ? x(best) : -1;
        return best;
    }

    /** The playhead as it was when the drag began. */
    private double grabTime() {
        return view;
    }
}
