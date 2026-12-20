package com.mira.tester.map;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Writes a sheet run back into his spreadsheet, one dated column per run.
 *
 * The app's job is only to post: his Apps Script on the spreadsheet does the writing and the colouring. One
 * post per run, and it can never break a run - a missing URL, a dead script or a slow answer is one line in the
 * log and nothing else. The report and the PDF are made either way.
 *
 * The contract, as he wrote it:
 * <pre>
 * POST {"token":..., "run_id":..., "sheet":..., "label":..., "summary":...,
 *       "results":[{"row":2,"state":"pass"}, ...]}
 * answer {"ok":true,"column":"F","pass":..,"fail":..,"skip":..} or {"ok":false,"error":"..."}
 * </pre>
 */
public final class SheetLog {

    private SheetLog() {
    }

    /** How the post actually happens, so a test can speak the same contract without a network. */
    public interface Poster {
        /** The answer body, or null when there was none. Throws when the post could not be made at all. */
        String post(String url, String body, int timeoutMs) throws Exception;
    }

    /** One spreadsheet row and what the run did with it. */
    public static final class Entry {
        public final int row;
        public final String state;      // pass | fail | skip

        public Entry(int row, String state) {
            this.row = row;
            this.state = state;
        }
    }

    /**
     * What each row did.
     *
     * A row that failed is fail; a row that ran cleanly is pass; everything else - never reached, skipped by its
     * own Type, cut off by the time budget - is skip. A row with both a step and a check is one row: it fails if
     * either of them did.
     */
    public static List<Entry> states(List<Integer> rows, List<Boolean> done,
                                     java.util.Set<Integer> failedLines, int lines) {
        Map<Integer, String> byRow = new LinkedHashMap<Integer, String>();
        for (int i = 0; i < lines; i++) {
            int row = rows != null && i < rows.size() ? rows.get(i) : 0;
            if (row <= 0) continue;
            boolean passed = done != null && i < done.size() && Boolean.TRUE.equals(done.get(i));
            boolean failed = failedLines != null && failedLines.contains(i);
            String state = failed ? "fail" : passed ? "pass" : "skip";
            String had = byRow.get(row);
            if (had == null || rank(state) > rank(had)) byRow.put(row, state);
        }
        List<Entry> out = new ArrayList<Entry>();
        for (Map.Entry<Integer, String> e : byRow.entrySet()) {
            out.add(new Entry(e.getKey(), e.getValue()));
        }
        return out;
    }

    private static int rank(String state) {
        if ("fail".equals(state)) return 3;
        if ("pass".equals(state)) return 2;
        return 1;
    }

    /** The body his script reads. Built by hand: the app ships no JSON library, and this shape is fixed. */
    public static String body(String token, String runId, String sheet, String label, String summary,
                              List<Entry> results) {
        StringBuilder b = new StringBuilder();
        b.append('{');
        field(b, "token", token).append(',');
        field(b, "run_id", runId).append(',');
        field(b, "sheet", sheet).append(',');
        field(b, "label", label).append(',');
        field(b, "summary", summary).append(',');
        b.append("\"results\":[");
        for (int i = 0; i < results.size(); i++) {
            if (i > 0) b.append(',');
            b.append("{\"row\":").append(results.get(i).row)
                    .append(",\"state\":").append(quote(results.get(i).state)).append('}');
        }
        b.append("]}");
        return b.toString();
    }

    private static StringBuilder field(StringBuilder b, String name, String value) {
        return b.append(quote(name)).append(':').append(quote(value));
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        String t = s == null ? "" : s;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else if (c == '\t') b.append("\\t");
            else if (c < 0x20) b.append(' ');
            else b.append(c);
        }
        return b.append('"').toString();
    }

    /** True when this run has already been written back, so one run never writes its column twice. */
    public static boolean alreadyWritten(String lastRunId, String runId) {
        return lastRunId != null && runId != null && lastRunId.length() > 0 && lastRunId.equals(runId);
    }

    /**
     * Posts once and answers the one line the log carries.
     *
     * Never throws: a sheet log is a convenience beside the report, and a run that tested his app is worth
     * keeping even when his spreadsheet is unreachable.
     */
    public static String send(String url, String token, String runId, String sheet, String label, String summary,
                              List<Entry> results, Poster poster, int timeoutMs) {
        if (url == null || url.trim().length() == 0) return "sheet log: not sent - no sheet log URL is set";
        if (runId == null || runId.length() == 0) return "sheet log: not sent - this run has no id";
        if (results == null || results.isEmpty()) return "sheet log: not sent - no sheet rows to write";
        String body = body(token, runId, sheet, label, summary, results);
        String answer;
        try {
            answer = poster == null ? null : poster.post(url.trim(), body, timeoutMs);
        } catch (Exception e) {
            return "sheet log: not sent - " + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
        if (answer == null || answer.trim().length() == 0) return "sheet log: not sent - no answer from the script";
        Boolean ok = bool(answer, "ok");
        if (ok != null && !ok) {
            String why = text(answer, "error");
            return "sheet log: " + (why.length() == 0 ? "the script answered ok:false" : why);
        }
        if (ok == null) return "sheet log: not sent - the answer was not the script's";
        String column = text(answer, "column");
        return "sheet log: wrote column " + (column.length() == 0 ? "?" : column)
                + ", " + number(answer, "pass") + " pass, " + number(answer, "fail") + " fail, "
                + number(answer, "skip") + " skip";
    }

    /** A value from a small flat JSON object, without a parser: the answer is one line and its shape is fixed. */
    static String text(String json, String key) {
        String at = "\"" + key + "\"";
        int i = json.indexOf(at);
        if (i < 0) return "";
        int colon = json.indexOf(':', i + at.length());
        if (colon < 0) return "";
        int j = colon + 1;
        while (j < json.length() && Character.isWhitespace(json.charAt(j))) j++;
        if (j >= json.length()) return "";
        if (json.charAt(j) == '"') {
            StringBuilder b = new StringBuilder();
            for (int k = j + 1; k < json.length(); k++) {
                char c = json.charAt(k);
                if (c == '\\' && k + 1 < json.length()) {
                    b.append(json.charAt(++k));
                    continue;
                }
                if (c == '"') break;
                b.append(c);
            }
            return b.toString();
        }
        int end = j;
        while (end < json.length() && ",}\n\r ".indexOf(json.charAt(end)) < 0) end++;
        return json.substring(j, end).trim();
    }

    static Boolean bool(String json, String key) {
        String v = text(json, key).toLowerCase(Locale.US);
        if ("true".equals(v)) return Boolean.TRUE;
        if ("false".equals(v)) return Boolean.FALSE;
        return null;
    }

    static int number(String json, String key) {
        String v = text(json, key);
        try {
            return Integer.parseInt(v.trim());
        } catch (Exception e) {
            return 0;
        }
    }
}
