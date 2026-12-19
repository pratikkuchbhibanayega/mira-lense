package com.mira.tester.core;

import java.util.ArrayList;
import java.util.List;

/**
 * The debug log's filter: which phase a line belongs to, and whether it survives the search box.
 *
 * The log is one long list, and the line a person wants is usually one phase deep inside it. A phase is
 * read from the line's own words rather than from a tag, so a line added by any part of the app still
 * lands in a phase: the words in it are what the app wrote, and they are stable across the app.
 */
public final class LogFilter {

    public static final String ALL = "all";
    public static final String TURNS = "turns";
    public static final String AI = "ai";
    public static final String SCREEN = "screen";
    public static final String STOPS = "stops";

    private LogFilter() {
    }

    public static List<String> phases() {
        List<String> out = new ArrayList<String>();
        out.add(ALL);
        out.add(TURNS);
        out.add(AI);
        out.add(SCREEN);
        out.add(STOPS);
        return out;
    }

    public static String label(String phase) {
        if (TURNS.equals(phase)) return "Turns";
        if (AI.equals(phase)) return "AI";
        if (SCREEN.equals(phase)) return "Screen";
        if (STOPS.equals(phase)) return "Stops";
        return "All";
    }

    /** The phase a line belongs to. A line can only be in one, and stops win over everything. */
    public static String phaseOf(String line) {
        if (line == null) return ALL;
        String l = line.toLowerCase(java.util.Locale.US);
        if (containsAny(l, "stop", "end (", "end:", "run end", "run finished", "cannot start", "watchdog",
                "failed", "failed step", "gave up", "skipped", "no app in front", "accessibility off")) {
            return STOPS;
        }
        if (containsAny(l, "ai request", "ai http", "ai reply", "ai error", "ai busy", "ai attempt",
                "model list", "provider", "json")) {
            return AI;
        }
        if (containsAny(l, "turn ", "plan:", "typed", "tapped", "chatbot", "tester (user)", "option",
                "reply", "message box", "composer")) {
            return TURNS;
        }
        if (containsAny(l, "screen", "window", "read", "node", "label", "target app", "package", "snapshot")) {
            return SCREEN;
        }
        return ALL;
    }

    /** True when a line should be shown for this phase and search text. */
    public static boolean keep(String line, String phase, String query) {
        if (line == null) return false;
        String p = phase == null || phase.length() == 0 ? ALL : phase;
        if (!ALL.equals(p) && !p.equals(phaseOf(line))) return false;
        String q = query == null ? "" : query.trim().toLowerCase(java.util.Locale.US);
        if (q.length() == 0) return true;
        return line.toLowerCase(java.util.Locale.US).contains(q);
    }

    /** The lines that survive, in order. */
    public static List<String> apply(List<String> lines, String phase, String query) {
        List<String> out = new ArrayList<String>();
        if (lines == null) return out;
        for (String line : lines) if (keep(line, phase, query)) out.add(line);
        return out;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) if (haystack.contains(n)) return true;
        return false;
    }
}
