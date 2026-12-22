package app.gumtv;

import android.app.Activity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

/** A screen with the menu at its left edge: the library, a purchase with its folders, and the sign-in page. */
abstract class MenuActivity extends Activity {
    /** The library's usual order, by Gumroad's name for it. */
    static final String NEWEST = "purchase_date";
    SideBar side;
    private TextView searchLabel, filterLabel, updateLabel;
    /** Where focus was before the menu opened. */
    private View lastContent;
    /** The filter this screen last showed; another screen can change it. */
    private Filter applied = Filter.now();

    abstract void home();

    /** Shows what a search finds; empty means everything. */
    abstract void find(String what);

    abstract void sorted();

    abstract void filtered();

    abstract void refresh();

    abstract void signedOut();

    /** Opens Gumroad's sign-in page. Only asked for while signed out. */
    abstract void signIn();

    /** What takes the focus when the menu closes and the last place is gone. */
    abstract View content();

    /** The search this screen is showing, or empty. */
    String query() {
        return "";
    }

    /** The menu's entries, in order. */
    enum Entry {
        HOME, SEARCH, SORT, FILTER, REFRESH, UPDATE, SIGN_IN, SIGN_OUT;

        /** Without an account there is no library to search, sort, filter or refresh: only what works shows. */
        boolean offered(boolean signedIn) {
            return this == HOME || this == UPDATE || (this == SIGN_IN) != signedIn;
        }

        /** Whether choosing it closes the menu: its answer shows in the page. The others open something over the menu. */
        boolean closes() {
            return this == HOME || this == REFRESH || this == SIGN_IN;
        }
    }

    private final Map<Entry, TextView> entries = new EnumMap<>(Entry.class);
    private boolean signedIn = true;
    /** A check for updates is under way; this screen is the one in front. */
    private boolean checking, front;

    /** Shows the screen's content with the menu beside it. */
    void setContentWithMenu(ViewGroup content) {
        side = new SideBar(this);
        add(Entry.HOME, R.drawable.ic_home, "Home", this::home);
        add(Entry.SEARCH, R.drawable.ic_search, "Search", this::search);
        add(Entry.SORT, R.drawable.ic_sort, "Sort", this::sortSheet);
        add(Entry.FILTER, R.drawable.ic_film, "", this::filterSheet);
        add(Entry.REFRESH, R.drawable.ic_refresh, "Refresh", this::refresh);
        add(Entry.UPDATE, R.drawable.ic_update, "", this::update);
        add(Entry.SIGN_IN, R.drawable.ic_signin, "Sign in", this::signIn);
        add(Entry.SIGN_OUT, R.drawable.ic_signout, "Sign out", () -> new Sheet(this, "Sign out of Gumroad?")
                .row("Stay signed in", "", () -> {})
                .row("Sign out", "On this TV", () -> {
                    Store.signOut();
                    signedOut();
                    toContent();
                }).show());
        searchLabel = entries.get(Entry.SEARCH);
        filterLabel = entries.get(Entry.FILTER);
        updateLabel = entries.get(Entry.UPDATE);
        offer();
        labels();
        FrameLayout all = side.wrap(content);
        setContentView(all);
        all.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
            side.focusChanged(now);
            if (now != null && !side.isOpen()) lastContent = now;
        });
    }

    private void add(Entry entry, int icon, String label, Runnable run) {
        entries.put(entry, side.item(icon, label, () -> {
            run.run();
            if (entry.closes() && side.isOpen()) toContent();
        }));
    }

    /** Says whether there is an account, which decides what the menu offers. */
    void account(boolean signedIn) {
        if (this.signedIn == signedIn) return;
        this.signedIn = signedIn;
        checking = false; // a check from before never answers: its account is gone
        offer();
        labels();
    }

    private void offer() {
        for (Map.Entry<Entry, TextView> e : entries.entrySet()) side.show(e.getValue(), e.getKey().offered(signedIn));
    }

    /** Called whenever the screen loads or shows again, with the filter there is now. */
    void labels() {
        applied = Filter.now();
        Ui.setText(searchLabel, query().isEmpty() ? "Search" : "Search: " + query());
        Ui.setText(filterLabel, "Filter: " + Filter.now().label.toLowerCase(Locale.ROOT));
        Updater.Release update = Updater.waiting();
        Ui.setText(updateLabel, update == null ? "Check for updates" : "Update to " + update.version());
    }

    /** One check at a time. Its answer only shows on a screen that is still in front; otherwise the update waits in the menu. */
    private void update() {
        if (checking) return;
        checking = true;
        Ui.setText(updateLabel, "Checking…");
        App.run(this, Updater::check, (latest, err) -> {
            checking = false;
            labels();
            if (!front) return;
            if (err == null) Updater.show(this, latest);
            else Updater.failed(this, err);
        });
    }

    void search() {
        SearchBar.open(this, query(), this::find);
    }

    private void sortSheet() {
        boolean newest = sort().equals(NEWEST);
        new Sheet(this, "Sort your library")
                .row("Newest purchases", newest ? "✓ Now" : "", () -> sortBy(NEWEST))
                .row("Recently updated", newest ? "" : "✓ Now", () -> sortBy("recently_updated")).show();
    }

    private void sortBy(String order) {
        if (order.equals(sort())) return;
        Store.prefs().edit().putString("sort", order).apply();
        sorted();
    }

    static String sort() {
        return Store.prefs().getString("sort", NEWEST);
    }

    private void filterSheet() {
        Sheet sheet = new Sheet(this, "Filter your library");
        for (Filter f : Filter.values()) sheet.row(f.label, f == Filter.now() ? "✓ Now" : "", () -> {
            if (f == Filter.now()) return;
            f.choose();
            applyFilter();
        });
        sheet.show();
    }

    private void applyFilter() {
        labels();
        filtered();
    }

    @Override
    protected void onResume() {
        super.onResume();
        front = true;
        if (applied != Filter.now()) applyFilter();
    }

    @Override
    protected void onPause() {
        front = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        Sheet.closeFor(this);
        super.onDestroy();
    }

    // ---------------- remote ----------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_MENU && !side.isOpen()) {
                side.focus();
                return true;
            }
            if (side.isOpen() ? menuKey(e.getKeyCode()) : sideways(e)) return true;
        }
        return super.dispatchKeyEvent(e);
    }

    private boolean menuKey(int key) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_UP: side.move(-1); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: side.move(1); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: toContent(); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: return true;
            default: return false;
        }
    }

    /** Left and Right stay within a row; Left at its start opens the menu. */
    private boolean sideways(KeyEvent e) {
        boolean left = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT;
        if (!left && e.getKeyCode() != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
        View f = getCurrentFocus(), next = null;
        if (f != null && f.getParent() instanceof RecyclerView) {
            RecyclerView grid = (RecyclerView) f.getParent();
            GridLayoutManager lm = (GridLayoutManager) grid.getLayoutManager();
            GridLayoutManager.SpanSizeLookup spans = lm.getSpanSizeLookup();
            int at = grid.getChildAdapterPosition(f), columns = lm.getSpanCount();
            boolean cardAfter = at + 1 < lm.getItemCount() && spans.getSpanSize(at + 1) == 1;
            int column = ((GridLayoutManager.LayoutParams) f.getLayoutParams()).getSpanIndex(); // as laid out: nothing to count
            if (at >= 0 && beside(column, columns, left, cardAfter)) next = lm.findViewByPosition(at + (left ? -1 : 1));
        } else if (f != null && f.getParent() instanceof LinearLayout && ((LinearLayout) f.getParent()).getOrientation() == LinearLayout.HORIZONTAL) {
            ViewGroup row = (ViewGroup) f.getParent();
            int step = left ? -1 : 1, i = row.indexOfChild(f) + step;
            while (row.getChildAt(i) != null && row.getChildAt(i).getVisibility() != View.VISIBLE) i += step;
            next = row.getChildAt(i);
        }
        if (next != null) next.requestFocus();
        else if (left && e.getRepeatCount() == 0) side.focus();
        return true;
    }

    /** Whether a card has another on that side in its own line. */
    static boolean beside(int column, int columns, boolean left, boolean cardAfter) {
        return left ? column > 0 : column < columns - 1 && cardAfter;
    }

    /** Closes the menu: the focus goes back to where it was, or to what the screen shows now. */
    void toContent() {
        side.release();
        View now = content();
        leave(() -> lastContent != null && lastContent.isShown() && within(lastContent, now, v -> v.getParent() instanceof View p ? p : null)
                && lastContent.requestFocus(), now::requestFocus, side::close);
    }

    /** Whether something is, or lies inside, another. A list that a message now covers still counts as shown, but isn't where to go back to. */
    static <T> boolean within(T v, T root, UnaryOperator<T> parent) {
        for (T at = v; at != null; at = parent.apply(at)) if (at == root) return true;
        return false;
    }

    /** Offers the focus to each place in turn. When neither takes it (a spinner can't), the menu still closes. */
    static void leave(BooleanSupplier last, BooleanSupplier content, Runnable close) {
        if (!last.getAsBoolean() && !content.getAsBoolean()) close.run();
    }
}
