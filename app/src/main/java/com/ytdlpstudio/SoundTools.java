package com.ytdlpstudio;

import android.view.View;
import android.widget.LinearLayout;

import java.io.File;

/** Equaliser, pitch, echo and clean-up for clips, overlays and sounds. */
final class SoundTools {
    private final StudioActivity s;

    SoundTools(StudioActivity s) {
        this.s = s;
    }

    private static final String[] NAMES = {"Natural", "More bass", "Clear voice", "Bright", "Warm", "Telephone", "Deep voice", "High voice", "Hall"};
    /** Bass, mids, treble, pitch, echo, side. */
    private static final float[][] SETS = {{0, 0, 0, 0, 0, 0}, {8, 0, 1, 0, 0, 0}, {-6, 4, 3, 0, 0, 0}, {-2, 0, 7, 0, 0, 0}, {4, 1, -4, 0, 0, 0}, {-15, 9, -15, 0, 0, 0}, {2, 0, 0, -5, 0, 0}, {0, 0, 1, 6, 0, 0}, {0, 0, 0, 0, .45f, 0}};

    View tone() {
        Project.Look k = s.heard();
        if (k == null) return null;
        LinearLayout box = Ui.column(s), all = Ui.column(s);
        box.setPadding(0, dp(10), 0, dp(6));
        Runnable show = () -> {
            all.removeAllViews();
            Form f = s.form(all);
            slider(f, k, "Bass", Project.T_BASS, -15, 15, 1, " dB");
            slider(f, k, "Mids", Project.T_MID, -15, 15, 1, " dB");
            slider(f, k, "Treble", Project.T_HIGH, -15, 15, 1, " dB");
            slider(f, k, "Pitch", Project.T_PITCH, -12, 12, 1, "");
            slider(f, k, "Echo", Project.T_ECHO, 0, 100, 100, "%");
            slider(f, k, "Left or right", Project.T_SIDE, -100, 100, 100, "");
        };
        int sel = -1;
        for (int i = 0; i < SETS.length; i++) if (java.util.Arrays.equals(SETS[i], k.tone)) sel = i;
        box.addView(Chips.words(s, NAMES, sel, null, i -> {
            s.set(() -> k.tone = SETS[i].clone());
            show.run();
            s.touched();
        }));
        show.run();
        box.addView(all, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), s, 0, 6, 0, 0));
        return box;
    }

    private int dp(float v) {
        return Ui.dp(s, v);
    }

    private void slider(Form f, Project.Look k, String name, int i, int lo, int hi, float unit, String suffix) {
        f.slider(name, lo, hi, 1, suffix, 0, true, () -> String.valueOf(Math.round(k.tone[i] * unit)), v -> s.set(() -> k.tone[i] = (float) EditEngine.num(v, 0) / unit));
    }

    void cleanSheet() {
        Sheet q = new Sheet(s).title("Clean up");
        q.item(R.drawable.ic_audio_waveform, "Remove background noise", "Hiss, hum, fans and traffic", () -> process("Removing noise", "highpass=f=70,afftdn=nr=22:nf=-32:tn=1", false));
        q.item(R.drawable.ic_scale, "Even out the volume", "Quiet parts louder, loud parts softer", () -> process("Evening out the volume", "loudnorm=I=-15:TP=-1.5:LRA=8", false));
        q.item(R.drawable.ic_mic, "Remove the singer", "Works when the voice is in the middle of a stereo song", () -> process("Removing the singer", "pan=stereo|c0=c0-0.9*c1|c1=c1-0.9*c0", false));
        q.item(R.drawable.ic_rewind, "Play backwards", null, () -> process("Turning the sound around", "areverse", true));
        q.show();
    }

    private void process(String name, String filter, boolean part) {
        Project.Sound k = s.sound();
        if (k == null) return;
        s.work(name, (progress, stop) -> Tricks.sound(s, k.path, filter, part ? k.in : 0, part ? k.out - k.in : k.srcDur, Projects.media(s, s.project().id), progress, stop), f -> {
            Projects.Media m = Projects.look((File) f);
            if (m == null) {
                s.say("The sound couldn't be changed");
                return;
            }
            s.change(() -> {
                Project.Sound x = s.sound();
                if (x == null) return;
                x.path = m.path;
                if (part) {
                    long len = x.out - x.in;
                    x.in = 0;
                    x.out = Math.min(m.dur, len);
                    long a = x.fadeIn;
                    x.fadeIn = x.fadeOut;
                    x.fadeOut = a;
                }
                x.srcDur = m.dur;
                x.out = Math.min(x.out, m.dur);
            });
            s.say("Done. Undo brings the original back.");
        });
    }
}
