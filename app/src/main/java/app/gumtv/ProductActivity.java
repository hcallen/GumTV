package app.gumtv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** One purchase: its videos, under the headings its creator gave them. */
public class ProductActivity extends Activity {
    private final ImageLoader images = new ImageLoader();
    private final Adapter adapter = new Adapter();
    private Content content = new Content();
    private RecyclerView list;
    private LinearLayoutManager layout;
    private TextView info, resume, again;
    private Ui.Status status;
    private String url, title, thumb;

    static void open(Context c, String url, String title, String thumb) {
        c.startActivity(new Intent(c, ProductActivity.class).putExtra("url", url).putExtra("title", title).putExtra("thumb", thumb));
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
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
            lp.topMargin = Ui.dp(this, v == resume ? 18 : 8);
            left.addView(v, lp);
        }
        row.addView(left, new LinearLayout.LayoutParams(Ui.dp(this, 310), Ui.MATCH));

        FrameLayout right = new FrameLayout(this);
        list = new RecyclerView(this);
        layout = new LinearLayoutManager(this);
        list.setLayoutManager(layout);
        list.setItemAnimator(null);
        list.setClipToPadding(false);
        list.setPadding(Ui.dp(this, 14), Ui.dp(this, 34), p, Ui.dp(this, 34));
        list.setAdapter(adapter);
        right.addView(list, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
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
            long total = 0;
            for (Video v : videos) total += v.durationSec;
            StringBuilder s = new StringBuilder(c.seller);
            if (!videos.isEmpty()) s.append(s.length() > 0 ? "\n" : "").append(videos.size()).append(videos.size() == 1 ? " video" : " videos");
            if (total >= 60) s.append(" · ").append(total >= 3600 ? total / 3600 + " h " + total / 60 % 60 + " min" : total / 60 + " min");
            info.setText(s);
            adapter.notifyDataSetChanged();
            if (c.entries.isEmpty()) {
                status.message("No videos in this purchase", "", "Go back", (Runnable) this::finish);
                return;
            }
            status.hide();
            showResume();
        });
    }

    /** The video to continue with: the last one watched, or the one after it when that's finished. */
    private int start() {
        int first = -1, latest = -1;
        long when = 0;
        for (int i = 0; i < content.entries.size(); i++) {
            Content.Entry e = content.entries.get(i);
            if (e.type == Content.HEADER) continue;
            if (first < 0) first = i;
            if (e.type == Content.VIDEO && Store.watchedAt(e.video) > when) {
                when = Store.watchedAt(e.video);
                latest = i;
            }
        }
        if (latest < 0) return first;
        Video v = content.entries.get(latest).video;
        if (Parse.finished(Store.position(v), v.durationSec))
            for (int i = latest + 1; i < content.entries.size(); i++)
                if (content.entries.get(i).type == Content.VIDEO) return i;
        return latest;
    }

    /** The big button: Play the first time, then Continue with where you are. */
    private void showResume() {
        int i = start();
        Content.Entry e = i < 0 ? null : content.entries.get(i);
        boolean video = e != null && e.type == Content.VIDEO;
        resume.setVisibility(video ? View.VISIBLE : View.GONE);
        long pos = video ? Store.position(e.video) : 0;
        boolean midway = pos > 0 && !Parse.finished(pos, e.video.durationSec);
        again.setVisibility(midway ? View.VISIBLE : View.GONE);
        focus(i);
        if (!video) return;
        boolean begun = false;
        for (Video v : content.videos()) begun |= Store.watchedAt(v) > 0;
        resume.setText(midway ? "▶  Continue from " + Parse.clock(pos) : begun ? "▶  Continue" : "▶  Play");
        resume.post(resume::requestFocus);
    }

    private void playNext(boolean startOver) {
        int i = start();
        if (i >= 0 && content.entries.get(i).type == Content.VIDEO) play(content.entries.get(i).video, startOver);
    }

    private void play(Video v, boolean startOver) {
        PlayerActivity.open(this, content.token, v.id, content.title, v.thumb.isEmpty() ? thumb : v.thumb, startOver);
    }

    private void focus(int i) {
        if (i < 0) return;
        layout.scrollToPositionWithOffset(i, i <= 1 ? Ui.dp(this, 60) : Ui.dp(this, 160));
        if (content.entries.get(i).type == Content.VIDEO) return; // the Continue button takes the focus
        list.post(() -> {
            View v = layout.findViewByPosition(i);
            if (v != null) v.requestFocus();
        });
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        if (content.entries.isEmpty()) return;
        adapter.notifyDataSetChanged(); // progress may have moved on
        showResume();
    }

    @Override
    protected void onDestroy() {
        images.shutdown();
        super.onDestroy();
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        FrameLayout pictureBox;
        ImageView picture;
        TextView title, sub;
        ProgressBar bar;

        Holder(View v) {
            super(v);
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @Override
        public int getItemCount() {
            return content.entries.size();
        }

        @Override
        public int getItemViewType(int i) {
            return content.entries.get(i).type == Content.HEADER ? 0 : 1;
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
            h.pictureBox = new FrameLayout(a);
            h.picture = Ui.picture(a);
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
            row.addView(h.sub);
            RecyclerView.LayoutParams r = new RecyclerView.LayoutParams(Ui.MATCH, Ui.WRAP);
            r.setMargins(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
            row.setLayoutParams(r);
            return h;
        }

        @Override
        public void onBindViewHolder(Holder h, int i) {
            Content.Entry e = content.entries.get(i);
            h.title.setText(e.title);
            if (e.type == Content.HEADER) return;
            boolean video = e.type == Content.VIDEO;
            h.pictureBox.setVisibility(video && !e.video.thumb.isEmpty() ? View.VISIBLE : View.GONE);
            if (!video) {
                h.bar.setVisibility(View.GONE);
                h.sub.setText("Open");
                h.itemView.setOnClickListener(v -> open(ProductActivity.this, e.url, e.title, thumb));
                return;
            }
            Video v = e.video;
            images.load(v.thumb, h.picture, Ui.dp(ProductActivity.this, 110));
            long pos = Store.position(v);
            boolean finished = Parse.finished(pos, v.durationSec);
            Ui.progress(h.bar, finished ? 0 : pos, v.durationSec);
            String length = v.durationSec > 0 ? Parse.clock(v.durationSec) : "";
            h.sub.setText(finished ? "✓ " + length : length);
            h.itemView.setOnClickListener(x -> play(v, false));
        }
    }
}
