package com.pally.floatinginst;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Locally persisted home-screen shortcuts. */
public final class QuickLinksStore {
    private static final String FILE = "quick_links";
    private static final String KEY = "items";
    public static final class Entry {
        public final String title;
        public final String url;
        Entry(String title, String url) { this.title = title; this.url = url; }
    }
    private final SharedPreferences prefs;
    public QuickLinksStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }
    public synchronized List<Entry> list() {
        String raw = prefs.getString(KEY, null);
        if (raw == null) {
            List<Entry> defaults = new ArrayList<>();
            defaults.add(new Entry("Google", "https://www.google.com"));
            defaults.add(new Entry("YouTube", "https://www.youtube.com"));
            defaults.add(new Entry("Wikipedia", "https://www.wikipedia.org"));
            save(defaults);
            return defaults;
        }
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String title = o.optString("title", "").trim();
                String url = o.optString("url", "").trim();
                if (!title.isEmpty() && LinkRouter.isHttpUrl(url)) out.add(new Entry(title, url));
            }
        } catch (Exception ignored) { }
        return out;
    }
    public synchronized void add(String title, String rawUrl) {
        String name = title == null ? "" : title.trim();
        String url = LinkRouter.normalizeInput(rawUrl);
        if (name.isEmpty() || !LinkRouter.isHttpUrl(url)) return;
        List<Entry> out = list();
        for (Entry e : out) if (e.url.equalsIgnoreCase(url)) return;
        out.add(new Entry(name, url));
        save(out);
    }
    public synchronized void remove(String url) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : list()) if (!e.url.equals(url)) out.add(e);
        save(out);
    }
    private void save(List<Entry> entries) {
        JSONArray arr = new JSONArray();
        for (Entry e : entries) {
            JSONObject o = new JSONObject();
            try { o.put("title", e.title); o.put("url", e.url); arr.put(o); }
            catch (Exception ignored) { }
        }
        prefs.edit().putString(KEY, arr.toString()).apply();
    }
}
