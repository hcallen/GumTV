package app.gumtv;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.Consumer;

/** A panel of choices that slides in on the right. OK chooses; Left or Back closes. */
final class Sheet {
    private final Activity a;
    private final Dialog dialog;
    private final LinearLayout panel, list;
    private EditText box;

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
            if (key != KeyEvent.KEYCODE_DPAD_LEFT || box != null && box.hasFocus()) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) d.dismiss();
            return true;
        });
    }

    private static StateListDrawable background(Activity a, int focused) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, Ui.box(focused, Ui.dp(a, 10), Ui.dp(a, 3), Ui.ACCENT));
        s.addState(new int[]{}, Ui.box(0xFF1B2023, Ui.dp(a, 10), 0, 0));
        return s;
    }

    /** A choice, with a line about it (or an empty one). */
    Sheet row(String title, String about, Runnable run) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(Ui.dp(a, 14), Ui.dp(a, 11), Ui.dp(a, 14), Ui.dp(a, 11));
        row.setBackground(background(a, 0x40000000 | Ui.ACCENT & 0xFFFFFF));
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

    /** A text box above the choices; done gets what was typed. */
    Sheet search(String hint, String text, Consumer<String> done) {
        box = new EditText(a);
        box.setSingleLine(true);
        box.setInputType(InputType.TYPE_CLASS_TEXT);
        box.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        box.setHint(hint);
        box.setHintTextColor(Ui.DIM);
        box.setTextColor(Ui.TEXT);
        box.setTextSize(15);
        box.setText(text);
        box.setSelection(box.length());
        box.setBackground(background(a, 0xFF1B2023));
        box.setPadding(Ui.dp(a, 14), Ui.dp(a, 11), Ui.dp(a, 14), Ui.dp(a, 11));
        box.setOnEditorActionListener((v, action, key) -> {
            dialog.dismiss();
            done.accept(box.getText().toString().trim());
            return true;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP);
        lp.bottomMargin = Ui.dp(a, 10);
        panel.addView(box, 2, lp);
        return row("Search", "", () -> done.accept(box.getText().toString().trim()));
    }

    void show() {
        if (box != null) dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        dialog.show();
        panel.setTranslationX(Ui.dp(a, 60));
        panel.setAlpha(0);
        panel.animate().translationX(0).alpha(1).setDuration(140).start();
        View first = box != null ? box : list.getChildAt(0);
        first.requestFocus();
    }
}
