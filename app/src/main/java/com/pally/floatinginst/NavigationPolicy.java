package com.pally.floatinginst;

/** Identifies same-page anchors without treating a different query as the same page. */
public final class NavigationPolicy {
    private NavigationPolicy() { }

    public static boolean sameDocument(String current, String destination) {
        if (current == null || current.isEmpty() || destination == null || destination.isEmpty()) {
            return false;
        }
        return withoutFragment(current).equals(withoutFragment(destination));
    }

    /** Select an explicit target=_blank/window.open tab only when the preference and gesture allow it. */
    public static boolean shouldSelectNewTabInForeground(boolean enabled, boolean userGesture) {
        return enabled && userGesture;
    }

    /** User-selected tab changes always pause the previous tab, regardless of background loading. */
    public static boolean shouldPausePreviousTab(boolean continueInBackground,
                                                 boolean userInitiatedSwitch) {
        return userInitiatedSwitch || !continueInBackground;
    }

    private static String withoutFragment(String url) {
        int hash = url.indexOf('#');
        return hash < 0 ? url : url.substring(0, hash);
    }
}
