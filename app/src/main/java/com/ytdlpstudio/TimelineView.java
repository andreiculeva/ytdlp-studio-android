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
    private String message = "Select a file to see its timeline";

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();

    TimelineView(Context c) {
        super(c);
        text.setColor(Ui.DIM);
        text.setTextSize(Ui.dp(c, 10));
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
        return Ui.dp(getContext(), 12);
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
        int h = Ui.dp(getContext(), hasVideo || dur == 0 ? 138 : 96);
        setMeasuredDimension(MeasureSpec.getSize(wSpec), h);
    }

    @Override
    protected void onDraw(Canvas c) {
        Context ctx = getContext();
        float W = getWidth(), H = getHeight(), d = Ui.dp(ctx, 1);
        fill.setColor(Ui.ENTRY);
        r.set(0, 0, W, H);
        c.drawRoundRect(r, 12 * d, 12 * d, fill);
        if (dur <= 0) {
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(Ui.DIM);
            c.drawText(message, W / 2, H / 2, text);
            return;
        }
        float top = 18 * d;
        // ruler
        text.setTextAlign(Paint.Align.LEFT);
        text.setColor(Ui.DIM);
        double[] steps = {0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200};
        double step = 7200;
        for (double s : steps) if ((W - 2 * pad()) / Math.max(1, dur / s) >= 64 * d) {
            step = s;
            break;
        }
        line.setColor(Ui.DIM);
        line.setStrokeWidth(d);
        for (double t = 0; t <= dur + 1e-6; t += step) {
            float x = xOf(t);
            c.drawLine(x, top - 5 * d, x, top, line);
            String lbl = EditEngine.hms(t);
            if (step >= 1 && lbl.contains(".")) lbl = lbl.substring(0, lbl.indexOf('.'));
            if (x + 36 * d < W) c.drawText(lbl, x + 3 * d, 11 * d, text);
        }
        float y = top + 2 * d;
        if (hasVideo) {
            float th = 48 * d;
            fill.setColor(0xFF05070B);
            c.drawRect(pad(), y, W - pad(), y + th, fill);
            c.save();
            c.clipRect(pad(), y, W - pad(), y + th);
            for (int i = 0; i < thumbs.size(); i++) {
                Bitmap b = thumbs.get(i);
                if (b == null) continue;
                float x = xOf(thumbTimes.get(i)[0]);
                float tw = th * b.getWidth() / Math.max(1, b.getHeight());
                r.set(x, y, x + tw, y + th);
                c.drawBitmap(b, null, r, null);
            }
            c.restore();
            y += th + 4 * d;
        }
        float wh = H - y - 6 * d, mid = y + wh / 2;
        fill.setColor(0xFF0B0E15);
        c.drawRect(pad(), y, W - pad(), y + wh, fill);
        if (peaks != null && peaks.length > 0) {
            int cols = (int) Math.max(2, W - 2 * pad());
            path.reset();
            for (int col = 0; col < cols; col++) {
                int i0 = col * peaks.length / cols, i1 = Math.max(i0 + 1, (col + 1) * peaks.length / cols);
                float v = 0;
                for (int i = i0; i < i1 && i < peaks.length; i++) v = Math.max(v, peaks[i]);
                float x = pad() + col, hh = v * (wh / 2 - d);
                if (col == 0) path.moveTo(x, mid - hh);
                else path.lineTo(x, mid - hh);
            }
            for (int col = cols - 1; col >= 0; col--) {
                int i0 = col * peaks.length / cols, i1 = Math.max(i0 + 1, (col + 1) * peaks.length / cols);
                float v = 0;
                for (int i = i0; i < i1 && i < peaks.length; i++) v = Math.max(v, peaks[i]);
                path.lineTo(pad() + col, mid + v * (wh / 2 - d));
            }
            path.close();
            fill.setColor(Ui.ACCENT);
            c.drawPath(path, fill);
        } else {
            text.setTextAlign(Paint.Align.CENTER);
            c.drawText(hasAudio ? "drawing waveform…" : "no audio", W / 2, mid + 4 * d, text);
        }
        float y0 = top, y1 = H - 4 * d;
        float sx = xOf(start), ex = xOf(end >= 0 ? end : dur);
        fill.setColor(0x99000000);
        if (sx > pad()) c.drawRect(pad(), y0, sx, y1, fill);
        if (ex < W - pad()) c.drawRect(ex, y0, W - pad(), y1, fill);
        if (cutA >= 0 && cutB > cutA) {
            float ax = xOf(cutA), bx = xOf(cutB);
            fill.setColor(0x66FF5D73);
            c.drawRect(ax, y0, bx, y1, fill);
            text.setColor(0xFFFFFFFF);
            text.setTextAlign(Paint.Align.CENTER);
            c.drawText("✂ removed", (ax + bx) / 2, y0 + 12 * d, text);
            handle(c, ax, y0, y1, Ui.RED, d);
            handle(c, bx, y0, y1, Ui.RED, d);
        }
        handle(c, sx, y0, y1, Ui.GREEN, d);
        handle(c, ex, y0, y1, Ui.GREEN, d);
        // playhead
        float px = xOf(pos);
        line.setColor(0xFFFFFFFF);
        line.setStrokeWidth(2 * d);
        c.drawLine(px, 12 * d, px, H - 2 * d, line);
        path.reset();
        path.moveTo(px - 7 * d, 10 * d);
        path.lineTo(px + 7 * d, 10 * d);
        path.lineTo(px, 20 * d);
        path.close();
        fill.setColor(0xFFFFFFFF);
        c.drawPath(path, fill);
    }

    private void handle(Canvas c, float x, float y0, float y1, int color, float d) {
        line.setColor(color);
        line.setStrokeWidth(3 * d);
        c.drawLine(x, y0, x, y1, line);
        fill.setColor(color);
        c.drawCircle(x, y1 - 8 * d, 8 * d, fill);
    }

    private String hit(float x) {
        String best = null;
        float bd = Ui.dp(getContext(), 22);
        String[] kinds = {"start", "end", "cutA", "cutB"};
        double[] ts = {start, end >= 0 ? end : dur, cutA, cutB};
        for (int i = 0; i < kinds.length; i++) {
            if (ts[i] < 0 || (i >= 2 && !(cutA >= 0 && cutB > cutA))) continue;
            float dd = Math.abs(xOf(ts[i]) - x);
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
        double t = tOf(e.getX());
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                drag = hit(e.getX());
                if (drag == null) drag = "pos";
                // fall through
            case MotionEvent.ACTION_MOVE:
                apply(t, false);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                apply(t, true);
                drag = null;
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return super.onTouchEvent(e);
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
