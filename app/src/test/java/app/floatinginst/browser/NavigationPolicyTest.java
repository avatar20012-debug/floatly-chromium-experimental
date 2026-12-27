package com.pally.floatinginst;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NavigationPolicyTest {
    private static final String VERSION =
            "https://dzapk.com/download/glassify-widgets-themes?version=JYw0Q771pzQDVxP";

    @Test public void sameVersionHashOrExactUrlIsNotANewDestination() {
        assertTrue(NavigationPolicy.sameDocument(VERSION, VERSION + "#"));
        assertTrue(NavigationPolicy.sameDocument(VERSION + "#", VERSION));
        assertTrue(NavigationPolicy.sameDocument(VERSION, VERSION));
        assertTrue(NavigationPolicy.sameDocument(VERSION, VERSION + "#details"));
    }

    @Test public void selectedVersionAndIntermediateRedirectAreDifferentPages() {
        assertFalse(NavigationPolicy.sameDocument(
                "https://dzapk.com/glassify-widgets-themes", VERSION));
        assertFalse(NavigationPolicy.sameDocument(VERSION,
                "https://dzapk.com/download/glassify-widgets-themes?version=another"));
        assertFalse(NavigationPolicy.sameDocument(VERSION,
                "https://dzapk.com/generate-download-link"));
        assertFalse(NavigationPolicy.sameDocument(null, VERSION));
    }

    @Test public void foregroundNewTabRequiresEnabledPreferenceAndUserGesture() {
        assertTrue(NavigationPolicy.shouldSelectNewTabInForeground(true, true));
        assertFalse(NavigationPolicy.shouldSelectNewTabInForeground(false, true));
        assertFalse(NavigationPolicy.shouldSelectNewTabInForeground(true, false));
    }

    @Test public void manualTabSwitchPausesPreviousTabEvenWhenItWasKeptAliveInBackground() {
        assertTrue(NavigationPolicy.shouldPausePreviousTab(true, true));
        assertTrue(NavigationPolicy.shouldPausePreviousTab(false, true));
        assertTrue(NavigationPolicy.shouldPausePreviousTab(false, false));
        assertFalse(NavigationPolicy.shouldPausePreviousTab(true, false));
    }
}
