package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.OverScroller;

/**
 * A film strip (or waveform) with a window on the part that's used. Drag the strip to move through it, the two ends to change
 * the length. Long files get a second, smaller strip of the whole file below, to jump around in.
 */
final class PartView extends View {
    interface Host {
        /** The part changed; at is the moment to show. done = the finger is up. */
        void onPart(long at, boolean done);
    }

    private static final int NONE = 0, WAIT = 1, LEFT = 2, RIGHT = 3, BODY = 4, WHOLE = 5;
    static final long LEAST = 500_000;
    private final float d;
    private final int slop;
    private final Project p;
    private final Strips strips;
    private final Host host;
    private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Rect cut = new Rect();
    private final Path path = new Path();
    private final OverScroller fling;
    private VelocityTracker vt;
    final long total, most;
    long start, len;
    private long now = -1;
    /** Time at the left margin; only differs from rest() while an end is being dragged, or just after. */
    private double left;
    private int mode, hit;
    private float downX, downY, lastX;
    private long grabStart, grabLen;

    PartView(Context c, Project p, Strips strips, long start, long len, long most, Host host) {
        super(c);
        this.p = p;
        this.strips = strips;
        this.host = host;
        this.most = most;
        d = Ui.dp(c, 100) / 100f;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        fling = new OverScroller(c);
        total = p.total();
        set(start, len);
        setContentDescription("Part to use");
        Ui.ownEdges(this);
    }

    // ───────────────────────────────────────────── measures
    boolean longer() {
        return total > most;
    }

    void set(long s, long l) {
        len = Math.max(Math.min(LEAST, total), Math.min(l, Math.min(most, total)));
        start = Math.max(0, Math.min(s, total - len));
        left = rest();
        invalidate();
    }

    void now(long t) {
        now = t;
        invalidate();
    }

    private float pad() {
        return (longer() ? 34 : 22) * d;
    }

    /** Pixels per microsecond. The longest part just fits. */
    private double pps() {
        return Math.max(1, getWidth() - 2 * pad()) / (double) (longer() ? most : Math.max(1, total));
    }

    /** Where the view comes to rest: the part in the middle, or the whole file when it fits. */
    private double rest() {
        return longer() ? start - (most - len) / 2.0 : 0;
    }

    private float x(double t) {
        return (float) (pad() + (t - left) * pps());
    }

    private float top() {
        return 8 * d;
    }

    private float bottom() {
        return top() + 64 * d;
    }

    private float whole() {
        return bottom() + 16 * d;
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Math.round((longer() ? 80 + 34 + 16 : 80) * d));
    }

    // ───────────────────────────────────────────── drawing
    @Override
    protected void onDraw(Canvas c) {
        float W = getWidth(), a = x(start), b = x(start + len), t = top(), e = bottom();
        if (mode == NONE && fling.isFinished()) {
            double to = rest(), gap = to - left;
            if (Math.abs(gap) * pps() > .5) {
                left += gap * .25;
                postInvalidateOnAnimation();
            } else left = to;
            a = x(start);
            b = x(start + len);
        }
        strip(c, Math.max(0, x(0)), Math.min(W, x(total)), t, e, left - pad() / pps(), pps(), 8 * d);
        fill.setColor(0xB01A1D21);
        c.drawRect(Math.max(0, x(0)), t, a, e, fill);
        c.drawRect(b, t, Math.min(W, x(total)), e, fill);
        if (now >= start && now <= start + len) {
            float k = x(now);
            fill.setColor(0x66000000);
            c.drawRect(k - 2 * d, t, k + 2 * d, e, fill);
            fill.setColor(Ui.FG);
            c.drawRect(k - d, t, k + d, e, fill);
        }
        // the frame, with an end to hold on each side
        fill.setColor(Ui.ACCENT);
        path.reset();
        path.setFillType(Path.FillType.EVEN_ODD);
        r.set(a - 14 * d, t - 3 * d, b + 14 * d, e + 3 * d);
        path.addRoundRect(r, 9 * d, 9 * d, Path.Direction.CW);
        r.set(a, t, b, e);
        path.addRect(r, Path.Direction.CW);
        c.drawPath(path, fill);
        line.setColor(Ui.ON_ACCENT);
        line.setStrokeWidth(2 * d);
        line.setStrokeCap(Paint.Cap.ROUND);
        float m = (t + e) / 2;
        c.drawLine(a - 7 * d, m - 9 * d, a - 7 * d, m + 9 * d, line);
        c.drawLine(b + 7 * d, m - 9 * d, b + 7 * d, m + 9 * d, line);
        if (!longer()) return;

        float y = whole(), z = y + 34 * d, w = W - 2 * pad();
        double k = w / total;
        strip(c, pad(), W - pad(), y, z, -pad() / k, k, 6 * d);
        float u = (float) (pad() + start * k), v = (float) Math.max(u + 6 * d, pad() + (start + len) * k);
        fill.setColor(0x8C1A1D21);
        c.drawRect(pad(), y, u, z, fill);
        c.drawRect(v, y, W - pad(), z, fill);
        line.setStyle(Paint.Style.STROKE);
        line.setColor(Ui.ACCENT);
        r.set(u - d, y - 2 * d, v + d, z + 2 * d);
        c.drawRoundRect(r, 3 * d, 3 * d, line);
        line.setStyle(Paint.Style.FILL);
    }

    /** Pictures between two edges; at = the time at x = 0, k = pixels per microsecond. */
    private void strip(Canvas c, float a, float b, float t, float e, double at, double k, float round) {
        if (b <= a) return;
        c.save();
        path.reset();
        path.setFillType(Path.FillType.WINDING);
        r.set(a, t, b, e);
        path.addRoundRect(r, round, round, Path.Direction.CW);
        c.clipPath(path);
        c.drawColor(Ui.RAISED);
        if (p.clips.isEmpty()) wave(c, a, b, t, e, at, k);
        for (int i = 0; i < p.clips.size(); i++) {
            Project.Clip q = p.clips.get(i);
            long from = p.startOf(i);
            float l = (float) Math.max(a, (from - at) * k), g = (float) Math.min(b, (from + q.dur() - at) * k);
            if (g <= l) continue;
            float tile = (e - t) * (float) Math.max(.56, Math.min(1.78, q.w / (double) Math.max(1, q.h)));
            double each = tile / k * q.speed;                         // source time one picture stands for
            long step = 250_000;
            while (step * 2 <= each) step *= 2;
            c.save();
            c.clipRect(l, t, g, e);
            for (long n = (long) Math.floor((q.in + (l / k + at - from) * q.speed) / each); ; n++) {
                float x = (float) ((from + (n * each - q.in) / q.speed - at) * k);
                if (x >= g) break;
                Bitmap m = strips.get(q.path, q.image, (long) Math.max(0, Math.min(q.srcDur - 1, n * each + each / 2)), step);
                if (m == null) continue;
                r.set(x, t, x + tile + 1, e);
                float s = Math.max(r.width() / m.getWidth(), r.height() / m.getHeight());
                int w = Math.round(r.width() / s), h = Math.round(r.height() / s);
                cut.set((m.getWidth() - w) / 2, (m.getHeight() - h) / 2, (m.getWidth() + w) / 2, (m.getHeight() + h) / 2);
                c.drawBitmap(m, cut, r, pic);
            }
            c.restore();
        }
        c.restore();
    }

    private void wave(Canvas c, float a, float b, float t, float e, double at, double k) {
        if (p.sounds.isEmpty()) return;
        Project.Sound s = p.sounds.get(0);
        float[] w = strips.wave(s.path, s.srcDur);
        if (w == null || w.length == 0) return;
        fill.setColor(Ui.MUTED);
        float mid = (t + e) / 2, tall = (e - t) / 2 - 5 * d, gap = 4 * d;
        double shift = at * k;
        for (long n = (long) Math.ceil((a + shift) / gap); n * gap - shift < b; n++) {
            double from = n * gap / k, to = (n + 1) * gap / k;
            int i = (int) Math.max(0, from / s.srcDur * w.length), j = (int) Math.min(w.length, Math.max(i + 1, to / s.srcDur * w.length));
            float v = 0;
            for (; i < j; i++) v = Math.max(v, w[i]);
            float h = Math.max(1.2f * d, Math.min(1, v) * tall), x = (float) (n * gap - shift);
            r.set(x, mid - h, x + 2.4f * d, mid + h);
            c.drawRoundRect(r, d, d, fill);
        }
    }

    // ───────────────────────────────────────────── touch
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float X = e.getX(), Y = e.getY();
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                fling.forceFinished(true);
                getParent().requestDisallowInterceptTouchEvent(true);
                downX = lastX = X;
                downY = Y;
                grabStart = start;
                grabLen = len;
                mode = WAIT;
                if (longer() && Y > (bottom() + whole()) / 2) hit = WHOLE;
                else {
                    float a = Math.abs(X - (x(start) - 7 * d)), b = Math.abs(X - (x(start + len) + 7 * d)), near = 26 * d;
                    hit = a <= b && a < near ? LEFT : b < near ? RIGHT : BODY;
                }
                if (hit == WHOLE) {
                    mode = WHOLE;
                    jump(X);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mode == WAIT) {
                    if (Math.abs(X - downX) < slop) return true;
                    mode = hit;
                    downX = lastX = X;
                    Ui.tick(this);
                }
                long by = Math.round((X - downX) / pps());
                if (mode == LEFT) {
                    long end = grabStart + grabLen;
                    start = Math.max(Math.max(0, end - most), Math.min(end - Math.min(LEAST, total), grabStart + by));
                    len = end - start;
                    host.onPart(start, false);
                } else if (mode == RIGHT) {
                    len = Math.max(Math.min(LEAST, total), Math.min(Math.min(most, total - start), grabLen + by));
                    host.onPart(start + len, false);
                } else if (mode == BODY) {
                    move(grabStart + (longer() ? -by : by));
                    host.onPart(start, false);
                } else if (mode == WHOLE) jump(X);
                lastX = X;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                int was = mode;
                mode = NONE;
                vt.computeCurrentVelocity(1000);
                float v = vt.getXVelocity();
                vt.recycle();
                vt = null;
                if (was == BODY && longer() && Math.abs(v) > 400 * d) {
                    fling.fling((int) (start * pps()), 0, (int) -v, 0, 0, (int) ((total - len) * pps()), 0, 0);
                    postInvalidateOnAnimation();
                    return true;
                }
                if (was != WAIT) host.onPart(start, true);
                else performClick();
                invalidate();
                return true;
            default:
                return true;
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void move(long to) {
        start = Math.max(0, Math.min(to, total - len));
        left = rest();
    }

    private void jump(float x) {
        move(Math.round((x - pad()) / Math.max(1, getWidth() - 2 * pad()) * total - len / 2.0));
        host.onPart(start, false);
        invalidate();
    }

    @Override
    public void computeScroll() {
        if (fling.isFinished()) return;
        boolean on = fling.computeScrollOffset();
        move(Math.round(fling.getCurrX() / pps()));
        host.onPart(start, !on || fling.isFinished());
        postInvalidateOnAnimation();
    }
}
