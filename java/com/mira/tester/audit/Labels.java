package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Naming a control the app gave no name to.
 *
 * Wysa's age bands and its consent box exposed no text at all, so the log said "clicked 3 \"\"" and neither
 * the report nor the person watching could tell what had been pressed. An app that ships unlabeled controls
 * is an accessibility finding worth having, but the run still has to know what it is about to touch, so a
 * control with no label of its own is named from what sits next to it: the words on the same row, or its place
 * among the controls of its kind. Nothing here taps anything; it only puts a name on what is already there.
 */
public final class Labels {

    /** How far above or below a control's own band its words may sit and still belong to it. */
    private static final int ROW_SLACK = 30;
    /** How far to the side those words may be. A row's text sits right next to its control, not across the screen. */
    private static final int COLUMN_SLACK = 140;

    private Labels() {
    }

    /** The words that belong to this control: the nearest plain text on its row that is not another control. */
    public static String nearbyText(Snapshot s, El e) {
        if (s == null || e == null) return "";
        String best = "";
        int bestScore = Integer.MAX_VALUE;
        int mid = (e.t + e.b) / 2;
        for (El o : s.els) {
            if (o == e || !o.visible) continue;
            if (o.clickable || o.editable) continue;         // another control's words are not this one's
            String l = o.label();
            if (l.length() < 2 || El.dynamic(l)) continue;
            int omid = (o.t + o.b) / 2;
            if (Math.abs(omid - mid) > ROW_SLACK + o.h() / 2) continue;
            int gap = o.l >= e.r ? o.l - e.r : (o.r <= e.l ? e.l - o.r : 0);
            if (gap > COLUMN_SLACK) continue;
            int score = Math.abs(omid - mid) * 3 + gap;
            if (score < bestScore) {
                bestScore = score;
                best = l;
            }
        }
        return best;
    }

    /** True when the control carries words of its own: a name a person could read out. */
    public static boolean named(El e) {
        return e != null && e.label().length() > 0;
    }

    /** True when Mira can say what it is about to touch, even though the app labelled nothing. */
    public static boolean nameable(Snapshot s, El e) {
        return named(e) || nearbyText(s, e).length() > 0;
    }

    /** What Mira calls this control in the log, the map, the prompt and the report. */
    public static String describe(Snapshot s, El e) {
        if (e == null) return "";
        if (e.editable) {
            // A field is named by what the app calls it, never by what is currently typed in it: after typing,
            // "Your name" would become "mira test" and the same field would look like a second, untried one.
            if (e.hint.length() > 0) return e.hint;
            if (e.desc.length() > 0) return e.desc;
        }
        if (named(e)) return e.label();
        String near = nearbyText(s, e);
        String role = e.role();
        if (near.length() > 0) {
            return "unlabeled " + role + " next to '" + shortOf(near, 64) + "'";
        }
        int[] place = place(s, e);
        if (place != null && place[1] > 1) {
            return "unlabeled " + role + ", " + ordinal(place[0]) + " of " + place[1] + " " + role
                    + "s on the screen";
        }
        return "unlabeled " + role;
    }

    /** Where this control sits among the controls of its own kind, in reading order: {position, count}. */
    static int[] place(Snapshot s, El e) {
        if (s == null || e == null) return null;
        List<El> same = new ArrayList<El>();
        for (El o : s.actionable()) if (o.role().equals(e.role())) same.add(o);
        Collections.sort(same, new Comparator<El>() {
            public int compare(El a, El b) {
                if (a.t != b.t) return a.t < b.t ? -1 : 1;
                if (a.l != b.l) return a.l < b.l ? -1 : 1;
                return 0;
            }
        });
        for (int i = 0; i < same.size(); i++) if (same.get(i) == e) return new int[]{i + 1, same.size()};
        return null;
    }

    /**
     * What to tap for this control: the control itself when it takes a tap, otherwise the thing on its row that
     * does. Plenty of apps put the checkbox inside a row that swallows the tap.
     */
    public static El rowTarget(Snapshot s, El e) {
        if (s == null || e == null) return null;
        if (e.actionable()) return e;
        int mid = (e.t + e.b) / 2;
        El best = null;
        int bestGap = Integer.MAX_VALUE;
        for (El o : s.actionable()) {
            if (o == e) continue;
            int omid = (o.t + o.b) / 2;
            if (Math.abs(omid - mid) > ROW_SLACK + o.h() / 2) continue;
            int gap = o.l >= e.r ? o.l - e.r : (o.r <= e.l ? e.l - o.r : 0);
            if (gap < bestGap) {
                bestGap = gap;
                best = o;
            }
        }
        return best;
    }

    /** How many controls on this screen the app gives no accessible name at all. */
    public static int unlabeled(Snapshot s) {
        if (s == null) return 0;
        int n = 0;
        for (El e : s.actionable()) if (!named(e)) n++;
        return n;
    }

    /** The controls on this screen that carry no name of their own, described so the report can list them. */
    public static List<String> unlabeledNames(Snapshot s) {
        List<String> out = new ArrayList<String>();
        if (s == null) return out;
        for (El e : s.actionable()) {
            if (named(e)) continue;
            out.add(describe(s, e));
        }
        return out;
    }

    static String ordinal(int n) {
        if (n <= 0) return "" + n;
        int mod100 = n % 100;
        if (mod100 >= 11 && mod100 <= 13) return n + "th";
        int mod10 = n % 10;
        if (mod10 == 1) return n + "st";
        if (mod10 == 2) return n + "nd";
        if (mod10 == 3) return n + "rd";
        return n + "th";
    }

    static String shortOf(String s, int max) {
        if (s == null) return "";
        String one = s.replace('\n', ' ').trim();
        return one.length() <= max ? one : one.substring(0, max - 1).trim() + "\u2026";
    }
}
