package com.ytdlpstudio;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/** Decodes a file's sound to 48 kHz stereo, from any position. */
final class AudioReader implements Pcm {
    private final MediaExtractor ex = new MediaExtractor();
    private final MediaCodec codec;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private int rate, channels;
    private boolean floats, fedAll, gotAll, fresh = true;
    /** Decoded sound at the file's own rate; first frame is number `base` of the file. */
    private float[] buf = new float[1 << 15];
    private int have;
    private long base;

    AudioReader(String path) throws IOException {
        MediaCodec c = null;
        try {
            ex.setDataSource(path);
            int t = VideoSource.track(ex, "audio/");
            if (t < 0) throw new IOException("no sound");
            ex.selectTrack(t);
            MediaFormat f = ex.getTrackFormat(t);
            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            c.configure(f, null, null, 0);
            c.start();
            codec = c;
        } catch (IOException | RuntimeException e) {
            if (c != null) c.release();
            ex.release();
            throw e instanceof IOException ? (IOException) e : new IOException(e);
        }
    }

    @Override
    public void read(long pos, float[] out, int frames) {
        double step = rate / (double) RATE;
        long first = (long) Math.floor(pos * step) - 1, last = (long) Math.ceil((pos + frames) * step) + 2;
        try {
            if (fresh || first < base - (base == 0 ? 8 : 0) || first > base + have + rate) seek(Math.max(0, first));
            while (base + have < last && !gotAll) if (!decode()) break;
        } catch (IllegalStateException e) {
            gotAll = true;
        }
        for (int i = 0; i < frames; i++) {
            double x = (pos + i) * step;
            long k = (long) Math.floor(x);
            float t = (float) (x - k);
            for (int ch = 0; ch < 2; ch++) {
                if (t == 0) {
                    out[i * 2 + ch] = at(k, ch);
                    continue;
                }
                float a = at(k - 1, ch), b = at(k, ch), c = at(k + 1, ch), d = at(k + 2, ch);
                out[i * 2 + ch] = b + .5f * t * (c - a + t * (2 * a - 5 * b + 4 * c - d + t * (3 * (b - c) + d - a)));
            }
        }
        long drop = first - rate / 10 - base;                     // keep a little, small steps back are common
        if (drop > 0 && have > buf.length / 4) {
            int n = (int) Math.min(drop, have);
            System.arraycopy(buf, n * 2, buf, 0, (have - n) * 2);
            have -= n;
            base += n;
        }
    }

    private float at(long frame, int ch) {
        long i = frame - base;
        return i < 0 || i >= have ? 0 : buf[(int) i * 2 + ch];
    }

    private void seek(long frame) {
        long us = Math.max(0, frame * 1_000_000 / rate - 60_000);        // compressed sound needs a run-up
        if (!fresh || us > 0) {
            ex.seekTo(us, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            if (!fresh) codec.flush();
        }
        fresh = fedAll = gotAll = false;
        have = 0;
        base = -1;
        for (int i = 0; i < 400 && have == 0 && !gotAll; i++) decode();
        if (base < 0) base = frame;
    }

    private boolean decode() {
        while (!fedAll) {
            int i = codec.dequeueInputBuffer(0);
            if (i < 0) break;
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
        int i = codec.dequeueOutputBuffer(info, 10_000);
        if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            MediaFormat f = codec.getOutputFormat();
            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            floats = VideoSource.api(24) && f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT;
            return true;
        }
        if (i < 0) return true;
        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) gotAll = true;
        ByteBuffer b = codec.getOutputBuffer(i);
        if (b != null && info.size > 0) {
            b.position(info.offset).limit(info.offset + info.size);
            int n = info.size / (floats ? 4 : 2) / Math.max(1, channels);
            if ((have + n) * 2 > buf.length) buf = java.util.Arrays.copyOf(buf, Math.max(buf.length * 2, (have + n) * 2));
            if (base < 0) base = Math.round(info.presentationTimeUs * (rate / 1e6));
            b.order(ByteOrder.nativeOrder());
            FloatBuffer fb = floats ? b.asFloatBuffer() : null;
            ShortBuffer sb = floats ? null : b.asShortBuffer();
            for (int k = 0; k < n; k++) {
                float l, r;
                int o = k * channels;
                if (floats) {
                    l = fb.get(o);
                    r = channels > 1 ? fb.get(o + 1) : l;
                } else {
                    l = sb.get(o) / 32768f;
                    r = channels > 1 ? sb.get(o + 1) / 32768f : l;
                }
                if (channels >= 6) {                          // surround: keep the voices, which sit in the centre
                    float c = (floats ? fb.get(o + 2) : sb.get(o + 2) / 32768f) * .7f;
                    l = l * .7f + c;
                    r = r * .7f + c;
                }
                buf[(have + k) * 2] = l;
                buf[(have + k) * 2 + 1] = r;
            }
            have += n;
        }
        codec.releaseOutputBuffer(i, false);
        return true;
    }

    @Override
    public void close() {
        try {
            codec.stop();
        } catch (IllegalStateException ignored) {
        }
        codec.release();
        ex.release();
    }

    /** For Mixer: null when the file has no sound the phone can decode. */
    static Pcm openOrNull(String path) {
        try {
            return new AudioReader(path);
        } catch (IOException e) {
            return null;
        }
    }
}
