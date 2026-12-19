package com.mira.tester.core;

/**
 * Watching a screen for a change, the way the chatbot tester learned to on his app.
 *
 * Two rules came out of that work, and they are the same two rules here:
 *
 *   - quiet is not changed. A screen that has stopped moving has not necessarily finished: on his app the
 *     message box stayed on screen while the bot wrote, and on an app with a slow screen the window sits
 *     perfectly still while the work happens off screen. Nothing is judged on a quiet screen.
 *   - a wait never just sits on the clock. After a stretch with nothing new it re-reads the screen and decides
 *     again, and says what it saw. That re-check is what turned "the bot never answered" into "the reply was
 *     there and the box had come back".
 *
 * The chatbot path watches the reply lines it can see and the message box coming back; the app-tester path
 * watches the element set change. Both call this class for the bookkeeping, so the next fix to either rule
 * lands in one place instead of two.
 */
public final class ChangeWatch {

    /** How long with nothing new before the caller re-reads the screen and decides again. */
    public long recheckMs = 12000;
    /** How long the caller has been watching at all, and when the last change was seen. */
    private long started;
    private long lastChange;
    private long lastCheck;

    public ChangeWatch() {
        this(12000);
    }

    public ChangeWatch(long recheckMs) {
        this.recheckMs = recheckMs > 0 ? recheckMs : 12000;
        restart(System.currentTimeMillis());
    }

    /** Begin a new wait from now. */
    public void restart(long now) {
        started = now;
        lastChange = now;
        lastCheck = now;
    }

    /** A read that showed something new: the quiet clock starts again. */
    public void changed(long now) {
        lastChange = now;
    }

    /**
     * True when a stretch has passed with nothing new, so the caller should re-read the screen and decide
     * again rather than keep waiting on the clock. Calling it is what schedules the next re-check.
     */
    public boolean recheckDue(long now) {
        if (now - lastChange < recheckMs) return false;
        if (now - lastCheck < recheckMs) return false;
        lastCheck = now;
        return true;
    }

    /** How long since anything changed. */
    public long quietFor(long now) {
        return now - lastChange;
    }

    /** How long this wait has been running. */
    public long waitedFor(long now) {
        return now - started;
    }

    /**
     * The line a re-check leaves in the debug log. It names what was seen, so a report can be read afterwards
     * without wondering whether the wait was blind. {@code detail} is the caller's own words for what it saw.
     */
    public String recheckNote(int reads, String detail) {
        String d = detail == null ? "" : detail.trim();
        return "wait check: " + (recheckMs / 1000) + " s with nothing new (" + reads + " reads"
                + (d.length() == 0 ? "" : ", " + d) + ") - re-reading the screen and deciding again";
    }
}
