package com.mira.tester.core;

import java.util.ArrayList;
import java.util.List;

/**
 * The report as blocks: a title, sections, bullets, rules and paragraphs, with the **bold** runs kept.
 *
 * The screen and the PDF both draw from this, so the exported document says what the screen says.
 * Parsing is deliberately lossless: every word of the markdown comes out in some block, because a
 * report that quietly loses its tail is worse than no report at all.
 */
public final class ReportDoc {

    public static final int TITLE = 0;
    public static final int HEADING = 1;
    public static final int SUBHEADING = 2;
    public static final int BULLET = 3;
    public static final int RULE = 4;
    public static final int PARA = 5;
    /** A chart marker line: the numbers behind one chart, drawn by the screen and the PDF. */
    public static final int CHART = 6;
    /** A picture marker line: one screen's screenshot, named here and drawn by the PDF. */
    public static final int SHOT = 7;

    /** A stretch of text with one weight. */
    public static final class Run {
        public final String text;
        public final boolean bold;

        Run(String text, boolean bold) {
            this.text = text;
            this.bold = bold;
        }
    }

    /** One line of the document. */
    public static final class Block {
        public final int kind;
        public final List<Run> runs;

        Block(int kind, List<Run> runs) {
            this.kind = kind;
            this.runs = runs;
        }

        public String text() {
            StringBuilder b = new StringBuilder();
            for (Run r : runs) b.append(r.text);
            return b.toString();
        }
    }

    /**
     * Above this many characters a copied report is cut by the app it is pasted into, so Mira refuses
     * the copy and points at the PDF instead of handing over half a report.
     */
    public static final int COPY_LIMIT = 60000;

    private ReportDoc() {
    }

    /** Whether the whole report still fits in a text copy. */
    public static boolean copyFits(int characters) {
        return characters <= COPY_LIMIT;
    }

    public static List<Block> parse(String md) {
        List<Block> out = new ArrayList<Block>();
        if (md == null) return out;
        String[] lines = md.split("\n", -1);
        for (String raw : lines) {
            String line = raw == null ? "" : raw;
            String t = line.trim();
            if (t.length() == 0) continue;
            if (t.equals("---")) {
                out.add(new Block(RULE, new ArrayList<Run>()));
            } else if (line.startsWith("### ")) {
                out.add(new Block(SUBHEADING, runs(line.substring(4))));
            } else if (line.startsWith("## ")) {
                out.add(new Block(HEADING, runs(line.substring(3))));
            } else if (line.startsWith("# ")) {
                out.add(new Block(TITLE, runs(line.substring(2))));
            } else if (ReportChart.isMarker(t)) {
                out.add(new Block(CHART, runs(t)));
            } else if (ShotMark.isMarker(t)) {
                out.add(new Block(SHOT, runs(t)));
            } else if (t.startsWith("- ") || t.startsWith("* ")) {
                out.add(new Block(BULLET, runs(t.substring(2))));
            } else {
                out.add(new Block(PARA, runs(t)));
            }
        }
        return out;
    }

    /** mira-report-20261210-134101.md becomes mira-report-20261210-134101.pdf. */
    public static String pdfName(String reportFile) {
        if (reportFile == null || reportFile.length() == 0) return "mira-report.pdf";
        return reportFile.endsWith(".md")
                ? reportFile.substring(0, reportFile.length() - 3) + ".pdf" : reportFile + ".pdf";
    }

    /** The run id inside a report file name, or "" when the name carries none. */
    public static String runRef(String reportFile) {
        if (reportFile == null) return "";
        String n = reportFile;
        boolean named = false;
        if (n.startsWith("mira-report-")) {
            n = n.substring("mira-report-".length());
            named = true;
        }
        if (n.endsWith(".md")) n = n.substring(0, n.length() - 3);
        return named ? n : "";
    }

    /** Splits a line on **bold** markers; the markers themselves never reach the page. */
    static List<Run> runs(String text) {
        List<Run> out = new ArrayList<Run>();
        if (text == null) return out;
        String s = text;
        boolean bold = false;
        while (true) {
            int at = s.indexOf("**");
            if (at < 0) {
                if (s.length() > 0) out.add(new Run(s, bold));
                break;
            }
            String head = s.substring(0, at);
            if (head.length() > 0) out.add(new Run(head, bold));
            s = s.substring(at + 2);
            bold = !bold;
        }
        return out;
    }
}
