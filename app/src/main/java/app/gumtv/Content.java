package app.gumtv;

import java.util.ArrayList;
import java.util.List;

/** What a purchase contains, in the order its creator arranged it. */
final class Content {
    static final int HEADER = 0, VIDEO = 1, LINK = 2;

    static final class Entry {
        final int type;
        final String title;
        final Video video;
        /** For LINK: another page of the purchase (an update, or a product in a bundle). */
        final String url;

        Entry(int type, String title, Video video, String url) {
            this.type = type;
            this.title = title;
            this.video = video;
            this.url = url;
        }
    }

    String token = "";
    String title = "";
    String seller = "";
    final List<Entry> entries = new ArrayList<>();

    List<Video> videos() {
        List<Video> out = new ArrayList<>();
        for (Entry e : entries) if (e.type == VIDEO) out.add(e.video);
        return out;
    }

    static int indexOf(List<Video> videos, String id) {
        for (int i = 0; i < videos.size(); i++) if (videos.get(i).id.equals(id)) return i;
        return -1;
    }
}
