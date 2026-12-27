package com.pally.floatinginst;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.webkit.CookieManager;
import android.widget.Toast;

import org.json.JSONArray;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Integrated download manager with synchronized in-memory state, JSON SharedPreferences persistence
 * (max 50 items, rate-limited disk writes), 3-thread executor, process-kill recovery,
 * and public Downloads export (MediaStore on Android 10+, public Downloads dir on Android 8-9).
 */
public final class Downloads {

    public static final int MAX_ITEMS = 50;
    private static final String PREF_NAME = "downloads";
    private static final String KEY_ITEMS = "items";
    private static final long SAVE_THROTTLE_MS = 1000L;

    public interface Listener {
        void onDownloadsChanged();
    }

    private static Downloads instance;

    private final Context appContext;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<DownloadItem> items = new ArrayList<>();
    private final Map<String, DownloadCore.Control> controls = new HashMap<>();
    private final List<Listener> listeners = new ArrayList<>();
    private long lastPersistAt = 0L;
    private boolean pendingPersist = false;

    private Downloads(Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        loadAndRecover();
    }

    public static synchronized Downloads getInstance(Context context) {
        if (instance == null) {
            instance = new Downloads(context);
        }
        return instance;
    }

    public synchronized void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
        }
    }

    public synchronized void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyListeners() {
        final List<Listener> copy;
        synchronized (this) {
            copy = new ArrayList<>(listeners);
        }
        mainHandler.post(() -> {
            for (Listener l : copy) {
                try {
                    l.onDownloadsChanged();
                } catch (Exception ignored) {
                }
            }
        });
    }

    public File getPartFile(String id) {
        File dir = appContext.getExternalFilesDir("downloads");
        if (dir == null) {
            dir = new File(appContext.getFilesDir(), "downloads");
        }
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, id + ".part");
    }

    public synchronized List<DownloadItem> listSnapshot() {
        List<DownloadItem> out = new ArrayList<>(items.size());
        for (DownloadItem item : items) {
            out.add(item.copy());
        }
        return out;
    }

    public synchronized int activeCount() {
        int c = 0;
        for (DownloadItem item : items) {
            if (item.isActive()) c++;
        }
        return c;
    }

    /**
     * Returns overall percentage (0..100) across active downloads with known total size, or -1 if indeterminate.
     */
    public synchronized int overallActiveProgress() {
        long dl = 0L;
        long total = 0L;
        for (DownloadItem item : items) {
            if (item.isActive() && item.totalBytes > 0L) {
                dl += Math.min(item.downloadedBytes, item.totalBytes);
                total += item.totalBytes;
            }
        }
        if (total <= 0L) return -1;
        return (int) Math.min(100L, Math.max(0L, (dl * 100L) / total));
    }

    public DownloadItem enqueue(String url, String userAgent, String contentDisposition,
                                String mimeType, String referer) {
        String name = DownloadNames.resolve(url, contentDisposition, mimeType);
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        DownloadItem item = new DownloadItem(id, url, referer, userAgent, name, mimeType);

        synchronized (this) {
            items.add(0, item);
            pruneIfNeededLocked();
            persistNowLocked();
        }
        notifyListeners();
        ensureStoragePermissionAndRun(item.id, false);
        return item;
    }

    public void pause(String id) {
        DownloadCore.Control ctrl;
        synchronized (this) {
            DownloadItem item = findLocked(id);
            if (item == null) return;
            ctrl = controls.get(id);
            if (DownloadItem.STATUS_QUEUED.equals(item.status) && ctrl == null) {
                item.status = DownloadItem.STATUS_PAUSED;
                item.message = "متوقف مؤقتًا";
                persistNowLocked();
                notifyListeners();
                DownloadService.sync(appContext);
                return;
            }
        }
        if (ctrl != null) {
            ctrl.requestPause();
        }
    }

    public void cancel(String id) {
        DownloadCore.Control ctrl;
        synchronized (this) {
            DownloadItem item = findLocked(id);
            if (item == null) return;
            ctrl = controls.get(id);
            if (ctrl == null) {
                deletePartQuietly(id);
                item.status = DownloadItem.STATUS_CANCELLED;
                item.message = "اتلغى";
                item.downloadedBytes = 0L;
                item.canResume = false;
                persistNowLocked();
                notifyListeners();
                DownloadService.sync(appContext);
                return;
            }
        }
        ctrl.requestCancel();
    }

    public void resume(String id) {
        synchronized (this) {
            DownloadItem item = findLocked(id);
            if (item == null || item.isActive()) return;
            File part = getPartFile(id);
            if (part.exists()) {
                item.downloadedBytes = part.length();
            }
            item.status = DownloadItem.STATUS_QUEUED;
            item.message = "في الانتظار";
            persistNowLocked();
        }
        notifyListeners();
        ensureStoragePermissionAndRun(id, true);
    }

    public void restartFromScratch(String id) {
        synchronized (this) {
            DownloadItem item = findLocked(id);
            if (item == null || item.isActive()) return;
            deletePartQuietly(id);
            item.downloadedBytes = 0L;
            item.totalBytes = -1L;
            item.validator = null;
            item.canResume = false;
            item.status = DownloadItem.STATUS_QUEUED;
            item.message = "في الانتظار";
            persistNowLocked();
        }
        notifyListeners();
        ensureStoragePermissionAndRun(id, false);
    }

    public void remove(String id) {
        DownloadCore.Control ctrl;
        synchronized (this) {
            ctrl = controls.remove(id);
            DownloadItem item = findLocked(id);
            if (item != null) {
                items.remove(item);
                deletePartQuietly(id);
                persistNowLocked();
            }
        }
        if (ctrl != null) {
            ctrl.requestCancel();
        }
        notifyListeners();
        DownloadService.sync(appContext);
    }

    public void openFile(Context context, DownloadItem item) {
        if (item == null || !DownloadItem.STATUS_DONE.equals(item.status)) return;
        Uri uri = null;
        if (item.contentUri != null && !item.contentUri.isEmpty()) {
            uri = Uri.parse(item.contentUri);
        } else if (item.filePath != null && !item.filePath.isEmpty()) {
            File f = new File(item.filePath);
            if (f.exists()) {
                uri = DownloadFileProvider.uriForFile(appContext.getPackageName(), f);
            }
        }
        if (uri == null) {
            Toast.makeText(context, "الملف مش موجود على الجهاز", Toast.LENGTH_SHORT).show();
            return;
        }
        String mime = (item.mimeType != null && !item.mimeType.isEmpty())
                ? stripMimeParams(item.mimeType)
                : "*/*";
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(uri, mime);
        view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            context.startActivity(view);
        } catch (Exception e) {
            // Fallback with wildcard mime type
            try {
                Intent fallback = new Intent(Intent.ACTION_VIEW);
                fallback.setDataAndType(uri, "*/*");
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                context.startActivity(fallback);
            } catch (Exception ignored) {
                Toast.makeText(context, R.string.download_open_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    public void shareFile(Context context, DownloadItem item) {
        if (item == null || !DownloadItem.STATUS_DONE.equals(item.status)) return;
        Uri uri = item.contentUri != null && !item.contentUri.isEmpty()
                ? Uri.parse(item.contentUri) : null;
        if (uri == null && item.filePath != null && !item.filePath.isEmpty()) {
            File file = new File(item.filePath);
            if (file.exists()) uri = DownloadFileProvider.uriForFile(appContext.getPackageName(), file);
        }
        if (uri == null) return;
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(item.mimeType != null && !item.mimeType.isEmpty()
                    ? stripMimeParams(item.mimeType) : "*/*");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, context.getString(R.string.share));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } catch (Exception ignored) {
            Toast.makeText(context, R.string.download_open_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void ensureStoragePermissionAndRun(String id, boolean resume) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            if (appContext.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityBridge.requestPermissions(
                        appContext,
                        new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                        grants -> {
                            Boolean ok = grants.get(Manifest.permission.WRITE_EXTERNAL_STORAGE);
                            if (Boolean.TRUE.equals(ok)) {
                                submitDownload(id, resume);
                            } else {
                                synchronized (Downloads.this) {
                                    DownloadItem item = findLocked(id);
                                    if (item != null) {
                                        item.status = DownloadItem.STATUS_FAILED;
                                        item.message = "مشكلة في التخزين (إذن التخزين مرفوض)";
                                        persistNowLocked();
                                    }
                                }
                                notifyListeners();
                                DownloadService.sync(appContext);
                            }
                        });
                return;
            }
        }
        submitDownload(id, resume);
    }

    private void submitDownload(String id, boolean resume) {
        DownloadCore.Control ctrl = new DownloadCore.Control();
        synchronized (this) {
            DownloadItem item = findLocked(id);
            if (item == null) return;
            controls.put(id, ctrl);
        }
        DownloadService.sync(appContext);

        executor.execute(() -> runTransfer(id, resume, ctrl));
    }

    private void runTransfer(String id, boolean resume, DownloadCore.Control ctrl) {
        DownloadItem snap;
        synchronized (this) {
            DownloadItem item = findLocked(id);
            if (item == null || ctrl.isCancelled()) {
                controls.remove(id);
                if (ctrl.isCancelled()) {
                    deletePartQuietly(id);
                }
                DownloadService.sync(appContext);
                return;
            }
            if (ctrl.isPaused()) {
                item.status = DownloadItem.STATUS_PAUSED;
                item.message = "متوقف مؤقتًا";
                controls.remove(id);
                persistNowLocked();
                notifyListeners();
                DownloadService.sync(appContext);
                return;
            }
            item.status = DownloadItem.STATUS_RUNNING;
            item.message = "بينزل";
            item.speedSampleAt = System.currentTimeMillis();
            item.speedSampleBytes = item.downloadedBytes;
            item.bytesPerSecond = 0L;
            persistNowLocked();
            snap = item.copy();
        }
        notifyListeners();
        DownloadService.sync(appContext);

        deleteParallelPartsQuietly(id);
        File partFile = getPartFile(id);
        DownloadCore.CookieProvider cookieProvider = url -> {
            try {
                return CookieManager.getInstance().getCookie(url);
            } catch (Exception e) {
                return null;
            }
        };

        DownloadCore.ProgressListener progressListener = (dl, total) -> {
            synchronized (Downloads.this) {
                DownloadItem item = findLocked(id);
                if (item != null && DownloadItem.STATUS_RUNNING.equals(item.status)) {
                    long safeDownloaded = Math.max(dl, item.downloadedBytes);
                    long now = System.currentTimeMillis();
                    if (item.speedSampleAt > 0L && now > item.speedSampleAt
                            && safeDownloaded >= item.speedSampleBytes) {
                        item.bytesPerSecond = (safeDownloaded - item.speedSampleBytes) * 1000L
                                / Math.max(1L, now - item.speedSampleAt);
                    }
                    item.speedSampleAt = now;
                    item.speedSampleBytes = safeDownloaded;
                    item.downloadedBytes = safeDownloaded;
                    if (total > 0L) {
                        item.totalBytes = total;
                    }
                    persistThrottledLocked();
                }
            }
            DownloadService.updateProgressIfRunning(appContext);
        };

        DownloadCore.Request request = new DownloadCore.Request(
                snap.url,
                partFile,
                snap.userAgent,
                snap.referer,
                resume,
                snap.validator,
                snap.totalBytes,
                cookieProvider,
                progressListener,
                ctrl,
                true
        );

        DownloadCore.Result result = DownloadCore.execute(request);
        DownloadItem completedItem = null;

        // Update filename/mime from server response headers on fresh download if better
        String resolvedName = snap.fileName;
        String resolvedMime = (result.mimeType != null && !result.mimeType.isEmpty())
                ? stripMimeParams(result.mimeType) : snap.mimeType;
        if (!resume && (result.contentDisposition != null || result.mimeType != null)) {
            resolvedName = DownloadNames.resolve(
                    result.finalUrl != null ? result.finalUrl : snap.url,
                    result.contentDisposition,
                    resolvedMime);
        }

        if (result.status == DownloadCore.Status.COMPLETE) {
            ExportResult exported = exportToPublicDownloads(partFile, resolvedName, resolvedMime);
            synchronized (this) {
                controls.remove(id);
                DownloadItem item = findLocked(id);
                if (item != null) {
                    item.fileName = exported.finalName != null ? exported.finalName : resolvedName;
                    item.mimeType = resolvedMime;
                    item.downloadedBytes = result.downloadedBytes;
                    item.totalBytes = result.totalBytes;
                    item.validator = result.validator;
                    item.canResume = false;
                    if (exported.success) {
                        item.status = DownloadItem.STATUS_DONE;
                        item.message = "تم";
                        item.contentUri = exported.contentUri;
                        item.filePath = exported.filePath;
                        deletePartQuietly(id);
                        completedItem = item.copy();
                    } else {
                        item.status = DownloadItem.STATUS_FAILED;
                        item.message = exported.errorMessage != null ? exported.errorMessage : "مشكلة في التخزين";
                    }
                    persistNowLocked();
                }
            }
        } else {
            synchronized (this) {
                controls.remove(id);
                DownloadItem item = findLocked(id);
                if (item != null) {
                    item.fileName = resolvedName;
                    if (resolvedMime != null) item.mimeType = resolvedMime;
                    item.downloadedBytes = result.downloadedBytes;
                    if (result.totalBytes > 0L) item.totalBytes = result.totalBytes;
                    item.validator = result.validator;
                    item.canResume = result.canResume;
                    item.message = result.message;

                    switch (result.status) {
                        case PAUSED:
                            item.status = DownloadItem.STATUS_PAUSED;
                            break;
                        case CANCELLED:
                            item.status = DownloadItem.STATUS_CANCELLED;
                            item.downloadedBytes = 0L;
                            deletePartQuietly(id);
                            break;
                        case NEED_CHOICE:
                            item.status = DownloadItem.STATUS_CHOICE;
                            // Intentionally keep partial file untouched until user decides!
                            break;
                        case FAILED:
                        default:
                            item.status = DownloadItem.STATUS_FAILED;
                            break;
                    }
                    persistNowLocked();
                }
            }
        }

        notifyListeners();
        DownloadService.sync(appContext);
        if (completedItem != null) {
            DownloadItem promptItem = completedItem.copy();
            mainHandler.post(() -> DownloadCompletionPrompt.enqueue(appContext,
                    promptItem.fileName, () -> openFile(appContext, promptItem)));
            Uri completedUri = completedItem.contentUri != null
                    ? Uri.parse(completedItem.contentUri) : null;
            if (completedUri == null && completedItem.filePath != null) {
                try {
                    completedUri = DownloadFileProvider.uriForFile(
                            appContext.getPackageName(), new File(completedItem.filePath));
                } catch (Exception ignored) { }
            }
            DownloadNotifications.notifyCompleted(appContext,
                    Integer.toUnsignedLong(completedItem.id.hashCode()), completedItem.fileName,
                    completedItem.mimeType, completedUri);
        }
    }

    private static final class ExportResult {
        final boolean success;
        final String finalName;
        final String contentUri;
        final String filePath;
        final String errorMessage;

        ExportResult(boolean success, String finalName, String contentUri, String filePath, String errorMessage) {
            this.success = success;
            this.finalName = finalName;
            this.contentUri = contentUri;
            this.filePath = filePath;
            this.errorMessage = errorMessage;
        }
    }

    private ExportResult exportToPublicDownloads(File partFile, String desiredName, String mimeType) {
        if (!partFile.exists()) {
            return new ExportResult(false, desiredName, null, null, "مشكلة في التخزين");
        }
        String safeMime = (mimeType != null && !mimeType.isEmpty())
                ? stripMimeParams(mimeType) : "application/octet-stream";

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return exportViaMediaStore(partFile, desiredName, safeMime);
        } else {
            return exportToLegacyDownloads(partFile, desiredName, safeMime);
        }
    }

    private ExportResult exportViaMediaStore(File partFile, String desiredName, String mimeType) {
        ContentResolver resolver = appContext.getContentResolver();
        String uniqueName = DownloadNames.nextUniqueName(desiredName, name -> mediaStoreNameExists(resolver, name));

        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, uniqueName);
        values.put(MediaStore.Downloads.MIME_TYPE, mimeType);
        values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.Downloads.IS_PENDING, 1);

        Uri inserted = null;
        try {
            inserted = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (inserted == null) {
                return new ExportResult(false, uniqueName, null, null, "مشكلة في التخزين");
            }
            try (InputStream in = new FileInputStream(partFile);
                 OutputStream out = resolver.openOutputStream(inserted)) {
                if (out == null) {
                    resolver.delete(inserted, null, null);
                    return new ExportResult(false, uniqueName, null, null, "مشكلة في التخزين");
                }
                copyStream(in, out);
            }
            ContentValues doneValues = new ContentValues();
            doneValues.put(MediaStore.Downloads.IS_PENDING, 0);
            resolver.update(inserted, doneValues, null, null);
            return new ExportResult(true, uniqueName, inserted.toString(), null, null);
        } catch (IOException e) {
            if (inserted != null) {
                try {
                    resolver.delete(inserted, null, null);
                } catch (Exception ignored) {
                }
            }
            String err = (e.getMessage() != null && e.getMessage().toLowerCase(Locale.ROOT).contains("enospc"))
                    ? "مفيش مساحة كافية" : "مشكلة في التخزين";
            return new ExportResult(false, uniqueName, null, null, err);
        } catch (Exception e) {
            if (inserted != null) {
                try {
                    resolver.delete(inserted, null, null);
                } catch (Exception ignored) {
                }
            }
            return new ExportResult(false, uniqueName, null, null, "مشكلة في التخزين");
        }
    }

    private boolean mediaStoreNameExists(ContentResolver resolver, String displayName) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false;
        String[] projection = new String[]{MediaStore.Downloads._ID};
        String selection = MediaStore.Downloads.DISPLAY_NAME + "=?";
        try (Cursor c = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                new String[]{displayName},
                null)) {
            return c != null && c.getCount() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private ExportResult exportToLegacyDownloads(File partFile, String desiredName, String mimeType) {
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!dir.exists() && !dir.mkdirs()) {
            return new ExportResult(false, desiredName, null, null, "مشكلة في التخزين");
        }
        String uniqueName = DownloadNames.nextUniqueName(desiredName, name -> new File(dir, name).exists());
        File target = new File(dir, uniqueName);
        try (InputStream in = new FileInputStream(partFile);
             OutputStream out = new FileOutputStream(target)) {
            copyStream(in, out);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            target.delete();
            String err = (e.getMessage() != null && e.getMessage().toLowerCase(Locale.ROOT).contains("enospc"))
                    ? "مفيش مساحة كافية" : "مشكلة في التخزين";
            return new ExportResult(false, uniqueName, null, null, err);
        }

        Uri providerUri = DownloadFileProvider.uriForFile(appContext.getPackageName(), target);
        MediaScannerConnection.scanFile(
                appContext,
                new String[]{target.getAbsolutePath()},
                new String[]{mimeType},
                (path, scannedUri) -> {
                    if (scannedUri != null) {
                        synchronized (Downloads.this) {
                            for (DownloadItem it : items) {
                                if (path.equals(it.filePath)) {
                                    it.contentUri = scannedUri.toString();
                                    persistNowLocked();
                                    break;
                                }
                            }
                        }
                    }
                });
        return new ExportResult(true, uniqueName, providerUri.toString(), target.getAbsolutePath(), null);
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        out.flush();
    }

    private void loadAndRecover() {
        String raw = prefs.getString(KEY_ITEMS, null);
        if (raw == null || raw.isEmpty()) return;
        boolean modified = false;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                DownloadItem item = DownloadItem.fromJson(arr.optJSONObject(i));
                if (item == null) continue;
                // Section 3.7: If process was killed during transfer, recover as paused with actual partial size
                if (item.isActive()) {
                    File part = getPartFile(item.id);
                    item.downloadedBytes = part.exists() ? part.length() : 0L;
                    item.status = DownloadItem.STATUS_PAUSED;
                    item.message = "اتقطع لما التطبيق اتقفل";
                    modified = true;
                }
                items.add(item);
            }
        } catch (Exception ignored) {
        }
        if (modified) {
            synchronized (this) {
                persistNowLocked();
            }
        }
    }

    private void pruneIfNeededLocked() {
        while (items.size() > MAX_ITEMS) {
            int idxToRemove = -1;
            for (int i = items.size() - 1; i >= 0; i--) {
                if (!items.get(i).isActive()) {
                    idxToRemove = i;
                    break;
                }
            }
            if (idxToRemove < 0) break;
            DownloadItem removed = items.remove(idxToRemove);
            deletePartQuietly(removed.id);
        }
    }

    private DownloadItem findLocked(String id) {
        for (DownloadItem it : items) {
            if (it.id.equals(id)) return it;
        }
        return null;
    }

    private void deletePartQuietly(String id) {
        File f = getPartFile(id);
        if (f.exists()) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        deleteParallelPartsQuietly(id);
    }

    private void deleteParallelPartsQuietly(String id) {
        String base = getPartFile(id).getPath();
        for (int i = 0; i < DownloadCore.MAX_PARALLEL_SEGMENTS; i++) {
            File segment = new File(base + ".seg" + i);
            if (segment.exists()) {
                //noinspection ResultOfMethodCallIgnored
                segment.delete();
            }
        }
    }

    private void persistThrottledLocked() {
        long now = System.currentTimeMillis();
        if (now - lastPersistAt >= SAVE_THROTTLE_MS) {
            persistNowLocked();
        } else if (!pendingPersist) {
            pendingPersist = true;
            long delay = SAVE_THROTTLE_MS - (now - lastPersistAt);
            mainHandler.postDelayed(() -> {
                synchronized (Downloads.this) {
                    pendingPersist = false;
                    persistNowLocked();
                }
            }, Math.max(100L, delay));
        }
    }

    private void persistNowLocked() {
        lastPersistAt = System.currentTimeMillis();
        JSONArray arr = new JSONArray();
        for (DownloadItem it : items) {
            arr.put(it.toJson());
        }
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply();
    }

    private static String stripMimeParams(String mime) {
        if (mime == null) return "";
        int semi = mime.indexOf(';');
        return semi >= 0 ? mime.substring(0, semi).trim() : mime.trim();
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0L) return "—";
        if (bytes < 1024L) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb);
        double gb = mb / 1024.0;
        return String.format(Locale.US, "%.2f GB", gb);
    }
}
