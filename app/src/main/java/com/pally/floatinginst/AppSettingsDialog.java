package com.pally.floatinginst;

import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.graphics.Typeface;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.WebView;

import java.util.List;

/** Native settings sheets using device-local preferences and the app's existing card palette. */
public final class AppSettingsDialog {
    private AppSettingsDialog() { }

    public static void show(Context context, HistoryStore history, Runnable onChanged) {
        String[] choices = {
                context.getString(R.string.settings_start_page) + " · " + AppPreferences.startPage(context),
                context.getString(R.string.settings_inside_links) + " · " + onOff(context, AppPreferences.openLinksInside(context)),
                context.getString(R.string.settings_confirm_download) + " · " + onOff(context, AppPreferences.askBeforeDownload(context)),
                context.getString(R.string.settings_popup_policy) + " · " + context.getString("block".equals(AppPreferences.popupPolicy(context)) ? R.string.popup_block : R.string.popup_background),
                context.getString(R.string.settings_switch_new_tab) + " · " + onOff(context, AppPreferences.switchToNewTab(context)),
                context.getString(R.string.settings_desktop_default) + " · " + onOff(context, AppPreferences.desktopDefault(context)),
                context.getString(R.string.settings_ad_block) + " · " + onOff(context, AdBlocker.isEnabled()),
                context.getString(R.string.settings_block_rules),
                context.getString(R.string.settings_date_fix) + " · " + onOff(context, AppPreferences.dateFixEnabled(context)),
                context.getString(R.string.settings_theme) + " · " + themeLabel(context),
                context.getString(R.string.settings_language),
                context.getString(R.string.settings_translate_target),
                context.getString(R.string.settings_window_size),
                context.getString(R.string.settings_window_opacity),
                context.getString(R.string.settings_quick_links),
                context.getString(R.string.settings_engine),
                context.getString(R.string.settings_downloads),
                context.getString(R.string.settings_download_folder),
                context.getString(R.string.settings_clear_cache),
                context.getString(R.string.settings_clear_history),
                context.getString(R.string.settings_clear_bookmarks),
                context.getString(R.string.settings_about),
                context.getString(R.string.site_permissions),
                context.getString(R.string.settings_overlay_guard) + " · " + onOff(context, AppPreferences.overlayGuardEnabled(context)),
                context.getString(R.string.settings_cancel_confirm_popup_guard) + " · " + onOff(context, AppPreferences.cancelConfirmPopupGuardEnabled(context))
        };
        showChoiceDialog(context, R.string.settings_title, choices, which -> {
                    switch (which) {
                        case 0: editStartPage(context, history, onChanged); break;
                        case 1: AppPreferences.setOpenLinksInside(context, !AppPreferences.openLinksInside(context)); show(context, history, onChanged); break;
                        case 2: AppPreferences.setAskBeforeDownload(context, !AppPreferences.askBeforeDownload(context)); show(context, history, onChanged); break;
                        case 3: choosePopupPolicy(context, history, onChanged); break;
                        case 4: AppPreferences.setSwitchToNewTab(context, !AppPreferences.switchToNewTab(context)); show(context, history, onChanged); break;
                        case 5: AppPreferences.setDesktopDefault(context, !AppPreferences.desktopDefault(context)); show(context, history, onChanged); break;
                        case 6: AdBlocker.toggle(); show(context, history, onChanged); break;
                        case 7: manageBlockRules(context, history, onChanged); break;
                        case 8: AppPreferences.setDateFixEnabled(context, !AppPreferences.dateFixEnabled(context)); Toast.makeText(context, R.string.settings_date_fix, Toast.LENGTH_SHORT).show(); show(context, history, onChanged); break;
                        case 9: chooseTheme(context, history, onChanged); break;
                        case 10: chooseLanguage(context, history, onChanged); break;
                        case 11: chooseTranslateTarget(context, history, onChanged); break;
                        case 12: chooseWindowSize(context, history, onChanged); break;
                        case 13: chooseWindowOpacity(context, history, onChanged); break;
                        case 14: manageQuickLinks(context, history, onChanged); break;
                        case 15: showEngineInfo(context, history, onChanged); break;
                        case 16: new DownloadsDialog(context).show(); break;
                        case 17: SystemDownloads.getInstance(context).openDownloadsFolder(context); break;
                        case 18: FloatingService.clearWebCache(); Toast.makeText(context, R.string.settings_clear_cache, Toast.LENGTH_SHORT).show(); show(context, history, onChanged); break;
                        case 19: if (history != null) history.clear(); Toast.makeText(context, R.string.history_cleared, Toast.LENGTH_SHORT).show(); show(context, history, onChanged); break;
                        case 20: new BookmarkStore(context).clear(); Toast.makeText(context, R.string.settings_clear_bookmarks, Toast.LENGTH_SHORT).show(); show(context, history, onChanged); break;
                        case 21: showAbout(context); break;
                        case 22: showSitePermissions(context, history, onChanged); break;
                        case 23: AppPreferences.setOverlayGuardEnabled(context, !AppPreferences.overlayGuardEnabled(context)); FloatingService.applyOverlayGuard(); show(context, history, onChanged); break;
                        case 24: AppPreferences.setCancelConfirmPopupGuardEnabled(context, !AppPreferences.cancelConfirmPopupGuardEnabled(context)); FloatingService.applyCancelConfirmPopupGuard(); show(context, history, onChanged); break;
                    }
                });
    }

    private static String themeLabel(Context c) {
        String mode = AppPreferences.themeMode(c);
        return c.getString("system".equals(mode) ? R.string.theme_system : "light".equals(mode) ? R.string.theme_light : R.string.theme_dark);
    }

    public static void showSitePermissions(Context c, HistoryStore history, Runnable changed) {
        SitePermissionStore store = new SitePermissionStore(c);
        List<SitePermissionStore.Entry> entries = store.list();
        if (entries.isEmpty()) {
            AlertDialog empty = new AlertDialog.Builder(c, R.style.DarkDialogTheme)
                    .setTitle(R.string.site_permissions)
                    .setMessage(R.string.site_permissions_empty)
                    .setNegativeButton(R.string.btn_close, null)
                    .create();
            showDialog(c, empty);
            return;
        }
        String[] labels = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            SitePermissionStore.Entry entry = entries.get(i);
            labels[i] = entry.origin + "\n" + c.getString(R.string.site_permission_summary,
                    permissionState(c, entry.location), permissionState(c, entry.camera),
                    permissionState(c, entry.microphone));
        }
        AlertDialog list = new AlertDialog.Builder(c, R.style.DarkDialogTheme)
                .setTitle(R.string.site_permissions)
                .setItems(labels, (dialog, which) -> showSitePermissionEditor(c, store,
                        entries.get(which), history, changed))
                .setNegativeButton(R.string.btn_close, null)
                .create();
        showDialog(c, list);
    }

    private static void showSitePermissionEditor(Context c, SitePermissionStore store,
                                                  SitePermissionStore.Entry entry,
                                                  HistoryStore history, Runnable changed) {
        String[] permissions = {SitePermissionStore.LOCATION, SitePermissionStore.CAMERA,
                SitePermissionStore.MICROPHONE};
        int[] names = {R.string.site_permission_location, R.string.site_permission_camera,
                R.string.site_permission_microphone};
        String[] labels = new String[4];
        for (int i = 0; i < permissions.length; i++) {
            labels[i] = c.getString(names[i]) + " · "
                    + permissionState(c, store.getDecision(entry.origin, permissions[i]));
        }
        labels[3] = c.getString(R.string.site_data_clear);
        AlertDialog editor = new AlertDialog.Builder(c, R.style.DarkDialogTheme)
                .setTitle(entry.origin)
                .setItems(labels, (dialog, which) -> {
                    if (which == 3) {
                        showDialog(c, SiteDataCleaner.createConfirmation(c, entry.origin));
                        return;
                    }
                    String[] states = {c.getString(R.string.site_permission_ask),
                            c.getString(R.string.site_permission_allow),
                            c.getString(R.string.site_permission_block)};
                    final String permission = permissions[which];
                    showChoiceDialog(c, names[which], states, selected -> {
                        store.setDecision(entry.origin, permission,
                                selected == 0 ? null : selected == 1);
                        if (changed != null) changed.run();
                        SitePermissionStore.Entry refreshed = findSite(store, entry.origin);
                        if (refreshed != null) {
                            showSitePermissionEditor(c, store, refreshed, history, changed);
                        } else {
                            showSitePermissions(c, history, changed);
                        }
                    });
                })
                .setNegativeButton(R.string.btn_close, null)
                .create();
        showDialog(c, editor);
    }

    private static SitePermissionStore.Entry findSite(SitePermissionStore store, String origin) {
        for (SitePermissionStore.Entry entry : store.list()) {
            if (entry.origin.equals(origin)) return entry;
        }
        return null;
    }

    private static String permissionState(Context c, Boolean decision) {
        if (decision == null) return c.getString(R.string.site_permission_ask);
        return c.getString(decision ? R.string.site_permission_allow : R.string.site_permission_block);
    }

    private static void choosePopupPolicy(Context c, HistoryStore history, Runnable changed) {
        String[] labels = {c.getString(R.string.popup_background), c.getString(R.string.popup_block)};
        showChoiceDialog(c, R.string.settings_popup_policy, labels, which -> {
            AppPreferences.setPopupPolicy(c, which == 1 ? "block" : "background");
            show(c, history, changed);
        });
    }

    private static void chooseTheme(Context c, HistoryStore history, Runnable changed) {
        String[] labels = {c.getString(R.string.theme_system), c.getString(R.string.theme_light), c.getString(R.string.theme_dark)};
        showChoiceDialog(c, R.string.settings_theme, labels, which -> {
            AppPreferences.setThemeMode(c, which == 0 ? "system" : which == 1 ? "light" : "dark");
            FloatingService.applyWindowOpacity();
            if (changed != null) changed.run();
        });
    }

    private static void chooseTranslateTarget(Context c, HistoryStore history, Runnable changed) {
        String[] values = {"ar", "en", "fr", "es", "de"};
        String[] labels = {c.getString(R.string.language_ar), c.getString(R.string.language_en), c.getString(R.string.language_fr), c.getString(R.string.language_es), c.getString(R.string.language_de)};
        showChoiceDialog(c, R.string.settings_translate_target, labels, which -> {
            AppPreferences.setTranslateTarget(c, values[which]); show(c, history, changed);
        });
    }

    private static void chooseWindowSize(Context c, HistoryStore history, Runnable changed) {
        String[] labels = {c.getString(R.string.window_size_small), c.getString(R.string.window_size_medium), c.getString(R.string.window_size_large)};
        showChoiceDialog(c, R.string.settings_window_size, labels, which -> {
            AppPreferences.setWindowSize(c, which); show(c, history, changed);
        });
    }

    private static void chooseWindowOpacity(Context c, HistoryStore history, Runnable changed) {
        LinearLayout box = column(c);
        TextView value = new TextView(c); value.setTextColor(c.getColor(R.color.text_primary));
        SeekBar seek = new SeekBar(c); seek.setMax(50); seek.setProgress(Math.round((AppPreferences.windowOpacity(c) - .5f) * 100));
        value.setText(Math.round(AppPreferences.windowOpacity(c) * 100) + "%");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) { value.setText((50 + progress) + "%"); }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        box.addView(value); box.addView(seek);
        new AlertDialog.Builder(c, R.style.DarkDialogTheme).setTitle(R.string.settings_window_opacity).setView(box)
                .setPositiveButton(R.string.ok, (d, w) -> { AppPreferences.setWindowOpacity(c, .5f + seek.getProgress() / 100f); FloatingService.applyWindowOpacity(); })
                .setNegativeButton(R.string.cancel, null).show();
    }

    private static void showEngineInfo(Context c, HistoryStore history, Runnable changed) {
        String provider = c.getString(R.string.engine_unknown);
        try {
            PackageInfo info = WebView.getCurrentWebViewPackage();
            if (info != null) provider = info.packageName + " · " + info.versionName;
        } catch (Exception ignored) { }
        String finalProvider = provider;
        new AlertDialog.Builder(c, R.style.DarkDialogTheme).setTitle(R.string.settings_engine).setMessage(finalProvider)
                .setPositiveButton(R.string.engine_system_settings, (d, w) -> {
                    try { c.startActivity(new android.content.Intent(Settings.ACTION_WEBVIEW_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); }
                    catch (Exception ignored) { }
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private static void showAbout(Context c) {
        String version = "1.3.6 (19)";
        try { PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0); if (p.versionName != null) version = p.versionName + " (" + p.versionCode + ")"; }
        catch (Exception ignored) { }
        new AlertDialog.Builder(c, R.style.DarkDialogTheme).setTitle(R.string.settings_about)
                .setMessage(c.getString(R.string.app_name) + "\n" + c.getString(R.string.about_version) + ": " + version)
                .setPositiveButton(R.string.ok, null).show();
    }

    private static String onOff(Context c, boolean on) {
        return on ? c.getString(R.string.setting_enabled) : c.getString(R.string.setting_disabled);
    }

    private static void showChoiceDialog(Context c, int titleRes, String[] labels, java.util.function.IntConsumer onSelected) {
        LinearLayout items = column(c);
        final AlertDialog[] dialogRef = new AlertDialog[1];
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView row = new TextView(c);
            row.setText(labels[i]);
            row.setTextColor(c.getColor(R.color.text_primary));
            row.setTextSize(15);
            row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            row.setMinHeight(dp(c, 48));
            row.setPadding(dp(c, 14), dp(c, 4), dp(c, 14), dp(c, 4));
            row.setBackgroundResource(R.drawable.bg_field);
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                if (dialogRef[0] != null) dialogRef[0].dismiss();
                if (onSelected != null) onSelected.accept(index);
            });
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.bottomMargin = dp(c, 4);
            items.addView(row, rowParams);
        }

        ScrollView scroll = new ScrollView(c);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(items, new ScrollView.LayoutParams(-1, -2));
        int screenHeightDp = Math.round(c.getResources().getDisplayMetrics().heightPixels / c.getResources().getDisplayMetrics().density);
        int maxHeightDp = Math.max(200, Math.min(640, screenHeightDp - 124));
        int contentHeightDp = Math.min(maxHeightDp, labels.length * 52 + 16);
        scroll.setLayoutParams(new ViewGroup.LayoutParams(-1, dp(c, contentHeightDp)));

        AlertDialog dialog = new AlertDialog.Builder(c, R.style.DarkDialogTheme)
                .setTitle(titleRes)
                .setView(scroll)
                .setNegativeButton(R.string.btn_close, null)
                .create();
        dialogRef[0] = dialog;
        showDialog(c, dialog);
    }

    private static void chooseLanguage(Context c, HistoryStore history, Runnable changed) {
        String[] labels = {c.getString(R.string.language_ar), c.getString(R.string.language_en)};
        showChoiceDialog(c, R.string.settings_language, labels, which -> {
                    AppPreferences.setLanguage(c, which == 1 ? "en" : "ar");
                    if (changed != null) changed.run();
                });
    }

    private static void editStartPage(Context c, HistoryStore history, Runnable changed) {
        EditText input = new EditText(c);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(AppPreferences.startPage(c));
        input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(c, R.style.DarkDialogTheme).setTitle(R.string.settings_start_page)
                .setView(padded(c, input)).setPositiveButton(R.string.ok, (d, w) -> {
                    AppPreferences.setStartPage(c, input.getText().toString());
                    if (changed != null) changed.run();
                }).setNegativeButton(R.string.cancel, null).show();
    }

    public static void manageQuickLinks(Context c, HistoryStore history, Runnable changed) {
        QuickLinksStore store = new QuickLinksStore(c);
        LinearLayout box = column(c);
        List<QuickLinksStore.Entry> entries = store.list();
        for (QuickLinksStore.Entry entry : entries) {
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundResource(R.drawable.bg_field);
            row.setPadding(dp(c, 9), dp(c, 5), dp(c, 5), dp(c, 5));
            TextView title = new TextView(c);
            title.setText(entry.title + "\n" + entry.url);
            title.setTextColor(c.getColor(R.color.text_primary));
            title.setTextSize(12);
            title.setMaxLines(2);
            row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Button remove = button(c, R.string.remove);
            remove.setOnClickListener(v -> { store.remove(entry.url); if (changed != null) changed.run(); manageQuickLinks(c, history, changed); });
            row.addView(remove);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(c, 6);
            box.addView(row, lp);
        }
        Button add = button(c, R.string.quick_link_add);
        box.addView(add);
        add.setOnClickListener(v -> addQuickLink(c, history, changed));
        ScrollView scroll = new ScrollView(c);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(c, R.style.DarkDialogTheme).setTitle(R.string.settings_quick_links)
                .setView(scroll).setNegativeButton(R.string.btn_close, null).create();
        showDialog(c, dialog);
    }

    private static void addQuickLink(Context c, HistoryStore history, Runnable changed) {
        LinearLayout box = column(c);
        EditText name = input(c, c.getString(R.string.label_name), false);
        EditText url = input(c, c.getString(R.string.label_url), true);
        box.addView(name); box.addView(url);
        new AlertDialog.Builder(c, R.style.DarkDialogTheme).setTitle(R.string.quick_link_add).setView(box)
                .setPositiveButton(R.string.ok, (d, w) -> {
                    String normalized = LinkRouter.normalizeInput(url.getText().toString());
                    if (LinkRouter.isHttpUrl(normalized) && name.length() > 0) new QuickLinksStore(c).add(name.getText().toString(), normalized);
                    if (changed != null) changed.run();
                    manageQuickLinks(c, history, changed);
                }).setNegativeButton(R.string.cancel, null).show();
    }

    public static void manageBlockRules(Context c, HistoryStore history, Runnable changed) {
        LinearLayout box = column(c);
        List<AdBlocker.Rule> rules = AdBlocker.listCustomRules();
        if (rules.isEmpty()) {
            TextView empty = new TextView(c); empty.setText(R.string.blocked_rules_empty); empty.setTextColor(c.getColor(R.color.text_muted)); box.addView(empty);
        }
        for (int i = 0; i < rules.size(); i++) {
            final int index = i;
            LinearLayout row = new LinearLayout(c); row.setGravity(Gravity.CENTER_VERTICAL); row.setBackgroundResource(R.drawable.bg_field); row.setPadding(dp(c, 8), dp(c, 4), dp(c, 4), dp(c, 4));
            TextView name = new TextView(c); name.setText(rules.get(i).toString()); name.setTextColor(c.getColor(R.color.text_primary)); row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            Button remove = button(c, R.string.remove); remove.setOnClickListener(v -> { AdBlocker.removeCustomRule(c, index); manageBlockRules(c, history, changed); }); row.addView(remove);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(c, 6); box.addView(row, lp);
        }
        Button add = button(c, R.string.add_rule); box.addView(add); add.setOnClickListener(v -> addBlockRule(c, history, changed));
        ScrollView scroll = new ScrollView(c); scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(c, R.style.DarkDialogTheme).setTitle(R.string.settings_block_rules)
                .setView(scroll).setNegativeButton(R.string.btn_close, null).create();
        showDialog(c, dialog);
    }

    private static void addBlockRule(Context c, HistoryStore history, Runnable changed) {
        LinearLayout box = column(c);
        EditText host = input(c, c.getString(R.string.label_host), false);
        EditText path = input(c, c.getString(R.string.label_path_prefix), false);
        box.addView(host); box.addView(path);
        new AlertDialog.Builder(c, R.style.DarkDialogTheme).setTitle(R.string.add_rule).setView(box)
                .setPositiveButton(R.string.ok, (d, w) -> {
                    if (!AdBlocker.addCustomRule(c, host.getText().toString(), path.getText().toString())) Toast.makeText(c, R.string.generic_error, Toast.LENGTH_SHORT).show();
                    manageBlockRules(c, history, changed);
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private static EditText input(Context c, String hint, boolean url) {
        EditText e = new EditText(c); e.setHint(hint); e.setSingleLine(true); e.setTextColor(c.getColor(R.color.text_primary)); e.setHintTextColor(c.getColor(R.color.text_muted)); e.setBackgroundResource(R.drawable.bg_field); e.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        if (url) { e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI); e.setTextDirection(View.TEXT_DIRECTION_LTR); }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = dp(c, 6); e.setLayoutParams(lp); return e;
    }
    private static LinearLayout column(Context c) { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); l.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 6)); return l; }
    private static View padded(Context c, View v) { LinearLayout l = column(c); l.addView(v); return l; }
    private static Button button(Context c, int text) { Button b = new Button(c); b.setText(text); b.setAllCaps(false); b.setTextColor(c.getColor(R.color.text_primary)); b.setBackgroundResource(R.drawable.bg_btn_secondary); b.setTextSize(12); b.setMinWidth(0); b.setMinimumWidth(0); return b; }
    private static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    private static void showDialog(Context c, AlertDialog d) {
        try {
            Window w = d.getWindow(); if (w != null && android.provider.Settings.canDrawOverlays(c)) w.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
            d.show();
            Window shown = d.getWindow();
            if (shown != null) {
                int screenWidth = c.getResources().getDisplayMetrics().widthPixels;
                int width = Math.min(dp(c, 560), screenWidth - dp(c, 24));
                shown.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            }
        } catch (Exception ignored) { }
    }
}
