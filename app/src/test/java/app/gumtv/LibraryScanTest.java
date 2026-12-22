package app.gumtv;

import static org.junit.Assert.*;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Runs the real library scan against pages in Gumroad's format, with the app's settings kept in memory. */
public class LibraryScanTest {
    private final Map<String, Map<String, Object>> files = new ConcurrentHashMap<>(); // the scan uses several threads
    /** How often each file was saved, and read as a whole. */
    private final Map<String, Integer> saves = new ConcurrentHashMap<>(), reads = new ConcurrentHashMap<>();
    /** What each address answers: a page, the error to throw, or a Gumroad.Pages to ask. */
    private final Map<String, Object> site = new ConcurrentHashMap<>();
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, SharedPreferences> open = new ConcurrentHashMap<>();

    private static void set(Class<?> of, String field, Object value) throws Exception {
        Field f = of.getDeclaredField(field);
        f.setAccessible(true);
        f.set(null, value);
    }

    private static void app(App a) throws Exception {
        set(App.class, "app", a);
        restart();
    }

    /** What was only in memory is gone. */
    private static void restart() throws Exception {
        set(Store.class, "history", null);
        set(News.class, "links", null);
    }

    @Before
    public void start() throws Exception {
        app(new App() {
            @Override
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return open.computeIfAbsent(name, n -> prefs(n, files.computeIfAbsent(n, x -> new ConcurrentHashMap<>())));
            }
        });
        Gumroad.pages = url -> {
            String path = url.replaceFirst("^https?://[^/]+", "");
            asked.add(path);
            Object page = site.get(path.replaceFirst("\\?.*", ""));
            if (page instanceof Gumroad.Pages) return ((Gumroad.Pages) page).get(url);
            if (page instanceof IOException) throw (IOException) page;
            if (page == null) throw new Http.HttpError(404);
            return reply(url, (String) page);
        };
    }

    private static Http.Reply reply(String url, String page) {
        Http.Reply r = new Http.Reply();
        r.url = url;
        r.body = page;
        return r;
    }

    @After
    public void stop() throws Exception {
        Gumroad.pages = Http::get;
        Gumroad.forget();
        app(null);
    }

    private SharedPreferences prefs(String name, Map<String, Object> data) {
        Object[] editor = new Object[1];
        editor[0] = Proxy.newProxyInstance(App.class.getClassLoader(), new Class<?>[]{SharedPreferences.Editor.class}, (p, m, a) -> {
            switch (m.getName()) {
                case "remove": data.remove(a[0]); return p;
                case "clear": data.clear(); return p;
                case "apply": saves.merge(name, 1, Integer::sum); return null;
                default: data.put((String) a[0], a[1]); return p;
            }
        });
        return (SharedPreferences) Proxy.newProxyInstance(App.class.getClassLoader(), new Class<?>[]{SharedPreferences.class}, (p, m, a) -> {
            switch (m.getName()) {
                case "edit": return editor[0];
                case "contains": return data.containsKey(a[0]);
                case "getAll": reads.merge(name, 1, Integer::sum); return new HashMap<>(data);
                default: return data.getOrDefault(a[0], a[1]);
            }
        });
    }

    private static String page(String component, JSONObject props) throws Exception {
        return "<div id=\"app\" data-page=\"" + new JSONObject().put("component", component).put("props", props).toString()
                .replace("&", "&amp;").replace("\"", "&quot;") + "\"></div>";
    }

    private static String purchase(String token, int updates, String... videos) throws Exception {
        JSONArray items = new JSONArray(), posts = new JSONArray();
        for (String v : videos) items.put(new JSONObject().put("type", "file").put("id", v).put("file_name", v).put("stream_url", "/s/" + token + "/" + v));
        for (int i = 1; i <= updates; i++) posts.put(new JSONObject().put("name", "Update " + i).put("action_at", "2026-11-02T10:00:00Z")
                .put("view_url", "https://x/d/" + token + "u" + i));
        return page("UrlRedirects/DownloadPage", new JSONObject().put("token", token)
                .put("content", new JSONObject().put("content_items", items).put("posts", posts)));
    }

    private static Parse.Product product(String id) {
        Parse.Product p = new Parse.Product();
        p.id = p.title = id;
        p.url = "https://x/d/" + id;
        return p;
    }

    private void library(String... ids) throws Exception {
        site.put("/library", library(1, 1, ids));
    }

    private static String library(int page, int pages, String... ids) throws Exception {
        JSONArray results = new JSONArray();
        for (String id : ids) results.put(new JSONObject().put("product", new JSONObject().put("name", id))
                .put("purchase", new JSONObject().put("id", id).put("download_url", "https://x/d/" + id)));
        return page("Library/Index", new JSONObject().put("results", results)
                .put("pagination", new JSONObject().put("page", page).put("pages", pages)));
    }

    private static String album(String token, JSONArray files) throws Exception {
        return page("UrlRedirects/DownloadPage", new JSONObject().put("token", token).put("redirect_id", "redirect").put("purchase", new JSONObject().put("id", "bought"))
                .put("content", new JSONObject().put("content_items", files)));
    }

    private static JSONArray tracks(String... names) throws Exception {
        JSONArray a = new JSONArray();
        for (String n : names) a.put(new JSONObject().put("type", "file").put("id", n).put("file_name", n).put("extension", "MP3").put("stream_url", JSONObject.NULL));
        return a;
    }

    private int requests() {
        int n = asked.size();
        asked.clear();
        return n;
    }

    /** The home screen's Newest row plays a video straight away, a moment after the purchase's page was open or a video of it played. */
    @Test
    public void thePlayerUsesAPurchaseOpenedJustNowUnlessTheFileWasAddedSince() throws Exception {
        site.put("/d/course", purchase("course", 0, "one"));
        Gumroad.content("https://x/d/course", "Course");
        assertEquals(1, requests());
        assertEquals("by its token, as Continue playing gives it", 1, Gumroad.opened("course", "one", "Course").videos().size());
        assertEquals("by its page's address, as Newest gives it", 1, Gumroad.opened("https://x/d/course", "one", "Course").videos().size());
        assertEquals("not asked for again", 0, requests());
        site.put("/d/course", purchase("course", 0, "one", "added"));
        Content c = Gumroad.opened("https://x/d/course", "added", "Course");
        assertEquals("asked for again: the one remembered doesn't have the new file", 1, requests());
        assertEquals(1, Content.indexOf(c.videos(), "added"));
        assertSame("and that one is remembered", c, Gumroad.opened("course", "added", "Course"));
        assertEquals(0, requests());
    }

    /** A video in a creator's update is known by the update's own page, whose address has no token: the page says where the files are. */
    @Test
    public void thePlayerOpensAnUpdateFromItsPagesAddress() throws Exception {
        site.put("/p/a-new-lesson", page("Posts/Show", new JSONObject().put("download_url", "https://x/d/update")));
        site.put("/d/update", purchase("update", 0, "late"));
        Content c = Gumroad.opened("https://ada.example/p/a-new-lesson", "late", "Course");
        assertEquals("the token the place is saved under", "update", c.token);
        assertEquals(0, Content.indexOf(c.videos(), "late"));
        assertEquals(Arrays.asList("/p/a-new-lesson", "/d/update"), new ArrayList<>(asked));
    }

    @Test
    public void videoInTheEleventhUpdateIsFoundOnTheSecondLoad() throws Exception {
        site.put("/d/member", purchase("member", 11));
        for (int i = 1; i <= 10; i++) site.put("/d/memberu" + i, purchase("memberu" + i, 0));
        site.put("/d/memberu11", purchase("memberu11", 0, "late"));
        assertNull(Gumroad.has(product("member"), Filter.BOTH));
        assertEquals(11, requests());
        assertEquals(true, Gumroad.has(product("member"), Filter.BOTH));
        assertEquals("only the purchase and the update not opened yet", 2, requests());
    }

    @Test
    public void manyTextUpdatesSettleAsNoVideosAndAreNotAskedForAgain() throws Exception {
        site.put("/d/member", purchase("member", 12));
        for (int i = 1; i <= 12; i++) site.put("/d/memberu" + i, purchase("memberu" + i, 0));
        site.remove("/d/memberu3"); // deleted: a 404 counts as empty, or this would never settle
        assertNull(Gumroad.has(product("member"), Filter.BOTH));
        assertEquals(false, Gumroad.has(product("member"), Filter.BOTH));
        requests();
        assertEquals(false, Gumroad.has(product("member"), Filter.BOTH));
        assertEquals(0, requests());
    }

    @Test
    public void anUnansweredUpdateIsNotTakenForEmpty() throws Exception {
        site.put("/d/member", purchase("member", 1));
        site.put("/d/memberu1", new Http.HttpError(503));
        assertNull(Gumroad.has(product("member"), Filter.BOTH));
        site.put("/d/memberu1", purchase("memberu1", 0, "back"));
        assertEquals(true, Gumroad.has(product("member"), Filter.BOTH));
    }

    @Test
    public void anUnreadableUpdateDoesNotEndTheCheck() throws Exception {
        library("one", "two");
        site.put("/d/one", purchase("one", 1));
        site.put("/d/oneu1", "<html>Back soon</html>");
        site.put("/d/two", purchase("two", 0));
        News.check(true);
        assertTrue(asked.contains("/d/two"));
        requests();
        News.check(false); // the check counts as done, so coming back to the screen asks for nothing
        assertEquals(0, requests());
    }

    @Test
    public void newVideosCountEvenWhenTheirDatesCannotBeRead() throws Exception {
        library("course");
        site.put("/d/course", purchase("course", 0, "old"));
        News.check(true);
        site.put("/d/course", purchase("course", 0, "old", "new"));
        site.put("/s/course/old", new Http.HttpError(503));
        site.put("/s/course/new", new Http.HttpError(503));
        Thread.sleep(2); // a check looks again at a purchase that isn't dated yet
        assertEquals(1, News.check(true));
        assertEquals(Collections.singleton("course"), News.purchases());
    }

    @Test
    public void audioPlaysFromItsOwnLinkAndKnowsWhereToSaveThePlace() throws Exception {
        site.put("/d/album", album("album", tracks("a==", "b")));
        site.put("/media_urls/album", "{\"a==\":[\"https://files.example/a.mp3?sig=1\"]}");
        Gumroad.Watch w = Gumroad.watch(Gumroad.content("https://x/d/album", "Album"), "a==");
        assertEquals("/media_urls/album?file_ids%5B%5D=a%3D%3D", asked.get(asked.size() - 1));
        assertEquals("https://files.example/a.mp3?sig=1", w.stream.file);
        assertEquals("", w.stream.hls);
        assertEquals("redirect", w.stream.redirectId);
        assertEquals("bought", w.stream.purchaseId);
    }

    @Test
    public void oneRequestFindsAWholeAlbum() throws Exception {
        site.put("/d/album", album("album", tracks("a", "b", "c")));
        site.put("/media_urls/album", "{\"a\":[\"https://f/a\"],\"b\":[\"https://f/b\"],\"c\":[\"https://f/c\"]}");
        Content c = Gumroad.content("https://x/d/album", "Album");
        requests();
        for (Video v : c.videos()) assertEquals("https://f/" + v.id, Gumroad.file(c, v));
        assertEquals(1, requests());
    }

    /** Versions before audio remembered a purchase's videos only. Its old tracks must not all turn up as new. */
    @Test
    public void audioThatWasAlreadyThereIsNotNewAfterTheUpgrade() throws Exception {
        files.computeIfAbsent("seen", n -> new ConcurrentHashMap<>()).put("album", "{\"at\":1,\"known\":[\"film\"]}");
        Parse.Product p = product("album");
        site.put("/d/album", album("album", tracks("a", "b")));
        assertEquals(0, News.look(p, Gumroad.content(p.url, p.title), new Scan(Gumroad::content)));
        site.put("/d/album", album("album", tracks("a", "b", "c")));
        assertEquals(1, News.look(p, Gumroad.content(p.url, p.title), new Scan(Gumroad::content)));
    }

    @Test
    public void purchasesWithOnlyAudioComeBackAfterTheUpgrade() throws Exception {
        Map<String, Object> noted = files.computeIfAbsent("has_videos", n -> new ConcurrentHashMap<>());
        noted.put("album", System.currentTimeMillis()); // how 0.0.3 wrote "nothing" and "has videos"
        noted.put("course", 0L);
        site.put("/d/album", album("album", tracks("a")));
        site.put("/d/course", album("course", tracks("song"))); // audio 0.0.3 never looked for
        assertEquals(false, Gumroad.has(product("album"), Filter.BOTH));
        Store.upgrade();
        assertEquals(true, Gumroad.has(product("album"), Filter.BOTH));
        assertEquals(true, Gumroad.has(product("course"), Filter.AUDIO));
        assertEquals(false, Gumroad.has(product("course"), Filter.VIDEO));
        Store.addKinds("book", Filter.LOOKED);
        Store.upgrade(); // only once
        assertEquals(Filter.LOOKED, Store.kinds("book"));
        noted.put("late", 0L); // a build between the two wrote the old form after that
        site.put("/d/late", album("late", tracks("b")));
        assertEquals(true, Gumroad.has(product("late"), Filter.AUDIO));
    }

    @Test
    public void anAlbumTakesOnePlaceAmongTheNewest() throws Exception {
        Map<String, Object> newest = files.computeIfAbsent("newest", n -> new ConcurrentHashMap<>());
        for (int i = 1; i <= 3; i++) newest.put("t" + i, new JSONObject().put("purchase", "album").put("time", 100 + i).put("audio", true).toString());
        newest.put("film", new JSONObject().put("purchase", "album").put("time", 50).toString());
        newest.put("other", new JSONObject().put("purchase", "second").put("time", 40).put("audio", true).toString());
        List<String> ids = new ArrayList<>();
        for (News.Item i : News.list(15, Filter.BOTH)) ids.add(i.video);
        assertEquals(java.util.Arrays.asList("t3", "film", "other"), ids);
    }

    @Test
    public void audioAndVideoIsTheFilterUntilAnotherIsChosen() {
        assertEquals(Filter.BOTH, Filter.now());
        Filter.AUDIO.choose();
        assertEquals(Filter.AUDIO, Filter.now());
    }

    private String shown(Filter f, String... ids) throws Exception {
        Parse.Library lib = new Parse.Library();
        for (String id : ids) lib.products.add(product(id));
        if (f != Filter.ALL) Gumroad.keep(lib, f);
        StringBuilder b = new StringBuilder();
        for (Parse.Product p : lib.products) b.append(p.id).append(' ');
        return b.toString().trim();
    }

    /** "mixed" is a video whose audio is in an update, which the first filter has no reason to open. */
    @Test
    public void eachFilterShowsItsOwnPurchases() throws Exception {
        site.put("/d/film", purchase("film", 0, "v"));
        site.put("/d/album", album("album", tracks("a")));
        site.put("/d/mixed", purchase("mixed", 1, "w"));
        site.put("/d/mixedu1", album("mixedu1", tracks("b")));
        site.put("/d/book", purchase("book", 0));
        String[] all = {"film", "album", "mixed", "book"};
        assertEquals("film album mixed", shown(Filter.BOTH, all));
        assertEquals("album mixed", shown(Filter.AUDIO, all));
        assertEquals("film mixed", shown(Filter.VIDEO, all));
        requests();
        assertEquals("album mixed", shown(Filter.AUDIO, all));
        assertEquals("film mixed", shown(Filter.VIDEO, all));
        assertEquals("nothing is opened twice", 0, requests());
    }

    @Test
    public void refreshLooksForKindsAPurchaseDidNotHave() throws Exception {
        site.put("/d/film", purchase("film", 0, "v"));
        assertEquals(false, Gumroad.has(product("film"), Filter.AUDIO));
        site.put("/d/film", album("film", tracks("a")));
        assertEquals(false, Gumroad.has(product("film"), Filter.AUDIO));
        Store.recheckVideos();
        assertEquals(true, Gumroad.has(product("film"), Filter.AUDIO));
        assertEquals(true, Gumroad.has(product("film"), Filter.VIDEO));
    }

    @Test
    public void theNewestRowFollowsTheFilter() throws Exception {
        Map<String, Object> newest = files.computeIfAbsent("newest", n -> new ConcurrentHashMap<>());
        newest.put("song", new JSONObject().put("purchase", "one").put("time", 2).put("audio", true).toString());
        newest.put("film", new JSONObject().put("purchase", "two").put("time", 1).toString());
        String[] expected = {"song", "film", "song film", "song film"};
        Filter[] filters = {Filter.AUDIO, Filter.VIDEO, Filter.BOTH, Filter.ALL};
        for (int i = 0; i < filters.length; i++) {
            List<String> ids = new ArrayList<>();
            for (News.Item n : News.list(15, filters[i])) ids.add(n.video);
            assertEquals(expected[i], String.join(" ", ids));
        }
    }

    @Test
    public void aTimeoutLeavesOnlyThatPurchaseForLater() throws Exception {
        library("slow", "slowfile", "slowupdate", "fine");
        site.put("/d/slow", new SocketTimeoutException());
        site.put("/d/slowfile", purchase("slowfile", 0, "v", "w"));
        site.put("/s/slowfile/v", new SocketTimeoutException());
        site.put("/s/slowfile/w", page("UrlRedirects/StreamPage", new JSONObject()));
        site.put("/d/slowupdate", purchase("slowupdate", 1, "x"));
        site.put("/s/slowupdate/x", page("UrlRedirects/StreamPage", new JSONObject()));
        site.put("/d/slowupdateu1", new SocketTimeoutException());
        site.put("/d/fine", purchase("fine", 0));
        assertEquals("w and x are dated", 2, News.check(true));
        assertFalse(files.get("dates").containsKey("v"));
        assertFalse(files.get("dates").containsKey("in:slowupdate"));
        assertTrue(asked.contains("/d/fine"));
        requests();
        News.check(false);
        assertEquals("the check counts as done", 0, requests());
    }

    @Test
    public void aCheckWithoutInternetStopsAfterThreePurchases() throws Exception {
        library("a", "b", "c", "d", "e");
        for (String id : new String[]{"a", "b", "c", "d", "e"}) site.put("/d/" + id, new SocketTimeoutException());
        assertThrows(SocketTimeoutException.class, () -> News.check(true));
        assertEquals("the library and three purchases", 4, requests());
        assertThrows("it isn't done, so it's tried again", SocketTimeoutException.class, () -> News.check(false));
    }

    @Test
    public void thePlayerAsksAgainForAPurchaseOpenedAWhileAgo() throws Exception {
        site.put("/d/course", purchase("course", 0, "v"));
        Content c = Gumroad.content("https://x/d/course", "Course");
        requests();
        assertSame(c, Gumroad.opened("course", "v", "Course"));
        assertEquals(0, requests());
        c.loaded -= 600_000; // ten minutes: enough to have watched on with a phone
        assertNotSame(c, Gumroad.opened("course", "v", "Course"));
        assertEquals(1, requests());
    }

    @Test
    public void scansLeaveTheOpenedPurchaseForThePlayer() throws Exception {
        site.put("/d/mine", purchase("mine", 0, "v"));
        Content mine = Gumroad.content("https://x/d/mine", "Mine");
        String[] others = new String[10];
        for (int i = 0; i < others.length; i++) site.put("/d/" + (others[i] = "other" + i), purchase("other" + i, 0));
        shown(Filter.BOTH, others);
        assertSame(mine, Gumroad.opened("mine", "v", "Mine"));
        library(others);
        News.check(true);
        assertSame(mine, Gumroad.opened("mine", "v", "Mine"));
    }

    @Test
    public void openingAPurchaseDoesNotWaitForScans() throws Exception {
        CountDownLatch scansEnd = new CountDownLatch(1), opened = new CountDownLatch(1);
        try {
            for (int i = 0; i < 5; i++) App.scan(null, () -> {
                scansEnd.await();
                return null;
            }, (r, e) -> {});
            App.run(null, () -> {
                opened.countDown();
                return null;
            }, (r, e) -> {});
            assertTrue(opened.await(5, TimeUnit.SECONDS));
        } finally {
            scansEnd.countDown();
        }
    }

    @Test
    public void newUpdatesAreMarkedWithoutReadingEverythingForEachCard() throws Exception {
        Parse.Product p = product("member");
        site.put("/d/member", purchase("member", 1));
        site.put("/d/memberu1", purchase("memberu1", 0, "first"));
        News.look(p, Gumroad.fetch(p.url, p.title), new Scan(Gumroad::fetch));
        site.put("/d/member", purchase("member", 2));
        site.put("/d/memberu2", purchase("memberu2", 0, "second"));
        Content.Entry one = Content.Entry.link("", "https://x/d/memberu1"), two = Content.Entry.link("", "https://x/d/memberu2?a=1");
        assertFalse(News.isNew(two));
        assertEquals(1, News.look(p, Gumroad.fetch(p.url, p.title), new Scan(Gumroad::fetch)));
        reads.clear();
        for (int i = 0; i < 20; i++) {
            assertFalse(News.isNew(one));
            assertTrue(News.isNew(two));
        }
        assertEquals(1, (int) reads.get("fresh"));
        Store.Watched w = new Store.Watched();
        w.fileId = "second";
        Store.save(w);
        assertFalse("played", News.isNew(two));
    }

    @Test
    public void datingAPurchaseSavesOnce() throws Exception {
        library("course");
        site.put("/d/course", purchase("course", 0, "a", "b", "c", "d"));
        Map<String, Object> newest = files.computeIfAbsent("newest", n -> new ConcurrentHashMap<>());
        for (String id : new String[]{"a", "b", "c", "d"}) {
            site.put("/s/course/" + id, page("UrlRedirects/StreamPage", new JSONObject())); // no file, so no date
            newest.put(id, "{\"purchase\":\"course\"}"); // without a length, as older versions kept them
        }
        assertEquals(4, News.check(true));
        assertTrue(files.get("dates").keySet().containsAll(java.util.Arrays.asList("a", "b", "c", "d", "in:course")));
        assertEquals("the four dates, then that the purchase is done", 2, (int) saves.get("dates"));
        assertEquals(1, (int) saves.get("newest"));
    }

    private void keptAs(String video, String purchase, long time, boolean audio) throws Exception {
        files.computeIfAbsent("newest", n -> new ConcurrentHashMap<>()).put(video,
                new JSONObject().put("purchase", purchase).put("time", time).put("audio", audio).put("length", 1).toString());
        files.computeIfAbsent("dates", n -> new ConcurrentHashMap<>()).put(video, time);
    }

    /** Page 1 and 2 of a library with two on each page, in the order it has when each is asked for. */
    private void paged(List<String> order) {
        site.put("/library", (Gumroad.Pages) url -> {
            int n = url.contains("page=2") ? 2 : 1;
            try {
                return reply(url, library(n, 2, order.subList(n * 2 - 2, n * 2).toArray(new String[0])));
            } catch (Exception e) {
                throw new IOException(e);
            }
        });
    }

    @Test
    public void aPurchaseThatMovesDuringACheckKeepsItsVideos() throws Exception {
        for (String id : new String[]{"one", "two", "three", "four"}) site.put("/d/" + id, purchase(id, 0));
        keptAs("film", "four", 5, false);
        List<String> order = new ArrayList<>(java.util.Arrays.asList("one", "two", "three", "four"));
        paged(order);
        String one = purchase("one", 0);
        site.put("/d/one", (Gumroad.Pages) url -> { // its creator changes "four" while "one" is being opened
            if (order.remove("four")) order.add(0, "four");
            return reply(url, one);
        });
        News.check(true);
        assertTrue(files.get("newest").containsKey("film"));
    }

    @Test
    public void aPurchaseThatMovesBetweenTwoPagesKeepsItsVideos() throws Exception {
        for (String id : new String[]{"one", "two", "three", "four"}) site.put("/d/" + id, purchase(id, 0));
        keptAs("film", "four", 5, false);
        List<String> order = new ArrayList<>(java.util.Arrays.asList("one", "two", "three", "four"));
        paged(order);
        Gumroad.Pages still = (Gumroad.Pages) site.get("/library");
        site.put("/library", (Gumroad.Pages) url -> {
            Http.Reply r = still.get(url);
            if (order.remove("four")) order.add(0, "four");
            return r;
        });
        News.check(true);
        assertTrue(files.get("newest").containsKey("film"));
        library("one", "two", "three"); // refunded: now it's really gone
        News.check(true);
        assertFalse(files.get("newest").containsKey("film"));
    }

    @Test
    public void aRefundedPurchaseIsAskedAboutOnceADay() throws Exception {
        assertNull(Gumroad.has(product("refunded"), Filter.BOTH)); // unknown, so it stays in the library
        assertEquals(1, requests());
        assertNull(Gumroad.has(product("refunded"), Filter.BOTH));
        assertEquals(0, requests());
        files.get("has_videos").put("gone:refunded", System.currentTimeMillis() - 25 * 3600_000L);
        assertNull(Gumroad.has(product("refunded"), Filter.BOTH));
        assertEquals("the next day", 1, requests());
        Store.recheckVideos();
        assertNull(Gumroad.has(product("refunded"), Filter.BOTH));
        assertEquals("after Refresh", 1, requests());
        site.put("/d/busy", new Http.HttpError(503));
        assertNull(Gumroad.has(product("busy"), Filter.BOTH));
        site.put("/d/busy", purchase("busy", 0, "v"));
        assertEquals("a passing error isn't noted", true, Gumroad.has(product("busy"), Filter.BOTH));
    }

    @Test
    public void checksSkipARefundedPurchaseForADay() throws Exception {
        library("refunded");
        News.check(true);
        assertEquals(2, requests());
        News.check(true);
        assertEquals("only the library", 1, requests());
    }

    @Test
    public void aLastCheckInTheFutureDoesNotStopChecks() throws Exception {
        library("course");
        site.put("/d/course", purchase("course", 0));
        files.computeIfAbsent("settings", n -> new ConcurrentHashMap<>()).put("library_checked", System.currentTimeMillis() + 30L * 24 * 3600_000);
        News.check(false);
        assertEquals(2, requests());
        News.check(false);
        assertEquals(0, requests());
    }

    @Test
    public void dueOnceTheTimeHasPassedOrTheClockWentBack() {
        assertFalse(App.due(1000, 1099, 100));
        assertTrue(App.due(1000, 1100, 100));
        assertTrue(App.due(1000, 999, 100));
        assertFalse(App.due(1000, 1000, 100));
    }

    @Test
    public void refreshDuringACheckRunsAnotherAfterIt() throws Exception {
        library("course");
        String course = purchase("course", 0);
        boolean[] pressed = new boolean[1];
        site.put("/d/course", (Gumroad.Pages) url -> {
            if (!pressed[0]) {
                pressed[0] = true;
                assertEquals(0, News.check(true));
            }
            return reply(url, course);
        });
        News.check(false);
        assertEquals(2, Collections.frequency(asked, "/library?page=1&sort=recently_updated"));
        requests();
        News.check(false);
        assertEquals("and no more", 0, requests());
    }

    @Test
    public void refreshDuringAFailingCheckStillRuns() throws Exception {
        library();
        Object library = site.get("/library");
        site.put("/library", (Gumroad.Pages) url -> {
            site.put("/library", library);
            assertEquals(0, News.check(true));
            throw new SocketTimeoutException();
        });
        assertEquals(0, News.check(false));
        assertEquals(2, requests());
    }

    @Test
    public void newerVideosDoNotPushOutAudio() throws Exception {
        library("films", "album");
        for (int i = 1; i <= 61; i++) keptAs("film" + i, "films", 1000 + i, false);
        keptAs("song", "album", 10, true);
        News.check(true);
        List<News.Item> audio = News.list(15, Filter.AUDIO);
        assertEquals(1, audio.size());
        assertEquals("song", audio.get(0).video);
        assertEquals(60, News.list(100, Filter.VIDEO).size());
        assertFalse("the oldest", files.get("newest").containsKey("film1"));
    }

    private static void play(String file, long pos) {
        Store.Watched w = new Store.Watched();
        w.fileId = file;
        w.token = "course";
        w.pos = pos;
        w.time = pos;
        Store.save(w);
    }

    @Test
    public void playingSavesThePlaceWithoutRewritingTheHistory() throws Exception {
        play("a", 10);
        play("a", 20);
        play("a", 30);
        assertNull(saves.get("watched"));
        restart();
        assertEquals(30, Store.get("a").pos);
        play("b", 40);
        assertEquals(1, (int) saves.get("watched"));
        play("a", 50); // back to the first: its older place is in the history by now
        restart();
        assertEquals(50, Store.get("a").pos);
        assertEquals(40, Store.get("b").pos);
        assertEquals(1, files.get("playing").size());
    }
}
