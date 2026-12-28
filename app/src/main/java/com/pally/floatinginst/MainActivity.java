package com.pally.floatinginst;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.BidiFormatter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Arabic dark-themed home screen: overlay permission, URL entry, quick links,
 * open-window list, and last-session restore.
 */
public final class MainActivity extends Activity {

    private static final int REQUEST_OVERLAY = 5101;
    private static final int REQUEST_NOTIFICATIONS = 5102;
    private static final int REQUEST_DEFAULT_BROWSER = 5103;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final BidiFormatter bidi = BidiFormatter.getInstance(true);

    private EditText etUrl;
    private TextView tvOverlayStatus;
    private Button btnEnableOverlay;
    private LinearLayout openWindowsContainer;
    private LinearLayout quickLinksContainer;
    private TextView tvNoOpenWindows;
    private LinearLayout cardResumeSession;
    private TextView tvResumeInfo;
    private TextView tvDefaultBrowserStatus;
    private Button btnDefaultBrowser;
    private FloatingService service;
    private boolean bound;
    private String pendingUrl;
    private boolean pendingResume;

    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isFinishing()) {
                refreshOverlayStatus();
                refreshWindowList();
                refreshResumeCard();
                handler.postDelayed(this, 1500L);
            }
        }
    };

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (binder instanceof FloatingService.LocalBinder) {
                service = ((FloatingService.LocalBinder) binder).getService();
                bound = true;
                if (pendingUrl != null) {
                    String url = pendingUrl;
                    pendingUrl = null;
                    if (Settings.canDrawOverlays(MainActivity.this)) {
                        boolean opened = service.openFromActivity(url);
                        if (opened) {
                            moveTaskToBack(true);
                        } else {
                            Toast.makeText(MainActivity.this, R.string.max_windows_toast, Toast.LENGTH_SHORT).show();
                        }
                    }
                } else if (pendingResume) {
                    pendingResume = false;
                    List<SessionStore.SavedWindow> saved = new SessionStore(MainActivity.this).load();
                    if (!saved.isEmpty() && Settings.canDrawOverlays(MainActivity.this)) {
                        service.restoreSession(saved);
                        moveTaskToBack(true);
                    }
                }
                refreshWindowList();
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            service = null;
            bound = false;
        }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleController.wrapForServices(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ActivityBridge.registerDragPermissionHost(this);
        setContentView(R.layout.activity_main);
        getWindow().setStatusBarColor(getColor(R.color.bg_darker));
        getWindow().setNavigationBarColor(getColor(R.color.bg_darker));
        findViews();
        wireActions();
        handleIncomingIntent(getIntent());
        requestNotificationsPermissionOnce();
        refreshOverlayStatus();
        refreshWindowList();
        refreshResumeCard();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshOverlayStatus();
        refreshWindowList();
        refreshResumeCard();
        refreshDefaultBrowserStatus();
        handler.removeCallbacks(refreshRunnable);
        handler.postDelayed(refreshRunnable, 1000L);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshRunnable);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_OVERLAY) {
            refreshOverlayStatus();
            refreshWindowList();
            refreshResumeCard();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ActivityBridge.unregisterDragPermissionHost(this);
        handler.removeCallbacks(refreshRunnable);
        if (bound) {
            try {
                unbindService(serviceConnection);
            } catch (Exception ignored) {
            }
            bound = false;
        }
    }

    private void findViews() {
        etUrl = findViewById(R.id.etUrl);
        tvOverlayStatus = findViewById(R.id.tvOverlayStatus);
        btnEnableOverlay = findViewById(R.id.btnEnableOverlay);
        openWindowsContainer = findViewById(R.id.openWindowsContainer);
        quickLinksContainer = findViewById(R.id.quickLinksContainer);
        tvNoOpenWindows = findViewById(R.id.tvNoOpenWindows);
        cardResumeSession = findViewById(R.id.cardResumeSession);
        tvResumeInfo = findViewById(R.id.tvResumeInfo);
        tvDefaultBrowserStatus = findViewById(R.id.tvDefaultBrowserStatus);
        btnDefaultBrowser = findViewById(R.id.btnDefaultBrowser);
    }

    private void wireActions() {
        btnEnableOverlay.setOnClickListener(v -> openOverlaySettings());
        findViewById(R.id.btnOpenFloating).setOnClickListener(v -> openTypedUrl());
        findViewById(R.id.btnAddQuickLink).setOnClickListener(v -> AppSettingsDialog.manageQuickLinks(this, new HistoryStore(this), this::refreshQuickLinks));
        findViewById(R.id.btnHomeDownloads).setOnClickListener(v -> new DownloadsDialog(this).show());
        findViewById(R.id.btnHomeBookmarks).setOnClickListener(v -> BookmarksDialog.show(this, this::openUrl));
        findViewById(R.id.btnHomeSettings).setOnClickListener(v -> AppSettingsDialog.show(this, new HistoryStore(this), () -> {
            refreshQuickLinks();
            if (!isFinishing()) recreate();
        }));
        btnDefaultBrowser.setOnClickListener(v -> requestDefaultBrowserRole());
        findViewById(R.id.btnResumeSession).setOnClickListener(v -> resumeLastSession());
        refreshQuickLinks();
        refreshDefaultBrowserStatus();

        etUrl.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN)) {
                openTypedUrl();
                return true;
            }
            return false;
        });
    }

    private void openOverlaySettings() {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(i, REQUEST_OVERLAY);
        } catch (Exception e) {
            Toast.makeText(this, "افتح إعدادات التطبيقات وفعّل الظهور فوق التطبيقات لـ Floatly", Toast.LENGTH_LONG).show();
        }
    }

    private void refreshOverlayStatus() {
        boolean granted = Settings.canDrawOverlays(this);
        if (tvOverlayStatus != null) {
            tvOverlayStatus.setText(granted ? R.string.overlay_granted : R.string.overlay_missing);
            tvOverlayStatus.setTextColor(getColor(granted ? R.color.primary : R.color.text_muted));
        }
        if (btnEnableOverlay != null) {
            btnEnableOverlay.setVisibility(granted ? View.GONE : View.VISIBLE);
        }
    }

    private void openTypedUrl() {
        String value = etUrl.getText() != null ? etUrl.getText().toString() : "";
        if (value.trim().isEmpty()) value = AppPreferences.startPage(this);
        openUrl(value);
    }

    private void openUrl(String raw) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.overlay_required_toast, Toast.LENGTH_LONG).show();
            return;
        }
        String normalized = LinkRouter.normalizeInput(raw);
        hideKeyboard();
        etUrl.clearFocus();
        pendingUrl = normalized;
        startAndBindFloatingService();
    }

    private void startAndBindFloatingService() {
        if (service != null) {
            String url = pendingUrl;
            pendingUrl = null;
            if (url != null && service.openFromActivity(url)) {
                moveTaskToBack(true);
            } else if (url != null) {
                Toast.makeText(this, R.string.max_windows_toast, Toast.LENGTH_SHORT).show();
            }
            return;
        }
        Intent i = new Intent(this, FloatingService.class);
        i.setAction(FloatingService.ACTION_ENSURE);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            if (!bound) {
                bound = bindService(new Intent(this, FloatingService.class), serviceConnection, Context.BIND_AUTO_CREATE);
            }
        } catch (Exception e) {
            pendingUrl = null;
            Toast.makeText(this, "تعذر بدء الخدمة العائمة", Toast.LENGTH_LONG).show();
        }
    }

    private void resumeLastSession() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.overlay_required_toast, Toast.LENGTH_LONG).show();
            return;
        }
        List<SessionStore.SavedWindow> saved = new SessionStore(this).load();
        if (saved.isEmpty()) {
            refreshResumeCard();
            return;
        }
        pendingResume = true;
        Intent i = new Intent(this, FloatingService.class);
        i.setAction(FloatingService.ACTION_ENSURE);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            if (!bound) {
                bound = bindService(new Intent(this, FloatingService.class), serviceConnection, Context.BIND_AUTO_CREATE);
            } else if (service != null) {
                pendingResume = false;
                service.restoreSession(saved);
                moveTaskToBack(true);
            }
        } catch (Exception e) {
            pendingResume = false;
            Toast.makeText(this, "تعذر استئناف آخر جلسة", Toast.LENGTH_LONG).show();
        }
    }

    private void refreshWindowList() {
        if (openWindowsContainer == null) return;
        // Remove all prior rows but preserve the empty-state label.
        for (int i = openWindowsContainer.getChildCount() - 1; i >= 0; i--) {
            View child = openWindowsContainer.getChildAt(i);
            if (child.getId() != R.id.tvNoOpenWindows) {
                openWindowsContainer.removeViewAt(i);
            }
        }

        List<FloatingService.WindowInfo> infos = service != null
                ? service.getWindowInfos()
                : FloatingService.getWindowInfosSnapshot();

        if (infos.isEmpty()) {
            tvNoOpenWindows.setVisibility(View.VISIBLE);
            return;
        }
        tvNoOpenWindows.setVisibility(View.GONE);
        float density = getResources().getDisplayMetrics().density;

        for (FloatingService.WindowInfo info : infos) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_field);
            int padding = dp(8, density);
            row.setPadding(padding, padding, padding, padding);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(7, density);

            TextView title = new TextView(this);
            title.setText(bidi.unicodeWrap(info.title != null ? info.title : getString(R.string.new_tab_title)));
            title.setTextColor(getColor(R.color.text_primary));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button show = new Button(this);
            show.setText(R.string.btn_show);
            show.setAllCaps(false);
            show.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            show.setTextColor(getColor(R.color.bg_darker));
            show.setBackgroundResource(R.drawable.bg_btn_primary);
            show.setMinWidth(0);
            show.setMinimumWidth(0);
            show.setPadding(dp(9, density), 0, dp(9, density), 0);
            show.setOnClickListener(v -> showWindow(info.id));
            LinearLayout.LayoutParams showLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(34, density));
            showLp.setMarginStart(dp(6, density));
            row.addView(show, showLp);

            Button close = new Button(this);
            close.setText(R.string.btn_close);
            close.setAllCaps(false);
            close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            close.setTextColor(getColor(R.color.danger));
            close.setBackgroundResource(R.drawable.bg_btn_danger);
            close.setMinWidth(0);
            close.setMinimumWidth(0);
            close.setPadding(dp(9, density), 0, dp(9, density), 0);
            close.setOnClickListener(v -> closeWindow(info.id));
            LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(34, density));
            closeLp.setMarginStart(dp(6, density));
            row.addView(close, closeLp);

            openWindowsContainer.addView(row, rowLp);
        }
    }

    private void showWindow(int windowId) {
        if (service != null) {
            service.showWindowFromActivity(windowId);
            moveTaskToBack(true);
        } else {
            FloatingService.show(this, windowId);
            handler.postDelayed(() -> moveTaskToBack(true), 180L);
        }
    }

    private void closeWindow(int windowId) {
        if (service != null) {
            service.closeWindowFromActivity(windowId);
        } else {
            FloatingService.close(this, windowId);
        }
        handler.postDelayed(this::refreshWindowList, 100L);
    }

    private void refreshResumeCard() {
        if (cardResumeSession == null) return;
        List<SessionStore.SavedWindow> saved = new SessionStore(this).load();
        boolean show = (service == null || service.getWindowCount() == 0) && !saved.isEmpty();
        cardResumeSession.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show && tvResumeInfo != null) {
            int tabs = 0;
            for (SessionStore.SavedWindow w : saved) {
                tabs += w.tabs.size();
            }
            tvResumeInfo.setText("" + saved.size() + " نوافذ • " + tabs + " تابات محفوظة على الجهاز");
        }
    }

    private void refreshQuickLinks() {
        if (quickLinksContainer == null) return;
        quickLinksContainer.removeAllViews();
        List<QuickLinksStore.Entry> entries = new QuickLinksStore(this).list();
        float density = getResources().getDisplayMetrics().density;
        for (QuickLinksStore.Entry entry : entries) {
            Button button = new Button(this);
            button.setText(entry.title);
            button.setAllCaps(false);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            button.setTextColor(getColor(R.color.text_primary));
            button.setBackgroundResource(R.drawable.bg_btn_secondary);
            button.setSingleLine(true);
            button.setEllipsize(TextUtils.TruncateAt.END);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setOnClickListener(v -> openUrl(entry.url));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42, density), 1f);
            if (quickLinksContainer.getChildCount() > 0) lp.setMarginStart(dp(6, density));
            quickLinksContainer.addView(button, lp);
        }
    }

    private void refreshDefaultBrowserStatus() {
        if (tvDefaultBrowserStatus == null || btnDefaultBrowser == null) return;
        boolean held = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                RoleManager rm = getSystemService(RoleManager.class);
                held = rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER)
                        && rm.isRoleHeld(RoleManager.ROLE_BROWSER);
            } catch (Exception ignored) { }
        }
        if (held) {
            tvDefaultBrowserStatus.setText(R.string.default_browser_set);
            btnDefaultBrowser.setVisibility(View.GONE);
        } else {
            tvDefaultBrowserStatus.setText(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? R.string.default_browser_status : R.string.default_browser_chooser_note);
            btnDefaultBrowser.setVisibility(View.VISIBLE);
        }
    }

    private void requestDefaultBrowserRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                RoleManager rm = getSystemService(RoleManager.class);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER), REQUEST_DEFAULT_BROWSER);
                    return;
                }
            } catch (Exception ignored) { }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
                return;
            } catch (Exception ignored) { }
        }
        new AlertDialog.Builder(this, R.style.DarkDialogTheme)
                .setMessage(R.string.default_browser_chooser_note)
                .setPositiveButton(R.string.ok, (d, w) -> {
                    Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"));
                    try { startActivity(Intent.createChooser(view, getString(R.string.default_browser_title))); }
                    catch (Exception ignored) { }
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        String raw = null;
        if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            Uri data = intent.getData();
            if (data != null && LinkRouter.isHttpUrl(data.toString())) {
                raw = data.toString();
            }
        } else if (Intent.ACTION_SEND.equals(intent.getAction())
                && "text/plain".equals(intent.getType())) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            raw = LinkRouter.extractUrlFromSharedText(shared);
        } else if (intent.hasExtra(FloatingService.EXTRA_URL)) {
            raw = intent.getStringExtra(FloatingService.EXTRA_URL);
        }

        if (raw == null || raw.trim().isEmpty()) return;
        String url = LinkRouter.normalizeInput(raw);
        if (!Settings.canDrawOverlays(this)) {
            pendingUrl = null;
            etUrl.setText(url);
            // Stay on home so user sees the exact overlay permission status.
            return;
        }
        pendingUrl = url;
        startAndBindFloatingService();
    }

    private void requestNotificationsPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            return;
        }
        // Ask once on first launch; denial will not block browser functionality.
        boolean alreadyAsked = getPreferences(MODE_PRIVATE).getBoolean("notifications_asked", false);
        if (!alreadyAsked) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notifications_asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
        }
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null && etUrl != null && etUrl.getWindowToken() != null) {
                imm.hideSoftInputFromWindow(etUrl.getWindowToken(), 0);
            }
        } catch (Exception ignored) {
        }
    }

    private int dp(float value, float density) {
        return Math.round(value * density);
    }
}
