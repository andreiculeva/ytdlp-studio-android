package com.ytdlpstudio;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Everything in a video edit. Times are microseconds; positions are fractions of the canvas. */
final class Project {
    static final long SEC = 1_000_000L, MIN_CLIP = 100_000L;

    // ───────────────────────────────────────────── parts
    /** How a picture is coloured. */
    static class Look {
        public String filter = "";
        public float filterAmt = 1;
        /** Values -1..1 (or 0..1), in the order of ADJ. */
        public float[] adj = new float[ADJ.length];
        /** Colour mixer: hue, saturation and lightness (-1..1) for red orange yellow green aqua blue purple pink. */
        public float[] hsl = new float[24];
        /** Overall, red, green and blue curve: height at 0, 1/4, 1/2, 3/4 and 1. */
        public float[] curve = STRAIGHT.clone();
        /** Sound: bass, mids, treble (dB), pitch (half tones), echo (0..1), left/right (-1..1). */
        public float[] tone = new float[6];

        void lookFrom(Look o) {
            filter = o.filter;
            filterAmt = o.filterAmt;
            adj = o.adj.clone();
            hsl = o.hsl.clone();
            curve = o.curve.clone();
        }

        boolean mixed() {
            for (float v : hsl) if (v != 0) return true;
            return false;
        }

        boolean curved() {
            return !java.util.Arrays.equals(curve, STRAIGHT);
        }

        boolean plain() {
            if (!filter.isEmpty()) return false;
            for (float v : adj) if (v != 0) return false;
            return !mixed() && !curved();
        }
    }

    static final float[] STRAIGHT = {0, .25f, .5f, .75f, 1, 0, .25f, .5f, .75f, 1, 0, .25f, .5f, .75f, 1, 0, .25f, .5f, .75f, 1};
    static final int T_BASS = 0, T_MID = 1, T_HIGH = 2, T_PITCH = 3, T_ECHO = 4, T_SIDE = 5;

    static final String[] ADJ = {"Brightness", "Contrast", "Saturation", "Warmth", "Tint", "Highlights", "Shadows", "Sharpness", "Vignette", "Fade", "Grain"};
    static final int A_BRIGHT = 0, A_CONTRAST = 1, A_SAT = 2, A_WARM = 3, A_TINT = 4, A_HIGH = 5, A_SHADOW = 6, A_SHARP = 7, A_VIGNETTE = 8, A_FADE = 9, A_GRAIN = 10;

    static boolean oneWay(int adj) {
        return adj >= A_SHARP;
    }

    /** One piece of the main track: a stretch of a video, or a picture shown for a while. */
    static final class Clip extends Look {
        public String id = newId(), path = "", name = "";
        public boolean image, hasAudio;
        /** Size as displayed, before the person's own rotation. */
        public int w, h;
        public long srcDur, in, out;
        public float speed = 1, vol = 1;
        public long fadeIn, fadeOut;
        public float[] crop = {0, 0, 1, 1};
        public int turns;
        public boolean flipH, flipV, fill;
        public float x, y, scale = 1, angle, opacity = 1;
        /** Transition into the next clip. */
        public String trans = "";
        public long transLen = SEC / 2;

        long dur() {
            return Math.max(1, Math.round((out - in) / (double) speed));
        }

        double aspect() {
            double a = w * crop[2] / Math.max(1e-6, h * crop[3]);
            return (turns & 1) == 1 ? 1 / a : a;
        }

        long srcAt(long local) {
            return Math.max(in, Math.min(out - 1, in + Math.round(local * (double) speed)));
        }
    }

    /** Text, picture, shape or a second video on top of the main track. */
    static final class Layer extends Look {
        public String id = newId(), kind = "text", path = "", text = "", font = "semibold", shape = "";
        public long start, len = 3 * SEC, in, srcDur;
        public int w, h;
        public float x, y, scale = 1, angle, opacity = 1, vol = 1, speed = 1;
        public boolean hasAudio, flipH;
        public int color = 0xFFFFFFFF, back = 0, stroke = 0xFF000000, align = 1;
        public float strokeW, shadow = .4f, letter, line = 1.1f;
        public String animIn = "", animOut = "";
        public boolean key;
        public int keyColor = 0xFF00FF00;
        public float keyRange = .35f;
        public int lane;
        public String name = "";
        /** Where the picture came from before parts were erased, so they can be brought back. */
        public String orig = "";
        public float[] crop = {0, 0, 1, 1};
        public boolean flipV, hidden, locked;
        /** Position in Compositor.BLENDS. */
        public int blend;
        /** Corner rounding (0..0.5), border width, drop shadow, blur and pixel size, all as parts of the shorter side. */
        public float round, border, drop, soft, pixel;
        public int borderColor = 0xFFFFFFFF;

        float aspect() {
            return w > 0 && h > 0 ? w * crop[2] / Math.max(1e-6f, h * crop[3]) : 1;
        }

        long end() {
            return start + len;
        }
    }

    /** Music, a recording, or sound taken from a clip. */
    static final class Sound extends Look {
        public String id = newId(), path = "", name = "";
        public long start, in, out, srcDur, fadeIn, fadeOut;
        public float vol = 1, speed = 1;
        public int lane;

        long dur() {
            return Math.max(1, Math.round((out - in) / (double) speed));
        }

        long end() {
            return start + dur();
        }
    }

    // ───────────────────────────────────────────── the project
    public String id = newId(), name = "";
    public long updated;
    /** 0:0 = the shape of the first clip. */
    public int ratioW, ratioH;
    public boolean blurBack = true;
    public int backColor = 0xFF000000;
    /** 0 = plain; otherwise the background runs from backColor at the top to this. */
    public int backColor2;
    /** video, photo or audio. */
    public String kind = "video";
    /** Photos have an exact size in pixels, and may have no background at all. */
    public int pw, ph;
    /** Collage: rows like "r1,2" or columns like "c2,1", the gap between cells and their corners. */
    public String grid = "";
    public float gridGap = .02f, gridRound;
    public boolean clear;
    final List<Clip> clips = new ArrayList<>();
    final List<Layer> layers = new ArrayList<>();
    final List<Sound> sounds = new ArrayList<>();

    static String newId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /** Length of the transition after clip i, never more than either neighbour can spare. */
    long transAfter(int i) {
        if (i < 0 || i + 1 >= clips.size()) return 0;
        Clip c = clips.get(i);
        if (c.trans.isEmpty()) return 0;
        return Math.min(c.transLen, (long) (Math.min(c.dur(), clips.get(i + 1).dur()) * .45));
    }

    long startOf(int i) {
        long t = 0;
        for (int k = 0; k < i; k++) t += clips.get(k).dur() - transAfter(k);
        return t;
    }

    long mainEnd() {
        return clips.isEmpty() ? 0 : startOf(clips.size() - 1) + clips.get(clips.size() - 1).dur();
    }

    /** The video ends with the main track; sound and layers past it are cut off, unless there is no main track. */
    long total() {
        long t = mainEnd();
        if (t > 0) return t;
        for (Layer l : layers) t = Math.max(t, l.end());
        for (Sound s : sounds) t = Math.max(t, s.end());
        return t;
    }

    /** Index of the clip on screen at t. During a transition that's the outgoing one. -1 when empty. */
    int clipAt(long t) {
        long s = 0;
        for (int i = 0; i < clips.size(); i++) {
            long e = s + clips.get(i).dur();
            if (t < e || i == clips.size() - 1) return i;
            s = e - transAfter(i);
        }
        return -1;
    }

    double aspect() {
        if (pw > 0 && ph > 0) return pw / (double) ph;
        if (ratioW > 0 && ratioH > 0) return ratioW / (double) ratioH;
        if (clips.isEmpty()) return 9 / 16.0;
        Clip c = clips.get(0);
        return Math.max(.3, Math.min(3.4, c.aspect()));
    }

    /** Even pixel size whose shorter side is about s. */
    int[] size(int s) {
        double a = aspect();
        int w = a >= 1 ? (int) Math.round(s * a / 2) * 2 : s / 2 * 2, h = a >= 1 ? s / 2 * 2 : (int) Math.round(s / a / 2) * 2;
        return new int[]{Math.max(2, w), Math.max(2, h)};
    }

    // ───────────────────────────────────────────── edits
    /** Cuts the clip under t in two. Returns the index of the second half, or -1 if there's no room. */
    int split(long t) {
        int i = clipAt(t);
        if (i < 0) return -1;
        Clip a = clips.get(i);
        long local = t - startOf(i), cut = a.srcAt(local);
        if (local < MIN_CLIP || a.dur() - local < MIN_CLIP) return -1;
        Clip b = copy(a);
        b.id = newId();
        a.out = cut;
        b.in = cut;
        a.trans = "";
        a.fadeOut = 0;
        b.fadeIn = 0;
        clips.add(i + 1, b);
        return i + 1;
    }

    /** Moves layers and sounds along when time is added (by > 0) or removed at a point of the main track. */
    void ripple(long from, long by) {
        for (Layer l : layers) if (l.start >= from - 1) l.start = Math.max(0, l.start + by);
        for (Sound s : sounds) if (s.start >= from - 1) s.start = Math.max(0, s.start + by);
    }

    /** Gives each item the first free row, so nothing on the timeline overlaps. */
    void layOut() {
        if (kind.equals("photo")) return;                      // there the order means what lies on top
        List<Layer> byTime = new ArrayList<>(layers);
        byTime.sort((a, b) -> Long.compare(a.start, b.start));
        List<Long> ends = new ArrayList<>();
        for (Layer l : byTime) l.lane = lane(ends, l.start, l.end());
        sounds.sort((a, b) -> Long.compare(a.start, b.start));
        ends.clear();
        for (Sound s : sounds) s.lane = lane(ends, s.start, s.end());
    }

    private static int lane(List<Long> ends, long start, long end) {
        for (int i = 0; i < ends.size(); i++) if (ends.get(i) <= start + 1000) {
            ends.set(i, end);
            return i;
        }
        ends.add(end);
        return ends.size() - 1;
    }

    // ───────────────────────────────────────────── saving
    private static JSONObject write(Object o) {
        JSONObject j = new JSONObject();
        for (Field f : o.getClass().getFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            try {
                Object v = f.get(o);
                if (v instanceof float[]) {
                    JSONArray a = new JSONArray();
                    for (float x : (float[]) v) a.put((double) x);
                    j.put(f.getName(), a);
                } else if (v instanceof Float) j.put(f.getName(), (double) (Float) v);
                else if (v != null) j.put(f.getName(), v);
            } catch (IllegalAccessException | JSONException ignored) {
            }
        }
        return j;
    }

    private static <T> T read(T o, JSONObject j) {
        for (Field f : o.getClass().getFields()) {
            if (Modifier.isStatic(f.getModifiers()) || !j.has(f.getName())) continue;
            try {
                Class<?> t = f.getType();
                String n = f.getName();
                if (t == String.class) f.set(o, j.getString(n));
                else if (t == boolean.class) f.setBoolean(o, j.getBoolean(n));
                else if (t == int.class) f.setInt(o, j.getInt(n));
                else if (t == long.class) f.setLong(o, j.getLong(n));
                else if (t == float.class) f.setFloat(o, (float) j.getDouble(n));
                else if (t == float[].class) {
                    JSONArray a = j.getJSONArray(n);
                    float[] v = (float[]) f.get(o);
                    for (int i = 0; i < Math.min(v.length, a.length()); i++) v[i] = (float) a.getDouble(i);
                }
            } catch (Exception ignored) {
                // keep the default
            }
        }
        return o;
    }

    static Clip copy(Clip c) {
        return read(new Clip(), write(c));
    }

    static Layer copy(Layer l) {
        return read(new Layer(), write(l));
    }

    static Sound copy(Sound s) {
        return read(new Sound(), write(s));
    }

    String json() {
        try {
            JSONObject j = write(this);
            JSONArray c = new JSONArray(), l = new JSONArray(), s = new JSONArray();
            for (Clip x : clips) c.put(write(x));
            for (Layer x : layers) l.put(write(x));
            for (Sound x : sounds) s.put(write(x));
            return j.put("clips", c).put("layers", l).put("sounds", s).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static Project parse(String text) throws JSONException {
        JSONObject j = new JSONObject(text);
        Project p = read(new Project(), j);
        JSONArray a = j.optJSONArray("clips");
        for (int i = 0; a != null && i < a.length(); i++) p.clips.add(read(new Clip(), a.getJSONObject(i)));
        a = j.optJSONArray("layers");
        for (int i = 0; a != null && i < a.length(); i++) p.layers.add(read(new Layer(), a.getJSONObject(i)));
        a = j.optJSONArray("sounds");
        for (int i = 0; a != null && i < a.length(); i++) p.sounds.add(read(new Sound(), a.getJSONObject(i)));
        return p;
    }

    Project copy() {
        try {
            return parse(json());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
