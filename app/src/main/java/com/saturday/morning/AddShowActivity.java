package com.saturday.morning;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/** Parent screen: shows an address and a code. The phone opens the address, enters the code and pastes a show link. */
public class AddShowActivity extends Activity {
    private AddServer server;
    private LinearLayout list;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String notice = "";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.root(this);
        root.addView(Ui.header(this, "Add a show from your phone", "Parent settings", null));
        list = Ui.list(this, root);
        root.addView(Ui.footer(this, "\u2039 Back", "OK on an added show removes it"));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        server = new AddServer(this, msg -> ui.post(() -> { if (!msg.isEmpty()) { notice = msg; rebuild(true); } }));
        if (!server.start()) server = null;
        else server.onDone(() -> ui.post(this::finish));
        rebuild();
    }

    @Override protected void onPause() {
        super.onPause();
        if (server != null) { server.stop(); server = null; }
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

    private void rebuild() { rebuild(false); }

    private void rebuild(boolean toDone) {
        int keep = list.indexOfChild(getCurrentFocus());
        list.removeAllViews();
        String ip = ip();
        LinearLayout p = Ui.panel(this);
        if (server == null || ip == null) {
            p.addView(Ui.text(this, ip == null ? "This TV isn't connected to Wi-Fi or a network cable." : "Couldn't start the add-a-show page.", 32, Ui.TEXT, true));
            p.addView(Ui.text(this, "Connect it to your home network and open this screen again.", 26, Ui.SUB, false));
        } else {
            p.addView(Ui.text(this, "Toon Relay doesn't provide any shows. It only plays shows from streaming services you already pay for or use.", 26, Ui.YELLOW, true));
            p.addView(Ui.text(this, "1. On your phone, open Tubi, Paramount+, Disney+, Max, Prime Video or Netflix, find the show, and use Share, then Copy link.", 28, Ui.SUB, false));
            p.addView(Ui.text(this, "2. With the phone on the same Wi-Fi as this TV, open this address:", 28, Ui.SUB, false));
            TextView addr = Ui.text(this, "http://" + ip + ":" + server.port(), 52, Ui.YELLOW, true);
            addr.setPadding(0, Ui.px(this, 6), 0, Ui.px(this, 10));
            p.addView(addr);
            p.addView(Ui.text(this, "3. Type this code, then paste the link you copied:", 28, Ui.SUB, false));
            TextView code = Ui.text(this, server.code.substring(0, 2) + " " + server.code.substring(2), 64, Ui.CYAN, true);
            code.setPadding(0, Ui.px(this, 6), 0, 0);
            p.addView(code);
            if (!notice.isEmpty()) {
                TextView n = Ui.text(this, notice, 28, 0xFF7CF0C0, true);
                n.setPadding(0, Ui.px(this, 14), 0, 0);
                p.addView(n);
            }
        }
        list.addView(p);

        Ui.Row done = new Ui.Row(this, "\u2713", "Done", "Back to Parent settings", "");
        done.setOnClickListener(v -> finish());
        list.addView(done);
        Ui.Row home = new Ui.Row(this, "\u2302", "Go to the Toon Relay home screen", "", "");
        home.setOnClickListener(v -> startActivity(new android.content.Intent(this, MainActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        list.addView(home);

        JSONArray added = ShowAdder.stored(this);
        if (added.length() > 0) {
            TextView h = Ui.text(this, "SHOWS YOU'VE ADDED", 24, Ui.CYAN, true);
            h.setPadding(Ui.px(this, 4), Ui.px(this, 24), 0, Ui.px(this, 6));
            list.addView(h);
        }
        for (int i = 0; i < added.length(); i++) {
            JSONObject s = added.optJSONObject(i);
            if (s == null) continue;
            final int id = s.optInt("tvmaze");
            Ui.Row r = new Ui.Row(this, "\u2715", s.optString("name"), SettingsActivity.label(s.optString("service")), "");
            r.detail(s.optJSONArray("episodes").length() + " episodes. Press OK to remove it.").sourcePill();
            r.setOnClickListener(v -> { ShowAdder.remove(this, id); notice = "Removed."; rebuild(); });
            list.addView(r);
        }
        View target = !toDone && keep >= 0 && keep < list.getChildCount() && list.getChildAt(keep).isFocusable() ? list.getChildAt(keep) : done;
        target.requestFocus();
    }
}
