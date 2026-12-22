package com.ytdlpstudio;

import java.util.Locale;

/** Crop rectangles as fractions {x, y, w, h} of the displayed picture. */
final class CropMath {
    private CropMath() {
    }

    static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Largest rectangle of the given shape (width / height) centred as close as possible to (cx, cy). */
    static double[] fit(double W, double H, double ratio, double cx, double cy) {
        double w = W, h = W / ratio;
        if (h > H) {
            h = H;
            w = H * ratio;
        }
        double fw = Math.min(1, w / W), fh = Math.min(1, h / H);
        return new double[]{clamp(cx - fw / 2, 0, 1 - fw), clamp(cy - fh / 2, 0, 1 - fh), fw, fh};
    }

    static double[] move(double[] r, double dx, double dy) {
        return new double[]{clamp(r[0] + dx, 0, 1 - r[2]), clamp(r[1] + dy, 0, 1 - r[3]), r[2], r[3]};
    }

    /**
     * Drags one side or corner to (px, py). sx/sy: -1 = left/top side moves, 1 = right/bottom, 0 = that axis is fixed.
     * With ratio > 0 the shape is kept (corners only).
     */
    static double[] resize(double[] r, int sx, int sy, double px, double py, double W, double H, double ratio) {
        double min = Math.max(0.05, 32 / Math.min(W, H));
        min = Math.min(min, 1);
        double l = r[0], t = r[1], rt = r[0] + r[2], b = r[1] + r[3];
        px = clamp(px, 0, 1);
        py = clamp(py, 0, 1);
        if (ratio <= 0) {
            if (sx < 0) l = Math.min(px, rt - min);
            if (sx > 0) rt = Math.max(px, l + min);
            if (sy < 0) t = Math.min(py, b - min);
            if (sy > 0) b = Math.max(py, t + min);
            l = clamp(l, 0, 1);
            t = clamp(t, 0, 1);
            rt = clamp(rt, 0, 1);
            b = clamp(b, 0, 1);
            return new double[]{l, t, rt - l, b - t};
        }
        double ax = sx < 0 ? rt : l, ay = sy < 0 ? b : t;             // the corner that stays put
        double maxW = (sx < 0 ? ax : 1 - ax) * W, maxH = (sy < 0 ? ay : 1 - ay) * H;
        double w = Math.max(Math.abs(px - ax) * W, Math.abs(py - ay) * H * ratio);
        double minW = Math.max(min * W, min * H * ratio);
        double cap = Math.min(maxW, maxH * ratio);
        w = Math.min(Math.max(w, minW), cap);
        double fw = w / W, fh = w / ratio / H;
        return new double[]{sx < 0 ? ax - fw : ax, sy < 0 ? ay - fh : ay, fw, fh};
    }

    static boolean isFull(double[] r) {
        return r == null || (r[2] > 0.999 && r[3] > 0.999);
    }

    /** Even size in pixels, exactly as the filter below produces it. */
    static int px(int full, double frac) {
        return Math.max(2, 2 * (int) Math.floor(full * frac / 2 + 0.002));
    }

    /** FFmpeg filter; uses iw/ih so it is right for phone videos that carry a rotation flag too. */
    static String filter(double[] r) {
        return String.format(Locale.US, "crop=2*floor(iw*%.7f/2+0.002):2*floor(ih*%.7f/2+0.002):iw*%.7f:ih*%.7f", r[2], r[3], r[0], r[1]);
    }
}
