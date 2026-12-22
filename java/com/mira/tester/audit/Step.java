package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * One line of a script, read as what it asks for.
 *
 * Four kinds, and nothing invented beyond them:
 *   "enter Email address: pratik@example.com"   type the text into the field he named
 *   "expect Your order is confirmed"             the screen must show this
 *   "ensure Self-care"                           the app must be showing that section, and this never fails
 *   anything else                                tap the control that means this
 *
 * A typing line is split on the FIRST colon only. "enter URL: https://example.com:8080/x" has to keep the
 * second colon in the text, because a person writing a step does not think about colons at all.
 */
public final class Step {

    /**
     * Six kinds now. CHAT is a tool that has to be talked to, and ROUTE is the way in to one: "self care ->
     * toolpack A -> tool X". Both are still one line of his sheet, in the Step column he already uses, so a
     * sheet without either of them behaves exactly as it did before.
     */
    public enum Kind {TAP, TYPE, EXPECT, ENSURE, CHAT, ROUTE}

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
        // The way in to a tool: he writes the stops with arrows between them. Checked before everything else,
        // because the first stop is often the name of a tab and the line would otherwise read as a tap.
        if (routeStops(raw).size() > 1 && (lower.startsWith("go to ") || lower.startsWith("goto ")
                || lower.startsWith("navigate to ") || lower.startsWith("path "))) {
            return new Step(Kind.ROUTE, "", stripRouteVerb(raw), raw);
        }
        // A tool that has to be talked to. The verbs a tap uses are excluded, so "tap Test tool" stays a tap.
        if (isChatStep(lower)) return new Step(Kind.CHAT, "", raw, raw);
        if (lower.startsWith("expect ") || lower.startsWith("expect:")) {
            int cut = lower.startsWith("expect:") ? 7 : 7;
            return new Step(Kind.EXPECT, "", raw.substring(Math.min(cut, raw.length())).trim(), raw);
        }
        if (lower.startsWith("ensure ") || lower.startsWith("ensure:")) {
            // "ensure Self-care" or "ensure the Self-care tab": the section, not the words around it.
            String what = raw.substring(7).trim();
            String w = what.toLowerCase(Locale.US);
            if (w.startsWith("the ")) {
                what = what.substring(4).trim();
                w = what.toLowerCase(Locale.US);
            }
            if (w.endsWith(" tab")) {
                what = what.substring(0, what.length() - 4).trim();
            } else if (w.endsWith(" section")) {
                what = what.substring(0, what.length() - 8).trim();
            }
            if (what.length() > 0) return new Step(Kind.ENSURE, "", what, raw);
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

    /** True when the line asks for a tool to be tested through a conversation rather than a single tap. */
    static boolean isChatStep(String lower) {
        if (lower == null) return false;
        for (String verb : new String[]{"tap ", "click ", "press ", "hit ", "enter ", "type ", "fill ",
                "expect ", "expect:", "ensure ", "ensure:", "go to ", "goto ", "navigate to "}) {
            if (lower.startsWith(verb)) return false;
        }
        boolean asksToTest = lower.startsWith("test ") || lower.startsWith("test:") || lower.contains(" test ")
                || lower.startsWith("chat with ") || lower.contains("converse");
        boolean aboutATool = lower.contains("tool") || lower.contains("chat") || lower.contains("conversation")
                || lower.contains("feels finished");
        return asksToTest && aboutATool;
    }

    /** The stops of a route line: "self care -> toolpack A -> tool X" is three. */
    public static List<String> routeStops(String line) {
        List<String> out = new ArrayList<String>();
        if (line == null) return out;
        String t = line.trim();
        for (String piece : t.split("\\s*(?:->|\\u2192|\\u00bb|\\s>\\s)\\s*")) {
            String p = piece.trim();
            if (p.length() > 0) out.add(p);
        }
        return out;
    }

    /** The route without the verb in front of it: "go to self care -> tool X" is "self care -> tool X". */
    static String stripRouteVerb(String raw) {
        String t = raw == null ? "" : raw.trim();
        String lower = t.toLowerCase(Locale.US);
        for (String verb : new String[]{"navigate to ", "go to ", "goto ", "path "}) {
            if (lower.startsWith(verb)) return t.substring(verb.length()).trim();
        }
        return t;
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
        String want = withoutVerb(wanted).trim();
        if (l.equalsIgnoreCase(want)) return true;
        List<String> lw = words(l);
        List<String> ww = words(want);
        if (lw.isEmpty() || ww.isEmpty()) return false;
        // One way only: every word of the target has to be in the control's label, in order, and a label with
        // fewer words than the target can never match. His run at 18:13 tapped a control called "sleep" for the
        // step "tap Sleep Sounds" because the old matcher also accepted the other direction.
        if (lw.size() < ww.size()) return false;
        int at = 0;
        for (String w : ww) {
            int found = -1;
            for (int i = at; i < lw.size(); i++) {
                if (lw.get(i).equals(w)) {
                    found = i;
                    break;
                }
            }
            if (found < 0) return false;
            at = found + 1;
        }
        return true;
    }

    /**
     * The step's words without the verb that says what to do with them: "tap Enter code" is "Enter code".
     *
     * The picture reader only takes a short label, and "tap Staying in the Present" is five words, so a row a
     * person can plainly see was refused before the reader even looked at it.
     */
    public static String withoutVerb(String text) {
        String t = text == null ? "" : text.trim();
        String lower = t.toLowerCase(Locale.US);
        for (String verb : new String[]{"tap ", "click ", "press ", "hit "}) {
            if (lower.startsWith(verb)) return t.substring(verb.length()).trim();
        }
        return t;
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

    /**
     * True when the screen shows the words an expectation asked for.
     *
     * An expectation is written by a person reading the screen, so it has to survive the way the screen
     * actually renders: a phrase that wraps across two lines, one that the app splits into several nodes (a
     * title, then the rest of the sentence), punctuation inside it, a capital letter, a plural. Matching on the
     * whole normalised sentence first, then on every word of it being present somewhere, covers all of those.
     * A false failure here is worse than a lenient pass: it stops the rest of his sheet.
     */
    public static boolean shows(String onScreen, String expected) {
        return showsExact(onScreen, expected) || near(onScreen, expected) != null;
    }

    /**
     * True when a screen satisfies one Expected cell.
     *
     * Two forms are his, and both are read here rather than in the sheet:
     * <ul>
     *   <li>alternatives separated by a vertical bar - "good morning|good afternoon|good evening" holds when
     *       any one of them is on the screen;</li>
     *   <li>{...} meaning anything at all - "good afternoon {name}" holds on "Good Afternoon, testcoir", and
     *       "good {name}" holds on the whole greeting.</li>
     * </ul>
     * A cell with neither form is the plain phrase it always was, tolerance and all.
     */
    public static boolean passes(String onScreen, String expectedCell) {
        if (expectedCell == null || expectedCell.trim().length() == 0) return true;
        for (String alt : expectedCell.split("\\|")) {
            String a = alt.trim();
            if (a.length() == 0) continue;
            if (hasForm(a)) {
                if (wildcard(onScreen, a)) return true;
            } else if (shows(onScreen, a)) {
                return true;
            }
        }
        return false;
    }

    /** True when a cell carries either of the two forms, so the plain-phrase slack does not apply to it. */
    public static boolean hasForm(String expectedCell) {
        return expectedCell != null && (expectedCell.indexOf('|') >= 0 || expectedCell.indexOf('{') >= 0);
    }

    /** The alternatives a cell offers, in order. */
    public static List<String> alternatives(String expectedCell) {
        List<String> out = new ArrayList<String>();
        if (expectedCell == null) return out;
        for (String alt : expectedCell.split("\\|")) {
            String a = alt.trim();
            if (a.length() > 0) out.add(a);
        }
        return out;
    }

    /**
     * A pattern with {...} in it: the words around the gap must be on the screen, in that order, with anything
     * (or nothing) where the gap is. A gap at the end means the screen may carry on after the words.
     */
    static boolean wildcard(String onScreen, String pattern) {
        String have = flat(onScreen);
        int at = 0;
        for (String part : pattern.split("\\{[^}]*\\}")) {
            String seg = flat(part);
            if (seg.length() == 0) continue;
            int found = have.indexOf(seg, at);
            if (found < 0) {
                // a long enough piece may still be there with the reader's usual slack
                if (seg.length() >= 6 && near(have.substring(at), seg) != null) {
                    at = have.length();
                    continue;
                }
                return false;
            }
            at = found + seg.length();
        }
        return true;
    }

    /** The screen's words as one line to search: lower case, no punctuation, single spaces. */
    static String flat(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", " ").trim();
        return t;
    }

    /** The same question without the reader's tolerance: the words are there, character for character. */
    public static boolean showsExact(String onScreen, String expected) {
        if (expected == null || expected.trim().length() == 0) return true;
        String want = normal(expected);
        if (want.length() == 0) return true;
        String have = normal(onScreen);
        if (have.length() == 0) return false;
        if (have.contains(want)) return true;
        List<String> ww = words(expected);
        if (ww.isEmpty()) return true;
        List<String> hw = words(onScreen);
        for (String w : ww) if (!hasWord(hw, w)) return false;
        return true;
    }

    /** What an approximate match found, so the log can say how much slack was used. */
    public static final class Near {
        public final String found;      // the screen's own characters that matched
        public final int distance;      // how many characters were different
        public final int tolerance;     // how many were allowed

        Near(String found, int distance, int tolerance) {
            this.found = found;
            this.distance = distance;
            this.tolerance = tolerance;
        }
    }

    /**
     * The closest run of the screen's characters to the expected phrase, when it is close enough.
     *
     * The tolerance is about one character in eight, and never less than one, so a short phrase still has to be
     * nearly exact. Whitespace and punctuation are ignored entirely: they carry no meaning here and the reader
     * is unreliable about them.
     */
    public static Near near(String onScreen, String expected) {
        String want = ocr(expected);
        String have = ocr(onScreen);
        if (want.length() < 6 || have.length() < want.length()) return null;
        int tolerance = Math.max(1, want.length() / 8);
        int best = Integer.MAX_VALUE;
        int at = -1;
        int bestLen = want.length();
        for (int i = 0; i + want.length() - tolerance <= have.length(); i++) {
            int len = Math.min(want.length() + tolerance, have.length() - i);
            String window = have.substring(i, i + len);
            int d = distance(window, want, tolerance);
            if (d < best) {
                best = d;
                at = i;
                bestLen = len;
            }
            if (best == 0) break;
        }
        if (at < 0 || best > tolerance) return null;
        return new Near(have.substring(at, Math.min(have.length(), at + bestLen)), best, tolerance);
    }

    /** Edit distance, giving up as soon as it is past what would be accepted. */
    static int distance(String a, String b, int cap) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            int rowMin = cur[0];
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
                if (cur[j] < rowMin) rowMin = cur[j];
            }
            if (rowMin > cap) return cap + 1;
            int[] swap = prev;
            prev = cur;
            cur = swap;
        }
        return prev[b.length()];
    }

    /**
     * The text as a reader would compare it: lower case, the characters OCR confuses made the same on both
     * sides, and no spaces or punctuation at all.
     */
    static String ocr(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.US);
        t = t.replace('l', 'i').replace('1', 'i').replace('|', 'i');
        t = t.replace('0', 'o');
        t = t.replace("rn", "m");
        return t.replaceAll("[^a-z0-9]", "");
    }

    /**
     * The text as the screen renders it, reduced to what carries meaning: lower case, punctuation and line
     * breaks collapsed to single spaces. "Did you get access to me through an employer, insurer, or partner?"
     * and "get access to me through an employer" then differ only by the words around them.
     */
    static String normal(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** True when the screen carries this word, allowing for a plural or a short ending the app added. */
    private static boolean hasWord(List<String> have, String w) {
        for (String h : have) {
            if (h.equals(w)) return true;
            if (w.length() >= 3 && h.startsWith(w) && h.length() - w.length() <= 2) return true;
            if (h.length() >= 5 && w.startsWith(h) && w.length() - h.length() <= 2) return true;
        }
        return false;
    }
}
