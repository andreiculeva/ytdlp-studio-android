package com.ytdlpstudio;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.view.Surface;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/** Turns a project into a file, frame by frame, with the phone's video encoder. */
final class Exporter {
    static final String[] FORMATS = {"mp4", "hevc", "mov", "mkv", "webm", "gif", "mp3", "m4a", "wav", "flac", "opus"};
    static final String[] FORMAT_NAMES = {"MP4", "MP4, smaller (H.265)", "MOV", "MKV", "WebM", "Animated GIF", "MP3, sound only", "M4A, sound only", "WAV, sound only", "FLAC, sound only", "Opus, sound only"};

    static final class Settings {
        String format = "mp4";
        /** Shorter side in pixels. */
        int size = 1080, fps = 30;
        /** 0 small file, 1 balanced, 2 high, 3 own bitrate. */
        int quality = 1;
        int kbps = 12000;
        /** Sound-only files: kilobits per second. */
        int sound = 256;
        /** GIFs: colours, and whether to play over and over. */
        int colors = 256;
        boolean loop = true;

        boolean soundOnly() {
            return MainActivity.indexOf(FORMATS, format) >= 6;
        }

        String ext() {
            return format.equals("hevc") ? "mp4" : format;
        }

        int bitrate(int w, int h) {
            if (quality == 3) return kbps * 1000;
            double bpp = quality == 0 ? .055 : quality == 1 ? .1 : .17;
            double b = Math.pow(w * (double) h, .92) * 5.7 * Math.pow(fps / 30.0, .75) * 30 * bpp * (format.equals("hevc") ? .62 : format.equals("webm") ? .7 : 1);
            return (int) Math.max(500_000, Math.min(120_000_000, b));
        }

        /** Rough size of the result in bytes. */
        long guess(Project p) {
            double s = p.total() / 1e6;
            if (format.equals("wav")) return (long) (s * 192_000);
            if (format.equals("flac")) return (long) (s * 105_000);
            if (soundOnly()) return (long) (s * sound * 125);
            int[] z = p.size(size);
            if (format.equals("gif")) return (long) (s * z[0] * z[1] * fps * (colors > 128 ? .3 : colors > 64 ? .24 : .17));
            return (long) (s * (bitrate(z[0], z[1]) + 192_000) / 8);
        }
    }

    static final class Stopped extends IOException {
        Stopped() {
            super("Stopped");
        }
    }

    private final Context c;
    private final Project p;
    private final Settings s;
    private final DoubleConsumer progress;
    private final BooleanSupplier stop;

    Exporter(Context c, Project p, Settings s, DoubleConsumer progress, BooleanSupplier stop) {
        this.c = c.getApplicationContext();
        this.p = p.copy();
        this.s = s;
        this.progress = progress;
        this.stop = stop;
    }

    /** Whether this phone can make videos of this kind at a useful size. */
    static boolean canEncode(String mime) {
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos())
            if (i.isEncoder()) for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(mime)) try {
                if (i.getCapabilitiesForType(t).getVideoCapabilities().isSizeSupported(1280, 720)) return true;
            } catch (RuntimeException ignored) {
                // look at the next one
            }
        return false;
    }

    /** Runs to the end or throws. Slow; call it on its own thread. */
    void run(File out) throws Exception {
        if (p.total() < 50_000) throw new IOException("There is nothing to export yet");
        File tmp = new File(out.getParentFile(), "part-" + p.id + ".mp4");
        try {
            if (s.soundOnly()) {
                File wav = s.format.equals("wav") ? out : new File(out.getParentFile(), "part-" + p.id + ".wav");
                tmp = s.format.equals("wav") ? tmp : wav;
                wav(wav, s.format.equals("wav") ? 1 : .8);
                if (!s.format.equals("wav")) ffmpeg(wav, out, .8, s.format.equals("mp3") ? Arrays.asList("-c:a", "libmp3lame", "-b:a", s.sound + "k") : s.format.equals("flac") ? Arrays.asList("-c:a", "flac")
                        : s.format.equals("opus") ? Arrays.asList("-c:a", "libopus", "-b:a", Math.min(320, s.sound) + "k") : Arrays.asList("-c:a", "aac", "-b:a", s.sound + "k", "-movflags", "+faststart"));
                return;
            }
            if (s.format.equals("mp4") || s.format.equals("hevc")) {
                video(out, 1, 1);
                return;
            }
            boolean re = s.format.equals("webm") || s.format.equals("gif");
            video(tmp, re ? .5 : .95, re ? 2.2 : 1);
            List<String> a;
            switch (s.format) {
                case "webm": {
                    int[] z = p.size(s.size);
                    a = Arrays.asList("-c:v", "libvpx-vp9", "-b:v", String.valueOf(s.bitrate(z[0], z[1])), "-deadline", "realtime", "-cpu-used", "6", "-row-mt", "1", "-c:a", "libopus", "-b:a", "160k");
                    break;
                }
                case "gif": a = Arrays.asList("-an", "-filter_complex", "split[a][b];[a]palettegen=max_colors=" + s.colors + ":stats_mode=diff[p];[b][p]paletteuse=dither=bayer:bayer_scale=4:diff_mode=rectangle", "-loop", s.loop ? "0" : "-1"); break;
                default: a = Arrays.asList("-c", "copy");
            }
            ffmpeg(tmp, out, re ? .5 : .95, a);
        } finally {
            if (!tmp.equals(out)) Storage.deleteTree(tmp);
        }
    }

    private void ffmpeg(File in, File out, double from, List<String> how) throws IOException {
        List<String> a = new ArrayList<>(Arrays.asList("-y", "-hide_banner", "-loglevel", "error", "-progress", "pipe:1", "-nostats", "-i", in.getAbsolutePath()));
        a.addAll(how);
        a.add(out.getAbsolutePath());
        Object tag = new Object();
        Thread watch = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                if (stop.getAsBoolean()) EditEngine.cancel(tag);
                try {
                    Thread.sleep(150);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        watch.start();
        String err = EditEngine.run(c, tag, a, p.total() / 1e6, x -> progress.accept(from + (1 - from) * x / 100));
        watch.interrupt();
        if (stop.getAsBoolean()) throw new Stopped();
        if (err != null) throw new IOException(err);
    }

    private void wav(File f, double share) throws IOException {
        long total = Pcm.frames(p.total());
        Mixer m = new Mixer(AudioReader::openOrNull);
        m.set(p);
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(f), 1 << 16)) {
            ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            int bytes = (int) Math.min(Integer.MAX_VALUE - 100, total * 4);
            h.put("RIFF".getBytes()).putInt(36 + bytes).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 2).putInt(Pcm.RATE).putInt(Pcm.RATE * 4)
                    .putShort((short) 4).putShort((short) 16).put("data".getBytes()).putInt(bytes);
            os.write(h.array());
            float[] b = new float[2048];
            byte[] o = new byte[4096];
            for (long at = 0; at < total; at += 1024) {
                if (stop.getAsBoolean()) throw new Stopped();
                int n = (int) Math.min(1024, total - at);
                m.mix(at, b, n);
                for (int i = 0; i < n * 2; i++) {
                    int v = Math.round(b[i] * 32767);
                    o[i * 2] = (byte) v;
                    o[i * 2 + 1] = (byte) (v >> 8);
                }
                os.write(o, 0, n * 4);
                if (at % (1024 * 64) == 0) progress.accept(share * at / total);
            }
        } finally {
            m.close();
        }
    }

    // ───────────────────────────────────────────── video
    private MediaCodec encoder(String mime, int[] z, int fps, int bitrate) throws IOException {
        MediaFormat f = MediaFormat.createVideoFormat(mime, z[0], z[1]);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        if (VideoSource.api(24)) {
            f.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709);
            f.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED);
            f.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
        }
        Exception last = null;
        List<MediaCodecInfo> l = new ArrayList<>();
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos())
            if (i.isEncoder()) for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(mime)) l.add(i);
        int[] ask = z.clone();
        for (int pass = 0; pass < 4; pass++) for (MediaCodecInfo i : l) {
            MediaCodecInfo.VideoCapabilities v = i.getCapabilitiesForType(mime).getVideoCapabilities();
            if (pass >= 2) {                                      // some encoders only take sizes in steps of 8 or 16
                int s = pass == 2 ? 8 : 16;
                z[0] = Math.max(s, Math.round(ask[0] / (float) s) * s);
                z[1] = Math.max(s, Math.round(ask[1] / (float) s) * s);
                f.setInteger(MediaFormat.KEY_WIDTH, z[0]);
                f.setInteger(MediaFormat.KEY_HEIGHT, z[1]);
            }
            if (pass == 0 && !v.areSizeAndRateSupported(z[0], z[1], fps)) continue;
            if (pass >= 1 && !v.isSizeSupported(z[0], z[1])) continue;
            f.setInteger(MediaFormat.KEY_BIT_RATE, v.getBitrateRange().clamp(bitrate));
            MediaCodec m = null;
            try {
                m = MediaCodec.createByCodecName(i.getName());
                m.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                return m;
            } catch (Exception e) {
                last = e;
                if (m != null) m.release();
            }
        }
        throw new IOException("This phone can't make a " + ask[0] + " × " + ask[1] + " video at " + fps + " frames per second. Choose a smaller size." + (last == null ? "" : " (" + last.getMessage() + ")"));
    }

    private static final class Sample {
        boolean video;
        ByteBuffer data;
        MediaCodec.BufferInfo info;
    }

    /** Joins the encoders' output into one file; holds samples back until both tracks are known. */
    private static final class Out {
        final MediaMuxer mux;
        final boolean sound;
        final List<Sample> early = new ArrayList<>();
        int v = -1, a = -1;
        boolean started;

        Out(File f, boolean sound) throws IOException {
            mux = new MediaMuxer(f.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            this.sound = sound;
        }

        void format(boolean video, MediaFormat f) {
            if (video) v = mux.addTrack(f);
            else a = mux.addTrack(f);
            if (v < 0 || sound && a < 0) return;
            mux.start();
            started = true;
            for (Sample s : early) mux.writeSampleData(s.video ? v : a, s.data, s.info);
            early.clear();
        }

        void write(boolean video, ByteBuffer d, MediaCodec.BufferInfo i) {
            if (started) {
                mux.writeSampleData(video ? v : a, d, i);
                return;
            }
            Sample s = new Sample();
            s.video = video;
            s.data = ByteBuffer.allocateDirect(i.size);
            d.position(i.offset).limit(i.offset + i.size);
            s.data.put(d).flip();
            s.info = new MediaCodec.BufferInfo();
            s.info.set(0, i.size, i.presentationTimeUs, i.flags);
            early.add(s);
        }
    }

    private void video(File f, double share, double extra) throws Exception {
        int[] z = p.size(s.size);
        int fps = s.fps;
        long frames = Math.max(1, p.total() * fps / 1_000_000);
        Mixer mix = new Mixer(AudioReader::openOrNull);
        mix.set(p);
        boolean sound = !mix.empty() && !s.format.equals("gif");
        MediaCodec ve = null, ae = null;
        Surface in = null;
        Gl.Egl egl = null;
        Compositor comp = null;
        Out out = null;
        boolean ok = false;
        try {
            ve = encoder(s.format.equals("hevc") ? "video/hevc" : "video/avc", z, fps, (int) Math.min(150_000_000, s.bitrate(z[0], z[1]) * extra));
            in = ve.createInputSurface();
            ve.start();
            if (sound) {
                MediaFormat af = MediaFormat.createAudioFormat("audio/mp4a-latm", Pcm.RATE, 2);
                af.setInteger(MediaFormat.KEY_BIT_RATE, 192_000);
                af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
                af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
                ae = MediaCodec.createEncoderByType("audio/mp4a-latm");
                ae.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                ae.start();
            }
            egl = new Gl.Egl(true);
            egl.use(in);
            if (!egl.attached()) throw new IOException("The phone's video encoder didn't start");
            comp = new Compositor(c);
            comp.set(p);
            out = new Out(f, sound);
            long audio = 0, audioEnd = Pcm.frames(p.total());
            float[] pcm = new float[2048];
            int again = 5;                                          // a slow start gets a second chance
            for (long i = 0; i < frames; i++) {
                if (stop.getAsBoolean()) throw new Stopped();
                long t = i * 1_000_000 / fps;
                if (!comp.draw(t, z[0], z[1], 6000, true, stop) && again-- > 0) comp.draw(t, z[0], z[1], 6000, true, stop);
                comp.show(z[0], z[1]);
                egl.time(i * 1_000_000_000L / fps);
                egl.swap();
                drain(ve, true, out, false);
                while (sound && audio < audioEnd && audio < Pcm.frames(t + 150_000)) {
                    int n = (int) Math.min(1024, audioEnd - audio);
                    if (!feed(ae, mix, pcm, audio, n)) {
                        drain(ae, false, out, false);
                        continue;
                    }
                    audio += n;
                    drain(ae, false, out, false);
                }
                progress.accept(share * (i + 1) / frames);
            }
            ve.signalEndOfInputStream();
            drain(ve, true, out, true);
            if (sound) {
                while (audio < audioEnd) {
                    if (stop.getAsBoolean()) throw new Stopped();
                    int n = (int) Math.min(1024, audioEnd - audio);
                    if (feed(ae, mix, pcm, audio, n)) audio += n;
                    drain(ae, false, out, false);
                }
                int b;
                while ((b = ae.dequeueInputBuffer(20_000)) < 0) drain(ae, false, out, false);
                ae.queueInputBuffer(b, 0, 0, audio * 1_000_000 / Pcm.RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                drain(ae, false, out, true);
            }
            if (!out.started) throw new IOException("The phone's video encoder gave no result");
            out.mux.stop();
            ok = true;
        } finally {
            mix.close();
            if (comp != null) comp.close();
            if (egl != null) egl.close();
            if (in != null) in.release();
            for (MediaCodec m : new MediaCodec[]{ve, ae}) if (m != null) {
                try {
                    m.stop();
                } catch (IllegalStateException ignored) {
                }
                m.release();
            }
            if (out != null) try {
                out.mux.release();
            } catch (IllegalStateException ignored) {
                // nothing was written
            }
            if (!ok) Storage.deleteTree(f);
        }
    }

    private static boolean feed(MediaCodec m, Mixer mix, float[] pcm, long at, int n) {
        int i = m.dequeueInputBuffer(5_000);
        if (i < 0) return false;
        mix.mix(at, pcm, n);
        ByteBuffer b = m.getInputBuffer(i);
        b.clear();
        b.order(ByteOrder.nativeOrder());
        for (int k = 0; k < n * 2; k++) b.putShort((short) Math.round(pcm[k] * 32767));
        m.queueInputBuffer(i, 0, n * 4, at * 1_000_000 / Pcm.RATE, 0);
        return true;
    }

    private void drain(MediaCodec m, boolean video, Out out, boolean toEnd) throws IOException {
        MediaCodec.BufferInfo i = new MediaCodec.BufferInfo();
        long quiet = System.nanoTime();
        while (true) {
            int k = m.dequeueOutputBuffer(i, toEnd ? 20_000 : 0);
            if (k == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!toEnd) return;
                if (stop.getAsBoolean()) throw new Stopped();
                if (System.nanoTime() - quiet > 20_000_000_000L) throw new IOException("The phone's encoder stopped answering");
            } else if (k == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) out.format(video, m.getOutputFormat());
            else if (k >= 0) {
                quiet = System.nanoTime();
                ByteBuffer b = m.getOutputBuffer(k);
                if (i.size > 0 && (i.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && b != null) out.write(video, b, i);
                m.releaseOutputBuffer(k, false);
                if ((i.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
            }
        }
    }
}
