package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.List;

/**
 * What one screen of the app under test looks like: every element the reader could see, in reading order,
 * plus a fingerprint of its structure.
 *
 * The fingerprint is the heart of this tester. The chatbot version had a composer coming back as a clean
 * "the bot has finished" signal. A general app has none, so "did this screen change" has to be answered by
 * comparing structure: classes, resource ids, labels and rounded positions, with the text that ticks by
 * itself (clocks, counters, percentages) left out, or every screen would look new on every read.
 */
public final class Snapshot {
    public final String pkg;
    public final String screen;
    public final int width;
    public final int height;
    public final List<El> els;
    public final long at;
    /**
     * The driver's own identity for this screen state, when it has a better one than element ordinals.
     * On the phone there is none and the structural fingerprint is used. On the web the address, the page's
     * title and the controls on it identify the state, so a page that ticks over does not look like ten pages.
     */
    public String key = "";
    /** Which read this is: the generation every element in it carries. */
    public int gen = 0;
    /**
     * True when the driver already knows the screen's name from the product itself (a web page's title).
     * Then that name is the screen's name: guessing a name from a word near the top of the page is how a
     * sign-in screen ends up called "Hand" in a report.
     */
    public boolean nameFromDriver = false;
    /** The page's own top heading, when the driver can read it: better than guessing from what is near the top. */
    public String driverHeading = "";
    /** A dialog or sheet covering the page, by its own label: it is its own screen, not a variant of the page. */
    public String overlay = "";
    /** The address to show for this screen (a page's path), when it differs from the identity the driver keyed on. */
    public String driverAddress = "";

    public Snapshot(String pkg, String screen, int width, int height, List<El> els) {
        this.pkg = pkg == null ? "" : pkg;
        this.screen = screen == null ? "" : screen;
        this.width = width;
        this.height = height;
        this.els = els == null ? new ArrayList<El>() : els;
        this.at = System.currentTimeMillis();
    }

    public List<El> actionable() {
        List<El> out = new ArrayList<El>();
        for (El e : els) if (e.actionable()) out.add(e);
        return out;
    }

    public List<El> fields() {
        List<El> out = new ArrayList<El>();
        for (El e : els) if (e.editable && e.visible && e.enabled) out.add(e);
        return out;
    }

    /** The words on screen, top to bottom, without the ones that tick by themselves. */
    public List<String> texts() {
        List<El> sorted = new ArrayList<El>(els);
        java.util.Collections.sort(sorted, new java.util.Comparator<El>() {
            public int compare(El a, El b) {
                if (a.t != b.t) return a.t < b.t ? -1 : 1;
                if (a.l != b.l) return a.l < b.l ? -1 : 1;
                return 0;
            }
        });
        List<String> out = new ArrayList<String>();
        for (El e : sorted) {
            if (!e.visible || e.editable) continue;
            String s = e.label();
            if (s.length() == 0 || El.dynamic(s)) continue;
            if (!out.isEmpty() && out.get(out.size() - 1).equals(s)) continue;
            out.add(s);
        }
        return out;
    }

    /** A short name for this screen, for the report and the log: the app's own heading when there is one. */
    /** The page's own main heading, if it has one: what a person would call this screen. */
    public String heading() {
        for (El e : els) {
            if (!e.visible || !"text".equals(e.role())) continue;
            String s = e.label();
            if (s.length() >= 3 && s.length() <= 42 && !El.dynamic(s) && e.t < height / 3) return s;
        }
        return "";
    }

    public String title() {
        if (nameFromDriver && screen.length() > 0) return screen;
        for (El e : els) {
            if (!e.visible || !"text".equals(e.role())) continue;
            String s = e.label();
            if (s.length() >= 3 && s.length() <= 42 && !El.dynamic(s) && e.t < height / 3) return s;
        }
        if (screen.length() > 0) return screen;
        List<String> t = texts();
        return t.isEmpty() ? "(unnamed screen)" : shortOf(t.get(0), 42);
    }

    private static String shortOf(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n - 1).trim() + "\u2026";
    }

    /** The structural signature of this screen: same fingerprint means the screen did not change. */
    public String fingerprint() {
        if (key != null && key.length() > 0) return hash(key);
        StringBuilder b = new StringBuilder();
        b.append(pkg).append('|').append(screen).append('|');
        List<El> sorted = new ArrayList<El>(els);
        java.util.Collections.sort(sorted, new java.util.Comparator<El>() {
            public int compare(El x, El y) {
                if (x.t != y.t) return x.t < y.t ? -1 : 1;
                if (x.l != y.l) return x.l < y.l ? -1 : 1;
                return 0;
            }
        });
        int ordinal = 0;
        for (El e : sorted) {
            if (!e.visible) continue;
            // A field's contents are state, not structure: typing into a field must not turn the screen into a
            // new screen, or the field looks untried again and gets typed into twice.
            String label = e.editable ? (e.hint.length() > 0 ? e.hint : e.desc) : e.label();
            if (El.dynamic(label)) label = "";
            // Element identity and order, never pixel position: scrolling must not look like a new screen.
            b.append(ordinal++).append(':').append(e.cls).append(',').append(e.id).append(',')
                    .append(label).append(',')
                    .append(e.clickable ? 'c' : '-').append(e.editable ? 'e' : '-')
                    .append(e.checked ? '+' : '-').append(e.selected ? 's' : '-')
                    .append(e.enabled ? '.' : 'x')
                    .append(';');
        }
        return hash(b.toString());
    }

    /** FNV-1a, 64 bit: short, stable, and no dependency. */
    static String hash(String s) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h *= 0x100000001b3L;
        }
        return Long.toHexString(h);
    }

    /**
     * The screen as the planner sees it: one line per element that can be acted on, plus the text that gives
     * it context. Indices are the element indices, so a decision can only ever name something that is there.
     */
    public String brief(int maxActions) {
        StringBuilder b = new StringBuilder();
        b.append("screen: ").append(title()).append('\n');
        List<String> t = texts();
        if (!t.isEmpty()) {
            b.append("words on screen:\n");
            int shown = 0;
            for (String s : t) {
                if (shown++ >= 14) break;
                b.append("  - ").append(shortOf(s, 110)).append('\n');
            }
        }
        List<El> act = actionable();
        b.append("things to act on:\n");
        int n = 0;
        for (El e : act) {
            if (n++ >= maxActions) {
                b.append("  (more below, scroll to see them)\n");
                break;
            }
            String name = Labels.describe(this, e);
            b.append("  [").append(e.index).append("] ").append(e.role()).append(": \"")
                    .append(shortOf(name, 90)).append('"');
            if (e.editable) b.append(" (a text field)");
            if (e.checkable) b.append(e.checked ? " (on)" : " (off)");
            b.append('\n');
        }
        if (act.isEmpty()) b.append("  (nothing to act on)\n");
        return b.toString();
    }

    /** A one-line shape of the screen for the debug log. */
    public String line() {
        return title() + " · " + actionable().size() + " to act on · " + els.size() + " elements · "
                + fingerprint().substring(0, 6);
    }

    public boolean hasLoading() {
        for (El e : els) if (e.visible && "loading".equals(e.role())) return true;
        return false;
    }
}
