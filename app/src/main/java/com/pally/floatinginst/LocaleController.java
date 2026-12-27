package com.pally.floatinginst;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;

import java.util.Locale;

/** Per-app language selection; Arabic is the default, matching the original UI. */
public final class LocaleController {
    private LocaleController() { }

    public static String language(Context context) {
        return context.getApplicationContext().getSharedPreferences("browser_settings", Context.MODE_PRIVATE)
                .getString("language", "ar");
    }

    public static void setLanguage(Context context, String language) {
        String safe = "en".equalsIgnoreCase(language) ? "en" : "ar";
        context.getApplicationContext().getSharedPreferences("browser_settings", Context.MODE_PRIVATE)
                .edit().putString("language", safe).apply();
        apply(context);
    }

    public static boolean isArabic(Context context) { return !"en".equals(language(context)); }

    public static Context wrap(Context base) {
        Locale locale = new Locale(language(base));
        Locale.setDefault(locale);
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(locale);
        config.setLayoutDirection(locale);
        return new ContextWrapper(base.createConfigurationContext(config));
    }

    public static void apply(Context context) {
        Locale locale = new Locale(language(context));
        Locale.setDefault(locale);
        Configuration config = new Configuration(context.getResources().getConfiguration());
        config.setLocale(locale);
        config.setLayoutDirection(locale);
        context.getResources().updateConfiguration(config, context.getResources().getDisplayMetrics());
    }
}
