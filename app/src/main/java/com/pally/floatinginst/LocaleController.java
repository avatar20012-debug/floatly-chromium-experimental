package com.pally.floatinginst;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.app.Activity;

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

    /** Returns a localized context for Floatly screens hosted inside another browser process. */
    public static Context wrapForServices(Context base) {
        if (base.getApplicationContext() instanceof FloatingInstApp) return base;
        Locale locale = new Locale(language(base));
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(locale);
        config.setLayoutDirection(locale);
        int night = config.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        String themeMode = AppPreferences.themeMode(base);
        if ("light".equals(themeMode)) {
            night = Configuration.UI_MODE_NIGHT_NO;
        } else if ("dark".equals(themeMode)) {
            night = Configuration.UI_MODE_NIGHT_YES;
        }
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | night;
        return new ContextWrapper(base.createConfigurationContext(config));
    }

    public static void apply(Context context) {
        if (context == null) return;
        if (!(context.getApplicationContext() instanceof FloatingInstApp)) {
            if (context instanceof Activity) ((Activity) context).recreate();
            return;
        }
        Locale locale = new Locale(language(context));
        Locale.setDefault(locale);
        Configuration config = new Configuration(context.getResources().getConfiguration());
        config.setLocale(locale);
        config.setLayoutDirection(locale);
        context.getResources().updateConfiguration(config, context.getResources().getDisplayMetrics());
    }
}
