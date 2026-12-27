package com.pally.floatinginst;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Device-local bookmarks. */
public final class BookmarkStore {
    private static final String FILE = "bookmarks";
    private static final String KEY = "items";

    public static final class Entry {
        public final String url;
        public final String title;
        public final long addedAt;
        public Entry(String url, String title, long addedAt) {
            this.url = url; this.title = title; this.addedAt = addedAt;
        }
    }

    private final SharedPreferences prefs;
    public BookmarkStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public synchronized List<Entry> list() {
        List<Entry> out = new ArrayList<>();
        String raw = prefs.getString(KEY, "");
        if (raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String url = o.optString("url", "");
                if (!LinkRouter.isHttpUrl(url)) continue;
                out.add(new Entry(url, o.optString("title", url), o.optLong("time", 0L)));
            }
        } catch (Exception ignored) { }
        return out;
    }

    public synchronized void add(String url, String title) {
        if (!LinkRouter.isHttpUrl(url)) return;
        List<Entry> out = new ArrayList<>();
        out.add(new Entry(url.trim(), title == null || title.trim().isEmpty() ? url.trim() : title.trim(), System.currentTimeMillis()));
        for (Entry e : list()) {
            if (!e.url.equals(url.trim()) && out.size() < 300) out.add(e);
        }
        save(out);
    }

    public synchronized void remove(String url) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : list()) if (!e.url.equals(url)) out.add(e);
        save(out);
    }

    public synchronized void clear() { prefs.edit().remove(KEY).apply(); }

    private void save(List<Entry> entries) {
        JSONArray arr = new JSONArray();
        for (Entry e : entries) {
            JSONObject o = new JSONObject();
            try { o.put("url", e.url); o.put("title", e.title); o.put("time", e.addedAt); arr.put(o); }
            catch (Exception ignored) { }
        }
        prefs.edit().putString(KEY, arr.toString()).apply();
    }
}
