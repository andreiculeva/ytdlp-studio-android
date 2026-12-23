package com.ytdlpstudio;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.common.moduleinstall.ModuleInstall;
import com.google.android.gms.common.moduleinstall.ModuleInstallClient;
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenter;
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions;

import java.nio.FloatBuffer;
import java.util.function.Consumer;

/** Finds the people, animals or things a photo is about. Runs on the phone; the picture is never sent anywhere. */
final class Cutter {
    interface Found {
        /** 0..1 for each point of a w x h picture. */
        void mask(FloatBuffer m, int w, int h);
    }

    private Cutter() {
    }

    /** All callbacks arrive on the main thread. fail(null) means this phone doesn't have the needed Google services. */
    static void run(Context c, Bitmap b, Consumer<String> status, Found done, Consumer<String> fail) {
        Handler main = new Handler(Looper.getMainLooper());
        try {
            if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c) != 0) {
                fail.accept(null);
                return;
            }
            SubjectSegmenter s = SubjectSegmentation.getClient(new SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build());
            ModuleInstallClient m = ModuleInstall.getClient(c);
            Consumer<String> over = e -> {
                s.close();
                fail.accept(e);
            };
            m.areModulesAvailable(s).addOnSuccessListener(r -> {
                if (r.areModulesAvailable()) {
                    process(s, b, done, over);
                    return;
                }
                status.accept("Getting the cut-out tool from Google. This happens only once.");
                m.installModules(ModuleInstallRequest.newBuilder().addApi(s).build())
                        .addOnSuccessListener(x -> await(main, m, s, b, 45, done, over))
                        .addOnFailureListener(e -> over.accept(null));
            }).addOnFailureListener(e -> over.accept(null));
        } catch (RuntimeException | LinkageError e) {
            fail.accept(null);
        }
    }

    private static void await(Handler main, ModuleInstallClient m, SubjectSegmenter s, Bitmap b, int tries, Found done, Consumer<String> fail) {
        m.areModulesAvailable(s).addOnSuccessListener(r -> {
            if (r.areModulesAvailable()) process(s, b, done, fail);
            else if (tries == 0) fail.accept("The cut-out tool is still downloading. Check the connection and try again in a minute.");
            else main.postDelayed(() -> await(main, m, s, b, tries - 1, done, fail), 1500);
        }).addOnFailureListener(e -> fail.accept(null));
    }

    private static void process(SubjectSegmenter s, Bitmap b, Found done, Consumer<String> fail) {
        s.process(InputImage.fromBitmap(b, 0)).addOnSuccessListener(r -> {
            FloatBuffer f = r.getForegroundConfidenceMask();
            if (f == null || f.capacity() < b.getWidth() * b.getHeight()) {
                fail.accept("No clear subject was found. Use the brush, the outline or the wand instead.");
                return;
            }
            float most = 0;
            for (int i = 0; i < b.getWidth() * b.getHeight(); i += 7) most = Math.max(most, f.get(i));
            if (most < .5f) fail.accept("No clear subject was found. Use the brush, the outline or the wand instead.");
            else done.mask(f, b.getWidth(), b.getHeight());
        }).addOnFailureListener(e -> fail.accept("The subject couldn't be found: " + e.getMessage()));
    }

    /** For many pictures in a row, on a worker thread: waits for each answer. */
    static final class Many implements java.io.Closeable {
        private final SubjectSegmenter s;
        private float[] last;

        private Many(SubjectSegmenter s) {
            this.s = s;
        }

        /** null when this phone lacks the Google services for it. */
        static Many open(Context c, Consumer<String> say, java.util.function.BooleanSupplier stop) throws java.io.IOException {
            try {
                if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c) != 0) return null;
                SubjectSegmenter s = SubjectSegmentation.getClient(new SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build());
                ModuleInstallClient m = ModuleInstall.getClient(c);
                Boolean there = there(m, s);
                if (there == null) {
                    s.close();
                    return null;
                }
                if (!there) {
                    say.accept("Getting the cut-out tool from Google. This happens only once.");
                    m.installModules(ModuleInstallRequest.newBuilder().addApi(s).build());
                    for (int i = 0; i < 60 && !Boolean.TRUE.equals(there); i++) {
                        android.os.SystemClock.sleep(1500);
                        if (stop.getAsBoolean()) {
                            s.close();
                            throw new Exporter.Stopped();
                        }
                        there = there(m, s);
                    }
                    if (!Boolean.TRUE.equals(there)) {
                        s.close();
                        throw new java.io.IOException("The cut-out tool is still downloading. Check the connection and try again in a minute, or make the sticker without cutting out the subject.");
                    }
                }
                return new Many(s);
            } catch (RuntimeException | LinkageError e) {
                return null;
            }
        }

        private static Boolean there(ModuleInstallClient m, SubjectSegmenter s) {
            java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
            Boolean[] r = {null};
            m.areModulesAvailable(s).addOnSuccessListener(x -> {
                r[0] = x.areModulesAvailable();
                l.countDown();
            }).addOnFailureListener(e -> l.countDown());
            await(l);
            return r[0];
        }

        private static void await(java.util.concurrent.CountDownLatch l) {
            try {
                l.await(25, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                // treated as no answer
            }
        }

        /** How much each point belongs to the subject, 0..1. Steadied over time so the edge doesn't flicker; null = none found yet. */
        float[] mask(Bitmap b) {
            java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
            int n = b.getWidth() * b.getHeight();
            float[][] r = {null};
            s.process(InputImage.fromBitmap(b, 0)).addOnSuccessListener(x -> {
                FloatBuffer f = x.getForegroundConfidenceMask();
                if (f != null && f.capacity() >= n) {
                    float[] v = new float[n];
                    f.rewind();
                    f.get(v);
                    r[0] = v;
                }
                l.countDown();
            }).addOnFailureListener(e -> l.countDown());
            await(l);
            float[] v = r[0];
            float most = 0;
            if (v != null) for (int i = 0; i < n; i += 7) most = Math.max(most, v[i]);
            if (v == null || most < .4f) return last;                  // lost for a moment: keep the last outline
            if (last != null && last.length == n) for (int i = 0; i < n; i++) v[i] = v[i] * .7f + last[i] * .3f;
            last = v;
            return v;
        }

        @Override
        public void close() {
            s.close();
        }
    }
}
