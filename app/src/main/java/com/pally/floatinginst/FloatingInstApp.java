package com.pally.floatinginst;

import android.app.Application;
import android.content.Context;

/** Initializes Floatly services while allowing a host browser to keep its own Application class. */
public final class FloatingInstApp extends Application {
    private static volatile Context appContext;

    public static Context appContext() { return appContext; }

    /** Initializes the shared WebView services without changing the host app's theme or locale. */
    public static void initializeServices(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("context must not be null");
        }
        Context applicationContext = context.getApplicationContext();
        appContext = applicationContext != null ? applicationContext : context;
        AdBlocker.initialize(appContext);
    }

    @Override public void onCreate() {
        super.onCreate();
        initializeServices(this);
        ThemeController.apply(this);
        LocaleController.apply(this);
    }
}
