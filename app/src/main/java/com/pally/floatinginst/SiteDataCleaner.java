package com.pally.floatinginst;

import android.content.Context;
import android.app.AlertDialog;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.widget.Toast;

import java.util.HashSet;
import java.util.Set;

/** Best-effort removal of first-party cookies visible at one exact web origin and its WebStorage. */
public final class SiteDataCleaner {
    private SiteDataCleaner() { }

    public static AlertDialog createConfirmation(Context context, String rawOrigin) {
        String origin = SitePermissionStore.normalizeOrigin(rawOrigin);
        String host = LinkRouter.hostOf(origin);
        if (host == null || host.isEmpty()) host = origin == null ? "" : origin;
        final String cleanOrigin = origin;
        return new AlertDialog.Builder(context, R.style.DarkDialogTheme)
                .setTitle(context.getString(R.string.site_data_clear_title, host))
                .setMessage(R.string.site_data_clear_message)
                .setPositiveButton(R.string.site_data_clear, (dialog, which) -> {
                    if (cleanOrigin != null) {
                        clear(context, cleanOrigin);
                        Toast.makeText(context, R.string.site_data_cleared, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .create();
    }

    public static int clear(Context context, String rawOrigin) {
        String origin = SitePermissionStore.normalizeOrigin(rawOrigin);
        if (origin == null) return 0;
        int scheduledCookieDeletions = 0;
        try {
            CookieManager cookies = CookieManager.getInstance();
            String visible = cookies.getCookie(origin);
            if (visible != null && !visible.trim().isEmpty()) {
                Set<String> names = new HashSet<>();
                for (String pair : visible.split(";")) {
                    int equals = pair.indexOf('=');
                    if (equals <= 0) continue;
                    String name = pair.substring(0, equals).trim();
                    if (name.isEmpty() || !names.add(name)) continue;
                    String deletion = name + "=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/";
                    if (origin.startsWith("https://")) deletion += "; Secure";
                    cookies.setCookie(origin, deletion, null);
                    scheduledCookieDeletions++;
                }
            }
            cookies.flush();
        } catch (Exception ignored) { }
        try {
            WebStorage.getInstance().deleteOrigin(origin);
        } catch (Exception ignored) { }
        return scheduledCookieDeletions;
    }
}
