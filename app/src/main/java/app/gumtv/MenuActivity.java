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

import java.util.Locale;

/** A screen with the menu at its left edge: the library, and a purchase with its folders. */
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

    /** What takes the focus when the menu closes and the last place is gone. */
    abstract View content();

    /** The search this screen is showing, or empty. */
    String query() {
        return "";
    }

    /** Shows the screen's content with the menu beside it. */
    void setContentWithMenu(View content) {
        side = new SideBar(this);
        side.item(R.drawable.ic_home, "Home", this::home);
        searchLabel = side.item(R.drawable.ic_search, "Search", this::search);
        side.item(R.drawable.ic_sort, "Sort", this::sortSheet);
        filterLabel = side.item(R.drawable.ic_film, "", this::filterSheet);
        side.item(R.drawable.ic_refresh, "Refresh", this::refresh);
        updateLabel = side.item(R.drawable.ic_update, "", this::update);
        side.item(R.drawable.ic_signout, "Sign out", () -> new Sheet(this, "Sign out of Gumroad?")
                .row("Stay signed in", "", () -> {})
                .row("Sign out", "On this TV", () -> {
                    Store.signOut();
                    signedOut();
                }).show());
        labels();
        FrameLayout all = side.wrap(content);
        setContentView(all);
        all.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
            side.focusChanged(now);
            if (now != null && !side.isOpen()) lastContent = now;
        });
    }

    /** Called whenever the screen loads or shows again, with the filter there is now. */
    void labels() {
        applied = Filter.now();
        Ui.setText(searchLabel, query().isEmpty() ? "Search" : "Search: " + query());
        Ui.setText(filterLabel, "Filter: " + Filter.now().label.toLowerCase(Locale.ROOT));
        Updater.Release update = Updater.waiting();
        Ui.setText(updateLabel, update == null ? "Check for updates" : "Update to " + update.version());
    }

    private void update() {
        Ui.setText(updateLabel, "Checking…");
        App.run(this, Updater::check, (latest, err) -> {
            labels();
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
        if (applied != Filter.now()) applyFilter();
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
            if (at >= 0 && beside(spans.getSpanIndex(at, columns), columns, left, cardAfter)) next = lm.findViewByPosition(at + (left ? -1 : 1));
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

    boolean toContent() {
        if (lastContent != null && lastContent.isShown() && lastContent.requestFocus()) return true;
        return content().requestFocus();
    }
}
