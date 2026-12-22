package app.gumtv;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The sign-in page's own server, asked as a browser asks it. The icon is a stand-in: the real one needs Android to draw it. */
public class SignInServerTest {
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 1, 2, (byte) 0xFF};
    private final AtomicInteger drawn = new AtomicInteger();
    private final Supplier<byte[]> real = SignInServer.icons;
    private ServerSocket socket;
    private SignInServer server;
    private String host;

    @Before
    public void start() throws IOException {
        socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        host = "127.0.0.1:" + socket.getLocalPort();
        SignInServer.icons = () -> {
            drawn.incrementAndGet();
            return PNG;
        };
        server = new SignInServer(message -> {}, socket, host);
    }

    @After
    public void stop() throws IOException {
        SignInServer.icons = real;
        server.close();
    }

    /** The answer's head as text, and its body as it came. */
    private Object[] get(String path, String asHost) throws IOException {
        try (Socket s = new Socket(InetAddress.getLoopbackAddress(), socket.getLocalPort())) {
            s.setSoTimeout(5000);
            s.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: " + asHost + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            InputStream in = s.getInputStream();
            for (int c; (c = in.read()) >= 0; ) all.write(c);
            byte[] b = all.toByteArray();
            String text = new String(b, StandardCharsets.ISO_8859_1);
            int end = text.indexOf("\r\n\r\n");
            return new Object[]{text.substring(0, end), Arrays.copyOfRange(b, end + 4, b.length)};
        }
    }

    /** Every icon the page itself names in its head. */
    private static List<String> iconsOfThePage() throws IOException {
        String page = new String(Files.readAllBytes(Paths.get("src/main/assets/signin.html")), StandardCharsets.UTF_8);
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("<link rel=\"(?:icon|apple-touch-icon)\"[^>]*href=\"([^\"]+)\"").matcher(page.substring(0, page.indexOf("</head>")));
        while (m.find()) out.add(m.group(1));
        return out;
    }

    @Test
    public void thePageNamesAnIconForTheTabAndForAPhonesHomeScreenAndTheServerHasThem() throws IOException {
        List<String> icons = iconsOfThePage();
        assertEquals("one for the tab, one for a phone's home screen", 2, icons.size());
        for (String path : icons) {
            Object[] answer = get(path, host);
            assertTrue((String) answer[0], ((String) answer[0]).startsWith("HTTP/1.1 200 OK"));
            assertTrue((String) answer[0], ((String) answer[0]).contains("Content-Type: image/png"));
            assertTrue(((String) answer[0]).contains("Content-Length: " + PNG.length));
            assertArrayEquals("byte for byte: it isn't text", PNG, (byte[]) answer[1]);
        }
    }

    @Test
    public void theIconIsDrawnOnceHoweverOftenItIsAskedFor() throws IOException {
        assertEquals("not before anyone asks", 0, drawn.get());
        get(SignInServer.ICON, host);
        get(SignInServer.ICON, host);
        get(SignInServer.ICON + "?v=2", host);
        assertEquals(1, drawn.get());
    }

    /** As for the rest of the page: another website can't reach the TV through the browser under another name. */
    @Test
    public void theIconIsOnlyGivenUnderTheTvsOwnAddress() throws IOException {
        assertTrue(((String) get(SignInServer.ICON, "evil.example")[0]).startsWith("HTTP/1.1 403"));
        assertEquals(0, drawn.get());
        assertTrue("something else", ((String) get("/icon.svg", host)[0]).startsWith("HTTP/1.1 404"));
    }

    /** A page elsewhere that tries the TV's address as a picture would otherwise learn that GumTV's sign-in is open. */
    @Test
    public void anotherWebsitesPageMayNotLoadTheIconOrThePage() throws IOException {
        for (String path : new String[]{SignInServer.ICON, "/favicon.ico", "/state"})
            assertTrue(path, ((String) get(path, host)[0]).contains("Cross-Origin-Resource-Policy: same-origin"));
    }

    @Test
    public void aBrowserThatLooksWhereIconsUsuallyAreFindsItToo() throws IOException {
        Object[] answer = get("/favicon.ico", host);
        assertTrue((String) answer[0], ((String) answer[0]).startsWith("HTTP/1.1 200 OK"));
        assertArrayEquals(PNG, (byte[]) answer[1]);
    }
}
