package app.gumtv;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BulletSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** A panel of choices that slides in on the right. OK chooses; Left or Back closes. */
final class Sheet {
    private static final String CLOSE = "OK  choose  ·  ◀ or BACK  close";
    private final Activity a;
    private final Dialog dialog;
    private final LinearLayout panel, list;
    private final ScrollView choices;
    private final TextView hint;

    /** The sheets and search bars made for each screen: they close with it, or Android reports a leaked window. */
    private static final Map<Dialog, Activity> made = new WeakHashMap<>();

    /** A dialog in the sheets' style, which goes when its screen does. */
    static Dialog dialog(Activity a) {
        Dialog d = new Dialog(a, R.style.Theme_GumTV_Sheet);
        made.put(d, a);
        return d;
    }

    /** Closes what a screen that is going away still has open; says how many there were. */
    static int closeFor(Activity a) {
        int n = 0;
        for (Iterator<Map.Entry<Dialog, Activity>> i = made.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<Dialog, Activity> e = i.next();
            if (e.getValue() != a) continue;
            e.getKey().dismiss();
            i.remove();
            n++;
        }
        return n;
    }

    Sheet(Activity a, String title) {
        this.a = a;
        dialog = dialog(a);
        FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(0x88000000);
        panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.box(0xFA121619, Ui.dp(a, 12), Ui.dp(a, 1), 0x44000000 | Ui.ACCENT & 0xFFFFFF));
        panel.setPadding(Ui.dp(a, 20), Ui.dp(a, 22), Ui.dp(a, 20), Ui.dp(a, 20));
        TextView t = Ui.line(a, 20, Ui.TEXT, true, 2);
        t.setText(title);
        panel.addView(t);
        hint = Ui.text(a, CLOSE, 12, Ui.DIM, false);
        hint.setPadding(0, Ui.dp(a, 3), 0, Ui.dp(a, 14));
        panel.addView(hint);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        choices = new ScrollView(a);
        choices.setVerticalScrollBarEnabled(false);
        choices.setFocusable(false);
        choices.addView(list);
        panel.addView(choices, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        int m = Ui.dp(a, 24);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(a, 370), Ui.MATCH, Gravity.END);
        lp.setMargins(m, m, m, m);
        root.addView(panel, lp);
        dialog.setContentView(root);
        dialog.setOnKeyListener((d, key, e) -> {
            if (key != KeyEvent.KEYCODE_DPAD_LEFT) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) d.dismiss();
            return true;
        });
    }

    /** Text above the choices, in a wider panel. When it's long, Up goes to it and Up and Down scroll it. */
    Sheet notes(List<Updater.Note> lines) {
        panel.getLayoutParams().width = Ui.dp(a, 480);
        choices.setLayoutParams(new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(a, 14);
        col.setPadding(side, Ui.dp(a, 4), side, Ui.dp(a, 10));
        for (Updater.Note n : lines) {
            TextView t = Ui.text(a, "", n.heading() ? 15 : 14, n.heading() ? Ui.ACCENT : Ui.TEXT, n.heading());
            t.setPadding(0, Ui.dp(a, n.heading() ? 10 : 5), 0, 0);
            t.setText(styled(n));
            col.addView(t);
        }
        ScrollView text = new ScrollView(a) {
            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                boolean more = col.getHeight() > getHeight();
                if (more == isFocusable()) return;
                setFocusable(more);
                post(() -> hint.setText(more ? "OK  choose  ·  ▲  read more  ·  ◀ or BACK  close" : CLOSE));
            }
        };
        text.setFocusable(false); // until it turns out to be too long to show at once
        text.setBackground(Ui.focusable(Ui.box(0, Ui.dp(a, 10), Ui.dp(a, 2), Ui.ACCENT), Ui.box(0, Ui.dp(a, 10), 0, 0)));
        text.addView(col);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, 0, 1);
        lp.bottomMargin = Ui.dp(a, 12);
        panel.addView(text, panel.indexOfChild(choices), lp);
        return this;
    }

    private CharSequence styled(Updater.Note n) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] parts = n.text().split("\\*\\*");
        for (int i = 0; i < parts.length; i++) {
            int from = out.length();
            out.append(parts[i]);
            if (i % 2 == 1) out.setSpan(new StyleSpan(Typeface.BOLD), from, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (n.bullet()) out.setSpan(new BulletSpan(Ui.dp(a, 10), Ui.ACCENT), 0, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return out;
    }

    /** A choice, with a line about it (or an empty one). */
    Sheet row(String title, String about, Runnable run) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(Ui.dp(a, 14), Ui.dp(a, 11), Ui.dp(a, 14), Ui.dp(a, 11));
        row.setBackground(Ui.focusable(Ui.box(0x40000000 | Ui.ACCENT & 0xFFFFFF, Ui.dp(a, 10), Ui.dp(a, 3), Ui.ACCENT), Ui.box(0xFF1B2023, Ui.dp(a, 10), 0, 0)));
        row.setFocusable(true);
        row.setClickable(true);
        TextView t = Ui.line(a, 15, Ui.TEXT, true, 1);
        t.setText(title);
        row.addView(t);
        if (!about.isEmpty()) {
            TextView v = Ui.line(a, 12, Ui.ACCENT, true, 2);
            v.setText(about);
            row.addView(v);
        }
        row.setOnClickListener(v -> {
            dialog.dismiss();
            run.run();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        lp.bottomMargin = Ui.dp(a, 6);
        list.addView(row, lp);
        return this;
    }

    void show() {
        dialog.show();
        Ui.arrive(panel, 60, 0);
        list.getChildAt(0).requestFocus();
    }
}
