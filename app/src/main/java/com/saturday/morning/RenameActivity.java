package com.saturday.morning;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;

/** Parent screen: give a block your own name (for example "Bedtime" instead of "Late Night"). */
public class RenameActivity extends Activity {
    private String block;
    private EditText name;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        block = Blocks.norm(getIntent().getStringExtra("block"));
        LinearLayout root = Ui.root(this);
        root.addView(Ui.header(this, "Rename this block", Blocks.defaultName(block), null));
        LinearLayout list = Ui.list(this, root);
        root.addView(Ui.footer(this, "\u2039 Back", "OK to choose"));

        LinearLayout p = Ui.panel(this);
        p.addView(Ui.text(this, "Type a name for this block. It shows on the main screen, in the phone page, and on a linked TV. Leave it empty to go back to \"" + Blocks.defaultName(block) + "\".", 28, Ui.SUB, false));
        String cur = Blocks.name(this, block);
        name = new EditText(this);
        name.setHint(Blocks.defaultName(block)); name.setHintTextColor(0xFF8272A2);
        name.setText(cur); name.setSelection(cur.length());
        name.setTextColor(Ui.TEXT); name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 44 * Ui.k(this));
        name.setSingleLine(true); name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(24)});
        name.setBackground(Ui.rounded(this, Ui.INK, Ui.CYAN, 2, 12));
        name.setPadding(Ui.px(this, 22), Ui.px(this, 12), Ui.px(this, 22), Ui.px(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(this, 14);
        p.addView(name, lp);
        list.addView(p);

        Ui.Row save = new Ui.Row(this, "\u2713", "Save", "", "");
        save.setOnClickListener(v -> { new Prefs(this).setBlockName(block, name.getText().toString()); Sync.syncAsync(this); finish(); });
        list.addView(save);
        Ui.Row reset = new Ui.Row(this, "\u21BA", "Use the original name", Blocks.defaultName(block), "");
        reset.setOnClickListener(v -> { new Prefs(this).setBlockName(block, ""); Sync.syncAsync(this); finish(); });
        list.addView(reset);
        Ui.Row back = new Ui.Row(this, "\u2039", "Back", "", "");
        back.setOnClickListener(v -> finish());
        list.addView(back);

        // a text box keeps the arrow keys, so send Down to Save ourselves
        name.setOnKeyListener((v, k, ev) -> {
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (ev.getAction() == KeyEvent.ACTION_UP) {
                    InputMethodManager m = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (m != null) m.hideSoftInputFromWindow(name.getWindowToken(), 0);
                    save.requestFocus();
                }
                return true;
            }
            return false;
        });
        setContentView(root);
        name.requestFocus();
    }
}
