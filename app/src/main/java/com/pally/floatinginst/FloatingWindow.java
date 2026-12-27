package com.pally.floatinginst;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.text.BidiFormatter;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.DragAndDropPermissions;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Represents a single floating browser window with up to 10 independent WebView tabs,
 * drag/resize/minimize/maximize, Accessibility-free focus/keyboard management,
 * site permission prompts, fullscreen video, file uploads, history, and integrated downloads.
 */
public final class FloatingWindow {

    public static final int MAX_TABS = 10;
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final long MOVE_HANDLE_IDLE_DELAY_MS = 850L;

    public interface Host {
        void onWindowClosed(FloatingWindow window, boolean userInitiated);
        void onWindowStateChanged();
        WebView openNewWindowForPopup();
        HistoryStore getHistoryStore();
        void showDownloadsDialog();
    }

    private static final class Tab implements TabStrip.TabModel {
        final WebView webView;
        final String defaultUserAgent;
        String url;
        String title;
        Bitmap favicon;
        int progress;
        boolean desktopMode;
        boolean popupTab;
        boolean keepNavigationInternal;
        boolean continueInBackground;
        final CancelConfirmPopupGuard cancelConfirmPopupGuard = new CancelConfirmPopupGuard();
        final List<DragAndDropPermissions> dropPermissions = new ArrayList<>();
        String downloadReferer;

        Tab(WebView webView, String initialUrl, String initialTitle) {
            this.webView = webView;
            this.defaultUserAgent = webView.getSettings().getUserAgentString();
            this.url = initialUrl != null ? initialUrl : "";
            this.title = initialTitle != null ? initialTitle : "";
            this.progress = 0;
            this.desktopMode = false;
        }

        @Override
        public String getDisplayLabel() {
            if (title != null && !title.trim().isEmpty()) {
                return title.trim();
            }
            String host = LinkRouter.hostOf(url);
            if (!host.isEmpty()) {
                return host;
            }
            return "صفحة جديدة";
        }
    }

    private static final class MenuAction {
        final int iconRes;
        final String label;
        final boolean enabled;
        final boolean checked;
        final Runnable action;

        MenuAction(int iconRes, String label, boolean enabled, boolean checked, Runnable action) {
            this.iconRes = iconRes;
            this.label = label;
            this.enabled = enabled;
            this.checked = checked;
            this.action = action;
        }
    }

    public final int windowId;
    private final Context context;
    private final WindowManager windowManager;
    private final Host host;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final BidiFormatter bidi = BidiFormatter.getInstance(true);

    private final FloatingRootView rootView;
    private final WindowManager.LayoutParams params;
    private final View titleBar;
    private final ImageButton btnMenu;
    private final ImageView ivFavicon;
    private final TextView tvTitle;
    private final ImageButton btnMinimize;
    private final ImageButton btnMaximize;
    private final ImageButton btnClose;
    private final View windowBody;
    private final ImageButton btnNewTab;
    private final ImageButton btnBack;
    private final ImageButton btnForward;
    private final ImageButton btnRefresh;
    private final ImageButton btnStopLoading;
    private final ImageButton btnCloseActiveTab;
    private final EditText etAddress;
    private final Button btnGo;
    private final ProgressBar progressBar;
    private final FrameLayout webContainer;
    private final HorizontalScrollView tabScroll;
    private final ImageView resizeGrip;
    private final ImageView resizeGripLeft;
    private final ImageButton moveHandle;
    private final FrameLayout fullscreenContainer;
    private final TabStrip tabStrip;

    private final List<Tab> tabs = new ArrayList<>();
    private int activeTabIndex = -1;

    private boolean attached = false;
    private boolean destroyed = false;
    private boolean windowFocused = false;
    private boolean minimized = false;
    private boolean maximized = false;
    private boolean activeTouch = false;
    private boolean touchStartedOnMoveHandle = false;
    private ImageButton minimizedBubble;
    private float bubbleTouchX;
    private float bubbleTouchY;
    private int bubbleStartX;
    private int bubbleStartY;
    private boolean bubbleDragged;

    // Saved bounds for restore from minimize / maximize / fullscreen
    private int savedX;
    private int savedY;
    private int savedW;
    private int savedH;

    // Pre-fullscreen snapshot
    private View customVideoView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private int preFsX, preFsY, preFsW, preFsH;
    private boolean preFsMaximized;
    private boolean preFsMinimized;

    private View activeMenu;
    private final Runnable keyboardRefreshRunnable = this::refreshKeyboardForFocusedEditor;
    private final Runnable showMoveHandleRunnable = this::showMoveHandleIfIdle;

    @SuppressLint("InflateParams")
    public FloatingWindow(int windowId, Context serviceContext, WindowManager windowManager,
                          Host host, WindowGeometry.Rect initialBounds) {
        this.windowId = windowId;
        this.context = new ContextThemeWrapper(serviceContext, R.style.AppTheme);
        this.windowManager = windowManager;
        this.host = host;

        LayoutInflater inflater = LayoutInflater.from(this.context);
        this.rootView = (FloatingRootView) inflater.inflate(R.layout.floating_window, null);

        this.titleBar = rootView.findViewById(R.id.titleBar);
        this.titleBar.setLayoutDirection(LocaleController.isArabic(this.context)
                ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        this.btnMenu = rootView.findViewById(R.id.btnMenu);
        this.ivFavicon = rootView.findViewById(R.id.ivFavicon);
        this.tvTitle = rootView.findViewById(R.id.tvTitle);
        this.btnMinimize = rootView.findViewById(R.id.btnMinimize);
        this.btnMaximize = rootView.findViewById(R.id.btnMaximize);
        this.btnClose = rootView.findViewById(R.id.btnClose);
        this.windowBody = rootView.findViewById(R.id.windowBody);
        this.btnNewTab = rootView.findViewById(R.id.btnNewTab);
        this.btnBack = rootView.findViewById(R.id.btnBack);
        this.btnForward = rootView.findViewById(R.id.btnForward);
        this.btnRefresh = rootView.findViewById(R.id.btnRefresh);
        this.btnStopLoading = rootView.findViewById(R.id.btnStopLoading);
        this.btnCloseActiveTab = rootView.findViewById(R.id.btnCloseActiveTab);
        this.etAddress = rootView.findViewById(R.id.etAddress);
        this.btnGo = rootView.findViewById(R.id.btnGo);
        this.progressBar = rootView.findViewById(R.id.progressBar);
        this.webContainer = rootView.findViewById(R.id.webContainer);
        this.tabScroll = rootView.findViewById(R.id.tabScroll);
        this.resizeGrip = rootView.findViewById(R.id.resizeGrip);
        this.resizeGripLeft = rootView.findViewById(R.id.resizeGripLeft);
        this.moveHandle = rootView.findViewById(R.id.moveHandle);
        this.fullscreenContainer = rootView.findViewById(R.id.fullscreenContainer);

        LinearLayout tabContainer = rootView.findViewById(R.id.tabContainer);
        this.tabStrip = new TabStrip(this.context, tabScroll, tabContainer, new TabStrip.Listener() {
            @Override
            public void onSelectTab(int index) {
                selectTab(index, true);
            }

            @Override
            public void onCloseTab(int index) {
                closeTab(index);
            }
        });

        this.params = new WindowManager.LayoutParams(
                initialBounds.width,
                initialBounds.height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
        );
        this.params.gravity = Gravity.TOP | Gravity.START;
        this.params.x = initialBounds.x;
        this.params.y = initialBounds.y;
        this.params.alpha = AppPreferences.windowOpacity(context);
        this.params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;

        this.savedX = initialBounds.x;
        this.savedY = initialBounds.y;
        this.savedW = initialBounds.width;
        this.savedH = initialBounds.height;

        setupCallbacks();
        updateCompactHeader();
    }

    public void attach() {
        if (attached || destroyed) return;
        try {
            windowManager.addView(rootView, params);
            attached = true;
            refreshMoveHandleForWindowState();
        } catch (Exception e) {
            Toast.makeText(context, "تعذر فتح النافذة العائمة", Toast.LENGTH_SHORT).show();
        }
    }

    public void bringToFront() {
        if (!attached || destroyed) return;
        if (minimized) {
            toggleMinimize();
        }
        try {
            windowManager.removeViewImmediate(rootView);
            windowManager.addView(rootView, params);
        } catch (Exception ignored) {
        }
    }

    public String getCurrentTitle() {
        Tab t = getActiveTab();
        if (t == null) return context.getString(R.string.new_tab_title);
        return t.getDisplayLabel();
    }

    public WebView getActiveWebView() {
        Tab t = getActiveTab();
        return t != null ? t.webView : null;
    }

    public void clearWebCache() {
        for (Tab tab : tabs) {
            try { tab.webView.clearCache(true); } catch (Exception ignored) { }
        }
    }

    public void minimizeForExternalLaunch() {
        if (!destroyed && !minimized) toggleMinimize();
    }

    public void setWindowOpacity(float opacity) {
        params.alpha = Math.max(0.5f, Math.min(1f, opacity));
        updateWindowLayout();
    }

    public SessionStore.SavedWindow toSavedWindow() {
        List<SessionStore.SavedTab> savedTabs = new ArrayList<>();
        for (Tab t : tabs) {
            String u = (t.url != null && !t.url.isEmpty()) ? t.url : "https://www.google.com";
            savedTabs.add(new SessionStore.SavedTab(u, t.title));
        }
        int x = (maximized || customVideoView != null) ? savedX : params.x;
        int y = (maximized || customVideoView != null) ? savedY : params.y;
        int w = (maximized || customVideoView != null) ? savedW : params.width;
        int h = (maximized || minimized || customVideoView != null) ? savedH : params.height;
        return new SessionStore.SavedWindow(x, y, w, h, Math.max(0, activeTabIndex), savedTabs);
    }

    public WebView addTab(String url, String titleHint, boolean select, boolean loadNow) {
        if (destroyed) return null;
        if (tabs.size() >= MAX_TABS) {
            Toast.makeText(context, "وصلت للحد الأقصى (١٠ تابات في النافذة)", Toast.LENGTH_SHORT).show();
            return null;
        }
        WebView webView = createConfiguredWebView();
        Tab tab = new Tab(webView, url, titleHint);
        if (AppPreferences.desktopDefault(context)) {
            tab.desktopMode = true;
            webView.getSettings().setUserAgentString(DESKTOP_UA);
        }
        attachWebClients(tab);

        tabs.add(tab);
        webContainer.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int idx = tabs.size() - 1;
        if (select || activeTabIndex < 0) {
            selectTab(idx);
        } else {
            webView.setVisibility(View.GONE);
            webView.onPause();
            refreshTabStrip();
        }

        if (loadNow && url != null && !url.isEmpty()) {
            webView.loadUrl(url);
        }
        host.onWindowStateChanged();
        return webView;
    }

    public void restoreTabs(List<SessionStore.SavedTab> savedTabs, int targetActiveIndex) {
        if (savedTabs == null || savedTabs.isEmpty()) {
            addTab(AppPreferences.startPage(context), null, true, true);
            return;
        }
        int count = Math.min(savedTabs.size(), MAX_TABS);
        for (int i = 0; i < count; i++) {
            SessionStore.SavedTab st = savedTabs.get(i);
            addTab(st.url, st.title, i == targetActiveIndex, true);
        }
        int clamped = Math.max(0, Math.min(targetActiveIndex, tabs.size() - 1));
        selectTab(clamped);
    }

    public void destroy(boolean userInitiated) {
        if (destroyed) return;
        destroyed = true;
        mainHandler.removeCallbacks(keyboardRefreshRunnable);
        mainHandler.removeCallbacks(showMoveHandleRunnable);
        dismissMenu();
        if (customVideoView != null) {
            exitFullscreenVideo();
        }
        for (Tab t : tabs) {
            releaseDropPermissions(t);
            try {
                t.webView.stopLoading();
                t.webView.onPause();
                webContainer.removeView(t.webView);
                t.webView.destroy();
            } catch (Exception ignored) {
            }
        }
        tabs.clear();
        if (attached) {
            try {
                windowManager.removeViewImmediate(rootView);
            } catch (Exception ignored) {
            }
            attached = false;
        }
        try {
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
        host.onWindowClosed(this, userInitiated);
    }

    private void setupCallbacks() {
        rootView.setCallback(new FloatingRootView.Callback() {
            @Override
            public void onTouchInside() {
                acquireFocus();
            }

            @Override
            public void onTouchOutside() {
                releaseFocus();
            }

            @Override
            public void onTouchActivity(int action, float x, float y) {
                handleMoveHandleTouch(action, x, y);
            }

            @Override
            public boolean onBackPressed() {
                return handleHardwareBack();
            }
        });

        btnMenu.setOnClickListener(v -> showWindowMenu());
        btnMinimize.setOnClickListener(v -> toggleMinimize());
        btnMaximize.setOnClickListener(v -> toggleMaximize());
        btnClose.setOnClickListener(v -> destroy(true));
        btnBack.setOnClickListener(v -> {
            Tab active = getActiveTab();
            if (active != null && active.webView.canGoBack()) active.webView.goBack();
        });
        btnForward.setOnClickListener(v -> {
            Tab active = getActiveTab();
            if (active != null && active.webView.canGoForward()) active.webView.goForward();
        });
        btnRefresh.setOnClickListener(v -> {
            Tab active = getActiveTab();
            if (active != null) active.webView.reload();
        });
        btnStopLoading.setOnClickListener(v -> {
            Tab active = getActiveTab();
            if (active == null) return;
            active.webView.stopLoading();
            active.progress = 100;
            syncHeaderForActiveTab();
        });
        btnCloseActiveTab.setOnClickListener(v -> closeTab(activeTabIndex));

        btnNewTab.setOnClickListener(v -> {
            if (tabs.size() >= MAX_TABS) {
                Toast.makeText(context, "وصلت للحد الأقصى (١٠ تابات في النافذة)", Toast.LENGTH_SHORT).show();
                return;
            }
            addTab(AppPreferences.startPage(context), null, true, true);
        });

        btnGo.setOnClickListener(v -> navigateFromAddressBar());
        etAddress.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN)) {
                navigateFromAddressBar();
                return true;
            }
            return false;
        });

        setupTitleBarDrag();
        setupResizeGrip(resizeGrip, false);
        setupResizeGrip(resizeGripLeft, true);
        setupMoveHandleDrag();
    }

    private void handleMoveHandleTouch(int action, float x, float y) {
        if (action == MotionEvent.ACTION_DOWN) {
            activeTouch = true;
            mainHandler.removeCallbacks(showMoveHandleRunnable);
            touchStartedOnMoveHandle = isInsideMoveHandle(x, y);
            if (touchStartedOnMoveHandle && canShowMoveHandle()) {
                moveHandle.setVisibility(View.VISIBLE);
            } else {
                hideMoveHandle();
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (!touchStartedOnMoveHandle) hideMoveHandle();
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            activeTouch = false;
            touchStartedOnMoveHandle = false;
            scheduleMoveHandleShow();
        }
    }

    private boolean isInsideMoveHandle(float x, float y) {
        if (moveHandle.getVisibility() != View.VISIBLE) return false;
        Rect bounds = new Rect();
        moveHandle.getHitRect(bounds);
        return bounds.contains(Math.round(x), Math.round(y));
    }

    private boolean canShowMoveHandle() {
        return !destroyed && !minimized && !maximized && customVideoView == null;
    }

    private void hideMoveHandle() {
        mainHandler.removeCallbacks(showMoveHandleRunnable);
        moveHandle.setVisibility(View.GONE);
    }

    private void scheduleMoveHandleShow() {
        mainHandler.removeCallbacks(showMoveHandleRunnable);
        if (canShowMoveHandle() && !activeTouch) {
            mainHandler.postDelayed(showMoveHandleRunnable, MOVE_HANDLE_IDLE_DELAY_MS);
        }
    }

    private void showMoveHandleIfIdle() {
        if (canShowMoveHandle() && !activeTouch) moveHandle.setVisibility(View.VISIBLE);
    }

    private void refreshMoveHandleForWindowState() {
        if (!canShowMoveHandle()) {
            hideMoveHandle();
        } else if (!activeTouch) {
            scheduleMoveHandleShow();
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupMoveHandleDrag() {
        moveHandle.setOnTouchListener(new View.OnTouchListener() {
            private float startRawX, startRawY;
            private int startWinX, startWinY;
            private boolean dragging;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                if (!canShowMoveHandle()) return false;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startRawX = event.getRawX();
                        startRawY = event.getRawY();
                        startWinX = params.x;
                        startWinY = params.y;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(event.getRawX() - startRawX);
                        int dy = Math.round(event.getRawY() - startRawY);
                        int slop = ViewConfiguration.get(context).getScaledTouchSlop();
                        if (!dragging && Math.max(Math.abs(dx), Math.abs(dy)) > slop) {
                            dragging = true;
                        }
                        if (dragging) {
                            DisplayMetrics dm = context.getResources().getDisplayMetrics();
                            WindowGeometry.Rect clamped = WindowGeometry.clampMove(
                                    startWinX + dx, startWinY + dy,
                                    params.width, params.height,
                                    dm.widthPixels, dm.heightPixels, dm.density);
                            params.x = clamped.x;
                            params.y = clamped.y;
                            savedX = clamped.x;
                            savedY = clamped.y;
                            updateWindowLayout();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragging) host.onWindowStateChanged();
                        dragging = false;
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupTitleBarDrag() {
        titleBar.setOnTouchListener(new View.OnTouchListener() {
            private float startRawX, startRawY;
            private int startWinX, startWinY;
            private boolean dragging = false;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (maximized || customVideoView != null) {
                    return false;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startRawX = event.getRawX();
                        startRawY = event.getRawY();
                        startWinX = params.x;
                        startWinY = params.y;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(event.getRawX() - startRawX);
                        int dy = Math.round(event.getRawY() - startRawY);
                        if (!dragging && (Math.abs(dx) > 4 || Math.abs(dy) > 4)) {
                            dragging = true;
                        }
                        if (dragging) {
                            DisplayMetrics dm = context.getResources().getDisplayMetrics();
                            WindowGeometry.Rect clamped = WindowGeometry.clampMove(
                                    startWinX + dx, startWinY + dy,
                                    params.width, params.height,
                                    dm.widthPixels, dm.heightPixels, dm.density);
                            params.x = clamped.x;
                            params.y = clamped.y;
                            savedX = clamped.x;
                            savedY = clamped.y;
                            updateWindowLayout();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (dragging) {
                            host.onWindowStateChanged();
                        }
                        dragging = false;
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupResizeGrip(ImageView grip, boolean fromLeft) {
        grip.setOnTouchListener(new View.OnTouchListener() {
            private float startRawX, startRawY;
            private int startX, startY, startW, startH;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (maximized || minimized || customVideoView != null) {
                    return false;
                }
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startRawX = event.getRawX();
                        startRawY = event.getRawY();
                        startX = params.x;
                        startY = params.y;
                        startW = params.width;
                        startH = params.height;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = Math.round(event.getRawX() - startRawX);
                        int dy = Math.round(event.getRawY() - startRawY);
                        DisplayMetrics dm = context.getResources().getDisplayMetrics();
                        int requestedX = fromLeft ? startX + dx : startX;
                        int requestedWidth = fromLeft ? startW - dx : startW + dx;
                        WindowGeometry.Rect r = WindowGeometry.clampResize(
                                requestedX, startY,
                                requestedWidth, startH + dy,
                                dm.widthPixels, dm.heightPixels, dm.density);
                        params.x = r.x;
                        params.y = r.y;
                        params.width = r.width;
                        params.height = r.height;
                        resizeGrip.setVisibility((maximized || minimized) ? View.GONE : View.VISIBLE);
                        resizeGripLeft.setVisibility((maximized || minimized) ? View.GONE : View.VISIBLE);
                        savedX = r.x;
                        savedY = r.y;
                        savedW = r.width;
                        savedH = r.height;
                        updateCompactHeader();
                        updateWindowLayout();
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        host.onWindowStateChanged();
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    // ==================== Focus & Keyboard without Accessibility (Section 4.4) ====================

    private void acquireFocus() {
        if (!attached || destroyed) return;
        if ((params.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0) {
            params.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            windowFocused = true;
            updateWindowLayout();
        }
        mainHandler.removeCallbacks(keyboardRefreshRunnable);
        mainHandler.postDelayed(keyboardRefreshRunnable, 120L);
    }

    private void refreshKeyboardForFocusedEditor() {
        if (!attached || destroyed || !windowFocused) return;
        View focused = rootView.findFocus();
        if (focused == null) return;
        boolean isEditor = (focused instanceof EditText) || focused.onCheckIsTextEditor();
        if (isEditor) {
            InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.restartInput(focused);
                imm.showSoftInput(focused, InputMethodManager.SHOW_IMPLICIT);
            }
        }
    }

    private void releaseFocus() {
        if (!attached || destroyed) return;
        mainHandler.removeCallbacks(keyboardRefreshRunnable);
        dismissMenu();
        InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && rootView.getWindowToken() != null) {
            imm.hideSoftInputFromWindow(rootView.getWindowToken(), 0);
        }
        etAddress.clearFocus();
        Tab active = getActiveTab();
        if (active != null) {
            active.webView.clearFocus();
        }
        rootView.clearFocus();

        if ((params.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0) {
            params.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
            windowFocused = false;
            updateWindowLayout();
        }
    }

    private boolean handleHardwareBack() {
        if (customVideoView != null) {
            exitFullscreenVideo();
            return true;
        }
        Tab active = getActiveTab();
        if (active != null && active.webView.canGoBack()) {
            active.webView.goBack();
            return true;
        }
        if (!minimized) {
            toggleMinimize();
            return true;
        }
        releaseFocus();
        return true;
    }

    // ==================== Minimize / Maximize / Compact Header ====================

    private void toggleMinimize() {
        hideMoveHandle();
        if (customVideoView != null) {
            exitFullscreenVideo();
        }
        float density = context.getResources().getDisplayMetrics().density;
        if (!minimized) {
            if (!maximized) {
                savedX = params.x;
                savedY = params.y;
                savedW = params.width;
                savedH = params.height;
            }
            minimized = true;
            rootView.findViewById(R.id.windowChrome).setVisibility(View.GONE);
            resizeGrip.setVisibility(View.GONE);
            resizeGripLeft.setVisibility(View.GONE);
            if (minimizedBubble == null) {
                minimizedBubble = createMinimizedBubble();
                rootView.addView(minimizedBubble, new FrameLayout.LayoutParams(
                        WindowGeometry.dpToPx(58f, density),
                        WindowGeometry.dpToPx(58f, density), Gravity.CENTER));
            } else {
                minimizedBubble.setVisibility(View.VISIBLE);
            }
            GradientDrawable bubbleBackground = new GradientDrawable();
            bubbleBackground.setShape(GradientDrawable.OVAL);
            bubbleBackground.setColor(context.getColor(R.color.bg_card));
            bubbleBackground.setStroke(WindowGeometry.dpToPx(2f, density), context.getColor(R.color.primary));
            rootView.setBackground(bubbleBackground);
            int size = WindowGeometry.dpToPx(58f, density);
            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            params.x = Math.max(0, Math.min(dm.widthPixels - size, savedX + savedW - size));
            params.y = Math.max(0, Math.min(dm.heightPixels - size, savedY));
            params.width = size;
            params.height = size;
            updateWindowLayout();
            releaseFocus();
        } else {
            minimized = false;
            if (minimizedBubble != null) {
                rootView.removeView(minimizedBubble);
                minimizedBubble = null;
            }
            rootView.setBackgroundResource(R.drawable.bg_floating_window);
            rootView.findViewById(R.id.windowChrome).setVisibility(View.VISIBLE);
            windowBody.setVisibility(View.VISIBLE);
            if (maximized) {
                DisplayMetrics dm = context.getResources().getDisplayMetrics();
                params.x = 0;
                params.y = 0;
                params.width = dm.widthPixels;
                params.height = dm.heightPixels;
                resizeGrip.setVisibility(View.GONE);
                resizeGripLeft.setVisibility(View.GONE);
            } else {
                params.x = savedX;
                params.y = savedY;
                params.width = savedW;
                params.height = savedH;
                resizeGrip.setVisibility(View.VISIBLE);
                resizeGripLeft.setVisibility(View.VISIBLE);
            }
            updateCompactHeader();
            updateWindowLayout();
        }
        host.onWindowStateChanged();
        refreshMoveHandleForWindowState();
    }

    private ImageButton createMinimizedBubble() {
        ImageButton bubble = new ImageButton(context);
        updateMinimizedBubbleIcon(bubble);
        bubble.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        bubble.setPadding(WindowGeometry.dpToPx(10f,
                context.getResources().getDisplayMetrics().density),
                WindowGeometry.dpToPx(10f, context.getResources().getDisplayMetrics().density),
                WindowGeometry.dpToPx(10f, context.getResources().getDisplayMetrics().density),
                WindowGeometry.dpToPx(10f, context.getResources().getDisplayMetrics().density));
        bubble.setBackgroundColor(Color.TRANSPARENT);
        bubble.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    bubbleTouchX = event.getRawX();
                    bubbleTouchY = event.getRawY();
                    bubbleStartX = params.x;
                    bubbleStartY = params.y;
                    bubbleDragged = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - bubbleTouchX;
                    float dy = event.getRawY() - bubbleTouchY;
                    int slop = ViewConfiguration.get(context).getScaledTouchSlop();
                    if (!bubbleDragged && Math.max(Math.abs(dx), Math.abs(dy)) > slop) {
                        bubbleDragged = true;
                    }
                    if (bubbleDragged) {
                        DisplayMetrics dm = context.getResources().getDisplayMetrics();
                        params.x = Math.max(0, Math.min(dm.widthPixels - params.width,
                                bubbleStartX + Math.round(dx)));
                        params.y = Math.max(0, Math.min(dm.heightPixels - params.height,
                                bubbleStartY + Math.round(dy)));
                        updateWindowLayout();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!bubbleDragged) toggleMinimize();
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    return true;
                default:
                    return true;
            }
        });
        return bubble;
    }

    private void updateMinimizedBubbleIcon(ImageButton bubble) {
        if (bubble == null) return;
        Tab active = getActiveTab();
        if (active != null && active.favicon != null) {
            bubble.setImageBitmap(active.favicon);
        } else {
            bubble.setImageResource(R.drawable.ic_globe);
        }
        String host = active == null ? "" : LinkRouter.hostOf(active.url);
        bubble.setContentDescription(host.isEmpty()
                ? context.getString(R.string.restore_floating_window)
                : context.getString(R.string.restore_site_window, host));
    }

    private void toggleMaximize() {
        hideMoveHandle();
        if (customVideoView != null) {
            exitFullscreenVideo();
        }
        if (minimized) toggleMinimize();
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        if (!maximized) {
            savedX = params.x;
            savedY = params.y;
            savedW = params.width;
            savedH = params.height;
            maximized = true;
            params.x = 0;
            params.y = 0;
            params.width = dm.widthPixels;
            params.height = dm.heightPixels;
            resizeGrip.setVisibility(View.GONE);
            resizeGripLeft.setVisibility(View.GONE);
            btnMaximize.setImageResource(R.drawable.ic_restore);
        } else {
            maximized = false;
            params.x = savedX;
            params.y = savedY;
            params.width = savedW;
            params.height = savedH;
            resizeGrip.setVisibility(View.VISIBLE);
            resizeGripLeft.setVisibility(View.VISIBLE);
            btnMaximize.setImageResource(R.drawable.ic_maximize);
        }
        updateCompactHeader();
        updateWindowLayout();
        host.onWindowStateChanged();
        refreshMoveHandleForWindowState();
    }

    private void updateCompactHeader() {
        float density = context.getResources().getDisplayMetrics().density;
        boolean hide = WindowGeometry.shouldHideHeaderText(params.width, density);
        int vis = hide ? View.GONE : View.VISIBLE;
        ivFavicon.setVisibility(vis);
        tvTitle.setVisibility(vis);
    }

    private void updateWindowLayout() {
        if (!attached || destroyed) return;
        try {
            windowManager.updateViewLayout(rootView, params);
        } catch (Exception ignored) {
        }
    }

    // ==================== Tabs ====================

    private Tab getActiveTab() {
        if (activeTabIndex >= 0 && activeTabIndex < tabs.size()) {
            return tabs.get(activeTabIndex);
        }
        return null;
    }

    private void selectTab(int index) {
        selectTab(index, false);
    }

    private void selectTab(int index, boolean userInitiated) {
        if (index < 0 || index >= tabs.size()) return;
        if (activeTabIndex == index) {
            syncHeaderForActiveTab();
            refreshTabStrip();
            return;
        }
        Tab prev = getActiveTab();
        if (prev != null) {
            prev.webView.setVisibility(View.GONE);
            if (NavigationPolicy.shouldPausePreviousTab(
                    prev.continueInBackground, userInitiated)) {
                prev.webView.onPause();
            }
            if (userInitiated) prev.continueInBackground = false;
        }
        activeTabIndex = index;
        Tab current = tabs.get(activeTabIndex);
        if (userInitiated) current.continueInBackground = false;
        current.keepNavigationInternal = false;
        current.webView.setVisibility(View.VISIBLE);
        current.webView.onResume();

        if (windowFocused) {
            current.webView.requestFocus();
        }

        syncHeaderForActiveTab();
        refreshTabStrip();
        host.onWindowStateChanged();
    }

    private void closeTab(int index) {
        if (index < 0 || index >= tabs.size()) return;
        if (tabs.size() <= 1) {
            // Closing last tab closes the window itself (Section 3.4)
            destroy(true);
            return;
        }
        Tab removed = tabs.remove(index);
        releaseDropPermissions(removed);
        try {
            removed.webView.stopLoading();
            removed.webView.onPause();
            webContainer.removeView(removed.webView);
            removed.webView.destroy();
        } catch (Exception ignored) {
        }

        if (activeTabIndex == index) {
            int nextIdx = Math.min(index, tabs.size() - 1);
            activeTabIndex = -1;
            selectTab(nextIdx);
        } else if (activeTabIndex > index) {
            activeTabIndex--;
            refreshTabStrip();
            host.onWindowStateChanged();
        } else {
            refreshTabStrip();
            host.onWindowStateChanged();
        }
    }

    private void syncHeaderForActiveTab() {
        Tab active = getActiveTab();
        if (active == null) return;

        tvTitle.setText(bidi.unicodeWrap(active.getDisplayLabel()));
        if (active.favicon != null) {
            ivFavicon.setImageBitmap(active.favicon);
        } else {
            ivFavicon.setImageResource(R.drawable.ic_globe);
        }
        boolean canGoBack = active.webView.canGoBack();
        boolean canGoForward = active.webView.canGoForward();
        btnBack.setEnabled(canGoBack);
        btnBack.setAlpha(canGoBack ? 1f : 0.42f);
        btnForward.setEnabled(canGoForward);
        btnForward.setAlpha(canGoForward ? 1f : 0.42f);
        if (!etAddress.hasFocus()) {
            etAddress.setText(active.url != null ? active.url : "");
        }
        if (active.progress > 0 && active.progress < 100) {
            progressBar.setVisibility(View.VISIBLE);
            progressBar.setProgress(active.progress);
        } else {
            progressBar.setVisibility(View.INVISIBLE);
        }
    }

    private void refreshTabStrip() {
        tabScroll.setVisibility(tabs.size() > 1 ? View.VISIBLE : View.GONE);
        tabStrip.render(tabs, activeTabIndex);
    }

    private void navigateFromAddressBar() {
        Tab active = getActiveTab();
        if (active == null) return;
        String input = etAddress.getText() != null ? etAddress.getText().toString() : "";
        String url = LinkRouter.normalizeInput(input);
        etAddress.clearFocus();
        InputMethodManager imm = (InputMethodManager) context.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null && etAddress.getWindowToken() != null) {
            imm.hideSoftInputFromWindow(etAddress.getWindowToken(), 0);
        }
        active.url = url;
        etAddress.setText(url);
        active.webView.loadUrl(url);
        active.webView.requestFocus();
    }

    // ==================== WebView Configuration (Section 4.5) ====================

    @SuppressLint("SetJavaScriptEnabled")
    private WebView createConfiguredWebView() {
        WebView wv = new WebView(context);
        wv.setBackgroundColor(context.getColor(R.color.bg_main));
        wv.setFocusable(true);
        wv.setFocusableInTouchMode(true);

        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadsImagesAutomatically(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportZoom(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setSafeBrowsingEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(wv, true);

        return wv;
    }

    private static void releaseDropPermissions(Tab tab) {
        for (DragAndDropPermissions permission : tab.dropPermissions) {
            try { permission.release(); } catch (Exception ignored) { }
        }
        tab.dropPermissions.clear();
    }

    private static boolean hasDroppedContentUri(DragEvent event) {
        ClipData clipData = event.getClipData();
        if (clipData == null) return false;
        for (int i = 0; i < clipData.getItemCount(); i++) {
            ClipData.Item item = clipData.getItemAt(i);
            if (item != null && item.getUri() != null) return true;
        }
        return false;
    }

    private void attachWebClients(Tab tab) {
        tab.webView.setOnDragListener((view, event) -> {
            if (event != null && event.getAction() == DragEvent.ACTION_DROP
                    && hasDroppedContentUri(event)) {
                DragAndDropPermissions permissions =
                        ActivityBridge.requestDragAndDropPermissions(event);
                if (permissions != null) tab.dropPermissions.add(permissions);
            }
            // Let WebView/Chromium deliver the actual drop to the page.
            return false;
        });
        tab.webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return false;
                String url = request.getUrl().toString();
                if (tab.popupTab && AdBlocker.shouldBlockUrl(url)) {
                    mainHandler.post(() -> { int index = tabs.indexOf(tab); if (index >= 0) closeTab(index); });
                    return true;
                }
                if (!request.isForMainFrame()) {
                    // Verification widgets use frames, redirects, cookies and JavaScript;
                    // leave their internal navigation to WebView.
                    return false;
                }
                if (LinkRouter.isHttpUrl(url)) {
                    if (tab.keepNavigationInternal || NavigationPolicy.sameDocument(tab.url, url)) {
                        return false;
                    }
                }
                // Ordinary main-frame links stay in this WebView. Explicit target=_blank/window.open
                // requests are handled separately by WebChromeClient.onCreateWindow below.
                return LinkRouter.handleUrl(context, view, url);
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (request != null && !request.isForMainFrame() && request.getUrl() != null) {
                    if (AdBlocker.shouldBlockUrl(request.getUrl().toString())) {
                        return new WebResourceResponse("text/plain", "utf-8",
                                new ByteArrayInputStream(new byte[0]));
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (tab.popupTab && AdBlocker.shouldBlockUrl(url)) {
                    mainHandler.post(() -> { int index = tabs.indexOf(tab); if (index >= 0) closeTab(index); });
                    return;
                }
                tab.url = url != null ? url : "";
                tab.favicon = favicon;
                if (tab == getActiveTab()) {
                    syncHeaderForActiveTab();
                    updateMinimizedBubbleIcon(minimizedBubble);
                }
                refreshTabStrip();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (url != null) {
                    tab.url = url;
                    if (!"about:blank".equalsIgnoreCase(url)) tab.downloadReferer = null;
                }
                String t = view.getTitle();
                if (t != null && !t.trim().isEmpty()) {
                    tab.title = t;
                }
                if (AppPreferences.dateFixEnabled(context)) {
                    try { view.evaluateJavascript("(function(){document.querySelectorAll('time[datetime]').forEach(function(e){var d=new Date(e.getAttribute('datetime'));if(!isNaN(d))e.title=d.toLocaleString();});})();", null); } catch (Exception ignored) { }
                }
                if (!"block".equals(AppPreferences.popupPolicy(context))) {
                    installDownloadFormCompatibility(view);
                }
                if (AppPreferences.overlayGuardEnabled(context)) installOverlayGuard(view);
                if (AppPreferences.cancelConfirmPopupGuardEnabled(context)) {
                    installCancelConfirmPopupGuard(view);
                }
                tab.progress = 100;
                if (LinkRouter.isHttpUrl(tab.url)) {
                    host.getHistoryStore().add(tab.url, tab.title);
                }
                try {
                    CookieManager.getInstance().flush();
                } catch (Exception ignored) {
                }
                if (tab == getActiveTab()) {
                    syncHeaderForActiveTab();
                }
                refreshTabStrip();
                host.onWindowStateChanged();
            }
        });

        tab.webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                tab.progress = newProgress;
                if (tab == getActiveTab()) {
                    if (newProgress > 0 && newProgress < 100) {
                        progressBar.setVisibility(View.VISIBLE);
                        progressBar.setProgress(newProgress);
                    } else {
                        progressBar.setVisibility(View.INVISIBLE);
                    }
                }
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                tab.title = title != null ? title : "";
                if (tab == getActiveTab()) {
                    syncHeaderForActiveTab();
                }
                refreshTabStrip();
                host.onWindowStateChanged();
            }

            @Override
            public void onReceivedIcon(WebView view, Bitmap icon) {
                tab.favicon = icon;
                if (tab == getActiveTab()) {
                    syncHeaderForActiveTab();
                    updateMinimizedBubbleIcon(minimizedBubble);
                }
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                if (resultMsg == null || !(resultMsg.obj instanceof WebView.WebViewTransport)) {
                    return false;
                }
                if (AppPreferences.cancelConfirmPopupGuardEnabled(context)
                        && tab.cancelConfirmPopupGuard.shouldBlockPopup(SystemClock.elapsedRealtime())) {
                    return false;
                }
                if (!isUserGesture || "block".equals(AppPreferences.popupPolicy(context))) return false;
                if (tabs.size() >= MAX_TABS) return false;
                boolean selectNewTab = NavigationPolicy.shouldSelectNewTabInForeground(
                        AppPreferences.switchToNewTab(context), isUserGesture);
                WebView targetWv = addTab("", null, selectNewTab, false);
                if (targetWv == null) {
                    return false;
                }
                Tab targetTab = tabs.get(tabs.size() - 1);
                targetTab.popupTab = true;
                targetTab.keepNavigationInternal = true;
                targetTab.continueInBackground = !selectNewTab;
                targetTab.downloadReferer = tab.url;
                targetWv.onResume();
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(targetWv);
                resultMsg.sendToTarget();
                return true;
            }

            @Override
            public void onCloseWindow(WebView window) {
                int idx = tabs.indexOf(tab);
                if (idx >= 0) {
                    closeTab(idx);
                }
            }

            // Fullscreen Video (Section 3.10)
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                enterFullscreenVideo(view, callback);
            }

            @Override
            public void onHideCustomView() {
                exitFullscreenVideo();
            }

            // File Upload (Section 3.9)
            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback,
                                             FileChooserParams fileChooserParams) {
                Intent pickerIntent = null;
                if (fileChooserParams != null) {
                    try {
                        pickerIntent = fileChooserParams.createIntent();
                        if (fileChooserParams.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                            pickerIntent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                        }
                    } catch (Exception ignored) {
                    }
                }
                boolean started = ActivityBridge.startFileChooser(context, pickerIntent, filePathCallback);
                if (!started) {
                    Toast.makeText(context, "في طلب رفع ملف مفتوح بالفعل", Toast.LENGTH_SHORT).show();
                }
                return started;
            }

            // Geolocation (Section 3.8)
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                handleGeolocationPrompt(origin, callback);
            }

            // Camera & Microphone (Section 3.8)
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                mainHandler.post(() -> handleMediaPermissionRequest(request));
            }

            // JavaScript Overlay Dialogs (Section 7.20 - must use TYPE_APPLICATION_OVERLAY!)
            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                showJsAlertDialog(url, message, result);
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                showJsConfirmDialog(tab, url, message, result);
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, JsPromptResult result) {
                showJsPromptDialog(url, message, defaultValue, result);
                return true;
            }
        });

        // Integrated Downloads (Section 3.7)
        tab.webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            if (url == null) return;
            String lower = url.trim().toLowerCase(Locale.ROOT);
            if (lower.startsWith("blob:") || lower.startsWith("data:")) {
                Toast.makeText(context, R.string.download_unsupported_scheme, Toast.LENGTH_LONG).show();
                return;
            }
            if (!LinkRouter.isHttpUrl(url)) {
                Toast.makeText(context, "نوع الرابط ده مش مدعوم للتنزيل", Toast.LENGTH_SHORT).show();
                return;
            }
            String ua = (userAgent != null && !userAgent.isEmpty())
                    ? userAgent : tab.webView.getSettings().getUserAgentString();
            if (!DownloadUrlDetector.isDownloadResponse(contentDisposition, mimetype)) {
                return;
            }
            promptDownload(tab, tab.webView, url, ua, contentDisposition, mimetype,
                    contentLength);
        });
    }

    private void promptDownload(Tab tab, WebView webView, String url, String userAgent,
                                String contentDisposition, String mimeType, long contentLength) {
        String referer = tab == null ? null
                : (tab.downloadReferer != null && !tab.downloadReferer.isEmpty()
                ? tab.downloadReferer : tab.url);
        String ua = userAgent;
        if ((ua == null || ua.isEmpty()) && webView != null) {
            ua = webView.getSettings().getUserAgentString();
        }
        DownloadConfirmDialog.show(context, url, ua, contentDisposition, mimeType,
                referer, contentLength);
    }

    private void installDownloadFormCompatibility(WebView view) {
        try (InputStream in = context.getAssets().open("download_form_compat.js");
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) bytes.write(buffer, 0, read);
            view.evaluateJavascript(bytes.toString(StandardCharsets.UTF_8.name()), null);
        } catch (Exception ignored) { }
    }

    public void applyOverlayGuard() {
        for (Tab tab : new ArrayList<>(tabs)) {
            if (AppPreferences.overlayGuardEnabled(context)) installOverlayGuard(tab.webView);
            else {
                try { tab.webView.evaluateJavascript("if(window.__floatlyOverlayGuard){window.__floatlyOverlayGuard.stop();}", null); }
                catch (Exception ignored) { }
            }
        }
    }

    public void applyCancelConfirmPopupGuard() {
        boolean enabled = AppPreferences.cancelConfirmPopupGuardEnabled(context);
        for (Tab tab : new ArrayList<>(tabs)) {
            if (enabled) installCancelConfirmPopupGuard(tab.webView);
            else {
                try { tab.webView.evaluateJavascript("if(window.__floatlyCancelConfirmPopupGuard){window.__floatlyCancelConfirmPopupGuard.stop();}", null); }
                catch (Exception ignored) { }
            }
        }
    }

    private void installCancelConfirmPopupGuard(WebView view) {
        try (InputStream in = context.getAssets().open("cancel_confirm_popup_guard.js");
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) bytes.write(buffer, 0, read);
            view.evaluateJavascript(bytes.toString(StandardCharsets.UTF_8.name()), null);
        } catch (Exception ignored) { }
    }

    private void installOverlayGuard(WebView view) {
        try (InputStream in = context.getAssets().open("overlay_guard.js");
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) bytes.write(buffer, 0, read);
            String warning = org.json.JSONObject.quote(context.getString(R.string.overlay_guard_warning));
            view.evaluateJavascript("window.__floatlyOverlayWarning=" + warning + ";\n"
                    + bytes.toString(StandardCharsets.UTF_8.name()), null);
        } catch (Exception ignored) { }
    }

    // ==================== Fullscreen Video ====================

    private void enterFullscreenVideo(View view, WebChromeClient.CustomViewCallback callback) {
        if (customVideoView != null) {
            if (callback != null) callback.onCustomViewHidden();
            return;
        }
        hideMoveHandle();
        preFsX = params.x;
        preFsY = params.y;
        preFsW = params.width;
        preFsH = params.height;
        preFsMaximized = maximized;
        preFsMinimized = minimized;

        customVideoView = view;
        customViewCallback = callback;

        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        params.x = 0;
        params.y = 0;
        params.width = dm.widthPixels;
        params.height = dm.heightPixels;

        rootView.findViewById(R.id.windowChrome).setVisibility(View.GONE);
        resizeGrip.setVisibility(View.GONE);
        resizeGripLeft.setVisibility(View.GONE);
        fullscreenContainer.removeAllViews();
        fullscreenContainer.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Button exitButton = new Button(context);
        exitButton.setText(R.string.fullscreen_exit);
        exitButton.setAllCaps(false);
        exitButton.setTextColor(context.getColor(R.color.text_primary));
        exitButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        exitButton.setBackgroundResource(R.drawable.bg_btn_secondary);
        exitButton.setContentDescription(context.getString(R.string.fullscreen_exit));
        exitButton.setOnClickListener(v -> exitFullscreenVideo());
        FrameLayout.LayoutParams exitParams = new FrameLayout.LayoutParams(
                WindowGeometry.dpToPx(78f, context.getResources().getDisplayMetrics().density),
                WindowGeometry.dpToPx(44f, context.getResources().getDisplayMetrics().density),
                Gravity.TOP | Gravity.END);
        int exitMargin = WindowGeometry.dpToPx(12f, context.getResources().getDisplayMetrics().density);
        exitParams.topMargin = exitMargin;
        exitParams.rightMargin = exitMargin;
        fullscreenContainer.addView(exitButton, exitParams);
        fullscreenContainer.setVisibility(View.VISIBLE);
        updateWindowLayout();
    }

    private void exitFullscreenVideo() {
        if (customVideoView == null) return;
        fullscreenContainer.removeAllViews();
        fullscreenContainer.setVisibility(View.GONE);
        rootView.findViewById(R.id.windowChrome).setVisibility(View.VISIBLE);

        customVideoView = null;
        WebChromeClient.CustomViewCallback cb = customViewCallback;
        customViewCallback = null;
        if (cb != null) {
            try {
                cb.onCustomViewHidden();
            } catch (Exception ignored) {
            }
        }

        maximized = preFsMaximized;
        minimized = preFsMinimized;
        params.x = preFsX;
        params.y = preFsY;
        params.width = preFsW;
        params.height = preFsH;
        windowBody.setVisibility(minimized ? View.GONE : View.VISIBLE);
        resizeGrip.setVisibility((maximized || minimized) ? View.GONE : View.VISIBLE);
        resizeGripLeft.setVisibility((maximized || minimized) ? View.GONE : View.VISIBLE);
        updateCompactHeader();
        updateWindowLayout();
        refreshMoveHandleForWindowState();
    }

    private void showFindDialog() {
        Tab active = getActiveTab();
        if (active == null) return;
        WebView webView = active.webView;
        float density = context.getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(WindowGeometry.dpToPx(12f, density), WindowGeometry.dpToPx(10f, density),
                WindowGeometry.dpToPx(12f, density), WindowGeometry.dpToPx(8f, density));

        EditText query = new EditText(context);
        query.setSingleLine(true);
        query.setHint(R.string.find_in_page);
        query.setTextColor(context.getColor(R.color.text_primary));
        query.setHintTextColor(context.getColor(R.color.text_muted));
        query.setBackgroundResource(R.drawable.bg_field);
        int inputPad = WindowGeometry.dpToPx(10f, density);
        query.setPadding(inputPad, 0, inputPad, 0);
        root.addView(query, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, WindowGeometry.dpToPx(42f, density)));

        TextView resultCount = new TextView(context);
        resultCount.setTextColor(context.getColor(R.color.text_muted));
        resultCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        resultCount.setPadding(0, WindowGeometry.dpToPx(6f, density), 0, WindowGeometry.dpToPx(4f, density));
        root.addView(resultCount);

        LinearLayout controls = new LinearLayout(context);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        Button previous = new Button(context);
        previous.setText(R.string.find_previous);
        Button next = new Button(context);
        next.setText(R.string.find_next);
        Button done = new Button(context);
        done.setText(R.string.find_done);
        Button[] buttons = {previous, next, done};
        for (Button button : buttons) {
            button.setAllCaps(false);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            button.setTextColor(context.getColor(R.color.text_primary));
            button.setBackgroundResource(R.drawable.bg_btn_secondary);
            button.setMinWidth(0);
            button.setPadding(WindowGeometry.dpToPx(4f, density), 0,
                    WindowGeometry.dpToPx(4f, density), 0);
            LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(0,
                    WindowGeometry.dpToPx(42f, density), 1f);
            buttonParams.setMargins(WindowGeometry.dpToPx(2f, density), 0,
                    WindowGeometry.dpToPx(2f, density), 0);
            controls.addView(button, buttonParams);
        }
        root.addView(controls);

        final AlertDialog[] holder = new AlertDialog[1];
        webView.setFindListener((activeMatchOrdinal, numberOfMatches, isDoneCounting) -> {
            if (numberOfMatches <= 0) resultCount.setText(R.string.find_no_matches);
            else resultCount.setText(context.getString(R.string.find_results_summary,
                    activeMatchOrdinal + 1, numberOfMatches));
        });
        query.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String text = s == null ? "" : s.toString();
                webView.clearMatches();
                resultCount.setText("");
                if (!text.trim().isEmpty()) webView.findAllAsync(text);
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        previous.setOnClickListener(v -> webView.findNext(false));
        next.setOnClickListener(v -> webView.findNext(true));
        done.setOnClickListener(v -> {
            webView.clearMatches();
            if (holder[0] != null) holder[0].dismiss();
        });

        AlertDialog dialog = new AlertDialog.Builder(context, R.style.DarkDialogTheme)
                .setTitle(R.string.find_in_page)
                .setView(root)
                .setNegativeButton(R.string.cancel, null)
                .create();
        holder[0] = dialog;
        dialog.setOnDismissListener(d -> {
            webView.clearMatches();
            webView.setFindListener(null);
        });
        showOverlayDialog(dialog, () -> {
            webView.clearMatches();
            webView.setFindListener(null);
        });
    }

    // ==================== Site Permission Overlay Prompts (Section 3.8) ====================

    private void handleGeolocationPrompt(String origin, GeolocationPermissions.Callback callback) {
        SitePermissionStore store = new SitePermissionStore(context);
        Boolean remembered = store.getDecision(origin, SitePermissionStore.LOCATION);
        if (remembered != null) {
            if (!remembered) {
                callback.invoke(origin, false, false);
                return;
            }
            ensureLocationRuntimePermission(origin, callback);
            return;
        }

        String hostLabel = LinkRouter.hostOf(origin);
        String msg = context.getString(R.string.geo_prompt_msg)
                + (hostLabel.isEmpty() ? "" : "\n" + bidi.unicodeWrap(hostLabel));

        final boolean[] responded = {false};
        AlertDialog dialog = new AlertDialog.Builder(context, R.style.DarkDialogTheme)
                .setTitle(R.string.geo_prompt_title)
                .setMessage(msg)
                .setPositiveButton(R.string.allow, (d, which) -> {
                    responded[0] = true;
                    store.setDecision(origin, SitePermissionStore.LOCATION, true);
                    ensureLocationRuntimePermission(origin, callback);
                })
                .setNegativeButton(R.string.deny, (d, which) -> {
                    responded[0] = true;
                    store.setDecision(origin, SitePermissionStore.LOCATION, false);
                    callback.invoke(origin, false, false);
                })
                .setOnCancelListener(d -> {
                    if (!responded[0]) {
                        responded[0] = true;
                        callback.invoke(origin, false, false);
                    }
                })
                .create();
        showOverlayDialog(dialog, () -> {
            if (!responded[0]) {
                responded[0] = true;
                callback.invoke(origin, false, false);
            }
        });
    }

    private void ensureLocationRuntimePermission(String origin, GeolocationPermissions.Callback callback) {
        boolean fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        boolean coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
        if (fine || coarse) {
            callback.invoke(origin, true, false);
            return;
        }
        ActivityBridge.requestPermissions(
                context,
                new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                grants -> {
                    boolean ok = Boolean.TRUE.equals(grants.get(Manifest.permission.ACCESS_FINE_LOCATION))
                            || Boolean.TRUE.equals(grants.get(Manifest.permission.ACCESS_COARSE_LOCATION));
                    callback.invoke(origin, ok, false);
                });
    }

    private void handleMediaPermissionRequest(PermissionRequest request) {
        if (request == null) return;
        String[] resources = request.getResources();
        if (resources == null || resources.length == 0) {
            request.deny();
            return;
        }

        String origin = request.getOrigin() == null ? null : request.getOrigin().toString();
        String originHost = request.getOrigin() == null ? "" : request.getOrigin().getHost();
        SitePermissionStore store = new SitePermissionStore(context);
        List<String> allowedResources = new ArrayList<>();
        List<String> askResources = new ArrayList<>();
        for (String res : resources) {
            String sitePermission = sitePermissionForResource(res);
            if (sitePermission == null) continue;
            Boolean decision = store.getDecision(origin, sitePermission);
            if (Boolean.TRUE.equals(decision)) allowedResources.add(res);
            else if (decision == null) askResources.add(res);
        }
        if (allowedResources.isEmpty() && askResources.isEmpty()) {
            request.deny();
            return;
        }
        if (askResources.isEmpty()) {
            grantMediaResources(request, allowedResources);
            return;
        }
        String msg = context.getString(R.string.media_prompt_msg)
                + (originHost != null && !originHost.isEmpty() ? "\n" + bidi.unicodeWrap(originHost) : "");

        final boolean[] responded = {false};
        AlertDialog dialog = new AlertDialog.Builder(context, R.style.DarkDialogTheme)
                .setTitle(R.string.media_prompt_title)
                .setMessage(msg)
                .setPositiveButton(R.string.allow, (d, which) -> {
                    responded[0] = true;
                    List<String> grant = new ArrayList<>(allowedResources);
                    for (String res : askResources) {
                        store.setDecision(origin, sitePermissionForResource(res), true);
                        grant.add(res);
                    }
                    grantMediaResources(request, grant);
                })
                .setNegativeButton(R.string.deny, (d, which) -> {
                    responded[0] = true;
                    for (String res : askResources) {
                        store.setDecision(origin, sitePermissionForResource(res), false);
                    }
                    request.deny();
                })
                .setOnCancelListener(d -> {
                    if (!responded[0]) {
                        responded[0] = true;
                        request.deny();
                    }
                })
                .create();

        showOverlayDialog(dialog, () -> {
            if (!responded[0]) {
                responded[0] = true;
                request.deny();
            }
        });
    }

    private String sitePermissionForResource(String resource) {
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) return SitePermissionStore.CAMERA;
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) return SitePermissionStore.MICROPHONE;
        return null;
    }

    private String androidPermissionForResource(String resource) {
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource)) return Manifest.permission.CAMERA;
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) return Manifest.permission.RECORD_AUDIO;
        return null;
    }

    private void grantMediaResources(PermissionRequest request, List<String> resources) {
        if (resources == null || resources.isEmpty()) {
            request.deny();
            return;
        }
        List<String> missing = new ArrayList<>();
        for (String resource : resources) {
            String androidPermission = androidPermissionForResource(resource);
            if (androidPermission == null) continue;
            if (context.checkSelfPermission(androidPermission) != PackageManager.PERMISSION_GRANTED
                    && !missing.contains(androidPermission)) {
                missing.add(androidPermission);
            }
        }
        if (missing.isEmpty()) {
            request.grant(resources.toArray(new String[0]));
            return;
        }
        ActivityBridge.requestPermissions(context, missing.toArray(new String[0]), grants -> {
            List<String> grantedResources = new ArrayList<>();
            for (String resource : resources) {
                String androidPermission = androidPermissionForResource(resource);
                if (androidPermission != null
                        && (context.checkSelfPermission(androidPermission) == PackageManager.PERMISSION_GRANTED
                        || Boolean.TRUE.equals(grants.get(androidPermission)))) {
                    grantedResources.add(resource);
                }
            }
            if (grantedResources.isEmpty()) request.deny();
            else request.grant(grantedResources.toArray(new String[0]));
        });
    }

    // ==================== JS Dialogs (Overlay Safe) ====================

    private void showJsAlertDialog(String url, String message, JsResult result) {
        final boolean[] done = {false};
        AlertDialog dialog = new AlertDialog.Builder(context, R.style.DarkDialogTheme)
                .setTitle(bidi.unicodeWrap(LinkRouter.hostOf(url)))
                .setMessage(message != null ? message : "")
                .setPositiveButton(R.string.ok, (d, w) -> {
                    done[0] = true;
                    result.confirm();
                })
                .setOnDismissListener(d -> {
                    if (!done[0]) {
                        done[0] = true;
                        result.cancel();
                    }
                })
                .create();
        showOverlayDialog(dialog, () -> {
            if (!done[0]) {
                done[0] = true;
                result.cancel();
            }
        });
    }

    private void showJsConfirmDialog(Tab tab, String url, String message, JsResult result) {
        final boolean[] done = {false};
        AlertDialog dialog = new AlertDialog.Builder(context, R.style.DarkDialogTheme)
                .setTitle(bidi.unicodeWrap(LinkRouter.hostOf(url)))
                .setMessage(message != null ? message : "")
                .setPositiveButton(R.string.ok, (d, w) -> {
                    done[0] = true;
                    result.confirm();
                })
                .setNegativeButton(R.string.cancel, (d, w) -> {
                    done[0] = true;
                    if (AppPreferences.cancelConfirmPopupGuardEnabled(context)) {
                        tab.cancelConfirmPopupGuard.noteCancelledConfirmation(
                                message, SystemClock.elapsedRealtime());
                    }
                    result.cancel();
                })
                .setOnDismissListener(d -> {
                    if (!done[0]) {
                        done[0] = true;
                        result.cancel();
                    }
                })
                .create();
        showOverlayDialog(dialog, () -> {
            if (!done[0]) {
                done[0] = true;
                result.cancel();
            }
        });
    }

    private void showJsPromptDialog(String url, String message, String defaultValue, JsPromptResult result) {
        final boolean[] done = {false};
        EditText input = new EditText(context);
        input.setText(defaultValue != null ? defaultValue : "");
        input.setTextColor(context.getColor(R.color.text_primary));
        input.setBackgroundResource(R.drawable.bg_field);
        float density = context.getResources().getDisplayMetrics().density;
        int pad = WindowGeometry.dpToPx(10f, density);
        input.setPadding(pad, pad, pad, pad);

        AlertDialog dialog = new AlertDialog.Builder(context, R.style.DarkDialogTheme)
                .setTitle(bidi.unicodeWrap(LinkRouter.hostOf(url)))
                .setMessage(message != null ? message : "")
                .setView(input)
                .setPositiveButton(R.string.ok, (d, w) -> {
                    done[0] = true;
                    result.confirm(input.getText() != null ? input.getText().toString() : "");
                })
                .setNegativeButton(R.string.cancel, (d, w) -> {
                    done[0] = true;
                    result.cancel();
                })
                .setOnDismissListener(d -> {
                    if (!done[0]) {
                        done[0] = true;
                        result.cancel();
                    }
                })
                .create();
        showOverlayDialog(dialog, () -> {
            if (!done[0]) {
                done[0] = true;
                result.cancel();
            }
        });
    }

    private void showOverlayDialog(AlertDialog dialog, Runnable onError) {
        try {
            Window w = dialog.getWindow();
            if (w != null) {
                w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
            }
            dialog.show();
        } catch (Exception e) {
            if (onError != null) onError.run();
        }
    }

    // ==================== Window Popup Menu (Section 3.6) ====================

    private void showWindowMenu() {
        dismissMenu();
        Tab active = getActiveTab();
        float density = context.getResources().getDisplayMetrics().density;
        List<MenuAction> actions = new ArrayList<>();

        actions.add(new MenuAction(android.R.drawable.ic_media_previous,
                context.getString(R.string.menu_back), active != null && active.webView.canGoBack(), false,
                () -> { if (active != null && active.webView.canGoBack()) active.webView.goBack(); }));
        actions.add(new MenuAction(android.R.drawable.ic_media_next,
                context.getString(R.string.menu_forward), active != null && active.webView.canGoForward(), false,
                () -> { if (active != null && active.webView.canGoForward()) active.webView.goForward(); }));
        actions.add(new MenuAction(android.R.drawable.ic_menu_rotate,
                context.getString(R.string.menu_reload), active != null, false,
                () -> { if (active != null) active.webView.reload(); }));
        actions.add(new MenuAction(android.R.drawable.ic_menu_view,
                context.getString(R.string.open_start_page), active != null, false,
                () -> { if (active != null) active.webView.loadUrl(AppPreferences.startPage(context)); }));
        actions.add(new MenuAction(android.R.drawable.ic_menu_set_as,
                context.getString(R.string.menu_copy_url), active != null && LinkRouter.isHttpUrl(active.url), false,
                () -> {
                    if (active == null || active.url == null) return;
                    ClipboardManager cb = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cb != null) {
                        cb.setPrimaryClip(ClipData.newPlainText("url", active.url));
                        Toast.makeText(context, R.string.url_copied, Toast.LENGTH_SHORT).show();
                    }
                }));
        actions.add(new MenuAction(android.R.drawable.ic_menu_compass,
                context.getString(R.string.menu_translate), active != null && LinkRouter.isHttpUrl(active.url), false,
                () -> {
                    if (active != null && LinkRouter.isHttpUrl(active.url)) {
                        String encoded = URLEncoder.encode(active.url, StandardCharsets.UTF_8);
                        active.webView.loadUrl("https://translate.google.com/translate?sl=auto&tl="
                                + AppPreferences.translateTarget(context) + "&u=" + encoded);
                    }
                }));

        boolean isDesktop = active != null && active.desktopMode;
        actions.add(new MenuAction(android.R.drawable.ic_menu_manage,
                context.getString(R.string.menu_desktop_short), active != null, isDesktop,
                () -> {
                    if (active != null) {
                        active.desktopMode = !active.desktopMode;
                        active.webView.getSettings().setUserAgentString(
                                active.desktopMode ? DESKTOP_UA : active.defaultUserAgent);
                        active.webView.reload();
                    }
                }));

        boolean adBlockOn = AdBlocker.isEnabled();
        actions.add(new MenuAction(android.R.drawable.ic_menu_info_details,
                context.getString(R.string.menu_adblock_short), true, adBlockOn,
                () -> {
                    boolean nowOn = AdBlocker.toggle();
                    Toast.makeText(context,
                            nowOn ? R.string.menu_adblock_on : R.string.menu_adblock_off,
                            Toast.LENGTH_SHORT).show();
                }));
        actions.add(new MenuAction(android.R.drawable.ic_menu_recent_history,
                context.getString(R.string.menu_history), true, false, this::showHistoryDialog));
        actions.add(new MenuAction(android.R.drawable.ic_input_add,
                context.getString(R.string.menu_add_bookmark), active != null && LinkRouter.isHttpUrl(active.url), false,
                () -> {
                    if (active != null) {
                        new BookmarkStore(context).add(active.url, active.title);
                        Toast.makeText(context, R.string.bookmark_add, Toast.LENGTH_SHORT).show();
                    }
                }));
        actions.add(new MenuAction(android.R.drawable.ic_menu_agenda,
                context.getString(R.string.menu_bookmarks), true, false,
                () -> BookmarksDialog.show(context, url -> {
                    Tab current = getActiveTab();
                    if (current != null) current.webView.loadUrl(url);
                })));

        boolean dateFix = AppPreferences.dateFixEnabled(context);
        actions.add(new MenuAction(android.R.drawable.ic_menu_today,
                context.getString(R.string.menu_date_fix), true, dateFix,
                () -> AppPreferences.setDateFixEnabled(context, !AppPreferences.dateFixEnabled(context))));
        actions.add(new MenuAction(android.R.drawable.ic_menu_delete,
                context.getString(R.string.menu_clear_history), true, false, () -> {
                    host.getHistoryStore().clear();
                    Toast.makeText(context, R.string.history_cleared, Toast.LENGTH_SHORT).show();
                }));
        actions.add(new MenuAction(android.R.drawable.ic_menu_preferences,
                context.getString(R.string.menu_settings), true, false,
                () -> AppSettingsDialog.show(context, host.getHistoryStore(), null)));
        actions.add(new MenuAction(android.R.drawable.ic_menu_upload,
                context.getString(R.string.menu_downloads), true, false, host::showDownloadsDialog));
        actions.add(new MenuAction(android.R.drawable.ic_menu_search,
                context.getString(R.string.find_in_page), active != null, false, this::showFindDialog));
        actions.add(new MenuAction(android.R.drawable.ic_menu_delete,
                context.getString(R.string.site_data_clear), active != null && LinkRouter.isHttpUrl(active.url), false,
                () -> {
                    if (active != null && LinkRouter.isHttpUrl(active.url)) {
                        showOverlayDialog(SiteDataCleaner.createConfirmation(context, active.url), null);
                    }
                }));
        actions.add(new MenuAction(android.R.drawable.ic_menu_manage,
                context.getString(R.string.site_permissions), true, false,
                () -> AppSettingsDialog.showSitePermissions(context, host.getHistoryStore(), null)));

        FrameLayout overlay = new FrameLayout(context);
        overlay.setLayoutDirection(LocaleController.isArabic(context)
                ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setOnClickListener(v -> dismissMenu());
        rootView.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        activeMenu = overlay;

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(LocaleController.isArabic(context)
                ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        card.setBackgroundResource(R.drawable.bg_dialog);
        card.setPadding(WindowGeometry.dpToPx(6f, density), WindowGeometry.dpToPx(6f, density),
                WindowGeometry.dpToPx(6f, density), WindowGeometry.dpToPx(6f, density));
        card.setElevation(WindowGeometry.dpToPx(8f, density));
        card.setClickable(true);
        card.setOnClickListener(v -> { });
        overlay.addView(card);

        LinearLayout heading = new LinearLayout(context);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView headingText = new TextView(context);
        headingText.setText(R.string.menu_action_title);
        headingText.setTextColor(context.getColor(R.color.text_primary));
        headingText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        headingText.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.addView(headingText, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView closeMenu = new TextView(context);
        closeMenu.setText("×");
        closeMenu.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        closeMenu.setGravity(Gravity.CENTER);
        closeMenu.setTextColor(context.getColor(R.color.text_muted));
        closeMenu.setContentDescription(context.getString(R.string.btn_close));
        heading.addView(closeMenu, new LinearLayout.LayoutParams(
                WindowGeometry.dpToPx(34f, density), WindowGeometry.dpToPx(34f, density)));
        closeMenu.setOnClickListener(v -> dismissMenu());
        card.addView(heading);

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        GridLayout grid = new GridLayout(context);
        grid.setColumnCount(params.width < WindowGeometry.dpToPx(230f, density) ? 2 : 3);
        grid.setUseDefaultMargins(false);
        grid.setAlignmentMode(GridLayout.ALIGN_MARGINS);
        for (MenuAction action : actions) addMenuAction(grid, action, density);
        scroll.addView(grid, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        int menuWidth = Math.max(WindowGeometry.dpToPx(120f, density),
                Math.min(WindowGeometry.dpToPx(280f, density), params.width - WindowGeometry.dpToPx(12f, density)));
        int menuHeight = Math.max(WindowGeometry.dpToPx(130f, density),
                Math.min(WindowGeometry.dpToPx(460f, density), params.height - WindowGeometry.dpToPx(58f, density)));
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(menuWidth, menuHeight,
                Gravity.TOP | (LocaleController.isArabic(context) ? Gravity.RIGHT : Gravity.LEFT));
        cardParams.topMargin = WindowGeometry.dpToPx(46f, density);
        cardParams.leftMargin = WindowGeometry.dpToPx(6f, density);
        cardParams.rightMargin = WindowGeometry.dpToPx(6f, density);
        card.setLayoutParams(cardParams);
    }

    private void addMenuAction(GridLayout grid, MenuAction action, float density) {
        LinearLayout cell = new LinearLayout(context);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(WindowGeometry.dpToPx(2f, density), WindowGeometry.dpToPx(3f, density),
                WindowGeometry.dpToPx(2f, density), WindowGeometry.dpToPx(2f, density));
        cell.setBackgroundResource(R.drawable.bg_field);
        cell.setEnabled(action.enabled);
        cell.setAlpha(action.enabled ? 1f : 0.45f);

        ImageView icon = new ImageView(context);
        icon.setImageResource(action.iconRes);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setColorFilter(context.getColor(action.enabled
                ? (action.checked ? R.color.primary : R.color.text_primary) : R.color.text_muted));
        cell.addView(icon, new LinearLayout.LayoutParams(
                WindowGeometry.dpToPx(22f, density), WindowGeometry.dpToPx(22f, density)));

        TextView label = new TextView(context);
        label.setText(action.checked ? action.label + " ✓" : action.label);
        label.setTextColor(context.getColor(action.enabled
                ? (action.checked ? R.color.primary : R.color.text_primary) : R.color.text_muted));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        cell.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        GridLayout.LayoutParams params = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        params.width = 0;
        params.height = WindowGeometry.dpToPx(66f, density);
        params.setMargins(WindowGeometry.dpToPx(2f, density), WindowGeometry.dpToPx(2f, density),
                WindowGeometry.dpToPx(2f, density), WindowGeometry.dpToPx(2f, density));
        grid.addView(cell, params);
        if (action.enabled) {
            cell.setOnClickListener(v -> {
                dismissMenu();
                action.action.run();
            });
        }
    }

    private void dismissMenu() {
        if (activeMenu != null) {
            try {
                if (activeMenu.getParent() instanceof ViewGroup) {
                    ((ViewGroup) activeMenu.getParent()).removeView(activeMenu);
                }
            } catch (Exception ignored) { }
            activeMenu = null;
        }
    }

    // ==================== History Overlay Dialog (Section 3.12) ====================

    private void showHistoryDialog() {
        float density = context.getResources().getDisplayMetrics().density;
        HistoryStore store = host.getHistoryStore();
        List<HistoryStore.Entry> entries = new ArrayList<>(store.list());

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(context.getColor(R.color.bg_card));
        int pad = WindowGeometry.dpToPx(14f, density);
        root.setPadding(pad, pad, pad, pad);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(context);
        title.setText(R.string.menu_history);
        title.setTextColor(context.getColor(R.color.primary));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final AlertDialog[] holder = new AlertDialog[1];

        Button clearBtn = new Button(context);
        clearBtn.setText(R.string.menu_clear_history);
        clearBtn.setAllCaps(false);
        clearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        clearBtn.setTextColor(context.getColor(R.color.danger));
        clearBtn.setBackgroundResource(R.drawable.bg_btn_danger);
        clearBtn.setMinWidth(0);
        clearBtn.setPadding(WindowGeometry.dpToPx(10f, density), 0, WindowGeometry.dpToPx(10f, density), 0);
        clearBtn.setOnClickListener(v -> {
            store.clear();
            Toast.makeText(context, R.string.history_cleared, Toast.LENGTH_SHORT).show();
            if (holder[0] != null) holder[0].dismiss();
        });
        header.addView(clearBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, WindowGeometry.dpToPx(34f, density)));
        root.addView(header);

        EditText search = new EditText(context);
        search.setSingleLine(true);
        search.setHint(R.string.history_search_hint);
        search.setTextColor(context.getColor(R.color.text_primary));
        search.setHintTextColor(context.getColor(R.color.text_muted));
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        search.setBackgroundResource(R.drawable.bg_field);
        int searchPad = WindowGeometry.dpToPx(10f, density);
        search.setPadding(searchPad, 0, searchPad, 0);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, WindowGeometry.dpToPx(42f, density));
        searchParams.topMargin = WindowGeometry.dpToPx(8f, density);
        root.addView(search, searchParams);

        ScrollView scroll = new ScrollView(context);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        renderHistoryEntries(list, entries, "", density, holder);
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                renderHistoryEntries(list, entries, s == null ? "" : s.toString(), density, holder);
            }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        clearBtn.setOnClickListener(v -> {
            store.clear();
            entries.clear();
            search.setText("");
            renderHistoryEntries(list, entries, "", density, holder);
            Toast.makeText(context, R.string.history_cleared, Toast.LENGTH_SHORT).show();
        });

        scroll.addView(list);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, WindowGeometry.dpToPx(340f, density));
        slp.topMargin = WindowGeometry.dpToPx(10f, density);
        root.addView(scroll, slp);

        AlertDialog dialog = new AlertDialog.Builder(context, R.style.DarkDialogTheme)
                .setView(root)
                .setNegativeButton(R.string.btn_close, null)
                .create();
        holder[0] = dialog;
        showOverlayDialog(dialog, null);
    }

    private void renderHistoryEntries(LinearLayout list, List<HistoryStore.Entry> allEntries,
                                      String query, float density, AlertDialog[] holder) {
        list.removeAllViews();
        List<HistoryStore.Entry> matches = HistoryStore.filter(allEntries, query);
        if (matches.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText(allEntries.isEmpty() ? R.string.history_empty : R.string.history_no_results);
            empty.setTextColor(context.getColor(R.color.text_muted));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, WindowGeometry.dpToPx(32f, density), 0, WindowGeometry.dpToPx(32f, density));
            list.addView(empty);
            return;
        }

        for (HistoryStore.Entry entry : matches) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackgroundResource(R.drawable.bg_field);
            int rp = WindowGeometry.dpToPx(10f, density);
            row.setPadding(rp, rp, rp, rp);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = WindowGeometry.dpToPx(6f, density);

            TextView tView = new TextView(context);
            tView.setText(bidi.unicodeWrap(entry.title));
            tView.setTextColor(context.getColor(R.color.text_primary));
            tView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tView.setMaxLines(1);
            tView.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(tView);

            TextView uView = new TextView(context);
            uView.setText(bidi.unicodeWrap(entry.url));
            uView.setTextColor(context.getColor(R.color.text_muted));
            uView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            uView.setMaxLines(1);
            uView.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(uView);

            row.setOnClickListener(v -> {
                Tab active = getActiveTab();
                if (active != null) active.webView.loadUrl(entry.url);
                if (holder[0] != null) holder[0].dismiss();
            });
            list.addView(row, rlp);
        }
    }
}
