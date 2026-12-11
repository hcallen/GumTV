package app.gumtv;

import android.util.LruCache;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** The signed-in account's library, read from the same pages gumroad.com shows its owner. Call off the main thread. */
final class Gumroad {
    static final String BASE = BuildConfig.BASE;
    private static final LruCache<String, Content> contents = new LruCache<>(8);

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

    private static Parse.Page page(String url) throws IOException {
        Http.Reply r = Http.get(url);
        String path = new URL(r.url).getPath();
        if (path.startsWith("/login") || path.startsWith("/oauth/login") || path.startsWith("/two-factor")) throw new SignedOut();
        Parse.Page p;
        try {
            p = Parse.page(r.body);
        } catch (JSONException e) {
            throw new IOException("Gumroad sent a page GumTV can't read");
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

    /** The videos behind a purchase link, an update's page or a bundle's product. */
    static Content content(String url, String title) throws IOException {
        String token = Parse.token(new URL(url).getPath());
        Parse.Page p = page(token.isEmpty() ? url : BASE + "/d/" + token);
        if ("Posts/Show".equals(p.component)) {
            token = Parse.token(Parse.str(p.props, "download_url"));
            if (token.isEmpty()) throw new Unavailable("This update has no videos");
            p = page(BASE + "/d/" + token);
        }
        if (!"UrlRedirects/DownloadPage".equals(p.component)) throw new Unavailable("This purchase has no videos GumTV can open");
        Content c = Parse.content(p.props, title);
        if (c.token.isEmpty()) c.token = token;
        contents.put(c.token, c);
        return c;
    }

    /** The same, remembered from when it was last opened. */
    static Content cached(String token, String title) throws IOException {
        Content c = contents.get(token);
        return c != null ? c : content(BASE + "/d/" + token, title);
    }

    /** Whether there's anything to watch in a purchase, or in its updates. Null when that can't be told right now. */
    static Boolean hasVideos(Parse.Product p) throws SignedOut {
        Boolean known = Store.hasVideos(p.id);
        if (known != null) return known;
        try {
            Content c = content(p.url, p.title);
            News.look(p, c);
            boolean yes = !c.videos().isEmpty();
            int tries = 0;
            for (Content.Entry e : c.entries) {
                if (yes || e.type != Content.LINK) continue;
                if (++tries > 10) break;
                try {
                    yes = !content(e.url, e.title).videos().isEmpty();
                } catch (Unavailable ignored) { // an update without files
                }
            }
            Store.setHasVideos(p.id, yes);
            return yes;
        } catch (SignedOut e) {
            throw e;
        } catch (IOException e) {
            return null;
        }
    }

    /** Leaves out purchases without videos, looking inside a few at a time. Ones it can't tell about stay. */
    static void keepVideos(Parse.Library lib) throws IOException {
        List<Future<Boolean>> answers = new ArrayList<>();
        for (Parse.Product p : lib.products) answers.add(checks.submit(() -> hasVideos(p)));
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
        Parse.Stream stream;
        String csrf;
    }

    /** Fresh links for one video: they expire, so this is asked again each time it plays. */
    static Watch watch(String token, String fileId) throws IOException {
        Parse.Page p = page(BASE + "/s/" + token + "/" + fileId);
        Watch w = new Watch();
        w.csrf = p.csrf;
        w.stream = Parse.stream(p.props, fileId);
        if (w.stream == null || (w.stream.hls.isEmpty() && w.stream.file.isEmpty()))
            throw new Unavailable("Gumroad has no stream for this video");
        return w;
    }

    private static String linksToken = "";
    private static long linksTime;
    private static JSONObject links;

    /** The address of a video's original file, or empty. One request covers a whole purchase for a few minutes. */
    static synchronized String file(String token, String fileId) throws IOException {
        Parse.Stream s = token.equals(linksToken) && System.currentTimeMillis() - linksTime < 5 * 60_000 ? Parse.stream(links, fileId) : null;
        if (s == null) {
            links = page(BASE + "/s/" + token + "/" + fileId).props;
            linksToken = token;
            linksTime = System.currentTimeMillis();
            s = Parse.stream(links, fileId);
        }
        return s == null ? "" : s.file.startsWith("/") ? BASE + s.file : s.file;
    }

    /** Tells Gumroad where you are, so its website and phone app continue from the same place. */
    static void savePosition(Watch w, String fileId, long posSec) throws IOException {
        if (w.stream.purchaseId.isEmpty()) return;
        try {
            Http.postJson(BASE + "/media_locations.json", w.csrf, new JSONObject()
                    .put("platform", "android")
                    .put("url_redirect_id", w.stream.redirectId)
                    .put("product_file_id", fileId)
                    .put("purchase_id", w.stream.purchaseId)
                    .put("location", posSec)
                    .put("consumed_at", Parse.iso(System.currentTimeMillis()))
                    .toString());
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    static void forget() {
        contents.evictAll();
    }
}
