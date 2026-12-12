package app.gumtv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * The newest videos in the library, by the date their files were uploaded, and which of them were added to purchases
 * since they were last looked into. The first look only notes what's there.
 * Gumroad's "recently updated" order moves when files are added, but not when an update is posted, so memberships
 * are always looked into, and everything else once a week.
 */
final class News {
    private static final long HOUR = 3600_000, DAY = 24 * HOUR;
    private static final long EVERY = 3 * HOUR, KEEP = 30 * DAY;
    private static final int MOST = 60; // purchases opened in one check
    private static final int DATES = 800; // videos dated in one check
    private static final int POSTS = 12; // a purchase's latest updates that are looked into for videos
    private static final int INDEX = 60; // newest videos kept
    private static final String CHECKED = "library_checked";
    private static boolean checking;
    private static int datedNow;
    private static volatile int account;

    private News() {}

    static final class Item {
        String purchase = "", url = "", product = "", thumb = "", video = "", title = "";
        boolean isNew;
        /** When it was uploaded, or 0; and what it's sorted by. */
        long date, time;
        long length;
    }

    /** What's been seen in each purchase: {at, known: [video ids and update paths]}. */
    private static SharedPreferences seen() {
        return App.get().getSharedPreferences("seen", Context.MODE_PRIVATE);
    }

    /** New videos by id. */
    private static SharedPreferences fresh() {
        return App.get().getSharedPreferences("fresh", Context.MODE_PRIVATE);
    }

    /** The newest videos by id, as in fresh(), with their date. */
    private static SharedPreferences newest() {
        return App.get().getSharedPreferences("newest", Context.MODE_PRIVATE);
    }

    /** Upload dates by video id; and "in:" + a purchase's id or update's path once everything in it has been dated. */
    private static SharedPreferences dates() {
        return App.get().getSharedPreferences("dates", Context.MODE_PRIVATE);
    }

    static void forget() {
        account++;
        newest().edit().clear().apply();
        dates().edit().clear().apply();
        seen().edit().clear().apply();
        fresh().edit().clear().apply();
        Store.prefs().edit().remove(CHECKED).apply();
    }

    /** An update's address without its host and query, which can change. */
    static String key(String url) {
        return url.replaceFirst("^https?://[^/]+", "").replaceFirst("[?#].*$", "");
    }

    /** What's in a purchase, as keys to remember. */
    static Map<String, Content.Entry> keys(List<Content.Entry> entries) {
        Map<String, Content.Entry> out = new LinkedHashMap<>();
        for (Content.Entry e : entries) {
            if (e.type == Content.VIDEO) out.put(e.video.id, e);
            else if (e.type == Content.LINK) out.put(key(e.url), e);
            else out.putAll(keys(e.inside));
        }
        return out;
    }

    private static JSONObject json(SharedPreferences p, String key) {
        try {
            return new JSONObject(p.getString(key, "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static long lookedAt(String purchase) {
        return json(seen(), purchase).optLong("at");
    }

    private static synchronized void remember(String purchase, Collection<String> keys) {
        Set<String> known = new HashSet<>(keys);
        JSONArray before = json(seen(), purchase).optJSONArray("known");
        for (int i = 0; before != null && i < before.length(); i++) known.add(before.optString(i));
        try {
            seen().edit().putString(purchase, new JSONObject().put("at", System.currentTimeMillis())
                    .put("known", new JSONArray(known)).toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    private static synchronized boolean add(Parse.Product p, String link, Content.Entry from, String token, Video v, long time) {
        if (fresh().contains(v.id) || Store.watchedAt(v) > 0) return false;
        fresh().edit().putString(v.id, describe(p, link, from == null ? p.url : from.url, token, v, time)).apply();
        return true;
    }

    private static String describe(Parse.Product p, String link, String url, String token, Video v, long time) {
        try {
            return new JSONObject().put("purchase", p.id).put("link", link).put("url", url).put("product", p.title)
                    .put("thumb", Stills.of(token, v)).put("title", v.title).put("time", time).put("length", v.durationSec).toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    /** Finds out when a purchase's videos were uploaded, and those in its latest updates. Returns how many it dated. */
    private static int date(Parse.Product p, Content c, int most) throws IOException {
        int done = date(p, "", p.url, c, most);
        List<Content.Entry> posts = new ArrayList<>();
        for (Content.Entry e : c.entries) if (e.type == Content.LINK && e.time > 0) posts.add(e);
        posts.sort((a, b) -> Long.compare(b.time, a.time));
        boolean all = true;
        for (Content.Entry e : posts.subList(0, Math.min(POSTS, posts.size()))) {
            String k = key(e.url);
            if (dates().contains("in:" + k)) continue;
            if (done >= most) {
                all = false;
                break;
            }
            try {
                Content inside = Gumroad.content(e.url, e.title);
                done += date(p, k, e.url, inside, most - done);
            } catch (Gumroad.Unavailable | Http.HttpError none) {
                dates().edit().putLong("in:" + k, 0).apply();
            }
        }
        if (all && dated(c)) dates().edit().putLong("in:" + p.id, 0).apply();
        return done;
    }

    private static boolean dated(Content c) {
        for (Video v : c.videos()) if (!dates().contains(v.id)) return false;
        return true;
    }

    private static int date(Parse.Product p, String link, String url, Content c, int most) throws IOException {
        int who = account;
        Map<Video, Future<Long>> asked = new LinkedHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        int done = 0;
        try {
            for (Video v : c.videos()) {
                if (newest().contains(v.id) && !json(newest(), v.id).has("length")) // kept by an older version
                    newest().edit().putString(v.id, describe(p, link, url, c.token, v, dates().getLong(v.id, 0))).apply();
                if (dates().contains(v.id) || asked.size() >= most) continue;
                String file = Gumroad.file(c.token, v.id);
                asked.put(v, pool.submit(() -> file.isEmpty() ? 0L : Http.uploaded(file)));
            }
            for (Map.Entry<Video, Future<Long>> e : asked.entrySet()) {
                Video v = e.getKey();
                long at;
                try {
                    at = e.getValue().get();
                } catch (ExecutionException later) { // asked again at the next check
                    continue;
                } catch (InterruptedException stop) {
                    throw new IOException(stop);
                }
                if (who != account) return done;
                dates().edit().putLong(v.id, at).apply();
                if (at > 0) newest().edit().putString(v.id, describe(p, link, url, c.token, v, at)).apply();
                done++;
            }
        } finally {
            pool.shutdownNow();
        }
        if (!link.isEmpty() && dated(c)) dates().edit().putLong("in:" + link, 0).apply();
        return done;
    }

    /** Compares a purchase with what was in it last time. Returns how many videos are new. Call off the main thread. */
    static int look(Parse.Product p, Content c) throws Gumroad.SignedOut {
        if (p.id.isEmpty()) return 0;
        int who = account, found = 0, opened = 0;
        Map<String, Content.Entry> now = keys(c.entries);
        JSONArray before = json(seen(), p.id).optJSONArray("known");
        if (before != null) {
            Set<String> added = new java.util.LinkedHashSet<>(now.keySet());
            for (int i = 0; i < before.length(); i++) added.remove(before.optString(i));
            long time = System.currentTimeMillis();
            for (String k : added) {
                Content.Entry e = now.get(k);
                if (e.type == Content.VIDEO) {
                    if (who == account && add(p, "", null, c.token, e.video, time++)) found++;
                    continue;
                }
                if (++opened > 10) break;
                try {
                    Content inside = Gumroad.content(e.url, e.title);
                    for (Video v : inside.videos())
                        if (who == account && add(p, k, e, inside.token, v, time++)) found++;
                } catch (Gumroad.SignedOut out) {
                    throw out;
                } catch (Gumroad.Unavailable ignored) { // an update without files
                } catch (IOException later) {
                    now.remove(k); // still unknown, so the next look tries it again
                }
            }
        }
        if (who != account) return 0;
        remember(p.id, now.keySet());
        if (found > 0) Store.setHasVideos(p.id, true);
        return found;
    }

    /** Looks for new videos when the last check is a few hours old, or now. Returns how many it found or dated. */
    static int check(boolean now) throws IOException {
        long start = System.currentTimeMillis();
        synchronized (News.class) {
            if (checking || !now && start - Store.prefs().getLong(CHECKED, 0) < EVERY) return 0;
            checking = true;
            datedNow = 0;
        }
        try {
            int who = account, found = 0, opened = 0, pages = 1;
            boolean recent = true;
            Set<String> library = new HashSet<>();
            List<Parse.Product> rest = new ArrayList<>();
            for (int n = 1; n <= pages; n++) {
                Parse.Library lib = Gumroad.library(n, "recently_updated", "");
                pages = Math.min(lib.pages, 60);
                int here = 0;
                for (Parse.Product p : lib.products) {
                    library.add(p.id);
                    if (!recent && !p.membership) {
                        rest.add(p);
                        continue;
                    }
                    if (dates().contains("in:" + p.id) && start - lookedAt(p.id) < (now ? 10_000 : EVERY)) continue;
                    if (who != account || opened++ >= MOST) continue;
                    here += open(p);
                }
                found += here;
                if (here == 0) recent = false; // nothing new among these, so the older ones haven't changed either
            }
            rest.sort((a, b) -> Long.compare(lookedAt(a.id), lookedAt(b.id)));
            for (Parse.Product p : rest) {
                if (who != account || opened >= MOST || start - lookedAt(p.id) < 7 * DAY) break;
                opened++;
                found += open(p);
            }
            if (who != account) return 0;
            for (SharedPreferences s : new SharedPreferences[]{fresh(), newest()}) // refunded or archived since
                for (String id : s.getAll().keySet())
                    if (!library.contains(json(s, id).optString("purchase"))) s.edit().remove(id).apply();
            List<String> ids = new ArrayList<>(newest().getAll().keySet());
            ids.sort((a, b) -> Long.compare(dates().getLong(b, 0), dates().getLong(a, 0)));
            for (String id : ids.subList(Math.min(INDEX, ids.size()), ids.size())) newest().edit().remove(id).apply();
            Store.prefs().edit().putLong(CHECKED, start).apply();
            return found + datedNow;
        } finally {
            synchronized (News.class) {
                checking = false;
            }
        }
    }

    private static int open(Parse.Product p) throws IOException {
        try {
            Content c = Gumroad.content(p.url, p.title);
            int found = look(p, c);
            if (datedNow < DATES) datedNow += date(p, c, DATES - datedNow);
            return found;
        } catch (Gumroad.Unavailable e) {
            if (json(seen(), p.id).has("known")) remember(p.id, new ArrayList<>()); // don't ask again straight away
            return 0;
        } catch (Http.HttpError e) {
            return 0;
        }
    }

    private static boolean current(String id, JSONObject o) {
        return System.currentTimeMillis() - o.optLong("time") < KEEP && Store.get(id) == null;
    }

    /** When a video was uploaded, or 0 when that isn't known. */
    static long uploaded(String videoId) {
        return dates().getLong(videoId, 0);
    }

    /** New until it's been played, or for a month. */
    static boolean isNew(Video v) {
        return fresh().contains(v.id) && current(v.id, json(fresh(), v.id)) && Store.watchedAt(v) == 0;
    }

    static boolean isNew(Content.Entry e) {
        if (e.type == Content.VIDEO) return isNew(e.video);
        if (e.type == Content.LINK) return any("link", key(e.url));
        for (Video v : Content.videos(e.inside)) if (isNew(v)) return true;
        return false;
    }

    private static boolean any(String field, String value) {
        for (String id : fresh().getAll().keySet()) {
            JSONObject o = json(fresh(), id);
            if (value.equals(o.optString(field)) && current(id, o)) return true;
        }
        return false;
    }

    /** The newest videos that aren't finished. One that was just added counts as new from then, however old its file is. */
    static List<Item> list(int max) {
        Map<String, Item> all = new LinkedHashMap<>();
        for (String id : newest().getAll().keySet()) all.put(id, item(id, json(newest(), id), false));
        for (String id : fresh().getAll().keySet()) {
            JSONObject o = json(fresh(), id);
            if (!current(id, o)) {
                fresh().edit().remove(id).apply();
                continue;
            }
            Item i = item(id, o, true);
            i.date = dates().getLong(id, 0);
            i.time = Math.max(i.time, i.date);
            all.put(id, i);
        }
        List<Item> out = new ArrayList<>();
        for (Item i : all.values()) {
            Store.Watched w = Store.get(i.video);
            if (w == null || !Parse.finished(w.pos, w.duration)) out.add(i);
        }
        out.sort((a, b) -> Long.compare(b.time, a.time));
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    private static Item item(String id, JSONObject o, boolean isNew) {
        Item i = new Item();
        i.video = id;
        i.isNew = isNew;
        i.time = i.date = o.optLong("time");
        i.purchase = o.optString("purchase");
        i.url = o.optString("url");
        i.product = o.optString("product");
        i.thumb = o.optString("thumb");
        i.title = o.optString("title");
        i.length = o.optLong("length");
        return i;
    }

    /** Purchases with something new in them. */
    static Set<String> purchases() {
        Set<String> out = new HashSet<>();
        for (String id : fresh().getAll().keySet()) {
            JSONObject o = json(fresh(), id);
            if (current(id, o)) out.add(o.optString("purchase"));
        }
        return out;
    }
}
