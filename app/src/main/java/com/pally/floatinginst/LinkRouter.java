package com.pally.floatinginst;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.webkit.WebView;
import android.widget.Toast;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Validates browser links and safely routes supported external URI schemes. */
public final class LinkRouter {
    private static final Pattern URL_IN_TEXT = Pattern.compile("(https?://[^\\s<>\\\"'\\)\\]]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DOMAIN_LIKE = Pattern.compile("^[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)+(/.*)?$");
    private static final String CHROME = "com.android.chrome";
    private LinkRouter() { }

    public static String normalizeInput(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "https://www.google.com";
        String trimmed = raw.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) return trimmed;
        if (!trimmed.contains(" ") && DOMAIN_LIKE.matcher(trimmed).matches()) return "https://" + trimmed;
        return "https://www.google.com/search?q=" + URLEncoder.encode(trimmed, StandardCharsets.UTF_8);
    }

    public static String extractUrlFromSharedText(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        Matcher m = URL_IN_TEXT.matcher(text);
        return m.find() ? m.group(1) : normalizeInput(text);
    }

    public static boolean isHttpUrl(String url) {
        if (url == null) return false;
        String scheme = Uri.parse(url.trim()).getScheme();
        return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
    }

    public static String hostOf(String url) {
        try { String h = Uri.parse(url).getHost(); return h == null ? "" : h; }
        catch (Exception e) { return ""; }
    }

    /** @return true when handled; false means WebView should load the URL itself. */
    public static boolean handleUrl(Context context, WebView webView, String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return false;
        String url = rawUrl.trim();
        String lower = url.toLowerCase(Locale.ROOT);
        if (isHttpUrl(url)) {
            return !AppPreferences.openLinksInside(context) && openExternalBrowser(context, url, webView);
        }
        if (lower.startsWith("intent://")) return handleIntentScheme(context, webView, url);
        if (lower.startsWith("googlechrome://")) {
            String target = null;
            try { target = Uri.parse(url).getQueryParameter("url"); } catch (Exception ignored) { }
            if (target == null) target = url.substring("googlechrome://".length());
            if (isHttpUrl(target)) return routeHttp(context, webView, target);
            return true;
        }
        if (lower.startsWith("microsoft-edge:")) {
            String target = url.substring("microsoft-edge:".length());
            if (isHttpUrl(target)) return routeHttp(context, webView, target);
            return true;
        }
        if (lower.startsWith("about:") || lower.startsWith("javascript:")) return false;
        if (lower.startsWith("market://")) return handleMarketScheme(context, webView, url);
        if (lower.startsWith("blob:") || lower.startsWith("data:")) return false;

        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        if (!launchOnlySafeTarget(context, intent)) showUnsupported(context, schemeOf(url));
        return true;
    }

    private static boolean routeHttp(Context context, WebView view, String target) {
        if (AppPreferences.openLinksInside(context)) {
            if (view != null) view.loadUrl(target);
            return true;
        }
        return openExternalBrowser(context, target, view);
    }

    private static boolean handleIntentScheme(Context context, WebView webView, String url) {
        try {
            Intent intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            String fallback = intent.getStringExtra("browser_fallback_url");
            if (!isHttpUrl(fallback) && intent.getData() != null && isHttpUrl(intent.getData().toString())) {
                fallback = intent.getData().toString();
            }
            if (AppPreferences.openLinksInside(context) && isHttpUrl(fallback)) {
                if (webView != null) webView.loadUrl(fallback);
                return true;
            }

            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            intent.setComponent(null);
            intent.setSelector(null);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String targetPackage = intent.getPackage();
            if (isForbiddenPackage(context, targetPackage)) intent.setPackage(null);
            if (launchOnlySafeTarget(context, intent)) return true;
            if (isHttpUrl(fallback)) return routeHttp(context, webView, fallback);
            String pkg = targetPackage;
            if (pkg != null && !pkg.isEmpty()) return handleMarketScheme(context, webView, "market://details?id=" + Uri.encode(pkg));
            showUnsupported(context, "intent");
            return true;
        } catch (Exception e) {
            showUnsupported(context, "intent");
            return true;
        }
    }

    private static boolean handleMarketScheme(Context context, WebView webView, String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        if (launchOnlySafeTarget(context, intent)) return true;
        Uri uri = Uri.parse(url);
        String query = uri.getEncodedQuery();
        String webPlay = "https://play.google.com/store/apps/details" + (query == null ? "" : "?" + query);
        if (webView != null) {
            if (AppPreferences.openLinksInside(context)) webView.loadUrl(webPlay);
            else openExternalBrowser(context, webPlay, webView);
        }
        return true;
    }

    private static boolean openExternalBrowser(Context context, String url, WebView fallbackView) {
        Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        probe.addCategory(Intent.CATEGORY_BROWSABLE);
        PackageManager pm = context.getPackageManager();
        try {
            List<ResolveInfo> matches = pm.queryIntentActivities(probe, 0);
            for (ResolveInfo ri : matches) {
                if (ri.activityInfo == null || ri.activityInfo.applicationInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (isForbiddenPackage(context, pkg) || !isApplicationUsable(pm, ri.activityInfo.applicationInfo)) continue;
                Intent target = new Intent(probe);
                target.setClassName(pkg, ri.activityInfo.name);
                target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(target);
                return true;
            }
        } catch (Exception ignored) { }
        if (fallbackView != null && isHttpUrl(url)) {
            fallbackView.loadUrl(url);
            return true;
        }
        return false;
    }

    private static boolean launchOnlySafeTarget(Context context, Intent intent) {
        PackageManager pm = context.getPackageManager();
        try {
            String requested = intent.getPackage();
            if (isForbiddenPackage(context, requested)) return false;
            List<ResolveInfo> matches = pm.queryIntentActivities(intent, 0);
            for (ResolveInfo ri : matches) {
                if (ri.activityInfo == null || ri.activityInfo.applicationInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (isForbiddenPackage(context, pkg) || !isApplicationUsable(pm, ri.activityInfo.applicationInfo)) continue;
                Intent target = new Intent(intent);
                target.setClassName(pkg, ri.activityInfo.name);
                target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(target);
                return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    private static boolean isForbiddenPackage(Context context, String packageName) {
        return packageName != null && !packageName.isEmpty() && (CHROME.equals(packageName)
                || context.getPackageName().equals(packageName));
    }

    private static boolean isApplicationUsable(PackageManager pm, ApplicationInfo info) {
        if (info == null || !info.enabled) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try { return !pm.isPackageSuspended(info.packageName); } catch (Exception e) { return false; }
        }
        return true;
    }

    private static String schemeOf(String url) {
        int colon = url.indexOf(':');
        return colon > 0 ? url.substring(0, colon) : "unknown";
    }

    private static void showUnsupported(Context context, String scheme) {
        Toast.makeText(context, context.getString(R.string.generic_error) + ": " + scheme, Toast.LENGTH_SHORT).show();
    }
}
