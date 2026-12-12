package app.gumtv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The library: what you were watching, the newest videos, then everything you bought. */
public class MainActivity extends Activity {
    private static final int LOGIN = 1, COLUMNS = 5;
    private final ImageLoader images = new ImageLoader();
    private final List<Parse.Product> products = new ArrayList<>();
    private List<Store.Watched> watching = new ArrayList<>();
    private List<News.Item> news = new ArrayList<>();
    /** The rows showing above the library: Adapter.WATCHING, then Adapter.NEWS. */
    private final List<Integer> top = new ArrayList<>();
    private Set<String> withNews = new HashSet<>();
    private boolean checkNow;
    private final Adapter adapter = new Adapter();
    private RecyclerView grid;
    private Ui.Status status;
    private SideBar side;
    private TextView searchLabel, videosLabel;
    /** Where focus was before the menu opened. */
    private View lastContent;
    /** Back has just closed the menu: the next one leaves the app. */
    private boolean backExits;
    private String query = "";
    private int page, pages = 1;
    private int request;
    private boolean loading;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        grid = new RecyclerView(this);
        GridLayoutManager lm = new GridLayoutManager(this, COLUMNS) {
            /** Scrolling to a card brings the heading above it along. */
            @Override
            public boolean requestChildRectangleOnScreen(RecyclerView r, View child, Rect rect, boolean now, boolean focusedOnly) {
                int at = getPosition(child);
                if (at >= 0 && at < top.size()) rect.top = 0;
                else if (at < adapter.offset() + COLUMNS) rect.top = -Ui.dp(MainActivity.this, 52);
                return super.requestChildRectangleOnScreen(r, child, rect, now, focusedOnly);
            }

            /** Keeps the cards just off screen: a fast press can focus one, and a list update would drop it and lose the focus. */
            @Override
            protected void calculateExtraLayoutSpace(RecyclerView.State state, int[] extra) {
                extra[0] = extra[1] = getHeight();
            }
        };
        lm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int i) {
                return adapter.getItemViewType(i) == Adapter.PRODUCT ? 1 : COLUMNS;
            }
        });
        grid.setLayoutManager(lm);
        grid.setItemAnimator(null);
        grid.setClipToPadding(false);
        grid.setClipChildren(false);
        grid.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 30));
        grid.setAdapter(adapter);
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView r, int dx, int dy) {
                more();
            }
        });
        root.addView(grid, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        status = new Ui.Status(this, root);

        side = new SideBar(this);
        side.item(R.drawable.ic_home, "Home", () -> {
            if (!query.isEmpty()) {
                query = "";
                reload();
            } else if (!products.isEmpty()) {
                toTop();
            }
        });
        searchLabel = side.item(R.drawable.ic_search, "Search", this::search);
        side.item(R.drawable.ic_sort, "Sort", this::sortSheet);
        videosLabel = side.item(R.drawable.ic_film, "", () -> {
            Store.prefs().edit().putBoolean("videos_only", !videosOnly()).apply();
            reload();
        });
        side.item(R.drawable.ic_refresh, "Refresh", () -> {
            Store.recheckVideos();
            checkNow = true;
            reload();
        });
        side.item(R.drawable.ic_signout, "Sign out", () -> new Sheet(this, "Sign out of Gumroad?")
                .row("Stay signed in", "", () -> {})
                .row("Sign out", "On this TV", () -> {
                    Store.signOut();
                    query = "";
                    signedOut();
                }).show());
        FrameLayout all = side.wrap(root);
        setContentView(all);
        all.getViewTreeObserver().addOnGlobalFocusChangeListener((was, now) -> {
            side.focusChanged(now);
            if (now != null && !side.isOpen()) lastContent = now;
        });
        reload();
    }

    private void toTop() {
        grid.scrollToPosition(0);
        grid.post(() -> {
            grid.stopScroll();
            View first = grid.getLayoutManager().findViewByPosition(top.isEmpty() ? 1 : 0);
            if (first != null) first.requestFocus();
        });
    }

    private void sortSheet() {
        boolean newest = sort().equals("purchase_date");
        new Sheet(this, "Sort your library")
                .row("Newest purchases", newest ? "✓ Now" : "", () -> sortBy("purchase_date"))
                .row("Recently updated", newest ? "" : "✓ Now", () -> sortBy("recently_updated")).show();
    }

    private void sortBy(String order) {
        if (order.equals(sort())) return;
        Store.prefs().edit().putString("sort", order).apply();
        reload();
    }

    private static String sort() {
        return Store.prefs().getString("sort", "purchase_date");
    }

    private static boolean videosOnly() {
        return Store.prefs().getBoolean("videos_only", true);
    }

    // ---------------- remote ----------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getKeyCode() != KeyEvent.KEYCODE_BACK) backExits = false;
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
        if (f != null && f.getParent() instanceof LinearLayout && f.getParent().getParent() instanceof HorizontalScrollView) {
            LinearLayout row = (LinearLayout) f.getParent();
            next = row.getChildAt(row.indexOfChild(f) + (left ? -1 : 1));
        } else if (f != null && f.getParent() == grid) {
            int at = grid.getChildAdapterPosition(f), column = (at - adapter.offset()) % COLUMNS;
            if (left ? column > 0 : column < COLUMNS - 1) next = grid.getLayoutManager().findViewByPosition(at + (left ? -1 : 1));
        } else if (f != null && f.focusSearch(left ? View.FOCUS_LEFT : View.FOCUS_RIGHT) != null) {
            return false;
        }
        if (next != null) next.requestFocus();
        else if (left && e.getRepeatCount() == 0) side.focus();
        return true;
    }

    private boolean toContent() {
        if (lastContent != null && lastContent.isShown() && lastContent.requestFocus()) return true;
        return (status.getVisibility() == View.VISIBLE ? status : grid).requestFocus();
    }

    /** Back opens the menu; Back again closes it, and once more leaves. */
    @Override
    public void onBackPressed() {
        if (side.isOpen()) {
            backExits = true;
            if (!toContent()) super.onBackPressed();
        } else if (!query.isEmpty()) {
            query = "";
            reload();
        } else if (backExits || !side.focus()) {
            super.onBackPressed();
        }
    }

    // ---------------- library ----------------

    @Override
    protected void onResume() {
        super.onResume();
        if (!products.isEmpty() && query.isEmpty()) {
            showTop();
            lookForNew();
        }
    }

    private void readTop() {
        watching = Store.continueWatching(12);
        news = News.list(15);
        withNews = News.purchases();
    }

    /** Brings the rows above the library, and the New labels in it, up to date. */
    private void showTop() {
        readTop();
        int at = 0;
        for (int row : new int[]{Adapter.WATCHING, Adapter.NEWS}) {
            boolean was = top.contains(row), now = !(row == Adapter.WATCHING ? watching : news).isEmpty();
            if (now && !was) {
                top.add(at, row);
                adapter.notifyItemInserted(at);
            } else if (was && !now) {
                top.remove(at);
                adapter.notifyItemRemoved(at);
            } else if (now) {
                adapter.notifyItemChanged(at);
            }
            if (now) at++;
        }
        adapter.notifyItemRangeChanged(adapter.offset(), products.size(), Adapter.NEWS);
    }

    /** Checks in the background for videos added to purchases, every few hours or after Refresh. */
    private void lookForNew() {
        final boolean now = checkNow;
        checkNow = false;
        App.run(this, () -> News.check(now), (found, err) -> {
            if (err != null || found == 0 || products.isEmpty() || !query.isEmpty()) return;
            boolean start = !grid.canScrollVertically(-1);
            showTop();
            if (start) grid.scrollToPosition(0);
        });
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == LOGIN && result == RESULT_OK) reload();
    }

    private void signIn() {
        startActivityForResult(new Intent(this, LoginActivity.class), LOGIN);
    }

    private void signedOut() {
        request++;
        clear();
        side.show(false);
        status.message("Watch what you've bought on Gumroad", "Sign in with your own Gumroad account to see your library.",
                "Sign in", (Runnable) this::signIn);
    }

    private void clear() {
        loading = false;
        products.clear();
        watching = new ArrayList<>();
        news = new ArrayList<>();
        top.clear();
        page = 0;
        pages = 1;
        adapter.notifyDataSetChanged();
    }

    private void reload() {
        clear();
        searchLabel.setText(query.isEmpty() ? "Search" : "Search: " + query);
        videosLabel.setText(videosOnly() ? "Videos only: on" : "Videos only: off");
        status.loading(videosOnly() ? "Finding your videos. The first time takes a little longer." : "");
        load();
    }

    private void more() {
        if (loading || page == 0 || page >= pages) return;
        int last = ((GridLayoutManager) grid.getLayoutManager()).findLastVisibleItemPosition();
        if (last >= adapter.getItemCount() - COLUMNS * 2) load();
    }

    private void load() {
        loading = true;
        final int id = ++request, next = page + 1;
        final String q = query, sort = sort();
        final boolean videosOnly = videosOnly();
        App.run(this, () -> {
            Parse.Library l = Gumroad.library(next, sort, q);
            if (videosOnly) Gumroad.keepVideos(l);
            return l;
        }, (lib, err) -> {
            if (id != request) return;
            loading = false;
            if (err instanceof Gumroad.SignedOut) {
                signedOut();
                return;
            }
            side.show(true);
            if (err != null) {
                if (products.isEmpty()) status.message("Can't load your library", App.explain(err), "Try again", (Runnable) this::reload);
                else pages = page; // keep what's there; Refresh tries again
                return;
            }
            page = next;
            pages = lib.pages;
            boolean first = products.isEmpty();
            int from = adapter.getItemCount();
            products.addAll(lib.products);
            if (products.isEmpty()) {
                if (page < pages) load(); // nothing to watch on this page of the library: try the next
                else empty(q, videosOnly);
                return;
            }
            if (first) {
                readTop();
                if (q.isEmpty() && !watching.isEmpty()) top.add(Adapter.WATCHING);
                if (q.isEmpty() && !news.isEmpty()) top.add(Adapter.NEWS);
                adapter.notifyDataSetChanged();
                status.hide();
                grid.post(this::toTop);
                if (q.isEmpty()) lookForNew();
            } else {
                adapter.notifyItemRangeInserted(from, lib.products.size());
            }
            grid.post(this::more);
        });
    }

    private void empty(String q, boolean videosOnly) {
        Runnable everything = () -> {
            query = "";
            if (q.isEmpty()) Store.prefs().edit().putBoolean("videos_only", false).apply();
            reload();
        };
        if (!q.isEmpty()) status.message("Nothing found for “" + q + "”", "", "Clear search", everything);
        else if (videosOnly) status.message("No videos in your library", "None of your purchases have videos.", "Show all purchases", everything);
        else status.message("Your library is empty", "Things you buy on Gumroad appear here.", "Refresh", (Runnable) this::reload);
    }

    private void search() {
        Sheet sheet = new Sheet(this, "Search your library").search("Product or creator", query, this::find);
        if (!query.isEmpty()) sheet.row("Show everything", "", () -> find(""));
        sheet.show();
    }

    private void find(String what) {
        query = what;
        reload();
    }

    @Override
    protected void onDestroy() {
        images.shutdown();
        super.onDestroy();
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Ui.Card card;
        TextView text, about;
        LinearLayout row;

        Holder(View v) {
            super(v);
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        static final int WATCHING = 0, PRODUCT = 1, NEWS = 2, HEADING = 3;

        /** Where the library's products start: after the rows, and the library's own heading. */
        int offset() {
            return top.size() + 1;
        }

        @Override
        public int getItemCount() {
            return products.isEmpty() ? 0 : products.size() + offset();
        }

        @Override
        public int getItemViewType(int i) {
            return i < top.size() ? top.get(i) : i == top.size() ? HEADING : PRODUCT;
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int type) {
            MainActivity a = MainActivity.this;
            Holder h;
            if (type == PRODUCT) {
                Ui.Card card = new Ui.Card(a, 1);
                h = new Holder(card);
                h.card = card;
                int m = Ui.dp(a, 6);
                RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(Ui.MATCH, Ui.WRAP);
                lp.setMargins(m, m, m, m);
                card.setLayoutParams(lp);
                return h;
            }
            LinearLayout col = new LinearLayout(a);
            h = new Holder(col);
            col.setLayoutParams(new RecyclerView.LayoutParams(Ui.MATCH, Ui.WRAP));
            if (type == HEADING) {
                h.text = Ui.heading(a, "");
                col.addView(h.text);
                h.about = Ui.text(a, "", 12, Ui.DIM, false);
                h.about.setPadding(Ui.dp(a, 12), 0, 0, 0);
                col.addView(h.about);
                return h;
            }
            col.setOrientation(LinearLayout.VERTICAL);
            col.setClipChildren(false);
            h.row = Ui.row(a, col, type == WATCHING ? "Continue watching" : "Newest videos");
            return h;
        }

        /** A change that's only about the New label leaves the rest of the card alone. */
        @Override
        public void onBindViewHolder(Holder h, int i, List<Object> changes) {
            if (changes.isEmpty() || h.card == null) onBindViewHolder(h, i);
            else h.card.fresh(withNews.contains(products.get(i - offset()).id));
        }

        @Override
        public void onBindViewHolder(Holder h, int i) {
            if (h.text != null) {
                h.text.setText(query.isEmpty() ? "Library" : "Results for “" + query + "”");
                h.about.setText(sort().equals("purchase_date") ? "Newest purchases first" : "Recently updated first");
                return;
            }
            if (h.row != null) {
                int focused = h.row.indexOfChild(h.row.getFocusedChild());
                h.row.removeAllViews();
                if (top.get(i) == WATCHING) for (Store.Watched w : watching) add(h.row, watchingCard(w));
                else for (News.Item n : news) add(h.row, newsCard(n));
                if (focused >= 0) h.row.getChildAt(Math.min(focused, h.row.getChildCount() - 1)).requestFocus();
                return;
            }
            Parse.Product p = products.get(i - offset());
            h.card.texts(p.title, Ui.join(p.creator, p.variants)).fresh(withNews.contains(p.id)).progress(0, 0);
            images.load(p.thumb, h.card.picture, Ui.dp(MainActivity.this, 170));
            h.card.setOnClickListener(v -> ProductActivity.open(MainActivity.this, p.id, p.url, p.title, p.thumb, ""));
        }

        private void add(LinearLayout row, View card) {
            int m = Ui.dp(MainActivity.this, 6);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(MainActivity.this, 216), Ui.MATCH);
            lp.setMargins(m, m, m, m);
            row.addView(card, lp);
        }

        private Ui.Card watchingCard(Store.Watched w) {
            Ui.Card card = new Ui.Card(MainActivity.this, 9 / 16f)
                    .texts(w.title, Ui.join(w.duration > w.pos ? Parse.clock(w.duration - w.pos) + " left" : "", w.product))
                    .progress(w.pos, w.duration);
            images.load(Stills.orElse(w, w.thumb), card.picture, Ui.dp(MainActivity.this, 210));
            card.setOnClickListener(v -> PlayerActivity.ask(MainActivity.this, w.token, w.fileId, w.product, w.thumb, w.title, w.pos, w.duration));
            return card;
        }

        /** Opens the purchase at this video. */
        private Ui.Card newsCard(News.Item n) {
            Store.Watched w = Store.get(n.video);
            Ui.Card card = new Ui.Card(MainActivity.this, 9 / 16f).texts(n.title, Ui.join(Ui.when(MainActivity.this, n.date), n.product))
                    .fresh(n.isNew).corner(n.length > 0 ? Parse.clock(n.length) : "").progress(w == null ? 0 : w.pos, w == null ? 0 : w.duration);
            images.load(n.thumb, card.picture, Ui.dp(MainActivity.this, 210));
            card.setOnClickListener(v -> ProductActivity.open(MainActivity.this, "", n.url, n.product, cover(n), n.video));
            return card;
        }

        /** The purchase's own picture, when the library has it loaded. */
        private String cover(News.Item n) {
            for (Parse.Product p : products) if (p.id.equals(n.purchase)) return p.thumb;
            return n.thumb;
        }
    }
}
