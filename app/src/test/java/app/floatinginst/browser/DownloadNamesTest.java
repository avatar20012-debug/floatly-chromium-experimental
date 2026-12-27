package com.pally.floatinginst;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DownloadNamesTest {

    @Test
    public void prefersUtf8FilenameStar() {
        String name = DownloadNames.extractFromContentDisposition(
                "attachment; filename=\"fallback.txt\"; filename*=UTF-8''%D9%85%D9%84%D9%81%20%D8%AA%D8%AC%D8%B1%D8%A8%D8%A9.pdf");
        assertEquals("ملف تجربة.pdf", name);
    }

    @Test
    public void supportsQuotedFilename() {
        assertEquals("report final.pdf", DownloadNames.extractFromContentDisposition(
                "attachment; filename=\"report final.pdf\""));
    }

    @Test
    public void supportsEscapedQuote() {
        assertEquals("a\"b.txt", DownloadNames.extractFromContentDisposition(
                "attachment; filename=\"a\\\"b.txt\""));
    }

    @Test
    public void extractsNameFromUrlAndDecodesPercent() {
        assertEquals("hello world.txt", DownloadNames.extractFromUrl("https://example.com/path/hello%20world.txt?q=1#top"));
        assertEquals("archive.zip", DownloadNames.extractFromUrl("https://example.com/archive.zip?token=secret"));
        assertNull(DownloadNames.extractFromUrl("https://example.com/"));
    }

    @Test
    public void sanitizesForbiddenCharactersAndTraversal() {
        assertEquals("evil_name_.pdf", DownloadNames.sanitize("../../evil:name?.pdf"));
        assertEquals("download", DownloadNames.sanitize("../../..."));
        assertEquals("c.txt", DownloadNames.sanitize("a/b\\c.txt"));
    }

    @Test
    public void capsFilenameAt120CharactersAndPreservesExtension() {
        String source = "a".repeat(140) + ".pdf";
        String result = DownloadNames.enforceMaxLength(source, 120);
        assertEquals(120, result.length());
        assertTrue(result.endsWith(".pdf"));
    }

    @Test
    public void addsExtensionFromMimeOnlyIfMissing() {
        assertEquals("report.pdf", DownloadNames.resolve("https://x.test/report", null, "application/pdf"));
        assertEquals("report.txt", DownloadNames.resolve("https://x.test/report", null, "text/plain; charset=utf-8"));
        assertEquals("report.csv", DownloadNames.resolve("https://x.test/report.csv", null, "text/csv"));
        assertEquals("report", DownloadNames.resolve("https://x.test/report", null, "application/octet-stream"));
    }

    @Test
    public void contentDispositionWinsOverUrl() {
        assertEquals("header name.pdf", DownloadNames.resolve(
                "https://example.com/from-url.zip",
                "attachment; filename=\"header name.pdf\"",
                "application/pdf"));
    }

    @Test
    public void uniqueNameUsesNumberBeforeExtension() {
        Set<String> existing = new HashSet<>();
        existing.add("report.pdf");
        existing.add("report (1).pdf");
        assertEquals("report (2).pdf", DownloadNames.nextUniqueName("report.pdf", existing::contains));
        assertEquals("new.pdf", DownloadNames.nextUniqueName("new.pdf", existing::contains));
    }
}
