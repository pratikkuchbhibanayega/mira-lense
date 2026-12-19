package com.mira.tester.audit;

/**
 * One thing on screen: a control, a text line, a text field.
 *
 * The index is what the planner is allowed to name. A model never invents a label here: it picks a number
 * from the list Mira read, and Mira taps exactly that element. That rule is what stopped the chatbot tester
 * from tapping words that only looked tappable.
 */
public final class El {
    public final int index;
    public final String cls;
    public final String id;
    public final String text;
    public final String desc;
    public final String hint;
    public final int l, t, r, b;
    public final boolean clickable, editable, scrollable, checkable, checked, enabled, visible;
    /**
     * Where on the page this sits: "content", "nav" or "footer". The site's chrome is on every page and is not
     * part of any one screen's checklist; it is counted on its own. Empty when the driver cannot tell.
     */
    public String region = "";
    /**
     * Which read of the screen this element came from. A tap may only use an element from the current read:
     * anything older was read before the screen changed, and pressing it is how a tester taps the wrong thing.
     */
    public int gen = 0;
    /**
     * True when the node is selected. A radio card that gets chosen changes nothing about the element list - the
     * same node, the same words, the same place - so without this a selection looks exactly like a tap that did
     * nothing, which is how a chosen age band was reported as "did not move the screen".
     */
    public boolean selected = false;

    public El(int index, String cls, String id, String text, String desc, String hint,
              int l, int t, int r, int b, boolean clickable, boolean editable, boolean scrollable,
              boolean checkable, boolean checked, boolean enabled, boolean visible) {
        this.index = index;
        this.cls = cls == null ? "" : cls;
        this.id = id == null ? "" : id;
        this.text = text == null ? "" : text.trim();
        this.desc = desc == null ? "" : desc.trim();
        this.hint = hint == null ? "" : hint.trim();
        this.l = l;
        this.t = t;
        this.r = r;
        this.b = b;
        this.clickable = clickable;
        this.editable = editable;
        this.scrollable = scrollable;
        this.checkable = checkable;
        this.checked = checked;
        this.enabled = enabled;
        this.visible = visible;
    }

    /** What a person reads on this element: its text, its description, or the hint inside a field. */
    public String label() {
        if (text.length() > 0) return text;
        if (desc.length() > 0) return desc;
        return hint;
    }

    public int w() { return r - l; }

    public int h() { return b - t; }

    /** A plain word for what this is, so the planner is not guessing from class names. */
    public String role() {
        String c = cls.toLowerCase(java.util.Locale.US);
        if (editable || c.contains("edittext") || c.contains("textfield")) return "field";
        if (c.contains("checkbox") || c.contains("switch") || c.contains("toggle")) return "toggle";
        if (c.contains("imagebutton") || (c.contains("image") && clickable)) return "icon";
        if (c.contains("button") || c.contains("chip")) return "button";
        if (c.contains("tab")) return "tab";
        if (clickable) return "tap";
        if (c.contains("progress") || c.contains("loading")) return "loading";
        return "text";
    }

    /** True when it is something a person could act on. */
    public boolean actionable() {
        return visible && enabled && (clickable || editable) && !"loading".equals(role());
    }

    /** A label that is only a number, a clock or a counter: it changes by itself and says nothing. */
    public static boolean dynamic(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.length() == 0) return true;
        if (t.matches("\\d{1,2}:\\d{2}(:\\d{2})?")) return true;      // a clock
        if (t.matches("\\d+([.,]\\d+)?")) return true;                 // a bare number
        if (t.matches("\\d+\\s?(%|s|m|h|k|mb|kb|gb)")) return true;     // counters
        if (t.matches("\\d{1,2}/\\d{1,2}(/\\d{2,4})?")) return true;    // a date
        return false;
    }

    @Override
    public String toString() {
        return index + ". " + role() + " \"" + label() + "\"";
    }
}
