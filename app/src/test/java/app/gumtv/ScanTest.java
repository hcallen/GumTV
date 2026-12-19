package app.gumtv;

import org.json.JSONArray;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class ScanTest {
    @Test public void reusesPostOnlyWithinOnePurchaseScan() throws Exception {
        List<String> calls = new ArrayList<>();
        Scan.Fetch fetch = (url, title) -> {
            calls.add(url);
            return new Content();
        };
        Scan scan = new Scan(fetch);
        Content.Entry link = Content.Entry.link("Welcome", "/welcome");
        Content first = scan.read(link);
        assertSame(first, scan.read(link));
        assertNotSame(first, new Scan(fetch).read(link));
        assertEquals(2, calls.size());
    }

    @Test public void excessUpdatesStayUnknownAndDirectVideosStillCount() {
        Content c = new Content();
        for (int i = 1; i <= 11; i++) c.entries.add(Content.Entry.link("", "/post/" + i));
        Video video = new Video("movie", "");
        c.entries.add(Content.Entry.video(video));
        Map<String, Content.Entry> now = News.keys(c.entries);
        Set<String> batch = Scan.additions(now, new JSONArray());
        assertFalse(batch.contains("/post/11"));
        assertTrue(batch.contains("movie"));
        assertFalse(now.containsKey("/post/11"));
        assertEquals(java.util.Collections.singleton("/post/11"),
                Scan.additions(News.keys(c.entries), new JSONArray(now.keySet())));
    }

    @Test public void eleventhLinkExceedsFilterBudget() {
        assertTrue(Scan.withinLimit(10));
        assertFalse(Scan.withinLimit(11));
    }

    @Test public void transientErrorsAreRetried() {
        assertFalse(Scan.permanent(new Http.HttpError(429)));
        assertFalse(Scan.permanent(new Http.HttpError(503)));
        assertTrue(Scan.permanent(new Http.HttpError(410)));
    }

    @Test public void incompleteLibraryCannotPrune() {
        Parse.Library lib = new Parse.Library();
        assertTrue(Scan.complete(lib, 1));
        assertFalse(Scan.complete(lib, 2));
        lib.pages = 61;
        assertFalse(Scan.complete(lib, 1));
    }

    @Test public void onlyCompleteScanReportsRefundsForRowRefresh() {
        Map<String, String> items = Map.of("kept", "{\"purchase\":\"one\"}", "old", "{\"purchase\":\"two\"}");
        assertTrue(Scan.removed(false, Set.of("one"), items).isEmpty());
        assertEquals(Set.of("old"), Scan.removed(true, Set.of("one"), items));
    }

    @Test public void sortReadsEachTimestampOnce() {
        List<Parse.Product> rest = new ArrayList<>();
        for (String id : new String[]{"2","3","1"}) {
            Parse.Product p = new Parse.Product();
            p.id = id;
            rest.add(p);
        }
        List<String> reads = new ArrayList<>();
        Scan.oldestFirst(rest, id -> { reads.add(id); return Long.parseLong(id); });
        assertEquals("1", rest.get(0).id);
        assertEquals(3, reads.size());
    }
}
