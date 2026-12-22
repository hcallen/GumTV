package app.gumtv;

import android.view.KeyEvent;

import androidx.media3.common.C;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.PlaceholderDataSource;
import androidx.media3.datasource.TransferListener;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId;
import androidx.media3.ui.PlayerView;

import org.junit.Test;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class PlayerTest {
    private static final int EXPIRED = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS;

    @Test public void anEmptyPlayerHasNotPlayedToTheEnd() {
        assertFalse(PlayerActivity.over(Player.STATE_ENDED, 0));
        assertTrue(PlayerActivity.over(Player.STATE_ENDED, 1));
        assertFalse(PlayerActivity.over(Player.STATE_READY, 1));
    }

    @Test public void onlyAPlayingVideoWithExpiredLinksIsReloadedAndOnlyTwice() {
        assertTrue(PlayerActivity.reload(true, EXPIRED, 0));
        assertTrue(PlayerActivity.reload(true, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, 1));
        assertFalse(PlayerActivity.reload(true, EXPIRED, 2));
        assertFalse("missing captions fail before the start", PlayerActivity.reload(false, EXPIRED, 0));
        assertFalse(PlayerActivity.reload(true, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, 0));
        assertFalse(PlayerActivity.reload(true, PlaybackException.ERROR_CODE_DECODING_FAILED, 0));
    }

    @Test public void reloadsAreCountedAgainOnceTheFailureIsPassed() {
        assertFalse(PlayerActivity.gotPast(600_000, 605_000));
        assertTrue(PlayerActivity.gotPast(600_000, 700_000));
        assertTrue("after going back", PlayerActivity.gotPast(600_000, 100_000));
    }

    @Test public void fallbacksThatWouldPlayTheSameAgainAreLeftOut() {
        assertEquals("captions first", 1, PlayerActivity.fallback(0, true, true, true));
        assertEquals(2, PlayerActivity.fallback(1, true, true, true));
        assertEquals(-1, PlayerActivity.fallback(2, true, true, true));
        assertEquals("no captions to drop", 2, PlayerActivity.fallback(0, false, true, true));
        assertEquals("audio is only a file", -1, PlayerActivity.fallback(0, false, false, true));
        assertEquals("the file was playing already", -1, PlayerActivity.fallback(1, true, false, true));
        assertEquals("there is no file", -1, PlayerActivity.fallback(1, true, true, false));
    }

    @Test public void aReloadGoesOnFromWhereItFailed() {
        assertEquals(95_500, PlayerActivity.from(95_500, false, 40, 100));
        assertEquals("also just before the end", 99_000, PlayerActivity.from(99_000, false, 100, 100));
        assertEquals("also in the first seconds", 0, PlayerActivity.from(0, false, 40, 100));
        assertEquals(40_000, PlayerActivity.from(-1, false, 40, 100));
        assertEquals(0, PlayerActivity.from(-1, true, 40, 100));
        assertEquals(0, PlayerActivity.from(-1, false, 100, 100));
    }

    @Test public void bufferingAfterASeekSavesNothing() {
        assertFalse(PlayerActivity.paused(Player.STATE_BUFFERING, true));
        assertTrue(PlayerActivity.paused(Player.STATE_BUFFERING, false));
        assertTrue(PlayerActivity.paused(Player.STATE_READY, false));
        assertFalse(PlayerActivity.paused(Player.STATE_ENDED, true));
    }

    @Test public void theScreenStaysOnOnlyWhileSomethingPlaysOrLoads() {
        assertTrue(PlayerActivity.awake(true, Player.STATE_IDLE, false));
        assertTrue(PlayerActivity.awake(false, Player.STATE_READY, true));
        assertTrue(PlayerActivity.awake(false, Player.STATE_BUFFERING, true));
        assertFalse("paused", PlayerActivity.awake(false, Player.STATE_READY, false));
        assertFalse("an error message", PlayerActivity.awake(false, Player.STATE_IDLE, true));
    }

    @Test public void thePlayersOwnSpinnerWaitsUntilTheVideoHasBegun() {
        assertEquals(PlayerView.SHOW_BUFFERING_NEVER, PlayerActivity.spinner(false));
        assertEquals(PlayerView.SHOW_BUFFERING_WHEN_PLAYING, PlayerActivity.spinner(true));
    }

    @Test public void nextAndPreviousCountFromTheFileAskedFor() {
        List<Video> videos = Arrays.asList(new Video("a", ""), new Video("b", ""), new Video("c", ""));
        assertEquals(1, PlayerActivity.beside(videos, "a", 1));
        assertEquals(2, PlayerActivity.beside(videos, "b", 1));
        assertEquals(0, PlayerActivity.beside(videos, "b", -1));
        assertEquals(-1, PlayerActivity.beside(videos, "c", 1));
        assertEquals(-1, PlayerActivity.beside(videos, "a", -1));
        assertEquals("not in the list", -1, PlayerActivity.beside(videos, "x", 1));
    }

    /** The library's default would stop at 13 MB here, and go on to 144 MB once it knows it's a video. */
    @Test public void bufferingStopsAt48Megabytes() {
        DefaultLoadControl control = PlayerActivity.loadControl();
        PlayerId id = new PlayerId("test");
        control.onPrepared(id);
        LoadControl.Parameters early = new LoadControl.Parameters(id, Timeline.EMPTY, new MediaPeriodId(new Object()),
                0, 5_000_000, 1, true, false, C.TIME_UNSET, C.TIME_UNSET);
        int piece = control.getAllocator().getIndividualAllocationLength();
        for (long mb = 0; mb < 47L << 20; mb += piece) control.getAllocator().allocate();
        assertTrue(control.shouldContinueLoading(early));
        for (long mb = 0; mb < 2L << 20; mb += piece) control.getAllocator().allocate();
        assertFalse(control.shouldContinueLoading(early));
    }

    /** Answers from memory, and notes which address got which cookie. */
    private static final class Answer extends HttpURLConnection {
        final Map<String, String> sent = new HashMap<>();
        final String to;
        boolean closed;

        Answer(URL url, String to) {
            super(url);
            this.to = to;
        }

        @Override public void setRequestProperty(String name, String value) { sent.put(name, value); }
        @Override public int getResponseCode() { return to == null ? 200 : 302; }
        @Override public String getHeaderField(String name) { return "Location".equals(name) ? to : null; }
        @Override public void disconnect() { closed = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() {}
    }

    private final List<Answer> asked = new ArrayList<>();

    private Http.End follow(String address, Map<String, String> redirects) throws IOException {
        return PlayerActivity.follow(address, "bytes=5-", a -> a.startsWith("https://shop.example/") ? "session=1" : null, url -> {
            Answer a = new Answer(url, redirects.get(url.toString()));
            asked.add(a);
            return a;
        });
    }

    @Test public void theSessionIsNotSentOnToFileStorage() throws IOException {
        Http.End hop = follow("https://shop.example/r/list", Map.of(
                "https://shop.example/r/list", "/r/moved", "https://shop.example/r/moved", "https://files.example/list?sig=1"));
        assertEquals("https://files.example/list?sig=1", hop.url().toString());
        assertNull("left to the source without cookies", hop.answer());
        assertEquals(2, asked.size());
        for (Answer a : asked) {
            assertEquals("shop.example", a.getURL().getHost());
            assertEquals("session=1", a.sent.get("Cookie"));
            assertEquals("each hop asks for the same part", "bytes=5-", a.sent.get("Range"));
            assertTrue(a.closed);
        }
    }

    @Test public void anAnswerWithoutARedirectIsReadFromTheSameConnection() throws IOException {
        Http.End hop = follow("https://shop.example/r/list", Map.of());
        assertEquals(1, asked.size());
        assertSame(asked.get(0), hop.answer());
        assertFalse(asked.get(0).closed);
        assertEquals("bytes=5-", asked.get(0).sent.get("Range"));
    }

    @Test public void redirectsInACircleEnd() {
        assertThrows(IOException.class, () -> follow("https://shop.example/a", Map.of("https://shop.example/a", "/a")));
        assertEquals(8, asked.size());
    }

    @Test public void whileAFileLoadsOkAndTheArrowsWaitButBackNextAndVolumeDoNot() {
        for (int key : new int[]{KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD})
            assertTrue("key " + key, PlayerActivity.waits(key));
        for (int key : new int[]{KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_HOME})
            assertFalse("key " + key, PlayerActivity.waits(key));
    }

    /** The home screen's Newest row knows a file by the address of the page it's on; Continue playing by the purchase's token. */
    @Test public void thePlayerIsGivenATokenOrAnAddressWithOrWithoutOne() {
        assertEquals("a token is itself", "aB3_x-9", Gumroad.tokenIn("aB3_x-9"));
        assertEquals("a purchase's page", "aB3_x-9", Gumroad.tokenIn("https://app.gumroad.com/d/aB3_x-9"));
        assertEquals("a bundle product's link", "tok2", Gumroad.tokenIn("https://app.gumroad.com/r/tok2/extra"));
        assertEquals("an update's page has none: it's opened to find it", "", Gumroad.tokenIn("https://ada.gumroad.com/p/a-new-lesson"));
        assertEquals("", Gumroad.tokenIn(""));
    }

    /** Continue playing and the stills go by the token: an address there would open the page again each time and find no stills. */
    @Test public void thePlaceIsSavedUnderThePurchasesTokenNotTheAddressThePlayerWasGiven() {
        Content update = new Content();
        update.token = "update";
        assertEquals("update", PlayerActivity.token("https://ada.example/p/a-new-lesson", update));
        assertEquals("update", PlayerActivity.token("update", update));
        assertEquals("a page that names no token: as given", "tok", PlayerActivity.token("tok", new Content()));
    }

    @Test public void aVideoPartWayThroughOpensNothingUntilTheQuestionIsAnswered() {
        List<String> did = new ArrayList<>();
        List<java.util.function.Consumer<Boolean>> asked = new ArrayList<>();
        PlayerActivity.ask(30, 120, () -> did.add("opening"), startOver -> did.add("open " + startOver), asked::add);
        assertEquals("one question", 1, asked.size());
        assertEquals("closed without an answer: nothing opened", Arrays.asList(), did);
        asked.get(0).accept(true);
        assertEquals(Arrays.asList("opening", "open true"), did);
    }

    @Test public void aVideoNotStartedOrFinishedPlaysWithoutAQuestion() {
        for (long pos : new long[]{0, 120}) {
            List<String> did = new ArrayList<>();
            PlayerActivity.ask(pos, 120, () -> did.add("opening"), startOver -> did.add("open " + startOver), play -> did.add("asked"));
            assertEquals("at " + pos, Arrays.asList("opening", "open false"), did);
        }
    }

    /** A source closed without having opened ends nothing; one that read tells the meter each piece, and ends once. */
    @Test public void theSpeedMeterHearsWhatASourceReadsItself() {
        List<String> heard = new ArrayList<>();
        PlayerActivity.Told told = new PlayerActivity.Told();
        told.listeners.add(new TransferListener() {
            @Override public void onTransferInitializing(DataSource s, DataSpec d, boolean network) { heard.add("coming " + network); }
            @Override public void onTransferStart(DataSource s, DataSpec d, boolean network) { heard.add("start " + network); }
            @Override public void onBytesTransferred(DataSource s, DataSpec d, boolean network, int n) { heard.add("bytes " + n); }
            @Override public void onTransferEnd(DataSource s, DataSpec d, boolean network) { heard.add("end"); }
        });
        told.bytes(7);
        told.end();
        assertEquals("never opened", Arrays.asList(), heard);
        told.start(PlaceholderDataSource.INSTANCE, null);
        told.bytes(1000);
        told.bytes(24);
        told.end();
        told.end();
        assertEquals(Arrays.asList("coming true", "start true", "bytes 1000", "bytes 24", "end"), heard);
    }
}
