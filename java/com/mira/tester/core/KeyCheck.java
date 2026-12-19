package com.mira.tester.core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Checks a provider key, and never on the thread that asked.
 *
 * This exists because of a freeze: the setup screen checked the key from a focus change and from save,
 * save called the check and the check called save, and the whole loop ran on the UI thread. A screen that
 * does not answer is worse than a key that is wrong, so the rules here are narrow and tested:
 *
 * - the caller is never blocked: the network runs on the executor it is given;
 * - one check at a time: a second start while one is running is refused, never nested;
 * - it always answers, even when the provider does not: after the deadline the sink hears a failure with
 *   a plain reason, and the screen carries on. A check that cannot complete fails open.
 */
public final class KeyCheck {

    /** Where the answer goes. Called on the worker thread; the screen marshals it itself. */
    public interface Sink {
        void onChecking();

        /** ok=false with a reason a person can read. models is empty when the list could not be had. */
        void onResult(boolean ok, String reason, List<String> models);
    }

    /** How long a check may take before it gives up and says so. */
    public static final long DEADLINE_MS = 15000;

    private final Executor worker;
    private final AtomicBoolean running = new AtomicBoolean(false);
    /** Why the model list could not be fetched, in the provider's own words. Empty when it worked. */
    private volatile String modelsError = "";

    public KeyCheck(Executor worker) {
        this.worker = worker;
    }

    public boolean busy() {
        return running.get();
    }

    /** The last model-list failure, for the button that shows the list. */
    public String modelsError() {
        return modelsError == null ? "" : modelsError;
    }

    /**
     * Starts a check. Returns false when one is already running, so a focus change and a save landing
     * together can never start two, and can never call back into each other.
     */
    public boolean start(final Llm llm, final String key, final long deadlineMs, final Sink sink) {
        if (sink == null) return false;
        if (key == null || key.trim().length() == 0) {
            sink.onResult(false, "Add your API key first.", new ArrayList<String>());
            return false;
        }
        if (!running.compareAndSet(false, true)) return false;
        sink.onChecking();
        final AtomicBoolean answered = new AtomicBoolean(false);
        worker.execute(new Runnable() {
            public void run() {
                String reason = null;
                boolean ok = false;
                List<String> models = new ArrayList<String>();
                try {
                    List<Msg> ping = new ArrayList<Msg>();
                    ping.add(new Msg("user", "Reply with the single word: ok"));
                    llm.complete(ping, false);
                    ok = true;
                    try {
                        List<String> got = llm.models();
                        if (got != null) models = got;
                        modelsError = "";
                    } catch (Exception e) {
                        // the key works; the list is a bonus, but its refusal is kept so the Models button
                        // can say what the provider said instead of a generic line
                        modelsError = shortReason(e.getMessage() == null ? "The provider refused the model list."
                                : e.getMessage());
                    }
                } catch (Exception e) {
                    reason = e.getMessage() == null ? "The key did not work." : e.getMessage();
                }
                if (answered.compareAndSet(false, true)) {
                    running.set(false);
                    sink.onResult(ok, reason == null ? "" : shortReason(reason), models);
                }
            }
        });
        // The deadline runs on its own thread: a stalled socket cannot be interrupted, so the answer has
        // to be able to arrive without it.
        Thread timer = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(Math.max(1, deadlineMs));
                } catch (InterruptedException ignored) {
                }
                if (answered.compareAndSet(false, true)) {
                    running.set(false);
                    sink.onResult(false, "No answer in " + Math.max(1, deadlineMs / 1000) + " s. The key is "
                            + "unchecked, and the screen carries on.", new ArrayList<String>());
                }
            }
        }, "mira-key-deadline");
        timer.setDaemon(true);
        timer.start();
        return true;
    }

    static String shortReason(String s) {
        String t = s == null ? "" : s.replace("\n", " ").trim();
        return t.length() <= 140 ? t : t.substring(0, 139) + "\u2026";
    }
}
