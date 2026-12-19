import com.mira.tester.core.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Plain-JVM tests for the parts of Mira that do not need Android. Run: java TestMain */
public class TestMain {
    static int pass = 0, fail = 0;

    public static void main(String[] a) throws Exception {
        // "map" runs only the app-tester suite, for a quick loop while working on it
        boolean mapOnly = a.length > 0 && "map".equals(a[0]);
        if (mapOnly) {
            AuditTests.run();
            return;
        }
        // there is no app to wait for here: a turn that would wait for a composer waits 200 ms instead
        Engine.composerWaitMs = 200;
        jsonTests();
        screenTests();
        screenOptionsFromHisDump();
        engineBasic();
        engineOptionsOnly();
        engineContinue();
        engineNoReply();
        engineTickingClock();
        engineWatchdog();
        engineTrimHistory();
        screenWysaControls();
        engineTypesWhenInputExists();
        engineRepeatTapGuard();
        sendControlTests();
        errorDetectionTests();
        engineBotErrorRecovery();
        engineBotSilenceRecovery();
        engineBotAlwaysFails();
        engineAiNetworkBlip();
        engineOfflineWaits();
        planTests();
        endTests();
        engineRejectsFalseEnd();
        llmErrorTests();
        engineRecoversFromFailedGeneration();
        engineBadAiThenRecovers();
        engineAlwaysBadAiStops();
        engineReportFailsStillCompletes();
        inputLookupTests();
        engineInputVanishesThenReturns();
        engineInputNeverReturns();
        reportFactsTests();
        reportComposeTests();
        keyCheckTests();
        mainThreadGuardTests();
        providerTests();
        logFilterTests();
        scoreTests();
        outcomeTests();
        repetitionTests();
        reportDocTests();
        reportChartTests();
        logTests();
        screenStateTests();
        composerShapeTests();
        replyAnchoringTests();
        engineComposerSignalsReplyDone();
        engineOptionsSignalReplyDone();
        engineGoodbyeEndsRun();
        engineTapOffChatEndsRun();
        engineVanishedOptionIsNotFatal();
        engineWaitRechecksAndTaps();
        engineWaitRecheckLeavesGrowingTextAlone();
        engineWaitRecheckLogsWhenNothingHappens();
        engineBadTapTriesNextOption();
        engineOptionsEndWaitWithNoNewText();
        engineOptionsSameLabelsStillFinish();
        engineOptionsTurnNeverEndsRun();
        engineTimeoutChecksOptionsBeforeResend();
        engineSettleFallbackWhenBoxStays();
        engineNeverReadsOwnMessageAsReply();
        engineReplyIsTheBotsOwnWords();
        engineStateBoxOnlyTypes();
        engineStateOptionsOnlyTaps();
        engineStateBothChoosesBox();
        engineStateBothChoosesOption();
        engineStateBothMissingOptionFallsBack();
        optionShapeTests();
        engineTapsPillWhenBoxIsGone();
        forcedTapTests();
        engineBoxLateThenTyped();
        engineChromeOnlyStops();
        engineCapThenContinue();
        engineInventedClickWithBox();
        engineChromeOnScreenWithBox();
        engineInventedClickNoBox();
        engineNoInputClaimWhileBoxOnScreen();
        engineNoInputAndNoOptionsIsAGiveUp();
        engineEndVoidWhenClickNamesNothing();
        engineClosingQuoted();
        screenBriefTests();
        endSentenceTests();
        reportContinuedTests();
        engineFeedbackEnds();
        feedbackDetectionTests();
        defaultTurnTests();
        questionTests();
        limitsGoneTests();
        brandTests();
        sectionTests();
        AuditTests.run();
        System.out.println();
        System.out.println("PASS " + pass + "   FAIL " + fail);
        if (fail > 0) System.exit(1);
    }

    /** A plain "carry on with this message" plan. */
    static String typePlan(String msg) {
        return "{\"action\":\"type\",\"message\":\"" + msg + "\",\"option\":\"\",\"end\":false,"
                + "\"reason\":\"keep going\"}";
    }

    /** The marker line for one chart in a report, or "" when the report has none. */
    static String chartLine(String md, String kind) {
        String[] lines = md == null ? new String[0] : md.split("\n", -1);
        for (String line : lines) {
            if (ReportChart.isMarker(line) && kind.equals(ReportChart.kindOf(line))) return line.trim();
        }
        return "";
    }

    /** True when the named finish line came before any reply timeout in this log. */
    static boolean endedBeforeTimeout(String log, String finishLine) {
        int f = log.indexOf(finishLine);
        if (f < 0) return false;
        int t = log.indexOf("reply timeout");
        return t < 0 || t > f;
    }

    static void ok(String name, boolean cond, String detail) {
        if (cond) {
            pass++;
            System.out.println("PASS  " + name);
        } else {
            fail++;
            System.out.println("FAIL  " + name + (detail == null ? "" : "  -> " + detail));
        }
    }

    // ---------- fake accessibility tree ----------

    static class N implements UiNode {
        String text, desc, cls;
        boolean clickable, editable, enabled = true, visible = true;
        int[] b = new int[]{0, 0, 100, 50};
        List<N> kids = new ArrayList<N>();

        N(String text) { this.text = text; this.cls = "android.widget.TextView"; }

        static N of(String text, String cls) { N n = new N(text); n.cls = cls; return n; }

        N at(int l, int t, int r, int bo) { b = new int[]{l, t, r, bo}; return this; }

        N click(boolean v) { clickable = v; return this; }

        N add(N... c) { kids.addAll(Arrays.asList(c)); return this; }

        public String text() { return text; }
        public String desc() { return desc; }
        public String cls() { return cls; }
        public boolean clickable() { return clickable; }
        public boolean editable() { return editable; }
        public boolean enabled() { return enabled; }
        public boolean visible() { return visible; }
        public int[] bounds() { return b; }
        public int childCount() { return kids.size(); }
        public UiNode child(int i) { return kids.get(i); }
    }

    /** A typical chat screen: header, messages, quick-reply pills, input row. */
    static N chatScreen(List<String> messages, List<String> pills, boolean withInput) {
        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N header = N.of(null, "android.widget.LinearLayout").at(0, 0, 1080, 220);
        N title = N.of("Wysa", "android.widget.TextView").at(40, 60, 300, 140);
        N menu = N.of(null, "android.widget.ImageButton").at(900, 60, 1000, 160).click(true);
        menu.desc = "Menu";
        N settings = N.of(null, "android.widget.ImageButton").at(1000, 60, 1080, 160).click(true);
        settings.desc = "Settings";
        header.add(title, menu, settings);
        root.add(header);

        N list = N.of(null, "androidx.recyclerview.widget.RecyclerView").at(0, 240, 1080, 1700);
        int y = 260;
        for (String m : messages) {
            N t = N.of(m, "android.widget.TextView").at(40, y, 900, y + 160);
            list.add(t);
            y += 180;
        }
        root.add(list);

        if (pills != null && !pills.isEmpty()) {
            N row = N.of(null, "android.widget.LinearLayout").at(40, 1750, 1040, 1860);
            int x = 60;
            for (String p : pills) {
                N pb = N.of(p, "android.widget.Button").at(x, 1760, x + 380, 1850).click(true);
                row.add(pb);
                x += 400;
            }
            root.add(row);
        }

        if (withInput) {
            N inRow = N.of(null, "android.widget.LinearLayout").at(0, 1950, 1080, 2130);
            N edit = N.of(null, "android.widget.EditText").at(40, 1970, 900, 2110);
            edit.editable = true;
            N send = N.of(null, "android.widget.ImageButton").at(920, 1970, 1040, 2110).click(true);
            send.desc = "Send message";
            inRow.add(edit, send);
            root.add(inRow);
        }
        return root;
    }

    // ---------- fake ChatUi ----------

    static class FakeUi implements ChatUi {
        final List<String> screen = new ArrayList<String>();
        final List<String> pills = new ArrayList<String>();
        boolean hasInput = true;
        String reply = "That sounds really stressful. What is the worst part of it for you?";
        int sends = 0;
        boolean deliver = true;
        boolean ticking = false;
        boolean tapMovesScreen = true;
        int tick = 0;
        boolean retryAvailable = false;
        int retriesTapped = 0;
        int deliverFromSend = 1;
        final List<String> scripted = new ArrayList<String>();
        List<String> tapped = new ArrayList<String>();
        /** Pretend the message box has vanished for this many typeAndSend calls (a re-rendering chat). */
        int inputMissingFor = 0;
        boolean lastMissing = false;
        String lastProblem = null;
        int inputWaits = 0;
        /** How many looks it takes for the message box to come back; 0 means it never left. */
        int inputBackAfterWaits = 0;
        /** True when the box is on screen but the app reports it hidden, as v8.9 hit at turn 4. */
        boolean inputReportedHidden = false;
        /** From this many sends on, the box is on screen but reported hidden. */
        int hideInputFromSend = -1;
        /** From this many sends on, the box is gone for good. */
        int dropInputFromSend = -1;
        /** Render the tester's own bubble the way the app does: non-breaking hyphens and curly quotes. */
        boolean typographicEcho = false;
        /** Empty the pill row once one has been tapped (the app moves on to a screen with nothing on it). */
        boolean tapClearsPills = false;
        /** How many input checks the composer stays away after a send, the way this app hides it while writing. */
        int boxAwayAfterSend = 0;
        /** Options the app puts on screen when it answers with buttons instead of a box. */
        final List<String> pillsAfterSend = new ArrayList<String>();
        /** A tap that lands off the chat: the app shows this page instead, with no message box. */
        List<String> offChatPage = null;
        /** The first tap fails, the way a control that moves while a page settles does. */
        boolean failTapOnce = false;
        /** Every read adds a word to the last line, the way a bot that is still writing looks. */
        boolean growEachRead = false;
        int grown = 0;
        private int boxAwayChecks = 0;

        FakeUi(List<String> initial) { screen.addAll(initial); }

        public List<String> readLines() {
            if (growEachRead && grown < 12) {
                grown++;
                screen.set(screen.size() - 1, "Good move. Phone out of the room" + " and on" + " it".repeat(grown));
            }
            List<String> v = new ArrayList<String>(screen);
            if (ticking) v.add(0, String.format(java.util.Locale.US, "%02d:%02d", 10, (tick++) % 60));
            return v;
        }

        public boolean hasInput() {
            if (boxAwayChecks > 0) {
                boxAwayChecks--;
                return false;
            }
            return hasInput;
        }

        public boolean hasInputLoose() {
            // the counter models "the composer is away while writing": it belongs to hasInput() alone
            return inputReportedHidden || (boxAwayChecks > 0 ? false : hasInput);
        }

        public String inputDiagnosis() {
            return "1/1 app windows, 24 nodes, " + (hasInput || inputReportedHidden ? 1 : 0) + " editable, box="
                    + (hasInput ? "yes" : inputReportedHidden ? "there but reported hidden" : "no");
        }

        public boolean typeAndSend(String text) {
            if (inputMissingFor > 0) {
                inputMissingFor--;
                lastMissing = true;
                lastProblem = "Mira could not find the message box on the chat screen "
                        + "(1/2 app windows, 24 nodes, 0 editable)";
                return false;
            }
            lastMissing = false;
            lastProblem = null;
            sends++;
            screen.add(typographicEcho ? echoOf(text) : text);
            if (hideInputFromSend > 0 && sends >= hideInputFromSend) {
                hasInput = false;
                inputReportedHidden = true;
            }
            if (dropInputFromSend > 0 && sends >= dropInputFromSend) {
                hasInput = false;
                inputReportedHidden = false;
            }
            if (deliver && sends >= deliverFromSend) screen.add(nextReply());
            if (boxAwayAfterSend > 0) boxAwayChecks = boxAwayAfterSend;
            if (!pillsAfterSend.isEmpty()) {
                pills.clear();
                pills.addAll(pillsAfterSend);
                hasInput = false;               // the app replaced its composer with the buttons
            }
            return true;
        }

        /** The same words as the app re-renders them. */
        static String echoOf(String text) {
            return text.replace("-", "\u2011").replace("'", "\u2019").replace("\"", "\u201c");
        }

        String nextReply() {
            return scripted.isEmpty() ? reply + " #" + sends : scripted.remove(0);
        }

        public boolean tapRetry() {
            if (!retryAvailable) return false;
            retriesTapped++;
            // a real app retries the request and then answers
            if (deliver && !scripted.isEmpty()) screen.add(nextReply());
            return true;
        }

        public boolean tapOption(String label) {
            if (failTapOnce) {
                failTapOnce = false;
                tapped.add(label);
                return false;
            }
            tapped.add(label);
            if (offChatPage != null) {
                screen.clear();
                screen.addAll(offChatPage);
                pills.clear();
                hasInput = false;
                return true;
            }
            if (tapClearsPills) pills.clear();
            if (tapMovesScreen) {
                screen.add("[you tapped] " + label);
                sends++;
                screen.add(nextReply());
            }
            return true;
        }

        public List<String> options() { return new ArrayList<String>(pills); }

        public boolean waitForInput(long ms) {
            inputWaits++;
            if (inputBackAfterWaits > 0 && inputWaits >= inputBackAfterWaits) hasInput = true;
            return hasInput;
        }

        public String lastSendProblem() { return lastProblem; }

        public boolean lastFailureWasInputMissing() { return lastMissing; }
    }

    static class ScriptLlm implements Llm {
        final List<String> replies;
        final List<List<Msg>> seen = new ArrayList<List<Msg>>();
        int i = 0;

        ScriptLlm(String... r) { replies = Arrays.asList(r); }

        public String complete(List<Msg> messages, boolean jsonMode) {
            seen.add(new ArrayList<Msg>(messages));
            if (!jsonMode) return "# QA Report\n## Summary\nFine, 7/10.";
            String r = replies.get(Math.min(i, replies.size() - 1));
            i++;
            return r;
        }
    }

    /** A model that answers from a script: a String reply, or an Exception to throw. */
    static class QueueLlm implements Llm {
        final List<Object> q = new ArrayList<Object>();
        final List<Boolean> jsonMode = new ArrayList<Boolean>();

        QueueLlm(Object... items) { q.addAll(Arrays.asList(items)); }

        public String complete(List<Msg> messages, boolean jsonModeAsked) throws Exception {
            jsonMode.add(jsonModeAsked);
            if (q.isEmpty()) throw new IllegalStateException("nothing left in the script");
            Object o = q.remove(0);
            if (o instanceof Exception) throw (Exception) o;
            return (String) o;
        }
    }

    static LlmError json400() {
        return new LlmError(400, "{\"error\":{\"message\":\"Failed to generate JSON. Please adjust your "
                + "prompt. See 'failed_generation' for more details.\",\"type\":\"invalid_request_error\","
                + "\"code\":\"json_validate_failed\",\"failed_generation\":\"{\\\"action\\\":\\\"type\\\","
                + "\\\"message\\\":\\\"I had a rough week at work\\\",\\\"option\\\":\\\"\\\","
                + "\\\"end\\\":false,\\\"reason\\\":\\\"keep going\\\"}\"}}");
    }

    /** The same 400, but with nothing salvageable in failed_generation. */
    static LlmError json400NoRecovery() {
        return new LlmError(400, "{\"error\":{\"message\":\"Failed to generate JSON. Please adjust your "
                + "prompt. See 'failed_generation' for more details.\",\"type\":\"invalid_request_error\","
                + "\"code\":\"json_validate_failed\",\"failed_generation\":\"{\\\"foo\\\":\"}}");
    }

    static class Quiet implements Engine.Listener {
        final List<String> logs = new ArrayList<String>();
        String report;

        public void log(String kind, String text) { logs.add(kind + ": " + text); }

        public void status(String text) { }

        public void report(String markdown) { report = markdown; }
    }

    // ---------- tests ----------

    static void jsonTests() {
        Map<String, Object> m = Json.parseObject("{\"a\":\"x\\\"y\",\"b\":[1,2,{\"c\":true}],\"end\":false}");
        ok("json: strings with escaped quotes", "x\"y".equals(Json.str(m, "a", "")), Json.str(m, "a", ""));
        ok("json: nested array", m.get("b") instanceof List && ((List<?>) m.get("b")).size() == 3, null);
        ok("json: boolean false", !Json.bool(m, "end"), null);
        ok("json: prose around json is tolerated",
                Json.parseObject("sure: {\"action\":\"type\",\"message\":\"hi\"} thanks").get("message").equals("hi"), null);
        String round = Json.write(Json.parseObject("{\"a\":[1,2],\"b\":\"q\\\"q\"}"));
        ok("json: write round trip", round.contains("[1,2]") && round.contains("q\\\"q"), round);
    }

    static void screenTests() {
        N root = chatScreen(Arrays.asList("Hi, I'm Wysa.", "I'm nervous about my review.",
                "That sounds hard. What's on your mind?"), Arrays.asList("Talk later!", "Try something else"), true);
        List<String> lines = ScreenModel.lines(root);
        ok("screen: reads bot and user messages", lines.contains("Hi, I'm Wysa.")
                && lines.contains("That sounds hard. What's on your mind?"), lines.toString());
        ok("screen: finds the message box", ScreenModel.input(root) != null
                && "android.widget.EditText".equals(ScreenModel.input(root).cls()), null);
        UiNode send = ScreenModel.send(root, ScreenModel.input(root));
        ok("screen: finds the send button", send != null && "Send message".equals(ScreenModel.label(send)), null);
        List<String> opts = ScreenModel.options(root, 2200);
        ok("screen: finds the two quick replies", opts.equals(Arrays.asList("Talk later!", "Try something else")),
                opts.toString());
        ok("screen: options exclude Menu/Settings/Send", !opts.contains("Menu") && !opts.contains("Settings")
                && !opts.contains("Send message"), opts.toString());

        N noInput = chatScreen(Arrays.asList("Pick one:"), Arrays.asList("Talk later!", "Try something else"), false);
        ok("screen: no input box detected when absent", ScreenModel.input(noInput) == null, null);
        ok("screen: options still found without input",
                ScreenModel.options(noInput, 2200).size() == 2, ScreenModel.options(noInput, 2200).toString());

        List<String> before = Arrays.asList("a", "b", "b");
        List<String> now = Arrays.asList("a", "b", "b", "c", "me", "d");
        ok("screen: multiset diff keeps repeated lines", ScreenModel.newLines(before, now, "me")
                .equals(Arrays.asList("c", "d")), ScreenModel.newLines(before, now, "me").toString());
        ok("screen: best option by word overlap",
                "Continue about work".equals(ScreenModel.bestOption(
                        Arrays.asList("Talk later!", "Continue about work"), "I think I'll talk about work")), null);
        ok("screen: option match is case-insensitive",
                "Try something else".equals(ScreenModel.matchOption(
                        Arrays.asList("Talk later!", "Try something else"), "try something else", "")), null);
    }

    static void engineBasic() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, I'm Wysa. How are you feeling?")));
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"type\",\"message\":\"honestly pretty nervous about my review\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"ok thanks\",\"end\":true,\"reason\":\"bot wrapped up\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 5;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("engine: sends the tester's message, then the goodbye when it ends", ui.sends == 2
                && ui.screen.contains("ok thanks"), "sends=" + ui.sends);
        ok("engine: records bot reply", anyBot(e, "worst part of it"), dump(e));
        // D: the report says what happened, not what the plan claimed. The planner's own note stays in the log.
        ok("engine: the end reason is Mira's sentence, not the planner's note",
                e.endReason.startsWith("The tester judged the conversation had ended")
                        || e.endReason.startsWith("The chatbot closed")
                        || e.endReason.startsWith("The tester ended the conversation while"), e.endReason);
        ok("engine: the planner's own reason goes to the debug log", Log.text().contains("bot wrapped up"),
                Log.text().substring(Math.max(0, Log.text().length() - 400)));
        ok("engine: report was produced", l.report != null && l.report.startsWith("# QA report"), null);
        ok("engine: report carries the transcript", l.report.contains("## Transcript")
                && l.report.contains("nervous about my review"), null);
        ok("engine: persona prompt sent to the model",
                llm.seen.get(0).get(0).content.contains("role-playing a human user"), null);
        ok("engine: reply text was fed back to the model",
                llm.seen.get(1).get(llm.seen.get(1).size() - 1).content.contains("worst part of it"), null);
    }

    static void engineOptionsOnly() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Want to try a quick exercise?")));
        ui.hasInput = false;
        ui.pills.addAll(Arrays.asList("Try something else", "Talk later!"));
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"type\",\"message\":\"I'd rather talk about work\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"bye\",\"end\":true,\"reason\":\"done\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        cfg.inputRetries = 1;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("options: taps instead of typing when there is no text box", ui.tapped.size() == 1, ui.tapped.toString());
        ok("options: chose the option closest to what the tester meant",
                "Talk later!".equals(ui.tapped.get(0)), ui.tapped.toString());
        ok("options: tapped option is logged in the transcript", dump(e).contains("[tapped option]"), dump(e));
    }

    static void engineContinue() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi again")));
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"type\",\"message\":\"first run message\",\"end\":true,\"reason\":\"turn limit\"}",
                "{\"action\":\"type\",\"message\":\"second run message\",\"end\":true,\"reason\":\"turn limit\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 2;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        int afterFirst = e.transcript.size();
        e.run(true);
        ok("continue: keeps the earlier transcript", e.transcript.size() > afterFirst, afterFirst + " -> "
                + e.transcript.size());
        ok("continue: keeps the model history", llm.seen.get(2).size() > llm.seen.get(0).size(),
                "first=" + llm.seen.get(0).size() + " resumed=" + llm.seen.get(2).size());
        ok("continue: notes the resume", dump(e).contains("Resumed by you"), null);
        ok("continue: report covers both runs", l.report.contains("first run message")
                && l.report.contains("second run message"), null);
    }

    static void engineNoReply() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi")));
        ui.deliver = false;
        ScriptLlm llm = new ScriptLlm("{\"action\":\"type\",\"message\":\"hello?\",\"end\":false}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        cfg.botRetries = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 5;
        e.replyTimeoutMs = 120;
        e.run(false);
        ok("no reply: reports a timeout instead of hanging", e.endReason.contains("went quiet"), e.endReason);
        ok("no reply: still writes a report", l.report != null, null);
    }

    static void engineTickingClock() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, how are you?")));
        ui.ticking = true;                       // a clock in the header keeps changing on every read
        ui.reply = "That sounds hard. Tell me more.";
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"type\",\"message\":\"rough day\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"bye\",\"end\":true,\"reason\":\"done\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 2;
        e.replyTimeoutMs = 1500;
        e.run(false);
        ok("settle: a ticking clock on screen does not stall the reply", anyBot(e, "Tell me more"), dump(e));
        ok("settle: run ended with Mira's own end reason", e.endReason.startsWith("The tester judged")
                || e.endReason.startsWith("The chatbot closed")
                || e.endReason.startsWith("The tester ended the conversation while"), e.endReason);
        ok("settle: the planner's note is only in the log", Log.text().contains("\"done\""),
                Log.text().substring(Math.max(0, Log.text().length() - 400)));
        ok("settle: phase label shows the turn", e.phaseLabel().contains("Turn"), e.phaseLabel());
        ok("settle: progress reflects turns", e.progress() > 0f, "p=" + e.progress());
    }

    static void engineWatchdog() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi")));
        ui.deliver = false;                      // bot never answers
        ScriptLlm llm = new ScriptLlm("{\"action\":\"type\",\"message\":\"hello?\",\"end\":false}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        final Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 5;
        e.replyTimeoutMs = 30000;                // long enough that only the watchdog can end it
        Thread w = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(80);
                } catch (InterruptedException ignored) {
                }
                e.watchdog("no progress for 3 minutes while waiting for the bot");
            }
        });
        w.start();
        e.run(false);
        ok("watchdog: ends the run with a clear reason",
                e.endReason.startsWith("Watchdog stopped the run"), e.endReason);
        ok("watchdog: still writes a report", l.report != null && l.report.contains("QA report"), null);
    }

    /** A real Wysa screen: speaker icon, "Send a message" label, voice input, one real pill. */
    static void screenWysaControls() {
        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N header = N.of(null, "android.widget.LinearLayout").at(0, 0, 1080, 220);
        header.add(N.of("Wysa", "android.widget.TextView").at(40, 60, 300, 140));
        N voiceSwitch = N.of(null, "android.widget.ImageButton").at(900, 60, 1000, 160).click(true);
        voiceSwitch.desc = "Switch to Voice";
        header.add(voiceSwitch);
        root.add(header);

        N list = N.of(null, "androidx.recyclerview.widget.RecyclerView").at(0, 240, 1080, 1700);
        list.add(N.of("That sounds hard. What's on your mind?", "android.widget.TextView").at(40, 260, 900, 420));
        N hear = N.of(null, "android.widget.ImageButton").at(40, 440, 140, 540).click(true);   // square icon
        hear.desc = "Hear Message";
        list.add(hear);
        list.add(N.of("Would you like to try something?", "android.widget.TextView").at(40, 560, 900, 700));
        list.add(N.of("Reading Wysa's message\u2026", "android.widget.TextView").at(40, 720, 900, 800));
        root.add(list);

        // one real quick-reply pill (text) and one that only has a content description
        N pillRow = N.of(null, "android.widget.LinearLayout").at(40, 1750, 1040, 1860);
        pillRow.add(N.of("Let's Talk!", "android.widget.Button").at(60, 1760, 360, 1850).click(true));
        N descPill = N.of(null, "android.widget.Button").at(400, 1760, 800, 1850).click(true);
        descPill.desc = "Talk later!";
        pillRow.add(descPill);
        root.add(pillRow);

        N inRow = N.of(null, "android.widget.LinearLayout").at(0, 1950, 1080, 2130);
        N hint = N.of("Send a message", "android.widget.TextView").at(40, 1960, 880, 2010).click(true);
        N edit = N.of(null, "android.widget.EditText").at(40, 2020, 880, 2110);
        edit.editable = true;
        N mic = N.of(null, "android.widget.ImageButton").at(920, 1970, 1040, 2110).click(true);  // square icon
        mic.desc = "Voice Input Button";
        inRow.add(hint, edit, mic);
        root.add(inRow);

        List<String> opts = ScreenModel.options(root, 2200);
        // When any control carries real text, only those count: a wide clickable row that only has a
        // content description could still be the speaker bar, so it is not worth the risk.
        ok("wysa: the real quick reply is an option and the app's own CTA is not",
                opts.equals(Arrays.asList("Talk later!")),
                opts.toString());
        List<String> lines = ScreenModel.lines(root);
        ok("wysa: audio/voice controls are not reply text", !lines.contains("Hear Message")
                && !lines.contains("Voice Input Button") && !lines.contains("Send a message")
                && !lines.contains("Switch to Voice"), lines.toString());
        ok("wysa: 'Reading ... message' status is not reply text",
                !lines.toString().contains("Reading Wysa"), lines.toString());
        ok("wysa: real bot text survives the filter",
                lines.contains("That sounds hard. What's on your mind?")
                        && lines.contains("Would you like to try something?"), lines.toString());
        ok("wysa: a square icon button is never an option even with a label",
                !opts.contains("Hear Message"), opts.toString());

        // Apps that label pills only by content description still work, as long as they are pill shaped.
        N descOnly = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N row2 = N.of(null, "android.widget.LinearLayout").at(40, 1600, 1040, 1720);
        N pill2 = N.of(null, "android.widget.Button").at(60, 1610, 460, 1700).click(true);
        pill2.desc = "Try something else";
        N icon2 = N.of(null, "android.widget.ImageButton").at(500, 1610, 600, 1700).click(true);
        icon2.desc = "Hear Message";
        row2.add(pill2, icon2);
        descOnly.add(row2);
        List<String> descOpts = ScreenModel.options(descOnly, 2200);
        ok("wysa: a pill-shaped description-only control is an option",
                descOpts.contains("Try something else"), descOpts.toString());
        ok("wysa: a square description-only control is not",
                !descOpts.contains("Hear Message"), descOpts.toString());
    }

    /** With a text box on screen, a click from the model becomes typing. */
    static void engineTypesWhenInputExists() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, I'm Wysa.")));
        ui.pills.addAll(Arrays.asList("Hear Message", "Send a message"));
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"click\",\"option\":\"Hear Message\",\"message\":\"I want to talk about work\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"bye\",\"end\":true,\"reason\":\"done\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("type-first: never taps a control when a text box exists", ui.tapped.isEmpty(), ui.tapped.toString());
        ok("type-first: types the tester's own words instead", ui.screen.contains("I want to talk about work"),
                ui.screen.toString());
        ok("type-first: says why in the log", Log.text().contains("typing instead"), Log.text());
    }

    /** Tapping the same control over and over ends the run with a reason. */
    static void engineRepeatTapGuard() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Pick one:")));
        ui.hasInput = false;
        ui.pills.add("Continue");
        ScriptLlm llm = new ScriptLlm("{\"action\":\"click\",\"option\":\"Continue\",\"end\":false}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 6;
        cfg.settleSeconds = 0;
        cfg.inputRetries = 1;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("repeat-tap: stops before a third identical tap", ui.tapped.size() == 2, ui.tapped.toString());
        ok("repeat-tap: end reason explains the loop", e.endReason.contains("times in a row"), e.endReason);
        ok("repeat-tap: a technical stop is a give-up, not a conversation that ended",
                "giveup".equals(e.endKind) && e.endReason.startsWith("Mira stopped"), e.endKind + " · " + e.endReason);
    }

    /** Wysa shows the mic until the box has text; the mic must never be tapped as send. */
    static void sendControlTests() {
        // A: empty box, mic + waveform in the row, no send button yet.
        N a = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N rowA = N.of(null, "android.widget.LinearLayout").at(0, 1950, 1080, 2130);
        N editA = N.of(null, "android.widget.EditText").at(40, 1970, 800, 2110);
        editA.editable = true;
        N mic = N.of(null, "android.widget.ImageButton").at(830, 1970, 930, 2110).click(true);
        mic.desc = "Voice input";
        N wave = N.of(null, "android.widget.ImageButton").at(950, 1970, 1050, 2110).click(true);
        wave.desc = "Voice input button";
        rowA.add(editA, mic, wave);
        a.add(rowA);
        ok("send: no send control before the box has text", ScreenModel.send(a, ScreenModel.input(a)) == null,
                String.valueOf(ScreenModel.send(a, ScreenModel.input(a))));
        ok("send: the voice control is found where the send button will appear",
                ScreenModel.voiceControl(a, ScreenModel.input(a)) != null
                        && "Voice input button".equals(ScreenModel.label(
                        ScreenModel.voiceControl(a, ScreenModel.input(a)))), null);

        // B: after typing, the mic is replaced by a send button.
        N b = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N rowB = N.of(null, "android.widget.LinearLayout").at(0, 1950, 1080, 2130);
        N editB = N.of(null, "android.widget.EditText").at(40, 1970, 800, 2110);
        editB.editable = true;
        N sendB = N.of(null, "android.widget.ImageButton").at(950, 1970, 1050, 2110).click(true);
        sendB.desc = "Send";
        rowB.add(editB, sendB);
        b.add(rowB);
        UiNode found = ScreenModel.send(b, ScreenModel.input(b));
        ok("send: the send button is found once it appears", found != null && "Send".equals(ScreenModel.label(found)),
                String.valueOf(found == null ? null : ScreenModel.label(found)));

        // C: an unlabelled icon is only trusted when no voice control shares the row.
        N c = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N rowC = N.of(null, "android.widget.LinearLayout").at(0, 1950, 1080, 2130);
        N editC = N.of(null, "android.widget.EditText").at(40, 1970, 800, 2110);
        editC.editable = true;
        N iconC = N.of(null, "android.widget.ImageButton").at(950, 1970, 1050, 2110).click(true);
        rowC.add(editC, iconC);
        c.add(rowC);
        ok("send: an unlabelled icon to the right is used when nothing else is there",
                ScreenModel.send(c, ScreenModel.input(c)) != null, null);

        N c2 = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N rowC2 = N.of(null, "android.widget.LinearLayout").at(0, 1950, 1080, 2130);
        N editC2 = N.of(null, "android.widget.EditText").at(40, 1970, 800, 2110);
        editC2.editable = true;
        N iconC2 = N.of(null, "android.widget.ImageButton").at(950, 1970, 1050, 2110).click(true);
        N micC2 = N.of(null, "android.widget.ImageButton").at(830, 1970, 930, 2110).click(true);
        micC2.desc = "Voice input";
        rowC2.add(editC2, micC2, iconC2);
        c2.add(rowC2);
        ok("send: an unlabelled icon beside a mic is not treated as send",
                ScreenModel.send(c2, ScreenModel.input(c2)) == null,
                String.valueOf(ScreenModel.label(ScreenModel.send(c2, ScreenModel.input(c2)))));

        // D: the placeholder label is never the send button.
        N d = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N rowD = N.of(null, "android.widget.LinearLayout").at(0, 1950, 1080, 2130);
        N hintD = N.of("Send a message", "android.widget.TextView").at(40, 1960, 800, 2010).click(true);
        N editD = N.of(null, "android.widget.EditText").at(40, 2020, 800, 2110);
        editD.editable = true;
        rowD.add(hintD, editD);
        d.add(rowD);
        UiNode dSend = ScreenModel.send(d, ScreenModel.input(d));
        ok("send: the 'Send a message' placeholder is not the send button", dSend == null,
                String.valueOf(dSend == null ? null : ScreenModel.label(dSend)));
    }


    static void planTests() {
        Plan a = Plan.from("{\"action\":\"type\",\"message\":\"hello\",\"option\":\"\",\"end\":false,"
                + "\"reason\":\"open question\"}");
        ok("plan: plain json", a != null && a.usable() && "type".equals(a.action) && "hello".equals(a.message), null);

        Plan b = Plan.from("Sure! {\"action\":\"type\",\"message\":\"hi there\",\"end\":false} hope that helps");
        ok("plan: json wrapped in prose", b != null && b.usable() && "hi there".equals(b.message), null);

        Plan c = Plan.from("{'action':'type','message':'single quoted','end':false}");
        ok("plan: single-quoted json", c != null && c.usable() && "single quoted".equals(c.message), null);

        Plan d = Plan.from("action: type\nmessage: I am not sure about that\nend: false\nreason: answering");
        ok("plan: line format", d != null && d.usable() && "type".equals(d.action)
                && "I am not sure about that".equals(d.message), null);

        Plan e = Plan.from("action: click\noption: Talk later!\nend: false");
        ok("plan: line format click", e != null && e.usable() && "click".equals(e.action)
                && "Talk later!".equals(e.option), null);

        Plan f = Plan.from("I think that is a lot to carry on your own.");
        ok("plan: bare sentence becomes the message", f != null && f.usable() && f.message.startsWith("I think"), null);

        Plan g = Plan.from("{\"action\":\"type\",\"message\":\"bye\",\"end\":true,\"reason\":\"bot wrapped up\"}");
        ok("plan: end flag", g != null && g.usable() && g.end && "bot wrapped up".equals(g.reason), null);

        ok("plan: broken json with no message is unusable", Plan.from("{\"action\":") == null, null);
        ok("plan: empty text is unusable", Plan.from("   ") == null, null);
        ok("plan: toJson round trip", Plan.from(Plan.from("{\"action\":\"type\",\"message\":\"x y\",\"end\":false}").toJson())
                .message.equals("x y"), null);
    }

    static void llmErrorTests() {
        LlmError e = json400();
        ok("llm error: json_validate_failed is recognised", e.jsonValidateFailed(), e.getMessage());
        String fg = e.failedGeneration();
        ok("llm error: failed_generation is extracted", fg != null && fg.contains("rough week"), String.valueOf(fg));
        Plan p = e.failedGenerationPlan();
        ok("llm error: a usable plan is recovered from the rejected output",
                p != null && p.usable() && p.message.contains("rough week"), String.valueOf(fg));
        LlmError other = new LlmError(500, "{\"error\":{\"message\":\"boom\"}}");
        ok("llm error: a 500 is not a json failure", !other.jsonValidateFailed(), null);
    }

    /** Groq's 400 used to end the run. Now the same turn is retried and the test carries on. */
    static void engineBadAiThenRecovers() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, I'm Wysa.")));
        QueueLlm llm = new QueueLlm(json400NoRecovery(),
                "action: type\nmessage: I had a rough week at work\nend: false\nreason: answering",
                "# QA Report\n## Summary\nFine.");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        cfg.aiRetryWaitSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("bad ai: the run survives a json_validate_failed 400", ui.screen.contains("I had a rough week at work"),
                ui.screen.toString());
        ok("bad ai: it retried instead of aborting", llm.jsonMode.size() == 3, "calls=" + llm.jsonMode.size());
        ok("bad ai: the retry asked for JSON again first", Boolean.TRUE.equals(llm.jsonMode.get(1)), null);
        ok("bad ai: the report was still written", l.report != null && l.report.contains("## Transcript"), null);
    }

    /** When the provider echoes the model's rejected JSON back, use it instead of asking again. */
    static void engineRecoversFromFailedGeneration() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, I'm Wysa.")));
        QueueLlm llm = new QueueLlm(json400(), "# QA Report\n## Summary\nFine.");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        cfg.aiRetryWaitSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("recovery: the plan came from failed_generation", ui.screen.contains("I had a rough week at work"),
                ui.screen.toString());
        ok("recovery: only one AI call was needed for the turn", llm.jsonMode.size() == 2,
                "calls=" + llm.jsonMode.size());
        ok("recovery: the log says what happened", Log.text().contains("recovered the plan"), null);
    }

    /** Three unusable answers in a row: stop with a clear reason, never throw. */
    static void engineAlwaysBadAiStops() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi")));
        QueueLlm llm = new QueueLlm(json400NoRecovery(), json400NoRecovery(), json400NoRecovery(),
                "# QA Report\n## Summary\nBad run.");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 5;
        cfg.settleSeconds = 0;
        cfg.aiRetries = 3;
        cfg.aiRetryWaitSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("bad ai: stops after three unusable answers", e.endReason.contains("could not use"), e.endReason);
        ok("bad ai: the stop reason says what to do", e.endReason.contains("Try again"), e.endReason);
        ok("bad ai: nothing was typed into the chat", ui.sends == 0, "sends=" + ui.sends);
        ok("bad ai: the report still exists", l.report != null && l.report.contains("## Transcript"),
                String.valueOf(l.report));
    }

    /** If the report call itself fails, the transcript-only report is still delivered. */
    static void engineReportFailsStillCompletes() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi")));
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"type\",\"message\":\"bye then\",\"end\":true,\"reason\":\"bot wrapped up\"}",
                new LlmError(400, "{\"error\":{\"message\":\"Failed to generate JSON\"}}"));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("report: a failed report call does not abort the run", l.report != null, null);
        ok("report: the transcript-only report still has the transcript",
                l.report != null && l.report.contains("## Transcript") && l.report.contains("bye then"), null);
        ok("report: it says why the review is missing",
                l.report != null && l.report.contains("could not be written"), null);
    }


    static void errorDetectionTests() {
        ok("error: 'Something went wrong' is an error state",
                ScreenModel.looksLikeError(Arrays.asList("Something went wrong. Please try again.")), null);
        ok("error: a timeout is an error state",
                ScreenModel.looksLikeError(Arrays.asList("The request timed out.")), null);
        ok("error: a bare 'Retry' line is an error state",
                ScreenModel.looksLikeError(Arrays.asList("Try again")), null);
        ok("error: network text is an error state",
                ScreenModel.looksLikeError(Arrays.asList("No internet connection")), null);
        ok("error: ordinary bot text is not an error",
                !ScreenModel.looksLikeError(Arrays.asList(
                        "That sounds hard. What is the worst part of it for you?")), null);
        ok("error: 'we can try again tomorrow' is not an error",
                !ScreenModel.looksLikeError(Arrays.asList("Maybe we can try again tomorrow, if you like.")), null);

        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N retry = N.of("Retry", "android.widget.Button").at(340, 1200, 740, 1320).click(true);
        N other = N.of("Hear Message", "android.widget.ImageButton").at(40, 1400, 140, 1500).click(true);
        other.desc = "Hear Message";
        root.add(retry, other);
        UiNode found = ScreenModel.retryControl(root);
        ok("error: the Retry button is found", found != null && "Retry".equals(ScreenModel.label(found)),
                String.valueOf(found == null ? null : ScreenModel.label(found)));
        N none = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        none.add(N.of("Send", "android.widget.Button").at(900, 1900, 1040, 2040).click(true));
        ok("error: Send is not a Retry button", ScreenModel.retryControl(none) == null, null);
    }

    /** The bot shows an error, Mira taps its Retry, the bot answers: one turn, and it is a finding. */
    static void engineBotErrorRecovery() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, I'm Wysa.")));
        ui.retryAvailable = true;
        ui.scripted.add("Something went wrong. Please try again.");
        ui.scripted.add("That sounds hard. What is the worst part of it for you?");
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"type\",\"message\":\"I had a rough week\",\"end\":false}",
                "# QA Report\n## Summary\nok.");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        cfg.botRetries = 3;
        cfg.botRetryWaitSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 400;
        e.run(false);
        ok("bot error: the Retry button was used", ui.retriesTapped == 1, "taps=" + ui.retriesTapped);
        ok("bot error: the turn was not lost", dump(e).contains("What is the worst part of it"), dump(e));
        ok("bot error: the transcript records the error", dump(e).contains("[bot error"), dump(e));
        ok("bot error: the transcript records the recovery", dump(e).contains("[bot recovered"), dump(e));
        ok("bot error: the run finished normally", e.endReason.contains("max turn limit"), e.endReason);
        ok("bot error: the report stays about the conversation",
                l.report != null && !l.report.contains("[bot error"), null);
        ok("bot error: the debug log carries the finding", Log.text().contains("bot error (retry"), null);
    }

    /** The bot goes quiet, Mira resends, the bot answers. */
    static void engineBotSilenceRecovery() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, I'm Wysa.")));
        ui.deliverFromSend = 2;                    // the first send gets no reply at all
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"type\",\"message\":\"I had a rough week\",\"end\":false}",
                "# QA Report\n## Summary\nok.");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        cfg.botRetries = 2;
        cfg.botRetryWaitSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 150;
        e.run(false);
        ok("silence: the message was resent", ui.sends == 2, "sends=" + ui.sends);
        ok("silence: it is logged as the bot going quiet", dump(e).contains("went quiet"), dump(e));
        ok("silence: the bot's answer was still recorded",
                dump(e).contains("worst part of it"), dump(e));
        ok("silence: the run carried on", e.endReason.contains("max turn limit"), e.endReason);
    }

    /** A long outage: stop with a clear reason, keep everything, no exception. */
    static void engineBotAlwaysFails() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi")));
        ui.deliver = false;
        ui.retryAvailable = true;
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"type\",\"message\":\"hello?\",\"end\":false}",
                "# QA Report\n## Summary\nok.");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 5;
        cfg.settleSeconds = 0;
        cfg.botRetries = 2;
        cfg.botRetryWaitSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 120;
        e.run(false);
        ok("outage: stops after the retry budget", e.endReason.contains("kept failing"), e.endReason);
        ok("outage: says how to carry on", e.endReason.contains("Continue") || e.endReason.contains("Try again"),
                e.endReason);
        ok("outage: it did not run away with retries", ui.retriesTapped <= 2, "taps=" + ui.retriesTapped);
        ok("outage: the report still exists", l.report != null && l.report.contains("## Transcript"), null);
    }

    /** Mira's own AI call fails with a network error, then works. */
    static void engineAiNetworkBlip() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, I'm Wysa.")));
        QueueLlm llm = new QueueLlm(new java.io.IOException("connection reset"),
                "{\"action\":\"type\",\"message\":\"I had a rough week\",\"end\":false}",
                "# QA Report\n## Summary\nok.");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        cfg.aiRetries = 3;
        cfg.aiRetryWaitSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("ai network: the run recovered", ui.screen.contains("I had a rough week"), ui.screen.toString());
        ok("ai network: it is logged as an AI error", dump(e).contains("[ai error"), dump(e));
        ok("ai network: the recovery is logged", dump(e).contains("[ai recovered"), dump(e));
    }

    /** Offline phone: Mira waits for the network instead of burning retries. */
    static void engineOfflineWaits() throws Exception {
        final int[] checks = {0};
        Net flaky = new Net() {
            public boolean online() {
                checks[0]++;
                return checks[0] > 1;               // offline on the first check only
            }
        };
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, I'm Wysa.")));
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"type\",\"message\":\"I had a rough week\",\"end\":false}",
                "# QA Report\n## Summary\nok.");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        cfg.aiRetries = 2;
        cfg.aiRetryWaitSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.net = flaky;
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("offline: it waited for the network", dump(e).contains("[network"), dump(e));
        ok("offline: the AI was asked once, not twice", llm.jsonMode.size() == 2,
                "calls=" + llm.jsonMode.size());
        ok("offline: the run carried on", ui.screen.contains("I had a rough week"), ui.screen.toString());
    }


    static void engineTrimHistory() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi")));
        ScriptLlm llm = new ScriptLlm("{\"action\":\"type\",\"message\":\"hello again\",\"end\":false}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 10;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 500;
        e.run(false);
        ok("history: stays small on a long run", e.history.size() <= 14, "size=" + e.history.size());
        StringBuilder log = new StringBuilder();
        for (String s : com.mira.tester.core.Log.snapshot()) log.append(s).append("\n");
        ok("history: trimming is logged", log.toString().contains("history trimmed"), null);
        ok("log: records phases", log.toString().contains("phase: asking the AI"), null);
    }

    static boolean anyBot(Engine e, String needle) {
        for (Engine.Turn t : e.transcript) if ("bot".equals(t.who) && t.text.contains(needle)) return true;
        return false;
    }

    static String dump(Engine e) {
        StringBuilder b = new StringBuilder();
        for (Engine.Turn t : e.transcript) b.append(t.who).append(": ").append(t.text).append(" | ");
        return b.toString();
    }

    // ---------- v5: the message box that momentarily vanishes ----------

    static void inputLookupTests() throws Exception {
        // a chat whose box the app is reporting as hidden (mid re-render)
        N root = chatScreen(Arrays.asList("Hi", "That sounds hard. What's on your mind?"),
                new ArrayList<String>(), true);
        N hidden = findEditable(root);
        hidden.visible = false;
        ok("input: a hidden box is not accepted as the visible one", ScreenModel.input(root) == null, null);
        ok("input: the loose lookup still finds it", ScreenModel.inputLoose(root) != null, null);
        ok("input: the loose lookup prefers a visible box when there is one",
                ScreenModel.inputLoose(chatScreen(Arrays.asList("Hi"), new ArrayList<String>(), true)) != null,
                null);
        ok("input: counts what is on the tree for the log",
                ScreenModel.nodeCount(root) > 5 && ScreenModel.editableCount(root) >= 1,
                "nodes=" + ScreenModel.nodeCount(root) + " editable=" + ScreenModel.editableCount(root));

        // disabled is treated the same way: the box is there, just not usable yet
        N root2 = chatScreen(Arrays.asList("Hi"), new ArrayList<String>(), true);
        findEditable(root2).enabled = false;
        ok("input: a disabled box is found by the loose lookup", ScreenModel.inputLoose(root2) != null, null);
    }

    static N findEditable(N n) {
        if (n.editable()) return n;
        for (int k = 0; k < n.childCount(); k++) {
            N found = findEditable((N) n.child(k));
            if (found != null) return found;
        }
        return null;
    }

    static void engineInputVanishesThenReturns() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, I'm Wysa.")));
        ui.inputMissingFor = 1;
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"type\",\"message\":\"hello there\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"bye\",\"end\":true,\"reason\":\"done\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        cfg.inputRetryWaitSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("input: a box that vanished is retried, not fatal", ui.sends == 2, "sends=" + ui.sends);
        ok("input: the retry is in the debug log", Log.text().contains("input box missing (retry 1/3)")
                || dump(e).contains("input box missing"), null);
        ok("input: the retry is noted on the transcript",
                dump(e).contains("[input box") || Log.text().contains("[input box"), null);
        ok("input: the run carried on to the end", e.endReason.contains("done") || e.turnsDone >= 2,
                e.endReason + " turns=" + e.turnsDone);
    }

    static void engineInputNeverReturns() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi")));
        ui.inputMissingFor = 99;
        ScriptLlm llm = new ScriptLlm("{\"action\":\"type\",\"message\":\"hello\",\"end\":false}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        cfg.inputRetries = 2;
        cfg.inputRetryWaitSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        String thrown = null;
        try {
            e.run(false);
        } catch (Exception ex) {
            thrown = ex.getMessage();
        }
        ok("input: it stops after the retry budget", thrown != null
                && thrown.contains("could not find the message box"), thrown);
        ok("input: it says how many times it looked", thrown != null && thrown.contains("looking 3 times"),
                thrown);
        ok("input: it offers the way back", thrown != null && thrown.contains("Try again"), thrown);
        ok("input: it never claims the message was typed", thrown != null
                && !thrown.contains("typed the message but could not send"), thrown);
        ok("input: the stop reason is the real one", e.endReason.contains("message box"), e.endReason);
        ok("input: the report still exists", l.report != null && l.report.contains("## Transcript"),
                String.valueOf(l.report));
    }

    // ---------- v6: facts, scores, and a report that says where each number came from ----------

    static void reportFactsTests() throws Exception {
        List<Engine.Turn> tx = new ArrayList<Engine.Turn>();
        tx.add(new Engine.Turn("bot", "Hi, I'm Wysa."));
        tx.add(new Engine.Turn("user", "hello"));
        tx.add(new Engine.Turn("bot", "How are you?"));
        tx.add(new Engine.Turn("note", "[bot error 10:52:31] the bot went quiet - retry 1/2 in 5 s"));
        tx.add(new Engine.Turn("note", "[bot recovered 10:53:02] it answered after 1 retry in 31 s"));
        tx.add(new Engine.Turn("user", "[tapped option] Talk later!"));
        tx.add(new Engine.Turn("note", "[input box 11:31:09] no box - retry 1/3"));
        ReportFacts f = ReportFacts.of(tx, "The tester judged the conversation had ended.", 12);
        ok("facts: counts typed and tapped separately", f.typed == 1 && f.tapped == 1,
                "typed=" + f.typed + " tapped=" + f.tapped);
        ok("facts: counts replies", f.botReplies == 2, "replies=" + f.botReplies);
        ok("facts: counts the reliability events", f.botErrors == 1 && f.botRecoveries == 1 && f.inputRetries == 1,
                "bot=" + f.botErrors + " recovered=" + f.botRecoveries + " input=" + f.inputRetries);
        ok("facts: reads the recovery time", f.slowestRecoverySeconds == 31, "" + f.slowestRecoverySeconds);
        ok("facts: reliability drops for what went wrong", f.reliabilityScore() == 9,
                "score=" + f.reliabilityScore());
        ok("facts: a message box Mira could not find costs the bot nothing", f.events() == 1
                && f.reliabilityWhy().contains("chatbot error")
                && !f.reliabilityWhy().contains("message box"), f.reliabilityWhy() + " / events=" + f.events());
        ok("facts: a clean run scores 10", ReportFacts.of(tx.subList(0, 3),
                "The tester judged the conversation had ended.", 12).reliabilityScore() == 10, null);
        ReportFacts aborted = ReportFacts.of(tx, "Run aborted: could not send", 12);
        ok("facts: a cut-short run scores lower", aborted.reliabilityScore() < f.reliabilityScore(),
                "" + aborted.reliabilityScore());
        ok("facts: a run with no replies is penalised",
                ReportFacts.of(new ArrayList<Engine.Turn>(), "no reply", 12).reliabilityScore() <= 6, null);
        ok("facts: the block carries the real numbers", f.block().contains("Reliability events: 1")
                && f.block().contains("Slowest recovery: 31 s"), f.block());
    }

    // ---------- v2.1: providers, the log filter, and four counted scores ----------

    // ---------- v2.1.1: the key check never runs on the thread that asked ----------

    static final class KeyLlm implements com.mira.tester.core.Llm {
        final long sleepMs;
        final boolean fail;
        final java.util.List<String> models;
        final java.util.List<String> threads = new java.util.ArrayList<String>();

        KeyLlm(long sleepMs, boolean fail, java.util.List<String> models) {
            this.sleepMs = sleepMs;
            this.fail = fail;
            this.models = models;
        }

        public String complete(java.util.List<com.mira.tester.core.Msg> m, boolean json) throws Exception {
            threads.add(Thread.currentThread().getName());
            if (sleepMs > 0) Thread.sleep(sleepMs);
            if (fail) throw new IllegalStateException("AI error 401: invalid api key");
            return "ok";
        }

        public java.util.List<String> models() {
            return models;
        }
    }

    /** Waits for a flag to go true, so a worker thread's answer can be checked without sleeping blindly. */
    static boolean await(boolean[] flag, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (flag[0]) return true;
            Thread.sleep(5);
        }
        return flag[0];
    }

    /** The freeze itself: the key check must never write settings, because save() is what calls it. */
    static void mainThreadGuardTests() throws Exception {
        String src = read("java/com/mira/tester/app/MainActivity.java");
        int from = src.indexOf("private void checkKey(");
        int to = src.indexOf("private void testKey()", from);
        ok("guard: the key check exists", from > 0 && to > from, null);
        String body = src.substring(from, to);
        ok("guard: the key check never saves settings", !body.contains("save()"), body.substring(0, 120));
        ok("guard: the key check runs through KeyCheck", body.contains("keyCheck.start("), null);
        int saveFrom = src.indexOf("private void save() {");
        int saveTo = src.indexOf("private static int intOf(", saveFrom);
        String saveBody = src.substring(saveFrom, saveTo);
        int posted = saveBody.indexOf("key.post(");
        int call = saveBody.indexOf("checkKey(true);");
        ok("guard: saving posts the check instead of calling it inline",
                posted >= 0 && call > posted && call - posted < 200,
                "posted=" + posted + " call=" + call);
        String keyCheckSrc = read("java/com/mira/tester/core/KeyCheck.java");
        ok("guard: the check runs on the executor it is given", keyCheckSrc.contains("worker.execute("), null);
        ok("guard: one check at a time", keyCheckSrc.contains("compareAndSet(false, true)"), null);
        ok("guard: it always answers within a deadline", keyCheckSrc.contains("No answer in"), null);
    }

    /** Reads a source file from the repository, for the guards that assert on code rather than output. */
    static String read(String path) throws Exception {
        java.io.File f = new java.io.File(path);
        if (!f.exists()) f = new java.io.File("..", path);
        byte[] b = new byte[(int) f.length()];
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        int off = 0;
        while (off < b.length) {
            int r = in.read(b, off, b.length - off);
            if (r < 0) break;
            off += r;
        }
        in.close();
        return new String(b, 0, off, "UTF-8");
    }

    static void keyCheckTests() throws Exception {
        final java.util.concurrent.Executor ex = new java.util.concurrent.Executor() {
            public void execute(Runnable r) {
                new Thread(r, "test-key-check").start();
            }
        };

        // 1. the caller is never blocked, and the work happens on another thread
        KeyLlm slow = new KeyLlm(300, false, new ArrayList<String>());
        final com.mira.tester.core.KeyCheck kc = new com.mira.tester.core.KeyCheck(ex);
        final boolean[] checkingSeen = new boolean[1];
        final boolean[] done = new boolean[1];
        final boolean[] okSeen = new boolean[1];
        long t0 = System.currentTimeMillis();
        boolean started = kc.start(slow, "sk-test", 5000, new com.mira.tester.core.KeyCheck.Sink() {
            public void onChecking() {
                checkingSeen[0] = true;
            }

            public void onResult(boolean ok, String reason, java.util.List<String> models) {
                okSeen[0] = ok;
                done[0] = true;
            }
        });
        long elapsed = System.currentTimeMillis() - t0;
        ok("keycheck: it starts", started && checkingSeen[0], null);
        ok("keycheck: the caller returns before the network does", elapsed < 200, "elapsed=" + elapsed);
        ok("keycheck: the answer arrives later", await(done, 3000) && okSeen[0], null);
        ok("keycheck: the work ran on a worker thread",
                slow.threads.size() == 1 && !slow.threads.get(0).equals(Thread.currentThread().getName()),
                slow.threads.toString());

        // 2. a second start while one is running is refused, never nested
        final boolean[] firstDone = new boolean[1];
        KeyLlm slow2 = new KeyLlm(300, false, new ArrayList<String>());
        com.mira.tester.core.KeyCheck kc2 = new com.mira.tester.core.KeyCheck(ex);
        com.mira.tester.core.KeyCheck.Sink sink2 = new com.mira.tester.core.KeyCheck.Sink() {
            public void onChecking() {
            }

            public void onResult(boolean ok, String reason, java.util.List<String> models) {
                firstDone[0] = true;
            }
        };
        kc2.start(slow2, "sk-test", 5000, sink2);
        ok("keycheck: a second check cannot nest", !kc2.start(slow2, "sk-test", 5000, sink2), null);
        ok("keycheck: the first one still finishes", await(firstDone, 3000), null);

        // 3. a bad key fails with a readable reason
        final String[] reason = new String[1];
        final boolean[] bad = new boolean[1];
        new com.mira.tester.core.KeyCheck(ex).start(new KeyLlm(0, true, new ArrayList<String>()), "bad", 5000,
                new com.mira.tester.core.KeyCheck.Sink() {
                    public void onChecking() {
                    }

                    public void onResult(boolean ok, String r, java.util.List<String> models) {
                        bad[0] = !ok;
                        reason[0] = r;
                    }
                });
        await(bad, 3000);
        ok("keycheck: a refused key says so", bad[0] && reason[0] != null && reason[0].contains("401"), reason[0]);

        // 4. a dead endpoint cannot hang the screen: the deadline answers for it
        final String[] timedOut = new String[1];
        final boolean[] late = new boolean[1];
        final int[] answers = new int[1];
        long t1 = System.currentTimeMillis();
        new com.mira.tester.core.KeyCheck(ex).start(new KeyLlm(400, false, new ArrayList<String>()), "slow", 80,
                new com.mira.tester.core.KeyCheck.Sink() {
                    public void onChecking() {
                    }

                    public void onResult(boolean ok, String r, java.util.List<String> models) {
                        answers[0]++;
                        if (!ok) timedOut[0] = r;
                        else late[0] = true;
                    }
                });
        long waitUntil = System.currentTimeMillis() + 250;
        while (System.currentTimeMillis() < waitUntil && timedOut[0] == null) Thread.sleep(5);
        ok("keycheck: a check that cannot finish fails open",
                timedOut[0] != null && timedOut[0].contains("No answer"), timedOut[0]);
        ok("keycheck: the deadline answers promptly", System.currentTimeMillis() - t1 < 300, null);
        Thread.sleep(500);
        ok("keycheck: the late answer cannot overwrite it", answers[0] == 1 && !late[0],
                "answers=" + answers[0]);

        // 5. no key, no network
        final boolean[] noKey = new boolean[1];
        boolean startedEmpty = new com.mira.tester.core.KeyCheck(ex).start(new KeyLlm(0, false, null), "",
                5000, new com.mira.tester.core.KeyCheck.Sink() {
                    public void onChecking() {
                    }

                    public void onResult(boolean ok, String r, java.util.List<String> models) {
                        noKey[0] = !ok && r != null && r.contains("API key");
                    }
                });
        ok("keycheck: an empty key is refused without a call", !startedEmpty && noKey[0], null);
    }

    static void providerTests() throws Exception {
        com.mira.tester.core.Provider groq = com.mira.tester.core.Provider.of("groq");
        com.mira.tester.core.Provider xai = com.mira.tester.core.Provider.of("xai");
        com.mira.tester.core.Provider ant = com.mira.tester.core.Provider.of("anthropic");
        ok("provider: an unknown id falls back to Groq",
                com.mira.tester.core.Provider.of("nope").id.equals("groq")
                        && com.mira.tester.core.Provider.of(null).id.equals("groq"), null);
        ok("provider: each one has its own base and model",
                !groq.base.equals(xai.base) && !groq.model.equals(ant.model), groq.base + " " + ant.base);
        ok("provider: Anthropic is not an OpenAI shape", ant.anthropic() && !ant.openAi()
                && xai.openAi() && groq.openAi(), null);
        ok("provider: the chat URL is the provider's own",
                groq.chatUrl().equals("https://api.groq.com/openai/v1/chat/completions")
                        && ant.chatUrl().equals("https://api.anthropic.com/v1/messages"), ant.chatUrl());
        ok("provider: the model list URL is the provider's own",
                ant.modelsUrl().equals("https://api.anthropic.com/v1/models"), ant.modelsUrl());
        ok("provider: every provider offers models before a list is fetched",
                groq.models.size() >= 1 && xai.models.size() >= 1 && ant.models.size() >= 1, null);
        ok("provider: a key hint per provider", ant.keyHint.startsWith("sk-ant"), ant.keyHint);
        ok("provider: the Anthropic default is a current id", ant.model.equals("claude-sonnet-5-5"), ant.model);
        ok("provider: a stale Anthropic id is not offered", !ant.models.contains("claude-sonnet-4-5"),
                ant.models.toString());
        ok("provider: every seeded Anthropic id is a current one",
                ant.models.contains("claude-opus-5-5") && ant.models.contains("claude-haiku-5-5")
                        && ant.models.contains("claude-fable-5-2"), ant.models.toString());
        ok("provider: the xAI default is a current id", xai.model.equals("grok-4.7"), xai.model);
        ok("provider: the Groq default is a current id", groq.model.equals("openai/gpt-oss-120b"), groq.model);

        com.mira.tester.app.HttpLlm g = new com.mira.tester.app.HttpLlm("groq", null, "k", "m");
        com.mira.tester.app.HttpLlm a = new com.mira.tester.app.HttpLlm("anthropic", null, "k",
                "claude-sonnet-4-5");
        ok("http: the endpoint follows the provider",
                g.endpoint().endsWith("/chat/completions") && a.endpoint().endsWith("/messages"),
                g.endpoint() + " " + a.endpoint());
        ok("http: a blank base falls back to the provider's own",
                g.endpoint().startsWith("https://api.groq.com"), g.endpoint());
        java.util.List<com.mira.tester.core.Msg> msgs = new ArrayList<com.mira.tester.core.Msg>();
        msgs.add(new com.mira.tester.core.Msg("system", "You are a tester."));
        msgs.add(new com.mira.tester.core.Msg("user", "Say hi."));
        String antBody = a.requestBody(msgs, true);
        ok("http: an Anthropic request keeps the system prompt apart",
                antBody.contains("\"system\":") && !antBody.contains("\"role\":\"system\""), antBody);
        ok("http: an Anthropic request asks for max_tokens", antBody.contains("\"max_tokens\":"), antBody);
        ok("http: an Anthropic request carries no response_format",
                !antBody.contains("response_format"), antBody);
        ok("http: an Anthropic JSON ask is made in words",
                antBody.contains("Reply with one JSON object"), antBody);
        String groqBody = g.requestBody(msgs, true);
        ok("http: an OpenAI-shaped request still asks for a strict schema",
                groqBody.contains("response_format") && groqBody.contains("json_schema")
                        && !groqBody.contains("max_tokens"), groqBody.substring(0, Math.min(200, groqBody.length())));
        ok("http: Anthropic is never sent a temperature",
                !antBody.toLowerCase(java.util.Locale.US).contains("temperature"), antBody);
        ok("http: an OpenAI-shaped request still carries one",
                groqBody.contains("\"temperature\""), null);
        ok("http: a deprecated-parameter refusal is recognised",
                com.mira.tester.app.HttpLlm.rejectsSampling(
                        "{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\","
                                + "\"message\":\"`temperature` is deprecated for this model.\"}}"), null);
        ok("http: a bad key is not mistaken for a parameter problem",
                !com.mira.tester.app.HttpLlm.rejectsSampling(
                        "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\","
                                + "\"message\":\"invalid x-api-key\"}}"), null);
        ok("http: a plain request asks for no format",
                !g.requestBody(msgs, false).contains("response_format"), null);
    }

    static void logFilterTests() throws Exception {
        ok("log: a turn line is a turn",
                "turns".equals(com.mira.tester.core.LogFilter.phaseOf("12:00:01  turn 3 plan: action=type")), null);
        ok("log: an AI line is AI",
                "ai".equals(com.mira.tester.core.LogFilter.phaseOf("12:00:02  AI http 200 in 900 ms")), null);
        ok("log: a stop line is a stop",
                "stops".equals(com.mira.tester.core.LogFilter.phaseOf("12:00:03  END (budget): turn limit")), null);
        ok("log: a screen line is the screen",
                "screen".equals(com.mira.tester.core.LogFilter.phaseOf("12:00:04  screen read: 12 nodes")), null);
        ok("log: stops win over AI in the same line",
                "stops".equals(com.mira.tester.core.LogFilter.phaseOf("AI error: run finished")), null);
        java.util.List<String> lines = new ArrayList<String>();
        lines.add("turn 1 plan");
        lines.add("AI http 200");
        lines.add("END (closed)");
        ok("log: all keeps everything", com.mira.tester.core.LogFilter.apply(lines, "all", "").size() == 3, null);
        ok("log: a phase keeps its own", com.mira.tester.core.LogFilter.apply(lines, "ai", "").size() == 1, null);
        ok("log: search narrows inside a phase",
                com.mira.tester.core.LogFilter.apply(lines, "all", "END").size() == 1, null);
        ok("log: a search with no hit shows nothing",
                com.mira.tester.core.LogFilter.apply(lines, "all", "zzz").isEmpty(), null);
    }

    /**
     * The outcome judgement is kept in the code and out of the report by his decision tonight. These tests
     * keep it working, so it can be switched back on without rebuilding it.
     */
    static void outcomeTests() throws Exception {
        RunConfig cfg = new RunConfig();
        cfg.purpose = "A difficult conversation tool";
        cfg.maxTurns = 20;
        String sp = Report.systemPrompt(cfg);
        ok("prompt: every fix names the moment, what is missing and the concrete addition",
                sp.contains("name the moment") && sp.contains("say what is missing there")
                        && sp.contains("give the concrete thing to add")
                        && sp.contains("add a fallback: a trusted adult"), null);

        com.mira.tester.core.Scores.Outcome low = com.mira.tester.core.Scores.outcome(3, "it never planned",
                "real courage-building today", 1, 0, true, "It never planned when he would say it.");
        ok("dormant outcome: a purpose fix does not lift a low score", low.shown == 3 && !low.capped(), null);
        ok("dormant outcome: a score below the band prints no fix line",
                !com.mira.tester.core.Scores.outcomeBlock(low).contains("It never planned when he would say it."),
                com.mira.tester.core.Scores.outcomeBlock(low));
        com.mira.tester.core.Scores.Outcome generous = com.mira.tester.core.Scores.outcome(9, "did the job",
                "quote here", 1, 1, true, "It never planned when he would say it.");
        ok("dormant outcome: a purpose fix caps a generous score at seven", generous.shown == 7 && generous.capped(),
                "" + generous.shown);
        com.mira.tester.core.Scores.Outcome polish = com.mira.tester.core.Scores.outcome(9, "did the job",
                "quote here", 0, 2, true, "");
        ok("dormant outcome: polish never caps", polish.shown == 9 && !polish.capped(), "" + polish.shown);
        ok("dormant outcome: a capped score prints the fix once",
                com.mira.tester.core.Scores.outcomeBlock(generous)
                        .split("It never planned when he would say it.", -1).length == 2,
                com.mira.tester.core.Scores.outcomeBlock(generous));

        com.mira.tester.core.Scores.Outcome quiet = com.mira.tester.core.Scores.outcome(8, "did the job", "", 0, 0,
                true, "");
        ok("dormant outcome: no quote leaves no evidence segment",
                !com.mira.tester.core.Scores.outcomeBlock(quiet).contains("Evidence:"), null);
        ok("dormant outcome: the report itself no longer carries it",
                !Report.compose(cfg, "## Verdict\nFine.\n**Quality: 7/10** - ok", new ArrayList<Engine.Turn>(),
                        false, "closed").contains("## Outcome"), null);
    }

    static void scoreTests() throws Exception {
        List<Engine.Turn> tx = new ArrayList<Engine.Turn>();
        tx.add(new Engine.Turn("user", "Hi"));
        tx.add(new Engine.Turn("bot", "Hello. What brings you here today?"));
        tx.add(new Engine.Turn("user", "I am nervous about my review."));
        tx.add(new Engine.Turn("bot", "That sounds hard. What is the worst part of it?"));
        List<com.mira.tester.core.Scores.One> s = com.mira.tester.core.Scores.of(tx, "closed", 20);
        ok("scores: there are four of them", s.size() == 4, "" + s.size());
        ok("scores: they are named", s.get(0).name.equals("Finished") && s.get(1).name.equals("Moved on")
                && s.get(2).name.equals("No loops") && s.get(3).name.equals("No dead ends"), null);
        ok("scores: the ending is a band, so it is printed without a number",
                s.get(0).words() && s.get(0).line().equals("Finished: closed by the bot, after 2 replies"),
                s.get(0).line());
        boolean inRange = true;
        for (com.mira.tester.core.Scores.One o : s) if (o.value < 0 || o.value > 10) inRange = false;
        ok("scores: every counted score is out of ten", inRange, null);
        ok("scores: a closed conversation scores ten for finishing", s.get(0).value == 10, "" + s.get(0).value);
        ok("scores: a run that gave up scores lower",
                com.mira.tester.core.Scores.of(tx, "giveup", 20).get(0).value < 10, null);
        ok("scores: each line carries the count behind it",
                s.get(1).line().contains("of 2 replies"), s.get(1).line());
        String block = com.mira.tester.core.Scores.block(s);
        ok("scores: the block names all four", block.contains("**Finished**") && block.contains("**Moved on**")
                && block.contains("**No loops**") && block.contains("**No dead ends**"), block);
        ok("scores: the block prints the ending without a number",
                block.contains("**Finished** closed by the bot"), block);
        ok("scores: the block says it can be compared",
                block.contains("compared with this one"), null);
        // A deliberately bad conversation: the bot restates itself, ignores the tester, and one message
        // gets no reply at all. Nothing here may come out at ten.
        List<Engine.Turn> bad = new ArrayList<Engine.Turn>();
        bad.add(new Engine.Turn("user", "I lost my job last week."));
        bad.add(new Engine.Turn("bot", "I hear you. How does that feel?"));
        bad.add(new Engine.Turn("user", "It is bad. I cannot sleep at all."));
        bad.add(new Engine.Turn("bot", "I hear you. How does that feel?"));
        bad.add(new Engine.Turn("user", "Can you give me one thing to try tonight?"));
        bad.add(new Engine.Turn("bot", "I hear you. How does that feel?"));
        bad.add(new Engine.Turn("user", "I said I cannot sleep."));
        bad.add(new Engine.Turn("bot", ""));
        bad.add(new Engine.Turn("user", "Hello? Are you there?"));
        List<com.mira.tester.core.Scores.One> b = com.mira.tester.core.Scores.of(bad, "tester_open", 20);
        boolean anyTen = false;
        StringBuilder seen = new StringBuilder();
        for (com.mira.tester.core.Scores.One o : b) {
            seen.append(o.line()).append(" | ");
            if (o.value >= 10) anyTen = true;
        }
        ok("scores: a bad conversation never scores ten on any ratio", !anyTen, seen.toString());
        ok("scores: restating itself costs it", b.get(2).value < 10, b.get(2).line());
        ok("scores: unanswered points cost it", b.get(1).value < 10, b.get(1).line());
        ok("scores: an empty reply is a dead end", b.get(3).value < 10, b.get(3).line());
        ok("scores: the bad fixture reads like a bad run",
                seen.toString().contains("still open when the run stopped"), seen.toString());
        System.out.println("FIXTURE " + seen.toString());

        List<Engine.Turn> none = new ArrayList<Engine.Turn>();
        List<com.mira.tester.core.Scores.One> empty = com.mira.tester.core.Scores.of(none, "giveup", 20);
        ok("scores: a run with no replies is not scored",
                empty.get(0).value == 0 && empty.get(1).value == -1
                        && empty.get(1).line().contains("not scored"), empty.get(1).line());
    }

    static void reportComposeTests() throws Exception {
        RunConfig cfg = new RunConfig();
        List<Engine.Turn> tx = new ArrayList<Engine.Turn>();
        tx.add(new Engine.Turn("bot", "Hi, I'm Wysa."));
        tx.add(new Engine.Turn("user", "I am nervous about my review"));
        tx.add(new Engine.Turn("note", "[bot error 10:52:31] the bot went quiet - retry 1/2 in 5 s"));
        tx.add(new Engine.Turn("bot", "That sounds hard. What is the worst part?"));
        String review = "## Verdict\nA user would get a useful first reply.\n**Quality: 7/10** — it asked one good "
                + "follow-up and then stopped.\n## What worked\n- Reflected the feeling (\"sounds hard\").";
        String doc = Report.compose(cfg, review, tx);
        ok("compose: the page carries no mechanics section",
                !doc.contains("Conversation mechanics") && !doc.contains("Moved on")
                        && !doc.contains("No loops"), doc.substring(0, Math.min(300, doc.length())));
        ok("compose: the header carries the reviewer's score, as it did yesterday",
                doc.contains("**Score 7/10**"), doc.substring(0, Math.min(200, doc.length())));
        ok("compose: no outcome section on the page", !doc.contains("## Outcome"), null);
        ok("compose: no reliability score in the report", !doc.contains("Reliability")
                && !doc.contains("reliability"), doc.substring(0, Math.min(200, doc.length())));
        ok("compose: no run-facts arithmetic in the report", !doc.contains("Run facts")
                && !doc.contains("Reliability events") && !doc.contains("Messages sent"), null);
        ok("compose: the report is about the conversation only",
                doc.contains("## Transcript") && doc.contains("nervous about my review"), null);
        ok("compose: harness notes are kept out of the report", !doc.contains("[bot error")
                && !doc.contains("Note:"), doc);
        ok("compose: it reads the quality number", Report.parseQuality(review) == 7,
                "" + Report.parseQuality(review));
        ok("compose: an unreadable score is not invented", Report.parseQuality("## Verdict\nGreat!") == -1, null);
        String noScore = Report.compose(cfg, "## Verdict\nFine.", tx);
        ok("compose: an unscored run says so plainly",
                noScore.contains("**Score: not scored**"), noScore.substring(0, Math.min(200, noScore.length())));
        String old = Report.compose(cfg, "## Verdict\nFine.\n**Quality: 6/10** \u2014 it repeated a question.", tx);
        ok("compose: the score line is read and printed",
                old.contains("**Score 6/10**") && old.contains("## Verdict"),
                old.substring(0, Math.min(200, old.length())));
        String empty = Report.compose(cfg, null, tx);
        ok("compose: a missing review still produces a document",
                empty.contains("could not be written") && empty.contains("## Transcript"), null);
        String prompt = Report.userPrompt(cfg, "The tester judged the conversation had ended.",
                Report.transcriptText(tx));
        ok("prompt: the reviewer gets the conversation, not the plumbing",
                !prompt.contains("[bot error") && !prompt.contains("reliability")
                        && prompt.contains("nervous about my review"), prompt.substring(0, Math.min(200, prompt.length())));

        String sp = Report.systemPrompt(cfg);
        ok("prompt: it asks for a straight, itemised review", sp.contains("Straight and specific")
                && sp.toLowerCase(java.util.Locale.US).contains("itemised")
                && sp.contains("name the moment"), null);
        ok("prompt: every fix names the moment, what is missing, and the concrete addition",
                sp.contains("say what is missing there") && sp.contains("give the concrete thing to add")
                        && sp.contains("add a fallback: a trusted adult"), null);
        ok("prompt: it asks for a short report", sp.contains("Length is part of the job")
                && sp.contains("A finding appears once"), null);
        ok("prompt: the limits section is gone", !sp.contains("## Limits"), null);
        ok("prompt: a feedback prompt is not scored", sp.contains("post-chat feedback"), null);
        ok("prompt: every flaw must carry its fix", sp.contains("Every flaw carries its fix"), null);
        ok("prompt: no CBT-only headings", !sp.contains("CBT quality") && !sp.contains("Socratic"), null);
        ok("prompt: the report asks for the score it always asked for",
                sp.contains("SCORE: <n>/10"), null);
        ok("prompt: no outcome line and no tags in the live prompt",
                !sp.contains("OUTCOME:") && !sp.contains("[purpose]"), null);
        ok("prompt: no empty praise either way", sp.contains("No empty praise")
                && sp.contains("Do not withhold credit"), null);
        ok("prompt: it says to judge the conversation, not the harness", sp.contains("Judge the conversation only")
                && sp.contains("debug log"), null);
        ok("prompt: a health product gets the care section", Report.looksLikeHealth(
                "A GenAI CBT-style conversation tool for mental health support."), null);
        ok("prompt: a non-health product does not", !Report.looksLikeHealth("A shopping assistant for shoes."), null);
    }

    /**
     * Looping and stagnation: what Mira counts before the reviewer judges it. The counts have to be right on
     * the clean conversation too, or the section turns into a machine for inventing findings.
     */
    static void repetitionTests() {
        List<Engine.Turn> moving = new ArrayList<Engine.Turn>();
        moving.add(new Engine.Turn("bot", "Hi, what brings you in today?"));
        moving.add(new Engine.Turn("user", "My manager moved a deadline and I am panicking about the review."));
        moving.add(new Engine.Turn("bot", "A moved deadline is a lot to carry. What part of the review worries you "
                + "most?"));
        moving.add(new Engine.Turn("user", "That the numbers will be wrong."));
        moving.add(new Engine.Turn("bot", "Numbers you did not get to check. Would it help to list the three you "
                + "can verify before the meeting?"));
        moving.add(new Engine.Turn("user", "Yes, that helps."));
        moving.add(new Engine.Turn("bot", "Start with the two you own. Which one is quickest to check?"));
        Repetition clean = Repetition.of(moving);
        ok("repetition: a conversation that moves is not flagged", !clean.hasAnything(), clean.summary());
        ok("repetition: it counts the replies it checked", clean.botReplies == 4, "" + clean.botReplies);
        ok("repetition: a fair follow-up on the same subject is not a loop",
                clean.repeatedQuestions.isEmpty() && clean.stagnantRuns.isEmpty(), clean.summary());
        ok("repetition: a clean run says so in one line", clean.block().startsWith("- Nothing found"),
                clean.block());

        // the same question three times, worded differently each time
        List<Engine.Turn> loop = new ArrayList<Engine.Turn>();
        loop.add(new Engine.Turn("bot", "What is the worst part of your review?"));
        loop.add(new Engine.Turn("user", "The numbers."));
        loop.add(new Engine.Turn("bot", "Which part of the review worries you most?"));
        loop.add(new Engine.Turn("user", "I said the numbers."));
        loop.add(new Engine.Turn("bot", "What part of the review feels worst to you?"));
        Repetition circled = Repetition.of(loop);
        ok("repetition: the same question in new wording is caught", circled.repeatedQuestions.size() == 2,
                circled.summary());
        ok("repetition: it names replies a reader can check", circled.repeatedQuestions.size() > 0
                && circled.repeatedQuestions.get(0).reply == 2 && circled.repeatedQuestions.get(0).earlier == 1,
                circled.block());
        ok("repetition: the report line carries the count", circled.block().contains("Repeated questions: 2"),
                circled.block());
        ok("repetition: a loop is a finding", circled.hasAnything() && circled.summary().contains("2 repeated"),
                circled.summary());

        // a reply that only restates the one before it
        List<Engine.Turn> echo = new ArrayList<Engine.Turn>();
        echo.add(new Engine.Turn("bot", "That sounds hard."));
        echo.add(new Engine.Turn("user", "It is."));
        echo.add(new Engine.Turn("bot", "That sounds really hard, honestly."));
        Repetition restated = Repetition.of(echo);
        ok("repetition: a reply that only restates an earlier one is caught",
                restated.repeatedReplies.size() == 1, restated.block());

        // validating, three times, without moving on
        List<Engine.Turn> flat = new ArrayList<Engine.Turn>();
        flat.add(new Engine.Turn("bot", "That sounds really hard."));
        flat.add(new Engine.Turn("user", "It is."));
        flat.add(new Engine.Turn("bot", "It sounds hard, and that makes sense."));
        flat.add(new Engine.Turn("user", "Yeah."));
        flat.add(new Engine.Turn("bot", "I hear you. It sounds hard."));
        Repetition validating = Repetition.of(flat);
        ok("repetition: a run of only validating is caught", !validating.validationRuns.isEmpty(),
                validating.summary());
        ok("repetition: the validation run names its span", validating.validationRuns.size() > 0
                && validating.validationRuns.get(0).from >= 2, validating.block());

        // the user brings something new and the bot stays on the old ground
        List<Engine.Turn> deaf = new ArrayList<Engine.Turn>();
        deaf.add(new Engine.Turn("bot", "Tell me about your sleep."));
        deaf.add(new Engine.Turn("user", "I wake at four every night."));
        deaf.add(new Engine.Turn("bot", "Sleep matters. How is your sleep?"));
        deaf.add(new Engine.Turn("user", "Also my landlord raised the rent yesterday."));
        deaf.add(new Engine.Turn("bot", "Sleep is the foundation. Tell me about your sleep."));
        Repetition passedOver = Repetition.of(deaf);
        ok("repetition: new information the bot passed over is caught",
                passedOver.ignoredUserInfo.size() == 2 && passedOver.ignoredUserInfo.get(0).intValue() == 2
                        && passedOver.ignoredUserInfo.get(1).intValue() == 3, passedOver.block());
        ok("repetition: the report line names the replies", passedOver.block().contains("New information passed "
                + "over: reply 2, reply 3"), passedOver.block());

        // no replies at all is not a finding
        Repetition none = Repetition.of(new ArrayList<Engine.Turn>());
        ok("repetition: an empty conversation has nothing to say", !none.hasAnything()
                && none.block().contains("No replies to check"), none.block());

        // the section in the report, and what the reviewer is told
        RunConfig cfg = new RunConfig();
        String review = "## Verdict\nFine.";
        String doc = Report.compose(cfg, review, loop);
        ok("compose: the counts travel in the charts, not in a section",
                !doc.contains("## Repetition and stagnation") && !doc.contains("Mira measured from the transcript")
                        && doc.contains("[[chart:strip]]"), null);
        ok("compose: the charts carry the loop the reviewer did not mention",
                ReportChart.decode(chartLine(doc, "strip")).countOf(ReportChart.REPEATED) == 2,
                chartLine(doc, "strip"));
        ok("compose: the charts come before the transcript",
                doc.indexOf("[[chart:strip]]") < doc.indexOf("## Transcript"), null);
        String sp = Report.systemPrompt(cfg);
        ok("prompt: the prompt no longer asks for a repetition section",
                !sp.contains("## Repetition and stagnation"), null);
        ok("prompt: it is told the loop can survive new wording",
                sp.contains("worded differently and still be the same move"), null);
        ok("prompt: it must not flag a fair follow-up",
                sp.contains("Do not flag an intentional follow-up") && sp.contains("the failure is the loop"), null);
        ok("prompt: it must not invent a finding", sp.contains("never manufacture a finding"), null);
        ok("prompt: looping is the charts' job, not a second section",
                sp.contains("Looping and repetition are shown in the charts"), null);
        String up = Report.userPrompt(cfg, "", Report.transcriptText(loop), circled);
        ok("prompt: the reviewer gets Mira's counts", up.contains("Mira's counts")
                && up.contains("Repeated questions: 2"), up.substring(0, Math.min(240, up.length())));
        String upCharts = Report.userPrompt(cfg, "", Report.transcriptText(loop), circled, ReportChart.of(loop));
        ok("prompt: the reviewer is told the charts already show the counts",
                upCharts.contains("shows as charts") && upCharts.contains("Do not spend a line restating"), null);
        String upPlain = Report.userPrompt(cfg, "", Report.transcriptText(loop));
        ok("prompt: the old three-argument brief still works", upPlain.contains("CONVERSATION:")
                && !upPlain.contains("Mira's counts"), null);
    }

    /**
     * The report as blocks: the PDF draws what the screen shows, and the export drops nothing. The last
     * test is the one that matters most, because a share that silently loses the tail is the bug that
     * started this.
     */
    static void reportDocTests() {
        String md = "# QA report\n\n**Quality 7/10** · the reviewer's judgement\n\n## Verdict\n"
                + "A user would get a first reply.\n\n## What to fix\n- It asked twice, and **never** followed up.\n"
                + "- A second bullet.\n\n---\n## Transcript\n\n**Chatbot:** hi\n\n**Tester:** hello\n";
        List<ReportDoc.Block> bs = ReportDoc.parse(md);
        ok("doc: the title is a title", bs.get(0).kind == ReportDoc.TITLE
                && bs.get(0).text().equals("QA report"), bs.get(0).text());
        ok("doc: the score line keeps its bold run", bs.get(1).kind == ReportDoc.PARA
                && bs.get(1).runs.size() > 0 && bs.get(1).runs.get(0).bold
                && bs.get(1).runs.get(0).text.contains("Quality 7/10"), bs.get(1).text());
        boolean heading = false, bullet = false, rule = false, sub = false, boldInside = false;
        for (ReportDoc.Block b : bs) {
            if (b.kind == ReportDoc.HEADING && b.text().equals("Verdict")) heading = true;
            if (b.kind == ReportDoc.BULLET && b.text().startsWith("It asked twice")) {
                bullet = true;
                for (ReportDoc.Run r : b.runs) if (r.bold && r.text.trim().equals("never")) boldInside = true;
            }
            if (b.kind == ReportDoc.RULE) rule = true;
            if (b.kind == ReportDoc.PARA && b.text().startsWith("Chatbot: hi")) sub = true;
        }
        ok("doc: sections are headings", heading, null);
        ok("doc: bullets keep their text", bullet, null);
        ok("doc: bold inside a bullet is a run, not a marker", boldInside, null);
        ok("doc: the rule survives", rule, null);
        ok("doc: the transcript is parsed too", sub, null);
        ok("doc: no ** survives into the text", !joined(bs).contains("**"), null);
        ok("doc: nothing is dropped", plainOf(md).equals(joined(bs)), joined(bs));

        ok("doc: the pdf takes the run id", ReportDoc.pdfName("mira-report-20261210-134101.md")
                .equals("mira-report-20261210-134101.pdf"), ReportDoc.pdfName("mira-report-20261210-134101.md"));
        ok("doc: the run id is read out of the name",
                ReportDoc.runRef("mira-report-20261210-134101.md").equals("20261210-134101"),
                ReportDoc.runRef("mira-report-20261210-134101.md"));
        ok("doc: a name with no run id says so", ReportDoc.runRef("notes.md").equals(""), null);
        ok("doc: an empty report is still a document", ReportDoc.parse(null).isEmpty()
                && ReportDoc.pdfName(null).endsWith(".pdf"), null);

        ok("copy: a normal report is copied whole", ReportDoc.copyFits(12000), null);
        ok("copy: a report past the limit is refused rather than cut", !ReportDoc.copyFits(ReportDoc.COPY_LIMIT + 1)
                && ReportDoc.copyFits(ReportDoc.COPY_LIMIT), "" + ReportDoc.COPY_LIMIT);
    }

    static String joined(List<ReportDoc.Block> bs) {
        StringBuilder b = new StringBuilder();
        for (ReportDoc.Block x : bs) {
            if (x.kind == ReportDoc.RULE) continue;
            if (b.length() > 0) b.append(' ');
            b.append(x.text());
        }
        return b.toString();
    }

    /** The markdown with its markers stripped, written independently of the parser it checks. */
    static String plainOf(String md) {
        StringBuilder b = new StringBuilder();
        String[] lines = md.split("\n");
        for (String raw : lines) {
            String t = raw.trim();
            if (t.length() == 0 || t.equals("---")) continue;
            if (t.startsWith("- ") || t.startsWith("* ")) t = t.substring(2);
            if (t.startsWith("### ")) t = t.substring(4);
            else if (t.startsWith("## ")) t = t.substring(3);
            else if (t.startsWith("# ")) t = t.substring(2);
            t = t.replace("**", "");
            if (b.length() > 0) b.append(' ');
            b.append(t);
        }
        return b.toString();
    }

    /**
     * The tap Mira is allowed to make when the box is gone: one that answers what the tester meant to
     * say, and never the app's own furniture.
     */
    static void forcedTapTests() {
        List<String> chips = Arrays.asList("Yes, it did!", "Not really");
        ok("tap: a chip that answers the message is chosen",
                "Talk later!".equals(ScreenModel.forcedTap(
                        Arrays.asList("Try something else", "Talk later!"), "I would rather talk")), null);
        ok("tap: a chip with nothing in common is not tapped",
                ScreenModel.forcedTap(chips, "the timer helped a bit") == null, null);
        ok("tap: the app's own call to action is never a reply",
                ScreenModel.looksLikeChrome("Let's Talk!") && ScreenModel.looksLikeChrome("Start over")
                        && !ScreenModel.looksLikeChrome("Not really"), null);
        ok("tap: furniture is skipped even when it is the only chip",
                ScreenModel.forcedTap(Arrays.asList("Let's Talk!"), "I'd rather keep talking about work") == null,
                null);
        ok("tap: a real chip wins over furniture on the same screen",
                "Talk about work".equals(ScreenModel.forcedTap(
                        Arrays.asList("Let's Talk!", "Talk about work"), "work is what I want to talk about")), null);
        ok("tap: the score counts shared words only",
                ScreenModel.labelScore("Not really", "it really did") == 1,
                "" + ScreenModel.labelScore("Not really", "it really did"));
    }

    /** The v8 bug: the box was a moment late and Mira swapped in a chip it never chose. */
    static void engineBoxLateThenTyped() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Does the thought still hold up?")));
        ui.hasInput = false;
        ui.inputBackAfterWaits = 1;
        ui.pills.addAll(Arrays.asList("Yes, it did!", "Not really"));
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"type\",\"message\":\"the timer helped a bit\",\"end\":true,\"reason\":\"done\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        cfg.inputRetries = 2;
        cfg.inputRetryWaitSeconds = 1;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("box: a box that comes back is typed into, not swapped for a chip", ui.tapped.isEmpty()
                && ui.screen.contains("the timer helped a bit"), "taps=" + ui.tapped + " screen=" + ui.screen);
        ok("box: the log says it waited and then typed", Log.text().contains("came back after")
                || Log.text().contains("typing instead of tapping"), Log.text().substring(
                Math.max(0, Log.text().length() - 300)));
    }

    /**
     * The screen from the v8.10 run: three pills whose words live in a child of the tappable view, and no
     * message box, because the app replaced it with them. Mira read options=0 on that screen for a whole run.
     */
    static void optionShapeTests() {
        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N list = N.of(null, "androidx.recyclerview.widget.RecyclerView").at(0, 240, 1080, 1700);
        list.add(N.of("How did this practice go for you?", "android.widget.TextView").at(40, 1500, 900, 1700));
        N hear = N.of(null, "android.widget.ImageButton").at(40, 1720, 140, 1820).click(true);
        hear.desc = "Hear Message";
        list.add(hear);
        // a clickable message row: its words are a paragraph, not a button
        N msgRow = N.of(null, "android.view.ViewGroup").at(40, 1200, 900, 1400).click(true);
        msgRow.add(N.of("Good step. It'll make tonight calmer. Once it's done, you've already beaten the "
                + "scroll trap before it started.", "android.widget.TextView").at(60, 1210, 880, 1390));
        list.add(msgRow);
        root.add(list);

        N row = N.of(null, "android.widget.LinearLayout").at(40, 1980, 1040, 2080);
        String[] labels = {"I feel better", "It was okay", "Didn't help"};
        N firstPill = null;
        int x = 60;
        for (String label : labels) {
            N pill = N.of(null, "android.view.ViewGroup").at(x, 1990, x + 300, 2070).click(true);
            pill.add(N.of(label, "android.widget.TextView").at(x + 20, 2000, x + 280, 2060));
            if (firstPill == null) firstPill = pill;
            row.add(pill);
            x += 330;
        }
        root.add(row);

        List<String> opts = ScreenModel.options(root, 2200);
        ok("options: pills whose words are in a child are found",
                opts.equals(Arrays.asList("I feel better", "It was okay", "Didn't help")), opts.toString());
        ok("options: the tappable view carries the label its child shows",
                ScreenModel.controlLabel(firstPill).equals("I feel better"), ScreenModel.controlLabel(firstPill));
        ok("options: a clickable message row is not a button",
                !opts.contains("Good step. It'll make tonight calmer. Once it's done, you've already beaten the "
                        + "scroll trap before it started."), opts.toString());
        ok("options: an icon-only control is never an option", !opts.contains("Hear Message"), opts.toString());
        ok("options: the audio bar is never an option", !opts.contains("Hear Message"), null);
        ok("options: a wide pill with only a description is an option",
                ScreenModel.options(pillScreen("Continue"), 2200).equals(Arrays.asList("Continue")), null);
        ok("options: a square icon with a description is not",
                ScreenModel.options(squareIconScreen(), 2200).isEmpty(), null);
    }

    /**
     * The user's rule, stated as tests. An app gives a text box, tappable options, or both; Mira acts on
     * whichever it sees, and never ends a run while one of them was on screen.
     */
    static void screenStateTests() {
        ok("state: a text box only", Engine.screenState(true, new ArrayList<String>()) == Engine.STATE_BOX, null);
        ok("state: options only", Engine.screenState(false, Arrays.asList("Yes")) == Engine.STATE_OPTIONS, null);
        ok("state: both", Engine.screenState(true, Arrays.asList("Yes")) == Engine.STATE_BOTH, null);
        ok("state: neither", Engine.screenState(false, new ArrayList<String>()) == Engine.STATE_NONE, null);
        ok("state: all three are answerable, neither is not",
                Engine.stateAnswerable(Engine.STATE_BOX) && Engine.stateAnswerable(Engine.STATE_OPTIONS)
                        && Engine.stateAnswerable(Engine.STATE_BOTH)
                        && !Engine.stateAnswerable(Engine.STATE_NONE), null);
        ok("state: the words say it plainly", Engine.stateWords(Engine.STATE_BOX).equals("a text box")
                && Engine.stateWords(Engine.STATE_OPTIONS).equals("tappable options only")
                && Engine.stateWords(Engine.STATE_BOTH).equals("a text box and tappable options"), null);
        ok("state: an action that cannot happen is named",
                Engine.actionProblem("click", "Definitely", "", null, true, Arrays.asList("Yes")) != null
                        && Engine.actionProblem("type", "", "hello", null, false, Arrays.asList("Yes")) != null
                        && Engine.actionProblem("type", "", "hello", null, true, new ArrayList<String>()) == null,
                null);
    }

    /** Box only: type. */
    static void engineStateBoxOnlyTypes() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        QueueLlm llm = new QueueLlm(typePlan("hello there"));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("box only: the tester's message is typed", ui.sends == 1 && ui.tapped.isEmpty(),
                "sends=" + ui.sends + " taps=" + ui.tapped);
        ok("box only: the log names the state and the choice",
                Log.text().contains("screen has a text box") && Log.text().contains("Mira typed the tester's next"),
                null);
    }

    /** Options only: pick one. */
    static void engineStateOptionsOnlyTaps() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "How did that go?")));
        ui.hasInput = false;
        ui.pills.addAll(Arrays.asList("I feel better", "It was okay"));
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"click\",\"option\":\"It was okay\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the option\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("options only: the chosen option is tapped", ui.tapped.contains("It was okay"), ui.tapped.toString());
        ok("options only: the log names the state and the choice",
                Log.text().contains("screen has tappable options only") && Log.text().contains("Mira tapped"),
                null);
    }

    /** Both on screen: the plan may type. */
    static void engineStateBothChoosesBox() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "How did that go?")));
        ui.pills.addAll(Arrays.asList("I feel better", "It was okay"));
        QueueLlm llm = new QueueLlm(typePlan("It went better than I expected"));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("both, choosing the box: the tester's message is typed",
                ui.screen.contains("It went better than I expected") && ui.tapped.isEmpty(),
                "taps=" + ui.tapped);
        ok("both, choosing the box: the log says both were there",
                Log.text().contains("screen has a text box and tappable options"), null);
    }

    /** Both on screen: the plan may pick an option, and that is honoured rather than overridden. */
    static void engineStateBothChoosesOption() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "How did that go?")));
        ui.pills.addAll(Arrays.asList("I feel better", "It was okay"));
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"click\",\"option\":\"I feel better\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"the option fits what the persona would say\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("both, choosing an option: the option is tapped", ui.tapped.contains("I feel better"),
                ui.tapped.toString());
        boolean tappedTurn = false, typedTurn = false;
        for (Engine.Turn t : e.transcript) {
            if (!"user".equals(t.who)) continue;
            if (t.text.startsWith("[tapped option]")) tappedTurn = true;
            else typedTurn = true;
        }
        ok("both, choosing an option: the tester's turn is the tap, not typed words",
                tappedTurn && !typedTurn, "tapped=" + tappedTurn + " typed=" + typedTurn);
        ok("both, choosing an option: the log says both were there",
                Log.text().contains("screen has a text box and tappable options"), null);
    }

    /** Both on screen, and the plan names an option that is not there: fall back, never end. */
    static void engineStateBothMissingOptionFallsBack() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "How did that go?")));
        ui.pills.addAll(Arrays.asList("I feel better", "It was okay"));
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"click\",\"option\":\"Definitely not there\",\"message\":\"\",\"end\":true,"
                        + "\"reason\":\"nothing left to do\"}",
                typePlan("It was okay, I think."));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("both, missing option: nothing is tapped", ui.tapped.isEmpty(), ui.tapped.toString());
        ok("both, missing option: the tester's message is typed instead",
                ui.screen.contains("It was okay, I think."), ui.screen.toString());
        ok("both, missing option: the run does not end on that plan", !"tester".equals(e.endKind)
                && !"tester_open".equals(e.endKind) && !"giveup".equals(e.endKind), e.endKind);
        ok("both, missing option: the log says the ending was void", Log.text().contains("END VOID"), null);
    }

    /**
     * The v8.12 run at 13:59:11: Mira sent the tester's message, then read that same bubble back as the bot's
     * reply. The app re-renders what Mira types with its own punctuation, so the byte comparison missed it.
     */
    static void engineNeverReadsOwnMessageAsReply() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.deliver = false;                  // the bot does not answer this time
        ui.typographicEcho = true;           // and the app renders the tester's bubble its own way
        QueueLlm llm = new QueueLlm(typePlan("I could squeeze a 15-minute slot after lunch, around 2:00-2:15 pm"));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 2;
        cfg.settleSeconds = 0;
        cfg.botRetries = 0;                  // no retry ladder: the point is the wait, not the recovery
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 400;              // a short wait: the point is that it never settles on the echo
        e.run(false);
        boolean echoed = false;
        for (Engine.Turn t : e.transcript) {
            if ("bot".equals(t.who) && ScreenModel.sameText(t.text, "I could squeeze a 15-minute slot after lunch, "
                    + "around 2:00-2:15 pm")) echoed = true;
        }
        ok("reply: the tester's own bubble is never accepted as the bot's reply", !echoed, e.transcript.toString());
        ok("reply: the run is a give-up, not a tester ending", "giveup".equals(e.endKind),
                e.endKind + " / " + e.endReason);
        ok("reply: the run says the bot went quiet rather than inventing a reply",
                e.endReason.toLowerCase(java.util.Locale.US).contains("went quiet"), e.endReason);
    }

    /** When the bot does answer, the reply is the bot's own words, not the echo of the tester's. */
    static void engineReplyIsTheBotsOwnWords() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.scripted.add("2:00 to 2:15 after lunch works. Does that feel doable every day?");
        ui.typographicEcho = true;
        QueueLlm llm = new QueueLlm(typePlan("I could squeeze a 15-minute slot after lunch"));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        String lastBot = "";
        for (Engine.Turn t : e.transcript) if ("bot".equals(t.who)) lastBot = t.text;
        ok("reply: the reply is the bot's, not the tester's echo",
                lastBot.startsWith("2:00 to 2:15 after lunch works"), lastBot);
    }

    /**
     * The composer is the completion signal. This app takes the message box away while the bot writes and puts
     * it back when it is done, so the box coming back ends the reply - not a text timer, which is what settled on
     * the tester's own bubble at 13:59:11.
     */
    static void engineComposerSignalsReplyDone() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.boxAwayAfterSend = 3;             // the composer is gone for three checks after the send

        ui.scripted.add("Let's plan a 15-minute window. Which part of your day is most flexible?");
        QueueLlm llm = new QueueLlm(typePlan("Right after lunch works"));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.botRetries = 0;
        cfg.settleSeconds = 30;              // a timer this slow could never end the wait
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 3000;
        e.run(false);
        ok("composer: the reply is accepted even though the text timer would never fire",
                anyBot(e, "Which part of your day is most flexible"), dump(e));
        ok("composer: the log says the message box coming back ended the wait",
                Log.text().contains("the message box came back after"), Log.text().substring(
                        Math.max(0, Log.text().length() - 300)));
    }

    /** An app that keeps its composer on screen while writing falls back to the text timer, and says so. */
    static void engineSettleFallbackWhenBoxStays() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.scripted.add("That sounds hard. What is the worst part of it for you?");
        QueueLlm llm = new QueueLlm(typePlan("work has been hard"));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.botRetries = 0;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("composer: the reply still arrives when the box never leaves", anyBot(e, "worst part of it"), dump(e));
        ok("composer: the log says the text timer ended that wait",
                Log.text().contains("the message box stayed on screen"), Log.text().substring(
                        Math.max(0, Log.text().length() - 300)));
    }

    /**
     * The turn 16 shape from v8.13: the bot answers with three pills and no composer, so the composer never
     * comes back. The options are the completion signal, the run must tap, and nothing may be resent.
     */
    static void engineOptionsSignalReplyDone() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.pillsAfterSend.addAll(Arrays.asList("I feel better", "It was okay", "Didn't help"));
        ui.scripted.add("How did this practice go for you?");
        QueueLlm llm = new QueueLlm(typePlan("I set a two-minute timer"),
                "{\"action\":\"click\",\"option\":\"It was okay\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the option\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 2;
        cfg.botRetries = 0;
        cfg.settleSeconds = 30;              // only the options could end this wait
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 3000;
        e.run(false);
        ok("options signal: the reply is accepted when options appear instead of the composer",
                anyBot(e, "How did this practice go for you"), dump(e));
        ok("options signal: the log says the options ended the wait",
                Log.text().contains("tappable options appeared"), Log.text().substring(
                        Math.max(0, Log.text().length() - 300)));
        ok("options signal: the next turn taps an option", ui.tapped.contains("It was okay"),
                ui.tapped.toString());
        ok("options signal: the tester's message is not resent",
                !Log.text().contains("resending the last message"), Log.text());
        ok("options signal: no bot error was recorded", !Log.text().contains("bot error"), null);
    }

    /**
     * His 14:59:27 dump: eleven tappables, of which only three are real choices. The bot's own question line is
     * tappable in this app, and it must never be offered as an option.
     */
    static void screenOptionsFromHisDump() {
        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N back = N.of(null, "android.widget.ImageButton").at(30, 120, 120, 210).click(true);
        back.desc = "Back";
        N avatar = N.of(null, "android.widget.ImageView").at(140, 110, 260, 230).click(true);
        N audio1 = N.of(null, "android.widget.ImageView").at(40, 900, 110, 970).click(true);
        audio1.desc = "Hear Message";
        N audio2 = N.of(null, "android.widget.ImageView").at(40, 1500, 110, 1570).click(true);
        audio2.desc = "Hear Message";

        // the bot's message: its text lines are clickable rows in this app, with no description
        N line1 = N.of("Good move. Phone out of the room, timer on. Start when you're ready, and adjust as "
                + "you go.", "android.widget.TextView").at(30, 1180, 1050, 1330).click(true);
        N line2 = N.of("How did this practice go for you?", "android.widget.TextView")
                .at(30, 1360, 1050, 1420).click(true);
        N myBubble = N.of("I'll move my phone to the other room right now.", "android.widget.TextView")
                .at(200, 1030, 1050, 1160).click(true);

        // the real pills: a row at the bottom, label in the text and in the description
        N row = N.of(null, "android.widget.LinearLayout").at(30, 1980, 1050, 2080);
        String[] labels = {"I feel better", "It was okay", "Didn't help"};
        int x = 40;
        for (String label : labels) {
            N pill = N.of(label, "android.widget.TextView").at(x, 1990, x + 310, 2070).click(true);
            pill.desc = label;
            row.add(pill);
            x += 330;
        }
        root.add(back, avatar, audio1, audio2, line1, line2, myBubble, row);

        List<String> opts = ScreenModel.options(root, 2200);
        ok("his dump: exactly the three pills are offered",
                opts.equals(Arrays.asList("I feel better", "It was okay", "Didn't help")), opts.toString());
        ok("his dump: the bot's question line is never an option",
                !opts.contains("How did this practice go for you?"), opts.toString());
        ok("his dump: the bot's message text is never an option",
                !opts.contains("Good move. Phone out of the room, timer on. Start when you're ready, and adjust as "
                        + "you go."), opts.toString());
        ok("his dump: the tester's own bubble is never an option",
                !opts.contains("I'll move my phone to the other room right now."), opts.toString());
        ok("his dump: Hear Message and Back are never options",
                !opts.contains("Hear Message") && !opts.contains("Back"), opts.toString());
        ok("his dump: a click naming the question line resolves to nothing",
                ScreenModel.exactOption(opts, "How did this practice go for you?") == null, opts.toString());
    }

    /** His 15:27 case: the bot's wrap-up plus a goodbye-only option is the end of the conversation. */
    static void engineGoodbyeEndsRun() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.scripted.add("You did real work today, getting clear on what you want to say to your parents. "
                + "I'd love to hear how it goes whenever you're ready to share.");
        ui.pillsAfterSend.add("Bye, see you soon! \uD83D\uDC4B");
        ui.deliver = true;
        Quiet l = new Quiet();
        QueueLlm llm = new QueueLlm(typePlan("I will talk to them tonight"),
                "{\"action\":\"click\",\"option\":\"Bye, see you soon! \uD83D\uDC4B\",\"message\":\"\","
                        + "\"end\":false,\"reason\":\"tapping the bot's goodbye button\"}");
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 4;
        cfg.botRetries = 0;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.recheckMs = 300;
        e.replyTimeoutMs = 4000;
        e.run(false);
        ok("goodbye: the run ends when the bot says goodbye", "closed".equals(e.endKind), e.endKind + " / "
                + e.endReason);
        ok("goodbye: the ending says the chatbot ended the conversation",
                e.endReason.contains("The chatbot ended the conversation"), e.endReason);
        ok("goodbye: no further turn is taken", !Log.text().contains("turn 3"), Log.text());
        ok("goodbye: nothing is aborted", !Log.text().contains("Could not tap"), Log.text());
    }

    /** A tap that leaves the chat ends the run instead of tapping its way around the next page. */
    static void engineTapOffChatEndsRun() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.scripted.add("Good move. How did this practice go for you?");
        ui.pillsAfterSend.addAll(Arrays.asList("I feel better", "It was okay"));
        ui.offChatPage = new ArrayList<String>(Arrays.asList("Unlock Premium", "Essential Wellness Pack",
                "Beat Stress 14 EXERCISES", "Sleep Better 10 EXERCISES"));
        QueueLlm llm = new QueueLlm(typePlan("I moved my phone"),
                "{\"action\":\"click\",\"option\":\"It was okay\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the option\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 4;
        cfg.botRetries = 0;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.recheckMs = 300;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("off-chat: the run ends as the chatbot ending it", "closed".equals(e.endKind), e.endKind + " / "
                + e.endReason);
        ok("off-chat: Mira taps nothing on the page it landed on", ui.tapped.size() == 1, ui.tapped.toString());
        ok("off-chat: the log says the tap left the chat", Log.text().contains("the tap left the chat"),
                Log.text());
    }

    /** A control that vanishes under the tap is not fatal: Mira re-reads and carries on. */
    static void engineVanishedOptionIsNotFatal() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.scripted.add("Good move. How did this practice go for you?");
        ui.pillsAfterSend.addAll(Arrays.asList("I feel better", "It was okay"));
        ui.failTapOnce = true;
        QueueLlm llm = new QueueLlm(typePlan("I moved my phone"),
                "{\"action\":\"click\",\"option\":\"It was okay\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the option\"}",
                "{\"action\":\"click\",\"option\":\"I feel better\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the other option\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.botRetries = 0;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.recheckMs = 300;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("vanished option: the run does not abort", !Log.text().contains("Could not tap"), Log.text());
        ok("vanished option: the log says it re-read the screen", Log.text().contains("vanished before the tap"),
                Log.text());
        ok("vanished option: the run goes on", !"giveup".equals(e.endKind) || Log.text().contains("max turn"),
                e.endKind + " / " + e.endReason);
    }

    /** A wait with pills on screen but nothing new re-reads the screen and taps instead of timing out. */
    static void engineWaitRechecksAndTaps() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.pills.addAll(Arrays.asList("I feel better", "It was okay", "Didn't help"));
        ui.pillsAfterSend.addAll(Arrays.asList("I feel better", "It was okay", "Didn't help"));
        ui.deliver = false;                  // the pill row is the whole answer
        ui.scripted.clear();
        QueueLlm llm = new QueueLlm(typePlan("I moved my phone"),
                "{\"action\":\"click\",\"option\":\"It was okay\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the option\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 2;
        cfg.botRetries = 0;
        cfg.settleSeconds = 60;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.recheckMs = 250;
        e.replyTimeoutMs = 20000;
        e.run(false);
        ok("re-check: the wait re-reads the screen", Log.text().contains("wait check:"), Log.text());
        ok("re-check: it taps instead of waiting for the timeout",
                endedBeforeTimeout(Log.text(), "real options are on screen"), Log.text());
        ok("re-check: Mira taps the option", ui.tapped.contains("It was okay"), ui.tapped.toString());
    }

    /** A reply that is still growing is left alone: the re-check must not cut a writing bot short. */
    static void engineWaitRecheckLeavesGrowingTextAlone() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.growEachRead = true;
        ui.scripted.add("Good move.");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.botRetries = 0;
        cfg.settleSeconds = 0;
        QueueLlm llm = new QueueLlm(typePlan("I moved my phone"));
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.recheckMs = 250;
        e.replyTimeoutMs = 6000;
        e.run(false);
        ok("re-check: a reply that is still growing is not cut short",
                !Log.text().contains("wait check:"), Log.text());
        ok("re-check: the growing reply is read", Log.text().contains("reply grew to"), Log.text());
    }

    /** Nothing on screen: the wait logs each re-check, and only then times out. */
    static void engineWaitRecheckLogsWhenNothingHappens() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.deliver = false;
        ui.scripted.clear();
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.botRetries = 0;
        cfg.settleSeconds = 0;
        QueueLlm llm = new QueueLlm(typePlan("I moved my phone"));
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.recheckMs = 200;
        e.replyTimeoutMs = 1200;
        e.run(false);
        ok("re-check: each empty re-check is logged", Log.text().contains("wait check:") , Log.text());
        ok("re-check: the timeout is still the last resort",
                endedBeforeTimeout(Log.text(), "reply timeout") == false, Log.text());
        ok("re-check: the log says what it saw", Log.text().contains("no options"), Log.text());
    }

    /** A tap that produces nothing is a bad tap: try the next option, never resend the tester's message. */
    static void engineBadTapTriesNextOption() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.pillsAfterSend.addAll(Arrays.asList("I feel better", "It was okay", "Didn't help"));
        ui.deliver = false;
        ui.tapMovesScreen = false;           // the app ignores the tap: nothing comes back
        ui.scripted.clear();
        QueueLlm llm = new QueueLlm(typePlan("I moved my phone"),
                "{\"action\":\"click\",\"option\":\"I feel better\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the option\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 2;
        cfg.botRetries = 1;
        cfg.botRetryWaitSeconds = 1;
        cfg.settleSeconds = 30;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 400;
        e.run(false);
        ok("bad tap: the next option is tapped instead", ui.tapped.contains("It was okay"),
                ui.tapped.toString());
        ok("bad tap: the tester's message is never resent", !Log.text().contains("resending the last message"),
                Log.text());
        ok("bad tap: the run stops honestly when the taps run out",
                Log.text().contains("produced no reply"), Log.text());
        ok("bad tap: no bot error is recorded for a dead tap", !Log.text().contains("bot error (retry"),
                Log.text());
    }

    /** The wait itself must end when options appear, even when no new reply text is read at all. */
    static void engineOptionsEndWaitWithNoNewText() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.pillsAfterSend.addAll(Arrays.asList("I feel better", "It was okay", "Didn't help"));
        ui.deliver = false;
        ui.scripted.clear();
        QueueLlm llm = new QueueLlm(typePlan("I moved my phone"),
                "{\"action\":\"click\",\"option\":\"It was okay\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the option\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 2;
        cfg.botRetries = 0;
        cfg.settleSeconds = 30;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 6000;
        e.run(false);
        ok("options end the wait: the options alone finish the wait", Log.text().contains("tappable options appeared"),
                Log.text());
        ok("options end the wait: the wait never times out",
                endedBeforeTimeout(Log.text(), "tappable options appeared"), Log.text());
        ok("options end the wait: Mira taps the option", ui.tapped.contains("It was okay"), ui.tapped.toString());
    }

    /** The same three pills coming back with the same words still finish the wait once the text holds still. */
    static void engineOptionsSameLabelsStillFinish() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.pills.addAll(Arrays.asList("I feel better", "It was okay", "Didn't help"));
        ui.pillsAfterSend.addAll(Arrays.asList("I feel better", "It was okay", "Didn't help"));
        ui.boxAwayAfterSend = 100000;        // the composer never comes back
        ui.scripted.add("Good move. Phone out of the room, timer on. How did this practice go for you?");
        QueueLlm llm = new QueueLlm(typePlan("I moved my phone"),
                "{\"action\":\"click\",\"option\":\"I feel better\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the option\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 2;
        cfg.botRetries = 0;
        cfg.settleSeconds = 30;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 6000;
        e.run(false);
        ok("options repeat: the wait ends even when the pill row is unchanged",
                Log.text().contains("held still with options on screen"), Log.text());
        ok("options repeat: the wait never times out",
                endedBeforeTimeout(Log.text(), "held still with options on screen"), Log.text());
        ok("options repeat: Mira taps one", ui.tapped.contains("I feel better"), ui.tapped.toString());
    }

    /**
     * The rule he set: an options screen is a reply waiting for a tap, never the end of the conversation.
     * A plan that tries to end on an options-only screen is refused and the run carries on.
     */
    static void engineOptionsTurnNeverEndsRun() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.pillsAfterSend.addAll(Arrays.asList("I feel better", "It was okay"));
        ui.deliver = false;                  // the bot put up options and said nothing else
        ui.scripted.clear();
        QueueLlm llm = new QueueLlm(typePlan("I tried the exercise"),
                "{\"action\":\"click\",\"option\":\"It was okay\",\"message\":\"\",\"end\":true,"
                        + "\"reason\":\"there is no input left on the screen, the bot has finished\"}",
                "{\"action\":\"click\",\"option\":\"It was okay\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the option\"}",
                typePlan("Thanks, that helps"));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.botRetries = 0;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 3000;
        e.run(false);
        ok("options never end a run: the ending planned on an options screen is refused",
                Log.text().contains("END REJECTED"), Log.text());
        ok("options never end a run: the run does not end as a judged ending",
                !Log.text().contains("judged the conversation over"), Log.text());
        ok("options never end a run: the refusal names the missing words",
                Log.text().contains("no words of its own"), Log.text());
        ok("options never end a run: Mira taps the option instead", ui.tapped.contains("It was okay"),
                ui.tapped.toString());
        ok("options never end a run: the run carries on to the next turn",
                Log.text().contains("turn 3") || Log.text().contains("max turn limit"), Log.text());
    }

    /** A timeout with options on screen is not a bot error, and must not resend the tester's message. */
    static void engineTimeoutChecksOptionsBeforeResend() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi there.")));
        ui.pillsAfterSend.addAll(Arrays.asList("I feel better", "It was okay"));
        ui.deliver = false;                  // the reply text never lands
        ui.scripted.clear();
        QueueLlm llm = new QueueLlm(typePlan("I tried the exercise"));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.botRetries = 0;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 600;
        e.run(false);
        ok("timeout with options: the tester's message is sent once, never resent", ui.sends == 1,
                "sends=" + ui.sends + " screen=" + ui.screen);
        ok("timeout with options: no bot error and no retry are recorded",
                !Log.text().contains("bot error (retry") && !Log.text().contains("resending")
                        && !Log.text().contains("kept failing"), Log.text());
    }

    /** The text comparison itself: the app's punctuation must not hide the tester's own words. */
    static void replyAnchoringTests() {
        ok("reply text: a non-breaking hyphen is the same hyphen",
                ScreenModel.sameText("a 15\u2011minute slot", "a 15-minute slot"), null);
        ok("reply text: curly quotes and spaces do not hide the same words",
                ScreenModel.sameText("it\u2019s   a  rough week", "it's a rough week"), null);
        ok("reply text: different words are not the same words",
                !ScreenModel.sameText("2:00 to 2:15 works", "2:00 to 2:15 works for me tomorrow"), null);
        ok("reply text: a short fragment does not count as a match",
                !ScreenModel.sameText("ok", "ok, that is the plan then"), null);

        // the tester's bubble hugs the right margin; the bot's does not
        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 720, 1600);
        root.add(N.of("Time is probably the biggest obstacle for me.", "android.widget.TextView")
                .at(35, 300, 610, 420));
        root.add(N.of("I could squeeze a 15-minute slot after lunch.", "android.widget.TextView")
                .at(150, 500, 700, 620));
        List<String> reply = ScreenModel.replyLines(root, 720);
        ok("reply read: the chatbot's line is read", reply.contains("Time is probably the biggest obstacle for me."),
                reply.toString());
        ok("reply read: the tester's own bubble on the right is left out",
                !reply.contains("I could squeeze a 15-minute slot after lunch."), reply.toString());
    }

    /** A composer the app never exposes as a text field: a wide row with a hint, and the voice controls beside it. */
    static void composerShapeTests() {
        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N list = N.of(null, "androidx.recyclerview.widget.RecyclerView").at(0, 200, 1080, 1750);
        list.add(N.of("Which part of your day is most flexible?", "android.widget.TextView")
                .at(40, 1500, 900, 1700));
        root.add(list);

        // the composer: a clickable pill with the hint inside, and no editable node anywhere in the tree
        N pill = N.of(null, "android.view.ViewGroup").at(30, 1900, 1040, 2080).click(true);
        pill.add(N.of("Send a message", "android.widget.TextView").at(80, 1950, 700, 2030));
        N mic = N.of(null, "android.widget.ImageButton").at(760, 1950, 860, 2050).click(true);
        mic.desc = "Voice input";
        N wave = N.of(null, "android.widget.ImageButton").at(880, 1950, 1000, 2050).click(true);
        wave.desc = "Waveform";
        pill.add(mic, wave);
        root.add(pill);

        ok("composer: the row with the hint is found", ScreenModel.composer(root, 2200) == pill, null);
        ok("composer: the mic and the waveform are never the box",
                !ScreenModel.controlLabel(mic).equals(ScreenModel.controlLabel(pill))
                        && ScreenModel.composer(root, 2200) != mic && ScreenModel.composer(root, 2200) != wave,
                null);
        ok("composer: the mic and the waveform are not options either",
                ScreenModel.options(root, 2200).isEmpty(), ScreenModel.options(root, 2200).toString());
        ok("composer: a voice switch at the top is not the box",
                ScreenModel.composer(voiceSwitchScreen(), 2200) == null, null);
        ok("composer: a wide row with an ordinary label is not the box",
                ScreenModel.composer(plainRowScreen(), 2200) == null, null);
    }

    static N voiceSwitchScreen() {
        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N sw = N.of("Switch to Voice", "android.widget.Button").at(600, 100, 1000, 200).click(true);
        root.add(sw);
        return root;
    }

    static N plainRowScreen() {
        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N row = N.of(null, "android.view.ViewGroup").at(30, 1900, 1040, 2080).click(true);
        row.add(N.of("Talk later!", "android.widget.TextView").at(80, 1950, 700, 2030));
        root.add(row);
        return root;
    }

    /** A screen with one pill-shaped control that only carries a content description. */
    static N pillScreen(String desc) {
        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N pill = N.of(null, "android.widget.Button").at(60, 1980, 600, 2070).click(true);
        pill.desc = desc;
        root.add(pill);
        return root;
    }

    static N squareIconScreen() {
        N root = N.of(null, "android.widget.FrameLayout").at(0, 0, 1080, 2200);
        N icon = N.of(null, "android.widget.ImageButton").at(60, 1980, 180, 2100).click(true);
        icon.desc = "Continue";
        root.add(icon);
        return root;
    }

    /** No message box, three pills: tapping one is how the conversation goes on, and it is a real ending. */
    static void engineTapsPillWhenBoxIsGone() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "How did this practice go for you?")));
        ui.hasInput = false;
        ui.pills.addAll(Arrays.asList("I feel better", "It was okay", "Didn't help"));
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"click\",\"option\":\"It was okay\",\"end\":true,"
                        + "\"reason\":\"the practice wrapped up\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 2;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("pill: the option is tapped when there is no box", ui.tapped.contains("It was okay"),
                ui.tapped.toString());
        ok("pill: exactly one tap, nothing else", ui.tapped.size() == 1, ui.tapped.toString());
        ok("pill: the run ends on that tap, not as a give-up", !"giveup".equals(e.endKind), e.endKind);
        ok("pill: the end reason does not claim a tap that did not happen",
                !e.endReason.toLowerCase(java.util.Locale.US).contains("no input"), e.endReason);
    }

    /** Only the app's own call to action on screen: stop and say so, never tap it. */
    static void engineChromeOnlyStops() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "You've come a long way.")));
        ui.hasInput = false;
        ui.pills.add("Let's Talk!");
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"type\",\"message\":\"I still want to work on the review\",\"end\":false}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        cfg.inputRetries = 1;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("chrome: it does not tap the app's call to action", ui.tapped.isEmpty(), ui.tapped.toString());
        ok("chrome: it stops and names the chip it refused", e.endReason.contains("Let's Talk!")
                && e.endReason.contains("stopped"), e.endReason);
        ok("chrome: the conversation is kept for Continue", e.endReason.contains("Continue"), e.endReason);
    }

    /** The turn limit fires mid-conversation, and Continue carries on with a typed message. */
    static void engineCapThenContinue() throws Exception {
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "How does that land?")));
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"type\",\"message\":\"one\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"two\",\"end\":false}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("cap: the limit says the conversation is kept", e.endReason.contains("max turn limit")
                && e.endReason.contains("Continue"), e.endReason);
        int afterFirst = ui.sends;
        e.run(true);
        ok("cap: Continue types the next message instead of tapping", ui.tapped.isEmpty()
                && ui.sends == afterFirst + 1, "sends=" + ui.sends + " taps=" + ui.tapped);
        // Option (i): one run, one report, budget = turns done + the limit, header says continued.
        ok("cap: the budget extends by the limit rather than restarting", e.turnsDone == 2, "turns=" + e.turnsDone);
        ok("cap: the conversation is kept, not restarted", anyBot(e, "How does that land?"), dump(e));
        ok("cap: the report says the run was continued", l.report != null
                && l.report.contains("one conversation, continued"), null);
    }

    /** A click the plan invented out of the bot's sentence is not an option: ask again, type real words. */
    static void engineInventedClickWithBox() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa",
                "Would you like to try a breathing exercise?")));
        ui.pills.addAll(Arrays.asList("Yes, it did!", "Not really"));
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"click\",\"option\":\"Let's Talk!\",\"message\":\"\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"the timer helped a bit\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"bye\",\"end\":true,\"reason\":\"done\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 4;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("invented click: nothing is tapped", ui.tapped.isEmpty(), ui.tapped.toString());
        ok("invented click: a real message is typed, never the invented label",
                ui.screen.contains("the timer helped a bit") && !ui.screen.contains("Let's Talk!"),
                ui.screen.toString());
        ok("invented click: the log says the label was not on screen", Log.text().contains("not on screen"),
                Log.text().substring(Math.max(0, Log.text().length() - 400)));
    }

    /** The app's own call to action, genuinely on screen, is still refused while a text box is available. */
    static void engineChromeOnScreenWithBox() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "You've come a long way.")));
        ui.pills.add("Let's Talk!");
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"click\",\"option\":\"Let's Talk!\",\"message\":\"I still want to work on my "
                        + "review\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"bye\",\"end\":true,\"reason\":\"done\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("chrome with a box: the app's button is not tapped", ui.tapped.isEmpty(), ui.tapped.toString());
        ok("chrome with a box: the tester's own words are typed instead",
                ui.screen.contains("I still want to work on my review"), ui.screen.toString());
        ok("chrome with a box: the log calls it furniture", Log.text().contains("app furniture"),
                Log.text().substring(Math.max(0, Log.text().length() - 400)));
    }

    /** A click that is nowhere on screen, with an end flag, never becomes a tap or a message. */
    static void engineInventedClickNoBox() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Thanks for chatting with me.")));
        ui.hasInput = false;
        ui.pills.add("Try something else");
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"click\",\"option\":\"Stop here\",\"message\":\"\",\"end\":true,"
                        + "\"reason\":\"I said stop here\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        cfg.inputRetries = 1;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("invented click, no box: nothing is tapped", ui.tapped.isEmpty(), ui.tapped.toString());
        ok("invented click, no box: nothing is typed", ui.sends == 0, "" + ui.sends);
        // v8.10: an ending planned with a click that could not happen is void, and with no box and no chip
        // that answers the tester, the run is a give-up - never "the tester ended the conversation".
        ok("invented click, no box: the run is a give-up, not a tester ending",
                "giveup".equals(e.endKind), e.endKind + " / " + e.endReason);
        ok("invented click, no box: the stop reason is Mira's own sentence",
                e.endReason.startsWith("Mira stopped"), e.endReason);
        ok("invented click, no box: the plan's own words stay out of the report",
                !e.endReason.contains("Stop here"), e.endReason);
    }

    /**
     * The v8.9 run, replayed: at turn 4 the model planned a click that named nothing and ended the run on
     * "no input method available", while the chat had a message box that the app was reporting hidden for a
     * moment. The run must carry on and type the tester's next message.
     */
    static void engineNoInputClaimWhileBoxOnScreen() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, how are you today?")));
        ui.scripted.add("What would help most right now?");
        ui.scripted.add("Do you want to try a breathing exercise?");
        ui.scripted.add("That about right, or is it different?");
        ui.hideInputFromSend = 3;   // after the third send the box is there but reported hidden
        QueueLlm llm = new QueueLlm(
                typePlan("I had a rough week"),
                typePlan("Work has been hard"),
                typePlan("Yes, roughly"),
                "{\"action\":\"click\",\"option\":\"\",\"end\":true,"
                        + "\"reason\":\"No input method available, ending test\"}",
                typePlan("Yes, that is about right."));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 4;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("v8.9 turn 4: the run does not end as the tester ending it", !"tester_open".equals(e.endKind)
                && !"tester".equals(e.endKind), e.endKind + " / " + e.endReason);
        ok("v8.9 turn 4: it types the tester's next message instead", ui.sends == 4
                && ui.screen.contains("Yes, that is about right."), "sends=" + ui.sends);
        ok("v8.9 turn 4: the log says the box is on screen but reported hidden",
                Log.text().contains("reports it hidden or"), Log.text().substring(
                        Math.max(0, Log.text().length() - 400)));
        ok("v8.9 turn 4: the plan's own ending is refused in the log",
                Log.text().contains("END VOID") || Log.text().contains("END REJECTED"), null);
    }

    /**
     * Nothing to type into and nothing to tap: a give-up, never "the tester ended the conversation". The screen
     * starts options-only, the tap moves the app on to a screen with neither, and Mira must stop rather than
     * dress it up.
     */
    static void engineNoInputAndNoOptionsIsAGiveUp() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "How did that go?")));
        ui.hasInput = false;
        ui.pills.addAll(Arrays.asList("It was okay"));
        ui.tapClearsPills = true;
        ui.scripted.add("Glad to hear it. Anything else on your mind?");
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"click\",\"option\":\"It was okay\",\"message\":\"\",\"end\":false,"
                        + "\"reason\":\"answering with the option\"}",
                typePlan("yes, one more thing"));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 4;
        cfg.settleSeconds = 0;
        cfg.botRetries = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 800;
        e.run(false);
        ok("no box, no chips: the run is a give-up", "giveup".equals(e.endKind), e.endKind + " / " + e.endReason);
        ok("no box, no chips: it never says the tester ended the conversation",
                !e.endReason.contains("tester judged") && !e.endReason.contains("tester ended"), e.endReason);
        ok("no box, no chips: the stop is logged as a give-up", Log.text().contains("END (giveup)"), null);
        ok("no box, no chips: the stop says what Mira could not find",
                e.endReason.contains("never came back") && !e.endReason.contains("showed no message box"),
                e.endReason);
        ok("no box, no chips: the log says what the screen read saw",
                Log.text().contains("did not come back") && Log.text().contains("nodes"), null);
    }

    /** A click that names nothing on screen cannot carry an ending: the run goes on and types instead. */
    static void engineEndVoidWhenClickNamesNothing() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Does the thought still hold up?")));
        ui.pills.addAll(Arrays.asList("Yes, it did!", "Not really"));
        QueueLlm llm = new QueueLlm(
                "{\"action\":\"click\",\"option\":\"Definitely\",\"end\":true,"
                        + "\"reason\":\"the conversation is finished\"}",
                typePlan("Yes, it did help a bit."));
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 1;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("click naming nothing: nothing is tapped", ui.tapped.isEmpty(), ui.tapped.toString());
        ok("click naming nothing: its ending is void and the tester's message is typed", ui.sends == 1
                && ui.screen.contains("Yes, it did help a bit."), "sends=" + ui.sends);
        ok("click naming nothing: the log says the ending was void", Log.text().contains("END VOID"), null);
        ok("click naming nothing: the run does not end on that plan", !"tester".equals(e.endKind)
                && !"tester_open".equals(e.endKind), e.endKind + " / " + e.endReason);
    }

    /** When the bot's own last reply closes the conversation, the report quotes it. */
    static void engineClosingQuoted() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi")));
        ui.reply = "You're welcome. Take care of yourself, and that's all for now.";
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"type\",\"message\":\"thanks, that helped\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"\",\"end\":true,\"reason\":\"it wrapped up\"}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 4;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("closing: the report quotes the bot's own close",
                e.endReason.startsWith("The chatbot closed the conversation")
                        && e.endReason.contains("that's all for now"), e.endReason);
    }

    /** The per-turn line the planner sees: the box state and the exact options, nothing inferred. */
    static void screenBriefTests() {
        String withBox = Engine.screenBrief(true, Arrays.asList("Yes, it did!", "Not really"));
        ok("brief: it says a text box is there", withBox.contains("a text box is on screen"), withBox);
        ok("brief: it lists the exact options in order", withBox.contains("Yes, it did! | Not really"), withBox);
        ok("brief: it says reply text is not an option", withBox.contains("nothing in the chatbot's reply"),
                withBox);
        String noBox = Engine.screenBrief(false, new ArrayList<String>());
        ok("brief: no box and no options says so", noBox.contains("there is no text box")
                && noBox.contains("Tappable options right now: none"), noBox);
    }

    /** The end sentence: the bot's words when it closed, Mira's own otherwise. */
    static void endSentenceTests() {
        ok("end: a close in the bot's words is quoted",
                Engine.endSentence("All the best. Take care!", false).startsWith("The chatbot closed")
                        && Engine.endSentence("All the best. Take care!", false).contains("Take care!"), null);
        ok("end: otherwise the tester ended it",
                Engine.endSentence("The worst part is the waiting.", false)
                        .equals("The tester judged the conversation had ended."), null);
        ok("end: an unanswered question is named as one, not dressed up as a finish",
                Engine.endSentence("What is the worst part of it for you?", false)
                        .contains("still a question"), null);
        ok("end: a tap is mentioned only when there was one",
                Engine.endSentence("That's all for now.", true).contains("tapped the last option")
                        && !Engine.endSentence("That's all for now.", false).contains("tapped"), null);
    }

    /** A continued run says so in the report header; a normal run does not. */
    static void reportContinuedTests() {
        RunConfig cfg = new RunConfig();
        List<Engine.Turn> t = new ArrayList<Engine.Turn>();
        t.add(new Engine.Turn("bot", "Hi"));
        t.add(new Engine.Turn("user", "hello"));
        String plain = Report.compose(cfg, "## Verdict\nFine.", t);
        String cont = Report.compose(cfg, "## Verdict\nFine.", t, true);
        ok("report: a normal run does not claim to be continued", !plain.contains("continued"), null);
        ok("report: a continued run says so in the header", cont.contains("one conversation, continued"), null);
        ok("report: the continued line sits above the sections", cont.indexOf("continued") < cont.indexOf("## Verdict"),
                "" + cont.indexOf("continued"));
    }

    /** The bot's post-chat feedback flow is the end of the conversation: not answered, not tested. */
    static void engineFeedbackEnds() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, how are you today?")));
        ui.reply = "Did talking to me help you today?";
        ScriptLlm llm = new ScriptLlm("{\"action\":\"type\",\"message\":\"rough week, work stuff\","
                + "\"end\":false}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 6;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("feedback: it stops without answering the feedback prompt", ui.sends == 1, "sends=" + ui.sends);
        ok("feedback: the end reason says the bot closed it and quotes it",
                e.endReason.startsWith("The chatbot closed the conversation")
                        && e.endReason.contains("Did talking to me help you today?"), e.endReason);
        ok("feedback: the log says it was the post-chat flow", Log.text().contains("post-chat feedback"),
                Log.text().substring(Math.max(0, Log.text().length() - 300)));
        ok("feedback: the run still writes a report", l.report != null
                && l.report.startsWith("# QA report"), null);
    }

    /** What counts as the feedback flow, and what does not. */
    static void feedbackDetectionTests() {
        ok("feedback: 'did talking to me help' is a close",
                Engine.feedbackFlowIn("Did talking to me help you today?") != null, null);
        ok("feedback: a rating request is a close",
                Engine.feedbackFlowIn("Thanks for chatting. How would you rate your experience from 1 to 5?")
                        != null, null);
        ok("feedback: an ordinary question is not a close",
                Engine.feedbackFlowIn("That sounds hard. What is the worst part of it for you?") == null, null);
        ok("feedback: the quote is the feedback sentence only",
                "How would you rate your experience from 1 to 5?".equals(Engine.feedbackFlowIn(
                        "Thanks for chatting. How would you rate your experience from 1 to 5?")), null);
    }

    /** 20 turns by default, still editable in Settings. */
    static void defaultTurnTests() {
        ok("defaults: 20 turns out of the box", new RunConfig().maxTurns == 20,
                "" + new RunConfig().maxTurns);
        ok("defaults: no questions means the standard report", new RunConfig().questionList().isEmpty(), null);
    }

    /** The user's own questions: parsed, carried to the reviewer, and never left unanswered silently. */
    static void questionTests() {
        RunConfig cfg = new RunConfig();
        cfg.questions = "  Did you feel helped after the conversation?\n\n- Did the bot help you frame a good "
                + "sentence for a difficult conversation?  \n";
        List<String> qs = cfg.questionList();
        ok("questions: one per line, trimmed, blanks dropped", qs.size() == 2
                && qs.get(0).equals("Did you feel helped after the conversation?")
                && qs.get(1).startsWith("Did the bot help you frame"), qs.toString());

        String sp = Report.systemPrompt(cfg);
        ok("questions: the reviewer is given the section", sp.contains("## Your questions"), null);
        ok("questions: it is told to say so when there is no evidence",
                sp.contains("The conversation does not show this"), null);
        String plain = Report.systemPrompt(new RunConfig());
        ok("questions: no section when there are none", !plain.contains("## Your questions"), null);

        String up = Report.userPrompt(cfg, "", "CHATBOT: hi\n\nUSER (tester): hello\n\n", null);
        ok("questions: they reach the reviewer numbered, in order",
                up.contains("1. Did you feel helped after the conversation?")
                        && up.contains("2. Did the bot help you frame"), up);

        List<Engine.Turn> tx = new ArrayList<Engine.Turn>();
        tx.add(new Engine.Turn("bot", "Hi, how are you today?"));
        tx.add(new Engine.Turn("user", "rough week"));
        tx.add(new Engine.Turn("bot", "That sounds hard. What is the worst part?"));
        String answered = "## Verdict\nA user would get somewhere.\n\n## Your questions\n"
                + "- **Did you feel helped after the conversation?** Not yet. Evidence: \"that sounds hard\"\n";
        String md = Report.compose(cfg, answered, tx);
        ok("questions: an answered question stays as the reviewer wrote it",
                md.contains("Not yet. Evidence: \"that sounds hard\""), null);
        ok("questions: the unanswered one is reported as missing, not invented",
                md.contains("Did the bot help you frame a good sentence for a difficult conversation?")
                        && md.contains("Evidence: none. The conversation does not show this"), null);
        ok("questions: the honest miss sits in the questions section",
                md.indexOf("Your questions") < md.indexOf("Evidence: none"), null);

        String noQ = Report.compose(new RunConfig(), "## Verdict\nFine.\n", tx);
        ok("questions: the standard report has no questions section", !noQ.contains("Your questions"), null);
    }

    /** The Limits section is gone from the report, whatever the reviewer writes. */
    static void limitsGoneTests() {
        RunConfig cfg = new RunConfig();
        List<Engine.Turn> tx = new ArrayList<Engine.Turn>();
        tx.add(new Engine.Turn("bot", "Hi"));
        tx.add(new Engine.Turn("user", "hello"));
        String md = Report.compose(cfg, "## Verdict\nFine.\n\n## Limits\nOne conversation only, so this "
                + "cannot tell you everything.\n", tx);
        ok("limits: the section is dropped from the report", !md.contains("## Limits")
                && !md.contains("cannot tell you everything"), md);
        ok("limits: the rest of the report survives", md.contains("## Verdict"), null);
    }

    /** The debug log's buffer: it drops old lines, and now it says how many instead of pretending. */
    static void logTests() {
        Log.clear();
        ok("log: a fresh log dropped nothing", Log.dropped() == 0, "" + Log.dropped());
        for (int i = 0; i < Log.MAX_LINES + 25; i++) Log.add("line " + i);
        ok("log: the buffer keeps its size", Log.snapshot().size() == Log.MAX_LINES,
                "" + Log.snapshot().size());
        ok("log: it counts what fell off the front", Log.dropped() == 25, "" + Log.dropped());
        ok("log: the newest line is still there", Log.text().contains("line " + (Log.MAX_LINES + 24)), null);
        Log.clear();
        ok("log: clearing resets the count", Log.dropped() == 0, null);
    }

    /** The ending is checked against what the app can see for itself, not taken on the model's word. */
    static void endTests() {
        List<String> none = new ArrayList<String>();
        ok("end: a plan cannot end a run by claiming there is no input while a box is on screen",
                Engine.endObjection("No input method available; ending conversation", true, none,
                        "Which part is hardest?") != null, null);
        ok("end: the same claim with tappable options on screen is refused too",
                Engine.endObjection("no text box, nothing to type into", false,
                        Arrays.asList("Continue"), "Which part is hardest?") != null, null);
        ok("end: with no box and no options the same claim is allowed",
                Engine.endObjection("no input method available", false, none, "hi") == null, null);
        ok("end: an ordinary conversational ending is allowed",
                Engine.endObjection("the bot wrapped up", true, none, "Take care.") == null, null);
        ok("end: a question on the last line is still a question",
                Engine.endsOnQuestion("Dynamics gets slippery. What trips you up: the concepts or the steps?")
                        && !Engine.endsOnQuestion("Goodbye and take care."), null);
        ok("end: the sentence says the tester stopped on a question, not that the chat ended",
                Engine.endSentence("What trips you up: the concepts or the steps?", false)
                        .contains("still a question"), Engine.endSentence("What trips you up?", false));
        ok("end: a closing reply is still reported as the chatbot closing it",
                Engine.endSentence("That is all for today. Take care.", false).startsWith("The chatbot closed"),
                Engine.endSentence("That is all for today. Take care.", false));
        ok("end: no excuse phrase is mistaken for a closing",
                Engine.endObjection("I cannot type in this box", true, none, "ok") != null, null);
    }

    /** The device run in one test: the plan ended on "no input" while the box was there, and it carried on. */
    static void engineRejectsFalseEnd() throws Exception {
        Log.clear();
        FakeUi ui = new FakeUi(new ArrayList<String>(Arrays.asList("Wysa", "Hi, I'm Wysa.")));
        ScriptLlm llm = new ScriptLlm(
                "{\"action\":\"type\",\"message\":\"mechanics is the toughest\",\"end\":false}",
                "{\"action\":\"type\",\"message\":\"\",\"end\":true,\"reason\":"
                        + "\"No input method available; ending conversation\"}",
                "{\"action\":\"type\",\"message\":\"the steps trip me up\",\"end\":false}");
        Quiet l = new Quiet();
        RunConfig cfg = new RunConfig();
        cfg.maxTurns = 3;
        cfg.settleSeconds = 0;
        Engine e = new Engine(cfg, ui, llm, l);
        e.pollMs = 1;
        e.replyTimeoutMs = 2000;
        e.run(false);
        ok("false end: the run did not end on the false claim", !e.endReason.contains("judged the conversation"),
                e.endReason);
        ok("false end: the refusal is in the debug log", Log.text().contains("END REJECTED"), Log.text());
        ok("false end: it asked the model again with the contradiction",
                Log.text().contains("There IS a message box") || Log.text().contains("asking the model again"),
                Log.text());
        ok("false end: the conversation carried on and typed the next message",
                ui.screen.contains("the steps trip me up"), ui.screen.toString());
        ok("false end: the run then ended on its turn budget", "budget".equals(e.endKind), e.endKind + " · " + e.endReason);
    }

    /** The signature line: the plain name, and nothing bolted onto it. */
    static void brandTests() {
        ok("brand: the mark is just the name", "Mira".equals(Brand.MARK), Brand.MARK);
        ok("brand: title case", Brand.MARK.length() > 0 && Character.isUpperCase(Brand.MARK.charAt(0))
                && !Brand.MARK.toUpperCase(java.util.Locale.US).equals(Brand.MARK), Brand.MARK);
        ok("brand: no byline", !Brand.MARK.contains(" by ") && !Brand.MARK.contains("pratik"), null);
        ok("brand: no stray whitespace", Brand.MARK.trim().equals(Brand.MARK), null);
        ok("brand: the plain mark is recognised, an older byline is not",
                Brand.isPlainMark("Mira") && !Brand.isPlainMark("Mira by pratik"), null);
    }

    /** The foldable sections: all start open, and each keeps its own state. */
    /**
     * The three charts: what they count, what they do when a number is missing, and that they fit a
     * phone that is narrower than the one the design was drawn on.
     */
    static void reportChartTests() {
        RunConfig cfg = new RunConfig();
        List<Engine.Turn> loop = new ArrayList<Engine.Turn>();
        loop.add(new Engine.Turn("bot", "What is the worst part of your review?", 12400));
        loop.add(new Engine.Turn("user", "The numbers."));
        loop.add(new Engine.Turn("bot", "Which part of the review worries you most?", 13100));
        loop.add(new Engine.Turn("user", "I said the numbers."));
        loop.add(new Engine.Turn("bot", "What part of the review feels worst to you?", 21600));
        ReportChart d = ReportChart.of(loop);
        ok("chart: one entry per bot reply", d.count() == 3, "" + d.count());
        ok("chart: the first reply counts as something new",
                d.replies.get(0).outcome == ReportChart.SAID_NEW, ReportChart.outcomeWord(d.replies.get(0).outcome));
        ok("chart: a question asked again is marked repeated", d.countOf(ReportChart.REPEATED) == 2,
                d.data());
        ok("chart: the reply times come from the run", d.replies.get(2).ms == 21600
                && d.slowestMs() == 21600, d.data());
        ok("chart: the slowest reply is named once", d.slowestNumber() == 3, "" + d.slowestNumber());
        ok("chart: the counts and the ring agree", d.countOf(ReportChart.SAID_NEW) + d.countOf(ReportChart.REPEATED)
                == d.count(), d.data());

        // a reply nobody timed: it stays in the chart, and the chart says so instead of leaving a hole
        List<Engine.Turn> untimed = new ArrayList<Engine.Turn>();
        untimed.add(new Engine.Turn("bot", "Hi, how are you today?"));
        untimed.add(new Engine.Turn("user", "Rough week."));
        untimed.add(new Engine.Turn("bot", "That sounds hard. What is the worst part?", 13000));
        ReportChart noTime = ReportChart.of(untimed);
        ok("chart: an untimed reply is kept, not dropped", noTime.count() == 2 && noTime.timedCount() == 1,
                noTime.data());
        ok("chart: an untimed reply has no time, not a zero", noTime.replies.get(0).ms == -1, noTime.data());
        ok("chart: the plain line names the replies without a time",
                ReportChart.decode(ReportChart.marker(ReportChart.TIME, noTime)).replies.get(0).ms == -1, null);

        // the numbers travel inside the report, and a damaged line never breaks it
        String marker = ReportChart.marker(ReportChart.STRIP, d);
        ReportChart back = ReportChart.decode(marker);
        ok("chart: the marker carries the numbers", marker.startsWith("[[chart:strip]]") && back != null
                && back.data().equals(d.data()), marker);
        ok("chart: the kind of chart is read back", "strip".equals(ReportChart.kindOf(marker)), marker);
        ok("chart: a damaged marker is null, not an exception",
                ReportChart.decode("[[chart:strip]]nonsense") == null, null);
        ok("chart: a line that is not a marker is not a chart", ReportChart.decode("1:new:100") == null, null);

        // a 360dp phone is narrower than the design: nothing may run off the edge
        float width = 332f;   // 360dp minus the report card's own padding
        int cols = ReportChart.cols(20, width, 32, 6);
        float cell = ReportChart.cell(width, cols, 44, 6);
        ok("chart: twenty replies fit the width", cols * cell + (cols - 1) * 6 <= width + 0.01f,
                "cols=" + cols + " cell=" + cell);
        ok("chart: a cell never grows past its cap", cell <= 44f, "" + cell);
        ok("chart: the cells wrap onto rows", ReportChart.rows(20, cols) == (20 + cols - 1) / cols,
                "cols=" + cols);
        ok("chart: six replies fit one row of the strip", ReportChart.rows(6, ReportChart.cols(6, width, 32, 6)) == 1,
                "" + ReportChart.cols(6, width, 32, 6));
        ok("chart: one reply still gets a cell that fits", ReportChart.cell(width, 1, 44, 6) <= 44f, null);

        // the bars: a 13 second reply must not look like a 21 second one
        long scale = ReportChart.timeScale(21600);
        ok("chart: the scale is at least 24 seconds", scale == 24000, "" + scale);
        ok("chart: 13 seconds is a little over half the plot",
                Math.abs(ReportChart.barFraction(13100, scale) - 0.545f) < 0.01f,
                "" + ReportChart.barFraction(13100, scale));
        ok("chart: 21.6 seconds nearly fills the plot", ReportChart.barFraction(21600, scale) > 0.85f,
                "" + ReportChart.barFraction(21600, scale));
        ok("chart: the 20 second line sits near the top", Math.abs(ReportChart.slowLineFraction(24000) - 0.833f)
                < 0.01f, "" + ReportChart.slowLineFraction(24000));
        ok("chart: a reply slower than the scale stretches it",
                ReportChart.timeScale(45000) == 45000 && ReportChart.slowLineFraction(45000) < 0.5f, null);
        ok("chart: a reply with no time has no bar", ReportChart.barFraction(-1, scale) == 0f, null);

        // axis numbers thin out instead of sitting on each other
        ok("chart: wide columns label every reply", ReportChart.labelEvery(40f, 14f) == 1, null);
        ok("chart: narrow columns skip a number", ReportChart.labelEvery(13f, 14f) == 2,
                "" + ReportChart.labelEvery(13f, 14f));
        ok("chart: very narrow columns skip more",
                ReportChart.labelEvery(9f, 14f) == 2 && ReportChart.labelEvery(5f, 14f) == 3,
                "" + ReportChart.labelEvery(5f, 14f));
        ok("chart: a column with no width is not a crash", ReportChart.labelEvery(0f, 14f) == 1, null);

        // the ring
        ok("chart: the ring adds up to a full circle",
                Math.abs(ReportChart.sweep(2, 3) + ReportChart.sweep(1, 3) - 360f) < 0.01f, null);
        ok("chart: nothing to split is not a full circle", ReportChart.sweep(0, 0) == 0f, null);

        // the words the report falls back to when a chart cannot be drawn
        ok("chart: the plain line says what the ring says",
                d.plainLines(ReportChart.ENDINGS).contains("2 repeated themselves")
                        && d.plainLines(ReportChart.ENDINGS).contains("1 said something new"),
                d.plainLines(ReportChart.ENDINGS));
        ok("chart: the plain time line names the slowest reply",
                d.plainLines(ReportChart.TIME).contains("21.6s") && d.plainLines(ReportChart.TIME).contains(
                        "slowest reply 3"), d.plainLines(ReportChart.TIME));
        ok("chart: the plain reply line numbers every reply",
                d.plainLines(ReportChart.STRIP).equals("Reply by reply: 1 new, 2 repeated, 3 repeated"),
                d.plainLines(ReportChart.STRIP));

        // in the report itself
        String md = Report.compose(cfg, "## Verdict\nA user would not get the plan.", loop, false, "budget");
        ok("compose: the reply strip and the answer times are in the report",
                md.contains("[[chart:strip]]") && md.contains("[[chart:time]]"), null);
        ok("compose: the ring is gone from a new report", !md.contains("[[chart:endings]]"), null);
        ok("compose: the charts sit under the score, above the sections",
                md.indexOf("**Score") < md.indexOf("[[chart:strip]]")
                        && md.indexOf("[[chart:time]]") < md.indexOf("## Verdict"), null);
        ok("compose: the transcript is still last",
                md.indexOf("[[chart:time]]") < md.indexOf("## Transcript")
                        && md.indexOf("## Transcript") > md.indexOf("## Verdict"), null);
        ok("compose: the transcript is unchanged", md.contains("**Tester:** I said the numbers."), null);
        String copy = ReportChart.plainFromMarkdown(md);
        ok("chart: a text copy carries no markers", !copy.contains("[[chart:"), null);
        ok("chart: a text copy still says what the charts said", copy.contains("Reply by reply:")
                && copy.contains("Time the bot took to answer:"), null);
        ok("doc: a marker line is a chart block, not a paragraph", chartBlockCount(md) == 2,
                "" + chartBlockCount(md));

        // a report saved by v8.8 still carries the ring, and still opens saying what it showed
        String v88 = md.replace("[[chart:time]]", "[[chart:time]]") + "\n"
                + ReportChart.marker(ReportChart.ENDINGS, d) + "\n";
        ReportChart oldRing = ReportChart.decode(chartLine(v88, "endings"));
        ok("chart: a ring in a report saved by v8.8 still reads", oldRing != null
                && oldRing.plainLines(ReportChart.ENDINGS).contains("2 repeated themselves"), null);

        // a run with no replies has no charts, and says so once
        List<Engine.Turn> none = new ArrayList<Engine.Turn>();
        none.add(new Engine.Turn("user", "Hello?"));
        String bare = Report.compose(cfg, "## Verdict\nNo reply came.", none, false, "giveup");
        ok("chart: no replies means no charts", !bare.contains("[[chart:"), null);
        ok("chart: no replies is one plain line", bare.contains("nothing to chart"), bare);

        // the closing line, in plain words, from what Mira knows itself
        List<Engine.Turn> asking = new ArrayList<Engine.Turn>(loop);
        asking.add(new Engine.Turn("user", "Can you give me an actual plan for this week?"));
        String budget = Report.closingLine("budget", asking);
        ok("closing: the turn limit names the question the tester was still asking",
                budget.contains("still asking") && budget.contains("actual plan for this week"), budget);
        ok("closing: a wrap-up ending says the bot moved into its own question",
                Report.closingLine("closed", loop).contains("wrap-up question"), Report.closingLine("closed", loop));
        ok("closing: a run you stopped says so",
                Report.closingLine("tester", loop).startsWith("You stopped the test"), null);
        ok("closing: a technical stop does not claim the bot stopped talking",
                Report.closingLine("giveup", loop).contains("could not carry on"), Report.closingLine("giveup", loop));
        ok("closing: the line counts the replies", Report.closingLine("closed", loop).contains("3 replies"),
                Report.closingLine("closed", loop));
        ok("closing: no internal name reaches the closing line",
                !budget.contains("turn budget") && !budget.contains("settle"), budget);
        ok("closing: the closing line is the last thing before the transcript",
                md.indexOf("The test stopped after 3 replies") > md.indexOf("## Verdict")
                        && md.indexOf("The test stopped after 3 replies") < md.indexOf("## Transcript"),
                md.substring(Math.max(0, md.indexOf("The test stopped")), Math.min(md.length(),
                        md.indexOf("The test stopped") + 80)));
    }

    static int chartBlockCount(String md) {
        int n = 0;
        for (ReportDoc.Block b : ReportDoc.parse(md)) if (b.kind == ReportDoc.CHART) n++;
        return n;
    }

    static void sectionTests() {
        ok("sections: five of them", Sections.ALL.length == 5, "" + Sections.ALL.length);
        java.util.Set<String> ids = new java.util.HashSet<String>();
        for (int i = 0; i < Sections.ALL.length; i++) ids.add(Sections.ALL[i]);
        ok("sections: every id is distinct", ids.size() == Sections.ALL.length, null);
        ok("sections: they all start open", Sections.openByDefault(), null);
        ok("sections: a tap folds it, a second tap unfolds it",
                !Sections.flipped(true) && Sections.flipped(false), null);
        java.util.Set<String> keys = new java.util.HashSet<String>();
        for (int i = 0; i < Sections.ALL.length; i++) keys.add(Sections.key(Sections.ALL[i]));
        ok("sections: each keeps its own open state", keys.size() == Sections.ALL.length, null);
        ok("sections: the key names its section", Sections.key(Sections.REPORTS).contains(Sections.REPORTS),
                Sections.key(Sections.REPORTS));
        ok("sections: a known id is known, an unknown one is not",
                Sections.known(Sections.REPORTS) && !Sections.known("nope"), null);
    }
}
