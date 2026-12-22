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
    final java.util.Map<String, Long> failed = Collections.synchronizedMap(new java.util.HashMap<>());
    private final ImageRequests<ImageView> requests = new ImageRequests<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    /** Stills are slow to make, so those not on the TV yet wait in their own line. */
    private final ExecutorService slow = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    void load(final String url, final ImageView iv, final int maxPx) {
        final String key = Session.current().key(url + "@" + maxPx);
        if (requests.shows(iv, key)) return;
        Long failedAt = url == null ? null : failed.get(url);
        if (url == null || url.isEmpty() || (failedAt != null && System.currentTimeMillis() - failedAt < 60_000)) {
            requests.bind(iv, key, false);
            iv.setImageDrawable(null);
            return;
        }
        Bitmap hit = cache.get(key);
        if (hit != null) {
            requests.bind(iv, key, false);
            show(iv, key, hit);
            return;
        }
        iv.setImageDrawable(null);
        if (pool.isShutdown()) return; // the screen is closing
        if (!requests.bind(iv, key, true)) return; // already on its way: shown on every card waiting for it
        fetch(pool, url, key, maxPx);
    }

    private void fetch(ExecutorService line, String url, String key, int maxPx) {
        try {
            line.execute(Session.bind(() -> {
                if (!requests.needed(key)) return;
                Bitmap bmp = null;
                try {
                    byte[] data = line == slow ? Stills.get(url) : data(url);
                    if (data == null) { // a still that has to be made
                        fetch(slow, url, key, maxPx);
                        return;
                    }
                    bmp = decode(data, maxPx);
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
                        for (ImageView v : waiting) show(v, key, result);
                });
            }));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            requests.finish(key);
        }
    }

    private void show(ImageView v, String key, Bitmap picture) {
        v.setImageBitmap(picture);
        requests.show(v, key);
    }

    /**
     * The picture, or null when it can't be shown or is a still that isn't on the TV yet: this never waits for one
     * to be made. Call off the main thread.
     */
    static Bitmap read(String url, int maxPx) throws java.io.IOException {
        byte[] data = data(url);
        return data == null ? null : decode(data, maxPx);
    }

    private static byte[] data(String url) throws java.io.IOException {
        return Stills.is(url) ? Stills.kept(url) : Http.getImage(url, 3 * 1024 * 1024);
    }

    private static Bitmap decode(byte[] data, int maxPx) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o);
        Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, fit(o.outWidth, o.outHeight, maxPx));
        if (b != null) b.setDensity(Bitmap.DENSITY_NONE); // the scaling below leaves a made-up one
        return b;
    }

    /** No bigger than it takes for the shorter side to be maxPx, which fills a square card and a wide one. */
    static BitmapFactory.Options fit(int width, int height, int maxPx) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        int sample = 1;
        if (maxPx > 0) {
            while (width / (sample * 2) >= maxPx && height / (sample * 2) >= maxPx / 2) sample *= 2;
        }
        o.inSampleSize = sample;
        int shorter = Math.min(width, height) / sample;
        if (maxPx > 0 && shorter > maxPx) {
            o.inScaled = true;
            o.inDensity = shorter;
            o.inTargetDensity = maxPx;
        }
        return o;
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
