package com.ytdlpstudio;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/** Something slow, behind a sheet with a progress bar and a Cancel button. */
final class Work {
    interface Job<T> {
        T run(DoubleConsumer progress, BooleanSupplier stop) throws Exception;
    }

    interface Told<T> {
        T run(DoubleConsumer progress, BooleanSupplier stop, Consumer<String> say) throws Exception;
    }

    private Work() {
    }

    static <T> void run(Activity a, String name, Job<T> job, Consumer<T> done) {
        told(a, name, (p, s, say) -> job.run(p, s), done);
    }

    /** Like run, for jobs that also say what they're doing. */
    static <T> void told(Activity a, String name, Told<T> job, Consumer<T> done) {
        told(a, name, job, done, null);
    }

    /** end runs once when it's over in any way: finished, failed or cancelled. */
    static <T> void told(Activity a, String name, Told<T> job, Consumer<T> done, Runnable end) {
        Handler main = new Handler(Looper.getMainLooper());
        boolean[] stop = {false};
        Sheet s = new Sheet(a).title(name);
        ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        bar.setIndeterminateTintList(ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.LINE));
        bar.setMax(1000);
        bar.setIndeterminate(true);
        s.add(bar);
        TextView t = Ui.text(a, "", 14, Ui.MUTED, false);
        t.setVisibility(android.view.View.GONE);
        s.add(t);
        s.button("Cancel", 0, Btn.TONAL, null);
        s.onCancel(() -> {
            stop[0] = true;
            if (end != null) end.run();
        });
        s.show();
        new Thread(() -> {
            T r = null;
            String err = null;
            try {
                r = job.run(x -> main.post(() -> {
                    bar.setIndeterminate(false);
                    bar.setProgress((int) (x * 1000), true);
                }), () -> stop[0], w -> main.post(() -> {
                    t.setText(w);
                    t.setVisibility(android.view.View.VISIBLE);
                }));
            } catch (Exporter.Stopped e) {
                err = "";
            } catch (OutOfMemoryError e) {
                err = "The phone ran out of memory for this.";
            } catch (Exception e) {
                String m = String.valueOf(e.getMessage());
                err = m.contains("ENOSPC") ? "The phone is full. Free some space and try again." : m;
            }
            T ok = r;
            String bad = err;
            main.post(() -> {
                if (a.isDestroyed() || stop[0]) return;
                if (end != null) end.run();
                s.close(() -> {
                    if (bad == null) done.accept(ok);
                    else if (!bad.isEmpty()) {
                        Sheet q = new Sheet(a).title("That didn't work").message(bad);
                        q.button("OK", 0, Btn.PRIMARY, null);
                        q.show();
                    }
                });
            });
        }, "studio work").start();
    }
}
