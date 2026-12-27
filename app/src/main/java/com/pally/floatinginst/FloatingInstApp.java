package com.pally.floatinginst;

import android.app.Application;
import android.content.Context;

/** Initializes the per-app theme and language before activities and services are created. */
public final class FloatingInstApp extends Application {
    private static volatile Context appContext;

    public static Context appContext() { return appContext; }

    @Override public void onCreate() {
        super.onCreate();
        appContext = getApplicationContext();
        ThemeController.apply(this);
        LocaleController.apply(this);
        AdBlocker.initialize(this);
    }
}
