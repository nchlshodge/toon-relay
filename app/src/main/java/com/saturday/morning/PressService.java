package com.saturday.morning;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.Toast;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;

/** After SaturdayService launches a streaming app, this clicks the profile tile and/or the Resume button.
 *  Debug: `adb shell am broadcast -a com.saturday.morning.DUMP` prints the on-screen tree to logcat (tag SatDump). */
public class PressService extends AccessibilityService {
    static final String TAG = "SatPress";
    static volatile PressService inst;
    private static volatile String armPkg;
    private static volatile String[] armClick = new String[0];
    private static volatile boolean armProfile;
    private static volatile long armedUntil;
    private static volatile boolean profileDone;
    private static volatile int profileRounds;
    private static volatile boolean fallbackDone;
    private static volatile int clicks;
    private static volatile int tapX = -1, tapY = -1;
    private static volatile long armedAt;
    private static volatile boolean tapDone;
    private static volatile String armProfileName, armRelaunchUri;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override public void run() { attempt(); h.postDelayed(this, 2000); }
    };

    static void arm(String pkg, String[] click, boolean profile, int x, int y, String profileName, String relaunchUri) {
        armRelaunchUri = relaunchUri;
        armProfileName = profileName;
        armPkg = pkg; armClick = click; armProfile = profile; tapX = x; tapY = y; tapDone = false; armedAt = System.currentTimeMillis();
        armedUntil = System.currentTimeMillis() + 120_000;
        profileDone = false; profileRounds = 0; fallbackDone = false; clicks = 0;
        if (inst == null) Log.w(TAG, "Accessibility helper is not enabled; buttons won't be pressed.");
    }

    private int menuPresses;
    private long lastMenu;

    /** Interrupt cue: while a lineup is playing, pressing the remote's Menu button three times within two seconds stops it.
     *  The presses still reach the streaming app, which is fine because the lineup is ending anyway. */
    @Override protected boolean onKeyEvent(KeyEvent e) {
        if (e.getKeyCode() != KeyEvent.KEYCODE_MENU || e.getAction() != KeyEvent.ACTION_UP || !SaturdayService.running) return false;
        long now = System.currentTimeMillis();
        menuPresses = now - lastMenu > 2000 ? 1 : menuPresses + 1;
        lastMenu = now;
        if (menuPresses >= 3) {
            menuPresses = 0;
            Log.i(TAG, "interrupt cue: Menu x3");
            Toast.makeText(this, "Toon Relay stopped", Toast.LENGTH_LONG).show();
            startService(new Intent(this, SaturdayService.class).setAction(SaturdayService.ACTION_STOP));
        }
        return false;
    }

    @Override protected void onServiceConnected() {
        inst = this;
        if (Sync.linked(this)) Sync.ensureServer(this);
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { dump(); }
        }, new IntentFilter("com.saturday.morning.DUMP"));
        // Test hook: adb shell am broadcast -a com.saturday.morning.ARM --es pkg com.disney.disneyplus --ez profile true --es click Resume
        registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String click = i.getStringExtra("click");
                arm(i.getStringExtra("pkg"), click == null ? new String[0] : new String[]{click}, i.getBooleanExtra("profile", false), i.getIntExtra("tapx", -1), i.getIntExtra("tapy", -1), i.getStringExtra("name"), i.getStringExtra("uri"));
            }
        }, new IntentFilter("com.saturday.morning.ARM"));
        h.postDelayed(poll, 2000);
    }

    /** Setup wizard "learn" mode: remember which profile tile the person clicks in this app. */
    static volatile String learnPkg, learnSvc;

    private void learnClick(AccessibilityEvent e) {
        AccessibilityNodeInfo n = e.getSource();
        String raw = labelOf(n, 0);
        if (raw == null) return;
        String name = raw.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)^access (.+?)['\u2019]s profile$").matcher(name);
        if (m.find()) name = m.group(1);
        String low = name.toLowerCase();
        if (low.contains("add profile") || low.contains("edit") || low.contains("link ") || low.isEmpty()) return;
        new Prefs(this).setProfile(learnSvc, name);
        Log.i(TAG, "learned profile for " + learnSvc + ": " + name);
        learnPkg = null;
        startActivity(new Intent(this, SetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    private String labelOf(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 4) return null;
        CharSequence t = n.getText(), d = n.getContentDescription();
        if (t != null && t.toString().trim().length() > 0) return t.toString();
        if (d != null && d.toString().trim().length() > 0) return d.toString();
        for (int i = 0; i < n.getChildCount(); i++) { String r = labelOf(n.getChild(i), depth + 1); if (r != null) return r; }
        return null;
    }

    /** End-of-episode watch: SaturdayService names an app and a phrase; when that phrase shows up on screen we remember when. */
    static volatile String endPkg, endText;
    static volatile long endSeenAt;
    private long lastEndScan;
    static void watchEnd(String pkg, String text) { endPkg = pkg; endText = text == null ? null : text.toLowerCase(); endSeenAt = 0; }

    private void scanForEnd(AccessibilityEvent e) {
        String pkg = endPkg, needle = endText;
        if (needle == null || pkg == null || e.getPackageName() == null || !pkg.contentEquals(e.getPackageName())) return;
        boolean hit = false;
        if (e.getText() != null) for (CharSequence t : e.getText()) if (t != null && t.toString().toLowerCase().contains(needle)) hit = true;
        long now = System.currentTimeMillis();
        if (!hit && now - lastEndScan > 400) {
            lastEndScan = now;
            AccessibilityNodeInfo root = getRootInActiveWindow();
            hit = root != null && pkg.contentEquals(String.valueOf(root.getPackageName())) && hasText(root, needle);
        }
        if (hit) { if (endSeenAt == 0) Log.i(TAG, "end-of-episode text seen: \"" + needle + "\""); endSeenAt = now; }
    }

    private static volatile String lastWindow = "";
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e != null && endText != null) scanForEnd(e);
        if (e != null && e.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED && learnPkg != null
                && e.getPackageName() != null && learnPkg.contentEquals(e.getPackageName())) { learnClick(e); return; }
        if (e != null && e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && e.getClassName() != null)
            lastWindow = e.getClassName().toString();
    }
    private static boolean onPlayer() { String w = lastWindow.toLowerCase(); return w.contains("player") || w.contains("playback"); }
    @Override public void onInterrupt() { }
    @Override public boolean onUnbind(Intent i) { inst = null; h.removeCallbacksAndMessages(null); return super.onUnbind(i); }

    private void attempt() {
        if (System.currentTimeMillis() > armedUntil || armPkg == null) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null || !armPkg.contentEquals(root.getPackageName())) return;
        maybeTap();
        // Fallback: app opened its home screen and dropped the link (no picker to click) -> send the link once more.
        if (armRelaunchUri != null && tapX < 0 && !fallbackDone && !profileDone
                && System.currentTimeMillis() - armedAt >= 10_000 && !hasText(root, "who's watching") && !onPlayer()) {
            MediaController mc0 = SessionWatcher.find(this, armPkg);
            PlaybackState ps0 = mc0 == null ? null : mc0.getPlaybackState();
            fallbackDone = true;
            if (ps0 == null || ps0.getState() != PlaybackState.STATE_PLAYING) {
                Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(armRelaunchUri)).setPackage(armPkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { startActivity(i); Log.i(TAG, "relaunched link (app dropped it)"); } catch (Exception e) { Log.e(TAG, "relaunch", e); }
                return;
            }
        }

        if (armProfile && !profileDone && hasText(root, "who's watching")) {
            AccessibilityNodeInfo tile = firstProfileTile(root);
            if (tile != null) {
                boolean ok = tile.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                Log.i(TAG, "profile tile click -> " + ok);
                if (ok) {
                    profileDone = true;
                    final String uri = armRelaunchUri, pkg = armPkg;
                    if (uri != null) h.postDelayed(() -> {   // some apps drop the link while the profile screen is up
                        MediaController mc = SessionWatcher.find(PressService.this, pkg);
                        PlaybackState ps = mc == null ? null : mc.getPlaybackState();
                        if (onPlayer() || (ps != null && ps.getState() == PlaybackState.STATE_PLAYING)) { Log.i(TAG, "player is up (" + lastWindow + "), no relaunch"); return; }
                        Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri)).setPackage(pkg)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try { startActivity(i); Log.i(TAG, "relaunched link after profile"); } catch (Exception e) { Log.e(TAG, "relaunch", e); }
                    }, 3500);
                    return;
                }
            }
        }
        if (clicks >= 2) return;
        for (String label : armClick) {
            AccessibilityNodeInfo hit = findByLabel(root, label.toLowerCase());
            if (hit != null) {
                boolean ok = hit.performAction(AccessibilityNodeInfo.ACTION_CLICK) || click(hit);
                Log.i(TAG, "click \"" + label + "\" -> " + ok);
                if (ok) { clicks++; return; }
            }
        }
    }

    /** Walks the whole tree (the built-in text search skips Prime Video's off-screen virtual buttons). */
    private AccessibilityNodeInfo findByLabel(AccessibilityNodeInfo n, String label) {
        if (n == null) return null;
        CharSequence t = n.getText();
        if (t != null && t.toString().toLowerCase().startsWith(label) && (n.isClickable() || n.isFocusable())) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = findByLabel(n.getChild(i), label);
            if (f != null) return f;
        }
        return null;
    }

    /** Last resort for screens with no readable nodes (Max): if nothing is playing after 12s, tap the profile spot once. */
    private void maybeTap() {
        if (tapX < 0 || tapDone || System.currentTimeMillis() - armedAt < 12_000) return;
        MediaController mc = SessionWatcher.find(this, armPkg);
        PlaybackState ps = mc == null ? null : mc.getPlaybackState();
        if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) { tapDone = true; return; }
        tap(); h.postDelayed(this::tap, 1500);   // first tap focuses the tile, second opens it
        final String uri = armRelaunchUri, pkg = armPkg;
        if (uri != null) h.postDelayed(() -> {
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i); Log.i(TAG, "relaunched link after tap"); } catch (Exception e) { Log.e(TAG, "relaunch", e); }
        }, 5000);
        tapDone = true;
    }

    private void tap() {
        Path path = new Path(); path.moveTo(tapX, tapY);
        boolean ok = dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 80)).build(), null, null);
        Log.i(TAG, "tap " + tapX + "," + tapY + " -> " + ok);
    }

    private boolean hasExactText(AccessibilityNodeInfo n, String name) {
        if (n == null) return false;
        CharSequence t = n.getText(), d = n.getContentDescription();
        if ((t != null && t.toString().trim().equalsIgnoreCase(name)) || (d != null && d.toString().trim().equalsIgnoreCase(name))) return true;
        if (d != null) { // Disney+ labels tiles "Access <name>'s profile"
            String ds = d.toString().trim().toLowerCase().replace('\u2019', '\'');
            if (ds.equals("access " + name.toLowerCase() + "'s profile")) return true;
        }
        for (int i = 0; i < n.getChildCount(); i++) if (hasExactText(n.getChild(i), name)) return true;
        return false;
    }

    private boolean hasText(AccessibilityNodeInfo n, String needle) {
        if (n == null) return false;
        CharSequence t = n.getText();
        if (t != null && t.toString().toLowerCase().replace('\u2019', '\'').contains(needle)) return true;
        for (int i = 0; i < n.getChildCount(); i++) if (hasText(n.getChild(i), needle)) return true;
        return false;
    }

    /** First clickable, tile-sized node that isn't "Add Profile", "Link your ...", or "Edit". */
    private AccessibilityNodeInfo firstProfileTile(AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (armProfileName != null && n.isClickable() && n.isFocusable()
                && hasExactText(n, armProfileName)) return n;
        if (armProfileName == null && n.isClickable() && n.isFocusable()) {
            Rect r = new Rect(); n.getBoundsInScreen(r);
            String label = ((n.getContentDescription() == null ? "" : n.getContentDescription().toString()) + " "
                    + (n.getText() == null ? "" : n.getText().toString())).toLowerCase();
            boolean skip = label.contains("add profile") || label.contains("link your") || label.contains("edit");
            if (!skip && r.width() > 100 && r.width() < 600 && r.height() > 100) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = firstProfileTile(n.getChild(i));
            if (f != null) return f;
        }
        return null;
    }

    private boolean click(AccessibilityNodeInfo n) {
        for (AccessibilityNodeInfo c = n; c != null; c = c.getParent())
            if (c.isClickable() && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    private void dump() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        Log.i("SatDump", "---- window: " + (root == null ? "null" : root.getPackageName()));
        if (root != null) dump(root, 0);
    }

    private void dump(AccessibilityNodeInfo n, int depth) {
        Rect r = new Rect(); n.getBoundsInScreen(r);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < depth; i++) sb.append("  ");
        Log.i("SatDump", sb + String.valueOf(n.getClassName()) + " text=" + n.getText() + " desc=" + n.getContentDescription()
                + " id=" + n.getViewIdResourceName() + (n.isClickable() ? " CLICK" : "") + (n.isFocusable() ? " FOCUS" : "") + " " + r.toShortString());
        for (int i = 0; i < n.getChildCount(); i++) { AccessibilityNodeInfo c = n.getChild(i); if (c != null) dump(c, depth + 1); }
    }
}
