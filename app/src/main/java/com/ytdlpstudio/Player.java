package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.view.Surface;

import java.util.function.Consumer;

/** Plays a project in a window. Sound sets the pace and pictures follow it. */
final class Player {
    interface Listener {
        void onTime(long t);

        void onPlaying(boolean on);

        void onTrouble(String what);
    }

    private final Context c;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final HandlerThread thread = new HandlerThread("preview", Process.THREAD_PRIORITY_DISPLAY);
    private final Handler gl;
    private Gl.Egl egl;
    private Compositor comp;
    private int winW, winH;
    private volatile Project project = new Project();
    private volatile long want, total;
    private volatile boolean playing, closed;
    /** Silences the preview, so a voice recording doesn't pick it up. */
    volatile boolean mute;
    /** Sound-only projects have no picture to draw. */
    volatile boolean blind;
    /** Loudness of what was just mixed, 0..1. */
    volatile float left, right;
    private volatile Sound sound;
    private boolean drawing;
    private int tries;

    Player(Context ctx, Listener l) {
        c = ctx.getApplicationContext();
        listener = l;
        thread.start();
        gl = new Handler(thread.getLooper());
    }

    // ───────────────────────────────────────────── window (main thread)
    void window(Surface s, int w, int h) {
        gl.post(() -> {
            try {
                if (egl == null) egl = new Gl.Egl(false);
                egl.use(s);
                if (comp == null) {
                    comp = new Compositor(c);
                    comp.set(project);
                }
            } catch (Exception e) {
                main.post(() -> listener.onTrouble("This phone's graphics can't show the preview: " + e.getMessage()));
                return;
            }
            winW = w;
            winH = h;
            tries = 0;
            draw.run();
        });
    }

    /** Must finish before the window goes away. */
    void noWindow() {
        pause();
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        gl.post(() -> {
            if (egl != null) egl.use(null);
            done.countDown();
        });
        try {
            done.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ───────────────────────────────────────────── control (main thread)
    void set(Project p) {
        Project copy = p.copy();
        project = copy;
        total = copy.total();
        gl.post(() -> {
            if (comp != null) comp.set(copy);
        });
        if (want > total) want = total;
        redraw();
    }

    boolean playing() {
        return playing;
    }

    long position() {
        return want;
    }

    void seek(long t) {
        boolean again = playing;
        if (again) stopSound();
        want = Math.max(0, Math.min(t, total));
        if (again) startSound();
        redraw();
    }

    void play() {
        if (playing || total <= 0) return;
        if (want >= total - 50_000) want = 0;
        playing = true;
        startSound();
        listener.onPlaying(true);
        gl.post(draw);
    }

    void pause() {
        if (!playing) return;
        playing = false;
        stopSound();
        listener.onPlaying(false);
        redraw();
    }

    private void redraw() {
        gl.post(() -> {
            tries = 0;
            if (!drawing) draw.run();
        });
    }

    private void startSound() {
        Sound s = new Sound(want);
        sound = s;
        s.start();
    }

    private void stopSound() {
        Sound s = sound;
        sound = null;
        if (s != null) s.stop = true;
    }

    /** The picture on screen, at full preview size. */
    void snapshot(Consumer<Bitmap> done) {
        int[] s = project.size(1080);
        snapshot(s[0], s[1], done);
    }

    void snapshot(int w, int h, Consumer<Bitmap> done) {
        gl.post(() -> {
            Bitmap b = null;
            if (comp != null && (project.total() > 0 || project.pw > 0)) try {
                comp.draw(Math.min(want, Math.max(0, total - 1000)), w, h, 4000, true, () -> false);
                b = comp.grab();
            } catch (RuntimeException | OutOfMemoryError e) {
                android.util.Log.w("Studio", "picture", e);
            }
            Bitmap r = b;
            main.post(() -> done.accept(r));
            draw.run();
        });
    }

    void close() {
        closed = true;
        playing = false;
        stopSound();
        gl.post(() -> {
            if (comp != null) comp.close();
            if (egl != null) egl.close();
            comp = null;
            egl = null;
            thread.quitSafely();
        });
    }

    // ───────────────────────────────────────────── drawing thread
    private final Runnable draw = new Runnable() {
        @Override
        public void run() {
            gl.removeCallbacks(this);
            drawing = false;
            boolean see = comp != null && egl != null && egl.attached();
            if (closed || !see && !blind) return;
            if (playing) {
                Sound s = sound;
                long t = s == null ? want : s.clock();
                if (t >= total) {
                    want = total;
                    main.post(() -> {
                        pause();
                        listener.onTime(want);
                    });
                    t = Math.max(0, total - 1000);
                } else if (t > want || want - t > 200_000) want = t;
                if (see) {
                    paint(want, 40, () -> closed);
                    comp.ahead(want);
                }
                long now = want;
                main.post(() -> {
                    if (playing) listener.onTime(now);
                });
                drawing = true;
                if (see) gl.post(this);
                else gl.postDelayed(this, 16);
                return;
            }
            if (!see) return;
            long t = want;
            boolean right = paint(Math.min(t, Math.max(0, total - 1000)), 250, () -> closed || playing || want != t);
            if (want != t || !right && tries++ < 40) {              // the finger moved on, or a file is still opening
                drawing = true;
                gl.post(this);
            }
        }
    };

    private boolean paint(long t, long budget, java.util.function.BooleanSupplier stop) {
        try {
            boolean ok = comp.draw(t, winW, winH, budget, false, stop);
            comp.show(winW, winH);
            egl.swap();
            return ok;
        } catch (RuntimeException e) {
            String m = String.valueOf(e.getMessage());
            main.post(() -> listener.onTrouble("The preview had a problem: " + m));
            return true;
        }
    }

    // ───────────────────────────────────────────── sound
    private final class Sound extends Thread {
        private final long from;
        volatile boolean stop;
        private volatile AudioTrack track;
        private final AudioTimestamp stamp = new AudioTimestamp();
        private long lastNs, est;

        Sound(long from) {
            super("preview sound");
            this.from = from;
            est = from;
        }

        /** Project time that is being heard right now. */
        synchronized long clock() {
            AudioTrack t = track;
            long now = System.nanoTime();
            if (t == null) return from;
            long heard;
            try {
                if (t.getTimestamp(stamp) && stamp.framePosition > 0) heard = stamp.framePosition * 1_000_000 / Pcm.RATE + (now - stamp.nanoTime) / 1000;
                else heard = (t.getPlaybackHeadPosition() & 0xFFFFFFFFL) * 1_000_000 / Pcm.RATE;
            } catch (IllegalStateException e) {
                return est;
            }
            heard += from;
            if (lastNs == 0) est = from;
            else est += (now - lastNs) / 1000;
            lastNs = now;
            long off = heard - est;
            est = Math.abs(off) > 120_000 ? heard : est + off / 12;      // glide towards the sound card's clock, so motion stays even
            return est;
        }

        @Override
        public void run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
            Mixer mix = new Mixer(AudioReader::openOrNull);
            AudioTrack t = null;
            int chunk = 1024;
            float[] buf = new float[chunk * 2];
            try {
                int min = AudioTrack.getMinBufferSize(Pcm.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT);
                t = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(Pcm.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                        .setBufferSizeInBytes(Math.max(min * 2, chunk * 8 * 6)).build();
                Project on = project;
                mix.set(on);
                long at = Pcm.frames(from);
                boolean started = false;
                while (!stop) {
                    if (project != on) mix.set(on = project);
                    mix.mix(at, buf, chunk);
                    if (mute) java.util.Arrays.fill(buf, 0);
                    float a = 0, b = 0;
                    for (int i = 0; i < buf.length; i += 2) {
                        a = Math.max(a, Math.abs(buf[i]));
                        b = Math.max(b, Math.abs(buf[i + 1]));
                    }
                    left = a;
                    right = b;
                    at += chunk;
                    int off = 0;
                    while (off < buf.length && !stop) {
                        int n = t.write(buf, off, buf.length - off, started ? AudioTrack.WRITE_BLOCKING : AudioTrack.WRITE_NON_BLOCKING);
                        if (n < 0) throw new IllegalStateException("sound output " + n);
                        off += n;
                        if (off < buf.length && !started) {                 // full: go
                            t.play();
                            track = t;
                            started = true;
                        }
                    }
                }
            } catch (RuntimeException e) {
                main.post(() -> {
                    if (!stop) {
                        pause();
                        listener.onTrouble("Sound couldn't be played: " + e.getMessage());
                    }
                });
            } finally {
                track = null;
                if (t != null) try {
                    t.pause();
                    t.flush();
                    t.release();
                } catch (IllegalStateException ignored) {
                }
                mix.close();
            }
        }
    }
}
