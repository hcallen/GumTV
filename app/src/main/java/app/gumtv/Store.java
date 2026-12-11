package app.gumtv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Settings, and where each video was left on this TV. */
final class Store {
    private static final int KEEP = 1000;

    private Store() {}

    static final class Watched {
        String fileId = "", token = "", product = "", title = "", thumb = "";
        long pos, duration, time;
    }

    static SharedPreferences prefs() {
        return App.get().getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    private static SharedPreferences watched() {
        return App.get().getSharedPreferences("watched", Context.MODE_PRIVATE);
    }

    static void save(Watched w) {
        try {
            watched().edit().putString(w.fileId, new JSONObject()
                    .put("token", w.token).put("product", w.product).put("title", w.title).put("thumb", w.thumb)
                    .put("pos", w.pos).put("duration", w.duration).put("time", w.time).toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    static Watched get(String fileId) {
        return read(fileId, watched().getString(fileId, null));
    }

    private static Watched read(String id, Object json) {
        if (!(json instanceof String)) return null;
        try {
            JSONObject o = new JSONObject((String) json);
            Watched w = new Watched();
            w.fileId = id;
            w.token = o.optString("token");
            w.product = o.optString("product");
            w.title = o.optString("title");
            w.thumb = o.optString("thumb");
            w.pos = o.optLong("pos");
            w.duration = o.optLong("duration");
            w.time = o.optLong("time");
            return w;
        } catch (JSONException e) {
            return null;
        }
    }

    /** Unfinished videos, newest first, one per purchase. */
    static List<Watched> continueWatching(int max) {
        List<Watched> all = new ArrayList<>();
        for (Map.Entry<String, ?> e : watched().getAll().entrySet()) {
            Watched w = read(e.getKey(), e.getValue());
            if (w != null) all.add(w);
        }
        all.sort((a, b) -> Long.compare(b.time, a.time));
        if (all.size() > KEEP) {
            SharedPreferences.Editor ed = watched().edit();
            for (Watched w : all.subList(KEEP, all.size())) ed.remove(w.fileId);
            ed.apply();
        }
        List<Watched> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Watched w : all) {
            if (out.size() >= max) break;
            if (Parse.finished(w.pos, w.duration) || w.token.isEmpty() || !seen.add(w.token)) continue;
            out.add(w);
        }
        return out;
    }

    /** Where a video was left: here or on another device, whichever is newer. */
    static long position(Video v) {
        Watched w = get(v.id);
        return w != null && w.time >= v.remoteTime ? w.pos : v.remotePosSec;
    }

    static long watchedAt(Video v) {
        Watched w = get(v.id);
        return Math.max(w == null ? 0 : w.time, v.remoteTime);
    }

    /** Purchases looked into already: 0 when they have videos, else when they were found to have none. */
    private static SharedPreferences checked() {
        return App.get().getSharedPreferences("has_videos", Context.MODE_PRIVATE);
    }

    /** Null when it isn't known, or "no" is a week old: creators add things. */
    static Boolean hasVideos(String purchaseId) {
        long none = checked().getLong(purchaseId, -1);
        if (none == 0) return true;
        return none > System.currentTimeMillis() - 7L * 24 * 3600 * 1000 ? false : null;
    }

    static void setHasVideos(String purchaseId, boolean yes) {
        checked().edit().putLong(purchaseId, yes ? 0 : System.currentTimeMillis()).apply();
    }

    /** Refresh looks again into purchases that had no videos. */
    static void recheckVideos() {
        SharedPreferences.Editor e = checked().edit();
        for (Map.Entry<String, ?> x : checked().getAll().entrySet()) if (!Long.valueOf(0).equals(x.getValue())) e.remove(x.getKey());
        e.apply();
    }

    static void signOut() {
        watched().edit().clear().apply();
        checked().edit().clear().apply();
        Gumroad.forget();
        News.forget();
        Stills.forget();
        android.webkit.CookieManager jar = android.webkit.CookieManager.getInstance();
        jar.removeAllCookies(null);
        jar.flush();
        android.webkit.WebStorage.getInstance().deleteAllData();
    }
}
