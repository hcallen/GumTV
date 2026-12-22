package app.gumtv;

import static org.junit.Assert.*;

import android.graphics.BitmapFactory;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public class PicturesTest {
    private static final String KEPT = "still:token:100:kept", MISSING = "still:token:100:missing";
    @Rule public final TemporaryFolder cache = new TemporaryFolder();

    private static void app(App a) throws Exception {
        Field f = App.class.getDeclaredField("app");
        f.setAccessible(true);
        f.set(null, a);
    }

    @Before public void start() throws Exception {
        app(new App() {
            @Override public File getCacheDir() {
                return cache.getRoot();
            }
        });
        Gumroad.pages = url -> {
            throw new IOException("No network in tests");
        };
        File stills = cache.newFolder("stills");
        Files.write(new File(stills, "kept.jpg").toPath(), new byte[]{1, 2, 3});
        Files.write(new File(stills, "none.jpg").toPath(), new byte[0]);
    }

    @After public void stop() throws Exception {
        Stills.playing(false);
        Gumroad.pages = Http::get;
        app(null);
    }

    // S2
    @Test public void newPictureLeavesTheLayoutAloneButOtherChangesDoNot() {
        int[] layouts = {0};
        List<Drawable> set = new ArrayList<>();
        Ui.Picture view = new Ui.Picture(null, new ColorDrawable()) {
            @Override void swap(Drawable d) { // as ImageView does for a picture of another size
                set.add(d);
                requestLayout();
            }

            @Override void layOutAgain() {
                layouts[0]++;
            }
        };
        Drawable d = new ColorDrawable();
        view.setImageDrawable(d);
        assertEquals(java.util.Collections.singletonList(d), set);
        assertEquals(0, layouts[0]);
        view.requestLayout();
        assertEquals(1, layouts[0]);
    }

    // S13
    @Test public void aViewShowsItsPictureUntilItIsAskedForAnother() {
        ImageRequests<Object> requests = new ImageRequests<>();
        Object card = new Object();
        requests.bind(card, "a", true);
        assertFalse(requests.shows(card, "a")); // still on its way
        requests.show(card, "a");
        assertTrue(requests.shows(card, "a"));
        assertFalse(requests.shows(card, "b"));
        assertFalse(requests.shows(new Object(), "a"));
        requests.bind(card, "b", true);
        assertFalse(requests.shows(card, "a"));
        requests.bind(card, "a", false);
        assertFalse(requests.shows(card, "a")); // blank since b was asked for
    }

    // S5
    @Test public void picturesAreDecodedNoBiggerThanTheirCardNeeds() {
        fits(600, 600, 340, 1, 600, 340); // a cover in the library: 340 x 340
        fits(1280, 720, 420, 2, 0, 0); // 640 x 360, already smaller than a square card
        fits(1280, 720, 340, 2, 360, 340);
        fits(3000, 3000, 340, 8, 375, 340);
        fits(480, 270, 420, 1, 0, 0); // never made bigger
        fits(340, 340, 340, 1, 0, 0);
        fits(-1, -1, 340, 1, 0, 0); // not a picture
    }

    private static void fits(int width, int height, int maxPx, int sample, int from, int to) {
        BitmapFactory.Options o = ImageLoader.fit(width, height, maxPx);
        assertEquals(sample, o.inSampleSize);
        assertEquals(from, o.inDensity);
        assertEquals(to, o.inTargetDensity);
        if (to > 0) assertTrue(o.inScaled);
    }

    // S12
    @Test(timeout = 5000) public void readingAStillNeverWaitsForPlaybackToEnd() throws Exception {
        Stills.playing(true);
        assertNull(ImageLoader.read(MISSING, 800));
        assertNull(Stills.kept("still:token:100:none")); // the mark for a video that gave none
        assertArrayEquals(new byte[]{1, 2, 3}, Stills.kept(KEPT));
    }

    // S4. The stand-in decoder can't read any picture, so one that was reached is noted as failed.
    @Test(timeout = 10000) public void aStillOnTheTvDoesNotWaitBehindOneBeingMade() throws Exception {
        Stills.playing(true); // the missing one waits for this to end
        ImageLoader images = new ImageLoader();
        ImageView first = new ImageView(null), second = new ImageView(null);
        try {
            images.load(MISSING, first, 420);
            Thread.sleep(200); // it has reached the line for stills to make
            images.load(KEPT, second, 420);
            for (int i = 0; i < 100 && !images.failed.containsKey(KEPT); i++) Thread.sleep(20);
            assertTrue(images.failed.containsKey(KEPT));
            assertFalse(images.failed.containsKey(MISSING));
        } finally {
            images.shutdown();
        }
    }

    // S3
    @Test(timeout = 5000) public void aStillInterruptedByThePlayerIsMadeAgainAfterward() throws Exception {
        List<Boolean> stopped = new ArrayList<>();
        byte[] still = Stills.betweenPlays(stop -> {
            if (stopped.isEmpty()) { // the player opens and closes again meanwhile
                Stills.playing(true);
                Stills.playing(false);
            }
            stopped.add(stop.getAsBoolean());
            return stop.getAsBoolean() ? null : new byte[]{7};
        });
        assertArrayEquals(new byte[]{7}, still);
        assertEquals(java.util.Arrays.asList(true, false), stopped);
    }

    // S3
    @Test public void noFrameIsTakenOnceThePlayerNeedsTheDecoder() {
        assertEquals("first", pick("first", "later", 9));
        assertEquals("later", pick("blank", "later", 9));
        assertEquals("blank", pick("blank", null, 9)); // better than nothing
        assertEquals("later", pick(null, "later", 9));
        assertNull(pick("first", "later", 0));
        assertEquals("first", pick("first", "later", 1)); // already made, so kept
        assertNull(pick("blank", "later", 1));
        assertNull(pick("blank", null, 2)); // the player may be why there was no later one
    }

    /** The player starts while the given frame is being taken (0: before the first). */
    private static String pick(String first, String later, int playerAt) {
        int[] taken = {0};
        String got = Stills.pick(() -> {
            taken[0]++;
            return first;
        }, () -> {
            taken[0]++;
            return later;
        }, "blank"::equals, () -> taken[0] >= playerAt);
        assertTrue(taken[0] <= Math.max(playerAt, 0) || playerAt == 9);
        return got;
    }
}
