package com.ytdlpstudio;

/** Where things sit on the canvas. Used for drawing, and by the handles you drag on the preview. */
final class Place {
    /** Centre, size and angle in canvas pixels. */
    float cx, cy, w, h, angle;

    static Place clip(Project.Clip c, float W, float H) {
        double a = c.aspect(), ca = W / (double) H;
        boolean wide = c.fill == a < ca;                    // fill: cover the canvas; otherwise: fit inside it
        Place p = new Place();
        p.w = (float) (wide ? W : H * a) * c.scale;
        p.h = (float) (wide ? W / a : H) * c.scale;
        p.cx = W / 2 + c.x * W;
        p.cy = H / 2 + c.y * H;
        p.angle = c.angle;
        return p;
    }

    static Place layer(Project.Layer l, float W, float H) {
        Place p = new Place();
        float m = Math.min(W, H);
        if (l.kind.equals("text")) {
            float[] s = TextArt.measure(l, m * TextArt.SIZE, W * .92f);
            p.w = s[0] * l.scale;
            p.h = s[1] * l.scale;
        } else {
            float a = l.kind.equals("shape") ? TextArt.shapeAspect(l.shape) : l.w > 0 && l.h > 0 ? l.w / (float) l.h : 1, base = m * (l.kind.equals("shape") ? .3f : .5f);
            p.w = (a >= 1 ? base : base * a) * l.scale;
            p.h = (a >= 1 ? base / a : base) * l.scale;
        }
        p.cx = W / 2 + l.x * W;
        p.cy = H / 2 + l.y * H;
        p.angle = l.angle;
        return p;
    }

    boolean hit(float x, float y, float slack) {
        double r = Math.toRadians(-angle), dx = x - cx, dy = y - cy;
        double u = dx * Math.cos(r) - dy * Math.sin(r), v = dx * Math.sin(r) + dy * Math.cos(r);
        return Math.abs(u) <= w / 2 + slack && Math.abs(v) <= h / 2 + slack;
    }

    /** Corner k (0 = top left, clockwise). */
    float[] corner(int k) {
        float u = (k == 0 || k == 3 ? -w : w) / 2, v = (k < 2 ? -h : h) / 2;
        double r = Math.toRadians(angle);
        return new float[]{(float) (cx + u * Math.cos(r) - v * Math.sin(r)), (float) (cy + u * Math.sin(r) + v * Math.cos(r))};
    }

    boolean covers(float W, float H) {
        if (angle % 90 != 0) return false;
        boolean side = Math.abs(angle / 90 % 2) == 1;
        float a = side ? h : w, b = side ? w : h;
        return cx - a / 2 <= 1 && cx + a / 2 >= W - 1 && cy - b / 2 <= 1 && cy + b / 2 >= H - 1;
    }

    // ───────────────────────────────────────────── small affine maps {a b c / d e f}
    static float[] map(float a, float b, float c, float d, float e, float f) {
        return new float[]{a, b, c, d, e, f};
    }

    /** First n, then m. */
    static float[] then(float[] n, float[] m) {
        return new float[]{m[0] * n[0] + m[1] * n[3], m[0] * n[1] + m[1] * n[4], m[0] * n[2] + m[1] * n[5] + m[2],
                m[3] * n[0] + m[4] * n[3], m[3] * n[1] + m[4] * n[4], m[3] * n[2] + m[4] * n[5] + m[5]};
    }

    /** Displayed position to stored position, for a picture shown turned clockwise by r quarters. */
    static float[] unturn(int r) {
        switch (((r % 4) + 4) % 4) {
            case 1: return map(0, 1, 0, -1, 0, 1);
            case 2: return map(-1, 0, 1, 0, -1, 1);
            case 3: return map(0, -1, 1, 1, 0, 0);
            default: return map(1, 0, 0, 0, 1, 0);
        }
    }

    /** Unit square of a clip as shown, to its place in the stored frame. */
    static float[] uv(Project.Clip c, int fileTurns) {
        float[] m = map(c.flipH ? -1 : 1, 0, c.flipH ? 1 : 0, 0, c.flipV ? -1 : 1, c.flipV ? 1 : 0);
        m = then(m, unturn(c.turns));
        m = then(m, map(c.crop[2], 0, c.crop[0], 0, c.crop[3], c.crop[1]));
        return then(m, unturn(fileTurns));
    }

    /** Unit square to GL coordinates on a W x H canvas. */
    float[] ndc(float W, float H) {
        double r = Math.toRadians(angle);
        float cos = (float) Math.cos(r), sin = (float) Math.sin(r);
        float a = w * cos, b = -h * sin, c = cx - a / 2 - b / 2, d = w * sin, e = h * cos, f = cy - d / 2 - e / 2;
        return map(2 * a / W, 2 * b / W, 2 * c / W - 1, -2 * d / H, -2 * e / H, 1 - 2 * f / H);
    }

    /** As a column-major 3x3 for OpenGL. */
    static float[] gl(float[] m) {
        return new float[]{m[0], m[3], 0, m[1], m[4], 0, m[2], m[5], 1};
    }
}
