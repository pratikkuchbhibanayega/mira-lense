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
    /** The last line's text without its timestamp, so a flood of identical lines becomes one line with a count. */
    private static String lastText = "";
    private static int repeats = 0;
    /** The most characters the buffer may hold, whatever the line count says: a flood must not take the app down. */
    private static final int MAX_CHARS = 350000;
    private static int chars = 0;
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private Log() {
    }

    public static synchronized void add(String line) {
        String stamp = FMT.format(new Date());
        String text = line == null ? "" : line;
        if (text.equals(lastText) && !LINES.isEmpty()) {
            // The same line again: one line with a count, not a thousand lines. His run once wrote the same
            // check a thousand times a second, and the flood is what took the app down with it.
            repeats++;
            String merged = stamp + "  " + text + "  (x" + (repeats + 1) + ")";
            chars -= LINES.get(LINES.size() - 1).length();
            LINES.set(LINES.size() - 1, merged);
            chars += merged.length();
            trim();
            notifyListeners();
            return;
        }
        lastText = text;
        repeats = 0;
        String stored = stamp + "  " + text;
        LINES.add(stored);
        chars += stored.length();
        trim();
        notifyListeners();
    }

    /** Keeps the buffer inside both caps: the line count and the characters. */
    private static void trim() {
        while (LINES.size() > MAX || (chars > MAX_CHARS && LINES.size() > 1)) {
            chars -= LINES.get(0).length();
            LINES.remove(0);
            DROPPED++;
        }
    }

    private static void notifyListeners() {
        for (Runnable r : new ArrayList<Runnable>(LISTENERS)) {
            try {
                r.run();
            } catch (Throwable ignored) {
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
        lastText = "";
        repeats = 0;
        chars = 0;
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
