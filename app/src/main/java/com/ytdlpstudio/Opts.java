package com.ytdlpstudio;

import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** All download options. Mirrors the desktop app's settings. Serialised to JSON via reflection. */
public final class Opts implements Cloneable {
    // ── format
    public String mode = "video";            // video | audio | videoonly | custom
    public String quality = "Best";          // Best | 2160p | 1440p | 1080p | 720p | 480p | 360p | 240p | 144p
    public String vcodec = "Any";            // Any | h264 | h265 | vp9 | av01
    public String fps = "Any";
    public String merge = "mp4";             // mp4 | mkv | webm | mov
    public String customFormat = "bv*+ba/b";
    public String audioFormat = "mp3";       // mp3 m4a aac opus vorbis flac alac wav best
    public String audioQuality = "0";        // 0 (VBR best) | 320K | 256K | 192K | 160K | 128K | 96K | 7
    public String sampleRate = "Original";
    public String channels = "Original";     // Original | Stereo | Mono
    public boolean normalize = false;
    // ── conversion
    public String container = "Auto";        // Auto | mp4 | mkv | webm | mov | avi | gif
    public boolean recode = false;           // false = remux (lossless), true = re-encode
    public String reVcodec = "libx264";
    public int reCrf = 23;
    public String rePreset = "veryfast";
    public String reAcodec = "aac";
    public String reAbitrate = "192k";
    public String reExtra = "";
    // ── extras
    public boolean embedThumb = true;
    public boolean embedMeta = true;
    public boolean embedChapters = true;
    public boolean writeThumb = false;
    public boolean writeDesc = false;
    public boolean writeInfo = false;
    public boolean writeSubs = false;
    public boolean autoSubs = false;
    public boolean embedSubs = false;
    public String subLangs = "en.*";
    public String subFormat = "srt";
    public String sponsor = "Off";           // Off | Mark | Remove
    public String sbCats = "sponsor,selfpromo,interaction";
    public boolean splitChapters = false;
    public boolean section = false;
    public String secStart = "00:00:00";
    public String secEnd = "00:01:00";
    public boolean forceKeyframes = false;
    // ── output
    public String template = "%(title)s.%(ext)s";
    public boolean playlist = true;
    public String playlistItems = "";
    public boolean ignoreErrors = true;
    public boolean restrict = false;
    public boolean useArchive = false;
    public boolean noMtime = true;
    // ── network
    public int fragThreads = 4;
    public String rateLimit = "";
    public int retries = 10;
    public int sleep = 0;
    public String proxy = "";
    public String userAgent = "";
    public String cookiesPath = "";
    public boolean noCheckCert = false;
    public String extraArgs = "";
    // ── per-job only
    public String formatOverride = "";

    public Opts copy() {
        try {
            return (Opts) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeException(e);
        }
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        for (Field f : Opts.class.getFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            try {
                o.put(f.getName(), f.get(this));
            } catch (IllegalAccessException | JSONException ignored) {
            }
        }
        return o;
    }

    public static Opts fromJson(JSONObject j) {
        Opts o = new Opts();
        if (j == null) return o;
        for (Field f : Opts.class.getFields()) {
            if (Modifier.isStatic(f.getModifiers()) || !j.has(f.getName())) continue;
            try {
                Class<?> t = f.getType();
                if (t == String.class) f.set(o, j.getString(f.getName()));
                else if (t == boolean.class) f.setBoolean(o, j.getBoolean(f.getName()));
                else if (t == int.class) f.setInt(o, j.getInt(f.getName()));
            } catch (Exception ignored) {
            }
        }
        return o;
    }

    /** Short human summary, e.g. "MP4, 1080p" or "MP3, 320 kbps". */
    public String summary() {
        StringBuilder sb = new StringBuilder();
        switch (mode) {
            case "audio": {
                String af = audioFormat.toUpperCase();
                if (af.equals("BEST")) sb.append("Original audio");
                else {
                    sb.append(af);
                    if (af.equals("FLAC") || af.equals("ALAC") || af.equals("WAV")) sb.append(" lossless");
                    else sb.append(", ").append(audioQuality.equals("0") ? "best quality" : audioQuality.equals("7") ? "small file" : audioQuality.replace("K", " kbps"));
                }
                break;
            }
            case "video":
            case "videoonly": {
                String c = container.equals("Auto") ? (mode.equals("video") ? merge.toUpperCase() : "Video") : container.toUpperCase();
                sb.append(c).append(", ").append(quality.equals("Best") ? "best quality" : quality);
                if (mode.equals("videoonly")) sb.append(", no sound");
                if (!container.equals("Auto") && (recode || container.equals("gif")))
                    sb.append(", ").append(reVcodec.replace("lib", ""));
                break;
            }
            default:
                sb.append("Custom");
        }
        if (formatOverride != null && !formatOverride.isEmpty()) sb.append(", format ").append(formatOverride);
        if (section) sb.append(", clip");
        return sb.toString();
    }
}
