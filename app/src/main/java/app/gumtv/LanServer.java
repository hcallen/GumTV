package app.gumtv;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Answers one short request per connection. Anyone on the network can connect, so a request has a limited time in all,
 * only a few can wait, and closing drops the ones still open.
 */
final class LanServer implements Closeable {
    interface Answer {
        void to(InputStream in, OutputStream out) throws Exception;
    }

    private static final int THREADS = 4, WAITING = 16;
    private final ServerSocket server;
    private final Answer answer;
    private final long limitMs;
    private final Set<Socket> open = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(THREADS, THREADS, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(WAITING));
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor();

    LanServer(ServerSocket server, long limitMs, Answer answer) {
        this.server = server;
        this.limitMs = limitMs;
        this.answer = answer;
        Thread t = new Thread(this::serve, "sign-in-page");
        t.setDaemon(true);
        t.start();
    }

    private void serve() {
        while (!server.isClosed()) {
            Socket c = null;
            try {
                c = server.accept();
                Socket s = c;
                open.add(s);
                clock.schedule(() -> drop(s), limitMs, TimeUnit.MILLISECONDS);
                pool.execute(() -> answer(s));
                if (server.isClosed()) drop(s); // close() may have missed this one
            } catch (IOException | RejectedExecutionException e) {
                drop(c);
                if (!server.isClosed()) pause();
            }
        }
    }

    private void answer(Socket s) {
        try {
            answer.to(s.getInputStream(), s.getOutputStream());
        } catch (Exception | StackOverflowError ignored) { // a deeply nested message must not end the app
        } finally {
            drop(s);
        }
    }

    private void drop(Socket s) {
        if (s == null) return;
        open.remove(s);
        try {
            s.close();
        } catch (IOException ignored) {
        }
    }

    /** Too many connections: a moment for some to end, instead of trying again flat out. */
    private static void pause() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException ignored) {
        }
    }

    @Override
    public void close() throws IOException {
        server.close();
        pool.shutdown();
        clock.shutdownNow();
        for (Socket s : open) drop(s);
    }
}
