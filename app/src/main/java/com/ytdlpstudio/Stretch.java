package com.ytdlpstudio;

/**
 * Plays sound faster or slower without changing its pitch (WSOLA): short overlapping windows are taken from the
 * source at a different pace, each nudged to where it lines up best with the one before.
 */
final class Stretch implements Pcm {
    private static final int HOP = 960, WIN = HOP * 2, SEEK = 480, STEP = 4;
    private static final float[] RISE = new float[HOP];

    static {
        for (int i = 0; i < HOP; i++) RISE[i] = (float) (.5 - .5 * Math.cos(Math.PI * (i + .5) / HOP));
    }

    private final Pcm src;
    private final double speed;
    /** Finished sound for hop number `hop`, and the tail that overlaps into the next one. */
    private float[] ready = new float[HOP * 2], past = new float[HOP * 2];
    private final float[] tail = new float[HOP * 2], area = new float[(WIN + 2 * SEEK) * 2];
    private long hop = Long.MIN_VALUE;
    private boolean hasPast;

    Stretch(Pcm src, double speed) {
        this.src = src;
        this.speed = speed;
    }

    static Pcm of(Pcm src, double speed) {
        return Math.abs(speed - 1) < 1e-4 ? src : new Stretch(src, speed);
    }

    @Override
    public void read(long pos, float[] out, int frames) {
        int done = 0;
        while (done < frames) {
            long h = Math.floorDiv(pos + done, HOP);
            boolean back = h == hop - 1 && hasPast;               // readers often overlap a little; don't lose the thread
            if (h != hop && !back) make(h);
            int from = (int) (pos + done - h * HOP), n = Math.min(HOP - from, frames - done);
            System.arraycopy(back ? past : ready, from * 2, out, done * 2, n * 2);
            done += n;
        }
    }

    private void make(long h) {
        long ideal = Math.round(h * HOP * speed);
        boolean next = h == hop + 1;
        float[] old = past;
        past = ready;
        ready = old;
        hasPast = next;
        src.read(ideal - SEEK, area, WIN + 2 * SEEK);
        int best = SEEK;
        if (next) {
            // the natural continuation of the previous window is in `tail`; find the closest match nearby
            double top = -Double.MAX_VALUE;
            for (int o = 0; o <= 2 * SEEK; o += STEP) {
                double s = score(o);
                if (s > top) {
                    top = s;
                    best = o;
                }
            }
            int c = best;
            for (int o = Math.max(0, c - STEP + 1); o < Math.min(2 * SEEK, c + STEP); o++) {
                double s = score(o);
                if (s > top) {
                    top = s;
                    best = o;
                }
            }
        }
        for (int i = 0; i < HOP; i++) for (int ch = 0; ch < 2; ch++) {
            float in = area[(best + i) * 2 + ch];
            ready[i * 2 + ch] = next ? tail[i * 2 + ch] * (1 - RISE[i]) + in * RISE[i] : in;
        }
        System.arraycopy(area, (best + HOP) * 2, tail, 0, HOP * 2);
        hop = h;
    }

    private double score(int o) {
        double dot = 0, pow = 1e-6;
        for (int i = 0; i < HOP; i += 6) {
            int k = (o + i) * 2;
            float a = tail[i * 2] + tail[i * 2 + 1], b = area[k] + area[k + 1];
            dot += a * b;
            pow += b * b;
        }
        return dot / Math.sqrt(pow);
    }

    @Override
    public void close() {
        src.close();
    }
}
