package com.pally.floatinginst;

import java.util.Locale;

/** Chooses installer-style handling for APK files without launching them automatically. */
public final class DownloadOpenPolicy {
    private DownloadOpenPolicy() { }

    public static boolean isApk(String fileName, String mimeType) {
        String mime = mimeType == null ? "" : mimeType.split(";", 2)[0].trim()
                .toLowerCase(Locale.ROOT);
        String name = fileName == null ? "" : fileName.trim().toLowerCase(Locale.ROOT);
        return "application/vnd.android.package-archive".equals(mime)
                || name.endsWith(".apk");
    }
}
