package com.pally.floatinginst;

import org.json.JSONObject;

/**
 * Represents a single download entry. Cookies are intentionally never stored here;
 * they are read live from CookieManager during HTTP requests.
 */
public final class DownloadItem {

    public static final String STATUS_QUEUED = "queued";
    public static final String STATUS_RUNNING = "running";
    public static final String STATUS_PAUSED = "paused";
    public static final String STATUS_FAILED = "failed";
    public static final String STATUS_CANCELLED = "cancelled";
    public static final String STATUS_DONE = "done";
    public static final String STATUS_CHOICE = "choice";

    public final String id;
    public String url;
    public String referer;
    public String userAgent;
    public String fileName;
    public String mimeType;
    public String status;
    public String message;
    public String validator;
    public long downloadedBytes;
    public long totalBytes;
    public long bytesPerSecond;
    public long speedSampleBytes;
    public long speedSampleAt;
    public boolean canResume;
    public String contentUri;
    public String filePath;
    public long createdAt;

    public DownloadItem(String id, String url, String referer, String userAgent,
                        String fileName, String mimeType) {
        this.id = id;
        this.url = url;
        this.referer = referer;
        this.userAgent = userAgent;
        this.fileName = fileName;
        this.mimeType = mimeType;
        this.status = STATUS_QUEUED;
        this.message = "في الانتظار";
        this.validator = null;
        this.downloadedBytes = 0L;
        this.totalBytes = -1L;
        this.canResume = false;
        this.contentUri = null;
        this.filePath = null;
        this.createdAt = System.currentTimeMillis();
    }

    public boolean isActive() {
        return STATUS_QUEUED.equals(status) || STATUS_RUNNING.equals(status);
    }

    public boolean canResumeFromFailure() {
        return downloadedBytes > 0L
                && canResume
                && validator != null
                && !validator.trim().isEmpty();
    }

    public DownloadItem copy() {
        DownloadItem c = new DownloadItem(id, url, referer, userAgent, fileName, mimeType);
        c.status = status;
        c.message = message;
        c.validator = validator;
        c.downloadedBytes = downloadedBytes;
        c.totalBytes = totalBytes;
        c.bytesPerSecond = bytesPerSecond;
        c.speedSampleBytes = speedSampleBytes;
        c.speedSampleAt = speedSampleAt;
        c.canResume = canResume;
        c.contentUri = contentUri;
        c.filePath = filePath;
        c.createdAt = createdAt;
        return c;
    }

    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("url", url);
            o.put("referer", referer != null ? referer : "");
            o.put("ua", userAgent != null ? userAgent : "");
            o.put("name", fileName != null ? fileName : DownloadNames.DEFAULT_NAME);
            o.put("mime", mimeType != null ? mimeType : "");
            o.put("status", status != null ? status : STATUS_PAUSED);
            o.put("msg", message != null ? message : "");
            o.put("val", validator != null ? validator : "");
            o.put("dl", downloadedBytes);
            o.put("total", totalBytes);
            o.put("resume", canResume);
            o.put("uri", contentUri != null ? contentUri : "");
            o.put("path", filePath != null ? filePath : "");
            o.put("ts", createdAt);
        } catch (Exception ignored) {
        }
        return o;
    }

    public static DownloadItem fromJson(JSONObject o) {
        if (o == null) return null;
        String id = o.optString("id", "");
        String url = o.optString("url", "");
        if (id.isEmpty() || url.isEmpty()) return null;
        DownloadItem item = new DownloadItem(
                id,
                url,
                emptyToNull(o.optString("referer", "")),
                emptyToNull(o.optString("ua", "")),
                o.optString("name", DownloadNames.DEFAULT_NAME),
                emptyToNull(o.optString("mime", ""))
        );
        item.status = o.optString("status", STATUS_PAUSED);
        item.message = o.optString("msg", "");
        item.validator = emptyToNull(o.optString("val", ""));
        item.downloadedBytes = Math.max(0L, o.optLong("dl", 0L));
        item.totalBytes = o.optLong("total", -1L);
        item.canResume = o.optBoolean("resume", false);
        item.contentUri = emptyToNull(o.optString("uri", ""));
        item.filePath = emptyToNull(o.optString("path", ""));
        item.createdAt = o.optLong("ts", System.currentTimeMillis());
        return item;
    }

    private static String emptyToNull(String s) {
        return (s == null || s.isEmpty()) ? null : s;
    }
}
