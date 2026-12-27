package com.pally.floatinginst;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Window;
import android.view.WindowManager;

import java.util.ArrayDeque;
import java.util.Queue;

/** Shows a queued, on-screen choice after a download; dismissing never deletes the file. */
public final class DownloadCompletionPrompt {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Queue<Entry> QUEUE = new ArrayDeque<>();
    private static boolean showing;

    private static final class Entry {
        final Context context;
        final String fileName;
        final Runnable open;
        Entry(Context context, String fileName, Runnable open) {
            this.context = context;
            this.fileName = fileName;
            this.open = open;
        }
    }

    private DownloadCompletionPrompt() { }

    public static void enqueue(Context context, String fileName, Runnable openAction) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        MAIN.post(() -> {
            QUEUE.add(new Entry(app, fileName, openAction));
            showNext();
        });
    }

    private static void showNext() {
        if (showing || QUEUE.isEmpty()) return;
        Entry entry = QUEUE.poll();
        if (!Settings.canDrawOverlays(entry.context)) return;

        AlertDialog dialog = new AlertDialog.Builder(entry.context, R.style.DarkDialogTheme)
                .setTitle(R.string.notif_download_complete_title)
                .setMessage(entry.context.getString(R.string.download_complete_prompt_message,
                        entry.fileName != null ? entry.fileName : DownloadNames.DEFAULT_NAME))
                .setPositiveButton(R.string.open, (d, which) -> {
                    if (entry.open != null) {
                        try { entry.open.run(); } catch (Exception ignored) { }
                    }
                })
                .setNegativeButton(R.string.cancel, (d, which) -> { })
                .create();
        Window window = dialog.getWindow();
        if (window != null) {
            try { window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY); }
            catch (Exception ignored) { }
        }
        dialog.setOnDismissListener(d -> {
            showing = false;
            MAIN.postDelayed(DownloadCompletionPrompt::showNext, 800L);
        });
        showing = true;
        try {
            dialog.show();
            Window shown = dialog.getWindow();
            if (shown != null) {
                shown.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                shown.setDimAmount(0.35f);
            }
        } catch (Exception e) {
            showing = false;
            MAIN.postDelayed(DownloadCompletionPrompt::showNext, 800L);
        }
    }
}
