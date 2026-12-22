package com.ytdlpstudio;

/** Stereo sound at 48 kHz, read from any position. Frames past the end are silent. */
interface Pcm {
    int RATE = 48000;

    /** Fills out[0 .. 2*frames) starting at frame pos. */
    void read(long pos, float[] out, int frames);

    void close();

    static long frames(long us) {
        return Math.round(us * (RATE / 1e6));
    }
}
