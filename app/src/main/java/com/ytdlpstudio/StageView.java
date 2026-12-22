package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Lies over the preview: tap things to select them, drag, pinch and turn them in place. */
final class StageView extends View {
    interface Host {
        Project project();

        long time();

        void onSelect(String kind, String id);

        void onBegin();

        void onLive(long show);

        void onCommit();

        void onDelete();

        void onEditText();

        void onTapEmpty();
    }

    private final Host host;
    String kind = "", id = "";
    /** Lets the clip itself be moved and scaled, not only layers. */
    boolean clips = true;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Drawable del, turn, pen;
    private final float d;
    private final int slop;
    private static final int NONE = 0, WAIT = 1, DRAG = 2, TURN = 3, PINCH = 4;
    private int mode;
    private float downX, downY, x0, y0, s0, a0, dist0, ang0, midX, midY;
    private boolean guideX, guideY, guideA;
    private long lastTap;

    StageView(Context c, Host h) {
        super(c);
        host = h;
        d = Ui.dp(c, 100) / 100f;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        del = Ui.drawable(c, R.drawable.ic_x, Ui.BG);
        turn = Ui.drawable(c, R.drawable.ic_rotate_cw, Ui.BG);
        pen = Ui.drawable(c, R.drawable.ic_pencil, Ui.BG);
        setContentDescription("Preview");
    }

    void select(String kind, String id) {
        this.kind = kind;
        this.id = id;
        invalidate();
    }

    private Project.Layer layer() {
        if (kind.equals("layer")) for (Project.Layer l : host.project().layers) if (l.id.equals(id)) return l;
        return null;
    }

    private Project.Clip clip() {
        if (kind.equals("clip")) for (Project.Clip c : host.project().clips) if (c.id.equals(id)) return c;
        return null;
    }

    private boolean visible(Project.Layer l) {
        if (l.hidden) return false;
        if (host.project().kind.equals("photo")) return true;
        long t = host.time();
        return t >= l.start && t < l.end() || t == l.end() && t >= host.project().total();
    }

    private Place place() {
        Project.Layer l = layer();
        if (l != null) return visible(l) && !l.locked ? Place.layer(l, getWidth(), getHeight()) : null;
        Project.Clip c = clip();
        Project p = host.project();
        if (c == null || !clips || p.clipAt(host.time()) < 0 || p.clips.get(p.clipAt(host.time())) != c) return null;
        return Place.clip(c, getWidth(), getHeight());
    }

    // ───────────────────────────────────────────── drawing
    @Override
    protected void onDraw(Canvas c) {
        Place b = place();
        if (b == null) return;
        float W = getWidth(), H = getHeight();
        if (mode != NONE) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.2f * d);
            p.setColor(Ui.ACCENT);
            p.setPathEffect(new DashPathEffect(new float[]{5 * d, 4 * d}, 0));
            if (guideX) c.drawLine(W / 2, 0, W / 2, H, p);
            if (guideY) c.drawLine(0, H / 2, W, H / 2, p);
            p.setPathEffect(null);
        }
        path.reset();
        for (int k = 0; k < 4; k++) {
            float[] q = b.corner(k);
            if (k == 0) path.moveTo(q[0], q[1]);
            else path.lineTo(q[0], q[1]);
        }
        path.close();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3.2f * d);
        p.setColor(0x55000000);
        c.drawPath(path, p);
        p.setStrokeWidth(1.6f * d);
        p.setColor(Ui.ACCENT);
        c.drawPath(path, p);
        Project.Layer l = layer();
        if (l == null) return;
        knob(c, b.corner(0), del);
        knob(c, b.corner(2), turn);
        if (l.kind.equals("text")) knob(c, b.corner(1), pen);
    }

    private void knob(Canvas c, float[] at, Drawable i) {
        inside(at);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x55000000);
        c.drawCircle(at[0], at[1] + d, 13 * d, p);
        p.setColor(Ui.FG);
        c.drawCircle(at[0], at[1], 12 * d, p);
        int h = (int) (7 * d);
        i.setBounds((int) at[0] - h, (int) at[1] - h, (int) at[0] + h, (int) at[1] + h);
        i.draw(c);
    }

    /** Knobs stay reachable when an item hangs over the edge. */
    private void inside(float[] at) {
        at[0] = Math.max(13 * d, Math.min(getWidth() - 13 * d, at[0]));
        at[1] = Math.max(13 * d, Math.min(getHeight() - 13 * d, at[1]));
    }

    private boolean on(float[] at, float x, float y) {
        inside(at);
        return Math.hypot(at[0] - x, at[1] - y) < 24 * d;
    }

    // ───────────────────────────────────────────── touch
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        Project.Layer l = layer();
        Project.Clip k = clip();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = x;
                downY = y;
                mode = WAIT;
                Place b = place();
                if (b != null && l != null && on(b.corner(2), x, y)) {
                    begin(l, k);
                    mode = TURN;
                    dist0 = (float) Math.hypot(x - b.cx, y - b.cy);
                    ang0 = (float) Math.toDegrees(Math.atan2(y - b.cy, x - b.cx));
                    midX = b.cx;
                    midY = b.cy;
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() == 2 && place() != null) {
                    if (mode == WAIT) begin(l, k);
                    grab(l, k);
                    mode = PINCH;
                    dist0 = (float) Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0));
                    ang0 = (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)));
                    midX = (e.getX(0) + e.getX(1)) / 2;
                    midY = (e.getY(0) + e.getY(1)) / 2;
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mode == WAIT && Math.hypot(x - downX, y - downY) > slop) {
                    if (place() == null || !place().hit(downX, downY, 14 * d)) {           // grab what's under the finger straight away
                        String[] hit = find(downX, downY);
                        if (hit == null) return true;
                        host.onSelect(hit[0], hit[1]);
                        l = layer();
                        k = clip();
                    }
                    if (l == null && k == null) return true;
                    begin(l, k);
                    downX = x;
                    downY = y;
                    mode = DRAG;
                }
                if (mode == DRAG) shift(l, k, x0 + (x - downX) / getWidth(), y0 + (y - downY) / getHeight());
                else if (mode == TURN) spin(l, k, (float) Math.hypot(x - midX, y - midY) / Math.max(1, dist0), (float) Math.toDegrees(Math.atan2(y - midY, x - midX)) - ang0);
                else if (mode == PINCH && e.getPointerCount() >= 2) {
                    float mx = (e.getX(0) + e.getX(1)) / 2, my = (e.getY(0) + e.getY(1)) / 2;
                    shift(l, k, x0 + (mx - midX) / getWidth(), y0 + (my - midY) / getHeight());
                    spin(l, k, (float) Math.hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)) / Math.max(1, dist0),
                            (float) Math.toDegrees(Math.atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0))) - ang0);
                }
                if (mode >= DRAG) {
                    host.onLive(-1);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                int was = mode;
                mode = NONE;
                guideX = guideY = guideA = false;
                if (was >= DRAG) host.onCommit();
                else if (was == WAIT && e.getActionMasked() == MotionEvent.ACTION_UP) tap(x, y);
                invalidate();
                return true;
            }
            default:
                return true;
        }
    }

    private String[] find(float x, float y) {
        Project p = host.project();
        for (int i = p.layers.size() - 1; i >= 0; i--) {
            Project.Layer l = p.layers.get(i);
            if (visible(l) && !l.locked && Place.layer(l, getWidth(), getHeight()).hit(x, y, 8 * d)) return new String[]{"layer", l.id};
        }
        int i = clips ? p.clipAt(host.time()) : -1;
        return i >= 0 && Place.clip(p.clips.get(i), getWidth(), getHeight()).hit(x, y, 0) ? new String[]{"clip", p.clips.get(i).id} : null;
    }

    private void tap(float x, float y) {
        Place b = place();
        Project.Layer l = layer();
        if (b != null && l != null) {
            if (on(b.corner(0), x, y)) {
                Ui.tick(this);
                host.onDelete();
                return;
            }
            if (l.kind.equals("text") && on(b.corner(1), x, y)) {
                host.onEditText();
                return;
            }
        }
        String[] hit = find(x, y);
        long now = System.currentTimeMillis();
        if (hit != null && hit[1].equals(id)) {
            if (l != null && l.kind.equals("text") && now - lastTap < 350) host.onEditText();
            else if (hit[0].equals("clip")) host.onTapEmpty();
        } else if (hit != null && hit[0].equals("layer")) {
            Ui.tick(this);
            host.onSelect(hit[0], hit[1]);
        } else host.onTapEmpty();
        lastTap = now;
        performClick();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void begin(Project.Layer l, Project.Clip k) {
        host.onBegin();
        grab(l, k);
        getParent().requestDisallowInterceptTouchEvent(true);
    }

    private void grab(Project.Layer l, Project.Clip k) {
        x0 = l != null ? l.x : k != null ? k.x : 0;
        y0 = l != null ? l.y : k != null ? k.y : 0;
        s0 = l != null ? l.scale : k != null ? k.scale : 1;
        a0 = l != null ? l.angle : k != null ? k.angle : 0;
    }

    private void shift(Project.Layer l, Project.Clip k, float x, float y) {
        float near = 7 * d;
        boolean gx = Math.abs(x) * getWidth() < near, gy = Math.abs(y) * getHeight() < near;
        if (gx && !guideX || gy && !guideY) Ui.tick(this);
        guideX = gx;
        guideY = gy;
        x = gx ? 0 : Math.max(-1, Math.min(1, x));
        y = gy ? 0 : Math.max(-1, Math.min(1, y));
        if (l != null) {
            l.x = x;
            l.y = y;
        } else if (k != null) {
            k.x = x;
            k.y = y;
        }
    }

    private void spin(Project.Layer l, Project.Clip k, float scale, float turn) {
        float a = ((a0 + turn) % 360 + 540) % 360 - 180;
        boolean g = false;
        for (int t = -180; t <= 180; t += 45) if (Math.abs(a - t) < 3) {
            a = t;
            g = true;
        }
        if (g && !guideA) Ui.tick(this);
        guideA = g;
        if (l != null) {
            l.scale = Math.max(.05f, Math.min(40, s0 * scale));
            l.angle = a;
        } else if (k != null) {
            float s = Math.max(.1f, Math.min(10, s0 * scale));
            k.scale = Math.abs(s - 1) < .025f ? 1 : s;
            k.angle = Math.abs(turn) < 8 && a0 == 0 ? 0 : a;         // a clip only turns when that's clearly meant
        }
    }
}
