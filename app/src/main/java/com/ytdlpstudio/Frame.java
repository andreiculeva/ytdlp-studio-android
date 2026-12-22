package com.ytdlpstudio;

import java.util.ArrayList;
import java.util.List;

/** Changes to a photo's canvas and layers that keep everything where it looks like it is. */
final class Frame {
    static final int BIGGEST = 4096;

    private Frame() {
    }

    /** Gives a layer an exact width on a W x H canvas. */
    static void width(Project.Layer l, float w, float W, float H) {
        l.scale = 1;
        l.scale = w / Math.max(1e-3f, Place.layer(l, W, H).w);
    }

    private static void centre(Project.Layer l, float cx, float cy, float W, float H) {
        l.x = (cx - W / 2) / W;
        l.y = (cy - H / 2) / H;
    }

    /** Centred, as large as possible inside the canvas, or covering all of it. */
    static void fit(Project.Layer l, boolean cover, float W, float H) {
        l.x = l.y = l.angle = 0;
        l.scale = 1;
        Place p = Place.layer(l, W, H);
        l.scale = cover ? Math.max(W / p.w, H / p.h) : Math.min(W / p.w, H / p.h);
    }

    /** Shows another part of the picture, without moving what's still visible. */
    static void crop(Project.Layer l, float[] c, float W, float H) {
        Place a = Place.layer(l, W, H);
        float[] o = l.crop;
        double u = (c[0] + c[2] / 2 - o[0] - o[2] / 2) / o[2] * a.w * (l.flipH ? -1 : 1), v = (c[1] + c[3] / 2 - o[1] - o[3] / 2) / o[3] * a.h * (l.flipV ? -1 : 1), r = Math.toRadians(l.angle);
        float w = a.w * c[2] / o[2];
        l.crop = c.clone();
        width(l, w, W, H);
        centre(l, (float) (a.cx + u * Math.cos(r) - v * Math.sin(r)), (float) (a.cy + u * Math.sin(r) + v * Math.cos(r)), W, H);
    }

    /** The canvas becomes w x h, showing the old one from (left, top) on, enlarged by k. */
    static void canvas(Project p, int w, int h, float left, float top, float k) {
        float W = p.pw, H = p.ph, s = k * Math.min(W, H) / Math.min(w, h);
        for (Project.Layer l : p.layers) {
            float cx = (W / 2 + l.x * W - left) * k, cy = (H / 2 + l.y * H - top) * k;
            l.scale *= s;
            centre(l, cx, cy, w, h);
        }
        p.pw = w;
        p.ph = h;
        p.ratioW = p.ratioH = 0;
    }

    /** Another shape with about the same number of pixels. The old content stays centred and entirely visible. */
    static void shape(Project p, double ratio) {
        double area = (double) p.pw * p.ph;
        int w = (int) Math.round(Math.sqrt(area * ratio)), h = (int) Math.round(Math.sqrt(area / ratio));
        float down = Math.min(1, BIGGEST / (float) Math.max(w, h));
        size(p, Math.round(w * down), Math.round(h * down));
    }

    /** An exact size in pixels; the content grows or shrinks to fit inside. */
    static void size(Project p, int w, int h) {
        float k = Math.min(w / (float) p.pw, h / (float) p.ph);
        canvas(p, w, h, (p.pw - w / k) / 2, (p.ph - h / k) / 2, k);
    }

    /** Everything a quarter turn clockwise. */
    static void turn(Project p) {
        for (Project.Layer l : p.layers) {
            float x = l.x;
            l.x = -l.y;
            l.y = x;
            l.angle = (l.angle + 90 + 540) % 360 - 180;
        }
        int w = p.pw;
        p.pw = p.ph;
        p.ph = w;
    }

    /** Everything mirrored, words included. */
    static void mirror(Project p, boolean upDown) {
        for (Project.Layer l : p.layers) {
            if (upDown) {
                l.y = -l.y;
                l.flipV = !l.flipV;
            } else {
                l.x = -l.x;
                l.flipH = !l.flipH;
            }
            l.angle = -l.angle;
        }
    }

    // ───────────────────────────────────────────── collage
    /** Arrangements for n pictures: rows ("r") or columns ("c") with so many in each. */
    static List<String> grids(int n) {
        List<String> l = new ArrayList<>();
        if (n < 2) return l;
        int most = n <= 4 ? n : (int) Math.ceil(Math.sqrt(n)) + 1;
        parts(n, most, "", l);
        List<String> r = new ArrayList<>();
        for (String s : l) r.add("r" + s);
        for (String s : l) {
            boolean ones = s.replace("1", "").replace(",", "").isEmpty(), single = !s.contains(",");
            boolean even = !ones && !single && new java.util.HashSet<>(java.util.Arrays.asList(s.split(","))).size() == 1;
            if (!ones && !single && !even) r.add("c" + s);           // the others look the same either way
        }
        if (r.size() > 24) {                                        // the most even ones are the most useful
            r.sort((a, b) -> Integer.compare(spread(a), spread(b)));
            r = new ArrayList<>(r.subList(0, 24));
        }
        return r;
    }

    private static int spread(String s) {
        int lo = 99, hi = 0, n = 0;
        for (String x : s.substring(1).split(",")) {
            lo = Math.min(lo, Integer.parseInt(x));
            hi = Math.max(hi, Integer.parseInt(x));
            n++;
        }
        return (hi - lo) * 3 + Math.abs(n - hi);
    }

    private static void parts(int n, int most, String so, List<String> to) {
        if (n == 0) {
            to.add(so);
            return;
        }
        for (int i = 1; i <= Math.min(n, most); i++) parts(n - i, most, so.isEmpty() ? "" + i : so + "," + i, to);
    }

    /** Cells of an arrangement as {left, top, width, height} in pixels, with a gap between and around them. */
    static float[][] cells(String grid, float W, float H, float gap) {
        String[] row = grid.substring(1).split(",");
        boolean cols = grid.charAt(0) == 'c';
        float g = gap * Math.min(W, H), A = cols ? H : W, B = cols ? W : H, b = (B - g * (row.length + 1)) / row.length;
        List<float[]> l = new ArrayList<>();
        for (int i = 0; i < row.length; i++) {
            int n = Integer.parseInt(row[i]);
            float a = (A - g * (n + 1)) / n;
            for (int k = 0; k < n; k++) {
                float u = g + k * (a + g), v = g + i * (b + g);
                l.add(cols ? new float[]{v, u, b, a} : new float[]{u, v, a, b});
            }
        }
        return l.toArray(new float[0][]);
    }

    /** Places the pictures, bottom one first, into the project's arrangement. */
    static void collage(Project p) {
        if (p.grid.isEmpty()) return;
        float[][] c = cells(p.grid, p.pw, p.ph, p.gridGap);
        int i = 0;
        for (Project.Layer l : p.layers) {
            if (!l.kind.equals("image") || l.hidden || i >= c.length) continue;
            float[] q = c[i++];
            float cell = q[2] / q[3], pic = l.w / (float) Math.max(1, l.h);
            boolean flat = Math.abs(l.crop[2] * pic / l.crop[3] - cell) < .01f;       // already that shape: keep the chosen part
            if (!flat) l.crop = pic > cell ? new float[]{(1 - cell / pic) / 2, 0, cell / pic, 1} : new float[]{0, (1 - pic / cell) / 2, 1, pic / cell};
            l.angle = 0;
            l.round = p.gridRound;
            width(l, q[2], p.pw, p.ph);
            centre(l, q[0] + q[2] / 2, q[1] + q[3] / 2, p.pw, p.ph);
        }
    }
}
