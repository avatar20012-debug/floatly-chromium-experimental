package com.pally.floatinginst;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DownloadOpenPolicyTest {
    @Test public void apkByMimeTypeUsesInstallerPath() {
        assertTrue(DownloadOpenPolicy.isApk("download.bin", "application/vnd.android.package-archive"));
    }

    @Test public void apkByFilenameUsesInstallerPathEvenWhenMimeIsGeneric() {
        assertTrue(DownloadOpenPolicy.isApk("HDO_BOX.apk", "application/octet-stream"));
    }

    @Test public void ordinaryFilesUseRegularOpenFlow() {
        assertFalse(DownloadOpenPolicy.isApk("manual.pdf", "application/pdf"));
    }
}
