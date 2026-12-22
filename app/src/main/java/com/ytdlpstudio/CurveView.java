package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

/** Five points to pull up or down; the line between them is the brightness curve. */
final class CurveView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float d;
    float[] v;
    /** 0 overall, 1 red, 2 green, 3 blue. */
    int channel;
    private int held = -1;
    private final Runnable begin, moved;

    CurveView(Context c, float[] v, Runnable begin, Runnable moved) {
        super(c);
        this.v = v;
        this.begin = begin;
        this.moved = moved;
        d = Ui.dp(c, 100) / 100f;
        Ui.ownEdges(this);
        setContentDescription("Curve");
    }

    private float pad() {
        return 14 * d;
    }

    private float x(float f) {
        return pad() + f * (getWidth() - 2 * pad());
    }

    private float y(float f) {
        return getHeight() - pad() - f * (getHeight() - 2 * pad());
    }

    @Override
    protected void onDraw(Canvas c) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.BLACK);
        c.drawRoundRect(x(0) - 4 * d, y(1) - 4 * d, x(1) + 4 * d, y(0) + 4 * d, 8 * d, 8 * d, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(d);
        p.setColor(Ui.LINE);
        for (int i = 1; i < 4; i++) {
            c.drawLine(x(i / 4f), y(0), x(i / 4f), y(1), p);
            c.drawLine(x(0), y(i / 4f), x(1), y(i / 4f), p);
        }
        c.drawLine(x(0), y(0), x(1), y(1), p);
        int[] col = {Ui.FG, 0xFFFF6B5E, 0xFF5FD07F, 0xFF6EA8FF};
        path.reset();
        for (int i = 0; i <= 96; i++) {
            float f = i / 96f, g = Filters.bend(v, channel, f);
            if (i == 0) path.moveTo(x(f), y(g));
            else path.lineTo(x(f), y(g));
        }
        p.setColor(col[channel]);
        p.setStrokeWidth(2.4f * d);
        c.drawPath(path, p);
        for (int i = 0; i < 5; i++) {
            float cx = x(i / 4f), cy = y(v[channel * 5 + i]);
            p.setStyle(Paint.Style.FILL);
            p.setColor(i == held ? Ui.ACCENT : col[channel]);
            c.drawCircle(cx, cy, (i == held ? 8 : 6) * d, p);
            p.setColor(Ui.BLACK);
            c.drawCircle(cx, cy, 2.4f * d, p);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                int i = Math.max(0, Math.min(4, Math.round((e.getX() - x(0)) / (x(1) - x(0)) * 4)));
                held = i;
                begin.run();
                getParent().requestDisallowInterceptTouchEvent(true);
                Ui.tick(this);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                pull(e.getY());
                return true;
            case MotionEvent.ACTION_UP:
                pull(e.getY());
                held = -1;
                invalidate();
                performClick();
                return true;
            default:
                held = -1;
                invalidate();
                performClick();
                return true;
        }
    }

    private void pull(float to) {
        if (held < 0) return;
        float n = Math.max(0, Math.min(1, (y(0) - to) / (y(0) - y(1))));
        if (n == v[channel * 5 + held]) return;
        v[channel * 5 + held] = n;
        invalidate();
        moved.run();
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
