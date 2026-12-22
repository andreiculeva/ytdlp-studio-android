package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.SystemClock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Draws a project at any moment. The preview and the export both use it, so what you see is what you get. */
final class Compositor {
    private static final float[] UNIT = {1, 0, 0, 0, 1, 0, 0, 0, 1}, FULL = {2, 0, 0, 0, -2, 0, -1, 1, 1};
    private static final float[] STRAIGHT = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
    /** Pictures loaded from bitmaps are stored top row first. */
    private static final float[] BITMAP = {1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};
    private static final float[] ZERO = new float[11];
    private static final int MAX_OPEN = 4;

    private static final class Slot {
        VideoSource v;
        String owner;
    }

    private static final class Pic {
        int tex, w, h;
        long used;
    }

    private final Context c;
    private final Gl.Program video, bitmap, plain, blur, trans, copy;
    private final Gl.Canvas a = new Gl.Canvas(), b = new Gl.Canvas(), main = new Gl.Canvas(), s1 = new Gl.Canvas(), s2 = new Gl.Canvas();
    private final List<Slot> open = new ArrayList<>();
    private final Map<String, Pic> pics = new LinkedHashMap<>();
    private final Set<String> using = new HashSet<>();
    private Project p = new Project();
    private boolean complete;
    private long budgetEnd;
    private boolean exact;
    private BooleanSupplier stop;
    private float seconds;
    private int dbg;

    Compositor(Context ctx) throws IOException {
        c = ctx.getApplicationContext();
        String v = Assets.text(c, "shaders/quad.vert"), f = Assets.text(c, "shaders/picture.frag");
        video = new Gl.Program(v, f, "#extension GL_OES_EGL_image_external : require\n#define OES 1\n");
        bitmap = new Gl.Program(v, f, "#define PREMUL 1\n");
        plain = new Gl.Program(v, f, "");
        blur = new Gl.Program(v, Assets.text(c, "shaders/blur.frag"), "");
        trans = new Gl.Program(v, Assets.text(c, "shaders/transition.frag"), "");
        copy = new Gl.Program(v, "precision mediump float; uniform sampler2D uSrc; varying vec2 vUv; void main() { gl_FragColor = vec4(texture2D(uSrc, vUv).rgb, 1.0); }", "");
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
    }

    void set(Project project) {
        p = project;
    }

    /**
     * Draws the moment t on a W x H canvas, ready for show().
     *
     * @param budget milliseconds this may take; when it runs out the last good pictures stay up
     * @return true when every picture was the right one
     */
    boolean draw(long t, int W, int H, long budget, boolean export, BooleanSupplier giveUp) {
        complete = true;
        exact = export;
        stop = giveUp;
        budgetEnd = SystemClock.uptimeMillis() + budget;
        seconds = (t % 60_000_000L) / 1e6f;
        using.clear();
        main.size(W, H);
        int i = p.clipAt(t);
        if (i < 0 || t >= p.mainEnd() && p.mainEnd() > 0 && export) {
            main.target();
            clear(p.backColor);
        } else {
            long into = p.transAfter(i), left = p.startOf(i) + p.clips.get(i).dur() - t;
            if (into > 0 && left < into) {
                a.size(W, H);
                b.size(W, H);
                scene(a, i, t, W, H);
                scene(b, i + 1, t, W, H);
                main.target();
                trans.use();
                GLES20.glDisable(GLES20.GL_BLEND);
                pic(trans.u("uA"), 0, GLES20.GL_TEXTURE_2D, a.tex);
                pic(trans.u("uB"), 1, GLES20.GL_TEXTURE_2D, b.tex);
                quad(trans, FULL, UNIT, STRAIGHT);
                GLES20.glUniform1f(trans.u("p"), Math.max(0, Math.min(1, 1 - left / (float) into)));
                GLES20.glUniform1i(trans.u("uKind"), Filters.trans(p.clips.get(i).trans));
                GLES20.glUniform1f(trans.u("uAspect"), W / (float) H);
                Gl.square();
            } else scene(main, i, t, W, H);
        }
        main.target();
        for (Project.Layer l : p.layers) if (t >= l.start && t < l.end()) layer(l, t, W, H);
        tidy();
        return complete;
    }

    /** Copies the finished picture to the window or encoder. */
    void show(int w, int h) {
        Gl.window(w, h);
        GLES20.glDisable(GLES20.GL_BLEND);
        copy.use();
        pic(copy.u("uSrc"), 0, GLES20.GL_TEXTURE_2D, main.tex);
        quad(copy, FULL, UNIT, STRAIGHT);
        Gl.square();
    }

    /** Opens the next clip a moment early so playback doesn't stumble at the cut. */
    void ahead(long t) {
        int i = p.clipAt(t);
        if (i < 0 || i + 1 >= p.clips.size()) return;
        Project.Clip now = p.clips.get(i), next = p.clips.get(i + 1);
        long until = p.startOf(i + 1) - t;
        if (next.image || until > 1_500_000 || until < 0) return;
        if (now.path.equals(next.path) && Math.abs(next.in - now.out) < 100_000) return;            // it simply plays on
        if (find("c" + next.id) != null) {
            VideoSource v = find("c" + next.id);
            if (v.ready() && v.at() < -1) v.show(next.in, 6, () -> false);
            v.usedAt = SystemClock.uptimeMillis();
            return;
        }
        claim("c" + next.id, next.path, next.in);
    }

    // ───────────────────────────────────────────── main track
    private void scene(Gl.Canvas to, int i, long t, int W, int H) {
        Project.Clip k = p.clips.get(i);
        long src = k.srcAt(Math.max(0, t - p.startOf(i)));
        Place at = Place.clip(k, W, H);
        int kind, tex, turns = 0;
        float[] m;
        float pw = k.w, ph = k.h;
        if (k.image) {
            Pic g = file(k.path);
            if (g == null) {
                to.target();
                clear(p.backColor);
                return;
            }
            kind = GLES20.GL_TEXTURE_2D;
            tex = g.tex;
            m = BITMAP;
        } else {
            VideoSource v = claim("c" + k.id, k.path, src);
            boolean ok = v.show(src, budget(), stop);
            complete &= ok || v.failed();
            if (v.at() == Long.MIN_VALUE) {                      // nothing decoded yet
                to.target();
                clear(p.backColor);
                return;
            }
            kind = GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
            tex = v.tex;
            m = v.matrix.clone();
            turns = v.turns;
        }
        float[] uv = Place.uv(k, turns);
        Gl.Program g = k.image ? bitmap : video;
        if (p.blurBack && (!at.covers(W, H) || k.opacity < 1)) {
            int sw = Math.max(8, W >= H ? 128 : 128 * W / H), sh = Math.max(8, W >= H ? 128 * H / W : 128);
            s1.size(sw, sh);
            s2.size(sw, sh);
            s1.target();
            GLES20.glDisable(GLES20.GL_BLEND);
            Project.Clip big = new Project.Clip();
            big.w = k.w;
            big.h = k.h;
            big.crop = k.crop;
            big.turns = k.turns;
            big.fill = true;
            picture(g, kind, tex, Place.clip(big, sw, sh).ndc(sw, sh), uv, m, 1, k, sw, sh, 1, null);
            for (int n = 0; n < 3; n++) {
                soften(s1, s2, 1f / sw, 0);
                soften(s2, s1, 0, 1f / sh);
            }
            to.target();
            GLES20.glDisable(GLES20.GL_BLEND);
            float[] dim = ZERO.clone();
            dim[0] = -.55f;
            Project.Look dark = new Project.Look();
            dark.adj = dim;
            picture(plain, GLES20.GL_TEXTURE_2D, s1.tex, null, new float[]{1, 0, 0, 0, 1, 0}, STRAIGHT, 1, dark, sw, sh, 1, null);
        } else {
            to.target();
            clear(p.backColor);
        }
        blend();
        picture(g, kind, tex, at.ndc(W, H), uv, m, k.opacity, k, pw, ph, at.w / at.h, null);
    }

    private void soften(Gl.Canvas from, Gl.Canvas to, float dx, float dy) {
        to.target();
        blur.use();
        pic(blur.u("uSrc"), 0, GLES20.GL_TEXTURE_2D, from.tex);
        quad(blur, FULL, UNIT, STRAIGHT);
        GLES20.glUniform2f(blur.u("uStep"), dx, dy);
        Gl.square();
    }

    // ───────────────────────────────────────────── layers
    private void layer(Project.Layer l, long t, int W, int H) {
        Place at = Place.layer(l, W, H);
        float alpha = l.opacity;
        int letters = -1;
        long in = Math.min(500_000, l.len / 3), done = t - l.start, left = l.end() - t;
        for (int side = 0; side < 2; side++) {
            String kind = side == 0 ? l.animIn : l.animOut;
            long gone = side == 0 ? done : left;
            if (kind.isEmpty() || gone >= in && !kind.equals("type")) continue;
            float x = Math.min(1, gone / (float) in), e = 1 - (1 - x) * (1 - x) * (1 - x), m = Math.min(W, H);
            switch (kind) {
                case "rise": at.cy += (1 - e) * m * .12f; alpha *= x; break;
                case "drop": at.cy -= (1 - e) * m * .12f; alpha *= x; break;
                case "left": at.cx -= (1 - e) * (at.cx + at.w / 2); break;
                case "right": at.cx += (1 - e) * (W - at.cx + at.w / 2); break;
                case "pop": {
                    float k = side == 0 ? 1 + 2.7f * (x - 1) * (x - 1) * (x - 1) + 1.7f * (x - 1) * (x - 1) : e;
                    at.w *= Math.max(.01f, k);
                    at.h *= Math.max(.01f, k);
                    alpha *= Math.min(1, x * 3);
                    break;
                }
                case "spin": at.angle += (1 - e) * -90; at.w *= .3f + .7f * e; at.h *= .3f + .7f * e; alpha *= x; break;
                case "type": letters = (int) Math.min(l.text.length(), done / 55_000 + 1); break;
                default: alpha *= x;
            }
        }
        if (alpha <= 0) return;
        blend();
        float[] uv = {l.flipH ? -1 : 1, 0, l.flipH ? 1 : 0, 0, 1, 0};
        float[] key = l.key ? new float[]{(l.keyColor >> 16 & 255) / 255f, (l.keyColor >> 8 & 255) / 255f, (l.keyColor & 255) / 255f, Math.max(.02f, l.keyRange)} : null;
        if (l.kind.equals("video")) {
            long src = Math.min(Math.max(l.in, l.srcDur - 1000), l.in + Math.round(done * (double) l.speed));
            VideoSource v = claim("l" + l.id, l.path, src);
            boolean ok = v.show(src, budget(), stop);
            complete &= ok || v.failed();
            if (v.at() == Long.MIN_VALUE) return;
            picture(video, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, v.tex, at.ndc(W, H), Place.then(uv, Place.unturn(v.turns)), v.matrix, alpha, l, l.w, l.h, at.w / at.h, key);
            return;
        }
        Pic g;
        if (l.kind.equals("image")) g = file(l.path);
        else {
            boolean text = l.kind.equals("text");
            float size = Math.min(W, H) * TextArt.SIZE, step = (float) Math.pow(1.3, Math.ceil(Math.log(Math.max(.05f, l.scale)) / Math.log(1.3)));   // redrawn only when it grows a good bit
            String k = l.kind + l.text + l.shape + l.font + l.color + "," + l.back + "," + l.stroke + "," + l.strokeW + "," + l.shadow + "," + l.letter + "," + l.line + "," + l.align + "," + step + "," + letters + "," + W + "x" + H;
            g = pics.get(k);
            if (g == null) {
                float big = Math.min(step, 2000 / Math.max(1, Math.max(at.w, at.h) / Math.max(.01f, l.scale)));
                g = load(k, text ? TextArt.text(l, size * big, W * .92f * big, letters) : TextArt.shape(l, Place.layer(l, W, H).w / l.scale * big, Place.layer(l, W, H).h / l.scale * big));
            }
            g.used = SystemClock.uptimeMillis();
        }
        Gl.check("before layer");
        if (g != null) picture(bitmap, GLES20.GL_TEXTURE_2D, g.tex, at.ndc(W, H), uv, BITMAP, alpha, l, g.w, g.h, at.w / at.h, key);
        Gl.check("layer");
        if (g != null && dbg++ < 40) {
            java.nio.ByteBuffer q = java.nio.ByteBuffer.allocateDirect(4);
            GLES20.glReadPixels((int) Math.max(0, Math.min(W - 1, at.cx)), (int) Math.max(0, Math.min(H - 1, H - at.cy)), 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, q);
            android.util.Log.w("Studio", "dbg " + l.kind + " a=" + alpha + " tex=" + g.tex + " " + g.w + "x" + g.h + " at " + at.cx + "," + at.cy + " " + at.w + "x" + at.h + " px " + (q.get(0) & 255) + "," + (q.get(1) & 255) + "," + (q.get(2) & 255) + " col " + Integer.toHexString(l.color));
        }
    }

    // ───────────────────────────────────────────── drawing one picture
    private void picture(Gl.Program g, int kind, int tex, float[] pos, float[] uv, float[] m, float alpha, Project.Look k, float w, float h, float aspect, float[] key) {
        g.use();
        pic(g.u("uSrc"), 0, kind, tex);
        quad(g, pos == null ? FULL : Place.gl(pos), Place.gl(uv), m);
        GLES20.glUniform1f(g.u("uAlpha"), alpha);
        GLES20.glUniform2f(g.u("uPx"), 1 / Math.max(1, w), 1 / Math.max(1, h));
        GLES20.glUniform1fv(g.u("uAdj[0]"), 11, k.adj, 0);
        GLES20.glUniform1f(g.u("uTime"), seconds);
        Filters.F f = Filters.get(c, k.filter);
        GLES20.glUniformMatrix3fv(g.u("uMix"), 1, false, f.mix, 0);
        GLES20.glUniform3fv(g.u("uShade"), 1, f.shade, 0);
        GLES20.glUniform3fv(g.u("uLight"), 1, f.light, 0);
        GLES20.glUniform4fv(g.u("uTone"), 1, f.tone, 0);
        GLES20.glUniform1f(g.u("uAmt"), f == Filters.NONE ? 0 : k.filterAmt);
        GLES20.glUniform4fv(g.u("uKey"), 1, key == null ? new float[4] : key, 0);
        GLES20.glUniform1f(g.u("uAspect"), aspect);
        Gl.square();
    }

    private static void quad(Gl.Program g, float[] pos, float[] uv, float[] tex) {
        GLES20.glUniformMatrix3fv(g.u("uPos"), 1, false, pos, 0);
        GLES20.glUniformMatrix3fv(g.u("uUv"), 1, false, uv, 0);
        GLES20.glUniformMatrix4fv(g.u("uTex"), 1, false, tex, 0);
    }

    private static void pic(int uniform, int unit, int kind, int tex) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(kind, tex);
        GLES20.glUniform1i(uniform, unit);
    }

    private static void blend() {
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
    }

    private static void clear(int color) {
        GLES20.glClearColor((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
    }

    // ───────────────────────────────────────────── open files
    private long budget() {
        return exact ? 6000 : Math.max(2, budgetEnd - SystemClock.uptimeMillis());
    }

    private VideoSource find(String owner) {
        for (Slot s : open) if (s.owner.equals(owner)) return s.v;
        return null;
    }

    private VideoSource claim(String owner, String path, long src) {
        using.add(owner);
        for (int i = open.size() - 1; i >= 0; i--) {
            Slot s = open.get(i);
            if (s.owner.equals(owner) && (!s.v.path.equals(path) || s.v.failed() && SystemClock.uptimeMillis() - s.v.usedAt > 1500)) {
                s.v.close();
                open.remove(i);
            } else if (s.owner.equals(owner)) {
                s.v.usedAt = SystemClock.uptimeMillis();
                return s.v;
            }
        }
        for (Slot s : open) {                                    // same file, already at the right spot: carry on with it
            long d = src - s.v.at();
            if (s.v.path.equals(path) && !using.contains(s.owner) && s.v.ready() && d > -60_000 && d < 700_000) {
                s.owner = owner;
                s.v.usedAt = SystemClock.uptimeMillis();
                return s.v;
            }
        }
        while (open.size() >= MAX_OPEN) {
            Slot old = null;
            for (Slot s : open) if (!using.contains(s.owner) && (old == null || s.v.usedAt < old.v.usedAt)) old = s;
            if (old == null) break;
            old.v.close();
            open.remove(old);
        }
        Slot s = new Slot();
        s.owner = owner;
        s.v = new VideoSource(path);
        s.v.usedAt = SystemClock.uptimeMillis();
        open.add(s);
        return s.v;
    }

    private Pic file(String path) {
        Pic g = pics.get(path);
        if (g == null) {
            Bitmap m = BitmapFactory.decodeFile(path);
            if (m == null) return null;
            g = load(path, m);
        }
        g.used = SystemClock.uptimeMillis();
        return g;
    }

    private Pic load(String key, Bitmap m) {
        Pic g = new Pic();
        g.tex = Gl.texture(m);
        g.w = m.getWidth();
        g.h = m.getHeight();
        g.used = SystemClock.uptimeMillis();
        m.recycle();
        pics.put(key, g);
        return g;
    }

    private void tidy() {
        long now = SystemClock.uptimeMillis();
        if (pics.size() > 24) for (String k : new ArrayList<>(pics.keySet())) if (pics.size() > 12 && now - pics.get(k).used > 1000) Gl.free(pics.remove(k).tex);
    }

    void close() {
        for (Slot s : open) s.v.close();
        open.clear();
        for (Pic g : pics.values()) Gl.free(g.tex);
        pics.clear();
        for (Gl.Canvas k : new Gl.Canvas[]{a, b, main, s1, s2}) k.close();
    }
}
