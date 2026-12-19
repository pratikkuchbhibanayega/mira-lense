package com.mira.tester.core;

/**
 * How long to wait before asking again.
 *
 * A ten minute explore run makes a call every second or two, so a 429 is a normal condition, not a failure:
 * the provider is telling us to slow down. The wait starts around two seconds, doubles, is capped at thirty,
 * carries a little jitter so two runs do not retry in lockstep, and gives way to a Retry-After the server
 * actually sent.
 */
public final class Backoff {

    public static final long FIRST_MS = 2000L;
    public static final long CAP_MS = 30000L;
    /**
     * A 429 is a per-minute budget, not a hiccup: the provider is telling us the last sixty seconds of tokens
     * are spent. Retrying in the one or two seconds it sometimes asks for lands in the same window and spends
     * another attempt for nothing, which is how one Wysa run collected eight waits in two minutes. So a busy
     * provider starts at five seconds, doubles, and gives way to a longer Retry-After when the server sends one.
     */
    public static final long BUSY_FIRST_MS = 5000L;
    public static final long BUSY_CAP_MS = 60000L;

    private Backoff() {
    }

    /** The wait before attempt number `attempt` (1 for the first retry). */
    public static long waitMs(int attempt, long retryAfterMs) {
        if (retryAfterMs > 0) return Math.min(Math.max(retryAfterMs, 250L), 120000L);
        int n = Math.max(1, attempt);
        long base = FIRST_MS;
        for (int i = 1; i < n && base < CAP_MS; i++) base *= 2;
        if (base > CAP_MS) base = CAP_MS;
        long jitter = (long) (Math.random() * Math.max(1, base / 5));
        return Math.min(CAP_MS + 6000L, base + jitter);
    }

    /** The wait before asking again when the provider said it is busy (429). */
    public static long busyMs(int attempt, long retryAfterMs) {
        int n = Math.max(1, attempt);
        long base = BUSY_FIRST_MS;
        for (int i = 1; i < n && base < BUSY_CAP_MS; i++) base *= 2;
        if (base > BUSY_CAP_MS) base = BUSY_CAP_MS;
        long asked = retryAfterMs > 0 ? Math.min(Math.max(retryAfterMs, 250L), BUSY_CAP_MS) : 0;
        long w = Math.max(base, asked);
        long jitter = (long) (Math.random() * Math.max(1, w / 5));
        return Math.min(BUSY_CAP_MS + 6000L, w + jitter);
    }

    /** "8 s" or "1 min 20 s", for the panel and the log. */
    public static String words(long ms) {
        long s = Math.max(1, Math.round(ms / 1000.0));
        if (s < 60) return s + " s";
        return (s / 60) + " min " + (s % 60) + " s";
    }
}
