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
        Session session = Session.current();
        pool.execute(Session.bind(() -> {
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
