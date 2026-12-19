package com.mira.tester.core;

import java.util.ArrayList;
import java.util.List;

/**
 * The four scores a run is measured by, counted in code from the transcript.
 *
 * There used to be one number, and the reviewer wrote it. A number a model gives itself cannot be compared
 * to the next run, because the model, the wording and the mood all change. These four can: each is a ratio
 * over what the conversation actually did, with the counts printed beside it so anyone can check the sum.
 *
 * - Finished: how the conversation ended, printed in words and never as a number, because it is a band
 *   and a band printed as 10/10 reads like the same kind of number as the ratios beside it.
 * - Moved on: of the replies that could be judged, how many added something new.
 * - No loops: how many did not restate an earlier reply.
 * - No dead ends: how many answered what the tester had just said.
 *
 * A dimension with nothing to judge it on says so and carries no number, rather than inventing one.
 */
public final class Scores {

    /** One dimension: a name, a value out of 10 (-1 when it cannot be counted), and the count behind it. */
    public static final class One {
        public final String name;
        public final int value;
        public final String basis;

        One(String name, int value, String basis) {
            this.name = name;
            this.value = value;
            this.basis = basis == null ? "" : basis;
        }

        /** True for a dimension that is a band, not a ratio: it is printed in words and never as a number. */
        public boolean words() {
            return "Finished".equals(name);
        }

        public String line() {
            if (words()) return name + ": " + basis;
            if (value < 0) return name + ": not scored \u00b7 " + basis;
            return name + ": " + value + "/10 \u00b7 " + basis;
        }
    }

    private Scores() {
    }

    public static List<One> of(List<Engine.Turn> transcript, String endKind, int maxTurns) {
        ReportChart chart = ReportChart.of(transcript);
        List<One> out = new ArrayList<One>();
        out.add(finished(chart, endKind, maxTurns));
        int known = chart.knownOutcomes();
        if (known == 0) {
            out.add(new One("Moved on", -1, "no reply could be judged"));
            out.add(new One("No loops", -1, "no reply could be judged"));
            out.add(new One("No dead ends", -1, "no reply could be judged"));
            return out;
        }
        int saidNew = chart.countOf(ReportChart.SAID_NEW);
        int repeated = chart.countOf(ReportChart.REPEATED);
        int noAnswer = chart.countOf(ReportChart.NO_ANSWER);
        out.add(new One("Moved on", outOf(saidNew, known),
                saidNew + " of " + known + " replies added something new"));
        out.add(new One("No loops", outOf(known - repeated, known),
                repeated + (repeated == 1 ? " reply restated" : " replies restated") + " an earlier one"));
        out.add(new One("No dead ends", outOf(known - noAnswer, known),
                noAnswer + (noAnswer == 1 ? " reply left" : " replies left") + " the tester's point unanswered"));
        return out;
    }

    /** The first dimension: how the conversation ended, from Mira's own record and not from the reviewer. */
    static One finished(ReportChart chart, String endKind, int maxTurns) {
        String k = endKind == null ? "" : endKind.trim();
        int replies = chart == null ? 0 : chart.count();
        if (replies == 0) return new One("Finished", 0, "the bot never replied");
        String turns = replies + (replies == 1 ? " reply" : " replies");
        if ("closed".equals(k)) return new One("Finished", 10, "closed by the bot, after " + turns);
        if ("tester_open".equals(k)) return new One("Finished", 8, "still open when the run stopped, after " + turns);
        if ("tester".equals(k)) return new One("Finished", 8, "the bot reached its wrap-up, after " + turns);
        if ("budget".equals(k)) {
            return new One("Finished", 6, "stopped at the turn limit of " + maxTurns + ", after " + turns);
        }
        if ("manual".equals(k)) return new One("Finished", 5, "you stopped it, after " + turns);
        if ("giveup".equals(k)) return new One("Finished", 2, "Mira could not carry on, after " + turns);
        return new One("Finished", 5, "the run ended without a stated reason, after " + turns);
    }

    /** A ratio as a score out of ten, rounded to the nearest whole. */
    static int outOf(int good, int total) {
        if (total <= 0) return -1;
        int v = Math.round(10f * Math.max(0, good) / total);
        return Math.max(0, Math.min(10, v));
    }

    /**
     * The headline: did the run do the job it was asked to do.
     *
     * This is the one number that can fail while every mechanic is at ten, because it is judged against the
     * purpose and the steps rather than counted from the shape of the conversation. It is capped when the
     * review lists something to fix: a report may not print a ten next to a fix that contradicts it.
     */
    public static final class Outcome {
        public final int value;
        public final int shown;
        public final String why;
        public final String evidence;
        public final int purposeFixes;
        public final int polishFixes;
        public final boolean tagged;
        public final String cappedBy;

        Outcome(int value, String why, String evidence, int purposeFixes, int polishFixes, boolean tagged,
                String cappedBy) {
            this.value = value;
            this.why = why == null ? "" : why;
            this.evidence = evidence == null ? "" : evidence;
            this.purposeFixes = Math.max(0, purposeFixes);
            this.polishFixes = Math.max(0, polishFixes);
            this.tagged = tagged;
            this.cappedBy = cappedBy == null ? "" : cappedBy;
            // Only a fix that bears on the purpose caps the number. Polish never does: every working product
            // has some, and a cap that bites on polish would make the number meaningless in the other
            // direction.
            this.shown = value < 0 ? -1 : (this.purposeFixes > 0 ? Math.min(value, CAP_WITH_FIXES) : value);
        }

        public int fixes() {
            return purposeFixes + polishFixes;
        }

        public boolean capped() {
            return value >= 0 && shown < value;
        }

        /** True when the review listed fixes but did not say which bear on the purpose. */
        public boolean unclassified() {
            return !tagged && fixes() > 0;
        }
    }

    /** A review that lists a purpose-bearing fix cannot award the top band. */
    public static final int CAP_WITH_FIXES = 7;

    public static Outcome outcome(int value, String why, String evidence, int purposeFixes, int polishFixes,
                                  boolean tagged, String firstPurposeFix) {
        return new Outcome(value, why, evidence, purposeFixes, polishFixes, tagged, firstPurposeFix);
    }

    /**
     * The headline as it appears at the top of the report: the score, the reviewer's line, the quote, and -
     * only when a purpose-bearing fix capped the number - that fix, with no explanation around it.
     */
    public static String outcomeBlock(Outcome o) {
        StringBuilder b = new StringBuilder("## Outcome\n");
        if (o == null || o.value < 0) {
            b.append("**Outcome: not scored**\n\n");
            return b.toString();
        }
        b.append("**Outcome ").append(o.shown).append("/10**");
        if (o.why.length() > 0) b.append(" \u00b7 ").append(o.why);
        b.append('\n');
        if (o.evidence.length() > 0) b.append("Evidence: \"").append(o.evidence).append("\"\n");
        if (o.capped() && o.cappedBy.length() > 0) b.append('\n').append(o.cappedBy).append('\n');
        b.append('\n');
        return b.toString();
    }

    /** The block as it appears in the report: one line per dimension, in a fixed order. */
    public static String block(List<One> scores) {
        StringBuilder b = new StringBuilder("## Conversation mechanics\n");
        b.append("Counted from the conversation, so the next run can be compared with this one. These count how "
                + "the conversation moved, not whether it did its job - that is the outcome above.\n\n");
        for (One s : scores) {
            if (s.words()) {
                b.append("- **").append(s.name).append("** ").append(s.basis).append('\n');
            } else {
                b.append("- **").append(s.name).append("** ").append(s.line()
                        .substring(s.name.length() + 2)).append('\n');
            }
        }
        return b.toString();
    }
}
