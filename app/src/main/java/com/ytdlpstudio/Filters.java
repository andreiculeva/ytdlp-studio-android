package com.ytdlpstudio;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** The colour looks in assets/filters.json, and the list of transitions. */
final class Filters {
    static final class F {
        String id, name;
        float[] mix, shade, light, tone;
    }

    static final F NONE = new F();
    private static List<F> all;

    /** Names in the order the transition shader numbers them. */
    static final String[] TRANS = {"fade", "black", "white", "left", "right", "up", "down", "wipe", "zoom", "circle", "blur", "dissolve", "glitch", "whip"};
    static final String[] TRANS_NAMES = {"Fade", "Black", "White", "Slide left", "Slide right", "Slide up", "Slide down", "Wipe", "Zoom", "Circle", "Blur", "Dissolve", "Glitch", "Whip"};

    static {
        NONE.id = "";
        NONE.name = "Original";
        NONE.mix = new float[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        NONE.shade = NONE.light = new float[3];
        NONE.tone = new float[4];
    }

    private Filters() {
    }

    static synchronized List<F> all(Context c) {
        if (all != null) return all;
        List<F> l = new ArrayList<>();
        l.add(NONE);
        try {
            JSONArray a = new JSONArray(Assets.text(c, "filters.json"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                F f = new F();
                f.id = o.getString("id");
                f.name = o.getString("name");
                float[] m = floats(o.getJSONArray("mix"));
                f.mix = new float[]{m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]};         // rows to columns
                f.shade = floats(o.getJSONArray("shade"));
                f.light = floats(o.getJSONArray("light"));
                f.tone = floats(o.getJSONArray("tone"));
                l.add(f);
            }
        } catch (Exception e) {
            // only "Original" then
        }
        return all = l;
    }

    static F get(Context c, String id) {
        for (F f : all(c)) if (f.id.equals(id)) return f;
        return NONE;
    }

    /** The three colour channels after their own curve and the overall one, as 256 pixels. */
    static int[] curve(float[] v) {
        int[] px = new int[256];
        for (int i = 0; i < 256; i++) {
            int c = 255;
            for (int ch = 1; ch <= 3; ch++) c = c << 8 | Math.round(255 * bend(v, 0, bend(v, ch, i / 255f)));
            px[i] = c;
        }
        return px;
    }

    /** Smooth line through five points that never swings past them. */
    static float bend(float[] v, int which, float x) {
        int o = which * 5, k = Math.min(3, (int) (Math.max(0, Math.min(1, x)) * 4));
        float t = Math.max(0, Math.min(1, x)) * 4 - k, a = v[o + k], b = v[o + k + 1];
        float m0 = k == 0 ? b - a : slope(a - v[o + k - 1], b - a), m1 = k == 3 ? b - a : slope(b - a, v[o + k + 2] - b);
        float t2 = t * t, t3 = t2 * t;
        return Math.max(0, Math.min(1, (2 * t3 - 3 * t2 + 1) * a + (t3 - 2 * t2 + t) * m0 + (3 * t2 - 2 * t3) * b + (t3 - t2) * m1));
    }

    private static float slope(float a, float b) {
        return a * b <= 0 ? 0 : 2 * a * b / (a + b);
    }

    /** A small sample of the filter, for the picker. The same sums as the shader, done by the processor. */
    static android.graphics.Bitmap sample(android.graphics.Bitmap src, F f) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        float[] m = f.mix, o = new float[3];
        for (int i = 0; i < px.length; i++) {
            float r = (px[i] >> 16 & 255) / 255f, g = (px[i] >> 8 & 255) / 255f, b = (px[i] & 255) / 255f;
            for (int k = 0; k < 3; k++) o[k] = m[k] * r + m[3 + k] * g + m[6 + k] * b;
            float l = Math.max(0, Math.min(1, lum(o)));
            for (int k = 0; k < 3; k++) o[k] = (o[k] + f.shade[k] * (1 - l) * (1 - l) + f.light[k] * l * l - .5f) * (1 + f.tone[0]) + .5f;
            l = lum(o);
            int c = 255;
            for (int k = 0; k < 3; k++) {
                float v = l + (o[k] - l) * (1 + f.tone[1]);
                v += (v * .74f + .15f - v) * f.tone[2];
                c = c << 8 | Math.max(0, Math.min(255, Math.round(v * 255)));
            }
            px[i] = c;
        }
        return android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888);
    }

    private static float lum(float[] c) {
        return c[0] * .2126f + c[1] * .7152f + c[2] * .0722f;
    }

    private static float[] floats(JSONArray a) throws org.json.JSONException {
        float[] f = new float[a.length()];
        for (int i = 0; i < f.length; i++) f[i] = (float) a.getDouble(i);
        return f;
    }

    static int trans(String id) {
        return Math.max(0, MainActivity.indexOf(TRANS, id));
    }
}
