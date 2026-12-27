package com.pally.floatinginst;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Local device-only browsing history (newest first, deduplicated by URL, max 200, http/https only).
 */
public final class HistoryStore {

    public static final int MAX_ITEMS = 200;
    private static final String PREF_NAME = "history";
    private static final String KEY_ITEMS = "items";

    public static final class Entry {
        public final String url;
        public final String title;
        public final long timestamp;

        public Entry(String url, String title, long timestamp) {
            this.url = url;
            this.title = title;
            this.timestamp = timestamp;
        }
    }

    private final SharedPreferences prefs;

    public HistoryStore(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public synchronized void add(String url, String title) {
        if (!LinkRouter.isHttpUrl(url)) {
            return;
        }
        String cleanUrl = url.trim();
        String cleanTitle = (title != null && !title.trim().isEmpty()) ? title.trim() : cleanUrl;

        List<Entry> items = list();
        List<Entry> updated = new ArrayList<>(Math.min(items.size() + 1, MAX_ITEMS));
        updated.add(new Entry(cleanUrl, cleanTitle, System.currentTimeMillis()));

        for (Entry e : items) {
            if (updated.size() >= MAX_ITEMS) break;
            if (!cleanUrl.equals(e.url)) {
                updated.add(e);
            }
        }
        save(updated);
    }

    public synchronized List<Entry> list() {
        List<Entry> out = new ArrayList<>();
        String raw = prefs.getString(KEY_ITEMS, null);
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.optJSONObject(i);
                if (obj == null) continue;
                String url = obj.optString("url", "");
                if (!LinkRouter.isHttpUrl(url)) continue;
                String title = obj.optString("title", url);
                long ts = obj.optLong("ts", 0L);
                out.add(new Entry(url, title, ts));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static List<Entry> filter(List<Entry> entries, String query) {
        List<Entry> matches = new ArrayList<>();
        if (entries == null || entries.isEmpty()) return matches;
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        for (Entry entry : entries) {
            if (entry == null) continue;
            if (needle.isEmpty()
                    || (entry.title != null && entry.title.toLowerCase(Locale.ROOT).contains(needle))
                    || (entry.url != null && entry.url.toLowerCase(Locale.ROOT).contains(needle))) {
                matches.add(entry);
            }
        }
        return matches;
    }

    public synchronized void clear() {
        prefs.edit().remove(KEY_ITEMS).apply();
    }

    private void save(List<Entry> entries) {
        JSONArray arr = new JSONArray();
        for (Entry e : entries) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("url", e.url);
                obj.put("title", e.title);
                obj.put("ts", e.timestamp);
                arr.put(obj);
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString(KEY_ITEMS, arr.toString()).apply();
    }
}
