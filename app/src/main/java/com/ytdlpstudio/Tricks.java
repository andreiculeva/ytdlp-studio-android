package com.ytdlpstudio;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/** Edits that need a new file: playing backwards, and freezing a moment. */
final class Tricks {
    private static final double PIECE = 2;

    private Tricks() {
    }

    /** Writes the used part of a clip backwards. Done in short pieces, because a whole clip wouldn't fit in memory. */
    static File reverse(Context c, Project.Clip k, File dir, DoubleConsumer progress, BooleanSupplier stop) throws IOException {
        double from = k.in / 1e6, len = (k.out - k.in) / 1e6;
        int n = Math.max(1, (int) Math.ceil(len / PIECE));
        File work = new File(dir, "rev-" + Project.newId()), out = new File(dir, Project.newId() + ".mp4");
        //noinspection ResultOfMethodCallIgnored
        work.mkdirs();
        try {
            StringBuilder list = new StringBuilder();
            for (int i = 0; i < n; i++) {
                int part = n - 1 - i;
                double a = from + part * PIECE, d = Math.min(PIECE, from + len - a);
                List<String> args = new ArrayList<>(Arrays.asList("-y", "-hide_banner", "-loglevel", "error", "-ss", EditEngine.ff(a), "-t", EditEngine.ff(d), "-i", k.path,
                        "-vf", "scale='trunc(min(1,1920/max(iw,ih))*iw/2)*2':'trunc(min(1,1920/max(iw,ih))*ih/2)*2',reverse", "-c:v", "libx264", "-preset", "ultrafast", "-crf", "17", "-pix_fmt", "yuv420p", "-g", "15"));
                if (k.hasAudio) args.addAll(Arrays.asList("-af", "areverse", "-c:a", "pcm_s16le"));
                else args.add("-an");
                File f = new File(work, i + ".mov");
                args.add(f.getPath());
                run(c, args, stop);
                list.append("file '").append(f.getPath()).append("'\n");
                progress.accept(.95 * (i + 1) / n);
            }
            File l = new File(work, "list.txt");
            try (FileWriter w = new FileWriter(l)) {
                w.write(list.toString());
            }
            List<String> args = new ArrayList<>(Arrays.asList("-y", "-hide_banner", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", l.getPath(), "-c:v", "copy"));
            if (k.hasAudio) args.addAll(Arrays.asList("-c:a", "aac", "-b:a", "224k"));
            args.addAll(Arrays.asList("-movflags", "+faststart", out.getPath()));
            run(c, args, stop);
            return out;
        } catch (IOException e) {
            Storage.deleteTree(out);
            throw e;
        } finally {
            Storage.deleteTree(work);
        }
    }

    /** Runs part of a file's sound through a filter. */
    static File sound(Context c, String path, String filter, long in, long len, File dir, DoubleConsumer progress, BooleanSupplier stop) throws IOException {
        File out = new File(dir, Project.newId() + ".m4a");
        try {
            run(c, new ArrayList<>(Arrays.asList("-y", "-hide_banner", "-loglevel", "error", "-ss", EditEngine.ff(in / 1e6), "-t", EditEngine.ff(len / 1e6), "-i", path, "-vn", "-map", "0:a:0",
                    "-af", filter, "-ar", "48000", "-ac", "2", "-c:a", "aac", "-b:a", "256k", "-movflags", "+faststart", out.getPath())), stop);
            return out;
        } catch (IOException e) {
            Storage.deleteTree(out);
            throw e;
        }
    }

    private static void run(Context c, List<String> args, BooleanSupplier stop) throws IOException {
        Object tag = new Object();
        Thread t = new Thread(() -> {
            try {
                while (true) {
                    Thread.sleep(150);
                    if (stop.getAsBoolean()) EditEngine.cancel(tag);
                }
            } catch (InterruptedException ignored) {
            }
        });
        t.start();
        String err = EditEngine.run(c, tag, args, null, x -> {
        });
        t.interrupt();
        if (stop.getAsBoolean()) throw new Exporter.Stopped();
        if (err != null) throw new IOException(err);
    }

    /** Saves the picture at a moment of the file. */
    static File still(Context c, String path, long at, int h, File dir) throws Exception {
        byte[] png = EditEngine.frame(c, path, at / 1e6, h);
        if (png.length == 0) throw new IOException("That moment couldn't be captured.");
        File f = new File(dir, Project.newId() + ".png");
        try (FileOutputStream os = new FileOutputStream(f)) {
            os.write(png);
        }
        return f;
    }
}
