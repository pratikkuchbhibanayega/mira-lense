package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Finding a step's label in a picture of the screen.
 *
 * The rules are deliberately narrow, because a picture gives words without controls: only a short label is
 * matched (a sentence is not a button), only when exactly one box fits, and never with fuzzy scoring. Two
 * candidates is a guess, and a guess taps the wrong thing on a real app.
 */
public final class Picture {

    private Picture() {
    }

    /** A label a person could press: one to four words, at least two characters. */
    public static boolean shortLabel(String text) {
        List<String> words = words(text);
        return words.size() >= 1 && words.size() <= 4 && text != null && text.trim().length() >= 2;
    }

    /**
     * The one box on the picture that is the label the step names, or null when none or several fit.
     *
     * Exact first: the box's own words are exactly the step's words, or every word of one is in the other and
     * the box is a short label. That covers "Enter code" against "Enter Code" and "tap Enter code".
     */
    public static Seen find(List<Seen> seen, String wanted) {
        if (seen == null || seen.isEmpty() || wanted == null) return null;
        String want = normal(wanted);
        if (want.length() < 2) return null;
        List<Seen> exact = new ArrayList<Seen>();
        List<Seen> loose = new ArrayList<Seen>();
        for (Seen s : seen) {
            if (!shortLabel(s.text)) continue;
            String have = normal(s.text);
            if (have.length() < 2) continue;
            if (have.equals(want)) {
                exact.add(s);
                continue;
            }
            if (covers(have, want) || covers(want, have)) loose.add(s);
        }
        if (exact.size() == 1) return exact.get(0);
        if (exact.size() > 1) return null;               // the same words twice: no way to choose
        if (loose.size() == 1) return loose.get(0);
        return null;
    }

    /** True when every word of the shorter text is in the longer one. */
    private static boolean covers(String longer, String shorter) {
        List<String> l = words(longer);
        List<String> s = words(shorter);
        if (l.isEmpty() || s.isEmpty()) return false;
        int inLonger = 0;
        for (String w : s) if (l.contains(w)) inLonger++;
        return inLonger == s.size();
    }

    private static String normal(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", " ").trim();
    }

    private static List<String> words(String s) {
        List<String> out = new ArrayList<String>();
        for (String w : normal(s).split(" ")) if (w.length() > 0) out.add(w);
        return out;
    }
}
