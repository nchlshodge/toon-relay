package com.saturday.morning;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

/** Parent screens. With no "block" extra: the hub (one row per block, the Late Night lock, the wizard). With one: that block's shows and settings. */
public class SettingsActivity extends Activity {
    private LinearLayout list;
    private Catalog catalog;
    private Prefs prefs;
    private String block;      // null = hub

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        String bx = getIntent().getStringExtra("block");
        block = bx == null ? null : Blocks.norm(bx);
        try { catalog = Catalog.load(this); } catch (Exception e) { finish(); return; }

        LinearLayout root = Ui.root(this);
        root.addView(block == null ? Ui.header(this, "Parent settings", null, null)
                : Ui.header(this, "Pick the shows", Blocks.name(this, block), null));
        list = Ui.list(this, root);
        root.addView(Ui.footer(this, "\u2039 Back", block == null ? "OK to open" : "OK to include or remove a show"));
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        if (catalog == null) return;
        try { catalog = Catalog.load(this); } catch (Exception ignored) { }   // shows may have been added or removed on another screen
        rebuild();
    }

    private void rebuild() {
        int keep = list.indexOfChild(getCurrentFocus());
        list.removeAllViews();
        View first = block == null ? hub() : blockPage();
        Ui.Row back = new Ui.Row(this, "\u2039", "Back", "", "");
        back.setOnClickListener(v -> finish());
        list.addView(back);
        View target = keep >= 0 && keep < list.getChildCount() ? list.getChildAt(keep) : (first != null ? first : back);
        target.requestFocus();
    }

    private View hub() {
        View first = null;
        for (String id : Blocks.IDS) {
            final String bid = id;
            int n = 0;
            for (Catalog.Show s : catalog.shows) if (prefs.enabled(bid, s.id)) n++;
            Ui.Row r = new Ui.Row(this, Blocks.symbol(id), Blocks.name(this, id), n + " shows \u00B7 " + prefs.perMorning(id) + " episodes", "\u203A");
            r.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class).putExtra("block", bid)));
            list.addView(r);
            if (first == null) first = r;
        }
        Ui.Row add = new Ui.Row(this, "+", "Add a show from your phone", "", "\u203A");
        add.setOnClickListener(v -> startActivity(new Intent(this, AddShowActivity.class)));
        list.addView(add);
        Ui.Row search = new Ui.Row(this, "\u2315", "Search for a show", "", "\u203A");
        search.setOnClickListener(v -> startActivity(new Intent(this, SearchShowActivity.class)));
        list.addView(search);
        Ui.Row link = new Ui.Row(this, "\u21C4", "Link to another TV", Sync.linked(this) ? "Linked" : "Not linked", "\u203A");
        link.setOnClickListener(v -> startActivity(new Intent(this, LinkActivity.class)));
        list.addView(link);
        Ui.Row lock = new Ui.Row(this, "\uD83D\uDD12", Blocks.name(this, Blocks.LATE) + " parent lock", prefs.lateLock() ? "On" : "Off", "\u203A");
        lock.setOnClickListener(v -> { prefs.setLateLock(!prefs.lateLock()); rebuild(); });
        list.addView(lock);
        Ui.Row code = new Ui.Row(this, "\u26BF", "Change the parent code", "", "\u203A");
        code.setOnClickListener(v -> startActivity(new Intent(this, LockActivity.class).putExtra("mode", "set")));
        list.addView(code);
        Ui.Row again = new Ui.Row(this, "\u21BB", "Run the setup wizard again", "", "\u203A");
        again.setOnClickListener(v -> startActivity(new Intent(this, SetupActivity.class)));
        list.addView(again);
        return first;
    }

    private View blockPage() {
        View first = null;
        for (Catalog.Show s : catalog.shows) {
            final Catalog.Show show = s;
            Ui.Row row = new Ui.Row(this, "", s.name, label(s.svc.name), "").check(prefs.enabled(block, s.id)).sourcePill();
            row.setOnClickListener(v -> { prefs.setEnabled(block, show.id, !prefs.enabled(block, show.id)); rebuild(); });
            list.addView(row);
            if (first == null) first = row;
        }
        Ui.Row ren = new Ui.Row(this, "\u270E", "Rename this block", Blocks.name(this, block), "\u203A");
        ren.setOnClickListener(v -> startActivity(new Intent(this, RenameActivity.class).putExtra("block", block)));
        list.addView(ren);
        Ui.Row per = new Ui.Row(this, "#", "Episodes per session", String.valueOf(prefs.perMorning(block)), "\u203A");
        per.setOnClickListener(v -> { int n = prefs.perMorning(block) + 1; prefs.setPerMorning(block, n > 10 ? Blocks.minCount(block) : n); rebuild(); });
        list.addView(per);
        Ui.Row rep = new Ui.Row(this, "\u21BB", "Play shows more than once per session", prefs.repeat(block) ? "On" : "Off", "\u203A");
        rep.setOnClickListener(v -> { prefs.setRepeat(block, !prefs.repeat(block)); rebuild(); });
        list.addView(rep);
        Ui.Row where = new Ui.Row(this, "\u25B6", "Where each show is up to", "", "\u203A");
        where.setOnClickListener(v -> startActivity(new Intent(this, EpisodesActivity.class).putExtra("block", block)));
        list.addView(where);
        final Ui.Row reset = new Ui.Row(this, "\u21BA", "Start every show over from its first episode", "", "\u203A");
        reset.setOnClickListener(v -> { new Planner(this, catalog, block).resetProgress(); reset.setLabel("Done \u2014 episodes reset"); });
        list.addView(reset);
        return first;
    }

    static String label(String svc) {
        switch (svc) {
            case "prime": return "Prime Video"; case "disney": return "Disney+"; case "max": return "Max";
            case "netflix": return "Netflix"; case "tubi": return "Tubi"; case "paramount": return "Paramount+";
            case "hulu": return "Hulu"; case "youtube": return "YouTube"; default: return svc;
        }
    }
}
