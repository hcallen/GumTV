package app.gumtv;

import static org.junit.Assert.*;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Runs the real library scan against pages in Gumroad's format, with the app's settings kept in memory. */
public class LibraryScanTest {
    private final Map<String, Map<String, Object>> files = new HashMap<>();
    /** What each address answers: a page, or the error to throw. */
    private final Map<String, Object> site = new HashMap<>();
    private final List<String> asked = new ArrayList<>();
    private final Map<String, SharedPreferences> open = new HashMap<>();

    private static void app(App a) throws Exception {
        Field f = App.class.getDeclaredField("app");
        f.setAccessible(true);
        f.set(null, a);
    }

    @Before
    public void start() throws Exception {
        app(new App() {
            @Override
            public SharedPreferences getSharedPreferences(String name, int mode) {
                return open.computeIfAbsent(name, n -> prefs(files.computeIfAbsent(n, x -> new HashMap<>())));
            }
        });
        Gumroad.pages = url -> {
            String path = url.replaceFirst("^https?://[^/]+", "");
            asked.add(path);
            Object page = site.get(path.replaceFirst("\\?.*", ""));
            if (page instanceof IOException) throw (IOException) page;
            if (page == null) throw new Http.HttpError(404);
            Http.Reply r = new Http.Reply();
            r.url = url;
            r.body = (String) page;
            return r;
        };
    }

    @After
    public void stop() throws Exception {
        Gumroad.pages = Http::get;
        Gumroad.forget();
        app(null);
    }

    private static SharedPreferences prefs(Map<String, Object> data) {
        Object[] editor = new Object[1];
        editor[0] = Proxy.newProxyInstance(App.class.getClassLoader(), new Class<?>[]{SharedPreferences.Editor.class}, (p, m, a) -> {
            switch (m.getName()) {
                case "remove": data.remove(a[0]); return p;
                case "clear": data.clear(); return p;
                case "apply": return null;
                default: data.put((String) a[0], a[1]); return p;
            }
        });
        return (SharedPreferences) Proxy.newProxyInstance(App.class.getClassLoader(), new Class<?>[]{SharedPreferences.class}, (p, m, a) -> {
            switch (m.getName()) {
                case "edit": return editor[0];
                case "contains": return data.containsKey(a[0]);
                case "getAll": return new HashMap<>(data);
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
        JSONArray results = new JSONArray();
        for (String id : ids) results.put(new JSONObject().put("product", new JSONObject().put("name", id))
                .put("purchase", new JSONObject().put("id", id).put("download_url", "https://x/d/" + id)));
        site.put("/library", page("Library/Index", new JSONObject().put("results", results)
                .put("pagination", new JSONObject().put("page", 1).put("pages", 1))));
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
        assertEquals(java.util.Collections.singleton("course"), News.purchases());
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
        files.computeIfAbsent("seen", n -> new HashMap<>()).put("album", "{\"at\":1,\"known\":[\"film\"]}");
        Parse.Product p = product("album");
        site.put("/d/album", album("album", tracks("a", "b")));
        assertEquals(0, News.look(p, Gumroad.content(p.url, p.title), new Scan(Gumroad::content)));
        site.put("/d/album", album("album", tracks("a", "b", "c")));
        assertEquals(1, News.look(p, Gumroad.content(p.url, p.title), new Scan(Gumroad::content)));
    }

    @Test
    public void purchasesWithOnlyAudioComeBackAfterTheUpgrade() throws Exception {
        Map<String, Object> noted = files.computeIfAbsent("has_videos", n -> new HashMap<>());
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
        Map<String, Object> newest = files.computeIfAbsent("newest", n -> new HashMap<>());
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
        Map<String, Object> newest = files.computeIfAbsent("newest", n -> new HashMap<>());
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
}
