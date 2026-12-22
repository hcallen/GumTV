package app.gumtv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.Locale;
import java.util.function.Supplier;

import io.nayuki.qrcodegen.QrCode;

/** The page for signing in from a phone or computer on the same network. It only runs while the sign-in screen is open. */
final class SignInServer {
    private static final int LIMIT_MS = 10_000, PHONE_MS = 3000;
    /** Where the page finds its icon, for the browser's tab and a phone's home screen. */
    static final String ICON = "/icon.png";
    /** Draws the icon. Tests put their own here. */
    static Supplier<byte[]> icons = SignInServer::appIcon;

    interface Listener {
        /** What was typed on the phone; on the main thread. */
        void onPhone(JSONObject message);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final LanCrypto crypto = new LanCrypto();
    private final Listener listener;
    private final LanServer server;
    private final String host;
    private String page;
    private byte[] icon;
    private volatile long asked = -PHONE_MS;
    private volatile String state = "{\"step\":\"loading\"}";

    SignInServer(Listener listener, ServerSocket server, String host) {
        this.listener = listener;
        this.host = host;
        this.server = new LanServer(server, LIMIT_MS, this::handle);
    }

    /** Null when the TV has no home-network address. */
    static SignInServer start(Listener l) {
        String ip = localIp();
        if (ip == null) return null;
        for (int port = 8080; port < 8090; port++) {
            ServerSocket s = null;
            try {
                s = new ServerSocket();
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(ip, port));
                return new SignInServer(l, s, ip + ":" + port);
            } catch (IOException taken) { // try the next
                try {
                    if (s != null) s.close();
                } catch (IOException ignored) {
                }
            }
        }
        return null;
    }

    String url() {
        return "http://" + host;
    }

    void state(String json) {
        state = json;
    }

    /** Whether a phone has the page open: it asks for the state about once a second. */
    boolean phone() {
        return SystemClock.elapsedRealtime() - asked < PHONE_MS;
    }

    /** Stays a few seconds longer, so the phone hears how it ended. */
    void stop(long delayMs) {
        main.postDelayed(this::close, delayMs);
    }

    void close() {
        try {
            server.close();
        } catch (IOException ignored) {
        }
    }

    private void handle(InputStream in, OutputStream out) throws Exception {
        String first = line(in);
        if (first == null) return;
        String[] request = first.split(" ");
        String path = request.length > 1 ? request[1].split("\\?", 2)[0] : "/";
        String hostHeader = "", origin = "", h;
        int length = 0, count = 0;
        while ((h = line(in)) != null && !h.isEmpty()) {
            if (++count > 64) return;
            String low = h.toLowerCase(Locale.ROOT);
            if (low.startsWith("host:")) hostHeader = h.substring(5).trim();
            if (low.startsWith("origin:")) origin = h.substring(7).trim();
            if (low.startsWith("content-length:")) length = Integer.parseInt(h.substring(15).trim());
        }
        // Only this page, opened by this address, may talk to the TV (no other website through the same browser).
        if (!hostHeader.equals(host) || !origin.isEmpty() && !origin.equals(url())) {
            send(out, "403 Forbidden", "text/plain", "Forbidden");
        } else if (request[0].equals("GET") && path.equals("/")) {
            send(out, "200 OK", "text/html; charset=utf-8", page());
        } else if (request[0].equals("GET") && (path.equals(ICON) || path.equals("/favicon.ico"))) { // some browsers only ask there
            send(out, "200 OK", "image/png", icon());
        } else if (request[0].equals("GET") && path.equals("/state")) {
            asked = SystemClock.elapsedRealtime();
            send(out, "200 OK", "application/json", state);
        } else if (request[0].equals("POST") && path.equals("/send") && length >= 0 && length <= 16 * 1024) {
            byte[] body = new byte[length];
            for (int n, at = 0; at < length; at += n) if ((n = in.read(body, at, length - at)) < 0) return;
            try {
                JSONObject o = new JSONObject(new String(body, StandardCharsets.UTF_8));
                JSONObject message = new JSONObject(crypto.open(o.getString("pub"), o.getString("data"), o.getString("seal")));
                main.post(() -> listener.onPhone(message));
                send(out, "200 OK", "application/json", "{}");
            } catch (JSONException | GeneralSecurityException e) {
                send(out, "400 Bad Request", "text/plain", "Unreadable");
            }
        } else {
            send(out, "404 Not Found", "text/plain", "Not found");
        }
    }

    private synchronized String page() throws IOException {
        if (page == null) page = new String(Http.read(App.get().getAssets().open("signin.html"), 1 << 20), StandardCharsets.UTF_8)
                .replace("{{P}}", LanCrypto.P_HEX).replace("{{PUB}}", crypto.publicHex());
        return page;
    }

    /** Drawn once for as long as the sign-in screen is open. */
    private synchronized byte[] icon() {
        if (icon == null) icon = icons.get();
        return icon;
    }

    /** The app's own icon, as the TV's home screen shows it. */
    private static byte[] appIcon() {
        int size = 192;
        Drawable d = App.get().getDrawable(R.mipmap.ic_launcher);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, size, size);
        d.draw(new Canvas(b));
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, png);
        b.recycle();
        return png.toByteArray();
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int ch;
        while ((ch = in.read()) >= 0 && ch != '\n') {
            if (b.size() > 8192) throw new IOException("Line too long");
            if (ch != '\r') b.write(ch);
        }
        return ch < 0 && b.size() == 0 ? null : b.toString("UTF-8");
    }

    private static void send(OutputStream out, String code, String type, String body) throws IOException {
        send(out, code, type, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(OutputStream out, String code, String type, byte[] b) throws IOException {
        out.write(("HTTP/1.1 " + code + "\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY"
                // Not for another website's page to load, the icon included: that would tell it GumTV's sign-in is open here.
                + "\r\nCross-Origin-Resource-Policy: same-origin\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(b);
        out.flush();
    }

    private static String localIp() {
        try {
            String fallback = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    if (a.isSiteLocalAddress()) return a.getHostAddress();
                    if (fallback == null) fallback = a.getHostAddress();
                }
            }
            return fallback;
        } catch (Exception e) {
            return null;
        }
    }

    static Bitmap qr(String text, int px) {
        QrCode q = QrCode.encodeText(text, QrCode.Ecc.MEDIUM);
        int border = 2, n = q.size + border * 2, scale = Math.max(1, px / n), size = n * scale;
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++)
                pixels[y * size + x] = q.getModule(x / scale - border, y / scale - border) ? 0xFF000000 : 0xFFFFFFFF;
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
    }
}
