package app.gumtv;

import org.json.JSONException;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class UpdaterTest {
    private static final long HOUR = 3600_000L, NOON = 1_797_681_600_000L;

    private static String release(String file, String body) {
        return "{\"tag_name\":\"v0.2\",\"body\":" + body + ",\"assets\":[{\"name\":\"notes.txt\",\"browser_download_url\":\"https://x/notes.txt\"},"
                + "{\"name\":\"" + file + "\",\"browser_download_url\":\"https://x/" + file + "\"}]}";
    }

    @Test public void readsTheVersionAndItsApkFromARelease() throws Exception {
        Updater.Release r = Updater.Release.parse(release("GumTV.apk", "\"Hello\""));
        assertEquals(new Updater.Release("0.2", "https://x/GumTV.apk", "Hello"), r);
        assertEquals("", Updater.Release.parse(release("GumTV.apk", "null")).notes());
    }

    @Test public void aReleaseWithoutTheAppIsNotAnUpdate() {
        assertThrows(JSONException.class, () -> Updater.Release.parse(release("Other.apk", "\"\"")));
    }

    @Test public void onlyAHigherVersionIsNewer() {
        assertTrue(new Updater.Release("0.2", "", "").newerThan("0.1"));
        assertTrue(new Updater.Release("0.10", "", "").newerThan("0.9"));
        assertTrue(new Updater.Release("0.1.1", "", "").newerThan("0.1"));
        assertTrue(new Updater.Release("1.0", "", "").newerThan("0.12.3"));
        assertFalse(new Updater.Release("0.1", "", "").newerThan("0.1"));
        assertFalse(new Updater.Release("0.1.0", "", "").newerThan("0.1"));
        assertFalse(new Updater.Release("0.0.3", "", "").newerThan("0.1"));
    }

    @Test public void aVersionPartOfAnyLengthIsStillANumber() {
        assertTrue(new Updater.Release("2026.12.1", "", "").newerThan("0.2"));
        assertTrue(new Updater.Release("2027.1.1", "", "").newerThan("2026.12.9"));
        assertFalse(new Updater.Release("2026.012.1", "", "").newerThan("2026.12.1"));
        assertTrue("a date with a counter, too long for an int", new Updater.Release("20261222001", "", "").newerThan("2026.12.1"));
        assertFalse(new Updater.Release("2026.12.1", "", "").newerThan("20261222001"));
    }

    @Test public void aStoredAnswerIsReadOnceAndAgainWhenItChanges() {
        String first = release("GumTV.apk", "\"Hello\""), second = release("GumTV.apk", "\"Again\"");
        Updater.Release r = Updater.read(first);
        assertEquals("Hello", r.notes());
        assertSame(r, Updater.read(new String(first)));
        assertEquals("Again", Updater.read(second).notes());
        assertNull(Updater.read(""));
        assertNull("not a release", Updater.read("{}"));
    }

    @Test public void looksOnceADayEvenAfterTheClockWasWrong() {
        assertTrue("never looked", Updater.due(0, NOON));
        assertFalse(Updater.due(NOON, NOON + HOUR));
        assertFalse(Updater.due(NOON, NOON + 23 * HOUR));
        assertTrue(Updater.due(NOON, NOON + 24 * HOUR));
        assertTrue("the last time is in the future", Updater.due(NOON + 48 * HOUR, NOON));
    }

    @Test public void notesKeepHeadingsAndBulletsAndLeaveOutHowToInstall() {
        List<Updater.Note> lines = new Updater.Release("0.2", "", "**New in 0.2**\r\n- **Audio**: plays `mp3`.\r\n* See [the list](https://x/y).\r\n\r\n"
                + "## Fixes\r\nThe first start takes longer.\r\n\r\nInstall: download **GumTV.apk**.\r\n- not shown").lines();
        assertEquals(List.of(
                new Updater.Note(true, false, "New in 0.2"),
                new Updater.Note(false, true, "**Audio**: plays mp3."),
                new Updater.Note(false, true, "See the list."),
                new Updater.Note(true, false, "Fixes"),
                new Updater.Note(false, false, "The first start takes longer.")), lines);
    }

    @Test public void aBulletAboutInstallingIsStillNews() {
        List<Updater.Note> lines = new Updater.Release("0.2", "", "- Installs updates from the menu.\n- Install prompts are clearer.").lines();
        assertEquals(2, lines.size());
        assertTrue(new Updater.Release("0.2", "", "").lines().isEmpty());
    }
}
