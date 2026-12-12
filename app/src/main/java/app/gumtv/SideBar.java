package app.gumtv;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The home screen's left menu: a slim rail of icons that opens out with labels when it has focus. It lies over the
 * content, so opening it never moves the cards. Its entries can only be focused through {@link #focus}.
 */
final class SideBar {
    private static final int RAIL = 76, OPEN = 270;
    private final Activity a;
    private final ScrollView view;
    private final LinearLayout col;
    private final List<View> entries = new ArrayList<>();
    private final List<TextView> labels = new ArrayList<>();
    private View current; // the entry focus returns to
    private boolean open;

    SideBar(Activity a) {
        this.a = a;
        view = new ScrollView(a);
        view.setVerticalScrollBarEnabled(false);
        view.setFocusable(false);
        view.setBackgroundColor(0xFF0A0C0D);
        col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(a, 12), Ui.dp(a, 18), Ui.dp(a, 12), Ui.dp(a, 24));
        view.addView(col);
        LinearLayout brand = new LinearLayout(a);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setPadding(Ui.dp(a, 7), 0, 0, Ui.dp(a, 18));
        ImageView logo = new ImageView(a);
        logo.setImageResource(R.mipmap.ic_launcher);
        brand.addView(logo, new LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 38)));
        TextView name = Ui.text(a, "GumTV", 22, Ui.ACCENT, true);
        name.setPadding(Ui.dp(a, 12), 0, 0, 0);
        brand.addView(name);
        labels.add(name);
        col.addView(brand);
    }

    /** Adds an entry, and returns its label. */
    TextView item(int icon, String label, Runnable run) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(a, 14), Ui.dp(a, 10), Ui.dp(a, 14), Ui.dp(a, 10));
        row.setFocusable(true);
        row.setClickable(true);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, Ui.box(Ui.ACCENT, Ui.dp(a, 12), 0, 0));
        s.addState(new int[]{}, Ui.box(0, Ui.dp(a, 12), 0, 0));
        row.setBackground(s);
        ColorStateList colors = new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{Ui.ON_ACCENT, Ui.TEXT});
        ImageView iv = new ImageView(a);
        iv.setImageResource(icon);
        iv.setImageTintList(colors);
        iv.setDuplicateParentStateEnabled(true);
        row.addView(iv, new LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)));
        TextView t = Ui.text(a, label, 17, Ui.TEXT, true);
        t.setSingleLine(true);
        t.setPadding(Ui.dp(a, 16), 0, 0, 0);
        t.setTextColor(colors);
        t.setDuplicateParentStateEnabled(true);
        row.addView(t);
        labels.add(t);
        row.setOnClickListener(v -> run.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        lp.bottomMargin = Ui.dp(a, 4);
        col.addView(row, lp);
        entries.add(row);
        if (current == null) current = row;
        return t;
    }

    /** Lays the menu over the content, which starts past the slim rail. */
    FrameLayout wrap(View content) {
        FrameLayout root = new FrameLayout(a);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH);
        lp.leftMargin = Ui.dp(a, RAIL);
        root.addView(content, lp);
        root.addView(view, new FrameLayout.LayoutParams(Ui.dp(a, RAIL), Ui.MATCH));
        setOpen(false);
        return root;
    }

    void show(boolean on) {
        view.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
    }

    boolean isOpen() {
        return open;
    }

    /** Opens the menu. False when it isn't showing. */
    boolean focus() {
        if (view.getVisibility() != View.VISIBLE) return false;
        setOpen(true);
        return current.requestFocus();
    }

    /** Up and Down go through the entries and stop at the ends. */
    void move(int by) {
        int i = Math.max(0, Math.min(entries.size() - 1, entries.indexOf(current) + by));
        entries.get(i).requestFocus();
    }

    /** Called whenever focus moves: the menu closes when it leaves. */
    void focusChanged(View now) {
        if (entries.contains(now)) current = now;
        else if (open && now != null) setOpen(false);
    }

    private void setOpen(boolean on) {
        open = on;
        view.setDescendantFocusability(on ? ViewGroup.FOCUS_AFTER_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        for (TextView t : labels) t.setVisibility(on ? View.VISIBLE : View.GONE);
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        lp.width = Ui.dp(a, on ? OPEN : RAIL);
        view.setLayoutParams(lp);
        view.setElevation(on ? Ui.dp(a, 12) : 0);
    }
}
