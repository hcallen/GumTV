package app.gumtv;

import java.util.ArrayList;
import java.util.List;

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

    String token = "";
    String title = "";
    String seller = "";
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

    /** What to list for a folder: one that holds nothing but another folder goes straight to that one's contents. */
    static List<Entry> listing(List<Entry> entries) {
        while (entries.size() == 1 && entries.get(0).type == FOLDER) entries = entries.get(0).inside;
        return entries;
    }

    static int indexOf(List<Video> videos, String id) {
        for (int i = 0; i < videos.size(); i++) if (videos.get(i).id.equals(id)) return i;
        return -1;
    }
}
