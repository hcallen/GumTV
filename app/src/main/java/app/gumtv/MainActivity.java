package app.gumtv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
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
import java.util.List;

/** The library: what you were watching, then everything you bought. */
public class MainActivity extends Activity {
    private static final int LOGIN = 1, COLUMNS = 5;
    private final ImageLoader images = new ImageLoader();
    private final List<Parse.Product> products = new ArrayList<>();
    private List<Store.Watched> watching = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private RecyclerView grid;
    private Ui.Status status;
    private TextView searchButton, sortButton;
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
        barButton("Refresh", v -> reload());
        barButton("Sign out", v -> new AlertDialog.Builder(this)
                .setMessage("Sign out of Gumroad on this TV?")
                .setPositiveButton("Sign out", (d, w) -> {
                    Store.signOut();
                    signedOut();
                })
                .setNegativeButton("Cancel", null).show());
        col.addView(bar);

        grid = new RecyclerView(this);
        GridLayoutManager lm = new GridLayoutManager(this, COLUMNS);
        lm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int i) {
                return adapter.getItemViewType(i) == Adapter.WATCHING ? COLUMNS : 1;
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

    private static String sort() {
        return Store.prefs().getString("sort", "purchase_date");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!products.isEmpty() && query.isEmpty()) {
            boolean had = !watching.isEmpty();
            watching = Store.continueWatching(12);
            if (!had && !watching.isEmpty()) adapter.notifyItemInserted(0);
            else if (had && watching.isEmpty()) adapter.notifyItemRemoved(0);
            else if (had) adapter.notifyItemChanged(0);
        }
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
        page = 0;
        pages = 1;
        adapter.notifyDataSetChanged();
    }

    private void reload() {
        clear();
        searchButton.setText(query.isEmpty() ? "Search" : "Search: " + query);
        sortButton.setText(sort().equals("purchase_date") ? "Newest purchases" : "Recently updated");
        status.loading();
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
        App.run(this, () -> Gumroad.library(next, sort, q), (lib, err) -> {
            if (id != request) return;
            loading = false;
            if (err instanceof Gumroad.SignedOut) {
                signedOut();
                return;
            }
            bar.setVisibility(View.VISIBLE);
            if (err != null) {
                if (next == 1) status.message("Can't load your library", App.explain(err), "Try again", (Runnable) this::reload);
                else pages = page; // keep what's there; Refresh tries again
                return;
            }
            page = next;
            pages = lib.pages;
            if (next == 1) {
                products.addAll(lib.products);
                if (q.isEmpty()) watching = Store.continueWatching(12);
                adapter.notifyDataSetChanged();
                if (products.isEmpty()) {
                    if (q.isEmpty()) status.message("Your library is empty", "Things you buy on Gumroad appear here.", "Refresh", (Runnable) this::reload);
                    else status.message("Nothing found for “" + q + "”", "", "Show everything", (Runnable) () -> {
                        query = "";
                        reload();
                    });
                    return;
                }
                status.hide();
                grid.post(() -> {
                    grid.scrollToPosition(0);
                    grid.requestFocus();
                });
            } else {
                int from = adapter.getItemCount();
                products.addAll(lib.products);
                adapter.notifyItemRangeInserted(from, lib.products.size());
            }
            grid.post(this::more);
        });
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
        TextView title, sub;
        LinearLayout row;

        Holder(View v) {
            super(v);
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        static final int WATCHING = 0, PRODUCT = 1;

        private int offset() {
            return watching.isEmpty() ? 0 : 1;
        }

        @Override
        public int getItemCount() {
            return products.size() + offset();
        }

        @Override
        public int getItemViewType(int i) {
            return i < offset() ? WATCHING : PRODUCT;
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int type) {
            MainActivity a = MainActivity.this;
            int m = Ui.dp(a, 8);
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            Holder h = new Holder(card);
            if (type == WATCHING) {
                card.addView(heading("Continue watching"));
                HorizontalScrollView scroll = new HorizontalScrollView(a);
                scroll.setHorizontalScrollBarEnabled(false);
                scroll.setFocusable(false);
                h.row = new LinearLayout(a);
                scroll.addView(h.row);
                card.addView(scroll);
                card.addView(heading("Library"));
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
            card.addView(h.picture, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(a, 140)));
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

        @Override
        public void onBindViewHolder(Holder h, int i) {
            if (h.row != null) {
                boolean focused = h.row.hasFocus();
                h.row.removeAllViews();
                for (Store.Watched w : watching) h.row.addView(watchingCard(w));
                if (focused) h.row.getChildAt(0).requestFocus();
                return;
            }
            Parse.Product p = products.get(i - offset());
            h.title.setText(p.title);
            h.sub.setText(p.variants.isEmpty() ? p.creator : p.creator.isEmpty() ? p.variants : p.creator + " · " + p.variants);
            images.load(p.thumb, h.picture, Ui.dp(MainActivity.this, 170));
            h.itemView.setOnClickListener(v -> ProductActivity.open(MainActivity.this, p.url, p.title, p.thumb));
        }

        private View watchingCard(Store.Watched w) {
            MainActivity a = MainActivity.this;
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setFocusable(true);
            card.setClickable(true);
            card.setBackground(Ui.focusable(a, Ui.CARD));
            int pad = Ui.dp(a, 6);
            card.setPadding(pad, pad, pad, pad);
            ImageView pic = Ui.picture(a);
            Ui.round(pic, Ui.dp(a, 6));
            card.addView(pic, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(a, 112)));
            ProgressBar p = Ui.bar(a);
            Ui.progress(p, w.pos, w.duration);
            card.addView(p, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(a, 8)));
            TextView t = Ui.line(a, 14, Ui.TEXT, true, 1), s = Ui.line(a, 12, Ui.DIM, false, 1);
            t.setText(w.title);
            s.setText(w.product);
            card.addView(t);
            card.addView(s);
            images.load(w.thumb, pic, Ui.dp(a, 210));
            card.setOnClickListener(v -> PlayerActivity.open(a, w.token, w.fileId, w.product, w.thumb));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 212), Ui.WRAP);
            lp.setMargins(Ui.dp(a, 8), Ui.dp(a, 2), Ui.dp(a, 8), Ui.dp(a, 2));
            card.setLayoutParams(lp);
            return card;
        }
    }
}
