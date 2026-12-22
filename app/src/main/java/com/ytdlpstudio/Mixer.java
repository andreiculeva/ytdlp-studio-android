package com.ytdlpstudio;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Adds up every sound in a project. The preview and the export use this same code, so they sound the same. */
final class Mixer {
    interface Opener {
        /** Returns null when the file has no readable sound. */
        Pcm open(String path);
    }

    /** One thing that makes sound: where it sits in the project, and which part of its file it plays. */
    private static final class Voice {
        String id, path;
        long start, len, in, fadeIn, fadeOut;
        float vol, speed;
        float[] tone;
    }

    private final Opener opener;
    private List<Voice> voices = new ArrayList<>();
    private final Map<String, Pcm> open = new HashMap<>();
    private final Set<String> silent = new HashSet<>();
    private float[] tmp = new float[0];
    private float limit = 1;

    Mixer(Opener o) {
        opener = o;
    }

    void set(Project p) {
        List<Voice> l = new ArrayList<>();
        for (int i = 0; i < p.clips.size(); i++) {
            Project.Clip c = p.clips.get(i);
            if (c.image || !c.hasAudio || c.vol <= 0) continue;
            Voice v = voice("c" + c.id, c.path, p.startOf(i), c.dur(), c.in, c.vol, c.speed, c.tone);
            // transitions cross-fade the sound as well
            v.fadeIn = Math.max(c.fadeIn, p.transAfter(i - 1));
            v.fadeOut = Math.max(c.fadeOut, p.transAfter(i));
            l.add(v);
        }
        for (Project.Layer y : p.layers) if (!y.hidden && y.kind.equals("video") && y.hasAudio && y.vol > 0) l.add(voice("l" + y.id, y.path, y.start, y.len, y.in, y.vol, y.speed, y.tone));
        for (Project.Sound s : p.sounds) {
            if (s.vol <= 0) continue;
            Voice v = voice("s" + s.id, s.path, s.start, s.dur(), s.in, s.vol, s.speed, s.tone);
            v.fadeIn = s.fadeIn;
            v.fadeOut = s.fadeOut;
            l.add(v);
        }
        voices = l;
        Set<String> keep = new HashSet<>();
        for (Voice v : l) keep.add(key(v));
        for (String k : new ArrayList<>(open.keySet())) if (!keep.contains(k)) {
            Pcm r = open.remove(k);
            if (r != null) r.close();
        }
    }

    private static Voice voice(String id, String path, long start, long len, long in, float vol, float speed, float[] tone) {
        Voice v = new Voice();
        v.id = id;
        v.path = path;
        v.start = Pcm.frames(start);
        v.len = Pcm.frames(len);
        v.in = in;
        v.vol = vol;
        v.speed = speed;
        v.tone = tone;
        return v;
    }

    private static String key(Voice v) {
        return v.id + "|" + v.path + "|" + v.speed + "|" + v.tone[Project.T_PITCH];
    }

    boolean empty() {
        return voices.isEmpty();
    }

    /** Mixes `frames` stereo frames starting at `pos` (48 kHz frames from the start of the project). */
    void mix(long pos, float[] out, int frames) {
        java.util.Arrays.fill(out, 0, frames * 2, 0);
        if (tmp.length < frames * 2) tmp = new float[frames * 2];
        for (Voice v : voices) {
            if (v.start > pos + frames + Pcm.RATE || v.start + v.len <= pos) {
                if (v.start + v.len < pos - Pcm.RATE || v.start > pos + 5L * Pcm.RATE) shut(v);
                continue;
            }
            Pcm r = reader(v);                                   // opened up to a second early, so it starts on time
            if (r == null || v.start >= pos + frames) continue;
            int skip = (int) Math.max(0, v.start - pos), n = (int) Math.min(frames, v.start + v.len - pos) - skip;
            if (n <= 0) continue;
            long local = pos + skip - v.start;
            ((Tone) r).set(v.tone);
            r.read(Math.round(Pcm.frames(v.in) / (double) v.speed) + local, tmp, n);
            float fi = Pcm.frames(v.fadeIn), fo = Pcm.frames(v.fadeOut);
            for (int i = 0; i < n; i++) {
                float g = v.vol;
                long at = local + i;
                if (at < fi) g *= at / fi;
                if (v.len - at < fo) g *= (v.len - at) / fo;
                out[(skip + i) * 2] += tmp[i * 2] * g;
                out[(skip + i) * 2 + 1] += tmp[i * 2 + 1] * g;
            }
        }
        for (int i = 0; i < frames; i++) {                       // turns loud moments down smoothly instead of clipping them
            float peak = Math.max(Math.abs(out[i * 2]), Math.abs(out[i * 2 + 1])) * limit;
            if (peak > .98f) limit *= .98f / peak;
            else limit += (1 - limit) * .00004f;
            out[i * 2] *= limit;
            out[i * 2 + 1] *= limit;
        }
    }

    private Pcm reader(Voice v) {
        String k = key(v);
        Pcm r = open.get(k);
        if (r != null || silent.contains(v.path)) return r;
        Pcm raw = opener.open(v.path);
        if (raw == null) {
            silent.add(v.path);
            return null;
        }
        r = new Tone(Pitch.of(raw, v.speed, v.tone[Project.T_PITCH]));
        open.put(k, r);
        return r;
    }

    private void shut(Voice v) {
        Pcm r = open.remove(key(v));
        if (r != null) r.close();
    }

    void close() {
        for (Pcm r : open.values()) if (r != null) r.close();
        open.clear();
        silent.clear();
    }
}
