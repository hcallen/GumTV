package app.gumtv;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/** What a purchase contains, in the order and folders its creator arranged it. */
final class Content {
    static final int HEADER = 0, VIDEO = 1, LINK = 2, FOLDER = 3;

    static final class Entry {
        final int type;
        final String title;
        final Video video;
        /** For LINK: another page of the purchase (an update, or a product in a bundle). */
        final String url;
        /** For FOLDER (a folder, or one page of several): what's inside. */
        final List<Entry> inside = new ArrayList<>();
        /** For an update: when it was posted (epoch ms), else 0. */
        long time;
        /** For a folder: how many with the same name come before it. */
        int nth;

        private Entry(int type, String title, Video video, String url) {
            this.type = type;
            this.title = title;
            this.video = video;
            this.url = url;
        }

        static Entry header(String title) {
            return new Entry(HEADER, title, null, null);
        }

        static Entry video(Video v) {
            return new Entry(VIDEO, v.title, v, null);
        }

        static Entry link(String title, String url) {
            return new Entry(LINK, title, null, url);
        }

        static Entry folder(String title, List<Entry> inside) {
            Entry e = new Entry(FOLDER, title.trim().isEmpty() ? "Untitled" : title.trim(), null, null);
            e.inside.addAll(inside);
            return e;
        }
    }

    /** When Gumroad was asked for it. */
    long loaded;
    String token = "";
    String title = "";
    String seller = "";
    /** For saving the place in audio; a video's watch page has its own. */
    String redirectId = "", purchaseId = "", csrf = "";
    final List<Entry> entries = new ArrayList<>();

    /** Every video in every folder: the order they play in. */
    List<Video> videos() {
        return videos(entries);
    }

    static List<Video> videos(List<Entry> entries) {
        List<Video> out = new ArrayList<>();
        for (Entry e : entries) {
            if (e.type == VIDEO) out.add(e.video);
            out.addAll(videos(e.inside));
        }
        return out;
    }

    /**
     * The entries with what a filter shows, without the folders and headings that leaves empty. An update stays until
     * known, which gives the kinds noted for its News.key, says it has none.
     */
    static List<Entry> shown(List<Entry> entries, Filter filter, ToIntFunction<String> known) {
        if (filter == Filter.ALL || filter == Filter.BOTH) return entries; // there's nothing else in them
        List<Entry> out = new ArrayList<>();
        Entry heading = null;
        for (Entry e : entries) {
            if (e.type == HEADER) {
                heading = e;
                continue;
            }
            Entry keep = e;
            if (e.type == FOLDER) {
                List<Entry> inside = shown(e.inside, filter, known);
                keep = inside.isEmpty() ? null : Entry.folder(e.title, inside);
                if (keep != null) keep.nth = e.nth;
            } else if (e.type == VIDEO ? !filter.shows(e.video.audio) : Boolean.FALSE.equals(filter.in(known.applyAsInt(News.key(e.url))))) {
                keep = null;
            }
            if (keep == null) continue;
            if (heading != null) out.add(heading);
            heading = null;
            out.add(keep);
        }
        return out;
    }

    /** What plays one after another, starting from a file: those the filter shows, or all when it hides that one. */
    List<Video> playlist(String id, Filter filter) {
        List<Video> all = videos(), shown = new ArrayList<>();
        for (Video v : all) if (filter.shows(v.audio)) shown.add(v);
        return indexOf(shown, id) >= 0 ? shown : all;
    }

    /** What to list for a folder: one that holds nothing but another folder goes straight to that one's contents. */
    static List<Entry> listing(List<Entry> entries) {
        while (entries.size() == 1 && entries.get(0).type == FOLDER) entries = entries.get(0).inside;
        return entries;
    }

    /** Tells folders with the same name apart ("Untitled" ones, above all), also once a filter hides some of them. */
    static void number(List<Entry> entries) {
        Map<String, Integer> names = new HashMap<>();
        for (Entry e : entries) {
            if (e.type != FOLDER) continue;
            e.nth = names.merge(e.title, 1, Integer::sum) - 1;
            number(e.inside);
        }
    }

    /** The folders with these names, each inside the one before, as far as they're still there. */
    static List<Entry> reopen(List<Entry> entries, List<Entry> before) {
        List<Entry> path = new ArrayList<>();
        for (Entry old : before) {
            Entry found = null;
            for (Entry e : listing(entries)) if (e.type == FOLDER && e.title.equals(old.title) && e.nth == old.nth) found = e;
            if (found == null) break;
            path.add(found);
            entries = found.inside;
        }
        return path;
    }

    static int indexOf(List<Video> videos, String id) {
        for (int i = 0; i < videos.size(); i++) if (videos.get(i).id.equals(id)) return i;
        return -1;
    }
}
