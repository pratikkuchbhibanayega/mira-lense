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
        // Three strengths, strongest first: the same words, the same words with the spaces gone (a button read
        // as "IAGREE" is the same button as "I AGREE"), and one set of words inside the other.
        List<Seen> exact = new ArrayList<Seen>();
        List<Seen> squashed = new ArrayList<Seen>();
        List<Seen> loose = new ArrayList<Seen>();
        for (Seen s : seen) {
            if (!shortLabel(s.text)) continue;
            String have = normal(s.text);
            if (have.length() < 2) continue;
            if (have.equals(want)) {
                exact.add(s);
                continue;
            }
            if (squash(have).equals(squash(want))) {
                squashed.add(s);
                continue;
            }
            // One way only, the same rule as the tree: every word of the target has to be in the line, in
            // order, and a line with fewer words than the target is a miss. His run at 19:14 tapped a line
            // reading "Sleep" for the step "tap Sleep Sounds", because the other direction was still allowed
            // here after it had been taken out of the tree matcher.
            if (words(s.text).size() < words(wanted).size()) continue;
            if (covers(have, want) && inOrder(have, want)) loose.add(s);
        }
        Seen best = pick(exact);
        if (best == null) best = pick(squashed);
        if (best == null) best = pick(loose);
        return best;
    }

    /**
     * The box to use when several carry the words: the biggest one, and between two the same size the lowest on
     * the screen, because a button sits under its heading rather than over it. Refusing here is worse than a
     * slightly imperfect tap when the words are plainly on the screen.
     */
    private static Seen pick(List<Seen> hits) {
        Seen best = null;
        for (Seen s : hits) {
            if (best == null) {
                best = s;
                continue;
            }
            long a = (long) s.w() * s.h(), b = (long) best.w() * best.h();
            if (a > b || (a == b && s.t > best.t)) best = s;
        }
        return best;
    }

    /** True when every word of the target appears in the line, in that order. */
    static boolean inOrder(String have, String want) {
        List<String> hw = words(have);
        List<String> ww = words(want);
        int at = 0;
        for (String w : ww) {
            int found = -1;
            for (int i = at; i < hw.size(); i++) {
                if (hw.get(i).equals(w)) {
                    found = i;
                    break;
                }
            }
            if (found < 0) return false;
            at = found + 1;
        }
        return true;
    }

    /** The text with every space removed, so a reader that drops the gaps still matches. */
    private static String squash(String s) {
        return s == null ? "" : s.replace(" ", "");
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
