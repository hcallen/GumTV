package app.gumtv;

import java.util.List;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/** One pass over a purchase supplies both the summary and the continue button. */
record PurchaseProgress(Video next, int watched, boolean begun) {
    static PurchaseProgress read(List<Video> videos, ToLongFunction<Video> timestamp, Predicate<Video> finished) {
        int latest = 0, watched = 0;
        long when = 0;
        boolean advance = false;
        for (int i = 0; i < videos.size(); i++) {
            Video v = videos.get(i);
            long at = timestamp.applyAsLong(v);
            boolean done = finished.test(v);
            if (done) watched++;
            if (at > when) {
                latest = i;
                when = at;
                advance = done;
            }
        }
        if (advance && latest + 1 < videos.size()) latest++;
        return new PurchaseProgress(videos.isEmpty() ? null : videos.get(latest), watched, when > 0);
    }
}
