package app.gumtv;

import androidx.media3.common.Player;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import static org.junit.Assert.*;

public class UiRefreshTest {
    private CardData card(String id, long position) {
        return new CardData(id, "url", "", "purchase", id, "", "", "", false, position, 100);
    }

    @Test public void focusTracksVideoAfterInsertionAndUnchangedCardsCompareEqual() {
        List<CardData> row = Arrays.asList(card("new", 0), card("a", 2), card("b", 4));
        assertEquals(2, CardData.focusAfter(row, "b", 1));
        assertEquals(2, CardData.focusAfter(row, "missing", 3));
        assertEquals(card("a", 2), row.get(1));
        assertNotEquals(card("a", 3), row.get(1));
    }

    @Test public void recycledImageCanBeRequestedAgainWithOneJobForBothTargets() {
        ImageRequests<Object> requests = new ImageRequests<>();
        Object first = new Object(), second = new Object();
        assertTrue(requests.bind(first, "a", true));
        requests.bind(first, "b", false);
        assertFalse(requests.needed("a"));
        assertTrue(requests.bind(second, "a", true));
        assertFalse(requests.bind(first, "a", true));
        assertTrue(requests.needed("a"));
        assertEquals(2, requests.finish("a").size());
    }

    @Test public void summaryAdvancesAfterLatestFinishedVideoInOnePass() {
        List<Video> videos = Arrays.asList(new Video("1", ""), new Video("2", ""), new Video("3", ""));
        List<Video> visited = new ArrayList<>();
        PurchaseProgress p = PurchaseProgress.read(videos, v -> {
            visited.add(v);
            return v.id.equals("2") ? 100 : 1;
        }, v -> !v.id.equals("3"));
        assertEquals(videos, visited);
        assertEquals(2, p.watched());
        assertTrue(p.begun());
        assertSame(videos.get(2), p.next());
    }

    @Test public void stoppingCancelsWatchAndRestartLeavesExactlyOnePoll() {
        List<Runnable> pending = new ArrayList<>();
        int[] calls = {0};
        VisibleTask task = new VisibleTask(pending::add, pending::remove, () -> calls[0]++);
        task.visible(true);
        pending.remove(0).run();
        assertEquals(1, pending.size());
        task.visible(false);
        assertTrue(pending.isEmpty());
        task.run();
        assertEquals(1, calls[0]);
        task.visible(true);
        task.visible(true);
        assertEquals(1, pending.size());
    }

    @Test public void audioLengthsCarryANoteAndUnknownOnesStayShort() {
        assertEquals("1:15", Ui.length(75, false));
        assertEquals("\u266a 1:15", Ui.length(75, true));
        assertEquals("", Ui.length(0, false));
        assertEquals("\u266a", Ui.length(0, true));
    }

    @Test public void pausedControlsHaveNoReasonToKeepRedrawing() {
        assertEquals(Player.STATE_IDLE, PlayerActivity.shownState(Player.STATE_READY, false));
        assertEquals(Player.STATE_READY, PlayerActivity.shownState(Player.STATE_READY, true));
        assertEquals(Player.STATE_BUFFERING, PlayerActivity.shownState(Player.STATE_BUFFERING, false));
        assertEquals(Player.STATE_ENDED, PlayerActivity.shownState(Player.STATE_ENDED, false));
    }

    @Test public void aSearchSaysWhatItIsLookingFor() {
        assertEquals("Searching for “piano”", MainActivity.waiting("piano", Filter.BOTH));
        assertEquals("Searching for “piano”", MainActivity.waiting("piano", Filter.ALL));
        assertEquals("", MainActivity.waiting("", Filter.ALL));
        assertEquals("Finding your audio and video. The first time takes a little longer.", MainActivity.waiting("", Filter.BOTH));
    }

    @Test public void leftFromTheFirstCardOfALineGoesToTheMenu() {
        assertEquals(false, MenuActivity.beside(0, 3, true, true));
        assertEquals(true, MenuActivity.beside(1, 3, true, true));
        assertEquals(true, MenuActivity.beside(1, 3, false, true));
        assertEquals("the line ends before a heading", false, MenuActivity.beside(1, 3, false, false));
        assertEquals(false, MenuActivity.beside(2, 3, false, true));
    }

    @Test public void purchasesFoldersAndTheSignInPageHaveTheMenuToo() {
        assertEquals(MenuActivity.class, MainActivity.class.getSuperclass());
        assertEquals(MenuActivity.class, ProductActivity.class.getSuperclass());
        assertEquals(MenuActivity.class, LoginActivity.class.getSuperclass());
    }

    @Test public void theMenuOffersOnlyWhatWorksWithoutAnAccount() {
        List<MenuActivity.Entry> out = new ArrayList<>(), in = new ArrayList<>();
        for (MenuActivity.Entry e : MenuActivity.Entry.values()) {
            if (e.offered(false)) out.add(e);
            if (e.offered(true)) in.add(e);
        }
        assertEquals(Arrays.asList(MenuActivity.Entry.HOME, MenuActivity.Entry.UPDATE, MenuActivity.Entry.SIGN_IN), out);
        assertEquals(Arrays.asList(MenuActivity.Entry.HOME, MenuActivity.Entry.SEARCH, MenuActivity.Entry.SORT, MenuActivity.Entry.FILTER,
                MenuActivity.Entry.REFRESH, MenuActivity.Entry.UPDATE, MenuActivity.Entry.SIGN_OUT), in);
    }

    @Test public void theMenuClosesEvenWhenNothingCanTakeTheFocus() {
        List<String> asked = new ArrayList<>();
        MenuActivity.leave(() -> asked.add("last") && false, () -> asked.add("content") && false, () -> asked.add("close"));
        assertEquals("under a spinner", Arrays.asList("last", "content", "close"), asked);
        asked.clear();
        MenuActivity.leave(() -> asked.add("last"), () -> asked.add("content"), () -> asked.add("close"));
        assertEquals("the card it came from takes it", Arrays.asList("last"), asked);
        asked.clear();
        MenuActivity.leave(() -> asked.add("last") && false, () -> asked.add("content"), () -> asked.add("close"));
        assertEquals(Arrays.asList("last", "content"), asked);
    }

    @Test public void aScreenThatGoesTakesItsOwnSheetsWithIt() {
        android.app.Activity library = new android.app.Activity(), purchase = new android.app.Activity();
        List<android.app.Dialog> open = Arrays.asList(Sheet.dialog(library), Sheet.dialog(purchase), Sheet.dialog(purchase)); // held, as showing ones are
        assertEquals(2, Sheet.closeFor(purchase));
        assertEquals("already closed", 0, Sheet.closeFor(purchase));
        assertEquals(1, Sheet.closeFor(library));
        assertEquals(3, open.size());
    }

    @Test public void upAndDownInTheMenuPassOverHiddenEntriesAndStopAtTheEnds() {
        boolean[] signedOut = {true, false, false, false, false, true, true, false};
        assertEquals(5, SideBar.step(signedOut, 0, 1));
        assertEquals(6, SideBar.step(signedOut, 5, 1));
        assertEquals("nothing showing below", 6, SideBar.step(signedOut, 6, 1));
        assertEquals(0, SideBar.step(signedOut, 5, -1));
        assertEquals("the top", 0, SideBar.step(signedOut, 0, -1));
    }

    /** Home, Refresh and Sign in answer in the page, so the menu closes; the rest open something over it. */
    @Test public void theMenuClosesForWhatShowsInThePage() {
        for (MenuActivity.Entry e : MenuActivity.Entry.values())
            assertEquals(e.name(), e == MenuActivity.Entry.HOME || e == MenuActivity.Entry.REFRESH || e == MenuActivity.Entry.SIGN_IN, e.closes());
    }

    /** A card in the list is no place to go back to once a message has taken the list's place. */
    @Test public void theFocusOnlyGoesBackToWhatIsStillPartOfThePage() {
        Map<String, String> parent = Map.of("card", "row", "row", "list", "button", "message", "list", "page", "message", "page");
        assertTrue(MenuActivity.within("card", "list", parent::get));
        assertTrue("itself", MenuActivity.within("list", "list", parent::get));
        assertFalse("the message shows now", MenuActivity.within("card", "message", parent::get));
        assertFalse(MenuActivity.within("list", "message", parent::get));
        assertFalse("nowhere", MenuActivity.within(null, "list", parent::get));
    }
}
