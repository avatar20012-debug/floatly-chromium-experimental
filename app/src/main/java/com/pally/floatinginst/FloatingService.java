package com.pally.floatinginst;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Owns all floating browser windows as an Android foreground service.
 * Starts only when the user explicitly opens a window, START_NOT_STICKY by design.
 */
public final class FloatingService extends Service implements FloatingWindow.Host {

    public static final String ACTION_OPEN = "com.pally.floatinginst.OPEN";
    public static final String ACTION_SHOW = "com.pally.floatinginst.SHOW";
    public static final String ACTION_CLOSE = "com.pally.floatinginst.CLOSE";
    public static final String ACTION_CLOSE_ALL = "com.pally.floatinginst.CLOSE_ALL";
    public static final String ACTION_NEW = "com.pally.floatinginst.NEW";
    public static final String ACTION_ENSURE = "com.pally.floatinginst.ENSURE";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_WINDOW_ID = "window_id";
    public static final String EXTRA_OPEN_VIA_BINDER = "open_via_binder";

    public static final int MAX_WINDOWS = 8;

    private static final String CHANNEL_ID = "floating_windows_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final AtomicInteger NEXT_WINDOW_ID = new AtomicInteger(0);
    private static volatile FloatingService runningInstance;

    private final IBinder binder = new LocalBinder();
    private final List<FloatingWindow> windows = new ArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private WindowManager windowManager;
    private HistoryStore historyStore;
    private SessionStore sessionStore;
    private DownloadsDialog downloadsDialog;
    private boolean startedAsExplicitRequest;
    private boolean restoringSession;
    private boolean preserveSessionOnDestroy;

    public final class LocalBinder extends Binder {
        public FloatingService getService() {
            return FloatingService.this;
        }
    }

    public static void open(Context context, String url) {
        Intent i = new Intent(context, FloatingService.class);
        i.setAction(ACTION_OPEN);
        i.putExtra(EXTRA_URL, url);
        start(context, i);
    }

    public static void show(Context context, int windowId) {
        Intent i = new Intent(context, FloatingService.class);
        i.setAction(ACTION_SHOW);
        i.putExtra(EXTRA_WINDOW_ID, windowId);
        start(context, i);
    }

    public static void close(Context context, int windowId) {
        Intent i = new Intent(context, FloatingService.class);
        i.setAction(ACTION_CLOSE);
        i.putExtra(EXTRA_WINDOW_ID, windowId);
        start(context, i);
    }

    public static void closeAll(Context context) {
        Intent i = new Intent(context, FloatingService.class);
        i.setAction(ACTION_CLOSE_ALL);
        start(context, i);
    }

    public static void createNew(Context context) {
        Intent i = new Intent(context, FloatingService.class);
        i.setAction(ACTION_NEW);
        i.putExtra(EXTRA_URL, AppPreferences.startPage(context));
        start(context, i);
    }

    public static void clearWebCache() {
        FloatingService service = runningInstance;
        if (service != null) {
            for (FloatingWindow window : new ArrayList<>(service.windows)) window.clearWebCache();
        } else {
            try {
                Context context = FloatingInstApp.appContext();
                if (context != null) {
                    WebView temporary = new WebView(context);
                    temporary.clearCache(true);
                    temporary.destroy();
                }
            } catch (Exception ignored) { }
        }
    }

    public static void applyWindowOpacity() {
        FloatingService service = runningInstance;
        if (service == null) return;
        float opacity = AppPreferences.windowOpacity(service);
        for (FloatingWindow window : new ArrayList<>(service.windows)) window.setWindowOpacity(opacity);
    }

    public static void applyOverlayGuard() {
        FloatingService service = runningInstance;
        if (service == null) return;
        for (FloatingWindow window : new ArrayList<>(service.windows)) window.applyOverlayGuard();
    }

    public static void applyCancelConfirmPopupGuard() {
        FloatingService service = runningInstance;
        if (service == null) return;
        for (FloatingWindow window : new ArrayList<>(service.windows)) {
            window.applyCancelConfirmPopupGuard();
        }
    }

    private static void start(Context context, Intent i) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(i);
        } else {
            context.startService(i);
        }
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleController.wrapForServices(newBase));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        FloatingInstApp.initializeServices(this);
        runningInstance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        historyStore = new HistoryStore(this);
        sessionStore = new SessionStore(this);
        downloadsDialog = new DownloadsDialog(this, this::minimizeAllWindows);
        ensureNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Must promptly promote when called with startForegroundService on API 26+.
        startForegroundCompat(buildNotification());

        if (intent == null || intent.getAction() == null) {
            // START_NOT_STICKY: a null restart never recreates windows the user didn't ask to reopen.
            stopIfEmpty();
            return START_NOT_STICKY;
        }

        String action = intent.getAction();
        if ((ACTION_OPEN.equals(action) || ACTION_NEW.equals(action))
                && !intent.getBooleanExtra(EXTRA_OPEN_VIA_BINDER, false)) {
            String url = intent.getStringExtra(EXTRA_URL);
            String normalized = LinkRouter.normalizeInput(url);
            showOrToast(() -> openNewWindow(normalized, null));
        } else if (ACTION_SHOW.equals(action)) {
            int id = intent.getIntExtra(EXTRA_WINDOW_ID, -1);
            FloatingWindow w = findWindow(id);
            if (w != null) {
                w.bringToFront();
            }
        } else if (ACTION_CLOSE.equals(action)) {
            int id = intent.getIntExtra(EXTRA_WINDOW_ID, -1);
            FloatingWindow w = findWindow(id);
            if (w != null) {
                w.destroy(true);
            }
        } else if (ACTION_CLOSE_ALL.equals(action)) {
            for (FloatingWindow w : new ArrayList<>(windows)) {
                w.destroy(true);
            }
            sessionStore.clear();
            updateNotification();
            stopSelfSafely();
        } else if (ACTION_ENSURE.equals(action)) {
            // The bound Activity issues its explicit open or resume command once connected.
        }

        updateNotification();
        return START_NOT_STICKY;
    }

    private interface ThrowingAction {
        void run() throws WindowLimitException;
    }

    private static final class WindowLimitException extends Exception {
        WindowLimitException() { super("maximum windows reached"); }
    }

    private void showOrToast(ThrowingAction action) {
        try {
            action.run();
        } catch (WindowLimitException e) {
            Toast.makeText(this, R.string.max_windows_toast, Toast.LENGTH_SHORT).show();
        }
    }

    private FloatingWindow openNewWindow(String url, WindowGeometry.Rect overrideBounds)
            throws WindowLimitException {
        if (!android.provider.Settings.canDrawOverlays(this)) {
            launchMainActivity(url);
            Toast.makeText(this, R.string.overlay_required_toast, Toast.LENGTH_LONG).show();
            stopIfEmpty();
            return null;
        }
        if (windows.size() >= MAX_WINDOWS) {
            throw new WindowLimitException();
        }

        DisplayMetrics dm = new DisplayMetrics();
        windowManager.getDefaultDisplay().getRealMetrics(dm);
        int idx = windows.size();
        WindowGeometry.Rect bounds = overrideBounds != null
                ? WindowGeometry.clampRestored(overrideBounds.x, overrideBounds.y,
                    overrideBounds.width, overrideBounds.height,
                    dm.widthPixels, dm.heightPixels, dm.density)
                : WindowGeometry.cascade(dm.widthPixels, dm.heightPixels, dm.density, idx);
        if (overrideBounds == null) {
            int size = AppPreferences.windowSize(this);
            float scale = size == 0 ? 0.85f : size == 2 ? 1.15f : 1f;
            if (scale != 1f) bounds = WindowGeometry.clampResize(bounds.x, bounds.y,
                    Math.round(bounds.width * scale), Math.round(bounds.height * scale),
                    dm.widthPixels, dm.heightPixels, dm.density);
        }

        int id = NEXT_WINDOW_ID.incrementAndGet();
        FloatingWindow window = new FloatingWindow(id, this, windowManager, this, bounds);
        window.attach();
        windows.add(window);
        window.addTab(url != null ? url : AppPreferences.startPage(this), null, true, true);

        saveSession();
        moveTaskToBackFromService();
        updateNotification();
        return window;
    }

    private void launchMainActivity(String pendingUrl) {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (pendingUrl != null) {
            i.putExtra(EXTRA_URL, pendingUrl);
        }
        try {
            startActivity(i);
        } catch (Exception ignored) {
        }
    }

    private void moveTaskToBackFromService() {
        // The Activity itself handles moveTaskToBack after invoking the service.
        // From a notification/service action, open a transparent intent-less task and finish it.
        // Leave the already visible application below the overlay untouched.
    }

    public synchronized List<WindowInfo> getWindowInfos() {
        List<WindowInfo> out = new ArrayList<>(windows.size());
        for (FloatingWindow w : windows) {
            out.add(new WindowInfo(w.windowId, w.getCurrentTitle()));
        }
        return Collections.unmodifiableList(out);
    }

    public static final class WindowInfo {
        public final int id;
        public final String title;
        public WindowInfo(int id, String title) { this.id = id; this.title = title; }
    }

    public static List<WindowInfo> getWindowInfosSnapshot() {
        FloatingService service = runningInstance;
        return service != null ? service.getWindowInfos() : Collections.emptyList();
    }

    public int getWindowCount() {
        return windows.size();
    }

    public boolean openFromActivity(String url) {
        try {
            return openNewWindow(LinkRouter.normalizeInput(url), null) != null;
        } catch (WindowLimitException e) {
            return false;
        }
    }

    public void showWindowFromActivity(int id) {
        FloatingWindow w = findWindow(id);
        if (w != null) w.bringToFront();
    }

    public void closeWindowFromActivity(int id) {
        FloatingWindow w = findWindow(id);
        if (w != null) w.destroy(true);
    }

    private FloatingWindow findWindow(int id) {
        for (FloatingWindow w : windows) {
            if (w.windowId == id) return w;
        }
        return null;
    }

    private void saveSession() {
        if (sessionStore == null || restoringSession) return;
        List<SessionStore.SavedWindow> saved = new ArrayList<>();
        for (FloatingWindow w : windows) {
            saved.add(w.toSavedWindow());
        }
        sessionStore.save(saved);
    }

    public void restoreSession(List<SessionStore.SavedWindow> savedWindows) {
        if (savedWindows == null || savedWindows.isEmpty()) return;
        restoringSession = true;
        try {
            int count = Math.min(savedWindows.size(), MAX_WINDOWS);
            DisplayMetrics dm = new DisplayMetrics();
            windowManager.getDefaultDisplay().getRealMetrics(dm);
            for (int i = 0; i < count; i++) {
                SessionStore.SavedWindow sw = savedWindows.get(i);
                if (windows.size() >= MAX_WINDOWS || sw.tabs.isEmpty()) break;
                FloatingWindow restored = new FloatingWindow(
                        NEXT_WINDOW_ID.incrementAndGet(), this, windowManager, this,
                        WindowGeometry.clampRestored(sw.x, sw.y, sw.width, sw.height,
                                dm.widthPixels, dm.heightPixels, dm.density));
                restored.attach();
                windows.add(restored);
                restored.restoreTabs(sw.tabs, sw.activeTabIndex);
            }
        } catch (RuntimeException ignored) {
        } finally {
            restoringSession = false;
            saveSession();
            updateNotification();
        }
    }

    private void ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notif_floating_channel),
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("إشعار ثابت للوصول للنوافذ العائمة");
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Intent openApp = new Intent(this, MainActivity.class);
        openApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(
                this, 100, openApp, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent newIntent = new Intent(this, FloatingService.class);
        newIntent.setAction(ACTION_NEW);
        newIntent.putExtra(EXTRA_URL, AppPreferences.startPage(this));
        PendingIntent newPi = PendingIntent.getService(
                this, 101, newIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent closeIntent = new Intent(this, FloatingService.class);
        closeIntent.setAction(ACTION_CLOSE_ALL);
        PendingIntent closePi = PendingIntent.getService(
                this, 102, closeIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        int count = windows.size();
        String title = getString(R.string.notif_floating_title);
        String text = count > 0 ? "النوافذ المفتوحة: " + count : "جاهز لفتح نافذة عائمة";

        Notification.Builder builder = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notif_window)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openPi)
                .setOngoing(count > 0)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null,
                        getString(R.string.notif_action_new), newPi).build())
                .addAction(new Notification.Action.Builder(null,
                        getString(R.string.notif_action_close_all), closePi).build());
        return builder.build();
    }

    private void startForegroundCompat(Notification notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception ignored) {
            try {
                startForeground(NOTIFICATION_ID, notification);
            } catch (Exception ignored2) {
            }
        }
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification());
        }
    }

    private void stopIfEmpty() {
        if (windows.isEmpty()) {
            if (sessionStore != null) {
                sessionStore.clear();
            }
            stopSelfSafely();
        }
    }

    private void stopSelfSafely() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE);
        } catch (Exception ignored) {
        }
        stopSelf();
    }

    @Override
    public void onWindowClosed(FloatingWindow window, boolean userInitiated) {
        windows.remove(window);
        if (windows.isEmpty() && !preserveSessionOnDestroy) {
            sessionStore.clear();
        } else if (!windows.isEmpty()) {
            saveSession();
        }
        updateNotification();
        if (windows.isEmpty() && !preserveSessionOnDestroy) {
            stopSelfSafely();
        }
    }

    @Override
    public void onWindowStateChanged() {
        saveSession();
        updateNotification();
    }

    @Override
    public android.webkit.WebView openNewWindowForPopup() {
        try {
            FloatingWindow w = openNewWindow("", null);
            if (w == null) return null;
            return w.getActiveWebView();
        } catch (WindowLimitException e) {
            Toast.makeText(this, R.string.max_windows_toast, Toast.LENGTH_SHORT).show();
            return null;
        }
    }

    @Override
    public HistoryStore getHistoryStore() {
        return historyStore;
    }

    @Override
    public void showDownloadsDialog() {
        mainHandler.post(() -> downloadsDialog.show());
    }

    private void minimizeAllWindows() {
        for (FloatingWindow window : new ArrayList<>(windows)) window.minimizeForExternalLaunch();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        preserveSessionOnDestroy = true;
        // Process/service stop isn't an explicit user close: leave last session saved for resume.
        if (!windows.isEmpty()) {
            saveSession();
            for (FloatingWindow w : new ArrayList<>(windows)) {
                w.destroy(false);
            }
            windows.clear();
        }
        if (downloadsDialog != null) {
            downloadsDialog.dismiss();
        }
        if (runningInstance == this) {
            runningInstance = null;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }
}
