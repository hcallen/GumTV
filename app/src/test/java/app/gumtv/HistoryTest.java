package app.gumtv;

import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class HistoryTest {
    @Test public void replayUsesMeasuredDurationWhenMetadataIsMissing() {
        Video video = new Video("clip", "Title");
        Store.Watched local = new Store.Watched();
        local.pos = local.duration = 600;
        assertTrue(Parse.finished(local.pos, Store.duration(video, local)));
        video.durationSec = 900;
        assertFalse(Parse.finished(local.pos, Store.duration(video, local)));
    }

    @Test public void pauseThenBackSkipsDuplicateButAllowsSeekOrNewLength() {
        Store.Watched pause = new Store.Watched();
        pause.pos = 50;
        pause.duration = 0;
        assertTrue(pause.unchanged(50, 0));
        assertFalse(pause.unchanged(49, 0));
        assertFalse(pause.unchanged(50, 500));
    }

    @Test public void replacingProgressSupersedesQueuedSaveAndUpdatesContinueOrder() {
        Store.History h = new Store.History(Map.of(
                "a", "{\"token\":\"first\",\"time\":1,\"pos\":10}",
                "b", "{\"token\":\"second\",\"time\":2,\"pos\":20}"));
        assertEquals("b", Store.continueWatching(h.recent, 1, Filter.BOTH).get(0).fileId);
        Store.Watched queued = h.files.get("a");
        Store.Watched updated = new Store.Watched();
        updated.fileId = "a";
        updated.token = "first";
        updated.pos = 40;
        updated.time = 3;
        h.update(updated);
        assertNotSame(queued, h.files.get("a"));
        assertSame(updated, Store.continueWatching(h.recent, 1, Filter.BOTH).get(0));
        assertEquals(2, h.recent.size());
    }

    @Test public void continuePlayingFollowsTheFilter() {
        Store.Watched song = new Store.Watched(), film = new Store.Watched();
        song.fileId = "song"; song.token = "one"; song.audio = true;
        film.fileId = "film"; film.token = "one"; // the same purchase: the film must not hide behind the song
        for (Store.Watched w : new Store.Watched[]{song, film}) { w.pos = 10; w.duration = 100; }
        java.util.List<Store.Watched> all = java.util.Arrays.asList(song, film);
        assertEquals("song", Store.continueWatching(all, 5, Filter.AUDIO).get(0).fileId);
        assertEquals("film", Store.continueWatching(all, 5, Filter.VIDEO).get(0).fileId);
        assertEquals("song", Store.continueWatching(all, 5, Filter.ALL).get(0).fileId);
        assertEquals(1, Store.continueWatching(all, 5, Filter.VIDEO).size());
    }
}
