package app.gumtv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

public class HttpTest {
    /** A file server on this computer that keeps connections open, and counts them. */
    private static int connections(String answer, int requests, int code) throws Exception {
        AtomicInteger opened = new AtomicInteger();
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> {
                while (true) {
                    try {
                        Socket s = server.accept();
                        opened.incrementAndGet();
                        Thread one = new Thread(() -> serve(s, answer));
                        one.setDaemon(true);
                        one.start();
                    } catch (IOException closed) {
                        return;
                    }
                }
            });
            t.setDaemon(true);
            t.start();
            URL file = new URL("http://" + server.getInetAddress().getHostAddress() + ":" + server.getLocalPort() + "/file");
            for (int i = 0; i < requests; i++) {
                HttpURLConnection c = (HttpURLConnection) file.openConnection();
                c.setReadTimeout(5000);
                assertEquals(code, Http.finish(c));
                assertEquals("the date is still there", 1767225600000L, c.getLastModified());
            }
        }
        return opened.get();
    }

    private static void serve(Socket s, String answer) {
        try (Socket open = s) {
            BufferedReader in = new BufferedReader(new InputStreamReader(open.getInputStream(), StandardCharsets.US_ASCII));
            for (String line; (line = in.readLine()) != null;)
                if (line.isEmpty()) open.getOutputStream().write(answer.getBytes(StandardCharsets.US_ASCII));
        } catch (IOException gone) {
            // the test closed it
        }
    }

    private static final String DATE = "Last-Modified: Thu, 01 Jan 2026 00:00:00 GMT\r\n";

    @Test
    public void filesOnOneServerAreDatedOverOneConnection() throws Exception {
        assertEquals(1, connections("HTTP/1.1 206 Partial Content\r\n" + DATE + "Content-Length: 2\r\n\r\nab", 4, 206));
    }

    /** A server that ignores the range starts sending the whole file: nobody waits for that. */
    @Test
    public void aWholeFileIsNotRead() throws Exception {
        assertEquals(2, connections("HTTP/1.1 200 OK\r\n" + DATE + "Content-Length: 5000000\r\n\r\nab", 2, 200));
    }
}
