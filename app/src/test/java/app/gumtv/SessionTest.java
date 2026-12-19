package app.gumtv;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class SessionTest {
    @Test public void logoutRejectsLateResultsAndNestedWorkButAllowsNextAccount() throws Exception {
        List<String> cache = new ArrayList<>();
        Runnable queued = Session.bind(() -> cache.add("queued"));
        Session.task(() -> {
            Session.invalidate();
            Session.publish(() -> cache.add("old purchase"));
            Session.bind(() -> cache.add("old child")).run();
            return null;
        }).call();
        queued.run();
        Session.bind(() -> Session.publish(() -> cache.add("new purchase"))).run();
        assertEquals(java.util.Collections.singletonList("new purchase"), cache);
    }

    @Test public void pictureQueuedAtSignOutIsAskedForAgainByTheNextAccount() {
        ImageRequests<Object> requests = new ImageRequests<>();
        Object card = new Object();
        String before = Session.current().key("cover");
        assertTrue(requests.bind(card, before, true));
        assertFalse(requests.bind(card, Session.current().key("cover"), true));
        Runnable queued = Session.bind(() -> requests.finish(before));
        Session.invalidate();
        queued.run();
        assertTrue(requests.bind(card, Session.current().key("cover"), true));
    }
}
