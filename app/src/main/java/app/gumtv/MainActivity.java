package app.gumtv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The library: what you were playing, the newest videos and audio, then everything you bought. */
public class MainActivity extends MenuActivity {
    private static final int LOGIN = 1, COLUMNS = 5;
    private final ImageLoader images = new ImageLoader();
    private final List<Parse.Product> products = new ArrayList<>();
    private List<CardData> watching = new ArrayList<>(), news = new ArrayList<>();
    private int topRequest;
    /** The rows showing above the library: Adapter.WATCHING, then Adapter.NEWS. */
    private final List<Integer> top = new ArrayList<>();
    private Set<String> withNews = new HashSet<>();
    private boolean checkNow;
    private final Adapter adapter = new Adapter();
    private RecyclerView grid;
    private Ui.Status status;
    /** Back has just closed the menu: the next one leaves the app. */
    private boolean backExits;
    private String query = "";
    /** The order the library was last loaded in. */
    private String order;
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
        lm.getSpanSizeLookup().setSpanIndexCacheEnabled(true); // or each card's column is counted from the first item at every layout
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
        setContentWithMenu(root);
        String what = getIntent().getStringExtra(FIND);
        if (what != null) query = what;
        getIntent().removeExtra(FIND);
        reload();
    }

    private static final String FIND = "find", SIGNED_OUT = "signed out";

    /** Goes to the library from another screen's menu, for a search (empty for everything) or after signing out. */
    static void open(Activity from, String find, boolean signedOut) {
        from.startActivity(new Intent(from, MainActivity.class).putExtra(FIND, find).putExtra(SIGNED_OUT, signedOut));
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String what = i.getStringExtra(FIND);
        if (i.getBooleanExtra(SIGNED_OUT, false)) signedOut();
        else if (what != null && what.isEmpty()) home();
        else if (what != null) find(what);
    }

    @Override
    void home() {
        if (!query.isEmpty()) find("");
        else if (!products.isEmpty()) toTop();
    }

    @Override
    void find(String what) {
        if (what.equals(query)) return;
        query = what;
        reload();
    }

    @Override
    void sorted() {
        reload();
    }

    @Override
    void filtered() {
        reload();
    }

    @Override
    void refresh() {
        Store.recheckVideos();
        checkNow = true;
        reload();
    }

    @Override
    String query() {
        return query;
    }

    @Override
    View content() {
        return status.getVisibility() == View.VISIBLE ? status : grid;
    }

    private void toTop() {
        grid.scrollToPosition(0);
        grid.post(() -> {
            grid.stopScroll();
            View first = grid.getLayoutManager().findViewByPosition(top.isEmpty() ? 1 : 0);
            if (first != null) first.requestFocus();
        });
    }

    // ---------------- remote ----------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getKeyCode() != KeyEvent.KEYCODE_BACK) backExits = false;
        return super.dispatchKeyEvent(e);
    }

    /** Back opens the menu; Back again closes it, and once more leaves. */
    @Override
    public void onBackPressed() {
        if (side.isOpen()) {
            backExits = true;
            toContent();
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
        if (!sort().equals(order)) reload(); // changed from a purchase's menu
        if (!products.isEmpty() && query.isEmpty()) {
            showTop();
            lookForNew();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean now) {
        super.onWindowFocusChanged(now);
        if (now) offerUpdate();
    }

    /** Looks for a new GumTV once a day, and shows it when the library is up and nothing else is open. */
    private void offerUpdate() {
        if (products.isEmpty() || !query.isEmpty() || side.isOpen() || !hasWindowFocus()) return;
        if (Updater.takeTurn()) App.run(this, Updater::check, (latest, err) -> {
            if (err != null) return;
            labels();
            offerUpdate();
        });
        else Updater.offer(this);
    }

    private record Rows(List<CardData> watching, List<CardData> news, Set<String> badges) {}

    private Rows readTop() {
        Filter filter = Filter.now();
        List<CardData> history = new ArrayList<>(), recent = new ArrayList<>();
        for (Store.Watched w : Store.continueWatching(12, filter)) {
            String sub = Ui.join(w.duration > w.pos ? Parse.clock(w.duration - w.pos) + " left" : "", w.product);
            history.add(new CardData(w.fileId, w.token, w.thumb, w.product, w.title, sub,
                    Stills.orElse(w, w.thumb), "", false, w.pos, w.duration));
        }
        for (News.Item n : News.list(15, filter)) {
            Store.Watched w = Store.get(n.video);
            recent.add(new CardData(n.video, n.url, n.purchase, n.product, n.title,
                    Ui.join(Ui.when(this, n.date), n.product), n.thumb,
                    Ui.length(n.length, n.audio), n.isNew,
                    w == null ? 0 : w.pos, w == null ? 0 : w.duration));
        }
        return new Rows(history, recent, News.purchases());
    }

    private void showTop() {
        int id = ++topRequest;
        App.run(this, this::readTop, (rows, err) -> {
            if (err != null || id != topRequest) return;
            boolean start = !grid.canScrollVertically(-1);
            boolean moved = applyTop(rows);
            if (start && moved) grid.scrollToPosition(0);
        });
    }

    private boolean applyTop(Rows rows) {
        boolean historyChanged = !watching.equals(rows.watching), newsChanged = !news.equals(rows.news);
        watching = rows.watching;
        news = rows.news;
        Set<String> previous = withNews;
        withNews = rows.badges;
        int before = top.size();
        int at = 0;
        for (int row : new int[]{Adapter.WATCHING, Adapter.NEWS}) {
            boolean was = top.contains(row), now = !(row == Adapter.WATCHING ? watching : news).isEmpty();
            if (now && !was) {
                top.add(at, row);
                adapter.notifyItemInserted(at);
            } else if (was && !now) {
                top.remove(at);
                adapter.notifyItemRemoved(at);
            } else if (now && (row == Adapter.WATCHING ? historyChanged : newsChanged)) {
                adapter.notifyItemChanged(at);
            }
            if (now) at++;
        }
        if (!previous.equals(withNews)) for (int i = 0; i < products.size(); i++) {
            String id = products.get(i).id;
            if (previous.contains(id) != withNews.contains(id)) adapter.notifyItemChanged(adapter.offset() + i, Adapter.NEWS);
        }
        return before != top.size();
    }

    /** Checks in the background for videos added to purchases, every few hours or after Refresh. */
    private void lookForNew() {
        final boolean now = checkNow;
        checkNow = false;
        App.scan(this, () -> News.check(now), (found, err) -> {
            if (err != null || found == 0 || products.isEmpty() || !query.isEmpty()) return;
            showTop();
        });
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == LOGIN && result == RESULT_OK) reload();
    }

    @Override
    void signIn() {
        startActivityForResult(new Intent(this, LoginActivity.class), LOGIN);
    }

    @Override
    void signedOut() {
        request++;
        query = "";
        order = sort();
        clear();
        status.message("Watch what you've bought on Gumroad", "Sign in with your own Gumroad account to see your library.",
                "Sign in", (Runnable) this::signIn);
        account(false); // after the message: the focus has its button to go to when the menu's entries change
    }

    private void clear() {
        loading = false;
        topRequest++;
        int count = adapter.getItemCount();
        products.clear();
        watching = new ArrayList<>();
        news = new ArrayList<>();
        top.clear();
        page = 0;
        pages = 1;
        if (count > 0) adapter.notifyItemRangeRemoved(0, count);
    }

    private void reload() {
        clear();
        order = sort();
        labels();
        status.loading(waiting(query, Filter.now()));
        if (side.isOpen()) toContent(); // asked for from the menu: what loads gets the focus
        load();
    }

    static String waiting(String query, Filter filter) {
        if (!query.isEmpty()) return "Searching for “" + query + "”";
        return filter == Filter.ALL ? "" : "Finding your " + filter.label.toLowerCase(Locale.ROOT) + ". The first time takes a little longer.";
    }

    private void more() {
        if (loading || page == 0 || page >= pages) return;
        int last = ((GridLayoutManager) grid.getLayoutManager()).findLastVisibleItemPosition();
        if (last >= adapter.getItemCount() - COLUMNS * 2) load();
    }

    private record LibraryPage(Parse.Library library, Rows rows) {}

    private void load() {
        loading = true;
        final int id = ++request, next = page + 1;
        final String q = query, sort = sort();
        final Filter filter = Filter.now();
        boolean initial = products.isEmpty();
        App.run(this, () -> {
            Parse.Library l = Gumroad.library(next, sort, q);
            if (filter != Filter.ALL) Gumroad.keep(l, filter);
            Rows rows = null;
            if (initial && !l.products.isEmpty()) {
                rows = q.isEmpty() ? readTop() : new Rows(new ArrayList<>(), new ArrayList<>(), News.purchases());
            }
            return new LibraryPage(l, rows);
        }, (result, err) -> {
            if (id != request) return;
            loading = false;
            if (err instanceof Gumroad.SignedOut) {
                signedOut();
                return;
            }
            account(true);
            if (err != null) {
                if (products.isEmpty()) status.message("Can't load your library", App.explain(err), "Try again", (Runnable) this::reload);
                else pages = page; // keep what's there; Refresh tries again
                return;
            }
            Parse.Library lib = result.library;
            page = next;
            pages = lib.pages;
            boolean first = products.isEmpty();
            int from = adapter.getItemCount();
            products.addAll(lib.products);
            if (products.isEmpty()) {
                if (page < pages) load(); // nothing to watch on this page of the library: try the next
                else empty(q, filter);
                return;
            }
            if (first) {
                watching = result.rows.watching;
                news = result.rows.news;
                withNews = result.rows.badges;
                if (q.isEmpty() && !watching.isEmpty()) top.add(Adapter.WATCHING);
                if (q.isEmpty() && !news.isEmpty()) top.add(Adapter.NEWS);
                adapter.notifyItemRangeInserted(0, adapter.getItemCount());
                status.hide();
                grid.post(this::toTop);
                if (q.isEmpty()) lookForNew();
                offerUpdate();
            } else {
                adapter.notifyItemRangeInserted(from, lib.products.size());
            }
            grid.post(this::more);
        });
    }

    private void empty(String q, Filter filter) {
        Runnable everything = () -> {
            query = "";
            if (q.isEmpty()) Filter.ALL.choose();
            reload();
        };
        if (!q.isEmpty()) status.message("Nothing found for “" + q + "”", filter == Filter.ALL ? "" : "Only purchases with " + filter.any() + " are searched.",
                "Search again", (Runnable) this::search, "Show everything", everything);
        else if (filter != Filter.ALL) status.message("No " + filter.any() + " in your library", "", "Show all purchases", everything);
        else status.message("Your library is empty", "Things you buy on Gumroad appear here.", "Refresh", (Runnable) this::reload);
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
            h.row = Ui.row(a, col, type == WATCHING ? "Continue playing" : "Newest");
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
                h.about.setText(Ui.join(sort().equals(NEWEST) ? "Newest purchases first" : "Recently updated first",
                        query.isEmpty() ? "" : "BACK shows everything"));
                return;
            }
            if (h.row != null) {
                bindRow(h.row, top.get(i) == WATCHING);
                return;
            }
            Parse.Product p = products.get(i - offset());
            h.card.texts(p.title, Ui.join(p.creator, p.variants)).fresh(withNews.contains(p.id)).progress(0, 0);
            images.load(p.thumb, h.card.picture, Ui.dp(MainActivity.this, 170));
            h.card.setOnClickListener(v -> ProductActivity.open(MainActivity.this, p.id, p.url, p.title, p.thumb, ""));
        }

        private void bindRow(LinearLayout row, boolean history) {
            List<CardData> cards = history ? watching : news;
            int focused = row.indexOfChild(row.getFocusedChild());
            String selected = focused < 0 ? null : ((CardData) row.getChildAt(focused).getTag()).id();
            while (row.getChildCount() > cards.size()) row.removeViewAt(row.getChildCount() - 1);
            for (int i = 0; i < cards.size(); i++) {
                CardData d = cards.get(i);
                Ui.Card card = (Ui.Card) row.getChildAt(i);
                if (card == null) {
                    card = new Ui.Card(MainActivity.this, 9 / 16f);
                    int m = Ui.dp(MainActivity.this, 6);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(MainActivity.this, 216), Ui.MATCH);
                    lp.setMargins(m, m, m, m);
                    row.addView(card, lp);
                }
                if (d.equals(card.getTag())) continue;
                card.setTag(d);
                card.texts(d.title(), d.subtitle()).progress(d.position(), d.duration()).fresh(d.fresh()).corner(d.corner());
                images.load(d.picture(), card.picture, Ui.dp(MainActivity.this, 210));
                card.setOnClickListener(v -> {
                    if (history) PlayerActivity.ask(MainActivity.this, d.url(), d.id(), d.product(), d.cover(),
                            d.title(), d.position(), d.duration(), () -> {});
                    else ProductActivity.open(MainActivity.this, "", d.url(), d.product(), cover(d), d.id());
                });
            }
            if (focused >= 0) row.getChildAt(CardData.focusAfter(cards, selected, focused)).requestFocus();
        }

        private String cover(CardData n) {
            for (Parse.Product p : products) if (p.id.equals(n.cover())) return p.thumb;
            return n.picture();
        }
    }
}
