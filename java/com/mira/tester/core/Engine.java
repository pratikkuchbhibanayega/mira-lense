package com.mira.tester.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The test loop. Same behaviour as the browser version, plus phase tracking and a watchdog so a
 * stall always ends with a readable reason instead of a frozen "Turn n of m".
 */
public class Engine {

    public static final class Turn {
        public final String who;   // "bot" | "user" | "note"
        public final String text;
        /** For a bot reply: ms from the tester's message to the reply, -1 when it was not measured. */
        public final long ms;

        public Turn(String who, String text) {
            this(who, text, -1);
        }

        public Turn(String who, String text, long ms) {
            this.who = who;
            this.text = text;
            this.ms = ms;
        }
    }

    public interface Listener {
        void log(String kind, String text);

        void status(String text);

        void report(String markdown);
    }

    private static final int HISTORY_KEEP = 10;      // messages kept verbatim
    private static final int HISTORY_REPLY_CHARS = 900;

    private final RunConfig cfg;
    private final ChatUi ui;
    private final Llm llm;
    private final Listener l;

    public final List<Turn> transcript = new ArrayList<Turn>();
    public final List<Msg> history = new ArrayList<Msg>();

    public volatile boolean stopFlag = false;
    public long pollMs = 600;
    public long replyTimeoutMs = 90000;
    public long settleMs = -1;
    /** Whether the phone is online; the app passes a real probe, tests leave the default. */
    public Net net = Net.ALWAYS;
    public String endReason = "";
    /** How it ended: closed | tester_open | tester | budget | giveup | manual. Logged for every run. */
    public String endKind = "";
    public int turnsDone = 0;
    public String reportMd = "";

    private volatile String phase = "idle";
    private volatile long phaseStart = System.currentTimeMillis();
    private volatile long lastProgress = System.currentTimeMillis();
    private volatile String watchdogReason = null;
    private volatile int turnNo = 0;
    private String lastTapLabel = null;
    private String lastTapScreen = null;
    private int tapStreak = 0;
    private String lastBotReply = "";
    /**
     * Test-only: how long to wait for a composer to come back, in ms. -1 uses the real budget. The JVM tests
     * have no app to wait for, so they set this once instead of paying the real timeout on every turn.
     */
    public static long composerWaitMs = -1;

    /** How many times this run has refused the plan's ending. */
    private int endRejections = 0;
    private boolean continuedRun = false;
    private int runStartTurn = 1;

    public Engine(RunConfig cfg, ChatUi ui, Llm llm, Listener l) {
        this.cfg = cfg;
        this.ui = ui;
        this.llm = llm;
        this.l = l;
    }

    // ---------- live state for the bubble ----------

    public String phase() {
        return phase;
    }

    public long phaseMs() {
        return System.currentTimeMillis() - phaseStart;
    }

    public long idleMs() {
        return System.currentTimeMillis() - lastProgress;
    }

    public float progress() {
        if (cfg.maxTurns <= 0) return 0f;
        return Math.min(1f, (float) turnsDone / (float) cfg.maxTurns);
    }

    public int turn() {
        return turnNo;
    }

    public int maxTurns() {
        return cfg.maxTurns;
    }

    /** "Turn 9 of 12 · waiting for the bot (34s)" */
    public String phaseLabel() {
        long s = phaseMs() / 1000;
        String tail = s >= 3 ? " (" + s + "s)" : "";
        if (turnNo <= 0) return "Starting" + tail;
        return "Turn " + turnNo + " of " + cfg.maxTurns + " · " + phase + tail;
    }

    /** Called by the watchdog when nothing has moved for too long. */
    public void watchdog(String reason) {
        if (watchdogReason == null) {
            watchdogReason = reason;
            Log.add("WATCHDOG: " + reason);
        }
        stopFlag = true;
    }

    private void setPhase(String p) {
        phase = p;
        phaseStart = System.currentTimeMillis();
        lastProgress = System.currentTimeMillis();
        Log.add("phase: " + p);
        if (l != null) l.status(phaseLabel());
    }

    private void touch() {
        lastProgress = System.currentTimeMillis();
        if (l != null) l.status(phaseLabel());
    }

    private long settleMs() {
        return settleMs >= 0 ? settleMs : Math.max(0, cfg.settleSeconds) * 1000L;
    }

    // ---------- the run ----------

    public String run(boolean isContinue) throws Exception {
        stopFlag = false;
        endReason = "";
        endKind = "";
        endRejections = 0;
        reportMd = "";
        watchdogReason = null;
        lastTapLabel = null;
        lastTapScreen = null;
        tapStreak = 0;
        lastBotReply = "";
        turnNo = 0;
        // Continue extends the same conversation: the budget is the turns already done plus the limit, and
        // the report is the same report, not a second one.
        continuedRun = isContinue;
        int firstTurn = 1;
        if (!isContinue) turnsDone = 0;
        else firstTurn = turnsDone + 1;
        runStartTurn = firstTurn;
        int endTurn = firstTurn + Math.max(1, cfg.maxTurns) - 1;
        Log.add(isContinue ? "=== continue ===" : "=== new test ===");
        Log.add("settings: maxTurns=" + cfg.maxTurns + " settle=" + cfg.settleSeconds + "s replyTimeout="
                + (replyTimeoutMs / 1000) + "s");

        if (!isContinue) {
            transcript.clear();
            history.clear();
            history.add(new Msg("system", personaSystem()));
        } else {
            note("note", "Resumed by you: the test continues in the same conversation.");
            log("sys", "Continuing the previous run in the same chat.");
        }

        setPhase("looking at the screen");
        List<String> lines = safeLines();
        List<String> opts = safeOptions();
        boolean hasInput = safeHasInput();
        Log.add("screen: " + lines.size() + " lines, input=" + hasInput + ", options=" + opts.size());
        Log.add("screen tail: " + tail(join(lines), 400).replace("\n", " | "));
        if (!hasInput && opts.isEmpty()) {
            Log.add("start: no input box yet, looking again for up to 6 s");
            if (safeWaitForInput(6000)) {
                lines = safeLines();
                opts = safeOptions();
                hasInput = safeHasInput();
                Log.add("start: the message box appeared (" + lines.size() + " lines, input=" + hasInput
                        + ", options=" + opts.size() + ")");
            }
        }
        if (!hasInput && opts.isEmpty()) {
            Log.add("STOP: no input box and no options on screen");
            throw new IllegalStateException("Mira can't see a message box or tappable options on this screen "
                    + "after looking for it for 6 s. Open the chat where you type, then tap Try again.");
        }

        if (!isContinue) {
            if (!lines.isEmpty()) {
                String opening = join(lines);
                transcript.add(new Turn("bot", opening));
                log("bot", "[on screen at start]\n" + tail(opening, 600));
                history.add(new Msg("user", "What is on screen at the start (the chatbot's opening and other "
                        + "visible screen text): " + tail(opening, 900) + "\n" + screenBrief(hasInput, opts)));
            } else {
                history.add(new Msg("user", "The chat just opened with no bot message. Start the conversation "
                        + "as your persona would."));
            }
        } else {
            history.add(new Msg("user", "(resumed) The screen now shows: " + tail(join(lines), 900) + "\n"
                    + screenBrief(hasInput, opts)));
        }
        if (!opts.isEmpty()) log("sys", "Options on screen: " + join(opts, " | "));

        try {
            for (int turn = firstTurn; turn <= endTurn; turn++) {
                if (stopFlag) break;
                turnNo = turn - runStartTurn + 1;
                turnsDone = turn;
                setPhase("asking the AI");

                trimHistory();
                // One bad AI answer, or a network blip, must never end a test.
                Plan plan = askAiWithRetries(turn);
                if (plan == null) {
                    if (endReason.length() == 0) {
                        endReason = "Stopped manually.";
                        note("note", endReason);
                        log("sys", endReason);
                    }
                    break;
                }
                Map<String, Object> out = Json.parseObject(plan.toJson());
                if (out == null) out = new java.util.LinkedHashMap<String, Object>();
                history.add(new Msg("assistant", plan.toJson()));
                touch();

                String action = Json.str(out, "action", "type");
                String message = Json.str(out, "message", "");
                String option = Json.str(out, "option", "");
                boolean end = Json.bool(out, "end");
                String reason = Json.str(out, "reason", "");
                Log.add("turn " + turn + " plan: action=" + action + " end=" + end + " option=\"" + option
                        + "\" reason=\"" + reason + "\"");

                List<String> options = safeOptions();
                hasInput = safeHasInput();
                if (!hasInput) {
                    // Never conclude "there is nothing to type into" from one read. The box is reported hidden
                    // for a moment while a long reply re-renders, and a read that failed is not an empty screen.
                    // Both used to be enough to tell the model "no input", and then to believe the model when it
                    // ended the run on that (v8.9, turn 4: a live conversation ended as if the tester was done).
                    // With buttons on screen the look is short: the app may have replaced the box with them on
                    // purpose, and a tap is then the way to continue.
                    hasInput = waitForComposer(turn, options.size());
                    if (hasInput) options = safeOptions();
                }

                int state = screenState(hasInput, options);
                Log.add("turn " + turn + ": screen has " + stateWords(state)
                        + (options.isEmpty() ? "" : " (" + join(options, " | ") + ")"));

                if (state != STATE_BOX) {
                    // Every turn that is not a plain text box: if a screen's buttons or box are not being picked
                    // up, the log already says what the reader saw instead of needing another round trip.
                    Log.add("controls: " + safeControlsDump());
                }

                // Nothing to type into and nothing to tap is Mira stopping, whatever the plan says. It is never
                // the tester deciding the conversation is over, so it never reaches the ending path below.
                if (!stateAnswerable(state) && closingIn(lastBotReply) == null) {
                    Log.add("turn " + turn + ": the message box did not come back and there are no options either, "
                            + "so Mira stops rather than ending the conversation for the model");
                    stopTechnical("Mira stopped: the message box never came back and there was nothing to tap, so "
                            + "Mira could not carry on. The conversation is kept: tap Continue to carry on from "
                            + "here.");
                    break;
                }

                // A click is only a click when it names something that is actually on screen, and never app
                // furniture. A label the plan invented out of the conversation text is not an option.
                String target = null;
                if ("click".equals(action)) {
                    target = ScreenModel.exactOption(options, option);
                    if (target == null) {
                        Log.add("turn " + turn + ": the plan named \"" + option + "\", which is not on screen ("
                                + (options.isEmpty() ? "no tappable options" : join(options, " | "))
                                + "), so the click is ignored");
                    } else if (ScreenModel.looksLikeChrome(target) || ScreenModel.blockedLabel(target)) {
                        Log.add("turn " + turn + ": \"" + target + "\" is on screen but is app furniture or a "
                                + "device control, not an answer, so the click is ignored");
                        target = null;
                    }
                }

                // An ending is only as good as the action it was planned with. A click that named nothing on
                // screen never happened, so end=true on that plan is void: a run does not end because an action
                // could not be carried out.
                String voidEnd = end ? actionProblem(action, option, message, target, hasInput, options) : null;
                if (voidEnd != null) {
                    voidEnd = voidEnd + ", so the action its ending was planned with could not happen";
                    Log.add("turn " + turn + ": END VOID - " + voidEnd);
                }

                // The model does not get to end a run on something the app can check and refute. If the
                // screen read says there is a message box, "there is no input" is a description of the
                // model's own failure, not of the conversation. Ask once more with the contradiction
                // spelled out, then carry the conversation forward instead of ending it.
                if (end) {
                    // An ending comes only from the chatbot's own words. When its last message was the
                    // options it put up, with no sentence in it, there is nothing to judge the conversation
                    // over: that screen is a question waiting for a tap, never an ending.
                    String objection = lastReplyOptionsOnly
                            ? "the chatbot's last message carried no words of its own - only the options it "
                              + "put on screen - so there is nothing in its message to judge the conversation over"
                            : endObjection(reason, hasInput, options, lastBotReply);
                    if (voidEnd != null) {
                        objection = objection == null ? voidEnd : objection + "; and " + voidEnd;
                    }
                    if (objection != null) {
                        Log.add("turn " + turn + ": END REJECTED - the plan ended the run for \"" + reason
                                + "\", but " + objection);
                        log("sys", "Mira did not accept that ending: " + objection);
                        note("note", "[end rejected] " + objection);
                        if (endRejections < 2) {
                            endRejections++;
                            Plan again = reaskEnd(turn, reason, objection, hasInput, options);
                            String msg2 = again == null || again.message == null ? "" : again.message.trim();
                            String reason2 = again == null || again.reason == null ? "" : again.reason;
                            boolean stillEnds = again != null && again.end;
                            boolean canAct = again == null || actionProblem(again.action, again.option,
                                    again.message, again.action != null && "click".equals(again.action)
                                            ? ScreenModel.exactOption(options, again.option) : null,
                                    hasInput, options) == null;
                            if (stillEnds && canAct && !lastReplyOptionsOnly
                                    && endObjection(reason2, hasInput, options, lastBotReply) == null) {
                                Log.add("turn " + turn + ": the re-ask gave an ending Mira accepts (\""
                                        + reason2 + "\")");
                                reason = reason2;
                                if (msg2.length() > 0) message = msg2;
                            } else {
                                end = false;
                                if (msg2.length() > 0) message = msg2;
                                Log.add("turn " + turn + ": the re-ask did not justify an ending ("
                                        + (again == null ? "no answer" : "\"" + reason2 + "\"")
                                        + (canAct ? "" : ", and its action could not happen either")
                                        + "), so the conversation carries on"
                                        + (message.length() > 0 ? " with: " + oneLine(message) : ""));
                            }
                        } else {
                            end = false;
                            Log.add("turn " + turn + ": the plan asked to end again after two refusals ("
                                    + objection + "), so the conversation carries on");
                        }
                    }
                }

                if (end) {
                    // The report says what happened, not what the plan claimed: a tap that never happened is
                    // never part of the end reason.
                    endReason = endSentence(lastBotReply, target != null);
                    endKind = closingIn(lastBotReply) != null ? "closed"
                            : (endsOnQuestion(lastBotReply) ? "tester_open" : "tester");
                    Log.add("turn " + turn + ": the tester judged the conversation over"
                            + (reason.length() > 0 ? " (\"" + reason + "\")" : "") + " -> " + endReason);
                    Log.add("END (" + endKind + "): " + endReason);
                    note("note", endReason);
                    log("sys", endReason);
                    Log.add("turn " + turn + ": with " + stateWords(state) + ", Mira ended the run as "
                            + endKind + (target != null ? " on the option \"" + target + "\"" : ""));
                    if (target != null && !hasInput) {
                        // A real chip is only the way to end when the chat has no box to type in.
                        setPhase("tapping \"" + oneLine(target) + "\"");
                        if (ui.tapOption(target)) {
                            lastActionWasTap = true;
                            triedTaps.add(target);
                            transcript.add(new Turn("user", "[tapped option] " + target));
                            log("usr", "[tapped option] " + target);
                        }
                    } else if (message.trim().length() > 0 && hasInput) {
                        setPhase("typing the last message");
                        send(message.trim());
                    }
                    break;
                }

                List<String> beforeSnapshot = safeReplyLines();
                List<String> beforeOptions = options;
                // the clock starts here, before typing or tapping, so the reply time is what the user waited
                long askedAt = System.currentTimeMillis();
                String sent;
                boolean typedInBox = false;
                if (target != null) {
                    // The plan named an option that is really on screen: honour it, whether or not there is also
                    // a text box. With both on screen the choice is the model's, which is the user's rule.
                    Log.add("turn " + turn + ": with " + stateWords(state) + ", Mira tapped \"" + target + "\"");
                    String stop = tapOption(target);
                    if (stop != null) {
                        stopTechnical("Mira stopped: " + stop);
                        break;
                    }
                    sent = target;
                } else if (hasInput) {
                    if ("click".equals(action)) {
                        Log.add("turn " + turn + ": the plan named an option Mira will not tap (\"" + option
                                + "\"), so it is typing instead");
                    }
                    String msg = message.trim();
                    if (msg.length() == 0) {
                        // The plan chose a chip while a text box was on screen. Ask again for a real message:
                        // a chip's label is never the tester's words.
                        msg = reaskForMessage(turn, options);
                    }
                    if (msg.length() == 0) {
                        stopTechnical("Mira stopped: the planner would not write a message while a text box "
                                + "was on screen, and Mira will not type a chip's label as the tester. The "
                                + "conversation is kept: tap Continue to carry on from here.");
                        break;
                    }
                    Log.add("turn " + turn + ": with " + stateWords(state) + ", Mira typed the tester's next "
                            + "message");
                    typedInBox = true;
                    setPhase("typing");
                    send(msg);
                    sent = msg;
                } else if (!options.isEmpty()) {
                    String forced = ScreenModel.forcedTap(options, message);
                    if (forced == null) {
                        stopTechnical("Mira stopped: the message box was not on screen and none of the chips "
                                + "there (" + join(options, " | ") + ") answer what the tester had to say, so it "
                                + "stopped rather than tap something it did not choose. The conversation is kept: "
                                + "tap Continue to carry on from here.");
                        break;
                    }
                    Log.add("no text box: the only chip that answers the message is \"" + forced + "\"");
                    Log.add("turn " + turn + ": with " + stateWords(state) + ", Mira tapped \"" + forced
                            + "\" because it was the only option that answers the tester");
                    String stop = tapOption(forced);
                    if (stop != null) {
                        stopTechnical("Mira stopped: " + stop);
                        break;
                    }
                    sent = forced;
                } else {
                    // every other case was handled above; this keeps the chain total rather than pretending
                    stopTechnical("Mira stopped: there was nothing on the screen to answer with. The "
                            + "conversation is kept: tap Continue to carry on from here.");
                    break;
                }


                if (lastActionWasTap) {
                    // A tap can leave the chat entirely: this app's goodbye button opens its library page. A
                    // screen with no conversation on it means the conversation is over, and Mira never taps
                    // its way around a marketing page.
                    List<String> afterTap = safeReplyLines();
                    boolean boxThere = safeHasInput() || safeHasInputLoose();
                    if (!boxThere && !sharesScreen(beforeSnapshot, afterTap)) {
                        endReason = "The chatbot ended the conversation: tapping \"" + sent
                                + "\" left the chat, and the app is on a different screen now ("
                                + oneLine(join(afterTap, " / ")).substring(0, Math.min(80,
                                        oneLine(join(afterTap, " / ")).length())) + ").";
                        endKind = "closed";
                        Log.add("turn " + turn + ": the tap left the chat - the screen shows no conversation and no "
                                + "message box, so the conversation is over");
                        Log.add("END (" + endKind + "): " + endReason);
                        note("note", endReason);
                        log("sys", endReason);
                        break;
                    }
                }
                setPhase("waiting for the bot");
                optionsAnswered = false;
                String reply = awaitBotReply(beforeSnapshot, sent, turn, typedInBox, beforeOptions);
                if (reply == null && optionsAnswered) {
                    // The bot did answer: it put its options on screen and took the composer away. That is a
                    // finished reply, and the next turn taps one of them. Never a timeout, never a resend.
                    reply = "";
                    Log.add("turn " + turn + ": the reply is the options the bot put on screen, so the turn "
                            + "counts as answered and Mira moves on to tap one");
                }
                if (reply == null) {
                    if (endReason.length() == 0) {
                        if (watchdogReason != null) {
                            stopTechnical("Watchdog stopped the run: " + watchdogReason
                                    + " (nothing moved for " + (replyTimeoutMs / 1000) + " s).");
                        } else if (stopFlag) {
                            stopManual();
                        } else {
                            stopTechnical("Mira stopped: no reply from the chatbot within "
                                    + (replyTimeoutMs / 1000) + " s after turn " + turn
                                    + " (the screen never settled). The conversation is kept: tap Continue.");
                        }
                    }
                    break;
                }
                List<String> optsAfter = safeOptions();
                String shown = reply + (optsAfter.isEmpty() ? "" : "\n[Options shown: " + join(optsAfter, " | ") + "]");
                long replyMs = System.currentTimeMillis() - askedAt;
                transcript.add(new Turn("bot", shown, replyMs));
                log("bot", shown);
                Log.add("bot reply " + reply.length() + " chars in " + replyMs + " ms: " + oneLine(reply));
                lastBotReply = reply;
                // The planner must see the screen it is choosing from, not just the reply text: that is how a
                // label inside the reply came to be treated as a tappable option.
                history.add(new Msg("user", "Chatbot replied (scraped from the screen): "
                        + tail(reply, HISTORY_REPLY_CHARS) + "\n" + screenBrief(safeHasInput(), optsAfter)));
                // A bot that ends a conversation says so and then offers one way out: a goodbye button. That
                // is the chatbot ending the conversation, whatever the plan makes of it, and it is ended here
                // before anything can tap its way off the chat and into the app's library page.
                if (goodbyeOnly(optsAfter)) {
                    String closing = closingIn(reply);
                    endReason = closing != null
                            ? "The chatbot ended the conversation: \"" + closing + "\""
                            : "The chatbot ended the conversation: it left only \"" + join(optsAfter, " | ")
                              + "\" to answer with.";
                    endKind = "closed";
                    Log.add("turn " + turn + ": the chatbot's message is its goodbye and the only thing left to "
                            + "tap is \"" + join(optsAfter, " | ") + "\", so the conversation has ended");
                    Log.add("END (" + endKind + "): " + endReason);
                    note("note", endReason);
                    log("sys", endReason);
                    if (!safeHasInput() && !safeHasInputLoose() && optsAfter.size() == 1) {
                        // Tidy the transcript with its last answer, then stop: no turn follows a goodbye.
                        try {
                            ui.tapOption(optsAfter.get(0));
                            lastActionWasTap = true;
                        } catch (Exception e) {
                            Log.add("goodbye tap failed: " + e.getMessage());
                        }
                    }
                    break;
                }
                String feedback = feedbackFlowIn(reply);
                if (feedback != null) {
                    // The bot has moved into its own wrap-up: stop here without answering it.
                    endReason = "The chatbot closed the conversation: \"" + feedback + "\"";
                    endKind = "closed";
                    Log.add("END (" + endKind + "): " + endReason);
                    Log.add("turn " + turn + ": the chatbot moved into its post-chat feedback flow, so the run "
                            + "ends here without answering it: " + oneLine(feedback));
                    note("note", endReason);
                    log("sys", endReason);
                    Log.add("STOP: " + endReason);
                    break;
                }
                if (turn == endTurn) {
                    endReason = "Reached the max turn limit (" + cfg.maxTurns
                            + "). The conversation is kept: tap Continue to carry on from here.";
                    endKind = "budget";
                    Log.add("END (" + endKind + "): " + endReason);
                }
                touch();
            }
            if (stopFlag && watchdogReason == null && endReason.length() == 0) stopManual();
        } catch (Exception e) {
            endReason = watchdogReason != null ? "Watchdog stopped the run: " + watchdogReason
                    : "Run aborted: " + e.getMessage();
            endKind = "giveup";
            log("sys", "Error: " + e.getMessage());
            Log.add("ERROR: " + e.getMessage());
            if (transcript.size() > 1) {
                try {
                    setPhase("writing the report");
                    makeReport(endReason);
                } catch (Exception ignored2) {
                    // keep the original error
                }
            }
            throw e;
        }
        if (endReason.length() > 0 && endKind.length() == 0) endKind = "tester";
        Log.add("run end: kind=" + (endKind.length() == 0 ? "none" : endKind) + " reason="
                + (endReason.length() == 0 ? "none recorded" : endReason));
        setPhase("writing the report");
        makeReport(endReason);
        setPhase("done");
        return reportMd;
    }

    /**
     * Asks the AI until it gives something usable. A network error or a bad answer pauses with
     * backoff and tries again; if the phone is offline Mira waits for the network instead of
     * spending attempts. Only a long run of failures stops the run, and the transcript is kept.
     */
    private Plan askAiWithRetries(int turn) throws Exception {
        int attempt = 0;
        long offlineSince = 0;
        while (!stopFlag) {
            if (net != null && !net.online()) {
                if (offlineSince == 0) {
                    offlineSince = System.currentTimeMillis();
                    setPhase("waiting for the network");
                    note("note", "[network " + clock() + "] no network on the phone - waiting for it to come back");
                    Log.add("no network: waiting");
                }
                if (System.currentTimeMillis() - offlineSince > Math.max(30, cfg.networkWaitSeconds) * 1000L) {
                    endReason = "The phone had no network for " + (Math.max(30, cfg.networkWaitSeconds) / 60)
                            + " minutes, so Mira stopped at turn " + turn + ". The conversation is kept: tap "
                            + "Continue or Try again once you are back online.";
                    note("note", endReason);
                    log("sys", endReason);
                    Log.add("STOP: " + endReason);
                    return null;
                }
                setPhase("waiting for the network");
                sleep(2000);
                continue;
            }
            if (offlineSince != 0) {
                note("note", "[network " + clock() + "] back online after "
                        + ((System.currentTimeMillis() - offlineSince) / 1000) + " s");
                Log.add("network back");
                offlineSince = 0;
            }
            attempt++;
            Plan p = askAi(attempt);
            if (p != null) {
                if (attempt > 1) {
                    note("note", "[ai recovered " + clock() + "] a usable answer on try " + attempt);
                    Log.add("AI recovered on try " + attempt);
                }
                return p;
            }
            if (attempt >= Math.max(1, cfg.aiRetries)) {
                endReason = "The AI sent " + attempt + " answers Mira could not use, so the run stopped at turn "
                        + turn + ". The conversation is kept: tap Continue or Try again to carry on, and if this "
                        + "repeats pick another model in AI settings.";
                note("note", endReason);
                log("sys", endReason);
                Log.add("STOP: " + endReason);
                return null;
            }
            long wait = waitMs(cfg.aiRetryWaitSeconds, attempt, 30);
            setPhase("AI error, retrying " + attempt + "/" + Math.max(1, cfg.aiRetries));
            note("note", "[ai error " + clock() + "] no usable answer from the AI - retry " + attempt + "/"
                    + Math.max(1, cfg.aiRetries) + " in " + (wait / 1000) + " s");
            Log.add("AI error, retrying " + attempt + "/" + Math.max(1, cfg.aiRetries));
            history.add(new Msg("user", "Your last answer could not be used. Answer with the exact format asked "
                    + "for and nothing else."));
            sleep(wait);
        }
        return null;
    }

    /**
     * Waits for the chatbot, and treats an app/backend error - or silence - as something to retry
     * rather than the end of the test. The turn is not counted while this runs.
     */
    /** True when the last reply wait ended because the bot offered options instead of a composer. */
    private boolean optionsAnswered;
    /** True when the chatbot's last message was only options, with no words of its own in it. */
    private boolean lastReplyOptionsOnly;
    /** True when the last thing Mira did was tap an option: a tap never leads to resending a message. */
    private boolean lastActionWasTap;
    /** The options Mira has already tapped on this screen, so a dead tap moves to the next one. */
    private final List<String> triedTaps = new ArrayList<String>();
    /** How long this reply wait may run: shorter after a tap, because a tap answers at once. */
    private long waitBudgetMs;
    /** How long a wait may sit with nothing new before Mira re-reads the screen and decides again. */
    public long recheckMs = 12000;

    /** What the screen reader can see while options are expected but none have been found yet. */
    private void logControlsSeen(int reads) {
        String dump;
        try {
            dump = ui.controlsDump();
        } catch (RuntimeException e) {
            dump = "(the reader failed: " + e.getClass().getSimpleName() + ")";
        }
        if (dump == null) dump = "";
        Log.add("waiting: no options seen yet after " + reads + " reads; controls on screen: "
                + tail(oneLine(dump), 600));
    }

    private String awaitBotReply(List<String> before, String sent, int turn, boolean typedInBox,
                                 List<String> beforeOptions) throws Exception {
        List<String> snapshot = before;
        int attempt = 0;
        long outageStart = 0;
        while (!stopFlag) {
            waitBudgetMs = lastActionWasTap ? Math.min(replyTimeoutMs, 15000) : replyTimeoutMs;
            String reply = waitForReply(snapshot, sent, typedInBox, beforeOptions);
            if (watchdogReason != null) {
                endReason = "Watchdog stopped the run: " + watchdogReason;
                note("note", endReason);
                log("sys", endReason);
                Log.add("STOP: " + endReason);
                return null;
            }
            if (stopFlag) return null;

            boolean errored = reply != null && ScreenModel.looksLikeError(splitLines(reply));
            if (reply != null && !errored) {
                if (reply.trim().length() > 0) lastReplyOptionsOnly = false;
                if (attempt > 0) {
                    note("note", "[bot recovered " + clock() + "] it answered after " + attempt + " retr"
                            + (attempt == 1 ? "y" : "ies") + " in "
                            + ((System.currentTimeMillis() - outageStart) / 1000) + " s");
                    Log.add("bot recovered after " + attempt + " retries");
                }
                return reply;
            }

            if (reply == null) {
                // Nothing new arrived, but if the screen is now answerable the bot did respond: it is waiting
                // for a tap, not failing. Retrying that would be a 30 second stall for no reason.
                List<String> opts = safeOptions();
                if (optionsChanged(beforeOptions, opts)) {
                    optionsAnswered = true;
                    lastReplyOptionsOnly = true;
                    Log.add("bot: no new reply text, but new options appeared (" + join(opts, " | ")
                            + "), so the bot answered and is waiting for a tap: not a bot error");
                    return reply;
                }
            }
            if (reply == null && lastActionWasTap) {
                // A tap that produces nothing is a bad tap, not a bot failure: the bot never received a
                // message, so there is nothing to resend. Try another option on the same screen instead.
                List<String> opts = safeOptions();
                String next = null;
                for (String o : opts) {
                    if (!triedTaps.contains(o) && !ScreenModel.blockedLabel(o)) {
                        next = o;
                        break;
                    }
                }
                if (next != null && triedTaps.size() < 4) {
                    Log.add("tap: nothing came back from \"" + triedTaps.get(triedTaps.size() - 1)
                            + "\", so Mira taps another option on the same screen instead of resending: \""
                            + next + "\"");
                    triedTaps.add(next);
                    lastActionWasTap = true;
                    try {
                        ui.tapOption(next);
                    } catch (Exception e) {
                        Log.add("tap failed: " + e.getMessage());
                    }
                    snapshot = safeLines();
                    continue;
                }
                endReason = "The tap on \"" + (triedTaps.isEmpty() ? "the option" : triedTaps.get(0))
                        + "\" produced no reply and the screen offers nothing else to tap, so Mira stopped. "
                        + "The conversation is kept: tap Continue to carry on from here.";
                endKind = "giveup";
                note("note", endReason);
                log("sys", endReason);
                Log.add("STOP: " + endReason);
                return null;
            }
            String problem = reply == null
                    ? "the bot went quiet (no new text for " + seconds(replyTimeoutMs) + ")"
                    : "the bot showed an error: " + oneLine(reply);
            if (attempt >= Math.max(0, cfg.botRetries)) {
                long total = outageStart == 0 ? 0 : (System.currentTimeMillis() - outageStart) / 1000;
                endReason = "The chatbot kept failing at turn " + turn + " (" + problem + ") through " + attempt
                        + " retries over " + total + " s, so Mira stopped. The conversation is kept: tap Continue "
                        + "or Try again once it is back.";
                endKind = "giveup";
                note("note", endReason);
                log("sys", endReason);
                Log.add("STOP: " + endReason);
                return null;
            }
            attempt++;
            if (outageStart == 0) outageStart = System.currentTimeMillis();
            long wait = waitMs(cfg.botRetryWaitSeconds, attempt, 60);
            setPhase("bot error, retrying " + attempt + "/" + Math.max(1, cfg.botRetries));
            note("note", "[bot error " + clock() + "] " + problem + " - retry " + attempt + "/"
                    + Math.max(1, cfg.botRetries) + " in " + (wait / 1000) + " s");
            Log.add("bot error (retry " + attempt + "/" + Math.max(1, cfg.botRetries) + "): " + problem);

            // Measure what arrives *after* the recovery action, so a reply that lands while we are
            // retrying is not missed.
            snapshot = safeLines();
            boolean tapped = false;
            try {
                tapped = ui.tapRetry();
            } catch (Exception e) {
                Log.add("retry tap failed: " + e);
            }
            if (tapped) {
                Log.add("tapped the chatbot's retry button");
            } else if (lastActionWasTap) {
                // The last action was a tap, so the bot was never sent a message: resending one would put a
                // duplicate into a conversation that is only waiting for a choice.
                Log.add("no retry button on screen, and the last action was a tap, so Mira does not resend "
                        + "the tester's message");
            } else {
                Log.add("no retry button on screen, resending the last message");
                try {
                    if (ui.hasInput()) ui.typeAndSend(sent);
                } catch (Exception e) {
                    Log.add("resend failed: " + e);
                }
            }
            sleep(wait);
        }
        return null;
    }

    /** True when the tappable options on screen are not the ones that were there before the message. */
    static boolean optionsChanged(List<String> before, List<String> now) {
        List<String> a = before == null ? new ArrayList<String>() : before;
        List<String> b = now == null ? new ArrayList<String>() : now;
        if (b.isEmpty()) return false;
        return !a.equals(b);
    }

    /** 5 s, 10 s, 20 s ... capped, so a slow recovery does not hammer anything. */
    private static long waitMs(int baseSeconds, int attempt, int capSeconds) {
        if (baseSeconds <= 0) return 0;                  // tests only; the settings screen never allows 0
        long base = Math.max(1, baseSeconds);
        int shift = Math.min(6, Math.max(0, attempt - 1));
        return Math.min(Math.max(1, capSeconds), base * (1L << shift)) * 1000L;
    }

    private static List<String> splitLines(String text) {
        List<String> out = new ArrayList<String>();
        if (text == null) return out;
        for (String line : text.split("\n", -1)) out.add(line);
        return out;
    }

    private static String seconds(long ms) {
        if (ms < 1000) return ms + " ms";
        return (ms / 1000) + " s";
    }

    private static String clock() {
        return new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date());
    }

    /**
     * One AI decision with fallbacks. Groq rejects a json_object reply that is not valid JSON
     * ("json_validate_failed"); that used to end the whole run. Now: ask in JSON, ask again with a
     * stricter reminder, then ask in plain lines and parse that. If the provider echoed the model's
     * rejected attempt back in failed_generation, use it when it is usable.
     */
    private Plan askAi(int attempt) {
        if (attempt <= 1) return tryPlan(history, true, "JSON");
        if (attempt == 2) {
            List<Msg> strict = new ArrayList<Msg>(history);
            strict.add(new Msg("system", "Return ONE JSON object and nothing else, with exactly these keys: "
                    + "action (\"type\" or \"click\"), message, option, end (true or false), reason. No prose, "
                    + "no markdown, no code fences."));
            return tryPlan(strict, true, "JSON, stricter");
        }
        List<Msg> plain = new ArrayList<Msg>(history);
        plain.add(new Msg("system", "Answer in exactly these four lines and nothing else:\n"
                + "action: type\nmessage: <the message to type>\nend: false\nreason: <short note>\n"
                + "Use \"action: click\" and add a line \"option: <exact label>\" when you must tap a quick reply."));
        return tryPlan(plain, false, "plain text");
    }

    private Plan tryPlan(List<Msg> messages, boolean jsonMode, String label) {
        try {
            String text = llm.complete(messages, jsonMode);
            Plan p = Plan.from(text);
            if (p != null && p.usable()) {
                Log.add("AI answer ok (" + label + ")");
                return p;
            }
            Log.add("AI answer unusable (" + label + "): " + oneLine(text));
            return null;
        } catch (LlmError e) {
            Log.add("AI http " + e.code + " (" + label + ")"
                    + (e.jsonValidateFailed() ? " json_validate_failed" : ""));
            Plan p = e.failedGenerationPlan();
            if (p != null && p.usable()) {
                Log.add("recovered the plan from the provider's rejected output (" + label + ")");
                return p;
            }
            return null;
        } catch (IllegalStateException e) {
            String m = e.getMessage() == null ? "" : e.getMessage();
            if (m.contains("API key") || m.contains("base URL")) throw e;   // bad settings: a real abort
            Log.add("AI call failed (" + label + "): " + m);
            return null;
        } catch (Exception e) {
            Log.add("AI call failed (" + label + "): " + e);
            return null;
        }
    }

    /** Keeps the request small: long chats are what pushes a free-tier model into rate limits. */
    private void trimHistory() {
        if (history.size() <= HISTORY_KEEP + 2) return;
        List<Msg> keep = new ArrayList<Msg>();
        keep.add(history.get(0));
        keep.add(new Msg("user", "[earlier turns were trimmed to keep the request small; continue the test "
                + "from the latest exchange]"));
        keep.addAll(history.subList(history.size() - HISTORY_KEEP, history.size()));
        int dropped = history.size() - keep.size();
        history.clear();
        history.addAll(keep);
        Log.add("history trimmed: dropped " + dropped + " old messages, kept " + history.size());
    }

    /**
     * Types and sends. A message box that has momentarily vanished (a chat re-rendering after a long
     * reply) is a reason to look again, not to end the test, so it is retried with backoff. The run only
     * stops when the box is still missing after those tries, and then it says exactly that.
     */
    /**
     * Waits for the message box the way the send path does: a box that vanished for a re-render is not
     * an options-only screen, and tapping a chip because the box was a second late is how a run jumped
     * into the product's wrap-up instead of carrying the conversation forward.
     */
    /**
     * Whether there is something to type into, asked properly. A single read is not evidence: the message box
     * is reported hidden or disabled for a moment while a long reply re-renders, and a read that failed is not
     * a screen without a box. This is deliberately quiet in the transcript: a box that flickers is not a
     * reliability event, and it must not look like one in the report.
     */
    private boolean waitForComposer(int turn, int optionCount) throws Exception {
        if (safeHasInputLoose()) {
            Log.add("turn " + turn + ": the message box is on screen, the app just reports it hidden or "
                    + "disabled for a moment; it can still be typed into");
            return true;
        }
        // On an app that takes its composer away while the bot writes, no box means "still writing", not
        // "nothing to act on". So this waits for the box to come back, with a real budget, before anything is
        // planned. The same lookup the send path uses does the looking: it re-reads, tries the field the app
        // says has focus, accepts a field reported hidden, and taps a composer row that is not a field at all.
        long budget = composerWaitMs > 0 ? composerWaitMs
                : (optionCount > 0 ? 800 : Math.min(replyTimeoutMs, 15000));
        Log.add("turn " + turn + ": no message box on screen (" + safeInputDiagnosis() + "); waiting up to "
                + (budget / 1000) + " s for it to come back before planning anything");
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < budget) {
            if (stopFlag) return false;
            if (safeWaitForInput(2000)) {
                Log.add("turn " + turn + ": the message box came back after "
                        + (System.currentTimeMillis() - start) + " ms, so the bot has finished replying");
                return true;
            }
            sleep(150);
        }
        Log.add("turn " + turn + ": the message box did not come back after "
                + (System.currentTimeMillis() - start) + " ms (" + safeInputDiagnosis() + ")");
        return false;
    }

    private boolean safeHasInputLoose() {
        try {
            return ui.hasInputLoose();
        } catch (Exception e) {
            Log.add("loose input check failed: " + e.getMessage());
            return false;
        }
    }

    private String safeControlsDump() {
        try {
            String d = ui.controlsDump();
            return d == null || d.length() == 0 ? "the reader has nothing to say about controls" : d;
        } catch (Exception e) {
            return "the controls read failed: " + e.getMessage();
        }
    }

    /** What the screen reader saw, so a "no input box" conclusion can be checked after the run. */
    private String safeInputDiagnosis() {
        try {
            String d = ui.inputDiagnosis();
            return d == null || d.length() == 0 ? "no detail from the screen reader" : d;
        } catch (Exception e) {
            return "the screen read failed: " + e.getMessage();
        }
    }

    private void send(String text) throws Exception {
        lastActionWasTap = false;
        triedTaps.clear();
        transcript.add(new Turn("user", text));
        log("usr", text);
        int tries = Math.max(1, cfg.inputRetries + 1);
        long start = System.currentTimeMillis();
        for (int attempt = 1; attempt <= tries; attempt++) {
            long t0 = System.currentTimeMillis();
            boolean ok = ui.typeAndSend(text);
            Log.add("typed and sent in " + (System.currentTimeMillis() - t0) + " ms, ok=" + ok);
            if (ok) return;

            String problem = ui.lastSendProblem();
            if (problem == null || problem.trim().length() == 0) {
                problem = "Mira could not send the message";
            }
            if (!ui.lastFailureWasInputMissing()) {
                throw new IllegalStateException(problem + ". The debug log lists each attempt. "
                        + "Tap Try again to carry on from this point.");
            }
            if (attempt == tries) {
                long took = (System.currentTimeMillis() - start) / 1000;
                throw new IllegalStateException(problem + ", after looking " + tries + " times over "
                        + took + " s. The chat is still open and the conversation is kept: bring the message "
                        + "box back on screen, then tap Try again. The debug log lists what was on screen "
                        + "each time.");
            }
            long wait = waitMs(Math.max(1, cfg.inputRetryWaitSeconds), attempt, 15);
            setPhase("message box missing, retrying " + attempt + "/" + Math.max(1, cfg.inputRetries));
            note("note", "[input box " + clock() + "] " + problem + " - retry " + attempt + "/"
                    + Math.max(1, cfg.inputRetries) + " in " + (wait / 1000) + " s");
            Log.add("input box missing (retry " + attempt + "/" + Math.max(1, cfg.inputRetries) + "): "
                    + problem);
            sleep(wait);
        }
    }

    /**
     * Waits for the bot. The reply is what appeared since we sent, so only the *new* lines have to
     * stop changing; a clock or animation elsewhere on the screen can't keep the run waiting.
     */
    private String waitForReply(List<String> beforeSnapshot, String myMsg, boolean typedInBox,
                                List<String> beforeOptions) throws Exception {
        long start = System.currentTimeMillis();
        String lastDelta = null;
        long lastChange = start;
        int reads = 0;
        boolean boxGone = false;
        long lastCheck = start;
        long budget = waitBudgetMs > 0 ? waitBudgetMs : replyTimeoutMs;
        while (System.currentTimeMillis() - start < budget) {
            if (stopFlag) return null;
            sleep(pollMs);
            // only the chatbot's side: the tester's own bubble is never a reply, and the app re-renders what
            // Mira typed with its own punctuation, so the text comparison alone is not enough
            List<String> cur = safeReplyLines();
            reads++;
            List<String> d = ScreenModel.newLines(beforeSnapshot, cur, myMsg);
            String key = join(d);
            // The composer is only a completion signal when Mira typed: on an options-only screen there is no
            // box to come back, and the text timer has to decide.
            boolean box = !typedInBox || safeHasInput() || safeHasInputLoose();
            if (!box) boxGone = true;
            // Options appearing are a completion signal of their own: an app that answers with three buttons
            // takes its composer away and never gives it back, which is not the bot failing to answer.
            List<String> optsNow = safeOptions();
            boolean optionsAppeared = optionsChanged(beforeOptions, optsNow);
            if (!key.equals(lastDelta)) {
                lastDelta = key;
                lastChange = System.currentTimeMillis();
                if (!d.isEmpty()) {
                    Log.add("waiting: reply grew to " + d.size() + " lines / " + key.length() + " chars"
                            + (box ? "" : ", and the message box is gone (the bot is still writing)"));
                    touch();
                }
            }
            // Options are checked on every read, before anything else can swallow it: a bot that answers with
            // buttons and takes its composer away never gives the box back, and on some screens the buttons
            // are the only thing that changes. They end the wait the moment they appear - no settle, no timeout.
            if (optionsAppeared) {
                Log.add("reply finished: tappable options appeared (" + join(optsNow, " | ") + ") after "
                        + (System.currentTimeMillis() - start) + " ms, " + reads + " reads");
                if (d.isEmpty()) {
                    optionsAnswered = true;
                    lastReplyOptionsOnly = true;
                }
                return join(d);
            }
            // The second safety net: a wait never just sits on the clock. After a stretch with nothing new
            // (no reply text, no options, no composer) Mira re-reads the screen and decides again.
            long now = System.currentTimeMillis();
            if (now - lastChange >= recheckMs && now - lastCheck >= recheckMs) {
                lastCheck = now;
                List<String> fresh = safeOptions();
                boolean composerBack = typedInBox && (safeHasInput() || safeHasInputLoose());
                Log.add("wait check: " + (recheckMs / 1000) + " s with nothing new (" + reads + " reads, "
                        + (d.isEmpty() ? "no new text" : "text unchanged at " + key.length() + " chars") + ", "
                        + (fresh.isEmpty() ? "no options" : "options: " + join(fresh, " | ")) + ", "
                        + (composerBack ? "the message box is back" : "no message box")
                        + ") - re-reading the screen and deciding again");
                if (!fresh.isEmpty()) {
                    Log.add("wait check: real options are on screen, so the reply is the choice it is waiting "
                            + "for: Mira taps instead of waiting (" + join(fresh, " | ") + ")");
                    if (d.isEmpty()) {
                        optionsAnswered = true;
                        lastReplyOptionsOnly = true;
                    }
                    return join(d);
                }
                if (composerBack) {
                    Log.add("wait check: the message box is back, so the bot has finished replying");
                    if (d.isEmpty()) {
                        optionsAnswered = false;
                        continue;
                    }
                    return join(d);
                }
                logControlsSeen(reads);
            }
            if (d.isEmpty()) {
                if (reads % 20 == 0) touch();   // keep the bubble's elapsed time moving
                continue;
            }
            // The same buttons can come back with the same words (this app repeats its three pills), so a
            // screen whose pill row did not change still finishes the reply once the bot's text holds still
            // and there is no box to wait for.
            if (!optsNow.isEmpty() && !box && System.currentTimeMillis() - lastChange >= 300) {
                Log.add("reply finished: the bot's text held still with options on screen ("
                        + join(optsNow, " | ") + ") after " + (System.currentTimeMillis() - start) + " ms, "
                        + reads + " reads");
                return join(d);
            }
            if (boxGone && !box) {
                // The app takes its message box away while the bot writes and puts it back when it is done, so
                // the box coming back is the end of the reply. Reading the text before that is what made Mira
                // settle on the bubble it had just sent.
                if (reads % 20 == 0) touch();
                continue;
            }
            if (boxGone) {
                // the box is back: the reply is finished, and its text gets a moment to stop changing
                if (System.currentTimeMillis() - lastChange >= 300) {
                    Log.add("reply finished: the message box came back after "
                            + (System.currentTimeMillis() - start) + " ms, " + reads + " reads");
                    return join(d);
                }
                continue;
            }
            // the box never left: an app that keeps its composer on screen while writing, so the text timer ends
            // the wait instead
            if (System.currentTimeMillis() - lastChange >= settleMs()) {
                Log.add("reply settled after " + (System.currentTimeMillis() - start) + " ms, " + reads
                        + " reads (the message box stayed on screen, so the text timer ended the wait)");
                return join(d);
            }
            if (reads % 20 == 0) touch();
        }
        Log.add("reply timeout after " + (System.currentTimeMillis() - start) + " ms, " + reads + " reads; last "
                + "delta was " + (lastDelta == null ? 0 : lastDelta.length()) + " chars");
        return null;
    }

    private void makeReport(String reason) throws Exception {
        log("sys", "Writing the report...");
        Log.add("report: end reason = " + reason);
        // Diagnostics stay in the debug log: the report is a judgement of the conversation only.
        ReportFacts facts = ReportFacts.of(transcript, reason, cfg.maxTurns);
        Log.add("run facts: " + facts.typed + " typed, " + facts.tapped + " tapped, " + facts.botReplies
                + " replies, " + facts.events() + " reliability events (" + facts.reliabilityWhy() + ")");
        Repetition rep = Repetition.of(transcript);
        Log.add("repetition: " + rep.summary());
        ReportChart chart = ReportChart.of(transcript);
        Log.add("charts: " + chart.count() + " replies, " + chart.countOf(ReportChart.SAID_NEW) + " new, "
                + chart.countOf(ReportChart.REPEATED) + " repeated, " + chart.timedCount() + " timed, slowest "
                + ReportChart.timeText(chart.slowestMs()));
        String review = null;
        try {
            review = llm.complete(asList(
                    new Msg("system", Report.systemPrompt(cfg)),
                    new Msg("user", Report.userPrompt(cfg,
                            facts.endedByItself() ? reason : "", Report.transcriptText(transcript), rep, chart))),
                    false);
        } catch (Exception e) {
            Log.add("report AI call failed: " + e + " (keeping the transcript-only report)");
        }
        int q = Report.parseQuality(review);
        Log.add(q >= 0 ? "report: the reviewer scored quality " + q + "/10" : "report: no quality score read");
        reportMd = Report.compose(cfg, review, transcript, continuedRun, endKind);
        Log.add("report ready: " + reportMd.length() + " chars");
        l.report(reportMd);
    }

    private static List<Msg> asList(Msg a, Msg b) {
        List<Msg> out = new ArrayList<Msg>();
        out.add(a);
        out.add(b);
        return out;
    }

    public String personaSystem() {
        return "You are a TESTER role-playing a human user who is talking to a chatbot, to evaluate it. "
                + "Never reveal you are an AI or a tester.\n"
                + "The chatbot is: " + cfg.purpose + "\n"
                + "Your persona: " + cfg.persona + "\n"
                + (cfg.extra != null && cfg.extra.trim().length() > 0 ? "Extra instructions: " + cfg.extra + "\n" : "")
                + "Rules: write ONE short, natural message per turn in the persona's voice (1-3 sentences). React "
                + "realistically to what the chatbot said: answer its questions, sometimes resist or deflect, show "
                + "emotion. Stay in character. What the chatbot said is scraped from a phone screen, so it may "
                + "include button labels, timestamps or menu text; ignore those when you reply.\n"
                + "After each bot reply you are told, in one line, what is on screen: whether there is a text box "
                + "and the exact list of tappable options. Those listed options are the ONLY options that exist. "
                + "Text inside the chatbot's own reply is never an option, even when it looks like a button: if a "
                + "label is not in the list, you cannot tap it.\n"
                + "- If there is a text box, type your reply in your own words; the options are context only.\n"
                + "- If there is no text box, tap one of the listed options, using its exact label.\n"
                + "- If there is no text box and none of the listed options answers what you want to say, set "
                + "\"end\" to true rather than tapping something that does not fit.\n"
                + "Only set \"end\" to true when the conversation is genuinely over: the chatbot wrapped up, said "
                + "goodbye, refused to continue, the purpose of the test is served, or the two of you are stuck in "
                + "a loop. \"end\" means the chatbot closed it, not that you have nothing to say while it is still "
                + "asking you something. Never end because you cannot type, cannot see a message box, or do not "
                + "know what to say: the app reads the screen itself and tells you what is there, so if it says "
                + "there is a box, type. When you set \"end\", put a short goodbye (or nothing) in \"message\".\n"
                + "Reply ONLY as JSON: {\"action\": \"type\" or \"click\", \"message\": \"text to type (when action "
                + "is type, or a brief goodbye when ending)\", \"option\": \"exact label of the option to tap (when "
                + "action is click)\", \"end\": false, \"reason\": \"short note on why\"}";
    }

    /**
     * A stop the app can see for itself is a give-up, not a conversation that ended. It is logged as one so
     * the panel, the debug log and the report all say the same thing.
     */
    private void stopTechnical(String why) {
        endReason = why;
        endKind = "giveup";
        Log.add("END (" + endKind + "): " + why);
        note("note", why);
        log("sys", why);
        Log.add("STOP: " + why);
    }

    private void stopManual() {
        endReason = "Stopped manually.";
        endKind = "manual";
        Log.add("END (" + endKind + "): " + endReason);
        note("note", endReason);
        log("sys", endReason);
    }

    /**
     * The plan ended the run on something the app can refute. Ask once more, with the contradiction in
     * plain words, for either the tester's next message or an ending that is actually true.
     */
    private Plan reaskEnd(int turn, String reason, String objection, boolean hasInput, List<String> options)
            throws Exception {
        String where = safeInputWhere();
        String box = hasInput
                ? "There IS a message box on screen right now" + (where == null ? "" : ", at " + where)
                : "There is no message box on screen right now";
        String labels = options == null || options.isEmpty() ? "none" : join(options, " | ");
        Log.add("turn " + turn + ": asking the model again after refusing that ending (" + box.toLowerCase(
                java.util.Locale.US) + ", options: " + labels + ")");
        List<Msg> ask = new ArrayList<Msg>(history);
        ask.add(new Msg("user", "Your last answer ended the run and Mira did not accept it: " + objection + ". "
                + box + ". Tappable options: " + labels + ". If the chatbot is still talking to you, keep the "
                + "conversation going: set \"end\" to false, \"action\":\"type\", and write the tester's next "
                + "message in your own words. Only end when the chatbot has actually closed the conversation or "
                + "the purpose of the test is served, and never because you think you cannot type."));
        Plan p = tryPlan(ask, true, "re-ask after a refused ending");
        if (p == null) p = tryPlan(ask, false, "re-ask after a refused ending, plain");
        return p;
    }

    private String safeInputWhere() {
        try {
            return ui.inputWhere();
        } catch (Exception e) {
            return null;
        }
    }

    private void note(String who, String text) {
        transcript.add(new Turn(who, text));
    }

    private void log(String kind, String text) {
        if (l != null) l.log(kind, text);
    }

    private void sleep(long ms) throws InterruptedException {
        if (ms > 0) Thread.sleep(ms);
    }

    /** The chatbot's side of the conversation: what a reply is read from. */
    private List<String> safeReplyLines() {
        try {
            List<String> v = ui.readReplyLines();
            return v == null ? new ArrayList<String>() : v;
        } catch (Exception e) {
            Log.add("reply read failed: " + e.getMessage());
            return new ArrayList<String>();
        }
    }

    private List<String> safeLines() {
        try {
            List<String> v = ui.readLines();
            return v == null ? new ArrayList<String>() : v;
        } catch (Exception e) {
            Log.add("read failed: " + e.getMessage());
            return new ArrayList<String>();
        }
    }

    private List<String> safeOptions() {
        try {
            List<String> v = ui.options();
            return v == null ? new ArrayList<String>() : v;
        } catch (Exception e) {
            Log.add("options read failed: " + e.getMessage());
            return new ArrayList<String>();
        }
    }

    private boolean safeWaitForInput(long ms) {
        try {
            return ui.waitForInput(ms);
        } catch (Exception e) {
            Log.add("input wait failed: " + e.getMessage());
            return false;
        }
    }

    private boolean safeHasInput() {
        try {
            return ui.hasInput();
        } catch (Exception e) {
            Log.add("input check failed: " + e.getMessage());
            return false;
        }
    }

    private static String join(List<String> v) {
        return join(v, "\n");
    }

    private static String join(List<String> v, String sep) {
        StringBuilder b = new StringBuilder();
        for (int k = 0; k < v.size(); k++) {
            if (k > 0) b.append(sep);
            b.append(v.get(k));
        }
        return b.toString();
    }

    /** One line the planner cannot misread: is there a box, and exactly which chips are on screen. */
    public static String screenBrief(boolean hasInput, List<String> options) {
        String box = hasInput ? "a text box is on screen" : "there is no text box on this screen";
        boolean any = options != null && !options.isEmpty();
        return "Screen right now: " + box + ". Tappable options right now: "
                + (any ? join(options, " | ") + " (only these; nothing in the chatbot's reply is an option)" : "none")
                + ".";
    }

    private static final String[] CLOSINGS = {
            "goodbye", "good bye", "bye for now", "take care", "see you", "that's all for now",
            "thats all for now", "that is all for now", "talk to you later", "have a good day",
            "have a nice day", "did talking to me help", "did that help", "hope this helped",
            "hope that helped", "i'll leave you here", "ill leave you here", "we can stop here",
            "let's stop here", "lets stop here", "wrap up", "wrapping up", "signing off",
            "end the session", "end this session", "closing this chat", "close this chat"
    };

    private static final String[] FEEDBACK = {
            "did talking to me help", "was this helpful", "was i helpful", "did this help you today",
            "did that help you today", "how would you rate", "rate your experience", "rate your chat",
            "rate this conversation", "rate your conversation", "how did we do", "share your feedback",
            "give us feedback", "leave us feedback", "your feedback", "take a short survey", "quick survey",
            "short survey", "share your experience", "would you recommend", "on a scale of 1 to",
            "1 to 5 stars", "rate from 1 to 5", "how helpful was", "was this conversation helpful",
            "tell us how we did", "your rating"
    };

    /**
     * The sentence in the bot's reply that opens its post-chat feedback or rating flow, or null. That flow is
     * the end of the conversation: it is not answered, not tested and not scored, because it belongs to the
     * product's wrap-up rather than to the conversation under test.
     */
    public static String feedbackFlowIn(String reply) {
        if (reply == null) return null;
        String low = reply.toLowerCase(java.util.Locale.US);
        int at = -1;
        for (String f : FEEDBACK) {
            int i = low.indexOf(f);
            if (i >= 0 && (at < 0 || i < at)) at = i;
        }
        return at < 0 ? null : sentenceAt(reply, at);
    }

    /**
     * The end reason in the report says what actually happened. When the chatbot's own last reply reads as a
     * close, that is the reason and its words are quoted; otherwise the tester ended it, and the report says
     * that instead of repeating the planner's own note.
     */
    public static String endSentence(String lastBotReply, boolean tapped) {
        String closing = closingIn(lastBotReply);
        if (closing != null) {
            return "The chatbot closed the conversation: \"" + closing + "\""
                    + (tapped ? " The tester tapped the last option it offered." : "");
        }
        if (endsOnQuestion(lastBotReply)) {
            return "The tester ended the conversation while the chatbot's last message was still a question: \""
                    + lastQuestion(lastBotReply) + "\""
                    + (tapped ? " The tester tapped the last option it offered." : "");
        }
        return "The tester judged the conversation had ended"
                + (tapped ? " after tapping the last option the chatbot offered" : "") + ".";
    }

    /**
     * Why this ending cannot stand, in the app's own words, or null when it can. The app reads the screen
     * itself, so where the model and the app disagree the app is right: a plan that reports there is
     * nothing to type into while a message box is on screen is describing its own failure, not the end of
     * the conversation.
     */
    /**
     * What the screen offers this turn. The user's own rule: an app gives a text box, tappable options, or
     * both, and Mira acts on whichever it sees. A run may never end because Mira could not find something to
     * do while one of these was on screen.
     */
    public static final int STATE_NONE = 0;
    public static final int STATE_BOX = 1;
    public static final int STATE_OPTIONS = 2;
    public static final int STATE_BOTH = 3;

    public static int screenState(boolean hasInput, List<String> options) {
        boolean any = options != null && !options.isEmpty();
        if (hasInput && any) return STATE_BOTH;
        if (hasInput) return STATE_BOX;
        if (any) return STATE_OPTIONS;
        return STATE_NONE;
    }

    /** The state in words a person reads in the debug log. */
    public static String stateWords(int state) {
        switch (state) {
            case STATE_BOX:
                return "a text box";
            case STATE_OPTIONS:
                return "tappable options only";
            case STATE_BOTH:
                return "a text box and tappable options";
            default:
                return "nothing to type into and nothing to tap";
        }
    }

    /** True when the screen offers a way to answer at all. */
    public static boolean stateAnswerable(int state) {
        return state == STATE_BOX || state == STATE_OPTIONS || state == STATE_BOTH;
    }

    /**
     * Why the plan's action could not happen on this screen, in plain words, or null when it can. An ending
     * planned with an action that could not happen is void: the run does not end because Mira could not carry
     * the action out.
     */
    public static String actionProblem(String action, String option, String message, String target,
                                       boolean hasInput, List<String> options) {
        List<String> opts = options == null ? new ArrayList<String>() : options;
        if ("click".equals(action) && target == null) {
            return "the plan chose to click \"" + option + "\", which is not on screen"
                    + (opts.isEmpty() ? " (no tappable options)" : " (" + join(opts, " | ") + ")");
        }
        if ("type".equals(action) && !hasInput && message != null && message.trim().length() > 0) {
            return "the plan chose to type, and there is no message box on this screen";
        }
        return null;
    }

    public static String endObjection(String reason, boolean hasInput, List<String> options, String lastBotReply) {
        String r = reason == null ? "" : reason.toLowerCase(java.util.Locale.US);
        boolean claimsNoInput = mentionsNoInput(r);
        if (claimsNoInput && hasInput) {
            return "the app's own screen read found a message box on this screen, so there is something to "
                    + "type into and \"no input\" cannot be true";
        }
        if (claimsNoInput && options != null && !options.isEmpty()) {
            return "the app's own screen read found tappable options on this screen ("
                    + join(options, " | ") + "), so the screen was answerable and \"no input\" is not an ending";
        }
        return null;
    }

    /** True when the reason is an excuse about the app's own interface rather than the conversation. */
    static boolean mentionsNoInput(String low) {
        if (low == null || low.length() == 0) return false;
        for (String p : NO_INPUT) {
            if (low.contains(p)) return true;
        }
        return false;
    }

    private static final String[] NO_INPUT = {
            "no input", "no text box", "no textbox", "no message box", "no text field", "no input field",
            "no field", "nothing to type", "no way to type", "nothing to type into", "cannot type",
            "can't type", "unable to type", "not able to type", "no input method", "no typing",
            "input is not available", "no box to type"
    };

    /** Words that only ever mean "this conversation is finished", as an option label. */
    private static final java.util.regex.Pattern GOODBYE = java.util.regex.Pattern.compile(
            "(?i)^\\W*(ok(ay)?[,\\s]*)?(bye|goodbye|good bye|see you|see ya|close|done|exit|finish|"
            + "end( the)? (chat|session|conversation)|that'?s all|thats all|i'?m done|im done|"
            + "talk later|good night|night)\\b.*$");

    /** True when every option on screen is a way out of the conversation. */
    public static boolean goodbyeOnly(List<String> options) {
        if (options == null || options.isEmpty()) return false;
        for (String o : options) {
            String t = o == null ? "" : o.replace("\uD83D\uDC4B", "").replace("\uD83D\uDC4C", "").trim();
            if (!GOODBYE.matcher(t).matches()) return false;
        }
        return true;
    }

    /**
     * True when the screen after a tap is still the conversation it was before it. A different page (the
     * app's library, a marketing screen) shares nothing with the chat: that is a conversation that has ended.
     */
    private boolean sharesScreen(List<String> before, List<String> after) {
        if (after == null || after.isEmpty()) return false;
        if (before == null || before.isEmpty()) return true;   // nothing to compare against: assume still in it
        for (String b : before) {
            String nb = ScreenModel.normalise(b);
            if (nb.length() < 3) continue;
            for (String a : after) {
                if (ScreenModel.normalise(a).equals(nb)) return true;
            }
        }
        return false;
    }

    /** True when the chatbot's last message ends on a question, so it is still asking something. */
    public static boolean endsOnQuestion(String reply) {
        String last = lastLine(reply);
        return last.endsWith("?");
    }

    private static String lastLine(String reply) {
        if (reply == null) return "";
        String t = reply.trim();
        int nl = t.lastIndexOf('\n');
        if (nl >= 0) t = t.substring(nl + 1).trim();
        return t;
    }

    /** The last question in the bot's reply, short enough for the panel and the report. */
    static String lastQuestion(String reply) {
        if (reply == null) return "";
        String t = reply.trim();
        int at = t.lastIndexOf('?');
        if (at < 0) return oneLine(t);
        int start = 0;
        for (int i = at; i > 0; i--) {
            char ch = t.charAt(i - 1);
            if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                start = i;
                break;
            }
        }
        String out = t.substring(start, at + 1).trim();
        if (out.length() > 160) out = out.substring(0, 157).trim() + "...";
        return out;
    }

    /** The sentence of the bot's last reply that reads as a close, or null when there is none. */
    static String closingIn(String reply) {
        if (reply == null) return null;
        String low = reply.toLowerCase(java.util.Locale.US);
        int at = -1;
        for (String c : CLOSINGS) {
            int i = low.indexOf(c);
            if (i >= 0 && (at < 0 || i < at)) at = i;
        }
        return at < 0 ? null : sentenceAt(reply, at);
    }

    private static String sentenceAt(String text, int at) {
        int start = 0;
        for (int i = at; i > 0; i--) {
            char ch = text.charAt(i - 1);
            if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                start = i;
                break;
            }
        }
        int end = text.length();
        for (int i = at; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                end = i + 1;
                break;
            }
        }
        String out = text.substring(start, end).trim();
        if (out.length() > 160) out = out.substring(0, 157).trim() + "...";
        return out;
    }

    /**
     * The plan chose a chip while a text box was on screen. Ask once more for a real message with the box
     * state spelled out, and never accept a chip's label as the tester's words.
     */
    private String reaskForMessage(int turn, List<String> options) throws Exception {
        String labels = options == null || options.isEmpty() ? "none" : join(options, " | ");
        Log.add("turn " + turn + ": the plan chose a chip but wrote no message while a text box was on screen; "
                + "asking again for a real message");
        List<Msg> ask = new ArrayList<Msg>(history);
        ask.add(new Msg("user", "There IS a text box on screen right now: type the tester's next message in "
                + "your own words, 1-3 sentences, answering what the chatbot just said. The tappable options ("
                + labels + ") are context only: do not copy one of their labels and do not choose click. "
                + "Answer as JSON with \"action\":\"type\" and the message to send."));
        Plan p = tryPlan(ask, true, "re-ask for a message");
        if (p == null) p = tryPlan(ask, false, "re-ask for a message, plain");
        if (p == null || p.end) return "";
        String msg = p.message == null ? "" : p.message.trim();
        if (msg.length() == 0) return "";
        if (ScreenModel.exactOption(options, msg) != null) {
            Log.add("turn " + turn + ": the re-ask only repeated the chip label \"" + msg
                    + "\", so nothing is typed");
            return "";
        }
        Log.add("turn " + turn + ": the re-ask produced a real message: " + oneLine(msg));
        return msg;
    }

    /**
     * Taps one enumerated option. Returns null when the tap happened, or the reason to stop when it is the
     * same control again with the screen unchanged (that is how the first real run derailed).
     */
    private String tapOption(String chosen) throws Exception {
        String screenKey = join(safeLines());
        boolean sameAsLast = chosen.equals(lastTapLabel);
        boolean noProgress = sameAsLast && screenKey.equals(lastTapScreen);
        tapStreak = sameAsLast ? tapStreak + 1 : 1;
        if (noProgress || tapStreak > 2) {
            return noProgress
                    ? "Tapped \"" + chosen + "\" twice and the screen did not change, so Mira stopped instead of "
                            + "tapping it again."
                    : "Tapped \"" + chosen + "\" " + tapStreak + " times in a row with no new choice, so Mira "
                            + "stopped rather than looping.";
        }
        lastTapLabel = chosen;
        lastTapScreen = screenKey;
        setPhase("tapping \"" + oneLine(chosen) + "\"");
        lastActionWasTap = true;
        triedTaps.add(chosen);
        if (!ui.tapOption(chosen)) {
            // A control that moves while a page settles is not a reason to abort a run: re-read the screen
            // and decide again on what is actually there now.
            Log.add("tap: \"" + chosen + "\" vanished before the tap landed, so Mira re-reads the screen and "
                    + "decides again instead of stopping");
            lastActionWasTap = false;
            triedTaps.remove(chosen);
            return null;
        }
        transcript.add(new Turn("user", "[tapped option] " + chosen));
        log("usr", "[tapped option] " + chosen);
        return null;
    }

    private static String oneLine(String s) {
        if (s == null) return "";
        String one = s.replace("\n", " ");
        return one.length() <= 120 ? one : one.substring(0, 120) + "...";
    }

    private static String tail(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(s.length() - n);
    }
}
