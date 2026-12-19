package app.gumtv;

import android.app.Activity;
import android.app.Dialog;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A panel of choices that slides in on the right. OK chooses; Left or Back closes. */
final class Sheet {
    private final Activity a;
    private final Dialog dialog;
    private final LinearLayout panel, list;

    Sheet(Activity a, String title) {
        this.a = a;
        dialog = new Dialog(a, R.style.Theme_GumTV_Sheet);
        FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(0x88000000);
        panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.box(0xFA121619, Ui.dp(a, 12), Ui.dp(a, 1), 0x44000000 | Ui.ACCENT & 0xFFFFFF));
        panel.setPadding(Ui.dp(a, 20), Ui.dp(a, 22), Ui.dp(a, 20), Ui.dp(a, 20));
        TextView t = Ui.line(a, 20, Ui.TEXT, true, 2);
        t.setText(title);
        panel.addView(t);
        TextView hint = Ui.text(a, "OK  choose  ·  ◀ or BACK  close", 12, Ui.DIM, false);
        hint.setPadding(0, Ui.dp(a, 3), 0, Ui.dp(a, 14));
        panel.addView(hint);
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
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
