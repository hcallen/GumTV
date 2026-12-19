package app.gumtv;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.Consumer;

/** Search, as one wide bar at the top of the screen: TV keyboards take up the lower half. */
final class SearchBar {
    private SearchBar() {}

    /** Opens it with the search there is now, or none. done gets what to look for; empty means everything. */
    static void open(Activity a, String now, Consumer<String> done) {
        Dialog dialog = new Dialog(a, R.style.Theme_GumTV_Sheet);
        Consumer<String> finish = what -> {
            dialog.dismiss();
            done.accept(what);
        };
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xF5080A0B);
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, Ui.dp(a, 44), 0, 0);
        root.addView(col, new LinearLayout.LayoutParams(Ui.dp(a, 640), Ui.WRAP));
        TextView title = Ui.text(a, "Search your library", 24, Ui.TEXT, true);
        title.setPadding(Ui.dp(a, 6), 0, 0, Ui.dp(a, 14));
        col.addView(title);

        EditText box = new EditText(a);
        box.setSingleLine(true);
        box.setInputType(InputType.TYPE_CLASS_TEXT);
        box.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        box.setHint("Product or creator");
        box.setHintTextColor(Ui.DIM);
        box.setTextColor(Ui.TEXT);
        box.setTextSize(20);
        box.setText(now);
        box.setSelection(box.length());
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0);
        box.setCompoundDrawableTintList(ColorStateList.valueOf(Ui.ACCENT));
        box.setCompoundDrawablePadding(Ui.dp(a, 14));
        int round = Ui.dp(a, 29);
        box.setBackground(Ui.focusable(Ui.box(Ui.CARD, round, Ui.dp(a, 3), Ui.ACCENT), Ui.box(Ui.CARD, round, 0, 0)));
        box.setPadding(Ui.dp(a, 22), 0, Ui.dp(a, 22), 0);
        box.setOnEditorActionListener((v, action, key) -> {
            finish.accept(typed(box));
            return true;
        });
        col.addView(box, new LinearLayout.LayoutParams(Ui.MATCH, Ui.dp(a, 58)));

        LinearLayout buttons = new LinearLayout(a);
        buttons.setPadding(0, Ui.dp(a, 16), 0, 0);
        buttons.addView(Ui.button(a, "Search", v -> finish.accept(typed(box))));
        if (!now.isEmpty()) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
            lp.leftMargin = Ui.dp(a, 12);
            buttons.addView(Ui.button(a, "Show everything", v -> finish.accept("")), lp);
        }
        col.addView(buttons);

        dialog.setContentView(root, new LinearLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        dialog.show();
        Ui.arrive(col, 0, -24);
        box.requestFocus();
    }

    private static String typed(EditText box) {
        return box.getText().toString().trim();
    }
}
