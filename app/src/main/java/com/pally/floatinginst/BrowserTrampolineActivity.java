package com.pally.floatinginst;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

/** Transparent intent entry point; it immediately launches the service or the permission screen. */
public final class BrowserTrampolineActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String url = extractUrl(getIntent());
        if (!LinkRouter.isHttpUrl(url)) { finishQuietly(); return; }
        if (android.provider.Settings.canDrawOverlays(this)) {
            Intent service = new Intent(this, FloatingService.class);
            service.setAction(FloatingService.ACTION_OPEN);
            service.putExtra(FloatingService.EXTRA_URL, url);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service);
                else startService(service);
            } catch (Exception ignored) {
                launchHome(url);
            }
        } else {
            launchHome(url);
        }
        finishQuietly();
    }

    private String extractUrl(Intent intent) {
        if (intent == null) return null;
        String query = BrowserSearchIntent.extractQuery(intent.getAction(),
                intent.getStringExtra(android.app.SearchManager.QUERY),
                intent.getStringExtra(android.app.SearchManager.USER_QUERY),
                intent.getStringExtra(Intent.EXTRA_TEXT));
        if (query != null) return LinkRouter.normalizeInput(query);
        Uri uri = intent.getData();
        if (uri != null && LinkRouter.isHttpUrl(uri.toString())) return uri.toString();
        String extra = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (LinkRouter.isHttpUrl(extra)) return extra;
        return null;
    }

    private void launchHome(String url) {
        Intent main = new Intent(this, MainActivity.class);
        main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        main.putExtra(FloatingService.EXTRA_URL, url);
        try { startActivity(main); } catch (Exception ignored) { }
    }

    private void finishQuietly() { finish(); overridePendingTransition(0, 0); }
}
