package app.gumtv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Minimal picture loader: background download, downsampling, memory cache. */
final class ImageLoader {
    /** One cache for every screen (each used to keep its own 24 MB), sized to what the device allows. */
    private static final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(
            (int) Math.min(32L << 20, Runtime.getRuntime().maxMemory() / 6)) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    private final java.util.Map<String, Long> failed = Collections.synchronizedMap(new java.util.HashMap<>());
    private final ImageRequests<ImageView> requests = new ImageRequests<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    /** Stills are slow to make, so they wait in their own line. */
    private final ExecutorService slow = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    void load(final String url, final ImageView iv, final int maxPx) {
        final String key = Session.current().key(url + "@" + maxPx);
        Long failedAt = url == null ? null : failed.get(url);
        if (url == null || url.isEmpty() || (failedAt != null && System.currentTimeMillis() - failedAt < 60_000)) {
            requests.bind(iv, key, false);
            iv.setImageDrawable(null);
            return;
        }
        Bitmap hit = cache.get(key);
        if (hit != null) {
            requests.bind(iv, key, false);
            iv.setImageBitmap(hit);
            return;
        }
        iv.setImageDrawable(null);
        if (pool.isShutdown()) return; // the screen is closing
        if (!requests.bind(iv, key, true)) return; // already on its way: shown on every card waiting for it
        try {
            (Stills.is(url) ? slow : pool).execute(Session.bind(() -> {
                if (!requests.needed(key)) return;
                Bitmap bmp = null;
                try {
                    bmp = read(url, maxPx);
                } catch (Exception | OutOfMemoryError ignored) {
                }
                final Bitmap result = bmp;
                Session.publish(() -> {
                    if (result == null) failed.put(url, System.currentTimeMillis());
                    else cache.put(key, result);
                });
                main.post(() -> {
                    java.util.List<ImageView> waiting = requests.finish(key);
                    if (result != null && !pool.isShutdown())
                        for (ImageView v : waiting) v.setImageBitmap(result);
                });
            }));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            requests.finish(key);
        }
    }

    /** The picture, at least maxPx wide when it's that big; null when it can't be shown. Call off the main thread. */
    static Bitmap read(String url, int maxPx) throws java.io.IOException, InterruptedException {
        byte[] data = Stills.is(url) ? Stills.get(url) : Http.getImage(url, 3 * 1024 * 1024);
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        int sample = 1;
        if (maxPx > 0) {
            while (o.outWidth / (sample * 2) >= maxPx && o.outHeight / (sample * 2) >= maxPx / 2) sample *= 2;
        }
        o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }

    static void forget() {
        cache.evictAll();
    }

    void shutdown() {
        main.removeCallbacksAndMessages(null);
        pool.shutdownNow();
        slow.shutdownNow();
    }
}
