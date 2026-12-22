package com.ytdlpstudio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.List;
import java.util.Locale;

/** Keeps downloads running while the app is in the background and shows progress in the notification shade. */
public final class DownloadService extends Service {
    private static final String CH_PROGRESS = "progress";
    private static final String CH_DONE = "done";
    private static final int ID_PROGRESS = 1;
    private static final int ID_DONE = 2;
    private static volatile boolean running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;

    static void start(Context c) {
        if (running) return;
        Intent i = new Intent(c, DownloadService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) {
            // Background-start restrictions: downloads still run while the app is open.
        }
    }

    static void channels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel p = new NotificationChannel(CH_PROGRESS, "Download progress", NotificationManager.IMPORTANCE_LOW);
        p.setShowBadge(false);
        nm.createNotificationChannel(p);
        nm.createNotificationChannel(new NotificationChannel(CH_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static Notification.Builder builder(Context c, String channel) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, channel) : new Notification.Builder(c);
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return b.setSmallIcon(R.drawable.ic_stat).setContentIntent(pi).setColor(Ui.ACCENT);
    }

    static void notifyFinished(Context c, int done, int failed, String login) {
        channels(c);
        if (done + failed == 0) return;
        String text = done + " finished" + (failed > 0 ? ", " + failed + " failed" : "");
        Notification n = builder(c, CH_DONE)
                .setContentTitle(login != null ? login : failed > 0 ? "Downloads finished with errors" : "Downloads complete")
                .setContentText(login != null ? "Tap to sign in and continue. " + text : text)
                .setAutoCancel(true)
                .build();
        try {
            c.getSystemService(NotificationManager.class).notify(ID_DONE, n);
        } catch (SecurityException ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        channels(this);
        Notification n = progressNotification();
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(ID_PROGRESS, n);
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ytdlpstudio:download");
        wake.acquire(6 * 60 * 60 * 1000L);
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (wm != null) {
            wifi = wm.createWifiLock(Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_HIGH_PERF : WifiManager.WIFI_MODE_FULL, "ytdlpstudio:wifi");
            wifi.acquire();
        }
        handler.postDelayed(tick, 1000);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            DownloadManager m = DownloadManager.get(DownloadService.this);
            if (!m.hasWork() && !EditEngine.busy()) {
                stopSelf();
                return;
            }
            try {
                getSystemService(NotificationManager.class).notify(ID_PROGRESS, progressNotification());
            } catch (SecurityException ignored) {
            }
            handler.postDelayed(this, 1000);
        }
    };

    private Notification progressNotification() {
        List<Job> list = DownloadManager.get(this).snapshot();
        int active = 0, queued = 0;
        double speed = 0, pct = 0;
        String first = "Preparing";
        for (Job j : list) {
            if (j.isActive()) {
                if (active == 0) first = j.shown();
                active++;
                speed += j.speed;
                pct += j.progress;
            } else if (j.status == Job.St.QUEUED) queued++;
        }
        int p = active > 0 ? (int) (pct / active) : 0;
        if (active == 0 && queued == 0 && EditEngine.busy()) {
            int ep = (int) EditEngine.statusPct;
            return builder(this, CH_PROGRESS)
                    .setContentTitle("Converting with FFmpeg")
                    .setContentText(EditEngine.status + ", " + ep + "%")
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setProgress(100, ep, ep == 0)
                    .build();
        }
        if (active == 0 && queued > 0 && !DownloadManager.get(this).online)
            return builder(this, CH_PROGRESS).setContentTitle("Waiting for a connection").setContentText(queued + (queued == 1 ? " download" : " downloads") + " will continue by themselves")
                    .setOngoing(true).setOnlyAlertOnce(true).build();
        String title = active <= 1 ? first : active + " downloads running";
        String text = String.format(Locale.US, "%d%%%s%s", p,
                speed > 0 ? ", " + Fmt.size(speed) + "/s" : "",
                queued > 0 ? ", " + queued + " queued" : "");
        return builder(this, CH_PROGRESS)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, p, active > 0 && p == 0)
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(tick);
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
