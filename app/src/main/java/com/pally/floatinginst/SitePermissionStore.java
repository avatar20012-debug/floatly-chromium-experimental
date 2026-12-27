package com.pally.floatinginst;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Device-local, origin-scoped website permission decisions. Missing decisions mean Ask. */
public final class SitePermissionStore {
    public static final String LOCATION = "location";
    public static final String CAMERA = "camera";
    public static final String MICROPHONE = "microphone";

    private static final String PREFS = "site_permissions";
    private static final String KEY = "origins";
    private final SharedPreferences prefs;

    public static final class Entry {
        public final String origin;
        public final Boolean location;
        public final Boolean camera;
        public final Boolean microphone;

        Entry(String origin, Boolean location, Boolean camera, Boolean microphone) {
            this.origin = origin;
            this.location = location;
            this.camera = camera;
            this.microphone = microphone;
        }
    }

    public SitePermissionStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized Boolean getDecision(String rawOrigin, String permission) {
        String origin = normalizeOrigin(rawOrigin);
        if (origin == null || !isKnownPermission(permission)) return null;
        JSONObject site = loadOrigins().optJSONObject(origin);
        if (site == null || !site.has(permission)) return null;
        return site.optBoolean(permission, false);
    }

    /** A null decision resets the site permission to Ask. */
    public synchronized void setDecision(String rawOrigin, String permission, Boolean decision) {
        String origin = normalizeOrigin(rawOrigin);
        if (origin == null || !isKnownPermission(permission)) return;
        JSONObject origins = loadOrigins();
        JSONObject site = origins.optJSONObject(origin);
        if (site == null) site = new JSONObject();
        try {
            if (decision == null) site.remove(permission);
            else site.put(permission, decision);
            if (site.length() == 0) origins.remove(origin);
            else origins.put(origin, site);
            save(origins);
        } catch (Exception ignored) { }
    }

    public synchronized List<Entry> list() {
        List<Entry> entries = new ArrayList<>();
        JSONObject origins = loadOrigins();
        Iterator<String> keys = origins.keys();
        while (keys.hasNext()) {
            String origin = keys.next();
            JSONObject site = origins.optJSONObject(origin);
            if (site == null) continue;
            Boolean location = site.has(LOCATION) ? site.optBoolean(LOCATION, false) : null;
            Boolean camera = site.has(CAMERA) ? site.optBoolean(CAMERA, false) : null;
            Boolean microphone = site.has(MICROPHONE) ? site.optBoolean(MICROPHONE, false) : null;
            entries.add(new Entry(origin, location, camera, microphone));
        }
        Collections.sort(entries, (a, b) -> a.origin.compareToIgnoreCase(b.origin));
        return entries;
    }

    public synchronized void clearOrigin(String rawOrigin) {
        String origin = normalizeOrigin(rawOrigin);
        if (origin == null) return;
        JSONObject origins = loadOrigins();
        origins.remove(origin);
        save(origins);
    }

    public synchronized void clearAll() {
        prefs.edit().remove(KEY).apply();
    }

    private JSONObject loadOrigins() {
        try {
            String raw = prefs.getString(KEY, "{}");
            return new JSONObject(raw == null || raw.isEmpty() ? "{}" : raw);
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    private void save(JSONObject origins) {
        if (origins.length() == 0) prefs.edit().remove(KEY).apply();
        else prefs.edit().putString(KEY, origins.toString()).apply();
    }

    private static boolean isKnownPermission(String permission) {
        return LOCATION.equals(permission) || CAMERA.equals(permission) || MICROPHONE.equals(permission);
    }

    /** Normalize a URL or WebView origin to a scheme/host/port-only origin key. */
    public static String normalizeOrigin(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            URI uri = new URI(raw.trim());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) return null;
            scheme = scheme.toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) return null;
            host = host.toLowerCase(Locale.ROOT);
            if (host.indexOf(':') >= 0 && !host.startsWith("[")) host = "[" + host + "]";
            int port = uri.getPort();
            if (("http".equals(scheme) && port == 80)
                    || ("https".equals(scheme) && port == 443)) port = -1;
            return scheme + "://" + host + (port < 0 ? "" : ":" + port);
        } catch (Exception ignored) {
            return null;
        }
    }
}
