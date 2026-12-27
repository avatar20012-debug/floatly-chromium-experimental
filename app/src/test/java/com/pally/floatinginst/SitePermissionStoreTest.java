package com.pally.floatinginst;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class SitePermissionStoreTest {
    @Test public void normalizesOriginWithoutPathAndDefaultPort() {
        assertEquals("https://example.com",
                SitePermissionStore.normalizeOrigin("HTTPS://Example.COM:443/path?q=1"));
        assertEquals("http://sub.example.com:8080",
                SitePermissionStore.normalizeOrigin("http://Sub.Example.com:8080/a"));
    }

    @Test public void keepsDifferentSubdomainsAndNonDefaultPortsSeparate() {
        assertEquals("https://www.example.com",
                SitePermissionStore.normalizeOrigin("https://www.example.com/"));
        assertEquals("https://example.com:8443",
                SitePermissionStore.normalizeOrigin("https://example.com:8443/"));
    }

    @Test public void rejectsNonWebOrMalformedOrigins() {
        assertNull(SitePermissionStore.normalizeOrigin("file:///tmp/image.jpg"));
        assertNull(SitePermissionStore.normalizeOrigin("not a url"));
        assertNull(SitePermissionStore.normalizeOrigin(null));
    }
}
