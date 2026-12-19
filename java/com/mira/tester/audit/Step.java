package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * One line of a script, read as what it asks for.
 *
 * Three kinds, and nothing invented beyond them:
 *   "enter Email address: pratik@example.com"   type the text into the field he named
 *   "expect Your order is confirmed"             the screen must show this
 *   anything else                                tap the control that means this
 *
 * A typing line is split on the FIRST colon only. "enter URL: https://example.com:8080/x" has to keep the
 * second colon in the text, because a person writing a step does not think about colons at all.
 */
public final class Step {

    public enum Kind {TAP, TYPE, EXPECT}

    public final Kind kind;
    /** TYPE: the field he named. */
    public final String field;
    /** TYPE: the text to type. EXPECT: what must be on screen. TAP: the words that name the control. */
    public final String text;
    /** The line exactly as he wrote it, so a failure can quote him back to himself. */
    public final String raw;

    private Step(Kind kind, String field, String text, String raw) {
        this.kind = kind;
        this.field = field == null ? "" : field;
        this.text = text == null ? "" : text;
        this.raw = raw == null ? "" : raw;
    }

    public static Step of(String line) {
        String raw = line == null ? "" : line.trim();
        String lower = raw.toLowerCase(Locale.US);
        if (lower.startsWith("expect ") || lower.startsWith("expect:")) {
            int cut = lower.startsWith("expect:") ? 7 : 7;
            return new Step(Kind.EXPECT, "", raw.substring(Math.min(cut, raw.length())).trim(), raw);
        }
        if (lower.startsWith("enter ") || lower.startsWith("type ") || lower.startsWith("fill ")) {
            int colon = raw.indexOf(':');
            if (colon > 0) {
                String field = raw.substring(0, colon).trim();
                String f = field.toLowerCase(Locale.US);
                if (f.startsWith("enter ")) field = field.substring(6).trim();
                else if (f.startsWith("type ")) field = field.substring(5).trim();
                else if (f.startsWith("fill ")) field = field.substring(5).trim();
                String value = raw.substring(colon + 1).trim();     // first colon only
                if (field.length() > 0 && value.length() > 0) {
                    return new Step(Kind.TYPE, field, value, raw);
                }
            }
        }
        return new Step(Kind.TAP, "", raw, raw);
    }

    /** Words that carry meaning, for matching a step against a control's own label. */
    static List<String> words(String s) {
        List<String> out = new ArrayList<String>();
        if (s == null) return out;
        String t = s.toLowerCase(Locale.US).replaceAll("[^a-z0-9 ]", " ");
        for (String w : t.split("\\s+")) {
            if (w.length() < 2) continue;
            if (STOP.contains(w)) continue;
            if (!out.contains(w)) out.add(w);
        }
        return out;
    }

    private static final List<String> STOP = Arrays.asList(
            "the", "a", "an", "to", "on", "in", "of", "it", "is", "my", "your", "and", "then", "that", "this",
            "for", "with", "please", "go", "tap", "click", "press", "open", "into", "screen", "page");

    /**
     * True when a control's label means what the step asked for. Either every word of the step is in the label
     * ("search" against "Search products"), or every word of the label is in the step ("Continue" against
     * "tap continue to the next page"). Nothing fuzzier than that: a near-miss tap is worse than a failure,
     * because it looks like the app broke when Mira simply pressed the wrong thing.
     */
    public static boolean matches(String label, String wanted) {
        String l = label == null ? "" : label.trim();
        if (l.length() < 2) return false;
        if (l.equalsIgnoreCase(wanted.trim())) return true;
        List<String> lw = words(l);
        List<String> ww = words(wanted);
        if (lw.isEmpty() || ww.isEmpty()) return false;
        boolean allWanted = true;
        for (String w : ww) if (!lw.contains(w)) allWanted = false;
        if (allWanted) return true;
        boolean allLabel = true;
        for (String w : lw) if (!ww.contains(w)) allLabel = false;
        return allLabel;
    }

    /** The shape a step is asking for, when it names a control by what it is rather than by its words. */
    public enum Shape {NONE, CLOSE, MENU, SEARCH, FLOATING, NEXT}

    public static Shape shape(String line) {
        String t = line == null ? "" : line.toLowerCase(Locale.US);
        if (t.contains("close") || t.contains("dismiss") || t.contains("x button")
                || t.contains("cross") || t.contains("back arrow") || t.contains("up arrow")) return Shape.CLOSE;
        if (t.contains("overflow") || t.contains("hamburger") || t.contains("menu")) return Shape.MENU;
        if (t.contains("search icon") || t.contains("magnifying")) return Shape.SEARCH;
        if (t.contains("floating") || t.contains("fab") || t.contains("plus button")) return Shape.FLOATING;
        // An arrow with no label: the onboarding "next" control his sheets name as "arrow pointing right".
        // Checked last, because "back arrow" and "up arrow" are already CLOSE above.
        if (t.contains("arrow pointing right") || t.contains("right arrow") || t.contains("next arrow")
                || t.contains("forward arrow") || t.contains("chevron")) return Shape.NEXT;
        return Shape.NONE;
    }

    /**
     * True when a control's own name is an advance control: "Next", "Next Screen", "Continue", "Forward".
     *
     * A step that asks for the arrow shares no word with a button whose name is "Next Screen", so the name is
     * what gets matched. This is only ever consulted for a step that names an arrow, chevron or next icon.
     */
    public static boolean advanceName(String label) {
        String l = label == null ? "" : label.trim().toLowerCase(Locale.US).replaceAll("[^a-z]", "");
        if (l.length() == 0) return false;
        return l.equals("next") || l.equals("nextscreen") || l.equals("nextpage") || l.equals("continue")
                || l.equals("forward") || l.equals("nextarrow") || l.equals("rightarrow")
                || l.equals("forwardarrow") || l.equals("arrow") || l.equals("chevron")
                || l.equals("chevronright") || l.equals("gotonext");
    }

    /** True when the screen shows the words an expectation asked for. */
    public static boolean shows(String onScreen, String expected) {
        if (expected == null || expected.trim().length() == 0) return true;
        List<String> want = words(expected);
        List<String> have = words(onScreen == null ? "" : onScreen);
        if (want.isEmpty()) return true;
        for (String w : want) if (!have.contains(w)) return false;
        return true;
    }
}
