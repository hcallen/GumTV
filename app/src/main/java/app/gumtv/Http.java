package app.gumtv;

import android.webkit.CookieManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Plain HTTPS requests that share Android's cookie jar with the sign-in page. */
final class Http {
    static final String UA = "GumTV/" + BuildConfig.VERSION_NAME + " (Android TV)";

    private Http() {}

    static final class HttpError extends IOException {
        final int code;

        HttpError(int code) {
            super("HTTP " + code);
            this.code = code;
        }
    }

    static final class Reply {
        String url;
        String body;
    }

    static HttpURLConnection connect(URL url) throws IOException {
        if (!"https".equals(url.getProtocol()) && !BuildConfig.DEBUG) throw new IOException("Not a secure address");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent", UA);
        return c;
    }

    interface Ask {
        /** The request for one address, or null to go no further. */
        HttpURLConnection of(URL url) throws IOException;
    }

    /** Where redirects led, and the answer there (null when that address wasn't asked). Whoever gets it reads and disconnects it. */
    record End(URL url, HttpURLConnection answer) {}

    /** Follows redirects one address at a time, so each gets a request of its own: its own cookies, or none. heard is told every answer. */
    static End follow(String address, int most, Ask ask, BiConsumer<HttpURLConnection, URL> heard) throws IOException {
        URL url = new URL(address);
        for (int i = 0; i < most; i++) {
            HttpURLConnection c = ask.of(url);
            if (c == null) return new End(url, null);
            boolean last = false;
            try {
                int code = c.getResponseCode();
                heard.accept(c, url);
                String to = code >= 300 && code < 400 ? c.getHeaderField("Location") : null;
                if (to == null) {
                    last = true;
                    return new End(url, c);
                }
                url = new URL(url, to);
            } finally {
                if (!last) c.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    /** A page, following redirects. Each hop gets only the cookies that belong to its own address. */
    static Reply get(String address) throws IOException {
        CookieManager jar = CookieManager.getInstance();
        End end = follow(address, 8, url -> {
            String cookies = cookies(jar, url);
            HttpURLConnection c = connect(url);
            c.setUseCaches(false);
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml");
            if (cookies != null) c.setRequestProperty("Cookie", cookies);
            return c;
        }, (c, url) -> keepCookies(c, url, jar));
        HttpURLConnection c = end.answer();
        try {
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) throw new IOException("Redirect without an address");
            if (code >= 400) throw new HttpError(code);
            Reply r = new Reply();
            r.url = end.url().toString();
            r.body = new String(read(c.getInputStream(), 16 << 20), StandardCharsets.UTF_8);
            return r;
        } finally {
            c.disconnect();
        }
    }

    static String postJson(String address, String csrf, String json) throws IOException {
        CookieManager jar = CookieManager.getInstance();
        URL url = new URL(address);
        HttpURLConnection c = connect(url);
        try {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("X-CSRF-Token", csrf);
            String cookies = cookies(jar, url);
            if (cookies != null) c.setRequestProperty("Cookie", cookies);
            try (OutputStream out = c.getOutputStream()) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            keepCookies(c, url, jar);
            if (code >= 300) throw new HttpError(code);
            return new String(read(c.getInputStream(), 1 << 20), StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    private static String cookies(CookieManager jar, URL url) throws IOException {
        String value = jar.getCookie(url.toString());
        if (!Session.current().valid()) throw new Gumroad.SignedOut();
        return value;
    }

    private static void keepCookies(HttpURLConnection c, URL url, CookieManager jar) {
        for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet())
            if ("Set-Cookie".equalsIgnoreCase(h.getKey()))
                for (String v : h.getValue()) Session.publish(() -> jar.setCookie(url.toString(), v));
    }

    /** A picture, from the disk cache when its server allows. Never sends cookies. */
    static byte[] getImage(String address, int maxBytes) throws IOException {
        return download(address, maxBytes, true);
    }

    /** A file from anywhere, following redirects. Never sends cookies. */
    static byte[] download(String address, int maxBytes, boolean cached) throws IOException {
        HttpURLConnection c = follow(address, 5, url -> {
            HttpURLConnection hop = connect(url);
            hop.setUseCaches(cached);
            return hop;
        }, (hop, url) -> {}).answer();
        int code = c.getResponseCode();
        if (code >= 400) {
            c.disconnect();
            throw new HttpError(code);
        }
        return read(c.getInputStream(), maxBytes);
    }

    /** When a file was uploaded (epoch ms), or 0 when its server doesn't say. Fetches two bytes of it. */
    static long uploaded(String address) throws IOException {
        HttpURLConnection c = peek(address);
        int code = finish(c);
        if (code >= 400) throw new HttpError(code);
        return c.getLastModified();
    }

    /** Whether a file can be fetched: the system's frame reader retries a missing one for many seconds. */
    static boolean reachable(String address) throws IOException {
        return finish(peek(address)) < 400;
    }

    /** The answer's code. Reads the two bytes when only they came: that leaves the connection open for the next file. */
    static int finish(HttpURLConnection c) throws IOException {
        try {
            int code = c.getResponseCode(), length = c.getContentLength();
            if (code == 206 && length >= 0 && length <= 2) read(c.getInputStream(), length);
            return code;
        } finally {
            c.disconnect(); // closes only a connection that's still sending
        }
    }

    private static HttpURLConnection peek(String address) throws IOException {
        HttpURLConnection c = connect(new URL(address));
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("Range", "bytes=0-1");
        return c;
    }

    static byte[] read(InputStream in, int max) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
            byte[] buf = new byte[16384];
            int n;
            while ((n = s.read(buf)) > 0) {
                if (out.size() + n > max) throw new IOException("Response too large");
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
