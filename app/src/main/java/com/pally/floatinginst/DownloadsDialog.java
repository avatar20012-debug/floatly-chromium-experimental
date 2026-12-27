package com.pally.floatinginst;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.BidiFormatter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Compact unified view of Floatly's resumable manager and older Android DownloadManager entries. */
public final class DownloadsDialog implements Downloads.Listener {
    private final Context context;
    private final SystemDownloads legacyDownloads;
    private final Downloads internalDownloads;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable beforeExternalLaunch;
    private AlertDialog dialog;
    private LinearLayout list;
    private boolean open;
    private boolean listening;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (open) {
                render();
                handler.postDelayed(this, 900L);
            }
        }
    };

    private static final class Row {
        final long createdAt;
        final DownloadItem internal;
        final SystemDownloads.Item legacy;
        Row(DownloadItem item) { createdAt = item.createdAt; internal = item; legacy = null; }
        Row(SystemDownloads.Item item) { createdAt = item.createdAt; internal = null; legacy = item; }
    }

    public DownloadsDialog(Context context) { this(context, null); }

    public DownloadsDialog(Context context, Runnable beforeExternalLaunch) {
        this.context = context;
        this.legacyDownloads = SystemDownloads.getInstance(context);
        this.internalDownloads = Downloads.getInstance(context);
        this.beforeExternalLaunch = beforeExternalLaunch;
    }

    public void show() {
        if (open && dialog != null && dialog.isShowing()) {
            render();
            return;
        }
        float density = context.getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(LocaleController.isArabic(context)
                ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        root.setBackgroundColor(context.getColor(R.color.bg_card));
        root.setPadding(dp(14, density), dp(12, density), dp(14, density), dp(10, density));

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(context);
        title.setText(R.string.downloads_title);
        title.setTextColor(context.getColor(R.color.primary));
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        Button folder = makeButton(context.getString(R.string.folder), density);
        folder.setOnClickListener(v -> legacyDownloads.openDownloadsFolder(context));
        header.addView(folder);
        Button close = makeButton(context.getString(R.string.btn_close), density);
        close.setOnClickListener(v -> dismiss());
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(-2, dp(34, density));
        closeLp.setMarginStart(dp(5, density));
        header.addView(close, closeLp);
        root.addView(header);

        ScrollView scroll = new ScrollView(context);
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ViewGroup.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(-1, dp(370, density));
        scrollLp.topMargin = dp(9, density);
        root.addView(scroll, scrollLp);

        dialog = new AlertDialog.Builder(context, R.style.DarkDialogTheme).setView(root).create();
        dialog.setOnDismissListener(v -> stopListening());
        try {
            Window window = dialog.getWindow();
            if (window != null && android.provider.Settings.canDrawOverlays(context)) {
                window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
            }
        } catch (Exception ignored) { }
        open = true;
        startListening();
        render();
        try {
            dialog.show();
            handler.postDelayed(refresh, 900L);
        } catch (Exception e) {
            stopListening();
        }
    }

    public void dismiss() {
        stopListening();
        if (dialog != null && dialog.isShowing()) {
            try { dialog.dismiss(); } catch (Exception ignored) { }
        }
    }

    @Override public void onDownloadsChanged() {
        if (open) render();
    }

    private void startListening() {
        if (!listening) {
            internalDownloads.addListener(this);
            listening = true;
        }
    }

    private void stopListening() {
        open = false;
        handler.removeCallbacks(refresh);
        if (listening) {
            internalDownloads.removeListener(this);
            listening = false;
        }
    }

    private void render() {
        if (!open || list == null) return;
        list.removeAllViews();
        float density = context.getResources().getDisplayMetrics().density;
        List<Row> rows = new ArrayList<>();
        for (DownloadItem item : internalDownloads.listSnapshot()) rows.add(new Row(item));
        for (SystemDownloads.Item item : legacyDownloads.listSnapshot()) rows.add(new Row(item));
        Collections.sort(rows, (a, b) -> Long.compare(b.createdAt, a.createdAt));
        if (rows.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText(R.string.downloads_empty);
            empty.setTextColor(context.getColor(R.color.text_muted));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(34, density), 0, dp(34, density));
            list.addView(empty);
            return;
        }
        for (Row row : rows) list.addView(row.internal != null
                ? buildInternalRow(row.internal, density) : buildLegacyRow(row.legacy, density));
    }

    private View buildInternalRow(DownloadItem item, float density) {
        LinearLayout card = baseCard(density);
        addName(card, item.fileName, density);
        TextView status = addStatus(card, internalStatusText(item), colorFor(item.status), density);
        if (item.isActive()) addProgress(card, item.downloadedBytes, item.totalBytes, density);
        LinearLayout actions = newActions(card, density);
        String state = item.status;
        if (DownloadItem.STATUS_RUNNING.equals(state) || DownloadItem.STATUS_QUEUED.equals(state)) {
            addAction(actions, R.string.pause, density, () -> internalDownloads.pause(item.id));
            addAction(actions, R.string.cancel, density, () -> internalDownloads.cancel(item.id));
        } else if (DownloadItem.STATUS_PAUSED.equals(state)) {
            addAction(actions, R.string.resume, density, () -> internalDownloads.resume(item.id));
            addAction(actions, R.string.delete, density, () -> internalDownloads.remove(item.id));
        } else if (DownloadItem.STATUS_CHOICE.equals(state)) {
            addAction(actions, R.string.retry, density, () -> internalDownloads.restartFromScratch(item.id));
            addAction(actions, R.string.delete, density, () -> internalDownloads.remove(item.id));
        } else if (DownloadItem.STATUS_FAILED.equals(state) || DownloadItem.STATUS_CANCELLED.equals(state)) {
            if (item.canResumeFromFailure()) {
                addAction(actions, R.string.resume, density, () -> internalDownloads.resume(item.id));
            } else {
                addAction(actions, R.string.retry, density, () -> internalDownloads.restartFromScratch(item.id));
            }
            addAction(actions, R.string.delete, density, () -> internalDownloads.remove(item.id));
        } else if (DownloadItem.STATUS_DONE.equals(state)) {
            addAction(actions, R.string.open, density, () -> {
                dismiss();
                if (beforeExternalLaunch != null) beforeExternalLaunch.run();
                internalDownloads.openFile(context, item);
            });
            addAction(actions, R.string.share, density, () -> {
                dismiss();
                if (beforeExternalLaunch != null) beforeExternalLaunch.run();
                internalDownloads.shareFile(context, item);
            });
            addAction(actions, R.string.delete, density, () -> internalDownloads.remove(item.id));
        }
        if (item.message != null && !item.message.isEmpty()
                && (DownloadItem.STATUS_FAILED.equals(state) || DownloadItem.STATUS_PAUSED.equals(state)
                || DownloadItem.STATUS_CHOICE.equals(state))) {
            TextView msg = new TextView(context);
            msg.setText(item.message);
            msg.setTextColor(context.getColor(R.color.text_muted));
            msg.setTextSize(11);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(3, density);
            card.addView(msg, lp);
        }
        if (status != null && item.isActive() && item.bytesPerSecond > 0) {
            status.setText(internalStatusText(item));
        }
        return card;
    }

    private View buildLegacyRow(SystemDownloads.Item item, float density) {
        LinearLayout card = baseCard(density);
        addName(card, item.fileName, density);
        addStatus(card, legacyStatusText(item), colorFor(item.status), density);
        if (SystemDownloads.RUNNING.equals(item.status) || SystemDownloads.QUEUED.equals(item.status)) {
            addProgress(card, item.downloadedBytes, item.totalBytes, density);
        }
        LinearLayout actions = newActions(card, density);
        String state = item.status;
        if (SystemDownloads.RUNNING.equals(state) || SystemDownloads.QUEUED.equals(state)) {
            addAction(actions, R.string.pause, density, () -> legacyDownloads.pause(item.id));
            addAction(actions, R.string.cancel, density, () -> legacyDownloads.cancel(item.id));
        } else if (SystemDownloads.PAUSED.equals(state)) {
            addAction(actions, R.string.resume, density, () -> legacyDownloads.resume(item.id));
            addAction(actions, R.string.cancel, density, () -> legacyDownloads.cancel(item.id));
            addAction(actions, R.string.delete, density, () -> legacyDownloads.remove(item.id));
        } else if (SystemDownloads.FAILED.equals(state) || SystemDownloads.CANCELLED.equals(state)) {
            addAction(actions, R.string.retry, density, () -> legacyDownloads.retry(item.id));
            addAction(actions, R.string.delete, density, () -> legacyDownloads.remove(item.id));
        } else if (SystemDownloads.DONE.equals(state)) {
            addAction(actions, R.string.open, density, () -> {
                dismiss();
                legacyDownloads.openFile(context, item, beforeExternalLaunch);
            });
            addAction(actions, R.string.share, density, () -> {
                dismiss();
                legacyDownloads.share(context, item, beforeExternalLaunch);
            });
            addAction(actions, R.string.delete, density, () -> legacyDownloads.remove(item.id));
        }
        if (item.message != null && !item.message.isEmpty()
                && (SystemDownloads.FAILED.equals(state) || SystemDownloads.PAUSED.equals(state))) {
            TextView msg = new TextView(context);
            msg.setText(item.message);
            msg.setTextColor(context.getColor(R.color.text_muted));
            msg.setTextSize(11);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(3, density);
            card.addView(msg, lp);
        }
        return card;
    }

    private LinearLayout baseCard(float density) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_field);
        card.setPadding(dp(10, density), dp(8, density), dp(10, density), dp(8, density));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(7, density);
        card.setLayoutParams(lp);
        return card;
    }

    private void addName(LinearLayout card, String fileName, float density) {
        TextView name = new TextView(context);
        name.setText(BidiFormatter.getInstance(true).unicodeWrap(fileName != null ? fileName : DownloadNames.DEFAULT_NAME));
        name.setTextColor(context.getColor(R.color.text_primary));
        name.setTextSize(14);
        name.setTypeface(null, Typeface.BOLD);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        card.addView(name);
    }

    private TextView addStatus(LinearLayout card, String text, int color, float density) {
        TextView status = new TextView(context);
        status.setText(text);
        status.setTextSize(12);
        status.setTextColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(4, density);
        card.addView(status, lp);
        return status;
    }

    private void addProgress(LinearLayout card, long downloaded, long total, float density) {
        ProgressBar bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(total > 0 ? (int) Math.min(100, downloaded * 100 / total) : 0);
        bar.setIndeterminate(total <= 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(5, density));
        lp.topMargin = dp(5, density);
        card.addView(bar, lp);
    }

    private LinearLayout newActions(LinearLayout card, float density) {
        LinearLayout actions = new LinearLayout(context);
        actions.setGravity(Gravity.START);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6, density);
        card.addView(actions, lp);
        return actions;
    }

    private String internalStatusText(DownloadItem item) {
        String status;
        if (DownloadItem.STATUS_RUNNING.equals(item.status)) status = context.getString(R.string.status_running);
        else if (DownloadItem.STATUS_QUEUED.equals(item.status)) status = context.getString(R.string.status_queued);
        else if (DownloadItem.STATUS_PAUSED.equals(item.status)) status = context.getString(R.string.status_paused);
        else if (DownloadItem.STATUS_DONE.equals(item.status)) status = context.getString(R.string.status_done);
        else if (DownloadItem.STATUS_CANCELLED.equals(item.status)) status = context.getString(R.string.status_cancelled);
        else status = context.getString(R.string.status_failed);
        status = addSizeAndPercent(status, item.downloadedBytes, item.totalBytes, item.isActive());
        if (item.isActive() && item.bytesPerSecond > 0) {
            status += " · " + context.getString(R.string.download_speed_value, formatBytes(item.bytesPerSecond));
        }
        return status;
    }

    private String legacyStatusText(SystemDownloads.Item item) {
        String status;
        if (SystemDownloads.RUNNING.equals(item.status)) status = context.getString(R.string.status_running);
        else if (SystemDownloads.QUEUED.equals(item.status)) status = context.getString(R.string.status_queued);
        else if (SystemDownloads.PAUSED.equals(item.status)) status = context.getString(R.string.status_paused);
        else if (SystemDownloads.DONE.equals(item.status)) status = context.getString(R.string.status_done);
        else if (SystemDownloads.CANCELLED.equals(item.status)) status = context.getString(R.string.status_cancelled);
        else status = context.getString(R.string.status_failed);
        return addSizeAndPercent(status, item.downloadedBytes, item.totalBytes,
                SystemDownloads.RUNNING.equals(item.status) || SystemDownloads.QUEUED.equals(item.status));
    }

    private String addSizeAndPercent(String status, long downloaded, long total, boolean active) {
        if (total > 0) {
            status += " · " + formatBytes(downloaded) + " / " + formatBytes(total);
            if (active) status += " · " + Math.min(100, downloaded * 100 / total) + "%";
        } else if (downloaded > 0) status += " · " + formatBytes(downloaded);
        else if (context.getString(R.string.status_done).equals(status)) status += " · " + context.getString(R.string.unknown_size);
        return status;
    }

    private int colorFor(String status) {
        if (DownloadItem.STATUS_DONE.equals(status) || SystemDownloads.DONE.equals(status)) {
            return context.getColor(R.color.primary);
        }
        if (DownloadItem.STATUS_FAILED.equals(status) || DownloadItem.STATUS_CANCELLED.equals(status)
                || SystemDownloads.FAILED.equals(status) || SystemDownloads.CANCELLED.equals(status)) {
            return context.getColor(R.color.danger);
        }
        return context.getColor(R.color.text_muted);
    }

    private void addAction(LinearLayout parent, int label, float density, Runnable action) {
        Button button = makeButton(context.getString(label), density);
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(32, density));
        if (parent.getChildCount() > 0) lp.setMarginStart(dp(5, density));
        parent.addView(button, lp);
    }

    private Button makeButton(String text, float density) {
        Button button = new Button(context);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(context.getColor(R.color.text_primary));
        button.setBackgroundResource(R.drawable.bg_btn_secondary);
        button.setTextSize(11);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(dp(8, density), 0, dp(8, density), 0);
        return button;
    }

    private static int dp(int value, float density) { return Math.round(value * density); }

    private static String formatBytes(long value) {
        if (value < 1024) return value + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double scaled = value;
        int index = -1;
        do { scaled /= 1024; index++; } while (scaled >= 1024 && index < units.length - 1);
        return String.format(Locale.US, "%.1f %s", scaled, units[index]);
    }
}
