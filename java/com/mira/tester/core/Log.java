package com.mira.tester.core;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** In-memory step log: every screen read, action, AI call and stop reason, with timestamps. */
public final class Log {
    private static final int MAX = 4000;
    /** The buffer's size, for the screen that has to admit when lines fell off it. */
    public static final int MAX_LINES = MAX;
    private static final List<String> LINES = new ArrayList<String>();
    private static final List<Runnable> LISTENERS = new ArrayList<Runnable>();
    /** How many lines fell off the front of the buffer, so the screen can say the log starts late. */
    private static int DROPPED = 0;
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private Log() {
    }

    public static synchronized void add(String line) {
        LINES.add(FMT.format(new Date()) + "  " + line);
        if (LINES.size() > MAX) {
            int n = LINES.size() - MAX;
            LINES.subList(0, n).clear();
            DROPPED += n;
        }
        for (Runnable r : new ArrayList<Runnable>(LISTENERS)) {
            try {
                r.run();
            } catch (Exception ignored) {
            }
        }
    }

    public static synchronized List<String> snapshot() {
        return new ArrayList<String>(LINES);
    }

    public static synchronized String text() {
        StringBuilder b = new StringBuilder();
        for (String s : LINES) b.append(s).append('\n');
        return b.toString();
    }

    public static synchronized void clear() {
        LINES.clear();
        DROPPED = 0;
    }

    /** Lines that fell off the front of the buffer: the log starts late by this many. */
    public static synchronized int dropped() {
        return DROPPED;
    }

    public static synchronized void addListener(Runnable r) {
        LISTENERS.add(r);
    }

    public static synchronized void removeListener(Runnable r) {
        LISTENERS.remove(r);
    }
}
