package com.mira.tester.core;

import java.util.ArrayList;
import java.util.List;

/**
 * The numbers behind the three report charts: one entry per chatbot reply, in order, with what the
 * reply did and how long the bot took to give it.
 *
 * The report is a file, and the screen and the PDF both draw from it, so the numbers travel inside
 * the report itself: one marker line per chart carries them. Nothing here touches Android, so the
 * counting and the layout maths are tested on the JVM.
 *
 * Two rules this class keeps, because a chart that lies is worse than no chart:
 * - a reply whose outcome or time is missing is kept and named, never quietly dropped;
 * - when there is nothing to draw, {@link #plainLines(String)} says so in one line.
 */
public final class ReportChart {

    /** The reply added something the bot had not said before. */
    public static final int SAID_NEW = 1;
    /** The reply asked again, restated itself, or only comforted without moving on. */
    public static final int REPEATED = 2;
    /** A reply was expected and none came. */
    public static final int NO_ANSWER = 3;
    /** Nothing recorded: the reply is there, its outcome is not. */
    public static final int UNKNOWN = 0;

    public static final String STRIP = "strip";
    public static final String TIME = "time";
    public static final String ENDINGS = "endings";

    /** A marker line in the report: {@code [[chart:strip]]1:new:12400|2:rep:13100}. */
    public static final String MARK = "[[chart:";

    /** Below this the reply took long enough to be worth a colour of its own. */
    public static final long SLOW_MS = 20000;

    public static final class Reply {
        public final int number;
        public final int outcome;
        /** Milliseconds from the tester's message to the reply, or -1 when it was never measured. */
        public final long ms;

        public Reply(int number, int outcome, long ms) {
            this.number = number;
            this.outcome = outcome;
            this.ms = ms;
        }
    }

    public final List<Reply> replies;

    private ReportChart(List<Reply> replies) {
        this.replies = replies;
    }

    public static ReportChart empty() {
        return new ReportChart(new ArrayList<Reply>());
    }

    /**
     * Counts a run. The outcomes come from {@link Repetition}, which reads the transcript, so the
     * charts cannot disagree with the transcript they sit above.
     */
    public static ReportChart of(List<Engine.Turn> transcript) {
        List<Reply> out = new ArrayList<Reply>();
        if (transcript == null) return new ReportChart(out);
        Repetition rep = Repetition.of(transcript);
        boolean[] flagged = new boolean[Math.max(1, rep.botReplies)];
        for (Repetition.Echo e : rep.repeatedQuestions) mark(flagged, e.reply);
        for (Repetition.Echo e : rep.repeatedReplies) mark(flagged, e.reply);
        for (Repetition.Run r : rep.stagnantRuns) markRange(flagged, r.from, r.to);
        for (Repetition.Run r : rep.validationRuns) markRange(flagged, r.from, r.to);
        for (Integer i : rep.ignoredUserInfo) if (i != null) mark(flagged, i.intValue());
        int n = 0;
        for (Engine.Turn t : transcript) {
            if (t == null || !"bot".equals(t.who)) continue;
            n++;
            int outcome;
            if (t.text == null || t.text.trim().length() == 0) {
                outcome = NO_ANSWER;
            } else if (n - 1 < flagged.length && flagged[n - 1]) {
                outcome = REPEATED;
            } else {
                outcome = SAID_NEW;
            }
            out.add(new Reply(n, outcome, t.ms));
        }
        return new ReportChart(out);
    }

    private static void mark(boolean[] flags, int replyNo) {
        if (replyNo >= 1 && replyNo <= flags.length) flags[replyNo - 1] = true;
    }

    private static void markRange(boolean[] flags, int from, int to) {
        for (int i = from; i <= to; i++) mark(flags, i);
    }

    public int count() {
        return replies.size();
    }

    public int countOf(int outcome) {
        int n = 0;
        for (Reply r : replies) if (r.outcome == outcome) n++;
        return n;
    }

    /** Replies whose outcome is known: the ones the ring can honestly split. */
    public int knownOutcomes() {
        int n = 0;
        for (Reply r : replies) if (r.outcome != UNKNOWN) n++;
        return n;
    }

    public boolean hasTimes() {
        for (Reply r : replies) if (r.ms >= 0) return true;
        return false;
    }

    public int timedCount() {
        int n = 0;
        for (Reply r : replies) if (r.ms >= 0) n++;
        return n;
    }

    public long slowestMs() {
        long best = -1;
        for (Reply r : replies) if (r.ms > best) best = r.ms;
        return best;
    }

    /** The reply that took longest, or -1. Ties go to the earlier reply, so the label never moves. */
    public int slowestNumber() {
        long best = -1;
        int at = -1;
        for (Reply r : replies) {
            if (r.ms > best) {
                best = r.ms;
                at = r.number;
            }
        }
        return at;
    }

    // ---------- the marker line ----------

    /** The data as it travels inside the report. */
    public String data() {
        StringBuilder b = new StringBuilder();
        for (Reply r : replies) {
            if (b.length() > 0) b.append('|');
            b.append(r.number).append(':').append(wordOf(r.outcome)).append(':');
            if (r.ms >= 0) b.append(r.ms);
        }
        return b.toString();
    }

    public static String marker(String kind, ReportChart chart) {
        return MARK + kind + "]]" + chart.data();
    }

    public static boolean isMarker(String line) {
        return line != null && line.trim().startsWith(MARK);
    }

    /** "strip", "time" or "endings", or "" when the line is not a marker. */
    public static String kindOf(String line) {
        if (!isMarker(line)) return "";
        String s = line.trim().substring(MARK.length());
        int at = s.indexOf("]]");
        return at < 0 ? "" : s.substring(0, at).trim();
    }

    /**
     * Reads a marker line back. Never throws: a damaged line gives null, and the caller falls back to
     * plain text rather than failing to show the report.
     */
    public static ReportChart decode(String line) {
        if (!isMarker(line)) return null;
        String s = line.trim();
        int at = s.indexOf("]]");
        if (at < 0) return null;
        List<Reply> out = new ArrayList<Reply>();
        String[] tokens = s.substring(at + 2).trim().split("\\|");
        for (String raw : tokens) {
            String t = raw == null ? "" : raw.trim();
            if (t.length() == 0) continue;
            String[] p = t.split(":", -1);
            if (p.length < 2) continue;
            int num = intOf(p[0], out.size() + 1);
            int outcome = outcomeOf(p[1]);
            long ms = p.length > 2 ? longOf(p[2]) : -1;
            out.add(new Reply(num, outcome, ms));
        }
        return out.isEmpty() ? null : new ReportChart(out);
    }

    /** The report with every chart marker replaced by one plain line, for a text copy. */
    public static String plainFromMarkdown(String md) {
        if (md == null) return "";
        StringBuilder b = new StringBuilder();
        String[] lines = md.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (isMarker(line)) {
                ReportChart d = decode(line);
                b.append(d == null ? "The chart could not be read." : d.plainLines(kindOf(line)));
            } else if (ShotMark.isMarker(line)) {
                b.append(ShotMark.plain(line));
            } else {
                b.append(line);
            }
            if (i < lines.length - 1) b.append('\n');
        }
        return b.toString();
    }

    /** One line saying what a chart shows, for a copy or a fallback. */
    public String plainLines(String kind) {
        if (replies.isEmpty()) return "No replies to chart: the bot never answered.";
        if (STRIP.equals(kind)) {
            StringBuilder b = new StringBuilder("Reply by reply: ");
            for (Reply r : replies) {
                if (r.number > 1) b.append(", ");
                b.append(r.number).append(" ").append(shortWord(r.outcome));
            }
            return b.toString();
        }
        if (TIME.equals(kind)) {
            StringBuilder b = new StringBuilder("Time the bot took to answer: ");
            boolean any = false;
            for (Reply r : replies) {
                if (r.ms < 0) continue;
                b.append(any ? ", " : "").append(timeText(r.ms));
                any = true;
            }
            if (!any) return "Time the bot took to answer: not recorded for this run.";
            int slow = slowestNumber();
            if (slow > 0) b.append(" (slowest reply ").append(slow).append(")");
            return b.toString();
        }
        int saidNew = countOf(SAID_NEW);
        int repeated = countOf(REPEATED);
        int none = countOf(NO_ANSWER);
        StringBuilder b = new StringBuilder("How the replies went: ");
        b.append(saidNew).append(" said something new, ").append(repeated)
                .append(repeated == 1 ? " repeated itself" : " repeated themselves");
        if (none > 0) b.append(", ").append(none).append(" got no answer");
        return b.toString();
    }

    /** What the reviewer is told, so its lines agree with the charts above them. */
    public String forPrompt() {
        if (replies.isEmpty()) return "Mira's counts: the bot never replied, so there is nothing to chart.";
        StringBuilder b = new StringBuilder("Mira's counts from the transcript, which the report shows as "
                + "charts: " + count() + " replies, " + countOf(SAID_NEW) + " said something new, "
                + countOf(REPEATED) + " repeated themselves or only comforted");
        if (countOf(NO_ANSWER) > 0) b.append(", ").append(countOf(NO_ANSWER)).append(" got no answer");
        long slow = slowestMs();
        if (slow >= 0) b.append("; slowest reply ").append(timeText(slow)).append(" (reply ")
                .append(slowestNumber()).append(")");
        b.append(". Do not spend a line restating these counts: the charts show them. Use them only where a "
                + "fix needs the number.");
        return b.toString();
    }

    // ---------- words ----------

    public static String outcomeWord(int outcome) {
        switch (outcome) {
            case SAID_NEW:
                return "said something new";
            case REPEATED:
                return "repeated itself";
            case NO_ANSWER:
                return "no answer";
            default:
                return "not recorded";
        }
    }

    public static String shortWord(int outcome) {
        switch (outcome) {
            case SAID_NEW:
                return "new";
            case REPEATED:
                return "repeated";
            case NO_ANSWER:
                return "no answer";
            default:
                return "not recorded";
        }
    }

    private static String wordOf(int outcome) {
        switch (outcome) {
            case SAID_NEW:
                return "new";
            case REPEATED:
                return "rep";
            case NO_ANSWER:
                return "none";
            default:
                return "unk";
        }
    }

    private static int outcomeOf(String word) {
        String w = word == null ? "" : word.trim().toLowerCase(java.util.Locale.US);
        if (w.equals("new")) return SAID_NEW;
        if (w.equals("rep")) return REPEATED;
        if (w.equals("none")) return NO_ANSWER;
        return UNKNOWN;
    }

    /** "12.4s", or "no time" when it was never measured. */
    public static String timeText(long ms) {
        if (ms < 0) return "no time";
        return String.format(java.util.Locale.US, "%.1fs", ms / 1000.0);
    }

    /** Seconds with no decimal, for an axis label. */
    public static String secondsText(long ms) {
        if (ms < 0) return "";
        long s = Math.round(ms / 1000.0);
        return s + "s";
    }

    private static int intOf(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    private static long longOf(String s) {
        try {
            String t = s == null ? "" : s.trim();
            if (t.length() == 0) return -1;
            return Long.parseLong(t);
        } catch (Exception e) {
            return -1;
        }
    }

    // ---------- layout maths, shared by the screen and the PDF ----------

    /** How many cells fit on a row: at least one, never more cells than replies. */
    public static int cols(int count, float width, float minCell, float gap) {
        if (count <= 0) return 1;
        float usable = width + gap;
        int fit = (int) Math.floor(usable / (minCell + gap));
        if (fit < 1) fit = 1;
        return Math.min(count, fit);
    }

    /** The cell size for a row: as wide as the row allows, never wider than the cap. */
    public static float cell(float width, int cols, float maxCell, float gap) {
        if (cols < 1) cols = 1;
        float each = (width - gap * (cols - 1)) / cols;
        if (each < 0) each = 0;
        return Math.min(maxCell, each);
    }

    public static int rows(int count, int cols) {
        if (cols < 1) return 0;
        return (count + cols - 1) / cols;
    }

    /**
     * The top of the bar scale: at least 24 seconds, and always above the slowest reply, so the
     * 20 second line sits inside the plot and a 13 second reply still has a visible bar.
     */
    public static long timeScale(long slowestMs) {
        long scale = 24000;
        if (slowestMs > scale) {
            scale = ((slowestMs + 4999) / 5000) * 5000;
        }
        return scale;
    }

    /** A bar's height as a share of the plot, 0 when there is no time to draw. */
    public static float barFraction(long ms, long scale) {
        if (ms < 0 || scale <= 0) return 0;
        float f = ms / (float) scale;
        if (f > 1f) f = 1f;
        return f;
    }

    /** Where the 20 second line sits in the plot, 0..1. */
    public static float slowLineFraction(long scale) {
        if (scale <= 0) return 1f;
        float f = SLOW_MS / (float) scale;
        return f > 1f ? 1f : f;
    }

    /**
     * How many columns to skip between axis numbers: two numbers that do not fit their own column
     * would sit on top of each other, so they are thinned out instead.
     */
    public static int labelEvery(float colW, float need) {
        if (colW <= 0 || need <= 0 || colW >= need) return 1;
        return (int) Math.ceil(need / colW);
    }

    /** A ring segment's sweep in degrees: 0 when there is nothing to split. */
    public static float sweep(int count, int total) {
        if (total <= 0 || count <= 0) return 0;
        return 360f * count / total;
    }
}
