package com.pally.floatinginst;

import android.net.Uri;
import android.webkit.ValueCallback;

import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class ActivityBridgeFileResultTest {
    private static final Field PENDING_CALLBACK = pendingCallbackField();

    private static Field pendingCallbackField() {
        try {
            Field field = ActivityBridge.class.getDeclaredField("pendingFileCallback");
            field.setAccessible(true);
            return field;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @After public void clearPendingCallback() throws IllegalAccessException {
        PENDING_CALLBACK.set(null, null);
    }

    @Test public void resultCallbackIsClearedBeforeDeliveryAndCannotRunTwice() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        ValueCallback<Uri[]> callback = value -> {
            assertNull(value);
            calls.incrementAndGet();
        };
        PENDING_CALLBACK.set(null, callback);

        ActivityBridge.deliverFileResult(null);
        ActivityBridge.deliverFileResult(null);

        assertEquals(1, calls.get());
        assertNull(PENDING_CALLBACK.get(null));
    }
}
