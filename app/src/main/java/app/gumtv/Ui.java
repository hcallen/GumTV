package app.gumtv;

import android.app.Activity;
import android.content.Context;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Colours and small view builders shared by every screen. */
final class Ui {
    static final int BG = 0xFF121212, CARD = 0xFF1F1F1F, TEXT = 0xFFF4F4F4, DIM = 0xFFA8A8A8, ACCENT = 0xFFFF90E8;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static TextView line(Context c, float sp, int color, boolean bold, int lines) {
        TextView t = text(c, "", sp, color, bold);
        t.setMaxLines(lines);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static GradientDrawable box(int fill, float radius, int stroke, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (stroke > 0) g.setStroke(stroke, strokeColor);
        return g;
    }

    /** Pink outline when focused. */
    static Drawable focusable(Context c, int fill) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, box(0xFF333333, dp(c, 8), dp(c, 3), ACCENT));
        s.addState(new int[]{}, box(fill, dp(c, 8), 0, 0));
        return s;
    }

    static TextView button(Context c, String label, View.OnClickListener click) {
        TextView b = text(c, label, 15, TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 18), dp(c, 9), dp(c, 18), dp(c, 9));
        b.setBackground(focusable(c, CARD));
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(click);
        return b;
    }

    static void round(View v, int radius) {
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline o) {
                o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
    }

    static ImageView picture(Context c) {
        ImageView i = new ImageView(c);
        i.setScaleType(ImageView.ScaleType.CENTER_CROP);
        i.setBackgroundColor(0xFF2A2A2A);
        return i;
    }

    /** A picture that shows a play mark until it has something better. */
    static ImageView videoPicture(Context c) {
        ImageView i = picture(c);
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                new android.graphics.drawable.ColorDrawable(0xFF2A2A2A), c.getDrawable(R.drawable.ic_video)});
        l.setLayerGravity(1, android.view.Gravity.CENTER);
        l.setLayerSize(1, dp(c, 26), dp(c, 26));
        i.setBackground(l);
        return i;
    }

    /** The "New" label. */
    static TextView badge(Context c) {
        TextView t = text(c, "New", 12, BG, true);
        t.setPadding(dp(c, 8), dp(c, 2), dp(c, 8), dp(c, 2));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(ACCENT);
        g.setCornerRadius(dp(c, 10));
        t.setBackground(g);
        t.setVisibility(View.GONE);
        return t;
    }

    static ProgressBar bar(Context c) {
        ProgressBar p = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(1000);
        p.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        return p;
    }

    static void progress(ProgressBar p, long pos, long duration) {
        boolean show = pos > 0 && duration > 0;
        p.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) p.setProgress((int) Math.min(1000, pos * 1000 / duration));
    }

    /** A centred spinner, or a message with buttons, over a screen. */
    static final class Status extends LinearLayout {
        Status(Activity a, FrameLayout parent) {
            super(a);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setVisibility(GONE);
            parent.addView(this, new FrameLayout.LayoutParams(MATCH, MATCH));
        }

        void loading() {
            loading("");
        }

        void loading(String why) {
            removeAllViews();
            ProgressBar p = new ProgressBar(getContext());
            addView(p, new LayoutParams(dp(getContext(), 56), dp(getContext(), 56)));
            if (!why.isEmpty()) {
                TextView t = text(getContext(), why, 16, DIM, false);
                t.setPadding(0, dp(getContext(), 16), 0, 0);
                addView(t, new LayoutParams(WRAP, WRAP));
            }
            setVisibility(VISIBLE);
        }

        void hide() {
            removeAllViews();
            setVisibility(GONE);
        }

        /** Buttons come as label, action, label, action… */
        void message(String title, String detail, Object... buttons) {
            removeAllViews();
            Context c = getContext();
            TextView t = text(c, title, 24, TEXT, true);
            t.setGravity(Gravity.CENTER);
            addView(t, new LayoutParams(dp(c, 620), WRAP));
            if (!detail.isEmpty()) {
                TextView d = text(c, detail, 16, DIM, false);
                d.setGravity(Gravity.CENTER);
                d.setPadding(0, dp(c, 10), 0, 0);
                addView(d, new LayoutParams(dp(c, 620), WRAP));
            }
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER);
            row.setPadding(0, dp(c, 22), 0, 0);
            for (int i = 0; i + 1 < buttons.length; i += 2) {
                Runnable r = (Runnable) buttons[i + 1];
                LayoutParams lp = new LayoutParams(WRAP, WRAP);
                lp.setMargins(dp(c, 8), 0, dp(c, 8), 0);
                TextView b = button(c, (String) buttons[i], v -> r.run());
                row.addView(b, lp);
                if (i == 0) b.post(b::requestFocus);
            }
            addView(row, new LayoutParams(WRAP, WRAP));
            setVisibility(VISIBLE);
        }
    }
}
