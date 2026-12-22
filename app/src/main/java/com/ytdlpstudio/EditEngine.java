package com.ytdlpstudio;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleConsumer;

/** Local convert & edit with FFmpeg (Java port of the desktop engine). */
final class EditEngine {
    private EditEngine() {
    }

    // ───────────────────────────────────────────── options
    static final class EditOpts implements Cloneable {
        String format = "mp3", aBitrate = "320k", aRate = "Original", aChannels = "Original";
        String start = "", end = "", cutFrom = "", cutTo = "";
        boolean fastCopy = false;
        String fadeIn = "0", fadeOut = "0", volume = "0", speed = "1.0";
        boolean normalize = false;
        String vHeight = "Original", vFps = "Original", rotate = "None";
        boolean mute = false;
        String crf = "23", preset = "veryfast", gifWidth = "480", gifFps = "12";
        boolean keepMeta = true, keepCover = true;
        String title = "", artist = "", album = "", date = "", genre = "", cover = "";
        /** Crop as fractions {x, y, w, h} of the displayed picture; null = none. */
        double[] crop;
        /** Exact output size after cropping; 0 = whatever the crop gives. */
        int outW, outH;

        EditOpts copy() {
            try {
                return (EditOpts) super.clone();
            } catch (CloneNotSupportedException e) {
                throw new RuntimeException(e);
            }
        }
    }

    static final class MediaInfo {
        Double duration;
        boolean hasAudio, hasVideo;
        Integer coverIndex, width, height, sampleRate;
        /** Phone videos are often stored sideways with a rotation flag. */
        boolean turned;

        int dispW() {
            Integer v = turned ? height : width;
            return v == null || v <= 0 ? 1920 : v;
        }

        int dispH() {
            Integer v = turned ? width : height;
            return v == null || v <= 0 ? 1080 : v;
        }
        String vcodec = "", acodec = "";
        final Map<String, String> tags = new HashMap<>();

        String describe() {
            List<String> p = new ArrayList<>();
            if (hasVideo) p.add(vcodec.toUpperCase(Locale.ROOT) + " " + (height == null ? "?" : height) + "p");
            if (hasAudio) p.add(acodec.toUpperCase(Locale.ROOT));
            if (coverIndex != null) p.add("cover");
            return p.isEmpty() ? "?" : join(p, ", ");
        }
    }

    static final class Result {
        final List<String> args;
        final Double outDur;
        final List<String> notes;

        Result(List<String> args, Double outDur, List<String> notes) {
            this.args = args;
            this.outDur = outDur;
            this.notes = notes;
        }
    }

    // ───────────────────────────────────────────── tables
    static final String[][] FORMATS = {
            {"mp3", "MP3 audio"}, {"m4a", "M4A / AAC audio"}, {"opus", "Opus audio"}, {"ogg", "OGG Vorbis audio"},
            {"flac", "FLAC (lossless)"}, {"wav", "WAV (uncompressed)"}, {"alac", "ALAC (Apple lossless)"},
            {"aac", "AAC (raw .aac)"}, {"mp4", "MP4 video (H.264)"}, {"mp4-hevc", "MP4 video (H.265 / HEVC)"},
            {"mkv", "MKV video (H.264)"}, {"webm", "WebM video (VP9)"}, {"mov", "MOV video (H.264)"},
            {"gif", "Animated GIF"}, {"same", "Same format as source"}};
    static final Set<String> AUDIO_KEYS = new HashSet<>(Arrays.asList("mp3", "m4a", "opus", "ogg", "flac", "wav", "alac", "aac"));
    static final Map<String, String> EXT = new HashMap<>();
    static final Map<String, String> SRC_EXT_KEY = new HashMap<>();
    static final Map<String, String> ROTATE = new LinkedHashMap<>();
    static final Map<String, Set<String>> VIDEO_COPY_OK = new HashMap<>();

    static {
        String[] e = {"mp3", "mp3", "m4a", "m4a", "opus", "opus", "ogg", "ogg", "flac", "flac", "wav", "wav", "alac", "m4a",
                "aac", "aac", "mp4", "mp4", "mp4-hevc", "mp4", "mkv", "mkv", "webm", "webm", "mov", "mov", "gif", "gif"};
        for (int i = 0; i < e.length; i += 2) EXT.put(e[i], e[i + 1]);
        String[] s = {"mp3", "mp3", "m4a", "m4a", "aac", "aac", "opus", "opus", "ogg", "ogg", "oga", "ogg", "flac", "flac",
                "wav", "wav", "mp4", "mp4", "m4v", "mp4", "mkv", "mkv", "webm", "webm", "mov", "mov", "gif", "gif"};
        for (int i = 0; i < s.length; i += 2) SRC_EXT_KEY.put(s[i], s[i + 1]);
        ROTATE.put("None", null);
        ROTATE.put("90° clockwise", "transpose=1");
        ROTATE.put("90° counter-clockwise", "transpose=2");
        ROTATE.put("180°", "transpose=1,transpose=1");
        ROTATE.put("Flip horizontal", "hflip");
        ROTATE.put("Flip vertical", "vflip");
        VIDEO_COPY_OK.put("mp4", new HashSet<>(Arrays.asList("h264", "hevc", "av1", "mpeg4")));
        VIDEO_COPY_OK.put("mov", new HashSet<>(Arrays.asList("h264", "hevc", "mpeg4", "prores")));
        VIDEO_COPY_OK.put("mkv", null);
        VIDEO_COPY_OK.put("webm", new HashSet<>(Arrays.asList("vp8", "vp9", "av1")));
    }

    // ───────────────────────────────────────────── helpers
    static String join(List<String> l, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(s);
        }
        return sb.toString();
    }

    static Double parseTime(String s) {
        s = s == null ? "" : s.trim().replace(",", ".");
        if (s.isEmpty()) return null;
        double t = 0;
        try {
            for (String p : s.split(":")) t = t * 60 + Double.parseDouble(p);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid time '" + s + "' — use seconds or [hh:]mm:ss");
        }
        if (t < 0) throw new IllegalArgumentException("Invalid time '" + s + "'");
        return t;
    }

    static String hms(Double t) {
        if (t == null) return "";
        double v = Math.max(0, t);
        int h = (int) (v / 3600);
        int m = (int) ((v % 3600) / 60);
        double sec = v % 60;
        return h >= 1 ? String.format(Locale.US, "%d:%02d:%05.2f", h, m, sec) : String.format(Locale.US, "%d:%05.2f", m, sec);
    }

    /** 3 decimals without trailing zeros (Python: f"{t:.3f}".rstrip("0").rstrip(".")). */
    static String ff(double t) {
        if (t == 0) return "0";
        String s = String.format(Locale.US, "%.3f", t);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** Like Python's :g for the small numbers we use. */
    static String g(double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e9) return String.valueOf((long) v);
        String s = String.format(Locale.US, "%.6f", v);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    static double num(String v, double d) {
        try {
            return Double.parseDouble(v.trim().replace(",", "."));
        } catch (Exception e) {
            return d;
        }
    }

    /** Segments to keep: list of {start, end} where end may be null (= to the end). */
    static List<Double[]> keepSegments(EditOpts e, Double duration) {
        double s = e.start.trim().isEmpty() ? 0.0 : parseTime(e.start);
        Double en = parseTime(e.end);
        if (duration != null && en != null && en >= duration) en = null;
        if (duration != null && s >= duration) throw new IllegalArgumentException("Start is after the end of the file");
        if (en != null && en <= s) throw new IllegalArgumentException("End must be after start");
        List<Double[]> segs = new ArrayList<>();
        segs.add(new Double[]{s, en});
        Double a = parseTime(e.cutFrom), b = parseTime(e.cutTo);
        if ((a == null) != (b == null)) throw new IllegalArgumentException("Fill in both 'cut from' and 'cut to' (or neither)");
        if (a != null) {
            if (b <= a) throw new IllegalArgumentException("'Cut to' must be after 'cut from'");
            List<Double[]> out = new ArrayList<>();
            for (Double[] seg : segs) {
                double x = seg[0];
                Double y = seg[1];
                double yy = y != null ? y : Double.POSITIVE_INFINITY;
                if (b <= x || a >= yy) {
                    out.add(seg);
                    continue;
                }
                if (a > x) out.add(new Double[]{x, a});
                if (b < yy) out.add(new Double[]{b, (duration != null && b >= duration) ? null : y});
            }
            segs = new ArrayList<>();
            for (Double[] seg : out) if (seg[1] == null || seg[1] - seg[0] > 0.01) segs.add(seg);
        }
        if (segs.isEmpty()) throw new IllegalArgumentException("Nothing is left after trimming/cutting");
        return segs;
    }

    static Double keptDuration(List<Double[]> segs, Double duration) {
        double t = 0;
        for (Double[] s : segs) {
            if (s[1] == null) {
                if (duration == null) return null;
                t += duration - s[0];
            } else t += s[1] - s[0];
        }
        return t;
    }

    static List<String> atempo(double speed) {
        List<String> out = new ArrayList<>();
        while (speed > 2.0) {
            out.add("atempo=2.0");
            speed /= 2.0;
        }
        while (speed < 0.5) {
            out.add("atempo=0.5");
            speed /= 0.5;
        }
        out.add(String.format(Locale.US, "atempo=%.4f", speed));
        return out;
    }

    static String resolveKey(EditOpts e, String src, MediaInfo info) {
        String k = e.format;
        if (k.equals("same")) {
            String name = new File(src).getName();
            int dot = name.lastIndexOf('.');
            String ext = dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
            k = SRC_EXT_KEY.get(ext);
            if (k == null) k = info.hasVideo ? "mkv" : "m4a";
        }
        return k;
    }

    static String ext(EditOpts e, String src, MediaInfo info) {
        return EXT.get(resolveKey(e, src, info));
    }

    private static void add(List<String> l, String... s) {
        Collections.addAll(l, s);
    }

    // ───────────────────────────────────────────── command builder
    static Result build(EditOpts e, String src, String dst, MediaInfo info) {
        List<String> notes = new ArrayList<>();
        String key = resolveKey(e, src, info);
        boolean audioOut = AUDIO_KEYS.contains(key);
        Double dur = info.duration;
        List<Double[]> segs = keepSegments(e, dur);
        double sp = num(e.speed, 1.0);
        if (sp == 0) sp = 1.0;
        double speed = Math.min(4.0, Math.max(0.25, sp));
        Double kept = keptDuration(segs, dur);
        Double outDur = kept != null && kept > 0 ? kept / speed : null;
        if (audioOut && !info.hasAudio) throw new IllegalArgumentException("This file has no audio track to convert");
        if (!info.hasAudio && !info.hasVideo) throw new IllegalArgumentException("No audio or video stream found");
        if (key.equals("gif") && !info.hasVideo) throw new IllegalArgumentException("A GIF needs a video — this file has no picture");
        List<String> a = new ArrayList<>(Arrays.asList("-hide_banner", "-nostdin", "-y", "-v", "error", "-progress", "pipe:1", "-nostats"));
        List<String> meta = new ArrayList<>();
        add(meta, "-map_metadata", e.keepMeta ? "0" : "-1");
        String[][] tagv = {{"title", e.title}, {"artist", e.artist}, {"album", e.album}, {"date", e.date}, {"genre", e.genre}};
        for (String[] t : tagv) if (t[1] != null && !t[1].trim().isEmpty()) add(meta, "-metadata", t[0] + "=" + t[1].trim());
        if (key.equals("mp3")) add(meta, "-id3v2_version", "3");

        boolean coverCapable = key.equals("mp3") || key.equals("m4a") || key.equals("alac") || key.equals("flac");

        boolean cropped = info.hasVideo && !audioOut && (!CropMath.isFull(e.crop) || e.outW > 0);
        if (cropped && e.fastCopy) notes.add("Fast cut can't crop, so the video was re-encoded.");
        if (audioOut && e.crop != null && info.hasVideo) notes.add("Crop ignored: the output is audio only.");

        // ── fast lossless cut
        if (e.fastCopy && !cropped) {
            if (segs.size() == 1) {
                double s = segs.get(0)[0];
                Double en = segs.get(0)[1];
                if (s > 0) add(a, "-ss", ff(s));
                if (en != null) add(a, "-t", ff(en - s));
                add(a, "-i", src);
                boolean fastCover = audioOut && (key.equals("mp3") || key.equals("m4a") || key.equals("flac"))
                        && info.coverIndex != null && e.keepCover;
                if (fastCover) add(a, "-i", src);
                if (audioOut) {
                    add(a, "-map", "0:a:0");
                    if (fastCover) add(a, "-map", "1:" + info.coverIndex, "-disposition:v:0", "attached_pic");
                } else {
                    add(a, "-map", "0:v?", "-map", "0:a?");
                }
                add(a, "-c", "copy");
                a.addAll(meta);
                if (key.equals("mp4") || key.equals("mov") || key.equals("m4a")) add(a, "-movflags", "+faststart");
                a.add(dst);
                return new Result(a, kept, Collections.singletonList("Fast cut: streams copied, cut points snap to keyframes; other edits ignored."));
            }
            notes.add("Fast cut can't remove a middle section — re-encoding instead.");
        }

        boolean single = segs.size() == 1;
        if (single) {
            double s = segs.get(0)[0];
            Double en = segs.get(0)[1];
            if (s > 0) add(a, "-ss", ff(s));
            if (en != null) add(a, "-t", ff(en - s));
        }
        add(a, "-i", src);
        String cover = audioOut && coverCapable && e.cover != null && !e.cover.isEmpty() && new File(e.cover).isFile() ? e.cover : null;
        Integer keepCoverIn = null;
        if (cover != null) {
            add(a, "-i", cover);
        } else if (audioOut && coverCapable && e.keepCover && info.coverIndex != null) {
            add(a, "-i", src);
            keepCoverIn = 1;
        }

        boolean aOk = info.hasAudio && !key.equals("gif") && !(e.mute && !audioOut);
        boolean vOk = info.hasVideo && !audioOut;
        double fi = Math.max(0, num(e.fadeIn, 0)), fo = Math.max(0, num(e.fadeOut, 0));
        String rot = ROTATE.get(e.rotate);

        List<String> vf = new ArrayList<>();
        if (vOk) {
            if (speed != 1) vf.add("setpts=PTS/" + g(speed));
            if (cropped && !CropMath.isFull(e.crop)) vf.add(CropMath.filter(e.crop));
            if (cropped && e.outW > 0 && !key.equals("gif")) vf.add("scale=" + e.outW + ":" + e.outH + ",setsar=1");
            if (rot != null) vf.add(rot);
            if (!(cropped && e.outW > 0) && !e.vHeight.equals("Original") && !key.equals("gif")) vf.add("scale=-2:" + (int) num(e.vHeight, 720));
            if (!e.vFps.equals("Original") && !key.equals("gif")) vf.add("fps=" + e.vFps);
            if (fi > 0) vf.add("fade=t=in:st=0:d=" + g(fi));
            if (fo > 0 && outDur != null) vf.add(String.format(Locale.US, "fade=t=out:st=%.3f:d=%s", Math.max(0, outDur - fo), g(fo)));
        }
        String vcodec = info.vcodec == null ? "" : info.vcodec.toLowerCase(Locale.ROOT);
        boolean copyVideo = vOk && !key.equals("gif") && vf.isEmpty() && single && segs.get(0)[0] == 0.0
                && segs.get(0)[1] == null && VIDEO_COPY_OK.containsKey(key)
                && (VIDEO_COPY_OK.get(key) == null || VIDEO_COPY_OK.get(key).contains(vcodec));

        List<String> fc = new ArrayList<>();
        String asrc, vsrc;
        if (single) {
            asrc = "[0:a:0]";
            vsrc = "[0:v:0]";
        } else {
            int n = segs.size();
            if (aOk) {
                StringBuilder sb = new StringBuilder("[0:a:0]asplit=" + n);
                for (int i = 0; i < n; i++) sb.append("[ai").append(i).append("]");
                fc.add(sb.toString());
                for (int i = 0; i < n; i++) fc.add("[ai" + i + "]atrim=" + rng(segs.get(i)) + ",asetpts=PTS-STARTPTS[as" + i + "]");
            }
            if (vOk) {
                StringBuilder sb = new StringBuilder("[0:v:0]split=" + n);
                for (int i = 0; i < n; i++) sb.append("[vi").append(i).append("]");
                fc.add(sb.toString());
                for (int i = 0; i < n; i++) fc.add("[vi" + i + "]trim=" + rng(segs.get(i)) + ",setpts=PTS-STARTPTS[vs" + i + "]");
            }
            StringBuilder c = new StringBuilder();
            if (aOk && vOk) {
                for (int i = 0; i < n; i++) c.append("[vs").append(i).append("][as").append(i).append("]");
                c.append("concat=n=").append(n).append(":v=1:a=1[vc][ac]");
            } else if (aOk) {
                for (int i = 0; i < n; i++) c.append("[as").append(i).append("]");
                c.append("concat=n=").append(n).append(":v=0:a=1[ac]");
            } else if (vOk) {
                for (int i = 0; i < n; i++) c.append("[vs").append(i).append("]");
                c.append("concat=n=").append(n).append(":v=1:a=0[vc]");
            }
            if (c.length() > 0) fc.add(c.toString());
            asrc = "[ac]";
            vsrc = "[vc]";
        }

        if (aOk) {
            List<String> af = new ArrayList<>();
            double vol = num(e.volume, 0);
            if (vol != 0) af.add("volume=" + g(vol) + "dB");
            if (e.normalize) af.add("loudnorm=I=-16:TP=-1.5:LRA=11");
            if (speed != 1) af.addAll(atempo(speed));
            if (fi > 0) af.add("afade=t=in:st=0:d=" + g(fi));
            if (fo > 0 && outDur != null) af.add(String.format(Locale.US, "afade=t=out:st=%.3f:d=%s", Math.max(0, outDur - fo), g(fo)));
            fc.add(asrc + (af.isEmpty() ? "anull" : join(af, ",")) + "[aout]");
        }
        if (vOk && !copyVideo) {
            if (key.equals("gif")) {
                List<String> chain = new ArrayList<>(vf);
                chain.add("fps=" + (int) num(e.gifFps, 12));
                chain.add("scale=" + (int) num(e.gifWidth, 480) + ":-1:flags=lanczos");
                chain.add("split[g1][g2]");
                fc.add(vsrc + join(chain, ","));
                fc.add("[g1]palettegen=stats_mode=diff[gp]");
                fc.add("[g2][gp]paletteuse=dither=bayer:bayer_scale=5[vout]");
            } else {
                fc.add(vsrc + (vf.isEmpty() ? "null" : join(vf, ",")) + "[vout]");
            }
        }
        if (fo > 0 && outDur == null) notes.add("Fade-out skipped: the length of the file is unknown.");

        if (!fc.isEmpty()) add(a, "-filter_complex", join(fc, ";"));
        if (vOk) {
            if (copyVideo) {
                add(a, "-map", "0:v:0", "-c:v", "copy");
                notes.add("Video stream copied without re-encoding (nothing changes it).");
            } else add(a, "-map", "[vout]");
        }
        if (aOk) add(a, "-map", "[aout]");
        if (audioOut && coverCapable) {
            if (cover != null) add(a, "-map", "1:0", "-c:v", "mjpeg", "-disposition:v:0", "attached_pic");
            else if (keepCoverIn != null) add(a, "-map", keepCoverIn + ":" + info.coverIndex, "-c:v", "mjpeg", "-disposition:v:0", "attached_pic");
        }

        boolean vbr = e.aBitrate.startsWith("Best");
        String br = e.aBitrate;
        if (aOk) {
            switch (key) {
                case "mp3":
                    a.add("-c:a");
                    a.add("libmp3lame");
                    if (vbr) add(a, "-q:a", "0");
                    else add(a, "-b:a", br);
                    break;
                case "m4a":
                case "aac":
                case "mp4":
                case "mp4-hevc":
                case "mov":
                case "mkv":
                    add(a, "-c:a", "aac", "-b:a", vbr ? "256k" : br);
                    break;
                case "opus":
                case "webm":
                    // Opus allows at most 256k for one channel, so 320k would fail on mono files
                    add(a, "-c:a", "libopus", "-b:a", vbr ? "192k" : br.equals("320k") ? "256k" : br);
                    break;
                case "ogg":
                    add(a, "-c:a", "libvorbis");
                    if (vbr) add(a, "-q:a", "7");
                    else add(a, "-b:a", br);
                    break;
                case "flac":
                    add(a, "-c:a", "flac");
                    break;
                case "alac":
                    add(a, "-c:a", "alac");
                    break;
                case "wav":
                    add(a, "-c:a", "pcm_s16le");
                    break;
                default:
                    break;
            }
            if (!e.aRate.equals("Original")) {
                add(a, "-ar", e.aRate);
            } else if (e.normalize || key.equals("opus") || key.equals("webm")) {
                int sr = info.sampleRate != null && info.sampleRate > 0 ? info.sampleRate : 48000;
                if (key.equals("opus") || key.equals("webm")) {
                    if (!Arrays.asList(8000, 12000, 16000, 24000, 48000).contains(sr)) sr = 48000;
                } else if (key.equals("mp3") && sr > 48000) sr = 48000;
                add(a, "-ar", String.valueOf(sr));
            }
            if (e.aChannels.equals("Stereo")) add(a, "-ac", "2");
            else if (e.aChannels.equals("Mono")) add(a, "-ac", "1");
        }
        if (vOk && !copyVideo) {
            String crf = String.valueOf((int) num(e.crf, 23));
            String preset = e.preset == null || e.preset.isEmpty() ? "veryfast" : e.preset;
            switch (key) {
                case "mp4":
                case "mov":
                case "mkv":
                    add(a, "-c:v", "libx264", "-crf", crf, "-preset", preset, "-pix_fmt", "yuv420p");
                    break;
                case "mp4-hevc":
                    add(a, "-c:v", "libx265", "-crf", crf, "-preset", preset, "-pix_fmt", "yuv420p", "-tag:v", "hvc1");
                    break;
                case "webm":
                    add(a, "-c:v", "libvpx-vp9", "-crf", crf, "-b:v", "0", "-row-mt", "1", "-deadline", "good", "-cpu-used", "4");
                    break;
                case "gif":
                    add(a, "-loop", "0");
                    break;
                default:
                    break;
            }
        }
        if (Arrays.asList("mp4", "mp4-hevc", "mov", "m4a", "alac").contains(key)) add(a, "-movflags", "+faststart");
        a.addAll(meta);
        a.add(dst);
        return new Result(a, outDur, notes);
    }

    /** Final picture size {w, h}, or null when the output has no picture. */
    static int[] outSize(EditOpts e, String src, MediaInfo info) {
        String key = resolveKey(e, src, info);
        if (!info.hasVideo || info.width == null || info.height == null || AUDIO_KEYS.contains(key)) return null;
        boolean crop = !CropMath.isFull(e.crop), gif = key.equals("gif");
        double w = crop ? CropMath.px(info.dispW(), e.crop[2]) : info.dispW(), h = crop ? CropMath.px(info.dispH(), e.crop[3]) : info.dispH();
        boolean exact = e.outW > 0 && !gif;
        if (exact) {
            w = e.outW;
            h = e.outH;
        }
        if (e.rotate.startsWith("90")) {
            double t = w;
            w = h;
            h = t;
        }
        if (gif) {
            double gw = (int) num(e.gifWidth, 480);
            return new int[]{(int) gw, (int) Math.round(h * gw / w)};
        }
        if (!exact && !e.vHeight.equals("Original")) {
            double nh = (int) num(e.vHeight, 720);
            w = 2 * Math.round(w * nh / h / 2);
            h = nh;
        }
        return new int[]{(int) w, (int) h};
    }

    private static String rng(Double[] s) {
        return "start=" + ff(s[0]) + (s[1] != null ? ":end=" + ff(s[1]) : "");
    }

    // ───────────────────────────────────────────── running FFmpeg on the device
    static File ffmpeg(Context c) {
        return new File(c.getApplicationInfo().nativeLibraryDir, "libffmpeg.so");
    }

    static File ffprobe(Context c) {
        return new File(c.getApplicationInfo().nativeLibraryDir, "libffprobe.so");
    }

    private static ProcessBuilder pb(Context c, List<String> cmd) {
        ProcessBuilder p = new ProcessBuilder(cmd);
        File base = new File(c.getNoBackupFilesDir(), "youtubedl-android/packages");
        Map<String, String> env = p.environment();
        env.put("LD_LIBRARY_PATH", base.getAbsolutePath() + "/python/usr/lib:" + base.getAbsolutePath() + "/ffmpeg/usr/lib");
        env.put("TMPDIR", c.getCacheDir().getAbsolutePath());
        env.put("HOME", c.getFilesDir().getAbsolutePath());
        p.redirectErrorStream(true);
        return p;
    }

    static MediaInfo probe(Context c, String path) throws Exception {
        List<String> cmd = new ArrayList<>(Arrays.asList(ffprobe(c).getAbsolutePath(), "-v", "error", "-print_format", "json",
                "-show_format", "-show_streams", path));
        Process p = pb(c, cmd).start();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
        }
        p.waitFor();
        String out = sb.toString();
        int brace = out.indexOf('{');
        if (brace < 0) throw new Exception(out.trim().isEmpty() ? "ffprobe could not read the file" : out.trim());
        JSONObject d = new JSONObject(out.substring(brace));
        MediaInfo info = new MediaInfo();
        JSONObject fmt = d.optJSONObject("format");
        if (fmt != null) {
            info.duration = optD(fmt, "duration");
            JSONObject tags = fmt.optJSONObject("tags");
            if (tags != null) for (java.util.Iterator<String> it = tags.keys(); it.hasNext(); ) {
                String k = it.next();
                info.tags.put(k.toLowerCase(Locale.ROOT), tags.optString(k));
            }
        }
        JSONArray st = d.optJSONArray("streams");
        if (st != null) for (int i = 0; i < st.length(); i++) {
            JSONObject s = st.getJSONObject(i);
            String ct = s.optString("codec_type");
            if (ct.equals("audio") && !info.hasAudio) {
                info.hasAudio = true;
                info.acodec = s.optString("codec_name");
                int sr = s.optInt("sample_rate", 0);
                info.sampleRate = sr > 0 ? sr : null;
                JSONObject tags = s.optJSONObject("tags");
                if (tags != null) for (java.util.Iterator<String> it = tags.keys(); it.hasNext(); ) {
                    String k = it.next();
                    if (!info.tags.containsKey(k.toLowerCase(Locale.ROOT))) info.tags.put(k.toLowerCase(Locale.ROOT), tags.optString(k));
                }
                if (info.duration == null) info.duration = optD(s, "duration");
            } else if (ct.equals("video")) {
                JSONObject disp = s.optJSONObject("disposition");
                if (disp != null && disp.optInt("attached_pic", 0) == 1) {
                    if (info.coverIndex == null) info.coverIndex = s.optInt("index");
                } else if (!info.hasVideo) {
                    info.hasVideo = true;
                    info.vcodec = s.optString("codec_name");
                    info.width = s.has("width") ? s.optInt("width") : null;
                    info.height = s.has("height") ? s.optInt("height") : null;
                    double turn = s.optJSONObject("tags") == null ? 0 : s.optJSONObject("tags").optDouble("rotate", 0);
                    JSONArray side = s.optJSONArray("side_data_list");
                    if (side != null) for (int k = 0; k < side.length(); k++) {
                        JSONObject sd = side.optJSONObject(k);
                        if (sd != null && sd.has("rotation")) turn = sd.optDouble("rotation", 0);
                    }
                    info.turned = Math.abs(Math.round(turn)) % 180 == 90;
                    if (info.duration == null) info.duration = optD(s, "duration");
                }
            }
        }
        return info;
    }

    private static Double optD(JSONObject o, String k) {
        try {
            String v = o.optString(k, "");
            return v.isEmpty() ? null : Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static final Map<Object, Process> RUNNING = Collections.synchronizedMap(new HashMap<>());
    private static final java.util.concurrent.atomic.AtomicInteger BUSY = new java.util.concurrent.atomic.AtomicInteger();

    static volatile String status = "";
    static volatile double statusPct = 0;

    static boolean busy() {
        return BUSY.get() > 0;
    }

    /** Runs FFmpeg; reports progress 0..100; returns null on success or the error text. */
    static String run(Context c, Object tag, List<String> args, Double outDur, DoubleConsumer progress) {
        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpeg(c).getAbsolutePath());
        cmd.addAll(args);
        ArrayDeque<String> errs = new ArrayDeque<>();
        BUSY.incrementAndGet();
        try {
            Process p = pb(c, cmd).start();
            RUNNING.put(tag, p);
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String l;
                while ((l = r.readLine()) != null) {
                    l = l.trim();
                    if (l.isEmpty()) continue;
                    if (l.startsWith("out_time_us=") || l.startsWith("out_time_ms=")) {
                        double us = num(l.substring(l.indexOf('=') + 1), -1);
                        if (us >= 0 && outDur != null && outDur > 0) progress.accept(Math.min(99.9, us / 1e6 / outDur * 100));
                    } else if (l.contains("=") && !l.substring(0, l.indexOf('=')).contains(" ")) {
                        // other -progress keys
                    } else {
                        errs.add(l);
                        if (errs.size() > 12) errs.removeFirst();
                    }
                }
            }
            int code = p.waitFor();
            if (code == 0) return null;
            return errs.isEmpty() ? "FFmpeg exited with code " + code : errs.peekLast();
        } catch (Exception ex) {
            return ex.getMessage() == null ? ex.toString() : ex.getMessage();
        } finally {
            RUNNING.remove(tag);
            BUSY.decrementAndGet();
        }
    }

    /** Runs FFmpeg quietly and returns what it wrote to stdout (images, raw data). */
    static byte[] capture(Context c, List<String> args) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpeg(c).getAbsolutePath());
        cmd.add("-v");
        cmd.add("quiet");
        cmd.addAll(args);
        ProcessBuilder b = pb(c, cmd);
        b.redirectErrorStream(false);
        Process p = b.start();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.io.InputStream in = p.getInputStream()) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        p.waitFor();
        return out.toByteArray();
    }

    /** Waveform peaks (0..1), drawn by FFmpeg at full resolution then read column by column. */
    static float[] peaks(Context c, String path, int width) throws Exception {
        int h = 100;
        byte[] d = capture(c, Arrays.asList("-i", path, "-filter_complex",
                "[0:a:0]aformat=channel_layouts=mono,showwavespic=s=" + width + "x" + h + ":colors=white",
                "-frames:v", "1", "-f", "rawvideo", "-pix_fmt", "gray", "-"));
        if (d.length < width * h) return new float[0];
        float[] p = new float[width];
        float top = 0;
        int mid = h / 2;
        for (int x = 0; x < width; x++) {
            int best = 0;
            for (int y = 0; y < h; y++) if ((d[y * width + x] & 0xFF) > 40) best = Math.max(best, Math.abs(y - mid));
            p[x] = best / (float) mid;
            top = Math.max(top, p[x]);
        }
        if (top > 0) for (int x = 0; x < width; x++) p[x] = (float) Math.min(1.0, Math.pow(p[x] / top, 0.7));
        return p;
    }

    /** One video frame as PNG bytes (scaled to the given height). */
    static byte[] frame(Context c, String path, double t, int height) throws Exception {
        return capture(c, Arrays.asList("-ss", ff(Math.max(0, t)), "-i", path, "-frames:v", "1",
                "-vf", "scale=-2:" + height, "-f", "image2pipe", "-vcodec", "png", "-"));
    }

    /** Keeps the background service alive while something else in the editor works. */
    static void hold(boolean on) {
        if (on) BUSY.incrementAndGet();
        else BUSY.decrementAndGet();
    }

    static void cancel(Object tag) {
        Process p = RUNNING.get(tag);
        if (p == null) return;
        if (android.os.Build.VERSION.SDK_INT >= 26) p.destroyForcibly();      // a polite stop would first finish the frames in progress
        else p.destroy();
    }
}
