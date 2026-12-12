package app.gumtv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** One purchase: its videos, in the folders and pages its creator put them in. */
public class ProductActivity extends Activity {
    private static final int COLUMNS = 3;
    private final ImageLoader images = new ImageLoader();
    private final Adapter adapter = new Adapter();
    private Content content = new Content();
    /** The folders opened to get here, outermost first; empty at the top. */
    private final List<Content.Entry> path = new ArrayList<>();
    private List<Content.Entry> rows = new ArrayList<>();
    private TextView where;
    private Video played;
    private RecyclerView list;
    private GridLayoutManager layout;
    private LinearLayout head;
    private TextView info, resume, again;
    private Ui.Status status;
    private String url, title, thumb;

    /** The purchase's id is empty for a page inside one; find is a video to go straight to, or empty. */
    static void open(Context c, String id, String url, String title, String thumb, String find) {
        c.startActivity(new Intent(c, ProductActivity.class).putExtra("id", id).putExtra("url", url).putExtra("title", title)
                .putExtra("thumb", thumb).putExtra("find", find));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        url = getIntent().getStringExtra("url");
        title = getIntent().getStringExtra("title");
        thumb = getIntent().getStringExtra("thumb");
        head = head();
        FrameLayout root = new FrameLayout(this);
        list = new RecyclerView(this);
        layout = new GridLayoutManager(this, COLUMNS) {
            /** Going up to the first cards shows the top of the page; further down, a heading comes along with its cards. */
            @Override
            public boolean requestChildRectangleOnScreen(RecyclerView r, View child, Rect rect, boolean now, boolean focusedOnly) {
                int at = getPosition(child) - 1;
                if (at < 0) rect.top = 0;
                else if (at < firstLine()) rect.top = -child.getTop() + head.getTop();
                else for (int i = at - 1; i >= Math.max(0, at - COLUMNS); i--)
                    if (i < rows.size() && rows.get(i).type == Content.HEADER) rect.top = -Ui.dp(ProductActivity.this, 48);
                return super.requestChildRectangleOnScreen(r, child, rect, now, focusedOnly);
            }

            /** Keeps the cards just off screen: a fast press can focus one, and a list update would drop it and lose the focus. */
            @Override
            protected void calculateExtraLayoutSpace(RecyclerView.State state, int[] extra) {
                extra[0] = extra[1] = getHeight() / 2;
            }
        };
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int i) {
                return adapter.getItemViewType(i) == Adapter.CARD ? 1 : COLUMNS;
            }
        });
        list.setLayoutManager(layout);
        list.setItemAnimator(null);
        list.setClipToPadding(false);
        list.setClipChildren(false);
        list.setPadding(Ui.dp(this, 42), Ui.dp(this, 28), Ui.dp(this, 42), Ui.dp(this, 34));
        list.setAdapter(adapter);
        root.addView(list, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        FrameLayout below = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH);
        lp.topMargin = Ui.dp(this, 180);
        root.addView(below, lp);
        status = new Ui.Status(this, below);
        setContentView(root);
        load();
    }

    /** Cover, title and buttons, as the first item of the list. */
    private LinearLayout head() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), Ui.dp(this, 10));
        ImageView cover = Ui.picture(this);
        Ui.round(cover, Ui.dp(this, 12));
        row.addView(cover, new LinearLayout.LayoutParams(Ui.dp(this, 124), Ui.dp(this, 124)));
        images.load(thumb, cover, Ui.dp(this, 130));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(Ui.dp(this, 20), 0, 0, 0);
        TextView t = Ui.line(this, 26, Ui.TEXT, true, 2);
        t.setText(title);
        text.addView(t);
        info = Ui.line(this, 14, Ui.DIM, false, 2);
        info.setPadding(0, Ui.dp(this, 2), 0, 0);
        text.addView(info);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(0, Ui.dp(this, 12), 0, 0);
        resume = Ui.button(this, "", v -> playNext(false));
        again = Ui.button(this, "⏮  Start over", v -> playNext(true));
        for (TextView v : new TextView[]{resume, again}) {
            v.setVisibility(View.GONE);
            v.setOnKeyListener((x, key, e) -> {
                if (key != KeyEvent.KEYCODE_DPAD_DOWN) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN) focus(0);
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
            lp.setMarginEnd(Ui.dp(this, 12));
            buttons.addView(v, lp);
        }
        text.addView(buttons);
        row.addView(text, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        col.addView(row);
        where = Ui.line(this, 20, Ui.TEXT, true, 1);
        where.setPadding(Ui.dp(this, 6), Ui.dp(this, 8), 0, Ui.dp(this, 4));
        where.setVisibility(View.GONE);
        col.addView(where);
        col.setLayoutParams(new RecyclerView.LayoutParams(Ui.MATCH, Ui.WRAP));
        return col;
    }

    /** How many entries are above or in the first line of cards. */
    private int firstLine() {
        int i = 0;
        while (i < rows.size() && rows.get(i).type == Content.HEADER) i++;
        int end = i;
        while (end < rows.size() && end < i + COLUMNS && rows.get(end).type != Content.HEADER) end++;
        return end;
    }

    private void load() {
        status.loading();
        App.run(this, () -> Gumroad.content(url, title), (c, err) -> {
            if (err != null) {
                status.message("Can't open this", App.explain(err), "Try again", (Runnable) this::load, "Go back", (Runnable) this::finish);
                return;
            }
            content = c;
            List<Video> videos = c.videos();
            if (c.entries.isEmpty()) {
                status.message("No videos in this purchase", "", "Go back", (Runnable) this::finish);
                return;
            }
            status.hide();
            path.clear();
            showList();
            lookForNew();
            if (find(getIntent().getStringExtra("find"))) return;
            boolean playable = showResume(), folders = false, begun = false;
            for (Content.Entry e : rows) folders |= e.type == Content.FOLDER;
            for (Video v : videos) begun |= Store.watchedAt(v) > 0;
            if (playable && (begun || !folders)) resume.post(resume::requestFocus);
            else focus(0);
        });
    }

    /** Opens the folders a video is in, and puts the focus on it. */
    private boolean find(String id) {
        int at = Content.indexOf(content.videos(), id);
        if (at < 0) return false;
        Video v = content.videos().get(at);
        for (int i = 0; i < rows.size(); i++) {
            if (!Content.videos(rows.get(i).inside).contains(v)) continue;
            path.add(rows.get(i));
            showList();
            i = -1;
        }
        showResume();
        focus(Math.max(0, indexOf(v)));
        return true;
    }

    /** Opening a purchase is also a chance to notice what's been added to it. */
    private void lookForNew() {
        Parse.Product p = new Parse.Product();
        p.id = getIntent().getStringExtra("id");
        p.url = url;
        p.title = title;
        p.thumb = thumb;
        final Content c = content;
        App.run(this, () -> News.look(p, c), (found, err) -> {
            if (err == null && found > 0) adapter.notifyItemRangeChanged(1, rows.size());
        });
    }

    /** "12 videos · 1 h 5 min" */
    private static String summary(List<Video> videos) {
        long total = 0;
        for (Video v : videos) total += v.durationSec;
        String s = videos.size() + (videos.size() == 1 ? " video" : " videos");
        return total < 60 ? s : s + " · " + (total >= 3600 ? total / 3600 + " h " + total / 60 % 60 + " min" : total / 60 + " min");
    }

    private static boolean finished(Video v) {
        return Parse.finished(Store.position(v), v.durationSec);
    }

    /** The video to continue with: the last one watched, or the one after it when that's finished. */
    private Video next() {
        List<Video> videos = content.videos();
        int latest = -1;
        long when = 0;
        for (int i = 0; i < videos.size(); i++) {
            if (Store.watchedAt(videos.get(i)) > when) {
                when = Store.watchedAt(videos.get(i));
                latest = i;
            }
        }
        if (latest < 0) return videos.isEmpty() ? null : videos.get(0);
        if (finished(videos.get(latest)) && latest + 1 < videos.size()) latest++;
        return videos.get(latest);
    }

    /** The big button: Play the first time, then Continue with where you are. False when there's nothing to play. */
    private boolean showResume() {
        Video next = next();
        resume.setVisibility(next != null ? View.VISIBLE : View.GONE);
        long pos = next == null ? 0 : Store.position(next);
        boolean midway = pos > 0 && !finished(next), begun = false;
        again.setVisibility(midway ? View.VISIBLE : View.GONE);
        for (Video v : content.videos()) begun |= Store.watchedAt(v) > 0;
        resume.setText(midway ? "▶  Continue from " + Parse.clock(pos) : begun ? "▶  Continue" : "▶  Play");
        int watched = 0;
        for (Video v : content.videos()) if (finished(v)) watched++;
        info.setText(Ui.join(content.seller, content.videos().isEmpty() ? "" : summary(content.videos()), watched > 0 ? watched + " watched" : ""));
        return next != null;
    }

    /** Lists the folder we're in, or the purchase's top level. */
    private void showList() {
        int before = rows.size();
        rows = Content.listing(path.isEmpty() ? content.entries : path.get(path.size() - 1).inside);
        StringBuilder s = new StringBuilder();
        for (Content.Entry e : path) s.append(s.length() > 0 ? "  ›  " : "").append(e.title);
        boolean folders = false;
        for (Content.Entry e : rows) folders |= e.type == Content.FOLDER;
        where.setText(path.isEmpty() ? folders ? "Folders" : "Videos" : s);
        where.setVisibility(!rows.isEmpty() && rows.get(0).type == Content.HEADER && path.isEmpty() ? View.GONE : View.VISIBLE);
        adapter.notifyItemRangeRemoved(1, before);
        adapter.notifyItemRangeInserted(1, rows.size());
    }

    private void openFolder(Content.Entry folder) {
        path.add(folder);
        showList();
        int at = indexOf(next()); // where you are, when it's in here
        focus(Math.max(0, at));
    }

    private int indexOf(Video v) {
        for (int i = 0; v != null && i < rows.size(); i++) if (rows.get(i).video == v) return i;
        return -1;
    }

    /** Puts the remote's focus on a row, or the first one after it that can have it. */
    private void focus(int at) {
        while (at < rows.size() && rows.get(at).type == Content.HEADER) at++;
        if (at >= rows.size()) return;
        final int i = at + 1; // after the page's head
        if (at < firstLine()) layout.scrollToPositionWithOffset(0, 0);
        else layout.scrollToPositionWithOffset(i, Ui.dp(this, 130));
        list.post(() -> {
            list.stopScroll(); // one towards whatever had the focus in between
            View v = layout.findViewByPosition(i);
            if (v != null) v.requestFocus();
        });
    }

    /** Back leaves the folder first, then the purchase. */
    @Override
    public void onBackPressed() {
        if (path.isEmpty()) {
            super.onBackPressed();
            return;
        }
        Content.Entry left = path.remove(path.size() - 1);
        showList();
        focus(Math.max(0, rows.indexOf(left)));
    }

    private void playNext(boolean startOver) {
        Video v = next();
        if (v != null) play(v, startOver);
    }

    private void play(Video v, boolean startOver) {
        played = v;
        PlayerActivity.open(this, content.token, v.id, content.title, v.thumb.isEmpty() ? thumb : v.thumb, startOver);
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        if (content.entries.isEmpty()) return;
        boolean button = resume.hasFocus() || again.hasFocus();
        showResume(); // progress may have moved on
        adapter.notifyItemRangeChanged(1, rows.size());
        if (button) {
            resume.post(resume::requestFocus);
            return;
        }
        int at = indexOf(next()); // the last one played may not be the one that was picked
        focus(at >= 0 ? at : Math.max(0, indexOf(played)));
    }

    @Override
    protected void onDestroy() {
        images.shutdown();
        super.onDestroy();
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(View v) {
            super(v);
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        static final int HEAD = 0, HEADING = 1, CARD = 2;

        @Override
        public int getItemCount() {
            return rows.size() + 1;
        }

        @Override
        public int getItemViewType(int i) {
            return i == 0 ? HEAD : rows.get(i - 1).type == Content.HEADER ? HEADING : CARD;
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int type) {
            ProductActivity a = ProductActivity.this;
            if (type == HEAD) {
                if (head.getParent() != null) ((ViewGroup) head.getParent()).removeView(head);
                return new Holder(head);
            }
            View v = type == HEADING ? Ui.heading(a, "") : new Ui.Card(a, 9 / 16f);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(Ui.MATCH, Ui.WRAP);
            int m = type == HEADING ? 0 : Ui.dp(a, 6);
            lp.setMargins(m, m, m, m);
            v.setLayoutParams(lp);
            return new Holder(v);
        }

        @Override
        public void onBindViewHolder(Holder h, int i) {
            if (i == 0) return;
            Content.Entry e = rows.get(i - 1);
            if (e.type == Content.HEADER) {
                ((TextView) h.itemView).setText(e.title);
                return;
            }
            ProductActivity a = ProductActivity.this;
            Ui.Card card = (Ui.Card) h.itemView;
            card.folder(e.type == Content.FOLDER).fresh(News.isNew(e)).corner("").progress(0, 0);
            String picture = thumb;
            if (e.type == Content.FOLDER) {
                List<Video> videos = Content.videos(e.inside);
                int watched = 0;
                for (Video v : videos) if (finished(v)) watched++;
                card.texts(e.title, Ui.join(summary(videos), watched == videos.size() ? "✓ Watched" : watched > 0 ? watched + " watched" : ""));
                picture = Stills.of(content.token, videos.get(0));
                card.setOnClickListener(v -> openFolder(e));
            } else if (e.type == Content.LINK) {
                card.texts(e.title, Ui.when(a, e.time));
                card.setOnClickListener(v -> open(a, "", e.url, e.title, thumb, ""));
            } else {
                Video v = e.video;
                long pos = Store.position(v);
                boolean done = finished(v);
                card.corner(v.durationSec > 0 ? Parse.clock(v.durationSec) : "").progress(pos, v.durationSec)
                        .texts(v.title, Ui.join(done ? "✓ Watched" : pos > 0 && v.durationSec > 0 ? Parse.clock(v.durationSec - pos) + " left" : "",
                                Ui.when(a, News.uploaded(v.id))));
                picture = Stills.of(content.token, v);
                card.setOnClickListener(x -> {
                    played = v;
                    PlayerActivity.ask(a, content.token, v.id, content.title, v.thumb.isEmpty() ? thumb : v.thumb, v.title, Store.position(v), v.durationSec);
                });
            }
            images.load(picture, card.picture, Ui.dp(a, 280));
        }
    }
}
