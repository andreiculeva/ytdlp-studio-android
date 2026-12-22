package com.ytdlpstudio;

import java.util.Arrays;

/** Which parts of a picture are touched, 0..255 per point. Strokes never build up where they cross themselves. */
final class Mask {
    final int w, h;
    final byte[] a;
    /** What changed since clean() was called: left, top, right, bottom (exclusive). */
    int x0, y0, x1, y1;

    Mask(int w, int h, int start) {
        this.w = w;
        this.h = h;
        a = new byte[w * h];
        if (start != 0) Arrays.fill(a, (byte) start);
        clean();
    }

    /** Wraps existing values. */
    Mask(int w, int h, byte[] a) {
        this.w = w;
        this.h = h;
        this.a = a;
        clean();
    }

    void clean() {
        x0 = w;
        y0 = h;
        x1 = y1 = 0;
    }

    boolean dirty() {
        return x1 > x0;
    }

    private void grow(int l, int t, int r, int b) {
        x0 = Math.min(x0, l);
        y0 = Math.min(y0, t);
        x1 = Math.max(x1, r);
        y1 = Math.max(y1, b);
    }

    /** One dab. hard = 1 has a crisp edge, 0 fades from the middle out. */
    void dab(float cx, float cy, float r, float hard, boolean add) {
        int l = Math.max(0, (int) Math.floor(cx - r - 1)), t = Math.max(0, (int) Math.floor(cy - r - 1)), rr = Math.min(w, (int) Math.ceil(cx + r + 2)), b = Math.min(h, (int) Math.ceil(cy + r + 2));
        if (l >= rr || t >= b) return;
        float inner = Math.min(r - .5f, r * hard), fade = Math.max(1, r + .5f - inner);
        for (int y = t; y < b; y++) for (int x = l; x < rr; x++) {
            float dx = x + .5f - cx, dy = y + .5f - cy, d2 = dx * dx + dy * dy;
            if (d2 >= (r + .5f) * (r + .5f)) continue;
            float k = 1;
            if (d2 > inner * inner || inner <= 0) {
                k = Math.max(0, Math.min(1, 1 - ((float) Math.sqrt(d2) - Math.max(0, inner)) / fade));
                k = k * k * (3 - 2 * k);
            }
            int p = y * w + x, v = Math.round(k * 255), now = a[p] & 255;
            a[p] = (byte) (add ? Math.max(now, v) : Math.min(now, 255 - v));
        }
        grow(l, t, rr, b);
    }

    void line(float ax, float ay, float bx, float by, float r, float hard, boolean add) {
        float len = (float) Math.hypot(bx - ax, by - ay), step = Math.max(.7f, r * (hard > .7f ? .16f : .22f));
        int n = Math.max(1, (int) Math.ceil(len / step));
        for (int i = 1; i <= n; i++) dab(ax + (bx - ax) * i / n, ay + (by - ay) * i / n, r, hard, add);
    }

    /** Joined points of about the same colour as (sx, sy); near < 0 starts from the whole border instead. */
    static byte[] similar(int[] px, int w, int h, int sx, int sy, float range) {
        byte[] out = new byte[w * h];
        int[] todo = new int[w * h];
        int n = 0;
        double[] ref = new double[3];
        boolean border = sx < 0;
        if (border) {
            int c = 0;
            for (int x = 0; x < w; x++) for (int y : new int[]{0, h - 1}) c += sum(ref, px[y * w + x]);
            for (int y = 0; y < h; y++) for (int x : new int[]{0, w - 1}) c += sum(ref, px[y * w + x]);
            for (int i = 0; i < 3; i++) ref[i] /= Math.max(1, c);
        } else sum(ref, px[sy * w + sx]);
        float max = 14 + range * 200, max2 = max * max, step2 = (6 + range * 60) * (6 + range * 60);
        if (border) {
            for (int x = 0; x < w; x++) for (int y : new int[]{0, h - 1}) if (out[y * w + x] == 0 && far(px[y * w + x], ref) < max2) {
                out[y * w + x] = (byte) 255;
                todo[n++] = y * w + x;
            }
            for (int y = 0; y < h; y++) for (int x : new int[]{0, w - 1}) if (out[y * w + x] == 0 && far(px[y * w + x], ref) < max2) {
                out[y * w + x] = (byte) 255;
                todo[n++] = y * w + x;
            }
        } else {
            out[sy * w + sx] = (byte) 255;
            todo[n++] = sy * w + sx;
        }
        while (n > 0) {
            int p = todo[--n], x = p % w, y = p / w;
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), ny = y + (k == 2 ? 1 : k == 3 ? -1 : 0), q = ny * w + nx;
                if (nx < 0 || ny < 0 || nx >= w || ny >= h || out[q] != 0) continue;
                float d = far(px[q], ref);
                if (d < max2 || d < max2 * 2.6f && near(px[q], px[p]) < step2 * .12f) {       // slow shading is followed a little further
                    out[q] = (byte) 255;
                    todo[n++] = q;
                }
            }
        }
        return out;
    }

    private static int sum(double[] r, int c) {
        r[0] += c >> 16 & 255;
        r[1] += c >> 8 & 255;
        r[2] += c & 255;
        return 1;
    }

    private static float far(int c, double[] r) {
        double a = (c >> 16 & 255) - r[0], b = (c >> 8 & 255) - r[1], d = (c & 255) - r[2];
        return (float) (a * a * .8 + b * b * 1.4 + d * d * .8);
    }

    private static float near(int c, int o) {
        int a = (c >> 16 & 255) - (o >> 16 & 255), b = (c >> 8 & 255) - (o >> 8 & 255), d = (c & 255) - (o & 255);
        return a * a + b * b + d * d;
    }

    /** Fills pinholes, then softens the edge of a selection so it doesn't look cut with scissors. */
    static void smooth(byte[] m, int w, int h) {
        byte[] o = m.clone();
        for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
            int p = y * w + x, s = 0;
            for (int j = -w; j <= w; j += w) for (int i = -1; i <= 1; i++) s += o[p + j + i] & 255;
            m[p] = (byte) (s >= 7 * 255 ? 255 : s / 9);
        }
    }

    /** Takes a selection into the mask. */
    void apply(byte[] sel, boolean add) {
        int l = w, t = h, r = 0, b = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int p = y * w + x, v = sel[p] & 255;
            if (v == 0) continue;
            a[p] = (byte) (add ? Math.max(a[p] & 255, v) : Math.min(a[p] & 255, 255 - v));
            l = Math.min(l, x);
            r = Math.max(r, x + 1);
            t = Math.min(t, y);
            b = Math.max(b, y + 1);
        }
        if (r > l) grow(l, t, r, b);
    }

    /** Smallest box holding everything visible, as {left, top, right, bottom}, or null when nothing is left. */
    int[] bounds(int least) {
        int l = w, t = h, r = 0, b = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if ((a[y * w + x] & 255) > least) {
            l = Math.min(l, x);
            r = Math.max(r, x + 1);
            t = Math.min(t, y);
            b = Math.max(b, y + 1);
        }
        return r > l ? new int[]{l, t, r, b} : null;
    }

    byte[] piece(int l, int t, int r, int b) {
        byte[] q = new byte[(r - l) * (b - t)];
        for (int y = t; y < b; y++) System.arraycopy(a, y * w + l, q, (y - t) * (r - l), r - l);
        return q;
    }

    void put(byte[] q, int l, int t, int r, int b) {
        for (int y = t; y < b; y++) System.arraycopy(q, (y - t) * (r - l), a, y * w + l, r - l);
        grow(l, t, r, b);
    }
}
