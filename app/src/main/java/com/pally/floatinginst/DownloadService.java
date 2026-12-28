package com.pally.floatinginst;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.text.BidiFormatter;

/**
 * Foreground service (dataSync) that displays a persistent notification
 * while downloads are queued or running, and stops automatically when idle.
 */
public final class DownloadService extends Service {

    private static final String CHANNEL_ID = "downloads_channel";
    private static final int NOTIF_ID = 2002;
    private static final String ACTION_SYNC = "com.pally.floatinginst.DOWNLOAD_SYNC";

    private static volatile DownloadService runningInstance;
    private long lastNotifUpdateMs = 0L;

    public static void sync(Context context) {
        Context app = context.getApplicationContext();
        int active = Downloads.getInstance(app).activeCount();
        if (active > 0) {
            Intent i = new Intent(app, DownloadService.class);
            i.setAction(ACTION_SYNC);
            try {
                app.startForegroundService(i);
            } catch (Exception ignored) {
            }
        } else {
            DownloadService svc = runningInstance;
            if (svc != null) {
                svc.stopSelfSafely();
            }
        }
    }

    public static void updateProgressIfRunning(Context context) {
        DownloadService svc = runningInstance;
        if (svc == null) return;
        long now = System.currentTimeMillis();
        if (now - svc.lastNotifUpdateMs < 600L) return;
        svc.lastNotifUpdateMs = now;
        svc.refreshNotification();
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleController.wrapForServices(newBase));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        runningInstance = this;
        ensureChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        int active = Downloads.getInstance(this).activeCount();
        if (active <= 0) {
            stopSelfSafely();
            return START_NOT_STICKY;
        }
        Notification n = buildNotification(active, Downloads.getInstance(this).overallActiveProgress());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_ID, n);
        }
        return START_NOT_STICKY;
    }

    private void refreshNotification() {
        Downloads mgr = Downloads.getInstance(this);
        int active = mgr.activeCount();
        if (active <= 0) {
            stopSelfSafely();
            return;
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification(active, mgr.overallActiveProgress()));
        }
    }

    private void stopSelfSafely() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (Exception ignored) {
        }
        stopSelf();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (runningInstance == this) {
            runningInstance = null;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void ensureChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_download_channel),
                NotificationManager.IMPORTANCE_LOW
        );
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification(int activeCount, int progressPercent) {
        BidiFormatter bidi = BidiFormatter.getInstance(true);
        String countStr = bidi.unicodeWrap(String.valueOf(activeCount));
        String contentText;
        if (progressPercent >= 0) {
            String pctStr = bidi.unicodeWrap(progressPercent + "%");
            contentText = "عدد التحميلات الشغالة: " + countStr + " • " + pctStr;
        } else {
            contentText = "عدد التحميلات الشغالة: " + countStr;
        }

        Intent openApp = new Intent(this, MainActivity.class);
        openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(
                this, 201, openApp, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notif_download)
                .setContentTitle(getString(R.string.notif_download_title))
                .setContentText(contentText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi);

        if (progressPercent >= 0) {
            b.setProgress(100, progressPercent, false);
        } else {
            b.setProgress(100, 0, true);
        }
        return b.build();
    }
}
