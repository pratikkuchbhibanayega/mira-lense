package com.mira.tester.audit;

/**
 * What can be decided about a screen as a picture, from the bounds the accessibility tree already gives us.
 *
 * This is the part of visual checking that needs no pixels and no OCR: whether the control a step names is
 * wholly on the screen, whether something drawn on top of it is covering it, and whether the app has already
 * told us it cut a label short. The rest - contrast, a label clipped without an ellipsis, an image that failed
 * to load - needs the rendered pixels, and that is what the screenshot is for.
 */
public final class Visual {

    public enum Problem {
        NONE, OFF_SCREEN, CUT_OFF, COVERED, TOO_SMALL
    }

    private Visual() {
    }

    /**
     * Whether this control can actually be used as it appears. The tree lists elements in drawing order, so
     * anything after the target is drawn on top of it: if one of those covers the target's middle, a tap there
     * lands on the thing on top, not on the control the step named.
     */
    public static Problem check(El target, Snapshot s) {
        if (target == null || s == null) return Problem.NONE;
        if (!target.visible) return Problem.OFF_SCREEN;
        // Android reports a full-width button with bounds that run past the display edge, while every pixel a
        // person needs to press is visible. So being clipped is not a reason to refuse: what matters is whether
        // any of it is on the screen, and the tap is aimed at the middle of the part that is.
        int[] vis = visibleRect(target, s);
        if (vis == null) return Problem.OFF_SCREEN;
        int w = vis[2] - vis[0], h = vis[3] - vis[1];
        if (w < 2 || h < 2) return Problem.OFF_SCREEN;
        if (w < 24 || h < 24) return Problem.TOO_SMALL;
        int cx = (vis[0] + vis[2]) / 2, cy = (vis[1] + vis[3]) / 2;
        boolean passedTarget = false;
        long targetArea = (long) w * h;
        for (El e : s.els) {
            if (e.index == target.index) {
                passedTarget = true;
                continue;
            }
            if (!passedTarget || !e.visible) continue;
            // Only something that can take the touch can cover the control. A plain text label drawn on top
            // of a button does not consume the tap - it passes straight through - so calling it a cover is
            // how a real button got refused because its own duplicate label sat over it.
            if (!e.clickable && !e.editable && !e.scrollable) continue;
            if (cx < e.l || cx >= e.r || cy < e.t || cy >= e.b) continue;
            long area = (long) (e.r - e.l) * (e.b - e.t);
            if (area * 2 >= targetArea) return Problem.COVERED;
        }
        return Problem.NONE;
    }

    /**
     * The part of a control that is actually on the screen, as {left, top, right, bottom}, or null when none of
     * it is. A control whose bounds run past the display edge still has a tappable middle inside it.
     */
    public static int[] visibleRect(El target, Snapshot s) {
        if (target == null || s == null) return null;
        int l = Math.max(0, target.l), t = Math.max(0, target.t);
        int r = Math.min(s.width, target.r), b = Math.min(s.height, target.b);
        if (r - l < 2 || b - t < 2) return null;
        return new int[]{l, t, r, b};
    }

    /** True when only part of the control is on the screen, so a tap has to be aimed at the visible part. */
    public static boolean clipped(El target, Snapshot s) {
        if (target == null || s == null) return false;
        int[] v = visibleRect(target, s);
        return v != null && (v[0] != target.l || v[1] != target.t || v[2] != target.r || v[3] != target.b);
    }

    /** The middle of the visible part: where a finger would actually land. */
    public static int[] tapPoint(El target, Snapshot s) {
        int[] v = visibleRect(target, s);
        if (v == null) return null;
        return new int[]{(v[0] + v[2]) / 2, (v[1] + v[3]) / 2};
    }

    /** True when the control is usable as drawn. */
    public static boolean usable(El target, Snapshot s) {
        return check(target, s) == Problem.NONE;
    }

    /** The app itself has marked this label as cut short. */
    public static boolean truncated(El e) {
        String t = e == null ? "" : e.label().trim();
        return t.endsWith("\u2026") || t.endsWith("...");
    }

    /** What to tell a person about a control that cannot be used as it appears. */
    public static String words(Problem p, String label) {
        String what = label == null || label.length() == 0 ? "the control" : "\"" + label + "\"";
        if (p == Problem.OFF_SCREEN) return what + " is not on the screen";
        if (p == Problem.CUT_OFF) return what + " runs off the edge of the screen";
        if (p == Problem.COVERED) return what + " is covered by something drawn on top of it";
        if (p == Problem.TOO_SMALL) return what + " is too small to tap reliably";
        return "";
    }
}
