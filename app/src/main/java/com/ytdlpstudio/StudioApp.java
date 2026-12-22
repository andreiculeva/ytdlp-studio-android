package com.ytdlpstudio;

import android.app.Application;

public final class StudioApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Ui.init(this);
        DownloadService.channels(this);
        Storage.deleteTree(new java.io.File(getNoBackupFilesDir(), "edit"));   // leftovers from a killed session
        DownloadManager.get(this);   // starts unpacking yt-dlp / Python / FFmpeg in the background
    }
}
