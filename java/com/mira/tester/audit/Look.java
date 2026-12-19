package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What looks wrong on one screen, judged from the element tree, its geometry, and the words a picture of the
 * screen carries.
 *
 * The limit is stated here and in the report because it matters: this is structural and textual judgement. It
 * sees boxes, sizes, overlaps, spacing and words. It cannot see colour, contrast, typography or styling, and it
 * must never be read as if it had. Those need pixels, and a vision model would be a separate change.
 *
 * Every finding is one line a person can act on. No scores, no paragraphs, and nothing invented: each one is a
 * measurement of two boxes or of a word that is missing.
 */
public final class Look {

    private static final int MAX = 6;

    private Look() {
    }

    /** The words that make a piece of text look like something to press. */
    private static final java.util.regex.Pattern BUTTON_WORDS = java.util.regex.Pattern.compile(
            "(?i)^(continue|next|submit|save|confirm|done|start|get started|sign up|log in|login|"
                    + "allow|accept|agree|i agree|ok|okay|got it|skip|try again|retry|search)$");

    public static List<String> findings(Snapshot s, List<Seen> picture) {
        List<String> out = new ArrayList<String>();
        if (s == null) return out;
        List<El> clickable = new ArrayList<El>();
        for (El e : s.els) if (e.visible && e.clickable && e.enabled) clickable.add(e);

        for (El e : s.els) {
            if (!e.visible) continue;
            if (systemBar(e, s)) continue;                 // the clock and the network icon are not the app
            if (out.size() >= MAX) return out;
            String name = name(e);
            if (e.clickable && e.label().length() == 0 && !e.editable) {
                out.add(name + " has no words on it, so nothing says what it does");
                continue;
            }
            if (Visual.truncated(e)) {
                out.add(name + " is cut short by the app, which is a label a person cannot finish reading");
                continue;
            }
            if (e.label().length() > 0 && (e.r > s.width + 6 || e.b > s.height + 6)) {
                add(out, name + " runs past the edge of the screen");
                continue;
            }
            if (e.clickable && ((e.r - e.l < 24 && e.b - e.t < 120) || (e.b - e.t < 24 && e.r - e.l < 120))
                    && e.r - e.l > 6 && e.b - e.t > 6) {
                add(out, name + " is only " + (e.r - e.l) + " by " + (e.b - e.t)
                        + " pixels, which is too small to tap reliably");
                continue;
            }
            if (e.label().indexOf('<') >= 0 && e.label().indexOf('>') > 0) {
                add(out, name + " carries raw markup in its label, so a person reads the tags too");
                continue;
            }
            if (!e.clickable && !e.editable && BUTTON_WORDS.matcher(e.label().trim()).find()) {
                out.add("\"" + e.label() + "\" is written like a button but cannot be pressed");
            }
        }

        // Two controls on top of each other: a person aiming at one lands on the other.
        for (int i = 0; i < clickable.size() && out.size() < MAX; i++) {
            for (int j = i + 1; j < clickable.size() && out.size() < MAX; j++) {
                El a = clickable.get(i), b = clickable.get(j);
                long overlap = overlapArea(a, b);
                if (overlap <= 0) continue;
                long smaller = Math.min(area(a), area(b));
                if (smaller > 0 && overlap * 2 >= smaller) {
                    add(out, name(a) + " and " + name(b) + " sit on top of each other");
                }
            }
        }

        // Controls too close to tell apart with a thumb.
        for (int i = 0; i < clickable.size() && out.size() < MAX; i++) {
            for (int j = i + 1; j < clickable.size() && out.size() < MAX; j++) {
                El a = clickable.get(i), b = clickable.get(j);
                if (overlapArea(a, b) > 0) continue;                  // already reported as an overlap
                int gap = verticalGap(a, b);
                if (gap > 0 && gap < 6) {
                    add(out, name(a) + " and " + name(b) + " are only " + gap + " pixels apart");
                }
            }
        }

        // The same words on two controls, or the same action described twice.
        for (int i = 0; i < clickable.size() && out.size() < MAX; i++) {
            for (int j = i + 1; j < clickable.size() && out.size() < MAX; j++) {
                String a = clickable.get(i).label().trim().toLowerCase(Locale.US);
                String b = clickable.get(j).label().trim().toLowerCase(Locale.US);
                if (a.length() < 2 || !a.equals(b)) continue;
                add(out, "\"" + clickable.get(i).label() + "\" is on two different controls on this screen");
            }
        }

        // Words the picture can see that the tree does not carry: a person reads them, a screen reader does not.
        if (picture != null) {
            int said = 0;
            for (Seen seen : picture) {
                if (out.size() >= MAX || said >= 2) break;
                if (seen.cy() < s.height * 0.055f || seen.cy() > s.height * 0.945f) continue;   // phone furniture
                String words = seen.text.trim();
                if (words.length() < 3 || words.split("\\s+").length < 2) continue;
                if (inTree(s, words)) continue;
                add(out, "\"" + words + "\" is on the screen but not in the element tree, so a screen "
                        + "reader misses it");
                said++;
            }
        }
        return out;
    }

    /** One line per distinct problem: the same sentence twice on one screen says nothing new. */
    private static void add(List<String> out, String line) {
        if (out.contains(line)) return;
        out.add(line);
    }

    /**
     * True for the phone's own furniture: the status bar at the top and the navigation bar at the bottom.
     *
     * The clock, the battery and the network icon are not the app's design, and reporting them buries the
     * findings that are. Anything whose middle sits in those bands is left out of the look entirely.
     */
    static boolean systemBar(El e, Snapshot s) {
        if (e == null || s == null) return false;
        int cy = (e.t + e.b) / 2;
        return cy < s.height * 0.055f || cy > s.height * 0.945f;
    }

    private static boolean inTree(Snapshot s, String words) {
        String want = normal(words);
        for (El e : s.els) {
            if (!e.visible) continue;
            if (normal(e.label()).contains(want)) return true;
        }
        return false;
    }

    private static String normal(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** How a control is named in a finding: its own words, or where it sits when it has none. */
    private static String name(El e) {
        String label = e.label().trim();
        if (label.length() > 0) return "\"" + (label.length() > 40 ? label.substring(0, 39) + "\u2026" : label) + "\"";
        return "the control at " + ((e.l + e.r) / 2) + "," + ((e.t + e.b) / 2);
    }

    private static long area(El e) {
        return (long) Math.max(0, e.r - e.l) * Math.max(0, e.b - e.t);
    }

    private static long overlapArea(El a, El b) {
        int l = Math.max(a.l, b.l), t = Math.max(a.t, b.t);
        int r = Math.min(a.r, b.r), bo = Math.min(a.b, b.b);
        if (r <= l || bo <= t) return 0;
        return (long) (r - l) * (bo - t);
    }

    /** The vertical gap between two controls that overlap horizontally, or -1 when they do not. */
    private static int verticalGap(El a, El b) {
        boolean shareColumns = Math.min(a.r, b.r) - Math.max(a.l, b.l) > 0;
        if (!shareColumns) return -1;
        if (a.b <= b.t) return b.t - a.b;
        if (b.b <= a.t) return a.t - b.b;
        return -1;
    }
}
