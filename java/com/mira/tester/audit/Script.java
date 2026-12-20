package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.List;

/**
 * A script in plain words, turned into steps.
 *
 * He writes one step per line and Mira walks those steps. The words are kept exactly as he wrote them, because
 * the report quotes the step that broke back to him in his own language, and because a control can be called
 * anything - commas included.
 */
public final class Script {

    public final List<String> steps;

    private Script(List<String> steps) {
        this.steps = steps;
    }

    public static Script parse(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null) return new Script(out);
        String t = text.replace("\r", "\n");
        String[] rough = t.split("\n");
        for (String line : rough) {
            for (String piece : splitLine(line)) {
                String s = clean(piece);
                if (s.length() > 0) out.add(s);
                if (out.size() >= 200) return new Script(out);
            }
        }
        return new Script(out);
    }

    /**
     * A script from lines that are already one step each: a sheet cell is one step, so its commas must never be
     * read as step separators. "open search, then type shoes" is one row, and stays one step.
     */
    public static Script lines(List<String> raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null) return new Script(out);
        for (String line : raw) {
            String s = clean(line);
            if (s.length() > 0) out.add(s);
            if (out.size() >= 400) break;
        }
        return new Script(out);
    }

    /**
     * One line is one step, or several when he separates them with a semicolon.
     *
     * Nothing else splits a step. His sheet has a row "tap Think, Act, Feel Better" - the pack on his screen is
     * called that - and splitting it on the commas ran three steps instead of one: the tap went to "Act", and
     * "Feel Better" tapped the page's own title three times and failed the case. A control's name is whatever he
     * wrote, so a comma, an "and", a "then" or an arrow inside a step is part of the target, not a separator.
     */
    private static String[] splitLine(String line) {
        if (line == null) return new String[0];
        return line.replace(";", "\n").split("\n");
    }

    private static String clean(String s) {
        if (s == null) return "";
        String t = s.trim();
        while (t.length() > 0) {
            char c = t.charAt(0);
            if (c == '-' || c == '*' || c == '\u2022' || c == '.' || c == ')' || Character.isDigit(c)
                    || Character.isWhitespace(c)) {
                t = t.substring(1).trim();
            } else {
                break;
            }
        }
        if (t.endsWith(".") || t.endsWith(";")) t = t.substring(0, t.length() - 1).trim();
        return t;
    }

    public boolean empty() {
        return steps.isEmpty();
    }

    public int size() {
        return steps.size();
    }

    public String step(int i) {
        return i >= 0 && i < steps.size() ? steps.get(i) : "";
    }

    /** The whole script on one line, for a prompt. */
    public String joined() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < steps.size(); i++) {
            if (i > 0) b.append(" \u2192 ");
            b.append(i + 1).append(") ").append(steps.get(i));
        }
        return b.toString();
    }
}
