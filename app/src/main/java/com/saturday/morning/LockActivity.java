package com.saturday.morning;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Parent lock: a 4-press code on the remote's arrow buttons. mode "enter" checks it, mode "set" saves a new one (entered twice). */
public class LockActivity extends Activity {
    private TextView msg;
    private final View[] boxes = new View[4];
    private final StringBuilder cur = new StringBuilder();
    private String first;      // set mode: the code typed the first time
    private boolean setMode;
    private Prefs prefs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        setMode = "set".equals(getIntent().getStringExtra("mode"));
        LinearLayout root = Ui.root(this);
        root.setGravity(Gravity.CENTER);

        LinearLayout gate = new LinearLayout(this);
        gate.setOrientation(LinearLayout.VERTICAL);
        gate.setGravity(Gravity.CENTER_HORIZONTAL);
        gate.setBackground(Ui.rounded(this, 0xFF27154A, 0xFF634988, 3, 37));
        gate.setPadding(Ui.px(this, 60), Ui.px(this, 50), Ui.px(this, 60), Ui.px(this, 46));

        TextView icon = Ui.text(this, setMode ? "\u26BF" : "\u263E", 62, Ui.YELLOW, true);
        TextView title = Ui.text(this, setMode ? "Set the parent code" : Blocks.name(this, Blocks.LATE) + " is for grown-ups", 56, Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        msg = Ui.text(this, setMode ? "Press 4 arrow buttons on the remote (\u25B2 \u25BC \u25C0 \u25B6)." : "Parent: press the 4-button code on the remote.", 30, Ui.SUB, false);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, Ui.px(this, 18), 0, 0);
        LinearLayout code = new LinearLayout(this);
        code.setGravity(Gravity.CENTER);
        for (int i = 0; i < 4; i++) {
            boxes[i] = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.px(this, 51), Ui.px(this, 51));
            lp.leftMargin = lp.rightMargin = Ui.px(this, 11);
            code.addView(boxes[i], lp);
        }
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
        cp.topMargin = Ui.px(this, 34); cp.bottomMargin = Ui.px(this, 34);
        TextView back = Ui.pill(this, "\u2039   Back to cancel", 0, false);

        icon.setGravity(Gravity.CENTER);
        icon.setPadding(0, 0, 0, Ui.px(this, 18));
        gate.addView(icon, new LinearLayout.LayoutParams(-1, -2));
        gate.addView(title, new LinearLayout.LayoutParams(-1, -2));
        gate.addView(msg, new LinearLayout.LayoutParams(-1, -2));
        gate.addView(code, cp);
        gate.addView(back, new LinearLayout.LayoutParams(-2, -2));
        root.addView(gate, new LinearLayout.LayoutParams(Ui.px(this, 1000), -2));
        setContentView(root);
        draw();
    }

    @Override public boolean onKeyDown(int code, KeyEvent ev) {
        char c;
        if (code == KeyEvent.KEYCODE_DPAD_UP) c = 'U';
        else if (code == KeyEvent.KEYCODE_DPAD_DOWN) c = 'D';
        else if (code == KeyEvent.KEYCODE_DPAD_LEFT) c = 'L';
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) c = 'R';
        else return super.onKeyDown(code, ev);
        cur.append(c);
        draw();
        if (cur.length() == 4) done(cur.toString());
        return true;
    }

    private void done(String code) {
        cur.setLength(0);
        if (!setMode) {
            if (code.equals(prefs.lockCode())) { setResult(RESULT_OK); finish(); }
            else { msg.setText("Not quite \u2014 try again."); draw(); }
            return;
        }
        if (first == null) { first = code; msg.setText("Now press the same 4 buttons again to confirm."); }
        else if (first.equals(code)) { prefs.setLockCode(code); setResult(RESULT_OK); finish(); }
        else { first = null; msg.setText("Those didn't match \u2014 start again."); }
        draw();
    }

    private void draw() {
        for (int i = 0; i < 4; i++) {
            boolean filled = i < cur.length(), next = i == cur.length();
            boxes[i].setBackground(Ui.rounded(this, filled ? Ui.YELLOW : 0xFF1B0D38, next ? Ui.YELLOW : 0xFFD6C3FB, 3, 15));
        }
    }
}
