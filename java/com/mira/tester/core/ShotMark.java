package com.mira.tester.core;

/**
 * A picture in the report, as one line of the report itself.
 *
 * The report is read in three places: on the phone, as paper (the PDF), and as a text copy. The picture has to
 * survive all three. So the report carries a marker naming the file, and each reader does its own thing with it:
 * the paper draws the picture, the screen says which picture it is, and a text copy names the file. Nothing is
 * lost and nothing is drawn twice.
 *
 * The format is {@code [[shot:003-pass-home.png]]}, and {@code [[shot:small:004-pass-second.png]]} for a screen
 * with nothing marked on it, which is drawn smaller because it is the record of the walk, not a finding.
 */
public final class ShotMark {

    public static final String MARK = "[[shot:";
    private static final String SMALL = "small:";

    private ShotMark() {
    }

    public static boolean isMarker(String line) {
        String t = line == null ? "" : line.trim();
        return t.startsWith(MARK) && t.endsWith("]]") && t.length() > MARK.length() + 2;
    }

    /** The line a report carries for one picture. A marked screen is drawn big, a clean one small. */
    public static String marker(String name, boolean prominent) {
        String n = name == null ? "" : name.trim();
        return MARK + (prominent ? "" : SMALL) + n + "]]";
    }

    /** The file name inside a marker, or "" when the line is not one. */
    public static String nameOf(String line) {
        if (!isMarker(line)) return "";
        String inner = line.trim().substring(MARK.length(), line.trim().length() - 2);
        if (inner.startsWith(SMALL)) inner = inner.substring(SMALL.length());
        return inner.trim();
    }

    /** True for a screen with something marked on it: drawn at the full size the page allows. */
    public static boolean prominent(String line) {
        if (!isMarker(line)) return false;
        String inner = line.trim().substring(MARK.length(), line.trim().length() - 2);
        return !inner.startsWith(SMALL);
    }

    /** What a text copy says where the marker was: the picture is in the PDF, named here. */
    public static String plain(String line) {
        String name = nameOf(line);
        return name.length() == 0 ? "" : "Picture: " + name;
    }
}
