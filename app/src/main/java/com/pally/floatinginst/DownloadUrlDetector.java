package com.pally.floatinginst;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Detects explicit download links and signed URLs whose response headers need checking. */
public final class DownloadUrlDetector {
    private static final Set<String> DOWNLOAD_EXTENSIONS = new HashSet<>(Arrays.asList(
            "apk", "pdf", "zip", "rar", "7z", "tar", "gz", "bz2", "xz",
            "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "txt",
            "epub", "iso", "dmg", "exe", "msi", "odt", "ods", "odp", "rtf",
            "mp3", "wav", "flac", "mp4", "mkv", "webm", "mov", "avi"
    ));
    private static final Set<String> WEB_APPLICATION_TYPES = new HashSet<>(Arrays.asList(
            "application/json", "application/xml", "application/xhtml+xml",
            "application/javascript", "application/x-javascript", "application/wasm",
            "application/dash+xml", "application/vnd.apple.mpegurl"
    ));
    private static final Set<String> SIGNATURE_KEYS = new HashSet<>(Arrays.asList(
            "signature", "sig", "x-amz-signature", "x-goog-signature",
            "awsaccesskeyid", "googleaccessid", "key-pair-id"
    ));
    private static final Set<String> LONG_TOKEN_KEYS = new HashSet<>(Arrays.asList(
            "token", "access-token", "download-token", "auth-token"
    ));

    private DownloadUrlDetector() { }

    /** True for URL patterns that explicitly indicate a file download. */
    public static boolean isLikelyDownloadUrl(String rawUrl) {
        URI uri = parse(rawUrl);
        if (uri == null) return false;

        String path = lower(decode(uri.getRawPath()));
        if (hasDownloadRoute(path)) return true;
        String lastSegment = path;
        int slash = lastSegment.lastIndexOf('/');
        if (slash >= 0) lastSegment = lastSegment.substring(slash + 1);
        int dot = lastSegment.lastIndexOf('.');
        if (dot >= 0 && DOWNLOAD_EXTENSIONS.contains(lastSegment.substring(dot + 1))) return true;

        String query = uri.getRawQuery();
        if (query == null || query.isEmpty()) return false;
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            String key = lower(decode(parts[0])).replace('_', '-');
            String value = parts.length > 1 ? lower(decode(parts[1])) : "";
            if ("response-content-disposition".equals(key)
                    || "content-disposition".equals(key)) {
                if (value.contains("attachment") || value.contains("filename")) return true;
            } else if ("download".equals(key) || "attachment".equals(key)) {
                if (!"false".equals(value) && !"0".equals(value) && !"no".equals(value)) return true;
            } else if (("filename".equals(key) || "file-name".equals(key)) && !value.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** True for cloud/object-store signatures; these are checked before WebView navigation. */
    public static boolean isSignedUrl(String rawUrl) {
        URI uri = parse(rawUrl);
        if (uri == null || uri.getRawQuery() == null) return false;
        for (String pair : uri.getRawQuery().split("&")) {
            int equals = pair.indexOf('=');
            String key = lower(decode(equals >= 0 ? pair.substring(0, equals) : pair));
            String value = equals >= 0 ? decode(pair.substring(equals + 1)) : "";
            if (SIGNATURE_KEYS.contains(key)) return true;
            if (LONG_TOKEN_KEYS.contains(key) && value.length() >= 24) return true;
        }
        return false;
    }

    /** True only when response metadata identifies an attachment or a non-web document. */
    public static boolean isDownloadResponse(String contentDisposition, String mimeType) {
        String disposition = lower(contentDisposition);
        if (disposition.contains("attachment")) return true;
        if (mimeType == null || mimeType.trim().isEmpty()) return false;

        String mime = lower(mimeType);
        int semicolon = mime.indexOf(';');
        if (semicolon >= 0) mime = mime.substring(0, semicolon).trim();
        if (WEB_APPLICATION_TYPES.contains(mime)) return false;
        if ("application/octet-stream".equals(mime)) return true;
        return mime.startsWith("application/") || "text/csv".equals(mime);
    }

    private static boolean hasDownloadRoute(String path) {
        String[] segments = path.split("/");
        for (String segment : segments) {
            if ("download".equals(segment) || "downloads".equals(segment)
                    || "attachment".equals(segment) || "attachments".equals(segment)
                    || "export".equals(segment) || "exports".equals(segment)) return true;
        }
        return false;
    }

    private static URI parse(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return null;
        try {
            return URI.create(rawUrl.trim());
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String lower(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static String decode(String value) {
        if (value == null) return "";
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8.name());
        } catch (Exception ignored) {
            return value;
        }
    }
}
