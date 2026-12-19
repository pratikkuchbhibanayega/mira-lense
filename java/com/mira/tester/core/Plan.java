package com.mira.tester.core;

import java.util.List;
import java.util.Map;

/**
 * What the tester decided to do this turn: type a message, tap an option, or end the run.
 *
 * The model is asked for JSON, but a free-tier model does not always deliver it: it wraps the
 * object in prose, uses single quotes, or answers in plain lines. None of that should end a test,
 * so this parses all of those shapes and only gives up when there is nothing usable at all.
 */
public final class Plan {
    public String action = "";
    public String message = "";
    public String option = "";
    public String reason = "";
    public boolean end = false;

    public boolean usable() {
        if (end) return true;
        if (action.length() == 0) return false;
        if (!"type".equals(action) && !"click".equals(action)) return false;
        return message.trim().length() > 0 || option.trim().length() > 0;
    }

    public String toJson() {
        return "{\"action\":" + Json.quote(action)
                + ",\"message\":" + Json.quote(message)
                + ",\"option\":" + Json.quote(option)
                + ",\"end\":" + (end ? "true" : "false")
                + ",\"reason\":" + Json.quote(reason) + "}";
    }

    /** Lenient parse: JSON anywhere in the text, then key/value lines, then a plain sentence. */
    public static Plan from(String text) {
        if (text == null) return null;
        String t = text.trim();
        if (t.length() == 0) return null;

        Map<String, Object> m = parseQuiet(t);
        if (m == null) {
            String obj = firstObject(t);
            if (obj != null) m = parseQuiet(obj);
        }
        if (m == null && t.indexOf('\'') >= 0) {
            String fixed = t.replace('\'', '"');
            m = parseQuiet(fixed);
            if (m == null) {
                String obj = firstObject(fixed);
                if (obj != null) m = parseQuiet(obj);
            }
        }
        if (m != null) return fromMap(m);

        Plan p = fromLines(t);
        if (p != null) return p;

        return fromProse(t);
    }

    /** Json.parseObject throws on malformed text; a bad answer is expected here, so never throw. */
    static Map<String, Object> parseQuiet(String s) {
        try {
            return Json.parseObject(s);
        } catch (Exception e) {
            return null;
        }
    }

    private static Plan fromMap(Map<String, Object> m) {
        Plan p = new Plan();
        p.action = normalAction(Json.str(m, "action", ""));
        p.message = Json.str(m, "message", "");
        if (p.message.length() == 0) p.message = Json.str(m, "text", "");
        p.option = Json.str(m, "option", "");
        if (p.option.length() == 0) p.option = Json.str(m, "choice", "");
        p.reason = Json.str(m, "reason", "");
        p.end = Json.bool(m, "end");
        if (p.action.length() == 0 && (p.message.trim().length() > 0 || p.option.trim().length() > 0)) {
            p.action = p.option.trim().length() > 0 && p.message.trim().length() == 0 ? "click" : "type";
        }
        return p;
    }

    /** "action: type" / "message: hello" / "end: false", with or without bullets and backticks. */
    private static Plan fromLines(String t) {
        Plan p = new Plan();
        boolean any = false;
        String[] lines = t.split("\n", -1);
        for (String raw : lines) {
            String line = raw.trim();
            while (line.startsWith("-") || line.startsWith("*") || line.startsWith("#")) {
                line = line.substring(1).trim();
            }
            int c = line.indexOf(':');
            int eq = line.indexOf('=');
            if (c < 0 || (eq >= 0 && eq < c)) c = eq;
            if (c <= 0) continue;
            String key = line.substring(0, c).trim().toLowerCase().replace("`", "").replace("\"", "");
            String val = unquote(line.substring(c + 1).trim());
            if (key.equals("action")) {
                p.action = normalAction(val);
                any = true;
            } else if (key.equals("message") || key.equals("text") || key.equals("reply")) {
                p.message = val;
                any = true;
            } else if (key.equals("option") || key.equals("choice") || key.equals("tap")) {
                p.option = val;
                any = true;
            } else if (key.equals("reason")) {
                p.reason = val;
                any = true;
            } else if (key.equals("end")) {
                p.end = val.toLowerCase().startsWith("t") || val.startsWith("1");
                any = true;
            }
        }
        if (!any) return null;
        if (p.action.length() == 0 && (p.message.trim().length() > 0 || p.option.trim().length() > 0)) {
            p.action = p.option.trim().length() > 0 && p.message.trim().length() == 0 ? "click" : "type";
        }
        return p;
    }

    /** Last resort: the model just said what the tester would say. Only short, plain sentences. */
    private static Plan fromProse(String t) {
        if (t.length() == 0 || t.length() > 300) return null;
        if (t.indexOf('{') >= 0 || t.indexOf('}') >= 0) return null;
        String low = t.toLowerCase();
        if (low.startsWith("json") || low.contains("failed to generate")) return null;
        if (t.split("\n").length > 3) return null;
        Plan p = new Plan();
        p.action = "type";
        p.message = unquote(t.replace("\n", " ").trim());
        return p.usable() ? p : null;
    }

    private static String normalAction(String a) {
        String s = a == null ? "" : a.trim().toLowerCase();
        if (s.startsWith("click") || s.startsWith("tap")) return "click";
        if (s.startsWith("type") || s.startsWith("send") || s.startsWith("write")) return "type";
        return s;
    }

    private static String unquote(String v) {
        String s = v.trim();
        if (s.length() >= 2) {
            char a = s.charAt(0), b = s.charAt(s.length() - 1);
            if ((a == '"' && b == '"') || (a == '\'' && b == '\'') || (a == '`' && b == '`')) {
                s = s.substring(1, s.length() - 1).trim();
            }
        }
        return s;
    }

    /** The first balanced {...} block in the text, respecting strings and escapes. */
    static String firstObject(String t) {
        int start = t.indexOf('{');
        if (start < 0) return null;
        int depth = 0;
        boolean inStr = false;
        for (int i = start; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (inStr) {
                if (ch == '\\') i++;
                else if (ch == '"') inStr = false;
                continue;
            }
            if (ch == '"') inStr = true;
            else if (ch == '{') depth++;
            else if (ch == '}') {
                depth--;
                if (depth == 0) return t.substring(start, i + 1);
            }
        }
        return null;
    }
}
