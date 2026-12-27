package com.pally.floatinginst;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/** Confirmation step before handing a URL to Android DownloadManager. */
public final class DownloadConfirmDialog {
    private DownloadConfirmDialog() { }

    public static void show(Context context, String url, String userAgent,
                            String contentDisposition, String mimeType,
                            String referer, long contentLength) {
        if (context == null || url == null || url.trim().isEmpty()) return;

        // When the user disabled the prompt, honor that choice and start immediately.
        if (!AppPreferences.askBeforeDownload(context)) {
            Downloads.getInstance(context).enqueue(
                    url, userAgent, contentDisposition, mimeType, referer);
            return;
        }

        float density = context.getResources().getDisplayMetrics().density;
        String host = Uri.parse(url).getHost();
        if (host == null || host.trim().isEmpty()) host = url;
        final String sourceHost = host;
        String initialName = DownloadNames.resolve(url, contentDisposition, mimeType);
        if (initialName == null || initialName.trim().isEmpty()) {
            initialName = url;
        }
        final String fallbackName = initialName;
        String initialSize = contentLength > 0
                ? formatBytes(contentLength)
                : context.getString(R.string.unknown_size);

        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22, density), dp(22, density), dp(22, density), dp(20, density));
        box.setBackgroundResource(R.drawable.bg_dialog);

        TextView title = new TextView(context);
        title.setText(R.string.download_confirm_title);
        title.setTextColor(context.getColor(R.color.text_primary));
        title.setTextSize(21);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(LocaleController.isArabic(context) ? Gravity.RIGHT : Gravity.LEFT);
        title.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.bottomMargin = dp(18, density);
        box.addView(title, titleParams);

        addDetail(context, box, R.string.download_file_label,
                fallbackName, density);
        addDetail(context, box, R.string.download_size_label,
                initialSize, density);
        addDetail(context, box, R.string.download_source_label, sourceHost, density);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsParams.topMargin = dp(18, density);

        Button cancel = new Button(context);
        cancel.setText(R.string.cancel);
        cancel.setAllCaps(false);
        cancel.setTextSize(16);
        cancel.setTypeface(null, Typeface.BOLD);
        cancel.setTextColor(context.getColor(R.color.text_primary));
        cancel.setBackgroundResource(R.drawable.bg_download_cancel);

        Button download = new Button(context);
        download.setText(R.string.download_button);
        download.setAllCaps(false);
        download.setTextSize(16);
        download.setTypeface(null, Typeface.BOLD);
        boolean night = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        download.setTextColor(night ? Color.rgb(12, 14, 23) : Color.WHITE);
        download.setBackgroundResource(R.drawable.bg_download_primary);

        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                0, dp(52, density), 1f);
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                buttonParams.width, buttonParams.height, buttonParams.weight);
        cancelParams.setMargins(0, 0, dp(10, density), 0);
        LinearLayout.LayoutParams downloadParams = new LinearLayout.LayoutParams(
                buttonParams.width, buttonParams.height, buttonParams.weight);
        downloadParams.setMargins(dp(10, density), 0, 0, 0);
        actions.addView(cancel, cancelParams);
        actions.addView(download, downloadParams);
        box.addView(actions, actionsParams);

        AlertDialog dialog = new AlertDialog.Builder(context, R.style.DarkDialogTheme)
                .setView(box)
                .create();
        Window window = dialog.getWindow();
        if (window != null && Settings.canDrawOverlays(context)) {
            try {
                window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
            } catch (Exception ignored) { }
        }

        cancel.setOnClickListener(v -> dialog.dismiss());
        download.setOnClickListener(v -> {
            dialog.dismiss();
            Downloads.getInstance(context).enqueue(
                    url, userAgent, contentDisposition, mimeType, referer);
        });

        try {
            dialog.show();
            Window shown = dialog.getWindow();
            if (shown != null) {
                shown.setBackgroundDrawableResource(android.R.color.transparent);
                shown.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                shown.setDimAmount(0.45f);
                shown.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
                int width = Math.min(dp(560, density), screenWidth - dp(32, density));
                if (width > 0) shown.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
                WindowManager.LayoutParams attrs = shown.getAttributes();
                attrs.y = dp(10, density);
                shown.setAttributes(attrs);
            }
        } catch (Exception ignored) {
            return;
        }

    }

    private static TextView addDetail(Context context, LinearLayout parent, int labelRes,
                                      String value, float density) {
        LinearLayout section = new LinearLayout(context);
        section.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sectionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sectionParams.bottomMargin = dp(14, density);
        parent.addView(section, sectionParams);

        TextView label = new TextView(context);
        label.setText(labelRes);
        label.setTextColor(context.getColor(R.color.text_muted));
        label.setTextSize(13);
        label.setGravity(LocaleController.isArabic(context) ? Gravity.RIGHT : Gravity.LEFT);
        label.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        section.addView(label);

        TextView valueView = new TextView(context);
        valueView.setText(value);
        valueView.setTextColor(context.getColor(R.color.text_primary));
        valueView.setTextSize(16);
        valueView.setTypeface(null, Typeface.BOLD);
        valueView.setGravity(Gravity.LEFT);
        valueView.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        valueView.setPadding(0, dp(4, density), 0, 0);
        section.addView(valueView);
        return valueView;
    }

    private static int dp(int value, float density) {
        return Math.round(value * density);
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double value = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int index = -1;
        do {
            value /= 1024;
            index++;
        } while (value >= 1024 && index < units.length - 1);
        return String.format(Locale.getDefault(), "%.1f %s", value, units[index]);
    }
}
