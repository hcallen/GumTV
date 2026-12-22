package app.gumtv;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.Calendar;

/** Colours and small view builders shared by every screen. */
final class Ui {
    static final int BG = 0xFF0E1012, CARD = 0xFF1B1F22, CARD_FOCUS = 0xFF2A3035, TEXT = 0xFFF2F4F5, DIM = 0xFF9AA3A8, ACCENT = 0xFFFF90E8,
            ON_ACCENT = 0xFF0B0D0E;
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

    /** Leaves a view that already says it alone: every change lays the screen out again. */
    static void setText(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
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

    /** A background that changes while its view has the focus. */
    static Drawable focusable(Drawable focused, Drawable normal) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, focused);
        s.addState(new int[]{}, normal);
        return s;
    }

    /** For text and icons on a background that fills with the accent colour when focused. */
    static ColorStateList onFocusable() {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{ON_ACCENT, TEXT});
    }

    /** Slides a panel into place from a little way off, fading in. */
    static void arrive(View v, float fromX, float fromY) {
        v.setTranslationX(dp(v.getContext(), fromX));
        v.setTranslationY(dp(v.getContext(), fromY));
        v.setAlpha(0);
        v.animate().translationX(0).translationY(0).alpha(1).setDuration(140).start();
    }

    /** A pill that fills with the accent colour when focused. */
    static TextView button(Context c, String label, View.OnClickListener click) {
        TextView b = text(c, label, 14, TEXT, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 18), dp(c, 8), dp(c, 18), dp(c, 8));
        b.setBackground(focusable(box(ACCENT, dp(c, 22), 0, 0), box(CARD_FOCUS, dp(c, 22), 0, 0)));
        b.setTextColor(onFocusable());
        b.setFocusable(true);
        b.setClickable(true);
        b.setOnClickListener(click);
        return b;
    }

    /** A titled row that scrolls sideways. Cards go into the returned layout. */
    static LinearLayout row(Context c, LinearLayout parent, String title) {
        parent.addView(heading(c, title));
        final int breathe = dp(c, 24);
        HorizontalScrollView hs = new HorizontalScrollView(c) {
            /** Shows a little of the next card, and goes all the way back for the first. */
            @Override
            protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
                int left = getScrollX(), right = left + getWidth();
                if (r.left <= breathe) return -left;
                if (r.right + breathe > right) return Math.min(r.right + breathe - right, r.left - left);
                return r.left - breathe < left ? r.left - breathe - left : 0;
            }
        };
        hs.setHorizontalScrollBarEnabled(false);
        hs.setFocusable(false);
        hs.setClipToPadding(false);
        hs.setClipChildren(false);
        LinearLayout items = new LinearLayout(c);
        items.setBaselineAligned(false);
        items.setClipChildren(false);
        hs.addView(items);
        parent.addView(hs);
        return items;
    }

    static TextView heading(Context c, String title) {
        TextView t = text(c, title, 18, TEXT, true);
        t.setPadding(dp(c, 6), dp(c, 12), 0, dp(c, 4));
        return t;
    }

    /** Picture, labels and progress over it, and two texts under it. Grows a little when focused. */
    static final class Card extends LinearLayout {
        final ImageView picture;
        private final TextView title, sub, corner, fresh;
        private final ImageView mark;
        private final View bar;
        private float done;

        /** The picture is as wide as the card, and this much of that high. */
        Card(Context c, float shape) {
            super(c);
            setOrientation(VERTICAL);
            setBackground(focusable(box(CARD_FOCUS, dp(c, 10), dp(c, 3), ACCENT), box(CARD, dp(c, 10), 0, 0)));
            setPadding(dp(c, 5), dp(c, 5), dp(c, 5), dp(c, 8));
            setFocusable(true);
            setClickable(true);
            FrameLayout pic = new FrameLayout(c) {
                @Override
                protected void onMeasure(int w, int h) {
                    super.onMeasure(w, MeasureSpec.makeMeasureSpec(Math.round(MeasureSpec.getSize(w) * shape), MeasureSpec.EXACTLY));
                }
            };
            round(pic, dp(c, 6));
            picture = videoPicture(c);
            pic.addView(picture, new FrameLayout.LayoutParams(MATCH, MATCH));
            mark = new ImageView(c);
            mark.setImageResource(R.drawable.ic_folder);
            mark.setBackgroundColor(0x66000000);
            mark.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int p = dp(c, 50);
            mark.setPadding(p, p, p, p);
            mark.setVisibility(GONE);
            pic.addView(mark, new FrameLayout.LayoutParams(MATCH, MATCH));
            corner = label(pic, TEXT, 0xCC000000, Gravity.BOTTOM | Gravity.END, 8);
            fresh = label(pic, ON_ACCENT, ACCENT, Gravity.TOP | Gravity.END, 5);
            fresh.setText("NEW");
            bar = new View(c) {
                private final Paint paint = new Paint();

                @Override
                protected void onDraw(Canvas canvas) {
                    canvas.drawColor(0x99000000);
                    paint.setColor(ACCENT);
                    canvas.drawRect(0, 0, Math.max(dp(getContext(), 4), getWidth() * done), getHeight(), paint);
                }
            };
            pic.addView(bar, new FrameLayout.LayoutParams(MATCH, dp(c, 5), Gravity.BOTTOM));
            addView(pic, new LayoutParams(MATCH, WRAP));
            title = line(c, 13, TEXT, true, 2);
            title.setPadding(dp(c, 4), dp(c, 8), dp(c, 4), 0);
            addView(title);
            sub = line(c, 11, DIM, false, 1);
            sub.setSingleLine(true);
            sub.setMarqueeRepeatLimit(-1);
            sub.setPadding(dp(c, 4), dp(c, 2), dp(c, 4), 0);
            addView(sub, new LayoutParams(MATCH, WRAP));
            setOnFocusChangeListener((v, has) -> {
                animate().scaleX(has ? 1.06f : 1).scaleY(has ? 1.06f : 1).setDuration(120).start();
                // Scrolls when it's too long. Every change lays the screen out again, so only then.
                if (has ? cut(sub) : sub.getEllipsize() != TextUtils.TruncateAt.END)
                    sub.setEllipsize(has ? TextUtils.TruncateAt.MARQUEE : TextUtils.TruncateAt.END);
                sub.setSelected(has);
            });
        }

        private static boolean cut(TextView t) {
            return t.getLayout() == null || t.getLayout().getEllipsisCount(0) > 0;
        }

        private TextView label(FrameLayout pic, int color, int fill, int where, int below) {
            Context c = getContext();
            TextView t = text(c, "", 10, color, true);
            t.setBackground(box(fill, dp(c, 4), 0, 0));
            t.setPadding(dp(c, 6), dp(c, 2), dp(c, 6), dp(c, 2));
            t.setVisibility(GONE);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP, WRAP, where);
            lp.setMargins(0, dp(c, 5), dp(c, 5), dp(c, below));
            pic.addView(t, lp);
            return t;
        }

        Card texts(String name, String about) {
            title.setText(name);
            sub.setText(about);
            sub.setVisibility(about.isEmpty() ? GONE : VISIBLE);
            return this;
        }

        Card corner(String s) {
            corner.setText(s);
            corner.setVisibility(s.isEmpty() ? GONE : VISIBLE);
            return this;
        }

        Card fresh(boolean on) {
            fresh.setVisibility(on ? VISIBLE : GONE);
            return this;
        }

        Card folder(boolean on) {
            mark.setVisibility(on ? VISIBLE : GONE);
            return this;
        }

        Card progress(long pos, long duration) {
            done = duration <= 0 ? 0 : Math.min(1f, (float) pos / duration);
            bar.setVisibility(done > 0 ? VISIBLE : GONE);
            bar.invalidate();
            return this;
        }
    }

    /** "Today", "Yesterday", "3 days ago", "Dec 1". */
    static String when(Context c, long time) {
        if (time <= 0) return "";
        Calendar day = Calendar.getInstance(), today = Calendar.getInstance();
        day.setTimeInMillis(time);
        int days = 0;
        while (days < 7 && day.before(today) && (day.get(Calendar.YEAR) != today.get(Calendar.YEAR)
                || day.get(Calendar.DAY_OF_YEAR) != today.get(Calendar.DAY_OF_YEAR))) {
            day.add(Calendar.DAY_OF_YEAR, 1);
            days++;
        }
        if (days == 0) return "Today";
        if (days == 1) return "Yesterday";
        if (days < 7) return days + " days ago";
        return DateUtils.formatDateTime(c, time, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH);
    }

    /** A length for a card's corner; a note marks audio. */
    static String length(long seconds, boolean audio) {
        return seconds <= 0 ? audio ? "♪" : "" : (audio ? "♪ " : "") + Parse.clock(seconds);
    }

    static String join(String... parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) if (p != null && !p.isEmpty()) b.append(b.length() > 0 ? " · " : "").append(p);
        return b.toString();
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
        return picture(c, new ColorDrawable(0xFF101315));
    }

    private static ImageView picture(Context c, Drawable placeholder) {
        ImageView i = new Picture(c, placeholder);
        i.setScaleType(ImageView.ScaleType.CENTER_CROP);
        return i;
    }

    /**
     * The placeholder is drawn only until there's a picture, not under it. The view must have a fixed size:
     * a new picture then leaves the layout alone, which ImageView would redo for every one of another size.
     */
    static class Picture extends ImageView {
        private final Drawable placeholder;
        private boolean swapping;

        Picture(Context c, Drawable placeholder) {
            super(c);
            this.placeholder = placeholder;
        }

        /** setImageBitmap comes through here too. */
        @Override
        public void setImageDrawable(Drawable d) {
            swapping = true;
            swap(d);
            swapping = false;
        }

        void swap(Drawable d) {
            super.setImageDrawable(d);
        }

        @Override
        public void requestLayout() {
            if (swapping) return;
            layOutAgain();
            super.requestLayout();
        }

        /** Told of each layout that does go ahead. */
        void layOutAgain() {
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (getDrawable() != null) {
                super.onDraw(canvas);
                return;
            }
            placeholder.setBounds(0, 0, getWidth(), getHeight());
            placeholder.draw(canvas);
        }
    }

    /** A picture that shows a play mark until it has something better. */
    static ImageView videoPicture(Context c) {
        LayerDrawable l = new LayerDrawable(new Drawable[]{new ColorDrawable(0xFF101315), c.getDrawable(R.drawable.ic_video)});
        l.setLayerGravity(1, Gravity.CENTER);
        l.setLayerSize(1, dp(c, 30), dp(c, 30));
        return picture(c, l);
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
