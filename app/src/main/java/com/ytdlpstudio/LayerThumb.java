package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Small picture of one layer, on checks where it's see-through. */
final class LayerThumb extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path clip = new Path();
    private final RectF r = new RectF();
    private final Matrix m = new Matrix();
    private final Strips strips;
    private final float d;
    private Project.Layer l;
    private Bitmap words;
    private String wordsOf = "";
    boolean on;

    LayerThumb(Context c, Strips s) {
        super(c);
        strips = s;
        d = Ui.dp(c, 100) / 100f;
    }

    void set(Project.Layer l, boolean on) {
        this.l = l;
        this.on = on;
        setContentDescription(name(l) + " layer");
        invalidate();
    }

    static String name(Project.Layer l) {
        switch (l.kind) {
            case "text": return l.text.replace('\n', ' ').trim();
            case "shape": return Character.toUpperCase(l.shape.charAt(0)) + l.shape.substring(1);
            case "video": return l.name.isEmpty() ? "Video" : l.name;
            default: return l.name.isEmpty() ? "Picture" : l.name;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        if (l == null) return;
        float W = getWidth(), H = getHeight(), k = 9 * d;
        r.set(0, 0, W, H);
        clip.reset();
        clip.addRoundRect(r, k, k, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        c.drawColor(0xFF3B4048);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF4A505A);
        float s = 6 * d;
        for (int y = 0; y * s < H; y++) for (int x = y & 1; x * s < W; x += 2) c.drawRect(x * s, y * s, x * s + s, y * s + s, p);
        p.setAlpha(Math.round(255 * Math.max(.25f, l.opacity)));
        float in = 5 * d;
        if (l.kind.equals("image") || l.kind.equals("video")) {
            Bitmap b = strips.get(l.path, l.kind.equals("image"), l.in + 100_000, 1_000_000);
            if (b != null) {
                float cw = b.getWidth() * l.crop[2], ch = b.getHeight() * l.crop[3], z = Math.max(W / cw, H / ch);
                if (l.crop[2] < .98f || l.crop[3] < .98f || Math.max(cw / ch, ch / cw) > 1.9f) z = Math.min(W / cw, H / ch);      // cut-outs are shown whole
                m.setTranslate(-(l.crop[0] + l.crop[2] / 2) * b.getWidth(), -(l.crop[1] + l.crop[3] / 2) * b.getHeight());
                m.postScale(z * (l.flipH ? -1 : 1), z * (l.flipV ? -1 : 1));
                m.postTranslate(W / 2, H / 2);
                c.drawBitmap(b, m, p);
            }
        } else if (l.kind.equals("shape")) {
            float a = TextArt.shapeAspect(l.shape), w = Math.min(W - 2 * in, (H - 2 * in) * a), h = w / a;
            c.translate((W - w) / 2, (H - h) / 2);
            p.setColor(l.color);
            c.drawPath(TextArt.shapePath(l.shape, w, h), p);
        } else {
            String key = l.text + l.font + l.color + "," + l.back + "," + l.strokeW + "," + l.stroke + W;
            if (!key.equals(wordsOf)) {
                words = TextArt.text(l, 20 * d, 110 * d, -1);
                wordsOf = key;
            }
            float z = Math.min((W - in) / words.getWidth(), (H - in) / words.getHeight());
            m.setScale(z, z);
            m.postTranslate((W - words.getWidth() * z) / 2, (H - words.getHeight() * z) / 2);
            c.drawBitmap(words, m, p);
        }
        c.restore();
        if (l.hidden) {
            p.setColor(0xAA1A1D21);
            p.setStyle(Paint.Style.FILL);
            c.drawPath(clip, p);
        }
        if (on) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(5 * d);
            p.setColor(Ui.ACCENT);
            c.drawPath(clip, p);
        }
    }
}
