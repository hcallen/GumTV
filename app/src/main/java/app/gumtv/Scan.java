package app.gumtv;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ObjIntConsumer;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;

import org.json.JSONArray;

/** Limits for one scan. Never infer absence from an incomplete search. */
final class Scan {
    static final int PAGES = 60;
    private static final int LINKS = 10;

    interface Fetch {
        Content get(String url, String title) throws java.io.IOException;
    }

    // One purchase only. Its filter, new labels and upload dates can need the same post.
    private final Fetch fetch;
    private final Map<String, Content> opened = new HashMap<>();

    Scan(Fetch fetch) {
        this.fetch = fetch;
    }

    /** What's in an update. One that's gone, or that never had files, reads as empty. */
    Content read(Content.Entry link) throws java.io.IOException {
        Content result = opened.get(link.url);
        if (result == null) {
            try {
                result = fetch.get(link.url, link.title);
            } catch (java.io.IOException e) {
                if (!permanent(e)) throw e;
                result = new Content();
            }
            opened.put(link.url, result);
        }
        return result;
    }

    /**
     * The kinds of file in a purchase and its updates, looking no further than the first of the wanted ones. Opens a few
     * updates at a time, and notes what's in each so the next call carries on after them. Has Filter.LOOKED once that's all.
     */
    int kinds(Content c, int wanted, ToIntFunction<String> known, ObjIntConsumer<String> note) throws java.io.IOException {
        int found = Filter.kinds(c), tries = 0;
        for (Content.Entry e : c.entries) {
            if ((found & wanted) != 0) return found;
            if (e.type != Content.LINK) continue;
            String key = News.key(e.url);
            int inside = known.applyAsInt(key);
            if ((inside & Filter.LOOKED) == 0) {
                if (!withinLimit(++tries)) return found;
                inside = Filter.kinds(read(e)) | Filter.LOOKED;
                note.accept(key, inside);
            }
            found |= inside & ~Filter.LOOKED;
        }
        return found | Filter.LOOKED;
    }

    static Set<String> additions(Map<String, Content.Entry> now, JSONArray before) {
        Set<String> added = new LinkedHashSet<>(now.keySet());
        for (int i = 0; i < before.length(); i++) added.remove(before.optString(i));
        int links = 0;
        for (java.util.Iterator<String> it = added.iterator(); it.hasNext();) {
            String key = it.next();
            if (now.get(key).type == Content.LINK && !withinLimit(++links)) {
                now.remove(key);
                it.remove();
            }
        }
        return added;
    }

    static boolean withinLimit(int links) {
        return links <= LINKS;
    }

    static boolean permanent(java.io.IOException failure) {
        if (failure instanceof Http.HttpError) {
            int code = ((Http.HttpError) failure).code;
            return code == 404 || code == 410;
        }
        return failure instanceof Gumroad.Unavailable;
    }

    static boolean complete(Parse.Library lib, int requested) {
        return lib.page == requested && lib.pages <= PAGES;
    }

    static Set<String> removed(boolean complete, Set<String> library, Map<String, ?> items) {
        Set<String> ids = new LinkedHashSet<>();
        if (complete) for (Map.Entry<String, ?> item : items.entrySet()) {
            try {
                String purchase = new org.json.JSONObject(String.valueOf(item.getValue())).getString("purchase");
                if (!library.contains(purchase)) ids.add(item.getKey());
            } catch (org.json.JSONException invalid) {
                ids.add(item.getKey());
            }
        }
        return ids;
    }

    static Map<String, Long> oldestFirst(List<Parse.Product> rest, ToLongFunction<String> read) {
        Map<String, Long> times = new HashMap<>();
        for (Parse.Product p : rest) times.computeIfAbsent(p.id, read::applyAsLong);
        rest.sort((a, b) -> Long.compare(times.get(a.id), times.get(b.id)));
        return times;
    }
}
