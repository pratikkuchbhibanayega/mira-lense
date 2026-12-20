package com.mira.tester.map;

/** The id a run carries from its start to its sheet log. */
public final class RunIds {

    private RunIds() {
    }

    /** "run-" and the start time in milliseconds: unique per run, and readable in his sheet's own log. */
    public static String newId(long startedAt) {
        return "run-" + startedAt;
    }
}
