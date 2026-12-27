package com.pally.floatinginst;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Emits a Floatly completion notification only for a successful download owned by the app. */
public final class DownloadCompletionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) {
            return;
        }
        long managerId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
        if (managerId < 0L) return;

        SystemDownloads.Item item = SystemDownloads.getInstance(context)
                .completedItemByManagerId(managerId);
        if (item == null || item.contentUri == null) return;
        SystemDownloads.Item promptItem = item.copy();
        DownloadCompletionPrompt.enqueue(context, promptItem.fileName,
                () -> SystemDownloads.getInstance(context).openFile(context, promptItem, null));
        DownloadNotifications.notifyCompleted(context, managerId, item.fileName,
                item.mimeType, item.contentUri);
    }
}
