package com.mira.tester.audit;

/**
 * What a script is made of: the steps that do something, and the checks between them.
 *
 * A sheet row is one step, and its Expected cell becomes an "expect" line that does nothing but look. Counting
 * both together is how the setup screen said "22 steps ready" over a sheet of 13 rows, and how the report
 * numbered a 13-step flow up to 22. One number for the steps he wrote, checks said separately.
 */
public final class Steps {

    /** Lines that act: a tap or a typing step. */
    public final int actions;
    /** Lines that only check the screen: an "expect" line, one per Expected cell in a sheet. */
    public final int checks;

    private Steps(int actions, int checks) {
        this.actions = actions;
        this.checks = checks;
    }

    public static Steps of(Script s) {
        int a = 0;
        int c = 0;
        if (s != null) {
            for (int i = 0; i < s.size(); i++) {
                if (Step.of(s.step(i)).kind == Step.Kind.EXPECT) c++;
                else a++;
            }
        }
        return new Steps(a, c);
    }

    public static Steps ofText(String text) {
        return of(Script.parse(text));
    }

    /** "13 steps", or "13 steps \u00b7 9 checks" when the sheet asked for checks too. */
    public String words() {
        StringBuilder b = new StringBuilder();
        b.append(actions).append(actions == 1 ? " step" : " steps");
        if (checks > 0) b.append(" \u00b7 ").append(checks).append(checks == 1 ? " check" : " checks");
        return b.toString();
    }

    /**
     * Which of the acting steps the line at {@code line} belongs to, counting from 1. A check belongs to the
     * step before it, so "step 3 of 13" stays true while a check is being looked at.
     */
    public static int actionAt(Script s, int line) {
        if (s == null) return 1;
        int n = 0;
        for (int i = 0; i <= line && i < s.size(); i++) {
            if (Step.of(s.step(i)).kind != Step.Kind.EXPECT) n++;
        }
        return Math.max(1, n);
    }

    /** The words of an "expect" line, for showing a check without its keyword. */
    public static String checkText(String line) {
        String t = line == null ? "" : line.trim();
        if (t.toLowerCase(java.util.Locale.US).startsWith("expect:")) return t.substring(7).trim();
        if (t.toLowerCase(java.util.Locale.US).startsWith("expect ")) return t.substring(7).trim();
        return t;
    }
}
