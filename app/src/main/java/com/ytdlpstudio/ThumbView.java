package com.ytdlpstudio;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.LinearInterpolator;

/**
 * An item's artwork, which doubles as its progress bar: it starts grey and colour sweeps across as the file arrives.
 */
final class ThumbView extends View {
    private final Paint colour = new Paint(Paint.FILTER_BITMAP_FLAG), grey = new Paint(Paint.FILTER_BITMAP_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF dst = new RectF();
    private final Rect src = new Rect();
    private Bitmap art;
    private Drawable glyph;
    private int glyphRes;
    private float shown = 1, target = 1, sweep;
    private boolean busy;
    private ValueAnimator move, loop;
    private LinearGradient band;
    private int bandW;
    private final Matrix bm = new Matrix();

    ThumbView(Context c) {
        super(c);
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(0);
        m.postConcat(new ColorMatrix(new float[]{.5f, 0, 0, 0, 14, 0, .5f, 0, 0, 16, 0, 0, .5f, 0, 18, 0, 0, 0, 1, 0}));
        grey.setColorFilter(new ColorMatrixColorFilter(m));
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(c, 8));
            }
        });
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setArt(Bitmap b, int fallbackIcon) {
        if (art != b) {
            art = b;
            invalidate();
        }
        if (glyphRes != fallbackIcon) {
            glyphRes = fallbackIcon;
            glyph = Ui.drawable(getContext(), fallbackIcon, Ui.DIM);
            invalidate();
        }
    }

    /** pct 0..1. working = no measurable progress right now (converting, connecting). */
    void setState(float pct, boolean working, boolean animate) {
        if (busy != working) {
            busy = working;
            if (working) startLoop();
            else stopLoop();
            invalidate();
        }
        if (Math.abs(pct - target) < .0005f) return;
        boolean forward = animate && pct > target;
        target = pct;
        if (move != null) move.cancel();
        if (!forward) {
            shown = pct;
            invalidate();
            return;
        }
        move = ValueAnimator.ofFloat(shown, pct).setDuration(350);
        move.setInterpolator(new LinearInterpolator());
        move.addUpdateListener(a -> {
            shown = (float) a.getAnimatedValue();
            invalidate();
        });
        move.start();
    }

    private void startLoop() {
        if (loop != null || !isAttachedToWindow()) return;
        loop = ValueAnimator.ofFloat(-.4f, 1.4f).setDuration(1500);
        loop.setRepeatCount(ValueAnimator.INFINITE);
        loop.setInterpolator(new LinearInterpolator());
        loop.addUpdateListener(a -> {
            sweep = (float) a.getAnimatedValue();
            invalidate();
        });
        loop.start();
    }

    private void stopLoop() {
        if (loop != null) loop.cancel();
        loop = null;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (busy) startLoop();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopLoop();
        if (move != null) move.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), x = w * Math.max(0, Math.min(1, shown));
        c.drawColor(art != null ? Ui.BLACK : Ui.SURFACE);
        if (art != null) {
            float s = Math.max(w / art.getWidth(), h / art.getHeight());
            int sw = Math.round(w / s), sh = Math.round(h / s);
            src.set((art.getWidth() - sw) / 2, (art.getHeight() - sh) / 2, (art.getWidth() + sw) / 2, (art.getHeight() + sh) / 2);
            dst.set(0, 0, w, h);
            if (x < w) c.drawBitmap(art, src, dst, grey);
            c.save();
            c.clipRect(0, 0, x, h);
            c.drawBitmap(art, src, dst, colour);
            c.restore();
        } else {
            if (x < w) {
                p.setShader(null);
                p.setColor(Ui.alpha(Ui.ACCENT, .22f));
                c.drawRect(0, 0, x, h, p);
            }
            if (glyph != null) {
                int g = Ui.dp(getContext(), 24), l = (int) (w - g) / 2, t = (int) (h - g) / 2;
                glyph.setBounds(l, t, l + g, t + g);
                glyph.draw(c);
            }
        }
        if (x > 0 && x < w) {
            p.setShader(null);
            p.setColor(Ui.ACCENT);
            float e = Ui.dp(getContext(), 2.5f);
            c.drawRect(x - e / 2, 0, x + e / 2, h, p);
        }
        if (busy) {
            int bw = Math.max(1, (int) (w * .4f));
            if (band == null || bandW != bw) {
                bandW = bw;
                int a = Ui.ACCENT;
                band = new LinearGradient(0, 0, bw, 0, new int[]{Ui.alpha(a, 0), Ui.alpha(a, .55f), Ui.alpha(a, 0)}, null, Shader.TileMode.CLAMP);
            }
            bm.setTranslate(sweep * w - bw / 2f, 0);
            band.setLocalMatrix(bm);
            p.setColor(0xFFFFFFFF);
            p.setShader(band);
            c.drawRect(0, 0, w, h, p);
            p.setShader(null);
        }
    }
}
