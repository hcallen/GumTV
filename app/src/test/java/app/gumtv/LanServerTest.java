package app.gumtv;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** A client here sends one line; "deep" makes the answer recurse until the stack is full, anything else is echoed. */
public class LanServerTest {
    private final List<Socket> clients = new ArrayList<>();
    private LanServer server;
    private int port;

    private void start(long limitMs) throws IOException {
        ServerSocket s = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        port = s.getLocalPort();
        server = new LanServer(s, limitMs, (in, out) -> {
            int c = in.read();
            if (c == 'd') deep(1);
            for (; c >= 0 && c != '\n'; c = in.read()) out.write(c);
        });
    }

    private static int deep(int n) {
        return deep(n + 1) + 1;
    }

    private Socket client(String sends) throws IOException {
        Socket s = new Socket(InetAddress.getLoopbackAddress(), port);
        s.setSoTimeout(5000);
        clients.add(s);
        s.getOutputStream().write(sends.getBytes());
        return s;
    }

    private static String answer(Socket s) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c; (c = s.getInputStream().read()) >= 0; ) b.append((char) c);
        return b.toString();
    }

    @After
    public void close() throws IOException {
        for (Socket s : clients) s.close();
        server.close();
    }

    @Test
    public void aMessageThatOverflowsTheStackDoesNotEndTheApp() throws Exception {
        AtomicReference<Throwable> died = new AtomicReference<>();
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> died.set(e));
        try {
            start(5000);
            assertEquals("", answer(client("deep\n")));
            assertEquals("hello", answer(client("hello\n")));
            assertNull(died.get());
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before);
        }
    }

    /** Each byte arrives well within any wait for the next one, so only a limit on the whole request ends these. */
    @Test
    public void clientsThatTrickleBytesDoNotKeepThePhoneOut() throws Exception {
        start(400);
        List<Socket> slow = new ArrayList<>();
        for (int i = 0; i < 4; i++) slow.add(client("x"));
        Thread trickle = new Thread(() -> {
            try {
                while (true) {
                    for (Socket s : slow) if (!s.isClosed()) s.getOutputStream().write('x');
                    Thread.sleep(50);
                }
            } catch (IOException | InterruptedException ended) {
            }
        });
        trickle.setDaemon(true);
        trickle.start();
        long start = System.nanoTime();
        // The limit covers its wait for a thread too, and can cut an answer short, so the phone asks again, as its page does.
        String got = "";
        while (!got.equals("phone") && System.nanoTime() - start < TimeUnit.SECONDS.toNanos(4)) {
            try {
                got = answer(client("phone\n"));
            } catch (IOException dropped) {
                Thread.sleep(50);
            }
        }
        trickle.interrupt();
        assertEquals("phone", got);
    }

    @Test
    public void closingDropsOpenConnections() throws Exception {
        CountDownLatch reading = new CountDownLatch(1), ended = new CountDownLatch(1);
        ServerSocket s = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        port = s.getLocalPort();
        server = new LanServer(s, 60_000, (in, out) -> {
            reading.countDown();
            try {
                in.read();
            } finally {
                ended.countDown();
            }
        });
        client("");
        assertTrue(reading.await(5, TimeUnit.SECONDS));
        server.close();
        assertTrue(ended.await(2, TimeUnit.SECONDS));
    }
}
