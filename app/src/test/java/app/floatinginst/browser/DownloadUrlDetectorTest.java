package com.pally.floatinginst;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DownloadUrlDetectorTest {
    @Test
    public void detectsFileExtensionAndDownloadRoute() {
        assertTrue(DownloadUrlDetector.isLikelyDownloadUrl(
                "https://files.example.test/ref-1.apk?token=opaque"));
        assertTrue(DownloadUrlDetector.isLikelyDownloadUrl(
                "https://files.example.test/api/download?id=481"));
    }

    @Test
    public void detectsAttachmentDispositionQuery() {
        assertTrue(DownloadUrlDetector.isLikelyDownloadUrl(
                "https://files.example.test/object?response-content-disposition=attachment%3Bfilename%3Dfile.apk"));
    }

    @Test
    public void intermediateDownloadRouteReturningHtmlIsNotAFile() {
        assertTrue(DownloadUrlDetector.isLikelyDownloadUrl(
                "https://files.example.test/download/click?token=redirect"));
        assertFalse(DownloadUrlDetector.isDownloadResponse(null, "text/html; charset=utf-8"));
        assertFalse(DownloadUrlDetector.isDownloadResponse(null, null));
    }

    @Test
    public void leavesOrdinaryPagesAndSignedWebUrlsForWebViewUnlessResponseSaysFile() {
        assertFalse(DownloadUrlDetector.isLikelyDownloadUrl("https://example.test/article?id=4"));
        assertTrue(DownloadUrlDetector.isSignedUrl(
                "https://bucket.example.test/object?X-Amz-Signature=abcdef&Expires=123"));
        assertTrue(DownloadUrlDetector.isSignedUrl(
                "https://private.example.test/object?token=0123456789abcdefghijklmnop"));
        assertFalse(DownloadUrlDetector.isSignedUrl("https://example.test/article?id=4"));
        assertFalse(DownloadUrlDetector.isDownloadResponse(null, "text/html; charset=utf-8"));
        assertFalse(DownloadUrlDetector.isDownloadResponse(null, "application/json"));
    }

    @Test
    public void recognizesDownloadableResponseMetadata() {
        assertTrue(DownloadUrlDetector.isDownloadResponse(
                "attachment; filename=ref-1.apk", "application/octet-stream"));
        assertTrue(DownloadUrlDetector.isDownloadResponse(null, "application/pdf"));
        assertTrue(DownloadUrlDetector.isDownloadResponse(null, "text/csv"));
        assertFalse(DownloadUrlDetector.isDownloadResponse(null, null));
    }
}
