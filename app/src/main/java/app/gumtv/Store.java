package app.gumtv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/** Settings, and where each video was left on this TV. */
final class Store {
    private static final int KEEP = 1000;

    private Store() {}

    static final class Watched {
        String fileId = "", token = "", product = "", title = "", thumb = "";
        long pos, duration, time;
        boolean audio;

        boolean unchanged(long position, long length) {
            return pos == position && duration == length;
        }
    }

    static SharedPreferences prefs() {
        return App.get().getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    private static SharedPreferences watched() {
        return App.get().getSharedPreferences("watched", Context.MODE_PRIVATE);
    }

    /** The file played last, until another one is: its place is saved every few seconds, without rewriting the whole history. */
    private static SharedPreferences playing() {
        return App.get().getSharedPreferences("playing", Context.MODE_PRIVATE);
    }

    // Guarded by Store.class. Entries are replaced, never mutated, after publication.
    static final class History {
        final Map<String, Watched> files = new HashMap<>();
        final List<Watched> recent = new ArrayList<>();

        History(Map<String, ?> entries) {
            for (Map.Entry<String, ?> e : entries.entrySet()) {
                Watched w = read(e.getKey(), e.getValue());
                if (w != null) files.put(w.fileId, w);
            }
            recent.addAll(files.values());
            recent.sort((a, b) -> Long.compare(b.time, a.time));
        }

        void update(Watched w) {
            Watched old = files.put(w.fileId, w);
            if (old != null) recent.remove(old);
            int i = 0;
            while (i < recent.size() && recent.get(i).time > w.time) i++;
            recent.add(i, w);
        }

        /** Whether there was anything to remove. */
        boolean trim(SharedPreferences.Editor ed) {
            boolean over = recent.size() > KEEP;
            while (recent.size() > KEEP) {
                String id = recent.remove(recent.size() - 1).fileId;
                files.remove(id);
                ed.remove(id);
            }
            return over;
        }
    }

    private static History history;

    private static History history() {
        if (history == null) {
            Map<String, Object> all = new HashMap<>(watched().getAll());
            all.putAll(playing().getAll()); // newer than the same file's place in the history
            history = new History(all);
            SharedPreferences.Editor ed = watched().edit();
            if (history.trim(ed)) ed.apply();
        }
        return history;
    }

    static synchronized void save(Watched w) {
        try {
            String json = new JSONObject()
                    .put("token", w.token).put("product", w.product).put("title", w.title).put("thumb", w.thumb)
                    .put("pos", w.pos).put("duration", w.duration).put("time", w.time).put("audio", w.audio).toString();
            history().update(w);
            SharedPreferences.Editor ed = watched().edit(), now = playing().edit();
            boolean changed = history.trim(ed);
            for (Map.Entry<String, ?> last : playing().getAll().entrySet()) {
                if (last.getKey().equals(w.fileId)) continue;
                ed.putString(last.getKey(), (String) last.getValue());
                now.remove(last.getKey());
                changed = true;
            }
            if (changed) ed.apply(); // before the other file, so a power cut can't lose the last place
            now.putString(w.fileId, json).apply();
        } catch (JSONException ignored) {
        }
    }

    static synchronized Watched get(String fileId) {
        return history().files.get(fileId);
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
            w.audio = o.optBoolean("audio");
            return w;
        } catch (JSONException e) {
            return null;
        }
    }

    /** Unfinished videos, newest first, one per purchase. */
    static synchronized List<Watched> continueWatching(int max, Filter filter) {
        return continueWatching(history().recent, max, filter);
    }

    static List<Watched> continueWatching(List<Watched> all, int max, Filter filter) {
        List<Watched> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Watched w : all) {
            if (out.size() >= max) break;
            if (!filter.shows(w.audio) || Parse.finished(w.pos, w.duration) || w.token.isEmpty() || !seen.add(w.token)) continue;
            out.add(w);
        }
        return out;
    }

    /** Where a video was left: here or on another device, whichever is newer. */
    static long position(Video v) {
        Watched w = get(v.id);
        return w != null && w.time >= v.remoteTime ? w.pos : v.remotePosSec;
    }

    static long duration(Video v) {
        return duration(v, get(v.id));
    }

    static long duration(Video v, Watched local) {
        return v.durationSec > 0 || local == null ? v.durationSec : local.duration;
    }

    static long watchedAt(Video v) {
        Watched w = get(v.id);
        return Math.max(w == null ? 0 : w.time, v.remoteTime);
    }

    /** Purchases, and updates by News.key, looked into already: the kinds in them, or when they were found to have nothing; and gone(). */
    private static SharedPreferences checked() {
        return App.get().getSharedPreferences("has_videos", Context.MODE_PRIVATE);
    }

    private static boolean kinds(long noted) {
        return noted > 0 && noted <= (Filter.BOTH.kinds | Filter.LOOKED);
    }

    /** The kinds known to be in one, with Filter.LOOKED when that's all. "Nothing" is asked again after a week: creators add things. */
    static int kinds(String id) {
        long noted = checked().getLong(id, 0); // 0.0.3 wrote 0 for "has videos", without looking for audio
        if (kinds(noted)) return (int) noted;
        return App.due(noted, System.currentTimeMillis(), 7 * News.DAY) ? 0 : Filter.LOOKED;
    }

    private static final String GONE = "gone:";

    /** Whether a purchase couldn't be opened for good (refunded, expired) within the last day. Refresh asks again. */
    static boolean gone(String id) {
        return !App.due(checked().getLong(GONE + id, 0), System.currentTimeMillis(), News.DAY);
    }

    static void noteGone(String id) {
        checked().edit().putLong(GONE + id, System.currentTimeMillis()).apply();
    }

    static synchronized void addKinds(String id, int found) {
        int before = kinds(id), now = before | found;
        if (now != before) checked().edit().putLong(id, now == Filter.LOOKED ? System.currentTimeMillis() : now).apply();
    }

    /** Versions before audio noted purchases that only have audio as having nothing: once, those are looked into again. */
    static void upgrade() {
        if (prefs().getBoolean("audio", false)) return;
        recheckVideos();
        prefs().edit().putBoolean("audio", true).apply();
    }

    /** Refresh looks again for kinds that purchases didn't have. */
    static synchronized void recheckVideos() {
        SharedPreferences.Editor e = checked().edit();
        for (Map.Entry<String, ?> x : checked().getAll().entrySet()) {
            long noted = (Long) x.getValue();
            if (!kinds(noted)) e.remove(x.getKey());
            else if (noted > Filter.LOOKED && noted != (Filter.BOTH.kinds | Filter.LOOKED)) e.putLong(x.getKey(), noted & ~Filter.LOOKED);
        }
        e.apply();
    }

    static void signOut() {
        Session.invalidate();
        ImageLoader.forget();
        synchronized (Store.class) {
            history = null;
            watched().edit().clear().apply();
            playing().edit().clear().apply();
        }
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
