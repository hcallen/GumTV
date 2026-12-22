package app.gumtv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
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
 * The newest videos and audio in the library, by the date their files were uploaded, and which of them were added to purchases
 * since they were last looked into. The first look only notes what's there.
 * Gumroad's "recently updated" order moves when files are added, but not when an update is posted, so memberships
 * are always looked into, and everything else once a week.
 */
final class News {
    static final long HOUR = 3600_000, DAY = 24 * HOUR;
    private static final long EVERY = 3 * HOUR, KEEP = 30 * DAY;
    private static final int MOST = 60; // purchases opened in one check
    private static final int DATES = 800; // videos dated in one check
    private static final int POSTS = 12; // a purchase's latest updates that are looked into for videos
    private static final int INDEX = 60; // newest files kept, of each kind
    private static final String CHECKED = "library_checked";
    private static final int OFFLINE = 3; // purchases in a row without an answer that end a check
    private static boolean checking;
    /** Who pressed Refresh during a check: it runs once more after that. */
    private static Session again;
    private static int unanswered;
    private static int datedNow;

    private News() {}

    static final class Item {
        String purchase = "", url = "", product = "", thumb = "", video = "", title = "";
        boolean isNew, audio;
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

    private static void apply(SharedPreferences.Editor changes) {
        Session.publish(changes::apply);
    }

    /** Which updates have new videos: {update's key: {video id: when it was added}}. Read again after fresh() changes. */
    private static Map<String, Map<String, Long>> links;

    private static synchronized void applyFresh(SharedPreferences.Editor changes) {
        apply(changes);
        links = null;
    }

    private static synchronized Map<String, Long> newIn(String link) {
        if (links == null) {
            links = new HashMap<>();
            for (String id : fresh().getAll().keySet()) {
                JSONObject o = json(fresh(), id);
                links.computeIfAbsent(o.optString("link"), k -> new HashMap<>()).put(id, o.optLong("time"));
            }
        }
        return links.getOrDefault(link, Collections.emptyMap());
    }

    static void forget() {
        newest().edit().clear().apply();
        dates().edit().clear().apply();
        seen().edit().clear().apply();
        applyFresh(fresh().edit().clear());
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

    /** heard: the keys include its audio, which versions before 0.1 didn't notice. */
    private static synchronized void remember(String purchase, Collection<String> keys, boolean heard) {
        Set<String> known = new HashSet<>(keys);
        JSONObject last = json(seen(), purchase);
        JSONArray before = last.optJSONArray("known");
        for (int i = 0; before != null && i < before.length(); i++) known.add(before.optString(i));
        try {
            apply(seen().edit().putString(purchase, new JSONObject().put("at", System.currentTimeMillis())
                    .put("known", new JSONArray(known)).put("audio", heard || last.optBoolean("audio")).toString()));
        } catch (JSONException ignored) {
        }
    }

    private static synchronized boolean add(Parse.Product p, String link, Content.Entry from, String token, Video v, long time) {
        if (fresh().contains(v.id) || Store.watchedAt(v) > 0) return false;
        applyFresh(fresh().edit().putString(v.id, describe(p, link, from == null ? p.url : from.url, token, v, time)));
        return true;
    }

    private static String describe(Parse.Product p, String link, String url, String token, Video v, long time) {
        try {
            return new JSONObject().put("purchase", p.id).put("link", link).put("url", url).put("product", p.title)
                    .put("thumb", Stills.of(token, v, p.thumb)).put("title", v.title).put("audio", v.audio).put("time", time).put("length", v.durationSec).toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    /** Finds out when a purchase's videos were uploaded, and those in its latest updates. Returns how many it dated. */
    private static int date(Parse.Product p, Content c, int most, Scan scan) throws IOException {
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
                Content inside = scan.read(e);
                done += date(p, k, e.url, inside, most - done);
                if (!dates().contains("in:" + k)) all = false;
            } catch (Gumroad.SignedOut out) {
                throw out;
            } catch (Http.HttpError | Gumroad.Unreadable later) {
                all = false;
            } catch (IOException later) { // no answer: the rest can wait for the next check
                all = false;
                break;
            }
        }
        if (all && dated(c)) apply(dates().edit().putLong("in:" + p.id, 0));
        return done;
    }

    private static boolean dated(Content c) {
        for (Video v : c.videos()) if (!dates().contains(v.id)) return false;
        return true;
    }

    private static int date(Parse.Product p, String link, String url, Content c, int most) throws IOException {
        Map<Video, Future<Long>> asked = new LinkedHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        int done = 0, failed = 0;
        boolean listed = false;
        SharedPreferences.Editor times = dates().edit(), index = newest().edit(); // each saved once: saving rewrites the file
        try {
            for (Video v : c.videos()) {
                if (newest().contains(v.id) && !json(newest(), v.id).has("length")) { // kept by an older version
                    index.putString(v.id, describe(p, link, url, c.token, v, dates().getLong(v.id, 0)));
                    listed = true;
                }
                if (dates().contains(v.id) || asked.size() >= most) continue;
                String file;
                try {
                    file = Gumroad.file(c, v);
                } catch (Gumroad.SignedOut out) {
                    throw out;
                } catch (IOException later) { // asked again at the next check
                    if (++failed == 3) break; // it's the purchase, not the video
                    continue;
                }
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
                if (!Session.current().valid()) return done;
                times.putLong(v.id, at);
                done++;
                if (at == 0) continue;
                index.putString(v.id, describe(p, link, url, c.token, v, at));
                listed = true;
            }
        } finally {
            pool.shutdownNow();
            if (done > 0) apply(times);
            if (listed) apply(index);
        }
        if (!link.isEmpty() && dated(c)) apply(dates().edit().putLong("in:" + link, 0));
        return done;
    }

    /** Compares a purchase with what was in it last time. Returns how many videos are new. Call off the main thread. */
    static int look(Parse.Product p, Content c, Scan scan) throws Gumroad.SignedOut {
        if (p.id.isEmpty()) return 0;
        int found = 0, kinds = 0;
        Map<String, Content.Entry> now = keys(c.entries);
        JSONObject last = json(seen(), p.id);
        JSONArray before = last.optJSONArray("known");
        if (before != null) {
            Set<String> added = Scan.additions(now, before);
            long time = System.currentTimeMillis();
            for (String k : added) {
                Content.Entry e = now.get(k);
                if (e.type == Content.VIDEO) {
                    if (e.video.audio && !last.optBoolean("audio")) continue; // it was there all along
                    if (Session.current().valid() && add(p, "", null, c.token, e.video, time++)) {
                        found++;
                        kinds |= Filter.kind(e.video.audio);
                    }
                    continue;
                }
                try {
                    Content inside = scan.read(e);
                    for (Video v : inside.videos())
                        if (Session.current().valid() && add(p, k, e, inside.token, v, time++)) {
                            found++;
                            kinds |= Filter.kind(v.audio);
                        }
                } catch (Gumroad.SignedOut out) {
                    throw out;
                } catch (IOException later) {
                    now.remove(k); // still unknown, so the next look tries it again
                }
            }
        }
        if (!Session.current().valid()) return 0;
        remember(p.id, now.keySet(), true);
        int added = kinds;
        if (added != 0) Session.publish(() -> Store.addKinds(p.id, added));
        return found;
    }

    /** Looks for new videos when the last check is a few hours old, or now. Returns how many it found or dated. */
    static int check(boolean now) throws IOException {
        synchronized (News.class) {
            if (checking) {
                if (now) again = Session.current();
                return 0;
            }
            if (!now && !App.due(Store.prefs().getLong(CHECKED, 0), System.currentTimeMillis(), EVERY)) return 0;
            checking = true;
            again = null;
        }
        int found = 0;
        try {
            found = scan(now);
        } catch (IOException e) {
            if (!askedAgain()) throw e;
        } finally {
            synchronized (News.class) {
                checking = false;
            }
        }
        return askedAgain() ? found + check(true) : found;
    }

    private static synchronized boolean askedAgain() {
        return again == Session.current();
    }

    private static int scan(boolean now) throws IOException {
        long start = System.currentTimeMillis();
        datedNow = unanswered = 0;
        int found = 0, opened = 0;
        boolean recent = true, complete = true;
        Set<String> library = new HashSet<>();
        // All pages before anything is opened, which takes long enough for purchases to move between them.
        List<Parse.Library> all = new ArrayList<>();
        for (int n = 1, pages = 1; n <= pages; n++) {
            Parse.Library lib = Gumroad.library(n, "recently_updated", "");
            all.add(lib);
            complete &= Scan.complete(lib, n);
            for (Parse.Product p : lib.products) complete &= library.add(p.id); // one seen twice: they moved, so another was missed
            pages = Math.min(lib.pages, Scan.PAGES);
        }
        List<Parse.Product> rest = new ArrayList<>();
        for (Parse.Library lib : all) {
            int here = 0;
            for (Parse.Product p : lib.products) {
                if (Store.gone(p.id)) continue;
                if (!recent && !p.membership) {
                    rest.add(p);
                    continue;
                }
                if (dates().contains("in:" + p.id) && !App.due(lookedAt(p.id), start, now ? 10_000 : EVERY)) continue;
                if (!Session.current().valid() || opened++ >= MOST) continue;
                here += open(p);
            }
            found += here;
            if (here == 0) recent = false; // nothing new among these, so the older ones haven't changed either
        }
        Map<String, Long> times = Scan.oldestFirst(rest, News::lookedAt);
        for (Parse.Product p : rest) {
            if (!Session.current().valid() || opened >= MOST) break;
            if (!App.due(times.get(p.id), start, 7 * DAY)) continue;
            opened++;
            found += open(p);
        }
        if (!Session.current().valid()) return 0;
        for (SharedPreferences data : new SharedPreferences[]{fresh(), newest()}) {
            Map<String, ?> snapshot = data.getAll();
            Set<String> removed = Scan.removed(complete, library, snapshot);
            if (data == newest()) {
                List<String> ids = new ArrayList<>(snapshot.keySet());
                ids.removeAll(removed);
                SharedPreferences uploads = dates();
                ids.sort((a, b) -> Long.compare(uploads.getLong(b, 0), uploads.getLong(a, 0)));
                Set<String> albums = new HashSet<>();
                int songs = 0, films = 0;
                for (String id : ids) {
                    Item i = item(id, json(data, id), false);
                    if ((i.audio ? songs : films) >= INDEX || !first(i, albums)) removed.add(id);
                    else if (i.audio) songs++;
                    else films++;
                }
            }
            if (!removed.isEmpty()) {
                SharedPreferences.Editor edit = data.edit();
                for (String id : removed) edit.remove(id);
                if (data == fresh()) applyFresh(edit);
                else apply(edit);
                found += removed.size(); // A removal alone must also refresh the visible rows.
            }
        }
        apply(Store.prefs().edit().putLong(CHECKED, start));
        return found + datedNow;
    }

    private static int open(Parse.Product p) throws IOException {
        int found = 0;
        try {
            Content c = Gumroad.fetch(p.url, p.title);
            unanswered = 0;
            Scan scan = new Scan(Gumroad::fetch);
            found = look(p, c, scan);
            if (datedNow < DATES) datedNow += date(p, c, DATES - datedNow, scan);
        } catch (Gumroad.SignedOut out) {
            throw out;
        } catch (IOException e) {
            boolean answered = e instanceof Http.HttpError || e instanceof Gumroad.Unavailable || e instanceof Gumroad.Unreadable;
            unanswered = answered ? 0 : unanswered + 1;
            if (unanswered == OFFLINE) throw e;
            if (Scan.permanent(e)) { // don't ask again straight away
                Session.publish(() -> Store.noteGone(p.id));
                if (json(seen(), p.id).has("known")) remember(p.id, new ArrayList<>(), false);
            }
        }
        return found;
    }

    private static boolean current(String id, JSONObject o) {
        return current(id, o.optLong("time"));
    }

    private static boolean current(String id, long time) {
        return System.currentTimeMillis() - time < KEEP && Store.get(id) == null;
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
        if (e.type == Content.LINK) {
            for (Map.Entry<String, Long> v : newIn(key(e.url)).entrySet()) if (current(v.getKey(), v.getValue())) return true;
            return false;
        }
        for (Video v : Content.videos(e.inside)) if (isNew(v)) return true;
        return false;
    }

    /** The newest videos that aren't finished. One that was just added counts as new from then, however old its file is. */
    static List<Item> list(int max, Filter filter) {
        Map<String, Item> all = new LinkedHashMap<>();
        for (String id : newest().getAll().keySet()) all.put(id, item(id, json(newest(), id), false));
        SharedPreferences.Editor old = null;
        for (String id : fresh().getAll().keySet()) {
            JSONObject o = json(fresh(), id);
            if (!current(id, o)) {
                old = (old == null ? fresh().edit() : old).remove(id);
                continue;
            }
            Item i = item(id, o, true);
            i.date = dates().getLong(id, 0);
            i.time = Math.max(i.time, i.date);
            all.put(id, i);
        }
        if (old != null) applyFresh(old);
        List<Item> out = new ArrayList<>();
        for (Item i : all.values()) {
            Store.Watched w = Store.get(i.video);
            if (filter.shows(i.audio) && (w == null || !Parse.finished(w.pos, w.duration))) out.add(i);
        }
        out.sort((a, b) -> Long.compare(b.time, a.time));
        Set<String> albums = new HashSet<>();
        out.removeIf(i -> !first(i, albums));
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }

    /** A purchase's audio takes one place among the newest, or an album would fill the row. */
    private static boolean first(Item i, Set<String> albums) {
        return !i.audio || albums.add(i.purchase);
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
        i.audio = o.optBoolean("audio");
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
