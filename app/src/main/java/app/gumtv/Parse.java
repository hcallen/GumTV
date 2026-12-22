package app.gumtv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the data Gumroad's own pages carry (Inertia's data-page JSON). No Android classes, so it's unit tested. */
final class Parse {
    /** Gumroad hides the folder id in file links behind this placeholder; its own player swaps it back the same way. */
    private static final String GUID_PLACEHOLDER = "ef64f2fef0d6c776a337050020423fc0";
    private static final Pattern CSRF = Pattern.compile("<meta[^>]*name=\"csrf-token\"[^>]*content=\"([^\"]+)\"");
    private static final Pattern TOKEN = Pattern.compile("/(?:d|r|s)/([A-Za-z0-9_-]+)");
    private static final Pattern ENTITY = Pattern.compile("&(quot|amp|lt|gt|apos|#\\d{1,7}|#x[0-9a-fA-F]{1,6});");

    /** What Gumroad counts as audio, without WMA, which the player can't open. */
    private static final Set<String> AUDIO = new HashSet<>(Arrays.asList("mp3", "aac", "wav", "m4a", "flac"));

    private Parse() {}

    static final class Page {
        String component = "";
        JSONObject props = new JSONObject();
        String csrf = "";
    }

    static final class Product {
        String id = "", title = "", creator = "", thumb = "", variants = "", url = "";
        boolean membership;
    }

    static final class Library {
        final List<Product> products = new ArrayList<>();
        int page = 1, pages = 1;
    }

    static final class Stream {
        String redirectId = "", purchaseId = "";
        /** The adaptive stream, when Gumroad made one; otherwise empty. */
        String hls = "";
        /** The original file. */
        String file = "";
        final List<String[]> captions = new ArrayList<>(); // {path, label}
    }

    static Page page(String html) throws JSONException {
        Page p = new Page();
        Matcher m = CSRF.matcher(html);
        if (m.find()) p.csrf = unescape(m.group(1));
        String json = null;
        int at = html.indexOf("data-page=\"{");
        if (at >= 0) {
            int from = at + "data-page=\"".length();
            int to = html.indexOf('"', from);
            if (to > 0) json = unescape(html.substring(from, to));
        } else {
            at = html.indexOf("<script data-page=");
            int from = at < 0 ? -1 : html.indexOf('>', at) + 1;
            int to = from <= 0 ? -1 : html.indexOf("</script>", from);
            if (to > 0) json = html.substring(from, to);
        }
        if (json == null) throw new JSONException("No page data");
        JSONObject o = new JSONObject(json);
        p.component = str(o, "component");
        if (o.optJSONObject("props") != null) p.props = o.optJSONObject("props");
        return p;
    }

    static String unescape(String s) {
        if (s.indexOf('&') < 0) return s;
        Matcher m = ENTITY.matcher(s);
        StringBuilder out = new StringBuilder(s.length());
        int last = 0;
        while (m.find()) {
            out.append(s, last, m.start());
            String e = m.group(1);
            switch (e) {
                case "quot": out.append('"'); break;
                case "amp": out.append('&'); break;
                case "lt": out.append('<'); break;
                case "gt": out.append('>'); break;
                case "apos": out.append('\''); break;
                default:
                    int code = e.startsWith("#x") ? Integer.parseInt(e.substring(2), 16) : Integer.parseInt(e.substring(1));
                    if (Character.isValidCodePoint(code)) out.appendCodePoint(code);
            }
            last = m.end();
        }
        return out.append(s, last, s.length()).toString();
    }

    /** org.json turns a JSON null into the text "null"; this turns it into "". */
    static String str(JSONObject o, String key) {
        return o == null || o.isNull(key) ? "" : o.optString(key, "");
    }

    static String token(String url) {
        Matcher m = TOKEN.matcher(url == null ? "" : url);
        return m.find() ? m.group(1) : "";
    }

    static Library library(JSONObject props) {
        Library lib = new Library();
        JSONObject pg = props.optJSONObject("pagination");
        if (pg != null) {
            lib.page = pg.optInt("page", 1);
            lib.pages = pg.optInt("pages", 1);
        }
        JSONArray a = props.optJSONArray("results");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject r = a.optJSONObject(i);
            JSONObject product = r == null ? null : r.optJSONObject("product");
            JSONObject purchase = r == null ? null : r.optJSONObject("purchase");
            if (product == null || purchase == null || str(purchase, "download_url").isEmpty()) continue;
            Product p = new Product();
            p.id = str(purchase, "id");
            p.url = str(purchase, "download_url");
            p.variants = str(purchase, "variants");
            p.title = str(product, "name");
            p.membership = "membership".equals(str(product, "native_type"));
            p.thumb = str(product, "thumbnail_url");
            p.creator = str(product.optJSONObject("creator"), "name");
            lib.products.add(p);
        }
        return lib;
    }

    static Content content(JSONObject props, String fallbackTitle) {
        Content c = new Content();
        c.token = str(props, "token");
        JSONObject purchase = props.optJSONObject("purchase");
        c.title = fallbackTitle == null || fallbackTitle.isEmpty() ? str(purchase, "product_name") : fallbackTitle;
        c.seller = str(purchase, "seller_name");
        c.redirectId = str(props, "redirect_id");
        c.purchaseId = str(purchase, "id");
        JSONObject content = props.optJSONObject("content");
        if (content == null) return c;

        JSONArray items = content.optJSONArray("content_items");
        Map<String, Video> videos = new LinkedHashMap<>();
        collect(items, videos);
        Set<String> placed = new HashSet<>();

        JSONArray pages = content.optJSONArray("rich_content_pages");
        for (int i = 0; pages != null && i < pages.length(); i++) {
            JSONObject page = pages.optJSONObject(i);
            if (page == null) continue;
            List<Content.Entry> found = new ArrayList<>();
            walk(page.opt("description"), videos, placed, found);
            if (found.isEmpty()) continue;
            String title = str(page, "title").trim();
            if (pages.length() > 1) {
                c.entries.add(Content.Entry.folder(title, found));
            } else {
                if (!title.isEmpty()) c.entries.add(Content.Entry.header(title));
                c.entries.addAll(found);
            }
        }

        // Files the pages don't mention, or a product without pages.
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            if ("folder".equals(str(it, "type"))) {
                Map<String, Video> inside = new LinkedHashMap<>();
                collect(it.optJSONArray("children"), inside);
                List<Content.Entry> found = new ArrayList<>();
                for (Video v : inside.values()) if (placed.add(v.id)) found.add(Content.Entry.video(videos.get(v.id)));
                if (found.isEmpty()) continue;
                c.entries.add(Content.Entry.folder(str(it, "name"), found));
            } else {
                Video v = videos.get(str(it, "id"));
                if (v != null && placed.add(v.id)) c.entries.add(Content.Entry.video(v));
            }
        }

        Content.number(c.entries);
        links(c, content.optJSONArray("bundle_products"), "In this bundle", "url");
        links(c, content.optJSONArray("posts"), "Updates", "view_url");
        return c;
    }

    private static void links(Content c, JSONArray a, String header, String urlKey) {
        boolean first = true;
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            String url = str(o, urlKey);
            if (!url.startsWith("https://")) continue;
            if (first) c.entries.add(Content.Entry.header(header));
            first = false;
            Content.Entry e = Content.Entry.link(str(o, "name"), url);
            e.time = time(str(o, "action_at"));
            c.entries.add(e);
        }
    }

    private static void collect(JSONArray items, Map<String, Video> out) {
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            if (it.optJSONArray("children") != null) {
                collect(it.optJSONArray("children"), out);
                continue;
            }
            boolean audio = str(it, "stream_url").isEmpty();
            if (audio && !AUDIO.contains(str(it, "extension").toLowerCase(Locale.ROOT))) continue; // nothing to play
            Video v = new Video(str(it, "id"), str(it, "file_name"));
            v.audio = audio;
            v.thumb = str(it, "thumbnail_url");
            v.durationSec = it.optLong("duration", it.optLong("content_length", 0));
            JSONObject at = it.optJSONObject("latest_media_location");
            if (at != null) {
                v.remotePosSec = (long) at.optDouble("location", 0);
                v.remoteTime = time(str(at, "timestamp"));
            }
            out.put(v.id, v);
        }
    }

    /** Finds the videos, audio and folders in a page's rich text. */
    private static void walk(Object node, Map<String, Video> videos, Set<String> placed, List<Content.Entry> out) {
        if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) walk(a.opt(i), videos, placed, out);
            return;
        }
        if (!(node instanceof JSONObject)) return;
        JSONObject o = (JSONObject) node;
        String type = str(o, "type");
        JSONObject attrs = o.optJSONObject("attrs");
        if ("fileEmbed".equals(type)) {
            Video v = videos.get(str(attrs, "id"));
            if (v != null && placed.add(v.id)) out.add(Content.Entry.video(v));
            return;
        }
        if ("fileEmbedGroup".equals(type)) {
            List<Content.Entry> inside = new ArrayList<>();
            walk(o.opt("content"), videos, placed, inside);
            if (inside.isEmpty()) return;
            out.add(Content.Entry.folder(str(attrs, "name"), inside));
            return;
        }
        walk(o.opt("content"), videos, placed, out);
    }

    /** The links for one video on its watch page, or null when the page doesn't list it. */
    static Stream stream(JSONObject props, String fileId) {
        JSONArray list = props.optJSONArray("playlist");
        for (int i = 0; list != null && i < list.length(); i++) {
            JSONObject v = list.optJSONObject(i);
            if (v == null || !fileId.equals(str(v, "external_id"))) continue;
            Stream s = new Stream();
            s.redirectId = str(props, "url_redirect_id");
            s.purchaseId = str(props, "purchase_id");
            String guid = str(v, "guid");
            JSONArray sources = v.optJSONArray("sources");
            for (int j = 0; sources != null && j < sources.length(); j++) {
                if (sources.isNull(j)) continue;
                String src = sources.optString(j);
                if (!guid.isEmpty()) src = src.replace(GUID_PLACEHOLDER, guid);
                String path = src.split("\\?", 2)[0];
                if (path.endsWith(".m3u8")) s.hls = src;
                else if (!path.endsWith(".smil") && !src.isEmpty()) s.file = src;
            }
            JSONArray tracks = v.optJSONArray("tracks");
            for (int j = 0; tracks != null && j < tracks.length(); j++) {
                JSONObject t = tracks.optJSONObject(j);
                if (!str(t, "file").isEmpty()) s.captions.add(new String[]{str(t, "file"), str(t, "label")});
            }
            return s;
        }
        return null;
    }

    /** The same for audio, from Gumroad's answer about its links. Null when it isn't listed. */
    static Stream audio(JSONObject links, String fileId) {
        JSONArray urls = links.optJSONArray(fileId);
        if (urls == null || urls.isNull(0)) return null;
        Stream s = new Stream();
        s.file = urls.optString(0);
        return s;
    }

    /** "2026-01-02T03:04:05.678Z" to epoch ms; 0 when unreadable. */
    static long time(String iso) {
        if (iso.length() < 19) return 0;
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        try {
            return f.parse(iso.substring(0, 19)).getTime();
        } catch (ParseException e) {
            return 0;
        }
    }

    static String iso(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(ms);
    }

    /** Gumroad's own rule: the last 30 seconds (or 5% of a short video) count as finished. */
    static boolean finished(long posSec, long durationSec) {
        return durationSec > 0 && posSec >= durationSec - Math.min(30, durationSec * 0.05);
    }

    static String clock(long sec) {
        sec = Math.max(0, sec);
        return sec >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60)
                : String.format(Locale.US, "%d:%02d", sec / 60, sec % 60);
    }
}
