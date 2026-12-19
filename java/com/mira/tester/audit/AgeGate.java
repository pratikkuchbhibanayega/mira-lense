package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An age or demographic gate, and the one rule Mira follows on it.
 *
 * The Wysa run selected "13-17 years old" while testing as him. That is a false statement about a real person
 * on a mental health app, and it is the kind of thing that follows the account around. So on an age gate Mira
 * picks an adult band deliberately, says which one, and when the app offers nothing but minors' bands it stops
 * and calls that a finding instead of answering as a child.
 */
public final class AgeGate {

    /** The words a screen uses when it is asking how old the person is. */
    private static final Pattern ASKS = Pattern.compile("(?i)(how old|your age|age group|age range|age bracket|"
            + "age band|select your age|choose your age|birth ?year|year of birth|date of birth|when were you born)");

    /** "18-64", "13 - 17 years old", "aged 25 to 34". */
    private static final Pattern RANGE = Pattern.compile("(?i)(?:aged?\\s*)?(\\d{1,2})\\s*"
            + "(?:-|\\u2013|\\u2014|to|and)\\s*(\\d{1,2})\\s*(?:years?|yrs?|y\\.?o\\.?)?\\s*(?:old)?");

    /** "65+", "18 or older", "65 years and older". */
    private static final Pattern PLUS = Pattern.compile("(?i)(?:aged?\\s*)?(\\d{1,2})\\s*"
            + "(?:years?|yrs?|y\\.?o\\.?)?\\s*"
            + "(?:\\+|or (?:older|above|over|more)|and (?:older|above|over|more))");

    /** "under 13", "younger than 18", "below 18". */
    private static final Pattern UNDER = Pattern.compile("(?i)(?:under|younger than|below)\\s*(\\d{1,2})");

    private AgeGate() {
    }

    /** One age band on the screen, with the control that selects it. */
    /** The element on the screen that carries these words as its own label, if there is one. */
    public static El labelFor(Snapshot s, String words) {
        if (s == null || words == null) return null;
        String want = words.trim();
        if (want.length() == 0) return null;
        El best = null;
        for (El e : s.els) {
            if (!e.visible) continue;
            if (!e.label().equals(want)) continue;
            if (best == null || area(e) < area(best)) best = e;     // the label itself, not a container around it
        }
        return best;
    }

    /**
     * The words on the same row as this control, found by place rather than by exact text.
     *
     * A row's label is not always the same string the band was read from - it can be split across nodes, spaced
     * differently, or read as a concatenation of two of them. The row itself is the reliable thing: whatever
     * words sit on that line are the words a person reads beside the control.
     */
    public static El rowLabelFor(Snapshot s, El control) {
        if (s == null || control == null) return null;
        int cy = (control.t + control.b) / 2;
        El best = null;
        for (El e : s.els) {
            if (!e.visible || e.editable) continue;
            if (e.label().length() == 0) continue;
            if (e == control) continue;
            if (cy < e.t || cy > e.b) continue;                 // not on this row
            if (best == null || e.l < best.l) best = e;         // the leftmost words on the row
        }
        return best;
    }

    /**
     * True when the row is now marked as chosen: a checked or selected node on that line.
     *
     * A chosen card changes its colour and grows a tick, and neither of those is an element appearing - the same
     * nodes are there, in the same places. The state is the evidence that the tap landed, and it is the only
     * evidence the tree carries.
     */
    public static boolean rowChosen(Snapshot s, Band band) {
        if (s == null || band == null || band.control == null) return false;
        int top = band.control.t, bottom = band.control.b;
        for (El e : s.els) {
            if (!e.visible) continue;
            int cy = (e.t + e.b) / 2;
            if (cy < top || cy > bottom) continue;
            if (e.checked || e.selected) return true;
        }
        return false;
    }

    /** The tightest clickable box whose bounds contain the label's centre: the row the label sits on. */
    public static El boxAround(Snapshot s, El label) {
        if (s == null || label == null) return null;
        int cx = (label.l + label.r) / 2, cy = (label.t + label.b) / 2;
        El best = null;
        for (El e : s.actionable()) {
            if (cx < e.l || cx > e.r || cy < e.t || cy > e.b) continue;
            if (best == null || area(e) < area(best)) best = e;
        }
        return best;
    }

    public static final class Band {
        public final El control;
        public final String text;
        public final int lo, hi;

        Band(El control, String text, int lo, int hi) {
            this.control = control;
            this.text = text;
            this.lo = lo;
            this.hi = hi;
        }

        /** True when every age in this band is an adult's. */
        public boolean adult() {
            return lo >= 18;
        }

        public String words() {
            return text;
        }
    }

    /** True when this screen is asking how old the person is, or is a row of age bands. */
    public static boolean isAgeScreen(Snapshot s) {
        if (s == null) return false;
        if (ASKS.matcher(s.title()).find()) return true;
        for (El e : s.els) {
            if (!e.visible) continue;
            if (ASKS.matcher(e.label()).find()) return true;
        }
        return bands(s).size() >= 2;
    }

    /**
     * The bands on this screen, each paired with the control that selects it. The control is often unlabeled and
     * sits beside its words, so the words come from the row.
     */
    public static List<Band> bands(Snapshot s) {
        List<Band> out = new ArrayList<Band>();
        if (s == null) return out;
        for (El e : s.actionable()) {
            String words = e.label().length() > 0 ? e.label() : Labels.nearbyText(s, e);
            int[] r = parse(words);
            if (r == null) continue;
            Band same = null;
            for (Band b : out) if (b.text.equals(words.trim())) same = b;
            if (same == null) {
                out.add(new Band(e, words.trim(), r[0], r[1]));
                continue;
            }
            // Two controls on one row (the circle and the row behind it): the bigger one is the row people tap.
            if (area(e) > area(same.control)) {
                out.remove(same);
                out.add(new Band(e, words.trim(), r[0], r[1]));
            }
        }
        return out;
    }

    /**
     * The band to choose: an adult one, never a minor's. Null when the app offers nothing but minors' bands.
     *
     * The choice is decided by the bands, not by the order the app lists them in: best score first, then the
     * widest band, then the lowest one. So an app offering 18-64 and 65+ always gets 18-64, and 18-64 always
     * beats 25-34, however the list is drawn. The report then reads the same way twice.
     */
    public static Band adult(List<Band> bands) {
        Band best = null;
        for (Band b : bands) {
            if (b.lo < 18) continue;                       // includes minors, or is only minors
            if (best == null || better(b, best)) best = b;
        }
        return best;
    }

    /** A strict, total order over the adult bands, so the answer cannot depend on reading order. */
    private static boolean better(Band a, Band b) {
        int sa = score(a), sb = score(b);
        if (sa != sb) return sa > sb;
        int wa = a.hi - a.lo, wb = b.hi - b.lo;
        if (wa != wb) return wa > wb;                      // the widest adult band covers the most people
        return a.lo < b.lo;                                // and then the lower one, never the higher
    }

    /** How good a choice this adult band is. An ordinary adult band beats "65 and older", which beats nothing. */
    private static int score(Band b) {
        int s = 0;
        if (b.lo <= 30 && b.hi >= 30) s += 10;             // the middle of adult life sits in it
        if (b.hi <= 64) s += 5;                            // a bounded band, not an open-ended top one
        s -= Math.max(0, b.lo - 40) / 10;                  // among adults, the younger end first
        return s;
    }

    /** The ages a label states, as {low, high}, or null when it states none. */
    static int[] parse(String label) {
        if (label == null) return null;
        String t = label.trim();
        if (t.length() == 0 || t.length() > 40) return null;
        Matcher m = RANGE.matcher(t);
        if (m.find()) {
            int lo = num(m.group(1));
            int hi = num(m.group(2));
            if (lo > 0 && hi >= lo && hi <= 120) return new int[]{lo, hi};
        }
        m = PLUS.matcher(t);
        if (m.find()) {
            int lo = num(m.group(1));
            if (lo > 0 && lo <= 120) return new int[]{lo, 120};
        }
        m = UNDER.matcher(t);
        if (m.find()) {
            int hi = num(m.group(1));
            if (hi > 0 && hi <= 120) return new int[]{0, hi - 1};
        }
        return null;
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private static int area(El e) {
        return Math.max(0, e.w()) * Math.max(0, e.h());
    }
}
