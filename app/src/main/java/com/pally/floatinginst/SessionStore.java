package com.pally.floatinginst;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Persists open windows (position, size) and their tabs (URL, title, active index)
 * in SharedPreferences so the user can resume their last session after process death.
 * Manually closing all windows clears the saved session.
 */
public final class SessionStore {

    private static final String PREF_NAME = "session_state";
    private static final String KEY_WINDOWS = "windows";

    public static final class SavedTab {
        public final String url;
        public final String title;

        public SavedTab(String url, String title) {
            this.url = url;
            this.title = title;
        }
    }

    public static final class SavedWindow {
        public final int x;
        public final int y;
        public final int width;
        public final int height;
        public final int activeTabIndex;
        public final List<SavedTab> tabs;

        public SavedWindow(int x, int y, int width, int height,
                           int activeTabIndex, List<SavedTab> tabs) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.activeTabIndex = activeTabIndex;
            this.tabs = tabs;
        }
    }

    private final SharedPreferences prefs;

    public SessionStore(Context context) {
        this.prefs = context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public synchronized void save(List<SavedWindow> windows) {
        if (windows == null || windows.isEmpty()) {
            clear();
            return;
        }
        JSONArray arr = new JSONArray();
        for (SavedWindow w : windows) {
            if (w.tabs == null || w.tabs.isEmpty()) continue;
            try {
                JSONObject wObj = new JSONObject();
                wObj.put("x", w.x);
                wObj.put("y", w.y);
                wObj.put("w", w.width);
                wObj.put("h", w.height);
                wObj.put("active", w.activeTabIndex);
                JSONArray tArr = new JSONArray();
                for (SavedTab t : w.tabs) {
                    JSONObject tObj = new JSONObject();
                    tObj.put("url", t.url != null ? t.url : "https://www.google.com");
                    tObj.put("title", t.title != null ? t.title : "");
                    tArr.put(tObj);
                }
                wObj.put("tabs", tArr);
                arr.put(wObj);
            } catch (Exception ignored) {
            }
        }
        if (arr.length() == 0) {
            clear();
        } else {
            prefs.edit().putString(KEY_WINDOWS, arr.toString()).apply();
        }
    }

    public synchronized List<SavedWindow> load() {
        List<SavedWindow> result = new ArrayList<>();
        String raw = prefs.getString(KEY_WINDOWS, null);
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject wObj = arr.optJSONObject(i);
                if (wObj == null) continue;
                JSONArray tArr = wObj.optJSONArray("tabs");
                if (tArr == null || tArr.length() == 0) continue;
                List<SavedTab> tabs = new ArrayList<>();
                for (int j = 0; j < tArr.length(); j++) {
                    JSONObject tObj = tArr.optJSONObject(j);
                    if (tObj == null) continue;
                    String url = tObj.optString("url", "https://www.google.com");
                    String title = tObj.optString("title", "");
                    tabs.add(new SavedTab(url, title));
                }
                if (!tabs.isEmpty()) {
                    int active = Math.max(0, Math.min(wObj.optInt("active", 0), tabs.size() - 1));
                    result.add(new SavedWindow(
                            wObj.optInt("x", 0),
                            wObj.optInt("y", 0),
                            wObj.optInt("w", 540),
                            wObj.optInt("h", 834),
                            active,
                            tabs
                    ));
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    public synchronized boolean hasSavedSession() {
        return !load().isEmpty();
    }

    public synchronized void clear() {
        prefs.edit().remove(KEY_WINDOWS).apply();
    }
}
