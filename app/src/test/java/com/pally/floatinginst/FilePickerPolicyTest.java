package com.pally.floatinginst;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class FilePickerPolicyTest {

    @Test public void fallbackKeepsRequestedMimeTypeAndDefaultsOnlyWhenMissing() {
        assertEquals("image/*", FilePickerPolicy.fallbackMimeType("image/*"));
        assertEquals("application/pdf", FilePickerPolicy.fallbackMimeType("application/pdf"));
        assertEquals("*/*", FilePickerPolicy.fallbackMimeType(null));
        assertEquals("*/*", FilePickerPolicy.fallbackMimeType("  "));
    }

    @Test public void multipleSelectionFiltersNullsAndDuplicates() {
        List<String> selected = FilePickerPolicy.collectUris(
                Arrays.asList("content://one", null, "content://one", "content://two"),
                "content://two", true);
        assertEquals(Arrays.asList("content://one", "content://two"), selected);
    }

    @Test public void singleSelectionReturnsOnlyFirstUsableUri() {
        List<String> selected = FilePickerPolicy.collectUris(
                Arrays.asList(null, "content://first", "content://second"),
                "content://third", false);
        assertEquals(Collections.singletonList("content://first"), selected);
    }

    @Test public void dataUriIsUsedWhenClipDataHasNoUsableUris() {
        List<String> selected = FilePickerPolicy.collectUris(
                Collections.singletonList(null), "content://selected", false);
        assertEquals(Collections.singletonList("content://selected"), selected);
    }

    @Test public void canceledPickerResultNeverReturnsASelectedUri() {
        List<String> selected = FilePickerPolicy.collectResultUris(false,
                Collections.singletonList("content://ignored"), "content://ignored", true);
        assertEquals(Collections.emptyList(), selected);
    }
}
