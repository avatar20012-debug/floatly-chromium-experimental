package com.pally.floatinginst;

import android.content.Context;
import android.content.Intent;

/** Entry points for a Chromium browser shell to reuse existing Floatly WebView services. */
public final class FloatlyBrowserBridge {
    private FloatlyBrowserBridge() { }

    /** Opens the current Chromium page in Floatly's existing floating WebView window service. */
    public static void openCurrentPageInFloatingWindow(Context context, String url) {
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        FloatingInstApp.initializeServices(context);
        String target = url == null || url.trim().isEmpty()
                ? AppPreferences.startPage(context)
                : LinkRouter.normalizeInput(url);
        FloatingService.open(context, target);
    }

    /** Opens Floatly's existing services home screen from the Chromium browser shell. */
    public static void openFloatlyServices(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        FloatingInstApp.initializeServices(context);
        Intent intent = new Intent(context, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        context.startActivity(intent);
    }
}
