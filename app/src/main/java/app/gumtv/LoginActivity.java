package app.gumtv;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Objects;

/** Gumroad's own sign-in page. The password goes straight to Gumroad; GumTV only keeps the session, as a browser does. */
public class LoginActivity extends MenuActivity {
    private static final String LOGIN = "/login?next=%2Flibrary";
    private final Handler main = new Handler(Looper.getMainLooper());
    private SignInServer server;
    private LinearLayout root;
    private View phone;
    private WebView web;
    private PagePointer pointer;
    private boolean done;
    /** A page has started loading and its form hasn't been brought into view yet; and the path of the last one that was. */
    private boolean loading;
    private String shown = "";
    /** Counts the times a page's form is looked for, so only the newest search goes on; and the step and box it brought into view. */
    private int arrival;
    private String centred = "";
    /** Between onStart and onStop. */
    private boolean open;
    /** The step the phone was last told, and what Gumroad last said went wrong on it. */
    private String step = "", error = "";

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); // the typing is done on the phone
        root = new LinearLayout(this);

        FrameLayout frame = new FrameLayout(this);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        // Coming back from the menu must not put the page's cursor in its first field: it would blink, and redraw, for good.
        s.setNeedInitialFocus(false);
        CookieManager.getInstance().setAcceptCookie(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !"https".equals(r.getUrl().getScheme()) && !BuildConfig.DEBUG || check(r.getUrl().toString());
            }

            @Override
            public void doUpdateVisitedHistory(WebView v, String url, boolean reload) {
                check(url);
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap icon) {
                loading = true;
            }

            /** Android calls this too each time Gumroad's page notes how far it's scrolled: that's no new page. */
            @Override
            public void onPageFinished(WebView v, String url) {
                if (check(url)) return;
                String path = Uri.parse(url).getPath();
                if (!arrived(loading, path, shown)) return;
                loading = false;
                shown = path;
                centred = "";
                toForm(++arrival, 25);
            }

            /** Android ends the whole app otherwise. */
            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail why) {
                finish();
                return true;
            }
        });
        frame.addView(web, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        pointer = new PagePointer(this, web);
        frame.addView(pointer, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        root.addView(frame, new LinearLayout.LayoutParams(0, Ui.MATCH, 1));
        setContentWithMenu(root);
        account(false);
        root.post(pointer::centre);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (done) return;
        open = true;
        server = SignInServer.start(this::onPhone);
        if (server != null) {
            phone = phonePanel();
            root.addView(phone, 0, new LinearLayout.LayoutParams(Ui.dp(this, 330), Ui.MATCH));
            watch.visible(true);
        }
        // Only now: loaded before the panel is in place, the page focuses its first field and its cursor blinks for good.
        if (web.getUrl() == null) web.loadUrl(Gumroad.BASE + LOGIN);
        else toForm(++arrival, 25); // a search that onStop ended, or a page that arrived meanwhile
    }

    @Override
    protected void onStop() {
        watch.visible(false);
        open = false;
        if (server != null) {
            server.stop(done ? 5000 : 0);
            server = null;
            root.removeView(phone);
        }
        super.onStop();
    }

    private View phonePanel() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        int p = Ui.dp(this, 26);
        col.setPadding(p, p, p, p);
        label(col, "Sign in from your phone", 21, Ui.ACCENT, true, 14);
        ImageView qr = new ImageView(this);
        qr.setImageBitmap(SignInServer.qr(server.url(), Ui.dp(this, 190)));
        col.addView(qr, new LinearLayout.LayoutParams(Ui.dp(this, 190), Ui.dp(this, 190)));
        label(col, "Scan with your camera, or open this on a phone or computer on your home network:", 14, Ui.DIM, false, 4).setPadding(0, Ui.dp(this, 14), 0, 0);
        label(col, server.url().replace("http://", ""), 20, Ui.TEXT, true, 18);
        label(col, "Or use the remote: arrows move the pointer, OK clicks, Back goes back", 13, Ui.DIM, false, 0);
        return col;
    }

    private TextView label(LinearLayout col, String s, float sp, int color, boolean bold, int gap) {
        TextView t = Ui.text(this, s, sp, color, bold);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        lp.bottomMargin = Ui.dp(this, gap);
        col.addView(t, lp);
        return t;
    }

    /** Whether there's a new page to bring into view: one that was loaded, or Gumroad's next step, which only changes the address. */
    static boolean arrived(boolean loaded, String path, String last) {
        return loaded || !Objects.equals(path, last);
    }

    /**
     * What the page shows, for form() and state(): its input boxes in order, each {type, autocomplete, inputMode}.
     * Anyone on the network can read what the phone is told, so never the address Gumroad says it wrote to.
     * Gumroad's message sits outside the form and is hidden again after a few seconds, with its words left in.
     */
    private static final String PROBE = "(function(){var all=function(s){return [].slice.call(document.querySelectorAll(s))},h=document.querySelector('h3'),"
            + "two=location.pathname.indexOf('/two-factor')===0,plain=function(e){return e?e.textContent.trim().replace(/\\S+@\\S+\\w/g,'your email'):''},"
            + "a=all('[role=alert]').filter(function(e){return e.textContent.trim()&&getComputedStyle(e).visibility!=='hidden'})[0];"
            + "return {path:location.pathname,inputs:all('input').map(function(i){return [i.type,i.autocomplete,i.inputMode]}),"
            + "busy:all('form').some(function(f){var b=f.querySelector('button[type=submit]');return !!b&&b.disabled&&!!f.querySelector('input:not([type=hidden])')}),"
            + "error:plain(a),hint:two?plain(h):''}})()";

    /** The step Gumroad's page is on, and which of its input boxes (counted as the page lists them) to type in: -1 for none. */
    record Form(String step, int first, int second, String mode) {}

    /**
     * Reads the step from the boxes themselves, not from how Gumroad marks them up today: the email box has been
     * type=email and type=text, a shown password is type=text too, and other forms' hidden boxes sit among them.
     */
    static Form form(JSONObject page) {
        String path = page.optString("path");
        JSONArray inputs = page.optJSONArray("inputs");
        int typed = -1, email = -1, password = -1, current = -1, code = -1;
        for (int i = 0; inputs != null && i < inputs.length(); i++) {
            JSONArray in = inputs.optJSONArray(i);
            if (in == null) continue;
            String type = in.optString(0), auto = in.optString(1);
            boolean text = type.isEmpty() || type.equals("text") || type.equals("email") || type.equals("tel") || type.equals("number");
            if (auto.equals("current-password")) {
                if (current < 0) current = i;
            } else if (type.equals("password")) {
                if (password < 0) password = i;
            } else if (text) {
                if (email < 0 && (type.equals("email") || auto.equals("email") || auto.equals("username"))) email = i;
                if (code < 0 && auto.equals("one-time-code")) code = i;
                if (typed < 0) typed = i;
            }
        }
        if (current >= 0) password = current;
        if (email < 0) email = typed;
        if (code < 0) code = typed;
        if (path.startsWith("/two-factor") && code >= 0) return new Form("code", code, -1, inputs.optJSONArray(code).optString(2));
        if (path.indexOf("login") > 0 && email >= 0 && password >= 0) return new Form("login", email, password, "");
        return new Form("loading", email, -1, "");
    }

    /** Gumroad takes its message away after a few seconds; the phone keeps it until the next try (busy) or the next step. */
    static String kept(String kept, String said, boolean sameStep, boolean busy) {
        return busy ? "" : !said.isEmpty() ? said : sameStep ? kept : "";
    }

    /** Names the box to bring into view, so the same one isn't brought back twice: the next step's page can have its box in the same place. */
    static String spot(JSONObject page, Form f) {
        JSONArray inputs = page.optJSONArray("inputs");
        return f.first() < 0 || inputs == null ? "" : page.optString("path") + " " + f.step() + " " + f.first() + "/" + inputs.length();
    }

    /** What the phone is told about the page. */
    static String state(JSONObject page, Form f, String error) throws JSONException {
        return new JSONObject().put("step", f.step()).put("busy", page.optBoolean("busy")).put("error", error)
                .put("mode", f.mode()).put("hint", f.step().equals("code") ? page.optString("hint") : "").toString();
    }

    /** What PROBE read, or null when the page gave no answer. */
    private static JSONObject page(String probed) {
        try {
            return new JSONObject(probed);
        } catch (JSONException | NullPointerException e) {
            return null;
        }
    }

    /** Tells the phone which step Gumroad's page is on. */
    private final VisibleTask watch = new VisibleTask(task -> main.postDelayed(task, 500), main::removeCallbacks, () -> {
        if (!server.phone()) return;
        web.evaluateJavascript(PROBE, v -> {
            JSONObject page = page(v);
            if (done || server == null || page == null) return;
            Form f = form(page);
            error = kept(error, page.optString("error"), f.step().equals(step), page.optBoolean("busy"));
            step = f.step();
            try {
                server.state(state(page, f, error));
            } catch (JSONException ignored) {
            }
        });
    });

    /** Fills in Gumroad's own form with what was typed on the phone. */
    private void onPhone(JSONObject m) {
        if (done || server == null) return;
        error = "";
        if (m.optBoolean("restart")) {
            web.loadUrl(Gumroad.BASE + LOGIN);
            return;
        }
        web.evaluateJavascript(PROBE, v -> {
            JSONObject page = page(v);
            if (done || page == null) return;
            Form f = form(page);
            // Only into the page that was just read: Gumroad may have moved on since.
            String set = "var all=document.querySelectorAll('input'),e=all[" + f.first() + "],p=all[" + f.second() + "];"
                    + "if(location.pathname!==" + JSONObject.quote(page.optString("path")) + "||all.length!==" + page.optJSONArray("inputs").length() + ")return;"
                    + "var set=function(e,v){Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(e,v);"
                    + "e.dispatchEvent(new Event('input',{bubbles:true}))};"
                    // Gumroad submits a complete 6-digit code by itself; the button is disabled then.
                    + "var go=function(e){setTimeout(function(){var b=e.form&&e.form.querySelector('button[type=submit]');if(b&&b.isConnected&&!b.disabled)b.click()},400)};";
            if (m.has("code") && f.step().equals("code")) {
                run(set + "set(e,'');set(e," + JSONObject.quote(m.optString("code")) + ");go(e)");
            } else if (m.has("email") && f.step().equals("login")) {
                run(set + "set(e," + JSONObject.quote(m.optString("email")) + ");set(p," + JSONObject.quote(m.optString("password")) + ");go(p)");
            }
        });
    }

    /** Only ever on Gumroad's own pages: the remote can wander to another site from the sign-in page. */
    private void run(String js) {
        String url = web.getUrl() == null ? "" : web.getUrl();
        if (url.startsWith(Gumroad.BASE + "/") || url.startsWith("https://app.gumroad.com/"))
            web.evaluateJavascript("(function(){" + js + "})()", null);
    }

    /**
     * Brings the box to type in (below the Apple/Google buttons) into view, with the pointer on it. Waits for the page to draw it,
     * and looks once more afterward, in case that was still the page before.
     */
    private void toForm(int turn, int tries) {
        if (done || isDestroyed() || !open || turn != arrival) return;
        web.evaluateJavascript(PROBE, v -> {
            if (turn != arrival) return;
            JSONObject page = page(v);
            Form f = page == null ? null : form(page);
            String found = f == null ? "" : spot(page, f), now = found.isEmpty() ? centred : found;
            boolean moved = !now.equals(centred);
            if (tries > 0 && (moved || centred.isEmpty())) web.postDelayed(() -> toForm(turn, tries - 1), 400);
            centred = now;
            if (moved) web.evaluateJavascript("(function(){var e=document.querySelectorAll('input')[" + f.first() + "];if(!e)return '';"
                    + "e.scrollIntoView({block:'center',behavior:'instant'});var r=e.getBoundingClientRect();"
                    + "return (r.left+r.width/2)/innerWidth+','+(r.top+r.height/2)/innerHeight;})()", at -> {
                String[] xy = at == null ? new String[0] : at.replace("\"", "").split(",");
                if (xy.length == 2 && turn == arrival) pointer.moveTo(Float.parseFloat(xy[0]) * web.getWidth(), Float.parseFloat(xy[1]) * web.getHeight());
            });
        });
    }

    /** Reaching the library (or a seller's dashboard) means the sign-in worked. */
    private boolean check(String url) {
        if (done) return true;
        Uri u = Uri.parse(url);
        String host = u.getHost() == null ? "" : u.getHost(), path = u.getPath() == null ? "" : u.getPath();
        if (!host.equals(Uri.parse(Gumroad.BASE).getHost()) && !host.equals("app.gumroad.com")) return false;
        if (!path.startsWith("/library") && !path.startsWith("/dashboard")) return false;
        done = true;
        watch.visible(false);
        CookieManager.getInstance().flush();
        if (server != null) server.state("{\"step\":\"done\"}");
        setResult(RESULT_OK);
        finish();
        return true;
    }

    // ---------------- menu ----------------

    @Override
    void home() {
        finish();
    }

    /** Starts the sign-in page again, wherever the remote has wandered to. */
    @Override
    void signIn() {
        web.loadUrl(Gumroad.BASE + LOGIN);
    }

    @Override
    View content() {
        return web;
    }

    // Nobody is signed in here, so the menu never offers these.
    @Override
    void find(String what) {}

    @Override
    void sorted() {}

    @Override
    void filtered() {}

    @Override
    void refresh() {}

    @Override
    void signedOut() {}

    /** Back closes the menu, goes back a page, then leaves. Left with the pointer at the page's left edge opens the menu, as at the start of a row of cards. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                if (side.isOpen()) toContent();
                else if (web.canGoBack()) web.goBack();
                else finish();
            }
            return true;
        }
        if (side.isOpen()) return super.dispatchKeyEvent(e);
        if (e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT && pointer.atLeft()) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) side.focus();
            return true;
        }
        return pointer.handleKey(e) || super.dispatchKeyEvent(e);
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        ((ViewGroup) web.getParent()).removeView(web);
        web.destroy();
        super.onDestroy();
    }
}
