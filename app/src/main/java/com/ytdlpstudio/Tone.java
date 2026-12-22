package com.ytdlpstudio;

import java.util.Arrays;

/** Equaliser, echo and left/right balance. Settings can change while it plays. */
final class Tone implements Pcm {
    private static final int RUNUP = 2400;
    private final Pcm src;
    private float[] set = new float[6], got = new float[6];
    private final double[][] k = new double[3][5];
    private final double[][][] mem = new double[3][2][4];
    private final float[] echo = new float[Pcm.RATE * 2];
    private int echoAt;
    private long next = Long.MIN_VALUE;
    private float[] warm = new float[0];

    Tone(Pcm src) {
        this.src = src;
    }

    void set(float[] t) {
        if (Arrays.equals(t, got)) return;
        got = t.clone();
        set = t.clone();
        shelf(k[0], 160, set[Project.T_BASS], true);
        peak(k[1], 1100, set[Project.T_MID]);
        shelf(k[2], 5200, set[Project.T_HIGH], false);
    }

    private boolean plain() {
        return set[0] == 0 && set[1] == 0 && set[2] == 0 && set[4] == 0 && set[5] == 0;
    }

    @Override
    public void read(long pos, float[] out, int frames) {
        if (plain()) {
            src.read(pos, out, frames);
            next = Long.MIN_VALUE;
            return;
        }
        if (pos != next) {                                      // jumped: let the filters settle on the sound just before
            for (double[][] m : mem) for (double[] c : m) Arrays.fill(c, 0);
            Arrays.fill(echo, 0);
            int run = (int) Math.max(0, Math.min(RUNUP + (set[4] > 0 ? RATE : 0), pos));
            if (warm.length < run * 2) warm = new float[run * 2];
            if (run > 0) {
                src.read(pos - run, warm, run);
                work(warm, run);
            }
        }
        src.read(pos, out, frames);
        work(out, frames);
        next = pos + frames;
    }

    private void work(float[] x, int n) {
        for (int b = 0; b < 3; b++) {
            if (set[b] == 0) continue;
            double[] c = k[b];
            for (int ch = 0; ch < 2; ch++) {
                double[] m = mem[b][ch];
                double x1 = m[0], x2 = m[1], y1 = m[2], y2 = m[3];
                for (int i = ch; i < n * 2; i += 2) {
                    double v = x[i], y = c[0] * v + c[1] * x1 + c[2] * x2 - c[3] * y1 - c[4] * y2;
                    x2 = x1;
                    x1 = v;
                    y2 = y1;
                    y1 = y;
                    x[i] = (float) y;
                }
                m[0] = x1;
                m[1] = x2;
                m[2] = Math.abs(y1) < 1e-15 ? 0 : y1;
                m[3] = Math.abs(y2) < 1e-15 ? 0 : y2;
            }
        }
        float e = set[4];
        if (e > 0) {
            int len = echo.length / 2, d1 = (int) (RATE * .27), d2 = (int) (RATE * .41);
            for (int i = 0; i < n; i++) {
                int a = (echoAt - d1 + len) % len, b = (echoAt - d2 + len) % len;
                float l = x[i * 2] + e * (.55f * echo[a * 2] + .25f * echo[b * 2 + 1]), r = x[i * 2 + 1] + e * (.55f * echo[a * 2 + 1] + .25f * echo[b * 2]);
                echo[echoAt * 2] = l;
                echo[echoAt * 2 + 1] = r;
                echoAt = (echoAt + 1) % len;
                x[i * 2] = l;
                x[i * 2 + 1] = r;
            }
        }
        float s = set[5];
        if (s != 0) {
            float l = s > 0 ? 1 - s : 1, r = s < 0 ? 1 + s : 1;
            for (int i = 0; i < n; i++) {
                x[i * 2] *= l;
                x[i * 2 + 1] *= r;
            }
        }
    }

    // standard "audio EQ cookbook" filters
    private static void peak(double[] k, double f, double db) {
        double a = Math.pow(10, db / 40), w = 2 * Math.PI * f / RATE, al = Math.sin(w) / (2 * .7), a0 = 1 + al / a;
        k[0] = (1 + al * a) / a0;
        k[1] = k[3] = -2 * Math.cos(w) / a0;
        k[2] = (1 - al * a) / a0;
        k[4] = (1 - al / a) / a0;
    }

    private static void shelf(double[] k, double f, double db, boolean low) {
        double a = Math.pow(10, db / 40), w = 2 * Math.PI * f / RATE, c = Math.cos(w), al = Math.sin(w) / 2 * Math.sqrt(2), q = 2 * Math.sqrt(a) * al, s = low ? 1 : -1;
        double a0 = (a + 1) + s * (a - 1) * c + q;
        k[0] = a * ((a + 1) - s * (a - 1) * c + q) / a0;
        k[1] = s * 2 * a * ((a - 1) - s * (a + 1) * c) / a0;
        k[2] = a * ((a + 1) - s * (a - 1) * c - q) / a0;
        k[3] = -s * 2 * ((a - 1) + s * (a + 1) * c) / a0;
        k[4] = ((a + 1) + s * (a - 1) * c - q) / a0;
    }

    @Override
    public void close() {
        src.close();
    }
}
