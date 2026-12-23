package com.ytdlpstudio;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads and writes the WebP container. Android can only save single pictures; this joins them into an animation and takes
 * animations apart again. Plain Java.
 */
final class WebP {
    /** One picture of an animation. */
    static final class Frame {
        /** Where it goes on the canvas; both even. */
        int x, y, w, h;
        /** Milliseconds. */
        int dur;
        /** Mixed with what's there (true) or put in its place (false); clear = empties its area afterwards. */
        boolean blend, clear;
        /** ALPH + VP8, or VP8L: the compressed picture. */
        byte[] data;

        boolean alpha() {
            return data.length > 4 && (data[0] == 'A' || data[3] == 'L');
        }
    }

    static final class File {
        int w, h;
        boolean animated;
        final List<Frame> frames = new ArrayList<>();

        int total() {
            int t = 0;
            for (Frame f : frames) t += f.dur;
            return t;
        }
    }

    private WebP() {
    }

    private static int le(byte[] b, int at, int n) {
        int v = 0;
        for (int i = n - 1; i >= 0; i--) v = v << 8 | b[at + i] & 255;
        return v;
    }

    private static void le(ByteArrayOutputStream o, int v, int n) {
        for (int i = 0; i < n; i++) o.write(v >>> 8 * i);
    }

    private static boolean is(byte[] b, int at, String s) {
        if (at + s.length() > b.length) return false;
        for (int i = 0; i < s.length(); i++) if (b[at + i] != s.charAt(i)) return false;
        return true;
    }

    private static void chunk(ByteArrayOutputStream o, String name, byte[] d) {
        for (int i = 0; i < 4; i++) o.write(name.charAt(i));
        le(o, d.length, 4);
        o.write(d, 0, d.length);
        if ((d.length & 1) == 1) o.write(0);
    }

    static boolean isWebP(byte[] b) {
        return b.length > 16 && is(b, 0, "RIFF") && is(b, 8, "WEBP");
    }

    /** Takes a file apart. Notes, colour profiles and other extras are left out. */
    static File read(byte[] b) throws IOException {
        if (!isWebP(b)) throw new IOException("Not a WebP picture");
        File f = new File();
        Frame one = new Frame();
        ByteArrayOutputStream pic = new ByteArrayOutputStream();
        int at = 12, end = Math.min(b.length, le(b, 4, 4) + 8);
        while (at + 8 <= end) {
            int n = le(b, at + 4, 4), d = at + 8;
            if (n < 0 || d + n > b.length) break;                       // cut off: keep what's whole
            if (is(b, at, "VP8X") && n >= 10) {
                f.w = le(b, d + 4, 3) + 1;
                f.h = le(b, d + 7, 3) + 1;
            } else if (is(b, at, "ANMF") && n >= 24) {
                Frame q = new Frame();
                q.x = le(b, d, 3) * 2;
                q.y = le(b, d + 3, 3) * 2;
                q.w = le(b, d + 6, 3) + 1;
                q.h = le(b, d + 9, 3) + 1;
                q.dur = le(b, d + 12, 3);
                q.blend = (b[d + 15] & 2) == 0;
                q.clear = (b[d + 15] & 1) == 1;
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                int p = d + 16;
                while (p + 8 <= d + n) {
                    int k = le(b, p + 4, 4);
                    if (k < 0 || p + 8 + k > d + n) break;
                    if (is(b, p, "ALPH") || is(b, p, "VP8 ") || is(b, p, "VP8L")) o.write(b, p, Math.min(8 + k + (k & 1), d + n - p));
                    p += 8 + k + (k & 1);
                }
                q.data = o.toByteArray();
                if (q.data.length > 8) f.frames.add(q);
                f.animated = true;
            } else if (is(b, at, "ALPH")) pic.write(b, at, Math.min(8 + n + (n & 1), b.length - at));
            else if (is(b, at, "VP8 ") || is(b, at, "VP8L")) {
                pic.write(b, at, Math.min(8 + n + (n & 1), b.length - at));
                int[] z = size(b, at);
                one.w = z[0];
                one.h = z[1];
            }
            at = d + n + (n & 1);
        }
        if (!f.animated) {
            if (one.w == 0) throw new IOException("This WebP picture is damaged");
            one.data = pic.toByteArray();
            f.frames.add(one);
            f.w = one.w;
            f.h = one.h;
        }
        if (f.frames.isEmpty()) throw new IOException("This WebP picture is damaged");
        return f;
    }

    private static int[] size(byte[] b, int at) {
        int d = at + 8;
        if (b[at + 3] == 'L') {
            int v = le(b, d + 1, 4);
            return new int[]{(v & 0x3FFF) + 1, (v >>> 14 & 0x3FFF) + 1};
        }
        return new int[]{le(b, d + 6, 2) & 0x3FFF, le(b, d + 8, 2) & 0x3FFF};
    }

    private static byte[] riff(ByteArrayOutputStream body) {
        ByteArrayOutputStream o = new ByteArrayOutputStream(body.size() + 12);
        for (char c : "RIFF".toCharArray()) o.write(c);
        le(o, body.size() + 4, 4);
        for (char c : "WEBP".toCharArray()) o.write(c);
        o.write(body.toByteArray(), 0, body.size());
        return o.toByteArray();
    }

    private static byte[] vp8x(int flags, int w, int h) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        le(o, flags, 4);
        le(o, w - 1, 3);
        le(o, h - 1, 3);
        return o.toByteArray();
    }

    /** One frame as a picture file of its own. */
    static byte[] still(Frame f) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        if (f.data[0] == 'A') chunk(o, "VP8X", vp8x(16, f.w, f.h));
        o.write(f.data, 0, f.data.length);
        return riff(o);
    }

    /** Joins frames; loops forever. */
    static byte[] animation(List<Frame> l, int w, int h) {
        boolean alpha = false;
        for (Frame f : l) alpha |= f.alpha() || f.w < w || f.h < h;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        chunk(o, "VP8X", vp8x(2 | (alpha ? 16 : 0), w, h));
        chunk(o, "ANIM", new byte[6]);                              // clear background, endless
        for (Frame f : l) {
            ByteArrayOutputStream k = new ByteArrayOutputStream(f.data.length + 16);
            le(k, f.x / 2, 3);
            le(k, f.y / 2, 3);
            le(k, f.w - 1, 3);
            le(k, f.h - 1, 3);
            le(k, f.dur, 3);
            k.write((f.blend ? 0 : 2) | (f.clear ? 1 : 0));
            k.write(f.data, 0, f.data.length);
            chunk(o, "ANMF", k.toByteArray());
        }
        return riff(o);
    }

    /** Bytes a frame adds to a file. */
    static int cost(Frame f) {
        return f.data.length + 24;
    }

    /** A still picture as a "moving" one, for packs whose other stickers move. */
    static byte[] pretendMoving(byte[] still) throws IOException {
        File f = read(still);
        if (f.animated) return still;
        Frame a = f.frames.get(0), b = new Frame();
        a.dur = b.dur = 1000;
        b.w = a.w;
        b.h = a.h;
        b.data = a.data;
        return animation(java.util.Arrays.asList(a, b), f.w, f.h);
    }

    private static final int EDGE = 12;

    /**
     * The part of a w x h picture that differs from what's shown, as {x, y, w, h} with even corners; null when nothing does.
     * Small differences don't count, and shown is brought up to date where they do, so errors can't add up.
     */
    static int[] changed(int[] now, int[] shown, int w, int h, int slack) {
        int l = w, t = h, r = 0, b = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int p = now[y * w + x], q = shown[y * w + x];
            if (p == q || p >>> 24 == 0 && q >>> 24 == 0) continue;
            if (Math.abs((p >>> 24) - (q >>> 24)) <= slack && Math.abs((p >> 16 & 255) - (q >> 16 & 255)) <= slack && Math.abs((p >> 8 & 255) - (q >> 8 & 255)) <= slack && Math.abs((p & 255) - (q & 255)) <= slack) continue;
            l = Math.min(l, x);
            r = Math.max(r, x + 1);
            t = Math.min(t, y);
            b = y + 1;
        }
        if (r <= l) return null;
        l = Math.max(0, l - EDGE) & ~1;                              // apps that show it smaller round the corners, and would leave a line of the old picture
        t = Math.max(0, t - EDGE) & ~1;
        r = Math.min(w, r + EDGE);
        b = Math.min(h, b + EDGE);
        for (int y = t; y < b; y++) System.arraycopy(now, y * w + l, shown, y * w + l, r - l);
        return new int[]{l, t, r - l, b - t};
    }
}
