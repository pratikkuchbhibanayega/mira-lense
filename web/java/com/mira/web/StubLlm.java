package com.mira.web;

import com.mira.tester.core.Llm;
import com.mira.tester.core.Msg;

import java.util.List;

/**
 * A stand-in model, used only when no model key is configured. It answers the two passes from the prompt
 * itself: it describes the elements the understanding prompt listed, and picks the first untried action the
 * planning prompt offered. It exists to prove the machinery end to end without a key. Its words are not a
 * model's judgement, and every run that uses it says so in its log and its report.
 */
public final class StubLlm implements Llm {

    public int understands = 0, choices = 0;

    public String complete(List<Msg> messages, boolean jsonMode) {
        String content = messages.get(messages.size() - 1).content;
        if (content.contains("UNDERSTAND THE SCREEN")) {
            understands++;
            return understanding(content);
        }
        choices++;
        return choice(content);
    }

    private static String understanding(String prompt) {
        StringBuilder b = new StringBuilder();
        b.append("{\"screen\":\"").append(esc(titleOf(prompt))).append("\",");
        b.append("\"purpose\":\"").append(esc(purposeOf(prompt))).append("\",");
        b.append("\"elements\":[");
        boolean first = true;
        for (String line : prompt.split("\n")) {
            String t = line.trim();
            if (!t.startsWith("[")) continue;
            int close = t.indexOf(']');
            if (close < 0) continue;
            int idx;
            try {
                idx = Integer.parseInt(t.substring(1, close).trim());
            } catch (Exception e) {
                continue;
            }
            String rest = t.substring(close + 1).trim().replace("\\", " ").replace("\"", "'");
            if (rest.length() > 90) rest = rest.substring(0, 90);
            if (!first) b.append(',');
            first = false;
            b.append("{\"index\":").append(idx).append(",\"appears\":\"looks like ").append(esc(rest))
                    .append("\",\"clickable\":").append(!rest.contains("not tappable")).append('}');
        }
        b.append("]}");
        return b.toString();
    }

    /** A stand-in purpose that says what kind of screen it is, not just how many things are on it. */
    private static String purposeOf(String prompt) {
        String all = prompt.toLowerCase(java.util.Locale.US);
        boolean field = all.contains("(can be typed into)");
        if (field && (all.contains("password") || all.contains("passcode"))) {
            return "a sign-in screen asking for a password";
        }
        if (field && (all.contains("one-time code") || all.contains("verification code")
                || all.contains("6-digit") || all.contains("otp"))) {
            return "a screen asking for a one-time code";
        }
        if (field && (all.contains("phone") || all.contains("+1 (") || all.contains("mobile number"))) {
            return "a sign-in screen asking for a phone number";
        }
        int buttons = 0, fields = 0, links = 0, words = 0;
        for (String line : prompt.split("\n")) {
            String t = line.trim();
            if (!t.startsWith("[")) continue;
            if (t.contains(" (can be typed into)")) fields++;
            else if (t.contains("button")) buttons++;
            else if (t.contains("link")) links++;
            else words++;
        }
        StringBuilder b = new StringBuilder();
        if (field) b.append("a form screen");
        else if (words > buttons + links) b.append("a page of text");
        else b.append("a page of navigation");
        b.append(" with ").append(buttons).append(" button").append(buttons == 1 ? "" : "s");
        if (fields > 0) b.append(", ").append(fields).append(" field").append(fields == 1 ? "" : "s");
        if (links > 0) b.append(", ").append(links).append(" link").append(links == 1 ? "" : "s");
        return b.toString();
    }

    private static String count(String prompt) {
        int n = 0;
        for (String line : prompt.split("\n")) if (line.trim().startsWith("[")) n++;
        return String.valueOf(n);
    }

    private static String titleOf(String prompt) {
        for (String line : prompt.split("\n")) {
            if (line.startsWith("The screen's own title: ")) {
                return line.substring("The screen's own title: ".length()).trim();
            }
        }
        return "a page";
    }

    private static String choice(String prompt) {
        String section = prompt;
        int at = prompt.indexOf("NOT tried on this screen");
        if (at > 0) section = prompt.substring(at);
        for (String line : section.split("\n")) {
            String t = line.trim();
            if (!t.startsWith("[")) continue;
            int close = t.indexOf(']');
            if (close < 0) continue;
            String num = t.substring(1, close).trim();
            try {
                Integer.parseInt(num);
            } catch (Exception e) {
                continue;
            }
            return "{\"action\":\"tap\",\"target\":" + num + ",\"text\":\"\","
                    + "\"guess\":\"it does something\",\"confidence\":\"low\","
                    + "\"note\":\"stand-in model: first untried element\"}";
        }
        return "{\"action\":\"stop\",\"target\":-1,\"text\":\"\",\"guess\":\"nothing left\","
                + "\"confidence\":\"low\",\"note\":\"stand-in model\"}";
    }

    private static String esc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}
