package com.ytdlpstudio;

import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.function.BooleanSupplier;

/**
 * Shows any moment of a video file in a texture. Made and used on the drawing thread; the slow part of opening
 * a file happens on its own thread, so the next clip can be ready before it's needed.
 */
final class VideoSource {
    private static final HandlerThread EVENTS = new HandlerThread("frames");
    private static Handler events;

    final String path;
    final int tex;
    final float[] matrix = new float[16];
    /** Quarter turns stored in the file, and the size after turning. */
    volatile int turns, w, h;
    long usedAt;

    private final SurfaceTexture st;
    private final Surface surface;
    private final Object lock = new Object();
    private boolean arrived;
    private volatile int state;                 // 0 opening, 1 ready, -1 can't be played
    private volatile boolean closed;
    private MediaExtractor ex;
    private MediaCodec codec;
    private boolean fedAll, gotAll;
    /** Nothing went into the decoder yet; nothing came out since the last jump, and when that was. */
    private boolean fresh = true, silent = true;
    private long jumpedAt;
    private long shown = Long.MIN_VALUE, heldAt, aim;
    private int held = -1;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

    VideoSource(String path) {
        this.path = path;
        synchronized (EVENTS) {
            if (events == null) {
                EVENTS.start();
                events = new Handler(EVENTS.getLooper());
            }
        }
        tex = Gl.texture(true);
        st = new SurfaceTexture(tex);
        st.setOnFrameAvailableListener(s -> {
            synchronized (lock) {
                arrived = true;
                lock.notifyAll();
            }
        }, events);
        surface = new Surface(st);
        new Thread(this::prepare, "open video").start();
    }

    private void prepare() {
        try {
            MediaExtractor e = new MediaExtractor();
            ex = e;
            e.setDataSource(path);
            int track = track(e, "video/");
            if (track < 0) throw new IllegalStateException("no video");
            e.selectTrack(track);
            MediaFormat f = e.getTrackFormat(track);
            int rot = f.containsKey(MediaFormat.KEY_ROTATION) ? f.getInteger(MediaFormat.KEY_ROTATION) : 0;
            if (api(31)) f.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);      // HDR clips would look grey otherwise
            f.setInteger(MediaFormat.KEY_ROTATION, 0);           // turned while drawing instead, which behaves the same on every phone
            turns = ((rot % 360 + 360) % 360) / 90;
            int a = f.getInteger(MediaFormat.KEY_WIDTH), b = f.getInteger(MediaFormat.KEY_HEIGHT);
            w = (turns & 1) == 1 ? b : a;
            h = (turns & 1) == 1 ? a : b;
            MediaCodec c = open(f);
            synchronized (lock) {
                codec = c;
                if (closed) {
                    release();
                    return;
                }
                state = 1;
                lock.notifyAll();
            }
        } catch (Exception | Error x) {
            synchronized (lock) {
                state = -1;
                lock.notifyAll();
                if (closed) release();
            }
        }
    }

    /** Tries the phone's preferred decoder first, then any other that knows the format. */
    private MediaCodec open(MediaFormat f) throws Exception {
        String mime = f.getString(MediaFormat.KEY_MIME);
        Exception first;
        MediaCodec c = null;
        try {
            c = MediaCodec.createDecoderByType(mime);
            c.configure(f, surface, null, 0);
            c.start();
            return c;
        } catch (Exception e) {
            first = e;
            if (c != null) c.release();
        }
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos()) {
            if (i.isEncoder()) continue;
            boolean fits = false;
            for (String t : i.getSupportedTypes()) fits |= t.equalsIgnoreCase(mime);
            if (!fits) continue;
            try {
                c = MediaCodec.createByCodecName(i.getName());
                c.configure(f, surface, null, 0);
                c.start();
                return c;
            } catch (Exception e) {
                c.release();
            }
        }
        throw first;
    }

    static int track(MediaExtractor e, String kind) {
        for (int i = 0; i < e.getTrackCount(); i++) {
            String m = e.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (m != null && m.startsWith(kind)) return i;
        }
        return -1;
    }

    boolean ready() {
        return state == 1;
    }

    boolean failed() {
        return state < 0;
    }

    /** The moment on show, or a very negative number before the first picture. */
    long at() {
        return shown;
    }

    /**
     * Brings the picture for time t (microseconds in the file) into the texture.
     *
     * @param budget how long this may take, in milliseconds
     * @param stop   checked while decoding; true gives up early (the person has already dragged on)
     * @return true when the texture holds the right picture
     */
    boolean show(long t, long budget, BooleanSupplier stop) {
        long end = SystemClock.uptimeMillis() + budget;
        if (state == 0) synchronized (lock) {
            while (state == 0 && SystemClock.uptimeMillis() < end) pause(Math.max(1, Math.min(20, end - SystemClock.uptimeMillis())));
        }
        if (state != 1) return false;
        try {
            boolean blank = shown == Long.MIN_VALUE;
            long front = held >= 0 ? heldAt : blank ? aim : shown;
            // `aim` lets several short calls work towards one far-off moment without starting over each time
            if (t < (blank ? aim : shown) - 500 || t > front + 1_200_000 && !gotAll) seek(t);
            else if (blank && silent && !fresh && SystemClock.uptimeMillis() - jumpedAt > 2500) {
                android.util.Log.w("Studio", "the decoder is silent, starting it over");
                seek(t);
            }
            if (shown != Long.MIN_VALUE && t < shown + 500 && t > shown - 500) return true;
            while (true) {
                if (held < 0 && !take(end, stop)) return gotAll && shown != Long.MIN_VALUE;
                if (heldAt > t && shown != Long.MIN_VALUE) return true;          // the picture on show is still current
                int cur = held;
                long curAt = heldAt;
                held = -1;
                boolean more = take(end, stop);
                if (more && heldAt <= t) {                                      // already late: skip it undrawn
                    codec.releaseOutputBuffer(cur, false);
                    continue;
                }
                draw(cur, curAt, budget > 1000 ? 4000 : 500);
                if (more || gotAll) return true;
                return curAt >= t - 50_000;
            }
        } catch (IllegalStateException e) {
            state = -1;                                                          // the system took the decoder away
            return false;
        }
    }

    private void pause(long ms) {
        try {
            lock.wait(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void seek(long t) {
        if (held >= 0) codec.releaseOutputBuffer(held, false);
        held = -1;
        if (!fresh) codec.flush();                                  // before its first data, a flush can make a decoder lose its setup and stay silent
        ex.seekTo(Math.max(0, t), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        fedAll = gotAll = false;
        shown = Long.MIN_VALUE;
        aim = t;
        silent = true;
        jumpedAt = SystemClock.uptimeMillis();
    }

    /** wait = how long the picture may take to arrive; a file being made has more patience than the preview. */
    private void draw(int buffer, long at, long wait) {
        synchronized (lock) {
            arrived = false;
        }
        codec.releaseOutputBuffer(buffer, true);
        long from = SystemClock.uptimeMillis(), end = from + wait;
        synchronized (lock) {
            while (!arrived && SystemClock.uptimeMillis() < end) pause(50);
            if (!arrived) android.util.Log.w("Studio", "a picture didn't arrive");
        }
        if (SystemClock.uptimeMillis() - from > 400) android.util.Log.w("Studio", "a picture took " + (SystemClock.uptimeMillis() - from) + " ms");
        st.updateTexImage();
        st.getTransformMatrix(matrix);
        shown = at;
    }

    /** Puts the next decoded picture in `held`. False when time runs out or the file ends. */
    private boolean take(long end, BooleanSupplier stop) {
        while (!gotAll) {
            feed();
            int i = codec.dequeueOutputBuffer(info, 4000);
            if (i >= 0) {
                silent = false;
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) gotAll = true;
                if (info.size > 0 || (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) == 0) {
                    held = i;
                    heldAt = info.presentationTimeUs;
                    return true;
                }
                codec.releaseOutputBuffer(i, false);
                return false;
            }
            if (SystemClock.uptimeMillis() > end || stop.getAsBoolean()) return false;
        }
        return false;
    }

    private void feed() {
        while (!fedAll) {
            int i = codec.dequeueInputBuffer(0);
            if (i < 0) return;
            if (fresh) jumpedAt = SystemClock.uptimeMillis();
            fresh = false;
            ByteBuffer b = codec.getInputBuffer(i);
            int n = b == null ? -1 : ex.readSampleData(b, 0);
            if (n < 0) {
                codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                fedAll = true;
            } else {
                codec.queueInputBuffer(i, 0, n, ex.getSampleTime(), 0);
                ex.advance();
            }
        }
    }

    private void release() {
        try {
            if (codec != null) codec.stop();
        } catch (IllegalStateException ignored) {
        }
        if (codec != null) codec.release();
        if (ex != null) ex.release();
        surface.release();
        st.release();
    }

    /** Drawing thread. */
    void close() {
        synchronized (lock) {
            if (closed) return;
            closed = true;
            if (state != 0) release();          // otherwise prepare() cleans up when it gets there
        }
        Gl.free(tex);
    }

    static boolean api(int v) {
        return Build.VERSION.SDK_INT >= v;
    }
}
