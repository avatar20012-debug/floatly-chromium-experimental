package com.pally.floatinginst;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.DragAndDropPermissions;
import android.view.DragEvent;
import android.webkit.ValueCallback;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lightweight bridge between Service-hosted WebViews and translucent trampoline activities
 * (PermissionActivity and FilePickerActivity).
 */
public final class ActivityBridge {

    public interface PermissionCallback {
        void onResult(Map<String, Boolean> grants);
    }

    private static final AtomicInteger NEXT_ID = new AtomicInteger(100);
    private static final Map<Integer, PermissionCallback> PERMISSION_CALLBACKS = new HashMap<>();

    // Strictly ONE pending file upload request at a time (Section 3.9)
    private static ValueCallback<Uri[]> pendingFileCallback;
    private static WeakReference<Activity> dragPermissionHost = new WeakReference<>(null);

    private ActivityBridge() {
    }

    public static synchronized void registerDragPermissionHost(Activity activity) {
        dragPermissionHost = new WeakReference<>(activity);
    }

    public static synchronized void unregisterDragPermissionHost(Activity activity) {
        if (dragPermissionHost.get() == activity) {
            dragPermissionHost = new WeakReference<>(null);
        }
    }

    public static DragAndDropPermissions requestDragAndDropPermissions(DragEvent event) {
        Activity activity;
        synchronized (ActivityBridge.class) {
            activity = dragPermissionHost.get();
        }
        if (activity == null || event == null) return null;
        try {
            return activity.requestDragAndDropPermissions(event);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public static synchronized int registerPermissionCallback(PermissionCallback cb) {
        int id = NEXT_ID.incrementAndGet();
        PERMISSION_CALLBACKS.put(id, cb);
        return id;
    }

    public static void requestPermissions(Context context, String[] permissions, PermissionCallback cb) {
        int id = registerPermissionCallback(cb);
        Intent intent = new Intent(context, PermissionActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        intent.putExtra(PermissionActivity.EXTRA_REQ_ID, id);
        intent.putExtra(PermissionActivity.EXTRA_PERMISSIONS, permissions);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            deliverPermissionResult(id, new HashMap<>());
        }
    }

    public static void deliverPermissionResult(int id, Map<String, Boolean> grants) {
        PermissionCallback cb;
        synchronized (ActivityBridge.class) {
            cb = PERMISSION_CALLBACKS.remove(id);
        }
        if (cb != null) {
            cb.onResult(grants);
        }
    }

    /**
     * Starts a file picker if no other upload request is pending. Concurrent requests and
     * launch failures are completed with a null result, so the WebView callback is always consumed.
     *
     * @return true when this request's callback has been accepted or completed; false only when
     *         no callback was supplied.
     */
    public static boolean startFileChooser(Context context, Intent pickerIntent,
                                           ValueCallback<Uri[]> callback) {
        if (callback == null) return false;
        boolean alreadyPending;
        synchronized (ActivityBridge.class) {
            alreadyPending = pendingFileCallback != null;
            if (!alreadyPending) pendingFileCallback = callback;
        }
        if (alreadyPending) {
            deliverSafely(callback, null);
            return true;
        }

        Intent trampoline = new Intent(context, FilePickerActivity.class);
        trampoline.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        trampoline.putExtra(FilePickerActivity.EXTRA_PICKER_INTENT, pickerIntent);
        try {
            context.startActivity(trampoline);
        } catch (Exception e) {
            deliverFileResult(null);
        }
        return true;
    }

    public static void deliverFileResult(Uri[] uris) {
        ValueCallback<Uri[]> cb;
        synchronized (ActivityBridge.class) {
            cb = pendingFileCallback;
            pendingFileCallback = null;
        }
        if (cb != null) deliverSafely(cb, uris);
    }

    private static void deliverSafely(ValueCallback<Uri[]> callback, Uri[] uris) {
        try {
            callback.onReceiveValue(uris);
        } catch (Exception ignored) {
        }
    }
}
