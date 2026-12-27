package com.pally.floatinginst;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class HistoryStoreFilterTest {
    private final HistoryStore.Entry google = new HistoryStore.Entry(
            "https://www.google.com/search?q=floatly", "Google Search", 1L);
    private final HistoryStore.Entry example = new HistoryStore.Entry(
            "https://example.com/news", "Daily News", 2L);

    @Test public void matchesTitleAndUrlWithoutCaseSensitivity() {
        List<HistoryStore.Entry> entries = Arrays.asList(google, example);
        assertEquals(Arrays.asList(google), HistoryStore.filter(entries, "gOoGlE"));
        assertEquals(Arrays.asList(example), HistoryStore.filter(entries, "EXAMPLE.COM"));
    }

    @Test public void blankQueryReturnsAllAndNoMatchReturnsEmpty() {
        List<HistoryStore.Entry> entries = Arrays.asList(google, example);
        assertEquals(entries, HistoryStore.filter(entries, "  "));
        assertEquals(0, HistoryStore.filter(entries, "missing").size());
    }
}
