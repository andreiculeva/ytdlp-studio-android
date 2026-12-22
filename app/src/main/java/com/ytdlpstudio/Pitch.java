package com.ytdlpstudio;

/** Changes speed and pitch separately: stretches the time, then plays the result faster or slower. */
final class Pitch implements Pcm {
    private final Pcm src;
    private final double rate;
    private float[] buf = new float[0];

    private Pitch(Pcm stretched, double rate) {
        src = stretched;
        this.rate = rate;
    }

    /** @param half half tones up (or down when negative) */
    static Pcm of(Pcm raw, double speed, double half) {
        if (Math.abs(half) < .01) return Stretch.of(raw, speed);
        double r = Math.pow(2, half / 12);
        return new Pitch(Stretch.of(raw, speed / r), r);
    }

    @Override
    public void read(long pos, float[] out, int frames) {
        double from = pos * rate;
        long first = (long) Math.floor(from) - 1;
        int need = (int) Math.ceil(frames * rate) + 5;
        if (buf.length < need * 2) buf = new float[need * 2];
        src.read(first, buf, need);
        for (int i = 0; i < frames; i++) {
            double x = from + i * rate - first;
            int k = (int) x;
            float t = (float) (x - k);
            for (int c = 0; c < 2; c++) {
                float a = buf[(k - 1) * 2 + c], b = buf[k * 2 + c], d = buf[(k + 1) * 2 + c], e = buf[(k + 2) * 2 + c];
                out[i * 2 + c] = b + .5f * t * (d - a + t * (2 * a - 5 * b + 4 * d - e + t * (3 * (b - d) + e - a)));
            }
        }
    }

    @Override
    public void close() {
        src.close();
    }
}
