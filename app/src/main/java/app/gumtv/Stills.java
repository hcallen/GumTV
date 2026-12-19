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

/**
 * Pictures for videos whose creator didn't add one: a frame from the original file, kept on the TV.
 * Only the file is opened, never the stream, because Gumroad counts opening the stream as watching.
 */
final class Stills {
    private static final String SCHEME = "still:";
    private static final int WIDTH = 480;
    private static final Object one = new Object(), gate = new Object();
    private static boolean playing;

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

    /** A JPEG, made now if need be. An empty file marks a video that gave none; it's tried again after a day. */
    static byte[] get(String url) throws IOException, InterruptedException {
        String[] p = url.substring(SCHEME.length()).split(":", 3);
        File f = file(p[2]);
        if (f.length() > 0) return read(f); // without waiting for one that's being made
        synchronized (one) {
            if (f.length() > 0) return read(f);
            if (p[0].isEmpty() || f.exists() && System.currentTimeMillis() - f.lastModified() < 24 * 3600_000L) throw new IOException("No still");
            synchronized (gate) {
                while (playing) gate.wait();
            }
            String from = Gumroad.file(p[0], p[2]);
            byte[] jpeg = new byte[0];
            if (!from.isEmpty() && Http.reachable(from)) {
                Bitmap b = frame(from, Long.parseLong(p[1]));
                if (b != null) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    b.compress(Bitmap.CompressFormat.JPEG, 80, out);
                    jpeg = out.toByteArray();
                }
            }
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

    /** Files.readAllBytes would need Android 8. */
    private static byte[] read(File f) throws IOException {
        byte[] all = new byte[(int) f.length()];
        try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
            in.readFully(all);
        }
        return all;
    }

    /** A frame a little way in, past the titles; another from further on when that one's nearly blank. */
    private static Bitmap frame(String url, long seconds) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(url, Collections.singletonMap("User-Agent", Http.UA));
            Bitmap b = at(r, seconds > 0 ? Math.min(60, seconds / 10) : 5);
            if (b != null && !blank(b)) return b;
            Bitmap later = at(r, seconds > 0 ? seconds * 2 / 5 : 30);
            return later != null ? later : b;
        } catch (RuntimeException | OutOfMemoryError e) { // unreadable, or a format this TV doesn't know
            return null;
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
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
