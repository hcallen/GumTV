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
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** One purchase: its videos, in the folders and pages its creator put them in. */
public class ProductActivity extends Activity {
    private final ImageLoader images = new ImageLoader();
    private final Adapter adapter = new Adapter();
    private Content content = new Content();
    /** The folders opened to get here, outermost first; empty at the top. */
    private final List<Content.Entry> path = new ArrayList<>();
    private List<Content.Entry> rows = new ArrayList<>();
    private TextView where;
    private Video played;
    private RecyclerView list;
    private LinearLayoutManager layout;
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

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        LinearLayout row = new LinearLayout(this);
        int p = Ui.dp(this, 44);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setPadding(p, p, Ui.dp(this, 10), p);
        ImageView cover = Ui.picture(this);
        Ui.round(cover, Ui.dp(this, 10));
        left.addView(cover, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(this, 210)));
        images.load(thumb, cover, Ui.dp(this, 260));
        TextView t = Ui.line(this, 21, Ui.TEXT, true, 4);
        t.setText(title);
        t.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 6));
        left.addView(t);
        info = Ui.line(this, 14, Ui.DIM, false, 4);
        left.addView(info);
        resume = Ui.button(this, "", v -> playNext(false));
        again = Ui.button(this, "Start over", v -> playNext(true));
        for (TextView v : new TextView[]{resume, again}) {
            v.setVisibility(View.GONE);
            v.setOnKeyListener((x, key, e) -> {
                if (key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN) focus(Math.max(0, indexOf(next())));
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
            lp.topMargin = Ui.dp(this, v == resume ? 18 : 8);
            left.addView(v, lp);
        }
        row.addView(left, new LinearLayout.LayoutParams(Ui.dp(this, 310), Ui.MATCH));

        FrameLayout right = new FrameLayout(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        where = Ui.line(this, 20, Ui.ACCENT, true, 1);
        where.setPadding(Ui.dp(this, 24), p, p, 0);
        where.setVisibility(View.GONE);
        col.addView(where);
        list = new RecyclerView(this);
        layout = new LinearLayoutManager(this) {
            /** Scrolling to a row brings the heading above it along. */
            @Override
            public boolean requestChildRectangleOnScreen(RecyclerView r, View child, Rect rect, boolean now, boolean focusedOnly) {
                int at = getPosition(child);
                if (at > 0 && at < rows.size() && rows.get(at - 1).type == Content.HEADER) rect.top = -Ui.dp(ProductActivity.this, 56);
                return super.requestChildRectangleOnScreen(r, child, rect, now, focusedOnly);
            }

            /** Keeps the cards just off screen: a fast press can focus one, and a list update would drop it and lose the focus. */
            @Override
            protected void calculateExtraLayoutSpace(RecyclerView.State state, int[] extra) {
                extra[0] = extra[1] = getHeight() / 2;
            }
        };
        list.setLayoutManager(layout);
        list.setItemAnimator(null);
        list.setClipToPadding(false);
        list.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), p, Ui.dp(this, 34));
        list.setAdapter(adapter);
        col.addView(list, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        right.addView(col, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        status = new Ui.Status(this, right);
        row.addView(right, new LinearLayout.LayoutParams(0, Ui.MATCH, 1));
        root.addView(row);
        setContentView(root);
        load();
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
            StringBuilder s = new StringBuilder(c.seller);
            if (!videos.isEmpty()) s.append(s.length() > 0 ? "\n" : "").append(summary(videos));
            info.setText(s);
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
            if (err == null && found > 0) adapter.notifyItemRangeChanged(0, rows.size());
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
        return next != null;
    }

    /** Lists the folder we're in, or the purchase's top level. */
    private void showList() {
        rows = Content.listing(path.isEmpty() ? content.entries : path.get(path.size() - 1).inside);
        StringBuilder s = new StringBuilder();
        for (Content.Entry e : path) s.append(s.length() > 0 ? "  ›  " : "").append(e.title);
        where.setText(s);
        where.setVisibility(path.isEmpty() ? View.GONE : View.VISIBLE);
        list.setPadding(list.getPaddingLeft(), Ui.dp(this, path.isEmpty() ? 40 : 14), list.getPaddingRight(), list.getPaddingBottom());
        adapter.notifyDataSetChanged();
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
        final int i = at;
        layout.scrollToPositionWithOffset(i, i <= 1 ? Ui.dp(this, 50) : Ui.dp(this, 160));
        list.post(() -> {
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
        adapter.notifyDataSetChanged();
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
        FrameLayout pictureBox;
        ImageView picture;
        TextView title, sub, badge;
        ImageView icon;
        ProgressBar bar;

        Holder(View v) {
            super(v);
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int i) {
            return rows.get(i).type == Content.HEADER ? 0 : 1;
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int type) {
            ProductActivity a = ProductActivity.this;
            if (type == 0) {
                TextView t = Ui.text(a, "", 17, Ui.ACCENT, true);
                t.setPadding(Ui.dp(a, 10), Ui.dp(a, 16), 0, Ui.dp(a, 6));
                Holder h = new Holder(t);
                h.title = t;
                return h;
            }
            LinearLayout row = new LinearLayout(a);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setFocusable(true);
            row.setClickable(true);
            row.setBackground(Ui.focusable(a, Ui.CARD));
            int p = Ui.dp(a, 8);
            row.setPadding(p, p, Ui.dp(a, 14), p);
            row.setMinimumHeight(Ui.dp(a, 58));
            Holder h = new Holder(row);
            row.setOnKeyListener((x, key, e) -> {
                if (key != KeyEvent.KEYCODE_DPAD_LEFT || resume.getVisibility() != View.VISIBLE) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN) resume.requestFocus();
                return true;
            });
            h.icon = new ImageView(a);
            h.icon.setImageResource(R.drawable.ic_folder);
            LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28));
            il.setMarginStart(Ui.dp(a, 8));
            row.addView(h.icon, il);
            h.pictureBox = new FrameLayout(a);
            h.picture = Ui.videoPicture(a);
            Ui.round(h.picture, Ui.dp(a, 5));
            h.pictureBox.addView(h.picture, new FrameLayout.LayoutParams(Ui.dp(a, 96), Ui.dp(a, 54)));
            row.addView(h.pictureBox, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(Ui.dp(a, 10), 0, Ui.dp(a, 12), 0);
            h.title = Ui.line(a, 16, Ui.TEXT, true, 2);
            h.bar = Ui.bar(a);
            col.addView(h.title);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(a, 8));
            col.addView(h.bar, lp);
            row.addView(col, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
            h.sub = Ui.line(a, 13, Ui.DIM, false, 1);
            h.badge = Ui.badge(a);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
            bl.setMarginEnd(Ui.dp(a, 12));
            row.addView(h.badge, bl);
            row.addView(h.sub);
            RecyclerView.LayoutParams r = new RecyclerView.LayoutParams(Ui.MATCH, Ui.WRAP);
            r.setMargins(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
            row.setLayoutParams(r);
            return h;
        }

        @Override
        public void onBindViewHolder(Holder h, int i) {
            Content.Entry e = rows.get(i);
            h.title.setText(e.title);
            if (e.type == Content.HEADER) return;
            h.badge.setVisibility(News.isNew(e) ? View.VISIBLE : View.GONE);
            boolean folder = e.type == Content.FOLDER;
            h.icon.setVisibility(folder ? View.VISIBLE : View.GONE);
            if (folder) {
                List<Video> videos = Content.videos(e.inside);
                boolean all = true;
                for (Video v : videos) all &= finished(v);
                h.pictureBox.setVisibility(View.GONE);
                h.bar.setVisibility(View.GONE);
                h.sub.setText((all ? "✓ " : "") + summary(videos));
                h.itemView.setOnClickListener(v -> openFolder(e));
                return;
            }
            boolean video = e.type == Content.VIDEO;
            h.pictureBox.setVisibility(video ? View.VISIBLE : View.GONE);
            if (!video) {
                h.bar.setVisibility(View.GONE);
                h.sub.setText("Open");
                h.itemView.setOnClickListener(v -> open(ProductActivity.this, "", e.url, e.title, thumb, ""));
                return;
            }
            Video v = e.video;
            images.load(Stills.of(content.token, v), h.picture, Ui.dp(ProductActivity.this, 110));
            long pos = Store.position(v);
            boolean finished = Parse.finished(pos, v.durationSec);
            Ui.progress(h.bar, finished ? 0 : pos, v.durationSec);
            String length = v.durationSec > 0 ? Parse.clock(v.durationSec) : "";
            h.sub.setText(finished ? "✓ " + length : length);
            h.itemView.setOnClickListener(x -> {
                played = v;
                PlayerActivity.ask(ProductActivity.this, content.token, v.id, content.title, v.thumb.isEmpty() ? thumb : v.thumb, v.title, Store.position(v), v.durationSec);
            });
        }
    }
}
