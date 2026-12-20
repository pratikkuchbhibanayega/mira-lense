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
        /** What kind of row this is: "" for an ordinary step, "manual" or "skip" for one a machine does not do. */
        public final String type;
        /** Steps to put the app in the state this row needs, in the same language as the Step column. */
        public final String setup;
        /** The row this came from in the spreadsheet, counting the header as row 1. 0 when it is unknown. */
        public int sheetRow = 0;

        Row(String step, String expected, String precondition) {
            this(step, expected, precondition, "", "");
        }

        Row(String step, String expected, String precondition, String type, String setup) {
            this.step = step == null ? "" : step.trim();
            this.expected = expected == null ? "" : expected.trim();
            this.precondition = precondition == null ? "" : precondition.trim();
            this.type = type == null ? "" : type.trim();
            this.setup = setup == null ? "" : setup.trim();
        }

        /** True for a row a person carries out: an OTP, a payment, anything a machine must not do. */
        public boolean manual() {
            String t = type.toLowerCase(Locale.US);
            return t.contains("manual") || t.equals("skip") || t.contains("by hand");
        }

        public boolean skip() {
            return type.toLowerCase(Locale.US).contains("skip");
        }
    }

    /** One row's place in the script: which line is its step, which is its check, -1 when it has none. */
    public static final class RowPlan {
        public final Row row;
        public final int stepLine;
        public final int expectLine;

        RowPlan(Row row, int stepLine, int expectLine) {
            this.row = row;
            this.stepLine = stepLine;
            this.expectLine = expectLine;
        }
    }

    public static final class Case {
        public final String id;
        public final List<Row> rows = new ArrayList<Row>();
        /** The case this one needs to have passed first, or "". */
        public String depends = "";
        /** True when this case carries on in the app state the case before it left, instead of a fresh start. */
        public boolean sameSession;

        Case(String id) {
            this.id = id;
        }

        /** The precondition written on the case, or empty. Prose unless it reads as something Mira can do. */
        public String precondition() {
            for (Row r : rows) if (r.precondition.length() > 0) return r.precondition;
            return "";
        }

        /** Preconditions written as a sentence for a person: recorded and shown, never enforced. */
        public List<String> preconditionNotes() {
            List<String> out = new ArrayList<String>();
            for (Row r : rows) {
                if (r.precondition.length() > 0 && !looksLikeAction(r.precondition) && !out.contains(r.precondition)) {
                    out.add(r.precondition);
                }
            }
            return out;
        }

        /**
         * Steps that put the app in this case's state before its own steps run: the Setup column, plus any
         * Precondition written as something Mira can do ("tap Log in", "expect the account menu").
         *
         * A precondition is only run when it reads as an action. A sentence like "the user is logged in" cannot
         * be carried out, and treating it as a step would turn every case that carries one into "not run" - which
         * is a worse answer than running the case and saying plainly that the precondition was stated, not checked.
         */
        public Script setupScript() {
            List<String> lines = new ArrayList<String>();
            for (Row r : rows) {
                for (String line : r.setup.split("\n")) {
                    if (line.trim().length() > 0) lines.add(line.trim());
                }
                if (r.precondition.length() > 0 && looksLikeAction(r.precondition)) lines.add(r.precondition);
            }
            return Script.lines(lines);
        }

        /** True when this case asks for any setup at all. */
        public boolean hasSetup() {
            for (Row r : rows) {
                if (r.setup.length() > 0) return true;
                if (r.precondition.length() > 0 && looksLikeAction(r.precondition)) return true;
            }
            return false;
        }

        /** Rows a machine does not carry out, in the order they appear. */
        public List<Row> manualRows() {
            List<Row> out = new ArrayList<Row>();
            for (Row r : rows) if (r.manual()) out.add(r);
            return out;
        }

        /**
         * Each row and the script line it occupies. A manual row occupies none: it is never attempted, and it is
         * reported as not run rather than as a failure of the app.
         */
        public List<RowPlan> plan() {
            List<RowPlan> out = new ArrayList<RowPlan>();
            int line = 0;
            for (Row r : rows) {
                if (r.manual()) {
                    out.add(new RowPlan(r, -1, -1));
                    continue;
                }
                int stepLine = r.step.length() > 0 ? line++ : -1;
                int expectLine = r.expected.length() > 0 ? line++ : -1;
                out.add(new RowPlan(r, stepLine, expectLine));
            }
            return out;
        }

        /** The case as the scripted engine reads it: each step, then the expectation the sheet asked for. */
        public Script script() {
            List<String> lines = new ArrayList<String>();
            for (Row r : rows) {
                if (r.manual()) continue;              // a person's row is never attempted
                if (r.step.length() > 0) lines.add(r.step);
                if (r.expected.length() > 0) lines.add("expect " + r.expected);
            }
            return Script.lines(lines);
        }
    }

    /** Words that make a cell a thing Mira can do rather than a sentence about the world. */
    private static boolean looksLikeAction(String text) {
        String t = text == null ? "" : text.trim().toLowerCase(Locale.US);
        if (t.length() == 0) return false;
        for (String verb : new String[]{"tap ", "type ", "enter ", "expect ", "open ", "scroll ", "press ",
                "choose ", "select ", "go ", "close ", "wait ", "swipe ", "check ", "verify "}) {
            if (t.startsWith(verb)) return true;
        }
        return false;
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
        int idCol = -1, stepCol = -1, expCol = -1, preCol = -1, typeCol = -1, setupCol = -1, depCol = -1,
                sessionCol = -1;
        int first = 0;
        List<String> head = rows.get(0);
        for (int i = 0; i < head.size(); i++) {
            String h = head.get(i).toLowerCase(Locale.US);
            if (idCol < 0 && (h.contains("case id") || h.equals("case") || h.equals("id") || h.contains("test id"))) idCol = i;
            else if (stepCol < 0 && (h.contains("step") || h.contains("action"))) stepCol = i;
            else if (expCol < 0 && (h.contains("expected") || h.contains("result"))) expCol = i;
            else if (preCol < 0 && h.contains("precondition")) preCol = i;
            else if (typeCol < 0 && (h.equals("type") || h.contains("row type") || h.equals("kind"))) typeCol = i;
            else if (setupCol < 0 && (h.contains("setup") || h.contains("before"))) setupCol = i;
            else if (depCol < 0 && (h.contains("depend") || h.equals("after") || h.contains("needs case"))) depCol = i;
            else if (sessionCol < 0 && h.contains("session")) sessionCol = i;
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
                Row added = new Row(cell(row, stepCol), cell(row, expCol), cell(row, preCol),
                        cell(row, typeCol), cell(row, setupCol));
                added.sheetRow = r + 1;
                last.rows.add(added);
                if (last.depends.length() == 0) last.depends = cell(row, depCol);
                if (!last.sameSession) last.sameSession = yes(cell(row, sessionCol));
                continue;
            }
            Case c = byId.get(id);
            if (c == null) {
                c = new Case(id);
                byId.put(id, c);
                out.add(c);
            }
            Row own = new Row(cell(row, stepCol), cell(row, expCol), cell(row, preCol),
                    cell(row, typeCol), cell(row, setupCol));
            own.sheetRow = r + 1;
            c.rows.add(own);
            if (c.depends.length() == 0) c.depends = cell(row, depCol);
            if (!c.sameSession) c.sameSession = yes(cell(row, sessionCol));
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
                if (r.manual()) continue;          // a person's row is never part of a flow Mira follows
                if (r.step.length() > 0) lines.add(r.step);
                if (r.expected.length() > 0) lines.add("expect " + r.expected);
            }
        }
        return lines;
    }

    /**
     * Where each case sits in the flow, so a clean run's report can say which packs passed.
     *
     * His sheet is one case per pack, and a report that only numbers 35 steps makes him count them himself to
     * find out whether the pack he cares about passed.
     */
    public static final class Band {
        public final String id;
        /** The first line of this case in flowLines order, and how many lines it owns. */
        public final int from;
        public final int count;
        /** The case's first step, which is the pack's own name in his sheet. */
        public final String name;

        Band(String id, int from, int count, String name) {
            this.id = id;
            this.from = from;
            this.count = count;
            this.name = name;
        }
    }

    /**
     * The spreadsheet row each line of the flow belongs to, in flowLines order.
     *
     * A sheet log writes back against the row a result came from, so the number has to travel with the line the
     * run marks. 0 means the row is unknown, and that line is never written back.
     */
    public static List<Integer> sheetRows(String csv) {
        List<Integer> out = new ArrayList<Integer>();
        for (Case k : parse(csv)) {
            for (Row r : k.rows) {
                if (r.manual()) continue;
                if (r.step.length() > 0) out.add(r.sheetRow);
                if (r.expected.length() > 0) out.add(r.sheetRow);
            }
        }
        return out;
    }

    public static List<Band> bands(String csv) {
        List<Band> out = new ArrayList<Band>();
        int at = 0;
        for (Case k : parse(csv)) {
            int n = 0;
            String first = "";
            for (Row r : k.rows) {
                if (r.manual()) continue;
                if (r.step.length() > 0) {
                    if (first.length() == 0) first = r.step;
                    n++;
                }
                if (r.expected.length() > 0) n++;
            }
            if (n == 0) continue;
            out.add(new Band(k.id, at, n, first));
            at += n;
        }
        return out;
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

    /** A session cell that means "carry on in the same app state". */
    private static boolean yes(String s) {
        String t = s == null ? "" : s.trim().toLowerCase(Locale.US);
        return t.equals("yes") || t.equals("y") || t.equals("true") || t.equals("same") || t.equals("1")
                || t.contains("same session") || t.contains("continue");
    }

    private static String cell(List<String> row, int col) {
        if (col < 0 || col >= row.size()) return "";
        String v = row.get(col);
        return v == null ? "" : v.trim();
    }
}
