package app.gumtv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.text.InputType;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The library: what you were watching, then everything you bought. */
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
    private TextView searchButton, sortButton, videosButton;
    private LinearLayout bar;
    private String query = "";
    private int page, pages = 1;
    private int request;
    private boolean loading;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 44);

        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(side, Ui.dp(this, 22), side, Ui.dp(this, 10));
        bar.addView(Ui.text(this, "GumTV", 26, Ui.ACCENT, true), new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        searchButton = barButton("Search", v -> search());
        sortButton = barButton("", v -> {
            Store.prefs().edit().putString("sort", sort().equals("purchase_date") ? "recently_updated" : "purchase_date").apply();
            reload();
        });
        videosButton = barButton("", v -> {
            Store.prefs().edit().putBoolean("videos_only", !videosOnly()).apply();
            reload();
        });
        barButton("Refresh", v -> {
            Store.recheckVideos();
            checkNow = true;
            reload();
        });
        barButton("Sign out", v -> new AlertDialog.Builder(this)
                .setMessage("Sign out of Gumroad on this TV?")
                .setPositiveButton("Sign out", (d, w) -> {
                    Store.signOut();
                    signedOut();
                })
                .setNegativeButton("Cancel", null).show());
        ends(bar, 1);
        col.addView(bar);

        grid = new RecyclerView(this);
        GridLayoutManager lm = new GridLayoutManager(this, COLUMNS) {
            /** Scrolling to a card brings the heading above it along. */
            @Override
            public boolean requestChildRectangleOnScreen(RecyclerView r, View child, Rect rect, boolean now, boolean focusedOnly) {
                int at = getPosition(child);
                if (at >= 0 && at < top.size()) rect.top = 0;
                else if (!top.isEmpty() && at < top.size() + COLUMNS) rect.top = -Ui.dp(MainActivity.this, 52);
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
        grid.setPadding(side - Ui.dp(this, 8), 0, side - Ui.dp(this, 8), Ui.dp(this, 30));
        grid.setAdapter(adapter);
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView r, int dx, int dy) {
                more();
            }
        });
        col.addView(grid, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        root.addView(col, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        status = new Ui.Status(this, root);
        setContentView(root);
        reload();
    }

    private TextView barButton(String label, View.OnClickListener click) {
        TextView t = Ui.button(this, label, click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
        lp.leftMargin = Ui.dp(this, 10);
        bar.addView(t, lp);
        return t;
    }

    /** Left on the first and right on the last stay put, instead of jumping to another row. */
    private static void ends(LinearLayout row, int first) {
        View a = row.getChildAt(first), z = row.getChildAt(row.getChildCount() - 1);
        if (a == null || z == null) return;
        a.setId(View.generateViewId());
        a.setNextFocusLeftId(a.getId());
        if (z != a) z.setId(View.generateViewId());
        z.setNextFocusRightId(z.getId());
    }

    private static String sort() {
        return Store.prefs().getString("sort", "purchase_date");
    }

    private static boolean videosOnly() {
        return Store.prefs().getBoolean("videos_only", true);
    }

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
        adapter.notifyItemRangeChanged(top.size(), products.size(), Adapter.NEWS);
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
        bar.setVisibility(View.INVISIBLE);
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
        searchButton.setText(query.isEmpty() ? "Search" : "Search: " + query);
        sortButton.setText(sort().equals("purchase_date") ? "Newest purchases" : "Recently updated");
        videosButton.setText(videosOnly() ? "Videos only" : "All purchases");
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
            bar.setVisibility(View.VISIBLE);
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
                grid.post(() -> {
                    grid.scrollToPosition(0);
                    grid.requestFocus();
                });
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
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT);
        e.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        e.setHint("Product or creator");
        e.setText(query);
        e.setSelection(e.length());
        FrameLayout f = new FrameLayout(this);
        int p = Ui.dp(this, 20);
        f.setPadding(p, p / 2, p, 0);
        f.addView(e);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Search your library").setView(f)
                .setPositiveButton("Search", (x, w) -> find(e))
                .setNeutralButton("Show everything", (x, w) -> {
                    e.setText("");
                    find(e);
                }).create();
        e.setOnEditorActionListener((v, action, key) -> {
            d.dismiss();
            find(e);
            return true;
        });
        d.show();
    }

    private void find(EditText e) {
        query = e.getText().toString().trim();
        reload();
    }

    @Override
    protected void onDestroy() {
        images.shutdown();
        super.onDestroy();
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        ImageView picture;
        TextView title, sub, badge, library;
        LinearLayout row;

        Holder(View v) {
            super(v);
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        static final int WATCHING = 0, PRODUCT = 1, NEWS = 2;

        private int offset() {
            return top.size();
        }

        @Override
        public int getItemCount() {
            return products.size() + offset();
        }

        @Override
        public int getItemViewType(int i) {
            return i < offset() ? top.get(i) : PRODUCT;
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int type) {
            MainActivity a = MainActivity.this;
            int m = Ui.dp(a, 8);
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            Holder h = new Holder(card);
            if (type != PRODUCT) {
                card.addView(heading(type == WATCHING ? "Continue watching" : "Newest videos"));
                HorizontalScrollView scroll = new HorizontalScrollView(a);
                scroll.setHorizontalScrollBarEnabled(false);
                scroll.setFocusable(false);
                h.row = new LinearLayout(a);
                scroll.addView(h.row);
                card.addView(scroll);
                h.library = heading("Library");
                card.addView(h.library);
                card.setLayoutParams(new RecyclerView.LayoutParams(Ui.MATCH, Ui.WRAP));
                return h;
            }
            card.setFocusable(true);
            card.setClickable(true);
            card.setBackground(Ui.focusable(a, Ui.CARD));
            int pad = Ui.dp(a, 6);
            card.setPadding(pad, pad, pad, pad);
            h.picture = Ui.picture(a);
            Ui.round(h.picture, Ui.dp(a, 6));
            FrameLayout box = new FrameLayout(a);
            box.addView(h.picture, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
            h.badge = Ui.badge(a);
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.END);
            bl.setMargins(0, pad, pad, 0);
            box.addView(h.badge, bl);
            card.addView(box, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(a, 140)));
            h.title = Ui.line(a, 14, Ui.TEXT, true, 2);
            h.title.setMinLines(2);
            h.title.setPadding(Ui.dp(a, 4), Ui.dp(a, 6), Ui.dp(a, 4), 0);
            card.addView(h.title);
            h.sub = Ui.line(a, 12, Ui.DIM, false, 1);
            h.sub.setPadding(Ui.dp(a, 4), Ui.dp(a, 2), Ui.dp(a, 4), Ui.dp(a, 4));
            card.addView(h.sub);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(Ui.MATCH, Ui.WRAP);
            lp.setMargins(m, m, m, m);
            card.setLayoutParams(lp);
            return h;
        }

        private TextView heading(String s) {
            TextView t = Ui.text(MainActivity.this, s, 18, Ui.TEXT, true);
            t.setPadding(Ui.dp(MainActivity.this, 8), Ui.dp(MainActivity.this, 10), 0, Ui.dp(MainActivity.this, 6));
            return t;
        }

        /** A change that's only about the New label leaves the rest of the card alone. */
        @Override
        public void onBindViewHolder(Holder h, int i, List<Object> changes) {
            if (changes.isEmpty() || h.badge == null) onBindViewHolder(h, i);
            else h.badge.setVisibility(withNews.contains(products.get(i - offset()).id) ? View.VISIBLE : View.GONE);
        }

        @Override
        public void onBindViewHolder(Holder h, int i) {
            if (h.row != null) {
                int focused = h.row.indexOfChild(h.row.getFocusedChild());
                h.row.removeAllViews();
                if (top.get(i) == WATCHING) for (Store.Watched w : watching) h.row.addView(watchingCard(w));
                else for (News.Item n : news) h.row.addView(newsCard(n));
                ends(h.row, 0);
                h.library.setVisibility(i == offset() - 1 ? View.VISIBLE : View.GONE);
                if (focused >= 0) h.row.getChildAt(Math.min(focused, h.row.getChildCount() - 1)).requestFocus();
                return;
            }
            Parse.Product p = products.get(i - offset());
            h.title.setText(p.title);
            h.badge.setVisibility(withNews.contains(p.id) ? View.VISIBLE : View.GONE);
            h.sub.setText(p.variants.isEmpty() ? p.creator : p.creator.isEmpty() ? p.variants : p.creator + " · " + p.variants);
            images.load(p.thumb, h.picture, Ui.dp(MainActivity.this, 170));
            h.itemView.setOnClickListener(v -> ProductActivity.open(MainActivity.this, p.id, p.url, p.title, p.thumb, ""));
        }

        private View watchingCard(Store.Watched w) {
            return card(w.title, w.product, Stills.orElse(w.fileId, w.thumb), w.pos, w.duration, false,
                    v -> PlayerActivity.ask(MainActivity.this, w.token, w.fileId, w.product, w.thumb, w.title, w.pos, w.duration));
        }

        /** Opens the purchase at this video. */
        private View newsCard(News.Item n) {
            Store.Watched w = Store.get(n.video);
            String day = n.date == 0 ? "" : DateUtils.formatDateTime(MainActivity.this, n.date, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH) + " · ";
            return card(n.title, day + n.product, n.thumb, w == null ? 0 : w.pos, w == null ? 0 : w.duration, n.isNew,
                    v -> ProductActivity.open(MainActivity.this, "", n.url, n.product, cover(n), n.video));
        }

        /** The purchase's own picture, when the library has it loaded. */
        private String cover(News.Item n) {
            for (Parse.Product p : products) if (p.id.equals(n.purchase)) return p.thumb;
            return n.thumb;
        }

        private View card(String title, String sub, String thumb, long pos, long duration, boolean isNew, View.OnClickListener click) {
            MainActivity a = MainActivity.this;
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setFocusable(true);
            card.setClickable(true);
            card.setBackground(Ui.focusable(a, Ui.CARD));
            int pad = Ui.dp(a, 6);
            card.setPadding(pad, pad, pad, pad);
            ImageView pic = Ui.videoPicture(a);
            Ui.round(pic, Ui.dp(a, 6));
            FrameLayout box = new FrameLayout(a);
            box.addView(pic, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
            TextView badge = Ui.badge(a);
            badge.setVisibility(isNew ? View.VISIBLE : View.GONE);
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.END);
            bl.setMargins(0, pad, pad, 0);
            box.addView(badge, bl);
            card.addView(box, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(a, 112)));
            ProgressBar p = Ui.bar(a);
            Ui.progress(p, pos, duration);
            card.addView(p, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(a, 8)));
            TextView t = Ui.line(a, 14, Ui.TEXT, true, 1), s = Ui.line(a, 12, Ui.DIM, false, 1);
            t.setText(title);
            s.setText(sub);
            card.addView(t);
            card.addView(s);
            images.load(thumb, pic, Ui.dp(a, 210));
            card.setOnClickListener(click);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 212), Ui.WRAP);
            lp.setMargins(Ui.dp(a, 8), Ui.dp(a, 2), Ui.dp(a, 8), Ui.dp(a, 2));
            card.setLayoutParams(lp);
            return card;
        }
    }
}
