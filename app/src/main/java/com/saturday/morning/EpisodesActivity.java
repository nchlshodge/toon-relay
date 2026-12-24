package com.saturday.morning;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.KeyEvent;
import android.widget.LinearLayout;

/** Parent screen: set which episode each show plays next. Left / right on the remote moves it, OK moves forward. */
public class EpisodesActivity extends Activity {
    private Catalog catalog;
    private Planner planner;
    private String block;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        try { catalog = Catalog.load(this); } catch (Exception e) { finish(); return; }
        block = Blocks.norm(getIntent().getStringExtra("block"));
        planner = new Planner(this, catalog, block);

        LinearLayout root = Ui.root(this);
        root.addView(Ui.header(this, "Next episode for each show", Blocks.name(this, block), null));
        LinearLayout list = Ui.list(this, root);

        Ui.Row first = null;
        for (Catalog.Show s : catalog.shows) {
            if (s.resume || !hasLinks(s)) continue;
            final Catalog.Show show = s;
            final Ui.Row row = new Ui.Row(this, "\u25B6", s.name, SettingsActivity.label(s.svc.name), "").sourcePill();
            row.setMinimumHeight(Ui.px(this, 108));
            update(row, show);
            row.setOnClickListener(v -> { planner.step(show, 1); update(row, show); });
            row.setOnKeyListener((v, code, ev) -> {
                if (ev.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (code == KeyEvent.KEYCODE_DPAD_LEFT) { planner.step(show, -1); update(row, show); return true; }
                if (code == KeyEvent.KEYCODE_DPAD_RIGHT) { planner.step(show, 1); update(row, show); return true; }
                return false;
            });
            list.addView(row);
            if (first == null) first = row;
        }
        Ui.Row back = new Ui.Row(this, "\u2039", "Back", "", "");
        back.setOnClickListener(v -> finish());
        list.addView(back);
        root.addView(Ui.footer(this, "\u2039 Back", "\u25C0 \u25B6 Change episode    \u00B7    OK Next episode"));
        setContentView(root);
        (first != null ? first : back).requestFocus();
    }

    private void update(Ui.Row row, Catalog.Show s) {
        Catalog.Episode e = s.eps.get(planner.position(s));
        String ep = "S" + e.s + "E" + e.e;
        SpannableStringBuilder sb = new SpannableStringBuilder("Next: ");
        int a = sb.length();
        sb.append(ep);
        sb.setSpan(new ForegroundColorSpan(Ui.CYAN), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.BOLD), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("   ").append(e.name);
        row.detail(sb);
    }

    private static boolean hasLinks(Catalog.Show s) {
        for (Catalog.Episode e : s.eps) if (e.linkId != null) return true;
        return false;
    }
}
