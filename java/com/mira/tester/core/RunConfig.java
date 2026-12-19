package com.mira.tester.core;

public final class RunConfig {

    /** Chatbot mode, or one of the two general app-testing modes. */
    public String mode = "chat";                 // chat | explore | script
    /** The flow he wrote, in his own words, for script mode. */
    public String script = "";
    /** How long an explore run may go, in minutes. Continue adds another window of the same length. */
    public int exploreMinutes = 10;
    /** The most actions an explore run may take. */
    public int exploreActions = 60;
    public String purpose = "A GenAI CBT-style conversation tool for mental health support.";
    public String persona = "Priya, 28, software engineer. Anxious about a performance review, tends to "
            + "catastrophise (\"I'll be fired\"), a bit guarded at first, opens up if the bot is warm. "
            + "Writes short casual messages.";
    public String extra = "";
    /** The user's own questions for the report, one per line. Empty means the standard report. */
    public String questions = "";
    public int maxTurns = 20;
    public int settleSeconds = 4;
    public int replyTimeoutSeconds = 90;
    /** How many times Mira pokes the chatbot again after it shows an error or goes quiet. */
    public int botRetries = 5;
    /** First wait after a bot error, in seconds; doubles each retry, capped at 60 s. */
    public int botRetryWaitSeconds = 5;
    /** How many times Mira asks the AI again after an unusable answer or a network error. */
    public int aiRetries = 5;
    /** First wait after an AI failure, in seconds; doubles each retry, capped at 30 s. */
    public int aiRetryWaitSeconds = 3;
    /** How long to wait for the phone's network to come back before giving up, in seconds. */
    public int networkWaitSeconds = 600;
    /** The questions as a clean list: trimmed, blank lines dropped. */
    public java.util.List<String> questionList() {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (questions == null) return out;
        String[] lines = questions.split("\n", -1);
        for (String line : lines) {
            String q = line == null ? "" : line.trim();
            while (q.startsWith("-") || q.startsWith("*") || q.startsWith("\u2022")) q = q.substring(1).trim();
            if (q.length() > 0) out.add(q);
        }
        return out;
    }

    /** How many times Mira looks again for the message box before it stops, when the box vanishes. */
    public int inputRetries = 3;
    /** First wait after the box went missing, in seconds; doubles each retry. */
    public int inputRetryWaitSeconds = 1;
}
