package app.gumtv;

import android.app.Activity;
import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.net.UnknownHostException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class App extends Application {
    private static App app;
    private static final ExecutorService pool = Executors.newFixedThreadPool(3);
    /** A check of the library can take minutes: apart from the pool, so opening and playing never wait for it. */
    private static final ExecutorService scans = Executors.newFixedThreadPool(2);
    private static final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        super.onCreate();
        app = this;
        Store.upgrade();
        try {
            android.net.http.HttpResponseCache.install(new File(getCacheDir(), "pictures"), 32L << 20);
        } catch (IOException ignored) {
        }
    }

    static App get() {
        return app;
    }

    interface Work<T> {
        T run() throws Exception;
    }

    interface Done<T> {
        void on(T result, Exception error);
    }

    /** Runs work in the background and answers on the main thread, unless the screen has closed. */
    static <T> void run(Activity a, Work<T> work, Done<T> done) {
        run(pool, a, work, done);
    }

    /** The same, for looking for new videos: it may wait for other scans. */
    static <T> void scan(Activity a, Work<T> work, Done<T> done) {
        run(scans, a, work, done);
    }

    private static <T> void run(ExecutorService on, Activity a, Work<T> work, Done<T> done) {
        Session session = Session.current();
        on.execute(Session.bind(() -> {
            T r = null;
            Exception err = null;
            try {
                r = work.run();
            } catch (Exception e) {
                err = e;
            }
            final T result = r;
            final Exception error = err;
            main.post(() -> {
                if (session.valid() && !a.isDestroyed() && !a.isFinishing()) done.on(result, error);
            });
        }));
    }

    static void background(Runnable r) {
        pool.execute(Session.bind(r));
    }

    /** Whether it's been long enough since the last time. A last time in the future is from before the clock was set right. */
    static boolean due(long last, long now, long every) {
        return now < last || now - last >= every;
    }

    static String explain(Exception e) {
        if (e instanceof UnknownHostException) return "No internet connection";
        if (e instanceof Http.HttpError) {
            int code = ((Http.HttpError) e).code;
            if (code == 404) return "Gumroad couldn't find this. It may have been removed or refunded";
            return "Gumroad answered with an error (" + code + ")";
        }
        return e.getMessage() == null ? "Something went wrong" : e.getMessage();
    }
}
