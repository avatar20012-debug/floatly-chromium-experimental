package com.pally.floatinginst;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Pure-Java HTTP download engine with strict Range/If-Range resume verification,
 * manual redirects, and thread-safe pause/cancel interruption.
 */
public final class DownloadCore {

    public static final int MAX_REDIRECTS = 10;
    public static final int CONNECT_TIMEOUT_MS = 20_000;
    public static final int READ_TIMEOUT_MS = 30_000;
    public static final int BUFFER_SIZE = 16 * 1024;
    public static final long PROGRESS_INTERVAL_MS = 500L;
    public static final int MAX_PARALLEL_SEGMENTS = 3;
    public static final long PARALLEL_MIN_BYTES = 1024L * 1024L;
    private static final ExecutorService RANGE_EXECUTOR = Executors.newFixedThreadPool(
            MAX_PARALLEL_SEGMENTS, new ThreadFactory() {
                private int nextId;
                @Override public synchronized Thread newThread(Runnable task) {
                    Thread thread = new Thread(task, "floatly-range-" + (++nextId));
                    thread.setDaemon(true);
                    return thread;
                }
            });

    public enum Status {
        COMPLETE,
        PAUSED,
        CANCELLED,
        NEED_CHOICE,
        FAILED
    }

    public interface CookieProvider {
        String getCookie(String url);
    }

    public interface ProgressListener {
        void onProgress(long downloadedBytes, long totalBytes);
    }

    public static final class Control {
        private volatile boolean paused;
        private volatile boolean cancelled;
        private final java.util.Set<HttpURLConnection> activeConnections = ConcurrentHashMap.newKeySet();

        public void requestPause() {
            paused = true;
            disconnectQuietly();
        }

        public void requestCancel() {
            cancelled = true;
            disconnectQuietly();
        }

        public boolean isPaused() {
            return paused;
        }

        public boolean isCancelled() {
            return cancelled;
        }

        void attach(HttpURLConnection conn) {
            activeConnections.add(conn);
            if (paused || cancelled) {
                disconnect(conn);
            }
        }

        void detach(HttpURLConnection conn) {
            activeConnections.remove(conn);
        }

        private void disconnectQuietly() {
            for (HttpURLConnection connection : activeConnections) disconnect(connection);
        }

        private static void disconnect(HttpURLConnection connection) {
            try { connection.disconnect(); } catch (Throwable ignored) { }
        }
    }

    public static final class Request {
        public final String url;
        public final File partFile;
        public final String userAgent;
        public final String referer;
        public final boolean resume;
        public final String validator;
        public final long expectedTotalBytes;
        public final CookieProvider cookieProvider;
        public final ProgressListener progressListener;
        public final Control control;
        public final boolean allowParallel;

        public Request(String url,
                       File partFile,
                       String userAgent,
                       String referer,
                       boolean resume,
                       String validator,
                       long expectedTotalBytes,
                       CookieProvider cookieProvider,
                       ProgressListener progressListener,
                       Control control) {
            this(url, partFile, userAgent, referer, resume, validator, expectedTotalBytes,
                    cookieProvider, progressListener, control, false);
        }

        public Request(String url, File partFile, String userAgent, String referer,
                       boolean resume, String validator, long expectedTotalBytes,
                       CookieProvider cookieProvider, ProgressListener progressListener,
                       Control control, boolean allowParallel) {
            this.url = url;
            this.partFile = partFile;
            this.userAgent = userAgent;
            this.referer = referer;
            this.resume = resume;
            this.validator = validator;
            this.expectedTotalBytes = expectedTotalBytes;
            this.cookieProvider = cookieProvider;
            this.progressListener = progressListener;
            this.control = control != null ? control : new Control();
            this.allowParallel = allowParallel;
        }

        private Request withoutParallel() {
            return new Request(url, partFile, userAgent, referer, resume, validator,
                    expectedTotalBytes, cookieProvider, progressListener, control, false);
        }
    }

    public static final class Result {
        public final Status status;
        public final long downloadedBytes;
        public final long totalBytes;
        public final String validator;
        public final String message;
        public final boolean canResume;
        public final String contentDisposition;
        public final String mimeType;
        public final String finalUrl;

        public Result(Status status,
                      long downloadedBytes,
                      long totalBytes,
                      String validator,
                      String message,
                      boolean canResume,
                      String contentDisposition,
                      String mimeType,
                      String finalUrl) {
            this.status = status;
            this.downloadedBytes = downloadedBytes;
            this.totalBytes = totalBytes;
            this.validator = validator;
            this.message = message;
            this.canResume = canResume;
            this.contentDisposition = contentDisposition;
            this.mimeType = mimeType;
            this.finalUrl = finalUrl;
        }
    }

    public static final class ContentRange {
        public final long start;
        public final long end;
        public final long total; // -1 if '*'

        public ContentRange(long start, long end, long total) {
            this.start = start;
            this.end = end;
            this.total = total;
        }
    }

    private DownloadCore() {
    }

    /**
     * Picks a strong validator for If-Range resume.
     * Strong ETag is preferred; weak ETags (starting with W/ or w/) are rejected.
     * Falls back to Last-Modified if no strong ETag is available.
     */
    public static String pickValidator(String etag, String lastModified) {
        if (isStrongEtag(etag)) {
            return etag.trim();
        }
        if (lastModified != null && !lastModified.trim().isEmpty()) {
            return lastModified.trim();
        }
        return null;
    }

    public static boolean isStrongEtag(String etag) {
        if (etag == null) return false;
        String trimmed = etag.trim();
        if (trimmed.isEmpty()) return false;
        if (trimmed.startsWith("W/") || trimmed.startsWith("w/")) {
            return false;
        }
        return trimmed.length() >= 2 && trimmed.charAt(0) == '\"'
                && trimmed.charAt(trimmed.length() - 1) == '\"';
    }

    /**
     * Parses HTTP Content-Range header: "bytes start-end/total" or "bytes start-end/*".
     */
    public static ContentRange parseContentRange(String header) {
        if (header == null) return null;
        String trimmed = header.trim();
        if (!trimmed.toLowerCase(Locale.ROOT).startsWith("bytes ")) {
            return null;
        }
        String rest = trimmed.substring(6).trim();
        int slash = rest.indexOf('/');
        if (slash <= 0 || slash >= rest.length() - 1) return null;
        String rangePart = rest.substring(0, slash).trim();
        String totalPart = rest.substring(slash + 1).trim();
        int dash = rangePart.indexOf('-');
        if (dash <= 0 || dash >= rangePart.length() - 1) return null;
        try {
            long start = Long.parseLong(rangePart.substring(0, dash).trim());
            long end = Long.parseLong(rangePart.substring(dash + 1).trim());
            long total = "*".equals(totalPart) ? -1L : Long.parseLong(totalPart);
            if (start < 0 || end < start) return null;
            if (total >= 0 && end >= total) return null;
            return new ContentRange(start, end, total);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static Result execute(Request req) {
        Control control = req.control;
        File partFile = req.partFile;

        long existingBytes = (req.resume && partFile.exists()) ? partFile.length() : 0L;
        boolean attemptingResume = req.resume && existingBytes > 0L;

        if (control.isCancelled()) {
            deleteQuietly(partFile);
            return new Result(Status.CANCELLED, 0L, req.expectedTotalBytes, req.validator,
                    "اتلغى", false, null, null, req.url);
        }
        if (control.isPaused()) {
            return new Result(Status.PAUSED, existingBytes, req.expectedTotalBytes, req.validator,
                    "متوقف مؤقتًا", hasValidator(req.validator), null, null, req.url);
        }

        // Strict resume rule: cannot resume without a verified validator
        if (attemptingResume && !hasValidator(req.validator)) {
            return new Result(Status.NEED_CHOICE, existingBytes, req.expectedTotalBytes, req.validator,
                    "السيرفر مش ضامن إن الملف نفسه", false, null, null, req.url);
        }

        String currentUrl = req.url;
        HttpURLConnection conn = null;
        long downloaded = attemptingResume ? existingBytes : 0L;
        long totalBytes = req.expectedTotalBytes;
        String activeValidator = req.validator;
        String contentDisposition = null;
        String mimeType = null;
        boolean serverSupportsResume = hasValidator(req.validator);

        try {
            int code = -1;
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (control.isCancelled()) {
                    deleteQuietly(partFile);
                    return new Result(Status.CANCELLED, 0L, totalBytes, activeValidator,
                            "اتلغى", false, contentDisposition, mimeType, currentUrl);
                }
                if (control.isPaused()) {
                    return new Result(Status.PAUSED, downloaded, totalBytes, activeValidator,
                            "متوقف مؤقتًا", serverSupportsResume, contentDisposition, mimeType, currentUrl);
                }

                URL parsedUrl = new URL(currentUrl);
                conn = (HttpURLConnection) parsedUrl.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setRequestProperty("Accept-Encoding", "identity");

                if (req.userAgent != null && !req.userAgent.isEmpty()) {
                    conn.setRequestProperty("User-Agent", req.userAgent);
                }
                if (req.referer != null && !req.referer.isEmpty()) {
                    conn.setRequestProperty("Referer", req.referer);
                }
                if (req.cookieProvider != null) {
                    String cookie = req.cookieProvider.getCookie(currentUrl);
                    if (cookie != null && !cookie.isEmpty()) {
                        conn.setRequestProperty("Cookie", cookie);
                    }
                }
                if (attemptingResume) {
                    conn.setRequestProperty("Range", "bytes=" + existingBytes + "-");
                    conn.setRequestProperty("If-Range", req.validator);
                }

                control.attach(conn);
                code = conn.getResponseCode();

                if (isRedirect(code)) {
                    String location = conn.getHeaderField("Location");
                    control.detach(conn);
                    conn.disconnect();
                    conn = null;
                    if (location == null || location.trim().isEmpty()) {
                        return new Result(Status.FAILED, downloaded, totalBytes, activeValidator,
                                "تحويل غير صالح من السيرفر", serverSupportsResume,
                                contentDisposition, mimeType, currentUrl);
                    }
                    if (hop == MAX_REDIRECTS) {
                        return new Result(Status.FAILED, downloaded, totalBytes, activeValidator,
                                "تحويلات كتيرة جدًا من السيرفر", serverSupportsResume,
                                contentDisposition, mimeType, currentUrl);
                    }
                    currentUrl = resolveRedirect(currentUrl, location);
                    continue;
                }
                break;
            }

            if (conn == null) {
                return new Result(Status.FAILED, downloaded, totalBytes, activeValidator,
                        "الاتصال انقطع", serverSupportsResume, contentDisposition, mimeType, currentUrl);
            }

            contentDisposition = conn.getHeaderField("Content-Disposition");
            mimeType = conn.getContentType();
            String respValidator = pickValidator(
                    conn.getHeaderField("ETag"),
                    conn.getHeaderField("Last-Modified"));

            if (code == 401 || code == 403) {
                return new Result(Status.FAILED, downloaded, totalBytes, activeValidator,
                        "الموقع رفض الطلب", false, contentDisposition, mimeType, currentUrl);
            }
            if (code == 404 || code == 410) {
                return new Result(Status.FAILED, downloaded, totalBytes, activeValidator,
                        "الملف مش موجود", false, contentDisposition, mimeType, currentUrl);
            }

            boolean appendMode = false;

            if (attemptingResume) {
                if (code == HttpURLConnection.HTTP_PARTIAL) { // 206
                    ContentRange cr = parseContentRange(conn.getHeaderField("Content-Range"));
                    if (cr == null || cr.start != existingBytes) {
                        return new Result(Status.NEED_CHOICE, existingBytes, totalBytes, activeValidator,
                                "السيرفر مش ضامن إن الملف نفسه", false,
                                contentDisposition, mimeType, currentUrl);
                    }
                    if (respValidator != null && req.validator != null
                            && !respValidator.equals(req.validator)) {
                        return new Result(Status.NEED_CHOICE, existingBytes, totalBytes, activeValidator,
                                "السيرفر مش ضامن إن الملف نفسه", false,
                                contentDisposition, mimeType, currentUrl);
                    }
                    if (req.expectedTotalBytes > 0) {
                        if (cr.total <= 0 || cr.total != req.expectedTotalBytes) {
                            return new Result(Status.NEED_CHOICE, existingBytes, totalBytes, activeValidator,
                                    "حجم الملف على السيرفر اتغيّر", false,
                                    contentDisposition, mimeType, currentUrl);
                        }
                        totalBytes = cr.total;
                    } else if (cr.total > 0) {
                        totalBytes = cr.total;
                    }
                    if (respValidator != null) {
                        activeValidator = respValidator;
                    }
                    appendMode = true;
                    serverSupportsResume = hasValidator(activeValidator);
                } else if (code == HttpURLConnection.HTTP_OK || code == 416) {
                    // Server ignored Range, If-Range failed, or file shrank: keep partial intact!
                    return new Result(Status.NEED_CHOICE, existingBytes, totalBytes, activeValidator,
                            "السيرفر مش بيدعم الاستكمال أو الملف اتغيّر", false,
                            contentDisposition, mimeType, currentUrl);
                } else {
                    return new Result(Status.FAILED, existingBytes, totalBytes, activeValidator,
                            "فشل التحميل (كود " + code + ")", serverSupportsResume,
                            contentDisposition, mimeType, currentUrl);
                }
            } else {
                if (code == HttpURLConnection.HTTP_OK) {
                    long len = conn.getContentLengthLong();
                    String acceptRanges = conn.getHeaderField("Accept-Ranges");
                    if (req.allowParallel && len >= PARALLEL_MIN_BYTES
                            && "bytes".equalsIgnoreCase(acceptRanges != null ? acceptRanges.trim() : "")
                            && hasValidator(respValidator)) {
                        control.detach(conn);
                        conn.disconnect();
                        conn = null;
                        Result parallel = executeParallel(req, currentUrl, len, respValidator,
                                contentDisposition, mimeType);
                        if (parallel != null) return parallel;
                        return execute(req.withoutParallel());
                    }
                    totalBytes = len >= 0 ? len : -1L;
                    activeValidator = respValidator;
                    boolean rangesNotNone = acceptRanges == null || !"none".equalsIgnoreCase(acceptRanges.trim());
                    serverSupportsResume = hasValidator(activeValidator) && rangesNotNone;
                    downloaded = 0L;
                    appendMode = false;
                } else if (code == HttpURLConnection.HTTP_PARTIAL) {
                    ContentRange cr = parseContentRange(conn.getHeaderField("Content-Range"));
                    if (cr == null || cr.start != 0L) {
                        return new Result(Status.FAILED, 0L, -1L, respValidator,
                                "رد غير متوقع من السيرفر", false,
                                contentDisposition, mimeType, currentUrl);
                    }
                    totalBytes = cr.total > 0 ? cr.total : conn.getContentLengthLong();
                    activeValidator = respValidator;
                    serverSupportsResume = hasValidator(activeValidator);
                    downloaded = 0L;
                    appendMode = false;
                } else {
                    return new Result(Status.FAILED, 0L, -1L, activeValidator,
                            "فشل التحميل (كود " + code + ")", false,
                            contentDisposition, mimeType, currentUrl);
                }
            }

            File parent = partFile.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                return new Result(Status.FAILED, downloaded, totalBytes, activeValidator,
                        "مشكلة في التخزين", serverSupportsResume,
                        contentDisposition, mimeType, currentUrl);
            }

            long lastNotify = 0L;
            if (req.progressListener != null) {
                req.progressListener.onProgress(downloaded, totalBytes);
                lastNotify = System.currentTimeMillis();
            }

            byte[] buffer = new byte[BUFFER_SIZE];
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(partFile, appendMode)) {
                int read;
                while (true) {
                    if (control.isCancelled()) {
                        out.flush();
                        out.close();
                        deleteQuietly(partFile);
                        return new Result(Status.CANCELLED, 0L, totalBytes, activeValidator,
                                "اتلغى", false, contentDisposition, mimeType, currentUrl);
                    }
                    if (control.isPaused()) {
                        out.flush();
                        return new Result(Status.PAUSED, downloaded, totalBytes, activeValidator,
                                "متوقف مؤقتًا", serverSupportsResume,
                                contentDisposition, mimeType, currentUrl);
                    }

                    read = in.read(buffer);
                    if (read == -1) {
                        break;
                    }
                    if (read > 0) {
                        try {
                            out.write(buffer, 0, read);
                        } catch (IOException writeErr) {
                            return new Result(Status.FAILED, downloaded, totalBytes, activeValidator,
                                    classifyStorageError(writeErr), serverSupportsResume,
                                    contentDisposition, mimeType, currentUrl);
                        }
                        downloaded += read;
                        long now = System.currentTimeMillis();
                        if (req.progressListener != null && (now - lastNotify >= PROGRESS_INTERVAL_MS)) {
                            req.progressListener.onProgress(downloaded, totalBytes);
                            lastNotify = now;
                        }
                    }
                }
                out.flush();
            }

            if (control.isCancelled()) {
                deleteQuietly(partFile);
                return new Result(Status.CANCELLED, 0L, totalBytes, activeValidator,
                        "اتلغى", false, contentDisposition, mimeType, currentUrl);
            }
            if (control.isPaused()) {
                return new Result(Status.PAUSED, downloaded, totalBytes, activeValidator,
                        "متوقف مؤقتًا", serverSupportsResume,
                        contentDisposition, mimeType, currentUrl);
            }

            // Final progress update
            if (req.progressListener != null) {
                req.progressListener.onProgress(downloaded, totalBytes);
            }

            // Verify exact size when known
            if (totalBytes > 0 && downloaded != totalBytes) {
                return new Result(Status.FAILED, downloaded, totalBytes, activeValidator,
                        "الملف وصل ناقص", serverSupportsResume,
                        contentDisposition, mimeType, currentUrl);
            }

            return new Result(Status.COMPLETE, downloaded,
                    totalBytes > 0 ? totalBytes : downloaded,
                    activeValidator, "تم", serverSupportsResume,
                    contentDisposition, mimeType, currentUrl);

        } catch (IOException e) {
            if (control.isCancelled()) {
                deleteQuietly(partFile);
                return new Result(Status.CANCELLED, 0L, totalBytes, activeValidator,
                        "اتلغى", false, contentDisposition, mimeType, currentUrl);
            }
            if (control.isPaused()) {
                long actualSize = partFile.exists() ? partFile.length() : downloaded;
                return new Result(Status.PAUSED, actualSize, totalBytes, activeValidator,
                        "متوقف مؤقتًا", serverSupportsResume,
                        contentDisposition, mimeType, currentUrl);
            }
            long actualSize = partFile.exists() ? partFile.length() : downloaded;
            return new Result(Status.FAILED, actualSize, totalBytes, activeValidator,
                    classifyIoError(e), serverSupportsResume,
                    contentDisposition, mimeType, currentUrl);
        } catch (RuntimeException e) {
            if (control.isCancelled()) {
                deleteQuietly(partFile);
                return new Result(Status.CANCELLED, 0L, totalBytes, activeValidator,
                        "اتلغى", false, contentDisposition, mimeType, currentUrl);
            }
            if (control.isPaused()) {
                long actualSize = partFile.exists() ? partFile.length() : downloaded;
                return new Result(Status.PAUSED, actualSize, totalBytes, activeValidator,
                        "متوقف مؤقتًا", serverSupportsResume,
                        contentDisposition, mimeType, currentUrl);
            }
            long actualSize = partFile.exists() ? partFile.length() : downloaded;
            return new Result(Status.FAILED, actualSize, totalBytes, activeValidator,
                    "حدث خطأ أثناء التحميل", serverSupportsResume,
                    contentDisposition, mimeType, currentUrl);
        } finally {
            if (conn != null) {
                control.detach(conn);
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private enum SegmentStatus { COMPLETE, UNSUPPORTED, PAUSED, CANCELLED, FAILED }

    private static final class SegmentResult {
        final SegmentStatus status;
        final String message;
        SegmentResult(SegmentStatus status, String message) { this.status = status; this.message = message; }
    }

    /** Returns null only when range responses cannot be trusted and serial fallback is needed. */
    private static Result executeParallel(Request req, String finalUrl, long totalBytes,
                                          String validator, String disposition, String mimeType) {
        int segmentCount = (int) Math.min(MAX_PARALLEL_SEGMENTS,
                Math.max(2L, (totalBytes + PARALLEL_MIN_BYTES - 1L) / PARALLEL_MIN_BYTES));
        List<File> pieces = new ArrayList<>(segmentCount);
        List<Future<SegmentResult>> futures = new ArrayList<>(segmentCount);
        long baseSize = totalBytes / segmentCount;
        AtomicLong aggregate = new AtomicLong();
        long[] starts = new long[segmentCount];
        long[] ends = new long[segmentCount];
        long cursor = 0L;
        for (int i = 0; i < segmentCount; i++) {
            starts[i] = cursor;
            ends[i] = i == segmentCount - 1 ? totalBytes - 1L : cursor + baseSize - 1L;
            cursor = ends[i] + 1L;
            pieces.add(new File(req.partFile.getPath() + ".seg" + i));
        }
        try {
            for (int i = 0; i < segmentCount; i++) {
                final int index = i;
                futures.add(RANGE_EXECUTOR.submit(() -> downloadSegment(req, finalUrl,
                        starts[index], ends[index], totalBytes, validator, pieces.get(index), aggregate)));
            }
            boolean unsupported = false;
            boolean failed = false;
            String failureMessage = "الاتصال انقطع";
            for (Future<SegmentResult> future : futures) {
                SegmentResult result;
                try { result = future.get(); }
                catch (Exception e) { result = new SegmentResult(SegmentStatus.FAILED, "الاتصال انقطع"); }
                if (result.status == SegmentStatus.UNSUPPORTED) unsupported = true;
                else if (result.status == SegmentStatus.FAILED) {
                    failed = true;
                    if (result.message != null) failureMessage = result.message;
                }
            }
            if (req.control.isCancelled()) {
                return new Result(Status.CANCELLED, 0L, totalBytes, validator, "اتلغى", false,
                        disposition, mimeType, finalUrl);
            }
            if (req.control.isPaused()) {
                return new Result(Status.PAUSED, 0L, totalBytes, validator, "متوقف مؤقتًا", false,
                        disposition, mimeType, finalUrl);
            }
            if (unsupported) return null;
            if (failed) {
                return new Result(Status.FAILED, aggregate.get(), totalBytes, validator,
                        failureMessage, true, disposition, mimeType, finalUrl);
            }
            File parent = req.partFile.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                return new Result(Status.FAILED, 0L, totalBytes, validator, "مشكلة في التخزين", true,
                        disposition, mimeType, finalUrl);
            }
            try (OutputStream out = new FileOutputStream(req.partFile, false)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                for (File piece : pieces) {
                    try (InputStream in = new FileInputStream(piece)) {
                        int read;
                        while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                    }
                }
                out.flush();
            }
            if (!req.partFile.exists() || req.partFile.length() != totalBytes) {
                long actual = req.partFile.exists() ? req.partFile.length() : 0L;
                deleteQuietly(req.partFile);
                return new Result(Status.FAILED, actual, totalBytes, validator, "الملف وصل ناقص", true,
                        disposition, mimeType, finalUrl);
            }
            if (req.progressListener != null) req.progressListener.onProgress(totalBytes, totalBytes);
            return new Result(Status.COMPLETE, totalBytes, totalBytes, validator, "تم", true,
                    disposition, mimeType, finalUrl);
        } catch (IOException e) {
            return new Result(Status.FAILED, req.partFile.exists() ? req.partFile.length() : aggregate.get(),
                    totalBytes, validator, classifyStorageError(e), true, disposition, mimeType, finalUrl);
        } finally {
            for (Future<SegmentResult> future : futures) if (!future.isDone()) future.cancel(true);
            for (File piece : pieces) deleteQuietly(piece);
        }
    }

    private static SegmentResult downloadSegment(Request req, String startUrl, long start, long end,
                                                 long total, String validator, File piece,
                                                 AtomicLong aggregate) {
        HttpURLConnection conn = null;
        String currentUrl = startUrl;
        long received = 0L;
        long lastNotify = 0L;
        try {
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (req.control.isCancelled()) return new SegmentResult(SegmentStatus.CANCELLED, "اتلغى");
                if (req.control.isPaused()) return new SegmentResult(SegmentStatus.PAUSED, "متوقف مؤقتًا");
                conn = (HttpURLConnection) new URL(currentUrl).openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setRequestProperty("Accept-Encoding", "identity");
                conn.setRequestProperty("Range", "bytes=" + start + "-" + end);
                conn.setRequestProperty("If-Range", validator);
                if (req.userAgent != null && !req.userAgent.isEmpty()) conn.setRequestProperty("User-Agent", req.userAgent);
                if (req.referer != null && !req.referer.isEmpty()) conn.setRequestProperty("Referer", req.referer);
                if (req.cookieProvider != null) {
                    String cookie = req.cookieProvider.getCookie(currentUrl);
                    if (cookie != null && !cookie.isEmpty()) conn.setRequestProperty("Cookie", cookie);
                }
                req.control.attach(conn);
                int code = conn.getResponseCode();
                if (isRedirect(code)) {
                    String location = conn.getHeaderField("Location");
                    req.control.detach(conn);
                    conn.disconnect();
                    conn = null;
                    if (location == null || location.trim().isEmpty() || hop == MAX_REDIRECTS) {
                        return new SegmentResult(SegmentStatus.UNSUPPORTED, "");
                    }
                    currentUrl = resolveRedirect(currentUrl, location);
                    continue;
                }
                if (code != HttpURLConnection.HTTP_PARTIAL) return new SegmentResult(SegmentStatus.UNSUPPORTED, "");
                ContentRange range = parseContentRange(conn.getHeaderField("Content-Range"));
                String responseValidator = pickValidator(conn.getHeaderField("ETag"), conn.getHeaderField("Last-Modified"));
                long expectedLength = end - start + 1L;
                long responseLength = conn.getContentLengthLong();
                if (range == null || range.start != start || range.end != end || range.total != total
                        || !validator.equals(responseValidator)
                        || (responseLength >= 0L && responseLength != expectedLength)) {
                    return new SegmentResult(SegmentStatus.UNSUPPORTED, "");
                }
                File parent = piece.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    return new SegmentResult(SegmentStatus.FAILED, "مشكلة في التخزين");
                }
                try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(piece, false)) {
                    byte[] buffer = new byte[BUFFER_SIZE];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (req.control.isCancelled()) return new SegmentResult(SegmentStatus.CANCELLED, "اتلغى");
                        if (req.control.isPaused()) return new SegmentResult(SegmentStatus.PAUSED, "متوقف مؤقتًا");
                        received += read;
                        if (received > expectedLength) return new SegmentResult(SegmentStatus.UNSUPPORTED, "");
                        out.write(buffer, 0, read);
                        long overall = aggregate.addAndGet(read);
                        long now = System.currentTimeMillis();
                        if (req.progressListener != null && now - lastNotify >= PROGRESS_INTERVAL_MS) {
                            req.progressListener.onProgress(overall, total);
                            lastNotify = now;
                        }
                    }
                    out.flush();
                }
                if (received != expectedLength) return new SegmentResult(SegmentStatus.FAILED, "الملف وصل ناقص");
                return new SegmentResult(SegmentStatus.COMPLETE, "تم");
            }
            return new SegmentResult(SegmentStatus.UNSUPPORTED, "");
        } catch (IOException e) {
            if (req.control.isCancelled()) return new SegmentResult(SegmentStatus.CANCELLED, "اتلغى");
            if (req.control.isPaused()) return new SegmentResult(SegmentStatus.PAUSED, "متوقف مؤقتًا");
            return new SegmentResult(SegmentStatus.FAILED, classifyIoError(e));
        } finally {
            if (conn != null) {
                req.control.detach(conn);
                try { conn.disconnect(); } catch (Exception ignored) { }
            }
        }
    }

    private static boolean hasValidator(String v) {
        return v != null && !v.trim().isEmpty();
    }

    private static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    private static String resolveRedirect(String baseUrl, String location) throws IOException {
        try {
            URI base = URI.create(baseUrl);
            return base.resolve(location.trim()).toString();
        } catch (Exception e) {
            return new URL(new URL(baseUrl), location.trim()).toString();
        }
    }

    private static String classifyStorageError(IOException e) {
        String msg = e.getMessage();
        if (msg != null) {
            String lower = msg.toLowerCase(Locale.ROOT);
            if (lower.contains("enospc") || lower.contains("no space")) {
                return "مفيش مساحة كافية";
            }
        }
        return "مشكلة في التخزين";
    }

    private static String classifyIoError(IOException e) {
        String msg = e.getMessage();
        if (msg != null) {
            String lower = msg.toLowerCase(Locale.ROOT);
            if (lower.contains("enospc") || lower.contains("no space")) {
                return "مفيش مساحة كافية";
            }
            if (lower.contains("eacces") || lower.contains("permission denied") || lower.contains("read-only")) {
                return "مشكلة في التخزين";
            }
        }
        return "الاتصال انقطع";
    }

    private static void deleteQuietly(File f) {
        if (f != null && f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }
}
