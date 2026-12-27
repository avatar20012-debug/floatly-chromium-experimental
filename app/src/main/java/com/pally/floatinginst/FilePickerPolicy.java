package com.pally.floatinginst;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Pure helpers for preserving WebView file chooser intent semantics. */
public final class FilePickerPolicy {
    private FilePickerPolicy() { }

    public static String fallbackMimeType(String requestedType) {
        return requestedType == null || requestedType.trim().isEmpty()
                ? "*/*" : requestedType;
    }

    public static <T> List<T> collectResultUris(boolean successful, Iterable<T> clipUris,
                                                 T dataUri, boolean allowMultiple) {
        if (!successful) return new ArrayList<>();
        return collectUris(clipUris, dataUri, allowMultiple);
    }

    public static <T> List<T> collectUris(Iterable<T> clipUris, T dataUri,
                                           boolean allowMultiple) {
        LinkedHashSet<T> unique = new LinkedHashSet<>();
        if (clipUris != null) {
            for (T uri : clipUris) {
                if (uri != null) unique.add(uri);
            }
        }
        if (dataUri != null) unique.add(dataUri);
        List<T> result = new ArrayList<>(unique);
        if (!allowMultiple && result.size() > 1) {
            return new ArrayList<>(result.subList(0, 1));
        }
        return result;
    }
}
