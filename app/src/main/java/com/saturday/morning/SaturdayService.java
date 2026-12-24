package com.saturday.morning;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

/** Runs the morning: pick a show, launch it, wait for it to finish, repeat. */
public class SaturdayService extends Service {
    static final String TAG = "SatMorning";
    static final String ACTION_STOP = "com.saturday.morning.STOP";
    static final int DEFAULT_LIMIT = 6;          // episodes per morning

    interface Listener { void onStatus(String s); }
    static volatile boolean running;
    static volatile String status = "Press Start and sit back!";
    static volatile Listener listener;

    private final Handler h = new Handler(Looper.getMainLooper());
    private Planner planner;
    private PowerManager.WakeLock wl;
    private int played, limit, testMinutes;
    private boolean detect;
    private Planner.Pick current;
    private String block = Blocks.SATURDAY;

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) { finish("Stopped."); return START_NOT_STICKY; }
        if (running) return START_NOT_STICKY;
        limit = intent != null ? intent.getIntExtra("limit", -1) : -1;
        testMinutes = intent != null ? intent.getIntExtra("minutes", 0) : 0;
        detect = testMinutes == 0;
        block = Blocks.norm(intent != null ? intent.getStringExtra("block") : null);
        new Prefs(this).setLastBlock(block);
        startForeground(1, notification());
        wl = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "satmorning:run");
        wl.acquire(6 * 60 * 60 * 1000L);
        running = true; played = 0; status = "Starting…";
        final String only = intent != null ? intent.getStringExtra("only") : null;
        final Runnable begin = () -> {
            if (!running) return;      // stopped while we were catching up with the other TV
            try {
                planner = new Planner(this, Catalog.load(this), block);
                planner.only = only;
                if (limit < 0) {
                    Prefs pf = new Prefs(this);
                    limit = pf.repeat(block) ? pf.perMorning(block) : Math.min(pf.perMorning(block), planner.lineupSize());
                }
            } catch (Exception e) {
                Log.e(TAG, "catalog", e); finish("Couldn't read the catalog."); return;
            }
            playNext();
        };
        if (Sync.linked(this)) {
            // catch up with the other TV first (a few seconds at most), so this block starts where it left off
            set("Checking the other TV\u2026");
            new Thread(() -> { Sync.syncNow(getApplicationContext(), 3000); h.post(begin); }, "sync-start").start();
        } else begin.run();
        return START_NOT_STICKY;
    }

    private void playNext() {
        if (!running) return;
        if (played >= limit) { finish("That's all for today! 🎉"); return; }
        current = planner.next(testMinutes);
        if (current == null) { finish(played == 0 ? "No shows picked yet — ask a parent!" : Blocks.SATURDAY.equals(block) ? "That's all for today! 🎉" : "That's all for now! 🎉"); return; }
        launch(current);
        played++;
        set("Now playing (" + played + "/" + limit + "): " + current.label + "  \u00B7  Press Menu 3 times to stop");
        startMonitor();
    }

    // ---- end-of-episode detection ----
    private long startedAt, lastPos;
    private boolean seenPlaying;
    private int goneTicks;
    private String firstTitle;

    private void startMonitor() {
        startedAt = System.currentTimeMillis(); seenPlaying = false; goneTicks = 0; firstTitle = null; lastPos = 0;
        h.postDelayed(tick, 5000);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long el = System.currentTimeMillis() - startedAt;
            String why = null;
            MediaController mc = detect ? SessionWatcher.find(SaturdayService.this, current.show.svc.pkg) : null;
            if (mc != null) {
                PlaybackState ps = mc.getPlaybackState();
                int st = ps == null ? PlaybackState.STATE_NONE : ps.getState();
                String title = title(mc);
                if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING || st == PlaybackState.STATE_PAUSED) {
                    if (seenPlaying && st == PlaybackState.STATE_PLAYING) {
                        if (firstTitle != null && title != null && !title.equals(firstTitle)) why = "next item started";
                        long pos = ps.getPosition();
                        if (lastPos > 120_000 && pos < lastPos - 60_000) why = "playback restarted";
                        lastPos = pos;
                    }
                    seenPlaying = true; goneTicks = 0;
                    if (firstTitle == null) firstTitle = title;
                } else if (seenPlaying) goneTicks++;
                Log.i(TAG, "tick " + el / 1000 + "s state=" + st + " title=" + title + " pos=" + (ps == null ? -1 : ps.getPosition()));
            } else if (seenPlaying) { goneTicks++; Log.i(TAG, "tick " + el / 1000 + "s session gone"); }

            if (seenPlaying && goneTicks >= 2) why = "playback stopped";
            // Apps with no playback info (e.g. Tubi) say "Next Episode" on screen near the end. Ignore it in the first half, in case a remote bump shows the controls.
            if (detect && why == null && current.show.svc.endText != null && PressService.endSeenAt - startedAt > current.runtimeMin * 30_000L) why = "end-of-episode text on screen";
            long soft = current.durationMs, hard = Math.max(soft, 2L * current.runtimeMin * 60_000L);
            if (!seenPlaying && el > soft) why = "timer (no playback info)";
            if (seenPlaying && el > hard) why = "safety limit";
            if (why != null) {
                Log.i(TAG, "episode done: " + why);
                planner.commit(current); Sync.syncAsync(SaturdayService.this); playNext();
            } else h.postDelayed(this, 5000);
        }
    };

    private static String title(MediaController mc) {
        MediaMetadata md = mc.getMetadata();
        if (md == null) return null;
        CharSequence t = md.getDescription() == null ? null : md.getDescription().getTitle();
        CharSequence sub = md.getDescription() == null ? null : md.getDescription().getSubtitle();
        return (t == null ? "" : t) + "|" + (sub == null ? "" : sub);
    }

    private void launch(Planner.Pick p) {
        Catalog.Service svc = p.show.svc;
        Log.i(TAG, "launch " + p.uri + " -> " + svc.pkg);
        // Start the app fresh: warm apps show their profile picker and drop the episode link.
        try { ((android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE)).killBackgroundProcesses(svc.pkg); } catch (Exception ignored) { }
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            PressService.watchEnd(svc.pkg, svc.endText);
            PressService.arm(svc.pkg, svc.click, svc.profile, svc.tapX, svc.tapY, svc.profileName, svc.relaunch ? p.uri : null);
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(p.uri));
            i.setPackage(svc.pkg);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try { startActivity(i); } catch (Exception e) { Log.e(TAG, "launch failed", e); }
        }, 1500);
    }

    private void finish(String msg) {
        running = false;
        Sync.syncAsync(this);
        h.removeCallbacksAndMessages(null);
        if (wl != null && wl.isHeld()) wl.release();
        set(msg);
        Intent back = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(back); } catch (Exception ignored) { }
        stopForeground(true);
        stopSelf();
    }

    static void set(String s) { status = s; Listener l = listener; if (l != null) l.onStatus(s); }

    private Notification notification() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("run", "Toon Relay", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
            b = new Notification.Builder(this, "run");
        } else b = new Notification.Builder(this);
        return b.setContentTitle("Toon Relay \u2014 " + Blocks.name(this, block) + " is running").setSmallIcon(android.R.drawable.ic_media_play).build();
    }

    @Override public void onDestroy() { running = false; h.removeCallbacksAndMessages(null); super.onDestroy(); }
    @Override public IBinder onBind(Intent intent) { return null; }
}
