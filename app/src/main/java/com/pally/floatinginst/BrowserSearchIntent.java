package com.pally.floatinginst;

/** Extracts launcher search text from the standard Android search intent actions. */
public final class BrowserSearchIntent {
    private static final String ACTION_WEB_SEARCH = "android.intent.action.WEB_SEARCH";
    private static final String ACTION_SEARCH = "android.intent.action.SEARCH";

    private BrowserSearchIntent() { }

    public static String extractQuery(String action, String query, String userQuery, String extraText) {
        if (!ACTION_WEB_SEARCH.equals(action) && !ACTION_SEARCH.equals(action)) return null;
        String value = firstNonEmpty(query, userQuery, extraText);
        return value == null ? null : value.trim();
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) return value;
        }
        return null;
    }
}
