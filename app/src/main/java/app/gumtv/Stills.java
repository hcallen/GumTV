package app.gumtv;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Pictures for videos whose creator didn't add one: a frame from the original file, kept on the TV.
 * Only the file is opened, never the stream, because Gumroad counts opening the stream as watching.
 */
final class Stills {
    private static final String SCHEME = "still:";
    private static final int WIDTH = 480;
    private static final Object one = new Object(), gate = new Object();
    private static boolean playing;
    /** How often the player has started: work begun before the last time makes way for it. */
    private static int plays;

    private Stills() {}

    /** The picture to ask ImageLoader for: its own, a still, or for audio the purchase's cover. */
    static String of(String token, Video v, String cover) {
        return !v.thumb.isEmpty() ? v.thumb : v.audio ? cover : SCHEME + token + ":" + v.durationSec + ":" + v.id;
    }

    /** One that's already been made, or the picture given, or one to make when there's neither. */
    static String orElse(Store.Watched w, String thumb) {
        return !w.audio && (thumb.isEmpty() || file(w.fileId).length() > 0) ? SCHEME + w.token + ":" + w.duration + ":" + w.fileId : thumb;
    }

    static boolean is(String url) {
        return url != null && url.startsWith(SCHEME);
    }

    /** Leaves the network and the video decoder to the player. */
    static void playing(boolean now) {
        synchronized (gate) {
            playing = now;
            if (now) plays++;
            gate.notifyAll();
        }
    }

    static void forget() {
        File[] all = folder().listFiles();
        for (int i = 0; all != null && i < all.length; i++) all[i].delete();
    }

    private static File folder() {
        File f = new File(App.get().getCacheDir(), "stills");
        f.mkdirs();
        return f;
    }

    private static File file(String videoId) {
        return new File(folder(), videoId.replaceAll("[^A-Za-z0-9_=-]", "_") + ".jpg");
    }

    /** One that's on the TV already, or null. */
    static byte[] kept(String url) throws IOException {
        File f = file(parts(url)[2]);
        return f.length() > 0 ? read(f) : null;
    }

    /** Token, length in seconds and video. */
    private static String[] parts(String url) {
        return url.substring(SCHEME.length()).split(":", 3);
    }

    /** A JPEG, made now if need be. An empty file marks a video that gave none; it's tried again after a day. */
    static byte[] get(String url) throws IOException, InterruptedException {
        byte[] kept = kept(url); // without waiting for one that's being made
        if (kept != null) return kept;
        String[] p = parts(url);
        File f = file(p[2]);
        synchronized (one) {
            kept = kept(url);
            if (kept != null) return kept;
            if (p[0].isEmpty() || f.exists() && System.currentTimeMillis() - f.lastModified() < News.DAY) throw new IOException("No still");
            byte[] jpeg = betweenPlays(stop -> make(p[0], p[2], Long.parseLong(p[1]), stop));
            File part = new File(f.getPath() + ".part");
            try (FileOutputStream out = new FileOutputStream(part)) {
                out.write(jpeg);
                out.getFD().sync(); // or a power cut could leave an empty file, which means "none"
            }
            synchronized (Session.class) {
                if (!Session.current().valid() || !part.renameTo(f)) {
                    part.delete();
                    throw new IOException("Can't keep the still");
                }
            }
            if (jpeg.length == 0) throw new IOException("No still");
            return jpeg;
        }
    }

    interface Attempt {
        /** Null when it stopped for the player. */
        byte[] make(BooleanSupplier stop) throws IOException;
    }

    /** Waits until nothing plays, and starts again later when the player interrupts. */
    static byte[] betweenPlays(Attempt work) throws IOException, InterruptedException {
        while (true) {
            int begun;
            synchronized (gate) {
                while (playing) gate.wait();
                begun = plays;
            }
            byte[] made = work.make(() -> {
                synchronized (gate) {
                    return plays != begun;
                }
            });
            if (made != null) return made;
        }
    }

    /** A JPEG, empty when the video gives none, or null when it stopped for the player. */
    private static byte[] make(String token, String id, long seconds, BooleanSupplier stop) throws IOException {
        String from = Gumroad.file(token, id);
        if (stop.getAsBoolean()) return null;
        if (from.isEmpty() || !Http.reachable(from)) return new byte[0];
        Bitmap b = stop.getAsBoolean() ? null : frame(from, seconds, stop);
        if (b == null) return stop.getAsBoolean() ? null : new byte[0];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 80, out);
        return out.toByteArray();
    }

    /** Files.readAllBytes would need Android 8. */
    private static byte[] read(File f) throws IOException {
        byte[] all = new byte[(int) f.length()];
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            in.readFully(all);
        }
        return all;
    }

    /**
     * A frame a little way in, past the titles; another from further on when that one's nearly blank.
     * Android can't cut short a step it has begun, so it stops for the player between them.
     */
    private static Bitmap frame(String url, long seconds, BooleanSupplier stop) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(url, Collections.singletonMap("User-Agent", Http.UA));
            return pick(() -> at(r, seconds > 0 ? Math.min(60, seconds / 10) : 5),
                    () -> at(r, seconds > 0 ? seconds * 2 / 5 : 30), Stills::blank, stop);
        } catch (RuntimeException | OutOfMemoryError e) { // unreadable, or a format this TV doesn't know
            return null;
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
    }

    /** The first frame, or the later one when that's missing or blank; null when it stopped for the player. */
    static <T> T pick(Supplier<T> first, Supplier<T> later, Predicate<T> blank, BooleanSupplier stop) {
        if (stop.getAsBoolean()) return null;
        T b = first.get();
        if (b != null && !blank.test(b)) return b;
        if (stop.getAsBoolean()) return null;
        T other = later.get();
        return other != null || stop.getAsBoolean() ? other : b;
    }

    private static Bitmap at(MediaMetadataRetriever r, long second) {
        long us = second * 1_000_000;
        if (Build.VERSION.SDK_INT >= 27) // keeps the video's shape within this box
            return r.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, WIDTH, WIDTH);
        Bitmap b = r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        if (b == null || b.getWidth() <= WIDTH) return b;
        return Bitmap.createScaledBitmap(b, WIDTH, Math.max(1, b.getHeight() * WIDTH / b.getWidth()), true);
    }

    /** All about the same brightness: a fade, or an empty background. */
    private static boolean blank(Bitmap b) {
        int low = 255, high = 0;
        for (int y = 1; y < 12; y++) {
            for (int x = 1; x < 12; x++) {
                int c = b.getPixel(b.getWidth() * x / 12, b.getHeight() * y / 12);
                int light = (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10;
                low = Math.min(low, light);
                high = Math.max(high, light);
            }
        }
        return high - low < 24;
    }
}
