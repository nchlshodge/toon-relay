package com.saturday.morning;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Chooses the next show at random (never the same show twice in a row) and the next episode in order. */
final class Planner {
    static final int PADDING_MIN = 1;   // startup margin for the timer backup

    static final class Pick {
        Catalog.Show show;
        int epIndex = -1;               // -1 for resume-mode shows
        String uri, label;
        long durationMs;
        int runtimeMin;
    }

    private final Catalog catalog;
    private final SharedPreferences prefs;
    private final Random rnd = new Random();
    private final java.util.Set<Integer> playedThisRound = new java.util.HashSet<>();
    String only;   // test hook: only shows whose name contains this

    private final Prefs settings;
    private final String block;

    Planner(Context ctx, Catalog catalog) { this(ctx, catalog, Blocks.SATURDAY); }

    /** Each block keeps its own episode progress (Saturday Morning keeps the original file). */
    Planner(Context ctx, Catalog catalog, String block) {
        this.catalog = catalog;
        this.block = Blocks.norm(block);
        this.settings = new Prefs(ctx);
        this.prefs = ctx.getSharedPreferences(Blocks.SATURDAY.equals(this.block) ? "progress" : "progress_" + this.block, Context.MODE_PRIVATE);
    }

    Pick next(int overrideMinutes) {
        List<Catalog.Show> pool = new ArrayList<>();
        for (Catalog.Show s : catalog.shows)
            if (playable(s) && settings.enabled(block, s.id) && (only == null || s.name.toLowerCase().contains(only.toLowerCase()))) pool.add(s);
        if (pool.isEmpty()) return null;
        // Shuffle-bag: every show plays once before any show repeats.
        List<Catalog.Show> fresh = new ArrayList<>();
        for (Catalog.Show s : pool) if (!playedThisRound.contains(s.id)) fresh.add(s);
        if (fresh.isEmpty()) {
            if (!settings.repeat(block) && only == null) return null;   // everyone has played once: the morning is over
            playedThisRound.clear(); fresh = pool;
        }
        int last = prefs.getInt("last", -1);
        if (fresh.size() > 1) {   // never the same show twice in a row, even across rounds
            List<Catalog.Show> others = new ArrayList<>();
            for (Catalog.Show s : fresh) if (s.id != last) others.add(s);
            if (!others.isEmpty()) fresh = others;
        }
        pool = fresh;
        Catalog.Show show = pool.get(rnd.nextInt(pool.size()));
        playedThisRound.add(show.id);
        Pick p = new Pick();
        p.show = show;
        String uriTpl = show.svc.uris[0];
        int minutes = show.runtime;
        if (show.resume) {
            p.uri = uriTpl.replace("{id}", show.showLink);
            p.label = show.name + " (resume)";
        } else {
            int n = show.eps.size(), pos = prefs.getInt("pos_" + show.id, 0) % n;
            for (int i = 0; i < n; i++) {
                int idx = (pos + i) % n;
                if (show.eps.get(idx).linkId != null) { p.epIndex = idx; break; }
            }
            Catalog.Episode e = show.eps.get(p.epIndex);
            p.uri = uriTpl.replace("{id}", e.linkId);
            p.label = show.name + " S" + e.s + "E" + e.e + " " + e.name;
            minutes = e.runtime;
        }
        p.runtimeMin = minutes;
        p.durationMs = (overrideMinutes > 0 ? overrideMinutes : minutes + (show.svc.padding >= 0 ? show.svc.padding : PADDING_MIN)) * 60_000L;
        return p;
    }

    /** Call once the episode has had time to finish. */
    void commit(Pick p) {
        SharedPreferences.Editor ed = prefs.edit().putInt("last", p.show.id);
        if (p.epIndex >= 0) ed.putInt("pos_" + p.show.id, (p.epIndex + 1) % p.show.eps.size()).putLong("ts_pos_" + p.show.id, System.currentTimeMillis());
        ed.apply();
    }

    /** How many shows could play this morning. */
    int lineupSize() {
        int n = 0;
        for (Catalog.Show s : catalog.shows) if (playable(s) && settings.enabled(block, s.id)) n++;
        return n;
    }

    void resetProgress() {
        SharedPreferences.Editor ed = prefs.edit().remove("last");
        for (String k : new ArrayList<>(prefs.getAll().keySet()))
            if (k.startsWith("pos_")) ed.putInt(k, 0).putLong("ts_" + k, System.currentTimeMillis());   // keep the time so the reset reaches a linked TV
        ed.apply();
    }

    /** Index of the episode this show will play next (skips episodes that have no link). */
    int position(Catalog.Show s) {
        int n = s.eps.size();
        if (n == 0) return 0;
        int pos = prefs.getInt("pos_" + s.id, 0) % n;
        for (int i = 0; i < n; i++) { int idx = (pos + i) % n; if (s.eps.get(idx).linkId != null) return idx; }
        return pos;
    }

    /** Move a show's "up next" episode one step forward (dir = 1) or back (dir = -1), wrapping around. */
    int step(Catalog.Show s, int dir) {
        int n = s.eps.size(), idx = position(s);
        for (int i = 1; i <= n; i++) {
            int j = (((idx + dir * i) % n) + n) % n;
            if (s.eps.get(j).linkId != null) { prefs.edit().putInt("pos_" + s.id, j).putLong("ts_pos_" + s.id, System.currentTimeMillis()).apply(); return j; }
        }
        return idx;
    }

    private static boolean playable(Catalog.Show s) {
        if (s.resume) return s.showLink != null;
        for (Catalog.Episode e : s.eps) if (e.linkId != null) return true;
        return false;
    }
}
