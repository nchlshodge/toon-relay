package com.saturday.morning;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The one screen the kids see: three big blocks to pick from. */
public class MainActivity extends Activity implements SaturdayService.Listener {
    private static final int REQ_LATE = 7;
    private static final String HINT = "Choose a block and press OK to start.";
    private TextView status, warn;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Sync.linked(this)) Sync.ensureServer(this);
        LinearLayout root = Ui.root(this);

        // top row: logo on the left, parent settings + status on the right
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        View logo = new Ui.LightenView(this, R.drawable.wordmark);
        logo.setContentDescription("Toon Relay");
        top.addView(logo, new LinearLayout.LayoutParams(Ui.px(this, 450), Ui.px(this, 198)));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        TextView settings = Ui.pill(this, "\u2699   Parent settings", 0, true);
        settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        right.addView(settings);
        status = Ui.text(this, HINT, 25, Ui.SUB, false);
        status.setGravity(Gravity.END);
        status.setPadding(0, Ui.px(this, 10), 0, 0);
        right.addView(status);
        top.addView(right);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.bottomMargin = Ui.px(this, 24);
        root.addView(top, tp);

        // the three blocks
        LinearLayout cards = new LinearLayout(this);
        LinearLayout sat = Ui.card(this, R.drawable.card_morning, Blocks.name(this, Blocks.SATURDAY), "\u25B6");
        LinearLayout after = Ui.card(this, R.drawable.card_school, Blocks.name(this, Blocks.AFTER), "\u25B6");
        LinearLayout late = Ui.card(this, R.drawable.card_night, Blocks.name(this, Blocks.LATE), "\u25B6");
        lateCard = late;
        int gap = Ui.px(this, 30);
        cards.addView(sat, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(0, -2, 1f); m.leftMargin = gap;
        cards.addView(after, m);
        LinearLayout.LayoutParams m2 = new LinearLayout.LayoutParams(0, -2, 1f); m2.leftMargin = gap;
        cards.addView(late, m2);
        root.addView(cards, new LinearLayout.LayoutParams(-1, -2));

        sat.setOnClickListener(v -> startRun(-1, 0, null, Blocks.SATURDAY));
        after.setOnClickListener(v -> startRun(-1, 0, null, Blocks.AFTER));
        late.setOnClickListener(v -> {
            if (new Prefs(this).lateLock()) startActivityForResult(new Intent(this, LockActivity.class).putExtra("mode", "enter"), REQ_LATE);
            else startRun(-1, 0, null, Blocks.LATE);
        });

        // bottom row: stop on the left, parent notes on the right
        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        TextView stop = Ui.pill(this, "\u25A0   Stop", 2, true);
        stop.setOnClickListener(v -> startService(new Intent(this, SaturdayService.class).setAction(SaturdayService.ACTION_STOP)));
        bottom.addView(stop);
        warn = Ui.text(this, "", 24, 0xFFFFCD9C, false);
        warn.setGravity(Gravity.END);
        bottom.addView(warn, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = Ui.px(this, 40);
        root.addView(bottom, bp);

        setContentView(root);
        String lastB = new Prefs(this).lastBlock();
        (Blocks.LATE.equals(lastB) ? late : Blocks.AFTER.equals(lastB) ? after : sat).requestFocus();
        handleTest(getIntent());
        if (!new Prefs(this).setupDone() && !(getIntent() != null && getIntent().hasExtra("limit")))
            startActivity(new Intent(this, SetupActivity.class));
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handleTest(i); }

    /** For testing from a computer: adb shell am start -n com.saturday.morning/.MainActivity --ei limit 2 --ei minutes 1 [--es block after] */
    private void handleTest(Intent i) {
        if (i != null && i.hasExtra("limit") && !SaturdayService.running)
            startRun(i.getIntExtra("limit", -1), i.getIntExtra("minutes", 0), i.getStringExtra("only"), i.getStringExtra("block"));
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_LATE && res == RESULT_OK) startRun(-1, 0, null, Blocks.LATE);
    }

    private void startRun(int limit, int minutes, String only, String block) {
        Intent i = new Intent(this, SaturdayService.class).putExtra("limit", limit).putExtra("minutes", minutes).putExtra("only", only).putExtra("block", block);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
    }

    private LinearLayout lateCard;

    @Override protected void onResume() {
        super.onResume();
        // the lock symbol only shows while a parent has the lock switched on
        if (lateCard != null) ((TextView) ((LinearLayout) lateCard.getChildAt(1)).getChildAt(1)).setText(new Prefs(this).lateLock() ? "\uD83D\uDD12" : "\u25B6");
        SaturdayService.listener = this;
        onStatus(SaturdayService.status);
        String w = helperOn() ? "" : "Parent: the button-press helper isn't switched on yet. ";
        if (!SessionWatcher.enabled(this)) w += "Playback detection is off, so a timer is used.";
        warn.setText(w);
    }

    @Override protected void onPause() { super.onPause(); SaturdayService.listener = null; }

    @Override public void onStatus(String s) {
        runOnUiThread(() -> status.setText(s == null || s.startsWith("Press Start") ? HINT : s));
    }

    private boolean helperOn() {
        String v = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return v != null && v.contains(getPackageName() + "/");
    }
}
