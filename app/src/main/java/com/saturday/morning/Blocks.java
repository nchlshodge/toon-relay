package com.saturday.morning;

/** The three viewing blocks. Each has its own lineup, episodes per session, and episode progress. */
final class Blocks {
    static final String SATURDAY = "saturday", AFTER = "after", LATE = "late";
    static final String[] IDS = {SATURDAY, AFTER, LATE};

    static String defaultName(String b) { return LATE.equals(b) ? "Late Night" : AFTER.equals(b) ? "After School" : "Saturday Morning"; }
    /** The name a parent gave this block (Parent settings > the block > Rename), or its default. */
    static String name(android.content.Context c, String b) {
        String n = c.getApplicationContext().getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).getString("name_" + norm(b), null);
        return n == null || n.trim().isEmpty() ? defaultName(b) : n.trim();
    }
    static String emoji(String b) { return LATE.equals(b) ? "\uD83C\uDF19" : AFTER.equals(b) ? "\uD83C\uDF92" : "\uD83D\uDCFA"; }
    static String symbol(String b) { return LATE.equals(b) ? "\u263E" : AFTER.equals(b) ? "\u2605" : "\u2600"; }
    static int defaultCount(String b) { return LATE.equals(b) ? 4 : AFTER.equals(b) ? 3 : 8; }
    static int minCount(String b) { return SATURDAY.equals(b) ? 5 : 1; }
    static String accent(String b) { return LATE.equals(b) ? "#7ae7ff" : AFTER.equals(b) ? "#7dff9b" : "#ffd23f"; }
    static String norm(String b) { return AFTER.equals(b) || LATE.equals(b) ? b : SATURDAY; }
}
