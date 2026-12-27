package com.pally.floatinginst;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Request-level ad and tracker blocker with local editable host/path-prefix rules. */
public final class AdBlocker {
    private static final String PREFS = "ad_block_rules";
    private static final String ENABLED = "enabled";
    private static final String RULES = "custom_rules";
    private static volatile boolean enabled = true;
    private static volatile SharedPreferences prefs;

    public static final class Rule {
        public final String host;
        public final String pathPrefix;
        Rule(String host, String pathPrefix) { this.host = host; this.pathPrefix = pathPrefix; }
        @Override public String toString() { return host + (pathPrefix.isEmpty() ? "" : pathPrefix); }
    }

    private static final Set<String> BLOCKED_DOMAINS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
            "googletagmanager.com", "googletagservices.com", "adservice.google.com",
            "pagead2.googlesyndication.com", "taboola.com", "outbrain.com", "criteo.com", "criteo.net",
            "adnxs.com", "adsrvr.org", "pubmatic.com", "rubiconproject.com", "openx.net", "casalemedia.com",
            "amazon-adsystem.com", "moatads.com", "scorecardresearch.com", "quantserve.com", "an.facebook.com",
            "pixel.facebook.com", "ads.yahoo.com", "advertising.com", "adroll.com", "zedo.com", "popads.net",
            "popcash.net", "propellerads.com", "mgid.com", "revcontent.com", "sharethrough.com", "bidswitch.net",
            "smartadserver.com", "yieldmo.com", "triplelift.com", "spotxchange.com", "hotjar.com", "mixpanel.com",
            "segment.io", "appsflyer.com", "adjust.com", "branch.io", "flurry.com", "unityads.unity3d.com",
            "applovin.com", "vungle.com", "chartboost.com", "ironsrc.com", "inmobi.com", "adcolony.com",
            "media.net", "teads.tv", "exoclick.com", "juicyads.com", "trafficjunky.net"
    )));

    private AdBlocker() { }

    public static synchronized void initialize(Context context) {
        if (prefs == null) {
            prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            enabled = prefs.getBoolean(ENABLED, true);
        }
    }

    public static boolean isEnabled() { SharedPreferences p = prefs; return p == null ? enabled : p.getBoolean(ENABLED, enabled); }
    public static void setEnabled(boolean value) { enabled = value; SharedPreferences p = prefs; if (p != null) p.edit().putBoolean(ENABLED, value).apply(); }
    public static boolean toggle() { setEnabled(!isEnabled()); return isEnabled(); }

    public static boolean shouldBlockUrl(String url) {
        if (!isEnabled() || url == null || url.isEmpty()) return false;
        try {
            Uri uri = Uri.parse(url);
            String host = normalizeHost(uri.getHost());
            if (host.isEmpty()) return false;
            if (matchesBuiltIn(host)) return true;
            String path = uri.getEncodedPath();
            if (path == null || path.isEmpty()) path = "/";
            for (Rule rule : listCustomRules()) {
                if (host.equals(rule.host) || host.endsWith("." + rule.host)) {
                    if (rule.pathPrefix.isEmpty() || path.startsWith(rule.pathPrefix)) return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    /** Host-only helper used for popup destinations; path rules require the full URL. */
    public static boolean shouldBlockHost(String host) {
        if (!isEnabled()) return false;
        String h = normalizeHost(host);
        if (h.isEmpty()) return false;
        if (matchesBuiltIn(h)) return true;
        for (Rule r : listCustomRules()) {
            if (r.pathPrefix.isEmpty() && (h.equals(r.host) || h.endsWith("." + r.host))) return true;
        }
        return false;
    }

    public static synchronized List<Rule> listCustomRules() {
        SharedPreferences p = prefs;
        List<Rule> out = new ArrayList<>();
        if (p == null) return out;
        try {
            JSONArray array = new JSONArray(p.getString(RULES, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                String host = normalizeHost(item.optString("host", ""));
                String path = normalizePath(item.optString("path", ""));
                if (!host.isEmpty()) out.add(new Rule(host, path));
            }
        } catch (Exception ignored) { }
        return out;
    }

    public static synchronized boolean addCustomRule(Context context, String rawHost, String rawPath) {
        initialize(context);
        String host = normalizeHost(rawHost);
        String path = normalizePath(rawPath);
        if (host.isEmpty() || host.indexOf(' ') >= 0 || host.indexOf('/') >= 0) return false;
        List<Rule> items = listCustomRules();
        for (Rule r : items) if (r.host.equals(host) && r.pathPrefix.equals(path)) return false;
        items.add(new Rule(host, path));
        saveRules(items);
        return true;
    }

    public static synchronized void removeCustomRule(Context context, int index) {
        initialize(context);
        List<Rule> items = listCustomRules();
        if (index < 0 || index >= items.size()) return;
        items.remove(index);
        saveRules(items);
    }

    private static void saveRules(List<Rule> rules) {
        SharedPreferences p = prefs;
        if (p == null) return;
        JSONArray array = new JSONArray();
        for (Rule rule : rules) {
            JSONObject item = new JSONObject();
            try { item.put("host", rule.host); item.put("path", rule.pathPrefix); array.put(item); }
            catch (Exception ignored) { }
        }
        p.edit().putString(RULES, array.toString()).apply();
    }

    private static boolean matchesBuiltIn(String host) {
        if (BLOCKED_DOMAINS.contains(host)) return true;
        int dot = host.indexOf('.');
        while (dot >= 0 && dot < host.length() - 1) {
            if (BLOCKED_DOMAINS.contains(host.substring(dot + 1))) return true;
            dot = host.indexOf('.', dot + 1);
        }
        return false;
    }

    private static String normalizeHost(String value) {
        if (value == null) return "";
        String raw = value.trim().toLowerCase(Locale.ROOT);
        if (raw.contains("://")) raw = Uri.parse(raw).getHost();
        if (raw == null) return "";
        while (raw.startsWith("*.")) raw = raw.substring(2);
        while (raw.endsWith(".")) raw = raw.substring(0, raw.length() - 1);
        return raw;
    }

    private static String normalizePath(String value) {
        if (value == null || value.trim().isEmpty() || "/".equals(value.trim())) return "";
        String path = value.trim();
        return path.startsWith("/") ? path : "/" + path;
    }
}
