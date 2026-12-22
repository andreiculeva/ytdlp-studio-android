package com.ytdlpstudio;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns {@link Opts} into yt-dlp command-line arguments (port of the desktop build_args). */
final class ArgsBuilder {
    static final String PROGRESS_TEMPLATE =
            "download:[[P]]%(progress.downloaded_bytes)s|%(progress.total_bytes)s|%(progress.total_bytes_estimate)s|"
                    + "%(progress.speed)s|%(progress.eta)s|%(progress.fragment_index)s|%(progress.fragment_count)s|%(info.thumbnail)s|%(info.title)s";

    private ArgsBuilder() {
    }

    private static void add(List<String> l, String... s) {
        Collections.addAll(l, s);
    }

    static String quote(String s) {
        if (s.matches("[A-Za-z0-9_@%+=:,./-]+")) return s;
        return "'" + s.replace("'", "'\"'\"'") + "'";
    }

    static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(quote(s));
        }
        return sb.toString();
    }

    /** Minimal shell-like splitter supporting "double" and 'single' quotes. */
    static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        StringBuilder cur = new StringBuilder();
        char q = 0;
        boolean has = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (q != 0) {
                if (c == q) q = 0;
                else cur.append(c);
            } else if (c == '"' || c == '\'') {
                q = c;
                has = true;
            } else if (Character.isWhitespace(c)) {
                if (cur.length() > 0 || has) {
                    out.add(cur.toString());
                    cur.setLength(0);
                    has = false;
                }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0 || has) out.add(cur.toString());
        return out;
    }

    static String joinComma(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        return sb.toString();
    }

    static Integer height(String q) {
        Matcher m = Pattern.compile("^(\\d+)p").matcher(q == null ? "" : q);
        return m.find() ? Integer.parseInt(m.group(1)) : null;
    }

    static List<String> network(Opts o) {
        List<String> a = new ArrayList<>();
        if (o.fragThreads > 1) add(a, "-N", String.valueOf(o.fragThreads));
        if (!o.rateLimit.trim().isEmpty()) add(a, "-r", o.rateLimit.trim());
        add(a, "-R", String.valueOf(o.retries), "--fragment-retries", String.valueOf(o.retries));
        if (o.sleep > 0) add(a, "--sleep-interval", String.valueOf(o.sleep));
        if (!o.proxy.trim().isEmpty()) add(a, "--proxy", o.proxy.trim());
        if (!o.cookiesPath.trim().isEmpty() && new File(o.cookiesPath).exists()) add(a, "--cookies", o.cookiesPath);
        if (!o.userAgent.trim().isEmpty()) add(a, "--add-headers", "User-Agent:" + o.userAgent.trim());
        if (o.noCheckCert) a.add("--no-check-certificates");
        return a;
    }

    static List<String> recodeArgs(Opts o) {
        List<String> a = new ArrayList<>();
        String vc = o.reVcodec.trim().isEmpty() ? "libx264" : o.reVcodec.trim();
        String crf = String.valueOf(o.reCrf);
        String preset = o.rePreset;
        add(a, "-c:v", vc);
        if (vc.equals("libx264") || vc.equals("libx265")) {
            add(a, "-crf", crf, "-preset", preset);
        } else if (vc.endsWith("_mediacodec")) {
            // Hardware encoders take a bitrate, not a CRF. Map CRF 18..35 to ~16..2 Mbit/s.
            int mbit = Math.max(2, Math.min(20, 16 - (o.reCrf - 18)));
            add(a, "-b:v", mbit + "M");
        } else if (vc.equals("libvpx-vp9")) {
            add(a, "-crf", crf, "-b:v", "0", "-row-mt", "1", "-deadline", "good", "-cpu-used", "4");
        } else if (vc.equals("libaom-av1")) {
            add(a, "-crf", crf, "-b:v", "0", "-cpu-used", "6", "-row-mt", "1");
        } else if (vc.equals("libsvtav1")) {
            add(a, "-crf", crf, "-preset", "10");
        }
        if (!o.container.equals("gif")) {
            add(a, "-c:a", o.reAcodec);
            if (Arrays.asList("aac", "libopus", "libmp3lame").contains(o.reAcodec)) add(a, "-b:a", o.reAbitrate);
        }
        if (o.container.equals("mp4") || o.container.equals("mov")) add(a, "-movflags", "+faststart");
        a.addAll(split(o.reExtra));
        return a;
    }

    /**
     * @param workDir   folder yt-dlp writes into (per job)
     * @param printFile file that receives the final output path(s); null for previews
     * @param archive   download-archive file, used only if enabled
     */
    static List<String> build(Opts o, File workDir, File printFile, File archive, boolean preview) {
        List<String> a = new ArrayList<>();
        if (!preview) add(a, "--newline", "--encoding", "utf-8", "--progress-template", PROGRESS_TEMPLATE);

        String ov = o.formatOverride == null ? "" : o.formatOverride.trim();
        boolean audio = o.mode.equals("audio");
        boolean video = o.mode.equals("video") || o.mode.equals("videoonly");
        String finalExt = null;

        if (audio) {
            boolean best = o.audioFormat.equals("best");
            add(a, "-f", ov.isEmpty() ? "ba/b" : ov, "-x", "--audio-format", best ? "best" : o.audioFormat,
                    "--audio-quality", o.audioQuality);
            if (!best) {
                finalExt = o.audioFormat.equals("vorbis") ? "ogg" : o.audioFormat.equals("alac") ? "m4a" : o.audioFormat;
                List<String> pp = new ArrayList<>();
                if (!o.sampleRate.equals("Original")) add(pp, "-ar", o.sampleRate);
                if (o.channels.equals("Stereo")) add(pp, "-ac", "2");
                else if (o.channels.equals("Mono")) add(pp, "-ac", "1");
                if (o.normalize) add(pp, "-af", "loudnorm=I=-16:TP=-1.5:LRA=11");
                if (!pp.isEmpty()) add(a, "--postprocessor-args", "ExtractAudio:" + join(pp));
            }
        } else if (video) {
            if (!ov.isEmpty()) {
                add(a, "-f", ov);
            } else {
                add(a, "-f", o.mode.equals("video") ? "bv*+ba/b" : "bv/b");
                List<String> sort = new ArrayList<>();
                Integer h = height(o.quality);
                if (h != null) sort.add("res:" + h);
                if (!o.fps.equals("Any")) sort.add("fps:" + o.fps);
                if (!o.vcodec.equals("Any")) {
                    sort.add("vcodec:" + o.vcodec);
                    if (o.vcodec.equals("h264")) sort.add("acodec:aac");
                }
                if (!sort.isEmpty()) add(a, "-S", joinComma(sort));
            }
            if (o.mode.equals("video")) {
                add(a, "--merge-output-format", o.merge);
                finalExt = o.merge;
            }
            if (!o.container.equals("Auto")) {
                finalExt = o.container;
                if (o.recode || o.container.equals("gif")) {
                    add(a, "--recode-video", o.container, "--postprocessor-args", "VideoConvertor:" + join(recodeArgs(o)));
                } else {
                    add(a, "--remux-video", o.container);
                }
            }
        } else {
            String f = !ov.isEmpty() ? ov : (o.customFormat.trim().isEmpty() ? "bv*+ba/b" : o.customFormat.trim());
            add(a, "-f", f, "--merge-output-format", o.merge);
            finalExt = o.merge;
        }

        // ── metadata / embedding
        if (o.embedMeta) a.add("--embed-metadata");
        if (o.embedChapters) a.add("--embed-chapters");
        boolean thumbOk = !Arrays.asList("wav", "aac", "webm", "avi", "gif").contains(finalExt == null ? "" : finalExt)
                && !(video && finalExt == null);
        if (o.embedThumb && thumbOk) a.add("--embed-thumbnail");
        if (o.writeThumb) add(a, "--write-thumbnail", "--convert-thumbnails", "jpg");
        if (o.writeDesc) a.add("--write-description");
        if (o.writeInfo) a.add("--write-info-json");

        // ── subtitles
        boolean embedSubs = o.embedSubs && !audio;
        if (o.writeSubs || o.autoSubs || embedSubs) {
            if (o.writeSubs || (embedSubs && !o.autoSubs)) a.add("--write-subs");
            if (o.autoSubs) a.add("--write-auto-subs");
            add(a, "--sub-langs", o.subLangs.trim().isEmpty() ? "en.*" : o.subLangs.trim());
            String sf = o.subFormat;
            if (embedSubs && sf.equals("lrc")) sf = "srt";
            if (!sf.equals("original")) add(a, "--convert-subs", sf);
            if (embedSubs) a.add("--embed-subs");
        }

        // ── sponsorblock / chapters / clip
        String cats = o.sbCats.trim().isEmpty() ? "sponsor" : o.sbCats.trim();
        if (o.sponsor.equals("Mark")) add(a, "--sponsorblock-mark", cats);
        else if (o.sponsor.equals("Remove")) add(a, "--sponsorblock-remove", cats);
        if (o.splitChapters) a.add("--split-chapters");
        if (o.section) {
            String st = o.secStart.trim().isEmpty() ? "0" : o.secStart.trim();
            String en = o.secEnd.trim().isEmpty() ? "inf" : o.secEnd.trim();
            add(a, "--download-sections", "*" + st + "-" + en);
            if (o.forceKeyframes) a.add("--force-keyframes-at-cuts");
        }

        // ── output
        add(a, "-P", workDir.getAbsolutePath(), "-o", o.template.trim().isEmpty() ? "%(title)s.%(ext)s" : o.template.trim());
        a.add("--windows-filenames");          // Android shared storage rejects : ? * " < > | in names
        a.add(o.playlist ? "--yes-playlist" : "--no-playlist");
        if (!o.playlistItems.trim().isEmpty()) add(a, "-I", o.playlistItems.trim());
        if (o.ignoreErrors) a.add("-i");
        if (o.restrict) a.add("--restrict-filenames");
        if (o.useArchive && archive != null) add(a, "--download-archive", archive.getAbsolutePath());
        if (o.noMtime) a.add("--no-mtime");

        a.addAll(network(o));
        a.addAll(split(o.extraArgs));
        if (printFile != null)
            add(a, "--print-to-file", "after_move:%(filepath)s", printFile.getAbsolutePath().replace("%", "%%"));
        a.add("--");
        return a;
    }

    static String preview(Opts o, File workDir, String url) {
        List<String> l = new ArrayList<>();
        l.add("yt-dlp");
        l.addAll(build(o, workDir, null, null, true));
        l.add(url);
        return join(l);
    }
}
