package com.saturday.morning;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/** Parent screen: link this TV to another one so they share shows, lineups and episode progress. */
public class LinkActivity extends Activity {
    private LinearLayout list;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean connectForm, busy;
    private String notice = "", addrText = "", codeText = "", pairing = "";
    private EditText addr, code;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.root(this);
        root.addView(Ui.header(this, "Link to another TV", "Parent settings", null));
        list = Ui.list(this, root);
        root.addView(Ui.footer(this, "\u2039 Back", "OK to choose"));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        Sync.ensureServer(this);
        Sync.onChange = () -> ui.post(() -> { if (!busy && !connectForm) build(); });
        if (!Sync.linked(this)) pairing = Sync.openPairing();
        build();
    }

    @Override protected void onPause() {
        super.onPause();
        Sync.onChange = null;
        Sync.closePairing();
    }

    @Override public void onBackPressed() {
        if (busy) return;
        if (connectForm) { connectForm = false; notice = ""; build(); return; }
        finish();
    }

    private static String ip() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback()) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
            }
        } catch (Exception ignored) { }
        return null;
    }

    private void build() {
        list.removeAllViews();
        View focus = null;
        if (Sync.linked(this)) {
            LinearLayout p = Ui.panel(this);
            p.addView(Ui.text(this, "Linked with " + Sync.peer(this), 34, Ui.TEXT, true));
            p.addView(Ui.text(this, "Both TVs share what is switched on below. When a show starts or ends, or you press Sync now, the newer change wins.", 27, Ui.SUB, false));
            String st = Sync.status(this);
            if (!st.isEmpty()) { TextView t = Ui.text(this, st, 27, st.startsWith("Synced") ? 0xFF7CF0C0 : 0xFFFFB0A0, true); t.setPadding(0, Ui.px(this, 12), 0, 0); p.addView(t); }
            if (!notice.isEmpty()) { TextView t = Ui.text(this, notice, 27, 0xFF7CF0C0, true); t.setPadding(0, Ui.px(this, 8), 0, 0); p.addView(t); }
            list.addView(p);
            String[][] what = {{"shows", "Shows I've added"}, {"lineup", "Which shows are on in each block"}, {"progress", "Episode progress"}};
            for (String[] w : what) {
                final String id = w[0];
                Ui.Row r = new Ui.Row(this, "", w[1], "", "").check(Sync.on(this, id));
                r.setOnClickListener(v -> { Sync.setOn(this, id, !Sync.on(this, id)); build(); });
                list.addView(r);
                if (focus == null) focus = r;
            }
            Ui.Row now = new Ui.Row(this, "\u21BB", busy ? "Syncing\u2026" : "Sync now", "", "");
            now.setOnClickListener(v -> syncNow());
            list.addView(now);
            Ui.Row un = new Ui.Row(this, "\u2715", "Unlink this TV", "Shows stay as they are", "");
            un.setOnClickListener(v -> { Sync.unlink(this); notice = ""; pairing = Sync.openPairing(); build(); });
            list.addView(un);
        } else if (!connectForm) {
            LinearLayout p = Ui.panel(this);
            String ip = ip();
            if (ip == null) {
                p.addView(Ui.text(this, "This TV isn't connected to Wi-Fi or a network cable.", 30, Ui.TEXT, true));
            } else {
                p.addView(Ui.text(this, "Both TVs must be on the same home network. On the other TV open Parent settings, then Link to another TV, then Connect to another TV, and enter:", 27, Ui.SUB, false));
                TextView a = Ui.text(this, "Address  " + ip, 48, Ui.YELLOW, true);
                a.setPadding(0, Ui.px(this, 10), 0, 0);
                p.addView(a);
                TextView c = Ui.text(this, "Code  " + pairing.substring(0, 3) + " " + pairing.substring(3), 56, Ui.CYAN, true);
                c.setPadding(0, Ui.px(this, 6), 0, 0);
                p.addView(c);
            }
            if (!notice.isEmpty()) { TextView t = Ui.text(this, notice, 27, 0xFF7CF0C0, true); t.setPadding(0, Ui.px(this, 12), 0, 0); p.addView(t); }
            list.addView(p);
            Ui.Row con = new Ui.Row(this, "\u2192", "Connect to another TV", "", "\u203A");
            con.setOnClickListener(v -> {
                connectForm = true; notice = "";
                String me = ip();
                addrText = me == null ? "" : me.substring(0, me.lastIndexOf('.') + 1);
                codeText = ""; build();
            });
            list.addView(con);
            focus = con;
        } else {
            LinearLayout p = Ui.panel(this);
            p.addView(Ui.text(this, "Type the address and code shown on the other TV's Link screen.", 28, Ui.SUB, false));
            addr = field("Address, like 192.168.1.20", addrText, InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            code = field("Code, 6 digits", codeText, InputType.TYPE_CLASS_NUMBER);
            p.addView(addr, fp()); p.addView(code, fp());
            if (!notice.isEmpty()) { TextView t = Ui.text(this, notice, 27, 0xFFFFB0A0, true); t.setPadding(0, Ui.px(this, 12), 0, 0); p.addView(t); }
            list.addView(p);
            Ui.Row go = new Ui.Row(this, "\u21C4", busy ? "Linking\u2026" : "Link", "", "");
            go.setOnClickListener(v -> pair());
            list.addView(go);
            Ui.Row back = new Ui.Row(this, "\u2039", "Back", "", "");
            back.setOnClickListener(v -> { connectForm = false; notice = ""; build(); });
            list.addView(back);
            downTo(addr, code); downTo(code, go);
            focus = addr;
        }
        if (focus != null) focus.requestFocus();
        Ui.Row done = new Ui.Row(this, "\u2713", "Done", "Back to Parent settings", "");
        done.setOnClickListener(v -> finish());
        list.addView(done);
    }

    private static LinearLayout.LayoutParams fpParams(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.px(c, 12);
        return lp;
    }
    private LinearLayout.LayoutParams fp() { return fpParams(this); }

    private EditText field(String hint, String text, int type) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setHintTextColor(0xFF8272A2);
        e.setText(text); e.setSelection(text.length());
        e.setTextColor(Ui.TEXT); e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 40 * Ui.k(this));
        e.setSingleLine(true); e.setInputType(type);
        e.setBackground(Ui.rounded(this, Ui.INK, Ui.CYAN, 2, 12));
        e.setPadding(Ui.px(this, 22), Ui.px(this, 12), Ui.px(this, 22), Ui.px(this, 12));
        return e;
    }

    /** A text box keeps the arrow keys for itself, so send Down to the next control ourselves. */
    private void downTo(EditText from, View next) {
        from.setOnKeyListener((v, k, ev) -> {
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (ev.getAction() == KeyEvent.ACTION_UP) {
                    InputMethodManager m = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (m != null) m.hideSoftInputFromWindow(from.getWindowToken(), 0);
                    next.requestFocus();
                }
                return true;
            }
            return false;
        });
    }

    private void pair() {
        if (busy || addr == null) return;
        addrText = addr.getText().toString().trim(); codeText = code.getText().toString().trim();
        busy = true; notice = ""; build();
        final String a = addrText, c = codeText;
        new Thread(() -> {
            String err = Sync.pairWith(getApplicationContext(), a, c);
            ui.post(() -> {
                busy = false;
                if (err == null) { connectForm = false; notice = "Linked."; } else notice = err;
                build();
            });
        }, "pair").start();
    }

    private void syncNow() {
        if (busy) return;
        busy = true; notice = ""; build();
        new Thread(() -> {
            Sync.syncNow(getApplicationContext(), 4000);
            ui.post(() -> { busy = false; build(); });
        }, "sync-now").start();
    }
}
