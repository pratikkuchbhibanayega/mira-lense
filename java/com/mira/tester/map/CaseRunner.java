package com.mira.tester.map;

import com.mira.tester.audit.AppUi;
import com.mira.tester.audit.Cases;
import com.mira.tester.audit.Step;
import com.mira.tester.core.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * Runs a sheet's cases, one after another, each from the app's own root screen.
 *
 * A case is a script with expectations in it, so the engine underneath is the one that already follows his
 * typed steps. What this adds is the ordering, the fresh start between cases, and a report that says which case
 * passed and where each one stopped.
 */
public final class CaseRunner {

    /** One case's outcome. */
    public static final class Result {
        public final Cases.Case testCase;
        public boolean passed;
        public String failedStep = "";
        public String failureScreen = "";
        public String failureSeen = "";
        /** True when the expectation that failed appears nowhere in the case: the line is probably misworded. */
        public boolean wordingLooksWrong;
        public int stepsDone;
        public int stepsTotal;
        /** Relaunches the driver had to do for a reason other than starting the next case. */
        public int extraRelaunches;
        /** Which script lines were carried out, for the results CSV. */
        public java.util.List<Boolean> lineDone = new java.util.ArrayList<Boolean>();
        /** The pictures this case took, by file name. */
        public java.util.List<String> shots = new java.util.ArrayList<String>();

        Result(Cases.Case c) {
            this.testCase = c;
        }
    }

    private CaseRunner() {
    }

    /**
     * Runs every case in order. The app is brought back to its root screen before each one; a relaunch the run
     * needed for any other reason is counted against the case that was running at the time, because that case's
     * result is the one that may have been disturbed.
     */
    public static List<Result> run(List<Cases.Case> cases, AppUi ui, String pkg, String appName,
                                   Tester.Listener listener, long budgetPerCaseMs, int maxTransitionsPerCase) {
        return run(cases, ui, pkg, appName, listener, budgetPerCaseMs, maxTransitionsPerCase, null);
    }

    public static List<Result> run(List<Cases.Case> cases, AppUi ui, String pkg, String appName,
                                   Tester.Listener listener, long budgetPerCaseMs, int maxTransitionsPerCase,
                                   Tester.Shotter shotter) {
        List<Result> out = new ArrayList<Result>();
        if (cases == null) return out;
        for (int i = 0; i < cases.size(); i++) {
            Cases.Case c = cases.get(i);
            Result r = new Result(c);
            out.add(r);
            try {
                Log.add("cases: case " + c.id + " (" + (i + 1) + " of " + cases.size() + "), "
                        + c.rows.size() + " steps");
                ui.launchFresh(pkg);
                sleep(1200);
                ScriptedStrategy s = new ScriptedStrategy(null, c.script(), appName);
                Tester t = new Tester(ui, s, pkg, listener);
                t.shotter = shotter;
                t.appName = appName;
                t.budgetMs = budgetPerCaseMs;
                t.maxTransitions = maxTransitionsPerCase;
                t.run(false);
                r.stepsDone = s.actionDone();
                r.lineDone = new java.util.ArrayList<Boolean>(s.lineDone);
                r.shots = new java.util.ArrayList<String>(t.shotNames());
                r.stepsTotal = s.actionTotal();
                r.failedStep = s.failedStep;
                r.failureScreen = s.failureScreen;
                r.failureSeen = s.failureSeen;
                r.passed = s.failedStep.length() == 0 && r.stepsDone >= r.stepsTotal;
                if (!r.passed && s.failedStep.length() > 0) {
                    Step failed = Step.of(s.failedStep);
                    if (failed.kind == Step.Kind.EXPECT) {
                        // The expected words were asked for and the screen never showed them. If they never
                        // appeared anywhere in this case either, the line is the likeliest problem, not the app.
                        r.wordingLooksWrong = !Step.shows(t.seenText(), failed.text);
                    }
                }
                Log.add("cases: case " + c.id + (r.passed ? " passed" : " failed")
                        + (r.passed ? "" : " - " + s.failedStep));
            } catch (Exception e) {
                r.passed = false;
                r.failedStep = c.rows.isEmpty() ? "" : c.rows.get(0).step;
                r.failureSeen = "the case could not be run: " + (e.getMessage() == null ? e.toString()
                        : e.getMessage());
                Log.add("cases: case " + c.id + " could not be run: " + r.failureSeen);
            }
        }
        return out;
    }

    /** The report: a table of cases first, then the one that broke in detail. */
    public static String report(List<Result> results, String product, String appName, String source) {
        int passed = 0;
        for (Result r : results) if (r.passed) passed++;
        StringBuilder b = new StringBuilder();
        b.append("# ").append(product == null || product.length() == 0 ? "Mira Lens" : product)
                .append(" \u00b7 ").append(appName).append('\n');
        b.append("test cases").append(source == null || source.length() == 0 ? "" : " \u00b7 " + source)
                .append("\n\n");
        b.append("Result: ").append(passed).append(" of ").append(results.size())
                .append(results.size() == 1 ? " case passed.\n\n" : " cases passed.\n\n");

        b.append("## The cases\n");
        for (Result r : results) {
            b.append("- ").append(r.passed ? "\u2713" : "\u2717").append(' ').append(r.testCase.id)
                    .append(" \u00b7 ").append(r.stepsDone).append(" of ").append(r.stepsTotal)
                    .append(r.stepsTotal == 1 ? " step" : " steps");
            if (!r.passed && r.failedStep.length() > 0) b.append(" \u00b7 stopped at \"").append(r.failedStep)
                    .append('"');
            String pre = r.testCase.precondition();
            if (pre.length() > 0) b.append(" \u00b7 precondition: ").append(pre);
            b.append('\n');
        }
        b.append('\n');

        boolean anyDetail = false;
        for (Result r : results) {
            if (r.passed) continue;
            if (!anyDetail) {
                b.append("## Where each case stopped\n");
                anyDetail = true;
            }
            b.append("### ").append(r.testCase.id).append('\n');
            if (r.failedStep.length() > 0) b.append("Stopped at \"").append(r.failedStep).append("\".\n");
            if (r.failureScreen.length() > 0) {
                b.append("The screen it saw was \"").append(r.failureScreen).append("\".\n");
            }
            if (r.failureSeen.length() > 0) b.append("On that screen: ").append(r.failureSeen).append('\n');
            if (r.wordingLooksWrong) {
                b.append("**This looks like the sheet, not the app.** The expected text was never on any screen "
                        + "during this case, so the likeliest problem is the wording of the Expected cell.\n");
            }
            b.append('\n');
        }

        b.append("## How the cases were run\n");
        b.append("Each case started from the app's own root screen, in the order of the sheet. The app was "
                + "brought back to that screen before every case, which clears its task: the process may still "
                + "be alive, so this is a relaunch and not a cold start. A case that needs a login or a one-time "
                + "code stops there and says so; Mira never types either.\n");
        return b.toString();
    }

    /**
     * The same rows the sheet came in, with Result and Note added: paste this back beside the original and every
     * case has an answer. Result is PASS, FAIL or NOT RUN, decided per row: a row passes when its step and its
     * Expected line were both carried out.
     */
    public static String resultsCsv(List<Result> results, List<Cases.Case> cases) {
        StringBuilder b = new StringBuilder();
        b.append("Case ID,Step,Expected,Precondition,Result,Note,Screenshots\n");
        for (Result r : results) {
            boolean caseFailed = !r.passed;
            int cursor = 0;                       // the script line this row starts at
            for (Cases.Row row : r.testCase.rows) {
                int stepLine = cursor;
                int expectLine = row.expected.length() > 0 ? cursor + 1 : -1;
                cursor += row.expected.length() > 0 ? 2 : 1;
                boolean stepDone = lineDone(r, stepLine);
                boolean expectDone = expectLine < 0 || lineDone(r, expectLine);
                String result;
                String note = "";
                if (stepDone && expectDone) {
                    result = "PASS";
                } else if (caseFailed && !stepDone) {
                    result = "FAIL";
                    note = "Stopped here. " + (r.failureSeen.length() > 0 ? r.failureSeen : r.failedStep);
                } else if (caseFailed && !expectDone) {
                    result = "FAIL";
                    note = r.wordingLooksWrong
                            ? "The expected text was never on any screen in this case - check the wording."
                            : "The expected text was not on the screen.";
                } else {
                    result = "NOT RUN";
                }
                b.append(csv(r.testCase.id)).append(',').append(csv(row.step)).append(',')
                        .append(csv(row.expected)).append(',').append(csv(row.precondition)).append(',')
                        .append(result).append(',').append(csv(note)).append(',')
                        .append(csv(join(r.shots))).append('\n');
            }
        }
        return b.toString();
    }

    private static String join(List<String> names) {
        StringBuilder b = new StringBuilder();
        for (String n : names) b.append(b.length() == 0 ? "" : "; ").append(n);
        return b.toString();
    }

    private static boolean lineDone(Result r, int line) {
        if (line < 0) return true;
        return line < r.lineDone.size() && Boolean.TRUE.equals(r.lineDone.get(line));
    }

    /** A cell that survives a comma, a quote or a line break inside it. */
    private static String csv(String v) {
        String s = v == null ? "" : v;
        // A cell that starts with =, +, - or @ is a formula to Sheets and Excel, and our Step and Expected text
        // comes partly from his sheet and partly from what is on the screen. A leading apostrophe is the
        // spreadsheet's own "this is text" marker: it is not shown, and nothing in the cell is executed.
        if (s.length() > 0) {
            char c0 = s.charAt(0);
            if (c0 == '=' || c0 == '+' || c0 == '-' || c0 == '@' || c0 == '\t' || c0 == '\r') {
                s = "'" + s;
            }
        }
        boolean quote = s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0;
        if (quote) s = "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
