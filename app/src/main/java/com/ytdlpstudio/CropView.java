package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Shows a frame with a crop rectangle. Editable in the crop screen, display-only over the video preview. */
final class CropView extends View {
    private final boolean editable;
    private Bitmap frame;
    private double W = 16, H = 9;
    /** Crop as fractions {x, y, w, h}; null = whole picture (display-only mode). */
    double[] rect = {0, 0, 1, 1};
    double ratio;                       // 0 = free
    Runnable onChange;

    private final RectF img = new RectF(), r = new RectF();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private int sx, sy;
    private boolean moving, dragging;
    private float lastX, lastY, offX, offY;

    CropView(Context c, boolean editable) {
        super(c);
        this.editable = editable;
        if (editable) setContentDescription("Crop area. Drag the corners to resize, or the middle to move.");
    }

    void setSize(double w, double h) {
        if (w > 0 && h > 0) {
            W = w;
            H = h;
        }
        invalidate();
    }

    void setFrame(Bitmap b) {
        frame = b;
        invalidate();
    }

    void setRatio(double newRatio) {
        ratio = newRatio;
        if (ratio > 0) rect = CropMath.fit(W, H, ratio, rect[0] + rect[2] / 2, rect[1] + rect[3] / 2);
        changed();
    }

    private void changed() {
        invalidate();
        if (onChange != null) onChange.run();
    }

    private float d(float v) {
        return Ui.dp(getContext(), v);
    }

    private void layoutImage() {
        float pad = editable ? d(18) : 0;
        float vw = Math.max(1, getWidth() - 2 * pad), vh = Math.max(1, getHeight() - 2 * pad);
        float s = (float) Math.min(vw / W, vh / H);
        float w = (float) (W * s), h = (float) (H * s);
        float l = (getWidth() - w) / 2, t = (getHeight() - h) / 2;
        img.set(l, t, l + w, t + h);
    }

    @Override
    protected void onDraw(Canvas c) {
        layoutImage();
        if (editable) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Ui.BLACK);
            c.drawRect(img, p);
            if (frame != null) c.drawBitmap(frame, null, img, bmp);
        }
        if (rect == null) return;
        r.set((float) (img.left + rect[0] * img.width()), (float) (img.top + rect[1] * img.height()),
                (float) (img.left + (rect[0] + rect[2]) * img.width()), (float) (img.top + (rect[1] + rect[3]) * img.height()));
        p.setStyle(Paint.Style.FILL);
        p.setColor(editable ? 0xA6000000 : 0xCC0C0E10);
        c.drawRect(img.left, img.top, img.right, r.top, p);
        c.drawRect(img.left, r.bottom, img.right, img.bottom, p);
        c.drawRect(img.left, r.top, r.left, r.bottom, p);
        c.drawRect(r.right, r.top, img.right, r.bottom, p);
        p.setStyle(Paint.Style.STROKE);
        if (editable) {
            p.setStrokeWidth(d(1));
            p.setColor(dragging ? 0x99FFFFFF : 0x4DFFFFFF);
            for (int i = 1; i < 3; i++) {
                float x = r.left + r.width() * i / 3, y = r.top + r.height() * i / 3;
                c.drawLine(x, r.top, x, r.bottom, p);
                c.drawLine(r.left, y, r.right, y, p);
            }
        }
        p.setStrokeWidth(d(1.5f));
        p.setColor(0xFFFFFFFF);
        c.drawRect(r, p);
        if (!editable) return;
        p.setStrokeWidth(d(4));
        p.setColor(Ui.ACCENT);
        p.setStrokeCap(Paint.Cap.ROUND);
        float n = Math.min(d(20), Math.min(r.width(), r.height()) / 3);
        corner(c, r.left, r.top, n, n);
        corner(c, r.right, r.top, -n, n);
        corner(c, r.left, r.bottom, n, -n);
        corner(c, r.right, r.bottom, -n, -n);
        if (ratio <= 0) {
            float m = n / 2;
            c.drawLine(r.centerX() - m, r.top, r.centerX() + m, r.top, p);
            c.drawLine(r.centerX() - m, r.bottom, r.centerX() + m, r.bottom, p);
            c.drawLine(r.left, r.centerY() - m, r.left, r.centerY() + m, p);
            c.drawLine(r.right, r.centerY() - m, r.right, r.centerY() + m, p);
        }
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void corner(Canvas c, float x, float y, float dx, float dy) {
        c.drawLine(x, y, x + dx, y, p);
        c.drawLine(x, y, x, y + dy, p);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!editable) return false;
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                float t = d(30);
                boolean nearL = Math.abs(x - r.left) < t, nearR = Math.abs(x - r.right) < t;
                boolean nearT = Math.abs(y - r.top) < t, nearB = Math.abs(y - r.bottom) < t;
                boolean inX = x > r.left - t && x < r.right + t, inY = y > r.top - t && y < r.bottom + t;
                sx = nearL && nearR ? (x < r.centerX() ? -1 : 1) : nearL ? -1 : nearR ? 1 : 0;
                sy = nearT && nearB ? (y < r.centerY() ? -1 : 1) : nearT ? -1 : nearB ? 1 : 0;
                if (!inX || !inY) sx = sy = 0;
                boolean handle = ratio > 0 ? sx != 0 && sy != 0 : sx != 0 || sy != 0;
                moving = !handle && r.contains(x, y);
                if (!handle && !moving) return false;
                offX = sx < 0 ? r.left - x : r.right - x;        // keep the edge from jumping under the finger
                offY = sy < 0 ? r.top - y : r.bottom - y;
                lastX = x;
                lastY = y;
                dragging = true;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                if (moving) rect = CropMath.move(rect, (x - lastX) / img.width(), (y - lastY) / img.height());
                else rect = CropMath.resize(rect, sx, sy, (x + offX - img.left) / img.width(), (y + offY - img.top) / img.height(), W, H, ratio);
                lastX = x;
                lastY = y;
                changed();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                invalidate();
                return true;
            default:
                return true;
        }
    }
}
