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

    private static HttpURLConnection connect(URL url) throws IOException {
        if (!"https".equals(url.getProtocol()) && !BuildConfig.DEBUG) throw new IOException("Not a secure address");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent", UA);
        return c;
    }

    /** A page, following redirects. Each hop gets only the cookies that belong to its own address. */
    static Reply get(String address) throws IOException {
        CookieManager jar = CookieManager.getInstance();
        URL url = new URL(address);
        for (int i = 0; i < 8; i++) {
            HttpURLConnection c = connect(url);
            try {
                c.setUseCaches(false);
                c.setRequestProperty("Accept", "text/html,application/xhtml+xml");
                String cookies = cookies(jar, url);
                if (cookies != null) c.setRequestProperty("Cookie", cookies);
                int code = c.getResponseCode();
                keepCookies(c, url, jar);
                if (code >= 300 && code < 400) {
                    String to = c.getHeaderField("Location");
                    if (to == null) throw new IOException("Redirect without an address");
                    url = new URL(url, to);
                    continue;
                }
                if (code >= 400) throw new HttpError(code);
                Reply r = new Reply();
                r.url = url.toString();
                r.body = new String(read(c.getInputStream(), 16 << 20), StandardCharsets.UTF_8);
                return r;
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("Too many redirects");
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
        URL url = new URL(address);
        for (int i = 0; i < 5; i++) {
            HttpURLConnection c = connect(url);
            c.setUseCaches(cached);
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                url = new URL(url, c.getHeaderField("Location"));
                c.disconnect();
                continue;
            }
            if (code >= 400) {
                c.disconnect();
                throw new HttpError(code);
            }
            return read(c.getInputStream(), maxBytes);
        }
        throw new IOException("Too many redirects");
    }

    /** When a file was uploaded (epoch ms), or 0 when its server doesn't say. Fetches two bytes of it. */
    static long uploaded(String address) throws IOException {
        HttpURLConnection c = peek(address);
        try {
            if (c.getResponseCode() >= 400) throw new HttpError(c.getResponseCode());
            return c.getLastModified();
        } finally {
            c.disconnect();
        }
    }

    /** Whether a file can be fetched: the system's frame reader retries a missing one for many seconds. */
    static boolean reachable(String address) throws IOException {
        HttpURLConnection c = peek(address);
        try {
            return c.getResponseCode() < 400;
        } finally {
            c.disconnect();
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
