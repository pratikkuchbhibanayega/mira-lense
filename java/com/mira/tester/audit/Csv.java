package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.List;

/**
 * A small CSV reader for test-case sheets.
 *
 * Handles what a sheet export actually contains: quoted fields, commas and newlines inside quotes, doubled
 * quotes for a literal quote, CRLF, and a UTF-8 byte-order mark at the start. No dependencies, because the app
 * ships no libraries and a test-case file is not worth a parser library.
 */
public final class Csv {

    private Csv() {
    }

    /** Every row, each row a list of cells. Blank rows are dropped. */
    public static List<List<String>> rows(String text) {
        List<List<String>> out = new ArrayList<List<String>>();
        if (text == null) return out;
        String t = text;
        if (t.length() > 0 && t.charAt(0) == '\ufeff') t = t.substring(1);
        List<String> row = new ArrayList<String>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < t.length() && t.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    cell.append(c);
                }
                continue;
            }
            if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(cell.toString().trim());
                cell.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < t.length() && t.charAt(i + 1) == '\n') i++;
                row.add(cell.toString().trim());
                cell.setLength(0);
                if (!empty(row)) out.add(row);
                row = new ArrayList<String>();
            } else {
                cell.append(c);
            }
        }
        row.add(cell.toString().trim());
        if (!empty(row)) out.add(row);
        return out;
    }

    private static boolean empty(List<String> row) {
        for (String c : row) if (c != null && c.length() > 0) return false;
        return true;
    }
}
