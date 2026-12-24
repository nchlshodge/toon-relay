package com.saturday.morning;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.LinkedHashMap;
import java.util.Map;

/** First-run wizard, all remote-friendly: helpers -> streaming apps -> profiles -> shows -> done. */
public class SetupActivity extends Activity {
    private static final String[] STEPS = {"Welcome", "Button-press helper", "Your streaming apps", "Kids' profiles", "Pick the shows", "All set"};
    private int step = 0;
    private Prefs prefs;
    private Catalog catalog;
    private LinearLayout body, top, actions;
    private View firstFocus;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        try { catalog = Catalog.load(this); } catch (Exception e) { Toast.makeText(this, "Could not read the show list", Toast.LENGTH_LONG).show(); finish(); return; }

        LinearLayout root = Ui.root(this);
        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        sv.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
        render();
    }

    /** Coming back from a system settings screen or from learning a profile. */
    @Override protected void onResume() { super.onResume(); if (body != null) render(); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); }

    @Override public void onBackPressed() { if (step > 0) { step--; render(); } else super.onBackPressed(); }

    private void render() {
        body.removeAllViews();
        top.removeAllViews();
        top.addView(Ui.header(this, step == 0 ? "Welcome to Toon Relay" : STEPS[step], "Step " + (step + 1) + " of " + STEPS.length,
                Ui.steps(this, step + 1, STEPS.length)));
        actions = null; firstFocus = null;
        View focus = null;
        switch (step) {
            case 0:
                focus = stepWelcome();
                break;
            case 1: focus = stepHelpers(); break;
            case 2: focus = stepApps(); break;
            case 3: focus = stepProfiles(); break;
            case 4: focus = stepShows(); break;
            default: focus = stepDone();
        }
        if (focus != null) focus.requestFocus();
    }

    // ---- step 0: welcome
    private View stepWelcome() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        TextView p1 = Ui.text(this, "Setup takes about two minutes with your remote.", 36, Ui.SUB, false);
        TextView p2 = Ui.text(this, "Pick your family's cartoons. Toon Relay shuffles the shows and keeps each show's episodes in order. When you're ready, choose a block to start.", 36, Ui.SUB, false);
        p2.setPadding(0, Ui.px(this, 24), 0, Ui.px(this, 18));
        TextView p3 = Ui.text(this, "Toon Relay doesn't provide any shows. It only plays shows from streaming services you already pay for or use.", 32, Ui.YELLOW, true);
        p3.setPadding(0, 0, 0, Ui.px(this, 30));
        copy.addView(p1); copy.addView(p2); copy.addView(p3);
        TextView go = Ui.pill(this, "Let's go   \u25B6", 1, true);
        go.setOnClickListener(v -> { step++; render(); });
        copy.addView(go, new LinearLayout.LayoutParams(-2, -2));
        wrap.addView(copy, new LinearLayout.LayoutParams(0, -2, 1.2f));
        ImageView art = new ImageView(this);
        art.setImageResource(R.drawable.welcome_art);
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        wrap.addView(art, new LinearLayout.LayoutParams(Ui.px(this, 476), Ui.px(this, 475)));
        body.addView(wrap, new LinearLayout.LayoutParams(-1, -2));
        return go;
    }

    // ---- step 1: the two permissions -------------------------------------------------------------
    private View stepHelpers() {
        boolean on = helperOn(), det = SessionWatcher.enabled(this);
        LinearLayout panels = new LinearLayout(this);
        panels.addView(infoPanel("Button-press helper", "The helper presses Play and selects profiles in the streaming apps you pick, only while cartoons are running.", on, on ? "\u2713 On" : "Not on yet"), new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(0, -2, 1f); pp.leftMargin = Ui.px(this, 26);
        panels.addView(infoPanel("Playback detection", "Optional. It notices when an episode ends. A timer is used when it's off.", det, det ? "\u2713 On" : "Off"), pp);
        body.addView(panels, new LinearLayout.LayoutParams(-1, -2));
        if (!on) para("In the list, choose \u201CToon Relay helper\u201D, turn it on and say OK. Then press Back to return here.");
        LinearLayout row = actionRow();
        View first = null;
        if (!on) {
            TextView open = Ui.pill(this, "Open Accessibility settings", 1, true);
            open.setOnClickListener(v -> openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS,
                    "Open Settings \u2192 Accessibility and switch on \"Toon Relay helper\"."));
            row.addView(open, pillLp()); first = open;
        }
        if (!det) {
            TextView open2 = Ui.pill(this, "Open notification access settings", on ? 1 : 0, true);
            open2.setOnClickListener(v -> openSettings("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS",
                    "This TV has no notification-access screen; the app will use its timer instead."));
            row.addView(open2, pillLp()); if (first == null) first = open2;
        }
        TextView n = nextPill(first == null);
        row.addView(n, pillLp());
        return first != null ? first : n;
    }

    private LinearLayout infoPanel(String title, String text, boolean active, String badge) {
        LinearLayout p = Ui.panel(this);
        p.addView(Ui.text(this, title, 38, Ui.TEXT, true));
        TextView t = Ui.text(this, text, 30, Ui.SUB, false);
        t.setPadding(0, Ui.px(this, 18), 0, Ui.px(this, 20));
        p.addView(t);
        p.addView(Ui.badge(this, badge, active), new LinearLayout.LayoutParams(-2, -2));
        return p;
    }

    // ---- step 2: which apps does this family use --------------------------------------------------
    private View stepApps() {
        para("Choose the streaming apps your kids' cartoons are on. Apps already installed on this TV are ticked for you.");
        View first = null;
        for (final Catalog.Service s : services().values()) {
            final boolean installed = installed(s.pkg);
            final boolean on = prefs.serviceOn(s.name, installed);
            Ui.Row r = checkRow(on, SettingsActivity.label(s.name), installed ? "" : "Not installed");
            if (!installed) r.sourcePill();
            r.setOnClickListener(v -> { prefs.setServiceOn(s.name, !prefs.serviceOn(s.name, installed)); render(); });
            if (first == null) first = r;
        }
        View n = nav();
        return first != null ? first : n;
    }

    // ---- step 3: teach it the kids' profile in each app -------------------------------------------
    private View stepProfiles() {
        para("Some apps ask \"Who's watching?\". Press each app below, then pick the profile your kids use. Toon Relay remembers your choice.");
        View first = null;
        boolean any = false;
        for (final Catalog.Service s : services().values()) {
            if (!s.profile || !prefs.serviceOn(s.name, installed(s.pkg))) continue;
            any = true;
            String cur = prefs.profile(s.name);
            if (s.tapX >= 0) {   // Max: screen the helper can't read, it taps a fixed spot
                para(SettingsActivity.label(s.name) + ": the cartoons use the FIRST profile on its \"Who's watching?\" screen. Put your kids' profile first in that app.");
                continue;
            }
            Ui.Row r = new Ui.Row(this, "\u263A", SettingsActivity.label(s.name), cur == null ? "Not set \u2014 press to set up" : "\u2713 " + cur, "\u203A");
            body.addView(r);
            r.setOnClickListener(v -> learn(s));
            if (first == null) first = r;
        }
        if (!any) para("None of your apps need a profile pick. Nothing to do here!");
        View n = nav();
        return first != null ? first : n;
    }

    private void learn(Catalog.Service s) {
        if (!helperOn()) { Toast.makeText(this, "Turn the helper on first (step 2).", Toast.LENGTH_LONG).show(); return; }
        Intent launch = getPackageManager().getLaunchIntentForPackage(s.pkg);
        if (launch == null) { Toast.makeText(this, SettingsActivity.label(s.name) + " isn't installed.", Toast.LENGTH_LONG).show(); return; }
        PressService.learnPkg = s.pkg; PressService.learnSvc = s.name;
        Toast.makeText(this, "Pick your kids' profile in " + SettingsActivity.label(s.name) + ". If it doesn't ask, sign out of the profile in the app and try again.", Toast.LENGTH_LONG).show();
        startActivity(launch);
    }

    // ---- step 4: which shows ----------------------------------------------------------------------
    private View stepShows() {
        para("Tick the shows for " + Blocks.name(this, Blocks.SATURDAY) + ". (You can change this any time in Parent settings, and set up " + Blocks.name(this, Blocks.AFTER) + " and " + Blocks.name(this, Blocks.LATE) + " there too.)");
        View first = null;
        for (final Catalog.Show sh : catalog.shows) {
            if (!prefs.serviceOn(sh.svc.name, installed(sh.svc.pkg))) continue;
            Ui.Row r = checkRow(prefs.enabled(sh.id), sh.name, SettingsActivity.label(sh.svc.name));
            r.setOnClickListener(v -> { prefs.setEnabled(sh.id, !prefs.enabled(sh.id)); render(); });
            if (first == null) first = r;
        }
        Ui.Row per = new Ui.Row(this, "#", "Episodes per session", String.valueOf(prefs.perMorning()), "\u203A");
        body.addView(per);
        per.setOnClickListener(v -> { int n = prefs.perMorning() + 1; prefs.setPerMorning(n > 10 ? 5 : n); render(); });
        if (first == null) first = per;
        nav();
        return first;
    }

    // ---- step 5: finish ---------------------------------------------------------------------------
    private View stepDone() {
        int shows = 0;
        for (Catalog.Show sh : catalog.shows) {
            boolean on = prefs.serviceOn(sh.svc.name, installed(sh.svc.pkg));
            if (!on) prefs.setEnabled(sh.id, false);
            if (on && prefs.enabled(sh.id)) shows++;
        }
        TextView t = Ui.text(this, "You're all set!  " + shows + " shows are in the " + Blocks.name(this, Blocks.SATURDAY) + " lineup, " + prefs.perMorning() + " episodes per session.\n\nPress a block on the main screen whenever you're ready.", 36, Ui.SUB, false);
        t.setPadding(0, Ui.px(this, 12), 0, 0);
        body.addView(t);
        LinearLayout row = actionRow();
        row.addView(backPill(), pillLp());
        TextView done = Ui.pill(this, "Finish   \u2713", 1, true);
        done.setOnClickListener(v -> { prefs.setSetupDone(true); finish(); });
        row.addView(done, pillLp());
        return done;
    }

    // ---- helpers ----------------------------------------------------------------------------------
    private Map<String, Catalog.Service> services() {
        Map<String, Catalog.Service> m = new LinkedHashMap<>();
        for (Catalog.Show sh : catalog.shows) if (!m.containsKey(sh.svc.name)) m.put(sh.svc.name, sh.svc);
        return m;
    }

    private boolean installed(String pkg) {
        try { getPackageManager().getPackageInfo(pkg, 0); return true; } catch (PackageManager.NameNotFoundException e) { return false; }
    }

    private boolean helperOn() {
        String v = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return v != null && v.contains(getPackageName() + "/");
    }

    private void openSettings(String action, String fallback) {
        try { startActivity(new Intent(action)); } catch (Exception e) { Toast.makeText(this, fallback, Toast.LENGTH_LONG).show(); }
    }

    private void para(String s) {
        TextView t = Ui.text(this, s, 30, Ui.SUB, false);
        t.setPadding(0, Ui.px(this, 12), 0, Ui.px(this, 14));
        body.addView(t);
    }

    private LinearLayout actionRow() {
        if (actions == null) {
            actions = new LinearLayout(this);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.px(this, 30);
            body.addView(actions, lp);
        }
        return actions;
    }

    private LinearLayout.LayoutParams pillLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = Ui.px(this, 26);
        return lp;
    }

    private TextView nextPill(boolean main) {
        TextView n = Ui.pill(this, "Next   \u25B6", main ? 1 : 0, true);
        n.setOnClickListener(v -> { step++; render(); });
        return n;
    }

    private TextView backPill() {
        TextView b = Ui.pill(this, "\u2039   Back", 0, true);
        b.setOnClickListener(v -> { step--; render(); });
        return b;
    }

    /** Back and Next pills under the list. */
    private View nav() {
        LinearLayout row = actionRow();
        row.addView(backPill(), pillLp());
        TextView n = nextPill(true);
        row.addView(n, pillLp());
        return n;
    }

    private Ui.Row row(String text) {
        Ui.Row r = new Ui.Row(this, "", text, "", "");
        body.addView(r);
        return r;
    }

    private Ui.Row checkRow(boolean on, String text, String source) {
        Ui.Row r = new Ui.Row(this, "", text, source, "").check(on);
        if (source != null && source.length() > 0) r.sourcePill();
        body.addView(r);
        return r;
    }
}
