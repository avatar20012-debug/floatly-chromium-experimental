package com.pally.floatinginst;

import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lightweight asynchronous metadata probe for a prospective download. */
public final class DownloadProbe {
    private static final ExecutorService IO = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface Callback {
        void onResult(Result result);
    }

    public static final class Result {
        public final long totalBytes;
        public final String fileName;
        public final String mimeType;
        public final String contentDisposition;
        public final boolean responseReceived;

        Result(long size, String name, String mime, String disposition, boolean received) {
            totalBytes = size;
            fileName = name;
            mimeType = mime;
            contentDisposition = disposition;
            responseReceived = received;
        }
    }

    private DownloadProbe() { }

    /** Metadata lookup used by the confirmation dialog; falls back to a one-byte range request. */
    public static void probe(String url, String userAgent, String referer, Callback callback) {
        runProbe(url, userAgent, referer, true, callback);
    }

    /** Safe navigation preflight: uses HEAD only so an intermediate one-time link is not consumed. */
    public static void probeHeaders(String url, String userAgent, String referer, Callback callback) {
        runProbe(url, userAgent, referer, false, callback);
    }

    private static void runProbe(String url, String userAgent, String referer,
                                 boolean allowRangeFallback, Callback callback) {
        IO.execute(() -> {
            long size = -1;
            String disposition = null;
            String mimeType = null;
            String finalUrl = url;
            boolean received = false;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                configure(connection, userAgent, referer, url);
                connection.setRequestMethod("HEAD");
                int code = connection.getResponseCode();
                if (code >= 200 && code < 400) {
                    received = true;
                    size = length(connection);
                    disposition = connection.getHeaderField("Content-Disposition");
                    mimeType = connection.getContentType();
                    finalUrl = connection.getURL().toString();
                } else {
                    throw new Exception("HEAD unavailable");
                }
            } catch (Exception headError) {
                if (connection != null) connection.disconnect();
                connection = null;
                if (allowRangeFallback) {
                    try {
                        connection = (HttpURLConnection) new URL(url).openConnection();
                        configure(connection, userAgent, referer, url);
                        connection.setRequestProperty("Range", "bytes=0-0");
                        int code = connection.getResponseCode();
                        if (code >= 200 && code < 400) {
                            received = true;
                            String range = connection.getHeaderField("Content-Range");
                            DownloadCore.ContentRange parsed = DownloadCore.parseContentRange(range);
                            if (parsed != null && parsed.total > 0) {
                                size = parsed.total;
                            } else if (code == HttpURLConnection.HTTP_OK) {
                                size = length(connection);
                            }
                            disposition = connection.getHeaderField("Content-Disposition");
                            mimeType = connection.getContentType();
                            finalUrl = connection.getURL().toString();
                        }
                    } catch (Exception ignored) {
                        // The caller can still use the URL itself and present an unknown size.
                    }
                }
            } finally {
                if (connection != null) connection.disconnect();
            }

            String name = DownloadNames.resolve(finalUrl, disposition, mimeType);
            Result result = new Result(size, name, mimeType, disposition, received);
            MAIN.post(() -> {
                if (callback != null) callback.onResult(result);
            });
        });
    }

    private static void configure(HttpURLConnection connection, String userAgent,
                                  String referer, String url) throws Exception {
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setInstanceFollowRedirects(true);
        if (userAgent != null && !userAgent.isEmpty()) {
            connection.setRequestProperty("User-Agent", userAgent);
        }
        if (referer != null && !referer.isEmpty()) {
            connection.setRequestProperty("Referer", referer);
        }
        String cookie = CookieManager.getInstance().getCookie(url);
        if (cookie != null && !cookie.isEmpty()) {
            connection.setRequestProperty("Cookie", cookie);
        }
    }

    private static long length(HttpURLConnection connection) {
        long size = connection.getContentLengthLong();
        if (size < 0) {
            String header = connection.getHeaderField("Content-Length");
            try {
                size = Long.parseLong(header);
            } catch (Exception ignored) { }
        }
        return size;
    }
}
