package com.pally.floatinginst;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

/** Selects the app-local light/dark resource qualifier without changing device settings. */
public final class ThemeController {
    private ThemeController() { }

    @SuppressWarnings("deprecation")
    public static void apply(Context context) {
        if (context == null) return;
        if (!(context.getApplicationContext() instanceof FloatingInstApp)) {
            if (context instanceof Activity) ((Activity) context).recreate();
            return;
        }
        Resources resources = context.getResources();
        Configuration config = new Configuration(resources.getConfiguration());
        String mode = AppPreferences.themeMode(context);
        int night;
        if ("system".equals(mode)) {
            night = resources.getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        } else {
            night = "light".equals(mode)
                    ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES;
        }
        config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | night;
        resources.updateConfiguration(config, resources.getDisplayMetrics());
    }
}
