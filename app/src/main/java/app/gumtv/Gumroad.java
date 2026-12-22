package app.gumtv;

import androidx.collection.LruCache;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** The signed-in account's library, read from the same pages gumroad.com shows its owner. Call off the main thread. */
final class Gumroad {
    static final String BASE = BuildConfig.BASE;
    private static final LruCache<String, Content> contents = new LruCache<>(8);
    private static final long RECENT = 5 * 60_000; // how long links and an opened purchase are used again

    private static final ExecutorService checks = Executors.newFixedThreadPool(3);

    private Gumroad() {}

    /** The session is missing or has ended. */
    static final class SignedOut extends IOException {
        SignedOut() {
            super("Please sign in to Gumroad");
        }
    }

    /** A reason worth showing as it is. */
    static final class Unavailable extends IOException {
        Unavailable(String why) {
            super(why);
        }
    }

    /** Gumroad answered with something that isn't one of its usual pages. Worth asking again later. */
    static final class Unreadable extends IOException {
        Unreadable() {
            super("Gumroad sent a page GumTV can't read");
        }
    }

    interface Pages {
        Http.Reply get(String url) throws IOException;
    }

    /** Tests answer in Gumroad's place. */
    static Pages pages = Http::get;

    private static Http.Reply open(String url) throws IOException {
        Http.Reply r = pages.get(url);
        String path = new URL(r.url).getPath();
        if (path.startsWith("/login") || path.startsWith("/oauth/login") || path.startsWith("/two-factor")) throw new SignedOut();
        return r;
    }

    private static Parse.Page page(String url) throws IOException {
        Http.Reply r = open(url);
        Parse.Page p;
        try {
            p = Parse.page(r.body);
        } catch (JSONException e) {
            throw new Unreadable();
        }
        switch (p.component) {
            case "Logins/New": throw new SignedOut();
            case "UrlRedirects/Expired": throw new Unavailable("Your access to this purchase has ended");
            case "UrlRedirects/RentalExpired": throw new Unavailable("Your rental has expired");
            case "UrlRedirects/MembershipInactive": throw new Unavailable("This membership isn't active");
            case "UrlRedirects/ConfirmPage": throw new Unavailable("Gumroad wants this purchase's email confirmed. Open it once on gumroad.com, then try again");
            default: return p;
        }
    }

    static Parse.Library library(int page, String sort, String query) throws IOException {
        Parse.Page p = page(BASE + "/library?page=" + page + "&sort=" + sort
                + (query.isEmpty() ? "" : "&query=" + URLEncoder.encode(query, "UTF-8")));
        if (!p.component.startsWith("Library/"))
            throw new Unavailable("Gumroad didn't open your library. If your account is new, confirm its email address first");
        return Parse.library(p.props);
    }

    /** A purchase that's being opened, kept for the player. */
    static Content content(String url, String title) throws IOException {
        Content c = fetch(url, title);
        Session.publish(() -> contents.put(c.token, c));
        return c;
    }

    /** The videos and audio behind a purchase link, an update's page or a bundle's product. Scans use this: it keeps nothing. */
    static Content fetch(String url, String title) throws IOException {
        String token = Parse.token(new URL(url).getPath());
        Parse.Page p = page(token.isEmpty() ? url : BASE + "/d/" + token);
        if ("Posts/Show".equals(p.component)) {
            token = Parse.token(Parse.str(p.props, "download_url"));
            if (token.isEmpty()) throw new Unavailable("This update has no videos or audio");
            p = page(BASE + "/d/" + token);
        }
        if (!"UrlRedirects/DownloadPage".equals(p.component)) throw new Unavailable("This purchase has no videos or audio GumTV can open");
        Content c = Parse.content(p.props, title);
        if (c.token.isEmpty()) c.token = token;
        c.csrf = p.csrf;
        c.loaded = System.currentTimeMillis();
        return c;
    }

    /** The token in what the player is given to open: a purchase's token itself, or the address of the page a video is on. Empty when it has none. */
    static String tokenIn(String at) {
        return at.contains("/") ? Parse.token(at) : at;
    }

    /**
     * For the player: the purchase behind a token or an address. An update's page has no token in its address and is opened to find it.
     * One opened just now is used again when it has the file: an older one could have a place that's since moved on another
     * device, and one from before the file was added doesn't know it.
     */
    static Content opened(String at, String fileId, String title) throws IOException {
        String token = tokenIn(at);
        if (token.isEmpty()) return content(at, title);
        Content c = contents.get(token);
        return c != null && recent(c.loaded) && Content.indexOf(c.videos(), fileId) >= 0 ? c : content(BASE + "/d/" + token, title);
    }

    private static boolean recent(long time) {
        return !App.due(time, System.currentTimeMillis(), RECENT);
    }

    /** Whether a purchase or one of its updates has what the filter shows. Null when that can't be told right now. */
    static Boolean has(Parse.Product p, Filter filter) throws SignedOut {
        Boolean known = filter.in(Store.kinds(p.id));
        if (known != null) return known;
        if (Store.gone(p.id)) return null;
        try {
            Content c = fetch(p.url, p.title);
            Scan scan = new Scan(Gumroad::fetch);
            News.look(p, c, scan);
            int found = scan.kinds(c, filter.kinds, Store::kinds, (update, kinds) -> Session.publish(() -> Store.addKinds(update, kinds)));
            Session.publish(() -> Store.addKinds(p.id, found));
            return filter.in(found | Store.kinds(p.id));
        } catch (SignedOut e) {
            throw e;
        } catch (IOException e) {
            if (Scan.permanent(e)) Session.publish(() -> Store.noteGone(p.id));
            return null;
        }
    }

    /** Leaves out purchases without what the filter shows, looking inside a few at a time. Ones it can't tell about stay. */
    static void keep(Parse.Library lib, Filter filter) throws IOException {
        List<Future<Boolean>> answers = new ArrayList<>();
        for (Parse.Product p : lib.products) answers.add(checks.submit(Session.task(() -> has(p, filter))));
        List<Parse.Product> keep = new ArrayList<>();
        for (int i = 0; i < answers.size(); i++) {
            try {
                if (!Boolean.FALSE.equals(answers.get(i).get())) keep.add(lib.products.get(i));
            } catch (ExecutionException e) {
                if (e.getCause() instanceof SignedOut) throw (SignedOut) e.getCause();
                keep.add(lib.products.get(i));
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
        }
        lib.products.clear();
        lib.products.addAll(keep);
    }

    static final class Watch {
        final Session session = Session.current();
        Parse.Stream stream;
        String csrf;
    }

    /** Fresh links for one video or audio file: they expire, so this is asked again each time it plays. */
    static Watch watch(Content c, String fileId) throws IOException {
        Watch w = new Watch();
        int at = Content.indexOf(c.videos(), fileId);
        if (at >= 0 && c.videos().get(at).audio) {
            w.csrf = c.csrf;
            w.stream = Parse.audio(audioLinks(c.token, Collections.singletonList(fileId)), fileId);
            if (w.stream != null) {
                w.stream.redirectId = c.redirectId;
                w.stream.purchaseId = c.purchaseId;
            }
        } else {
            Parse.Page p = page(BASE + "/s/" + c.token + "/" + fileId);
            w.csrf = p.csrf;
            w.stream = Parse.stream(p.props, fileId);
        }
        if (w.stream == null || (w.stream.hls.isEmpty() && w.stream.file.isEmpty()))
            throw new Unavailable("Gumroad has no stream for this");
        return w;
    }

    /** Where Gumroad keeps these audio files just now, as {file id: [address]}. */
    private static JSONObject audioLinks(String token, List<String> fileIds) throws IOException {
        StringBuilder url = new StringBuilder(BASE + "/media_urls/" + token);
        for (String id : fileIds) url.append(url.indexOf("?") < 0 ? '?' : '&').append("file_ids%5B%5D=").append(URLEncoder.encode(id, "UTF-8"));
        try {
            return new JSONObject(open(url.toString()).body);
        } catch (JSONException e) {
            throw new Unreadable();
        }
    }

    /** The last purchase's links, used again for a few minutes. */
    private static final class Links {
        private String token = "";
        private long time;
        private volatile JSONObject data;

        JSONObject get(String of) {
            JSONObject now = data;
            return now != null && of.equals(token) && recent(time) ? now : null;
        }

        void keep(String of, JSONObject loaded) {
            Session.publish(() -> {
                token = of;
                time = System.currentTimeMillis();
                data = loaded;
            });
        }
    }

    private static final Links streams = new Links(), sounds = new Links();
    private static final int SOUNDS = 50; // audio files asked about at once

    /** The address of a video's original file, or empty. One request covers a whole purchase for a few minutes. */
    static synchronized String file(String token, String fileId) throws IOException {
        JSONObject known = streams.get(token);
        Parse.Stream s = known == null ? null : Parse.stream(known, fileId);
        if (s == null) {
            JSONObject loaded = page(BASE + "/s/" + token + "/" + fileId).props;
            streams.keep(token, loaded);
            s = Parse.stream(loaded, fileId);
        }
        return address(s);
    }

    /** The same for a video or audio file of a purchase that's been opened. */
    static synchronized String file(Content c, Video v) throws IOException {
        if (!v.audio) return file(c.token, v.id);
        JSONObject known = sounds.get(c.token);
        Parse.Stream s = known == null ? null : Parse.audio(known, v.id);
        if (s == null) {
            List<String> ids = new ArrayList<>();
            List<Video> all = c.videos();
            for (Video next : all.subList(Math.max(0, Content.indexOf(all, v.id)), all.size()))
                if (next.audio && ids.size() < SOUNDS) ids.add(next.id);
            JSONObject loaded = audioLinks(c.token, ids);
            sounds.keep(c.token, loaded);
            s = Parse.audio(loaded, v.id);
        }
        return address(s);
    }

    private static String address(Parse.Stream s) {
        return s == null ? "" : s.file.startsWith("/") ? BASE + s.file : s.file;
    }

    /** Tells Gumroad where you are, so its website and phone app continue from the same place. */
    static void savePosition(Watch w, String fileId, long posSec, long time) throws IOException {
        if (!w.session.valid() || w.stream.purchaseId.isEmpty()) return;
        try {
            Http.postJson(BASE + "/media_locations.json", w.csrf, new JSONObject()
                    .put("platform", "android")
                    .put("url_redirect_id", w.stream.redirectId)
                    .put("product_file_id", fileId)
                    .put("purchase_id", w.stream.purchaseId)
                    .put("location", posSec)
                    .put("consumed_at", Parse.iso(time))
                    .toString());
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    static void forget() {
        streams.data = sounds.data = null;
        contents.evictAll();
    }
}
