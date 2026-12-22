package app.gumtv;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

/** Reading Gumroad's sign-in page: which step it's on and which boxes are that step's. */
public class SignInPageTest {
    private static final String HIDDEN = "[\"hidden\",\"\",\"\"]";

    private static JSONObject page(String path, String... inputs) throws JSONException {
        return new JSONObject("{\"path\":\"" + path + "\",\"inputs\":[" + String.join(",", inputs) + "],\"busy\":false,\"error\":\"\",\"hint\":\"sent to your email\"}");
    }

    private static LoginActivity.Form form(String path, String... inputs) throws JSONException {
        return LoginActivity.form(page(path, inputs));
    }

    /** As the page was on 2026-12-22: the email box is a plain text box, and the other sign-in buttons bring hidden boxes. */
    @Test public void theEmailBoxIsFoundAsAPlainTextBox() throws JSONException {
        assertEquals(new LoginActivity.Form("login", 0, 1, ""), form("/login",
                "[\"text\",\"email\",\"\"]", "[\"password\",\"current-password\",\"\"]", HIDDEN, HIDDEN, HIDDEN, HIDDEN));
    }

    @Test public void theEmailBoxIsFoundByWhatItIsNotByComingFirst() throws JSONException {
        String other = "[\"text\",\"\",\"\"]", password = "[\"password\",\"current-password\",\"\"]";
        assertEquals("type=email", new LoginActivity.Form("login", 1, 2, ""), form("/login", other, "[\"email\",\"\",\"\"]", password));
        assertEquals("autocomplete=email", new LoginActivity.Form("login", 1, 2, ""), form("/login", other, "[\"text\",\"email\",\"\"]", password));
        assertEquals("unmarked: the first", new LoginActivity.Form("login", 0, 2, ""), form("/login", other, other, password));
    }

    @Test public void hiddenBoxesAndASearchBoxBeforeTheFormAreNotTakenForIt() throws JSONException {
        assertEquals(new LoginActivity.Form("login", 2, 3, ""), form("/login",
                HIDDEN, "[\"search\",\"\",\"\"]", "[\"text\",\"\",\"\"]", "[\"password\",\"\",\"\"]", "[\"checkbox\",\"\",\"\"]"));
        assertEquals("the one marked as the email, not the first", new LoginActivity.Form("login", 1, 2, ""), form("/login",
                "[\"text\",\"\",\"\"]", "[\"text\",\"username\",\"\"]", "[\"password\",\"current-password\",\"\"]"));
    }

    /** The eye button turns the password box into a text box. */
    @Test public void aPasswordThatIsShownIsStillThePassword() throws JSONException {
        assertEquals(new LoginActivity.Form("login", 0, 1, ""), form("/login", "[\"text\",\"email\",\"\"]", "[\"text\",\"current-password\",\"\"]"));
    }

    /** The box to type in is still told (the pointer goes to it), but nothing is filled in on such a page. */
    @Test public void aPageWithoutItsBoxesOrSomewhereElseIsStillOpening() throws JSONException {
        assertEquals("not drawn yet", new LoginActivity.Form("loading", -1, -1, ""), form("/login"));
        assertEquals("only the email so far", new LoginActivity.Form("loading", 0, -1, ""), form("/login", "[\"text\",\"email\",\"\"]"));
        assertEquals("another page", new LoginActivity.Form("loading", 0, -1, ""),
                form("/forgot_password", "[\"text\",\"email\",\"\"]", "[\"password\",\"current-password\",\"\"]"));
        assertEquals("nothing read", new LoginActivity.Form("loading", -1, -1, ""), LoginActivity.form(new JSONObject()));
    }

    @Test public void theCodeStepHasOneBoxAndSaysWhichKeyboardItWants() throws JSONException {
        assertEquals(new LoginActivity.Form("code", 1, -1, "numeric"), form("/two-factor", HIDDEN, "[\"text\",\"\",\"numeric\"]"));
        assertEquals("the one marked for the code, not the first", new LoginActivity.Form("code", 1, -1, "numeric"),
                form("/two-factor", "[\"text\",\"\",\"\"]", "[\"text\",\"one-time-code\",\"numeric\"]"));
        assertEquals("not drawn yet", "loading", form("/two-factor", HIDDEN).step());
    }

    private static JSONObject told(JSONObject page, String error) throws JSONException {
        return new JSONObject(LoginActivity.state(page, LoginActivity.form(page), error));
    }

    @Test public void thePhoneIsToldTheStepAndTheHintOnlyWithTheCode() throws JSONException {
        JSONObject login = told(page("/login", "[\"text\",\"email\",\"\"]", "[\"password\",\"current-password\",\"\"]"), "");
        assertEquals("login", login.getString("step"));
        assertEquals("", login.getString("hint"));
        assertEquals("", login.getString("error"));
        assertFalse(login.getBoolean("busy"));
        JSONObject code = told(page("/two-factor", "[\"text\",\"\",\"numeric\"]").put("busy", true), "Wrong code");
        assertEquals("code", code.getString("step"));
        assertEquals("numeric", code.getString("mode"));
        assertEquals("sent to your email", code.getString("hint"));
        assertEquals("Wrong code", code.getString("error"));
        assertTrue(code.getBoolean("busy"));
    }

    /** Gumroad shows "Please try another password" for three seconds: less than the phone's "Signing in…" lasts. */
    @Test public void whatWentWrongStaysUntilTheNextTryOrStep() {
        assertEquals("just said", "Wrong password", LoginActivity.kept("", "Wrong password", true, false));
        assertEquals("taken away again on the page", "Wrong password", LoginActivity.kept("Wrong password", "", true, false));
        assertEquals("a newer one", "No such account", LoginActivity.kept("Wrong password", "No such account", true, false));
        assertEquals("the next step", "", LoginActivity.kept("Wrong password", "", false, false));
        assertEquals("said on the next step", "Wrong code", LoginActivity.kept("Wrong password", "Wrong code", false, false));
        assertEquals("a new try under way, from the phone or the remote", "", LoginActivity.kept("Wrong password", "", true, true));
        assertEquals("with the old note still up", "", LoginActivity.kept("Wrong password", "Wrong password", true, true));
    }

    /** The search for the box looks once more after finding one, and stops when it's the same: so it must tell these apart. */
    @Test public void theNextStepsBoxIsAnotherOneEvenInTheSamePlace() throws JSONException {
        JSONObject login = page("/login", "[\"text\",\"email\",\"\"]", "[\"password\",\"current-password\",\"\"]");
        JSONObject stale = page("/two-factor", "[\"text\",\"email\",\"\"]", "[\"password\",\"current-password\",\"\"]"); // the address changes first
        JSONObject code = page("/two-factor", "[\"text\",\"one-time-code\",\"numeric\"]");
        String a = LoginActivity.spot(login, LoginActivity.form(login)), b = LoginActivity.spot(stale, LoginActivity.form(stale)),
                c = LoginActivity.spot(code, LoginActivity.form(code));
        assertEquals("the same page read twice", a, LoginActivity.spot(login, LoginActivity.form(login)));
        assertNotEquals(a, b);
        assertNotEquals("box 0 on both", b, c);
        JSONObject empty = page("/login");
        assertEquals("no box yet", "", LoginActivity.spot(empty, LoginActivity.form(empty)));
    }

    /** Gumroad's page notes how far it's scrolled in its history, and Android reports that as a page that finished. */
    @Test public void aPageThatOnlyScrolledIsNotANewPage() {
        assertTrue("loaded", LoginActivity.arrived(true, "/login", ""));
        assertTrue("loaded again", LoginActivity.arrived(true, "/login", "/login"));
        assertFalse("scrolled", LoginActivity.arrived(false, "/login", "/login"));
        assertTrue("the next step, without a load", LoginActivity.arrived(false, "/two-factor", "/login"));
        assertFalse(LoginActivity.arrived(false, null, null));
    }
}
