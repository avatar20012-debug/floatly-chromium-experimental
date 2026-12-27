package com.pally.floatinginst;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.webkit.MimeTypeMap;

import java.util.Locale;

/** User-actionable completion notifications; files open only after the notification is tapped. */
public final class DownloadNotifications {
    private static final String CHANNEL_ID = "download_complete_channel";
    private DownloadNotifications() { }

    public static void notifyCompleted(Context context, long downloadKey, String fileName,
                                       String mimeType, Uri contentUri) {
        if (context == null || contentUri == null) return;
        Context app = context.getApplicationContext();
        ensureChannel(app);

        String safeName = fileName == null || fileName.trim().isEmpty()
                ? DownloadNames.DEFAULT_NAME : fileName;
        boolean apk = DownloadOpenPolicy.isApk(safeName, mimeType);
        String type = resolveMimeType(safeName, mimeType, apk);

        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(contentUri, type);
        view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent openIntent = apk ? view : Intent.createChooser(
                view, app.getString(R.string.notif_download_open));
        openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);

        int notificationId = notificationId(downloadKey);
        PendingIntent openPendingIntent = PendingIntent.getActivity(
                app, notificationId, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notif_download)
                .setContentTitle(app.getString(R.string.notif_download_complete_title))
                .setContentText(app.getString(R.string.notif_download_complete_text, safeName))
                .setStyle(new Notification.BigTextStyle()
                        .bigText(app.getString(R.string.notif_download_complete_text, safeName)))
                .setContentIntent(openPendingIntent)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(app, R.drawable.ic_notif_download),
                        app.getString(R.string.notif_download_open), openPendingIntent).build())
                .setAutoCancel(true)
                .setOngoing(false)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .build();

        try {
            NotificationManager manager = (NotificationManager) app.getSystemService(
                    Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.notify(notificationId, notification);
        } catch (SecurityException ignored) {
            // Android 13+ may hide notifications when the user has denied notification permission.
        }
    }

    private static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(
                Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_download_complete_channel),
                NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription(context.getString(R.string.notif_download_complete_channel));
        manager.createNotificationChannel(channel);
    }

    private static String resolveMimeType(String fileName, String mimeType, boolean apk) {
        if (apk) return "application/vnd.android.package-archive";
        if (mimeType != null) {
            String normalized = mimeType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
            if (!normalized.isEmpty() && !"application/octet-stream".equals(normalized)) {
                return normalized;
            }
        }
        int dot = fileName.lastIndexOf('.');
        if (dot >= 0 && dot < fileName.length() - 1) {
            String fromExtension = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                    fileName.substring(dot + 1).toLowerCase(Locale.ROOT));
            if (fromExtension != null && !fromExtension.isEmpty()) return fromExtension;
        }
        return "*/*";
    }

    private static int notificationId(long key) {
        return 30000 + (int) (key & 0x3FFFFFFFL);
    }
}
