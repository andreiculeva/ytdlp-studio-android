package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Touch timeline: thumbnails, waveform, draggable start / end / cut handles and a playhead. */
final class TimelineView extends View {
    interface Listener {
        void onSeek(double t, boolean finished);

        void onMark(String kind, double t);
    }

    private Listener listener;
    double dur;
    double start, end = -1, cutA = -1, cutB = -1, pos;
    private final List<double[]> thumbTimes = new ArrayList<>();
    private final List<Bitmap> thumbs = new ArrayList<>();
    private float[] peaks;
    boolean hasVideo, hasAudio;
    private String drag;
    private float grab;
    private final android.graphics.Rect cut = new android.graphics.Rect();
    private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
    private String message = "";

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();

    TimelineView(Context c) {
        super(c);
        text.setColor(Ui.DIM);
        text.setTextSize(Ui.dp(c, 11));
        text.setTypeface(Ui.text(c, "", 14, 0, true).getTypeface());
        text.setFontFeatureSettings("tnum");
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setMedia(Double duration, boolean video, boolean audio) {
        dur = duration == null ? 0 : duration;
        hasVideo = video;
        hasAudio = audio;
        thumbs.clear();
        thumbTimes.clear();
        peaks = null;
        message = dur > 0 ? "" : "Length unknown";
        invalidate();
    }

    void clear(String msg) {
        dur = 0;
        thumbs.clear();
        thumbTimes.clear();
        peaks = null;
        message = msg;
        invalidate();
    }

    void addThumb(double t, Bitmap b) {
        thumbTimes.add(new double[]{t});
        thumbs.add(b);
        invalidate();
    }

    void setPeaks(float[] p) {
        peaks = p;
        invalidate();
    }

    void setMarks(Double s, Double e, Double a, Double b) {
        start = s == null ? 0 : s;
        end = e == null ? -1 : e;
        cutA = a == null ? -1 : a;
        cutB = b == null ? -1 : b;
        invalidate();
    }

    void setPos(double t) {
        pos = t;
        invalidate();
    }

    private float pad() {
        return Ui.dp(getContext(), 26);
    }

    private float xOf(double t) {
        float w = getWidth() - 2 * pad();
        return (float) (pad() + Math.max(0, Math.min(t, dur)) / (dur > 0 ? dur : 1) * w);
    }

    private double tOf(float x) {
        float w = getWidth() - 2 * pad();
        return Math.max(0, Math.min(dur, (x - pad()) / w * dur));
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int h = Ui.dp(getContext(), 112);
        setMeasuredDimension(MeasureSpec.getSize(wSpec), h);
    }

    private float top() {
        return Ui.dp(getContext(), 26);
    }

    @Override
    protected void onDraw(Canvas c) {
        float W = getWidth(), H = getHeight(), d = Ui.dp(getContext(), 1), l = pad(), R = W - pad(), y0 = top(), y1 = H - 6 * d;
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(Ui.DIM);
        fill.setShader(null);
        r.set(l, y0, R, y1);
        path.reset();
        path.addRoundRect(r, 6 * d, 6 * d, Path.Direction.CW);
        fill.setColor(Ui.BLACK);
        c.drawPath(path, fill);
        if (dur <= 0) {
            c.drawText(message, W / 2, (y0 + y1) / 2 + 4 * d, text);
            return;
        }
        // times above the strip, hidden while a handle shows its own time
        if (drag == null) {
            double[] steps = {0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200};
            double step = 7200;
            for (double s : steps) if ((R - l) / Math.max(1, dur / s) >= 58 * d) {
                step = s;
                break;
            }
            for (double t = 0; t <= dur + 1e-6; t += step) c.drawText(label(t, step < 1), xOf(t), 13 * d, text);
        }

        c.save();
        c.clipPath(path);
        if (hasVideo) {
            for (int i = 0; i < thumbs.size(); i++) {
                Bitmap b = thumbs.get(i);
                if (b == null) continue;
                // each frame fills its own slot from the middle, like a strip of film
                float x = xOf(thumbTimes.get(i)[0]), tw = (R - l) / 10, k = Math.max(tw / b.getWidth(), (y1 - y0) / b.getHeight());
                int sw = Math.round(tw / k), sh = Math.round((y1 - y0) / k);
                cut.set((b.getWidth() - sw) / 2, (b.getHeight() - sh) / 2, (b.getWidth() + sw) / 2, (b.getHeight() + sh) / 2);
                r.set(x, y0, x + tw - d, y1);
                c.drawBitmap(b, cut, r, picture);
            }
        }
        wave(c, l, R, hasVideo ? y1 - 26 * d : y0, y1, d);
        float sx = xOf(start), ex = xOf(end >= 0 ? end : dur);
        fill.setColor(0xB81A1D21);
        if (sx > l) c.drawRect(l, y0, sx, y1, fill);
        if (ex < R) c.drawRect(ex, y0, R, y1, fill);
        if (cutA >= 0 && cutB > cutA) {
            float ax = xOf(cutA), bx = xOf(cutB);
            c.save();
            c.clipRect(ax, y0, bx, y1);
            fill.setColor(0xCC1A1D21);
            c.drawRect(ax, y0, bx, y1, fill);
            line.setColor(Ui.RED);
            line.setStrokeWidth(1.5f * d);
            for (float x = ax - (y1 - y0); x < bx; x += 9 * d) c.drawLine(x, y1, x + (y1 - y0), y0, line);
            c.restore();
        }
        c.restore();

        // yellow frame around what stays, with a grip at each end
        fill.setColor(Ui.ACCENT);
        float g = 16 * d, bar = 3 * d;
        c.drawRect(sx - d, y0 - bar, ex + d, y0, fill);
        c.drawRect(sx - d, y1, ex + d, y1 + bar, fill);
        grip(c, sx - g, sx, y0 - bar, y1 + bar, true, d);
        grip(c, ex, ex + g, y0 - bar, y1 + bar, false, d);
        if (cutA >= 0 && cutB > cutA) {
            knob(c, xOf(cutA), y0, y1, d);
            knob(c, xOf(cutB), y0, y1, d);
        }

        float px = xOf(pos);
        fill.setColor(0x66000000);
        c.drawRoundRect(px - 2.5f * d, y0 - 7 * d, px + 2.5f * d, y1 + 6 * d, 2.5f * d, 2.5f * d, fill);
        fill.setColor(Ui.FG);
        c.drawRoundRect(px - 1.5f * d, y0 - 7 * d, px + 1.5f * d, y1 + 6 * d, 1.5f * d, 1.5f * d, fill);
        if (drag != null) {                                 // time under the finger
            String s = EditEngine.hms(pos);
            float tw = text.measureText(s) / 2 + 8 * d, cx = Math.max(tw, Math.min(W - tw, px));
            fill.setColor(drag.equals("pos") ? Ui.FG : drag.startsWith("cut") ? Ui.RED : Ui.ACCENT);
            c.drawRoundRect(cx - tw, 0, cx + tw, 18 * d, 6 * d, 6 * d, fill);
            text.setColor(Ui.BG);
            c.drawText(s, cx, 13 * d, text);
        }
    }

    private static String label(double t, boolean fine) {
        String s = EditEngine.hms(t);
        return !fine && s.contains(".") ? s.substring(0, s.indexOf('.')) : s;
    }

    private void wave(Canvas c, float l, float R, float y0, float y1, float d) {
        if (peaks == null || peaks.length == 0) {
            if (!hasVideo) c.drawText(hasAudio ? "Reading the sound" : "No sound", (l + R) / 2, (y0 + y1) / 2 + 4 * d, text);
            return;
        }
        if (hasVideo) {
            fill.setColor(0x99000000);
            c.drawRect(l, y0, R, y1, fill);
        }
        float step = 3 * d, mid = (y0 + y1) / 2, room = (y1 - y0) / 2 - 2 * d;
        int cols = Math.max(2, (int) ((R - l) / step));
        line.setColor(hasVideo ? 0xCCF3F1EC : Ui.MUTED);
        line.setStrokeWidth(1.8f * d);
        for (int k = 0; k < cols; k++) {
            int i0 = k * peaks.length / cols, i1 = Math.max(i0 + 1, (k + 1) * peaks.length / cols);
            float v = 0;
            for (int i = i0; i < i1 && i < peaks.length; i++) v = Math.max(v, peaks[i]);
            float x = l + (k + .5f) * step, h = Math.max(d * .5f, v * room);
            c.drawLine(x, mid - h, x, mid + h, line);
        }
    }

    private void grip(Canvas c, float x0, float x1, float y0, float y1, boolean left, float d) {
        float k = 7 * d;
        path.reset();
        r.set(x0, y0, x1, y1);
        path.addRoundRect(r, left ? new float[]{k, k, 0, 0, 0, 0, k, k} : new float[]{0, 0, k, k, k, k, 0, 0}, Path.Direction.CW);
        fill.setColor(Ui.ACCENT);
        c.drawPath(path, fill);
        line.setColor(Ui.ON_ACCENT);
        line.setStrokeWidth(2 * d);
        float cx = (x0 + x1) / 2, cy = (y0 + y1) / 2, a = left ? 2.5f * d : -2.5f * d;
        c.drawLine(cx + a, cy - 6 * d, cx - a, cy, line);
        c.drawLine(cx - a, cy, cx + a, cy + 6 * d, line);
    }

    private void knob(Canvas c, float x, float y0, float y1, float d) {
        fill.setColor(Ui.RED);
        c.drawRect(x - 1.5f * d, y0, x + 1.5f * d, y1, fill);
        float cy = (y0 + y1) / 2;
        c.drawRoundRect(x - 6 * d, cy - 13 * d, x + 6 * d, cy + 13 * d, 6 * d, 6 * d, fill);
        line.setColor(Ui.BG);
        line.setStrokeWidth(1.5f * d);
        c.drawLine(x - 1.8f * d, cy - 5 * d, x - 1.8f * d, cy + 5 * d, line);
        c.drawLine(x + 1.8f * d, cy - 5 * d, x + 1.8f * d, cy + 5 * d, line);
    }

    private String hit(float x) {
        String best = null;
        float bd = Ui.dp(getContext(), 20);
        float g = Ui.dp(getContext(), 8);
        float[] off = {-g, g, 0, 0};                  // the end grips sit just outside what they mark
        String[] kinds = {"start", "end", "cutA", "cutB"};
        double[] ts = {start, end >= 0 ? end : dur, cutA, cutB};
        for (int i = 0; i < kinds.length; i++) {
            if (ts[i] < 0 || (i >= 2 && !(cutA >= 0 && cutB > cutA))) continue;
            float dd = Math.abs(xOf(ts[i]) + off[i] - x);
            if (dd < bd) {
                bd = dd;
                best = kinds[i];
            }
        }
        return best;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (dur <= 0) return false;
        double t = tOf(e.getX() + grab);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                drag = hit(e.getX());
                grab = drag == null ? 0 : xOf(at(drag)) - e.getX();   // no jump when a handle is picked up
                if (drag == null) drag = "pos";
                else Ui.tick(this);
                // fall through
            case MotionEvent.ACTION_MOVE:
                apply(tOf(e.getX() + grab), false);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                apply(t, true);
                drag = null;
                grab = 0;
                invalidate();
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private double at(String kind) {
        switch (kind) {
            case "start": return start;
            case "end": return end >= 0 ? end : dur;
            case "cutA": return cutA;
            default: return cutB;
        }
    }

    private void apply(double t, boolean fin) {
        if (drag == null) return;
        double e = end >= 0 ? end : dur;
        switch (drag) {
            case "start":
                start = Math.max(0, Math.min(t, e - 0.05));
                t = start;
                break;
            case "end":
                t = Math.max(t, start + 0.05);
                end = t >= dur - 0.01 ? -1 : t;
                break;
            case "cutA":
                cutA = Math.max(0, Math.min(t, cutB - 0.05));
                t = cutA;
                break;
            case "cutB":
                cutB = Math.min(dur, Math.max(t, cutA + 0.05));
                t = cutB;
                break;
            default:
                break;
        }
        pos = t;
        invalidate();
        if (listener != null) {
            if (!drag.equals("pos")) listener.onMark(drag, t);
            listener.onSeek(t, fin);
        }
        if (fin) performClick();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
