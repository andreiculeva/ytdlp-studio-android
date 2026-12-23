package com.ytdlpstudio;

import android.app.Activity;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;
import java.util.function.Consumer;

/** Records up to ten seconds from the microphone. The permission must already be there. */
final class MicSheet {
    private MediaRecorder mic;
    private long since;

    static void show(Activity a, Consumer<File> done) {
        new MicSheet(a, done);
    }

    private MicSheet(Activity a, Consumer<File> done) {
        Handler main = new Handler(Looper.getMainLooper());
        File f = new File(a.getCacheDir(), "rec-" + Project.newId() + ".m4a");
        Sheet s = new Sheet(a).title("Record a sound");
        LinearLayout box = Ui.column(a);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout b = new FrameLayout(a);
        b.setBackground(Ui.round(a, Ui.RED, 38));
        ImageView ic = Ui.icon(a, R.drawable.ic_mic, Ui.BG, 30);
        b.addView(ic, new FrameLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30), Gravity.CENTER));
        Ui.press(b);
        Ui.describe(b, "Record");
        box.addView(b, Ui.margins(Ui.lp(Ui.dp(a, 76), Ui.dp(a, 76)), a, 0, 12, 0, 0));
        TextView t = Ui.text(a, "Tap to start, and tap again to stop. Ten seconds at most.", 14, Ui.MUTED, false);
        t.setGravity(Gravity.CENTER);
        box.addView(t, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 0, 18, 0, 12));
        s.add(box);
        Runnable[] tick = {null};
        Consumer<Boolean> end = keep -> {
            if (mic == null) return;
            MediaRecorder m = mic;
            mic = null;
            main.removeCallbacks(tick[0]);
            boolean ok = true;
            try {
                m.stop();
            } catch (RuntimeException e) {
                ok = false;                                     // stopped before anything was captured
            }
            m.release();
            if (keep && ok && Projects.look(f) != null) s.close(() -> done.accept(f));
            else {
                Storage.deleteTree(f);
                Ui.setIcon(ic, R.drawable.ic_mic, Ui.BG);
                t.setText("Nothing was recorded. Hold on a little longer next time.");
            }
        };
        tick[0] = () -> {
            if (mic == null) return;
            long k = (System.currentTimeMillis() - since) / 100;
            t.setText(String.format(Locale.US, "Recording  %d.%d s", k / 10, k % 10));
            if (k >= 98) end.accept(true);
            else main.postDelayed(tick[0], 100);
        };
        b.setOnClickListener(v -> {
            Ui.tick(v);
            if (mic != null) {
                end.accept(true);
                return;
            }
            MediaRecorder m = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(a) : new MediaRecorder();
            try {
                m.setAudioSource(MediaRecorder.AudioSource.MIC);
                m.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                m.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
                m.setAudioSamplingRate(48000);
                m.setAudioEncodingBitRate(128_000);
                m.setOutputFile(f.getPath());
                m.prepare();
                m.start();
            } catch (Exception e) {
                m.release();
                t.setText("The microphone is busy or unavailable. Close other apps that use it and try again.");
                return;
            }
            mic = m;
            since = System.currentTimeMillis();
            Ui.setIcon(ic, R.drawable.ic_square, Ui.BG);
            main.postDelayed(tick[0], 100);
        });
        s.onCancel(() -> end.accept(false));
        s.show();
    }
}
