package com.saturday.morning;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Parent screen: pick a service, type a show's name with the remote, choose the match, choose the blocks, and it is added.
 *  The same lookups and the same adding code as the phone page, with no phone, address or code. */
public class SearchShowActivity extends Activity {
    private static final String[][] SERVICES = {{"tubi", "Tubi"}, {"paramount", "Paramount+"}, {"disney", "Disney+"},
            {"max", "Max"}, {"prime", "Prime Video"}, {"netflix", "Netflix"}};

    private LinearLayout list;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private int step;                     // 0 service, 1 name, 2 results, 3 blocks, 4 finished
    private String service = "", query = "", notice = "", pickTitle = "", pickLink = "";
    private JSONArray results = new JSONArray();
    private final List<String> blocks = new ArrayList<>();
    private boolean busy, error;
    private EditText input;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        blocks.add(Blocks.SATURDAY);
        LinearLayout root = Ui.root(this);
        root.addView(Ui.header(this, "Search for a show", "Parent settings", null));
        list = Ui.list(this, root);
        root.addView(Ui.footer(this, "\u2039 Back", "OK to choose"));
        setContentView(root);
        build();
    }

    @Override public void onBackPressed() {
        if (busy) return;
        if (step == 0 || step == 4) { finish(); return; }
        notice = ""; error = false;
        step = step == 3 ? ("paramount".equals(service) ? 1 : 2) : step - 1;
        build();
    }

    private static String label(String id) { for (String[] s : SERVICES) if (s[0].equals(id)) return s[1]; return id; }

    private void build() {
        list.removeAllViews();
        input = null;
        View focus = null;
        if (step == 0) {
            list.addView(note("Which streaming service is the show on? Toon Relay only plays shows from services you already pay for or use.", false));
            for (String[] s : SERVICES) {
                final String id = s[0];
                Ui.Row r = new Ui.Row(this, "\u25B6", s[1], "", "\u203A");
                r.setOnClickListener(v -> { service = id; query = ""; notice = ""; step = 1; build(); });
                list.addView(r);
                if (focus == null) focus = r;
            }
            Ui.Row done = new Ui.Row(this, "\u2713", "Done", "Back to Parent settings", "");
            done.setOnClickListener(v -> finish());
            list.addView(done);
        } else if (step == 1) {
            boolean para = "paramount".equals(service);
            LinearLayout p = Ui.panel(this);
            p.addView(Ui.text(this, label(service), 30, Ui.CYAN, true));
            p.addView(Ui.text(this, "Press OK on the box to type the show's name with the on-screen keyboard.", 28, Ui.SUB, false));
            input = new EditText(this);
            input.setText(query); input.setSelection(query.length());
            input.setHint("Show name"); input.setHintTextColor(0xFF8272A2);
            input.setTextColor(Ui.TEXT); input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 40 * Ui.k(this));
            input.setSingleLine(true); input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
            input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            input.setBackground(Ui.rounded(this, Ui.INK, Ui.CYAN, 2, 12));
            input.setPadding(Ui.px(this, 22), Ui.px(this, 14), Ui.px(this, 22), Ui.px(this, 14));
            input.setOnEditorActionListener((v, a, e) -> { go(); return true; });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.px(this, 14);
            p.addView(input, lp);
            if (!notice.isEmpty()) p.addView(msg(notice));
            list.addView(p);
            Ui.Row go = new Ui.Row(this, "\u2315", para ? "Find it on Paramount+" : "Search", busy ? "Searching\u2026" : "", "");
            go.setOnClickListener(v -> go());
            list.addView(go);
            // a text box keeps the arrow keys for itself, so send Down to the Search row ourselves
            final Ui.Row goRow = go;
            input.setOnKeyListener((v, code, ev) -> {
                if (code == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (ev.getAction() == android.view.KeyEvent.ACTION_UP) { hideKeyboard(); goRow.requestFocus(); }
                    return true;
                }
                return false;
            });
            Ui.Row change = new Ui.Row(this, "\u21BA", "Change the service", "", "");
            change.setOnClickListener(v -> { step = 0; notice = ""; build(); });
            list.addView(change);
            focus = input;
        } else if (step == 2) {
            list.addView(note(results.length() == 0 ? "No shows found. Try different words." : "Choose the show you mean:", false));
            for (int i = 0; i < results.length(); i++) {
                JSONObject o = results.optJSONObject(i);
                if (o == null) continue;
                final String title = o.optString("title"), link = o.optString("link");
                int y = o.optInt("year", 0);
                Ui.Row r = new Ui.Row(this, "\u25B6", title, y > 0 ? String.valueOf(y) : "", "\u203A");
                r.setOnClickListener(v -> {
                    pickTitle = title; notice = "";
                    pickLink = "prime".equals(service) ? link + "#n=" + java.net.URLEncoder.encode(title) : link;
                    step = 3; build();
                });
                list.addView(r);
                if (focus == null) focus = r;
            }
            Ui.Row again = new Ui.Row(this, "\u21BA", "Search again", "", "");
            again.setOnClickListener(v -> { step = 1; build(); });
            list.addView(again);
            if (focus == null) focus = again;
        } else if (step == 3) {
            LinearLayout p = Ui.panel(this);
            p.addView(Ui.text(this, pickTitle.isEmpty() ? query : pickTitle, 36, Ui.TEXT, true));
            p.addView(Ui.text(this, label(service) + ". Which blocks should it play in?", 28, Ui.SUB, false));
            if (!notice.isEmpty()) p.addView(error ? err(notice) : msg(notice));
            list.addView(p);
            for (String bid : Blocks.IDS) {
                final String id = bid;
                Ui.Row r = new Ui.Row(this, "", Blocks.name(this, id), "", "").check(blocks.contains(id));
                r.setOnClickListener(v -> { if (blocks.contains(id)) blocks.remove(id); else blocks.add(id); build(); });
                list.addView(r);
                if (focus == null) focus = r;
            }
            Ui.Row add = new Ui.Row(this, "+", busy ? "Adding\u2026" : "Add this show", "", "");
            add.setOnClickListener(v -> add());
            list.addView(add);
            Ui.Row cancel = new Ui.Row(this, "\u2715", "Cancel", "", "");
            cancel.setOnClickListener(v -> { if (!busy) { notice = ""; step = 0; build(); } });
            list.addView(cancel);
        } else {
            LinearLayout p = Ui.panel(this);
            p.addView(msg(notice));
            list.addView(p);
            Ui.Row more = new Ui.Row(this, "+", "Add another show", "", "");
            more.setOnClickListener(v -> { notice = ""; step = 0; build(); });
            list.addView(more);
            focus = more;
            Ui.Row done = new Ui.Row(this, "\u2713", "Done", "Back to Parent settings", "");
            done.setOnClickListener(v -> finish());
            list.addView(done);
            Ui.Row home = new Ui.Row(this, "\u2302", "Go to the Toon Relay home screen", "", "");
            home.setOnClickListener(v -> startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
            list.addView(home);
        }
        if (focus != null) focus.requestFocus();
    }

    private TextView note(String s, boolean bad) {
        TextView t = Ui.text(this, s, 30, bad ? 0xFFFF8A8A : Ui.SUB, false);
        t.setPadding(Ui.px(this, 6), Ui.px(this, 6), 0, Ui.px(this, 12));
        return t;
    }
    private TextView msg(String s) { TextView t = Ui.text(this, s, 28, 0xFF7CF0C0, true); t.setPadding(0, Ui.px(this, 14), 0, 0); return t; }
    private TextView err(String s) { TextView t = Ui.text(this, s, 28, 0xFFFF8A8A, true); t.setPadding(0, Ui.px(this, 14), 0, 0); return t; }

    private void hideKeyboard() {
        if (input == null) return;
        InputMethodManager m = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (m != null) m.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }

    private void go() {
        if (busy || input == null) return;
        query = input.getText().toString().trim();
        hideKeyboard();
        if (query.length() < 2) { notice = "Type at least two letters of the show's name."; build(); return; }
        if ("paramount".equals(service)) {
            String slug = query.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
            if (slug.isEmpty() || slug.length() > 79) { notice = "That name doesn't look right."; build(); return; }
            pickTitle = query; pickLink = "https://www.paramountplus.com/shows/" + slug + "/"; notice = ""; step = 3; build();
            return;
        }
        busy = true; notice = "Searching\u2026"; build();
        final String q = query, sv = service;
        new Thread(() -> {
            JSONArray r = null; String bad = null;
            try { r = "tubi".equals(sv) ? ShowAdder.searchTubi(q) : ShowAdder.searchByName(q, sv); }
            catch (ShowAdder.Fail e) { bad = e.getMessage(); }
            catch (Exception e) { bad = "Could not search right now. Check the internet connection and try again."; }
            final JSONArray rr = r; final String b2 = bad;
            ui.post(() -> {
                busy = false;
                if (b2 != null) { notice = b2; step = 1; }
                else { results = rr; notice = ""; step = 2; }
                build();
            });
        }, "search-show").start();
    }

    private void add() {
        if (busy) return;
        if (blocks.isEmpty()) { error = true; notice = "Choose at least one block."; build(); return; }
        busy = true; error = false; notice = "Adding\u2026 this can take a few seconds."; build();
        final String link = pickLink, sv = service;
        final List<String> bl = new ArrayList<>(blocks);
        new Thread(() -> {
            String ok = null, bad = null;
            try {
                String r = ShowAdder.add(this, link, sv, bl, (d, n) -> { });
                String[] p = r.split("\\|");
                ok = "Added " + p[0] + (p.length > 1 && !"0".equals(p[1]) ? " (" + p[1] + " episodes)." : ". It plays by opening the show and pressing Resume.");
            } catch (ShowAdder.Fail e) { bad = e.getMessage();
            } catch (Exception e) { bad = "Something went wrong. Try again."; }
            final String o = ok, b2 = bad;
            ui.post(() -> {
                busy = false;
                if (o != null) { notice = o; error = false; step = 4; }
                else { notice = b2; error = true; step = 3; }
                build();
            });
        }, "add-show-search").start();
    }
}
