package com.pally.floatinginst;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Pure-Java filename resolver and sanitizer for downloads.
 */
public final class DownloadNames {

    public static final int MAX_FILENAME_LENGTH = 120;
    public static final String DEFAULT_NAME = "download";

    private static final Map<String, String> MIME_TO_EXT = new HashMap<>();

    static {
        MIME_TO_EXT.put("application/pdf", "pdf");
        MIME_TO_EXT.put("application/zip", "zip");
        MIME_TO_EXT.put("application/x-zip-compressed", "zip");
        MIME_TO_EXT.put("application/gzip", "gz");
        MIME_TO_EXT.put("application/x-rar-compressed", "rar");
        MIME_TO_EXT.put("application/vnd.rar", "rar");
        MIME_TO_EXT.put("application/x-7z-compressed", "7z");
        MIME_TO_EXT.put("application/vnd.android.package-archive", "apk");
        MIME_TO_EXT.put("application/json", "json");
        MIME_TO_EXT.put("application/xml", "xml");
        MIME_TO_EXT.put("application/msword", "doc");
        MIME_TO_EXT.put("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx");
        MIME_TO_EXT.put("application/vnd.ms-excel", "xls");
        MIME_TO_EXT.put("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx");
        MIME_TO_EXT.put("application/vnd.ms-powerpoint", "ppt");
        MIME_TO_EXT.put("application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx");
        MIME_TO_EXT.put("application/epub+zip", "epub");
        MIME_TO_EXT.put("text/plain", "txt");
        MIME_TO_EXT.put("text/html", "html");
        MIME_TO_EXT.put("text/css", "css");
        MIME_TO_EXT.put("text/csv", "csv");
        MIME_TO_EXT.put("text/javascript", "js");
        MIME_TO_EXT.put("application/javascript", "js");
        MIME_TO_EXT.put("image/jpeg", "jpg");
        MIME_TO_EXT.put("image/jpg", "jpg");
        MIME_TO_EXT.put("image/png", "png");
        MIME_TO_EXT.put("image/gif", "gif");
        MIME_TO_EXT.put("image/webp", "webp");
        MIME_TO_EXT.put("image/svg+xml", "svg");
        MIME_TO_EXT.put("image/bmp", "bmp");
        MIME_TO_EXT.put("video/mp4", "mp4");
        MIME_TO_EXT.put("video/webm", "webm");
        MIME_TO_EXT.put("video/x-matroska", "mkv");
        MIME_TO_EXT.put("video/3gpp", "3gp");
        MIME_TO_EXT.put("audio/mpeg", "mp3");
        MIME_TO_EXT.put("audio/mp4", "m4a");
        MIME_TO_EXT.put("audio/ogg", "ogg");
        MIME_TO_EXT.put("audio/wav", "wav");
        MIME_TO_EXT.put("audio/flac", "flac");
        MIME_TO_EXT.put("audio/aac", "aac");
    }

    private DownloadNames() {
    }

    public static String resolve(String url, String contentDisposition, String mimeType) {
        String raw = extractFromContentDisposition(contentDisposition);
        if (raw == null || raw.trim().isEmpty()) {
            raw = extractFromUrl(url);
        }
        String sanitized = sanitize(raw);
        sanitized = appendExtensionIfMissing(sanitized, mimeType);
        return enforceMaxLength(sanitized, MAX_FILENAME_LENGTH);
    }

    /**
     * Parses RFC 6266 / RFC 5987 Content-Disposition headers.
     * Prefers filename* over filename.
     */
    public static String extractFromContentDisposition(String header) {
        if (header == null || header.trim().isEmpty()) {
            return null;
        }
        String starValue = null;
        String plainValue = null;

        int len = header.length();
        int i = 0;
        while (i < len) {
            while (i < len && (header.charAt(i) == ' ' || header.charAt(i) == ';' || header.charAt(i) == '\t')) {
                i++;
            }
            if (i >= len) break;

            int keyStart = i;
            while (i < len && header.charAt(i) != '=' && header.charAt(i) != ';') {
                i++;
            }
            String key = header.substring(keyStart, i).trim().toLowerCase(Locale.ROOT);
            if (i >= len || header.charAt(i) == ';') {
                i++;
                continue;
            }
            i++; // skip '='
            while (i < len && (header.charAt(i) == ' ' || header.charAt(i) == '\t')) {
                i++;
            }

            String val;
            if (i < len && header.charAt(i) == '"') {
                i++; // skip opening quote
                StringBuilder sb = new StringBuilder();
                while (i < len) {
                    char c = header.charAt(i++);
                    if (c == '\\' && i < len) {
                        sb.append(header.charAt(i++));
                    } else if (c == '"') {
                        break;
                    } else {
                        sb.append(c);
                    }
                }
                val = sb.toString();
                while (i < len && header.charAt(i) != ';') {
                    i++;
                }
            } else {
                int valStart = i;
                while (i < len && header.charAt(i) != ';') {
                    i++;
                }
                val = header.substring(valStart, i).trim();
            }

            if ("filename*".equals(key)) {
                String decoded = decodeRfc5987(val);
                if (decoded != null && !decoded.trim().isEmpty()) {
                    starValue = decoded;
                }
            } else if ("filename".equals(key)) {
                if (!val.trim().isEmpty()) {
                    plainValue = val;
                }
            }
        }

        return starValue != null ? starValue : plainValue;
    }

    private static String decodeRfc5987(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        int firstQuote = trimmed.indexOf('\'');
        if (firstQuote < 0) {
            return percentDecode(trimmed, StandardCharsets.UTF_8);
        }
        int secondQuote = trimmed.indexOf('\'', firstQuote + 1);
        if (secondQuote < 0) {
            return percentDecode(trimmed, StandardCharsets.UTF_8);
        }
        String charsetName = trimmed.substring(0, firstQuote).trim();
        String encoded = trimmed.substring(secondQuote + 1);
        Charset charset = StandardCharsets.UTF_8;
        if (!charsetName.isEmpty()) {
            try {
                charset = Charset.forName(charsetName);
            } catch (Exception ignored) {
                charset = StandardCharsets.UTF_8;
            }
        }
        return percentDecode(encoded, charset);
    }

    public static String extractFromUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            return null;
        }
        String path = null;
        try {
            URI uri = URI.create(url.trim());
            path = uri.getRawPath();
        } catch (Exception ignored) {
            String stripped = url.trim();
            int hash = stripped.indexOf('#');
            if (hash >= 0) stripped = stripped.substring(0, hash);
            int query = stripped.indexOf('?');
            if (query >= 0) stripped = stripped.substring(0, query);
            int schemeEnd = stripped.indexOf("://");
            if (schemeEnd >= 0) {
                int slash = stripped.indexOf('/', schemeEnd + 3);
                path = slash >= 0 ? stripped.substring(slash) : "";
            } else {
                path = stripped;
            }
        }
        if (path == null || path.isEmpty()) {
            return null;
        }
        while (path.endsWith("/") && path.length() > 1) {
            path = path.substring(0, path.length() - 1);
        }
        int lastSlash = path.lastIndexOf('/');
        String segment = lastSlash >= 0 ? path.substring(lastSlash + 1) : path;
        if (segment.isEmpty()) {
            return null;
        }
        return percentDecode(segment, StandardCharsets.UTF_8);
    }

    public static String sanitize(String raw) {
        if (raw == null) {
            return DEFAULT_NAME;
        }
        String s = raw.trim();
        // Keep only the last path component if separators were injected
        int lastSlash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (lastSlash >= 0) {
            s = s.substring(lastSlash + 1);
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                continue;
            }
            if (c == '/' || c == '\\' || c == ':' || c == '*' || c == '?'
                    || c == '"' || c == '<' || c == '>' || c == '|') {
                sb.append('_');
            } else {
                sb.append(c);
            }
        }
        String cleaned = sb.toString().trim();
        // Strip leading/trailing dots and whitespace
        while (cleaned.startsWith(".") || cleaned.startsWith(" ")) {
            cleaned = cleaned.substring(1);
        }
        while (cleaned.endsWith(".") || cleaned.endsWith(" ")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        // Collapse repeated underscores if everything was forbidden
        if (cleaned.isEmpty() || cleaned.replace("_", "").isEmpty()) {
            return DEFAULT_NAME;
        }
        return cleaned;
    }

    public static String extensionForMime(String mimeType) {
        if (mimeType == null) return null;
        String base = mimeType.trim().toLowerCase(Locale.ROOT);
        int semi = base.indexOf(';');
        if (semi >= 0) {
            base = base.substring(0, semi).trim();
        }
        if (base.isEmpty() || "application/octet-stream".equals(base)) {
            return null;
        }
        return MIME_TO_EXT.get(base);
    }

    public static String appendExtensionIfMissing(String filename, String mimeType) {
        if (filename == null || filename.isEmpty()) {
            filename = DEFAULT_NAME;
        }
        int dot = filename.lastIndexOf('.');
        boolean hasExt = dot > 0 && dot < filename.length() - 1
                && (filename.length() - dot - 1) <= 10
                && !filename.substring(dot + 1).contains(" ");
        if (hasExt) {
            return filename;
        }
        String ext = extensionForMime(mimeType);
        if (ext != null && !ext.isEmpty()) {
            return filename + "." + ext;
        }
        return filename;
    }

    public static String enforceMaxLength(String filename, int maxLen) {
        if (filename == null || filename.isEmpty()) {
            return DEFAULT_NAME;
        }
        int limit = Math.max(8, maxLen);
        if (filename.length() <= limit) {
            return filename;
        }
        int dot = filename.lastIndexOf('.');
        if (dot > 0 && dot < filename.length() - 1) {
            String ext = filename.substring(dot); // includes '.'
            if (ext.length() < limit - 1 && ext.length() <= 12) {
                String base = filename.substring(0, limit - ext.length()).trim();
                while (base.endsWith(".")) {
                    base = base.substring(0, base.length() - 1);
                }
                if (base.isEmpty()) {
                    base = DEFAULT_NAME;
                }
                return base + ext;
            }
        }
        return filename.substring(0, limit).trim();
    }

    /**
     * Generates a non-colliding name like "الاسم (1).ext" when the target already exists.
     */
    public static String nextUniqueName(String filename, Predicate<String> exists) {
        String baseName = sanitize(filename);
        if (exists == null || !exists.test(baseName)) {
            return baseName;
        }
        int dot = baseName.lastIndexOf('.');
        String stem;
        String ext;
        if (dot > 0 && dot < baseName.length() - 1) {
            stem = baseName.substring(0, dot);
            ext = baseName.substring(dot);
        } else {
            stem = baseName;
            ext = "";
        }
        for (int n = 1; n <= 9999; n++) {
            String suffix = " (" + n + ")";
            int maxStemLen = Math.max(1, MAX_FILENAME_LENGTH - suffix.length() - ext.length());
            String trimmedStem = stem.length() > maxStemLen ? stem.substring(0, maxStemLen) : stem;
            String candidate = trimmedStem + suffix + ext;
            if (!exists.test(candidate)) {
                return candidate;
            }
        }
        return stem + "_" + System.currentTimeMillis() + ext;
    }

    static String percentDecode(String input, Charset charset) {
        if (input == null) return null;
        ByteArrayOutputStream baos = new ByteArrayOutputStream(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '%' && i + 2 < input.length()) {
                int hi = hexDigit(input.charAt(i + 1));
                int lo = hexDigit(input.charAt(i + 2));
                if (hi >= 0 && lo >= 0) {
                    baos.write((hi << 4) | lo);
                    i += 2;
                    continue;
                }
            }
            byte[] bytes = String.valueOf(c).getBytes(charset);
            baos.write(bytes, 0, bytes.length);
        }
        return new String(baos.toByteArray(), charset);
    }

    private static int hexDigit(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }
}
