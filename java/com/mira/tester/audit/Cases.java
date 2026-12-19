package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A test-case sheet, read into cases.
 *
 * The sheet is one row per step. Rows that share a Case ID are one case, in the order they appear. The columns
 * are found by their heading, so the order in the file does not matter, and a file with no heading at all is
 * read as Case ID, Step, Expected, Precondition.
 *
 * The Expected cell becomes an "expect" line for the engine that already exists: a case is a list of steps with
 * the expectations the sheet asked for in between them.
 */
public final class Cases {

    public static final class Row {
        public final String step;
        public final String expected;
        public final String precondition;

        Row(String step, String expected, String precondition) {
            this.step = step == null ? "" : step.trim();
            this.expected = expected == null ? "" : expected.trim();
            this.precondition = precondition == null ? "" : precondition.trim();
        }
    }

    public static final class Case {
        public final String id;
        public final List<Row> rows = new ArrayList<Row>();

        Case(String id) {
            this.id = id;
        }

        /** The precondition written on the case, or empty. Recorded and shown; never enforced. */
        public String precondition() {
            for (Row r : rows) if (r.precondition.length() > 0) return r.precondition;
            return "";
        }

        /** The case as the scripted engine reads it: each step, then the expectation the sheet asked for. */
        public Script script() {
            List<String> lines = new ArrayList<String>();
            for (Row r : rows) {
                if (r.step.length() > 0) lines.add(r.step);
                if (r.expected.length() > 0) lines.add("expect " + r.expected);
            }
            return Script.lines(lines);
        }
    }

    private Cases() {
    }

    /**
     * Reads a sheet. Returns the cases in file order. A file with no usable Case ID column is read as one case
     * called "Case 1", because a person pasting four lines of steps should not have to add a column first.
     */
    public static List<Case> parse(String csv) {
        List<List<String>> rows = Csv.rows(csv);
        List<Case> out = new ArrayList<Case>();
        if (rows.isEmpty()) return out;
        int idCol = -1, stepCol = -1, expCol = -1, preCol = -1;
        int first = 0;
        List<String> head = rows.get(0);
        for (int i = 0; i < head.size(); i++) {
            String h = head.get(i).toLowerCase(Locale.US);
            if (idCol < 0 && (h.contains("case id") || h.equals("case") || h.equals("id") || h.contains("test id"))) idCol = i;
            else if (stepCol < 0 && (h.contains("step") || h.contains("action"))) stepCol = i;
            else if (expCol < 0 && (h.contains("expected") || h.contains("result"))) expCol = i;
            else if (preCol < 0 && h.contains("precondition")) preCol = i;
        }
        boolean hasHeader = stepCol >= 0 || idCol >= 0 || expCol >= 0;
        if (hasHeader) {
            first = 1;
        } else {
            idCol = 0;
            stepCol = 1;
            expCol = 2;
            preCol = 3;
        }
        Map<String, Case> byId = new LinkedHashMap<String, Case>();
        int anonymous = 0;
        for (int r = first; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            String id = cell(row, idCol);
            if (id.length() == 0) id = anonymous == 0 && byId.isEmpty() ? "Case 1" : "";
            if (id.length() == 0) {
                // no id on this row: it belongs to the case above it
                if (out.isEmpty()) continue;
                Case last = out.get(out.size() - 1);
                last.rows.add(new Row(cell(row, stepCol), cell(row, expCol), cell(row, preCol)));
                continue;
            }
            Case c = byId.get(id);
            if (c == null) {
                c = new Case(id);
                byId.put(id, c);
                out.add(c);
            }
            c.rows.add(new Row(cell(row, stepCol), cell(row, expCol), cell(row, preCol)));
        }
        // A case with no steps at all is not a case: drop it rather than run an empty one.
        List<Case> kept = new ArrayList<Case>();
        for (Case c : out) {
            boolean any = false;
            for (Row r : c.rows) if (r.step.length() > 0 || r.expected.length() > 0) any = true;
            if (any) kept.add(c);
        }
        return kept;
    }

    /**
     * The sheet read as one flow: every case's rows in file order, each step followed by the expectation that
     * belongs to it. This is what "Run my steps" follows when nothing was typed in the box, so a sheet he
     * imported is never counted on one screen and ignored by the run.
     */
    public static List<String> flowLines(String csv) {
        List<String> lines = new ArrayList<String>();
        for (Case k : parse(csv)) {
            for (Row r : k.rows) {
                if (r.step.length() > 0) lines.add(r.step);
                if (r.expected.length() > 0) lines.add("expect " + r.expected);
            }
        }
        return lines;
    }

    /** The same flow as a script, ready for the scripted strategy. */
    public static Script flow(String csv) {
        return Script.lines(flowLines(csv));
    }

    /**
     * Why a fetch failed, in the words the setup screen shows.
     *
     * A sheet that is not shared answers 403 to the phone exactly as a broken link does, and the screen used to
     * say nothing at all: he was left looking at "0 steps" with no reason. The reason is the whole message.
     */
    public static String whyFetchFailed(int code) {
        if (code == 401 || code == 403) {
            return "the sheet answered " + code + " - it is not shared with the link. In the sheet: Share, "
                    + "Anyone with the link, Viewer. Or use File > Download > CSV and Choose CSV.";
        }
        if (code == 404) return "the sheet answered 404 - the link is wrong, or that tab was deleted.";
        if (code / 100 == 5) return "the sheet answered " + code + " - that is Google's end, not the file. "
                + "Try again in a minute.";
        return "the sheet answered " + code + " instead of a CSV file.";
    }

    /** Why a file that did download had nothing to run in it. */
    public static String whyNoCases() {
        return "nothing in that file to run. A row needs a Case ID, a Step and an Expected result, under a "
                + "heading row that names those columns.";
    }

    /**
     * The link a person copies out of Sheets, turned into the file the app fetches.
     *
     * A published or link-shared sheet can be exported as CSV; the app never touches the Sheets API and never
     * holds a token, which is the whole point of keeping this on the device.
     */
    public static String csvUrl(String link) {
        String l = link == null ? "" : link.trim();
        if (l.length() == 0) return "";
        if (l.contains("format=csv") || l.toLowerCase(Locale.US).endsWith(".csv")) return l;
        int d = l.indexOf("/spreadsheets/d/");
        if (d < 0) return l;
        int start = d + "/spreadsheets/d/".length();
        int end = start;
        while (end < l.length() && l.charAt(end) != '/' && l.charAt(end) != '?' && l.charAt(end) != '#') end++;
        String id = l.substring(start, end);
        String gid = "";
        int g = l.indexOf("gid=");
        if (g >= 0) {
            int ge = g + 4;
            while (ge < l.length() && Character.isDigit(l.charAt(ge))) ge++;
            gid = l.substring(g + 4, ge);
        }
        return "https://docs.google.com/spreadsheets/d/" + id + "/export?format=csv"
                + (gid.length() == 0 ? "" : "&gid=" + gid);
    }

    private static String cell(List<String> row, int col) {
        if (col < 0 || col >= row.size()) return "";
        String v = row.get(col);
        return v == null ? "" : v.trim();
    }
}
