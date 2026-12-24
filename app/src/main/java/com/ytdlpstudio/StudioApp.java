package com.ytdlpstudio;

import android.app.Application;

public final class StudioApp extends Application {
    static java.io.File crashFile(android.content.Context c) {
        return new java.io.File(c.getNoBackupFilesDir(), "crash.txt");
    }

    @Override
    public void onCreate() {
        super.onCreate();
        java.io.File[] left = Projects.root(this).listFiles((d, n) -> n.startsWith("tmp"));        // working copies from a run that was cut short
        if (left != null && left.length > 0) new Thread(() -> {
            for (java.io.File f : left) Storage.deleteTree(f);
        }).start();
        Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {        // kept on the phone and offered on the next start
            try (java.io.PrintWriter w = new java.io.PrintWriter(crashFile(this), "UTF-8")) {
                w.println("Android " + android.os.Build.VERSION.SDK_INT + ", " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
                e.printStackTrace(w);
            } catch (Exception ignored) {
            }
            if (old != null) old.uncaughtException(t, e);
        });
        Ui.init(this);
        DownloadService.channels(this);
        Storage.deleteTree(new java.io.File(getNoBackupFilesDir(), "edit"));   // leftovers from a killed session
        DownloadManager.get(this);   // starts unpacking yt-dlp / Python / FFmpeg in the background
    }
}
