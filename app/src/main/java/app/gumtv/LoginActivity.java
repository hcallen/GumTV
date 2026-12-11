package app.gumtv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/** Gumroad's own sign-in page. The password goes straight to Gumroad; GumTV only keeps the session, as a browser does. */
public class LoginActivity extends Activity {
    private static final String LOGIN = "/login?next=%2Flibrary";
    private final Handler main = new Handler(Looper.getMainLooper());
    private SignInServer server;
    private WebView web;
    private PagePointer pointer;
    private boolean done;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setBackgroundColor(Ui.BG);
        server = SignInServer.start(this::onPhone);
        if (server != null) root.addView(phonePanel(), new LinearLayout.LayoutParams(Ui.dp(this, 330), Ui.MATCH));

        FrameLayout frame = new FrameLayout(this);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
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
            public void onPageFinished(WebView v, String url) {
                if (!check(url)) toForm(8);
            }
        });
        frame.addView(web, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        pointer = new PagePointer(this, web);
        frame.addView(pointer, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        root.addView(frame, new LinearLayout.LayoutParams(0, Ui.MATCH, 1));
        setContentView(root);
        web.loadUrl(Gumroad.BASE + LOGIN);
        root.post(pointer::centre);
        main.postDelayed(watch, 1000);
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
        label(col, "Scan with your camera, or open this on a phone or computer on the same Wi-Fi:", 14, Ui.DIM, false, 4).setPadding(0, Ui.dp(this, 14), 0, 0);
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

    /** Tells the phone which step Gumroad's page is on. */
    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            if (done || server == null) return;
            web.evaluateJavascript("(function(){var q=function(s){return document.querySelector(s)},b=q('form button[type=submit]'),"
                    + "a=q('form [role=alert]'),h=q('h3'),two=location.pathname.indexOf('/two-factor')===0;"
                    + "return {step:two&&q('form input')?'code':q('input[type=email]')&&location.pathname.indexOf('login')>0?'login':'loading',"
                    + "busy:!!(b&&b.disabled),error:a?a.textContent:'',hint:two&&h?h.textContent:''}})()", v -> {
                if (!done && v != null && v.startsWith("{")) server.state(v);
            });
            main.postDelayed(this, 500);
        }
    };

    /** Fills in Gumroad's own form with what was typed on the phone. */
    private void onPhone(JSONObject m) {
        if (done || isDestroyed()) return;
        if (m.optBoolean("restart")) {
            web.loadUrl(Gumroad.BASE + LOGIN);
            return;
        }
        String set = "var set=function(e,v){Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(e,v);"
                + "e.dispatchEvent(new Event('input',{bubbles:true}))};"
                // Gumroad submits a complete 6-digit code by itself; the button is disabled then.
                + "var go=function(e){setTimeout(function(){var b=e.form&&e.form.querySelector('button[type=submit]');if(b&&b.isConnected&&!b.disabled)b.click()},400)};";
        if (m.has("code")) {
            run(set + "var e=document.querySelector('form input');if(location.pathname.indexOf('/two-factor')===0&&e){set(e,'');set(e,"
                    + JSONObject.quote(m.optString("code")) + ");go(e)}");
        } else if (m.has("email")) {
            run(set + "var e=document.querySelector('input[type=email]'),p=document.querySelector('input[autocomplete=current-password],input[type=password]');"
                    + "if(location.pathname.indexOf('login')>0&&e&&p){set(e," + JSONObject.quote(m.optString("email")) + ");set(p," + JSONObject.quote(m.optString("password")) + ");go(p)}");
        }
    }

    /** Only ever on Gumroad's own pages: the remote can wander to another site from the sign-in page. */
    private void run(String js) {
        String url = web.getUrl() == null ? "" : web.getUrl();
        if (url.startsWith(Gumroad.BASE + "/") || url.startsWith("https://app.gumroad.com/"))
            web.evaluateJavascript("(function(){" + js + "})()", null);
    }

    /** Brings the email field (below the Apple/Google buttons) into view, with the pointer on it. */
    private void toForm(int tries) {
        if (done || isDestroyed()) return;
        web.evaluateJavascript("(function(){var e=document.querySelector('input[type=email],input[type=text]');if(!e)return '';"
                + "e.scrollIntoView({block:'center',behavior:'instant'});var r=e.getBoundingClientRect();"
                + "return (r.left+r.width/2)/innerWidth+','+(r.top+r.height/2)/innerHeight;})()", v -> {
            String[] at = v == null ? new String[0] : v.replace("\"", "").split(",");
            if (at.length == 2) pointer.moveTo(Float.parseFloat(at[0]) * web.getWidth(), Float.parseFloat(at[1]) * web.getHeight());
            else if (tries > 0) web.postDelayed(() -> toForm(tries - 1), 400);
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
        CookieManager.getInstance().flush();
        if (server != null) server.state("{\"step\":\"done\"}");
        setResult(RESULT_OK);
        finish();
        return true;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) {
                if (web.canGoBack()) web.goBack();
                else finish();
            }
            return true;
        }
        return pointer.handleKey(e) || super.dispatchKeyEvent(e);
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (server != null) server.stop(done ? 5000 : 0);
        ((ViewGroup) web.getParent()).removeView(web);
        web.destroy();
        super.onDestroy();
    }
}
