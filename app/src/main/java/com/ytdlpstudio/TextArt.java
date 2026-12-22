package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import java.util.HashMap;
import java.util.Map;

/** Draws titles and shapes into pictures for the compositor. */
final class TextArt {
    /** Letter size at scale 1, as a part of the canvas's shorter side. */
    static final float SIZE = .085f;
    static final String[] FONTS = {"semibold", "regular", "anton", "bebas", "abril", "playfair", "pacifico", "caveat", "lobster", "marker", "mono", "press"};
    static final String[] FONT_NAMES = {"Studio", "Studio Light", "Anton", "Bebas", "Abril", "Playfair", "Pacifico", "Caveat", "Lobster", "Marker", "Mono", "Pixel"};
    static final String[] SHAPES = {"rect", "round", "circle", "ring", "line", "arrow", "triangle", "star", "heart", "bubble", "tag", "burst"};
    private static final Map<String, Typeface> FACES = new HashMap<>();
    private static Context app;

    private TextArt() {
    }

    static void init(Context c) {
        app = c.getApplicationContext();
    }

    static synchronized Typeface face(String f) {
        Typeface t = FACES.get(f);
        if (t == null) {
            try {
                t = Typeface.createFromAsset(app.getAssets(), "fonts/" + f + ".ttf");
            } catch (RuntimeException e) {
                t = Typeface.DEFAULT_BOLD;
            }
            FACES.put(f, t);
        }
        return t;
    }

    private static StaticLayout lay(Project.Layer l, String s, float px, float wrap, TextPaint p) {
        p.setTypeface(face(l.font));
        p.setTextSize(px);
        p.setLetterSpacing(l.letter);
        int w = 1;
        for (String line : s.split("\n", -1)) w = Math.max(w, (int) Math.ceil(Layout.getDesiredWidth(line, p)) + 2);
        w = Math.min(w, Math.max(10, (int) wrap));
        Layout.Alignment a = l.align == 0 ? Layout.Alignment.ALIGN_NORMAL : l.align == 2 ? Layout.Alignment.ALIGN_OPPOSITE : Layout.Alignment.ALIGN_CENTER;
        return StaticLayout.Builder.obtain(s, 0, s.length(), p, w).setAlignment(a).setLineSpacing(0, l.line).setIncludePad(false).build();
    }

    private static float pad(Project.Layer l, float px) {
        return px * (l.back != 0 ? .42f : .22f) + l.strokeW * px * .5f;
    }

    static float[] measure(Project.Layer l, float px, float wrap) {
        StaticLayout s = lay(l, l.text.isEmpty() ? " " : l.text, px, wrap, new TextPaint());
        float p = pad(l, px);
        return new float[]{s.getWidth() + 2 * p, s.getHeight() + 2 * p};
    }

    /** @param letters how many letters to show, for the typing effect (-1 = all) */
    static Bitmap text(Project.Layer l, float px, float wrap, int letters) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        String all = l.text.isEmpty() ? " " : l.text;
        StaticLayout s = lay(l, all, px, wrap, p);
        float pad = pad(l, px);
        Bitmap b = Bitmap.createBitmap(Math.max(1, Math.min(4096, Math.round(s.getWidth() + 2 * pad))), Math.max(1, Math.min(4096, Math.round(s.getHeight() + 2 * pad))), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        if (l.back != 0) {
            Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            q.setColor(l.back);
            c.drawRoundRect(new RectF(0, 0, b.getWidth(), b.getHeight()), px * .24f, px * .24f, q);
        }
        if (letters >= 0 && letters < all.length()) {
            android.text.SpannableString v = new android.text.SpannableString(all);      // laid out in full, so words don't jump lines while typing
            v.setSpan(new android.text.style.ForegroundColorSpan(0), letters, all.length(), 0);
            Layout.Alignment a = s.getAlignment();
            s = StaticLayout.Builder.obtain(v, 0, v.length(), p, s.getWidth()).setAlignment(a).setLineSpacing(0, l.line).setIncludePad(false).build();
        }
        c.translate(pad, pad);
        boolean typing = letters >= 0 && letters < all.length();
        if (l.strokeW > 0 && !typing) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(l.strokeW * px);
            p.setColor(l.stroke);
            if (l.shadow > 0) p.setShadowLayer(px * .10f * l.shadow + 1, 0, px * .05f * l.shadow, 0xB0000000);
            s.draw(c);
            p.clearShadowLayer();
        } else if (l.shadow > 0 && l.back == 0 && !typing) p.setShadowLayer(px * .12f * l.shadow + 1, 0, px * .05f * l.shadow, 0xA0000000);
        p.setStyle(Paint.Style.FILL);
        p.setColor(l.color);
        s.draw(c);
        return b;
    }

    // ───────────────────────────────────────────── shapes
    static float shapeAspect(String s) {
        switch (s) {
            case "rect":
            case "round": return 1.6f;
            case "line": return 8;
            case "arrow": return 1.9f;
            case "bubble": return 1.35f;
            case "tag": return 2.2f;
            default: return 1;
        }
    }

    /** In a box w x h. */
    static Path shapePath(String s, float w, float h) {
        Path p = new Path();
        float cx = w / 2, cy = h / 2;
        switch (s) {
            case "rect": p.addRect(0, 0, w, h, Path.Direction.CW); break;
            case "round": p.addRoundRect(0, 0, w, h, h * .22f, h * .22f, Path.Direction.CW); break;
            case "circle": p.addOval(0, 0, w, h, Path.Direction.CW); break;
            case "ring":
                p.addOval(0, 0, w, h, Path.Direction.CW);
                p.addOval(w * .1f, h * .1f, w * .9f, h * .9f, Path.Direction.CCW);
                break;
            case "line": p.addRoundRect(0, h * .2f, w, h * .8f, h * .3f, h * .3f, Path.Direction.CW); break;
            case "arrow":
                p.moveTo(0, h * .34f);
                p.lineTo(w * .56f, h * .34f);
                p.lineTo(w * .56f, 0);
                p.lineTo(w, cy);
                p.lineTo(w * .56f, h);
                p.lineTo(w * .56f, h * .66f);
                p.lineTo(0, h * .66f);
                p.close();
                break;
            case "triangle":
                p.moveTo(cx, 0);
                p.lineTo(w, h * .9f);
                p.lineTo(0, h * .9f);
                p.close();
                break;
            case "star":
            case "burst": {
                int n = s.equals("star") ? 5 : 14;
                float in = s.equals("star") ? .42f : .78f;
                for (int i = 0; i < n * 2; i++) {
                    double a = Math.PI * i / n - Math.PI / 2;
                    float r = i % 2 == 0 ? 1 : in, x = (float) (cx + Math.cos(a) * cx * r), y = (float) (cy + Math.sin(a) * cy * r);
                    if (i == 0) p.moveTo(x, y);
                    else p.lineTo(x, y);
                }
                p.close();
                break;
            }
            case "heart":
                p.moveTo(cx, h * .95f);
                p.cubicTo(-w * .28f, h * .45f, w * .12f, -h * .16f, cx, h * .24f);
                p.cubicTo(w * .88f, -h * .16f, w * 1.28f, h * .45f, cx, h * .95f);
                p.close();
                break;
            case "bubble":
                p.addRoundRect(0, 0, w, h * .8f, h * .22f, h * .22f, Path.Direction.CW);
                Path t = new Path();
                t.moveTo(w * .2f, h * .7f);
                t.lineTo(w * .18f, h);
                t.lineTo(w * .46f, h * .78f);
                t.close();
                p.op(t, Path.Op.UNION);
                break;
            default:                                                                       // tag
                p.moveTo(0, 0);
                p.lineTo(w * .8f, 0);
                p.lineTo(w, cy);
                p.lineTo(w * .8f, h);
                p.lineTo(0, h);
                p.close();
        }
        return p;
    }

    static Bitmap shape(Project.Layer l, float w, float h) {
        Bitmap b = Bitmap.createBitmap(Math.max(2, Math.min(2048, Math.round(w))), Math.max(2, Math.min(2048, Math.round(h))), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        float in = l.strokeW * Math.min(b.getWidth(), b.getHeight()) * .5f + 1;
        Path p = shapePath(l.shape, b.getWidth() - 2 * in, b.getHeight() - 2 * in);
        Matrix m = new Matrix();
        m.setTranslate(in, in);
        p.transform(m);
        q.setColor(l.color);
        c.drawPath(p, q);
        if (l.strokeW > 0) {
            q.setStyle(Paint.Style.STROKE);
            q.setStrokeJoin(Paint.Join.ROUND);
            q.setStrokeWidth(in * 2 - 2);
            q.setColor(l.stroke);
            c.drawPath(p, q);
        }
        return b;
    }
}
