package com.ytdlpstudio;

import java.util.Random;
import java.util.function.BooleanSupplier;

/**
 * Removes things from a picture: the marked area is rebuilt from matching pieces of the rest, from coarse to fine
 * (PatchMatch). Plain Java on plain arrays.
 */
final class Heal {
    private static final int R = 3, BIGGEST = 1100;

    private Heal() {
    }

    /** One size of the picture. rgb holds 3 floats a pixel; hole marks what's being rebuilt. */
    private static final class Level {
        int w, h;
        float[] rgb;
        boolean[] hole;
        /** For each patch that touches the hole: where its best match is (x + y * w), or -1. */
        int[] match;
        float[] cost;
        /** Patches that may be copied from: entirely outside the hole and inside the picture. */
        boolean[] ok;
        int x0, y0, x1, y1;
        /** How far each pixel can be trusted: 1 outside the hole, less the deeper it lies inside. */
        float[] trust, sum;
    }

    /**
     * Rebuilds the marked pixels of px (ARGB, w x h) in place.
     *
     * @return false when there was nothing to do, no material to copy from, or it was stopped
     */
    static boolean fill(int[] px, int w, int h, boolean[] mark, BooleanSupplier stop) {
        int x0 = w, y0 = h, x1 = -1, y1 = -1;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (mark[y * w + x]) {
            x0 = Math.min(x0, x);
            x1 = Math.max(x1, x);
            y0 = Math.min(y0, y);
            y1 = Math.max(y1, y);
        }
        if (x1 < 0) return false;
        int pad = Math.max(48, (int) (Math.max(x1 - x0, y1 - y0) * .9));
        int rx = Math.max(0, x0 - pad), ry = Math.max(0, y0 - pad), rw = Math.min(w, x1 + pad + 1) - rx, rh = Math.min(h, y1 + pad + 1) - ry;
        int s = 1;                                                      // very large areas are rebuilt at a smaller size
        while (Math.max(rw, rh) / s > BIGGEST) s++;
        Level top = new Level();
        top.w = (rw + s - 1) / s;
        top.h = (rh + s - 1) / s;
        top.rgb = new float[top.w * top.h * 3];
        top.hole = new boolean[top.w * top.h];
        for (int y = 0; y < top.h; y++) for (int x = 0; x < top.w; x++) {
            float r = 0, g = 0, b = 0;
            int n = 0;
            boolean hole = false;
            for (int j = 0; j < s; j++) for (int i = 0; i < s; i++) {
                int sx = rx + x * s + i, sy = ry + y * s + j;
                if (sx >= rx + rw || sy >= ry + rh) continue;
                int p = sy * w + sx;
                if (mark[p] || px[p] >>> 24 < 128) {
                    hole = true;
                    continue;
                }
                r += px[p] >> 16 & 255;
                g += px[p] >> 8 & 255;
                b += px[p] & 255;
                n++;
            }
            int k = y * top.w + x;
            top.hole[k] = hole;
            if (n > 0) {
                top.rgb[k * 3] = r / n;
                top.rgb[k * 3 + 1] = g / n;
                top.rgb[k * 3 + 2] = b / n;
            }
        }
        Level[] all = new Level[12];
        int n = 0;
        all[n++] = top;
        while (n < all.length && Math.min(all[n - 1].w, all[n - 1].h) > 40) {
            Level d = half(all[n - 1]);
            if (!prepare(d)) break;
            all[n++] = d;
        }
        if (!prepare(top)) return false;
        Random rnd = new Random(7);
        Level low = all[n - 1];
        spread(low);
        for (int i = n - 1; i >= 0; i--) {
            Level l = all[i];
            trust(l, i == n - 1 ? .45f : i == n - 2 ? .6f : .78f);
            l.match = new int[l.w * l.h];
            l.cost = new float[l.w * l.h];
            if (i < n - 1) grow(all[i + 1], l);
            else java.util.Arrays.fill(l.match, -1);
            int rounds = i == n - 1 ? 14 : i > 1 ? 7 : i == 1 ? 4 : 2;
            for (int k = 0; k < rounds; k++) {
                if (stop.getAsBoolean()) return false;
                search(l, rnd, k);
                vote(l);
            }
        }
        for (int y = 0; y < rh; y++) for (int x = 0; x < rw; x++) {
            int p = (ry + y) * w + rx + x;
            if (!mark[p]) continue;
            int c = px[p] & 0xFF000000;
            for (int ch = 0; ch < 3; ch++) c |= Math.max(0, Math.min(255, Math.round(s == 1 ? top.rgb[(y * top.w + x) * 3 + ch] : smooth(top, (x + .5f) / s - .5f, (y + .5f) / s - .5f, ch)))) << 16 - ch * 8;
            px[p] = c;
        }
        return true;
    }

    private static float smooth(Level l, float x, float y, int ch) {
        x = Math.max(0, Math.min(l.w - 1.001f, x));
        y = Math.max(0, Math.min(l.h - 1.001f, y));
        int i = (int) x, j = (int) y, i1 = Math.min(l.w - 1, i + 1), j1 = Math.min(l.h - 1, j + 1);
        float u = x - i, v = y - j;
        return (l.rgb[(j * l.w + i) * 3 + ch] * (1 - u) + l.rgb[(j * l.w + i1) * 3 + ch] * u) * (1 - v) + (l.rgb[(j1 * l.w + i) * 3 + ch] * (1 - u) + l.rgb[(j1 * l.w + i1) * 3 + ch] * u) * v;
    }

    private static Level half(Level a) {
        Level d = new Level();
        d.w = (a.w + 1) / 2;
        d.h = (a.h + 1) / 2;
        d.rgb = new float[d.w * d.h * 3];
        d.hole = new boolean[d.w * d.h];
        for (int y = 0; y < d.h; y++) for (int x = 0; x < d.w; x++) {
            int n = 0, all = 0, k = (y * d.w + x) * 3;
            for (int j = 0; j < 2; j++) for (int i = 0; i < 2; i++) {
                int sx = x * 2 + i, sy = y * 2 + j;
                if (sx >= a.w || sy >= a.h) continue;
                all++;
                int p = sy * a.w + sx;
                if (a.hole[p]) continue;
                for (int c = 0; c < 3; c++) d.rgb[k + c] += a.rgb[p * 3 + c];
                n++;
            }
            if (n > 0) for (int c = 0; c < 3; c++) d.rgb[k + c] /= n;
            d.hole[y * d.w + x] = n < all;
        }
        return d;
    }

    private static boolean prepare(Level l) {
        l.ok = new boolean[l.w * l.h];
        l.x0 = l.w;
        l.y0 = l.h;
        int[] sum = new int[(l.w + 1) * (l.h + 1)];
        for (int y = 0; y < l.h; y++) for (int x = 0; x < l.w; x++) {
            boolean m = l.hole[y * l.w + x];
            sum[(y + 1) * (l.w + 1) + x + 1] = sum[y * (l.w + 1) + x + 1] + sum[(y + 1) * (l.w + 1) + x] - sum[y * (l.w + 1) + x] + (m ? 1 : 0);
            if (!m) continue;
            l.x0 = Math.min(l.x0, x);
            l.x1 = Math.max(l.x1, x);
            l.y0 = Math.min(l.y0, y);
            l.y1 = Math.max(l.y1, y);
        }
        int good = 0;
        for (int y = R; y < l.h - R; y++) for (int x = R; x < l.w - R; x++) {
            int a = (y - R) * (l.w + 1), b = (y + R + 1) * (l.w + 1);
            if (sum[b + x + R + 1] - sum[a + x + R + 1] - sum[b + x - R] + sum[a + x - R] == 0) {
                l.ok[y * l.w + x] = true;
                good++;
            }
        }
        l.x0 = Math.max(0, l.x0 - R);
        l.y0 = Math.max(0, l.y0 - R);
        l.x1 = Math.min(l.w - 1, l.x1 + R);
        l.y1 = Math.min(l.h - 1, l.y1 + R);
        return good > 24;
    }

    /** First guess for the smallest size: colours creep in from the edges. */
    private static void spread(Level l) {
        boolean[] todo = l.hole.clone();
        boolean more = true;
        while (more) {
            more = false;
            boolean[] now = todo.clone();
            for (int y = 0; y < l.h; y++) for (int x = 0; x < l.w; x++) {
                int p = y * l.w + x;
                if (!todo[p]) continue;
                float r = 0, g = 0, b = 0;
                int n = 0;
                for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
                    int sx = x + i, sy = y + j, q = sy * l.w + sx;
                    if (sx < 0 || sy < 0 || sx >= l.w || sy >= l.h || todo[q]) continue;
                    r += l.rgb[q * 3];
                    g += l.rgb[q * 3 + 1];
                    b += l.rgb[q * 3 + 2];
                    n++;
                }
                if (n == 0) continue;
                l.rgb[p * 3] = r / n;
                l.rgb[p * 3 + 1] = g / n;
                l.rgb[p * 3 + 2] = b / n;
                now[p] = false;
                more = true;
            }
            todo = now;
        }
    }

    /** Matches found at half the size become the starting point here. */
    private static void grow(Level s, Level l) {
        java.util.Arrays.fill(l.match, -1);
        for (int y = l.y0; y <= l.y1; y++) for (int x = l.x0; x <= l.x1; x++) {
            int sx = Math.min(s.w - 1, x / 2), sy = Math.min(s.h - 1, y / 2), m = s.match[sy * s.w + sx];
            if (m < 0) continue;
            int tx = (m % s.w) * 2 + (x & 1), ty = (m / s.w) * 2 + (y & 1);
            if (tx < l.w && ty < l.h && l.ok[ty * l.w + tx]) l.match[y * l.w + x] = ty * l.w + tx;
        }
        for (int y = 0; y < l.h; y++) for (int x = 0; x < l.w; x++) {
            int p = y * l.w + x;
            if (!l.hole[p]) continue;
            int q = l.match[p] >= 0 ? l.match[p] : -1;
            int sp = Math.min(s.h - 1, y / 2) * s.w + Math.min(s.w - 1, x / 2);
            for (int c = 0; c < 3; c++) l.rgb[p * 3 + c] = q >= 0 ? l.rgb[q * 3 + c] : s.rgb[sp * 3 + c];
        }
    }

    private static boolean touches(Level l, int x, int y) {
        for (int j = Math.max(0, y - R); j <= Math.min(l.h - 1, y + R); j++) for (int i = Math.max(0, x - R); i <= Math.min(l.w - 1, x + R); i++) if (l.hole[j * l.w + i]) return true;
        return false;
    }

    private static void trust(Level l, float fall) {
        int w = l.w, h = l.h;
        int[] far = new int[w * h];
        java.util.Arrays.fill(far, 1 << 20);
        for (int i = 0; i < far.length; i++) if (!l.hole[i]) far[i] = 0;
        for (int pass = 0; pass < 2; pass++) for (int k = 0; k < far.length; k++) {
            int i = pass == 0 ? k : far.length - 1 - k, x = i % w, y = i / w, s = pass == 0 ? -1 : 1;
            if (x + s >= 0 && x + s < w) far[i] = Math.min(far[i], far[i + s] + 1);
            if (y + s >= 0 && y + s < h) far[i] = Math.min(far[i], far[i + s * w] + 1);
        }
        l.trust = new float[w * h];
        for (int i = 0; i < far.length; i++) l.trust[i] = (float) Math.max(.004, Math.pow(fall, far[i]));
        l.sum = new float[w * h];
        for (int y = l.y0; y <= l.y1; y++) for (int x = l.x0; x <= l.x1; x++) {
            float t = 0;
            for (int j = Math.max(0, y - R); j <= Math.min(h - 1, y + R); j++) for (int i = Math.max(0, x - R); i <= Math.min(w - 1, x + R); i++) t += l.trust[j * w + i];
            l.sum[y * w + x] = t;
        }
    }

    private static float cost(Level l, int x, int y, int m, float best) {
        int mx = m % l.w, my = m / l.w;
        float d = 0;
        for (int j = -R; j <= R; j++) {
            int y1 = y + j;
            if (y1 < 0 || y1 >= l.h) continue;
            for (int i = -R; i <= R; i++) {
                int x1 = x + i;
                if (x1 < 0 || x1 >= l.w) continue;
                int p = (y1 * l.w + x1) * 3, q = ((my + j) * l.w + mx + i) * 3;
                float a = l.rgb[p] - l.rgb[q], b = l.rgb[p + 1] - l.rgb[q + 1], c = l.rgb[p + 2] - l.rgb[q + 2], e = a * a + b * b + c * c;
                d += e * l.trust[p / 3];
            }
            if (d >= best) return d;
        }
        return d;
    }

    private static void search(Level l, Random rnd, int round) {
        boolean back = (round & 1) == 1;
        int w = l.w, step = back ? -1 : 1;
        for (int yy = 0; yy <= l.y1 - l.y0; yy++) for (int xx = 0; xx <= l.x1 - l.x0; xx++) {
            int x = back ? l.x1 - xx : l.x0 + xx, y = back ? l.y1 - yy : l.y0 + yy, p = y * w + x;
            if (round == 0 && !touches(l, x, y)) {
                l.match[p] = -1;
                l.cost[p] = -1;                                      // never needed
                continue;
            }
            if (l.cost[p] < 0) continue;
            float best = l.match[p] >= 0 ? cost(l, x, y, l.match[p], Float.MAX_VALUE) : Float.MAX_VALUE;
            int at = l.match[p];
            for (int k = 0; k < 2; k++) {                            // what worked for the neighbours, moved along
                int nx = x - (k == 0 ? step : 0), ny = y - (k == 0 ? 0 : step);
                if (nx < 0 || ny < 0 || nx >= w || ny >= l.h) continue;
                int m = l.match[ny * w + nx];
                if (m < 0) continue;
                int tx = m % w + (x - nx), ty = m / w + (y - ny);
                if (tx < 0 || ty < 0 || tx >= w || ty >= l.h || !l.ok[ty * w + tx]) continue;
                float d = cost(l, x, y, ty * w + tx, best);
                if (d < best) {
                    best = d;
                    at = ty * w + tx;
                }
            }
            int bx = at >= 0 ? at % w : x, by = at >= 0 ? at / w : y;
            for (int reach = Math.max(w, l.h); reach >= 1; reach /= 2) {
                int tx = bx + rnd.nextInt(2 * reach + 1) - reach, ty = by + rnd.nextInt(2 * reach + 1) - reach;
                if (tx < 0 || ty < 0 || tx >= w || ty >= l.h || !l.ok[ty * w + tx]) continue;
                float d = cost(l, x, y, ty * w + tx, best);
                if (d < best) {
                    best = d;
                    at = ty * w + tx;
                    bx = tx;
                    by = ty;
                }
            }
            for (int tries = 0; at < 0 && tries < 300; tries++) {
                int m = rnd.nextInt(w * l.h);
                if (l.ok[m]) {
                    at = m;
                    best = cost(l, x, y, m, Float.MAX_VALUE);
                }
            }
            l.match[p] = at;
            l.cost[p] = Math.max(0, best);
        }
    }

    private static void vote(Level l) {
        int w = l.w;
        double mean = 0;
        int n = 0;
        for (int y = l.y0; y <= l.y1; y++) for (int x = l.x0; x <= l.x1; x++) if (l.cost[y * w + x] >= 0 && l.match[y * w + x] >= 0) {
            mean += l.cost[y * w + x] / l.sum[y * w + x];
            n++;
        }
        float soft = (float) Math.max(1, mean / Math.max(1, n) * .35);
        float[] now = l.rgb.clone();
        for (int y = l.y0; y <= l.y1; y++) for (int x = l.x0; x <= l.x1; x++) {
            int p = y * w + x;
            if (!l.hole[p]) continue;
            float r = 0, g = 0, b = 0, sum = 0;
            for (int j = -R; j <= R; j++) for (int i = -R; i <= R; i++) {
                int cx = x + i, cy = y + j;
                if (cx < 0 || cy < 0 || cx >= w || cy >= l.h) continue;
                int c = cy * w + cx, m = l.match[c];
                if (m < 0 || l.cost[c] < 0) continue;
                int q = (m - j * w - i) * 3;
                float k = ((float) Math.exp(-l.cost[c] / l.sum[c] / soft) + 1e-5f) * l.trust[c];
                r += l.rgb[q] * k;
                g += l.rgb[q + 1] * k;
                b += l.rgb[q + 2] * k;
                sum += k;
            }
            if (sum == 0) continue;
            now[p * 3] = r / sum;
            now[p * 3 + 1] = g / sum;
            now[p * 3 + 2] = b / sum;
        }
        l.rgb = now;
    }
}
