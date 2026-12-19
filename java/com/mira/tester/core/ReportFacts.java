package com.mira.tester.core;

import java.util.List;

/**
 * What actually happened in a run, counted from the transcript rather than judged by a model:
 * messages sent, replies read, reliability events and how the conversation ended.
 *
 * The reliability score is computed here, in code, so the number in a report has a stated basis
 * instead of being a model's impression. The quality score stays a judgement, but the reviewer has
 * to place it in a band and give its evidence (see {@link Report}).
 */
public final class ReportFacts {

    public int typed;
    public int tapped;
    public int botReplies;
    public int botErrors;
    public int botRecoveries;
    public int aiErrors;
    public int networkWaits;
    public int inputRetries;
    public String endReason = "";
    public int maxTurns;
    /** Seconds, when a recovery note carries a duration; -1 when nothing was recovered. */
    public int slowestRecoverySeconds = -1;

    public static ReportFacts of(List<Engine.Turn> transcript, String endReason, int maxTurns) {
        ReportFacts f = new ReportFacts();
        f.endReason = endReason == null ? "" : endReason;
        f.maxTurns = maxTurns;
        if (transcript == null) return f;
        for (Engine.Turn t : transcript) {
            if (t == null || t.text == null) continue;
            String text = t.text;
            if ("user".equals(t.who)) {
                if (text.startsWith("[tapped option]")) f.tapped++;
                else f.typed++;
            } else if ("bot".equals(t.who)) {
                f.botReplies++;
            } else if ("note".equals(t.who)) {
                if (text.contains("[bot error")) f.botErrors++;
                if (text.contains("[bot recovered")) {
                    f.botRecoveries++;
                    int s = secondsIn(text);
                    if (s > f.slowestRecoverySeconds) f.slowestRecoverySeconds = s;
                }
                if (text.contains("[ai error")) f.aiErrors++;
                if (text.contains("[network")) f.networkWaits++;
                if (text.contains("[input box")) f.inputRetries++;
            }
        }
        return f;
    }

    /** The first "<n> s" in a note, e.g. "it answered after 1 retry in 31 s". */
    static int secondsIn(String text) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*s\\b").matcher(text);
            int best = -1;
            while (m.find()) {
                int v = Integer.parseInt(m.group(1));
                if (v > best) best = v;
            }
            return best;
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Every reliability event the run recorded, added up. A message box Mira could not find is not one: that
     * is Mira misreading a screen, and an app that replaces its input with buttons is not failing.
     */
    public int events() {
        return botErrors + aiErrors + networkWaits;
    }

    public boolean endedByItself() {
        String r = endReason.toLowerCase(java.util.Locale.US);
        return !(r.contains("aborted") || r.contains("stopped") || r.contains("kept failing")
                || r.contains("watchdog") || r.contains("could not") || r.contains("can't"));
    }

    /**
     * Reliability out of 10, computed from the run: starts at 10 and loses points for each recorded
     * event, for a conversation that never got a reply, and for a run that had to be cut short.
     * The arithmetic is deliberately plain so anyone can check it against the transcript.
     */
    public int reliabilityScore() {
        double score = 10.0;
        score -= 1.5 * botErrors;
        score -= 1.0 * aiErrors;
        score -= 1.0 * networkWaits;
        if (botReplies == 0) score -= 4.0;
        if (!endedByItself()) score -= 2.0;
        if (score < 0) score = 0;
        return (int) Math.round(score);
    }

    /** One line saying why the reliability score is what it is. */
    public String reliabilityWhy() {
        if (events() == 0 && endedByItself()) {
            return "no errors, no retries, the conversation ran to its end";
        }
        StringBuilder b = new StringBuilder();
        if (botErrors > 0) b.append(botErrors).append(" chatbot error").append(botErrors == 1 ? "" : "s");
        if (aiErrors > 0) b.append(b.length() == 0 ? "" : ", ").append(aiErrors).append(" reviewer AI error")
                .append(aiErrors == 1 ? "" : "s");
        if (networkWaits > 0) b.append(b.length() == 0 ? "" : ", ").append(networkWaits)
                .append(" network wait").append(networkWaits == 1 ? "" : "s");
        if (botReplies == 0) b.append(b.length() == 0 ? "" : ", ").append("the bot never replied");
        if (!endedByItself()) b.append(b.length() == 0 ? "" : ", ").append("the run was cut short");
        return b.toString();
    }

    /** The run facts as report bullets: real numbers, written by Mira, not by the reviewer. */
    public String block() {
        StringBuilder b = new StringBuilder();
        b.append("- Messages sent: ").append(typed).append(" typed");
        if (tapped > 0) b.append(", ").append(tapped).append(" quick-reply tapped");
        b.append("\n- Replies read: ").append(botReplies);
        b.append("\n- Reliability events: ").append(events());
        if (events() > 0) b.append(" (").append(reliabilityWhy()).append(")");
        if (slowestRecoverySeconds >= 0) {
            b.append("\n- Slowest recovery: ").append(slowestRecoverySeconds).append(" s");
        }
        b.append("\n- How it ended: ").append(endReason.length() == 0 ? "unknown" : endReason);
        return b.toString();
    }

    /** The facts the reviewer is given, so its prose matches the numbers. */
    public String forPrompt() {
        return "Measured by Mira from this run (do not restate these numbers as your own judgement): "
                + "messages sent " + typed + " typed/" + tapped + " tapped, replies read " + botReplies
                + ", reliability events " + events() + ", reliability score " + reliabilityScore()
                + "/10 because " + reliabilityWhy() + ". How it ended: " + endReason;
    }
}
