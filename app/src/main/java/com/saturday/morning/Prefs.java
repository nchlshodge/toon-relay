package com.saturday.morning;

import android.content.Context;
import android.content.SharedPreferences;

/** Parent settings: which shows are in the lineup, and whether shows may repeat in one morning. */
final class Prefs {
    private final SharedPreferences p;
    Prefs(Context c) { p = c.getSharedPreferences("settings", Context.MODE_PRIVATE); }
    /** The block played most recently on this TV (not synced). The home screen starts there. */
    String lastBlock() { return Blocks.norm(p.getString("last_block", Blocks.SATURDAY)); }
    void setLastBlock(String b) { p.edit().putString("last_block", Blocks.norm(b)).apply(); }

    // Saturday Morning keeps the original key names so existing settings carry over. New blocks start with no shows picked.
    boolean enabled(String block, int showId) {
        return Blocks.SATURDAY.equals(block) ? p.getBoolean("on_" + showId, true) : p.getBoolean("on_" + block + "_" + showId, false);
    }
    void setEnabled(String block, int showId, boolean on) {
        String k = Blocks.SATURDAY.equals(block) ? "on_" + showId : "on_" + block + "_" + showId;
        p.edit().putBoolean(k, on).putLong("ts_" + k, System.currentTimeMillis()).apply();
    }
    int perMorning(String block) { return p.getInt(Blocks.SATURDAY.equals(block) ? "per_morning" : "per_" + block, Blocks.defaultCount(block)); }
    void setPerMorning(String block, int n) { String k = Blocks.SATURDAY.equals(block) ? "per_morning" : "per_" + block; p.edit().putInt(k, n).putLong("ts_" + k, System.currentTimeMillis()).apply(); }
    boolean repeat(String block) { return p.getBoolean(Blocks.SATURDAY.equals(block) ? "repeat" : "repeat_" + block, false); }
    void setRepeat(String block, boolean on) { String k = Blocks.SATURDAY.equals(block) ? "repeat" : "repeat_" + block; p.edit().putBoolean(k, on).putLong("ts_" + k, System.currentTimeMillis()).apply(); }
    /** Rename a block. Blank puts the original name back. Synced between linked TVs. */
    void setBlockName(String block, String name) {
        String n = name == null ? "" : name.trim();
        if (n.length() > 24) n = n.substring(0, 24).trim();
        if (n.isEmpty()) n = Blocks.defaultName(block);
        String k = "name_" + Blocks.norm(block);
        p.edit().putString(k, n).putLong("ts_" + k, System.currentTimeMillis()).apply();
    }
    boolean enabled(int showId) { return enabled(Blocks.SATURDAY, showId); }
    void setEnabled(int showId, boolean on) { setEnabled(Blocks.SATURDAY, showId, on); }
    int perMorning() { return perMorning(Blocks.SATURDAY); }
    void setPerMorning(int n) { setPerMorning(Blocks.SATURDAY, n); }
    boolean repeat() { return repeat(Blocks.SATURDAY); }
    void setRepeat(boolean on) { setRepeat(Blocks.SATURDAY, on); }

    /** Optional parent lock on the Late Night block: a 4-press code on the remote's arrow buttons (U D L R). Default Up Up Down Down. */
    boolean lateLock() { return p.getBoolean("late_lock", false); }   // off until a parent switches it on
    void setLateLock(boolean on) { p.edit().putBoolean("late_lock", on).apply(); }
    String lockCode() { return p.getString("lock_code", "UUDD"); }
    void setLockCode(String c) { p.edit().putString("lock_code", c).apply(); }

    boolean setupDone() { return p.getBoolean("setup_done", false); }
    void setSetupDone(boolean on) { p.edit().putBoolean("setup_done", on).apply(); }
    /** Profile the family chose for a streaming app (learned in the setup wizard). */
    String profile(String svc) { return p.getString("profile_" + svc, null); }
    void setProfile(String svc, String name) { p.edit().putString("profile_" + svc, name).apply(); }
    boolean serviceOn(String svc, boolean dflt) { return p.getBoolean("svc_" + svc, dflt); }
    void setServiceOn(String svc, boolean on) { p.edit().putBoolean("svc_" + svc, on).apply(); }
}
