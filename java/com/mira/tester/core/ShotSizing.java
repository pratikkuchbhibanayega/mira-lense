package com.mira.tester.core;

/**
 * How heavy a report is allowed to get, and how wide each picture is drawn.
 *
 * A run through a long flow reaches twenty-odd screens. Every one of them has a picture, and the report is meant
 * to be opened on a phone, so the pictures cannot all go in at full size. The rules here are the ones both the
 * paper and the report text use, kept in one place so the count the report prints is the count the paper carries:
 *
 * <ul>
 *   <li>a screen with something marked on it always goes in, at the wide size: it is the reason to open the file;</li>
 *   <li>a clean screen goes in smaller, while the pictures together stay under the budget;</li>
 *   <li>past the picture limit, clean screens are left out and the report says so, rather than the file quietly
 *       growing until a phone refuses to open it.</li>
 * </ul>
 *
 * The budget is measured on the source files, which is a stand-in for the paper's size, not a promise of it: a
 * 720-wide screenshot of an app screen compresses to a fraction of its pixels. It is the number that keeps a long
 * run from turning into a twenty-megabyte attachment.
 */
public final class ShotSizing {

    /** The most pictures one report carries. */
    public static final int MAX_PICTURES = 20;
    /** The most picture bytes one report carries, measured on the files on disk. */
    public static final long BUDGET_BYTES = 4L * 1024 * 1024;

    /** How wide a picture is decoded: enough to read a label, small enough that a dozen cost nothing. */
    public static final int BIG_PX = 460;
    public static final int SMALL_PX = 260;
    /** How wide it is drawn on the page, in points. A marked screen takes the width; a clean one is a record. */
    public static final float BIG_PT = 300f;
    public static final float SMALL_PT = 165f;

    private ShotSizing() {
    }

    public static int px(boolean prominent) {
        return prominent ? BIG_PX : SMALL_PX;
    }

    public static float pt(boolean prominent) {
        return prominent ? BIG_PT : SMALL_PT;
    }

    /** Whether this picture goes into the report at all. */
    public static boolean allow(boolean prominent, long sourceBytes, long spent, int count) {
        if (count >= MAX_PICTURES) return false;
        if (prominent) return true;
        return spent + Math.max(0, sourceBytes) <= BUDGET_BYTES;
    }

    /** Why a picture was left out, in the report's own words, or "" when it went in. */
    public static String whyNot(boolean prominent, long sourceBytes, long spent, int count) {
        if (allow(prominent, sourceBytes, spent, count)) return "";
        if (count >= MAX_PICTURES) {
            return "left out: this report already carries " + MAX_PICTURES + " pictures";
        }
        return "left out: the report is already at its picture budget";
    }
}
