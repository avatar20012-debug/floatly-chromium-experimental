package com.pally.floatinginst;

import android.content.Context;
import android.content.SharedPreferences;

/** Device-local settings; no account or network sync is used. */
public final class AppPreferences {
    private static final String FILE = "browser_settings";
    private AppPreferences() { }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String startPage(Context context) { return prefs(context).getString("start_page", "https://www.google.com"); }
    public static void setStartPage(Context context, String value) {
        String normalized = LinkRouter.normalizeInput(value);
        if (!LinkRouter.isHttpUrl(normalized)) normalized = "https://www.google.com";
        prefs(context).edit().putString("start_page", normalized).apply();
    }
    public static boolean openLinksInside(Context context) { return prefs(context).getBoolean("open_links_inside", true); }
    public static void setOpenLinksInside(Context context, boolean value) { prefs(context).edit().putBoolean("open_links_inside", value).apply(); }
    public static boolean askBeforeDownload(Context context) { return prefs(context).getBoolean("ask_before_download", true); }
    public static void setAskBeforeDownload(Context context, boolean value) { prefs(context).edit().putBoolean("ask_before_download", value).apply(); }
    public static boolean dateFixEnabled(Context context) { return prefs(context).getBoolean("date_fix", false); }
    public static void setDateFixEnabled(Context context, boolean value) { prefs(context).edit().putBoolean("date_fix", value).apply(); }
    public static String themeMode(Context context) {
        SharedPreferences p = prefs(context);
        if (p.contains("theme_mode")) return p.getString("theme_mode", "dark");
        return p.getBoolean("light_theme", false) ? "light" : "dark";
    }
    public static void setThemeMode(Context context, String mode) {
        String safe = "light".equals(mode) || "system".equals(mode) ? mode : "dark";
        prefs(context).edit().putString("theme_mode", safe).apply();
        ThemeController.apply(context);
    }
    public static boolean lightTheme(Context context) { return "light".equals(themeMode(context)); }
    public static void setLightTheme(Context context, boolean value) { setThemeMode(context, value ? "light" : "dark"); }
    public static boolean desktopDefault(Context context) { return prefs(context).getBoolean("desktop_default", false); }
    public static void setDesktopDefault(Context context, boolean value) { prefs(context).edit().putBoolean("desktop_default", value).apply(); }
    public static String popupPolicy(Context context) { return prefs(context).getString("popup_policy", "background"); }
    public static void setPopupPolicy(Context context, String value) { prefs(context).edit().putString("popup_policy", "block".equals(value) ? "block" : "background").apply(); }
    public static boolean switchToNewTab(Context context) { return prefs(context).getBoolean("switch_to_new_tab", false); }
    public static void setSwitchToNewTab(Context context, boolean value) { prefs(context).edit().putBoolean("switch_to_new_tab", value).apply(); }
    public static boolean overlayGuardEnabled(Context context) { return prefs(context).getBoolean("overlay_guard", false); }
    public static void setOverlayGuardEnabled(Context context, boolean value) { prefs(context).edit().putBoolean("overlay_guard", value).apply(); }
    public static boolean cancelConfirmPopupGuardEnabled(Context context) { return prefs(context).getBoolean("cancel_confirm_popup_guard", false); }
    public static void setCancelConfirmPopupGuardEnabled(Context context, boolean value) { prefs(context).edit().putBoolean("cancel_confirm_popup_guard", value).apply(); }
    public static String translateTarget(Context context) { return prefs(context).getString("translate_target", "ar"); }
    public static void setTranslateTarget(Context context, String value) { prefs(context).edit().putString("translate_target", value == null ? "ar" : value).apply(); }
    public static int windowSize(Context context) { return Math.max(0, Math.min(2, prefs(context).getInt("window_size", 1))); }
    public static void setWindowSize(Context context, int value) { prefs(context).edit().putInt("window_size", Math.max(0, Math.min(2, value))).apply(); }
    public static float windowOpacity(Context context) { return Math.max(0.50f, Math.min(1f, prefs(context).getFloat("window_opacity", 1f))); }
    public static void setWindowOpacity(Context context, float value) { prefs(context).edit().putFloat("window_opacity", Math.max(0.50f, Math.min(1f, value))).apply(); }
    public static void setLanguage(Context context, String language) { LocaleController.setLanguage(context, language); }
}
