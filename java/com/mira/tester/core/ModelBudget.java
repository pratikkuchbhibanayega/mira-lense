package com.mira.tester.core;

/**
 * How long one run may spend waiting on a busy model provider.
 *
 * A 429 with a fourteen minute suggestion is not a reason to spend a ten minute run waiting: the scripted path
 * matches, taps, checks and gates without any model at all, so the run falls through to that and carries on.
 * The budget is a whole-run figure, not a per-call one, because eight calls each waiting a minute is the same
 * thing as one call waiting eight.
 */
public final class ModelBudget {

    /** How long a run may spend waiting on the provider before it carries on without it. */
    public long limitMs = 60000;
    /** The longest single wait: one long sleep would eat the budget and tell the person nothing. */
    public long maxSingleWaitMs = 5000;
    private long spent;

    public boolean exhausted() {
        return spent >= limitMs;
    }

    public long spentMs() {
        return spent;
    }

    /**
     * Records a wait before it happens. Returns false when the budget is already spent, so the caller stops
     * rather than sleeping again.
     */
    public boolean spend(long ms) {
        if (exhausted()) return false;
        spent += Math.max(0, ms);
        return true;
    }

    /** The wait actually used, never longer than the budget allows or than one wait should be. */
    public long clip(long ms) {
        long left = Math.max(0, limitMs - spent);
        return Math.min(Math.min(ms, maxSingleWaitMs), left);
    }

    public void reset() {
        spent = 0;
    }
}
