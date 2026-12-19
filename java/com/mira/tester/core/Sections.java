package com.mira.tester.core;

/**
 * The foldable sections of the setup screen. One list, so the screen and the stored
 * open/closed state cannot drift apart.
 */
public final class Sections {

    public static final String PERMISSIONS = "permissions";
    public static final String PURPOSE = "purpose";
    public static final String LIMITS = "limits";
    public static final String AI = "ai";
    public static final String REPORTS = "reports";

    public static final String[] ALL = {PERMISSIONS, PURPOSE, LIMITS, AI, REPORTS};

    private Sections() {
    }

    /** Every section starts open, so the first look shows the whole screen. */
    public static boolean openByDefault() {
        return true;
    }

    /** The preference key that remembers one section's state. */
    public static String key(String id) {
        return "open." + id;
    }

    /** What a tap does. */
    public static boolean flipped(boolean open) {
        return !open;
    }

    public static boolean known(String id) {
        if (id == null) return false;
        for (String s : ALL) if (s.equals(id)) return true;
        return false;
    }
}
