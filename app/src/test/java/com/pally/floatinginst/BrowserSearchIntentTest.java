package com.pally.floatinginst;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class BrowserSearchIntentTest {
    @Test public void webSearchUsesTheStandardQueryExtra() {
        assertEquals("weather tomorrow", BrowserSearchIntent.extractQuery(
                "android.intent.action.WEB_SEARCH", "weather tomorrow", null, null));
    }

    @Test public void searchActionFallsBackToUserQueryAndSharedText() {
        assertEquals("ancient history", BrowserSearchIntent.extractQuery(
                "android.intent.action.SEARCH", " ", "  ancient history  ", "ignored"));
        assertEquals("news today", BrowserSearchIntent.extractQuery(
                "android.intent.action.SEARCH", null, null, "news today"));
    }

    @Test public void unrelatedActionsAreNotTreatedAsSearch() {
        assertNull(BrowserSearchIntent.extractQuery(
                "android.intent.action.VIEW", "query", "user query", "text"));
        assertNull(BrowserSearchIntent.extractQuery(
                "android.intent.action.SEARCH", " ", null, null));
    }
}
