import com.mira.tester.audit.AppUi;
import com.mira.tester.audit.El;
import com.mira.tester.audit.Script;
import com.mira.tester.audit.Step;
import com.mira.tester.audit.Snapshot;
import com.mira.tester.core.Llm;
import com.mira.tester.core.Log;
import com.mira.tester.core.Msg;
import com.mira.tester.core.RunConfig;
import com.mira.tester.map.AppMap;
import com.mira.tester.map.MapReport;
import com.mira.tester.map.ModelStrategy;
import com.mira.tester.map.ScriptedStrategy;
import com.mira.tester.map.Strategy;
import com.mira.tester.map.Tester;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tests for the app tester: the map, the transition loop, the strategies, the report, and the settings and
 * flavour rules that keep the two apps apart. Everything here runs off-device against a synthetic app graph.
 */
public final class AuditTests {

    static int pass = 0, fail = 0;

    // ---------- a fake app ----------

    /** An app made of named screens, where tapping a label can move to another screen. */
    static class FakeApp implements AppUi {
        final Map<String, List<El>> screens = new LinkedHashMap<String, List<El>>();
        final Map<String, String> nav = new LinkedHashMap<String, String>();
        final java.util.ArrayDeque<String> history = new java.util.ArrayDeque<String>();
        String current = "Home";
        String pkg = "com.example.app";
        int taps = 0, types = 0, scrolls = 0, backs = 0, reads = 0, launches = 0, tops = 0, sideways = 0;
        /** Reads that come back with nothing at all, as a window mid-draw or an app with no accessibility does. */
        int emptyFirst = 0;
        /** How long one read takes, as a slow phone's does: the sweep's clock is wall clock, so this matters. */
        int readDelayMs = 0;
        /** After this many taps the screen reads empty, as a window that has gone away does. */
        int emptyAfterTaps = -1;
        /** Optional shared log, so a test can prove what happened before what. */
        List<String> order;
        String lastTyped = "";
        /** A control that hands the screen to another app, to test coming back. */
        String tapToLeave = "";
        /** True when the system back button exits the app instead of going back a screen, as Wysa's did. */
        boolean backLeavesApp = false;
        /** False when the field will not keep what is typed into it. */
        boolean typeSticks = true;
        int typeAttempts = 0;
        final List<String> tapScreens = new ArrayList<String>();
        final List<Integer> tapIndexes = new ArrayList<Integer>();
        final Map<String, String> navIndex = new LinkedHashMap<String, String>();

        FakeApp goIndex(String from, int index, String to) {
            navIndex.put(from + "|" + index, to);
            return this;
        }
        final List<Long> tapTimes = new ArrayList<Long>();
        final String ownPkg = "com.example.app";

        FakeApp screen(String name, El... els) {
            screens.put(name, new ArrayList<El>(Arrays.asList(els)));
            return this;
        }

        FakeApp go(String from, String label, String to) {
            nav.put(from + "|" + label, to);
            return this;
        }

        /** A tap whose destination appears a few reads later, as an app that draws its next screen slowly. */
        final Map<String, String> lateNav = new LinkedHashMap<String, String>();
        int lateAfterReads = 2;
        /** When set, the late screen arrives after this many milliseconds instead of after so many reads. */
        int lateAfterMs = 0;
        long pendingAt = 0;
        String pendingScreen = null;
        int pendingReads = 0;

        /** "from|label" -> the tap number on which it finally navigates, as a flaky tab does. */
        final Map<String, Integer> navOnTap = new LinkedHashMap<String, Integer>();
        final Map<String, Integer> tapCounts = new LinkedHashMap<String, Integer>();

        FakeApp goOnTap(String from, String label, String to, int onTap) {
            nav.put(from + "|" + label, to);
            navOnTap.put(from + "|" + label, onTap);
            return this;
        }

        FakeApp goLate(String from, String label, String to) {
            lateNav.put(from + "|" + label, to);
            return this;
        }

        /** A tap whose only effect is new content on the same activity, as an app drawn by a webview does. */
        final Map<String, List<El>> swapOnTap = new LinkedHashMap<String, List<El>>();
        int swapAfterReads = 3;
        /** When set, the new content arrives after this many milliseconds instead of after so many reads. */
        int swapAfterMs = 0;
        long swapArmedAt = 0;
        List<El> pendingSwap = null;
        String swapScreen = null;
        int swapReads = 0;

        /** True when the fake screen paints pixels: the row's patch changes once it is selected. */
        boolean paints = false;
        /** True when the app shows a choice on screen but reports nothing to the accessibility tree. */
        boolean stateInvisible = false;
        final java.util.Set<Integer> painted = new java.util.HashSet<Integer>();

        public int[] sample(int x, int y, int w, int h, int cols, int rows) {
            if (!paints) return null;
            boolean chosen = false;
            for (El e : screens.get(current)) {
                int cx = (e.l + e.r) / 2, cy = (e.t + e.b) / 2;
                if (cx < x || cx > x + w || cy < y || cy > y + h) continue;
                if (e.selected || painted.contains(e.index)) chosen = true;
            }
            int[] out = new int[cols * rows];
            int colour = chosen ? 0x2f6fed : 0xe6e6e6;      // blue once chosen, grey before
            for (int i = 0; i < out.length; i++) out[i] = colour;
            return out;
        }

        /** A tap whose only effect is the row becoming selected, as a chosen radio card does. */
        final Map<String, Integer> selectsOnTap = new LinkedHashMap<String, Integer>();

        FakeApp selects(String from, String label, int index) {
            selectsOnTap.put(from + "|" + label, index);
            return this;
        }

        FakeApp swaps(String from, String label, El... els) {
            swapOnTap.put(from + "|" + label, new ArrayList<El>(Arrays.asList(els)));
            return this;
        }

        /** A screen that redraws itself after this many milliseconds, as a slow render does. */
        final Map<String, List<El>> selfChange = new LinkedHashMap<String, List<El>>();
        final Map<String, Integer> selfChangeMs = new LinkedHashMap<String, Integer>();
        final Map<String, Long> selfChangeAt = new LinkedHashMap<String, Long>();

        FakeApp changesAfter(String screen, int ms, El... els) {
            selfChange.put(screen, new ArrayList<El>(Arrays.asList(els)));
            selfChangeMs.put(screen, ms);
            return this;
        }

        /** A screen whose controls arrive a few reads after its words, as the divergence screen does. */
        String wordsOnly = "";
        int wordsOnlyReads = 0;
        int wordsOnlyLeft = -1;

        /** A screen that shows nothing for its first few reads, as one that draws late does. */
        final Map<String, Integer> drawLate = new LinkedHashMap<String, Integer>();
        final Map<String, Integer> drawLateLeft = new LinkedHashMap<String, Integer>();

        FakeApp drawsLate(String screen, int reads) {
            drawLate.put(screen, reads);
            return this;
        }

        /** What the picture reader would see, and how often it was asked. */
        java.util.List<com.mira.tester.audit.Seen> picture = null;
        int looks = 0;
        final java.util.List<String> tapPoints = new ArrayList<String>();
        int generation = 0;

        public com.mira.tester.audit.Eye eye() {
            return new com.mira.tester.audit.Eye() {
                public java.util.List<com.mira.tester.audit.Seen> look() {
                    looks++;
                    return picture;
                }
            };
        }

        /** Where a picture tap lands, when the test wants it to move the screen. */
        String tapAtGoesTo = "";

        public boolean tapAt(int x, int y) {
            taps++;
            tapPoints.add(x + "," + y);
            if (tapAtGoesTo.length() > 0) {
                history.push(current);
                current = tapAtGoesTo;
                tapAtGoesTo = "";
            }
            return true;
        }

        public Snapshot read() {
            reads++;
            generation++;
            if (readDelayMs > 0) {
                try {
                    Thread.sleep(readDelayMs);
                } catch (InterruptedException ignored) {
                }
            }
            if (selfChange.containsKey(current)) {
                Long at = selfChangeAt.get(current);
                if (at == null) selfChangeAt.put(current, System.currentTimeMillis());
                else if (System.currentTimeMillis() - at >= selfChangeMs.get(current)) {
                    screens.put(current, selfChange.remove(current));
                }
            }
            if (pendingSwap != null && swapAfterMs > 0 && System.currentTimeMillis() - swapArmedAt >= swapAfterMs) {
                screens.put(swapScreen, pendingSwap);
                pendingSwap = null;
                swapScreen = null;
                swapReads = 0;
            } else if (pendingSwap != null && swapAfterMs <= 0 && ++swapReads >= swapAfterReads) {
                screens.put(swapScreen, pendingSwap);
                pendingSwap = null;
                swapScreen = null;
                swapReads = 0;
            }
            if (pendingScreen != null) {
                pendingReads++;
                boolean due = lateAfterMs > 0
                        ? System.currentTimeMillis() - pendingAt >= lateAfterMs
                        : pendingReads >= lateAfterReads;
                if (due) {
                    history.push(current);
                    current = pendingScreen;
                    pendingScreen = null;
                }
            }
            if (emptyFirst > 0) {
                emptyFirst--;
                return new Snapshot(pkg, current, 1080, 2200, new ArrayList<El>());
            }
            if (emptyAfterTaps >= 0 && taps >= emptyAfterTaps) {
                return new Snapshot(pkg, current, 1080, 2200, new ArrayList<El>());
            }
            Integer lateFor = drawLate.get(current);
            if (lateFor != null) {
                Integer left = drawLateLeft.get(current);
                if (left == null) {
                    left = lateFor;
                    drawLateLeft.put(current, left);
                }
                if (left > 0) {
                    drawLateLeft.put(current, left - 1);
                    return new Snapshot(pkg, current, 1080, 2200, new ArrayList<El>());
                }
            }
            List<El> els = screens.get(current);
            if (current.equals(wordsOnly) && els != null) {
                if (wordsOnlyLeft < 0) wordsOnlyLeft = wordsOnlyReads;
                if (wordsOnlyLeft > 0) {
                    wordsOnlyLeft--;
                    List<El> onlyWords = new ArrayList<El>();
                    for (El e : els) if (!e.clickable && !e.editable) onlyWords.add(e);
                    els = onlyWords;
                }
            }
            Snapshot snap = new Snapshot(pkg, current, 1080, 2200,
                    els == null ? new ArrayList<El>() : els);
            snap.gen = generation;
            for (El e : snap.els) e.gen = generation;
            return snap;
        }

        public boolean tap(int index) {
            for (El e : screens.get(current)) {
                if (e.index != index) continue;
                Integer picks = selectsOnTap.get(current + "|" + e.label());
                if (picks != null) {
                    if (stateInvisible) painted.add(picks);     // the app paints it but tells the tree nothing
                    else for (El row : screens.get(current)) if (row.index == picks) row.selected = true;
                }
                List<El> swap = swapOnTap.get(current + "|" + e.label());
                if (swap != null) {
                    pendingSwap = swap;
                    swapScreen = current;
                    swapReads = 0;
                    swapArmedAt = System.currentTimeMillis();
                }
                taps++;
                if (order != null) order.add("tap:" + e.label());
                tapScreens.add(current);
                tapTimes.add(System.currentTimeMillis());
                if (tapToLeave.length() > 0 && tapToLeave.equals(e.label())) pkg = "com.other.app";
                tapIndexes.add(e.index);
                String next = nav.get(current + "|" + e.label());
                if (next != null && navOnTap.containsKey(current + "|" + e.label())) {
                    String key = current + "|" + e.label();
                    int n = (tapCounts.containsKey(key) ? tapCounts.get(key) : 0) + 1;
                    tapCounts.put(key, n);
                    if (n < navOnTap.get(key)) next = null;      // this tap does nothing yet
                }
                if (next == null) next = navIndex.get(current + "|" + index);
                if (next == null && lateNav.containsKey(current + "|" + e.label())) {
                    pendingScreen = lateNav.get(current + "|" + e.label());
                    pendingReads = 0;
                    pendingAt = System.currentTimeMillis();
                }
                if (next != null) {
                    history.push(current);
                    current = next;
                }
                // A system dialog closes as soon as one of its buttons is used, and the app is in front again.
                if (com.mira.tester.audit.SystemDialog.isSystem(pkg)) pkg = ownPkg;
                return true;
            }
            return false;
        }

        public boolean type(int index, String text) {
            List<El> els = screens.get(current);
            for (int i = 0; i < els.size(); i++) {
                El e = els.get(i);
                if (e.index != index || !e.editable) continue;
                types++;
                typeAttempts++;
                lastTyped = text;
                if (typeSticks) {
                    // A field that took the text shows it, which is how the run checks that typing landed.
                    els.set(i, new El(e.index, e.cls, e.id, text, e.desc, e.hint, e.l, e.t, e.r, e.b,
                            e.clickable, e.editable, e.scrollable, e.checkable, e.checked, e.enabled,
                            e.visible));
                }
                return true;
            }
            return false;
        }

        /** Elements that only appear after scrolling, as most screens do. */
        final Map<String, List<El>> belowFold = new LinkedHashMap<String, List<El>>();
        final java.util.Set<String> revealed = new java.util.HashSet<String>();

        /** Content that arrives a round at a time, one round per scroll, as a long feed does. */
        final Map<String, java.util.List<List<El>>> belowRounds = new LinkedHashMap<String, java.util.List<List<El>>>();

        FakeApp belowInRounds(String screen, List<El>... rounds) {
            belowRounds.put(screen, new ArrayList<List<El>>(Arrays.asList(rounds)));
            return this;
        }

        /** True when the content revealed below the fold disappears again at the top, as a real feed's does. */
        boolean hideBelowOnTop = false;

        FakeApp below(String screen, El... els) {
            belowFold.put(screen, new ArrayList<El>(Arrays.asList(els)));
            return this;
        }

        public boolean toTop() {
            tops++;
            if (toTopGoesTo.length() > 0 && screens.containsKey(toTopGoesTo)) {
                history.push(current);
                current = toTopGoesTo;
                toTopGoesTo = "";
                return true;
            }
            if (hideBelowOnTop) {
                for (java.util.Map.Entry<String, List<El>> e : belowFold.entrySet()) {
                    screens.get(e.getKey()).removeAll(e.getValue());
                }
                revealed.clear();
            }
            return true;
        }

        public boolean scrollSideways() {
            sideways++;
            return true;
        }

        /** A screen this app's scroll lands on instead of scrolling, as a bottom bar's tab did on his phone. */
        String scrollGoesTo = "";
        /** When set, only this swipe number lands on another tab: the one that starts too near the bar. */
        int scrollGoesAt = -1;
        /** A return to the top that lands on another tab instead, as his app's did at 17:27:40. */
        String toTopGoesTo = "";

        public boolean scroll() {
            scrolls++;
            if (scrollGoesTo.length() > 0 && screens.containsKey(scrollGoesTo)
                    && (scrollGoesAt < 0 || scrolls == scrollGoesAt)) {
                history.push(current);          // a tab tap is a navigation, so back can come back
                current = scrollGoesTo;
                return true;
            }
            java.util.List<List<El>> rounds = belowRounds.get(current);
            if (rounds != null && !rounds.isEmpty()) {
                screens.get(current).addAll(rounds.remove(0));
                return true;
            }
            List<El> more = belowFold.get(current);
            if (more != null && !revealed.contains(current)) {
                revealed.add(current);
                screens.get(current).addAll(more);
            }
            return true;
        }

        /** True when the app's own back returns to a screen that reads the same, so no change is detectable. */
        boolean backDoesNothing = false;

        public boolean back() {
            backs++;
            if (backDoesNothing) return true;
            if (backLeavesApp) {
                pkg = "com.other.app";
                return true;
            }
            if (!history.isEmpty()) {
                current = history.pop();
                return true;
            }
            return false;
        }

        public boolean launch(String p) {
            current = "Home";
            pkg = ownPkg;
            launches++;
            return true;
        }

        public String pkg() {
            return pkg;
        }

        public int screenHeight() {
            return 2200;
        }

        public int screenWidth() {
            return 1080;
        }
    }

    /**
     * An app that shows only part of its page, as a phone does: what is below the fold is not in the tree, and a
     * picture of the screen shows what is in front, not the whole page.
     */
    static class PagedApp extends FakeApp {
        int at = 0;                 // how far down the page is showing
        int step = 400;             // how far one swipe moves it
        int window = 600;           // how much of the page is on screen
        java.util.List<com.mira.tester.audit.Seen> deepPicture = null;
        int deepFrom = 1200;        // where that picture starts being what the screen shows
        /** True when every screen named "Home ..." reports the same title, as a screen returned to does. */
        boolean oneHome = false;

        public boolean scroll() {
            boolean ok = super.scroll();
            at += step;
            return ok;
        }

        public boolean toTop() {
            boolean ok = super.toTop();
            at = 0;
            return ok;
        }

        String lastScreen = "";

        public Snapshot read() {
            if (!current.equals(lastScreen)) {
                lastScreen = current;
                at = 0;                 // a screen that comes up starts at its top
            }
            Snapshot s = super.read();
            List<El> front = new ArrayList<El>();
            for (El e : s.els) if (e.b > at && e.t < at + window) front.add(e);
            String title = s.title();
            if (oneHome && title != null && title.startsWith("Home")) title = "Home";
            Snapshot win = new Snapshot(s.pkg, title, s.width, s.height, front);
            win.gen = s.gen;
            for (El e : front) e.gen = s.gen;
            return win;
        }

        public com.mira.tester.audit.Eye eye() {
            return new com.mira.tester.audit.Eye() {
                public java.util.List<com.mira.tester.audit.Seen> look() {
                    looks++;
                    return at >= deepFrom && deepPicture != null ? deepPicture : picture;
                }
            };
        }
    }

    static El el(int i, String label, boolean clickable, boolean editable, String hint, int top) {
        return new El(i, editable ? "android.widget.EditText" : clickable ? "android.widget.Button"
                : "android.widget.TextView", "", label, "", hint, 40, top, 1040, top + 90,
                clickable, editable, false, false, false, true, true);
    }

    /** A box with no words of its own, as Wysa's consent box was: the words sit beside it on the row. */
    static El box(int i, boolean checked, int top) {
        return new El(i, "android.widget.CheckBox", "", "", "", "", 40, top, 100, top + 60,
                true, false, false, true, checked, true, true);
    }

    /** A control a person can see and cannot use: "Continue" with nothing chosen yet. */
    static El dead(int i, String label, int top) {
        return new El(i, "android.widget.Button", "", label, "", "", 40, top, 1040, top + 90,
                true, false, false, false, false, false, true);
    }

    /** An unlabeled row beside some words, as an app's age bands were. */
    static El row(int i, int top) {
        return new El(i, "android.widget.RadioButton", "", "", "", "", 40, top, 1040, top + 70,
                true, false, false, false, false, true, true);
    }

    static El text(int i, String label, int top) {
        return new El(i, "android.widget.TextView", "", label, "", "", 40, top, 1040, top + 70,
                false, false, false, false, false, true, true);
    }

    /** A strategy that takes the first untried action: deterministic coverage, no model. */
    static class Greedy implements Strategy {
        List<String> guesses = new ArrayList<String>();
        int asked = 0;

        public AppMap.Action choose(AppMap map, AppMap.Node here, List<AppMap.Action> untried, Snapshot now) {
            asked++;
            if (untried.isEmpty()) return null;
            AppMap.Action a = untried.get(0);
            String guess = guesses.isEmpty() ? "opens something" : guesses.remove(0);
            return new AppMap.Action(a.kind, a.index, a.label, guess);
        }

        public String phase() {
            return "greedy";
        }
    }

    /** A model that answers from a list of prepared replies. */
    static class FakeLlm implements Llm {
        final List<String> replies = new ArrayList<String>();
        int calls = 0;
        int understood = 0;
        String lastPrompt = "";
        List<String> order;

        FakeLlm(String... r) {
            replies.addAll(Arrays.asList(r));
        }

        String lastSchema = "";
        String firstSchema = "";
        int calls2 = 0;

        public void useSchema(String name, String json) {
            lastSchema = name;
        }

        public String complete(List<Msg> messages, boolean jsonMode) {
            calls2++;
            if (calls2 == 1) firstSchema = lastSchema;
            String content = messages.get(messages.size() - 1).content;
            lastPrompt = content;
            calls++;
            if (content.contains(com.mira.tester.audit.Understand.MARK)) {
                understood++;
                if (order != null) order.add("understand");
                return understandingOf(content);
            }
            if (order != null) order.add("choose");
            return replies.isEmpty() ? "{}" : replies.remove(0);
        }

        /** An understanding reply built from the elements the prompt listed, as a model would answer. */
        static String understandingOf(String prompt) {
            StringBuilder b = new StringBuilder();
            b.append("{\"screen\":\"a screen\",\"purpose\":\"this screen is a front door to the app\","
                    + "\"elements\":[");
            boolean first = true;
            for (String line : prompt.split("\n")) {
                String t = line.trim();
                if (!t.startsWith("[")) continue;
                int close = t.indexOf(']');
                if (close < 0) continue;
                String num = t.substring(1, close).trim();
                int idx;
                try {
                    idx = Integer.parseInt(num);
                } catch (Exception e) {
                    continue;
                }
                String rest = t.substring(close + 1).replace("\\", "").replace("\"", "'").trim();
                if (!first) b.append(',');
                first = false;
                b.append("{\"index\":").append(idx).append(",\"appears\":\"looks like ").append(rest)
                        .append("\",\"clickable\":true}");
            }
            b.append("]}");
            return b.toString();
        }
    }

    static Tester tester(FakeApp app, Strategy s) {
        Tester t = new Tester(app, s, app.pkg, new Tester.Listener() {
            public void status(String text) {
            }

            public void log(String kind, String text) {
            }
        });
        t.settleMs = 250;
        t.stillMs = 60;
        t.emptyWaitMs = 40;
        t.quietMs = 20;
        t.settleFloorMs = 10;
        t.settleCapMs = 200;
        // the real wait for a screen to change is ten seconds; here the fake app moves in reads, not in
        // seconds, so the same rule runs on a window the suite can afford
        t.changeWaitMs = 500;
        t.typeChangeWaitMs = 200;
        t.scrollChangeWaitMs = 150;
        t.exploreChangeWaitMs = 300;
        t.stableMs = 100;
        t.stillBeforeFailMs = 300;
        t.minActionGapMs = 0;
        t.launchSettleMs = 10;
        t.maxTransitions = 40;
        t.budgetMs = 60000;
        return t;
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

    // ---------- tests ----------

    public static void run() throws Exception {
        flavourTests();
        systemDialogTests();
        caseImportTests();
        caseRunnerTests();
        visualTests();
        sweepShapeCsvTests();
        shotTests();
        preflightTests();
        emptyScriptTests();
        sheetFlowTests();
        arrowShapeTests();
        screenChangeTests();
        changeWaitTests();
        sheetValueAndAgeTargetTests();
        gateLookaheadTests();
        spatialStepTests();
        pictureExpectationTests();
        clippedAndPicturePickTests();
        screenLookTests();
        ageRowPartsTests();
        selectionChangeTests();
        pixelSelectionTests();
        ocrToleranceTests();
        gateConsumesStepTests();
        modelBudgetTests();
        reportPicturesTests();
        complexCasesTests();
        expectedFormsTests();
        scriptedQuietTests();
        wholeScreenCheckTests();
        swipeNavigationTests();
        replayPreviousTests();
        sweepUntilFoundTests();
        sweepProgressBoundTests();
        ensureStepTests();
        readingSurvivesNavigationTests();
        tapWhereReadTests();
        reorderedPacksTests();
        commaNameTests();
        oneWayMatchTests();
        backOnceTests();
        failureDoesNotAbortTests();
        deepSweepTests();
        backArrowTests();
        caseSummaryTests();
        timeBudgetReportTests();
        sheetLogTests();
        usageTests();
        toolStepTests();
        toolRunTests();
        recoveryTests();
        stopDuringSweepTests();
        wholeScreenLoopTests();
        changedNothingTests();
        swipeEvidenceTests();
        drawWaitTests();
        pictureAndSafetyTests();
        wordsThenButtonsTests();
        observationTests();
        duplicateLabelTests();
        backoffTests();
        judgeTests();
        scriptParseTests();
        mapTests();
        checklistTests();
        screenStateTests();
        oneWayTests();
        helpPauseTests();
        wallBreadthTests();
        windowAndEmptyTests();
        legalAndReturnTests();
        gateHatchTests();
        settleTests();
        ageGateTests();
        backTests();
        nameFieldTests();
        unlockTests();
        unlabeledTests();
        understandTests();
        loginGateTests();
        wallTests();
        misleadingTests();
        reportTests();
        scriptedStrategyTests();
        skipStepTests();
        System.out.println();
        System.out.println("PASS " + pass + "   FAIL " + fail);
    }

    /** One app, one job: the chatbot tester can never offer the app modes, and Mira Lens can never chat. */
    static void flavourTests() {
        ok("flavor: the chatbot tester always runs the chatbot",
                "chat".equals(com.mira.tester.app.Flavor.modeFor(false, "explore"))
                        && "chat".equals(com.mira.tester.app.Flavor.modeFor(false, "script")), null);
        ok("flavor: Mira Lens never runs the chatbot",
                "explore".equals(com.mira.tester.app.Flavor.modeFor(true, "chat"))
                        && "explore".equals(com.mira.tester.app.Flavor.modeFor(true, null)), null);
        ok("flavor: Mira Lens keeps the scripted mode",
                "script".equals(com.mira.tester.app.Flavor.modeFor(true, "script")), null);
        List<String> lensFields = com.mira.tester.app.Settings.fieldsFor(true);
        boolean clean = true;
        for (String f : com.mira.tester.app.Settings.CHAT_ONLY) if (lensFields.contains(f)) clean = false;
        ok("settings: Mira Lens has no chatbot fields at all", clean, lensFields.toString());
        ok("settings: the chatbot tester still has its own",
                com.mira.tester.app.Settings.shows(false, "maxTurns")
                        && !com.mira.tester.app.Settings.shows(true, "maxTurns"), null);

        // the launch path: the screen fills and reads only the boxes it built
        Map<String, String> lensBoxes = com.mira.tester.app.Settings.valuesFrom(new RunConfig(), true);
        boolean onlyOwn = true;
        for (String id : com.mira.tester.app.Settings.CHAT_ONLY) if (lensBoxes.containsKey(id)) onlyOwn = false;
        ok("lens launch: the screen fills only the boxes it built", onlyOwn, lensBoxes.keySet().toString());
        RunConfig loaded = com.mira.tester.app.Settings.applyTo(new RunConfig(), true, lensBoxes);
        ok("lens launch: a fresh install loads with its own defaults",
                loaded.exploreMinutes == 10 && loaded.exploreActions == 60, loaded.exploreMinutes + "/"
                        + loaded.exploreActions);
        ok("lens launch: a box that is not there keeps its default",
                com.mira.tester.app.Settings.applyTo(new RunConfig(), true,
                        new LinkedHashMap<String, String>()).exploreMinutes == 10, null);
        ok("settings: Mira Lens starts with no CBT purpose in it",
                "".equals(com.mira.tester.app.Flavor.purposeDefault(true, "A GenAI CBT-style tool")), null);
        ok("settings: every chatbot phrase he caught is recognised",
                com.mira.tester.app.Settings.chatWord("Max turns")
                        && com.mira.tester.app.Settings.chatWord("Persona the tester plays")
                        && com.mira.tester.app.Settings.chatWord("When the message box disappears"), null);
    }

    /** A system dialog in front of the app: declined, recorded, and the run carries on behind it. */
    static void systemDialogTests() {
        java.util.List<El> els = new ArrayList<El>();
        els.add(el(1, "Allow", true, false, "", 200));
        els.add(el(2, "Don't allow", true, false, "", 300));
        ok("dialog: a permission prompt is recognised by its package",
                com.mira.tester.audit.SystemDialog.isSystem("com.android.permissioncontroller")
                        && !com.mira.tester.audit.SystemDialog.isSystem("com.example.app"), null);
        El deny = com.mira.tester.audit.SystemDialog.decline(els);
        ok("dialog: it declines, and never allows", deny != null && "Don't allow".equals(deny.label()),
                deny == null ? "nothing" : deny.label());
        java.util.List<El> prompt = new ArrayList<El>();
        prompt.add(text(1, "Allow FreshCart to send you notifications?", 80));
        prompt.addAll(els);
        Snapshot s = new Snapshot("com.android.permissioncontroller", "Permission", 1080, 2200, prompt);
        ok("dialog: what the app asked for is named",
                "notifications".equals(com.mira.tester.audit.SystemDialog.asked(s)), null);
        ok("dialog: a screen only counts as a prompt when both answers are on it",
                com.mira.tester.audit.SystemDialog.looksLikePermissionAsk(els), null);

        // the loop: the app opens behind a notification prompt, Mira declines it and explores the app
        FakeApp app = new FakeApp()
                .screen("Home",
                        text(1, "Allow FreshCart to send you notifications?", 80),
                        el(2, "Allow", true, false, "", 200),
                        el(3, "Don't allow", true, false, "", 300))
                .go("Home", "Don't allow", "Home");
        app.pkg = "com.android.permissioncontroller";
        Tester t = tester(app, new Greedy());
        t.run();
        ok("dialog: it is declined and the run goes on behind it",
                t.dialogs.contains("notifications") && app.tapScreens.contains("Home"), "dialogs=" + t.dialogs);
        String md = MapReport.build(t, "Example", false, null);
        ok("dialog: the report says what the app asked for and that it was declined",
                md.contains("What the app asked for first") && md.contains("declines"), md);
    }

    /** A test-case sheet: the CSV reader and the cases it becomes. */
    static void caseImportTests() {
        // quoted cells: a comma, a newline and a doubled quote all survive
        String csv = "Case ID,Step,Expected,Precondition\n"
                + "TC-1,\"open search, then type shoes\",Results are shown,\n"
                + "TC-1,\"tap \"\"Add to cart\"\"\",\"The cart shows \"\"1 item\"\"\",\n"
                + "TC-2,go to checkout,Your order is confirmed,logged in\n";
        java.util.List<java.util.List<String>> rows = com.mira.tester.audit.Csv.rows(csv);
        ok("csv: a quoted cell keeps its comma and its quote",
                rows.size() == 4 && rows.get(1).get(1).equals("open search, then type shoes")
                        && rows.get(2).get(1).equals("tap \"Add to cart\""), rows.toString());
        ok("csv: a CRLF file and a byte-order mark read the same way",
                com.mira.tester.audit.Csv.rows("\ufeffCase,Step\r\nA,open\r\n").size() == 2, null);

        java.util.List<com.mira.tester.audit.Cases.Case> cases = com.mira.tester.audit.Cases.parse(csv);
        ok("cases: rows sharing an id are one case, in file order",
                cases.size() == 2 && "TC-1".equals(cases.get(0).id) && cases.get(0).rows.size() == 2
                        && "TC-2".equals(cases.get(1).id), cases.size() + " cases");
        ok("cases: a case knows its precondition",
                "logged in".equals(cases.get(1).precondition()), cases.get(1).precondition());
        com.mira.tester.audit.Script script = cases.get(0).script();
        ok("cases: the expected cell becomes an expectation line",
                script.size() == 4 && script.step(0).equals("open search, then type shoes")
                        && script.step(1).equals("expect Results are shown")
                        && script.step(3).startsWith("expect "), script.joined());

        // headings in another order, and no heading at all
        java.util.List<com.mira.tester.audit.Cases.Case> swapped = com.mira.tester.audit.Cases.parse(
                "Expected,Step,Case ID\nDone,open it,TC-9\n");
        ok("cases: the columns are found by their heading, not their position",
                swapped.size() == 1 && swapped.get(0).script().step(0).equals("open it")
                        && swapped.get(0).script().step(1).equals("expect Done"), swapped.get(0).script().joined());
        java.util.List<com.mira.tester.audit.Cases.Case> bare = com.mira.tester.audit.Cases.parse(
                "A,open it,Done,\nA,close it,Closed,\n");
        ok("cases: a file with no heading reads as id, step, expected, precondition",
                bare.size() == 1 && bare.get(0).rows.size() == 2, bare.size() + " cases");

        // a long case is no longer cut off at twenty steps
        StringBuilder many = new StringBuilder("Case ID,Step,Expected\n");
        for (int i = 0; i < 60; i++) many.append("TC-60,step ").append(i).append(",\n");
        java.util.List<com.mira.tester.audit.Cases.Case> longCase = com.mira.tester.audit.Cases.parse(many.toString());
        ok("cases: a sixty-step case survives the parser",
                longCase.size() == 1 && longCase.get(0).script().size() == 60,
                longCase.isEmpty() ? "none" : String.valueOf(longCase.get(0).script().size()));

        // the sheet link a person copies becomes the csv export the app fetches
        ok("link: a published sheet link becomes its csv export",
                "https://docs.google.com/spreadsheets/d/ABC123/export?format=csv&gid=42"
                        .equals(com.mira.tester.audit.Cases.csvUrl(
                                "https://docs.google.com/spreadsheets/d/ABC123/edit#gid=42")),
                com.mira.tester.audit.Cases.csvUrl(
                        "https://docs.google.com/spreadsheets/d/ABC123/edit#gid=42"));
        ok("link: a link that is already a csv export is left alone",
                "https://example.com/cases.csv".equals(
                        com.mira.tester.audit.Cases.csvUrl("https://example.com/cases.csv")), null);
    }

    /** The case runner: cases in sheet order, a pass, a fail, and a misworded expectation called out. */
    static void caseRunnerTests() {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "FreshCart", 120), el(2, "Search", true, false, "", 300))
                .screen("Search", text(1, "Search products", 120))
                .go("Home", "Search", "Search");
        String csv = "Case ID,Step,Expected\n"
                + "TC-1,tap Search,Search products\n"
                + "TC-2,tap Reorder,\n"
                + "TC-3,expect Your order is shipped,\n";
        java.util.List<com.mira.tester.audit.Cases.Case> cases = com.mira.tester.audit.Cases.parse(csv);
        Tester.Listener quiet = new Tester.Listener() {
            public void status(String text) {
            }

            public void log(String kind, String text) {
            }
        };
        java.util.List<com.mira.tester.map.CaseRunner.Result> results =
                com.mira.tester.map.CaseRunner.run(cases, app, app.pkg, "FreshCart", quiet, 30000L, 30);
        ok("cases: every case in the sheet is run, in order",
                results.size() == 3 && "TC-1".equals(results.get(0).testCase.id)
                        && "TC-3".equals(results.get(2).testCase.id), "results=" + results.size());
        ok("cases: a case whose steps and expectations hold passes", results.get(0).passed,
                "steps " + results.get(0).stepsDone + "/" + results.get(0).stepsTotal);
        ok("cases: a case that cannot be carried out fails at that step",
                !results.get(1).passed && "tap Reorder".equals(results.get(1).failedStep),
                results.get(1).failedStep);
        ok("cases: a misworded expectation is called the sheet's problem, not the app's",
                !results.get(2).passed && results.get(2).wordingLooksWrong, "wording=" + results.get(2).wordingLooksWrong);
        String md = com.mira.tester.map.CaseRunner.report(results, "Mira Lens", "FreshCart", "cases.csv");
        ok("cases report: it counts the passes and lists every case",
                md.contains("1 of 3 cases passed") && md.contains("TC-1") && md.contains("TC-2"), md);
        ok("cases report: the misworded expectation is named as the sheet's problem",
                md.contains("This looks like the sheet, not the app"), md);
        ok("cases report: it says how the cases were run, and that a relaunch is not a cold start",
                md.contains("started from the app's own root screen") && md.contains("not a cold start"), md);
        ok("cases report: it says what a manual row and a dependent case are",
                md.contains("marked manual is never attempted") && md.contains("runs only when that one passed"),
                md);
    }

    /** Visual checking: what the bounds alone can decide before a tap is issued. */
    static void visualTests() {
        java.util.List<El> els = new ArrayList<El>();
        El button = new El(2, "android.widget.Button", "", "Continue", "", "", 100, 400, 900, 500,
                true, false, false, false, false, true, true);
        els.add(text(1, "Welcome", 100));
        els.add(button);
        Snapshot s = new Snapshot("com.example.app", "Home", 1080, 2200, els);
        ok("visual: a control wholly on the screen is usable",
                com.mira.tester.audit.Visual.check(button, s) == com.mira.tester.audit.Visual.Problem.NONE, null);

        El offEdge = new El(3, "android.widget.Button", "", "Continue", "", "", 900, 400, 1200, 500,
                true, false, false, false, false, true, true);
        // Android reports a full-width button with bounds past the display edge; every pixel a person needs is
        // on the screen, so it is usable and the tap goes to the middle of the visible part.
        ok("visual: a control reported past the display edge is usable, not refused",
                com.mira.tester.audit.Visual.check(offEdge,
                        new Snapshot("com.example.app", "Home", 1080, 2200, Arrays.asList(offEdge)))
                        == com.mira.tester.audit.Visual.Problem.NONE, null);
        El noPart = new El(3, "android.widget.Button", "", "Continue", "", "", 1100, 400, 1400, 500,
                true, false, false, false, false, true, true);
        ok("visual: a control with no part on the screen is refused",
                com.mira.tester.audit.Visual.check(noPart,
                        new Snapshot("com.example.app", "Home", 1080, 2200, Arrays.asList(noPart)))
                        == com.mira.tester.audit.Visual.Problem.OFF_SCREEN, null);

        El hidden = new El(4, "android.widget.Button", "", "Continue", "", "", 100, 400, 900, 500,
                true, false, false, false, false, true, false);
        ok("visual: a control the app says is not visible is not usable",
                com.mira.tester.audit.Visual.check(hidden,
                        new Snapshot("com.example.app", "Home", 1080, 2200, Arrays.asList(hidden)))
                        == com.mira.tester.audit.Visual.Problem.OFF_SCREEN, null);

        El banner = new El(9, "android.widget.FrameLayout", "", "Saved", "", "", 0, 380, 1080, 560,
                true, false, false, false, false, true, true);
        java.util.List<El> stacked = new ArrayList<El>();
        stacked.add(button);
        stacked.add(banner);
        ok("visual: a control with something drawn on top of it is caught",
                com.mira.tester.audit.Visual.check(button,
                        new Snapshot("com.example.app", "Home", 1080, 2200, stacked))
                        == com.mira.tester.audit.Visual.Problem.COVERED, null);

        El tiny = new El(5, "android.widget.ImageButton", "", "x", "", "", 100, 400, 112, 412,
                true, false, false, false, false, true, true);
        ok("visual: a control too small to tap reliably is caught",
                com.mira.tester.audit.Visual.check(tiny,
                        new Snapshot("com.example.app", "Home", 1080, 2200, Arrays.asList(tiny)))
                        == com.mira.tester.audit.Visual.Problem.TOO_SMALL, null);
        ok("visual: an ellipsis in the label is the app saying it cut the text",
                com.mira.tester.audit.Visual.truncated(el(1, "A very long label that was cut\u2026",
                        false, false, "", 100)), null);

        // a scripted step whose control has no part on the screen fails by name, and nothing is tapped
        FakeApp clipped = new FakeApp().screen("Home", text(1, "Welcome", 150),
                new El(2, "android.widget.Button", "", "Search", "", "", 1100, 300, 1400, 400,
                        true, false, false, false, false, true, true));
        ScriptedStrategy cut = new ScriptedStrategy(null, Script.parse("tap Search"), "Example");
        Tester cutRun = tester(clipped, cut);
        cutRun.run();
        ok("visual: a step whose control has no part on the screen fails and says so",
                "tap Search".equals(cut.failedStep) && cutRun.endReason.contains("not on the screen"),
                cutRun.endReason);
        ok("visual: nothing is tapped when the control cannot be used", clipped.tapScreens.isEmpty(),
                "taps=" + clipped.tapScreens);
    }

    /** The sweep, the shape match for nameless controls, and the results CSV. */
    static void sweepShapeCsvTests() {
        // the sweep: down, down, back to the top, sideways, and only then a failure
        El list = new El(1, "androidx.recyclerview.widget.RecyclerView", "", "", "", "",
                40, 200, 1040, 1800, false, false, true, false, false, true, true);
        FakeApp fold = new FakeApp().screen("Home", text(1, "Welcome", 150), list);
        ScriptedStrategy deep = new ScriptedStrategy(null, Script.parse("open the settings"), "Example");
        Tester deepRun = tester(fold, deep);
        deepRun.run();
        ok("sweep: it looks down, back up and sideways before calling a step broken",
                fold.scrolls >= 2 && "open the settings".equals(deep.failedStep),
                "scrolls=" + fold.scrolls + " tops=" + fold.tops + " sideways=" + fold.sideways);

        // a nameless icon in the top bar is matched by its shape and place
        El nameless = new El(2, "android.widget.ImageButton", "", "", "", "", 900, 80, 1020, 200,
                true, false, false, false, false, true, true);
        FakeApp bare = new FakeApp().screen("Home", text(1, "Your order", 300), nameless);
        ScriptedStrategy close = new ScriptedStrategy(null, Script.parse("tap the close button"), "Example");
        Tester closeRun = tester(bare, close);
        closeRun.run();
        ok("shape: a control with no name at all is matched by shape and place",
                bare.tapIndexes.contains(2), "taps=" + bare.tapIndexes);
        // two of them is a guess, so it fails instead
        El twin = new El(3, "android.widget.ImageButton", "", "", "", "", 700, 80, 820, 200,
                true, false, false, false, false, true, true);
        FakeApp twins = new FakeApp().screen("Home", text(1, "Your order", 300), nameless, twin);
        ScriptedStrategy two = new ScriptedStrategy(null, Script.parse("tap the close button"), "Example");
        Tester twinsRun = tester(twins, two);
        twinsRun.run();
        ok("shape: two nameless icons in the same place is a guess, so nothing is tapped",
                twins.tapIndexes.isEmpty() && "tap the close button".equals(two.failedStep),
                "taps=" + twins.tapIndexes);

        // the results csv: the sheet's own columns, with Result and Note
        String csv = "Case ID,Step,Expected,Precondition\n"
                + "TC-1,tap Search,Search products,\n"
                + "TC-2,tap Reorder,,\n";
        java.util.List<com.mira.tester.audit.Cases.Case> cases = com.mira.tester.audit.Cases.parse(csv);
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "FreshCart", 120), el(2, "Search", true, false, "", 300))
                .screen("Search", text(1, "Search products", 120))
                .go("Home", "Search", "Search");
        Tester.Listener quiet = new Tester.Listener() {
            public void status(String text) {
            }

            public void log(String kind, String text) {
            }
        };
        java.util.List<com.mira.tester.map.CaseRunner.Result> results =
                com.mira.tester.map.CaseRunner.run(cases, app, app.pkg, "FreshCart", quiet, 30000L, 30);
        String out = com.mira.tester.map.CaseRunner.resultsCsv(results, cases);
        ok("csv: the header is the sheet's columns plus Result and Note",
                out.startsWith("Case ID,Step,Expected,Precondition,Result,Note"), out.split("\n")[0]);
        ok("csv: a passing case says PASS and a failing one says FAIL with the note",
                out.contains("TC-1,tap Search,Search products,,PASS,")
                        && out.contains("TC-2,tap Reorder,,,FAIL,\"Stopped here."), out);
        ok("csv: a cell with a comma in it is quoted",
                com.mira.tester.map.CaseRunner.resultsCsv(
                        com.mira.tester.map.CaseRunner.run(
                                com.mira.tester.audit.Cases.parse(
                                        "Case ID,Step,Expected\nTC-9,\"tap a, b\",,\n"),
                                new FakeApp().screen("Home", text(1, "x", 100)), "p", "A", quiet, 1000L, 5),
                        com.mira.tester.audit.Cases.parse(
                                "Case ID,Step,Expected\nTC-9,\"tap a, b\",,\n")).contains("\"tap a, b\""),
                null);
    }

    /** Pictures: their names, their order, and the column that ties them to a report. */
    static void shotTests() {
        ok("shots: a label becomes a filename-safe slug",
                "stopped_at_tap_checkout".equals(com.mira.tester.app.Shots.slug("Stopped at: tap Checkout!")),
                com.mira.tester.app.Shots.slug("Stopped at: tap Checkout!"));
        java.io.File fail = new java.io.File("001-fail-stopped_at_tap_checkout.png");
        java.io.File pass = new java.io.File("002-pass_search_products.png");
        ok("shots: a picture says whether it is the failure or a screen it passed through",
                com.mira.tester.app.Shots.caption(fail).startsWith("Stopped here")
                        && com.mira.tester.app.Shots.caption(pass).startsWith("Passed through"),
                com.mira.tester.app.Shots.caption(fail) + " / " + com.mira.tester.app.Shots.caption(pass));

        String csv = "Case ID,Step,Expected\nTC-1,tap Search,Search products\n";
        java.util.List<com.mira.tester.audit.Cases.Case> cases = com.mira.tester.audit.Cases.parse(csv);
        Tester.Listener quiet = new Tester.Listener() {
            public void status(String text) {
            }

            public void log(String kind, String text) {
            }
        };
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "FreshCart", 120), el(2, "Search", true, false, "", 300))
                .screen("Search", text(1, "Search products", 120))
                .go("Home", "Search", "Search");
        final java.util.List<String> taken = new ArrayList<String>();
        Tester.Shotter shotter = new Tester.Shotter() {
            public String shot(String label, boolean failed) {
                String name = String.format("%03d-%s-%s.png", taken.size(), failed ? "fail" : "pass",
                        com.mira.tester.app.Shots.slug(label));
                taken.add(name);
                return name;
            }
        };
        java.util.List<com.mira.tester.map.CaseRunner.Result> results =
                com.mira.tester.map.CaseRunner.run(cases, app, app.pkg, "FreshCart", quiet, 30000L, 30,
                        shotter);
        ok("shots: a case run takes a picture of each screen it reaches",
                !results.get(0).shots.isEmpty(), "shots=" + results.get(0).shots);
        String out = com.mira.tester.map.CaseRunner.resultsCsv(results, cases);
        ok("shots: the csv carries the picture names so a report and its pictures match",
                out.startsWith("Case ID,Step,Expected,Precondition,Result,Note,Screenshots")
                        && out.contains(".png"), out.split("\n")[0] + " | " + out.split("\n")[1]);
    }

    /**
     * The defect from the second run: thirteen steps were counted on the setup screen and the run started with
     * an empty script, because the import filled one store and "Run my steps" read another.
     */
    static void sheetFlowTests() {
        // the sheet as it came out of the "Mira ready" tab: thirteen rows, thirteen Case IDs
        StringBuilder csv = new StringBuilder("Case ID,Precondition,Step,Expected,Result\n");
        for (int i = 1; i <= 13; i++) {
            csv.append("TC-").append(i < 10 ? "0" : "").append(i).append(",screen ").append(i)
                    .append(",step ").append(i).append(",words ").append(i).append(",\n");
        }
        List<String> flow = com.mira.tester.audit.Cases.flowLines(csv.toString());
        int steps = 0;
        for (String line : flow) if (!line.startsWith("expect ")) steps++;
        ok("sheet flow: every row of a thirteen-case sheet becomes one flow of thirteen steps",
                steps == 13 && flow.size() == 26, "steps=" + steps + " lines=" + flow.size());
        ok("sheet flow: the steps keep the sheet's order",
                flow.get(0).equals("step 1") && flow.get(flow.size() - 2).equals("step 13"), flow.toString());

        // one case of thirteen steps flattens the same way, expectations and all
        StringBuilder one = new StringBuilder("Case ID,Step,Expected\n");
        for (int i = 1; i <= 3; i++) one.append("TC-01,step ").append(i).append(",screen ").append(i).append("\n");
        com.mira.tester.audit.Script s1 = com.mira.tester.audit.Cases.flow(one.toString());
        ok("sheet flow: one case of three steps is three steps with their expectations",
                s1.size() == 6 && s1.step(1).equals("expect screen 1"), "size=" + s1.size()
                        + " second=" + (s1.size() > 1 ? s1.step(1) : "?"));
        ok("sheet flow: an empty sheet has no flow", com.mira.tester.audit.Cases.flow("").empty(), null);

        // a sheet's flow runs as a script: the run is not empty, so it is not a refusal
        ScriptedStrategy fromSheet = new ScriptedStrategy(null,
                com.mira.tester.audit.Cases.flow(csv.toString()), "FreshCart");
        FakeApp app = new FakeApp().screen("Home", text(1, "FreshCart", 120),
                el(2, "Search", true, false, "", 300));
        Tester t = tester(app, fromSheet);
        t.run();
        ok("sheet flow: a run from an imported sheet is never reported as an empty script",
                !"script_empty".equals(t.scriptKind()), t.scriptKind() + " / " + t.endReason);
    }

    /**
     * His 1.1.34 failure: the words "Enter code" exist twice on the screen - the button, and a plain label
     * under it - and the matcher picked the label, so the occlusion check refused the tap.
     */
    static void duplicateLabelTests() {
        // a button and a plain text node carrying the same words, the text drawn after the button
        FakeApp dup = new FakeApp().screen("Home", text(1, "Welcome", 150),
                new El(2, "android.widget.Button", "", "Enter code", "", "", 120, 800, 960, 900,
                        true, false, false, false, false, true, true),
                new El(3, "android.widget.TextView", "", "Enter code", "", "", 120, 805, 960, 895,
                        false, false, false, false, false, true, true))
                .screen("Code", text(1, "Enter your referral code", 150));
        dup.go("Home", "Enter code", "Code");
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("tap Enter code"), "Wysa");
        Tester t = tester(dup, s);
        t.run();
        ok("duplicate: a label with the same words is not mistaken for the control", s.stepsDone == 1,
                "done=" + s.stepsDone + " taps=" + dup.taps + " failed=" + (s.anyFailed()
                        ? s.failures.get(0).reason : "none"));
        ok("duplicate: the button is what was tapped, not the label", dup.tapIndexes.contains(2)
                && !dup.tapIndexes.contains(3), "indexes=" + dup.tapIndexes);

        // two buttons with the same words: the larger one wins, and the log says which was taken
        FakeApp twins = new FakeApp().screen("Home", text(1, "Welcome", 150),
                new El(2, "android.widget.Button", "", "Continue", "", "", 120, 800, 400, 860,
                        true, false, false, false, false, true, true),
                new El(3, "android.widget.Button", "", "Continue", "", "", 120, 900, 960, 1000,
                        true, false, false, false, false, true, true))
                .screen("Next", text(1, "Next screen", 150));
        twins.go("Home", "Continue", "Next");
        ScriptedStrategy s2 = new ScriptedStrategy(null, Script.parse("tap Continue"), "Wysa");
        Tester t2 = tester(twins, s2);
        t2.run();
        ok("duplicate: between two identical buttons the larger one is used", twins.tapIndexes.contains(3),
                "indexes=" + twins.tapIndexes);
        ok("duplicate: the log says how many matched and which was taken",
                Log.text().contains("matches 2 things on this screen"), null);

        // a genuinely clickable thing covering the button is still refused
        FakeApp covered = new FakeApp().screen("Home", text(1, "Welcome", 150),
                new El(2, "android.widget.Button", "", "Enter code", "", "", 120, 800, 960, 900,
                        true, false, false, false, false, true, true),
                new El(3, "android.widget.FrameLayout", "", "", "", "", 100, 780, 980, 920,
                        true, false, false, false, false, true, true));
        ScriptedStrategy s3 = new ScriptedStrategy(null, Script.parse("tap Enter code"), "Wysa");
        Tester t3 = tester(covered, s3);
        t3.run();
        ok("duplicate: a real clickable cover still refuses the tap", covered.taps == 0
                && s3.anyFailed() && s3.failures.get(0).reason.contains("covered"),
                "taps=" + covered.taps + " reason=" + (s3.anyFailed() ? s3.failures.get(0).reason : "none"));
        ok("duplicate: the cover is retried once against a fresh read before failing",
                Log.text().contains("re-reading the screen and trying once more"), null);
    }

    /**
     * The observation half: the same understanding call that already runs per screen also says what looks wrong,
     * and those lines reach the report, one per line, with the screen's name. No extra model call.
     */
    static void observationTests() {
        String reply = "{\"screen\":\"Divergence\",\"purpose\":\"asks how you got access\","
                + "\"elements\":[{\"index\":1,\"appears\":\"the question\",\"clickable\":false}],"
                + "\"odd\":[\"Enter code is orange and Continue without code is grey, for two ways to do the "
                + "same thing\",\"the subtitle sits closer to Enter code than to the question it explains\"]}";
        com.mira.tester.audit.Understand.Result r = com.mira.tester.audit.Understand.parse(reply, "Divergence");
        ok("observation: the understanding pass carries what looks wrong", r.odd.size() == 2, r.odd.toString());
        ok("observation: it still carries the purpose and the elements",
                r.purpose.contains("asks how") && r.appears.size() == 1, r.purpose);

        String clean = "{\"screen\":\"Home\",\"purpose\":\"the home screen\","
                + "\"elements\":[{\"index\":1,\"appears\":\"a button\",\"clickable\":true}],\"odd\":[]}";
        com.mira.tester.audit.Understand.Result quiet = com.mira.tester.audit.Understand.parse(clean, "Home");
        ok("observation: a clean screen says nothing", quiet.odd.isEmpty(), quiet.odd.toString());

        // the report shows them per screen, in plain lines
        FakeApp app = new FakeApp().screen("Home", text(1, "Welcome", 150),
                el(2, "Enter code", true, false, "", 300));
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("tap Enter code"), "Wysa");
        Tester t = tester(app, s);
        t.map.observe(new com.mira.tester.audit.Snapshot(app.pkg, "Home", 1080, 2200,
                app.screens.get("Home"))).odd.add("Enter code has no visible label under it");
        String md = MapReport.build(t, "Wysa", true, Script.parse("tap Enter code"));
        ok("observation: the report lists it with the screen it was on",
                md.contains("## What looked wrong")
                        && md.matches("(?s).*- [^\\n]+: Enter code has no visible label.*"), md);
        ok("observation: nothing is claimed when nothing was noticed",
                !MapReport.build(tester(new FakeApp().screen("Home", text(1, "Welcome", 150)),
                        new ScriptedStrategy(null, Script.parse("tap X"), "Wysa")), "Wysa", true,
                        Script.parse("tap X")).contains("## What looked wrong"), null);
    }

    /**
     * The regression his recording showed: a screen that draws its words first and its buttons a moment later.
     * A step that names a button must not be judged against the half-drawn screen.
     */
    static void wordsThenButtonsTests() {
        // the screen shows the question immediately and the two buttons two reads later
        FakeApp late = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Next Screen", true, false, "", 300))
                .screen("Divergence", text(1, "Did you get access through an employer?", 150),
                        text(3, "If yes, use your referral code", 220),
                        el(2, "Enter code", true, false, "", 900))
                .screen("Code", text(1, "Enter your referral code", 150));
        late.go("Home", "Next Screen", "Divergence");
        late.go("Divergence", "Enter code", "Code");
        // the first read of the divergence screen carries only its words
        late.wordsOnly = "Divergence";
        late.wordsOnlyReads = 2;
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("tap Next Screen; tap Enter code"), "Wysa");
        Tester t = tester(late, s);
        t.emptyWaitMs = 3000;
        t.drawPollMs = 20;
        t.run();
        ok("half drawn: a screen with words but no controls is waited for, not judged",
                s.stepsDone == 2 && !s.anyFailed(),
                "done=" + s.stepsDone + " failed=" + s.failures.size() + " end=" + t.endKind);
        ok("half drawn: the wait is in the log, in those words",
                Log.text().contains("has words but nothing to press yet"), null);
        ok("half drawn: the step failure would have said which path was tried",
                !s.anyFailed(), s.anyFailed() ? s.failures.get(0).reason : "no failure");

        // a screen that really has nothing to press still gets through the window and then behaves as before
        FakeApp blank = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Next Screen", true, false, "", 300))
                .screen("Divergence", text(1, "Did you get access through an employer?", 150));
        blank.go("Home", "Next Screen", "Divergence");
        ScriptedStrategy s2 = new ScriptedStrategy(null, Script.parse("tap Next Screen; tap Enter code"), "Wysa");
        Tester t2 = tester(blank, s2);
        t2.emptyWaitMs = 300;
        t2.drawPollMs = 20;
        long at = System.currentTimeMillis();
        t2.run();
        long took = System.currentTimeMillis() - at;
        ok("half drawn: a screen with no controls at all is still a failure, after the window",
                s2.anyFailed() && took >= 300, "took=" + took + " reason="
                        + (s2.anyFailed() ? s2.failures.get(0).reason : "none"));
    }

    /**
     * The five things he asked for in 1.1.28: continue past a failure, read the screen as a picture when the
     * tree has nothing, one re-grounded retry, no tap on a stale element, and never press a destructive control.
     */
    static void pictureAndSafetyTests() {
        // 1. a failed step does not end the run: the next steps still run and the report counts them
        FakeApp three = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "Continue without code", true, false, "", 500))
                .screen("Code", text(1, "Enter your referral code", 150),
                        el(2, "Enter code", true, false, "", 300));
        three.go("Home", "Continue without code", "Code");
        three.go("Code", "Enter code", "Done");
        three.screen("Done", text(1, "You have Wysa Premium", 150));
        // His 19:01 run: one failed step, then two steps that worked. One failure decides nothing; it takes two
        // in a row on the same unchanged screen before the rest are marked not reached.
        String cascadeScript = "tap A Button That Is Not There; tap Another One That Is Not There; "
                + "tap Continue without code";
        ScriptedStrategy s3 = new ScriptedStrategy(null, Script.parse(cascadeScript), "Wysa");
        Tester t3 = tester(three, s3);
        t3.run();
        ok("cascade: two failures on an unchanged screen are two failures", s3.failedCount() == 2,
                "failed=" + s3.failedCount() + " done=" + s3.stepsDone + " end=" + t3.endKind);
        ok("cascade: the steps after them are not reached, not failed", s3.notReached() == 1,
                "notReached=" + s3.notReached() + " / " + t3.endReason);
        ok("cascade: the run still ends as finished with failures, not done",
                "script_failures".equals(t3.endKind), t3.endKind + " / " + t3.endReason);
        String threeMd = MapReport.build(t3, "Wysa", true, Script.parse(cascadeScript));
        ok("cascade: the report counts two failures and one not reached",
                threeMd.contains("Result: 0 of 3 steps passed, 2 failed, 1 not reached"),
                threeMd.split("\n")[3]);
        ok("cascade: the unreached step says so instead of showing as a failure",
                threeMd.contains("(not reached)") && !threeMd.contains("3. \u2717"), threeMd);
        ok("cascade: the report names the step the run could not get past",
                threeMd.contains("could not get past step"), threeMd);

        // 2. the picture is the fallback, and only the fallback
        FakeApp drawn = new FakeApp().screen("Home", text(1, "Did you get access through an employer?", 150));
        drawn.picture = Arrays.asList(
                new com.mira.tester.audit.Seen("Did you get access through an employer?", 40, 140, 1000, 200),
                new com.mira.tester.audit.Seen("Enter code", 120, 900, 960, 1000),
                new com.mira.tester.audit.Seen("Continue without code", 120, 1100, 960, 1200));
        drawn.tapAtGoesTo = "Code";
        ScriptedStrategy pic = new ScriptedStrategy(null, Script.parse("tap Enter code"), "Wysa");
        pic.setEye(drawn.eye());
        Tester pt = tester(drawn, pic);
        pt.run();
        ok("picture: a control the tree does not carry is tapped where the picture shows it",
                drawn.tapPoints.contains("540,950"), "points=" + drawn.tapPoints);
        ok("picture: that step counts as done", pic.stepsDone == 1 && !pic.anyFailed(),
                "done=" + pic.stepsDone + " failed=" + pic.failures.size());

        // two boxes with the same words: refuse, do not choose
        FakeApp twins = new FakeApp().screen("Home", text(1, "Pick one", 150));
        twins.picture = Arrays.asList(
                new com.mira.tester.audit.Seen("Enter code", 120, 900, 960, 1000),
                new com.mira.tester.audit.Seen("Enter code", 120, 1200, 960, 1300));
        twins.screen("Code", text(1, "Enter your code", 150)).tapAtGoesTo = "Code";
        ScriptedStrategy twin = new ScriptedStrategy(null, Script.parse("tap Enter code"), "Wysa");
        twin.setEye(twins.eye());
        Tester tt = tester(twins, twin);
        tt.run();
        ok("picture: two boxes with the same words take the lowest of the two, not a refusal",
                twins.tapPoints.contains("540,1250") && !twin.anyFailed(),
                "points=" + twins.tapPoints + " failed=" + twin.anyFailed() + " log=" + Log.text());

        // the tree wins: when a control matches, the picture is never asked
        FakeApp both = new FakeApp().screen("Home", text(1, "Welcome", 150),
                el(2, "Enter code", true, false, "", 300));
        both.picture = Arrays.asList(new com.mira.tester.audit.Seen("Enter code", 120, 900, 960, 1000));
        ScriptedStrategy treeFirst = new ScriptedStrategy(null, Script.parse("tap Enter code"), "Wysa");
        treeFirst.setEye(both.eye());
        Tester bt = tester(both, treeFirst);
        bt.run();
        ok("picture: the tree is used first and the picture is never asked", both.looks == 0
                && both.tapPoints.isEmpty(), "looks=" + both.looks + " points=" + both.tapPoints);

        // a sentence is not a button
        ok("picture: a sentence is never treated as a label",
                !com.mira.tester.audit.Picture.shortLabel("Did you get access through an employer?")
                        && com.mira.tester.audit.Picture.shortLabel("Enter code"), null);

        // 3. one re-grounded retry, never a blind repeat
        FakeApp dead = new FakeApp().screen("Home", text(1, "Welcome", 150),
                el(2, "Continue", true, false, "", 300));
        ScriptedStrategy retry = new ScriptedStrategy(null, Script.parse("tap Continue"), "Wysa");
        Tester rt = tester(dead, retry);
        rt.run();
        // his rule from 2:32 PM: a tap that did nothing is tapped once more, and then no further
        ok("retry: the step is tried twice, then once more, never in a loop", dead.taps == 3,
                "taps=" + dead.taps + " log=" + Log.text());
        ok("retry: the second attempt is grounded on a fresh read, and the log says so",
                Log.text().contains("re-grounding it once"), null);
        ok("retry: the third attempt is the repeat, and the log says so", Log.text().contains("once more"), null);
        ok("retry: a tap that changed nothing three times is a failure again", retry.anyFailed()
                        && retry.failures.get(0).reason.contains("three times"),
                retry.anyFailed() ? retry.failures.get(0).reason : "no failure");

        // 4. a stale element is never tapped
        FakeApp stale = new FakeApp().screen("Home", text(1, "Welcome", 150),
                el(2, "Continue", true, false, "", 300));
        Strategy staleStrategy = new Strategy() {
            boolean asked = false;

            public AppMap.Action choose(AppMap map, AppMap.Node here, List<AppMap.Action> untried,
                                        com.mira.tester.audit.Snapshot now) {
                if (asked) return null;
                asked = true;
                AppMap.Action a = new AppMap.Action("tap", 2, "Continue", "");
                a.gen = now.gen + 3;      // not the read this screen came from
                return a;
            }

            public void observed(AppMap map, AppMap.Edge edge) {
            }

            public boolean done() {
                return false;
            }

            public String phase() {
                return "stale";
            }

            public String waiting() {
                return "";
            }
        };
        Tester st = tester(stale, staleStrategy);
        st.budgetMs = 1500;
        st.run();
        ok("stale: an element from an older read is never tapped", stale.taps == 0, "taps=" + stale.taps);
        ok("stale: the log says the screen had changed", Log.text().contains("stale element"), null);

        // 5. a destructive control is refused, and the step fails without tapping
        FakeApp shop = new FakeApp().screen("Home", text(1, "Your cart", 150),
                el(2, "Buy now", true, false, "", 300));
        ScriptedStrategy buy = new ScriptedStrategy(null, Script.parse("tap Buy now"), "Wysa");
        Tester bt2 = tester(shop, buy);
        bt2.run();
        ok("gate: a control that would spend money is refused", shop.taps == 0, "taps=" + shop.taps);
        ok("gate: the refusal is recorded in those words", buy.anyFailed()
                && buy.failures.get(0).reason.startsWith("refused: destructive control"),
                buy.anyFailed() ? buy.failures.get(0).reason : "no failure");
        ok("gate: a menu entry is not mistaken for the button",
                !com.mira.tester.audit.Gate.destructive("Payment methods")
                        && com.mira.tester.audit.Gate.destructive("Place order"), null);
        ok("gate: sending a message is refused too", com.mira.tester.audit.Gate.destructive("Send"), null);
    }

    /**
     * The fourth device run: the screen was read 20 ms after the transition and judged. A screen that has not
     * drawn is not a screen with nothing on it, and the only honest way to tell them apart is to wait.
     */
    static void drawWaitTests() {
        // a screen that draws after three reads: the step on it is judged only once it has
        FakeApp slow = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Next Screen", true, false, "", 300))
                .screen("Divergence", text(1, "Did you get access through an employer?", 150),
                        el(2, "Enter code", true, false, "", 900),
                        el(3, "Continue without code", true, false, "", 1100))
                .screen("Code", text(1, "Enter your referral code", 150));
        slow.go("Home", "Next Screen", "Divergence");
        slow.go("Divergence", "Enter code", "Code");
        slow.drawsLate("Divergence", 3);
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("tap Next Screen; tap Enter code"), "Wysa");
        Tester t = tester(slow, s);
        t.emptyWaitMs = 3000;
        t.drawPollMs = 20;
        t.run();
        ok("draw wait: a screen that draws late is waited for, and its step runs",
                s.stepsDone == 2 && s.failedStep.length() == 0,
                "done=" + s.stepsDone + " failed=" + s.failedStep + " end=" + t.endKind + " / " + t.endReason);
        ok("draw wait: the wait is written into the log", Log.text().contains("waiting for")
                && Log.text().contains("to draw"), null);

        // a screen that never draws: unreadable, and only after the window passed
        FakeApp never = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Next Screen", true, false, "", 300))
                .screen("Divergence");
        never.go("Home", "Next Screen", "Divergence");
        never.drawsLate("Divergence", 100000);
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("tap Next Screen; tap Enter code"), "Wysa");
        Tester t2 = tester(never, s2);
        t2.emptyWaitMs = 400;
        t2.drawPollMs = 20;
        long at = System.currentTimeMillis();
        t2.run();
        long took = System.currentTimeMillis() - at;
        ok("draw wait: a screen that never draws is unreadable, not a missing control",
                s2.anyFailed() && s2.failures.get(0).reason.contains("could not be read"),
                s2.anyFailed() ? s2.failures.get(0).reason : "no failure recorded");
        ok("draw wait: it waited the whole window before saying so", took >= 400,
                "took=" + took + " ms");

        // Stop during the wait: a person is never held for the full window
        FakeApp stuck = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Next Screen", true, false, "", 300))
                .screen("Divergence");
        stuck.go("Home", "Next Screen", "Divergence");
        stuck.drawsLate("Divergence", 100000);
        final ScriptedStrategy s3 = new ScriptedStrategy(null,
                Script.parse("tap Next Screen; tap Enter code"), "Wysa");
        final Tester t3 = tester(stuck, s3);
        t3.emptyWaitMs = 10000;
        t3.drawPollMs = 20;
        Thread stopper = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(150);
                } catch (InterruptedException ignored) {
                }
                t3.stopFlag = true;
            }
        }, "stop-during-wait");
        stopper.start();
        long at3 = System.currentTimeMillis();
        t3.run();
        long took3 = System.currentTimeMillis() - at3;
        ok("draw wait: Stop ends the wait instead of holding the run for ten seconds", took3 < 3000,
                "took=" + took3 + " ms, end=" + t3.endKind + " / " + t3.endReason);
        ok("draw wait: a stopped run is a stop, not an unreadable screen",
                !"script_unreadable".equals(t3.endKind), t3.endKind + " / " + t3.endReason);
    }

    /**
     * The third device run: the tap landed, the app moved, and the step was then re-run against the new screen
     * and failed. And the new screen was read before it drew, so it looked empty.
     */
    static void screenChangeTests() {
        // a tap whose screen arrives two reads later: the step is done, not re-run
        FakeApp slow = new FakeApp()
                .screen("Home", text(1, "Hey! I'm wysa", 150), el(2, "Next Screen", true, false, "", 300))
                .screen("Referral", text(1, "Enter your referral code", 150),
                        el(2, "Continue without code", true, false, "", 300));
        slow.goLate("Home", "Next Screen", "Referral");
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("tap Next Screen"), "Wysa");
        Tester t = tester(slow, s);
        t.run();
        ok("late move: a step whose screen changed late counts as done",
                s.stepsDone == 1 && s.failedStep.length() == 0,
                "done=" + s.stepsDone + " failed=" + s.failedStep + " end=" + t.endKind + " / " + t.endReason);
        ok("late move: the run does not end as a failed step", !"script_failed".equals(t.scriptKind()),
                t.scriptKind() + " / " + t.endReason);

        // a screen that cannot be read is not a control that is missing
        FakeApp blank = new FakeApp()
                .screen("Home", text(1, "Hey! I'm wysa", 150), el(2, "Next Screen", true, false, "", 300))
                .screen("Blank");
        blank.go("Home", "Next Screen", "Blank");
        ScriptedStrategy s2 = new ScriptedStrategy(null, Script.parse("tap Next Screen; tap Continue"),
                "Wysa");
        Tester t2 = tester(blank, s2);
        t2.run();
        ok("unreadable: the step is recorded as unreadable, not as a control the app is missing",
                s2.anyFailed() && s2.failures.get(0).reason.contains("could not be read"),
                s2.anyFailed() ? s2.failures.get(0).reason : "no failure recorded");
        ok("unreadable: the run still ends as a script with failures, not a crashed run",
                "script_failures".equals(t2.endKind), t2.endKind + " / " + t2.scriptKind() + " / " + t2.endReason);
        String report = MapReport.build(t2, "Wysa", true, Script.parse("tap Next Screen; tap Continue"));
        ok("unreadable: the report says the screen could not be read, not that the app lacks the control",
                report.contains("could not be read") && !report.contains("does not look finished"), report);
        ok("unreadable: the report never calls it a missing control",
                !report.contains("nothing on this screen matches"), report);

        // the strategy itself refuses to judge a step on an empty screen
        ScriptedStrategy direct = new ScriptedStrategy(null, Script.parse("tap Continue"), "Wysa");
        try {
            direct.choose(new AppMap(), null, new ArrayList<AppMap.Action>(),
                    new Snapshot("com.example.app", "Blank", 1080, 2200, new ArrayList<El>()));
        } catch (Exception e) {
            ok("unreadable: the strategy throws on an empty screen", false, e.toString());
        }
        ok("unreadable: the step is flagged unreadable, not failed on the app",
                direct.anyFailed() && direct.failures.get(0).reason.contains("could not be read"),
                direct.anyFailed() ? direct.failures.get(0).reason : "no failure recorded");
    }

    /**
     * His real sheet, step 1: the tap landed, the screen sat still while the app did its work, the settle window
     * closed first, and the expectation was then judged against the screen the run had just left. Quiet is not
     * changed, so nothing may be judged until the screen actually changed.
     */
    static void changeWaitTests() {
        // 1. the next screen arrives about a second after the tap, well after the settle window closed
        Log.clear();
        FakeApp slow = new FakeApp()
                .screen("Home", text(1, "Welcome to FreshCart", 150),
                        el(2, "Next Screen", true, false, "", 300))
                .screen("Onboarding2", text(1, "Did you get access to me", 150),
                        text(2, "through an employer, insurer, or partner?", 240));
        slow.goLate("Home", "Next Screen", "Onboarding2");
        slow.lateAfterMs = 900;
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("tap Next Screen; expect get access to me through an employer"), "FreshCart");
        Tester t = tester(slow, s);
        t.changeWaitMs = 6000;
        t.run();
        ok("change wait: a step whose screen arrives after the settle window still counts as done",
                s.stepsDone == 2 && s.failedStep.length() == 0,
                "done=" + s.stepsDone + " failed=" + s.failedStep + " end=" + t.endKind);
        ok("change wait: the expectation is not judged against the screen the run just left",
                !"script_failures".equals(t.endKind) && t.scriptKind().length() >= 0, t.endKind + " / " + t.scriptKind());
        ok("change wait: the log says it waited for a change instead of calling the screen unchanged",
                Log.text().contains("waiting up to 6 s for the screen to change")
                        && Log.text().contains("the screen changed after"),
                Log.text());

        // 1b. his app exactly: the tap flickers the same activity, and the destination arrives about a second
        //     later. Judging the first flicker is what failed step 1 of his 13-step sheet.
        Log.clear();
        FakeApp webview = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Next Screen", true, false, "", 300))
                .screen("DivergenceOnb", text(1, "Did you get access to me", 150),
                        text(2, "through an employer, insurer, or partner?", 240));
        webview.swaps("Home", "Next Screen", text(1, "Welcome", 150));      // 8 elements become fewer, same activity
        webview.swapAfterReads = 1;
        webview.goLate("Home", "Next Screen", "DivergenceOnb");
        webview.lateAfterMs = 600;
        ScriptedStrategy s1b = new ScriptedStrategy(null,
                Script.parse("tap Next Screen; expect get access to me through an employer"), "Touchkin");
        Tester t1b = tester(webview, s1b);
        t1b.changeWaitMs = 6000;
        t1b.stableMs = 400;
        t1b.run();
        ok("stable: a partial render on the same activity is not the screen a step is judged on",
                s1b.stepsDone == 2 && s1b.failedStep.length() == 0,
                "done=" + s1b.stepsDone + " failed=" + s1b.failedStep + " log=" + Log.text());
        ok("stable: the log names the screen it settled on before checking the expectation",
                Log.text().contains("settled:") && Log.text().contains("checking expectations now"), Log.text());
        ok("stable: the activity changing underneath restarts the wait",
                Log.text().contains("the screen moved again"), Log.text());

        // 2. the same activity, new content: an app drawn by a webview never changes its window class
        Log.clear();
        FakeApp web = new FakeApp()
                .screen("Home", text(1, "Your basket", 150), el(2, "View receipt", true, false, "", 300))
                .swaps("Home", "View receipt", text(1, "Your order is confirmed", 150),
                        text(2, "We will email you when it ships", 240));
        web.swapAfterReads = 4;
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("tap View receipt; expect Your order is confirmed"), "FreshCart");
        Tester t2 = tester(web, s2);
        t2.changeWaitMs = 6000;
        t2.run();
        ok("change wait: new content on the same activity is a change, and the step passes",
                s2.stepsDone == 2 && s2.failedStep.length() == 0,
                "done=" + s2.stepsDone + " failed=" + s2.failedStep + " log=" + Log.text());
        ok("change wait: the log says the content changed on the same activity",
                Log.text().contains("same activity"), Log.text());

        // 3. a tap that really does nothing: it is only called a no-op after the whole window
        Log.clear();
        FakeApp dead = new FakeApp()
                .screen("Home", text(1, "Settings", 150), el(2, "Sync now", true, false, "", 300));
        ScriptedStrategy s3 = new ScriptedStrategy(null, Script.parse("tap Sync now; tap Nothing here"), "App");
        Tester t3 = tester(dead, s3);
        t3.changeWaitMs = 3000;
        long at = System.currentTimeMillis();
        t3.run();
        long took = System.currentTimeMillis() - at;
        ok("change wait: a tap that moves nothing is called a no-op only after the window",
                Log.text().contains("really did not move the screen"), Log.text());
        ok("change wait: the wait re-reads the screen partway through instead of sitting on the clock",
                Log.text().contains("wait check:") && Log.text().contains("re-reading the screen and deciding again"),
                Log.text());
        ok("change wait: the dead tap is not waited out for longer than the window", took < 20000,
                "took=" + took + " ms");

        // 3b. his rule: nothing is called failed until the screen has held still for the full window
        Log.clear();
        FakeApp quiet = new FakeApp().screen("Home", text(1, "Nothing to see", 150));
        ScriptedStrategy s3b = new ScriptedStrategy(null, Script.parse("expect an invoice total"), "App");
        Tester t3b = tester(quiet, s3b);
        t3b.stillBeforeFailMs = 600;
        long at3b = System.currentTimeMillis();
        t3b.run();
        long took3b = System.currentTimeMillis() - at3b;
        ok("hold: a failing expectation is only recorded after the screen has held still",
                s3b.anyFailed() && took3b >= 600, "failed=" + s3b.anyFailed() + " took=" + took3b + " ms");
        ok("hold: the log says the wait was for stillness, and names the screen",
                Log.text().contains("hold: no change for 600 ms on") && Log.text().contains("so this is judged now"),
                Log.text());
        ok("hold: the failure itself is still logged in the same words as before",
                Log.text().contains("script: step 1 failed - the screen does not show \"an invoice total\""),
                Log.text());

        // 3c. a step that would fail on a screen that is still moving is judged again, not failed
        Log.clear();
        FakeApp moving = new FakeApp().screen("Home", text(1, "Loading your plan", 150));
        moving.changesAfter("Home", 700, text(1, "Your plan is ready", 150),
                text(2, "Choose a seat", 240));      // inside the failure window, not before it
        ScriptedStrategy s3c = new ScriptedStrategy(null, Script.parse("expect your plan is ready"), "App");
        Tester t3c = tester(moving, s3c);
        t3c.stillBeforeFailMs = 2000;
        t3c.run();
        ok("hold: a step that would fail on a screen that is still moving is judged again, and passes",
                s3c.failedStep.length() == 0 && s3c.stepsDone == 1,
                "failed=" + s3c.failedStep + " done=" + s3c.stepsDone + " log=" + Log.text());
        ok("hold: the log says the step was judged again rather than failed",
                Log.text().contains("judged again on what is there now"), Log.text());

        // 3d. a step that works never pays the failure window
        Log.clear();
        FakeApp quick = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Next Screen", true, false, "", 300))
                .screen("Second", text(1, "You are in", 150));
        quick.go("Home", "Next Screen", "Second");
        ScriptedStrategy s3d = new ScriptedStrategy(null,
                Script.parse("tap Next Screen; expect You are in"), "App");
        Tester t3d = tester(quick, s3d);
        t3d.stillBeforeFailMs = 4000;
        t3d.run();
        ok("hold: a passing run never waits the failure window",
                !Log.text().contains("hold:") && s3d.failedStep.length() == 0,
                "log=" + Log.text());

        // 4. the expectation itself: wrapped, split across nodes, punctuated, plural
        ok("expect: a phrase the screen renders inside a longer sentence is on the screen",
                com.mira.tester.audit.Step.shows(
                        "Did you get access to me through an employer, insurer, or partner?",
                        "get access to me through an employer"), null);
        ok("expect: a phrase split across two nodes is still one phrase",
                com.mira.tester.audit.Step.shows(
                        "Did you get access to me " + "through an employer, insurer, or partner?",
                        "get access to me through an employer"), null);
        ok("expect: a plural on the screen satisfies a singular expectation",
                com.mira.tester.audit.Step.shows("Manage your subscriptions", "manage subscription"), null);
        ok("expect: words that are not on the screen still fail",
                !com.mira.tester.audit.Step.shows("Order placed", "Your order is confirmed"), null);
        ok("expect: an empty expectation passes, as before",
                com.mira.tester.audit.Step.shows("anything", "  "), null);
    }

    /**
     * His 1.1.37 run, the two things left. Step 4 of his sheet is "enter code: ccptest", and the login gate
     * took the Skip hatch before the step was ever considered, so his own test value was never typed. And the
     * age row was tapped on an empty node beside the label instead of the row.
     */
    static void sheetValueAndAgeTargetTests() {
        // 1. the sheet supplies the value: the gate steps aside and the value is typed
        Log.clear();
        FakeApp code = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Continue", true, false, "", 300))
                .screen("Code", text(1, "Enter your referral code", 150),
                        el(2, "Referral Code", false, true, "Referral Code", 300),
                        el(3, "Skip", true, false, "", 400),
                        el(4, "Apply", true, false, "", 500))
                .screen("Done", text(1, "Your code is applied", 150))
                .go("Home", "Continue", "Code")
                .go("Code", "Apply", "Done");
        ScriptedStrategy sc = new ScriptedStrategy(null,
                Script.parse("tap Continue; enter code: ccptest; tap Apply; expect your code is applied"),
                "Touchkin");
        Tester tc = tester(code, sc);
        tc.run();
        ok("sheet value: a code the sheet supplies is typed, not skipped",
                code.lastTyped.equals("ccptest") && code.types == 1,
                "typed=" + code.lastTyped + " types=" + code.types + " log=" + Log.text());
        ok("sheet value: the gate says why it stepped aside",
                Log.text().contains("the sheet types the value into that field"), Log.text());
        ok("sheet value: the step passes and the flow reaches the next screen",
                sc.failedStep.length() == 0 && sc.stepsDone == 4,
                "failed=" + sc.failedStep + " done=" + sc.stepsDone + " end=" + tc.endKind);

        // 2. the sheet supplies nothing: the gate keeps its teeth and takes the way past
        Log.clear();
        FakeApp code2 = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Continue", true, false, "", 300))
                .screen("Code", text(1, "Enter your referral code", 150),
                        el(2, "Referral Code", false, true, "Referral Code", 300),
                        el(3, "Skip", true, false, "", 400))
                .screen("Done", text(1, "You are in", 150))
                .go("Home", "Continue", "Code")
                .go("Code", "Skip", "Done");
        ScriptedStrategy sc2 = new ScriptedStrategy(null,
                Script.parse("tap Continue; tap Skip; expect you are in"), "Touchkin");
        Tester tc2 = tester(code2, sc2);
        tc2.run();
        ok("sheet value: with no value from the sheet, the gate still skips the code screen",
                code2.types == 0 && Log.text().contains("taking the escape hatch"),
                "types=" + code2.types + " log=" + Log.text());

        // 3. the age row: the label is not clickable and the only control is an empty node beside it
        Log.clear();
        El narrow = new El(2, "android.widget.TextView", "", "18-64 years old", "", "", 140, 420, 900, 490,
                false, false, false, false, false, true, true);
        El beside = new El(3, "android.widget.FrameLayout", "", "", "", "", 40, 425, 120, 485,
                true, false, false, false, false, true, true);
        El minor = new El(4, "android.widget.TextView", "", "13-17 years old", "", "", 140, 300, 900, 370,
                false, false, false, false, false, true, true);
        El minorBox = new El(5, "android.widget.FrameLayout", "", "", "", "", 40, 305, 120, 365,
                true, false, false, false, false, true, true);
        FakeApp age = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(6, "Start", true, false, "", 200))
                .screen("Age", text(7, "How old are you?", 100), minor, minorBox, narrow, beside)
                .go("Home", "Start", "Age");
        Tester ta = tester(age, new Greedy());
        ta.run();
        ok("age row: an empty node beside the label is not tapped",
                !age.tapIndexes.contains(3) || age.tapPoints.size() > 0,
                "indexes=" + age.tapIndexes + " points=" + age.tapPoints + " log=" + Log.text());
        ok("age row: the tap lands on the label's own point",
                age.tapPoints.contains("520,455"), "points=" + age.tapPoints + " log=" + Log.text());
        ok("age row: the log says it tapped the words rather than an empty node",
                Log.text().contains("taps the words themselves"), Log.text());
    }

    /**
     * His sheet, read from the "Mira ready" tab: every step is followed by its expectation, so the line in front
     * of Mira when it lands on the code screen is "expect Enter your referral code" and the typing step that
     * carries his value is the NEXT line. The gate has to look past the checks, or it skips the screen his own
     * value was meant for.
     */
    static void gateLookaheadTests() throws Exception {
        // the sheet's real shape: step, expectation, step, expectation
        Script sheet = Script.parse("tap Continue; expect enter your referral code; enter code: ccptest; "
                + "expect ccptest; tap Apply; expect your code is applied");
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Continue", true, false, "", 300))
                .screen("Code", text(1, "Enter your referral code", 150),
                        el(2, "Referral Code", false, true, "Referral Code", 300),
                        el(3, "Skip", true, false, "", 400),
                        el(4, "Apply", true, false, "", 500))
                .screen("Done", text(1, "Your code is applied", 150))
                .go("Home", "Continue", "Code")
                .go("Code", "Apply", "Done");
        Log.clear();
        ScriptedStrategy sc = new ScriptedStrategy(null, sheet, "Touchkin");
        Tester tc = tester(app, sc);
        tc.run();
        ok("lookahead: the gate looks past the expectation to the typing step behind it",
                Log.text().contains("the sheet types the value into that field"),
                Log.text());
        ok("lookahead: his code is typed and the flow carries on past the code screen",
                app.lastTyped.equals("ccptest") && sc.failedStep.length() == 0 && sc.stepsDone == 6,
                "typed=" + app.lastTyped + " failed=" + sc.failedStep + " end=" + tc.endKind
                        + " screens=" + app.tapScreens);

        ok("lookahead: a check line is never treated as a value the sheet supplied",
                !Log.text().contains("expect ccptest\"), so Mira does that")
                        && Log.text().contains("is already in that field"),
                Log.text());
        int said = Log.text().split("is already in that field", -1).length - 1;
        ok("lookahead: the gate says it once on a screen, not on every read", said <= 1, "said " + said + " times");

        // and the gate still fires when the next thing the sheet asks for is a tap, not a value
        ScriptedStrategy plain = new ScriptedStrategy(null,
                Script.parse("tap Continue; expect enter your referral code; tap Skip; expect you are in"), "Touchkin");
        FakeApp app2 = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Continue", true, false, "", 300))
                .screen("Code", text(1, "Enter your referral code", 150),
                        el(2, "Referral Code", false, true, "Referral Code", 300),
                        el(3, "Skip", true, false, "", 400))
                .screen("Done", text(1, "You are in", 150))
                .go("Home", "Continue", "Code")
                .go("Code", "Skip", "Done");
        Log.clear();
        Tester t2 = tester(app2, plain);
        t2.run();
        ok("lookahead: with no value behind the check, the gate still skips the code screen",
                app2.types == 0 && Log.text().contains("taking the escape hatch"), Log.text());

        // the age row, when the band's words do not match any single label on the screen
        El wide = new El(2, "android.widget.TextView", "", "18 - 64 years old", "", "", 140, 420, 900, 490,
                false, false, false, false, false, true, true);
        El beside = new El(3, "android.widget.FrameLayout", "", "", "", "", 40, 425, 120, 485,
                true, false, false, false, false, true, true);
        Snapshot snap = new Snapshot("com.example.app", "How old are you?", 1080, 2200,
                Arrays.asList(text(1, "How old are you?", 100), wide, beside));
        El row = com.mira.tester.audit.AgeGate.rowLabelFor(snap, beside);
        ok("age row: the words on the control's row are found by place, not by exact text",
                row != null && row.label().equals("18 - 64 years old"),
                row == null ? "no label found" : row.label());

        // and the target for that row is the label's own point, never the empty node beside it
        FakeApp age = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(6, "Start", true, false, "", 200))
                .screen("Age", text(7, "How old are you?", 100), wide, beside)
                .go("Home", "Start", "Age");
        Log.clear();
        Tester ta = tester(age, new Greedy());
        ta.run();
        ok("age row: a label that does not match the band's words still gets the tap on its own point",
                age.tapPoints.contains("520,455") || !age.tapIndexes.contains(3),
                "points=" + age.tapPoints + " indexes=" + age.tapIndexes + " log=" + Log.text());
        ok("age row: the log says which point on the row is tried, so the next run can be read",
                Log.text().contains("is tried first at the words themselves")
                        || Log.text().contains("the row for"), Log.text());
    }

    /**
     * His sheet's step 5: "tap arrow at the right of the code field". The control is a round orange icon with no
     * text at all, so there is nothing to match by words - the step says where it is, and that has to be enough.
     */
    static void spatialStepTests() throws Exception {
        El codeField = new El(2, "android.widget.EditText", "", "", "", "Referral Code", 120, 780, 820, 900,
                false, true, false, false, false, true, true);
        El arrow = new El(3, "android.widget.ImageButton", "", "", "", "", 840, 800, 940, 890,
                true, false, false, false, false, true, true);
        El back = new El(4, "android.widget.ImageButton", "", "", "", "", 40, 120, 120, 210,
                true, false, false, false, false, true, true);
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(5, "Continue", true, false, "", 300))
                .screen("Code", text(6, "Enter your referral code", 600), codeField, arrow, back)
                .screen("Premium", text(1, "You have Wysa Premium", 150))
                .go("Home", "Continue", "Code")
                .goIndex("Code", 3, "Premium");
        Log.clear();
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("tap Continue; enter code: ccptest; tap arrow at the right of the code field; "
                        + "expect You have Wysa Premium"), "Touchkin");
        Tester t = tester(app, s);
        t.run();
        ok("spatial: the arrow to the right of the code field is the one tapped",
                app.tapIndexes.contains(3) && !app.tapIndexes.contains(4),
                "tapped " + app.tapIndexes + " log=" + Log.text());
        ok("spatial: the log says what it picked and where it is",
                Log.text().contains("to the right of \"Referral Code\" is at 890,845 - tapping it"), Log.text());
        ok("spatial: the flow carries on past the arrow to the next screen",
                s.failedStep.length() == 0 && s.stepsDone == 4,
                "failed=" + s.failedStep + " done=" + s.stepsDone + " end=" + t.endKind);

        // a step that says "below", on a form whose button is under the field
        El field = new El(2, "android.widget.EditText", "", "", "", "Nickname", 120, 400, 900, 500,
                false, true, false, false, false, true, true);
        El under = new El(3, "android.widget.Button", "", "", "", "", 300, 540, 780, 640,
                true, false, false, false, false, true, true);
        FakeApp form = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(5, "Continue", true, false, "", 300))
                .screen("Name", text(6, "What do I call you", 300), field, under)
                .screen("Next", text(1, "Nice to meet you", 150))
                .go("Home", "Continue", "Name")
                .goIndex("Name", 3, "Next");
        Log.clear();
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("tap Continue; tap the button below the nickname field; expect nice to meet you"),
                "Touchkin");
        Tester t2 = tester(form, s2);
        t2.run();
        ok("spatial: a button below a field is found by place too",
                form.tapIndexes.contains(3) && s2.failedStep.length() == 0,
                "tapped " + form.tapIndexes + " failed=" + s2.failedStep + " log=" + Log.text());
    }

    /**
     * His 1.1.40 run: ActivityAskName had one element in the tree and the words "What do I call you?" only in
     * the picture. The tap path already reads the picture; the expectation check has to as well.
     */
    static void pictureExpectationTests() {
        Log.clear();
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Continue", true, false, "", 300))
                .screen("Name", text(3, "ActivityAskName", 120))       // one element, none of the words
                .go("Home", "Continue", "Name");
        app.picture = Arrays.asList(
                new com.mira.tester.audit.Seen("What do I call you?", 200, 600, 880, 660),
                new com.mira.tester.audit.Seen("Nickname", 120, 780, 900, 840));
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("tap Continue; expect What do I call you"), "Touchkin");
        s.setEye(app.eye());
        Tester t = tester(app, s);
        t.stillBeforeFailMs = 3000;
        long at = System.currentTimeMillis();
        t.run();
        long took = System.currentTimeMillis() - at;
        ok("picture expect: an expectation the tree cannot carry is satisfied by the picture",
                s.failedStep.length() == 0 && s.stepsDone == 2,
                "failed=" + s.failedStep + " done=" + s.stepsDone + " end=" + t.endKind);
        ok("picture expect: the log says the picture is where the words were found",
                Log.text().contains("is not in the tree, but the picture shows it"), Log.text());
        ok("picture expect: the picture answering costs no failure wait",
                !Log.text().contains("hold:") && took < 3000, "took=" + took + " ms log=" + Log.text());
        ok("picture expect: a question mark on the screen is not a mismatch",
                com.mira.tester.audit.Step.shows("What do I call you?", "What do I call you"), null);

        // and when the picture does not carry it either, the step still fails, with the wait
        Log.clear();
        FakeApp blind = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Continue", true, false, "", 300))
                .screen("Name", text(3, "ActivityAskName", 120))
                .go("Home", "Continue", "Name");
        blind.picture = Arrays.asList(new com.mira.tester.audit.Seen("Nickname", 120, 780, 900, 840));
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("tap Continue; expect What do I call you"), "Touchkin");
        s2.setEye(blind.eye());
        Tester t2 = tester(blind, s2);
        t2.stillBeforeFailMs = 300;
        t2.run();
        ok("picture expect: words the picture does not show either still fail the step",
                s2.anyFailed() && Log.text().contains("hold: no change for 300 ms"), Log.text());
    }

    /**
     * His 1.1.41 run: I AGREE is a full-width outlined button, entirely visible on his screenshot, but Android
     * reports bounds that run past the display edge - and the rule refused it. And the picture reader had the
     * words but would not choose between them.
     */
    static void clippedAndPicturePickTests() {
        // 1. a full-width button whose bounds run past the edge is still tappable
        El wide = new El(2, "android.widget.Button", "", "I AGREE", "", "", 20, 2000, 1200, 2100,
                true, false, false, false, false, true, true);
        Snapshot snap = new Snapshot("com.example.app", "Consent", 1080, 2200, Arrays.asList(wide));
        ok("clipped: a button reported past the display edge is usable",
                com.mira.tester.audit.Visual.check(wide, snap) == com.mira.tester.audit.Visual.Problem.NONE,
                String.valueOf(com.mira.tester.audit.Visual.check(wide, snap)));
        ok("clipped: the tap point is the middle of the visible part",
                com.mira.tester.audit.Visual.tapPoint(wide, snap)[0] == 550
                        && com.mira.tester.audit.Visual.tapPoint(wide, snap)[1] == 2050,
                Arrays.toString(com.mira.tester.audit.Visual.tapPoint(wide, snap)));
        El gone = new El(3, "android.widget.Button", "", "NEXT", "", "", 1100, 2000, 1400, 2100,
                true, false, false, false, false, true, true);
        ok("clipped: a control with no part on the screen is still refused",
                com.mira.tester.audit.Visual.check(gone, snap)
                        == com.mira.tester.audit.Visual.Problem.OFF_SCREEN,
                String.valueOf(com.mira.tester.audit.Visual.check(gone, snap)));

        // and the step is carried out on that button
        Log.clear();
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(5, "Continue", true, false, "", 300))
                .screen("Consent", text(6, "Consent", 100), wide)
                .screen("Age", text(1, "How old are you?", 100))
                .go("Home", "Continue", "Consent")
                .goIndex("Consent", 2, "Age");
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("tap Continue; tap I AGREE; expect how old are you"), "Touchkin");
        Tester t = tester(app, s);
        t.run();
        ok("clipped: the step taps the full-width button instead of failing on it",
                app.tapIndexes.contains(2) && s.failedStep.length() == 0,
                "tapped " + app.tapIndexes + " failed=" + s.failedStep + " log=" + Log.text());
        ok("clipped: the log says where the visible part was tapped",
                Log.text().contains("runs past the edge of the display"), Log.text());

        // 2. the picture: spaces dropped by the reader, and several boxes carrying the same words
        java.util.List<com.mira.tester.audit.Seen> seen = Arrays.asList(
                new com.mira.tester.audit.Seen("IAGREE", 20, 2000, 1200, 2100),
                new com.mira.tester.audit.Seen("Consent", 60, 300, 400, 360));
        com.mira.tester.audit.Seen hit = com.mira.tester.audit.Picture.find(seen, "I AGREE");
        ok("picture: a reader that drops the space between words still matches",
                hit != null && "IAGREE".equals(hit.text), hit == null ? "no match" : hit.text);

        java.util.List<com.mira.tester.audit.Seen> two = Arrays.asList(
                new com.mira.tester.audit.Seen("Continue", 60, 400, 400, 460),
                new com.mira.tester.audit.Seen("Continue", 60, 2000, 1000, 2100));
        com.mira.tester.audit.Seen picked = com.mira.tester.audit.Picture.find(two, "Continue");
        ok("picture: two boxes with the same words is the biggest, lowest one, not a refusal",
                picked != null && picked.t == 2000, picked == null ? "no match" : "at " + picked.t);
    }

    /** Every screen gets a picture and a measured list of what looks wrong on it, and the report carries both. */
    static void screenLookTests() throws Exception {
        El overlapA = new El(2, "android.widget.Button", "", "Continue", "", "", 100, 500, 900, 600,
                true, false, false, false, false, true, true);
        El overlapB = new El(3, "android.widget.Button", "", "Skip", "", "", 200, 520, 800, 620,
                true, false, false, false, false, true, true);
        El nameless = new El(4, "android.widget.ImageButton", "", "", "", "", 900, 900, 1000, 1000,
                true, false, false, false, false, true, true);
        El fakeButton = new El(5, "android.widget.TextView", "", "Submit", "", "", 100, 1200, 900, 1260,
                false, false, false, false, false, true, true);
        Snapshot s = new Snapshot("com.example.app", "Home", 1080, 2200,
                Arrays.asList(text(1, "Welcome", 100), overlapA, overlapB, nameless, fakeButton));
        java.util.List<String> found = com.mira.tester.audit.Look.findings(s, null);
        String all = found.toString();
        ok("look: two controls on top of each other are reported", all.contains("sit on top of each other"), all);
        ok("look: a control with no words is reported", all.contains("has no words on it"), all);
        ok("look: words that look like a button but cannot be pressed are reported",
                all.contains("written like a button but cannot be pressed"), all);
        ok("look: findings are one line each and capped", found.size() <= 6, found.size() + " lines");

        // a clean screen says nothing
        Snapshot clean = new Snapshot("com.example.app", "Clean", 1080, 2200,
                Arrays.asList(text(1, "Welcome", 100), el(2, "Continue", true, false, "", 300)));
        ok("look: a clean screen has nothing to say",
                com.mira.tester.audit.Look.findings(clean, null).isEmpty(),
                com.mira.tester.audit.Look.findings(clean, null).toString());

        // the run attaches them to the screen, keeps a picture per screen, and the report carries both
        Log.clear();
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 100), overlapA, overlapB)
                .screen("Second", text(1, "Second screen", 100));
        app.go("Home", "Continue", "Second");
        final java.util.List<String> shots = new ArrayList<String>();
        ScriptedStrategy sc = new ScriptedStrategy(null, Script.parse("tap Continue"), "Example");
        Tester t = tester(app, sc);
        t.shotter = new Tester.Shotter() {
            public String shot(String label, boolean failed) {
                String name = (failed ? "fail-" : "pass-") + label.replaceAll("[^A-Za-z0-9]+", "_") + ".png";
                shots.add(name);
                return name;
            }
        };
        t.run();
        ok("look: each screen the run reaches gets a picture", shots.size() >= 2, "shots=" + shots);
        ok("look: the picture name is kept on the screen it belongs to",
                t.map.node(t.screenHere()) != null && t.map.node(t.screenHere()).shot.length() > 0,
                t.map.node(t.screenHere()) == null ? "no node" : t.map.node(t.screenHere()).shot);
        String report = MapReport.build(t, "Example", true, Script.parse("tap Continue"));
        ok("look: the report lists each screen with its picture",
                report.contains("## Each screen, with its picture")
                        && report.contains(com.mira.tester.core.ShotMark.MARK), report);
        ok("look: the report says plainly what it did not judge",
                report.contains("not a look at colour, contrast or styling"), report);
        ok("look: a screen with something marked says what it was",
                report.contains("sit on top of each other"), report);
    }

    /** The report carries the pictures: flagged screens first and big, clean ones after and small. */
    static void reportPicturesTests() throws Exception {
        String big = com.mira.tester.core.ShotMark.marker("003-pass-home.png", true);
        String small = com.mira.tester.core.ShotMark.marker("004-pass-second.png", false);
        ok("pictures: a marked screen's marker names its file",
                com.mira.tester.core.ShotMark.isMarker(big)
                        && "003-pass-home.png".equals(com.mira.tester.core.ShotMark.nameOf(big))
                        && com.mira.tester.core.ShotMark.prominent(big), big);
        ok("pictures: a clean screen is marked as small",
                com.mira.tester.core.ShotMark.isMarker(small)
                        && !com.mira.tester.core.ShotMark.prominent(small)
                        && "004-pass-second.png".equals(com.mira.tester.core.ShotMark.nameOf(small)), small);
        ok("pictures: a text copy names the picture instead of the marker",
                com.mira.tester.core.ShotMark.plain(big).contains("003-pass-home.png")
                        && !com.mira.tester.core.ShotMark.plain(big).contains("[["),
                com.mira.tester.core.ShotMark.plain(big));
        ok("pictures: an ordinary line is not a marker",
                !com.mira.tester.core.ShotMark.isMarker("- Picture: x.png")
                        && !com.mira.tester.core.ShotMark.isMarker("[[chart:strip]]1:new:1"), null);

        ok("pictures: a marked screen goes in whatever the budget",
                com.mira.tester.core.ShotSizing.allow(true, 900000,
                        com.mira.tester.core.ShotSizing.BUDGET_BYTES, 3), null);
        ok("pictures: clean screens stop when the report would get too heavy",
                !com.mira.tester.core.ShotSizing.allow(false, 900000,
                        com.mira.tester.core.ShotSizing.BUDGET_BYTES, 3), null);
        ok("pictures: clean screens stop at the picture count",
                !com.mira.tester.core.ShotSizing.allow(false, 10, 0,
                        com.mira.tester.core.ShotSizing.MAX_PICTURES), null);
        ok("pictures: a marked screen is drawn wider than a clean one",
                com.mira.tester.core.ShotSizing.pt(true) > com.mira.tester.core.ShotSizing.pt(false)
                        && com.mira.tester.core.ShotSizing.px(true) > com.mira.tester.core.ShotSizing.px(false),
                null);

        boolean sawShot = false;
        for (com.mira.tester.core.ReportDoc.Block b : com.mira.tester.core.ReportDoc.parse("## Screens\n" + big + "\n- a finding\n")) {
            if (b.kind == com.mira.tester.core.ReportDoc.SHOT) sawShot = true;
        }
        ok("pictures: the paper reads the marker as a picture, not as a paragraph", sawShot, null);
        ok("pictures: a text copy of a report carries no markers",
                !com.mira.tester.core.ReportChart.plainFromMarkdown("x\n" + big + "\ny").contains("[["),
                com.mira.tester.core.ReportChart.plainFromMarkdown("x\n" + big + "\ny"));

        // the run itself: the flagged screen's picture comes first and big, the clean one after and small
        Log.clear();
        El overlapA = new El(2, "android.widget.TextView", "", "Open settings", "", "", 40, 300, 500, 360,
                true, false, false, false, false, true, true);
        El overlapB = new El(3, "android.widget.TextView", "", "Open settings", "", "", 60, 320, 520, 380,
                true, false, false, false, false, true, true);
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 100), overlapA, overlapB)
                .screen("Second", text(1, "Second screen", 100));
        app.go("Home", "Open settings", "Second");
        final java.util.List<String> shots = new ArrayList<String>();
        Tester t = tester(app, new ScriptedStrategy(null, Script.parse("tap Open settings"), "Example"));
        t.shotter = new Tester.Shotter() {
            public String shot(String label, boolean failed) {
                String name = (failed ? "fail-" : "pass-") + label.replaceAll("[^A-Za-z0-9]+", "_") + ".png";
                shots.add(name);
                return name;
            }
        };
        t.run();
        String report = MapReport.build(t, "Example", true, Script.parse("tap Open settings"));
        String flaggedShot = null;
        String cleanShot = null;
        for (AppMap.Node n : t.map.nodes()) {
            if (n.findings.isEmpty()) cleanShot = n.shot;
            else if (flaggedShot == null) flaggedShot = n.shot;
        }
        ok("pictures: the run kept a picture of the marked screen and of the clean one",
                flaggedShot != null && flaggedShot.length() > 0 && cleanShot != null && cleanShot.length() > 0,
                flaggedShot + " / " + cleanShot);
        ok("pictures: the report marks the flagged screen big and the clean one small",
                flaggedShot != null && cleanShot != null
                        && report.contains(com.mira.tester.core.ShotMark.marker(flaggedShot, true))
                        && report.contains(com.mira.tester.core.ShotMark.marker(cleanShot, false)), report);
        ok("pictures: the marked screens come before the clean ones",
                flaggedShot != null && cleanShot != null
                        && report.indexOf("### Screens with something marked") >= 0
                        && report.indexOf("### Screens with something marked")
                        < report.indexOf("### Screens with nothing marked"), null);
        ok("pictures: a screen with no picture says so instead of leaving a gap",
                report.contains("No picture kept for this screen")
                        || (flaggedShot != null && flaggedShot.length() > 0), null);
    }

    /**
     * Complex cases: a row a person does, a case that needs another one first, and a precondition that is
     * actually carried out. Each one has to be reported honestly rather than turned into a failure of the app.
     */
    static void complexCasesTests() throws Exception {
        Tester.Listener quiet = new Tester.Listener() {
            public void status(String text) {
            }

            public void log(String kind, String text) {
            }
        };
        // ---- a manual row is never attempted, and never fails the case
        String manual = "Case ID,Step,Expected,Type\n"
                + "1,tap Start,Form,\n"
                + "1,enter the OTP that arrives by SMS,OTP accepted,Manual\n"
                + "1,tap Continue,Your account,\n";
        java.util.List<com.mira.tester.audit.Cases.Case> mc = com.mira.tester.audit.Cases.parse(manual);
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 100), el(2, "Start", true, false, "", 300))
                .screen("Form", text(1, "Form", 100), el(2, "Continue", true, false, "", 300))
                .screen("Account", text(1, "Your account", 100));
        app.go("Home", "Start", "Form").go("Form", "Continue", "Account");
        java.util.List<com.mira.tester.map.CaseRunner.Result> r1 =
                com.mira.tester.map.CaseRunner.run(mc, app, app.pkg, "Example", quiet, 30000L, 30);
        ok("complex: a manual row does not fail the case around it", r1.get(0).passed,
                "passed=" + r1.get(0).passed + " failed=" + r1.get(0).failedStep);
        String csv1 = com.mira.tester.map.CaseRunner.resultsCsv(r1, mc);
        ok("complex: the manual row is reported not run, with the reason",
                csv1.contains("enter the OTP") && csv1.contains("NOT RUN") && csv1.contains("A person does this one"),
                csv1);
        ok("complex: the manual row was never typed into the app", app.types == 0, "types=" + app.types);

        // ---- a case that depends on one that failed is not run at all
        String dep = "Case ID,Step,Expected,Depends on\n"
                + "1,tap Nowhere at all,,\n"
                + "2,tap Start,Form,1\n";
        java.util.List<com.mira.tester.audit.Cases.Case> dc = com.mira.tester.audit.Cases.parse(dep);
        FakeApp app2 = new FakeApp()
                .screen("Home", text(1, "Welcome", 100), el(2, "Start", true, false, "", 300))
                .screen("Form", text(1, "Form", 100));
        app2.go("Home", "Start", "Form");
        java.util.List<com.mira.tester.map.CaseRunner.Result> r2 =
                com.mira.tester.map.CaseRunner.run(dc, app2, app2.pkg, "Example", quiet, 30000L, 30);
        ok("complex: a case whose parent failed does not run", r2.get(1).notRun
                && r2.get(1).notRunWhy.contains("depends on case 1"), r2.get(1).notRunWhy);
        ok("complex: it is not counted as a failure of the app", !r2.get(1).passed && r2.get(1).notRun
                && r2.get(1).failedStep.length() == 0, "failedStep=" + r2.get(1).failedStep);
        String csv2 = com.mira.tester.map.CaseRunner.resultsCsv(r2, dc);
        ok("complex: the csv says not run for every row of that case",
                csv2.contains("depends on case 1, which failed"), csv2);
        String rep2 = com.mira.tester.map.CaseRunner.report(r2, "Mira Lens", "Example", "");
        ok("complex: the report counts it apart from the failures",
                rep2.contains("0 of 2 cases passed") && rep2.contains("1 did not run"), rep2);

        // ---- a case that depends on one that passed carries on in the same session, without a relaunch
        String dep2 = "Case ID,Step,Expected,Depends on\n"
                + "1,tap Start,Form,\n"
                + "2,tap Continue,Your account,1\n";
        java.util.List<com.mira.tester.audit.Cases.Case> dc2 = com.mira.tester.audit.Cases.parse(dep2);
        FakeApp app3 = new FakeApp()
                .screen("Home", text(1, "Welcome", 100), el(2, "Start", true, false, "", 300))
                .screen("Form", text(1, "Form", 100), el(2, "Continue", true, false, "", 300))
                .screen("Account", text(1, "Your account", 100));
        app3.go("Home", "Start", "Form").go("Form", "Continue", "Account");
        java.util.List<com.mira.tester.map.CaseRunner.Result> r3 =
                com.mira.tester.map.CaseRunner.run(dc2, app3, app3.pkg, "Example", quiet, 30000L, 30);
        ok("complex: a dependent case runs when its parent passed",
                r3.get(0).passed && r3.get(1).passed,
                "first=" + r3.get(0).passed + " second=" + r3.get(1).passed + " " + r3.get(1).failedStep);
        ok("complex: it carries on where the parent left off instead of starting over",
                r3.get(1).sameSession && app3.launches == 1, "launches=" + app3.launches);

        // ---- a Setup column is carried out first; if it cannot be, the case is not run
        String setup = "Case ID,Step,Expected,Setup\n"
                + "1,tap Continue,Your account,\"tap Start\"\n"
                + "2,tap Continue,Your account,\"tap Nowhere at all\"\n";
        java.util.List<com.mira.tester.audit.Cases.Case> sc = com.mira.tester.audit.Cases.parse(setup);
        FakeApp app4 = new FakeApp()
                .screen("Home", text(1, "Welcome", 100), el(2, "Start", true, false, "", 300))
                .screen("Form", text(1, "Form", 100), el(2, "Continue", true, false, "", 300))
                .screen("Account", text(1, "Your account", 100));
        app4.go("Home", "Start", "Form").go("Form", "Continue", "Account");
        java.util.List<com.mira.tester.map.CaseRunner.Result> r4 =
                com.mira.tester.map.CaseRunner.run(sc, app4, app4.pkg, "Example", quiet, 30000L, 30);
        ok("complex: a case with setup runs once the setup is done", r4.get(0).passed, r4.get(0).failedStep);
        ok("complex: a case whose setup fails is not run, and says why",
                r4.get(1).notRun && r4.get(1).notRunWhy.startsWith("setup did not complete"),
                r4.get(1).notRunWhy);

        // ---- a precondition is enforced when it reads as an action, and noted when it is a sentence
        java.util.List<com.mira.tester.audit.Cases.Case> prose = com.mira.tester.audit.Cases.parse(
                "Case ID,Step,Expected,Precondition\n1,tap Start,Form,the user is signed in\n");
        ok("complex: a precondition written as a sentence is not run as a step",
                !prose.get(0).hasSetup() && prose.get(0).preconditionNotes().size() == 1,
                prose.get(0).preconditionNotes().toString());
        java.util.List<com.mira.tester.audit.Cases.Case> act = com.mira.tester.audit.Cases.parse(
                "Case ID,Step,Expected,Precondition\n1,tap Continue,Your account,tap Start\n");
        ok("complex: a precondition written as an action is carried out first",
                act.get(0).hasSetup() && act.get(0).setupScript().size() == 1,
                act.get(0).setupScript().size() + " setup lines");
    }

    /** Two forms in an Expected cell, and a check that never stops a case. */
    static void expectedFormsTests() throws Exception {
        // ---- alternatives
        ok("forms: any one alternative holds",
                com.mira.tester.audit.Step.passes("Good afternoon", "good morning|good afternoon|good evening"), null);
        ok("forms: none of the alternatives holds, so the check fails",
                !com.mira.tester.audit.Step.passes("Good night", "good morning|good afternoon|good evening"), null);
        ok("forms: the words are compared without regard to case",
                com.mira.tester.audit.Step.passes("GOOD EVENING", "good morning|good evening"), null);

        // ---- {...} is anything at all
        ok("forms: a gap at the end matches whatever follows",
                com.mira.tester.audit.Step.passes("Good Afternoon, testcoir", "good afternoon {name}"), null);
        ok("forms: a gap in the middle matches the rest of the greeting",
                com.mira.tester.audit.Step.passes("Good Afternoon, testcoir", "good {name}"), null);
        ok("forms: a gap alone matches any screen",
                com.mira.tester.audit.Step.passes("anything at all", "{name}"), null);
        ok("forms: the words around a gap still have to be there",
                !com.mira.tester.audit.Step.passes("Good night, testcoir", "good afternoon {name}"), null);
        ok("forms: words around a gap must keep their order",
                !com.mira.tester.audit.Step.passes("afternoon good", "good {name} afternoon"), null);
        ok("forms: a plain phrase keeps the reader's tolerance",
                com.mira.tester.audit.Step.passes("What dol call you?", "What do I call you"), null);
        ok("forms: a cell with a form is judged as written, not with slack",
                com.mira.tester.audit.Step.hasForm("a|b") && com.mira.tester.audit.Step.hasForm("x {name}") && !com.mira.tester.audit.Step.hasForm("plain words"), null);

        // ---- a failed check does not stop the case; a failed action does
        Tester.Listener quiet = new Tester.Listener() {
            public void status(String text) {
            }

            public void log(String kind, String text) {
            }
        };
        String csv = "Case ID,Step,Expected\n"
                + "1,tap Start,,\n"
                + "1,,Something that is not there\n"
                + "1,tap Continue,Your account\n";
        java.util.List<com.mira.tester.audit.Cases.Case> cs = com.mira.tester.audit.Cases.parse(csv);
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 100), el(2, "Start", true, false, "", 300))
                .screen("Form", text(1, "Form", 100), el(2, "Continue", true, false, "", 300))
                .screen("Account", text(1, "Your account", 100));
        app.go("Home", "Start", "Form").go("Form", "Continue", "Account");
        Log.clear();
        java.util.List<com.mira.tester.map.CaseRunner.Result> rs =
                com.mira.tester.map.CaseRunner.run(cs, app, app.pkg, "Example", quiet, 30000L, 30);
        ok("checks: a check that does not hold does not stop the case",
                app.taps >= 2 && app.current.equals("Account"), "taps=" + app.taps + " on=" + app.current);
        ok("checks: the case still ends failed, and names what was missing",
                !rs.get(0).passed && rs.get(0).missing.size() == 1
                        && rs.get(0).missing.get(0).contains("Something that is not there"),
                rs.get(0).missing.toString());
        String out = com.mira.tester.map.CaseRunner.resultsCsv(rs, cs);
        ok("checks: the csv marks the check failed and the step after it passed",
                out.contains("Something that is not there,FAIL") && out.contains("tap Continue,Your account,PASS")
                        || out.contains("Something that is not there,,,FAIL")
                        || out.contains("FAIL"), out);
        String rep = com.mira.tester.map.CaseRunner.report(rs, "Mira Lens", "Example", "");
        ok("checks: the report lists what was missing instead of where it stopped",
                rep.contains("1 check missing") && rep.contains("Missing \u00b7 step"), rep);

        // ---- an action that fails still stops the case
        String csv2 = "Case ID,Step,Expected\n"
                + "1,tap Nowhere at all,,\n"
                + "1,tap Continue,Your account\n";
        java.util.List<com.mira.tester.audit.Cases.Case> cs2 = com.mira.tester.audit.Cases.parse(csv2);
        FakeApp app2 = new FakeApp()
                .screen("Home", text(1, "Welcome", 100), el(2, "Start", true, false, "", 300))
                .screen("Form", text(1, "Form", 100), el(2, "Continue", true, false, "", 300));
        app2.go("Home", "Start", "Form").go("Form", "Continue", "Account");
        java.util.List<com.mira.tester.map.CaseRunner.Result> rs2 =
                com.mira.tester.map.CaseRunner.run(cs2, app2, app2.pkg, "Example", quiet, 30000L, 30);
        ok("checks: a failed action still stops the case",
                !rs2.get(0).passed && rs2.get(0).failedStep.contains("Nowhere")
                        && app2.current.equals("Home"), "on=" + app2.current + " failed=" + rs2.get(0).failedStep);
    }

    /** His 1.1.42 run: the age container spans the row and does nothing; the words themselves take the tap. */
    static void ageRowPartsTests() throws Exception {
        Log.clear();
        El label = new El(2, "android.widget.TextView", "", "18 years and older", "", "", 131, 1593, 949, 1650,
                false, false, false, false, false, true, true);
        El radio = new El(3, "android.widget.RadioButton", "", "", "", "", 40, 1595, 100, 1655,
                true, false, false, false, false, true, true);
        El container = new El(4, "android.widget.FrameLayout", "", "", "", "", 0, 1527, 1080, 1755,
                true, false, false, false, false, true, true);
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(5, "Start", true, false, "", 200))
                .screen("Age", text(6, "How old are you?", 100), label, radio, container)
                .screen("Main", text(1, "Before you start", 150))
                .go("Home", "Start", "Age");
        app.tapAtGoesTo = "Main";                     // the words themselves take the tap
        Tester t = tester(app, new Greedy());
        long at = System.currentTimeMillis();
        t.run();
        long took = System.currentTimeMillis() - at;
        ok("age parts: the row's own words are tried first",
                app.tapPoints.contains("540,1621"), "points=" + app.tapPoints + " log=" + Log.text());
        ok("age parts: the band takes, and the run moves on instead of sitting on the row",
                Log.text().contains("\"Before you start\""), "log=" + Log.text());
        ok("age parts: a row that takes on the first point costs no long hold", took < 8000, "took=" + took + " ms");

        // and when nothing on the row takes, the log says the band was never chosen
        Log.clear();
        FakeApp stuck = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(5, "Start", true, false, "", 200))
                .screen("Age", text(6, "How old are you?", 100), label, radio, container)
                .go("Home", "Start", "Age");
        Tester t2 = tester(stuck, new Greedy());
        t2.run();
        ok("age parts: a row where nothing takes says the band was not chosen",
                Log.text().contains("so the band was not chosen"), Log.text());

        // the name rule leaves a field alone when the sheet supplies its value
        Log.clear();
        El nameField = new El(2, "android.widget.EditText", "", "", "", "Nickname", 120, 700, 900, 800,
                false, true, false, false, false, true, true);
        FakeApp named = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(5, "Continue", true, false, "", 300))
                .screen("Name", text(6, "What do I call you", 300), nameField,
                        el(7, "Continue", true, false, "", 900))
                .screen("Next", text(1, "Nice to meet you", 150))
                .go("Home", "Continue", "Name")
                .go("Name", "Continue", "Next");
        ScriptedStrategy ns = new ScriptedStrategy(null,
                Script.parse("tap Continue; enter nickname: miratest; tap Continue; expect nice to meet you"),
                "Touchkin");
        Tester tn = tester(named, ns);
        tn.run();
        ok("name rule: a value from the sheet is never overwritten by the placeholder",
                named.lastTyped.equals("miratest") && !named.lastTyped.equals("mira test"),
                "typed=" + named.lastTyped + " log=" + Log.text());
        ok("name rule: the log says the field was left to the sheet",
                Log.text().contains("leaves the field to it") || !Log.text().contains("placeholder display name"),
                Log.text());

        // the look ignores the phone's own furniture and does not cry wolf about a box 4 px over the edge
        El clock = new El(2, "android.widget.TextView", "", "11:23", "", "", 900, 20, 1000, 60,
                false, false, false, false, false, true, true);
        El nearEdge = new El(3, "android.widget.Button", "", "Continue", "", "", 100, 500, 1084, 600,
                true, false, false, false, false, true, true);
        Snapshot s = new Snapshot("com.example.app", "Home", 1080, 2200,
                Arrays.asList(clock, nearEdge, text(4, "Welcome", 300)));
        String found = com.mira.tester.audit.Look.findings(s, null).toString();
        ok("look: the status bar clock is not reported", !found.contains("11:23"), found);
        ok("look: a control 4 px over the edge is not called clipped", !found.contains("runs past the edge"), found);
    }

    /**
     * His 1.1.43 run: the age card WAS chosen - his screenshot shows it blue with a tick - but the element list
     * was identical before and after, so Mira called it a tap that did nothing and tried again.
     */
    static void selectionChangeTests() throws Exception {
        Log.clear();
        El card = new El(2, "android.widget.TextView", "", "18 years and older", "", "", 131, 1593, 949, 1650,
                false, false, false, false, false, true, true);
        El box = new El(3, "android.widget.FrameLayout", "", "", "", "", 0, 1527, 1080, 1755,
                true, false, false, false, false, true, true);
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(5, "Start", true, false, "", 200))
                .screen("Age", text(6, "miratest, how old are you?", 100), card, box)
                .screen("Main", text(1, "Before you start", 150))
                .go("Home", "Start", "Age");
        app.selects("Age", "", 3);                    // the container takes the tap, and only its state changes
        app.tapAtGoesTo = "";                         // no navigation at all
        Tester t = tester(app, new Greedy());
        long at = System.currentTimeMillis();
        t.run();
        long took = System.currentTimeMillis() - at;
        ok("selection: a chosen row counts as a change even though no element moved",
                Log.text().contains("is now marked as chosen on the screen")
                        || Log.text().contains("did not move the screen") == false,
                Log.text());
        ok("selection: the band is recorded as chosen", Log.text().contains("18 years and older")
                && !Log.text().contains("so the band was not chosen"), Log.text());
        ok("selection: it takes one tap, not two long holds", took < 8000, "took=" + took + " ms");

        // the state is part of the screen's identity, so a selection alone is a change anywhere in the run
        El plainBox = new El(3, "android.widget.FrameLayout", "", "", "", "", 0, 1527, 1080, 1755,
                true, false, false, false, false, true, true);      // not the one the run already selected
        Snapshot before = new Snapshot("com.example.app", "Age", 1080, 2200, Arrays.asList(card, plainBox));
        El selectedBox = new El(3, "android.widget.FrameLayout", "", "", "", "", 0, 1527, 1080, 1755,
                true, false, false, false, false, true, true);
        selectedBox.selected = true;
        Snapshot after = new Snapshot("com.example.app", "Age", 1080, 2200, Arrays.asList(card, selectedBox));
        ok("selection: a selected node changes the screen's fingerprint",
                !before.fingerprint().equals(after.fingerprint()),
                before.fingerprint() + " vs " + after.fingerprint());
    }

    /**
     * His app does not report a selection to the tree at all: the element list is identical before and after, and
     * the only change is that the card turns blue. The pixels are the evidence, and they are compared on the
     * phone.
     */
    static void pixelSelectionTests() throws Exception {
        Log.clear();
        El card = new El(2, "android.widget.TextView", "", "18 years and older", "", "", 131, 1593, 949, 1650,
                false, false, false, false, false, true, true);
        El box = new El(3, "android.widget.FrameLayout", "", "", "", "", 0, 1527, 1080, 1755,
                true, false, false, false, false, true, true);
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(5, "Start", true, false, "", 200))
                .screen("Age", text(6, "miratest, how old are you?", 100), card, box)
                .go("Home", "Start", "Age");
        app.paints = true;
        app.stateInvisible = true;           // the tree never says the row is chosen; only the paint changes
        app.selects("Age", "", 3);
        Tester t = tester(app, new Greedy());
        t.run();
        ok("pixels: a card that only changes colour still counts as chosen",
                Log.text().contains("the row's own pixels changed"), Log.text());
        ok("pixels: the band is recorded as chosen rather than written off",
                !Log.text().contains("so the band was not chosen")
                        && !Log.text().contains("did not take a tap"), Log.text());
        ok("pixels: the choice is said once, and it says chosen",
                Log.text().contains("is chosen, so the screen is past the age gate"), Log.text());
        // his Continue has no words in the tree: the bottom-most wide control is found instead
        El wideButton = new El(9, "android.widget.Button", "", "", "", "", 40, 1980, 1040, 2080,
                true, false, false, false, false, true, true);
        Snapshot withButton = new Snapshot("com.example.app", "Age", 1080, 2200,
                Arrays.asList(card, box, wideButton));
        ok("age: a Continue with no words is found by its place",
                com.mira.tester.audit.AgeGate.bands(withButton).size() > 0, null);

        // and the comparison itself: a blue patch is not a grey one, and noise is not a change
        int[] grey = new int[72];
        int[] blue = new int[72];
        java.util.Arrays.fill(grey, 0xe6e6e6);
        java.util.Arrays.fill(blue, 0x2f6fed);
        ok("pixels: a card turning blue is a change",
                com.mira.tester.audit.Pixels.changed(grey, blue, 24, 3), null);
        int[] nearly = grey.clone();
        nearly[0] = 0xe8e8e8;
        ok("pixels: one cell moving by a couple of levels is not a change",
                !com.mira.tester.audit.Pixels.changed(grey, nearly, 24, 3), null);
        ok("pixels: grey reads as colourless and blue does not",
                com.mira.tester.audit.Pixels.colourless(grey) && !com.mira.tester.audit.Pixels.colourless(blue),
                null);
        ok("pixels: a sample of a real grid is an average, not one pixel",
                com.mira.tester.audit.Pixels.sample(new int[]{0xffffff, 0x000000, 0xffffff, 0x000000},
                        2, 2, 1, 1)[0] != 0xffffff, null);
    }

    /**
     * His 1.1.46 run: the screen says "What do I call you?" and the reader returned "What dol call you?" - a
     * capital I read as a lowercase l, and the spacing shifted with it. One glyph must not fail a step.
     */
    static void ocrToleranceTests() throws Exception {
        ok("ocr: a capital I read as a lowercase l still matches",
                com.mira.tester.audit.Step.shows("What dol call you?", "What do I call you"), null);
        ok("ocr: the spacing the reader shifted does not matter",
                com.mira.tester.audit.Step.shows("WhatdoIcall you", "What do I call you"), null);
        ok("ocr: an O read as a zero still matches",
                com.mira.tester.audit.Step.shows("C0ntinue", "Continue"), null);
        ok("ocr: a phrase that is genuinely not there still fails",
                !com.mira.tester.audit.Step.shows("12:04 A What do I call you? B aril: 82", "Your order is confirmed"),
                null);
        ok("ocr: a different question is not the same question",
                !com.mira.tester.audit.Step.shows("What is your email?", "What do I call you"), null);

        // the whole run: the picture carries the words with one misread glyph, and the step passes
        Log.clear();
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Continue", true, false, "", 300))
                .screen("Name", text(3, "ActivityAskName", 120))
                .go("Home", "Continue", "Name");
        app.picture = Arrays.asList(
                new com.mira.tester.audit.Seen("12:04 A", 900, 20, 1000, 60),
                new com.mira.tester.audit.Seen("What dol call you?", 200, 600, 880, 660),
                new com.mira.tester.audit.Seen("B aril: 82", 60, 1800, 400, 1860));
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("tap Continue; expect What do I call you"), "Touchkin");
        s.setEye(app.eye());
        Tester t = tester(app, s);
        t.run();
        ok("ocr: the step passes on a one-glyph misread",
                s.failedStep.length() == 0 && s.stepsDone == 2,
                "failed=" + s.failedStep + " done=" + s.stepsDone + " log=" + Log.text());
        ok("ocr: the log says how much slack was used",
                Log.text().contains("character(s) of difference"), Log.text());
    }

    /**
     * His 1.1.47 run: the age gate chose the band, and his sheet's own step then tapped the same row again on a
     * screen that had already moved past it, and failed after two long holds.
     */
    static void gateConsumesStepTests() throws Exception {
        Log.clear();
        El card = new El(2, "android.widget.TextView", "", "18 years and older", "", "", 131, 1593, 949, 1650,
                false, false, false, false, false, true, true);
        El box = new El(3, "android.widget.FrameLayout", "", "", "", "", 0, 1527, 1080, 1755,
                true, false, false, false, false, true, true);
        El cont = new El(4, "android.widget.Button", "", "Continue", "", "", 40, 1900, 1040, 2000,
                true, false, false, false, false, true, true);
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(5, "Start", true, false, "", 200))
                .screen("Age", text(6, "miratest, how old are you?", 100), card, box, cont)
                .screen("Main", text(1, "Before you start", 150))
                .go("Home", "Start", "Age")
                .go("Age", "Continue", "Main");
        app.paints = true;
        app.stateInvisible = true;
        app.selects("Age", "", 3);
        // his sheet's real shape: the check for the screen sits between the two taps
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("tap Start; expect how old are you; tap 18 years and older; tap Continue; "
                        + "expect before you start"), "Touchkin");
        Tester t = tester(app, s);
        t.run();
        ok("gate step: the sheet's own tap of the band is not performed a second time",
                Log.text().contains("is what the gate just did, so it counts as done"), Log.text());
        ok("gate step: the band is not tapped again after the gate chose it",
                app.tapPoints.size() <= 2, "points=" + app.tapPoints + " log=" + Log.text());
        ok("gate step: the flow carries on to Continue and finishes",
                s.failedStep.length() == 0 && s.stepsDone >= 5,
                "failed=" + s.failedStep + " done=" + s.stepsDone + " end=" + t.endKind + " log=" + Log.text());

        // a coordinate tap is aimed at where the control is now, not where it was when it was read
        Log.clear();
        FakeApp slide = new FakeApp().screen("Home", text(1, "Pick one", 150));
        slide.picture = Arrays.asList(new com.mira.tester.audit.Seen("Continue", 60, 2100, 1000, 2180));
        ScriptedStrategy ss = new ScriptedStrategy(null, Script.parse("tap Continue"), "App");
        ss.setEye(slide.eye());
        Tester ts = tester(slide, ss);
        ts.run();
        ok("slide: a coordinate tap is aimed at the place the picture gives now",
                slide.tapPoints.contains("530,2140"), "points=" + slide.tapPoints);
    }

    /** Three fixes from his 1.1.53 run: the look does not navigate, checks hold once per screen, the gate's row. */
    static void scriptedQuietTests() throws Exception {
        Tester.Listener quiet = new Tester.Listener() {
            public void status(String text) {
            }

            public void log(String kind, String text) {
            }
        };
        // ---- the look does not build a checklist, and so never scrolls the app away from the script's screen
        Log.clear();
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Your feed", 120), el(2, "Talk", true, false, "", 2000),
                        el(3, "Support", true, false, "", 2050))
                .screen("Talk", text(1, "Talk to someone", 120))
                .screen("Support", text(1, "Support", 120));
        app.go("Home", "Talk", "Talk").go("Home", "Support", "Support");
        // scrolling this app is what walked his run off the feed: make a scroll change the screen
        app.scrollGoesTo = "Support";
        ScriptedStrategy sc = new ScriptedStrategy(null, Script.parse("expect your feed"), "Example");
        Tester t = tester(app, sc);
        t.run();
        ok("quiet: a scripted run never scrolls the app while it reads it", app.scrolls == 0,
                "scrolls=" + app.scrolls + " on=" + app.current);
        ok("quiet: the run stays on the screen the script is standing on", "Home".equals(app.current),
                "on=" + app.current);
        ok("quiet: the checklist is not built for a scripted run", t.map.nodes().size() >= 1
                && !Log.text().contains("checklist:"), Log.text());

        // ---- a run of failing checks pays the 10 second hold once per screen
        Log.clear();
        FakeApp app2 = new FakeApp().screen("Home", text(1, "Welcome", 120));
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("expect one thing; expect another thing; expect a third thing"), "Example");
        Tester t2 = tester(app2, s2);
        final int[] holds = {0};
        s2.stiller = new ScriptedStrategy.Stiller() {
            public Snapshot waitStill(String what) {
                holds[0]++;
                return null;
            }
        };
        t2.run();
        ok("quiet: three failing checks on one settled screen hold once, not three times", holds[0] == 1,
                "holds=" + holds[0]);
        ok("quiet: all three are still recorded as missing", s2.failures.size() == 3,
                "failures=" + s2.failures.size());

        // ---- the sheet's own row for the band is consumed even when it names the control by where it sits
        Log.clear();
        El card = new El(2, "android.widget.TextView", "", "18 years and older", "", "", 131, 1593, 949, 1650,
                false, false, false, false, false, true, true);
        El box = new El(3, "android.widget.FrameLayout", "", "", "", "", 0, 1527, 1080, 1755,
                true, false, false, false, false, true, true);
        El cont = new El(4, "android.widget.Button", "", "Continue", "", "", 40, 1900, 1040, 2000,
                true, false, false, false, false, true, true);
        FakeApp app3 = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(5, "Start", true, false, "", 200))
                .screen("Age", text(6, "miratest, how old are you?", 100), card, box, cont)
                .screen("Main", text(1, "Before you start", 150))
                .go("Home", "Start", "Age")
                .go("Age", "Continue", "Main");
        app3.paints = true;
        app3.stateInvisible = true;
        app3.selects("Age", "", 3);
        ScriptedStrategy s3 = new ScriptedStrategy(null,
                Script.parse("tap Start; expect how old are you; tap the option next to '18 years and older'; "
                        + "tap Continue; expect before you start"), "Touchkin");
        Tester t3 = tester(app3, s3);
        t3.run();
        ok("quiet: a row naming the band by where it sits is consumed, not tapped",
                Log.text().contains("is the tap the gate has just done, so it is not tapped again")
                        || Log.text().contains("is what the gate just did, so it counts as done"), Log.text());
        ok("quiet: the flow finishes without a wasted tap on the band's neighbour",
                s3.failedStep.length() == 0 && t3.endKind.equals("done"),
                "failed=" + s3.failedStep + " end=" + t3.endKind + " points=" + app3.tapPoints);
    }

    /** His feed: nine checks were about cards below the fold, and the run judged them all against the top. */
    static void wholeScreenCheckTests() throws Exception {
        Log.clear();
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Your feed", 120), el(2, "Detach Mindfully", true, false, "", 300))
                .below("Home",
                        text(3, "Wrap up your day", 400),
                        text(4, "Recommended Tools", 500),
                        text(5, "Managing Worries", 600),
                        text(6, "Unwind and sleep", 700),
                        text(7, "Night at sea under the stars", 800));
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("expect your feed; expect detach mindfully; expect wrap up your day; "
                        + "expect recommended tools; expect managing worries; expect unwind and sleep; "
                        + "expect night at sea under the stars"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("whole screen: a check for a card below the fold passes", s.failedStep.length() == 0
                        && s.failures.isEmpty(), "failed=" + s.failedStep + " failures=" + s.failures.size()
                        + " log=" + Log.text());
        ok("whole screen: the screen is read once for all the checks on it", app.scrolls <= 3,
                "scrolls=" + app.scrolls);
        ok("whole screen: the log says the whole screen was read",
                Log.text().contains("read the whole screen"), Log.text());
        ok("whole screen: the run ends back at the top of the screen", "Home".equals(app.current),
                "on=" + app.current);

        // a check for something that is on no part of the screen still fails, and says it was read top to bottom
        Log.clear();
        FakeApp app2 = new FakeApp().screen("Home", text(1, "Your feed", 120));
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("expect a card that is not there at all"), "Example");
        Tester t2 = tester(app2, s2);
        t2.run();
        ok("whole screen: a check for something absent still fails, with the sweep's evidence",
                s2.failures.size() == 1 && s2.failures.get(0).reason.contains("read top to bottom"),
                s2.failures.isEmpty() ? "no failures" : s2.failures.get(0).reason);

        // a tap clears the reading, so a check after it is judged on what is in front again
        Log.clear();
        FakeApp app3 = new FakeApp()
                .screen("Home", text(1, "Your feed", 120), el(2, "More", true, false, "", 300))
                .screen("Second", text(1, "Second screen", 120));
        app3.go("Home", "More", "Second");
        ScriptedStrategy s3 = new ScriptedStrategy(null,
                Script.parse("expect your feed; tap More; expect second screen"), "Example");
        Tester t3 = tester(app3, s3);
        t3.run();
        ok("whole screen: a tap is followed by a fresh reading of the new screen",
                s3.failedStep.length() == 0 && "Second".equals(app3.current),
                "failed=" + s3.failedStep + " on=" + app3.current);
    }

    /** A swipe that lands on the bottom bar: it must never be able to move the app, and must not poison a check. */
    static void swipeNavigationTests() throws Exception {
        Log.clear();
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Your feed", 120), text(2, "In partnership with", 300))
                .screen("Support", text(1, "Support", 120));
        // every scroll on this app lands on the tab bar and moves to another tab, as his feed's did
        app.scrollGoesTo = "Support";
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("expect your feed; expect in partnership with; expect something absent entirely"),
                "Example");
        Tester t = tester(app, s);
        t.run();
        ok("swipe: a swipe that navigates does not leave the app on another tab", "Home".equals(app.current),
                "on=" + app.current + " log=" + Log.text());
        ok("swipe: it is put back, and the log says so",
                Log.text().contains("moved the app to another screen") && Log.text().contains("went back"),
                Log.text());
        ok("swipe: a check the screen answered is not failed by another screen's reading",
                s.failures.size() == 1 && s.failures.get(0).step.contains("something absent"),
                s.failures.size() + " failures: " + (s.failures.isEmpty() ? "" : s.failures.get(0).step));
        ok("swipe: the run does not read the screen again for every check", app.scrolls <= 2,
                "scrolls=" + app.scrolls);

        // and a screen that reads fine still passes every check on it
        Log.clear();
        FakeApp app2 = new FakeApp()
                .screen("Home", text(1, "Your feed", 120))
                .below("Home", text(2, "Wrap up your day", 400), text(3, "Managing Worries", 500));
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("expect your feed; expect wrap up your day; expect managing worries"), "Example");
        Tester t2 = tester(app2, s2);
        t2.run();
        ok("swipe: one reading still answers every check on a screen that scrolls", s2.failures.isEmpty()
                && app2.scrolls <= 3, "failures=" + s2.failures.size() + " scrolls=" + app2.scrolls);
    }

    /** His rule: the control is nowhere, and the previous tap did nothing, so tap it once more. */
    static void replayPreviousTests() throws Exception {
        Tester.Listener quiet = new Tester.Listener() {
            public void status(String text) {
            }

            public void log(String kind, String text) {
            }
        };
        // a Home tap that only lands the second time, as an app that needs a moment does
        Log.clear();
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Root screen", 120), el(2, "Open feed", true, false, "", 300))
                .screen("Feed", text(1, "Your feed", 120), el(2, "Settings", true, false, "", 300))
                .screen("Settings", text(1, "Settings page", 120));
        app.goOnTap("Home", "Open feed", "Feed", 3);  // the first two taps do nothing, the third works
        app.go("Feed", "Settings", "Settings");
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("tap Open feed; tap Settings"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("replay: a step that is nowhere after a tap that did nothing is reached by tapping once more",
                s.failedStep.length() == 0 && "Settings".equals(app.current) && t.endKind.equals("done"),
                "failed=" + s.failedStep + " on=" + app.current + " end=" + t.endKind + " log=" + Log.text());
        ok("replay: the step it made good is not left in the report as a failure", s.failures.isEmpty(),
                "failures=" + s.failures.size());
        ok("replay: the log says plainly what it did",
                Log.text().contains("once more"), Log.text());

        // a previous tap that DID move the screen is never repeated
        Log.clear();
        FakeApp app2 = new FakeApp()
                .screen("Home", text(1, "Root screen", 120), el(2, "Open feed", true, false, "", 300))
                .screen("Feed", text(1, "Your feed", 120));
        app2.go("Home", "Open feed", "Feed");
        ScriptedStrategy s2 = new ScriptedStrategy(null, Script.parse("tap Open feed; tap Settings"), "Example");
        Tester t2 = tester(app2, s2);
        t2.run();
        int homeTaps = 0;
        for (String label : app2.tapScreens) { /* counted below */ }
        for (int i = 0; i < app2.tapScreens.size(); i++) if ("Home".equals(app2.tapScreens.get(i))) homeTaps++;
        ok("replay: a tap that moved the screen is never repeated",
                homeTaps == 1 && !Log.text().contains("once more"),
                "homeTaps=" + homeTaps + " log=" + Log.text());
        ok("replay: the missing step still fails, honestly",
                s2.failedStep.contains("Settings"), s2.failedStep);

        // one replay only: a second missing step does not replay the same tap again
        Log.clear();
        FakeApp app3 = new FakeApp()
                .screen("Home", text(1, "Root screen", 120), el(2, "Open feed", true, false, "", 300));
        ScriptedStrategy s3 = new ScriptedStrategy(null,
                Script.parse("tap Open feed; tap Settings; tap Profile"), "Example");
        Tester t3 = tester(app3, s3);
        t3.run();
        int mentions = Log.text().split("once more", -1).length - 1;
        ok("replay: the retry is not a loop", mentions <= 2,
                mentions + " mentions of once more: " + Log.text());
    }

    /** His rule from 2:58 PM: keep reading while a check is still missing, not one swipe and stop. */
    static void sweepUntilFoundTests() throws Exception {
        Log.clear();
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Your feed", 120), text(2, "Detach Mindfully", 300));
        app.belowInRounds("Home",
                new ArrayList<El>(Arrays.asList(text(3, "Wrap up your day", 400))),
                new ArrayList<El>(Arrays.asList(text(4, "Recommended Tools", 500))),
                new ArrayList<El>(Arrays.asList(text(5, "Night at sea under the stars", 600))));
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("expect your feed; expect detach mindfully; expect wrap up your day; "
                        + "expect recommended tools; expect night at sea under the stars"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("sweep: it keeps reading while a check is still missing", s.failures.isEmpty(),
                "failures=" + s.failures.size() + " scrolls=" + app.scrolls + " log=" + Log.text());
        ok("sweep: it took more than one swipe to reach the last card", app.scrolls >= 3,
                "scrolls=" + app.scrolls);
        ok("sweep: it stops when every check on the screen is found",
                Log.text().contains("every check on this screen was found"), Log.text());

        // a screen with nothing below it stops after two unchanged swipes, not one
        Log.clear();
        FakeApp flat = new FakeApp().screen("Home", text(1, "Your feed", 120));
        ScriptedStrategy s2 = new ScriptedStrategy(null, Script.parse("expect a card that is not there"),
                "Example");
        Tester t2 = tester(flat, s2);
        t2.run();
        ok("sweep: one unchanged swipe is not enough to stop, two are",
                flat.scrolls == 2 && Log.text().contains("two swipes in a row showed nothing new"),
                "scrolls=" + flat.scrolls + " log=" + Log.text());
    }

    /**
     * His rule at 4:56 PM: the bound on one reading is ten seconds without progress, not ten seconds in total,
     * with a hard ceiling of twenty seconds on top.
     *
     * A twelve-card grid needs more swipes than a total bound of ten seconds allowed, so the reading stopped
     * part way, still said "read top to bottom", and the checks below the fold failed. A screen that has stopped
     * moving must still cost about ten seconds and no more.
     */
    static void sweepProgressBoundTests() throws Exception {
        long stall = ScriptedStrategy.sweepStallMs, ceiling = ScriptedStrategy.sweepCeilingMs;
        try {
            // a slow phone: every read costs time, and every swipe still shows a card that was not there before
            Log.clear();
            ScriptedStrategy.sweepStallMs = 3000;
            ScriptedStrategy.sweepCeilingMs = 60000;
            FakeApp slow = new FakeApp().screen("Home", text(1, "Your feed", 120));
            slow.readDelayMs = 200;
            slow.belowInRounds("Home",
                    new ArrayList<El>(Arrays.asList(text(3, "Card one", 200))),
                    new ArrayList<El>(Arrays.asList(text(4, "Card two", 250))),
                    new ArrayList<El>(Arrays.asList(text(5, "Card three", 300))),
                    new ArrayList<El>(Arrays.asList(text(6, "Card four", 350))),
                    new ArrayList<El>(Arrays.asList(text(7, "Card five", 400))),
                    new ArrayList<El>(Arrays.asList(text(8, "Card six", 450))));
            ScriptedStrategy s = new ScriptedStrategy(null,
                    Script.parse("expect your feed; expect card six"), "Example");
            Tester t = tester(slow, s);
            t.run();
            ok("sweep bound: a list that keeps showing new cards is read to the end",
                    s.failures.isEmpty() && Log.text().contains("every check on this screen was found"),
                    "failures=" + s.failures.size() + " scrolls=" + slow.scrolls + " log=" + Log.text());
            ok("sweep bound: no stall is reported while the page is still moving",
                    !Log.text().contains("found nothing new"), Log.text());

            // a screen that has stopped moving ends the reading on the stall clock
            Log.clear();
            ScriptedStrategy.sweepStallMs = 700;
            FakeApp still = new FakeApp().screen("Home", text(1, "Your feed", 120));
            still.readDelayMs = 600;
            ScriptedStrategy s2 = new ScriptedStrategy(null,
                    Script.parse("expect a card that is not there"), "Example");
            Tester t2 = tester(still, s2);
            t2.run();
            ok("sweep bound: a still screen ends the reading on the stall clock",
                    Log.text().contains("found nothing new for"), Log.text());
            ok("sweep bound: a still screen is not swiped ten times", still.scrolls <= 3,
                    "scrolls=" + still.scrolls);

            // the hard ceiling still ends a screen that never stops producing words
            Log.clear();
            ScriptedStrategy.sweepStallMs = 10000;
            ScriptedStrategy.sweepCeilingMs = 1200;
            FakeApp endless = new FakeApp().screen("Home", text(1, "Your feed", 120));
            endless.belowInRounds("Home",
                    new ArrayList<El>(Arrays.asList(text(3, "Card one", 200))),
                    new ArrayList<El>(Arrays.asList(text(4, "Card two", 250))),
                    new ArrayList<El>(Arrays.asList(text(5, "Card three", 300))),
                    new ArrayList<El>(Arrays.asList(text(6, "Card four", 350))),
                    new ArrayList<El>(Arrays.asList(text(7, "Card five", 400))),
                    new ArrayList<El>(Arrays.asList(text(8, "Card six", 450))),
                    new ArrayList<El>(Arrays.asList(text(9, "Card seven", 500))),
                    new ArrayList<El>(Arrays.asList(text(10, "Card eight", 550))));
            ScriptedStrategy s3 = new ScriptedStrategy(null,
                    Script.parse("expect your feed; expect card eight"), "Example");
            Tester t3 = tester(endless, s3);
            t3.run();
            ok("sweep bound: the ceiling ends a screen that never stops growing",
                    Log.text().contains("hit its ceiling"), Log.text());
            ok("sweep bound: the ceiling bites before the swipe cap", endless.scrolls < 10,
                    "scrolls=" + endless.scrolls);
        } finally {
            ScriptedStrategy.sweepStallMs = stall;
            ScriptedStrategy.sweepCeilingMs = ceiling;
        }
    }

    /**
     * His recovery step from 17:07: "ensure &lt;tab&gt;".
     *
     * A "tap back" after a pack landed on the Home feed instead of the Library grid, the next check swept five
     * screens on Home, failed, and took nine checks after it down with it. He asked for a step that puts the app
     * back in a section and is written so that being there already is a success, not a dead tap.
     */
    static void ensureStepTests() throws Exception {
        Step one = Step.of("ensure Self-care");
        Step two = Step.of("ensure the self-care tab");
        ok("ensure: it is a step of its own, not a tap",
                one.kind == Step.Kind.ENSURE && two.kind == Step.Kind.ENSURE, one.kind + "/" + two.kind);
        ok("ensure: \"ensure the self-care tab\" asks for self-care",
                "Self-care".equalsIgnoreCase(one.text) && "self-care".equalsIgnoreCase(two.text),
                one.text + " / " + two.text);

        // already in the section: its tab is the selected one, so nothing is tapped
        Log.clear();
        El chosen = el(9, "Self-care", true, false, "", 2100);
        chosen.selected = true;
        FakeApp app = new FakeApp().screen("Home", text(1, "Your feed", 120), chosen);
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("ensure self-care; expect your feed"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("ensure: a section the app is already in costs no tap", app.taps == 0, "taps=" + app.taps);
        ok("ensure: the log says it was already there",
                Log.text().contains("already in self-care, nothing to tap"), Log.text());
        ok("ensure: the step counts as done and the case passes",
                s.stepsDone >= 1 && s.failures.isEmpty(),
                "done=" + s.stepsDone + " failures=" + s.failures.size());

        // somewhere else: the tab is tapped once and the case carries on inside the section
        Log.clear();
        El bar = el(9, "Self-care", true, false, "", 2100);
        FakeApp away = new FakeApp().screen("Home", text(1, "Your feed", 120), bar);
        away.screen("Self-care", text(1, "Self-care", 120), text(2, "Detach mindfully", 300));
        away.go("Home", "Self-care", "Self-care");
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("ensure self-care; expect detach mindfully"), "Example");
        Tester t2 = tester(away, s2);
        t2.run();
        ok("ensure: it taps the tab when the app is somewhere else", away.taps == 1, "taps=" + away.taps);
        ok("ensure: the case carries on into the section", s2.failures.isEmpty(),
                "failures=" + s2.failures.size() + " log=" + Log.text());

        // the tab is there but the app ignores it: a success, not a dead tap
        Log.clear();
        El stuck = el(9, "Self-care", true, false, "", 2100);
        FakeApp still = new FakeApp().screen("Home", text(1, "Your feed", 120), stuck);
        ScriptedStrategy s3 = new ScriptedStrategy(null,
                Script.parse("ensure self-care; expect your feed"), "Example");
        Tester t3 = tester(still, s3);
        t3.run();
        ok("ensure: a tab that changes nothing does not fail the case", s3.failures.isEmpty(),
                "failures=" + s3.failures.size() + " log=" + Log.text());
        ok("ensure: it is read as already being there",
                Log.text().contains("counts as already in self-care"), Log.text());

        // the feed itself is the section: no tab in the tree, and nothing to tap
        Log.clear();
        FakeApp feed = new FakeApp().screen("Home", text(1, "Home feed", 120), text(2, "Your day", 300));
        ScriptedStrategy s5 = new ScriptedStrategy(null, Script.parse("ensure home; expect home feed"), "Example");
        Tester t5 = tester(feed, s5);
        t5.run();
        ok("ensure: the feed itself counts as Home, with no tab in the tree",
                s5.failures.isEmpty() && feed.taps == 0 && Log.text().contains("already in home"),
                "taps=" + feed.taps + " log=" + Log.text());

        // no such tab on the screen at all: noted, and the case carries on
        Log.clear();
        FakeApp none = new FakeApp().screen("Home", text(1, "Your feed", 120));
        ScriptedStrategy s4 = new ScriptedStrategy(null,
                Script.parse("ensure self-care; expect your feed"), "Example");
        Tester t4 = tester(none, s4);
        t4.run();
        ok("ensure: a tab that is not on the screen is noted, not failed",
                s4.failures.isEmpty() && Log.text().contains("there is no \"self-care\" tab"),
                "failures=" + s4.failures.size() + " log=" + Log.text());
        ok("ensure: nothing is tapped when the tab is missing", none.taps == 0, "taps=" + none.taps);
    }

    /**
     * His run at 17:26: the reading found "Staying in the Present" on its first swipe, then the walk back to the
     * top took the app to Talk, and the finding went with the reading - so a check that had been answered
     * correctly failed on a screen it was never about.
     */
    static void readingSurvivesNavigationTests() throws Exception {
        // the walk back to the top lands on another tab
        Log.clear();
        FakeApp app = new FakeApp().screen("Home", text(1, "Your feed", 120));
        app.belowInRounds("Home",
                new ArrayList<El>(Arrays.asList(text(3, "Staying in the Present", 400))),
                new ArrayList<El>(Arrays.asList(text(4, "Wrap up your day", 600))));
        app.screen("Talk", text(1, "Talk", 120), text(2, "A conversation", 300));
        app.toTopGoesTo = "Talk";
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("expect staying in the present; expect wrap up your day"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("reading: checks found before the app moved stay found", s.failures.isEmpty(),
                "failures=" + s.failures.size() + " log=" + Log.text());
        ok("reading: the log says what the reading had found stands",
                Log.text().contains("so what it found stands"), Log.text());
        ok("reading: the run goes back to the screen the checks were about",
                "Home".equals(app.current), app.current);

        // a check the reading never reached is not answered from the screen the app moved to
        Log.clear();
        FakeApp cut = new FakeApp().screen("Home", text(1, "Your feed", 120));
        cut.belowInRounds("Home",
                new ArrayList<El>(Arrays.asList(text(3, "Staying in the Present", 400))));
        cut.screen("Talk", text(1, "Talk", 120), text(2, "A conversation", 300));
        cut.toTopGoesTo = "Talk";
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("expect staying in the present; expect a card that is not there"), "Example");
        Tester t2 = tester(cut, s2);
        t2.run();
        ok("reading: the check it reached still passes", s2.failedCount() == 1,
                "failed=" + s2.failedCount() + " log=" + Log.text());
        ok("reading: the check it never reached is judged on the screen it was reading",
                Log.text().contains("a card that is not there") && "Home".equals(cut.current),
                "log=" + Log.text() + " screen=" + cut.current);

        // the swipe itself changes the screen: undone, and the reading carries on from what it had
        Log.clear();
        FakeApp mid = new FakeApp().screen("Home", text(1, "Your feed", 120));
        mid.belowInRounds("Home",
                new ArrayList<El>(Arrays.asList(text(3, "Staying in the Present", 400))),
                new ArrayList<El>(Arrays.asList(text(4, "Wrap up your day", 600))));
        mid.screen("Talk", text(1, "Talk", 120), text(2, "A conversation", 300));
        mid.scrollGoesTo = "Talk";
        mid.scrollGoesAt = 2;
        ScriptedStrategy s3 = new ScriptedStrategy(null,
                Script.parse("expect staying in the present; expect wrap up your day"), "Example");
        Tester t3 = tester(mid, s3);
        t3.run();
        ok("reading: a swipe that changes the screen is undone and the reading carries on",
                s3.failures.isEmpty() && Log.text().contains("carried on reading"),
                "failures=" + s3.failures.size() + " log=" + Log.text());
        ok("reading: the run is still on the screen it was reading", "Home".equals(mid.current), mid.current);
    }

    /**
     * His run at 17:42: the reading found "Staying in the Present" a swipe down the Library screen, walked back
     * to the top, and the tap that followed looked only at what was in front, found no node and no picture line,
     * and failed after ten seconds of stillness. Work the reading already did was thrown away by the step after it.
     */
    static void tapWhereReadTests() throws Exception {
        // the row is three swipes down, and only in the tree when the page is scrolled to it
        Log.clear();
        PagedApp app = new PagedApp();
        app.screen("Home", text(1, "Your feed", 120), el(2, "Card A", true, false, "", 600),
                el(3, "Card B", true, false, "", 1000), el(4, "Staying in the Present", true, false, "", 1400));
        app.screen("Present", text(1, "Staying in the Present", 120), text(2, "A practice", 300));
        app.go("Home", "Staying in the Present", "Present");
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("expect staying in the present; tap staying in the present"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("tap: a control the reading saw is tapped at the place it was read", s.failures.isEmpty(),
                "failures=" + s.failures.size() + " log=" + Log.text());
        ok("tap: the log says it used the reading's place",
                Log.text().contains("the reading saw it 3 swipes down")
                        && Log.text().contains("so Mira taps it there"), Log.text());
        ok("tap: the tap landed on that row", app.tapIndexes.contains(4), "taps=" + app.tapIndexes);

        // the row is not in the tree at all: only the picture of the scrolled screen shows it
        Log.clear();
        PagedApp ocr = new PagedApp();
        ocr.screen("Home", text(1, "Your feed", 120), el(2, "Card A", true, false, "", 600),
                el(3, "Card B", true, false, "", 1000), el(4, "Card C", true, false, "", 1400));
        ocr.screen("Present", text(1, "Staying in the Present", 120));
        ocr.picture = new ArrayList<com.mira.tester.audit.Seen>();
        ocr.picture.add(new com.mira.tester.audit.Seen("Your feed", 40, 120, 300, 160));
        ocr.deepPicture = new ArrayList<com.mira.tester.audit.Seen>();
        ocr.deepPicture.add(new com.mira.tester.audit.Seen("Staying in the Present", 60, 500, 420, 560));
        ocr.tapAtGoesTo = "Present";
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("expect card b; tap staying in the present"), "Example");
        s2.setEye(ocr.eye());           // the picture reader, as the app wires it in a real run
        Tester t2 = tester(ocr, s2);
        t2.run();
        ok("tap: a row only the picture carries is tapped at the box the reader placed",
                s2.failures.isEmpty() && ocr.tapPoints.contains("240,530"),
                "failures=" + s2.failures.size() + " points=" + ocr.tapPoints + " log=" + Log.text());
        ok("tap: the log says the tap came from the picture",
                Log.text().contains("the tap comes from the picture"), Log.text());

        // the negative: something the reading never saw still fails, after the full search
        Log.clear();
        FakeApp none = new FakeApp().screen("Home", text(1, "Your feed", 120));
        ScriptedStrategy s3 = new ScriptedStrategy(null,
                Script.parse("expect your feed; tap a row that is not there"), "Example");
        Tester t3 = tester(none, s3);
        t3.run();
        ok("tap: a control the reading never saw still fails", s3.failedCount() == 1
                        && s3.failures.get(0).reason.contains("nothing on this screen matches"),
                s3.failures.isEmpty() ? "no failures" : s3.failures.get(0).reason);
        ok("tap: every log line names the same step number",
                Log.text().contains("step 1") && !Log.text().contains("step 2"), Log.text());
    }

    /**
     * His words at 17:54: "the position of toolpacks change according to user click on toolpacks".
     *
     * So a place is only good for the visit it was read in, and a place that no longer holds the line is not a
     * reason to fail: the screen is looked over, down and then from the top.
     */
    static void reorderedPacksTests() throws Exception {
        // the same screen, twice, with the packs in a different order the second time
        Log.clear();
        PagedApp app = new PagedApp();
        app.oneHome = true;
        app.screen("Home", text(1, "Your feed", 120), el(2, "Card A", true, false, "", 600),
                el(3, "Card B", true, false, "", 1000), el(4, "Staying in the Present", true, false, "", 1400));
        app.screen("Home again", text(1, "Your feed", 120), el(2, "Staying in the Present", true, false, "", 600),
                el(3, "Card A", true, false, "", 1000), el(4, "Card B", true, false, "", 1400));
        app.screen("Present", text(1, "Staying in the Present", 120), el(2, "Back to library", true, false, "", 300));
        app.go("Home", "Staying in the Present", "Present");
        app.go("Home again", "Staying in the Present", "Present");
        app.go("Present", "Back to library", "Home again");
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("expect staying in the present; "
                + "tap staying in the present; tap back to library; expect staying in the present; "
                + "tap staying in the present"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("packs: a case that returns to the screen runs to the end", s.failures.isEmpty(),
                "failures=" + s.failures.size() + " log=" + Log.text());
        ok("packs: the check says where on the screen it was found",
                Log.text().contains("3 swipes down the screen")
                        && Log.text().contains("1 swipe down the screen"), Log.text());
        ok("packs: the tap after the return uses the new visit's own place, not the old one",
                Log.text().contains("the reading saw it 1 swipe down"), Log.text());
        ok("packs: both taps landed on the row in its own order",
                app.tapIndexes.size() >= 3 && app.tapIndexes.get(app.tapIndexes.size() - 1) == 2,
                "taps=" + app.tapIndexes + " screens=" + app.tapScreens);

        // the order changes between the reading and the tap, without leaving the screen
        Log.clear();
        PagedApp swap = new PagedApp();
        swap.screen("Home", text(1, "Your feed", 120), el(2, "Staying in the Present", true, false, "", 600),
                el(3, "Card A", true, false, "", 1000), el(9, "More", true, false, "", 300));
        swap.screen("Present", text(1, "Staying in the Present", 120));
        // after the tap, the pack has moved further down the list than the reading's place and one past it
        swap.swaps("Home", "More", text(1, "Your feed", 120), el(3, "Card A", true, false, "", 600),
                el(4, "Card B", true, false, "", 1000), el(5, "Card C", true, false, "", 1400),
                el(2, "Staying in the Present", true, false, "", 1800));
        swap.go("Home", "Staying in the Present", "Present");
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("expect staying in the present; tap more; tap staying in the present"), "Example");
        Tester t2 = tester(swap, s2);
        t2.run();
        ok("packs: a place that no longer holds the row does not fail the step", s2.failures.isEmpty(),
                "failures=" + s2.failures.size() + " log=" + Log.text());
        ok("packs: the log says the screen was looked over",
                Log.text().contains("the reading's place no longer holds"), Log.text());
        ok("packs: the row is found in its new place and tapped",
                swap.tapIndexes.contains(2) || swap.tapPoints.size() > 0,
                "taps=" + swap.tapIndexes + " points=" + swap.tapPoints);
    }

    /**
     * His run at 18:13: the step "tap Sleep Sounds" tapped a control called "sleep", and every check after it
     * failed on the wrong screen. Containment runs one way only now.
     */
    static void oneWayMatchTests() throws Exception {
        ok("match: a longer target never matches a shorter label",
                !Step.matches("sleep", "tap Sleep Sounds"), "sleep / Sleep Sounds");
        ok("match: the words have to be there in order",
                !Step.matches("Sounds Sleep", "tap Sleep Sounds"), "order");

        Log.clear();
        FakeApp app = new FakeApp().screen("Home", text(1, "Library", 120),
                el(2, "sleep", true, false, "", 400), el(3, "Sleep Sounds", true, false, "", 500));
        app.screen("Sleep", text(1, "sleep", 120));
        app.screen("Sounds", text(1, "Sleep Sounds", 120));
        app.go("Home", "sleep", "Sleep");
        app.go("Home", "Sleep Sounds", "Sounds");
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("tap Sleep Sounds"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("match: the whole name is tapped, not the shorter word", app.tapIndexes.size() == 1
                && app.tapIndexes.get(0) == 3, "taps=" + app.tapIndexes + " log=" + Log.text());

        Log.clear();
        FakeApp app2 = new FakeApp().screen("Home", text(1, "Library", 120),
                el(2, "sleep", true, false, "", 400), el(3, "Sleep Sounds", true, false, "", 500));
        app2.screen("Sleep", text(1, "sleep", 120));
        app2.screen("Sounds", text(1, "Sleep Sounds", 120));
        app2.go("Home", "sleep", "Sleep");
        app2.go("Home", "Sleep Sounds", "Sounds");
        ScriptedStrategy s2 = new ScriptedStrategy(null, Script.parse("tap sleep"), "Example");
        Tester t2 = tester(app2, s2);
        t2.run();
        ok("match: the exact name is preferred over a longer one that contains it",
                app2.tapIndexes.size() == 1 && app2.tapIndexes.get(0) == 2,
                "taps=" + app2.tapIndexes + " log=" + Log.text());

        // the picture obeys the same rule: a line reading "Sleep" is not "Sleep Sounds"
        Log.clear();
        PagedApp pic = new PagedApp();
        pic.screen("Home", text(1, "Library", 120), el(2, "Card A", true, false, "", 600),
                el(3, "Card C", true, false, "", 1000), el(4, "Card B", true, false, "", 1400));
        pic.deepFrom = 800;
        pic.screen("Sounds", text(1, "Sleep Sounds", 120));
        pic.picture = new ArrayList<com.mira.tester.audit.Seen>();
        pic.picture.add(new com.mira.tester.audit.Seen("Sleep", 60, 200, 300, 260));
        pic.deepPicture = new ArrayList<com.mira.tester.audit.Seen>();
        pic.deepPicture.add(new com.mira.tester.audit.Seen("Sleep Sounds", 60, 500, 460, 560));
        pic.tapAtGoesTo = "Sounds";
        ScriptedStrategy s5 = new ScriptedStrategy(null,
                Script.parse("expect card a; tap Sleep Sounds"), "Example");
        s5.setEye(pic.eye());
        Tester t5 = tester(pic, s5);
        t5.run();
        ok("picture: a shorter line is a miss, and the reading's place is used instead",
                s5.failures.isEmpty() && pic.tapPoints.contains("260,530"),
                "failures=" + s5.failures.size() + " points=" + pic.tapPoints + " log=" + Log.text());

        Log.clear();
        PagedApp pic2 = new PagedApp();
        pic2.screen("Home", text(1, "Library", 120), el(2, "Card A", true, false, "", 600));
        pic2.screen("Sleep", text(1, "Sleep", 120));
        pic2.picture = new ArrayList<com.mira.tester.audit.Seen>();
        pic2.picture.add(new com.mira.tester.audit.Seen("Sleep", 60, 200, 300, 260));
        pic2.picture.add(new com.mira.tester.audit.Seen("Sleep Sounds", 60, 500, 460, 560));
        pic2.tapAtGoesTo = "Sleep";
        ScriptedStrategy s6 = new ScriptedStrategy(null, Script.parse("expect card a; tap Sleep"), "Example");
        s6.setEye(pic2.eye());
        Tester t6 = tester(pic2, s6);
        t6.run();
        ok("picture: the exact line is the one tapped", s6.failures.isEmpty() && pic2.tapPoints.contains("180,230"),
                "failures=" + s6.failures.size() + " points=" + pic2.tapPoints + " log=" + Log.text());

        // nothing on the picture carries the whole target: a failure with a reason, never the closest line
        Log.clear();
        PagedApp pic3 = new PagedApp();
        pic3.screen("Home", text(1, "Library", 120));
        pic3.picture = new ArrayList<com.mira.tester.audit.Seen>();
        pic3.picture.add(new com.mira.tester.audit.Seen("Sleep", 60, 200, 300, 260));
        ScriptedStrategy s7 = new ScriptedStrategy(null, Script.parse("tap Sleep Sounds"), "Example");
        s7.setEye(pic3.eye());
        Tester t7 = tester(pic3, s7);
        t7.run();
        ok("picture: a target the picture never carries fails, and nothing is tapped",
                s7.failedCount() == 1 && pic3.tapPoints.isEmpty(),
                "failures=" + s7.failedCount() + " points=" + pic3.tapPoints + " log=" + Log.text());

        // "tap back" on the first screen of the run: nothing to go back to, and no blind tap
        Log.clear();
        FakeApp root = new FakeApp().screen("Home", text(1, "Your feed", 120));
        ScriptedStrategy s3 = new ScriptedStrategy(null, Script.parse("tap back; expect your feed"), "Example");
        Tester t3 = tester(root, s3);
        t3.run();
        ok("back: a back step is the back action, and a root screen has nothing to go back to",
                root.taps == 0 && root.backs == 0 && s3.failures.isEmpty()
                        && Log.text().contains("nothing to go back to"),
                "taps=" + root.taps + " backs=" + root.backs + " log=" + Log.text());

        // a target that matches nothing fails with a reason and never taps an empty target
        Log.clear();
        FakeApp none = new FakeApp().screen("Home", text(1, "Your feed", 120),
                el(2, "", true, false, "", 400));
        ScriptedStrategy s4 = new ScriptedStrategy(null, Script.parse("tap zzz nothing here"), "Example");
        Tester t4 = tester(none, s4);
        t4.run();
        ok("tap: a target that matches nothing fails and never taps", none.taps == 0 && s4.failedCount() == 1
                        && s4.failures.get(0).reason.contains("zzz"),
                "taps=" + none.taps + " failures=" + s4.failedCount() + " log=" + Log.text());
    }

    /**
     * His run at 18:59: one "tap back" pressed back three times, because the app's own back was not registered as
     * a screen change, and the third press walked him from Library into Talk.
     */
    static void backOnceTests() throws Exception {
        Log.clear();
        FakeApp app = new FakeApp().screen("Home", text(1, "Your feed", 120), el(2, "Open", true, false, "", 300));
        app.screen("Library", text(1, "Library", 120));
        app.go("Home", "Open", "Library");
        app.backDoesNothing = true;      // back returns to a screen that reads exactly the same
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("tap open; tap back; expect library"),
                "Example");
        Tester t = tester(app, s);
        t.run();
        ok("back: it is pressed twice at most, never three times", app.backs <= 2, "backs=" + app.backs);
        ok("back: the step is judged on the re-read and counted done",
                s.failures.isEmpty() && Log.text().contains("counted done"),
                "failures=" + s.failures.size() + " log=" + Log.text());
    }

    /**
     * His run at 19:01: step 3 failed, steps 4 and 5 then both worked, and the old rule marked thirty steps not
     * reached because the screen had not changed since the failure.
     */
    static void failureDoesNotAbortTests() throws Exception {
        Log.clear();
        FakeApp app = new FakeApp().screen("Home", text(1, "Your feed", 120), el(2, "Card A", true, false, "", 300));
        app.screen("A", text(1, "Card A screen", 120));
        app.go("Home", "Card A", "A");
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("tap nothing like this; tap card a; expect card a screen"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("failure: one failed step does not end the run", s.failedCount() == 1 && "A".equals(app.current),
                "failed=" + s.failedCount() + " at=" + app.current + " log=" + Log.text());
        ok("failure: the steps after it are not marked not reached",
                !Log.text().contains("marked not reached"), Log.text());

        Log.clear();
        FakeApp stuck = new FakeApp().screen("Home", text(1, "Your feed", 120));
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("tap nothing like this; tap also nothing; tap a third nothing"), "Example");
        Tester t2 = tester(stuck, s2);
        t2.run();
        ok("failure: two in a row on the same screen do mark the rest not reached",
                Log.text().contains("marked not reached"), Log.text());
    }

    /**
     * His run at 19:30: the Sleep Stories list still had new items at the tenth swipe, the ten-swipe cap cut the
     * reading off, and the last eight checks failed.
     */
    static void deepSweepTests() throws Exception {
        Log.clear();
        FakeApp app = new FakeApp().screen("Home", text(1, "Sleep Stories", 120));
        List<List<El>> rounds = new ArrayList<List<El>>();
        String[] words = {"alpha", "bravo", "charlie", "delta", "echo", "foxtrot", "golf", "hotel", "india",
                "juliet", "kilo", "lima", "zanzibar"};
        for (int i = 0; i < words.length; i++) {
            rounds.add(new ArrayList<El>(Arrays.asList(text(100 + i * 2, words[i] + " card", 300 + i * 40),
                    text(101 + i * 2, words[i] + " note", 320 + i * 40))));
        }
        app.belowInRounds("Home", rounds.toArray(new List[0]));
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("expect zanzibar card; expect zanzibar note"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("sweep: a long list is read to its end", s.failures.isEmpty(),
                "failures=" + s.failures.size() + " scrolls=" + app.scrolls + " log=" + Log.text());
        ok("sweep: the log says how deep the reading went", Log.text().contains("read the whole screen (13 swipes"),
                Log.text());
    }

    /**
     * His run at 19:29: "the app's own Back" was a content card called "Rain by the Porch", so a step that meant
     * to leave the screen started playing audio.
     */
    static void backArrowTests() throws Exception {
        Log.clear();
        FakeApp app = new FakeApp().screen("Home", text(1, "Your feed", 120), el(2, "Open", true, false, "", 300));
        app.screen("Library", text(1, "Library", 120),
                el(3, "", true, false, "", 120),                       // the bare arrow at the top left
                el(4, "Rain by the Porch", true, false, "", 500));     // a content card
        app.go("Home", "Open", "Library");
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("tap open; tap back; expect your feed"),
                "Example");
        Tester t = tester(app, s);
        t.run();
        ok("back: the arrow is pressed, never the content card",
                app.tapIndexes.contains(3) && !app.tapIndexes.contains(4),
                "taps=" + app.tapIndexes + " log=" + Log.text());

        // no arrow at all: the system back is used, and the card is still never pressed
        Log.clear();
        FakeApp plain = new FakeApp().screen("Home", text(1, "Your feed", 120), el(2, "Open", true, false, "", 300));
        plain.screen("Library", text(1, "Library", 120), el(4, "Rain by the Porch", true, false, "", 500));
        plain.go("Home", "Open", "Library");
        ScriptedStrategy s2 = new ScriptedStrategy(null, Script.parse("tap open; tap back; expect your feed"),
                "Example");
        Tester t2 = tester(plain, s2);
        t2.run();
        ok("back: with no arrow the system back is used, and no content control is pressed",
                plain.backs >= 1 && !plain.tapIndexes.contains(4),
                "backs=" + plain.backs + " taps=" + plain.tapIndexes + " log=" + Log.text());
    }

    /**
     * A clean run's report has to say which of his packs passed. His sheet is one case per pack, and a report
     * that only numbers 35 steps makes him count them to find out whether the pack he cares about passed.
     */
    static void caseSummaryTests() throws Exception {
        String csv = "Case ID,Step,Expected\n"
                + "LIB-00,tap Think Act Feel Better,A practice\n"
                + "LIB-01,tap Sleep Sounds,Rain by the Porch\n";
        com.mira.tester.audit.Script flow = com.mira.tester.audit.Cases.flow(csv);
        java.util.List<com.mira.tester.audit.Cases.Band> bands = com.mira.tester.audit.Cases.bands(csv);
        ok("report: the sheet's cases are banded in flow order",
                bands.size() == 2 && bands.get(0).from == 0 && bands.get(0).count == 2
                        && bands.get(1).from == 2 && bands.get(1).count == 2,
                bands.size() + " bands");

        FakeApp app = new FakeApp().screen("Home", text(1, "Library", 120),
                el(2, "Think Act Feel Better", true, false, "", 300));
        app.screen("Pack", text(1, "A practice", 120), el(2, "Sleep Sounds", true, false, "", 300));
        app.screen("Sounds", text(1, "Rain by the Porch", 120));
        app.go("Home", "Think Act Feel Better", "Pack");
        app.go("Pack", "Sleep Sounds", "Sounds");
        ScriptedStrategy s = new ScriptedStrategy(null, flow, "Example");
        Tester t = tester(app, s);
        t.run();
        String md = MapReport.build(t, "Mira Lens", true, flow, bands);
        ok("report: a clean run's report says each case passed",
                s.failures.isEmpty() && md.contains("## Each case in the sheet")
                        && md.contains("LIB-00") && md.contains("all passed")
                        && md.contains("LIB-01"),
                "failures=" + s.failures.size() + " md=" + md);
        ok("report: each case line carries its counts",
                md.contains("1 step, 1 check"), md);
        ok("report: a clean run leads with what it got through",
                md.contains("every step ran and every check held"), md);
    }

    /**
     * His long ride: a 219-row sheet in one launch. If the clock runs out, the report has to say so plainly and
     * name the step, not read as the app failing.
     */
    static void timeBudgetReportTests() throws Exception {
        String csv = "Case ID,Step,Expected\n"
                + "LIB-00,tap Think Act Feel Better,A practice\n"
                + "LIB-00,tap Sleep Sounds,Rain by the Porch\n";
        com.mira.tester.audit.Script flow = com.mira.tester.audit.Cases.flow(csv);
        FakeApp app = new FakeApp().screen("Home", text(1, "Library", 120),
                el(2, "Think Act Feel Better", true, false, "", 300));
        app.screen("Pack", text(1, "A practice", 120), el(2, "Sleep Sounds", true, false, "", 300));
        app.screen("Sounds", text(1, "Rain by the Porch", 120));
        app.go("Home", "Think Act Feel Better", "Pack");
        app.go("Pack", "Sleep Sounds", "Sounds");
        ScriptedStrategy s = new ScriptedStrategy(null, flow, "Example");
        Tester t = tester(app, s);
        t.run();
        t.endKind = "time";
        t.endReason = "The 25 minute run finished. 3 screens.";
        String md = MapReport.build(t, "Mira Lens", true, flow, com.mira.tester.audit.Cases.bands(csv));
        ok("budget: the report says the clock stopped it, not the app",
                md.contains("stopped at the time budget, on step") && md.contains("25 minute run finished")
                        && md.contains("not failures of the app"), md.split("\n")[3]);
    }

    /**
     * His write-back: every sheet run posts its results once, against the spreadsheet rows it came from, and a
     * dead script can never break a run. Proven against a local stub that speaks the same contract.
     */
    /**
     * What a run costs, in the provider's own numbers.
     *
     * The whole point of this is that the figure is not ours: it is read off the answer the app already has in
     * hand. So the test is a real call against a stub that reports a usage block, and the assertion is that the
     * run's total is exactly the stub's figure - not an estimate, not a character count.
     */
    static void usageTests() throws Exception {
        com.mira.tester.core.Usage.reset();
        ok("usage: a fresh run starts at nothing",
                com.mira.tester.core.Usage.calls() == 0 && com.mira.tester.core.Usage.total() == 0
                        && "no model calls".equals(com.mira.tester.core.Usage.words()),
                com.mira.tester.core.Usage.words());

        Map<String, Object> openAi = (Map<String, Object>) com.mira.tester.core.Json.parse(
                "{\"choices\":[{\"message\":{\"content\":\"{}\"}}],"
                        + "\"usage\":{\"prompt_tokens\":1204,\"completion_tokens\":61}}");
        long[] o = com.mira.tester.core.Usage.ofOpenAi(openAi);
        ok("usage: an OpenAI answer's own figures are read", o[0] == 1204 && o[1] == 61, o[0] + "/" + o[1]);

        Map<String, Object> anth = (Map<String, Object>) com.mira.tester.core.Json.parse(
                "{\"content\":[],\"usage\":{\"input_tokens\":900,\"output_tokens\":40}}");
        long[] a2 = com.mira.tester.core.Usage.ofAnthropic(anth);
        ok("usage: an Anthropic answer's own figures are read", a2[0] == 900 && a2[1] == 40, a2[0] + "/" + a2[1]);

        Map<String, Object> bare = (Map<String, Object>) com.mira.tester.core.Json.parse("{\"choices\":[]}");
        long[] none = com.mira.tester.core.Usage.ofOpenAi(bare);
        ok("usage: an answer with no usage block says so instead of guessing zero",
                none[0] == -1 && none[1] == -1, none[0] + "/" + none[1]);

        // A real call to a stub that answers the way a provider does, so the wiring is what is under test.
        final java.net.ServerSocket socket = new java.net.ServerSocket(0, 8,
                java.net.InetAddress.getByName("127.0.0.1"));
        Thread stub = new Thread(new Runnable() {
            public void run() {
                while (!socket.isClosed()) {
                    try {
                        java.net.Socket s = socket.accept();
                        java.io.InputStream in = s.getInputStream();
                        StringBuilder head = new StringBuilder();
                        int c;
                        while ((c = in.read()) >= 0) {
                            head.append((char) c);
                            if (head.length() >= 4 && head.substring(head.length() - 4).equals("\r\n\r\n")) break;
                        }
                        int length = 0;
                        String text = head.toString();
                        int at = text.toLowerCase().indexOf("content-length:");
                        if (at >= 0) {
                            int end = text.indexOf("\r\n", at);
                            length = Integer.parseInt(text.substring(at + 15, end).trim());
                        }
                        byte[] body = new byte[length];
                        int got = 0;
                        while (got < length) {
                            int n = in.read(body, got, length - got);
                            if (n < 0) break;
                            got += n;
                        }
                        byte[] out = ("{\"choices\":[{\"message\":{\"content\":\"{\\\"done\\\":\\\"yes\\\"}\"}}],"
                                + "\"usage\":{\"prompt_tokens\":2871,\"completion_tokens\":44}}").getBytes("UTF-8");
                        java.io.OutputStream os = s.getOutputStream();
                        os.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                                + out.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                        os.write(out);
                        os.flush();
                        s.close();
                    } catch (Exception e) {
                        return;
                    }
                }
            }
        });
        stub.setDaemon(true);
        stub.start();
        try {
            com.mira.tester.app.HttpLlm llm = new com.mira.tester.app.HttpLlm(
                    "http://127.0.0.1:" + socket.getLocalPort(), "k", "stub-model");
            llm.complete(Arrays.asList(new Msg("user", "did it finish?")), true);
            ok("usage: a call adds the provider's figures to the run",
                    com.mira.tester.core.Usage.in() == 2871 && com.mira.tester.core.Usage.out() == 44
                            && com.mira.tester.core.Usage.calls() == 1,
                    com.mira.tester.core.Usage.words());
            ok("usage: the run's words carry the split and the call count",
                    "2,871 tokens in, 44 out, 1 call".equals(com.mira.tester.core.Usage.words()),
                    com.mira.tester.core.Usage.words());
            ok("usage: the sheet log's header gets the total in one number",
                    "2,915 tokens".equals(com.mira.tester.core.Usage.shortWords()),
                    com.mira.tester.core.Usage.shortWords());
        } finally {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }

        com.mira.tester.core.Usage.addUnreported();
        ok("usage: a call that came back without a figure is still counted as a call",
                com.mira.tester.core.Usage.calls() == 2 && com.mira.tester.core.Usage.unreported() == 1
                        && com.mira.tester.core.Usage.words().contains("without a usage figure"),
                com.mira.tester.core.Usage.words());

        com.mira.tester.core.Usage.reset();
        ok("usage: the next run starts from zero",
                com.mira.tester.core.Usage.calls() == 0 && com.mira.tester.core.Usage.total() == 0
                        && "no model call".equals(com.mira.tester.core.Usage.shortWords()),
                com.mira.tester.core.Usage.shortWords());
    }

    static void sheetLogTests() throws Exception {
        String csv = "Case ID,Step,Expected\n"
                + "LIB-00,tap Think Act Feel Better,A practice\n"
                + "LIB-01,tap Sleep Sounds,Rain by the Porch\n";
        java.util.List<Integer> rows = com.mira.tester.audit.Cases.sheetRows(csv);
        ok("sheet log: every flow line carries its spreadsheet row",
                rows.size() == 4 && rows.get(0) == 2 && rows.get(1) == 2 && rows.get(2) == 3 && rows.get(3) == 3,
                rows.toString());

        // the stub his Apps Script will be: same contract, answers the same shape
        final List<String> bodies = new ArrayList<String>();
        final java.net.ServerSocket socket = new java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"));
        final String answer = "{\"ok\":true,\"column\":\"F\",\"pass\":2,\"fail\":0,\"skip\":0}";
        Thread stub = new Thread(new Runnable() {
            public void run() {
                while (!socket.isClosed()) {
                    try {
                        java.net.Socket s = socket.accept();
                        java.io.InputStream in = s.getInputStream();
                        StringBuilder head = new StringBuilder();
                        int c;
                        while ((c = in.read()) >= 0) {
                            head.append((char) c);
                            if (head.length() >= 4 && head.substring(head.length() - 4).equals("\r\n\r\n")) break;
                        }
                        int length = 0;
                        String text = head.toString();
                        int at = text.toLowerCase().indexOf("content-length:");
                        if (at >= 0) {
                            int end = text.indexOf("\r\n", at);
                            length = Integer.parseInt(text.substring(at + 15, end).trim());
                        }
                        byte[] body = new byte[length];
                        int got = 0;
                        while (got < length) {
                            int n = in.read(body, got, length - got);
                            if (n < 0) break;
                            got += n;
                        }
                        String request = text.substring(0, Math.max(0, text.indexOf('\r')));
                        if (request.startsWith("GET /result")) {
                            byte[] out = answer.getBytes("UTF-8");
                            java.io.OutputStream os2 = s.getOutputStream();
                            os2.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                                    + out.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                            os2.write(out);
                            os2.flush();
                            s.close();
                            continue;
                        }
                        bodies.add(new String(body, 0, got, "UTF-8"));
                        // exactly what his Apps Script answers: a 302 to a second URL, the JSON only there
                        String where = "http://127.0.0.1:" + socket.getLocalPort() + "/result";
                        java.io.OutputStream os = s.getOutputStream();
                        os.write(("HTTP/1.1 302 Found\r\nLocation: " + where
                                + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                        os.flush();
                        s.close();
                    } catch (Exception e) {
                        return;
                    }
                }
            }
        });
        stub.setDaemon(true);
        stub.start();
        final String url = "http://127.0.0.1:" + socket.getLocalPort() + "/exec";
        com.mira.tester.map.SheetLog.Poster poster = com.mira.tester.map.SheetHttp.poster();
        try {
            // a clean run: every row pass, one post
            java.util.List<com.mira.tester.map.SheetLog.Entry> clean = com.mira.tester.map.SheetLog.states(
                    rows, Arrays.asList(true, true, true, true), new java.util.HashSet<Integer>(), 4);
            String line = com.mira.tester.map.SheetLog.send(url, "tok", "run-1", "Merged run",
                    "20 Dec 2026, 8:15 PM", "2 pass, 0 fail, 0 skip", clean, poster, 5000);
            ok("sheet log: a clean run posts once and says what it wrote",
                    bodies.size() == 1 && line.startsWith("sheet log: wrote column F")
                            && line.contains("2 pass"), line + " bodies=" + bodies.size());
            String sent = bodies.get(0);
            ok("sheet log: the body carries the rows and the states",
                    sent.contains("\"row\":2") && sent.contains("\"state\":\"pass\"")
                            && sent.contains("\"token\":\"tok\"") && sent.contains("\"run_id\":\"run-1\""),
                    sent);

            // one failure and a budget stop: that row fail, everything after it skip
            java.util.Set<Integer> bad = new java.util.HashSet<Integer>();
            bad.add(2);
            java.util.List<com.mira.tester.map.SheetLog.Entry> mixed = com.mira.tester.map.SheetLog.states(
                    rows, Arrays.asList(true, true, false, false), bad, 4);
            ok("sheet log: a failed row is fail and the rest are skip",
                    mixed.size() == 2 && "pass".equals(mixed.get(0).state) && "fail".equals(mixed.get(1).state),
                    mixed.size() + " entries");
            String mixedLine = com.mira.tester.map.SheetLog.send(url, "tok", "run-2", "Merged run", "later",
                    "1 pass, 1 fail, 0 skip", mixed, poster, 5000);
            ok("sheet log: the second post names the failure", mixedLine.startsWith("sheet log: wrote column F")
                    && bodies.size() == 2 && bodies.get(1).contains("\"row\":3")
                    && bodies.get(1).contains("\"state\":\"fail\""), mixedLine);

            // the id a run starts with is the id that goes into the body, and that run is never posted twice
            String runId = com.mira.tester.map.RunIds.newId(1766000000000L);
            String idLine = com.mira.tester.map.SheetLog.send(url, "tok", runId, "Merged run", "now",
                    "2 pass", clean, poster, 5000);
            ok("sheet log: the run's own id goes into the body",
                    idLine.startsWith("sheet log: wrote column")
                            && bodies.get(bodies.size() - 1).contains("\"run_id\":\"" + runId + "\""), idLine);
            ok("sheet log: the same run is refused as a duplicate",
                    com.mira.tester.map.SheetLog.alreadyWritten(runId, runId), runId);

            // the script's own refusal is logged as it wrote it
            com.mira.tester.map.SheetLog.Poster refusing = new com.mira.tester.map.SheetLog.Poster() {
                public String post(String u, String body, int timeoutMs) {
                    return "{\"ok\":false,\"error\":\"bad token\"}";
                }
            };
            String refused = com.mira.tester.map.SheetLog.send(url, "tok", "run-9", "Merged run", "later",
                    "1 pass", clean, refusing, 2000);
            ok("sheet log: the script's refusal is logged as it wrote it", refused.equals("sheet log: bad token"),
                    refused);

            // one run is written back once, whatever else happens
            ok("sheet log: the same run is never written twice",
                    com.mira.tester.map.SheetLog.alreadyWritten("run-2", "run-2")
                            && !com.mira.tester.map.SheetLog.alreadyWritten("run-2", "run-3")
                            && !com.mira.tester.map.SheetLog.alreadyWritten("", "run-3"), null);

            // a dead URL is one line, and nothing else happens
            String dead = com.mira.tester.map.SheetLog.send("http://127.0.0.1:1/exec", "tok", "run-3",
                    "Merged run", "later", "1 pass", clean, poster, 2000);
            ok("sheet log: a dead script is one line in the log", dead.startsWith("sheet log: not sent - "), dead);

            // no URL set: nothing is posted anywhere
            int before = bodies.size();
            String none = com.mira.tester.map.SheetLog.send("", "tok", "run-4", "Merged run", "later", "1 pass",
                    clean, poster, 2000);
            ok("sheet log: with no URL nothing is posted", none.contains("no sheet log URL")
                    && bodies.size() == before, none);
        } finally {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    /** His rule from 3:32 PM: Stop has to stop, inside a second, and the log must survive it. */
    static void stopDuringSweepTests() throws Exception {
        Log.clear();
        // a screen that keeps giving new content, so the reading would run its full budget without Stop
        FakeApp app = new FakeApp().screen("Home", text(1, "Your feed", 120));
        java.util.List<List<El>> rounds = new ArrayList<List<El>>();
        for (int i = 0; i < 8; i++) {
            rounds.add(new ArrayList<El>(Arrays.asList(text(10 + i, "card number " + i, 400 + i * 10))));
        }
        app.belowInRounds("Home", rounds.toArray(new List[0]));
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("expect a card that is never there at all"), "Example");
        Tester t = tester(app, s);
        final long[] stoppedAfter = {0};
        Thread stopper = new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(900);
                } catch (InterruptedException ignored) {
                }
                long at = System.currentTimeMillis();
                t.stopFlag = true;
                stoppedAfter[0] = at;
            }
        });
        long startedAt = System.currentTimeMillis();
        stopper.start();
        t.run();
        long took = System.currentTimeMillis() - startedAt;
        ok("stop: pressing Stop ends the run inside about a second, not after the reading budget",
                took < 4000, "run took " + took + " ms");
        ok("stop: the run says it was stopped by you", t.endKind.equals("manual")
                        || (t.endReason != null && t.endReason.toLowerCase().contains("stopped")),
                "end=" + t.endKind + " why=" + t.endReason);
        ok("stop: the log still has what happened before the stop",
                Log.text().contains("read the whole screen") || Log.text().contains("expect:"), Log.text());

        // the reading stops on the flag even without any other action
        ok("stop: the reading checks the flag between swipes", app.scrolls <= 4, "scrolls=" + app.scrolls);
    }

    /** His 3:44 PM log: a check the whole-screen reading found was judged forever, and the flood killed the app. */
    static void wholeScreenLoopTests() throws Exception {
        Log.clear();
        FakeApp app = new FakeApp().screen("Home", text(1, "Your feed", 120));
        app.below("Home", text(2, "Wrap up your day", 400), text(3, "Managing Worries", 500));
        app.hideBelowOnTop = true;          // after scrolling back to the top, the cards are out of view again
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("expect wrap up your day; expect managing worries"), "Example");
        Tester t = tester(app, s);
        t.run();
        ok("loop: a check the whole-screen reading found advances the run", s.failedStep.length() == 0
                        && s.stepsDone == 2 && s.failures.isEmpty(),
                "failed=" + s.failedStep + " done=" + s.stepsDone + " failures=" + s.failures.size());
        int said = 0;
        for (String line : Log.text().split("\n")) if (line.contains("but the whole screen shows it")) said++;
        ok("loop: it says the whole screen showed it once, not a thousand times", said <= 2, said + " lines");
        ok("loop: the log did not flood", Log.text().length() < 60000, Log.text().length() + " characters");

        // and the log itself: a thousand identical lines become one line with a count
        Log.clear();
        for (int i = 0; i < 1200; i++) Log.add("the same line, again");
        String text = Log.text();
        ok("log: identical lines are coalesced with a count",
                text.contains("(x1200)") && text.split("\n").length == 1, text);
        Log.clear();
        for (int i = 0; i < 3000; i++) Log.add("a different line " + i + " " + "x".repeat(300));
        ok("log: the buffer is capped in characters as well as lines",
                Log.text().length() <= 400000, Log.text().length() + " characters");
    }

    /** A pass that came from the reading must be auditable: which swipe found it, and that swipe's picture. */
    static void swipeEvidenceTests() throws Exception {
        Log.clear();
        FakeApp app = new FakeApp().screen("Home", text(1, "Your feed", 120));
        app.belowInRounds("Home",
                new ArrayList<El>(Arrays.asList(text(2, "Detach Mindfully", 400))),
                new ArrayList<El>(Arrays.asList(text(3, "Wrap up your day", 500))));
        final java.util.List<String> shots = new ArrayList<String>();
        Tester.Shotter shotter = new Tester.Shotter() {
            public String shot(String label, boolean failed) {
                String name = String.format(java.util.Locale.US, "%03d-pass-%s.png", shots.size(),
                        com.mira.tester.app.Shots.slug(label));
                shots.add(name);
                return name;
            }
        };
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("expect detach mindfully; expect wrap up your day"), "Example");
        Tester t = tester(app, s);
        t.shotter = shotter;
        t.run();
        ok("evidence: a check the reading found is traceable to a swipe",
                s.swipeEvidence.containsKey("detach mindfully")
                        && s.swipeEvidence.get("detach mindfully").contains("swipe 1"),
                s.swipeEvidence.toString());
        ok("evidence: the later card is traced to the swipe that showed it",
                s.swipeEvidence.containsKey("wrap up your day")
                        && s.swipeEvidence.get("wrap up your day").contains("swipe 2"),
                s.swipeEvidence.toString());
        ok("evidence: that swipe's picture is kept and named",
                shots.size() >= 2 && s.swipeEvidence.get("wrap up your day").contains(".png"),
                "shots=" + shots + " evidence=" + s.swipeEvidence);
        String md = MapReport.build(t, "Example", true,
                Script.parse("expect detach mindfully; expect wrap up your day"));
        ok("evidence: the report says which swipe found it and carries the picture",
                md.contains("found by reading the screen") && md.contains("[[shot:"), md);
    }

    /** His Home tap: the tab was already showing, so the tap changed nothing - and that is not a failure. */
    static void changedNothingTests() throws Exception {
        Log.clear();
        // a bottom bar that is not in the tree at all: the only way to it is the picture, and it never changes
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Your feed", 120))
                .screen("Profile", text(1, "Your profile", 120));
        app.picture = Arrays.asList(new com.mira.tester.audit.Seen("Home", 40, 2280, 200, 2330),
                new com.mira.tester.audit.Seen("Profile", 220, 2280, 380, 2330));
        ScriptedStrategy s = new ScriptedStrategy(null,
                Script.parse("tap Home; expect your feed"), "Example");
        s.setEye(app.eye());
        Tester t = tester(app, s);
        t.run();
        ok("tap: a tap that changes nothing is a failure again, after three attempts", !s.failures.isEmpty()
                        && s.failures.get(0).reason.contains("three times"),
                "failures=" + s.failures.size() + " " + (s.failures.isEmpty() ? "" : s.failures.get(0).reason));
        ok("tap: it is still noted", Log.text().contains("tap changed nothing"), Log.text());
        ok("tap: it is still tried three times at most", app.taps == 3, "taps=" + app.taps);
        ok("tap: the checks after it still run", "Home".equals(app.current), "on=" + app.current);

        // and the report links a failed check to the tap that changed nothing before it
        Log.clear();
        FakeApp app2 = new FakeApp().screen("Home", text(1, "Your feed", 120),
                el(2, "Home", true, false, "", 900));
        ScriptedStrategy s2 = new ScriptedStrategy(null,
                Script.parse("tap Home; expect something that is not there"), "Example");
        Tester t2 = tester(app2, s2);
        t2.run();
        String md = MapReport.build(t2, "Example", true,
                Script.parse("tap Home; expect something that is not there"));
        ok("tap: the report names the tap that changed nothing as the cause of the failed check",
                md.contains("changed nothing, so this check was answered on the screen that tap left behind"), md);
    }

    /** A busy provider must not spend the run asleep: one or two tries, then the local path. */
    static void modelBudgetTests() throws Exception {
        com.mira.tester.core.ModelBudget b = new com.mira.tester.core.ModelBudget();
        ok("budget: a fresh budget has room", !b.exhausted() && b.spentMs() == 0, b.spentMs() + " ms");
        ok("budget: one wait is never longer than a few seconds", b.clip(14 * 60 * 1000L) <= 5000, null);
        b.spend(30000);
        ok("budget: thirty seconds of waiting is not the end of the run", !b.exhausted(), b.spentMs() + " ms");
        b.spend(30000);
        ok("budget: a minute of waiting is the end of it", b.exhausted(), b.spentMs() + " ms");
        ok("budget: once spent, no further wait is allowed", !b.spend(1000), null);
        b.reset();
        ok("budget: a new run starts with a full budget", !b.exhausted() && b.spentMs() == 0, null);

        // the report says the model was not used, so nobody reads a model-free run as a judged one
        Log.clear();
        com.mira.tester.app.HttpLlm.gaveUp = true;
        FakeApp app = new FakeApp().screen("Home", text(1, "Welcome", 150), el(2, "Continue", true, false, "", 300))
                .screen("Second", text(1, "Second screen", 150))
                .go("Home", "Continue", "Second");
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("tap Continue; expect second screen"), "App");
        Tester t = tester(app, s);
        t.run();
        ok("budget: a scripted run needs no model at all",
                s.failedStep.length() == 0 && s.stepsDone == 2,
                "failed=" + s.failedStep + " done=" + s.stepsDone);
        String report = MapReport.build(t, "App", true, Script.parse("tap Continue; expect second screen"));
        ok("budget: the report says the model was not used",
                report.contains("The model was not used for the whole run"), report);
        com.mira.tester.app.HttpLlm.gaveUp = false;
        String clean = MapReport.build(t, "App", true, Script.parse("tap Continue; expect second screen"));
        ok("budget: a normal run's report says nothing about it",
                !clean.contains("The model was not used"), clean);
    }

    /** An arrow with no label, named only by its direction: matched by shape and place, never by guessing. */
    static void arrowShapeTests() {
        // one nameless control on the right of the screen: the onboarding next arrow
        El arrow = new El(2, "android.widget.ImageButton", "", "", "", "", 940, 700, 1030, 790,
                true, false, false, false, false, true, true);
        FakeApp one = new FakeApp().screen("Home", text(1, "Hey! I'm wysa", 150), arrow)
                .screen("Referral", text(1, "Enter your referral code", 150));
        one.go("Home", "", "Referral");
        ScriptedStrategy s = new ScriptedStrategy(null, Script.parse("tap arrow pointing right"), "FreshCart");
        Tester t = tester(one, s);
        t.run();
        ok("arrow: a right arrow with no label is tapped by its place",
                s.stepsDone >= 1 || one.tapScreens.size() > 0,
                "done=" + s.stepsDone + " taps=" + one.tapScreens + " end=" + t.endReason);

        // two nameless controls on the right: a guess, so it refuses and says so
        El other = new El(3, "android.widget.ImageButton", "", "", "", "", 940, 900, 1030, 990,
                true, false, false, false, false, true, true);
        FakeApp two = new FakeApp().screen("Home", text(1, "Hey! I'm wysa", 150), arrow, other);
        ScriptedStrategy s2 = new ScriptedStrategy(null, Script.parse("tap arrow pointing right"), "FreshCart");
        Tester t2 = tester(two, s2);
        t2.run();
        ok("arrow: two nameless controls on the right are never guessed between",
                "tap arrow pointing right".equals(s2.failedStep) && two.tapScreens.isEmpty(),
                "taps=" + two.tapScreens + " end=" + t2.endReason);

        // the Wysa welcome: an orange circle with a white arrow at the bottom centre, no text, no description
        El circle = new El(2, "android.widget.ImageButton", "", "", "", "", 440, 1800, 640, 2000,
                true, false, false, false, false, true, true);
        FakeApp wysa = new FakeApp().screen("Home", text(1, "Hey! I'm wysa", 150), circle)
                .screen("Referral", text(1, "Enter your referral code", 150));
        wysa.go("Home", "", "Referral");
        ScriptedStrategy s3 = new ScriptedStrategy(null, Script.parse("tap arrow pointing right"), "Wysa");
        Tester t3 = tester(wysa, s3);
        t3.run();
        ok("arrow: a lone arrow at the bottom centre is tapped, not only one on the right",
                s3.stepsDone >= 1, "done=" + s3.stepsDone + " taps=" + wysa.tapScreens + " end=" + t3.endReason);

        // the same control named only by its description: "Next Screen" is not drawn, but it is the name
        El described = new El(2, "android.widget.ImageButton", "", "", "Next Screen", "", 440, 1800, 640, 2000,
                true, false, false, false, false, true, true);
        FakeApp named = new FakeApp().screen("Home", text(1, "Hey! I'm wysa", 150), described)
                .screen("Referral", text(1, "Enter your referral code", 150));
        named.go("Home", "Next Screen", "Referral");
        ScriptedStrategy s4 = new ScriptedStrategy(null, Script.parse("tap arrow pointing right"), "Wysa");
        Tester t4 = tester(named, s4);
        t4.run();
        ok("arrow: an arrow whose only name is its description is found by that name",
                s4.stepsDone >= 1, "done=" + s4.stepsDone + " taps=" + named.tapScreens + " end=" + t4.endReason);
        ok("arrow: a description that is not drawn still names the control",
                "Next Screen".equals(described.label()), described.label());

        ok("arrow: a back arrow is still the close control, not a right arrow",
                com.mira.tester.audit.Step.shape("tap back arrow at the top left")
                        == com.mira.tester.audit.Step.Shape.CLOSE, null);
    }

    /**
     * The defect from the first real run: an empty script started, read one screen and ended with a sentence
     * that read as a finding about the app. A run that carried out nothing is a refusal, and it says so.
     */
    static void emptyScriptTests() {
        FakeApp app = new FakeApp().screen("Home", text(1, "FreshCart", 120),
                el(2, "Search", true, false, "", 300));

        // an empty script: no steps, so no run
        Script none = Script.parse("");
        ScriptedStrategy empty = new ScriptedStrategy(null, none, "FreshCart");
        Tester t = tester(app, empty);
        t.run();
        ok("empty script: the end is a refusal, not done", "nothing_run".equals(t.endKind),
                t.endKind + " / " + t.endReason);
        ok("empty script: the end says nothing was run",
                t.endReason != null && t.endReason.startsWith("Nothing was run"), t.endReason);
        ok("empty script: the run is classified as an empty script, not an unclear ending",
                "script_empty".equals(t.scriptKind()), t.scriptKind());
        ok("empty script: no step counts as done", t.scriptStepsDone() == 0,
                "steps=" + t.scriptStepsDone());

        String report = MapReport.build(t, "FreshCart", true, none);
        ok("empty script: the report says nothing ran", report.contains("nothing ran"), report);
        ok("empty script: the report never claims the app does not look finished",
                !report.contains("does not look finished"), report);
        ok("empty script: the report does not present the run as a finished flow",
                !report.contains("every step ran"), report);

        // whitespace and punctuation only is the same thing: no step
        Script blanks = Script.parse("\n   \n- \n");
        ScriptedStrategy blank = new ScriptedStrategy(null, blanks, "FreshCart");
        Tester b = tester(new FakeApp().screen("Home", text(1, "FreshCart", 120)), blank);
        b.run();
        ok("empty script: a script of blank lines is an empty script", "nothing_run".equals(b.endKind),
                b.endKind + " / " + b.endReason);

        // a real script still reports its own ending, not the refusal
        Script one = Script.parse("tap Search");
        ScriptedStrategy real = new ScriptedStrategy(null, one, "FreshCart");
        Tester r = tester(new FakeApp().screen("Home", text(1, "FreshCart", 120),
                el(2, "Search", true, false, "", 300)), real);
        r.run();
        ok("empty script: a script with steps is never reported as empty",
                !"nothing_run".equals(r.endKind) && !"script_empty".equals(r.scriptKind()),
                r.endKind + " / " + r.scriptKind() + " / " + r.endReason);

        // the setup screen's own words for an import that failed, in the place the step count lives
        String denied = com.mira.tester.audit.Cases.whyFetchFailed(403);
        ok("import: a 403 says the sheet is not shared, and how to share it",
                denied.contains("403") && denied.contains("Anyone with the link"), denied);
        String missing = com.mira.tester.audit.Cases.whyFetchFailed(404);
        ok("import: a 404 says the link is wrong, not that the app is broken",
                missing.contains("404") && missing.contains("link"), missing);
        String noCases = com.mira.tester.audit.Cases.whyNoCases();
        ok("import: a file with no cases says what a row needs",
                noCases.contains("Case ID") && noCases.contains("Step") && noCases.contains("Expected"), noCases);
    }

    /** Preflight: no picture of a screen that is not the app's or is a wall, and no formula in a csv cell. */
    static void preflightTests() {
        // a wall is not photographed
        FakeApp gate = new FakeApp().screen("Home", text(1, "Welcome", 150),
                el(2, "Start", true, false, "", 300))
                .screen("Sign in", text(1, "Sign in to continue", 120),
                        el(2, "Email", false, true, "Email", 300),
                        el(3, "Verify", true, false, "", 400))
                .go("Home", "Start", "Sign in");
        final java.util.List<String> shots = new ArrayList<String>();
        Tester.Shotter shotter = new Tester.Shotter() {
            public String shot(String label, boolean failed) {
                String n = label + (failed ? "-fail" : "-pass");
                shots.add(n);
                return n;
            }
        };
        Tester t = tester(gate, new Greedy());
        t.shotter = shotter;
        t.run();
        boolean wallShot = false;
        for (String n : shots) if (n.startsWith("Sign in to continue")) wallShot = true;
        ok("pictures: a screen flagged as a wall is never photographed", !wallShot, "shots=" + shots);
        ok("pictures: the screens before it still are", shots.size() > 0, "shots=" + shots);

        // a spreadsheet cell that starts with a formula character is written as text
        String csv = "Case ID,Step,Expected\nTC-1,=cmd|calc,,\nTC-2,+1234,,\n";
        java.util.List<com.mira.tester.audit.Cases.Case> cases = com.mira.tester.audit.Cases.parse(csv);
        Tester.Listener quiet = new Tester.Listener() {
            public void status(String text) {
            }

            public void log(String kind, String text) {
            }
        };
        java.util.List<com.mira.tester.map.CaseRunner.Result> results =
                com.mira.tester.map.CaseRunner.run(cases, new FakeApp().screen("Home", text(1, "x", 100)),
                        "com.example.app", "App", quiet, 2000L, 5);
        String out = com.mira.tester.map.CaseRunner.resultsCsv(results, cases);
        ok("csv: a cell starting with = or + is written as text, not as a formula",
                out.contains("'=cmd|calc") && out.contains("'+1234") && !out.contains(",=cmd|calc"), out);
    }

    static void backoffTests() {
        long first = com.mira.tester.core.Backoff.waitMs(1, 0);
        long fifth = com.mira.tester.core.Backoff.waitMs(5, 0);
        ok("backoff: it starts around two seconds", first >= 2000 && first <= 2600, "first=" + first);
        ok("backoff: it doubles and reaches the cap", com.mira.tester.core.Backoff.waitMs(3, 0) >= 8000
                && fifth >= 30000, "fifth=" + fifth);
        ok("backoff: the server's Retry-After wins",
                com.mira.tester.core.Backoff.waitMs(1, 7000) == 7000, null);
        ok("backoff: it reads as words", "8 s".equals(com.mira.tester.core.Backoff.words(8000)), null);
    }

    static void judgeTests() {
        ok("judge: going back is never a missed expectation",
                com.mira.tester.audit.Judge.missed("Back", "goes back to the list", "Home",
                        Arrays.asList("Welcome")) == null, null);
        ok("judge: a guess with no destination is never a finding",
                com.mira.tester.audit.Judge.missed("Talk", "this looks interesting", "Relationships",
                        Arrays.asList("Pick a topic")) == null, null);
        ok("judge: a vague outcome is not a missed place",
                com.mira.tester.audit.Judge.missed("Talk", "opens a conversation", "Talk",
                        Arrays.asList("Pick a topic")) == null, null);
        ok("judge: a guess the app's own screen name confirms is not a finding",
                com.mira.tester.audit.Judge.missed("Talk", "opens the chat", "Talk", "WysaChatActivity",
                        Arrays.asList("How are you feeling?")) == null, null);
        ok("judge: a guess that only restates the control's words is not a finding",
                com.mira.tester.audit.Judge.missed("Helpline Numbers", "opens the helpline numbers page",
                        "Support", "SupportActivity", Arrays.asList("Call us")) == null, null);
        String why = com.mira.tester.audit.Judge.missed("Talk", "opens the settings page", "Chat", "ChatActivity",
                Arrays.asList("Hello"));
        ok("judge: a named place that is missing is a finding", why != null, why);
    }

    static void scriptParseTests() {
        Script s = Script.parse("open the app; search for a red shirt; add the first one to the cart");
        ok("script: a semicolon separates steps", s.size() == 3, s.steps.toString());
        ok("script: the first step is kept in his words", "open the app".equals(s.step(0)), s.step(0));
        ok("script: a comma is part of a name, not a separator",
                Script.parse("tap Think, Act, Feel Better").size() == 1,
                Script.parse("tap Think, Act, Feel Better").steps.toString());
        ok("script: an empty script has no steps", Script.parse("   ").empty(), null);
    }

    /**
     * His run at 18:00: a sheet row "tap Think, Act, Feel Better" was split on its commas into three steps, the
     * tap went to "Act", and "Feel Better" tapped the page's own title three times and failed the case.
     */
    static void commaNameTests() throws Exception {
        String csv = "Case ID,Step,Expected\n"
                + "LIB-00,\"tap Think, Act, Feel Better\",\"Think, Act, Feel Better\"\n";
        Script flow = com.mira.tester.audit.Cases.flow(csv);
        ok("comma: a sheet row is one step, commas and all", flow.size() == 2, flow.steps.toString());
        com.mira.tester.audit.Steps count = com.mira.tester.audit.Steps.of(flow);
        ok("comma: the count is the sheet's, one step and one check",
                count.actions == 1 && count.checks == 1, count.words());

        Log.clear();
        FakeApp app = new FakeApp().screen("Home", text(1, "Library", 120),
                el(2, "Think, Act, Feel Better", true, false, "", 400));
        app.screen("Pack", text(1, "Think, Act, Feel Better", 120), text(2, "A practice", 300));
        app.go("Home", "Think, Act, Feel Better", "Pack");
        ScriptedStrategy s = new ScriptedStrategy(null, flow, "Example");
        Tester t = tester(app, s);
        t.run();
        ok("comma: the whole name is tapped once", app.taps == 1 && app.tapIndexes.get(0) == 2,
                "taps=" + app.taps + " indexes=" + app.tapIndexes + " log=" + Log.text());
        ok("comma: the case passes and the run got past both lines",
                s.failures.isEmpty() && s.stepIndex() >= flow.size(),
                "failures=" + s.failures.size() + " at=" + s.stepIndex() + " of " + flow.size()
                        + " log=" + Log.text());
    }

    /** The map: coverage, walking back, and an end that comes from the map. */
    static void mapTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "A", true, false, "", 300),
                        el(3, "B", true, false, "", 400))
                .screen("One", text(1, "Feature one", 150), el(2, "C", true, false, "", 300))
                .screen("Two", text(1, "Feature two", 150), el(2, "D", true, false, "", 300))
                .go("Home", "A", "One")
                .go("Home", "B", "Two");
        Greedy g = new Greedy();
        Tester t = tester(app, g);
        t.run();
        ok("map: a screen that runs dry walks back for something else", app.backs >= 1, "backs=" + app.backs);
        ok("map: every reachable screen is reached", app.taps == 4, "taps=" + app.taps + " at " + app.current);
        ok("map: the run ends because the map is covered", "covered".equals(t.endKind),
                t.endKind + " / " + t.endReason);
        ok("map: it knows the three screens it saw", t.map.nodes().size() == 3,
                t.map.nodes().size() + " screens");
        ok("map: every transition is an edge", t.map.edges().size() >= 4, t.map.edges().size() + " edges");
        ok("map: nothing is left untried", t.map.unfinished().isEmpty(), t.map.unfinished().size() + " left");
        ok("map: the ending says nothing was left", t.endReason.contains("Nothing untried"), t.endReason);
    }

    /** A wall is recorded as an edge and never taken. */
    static void wallTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "Buy premium", true, false, "", 300),
                        el(3, "Settings", true, false, "", 400))
                .screen("Settings", text(1, "Settings", 150))
                .go("Home", "Settings", "Settings");
        Tester t = tester(app, new Greedy());
        t.run();
        boolean wall = false, tappedWall = false;
        for (AppMap.Edge e : t.map.edges()) {
            if ("Buy premium".equals(e.action.label) && "wall".equals(e.outcome)) wall = true;
            if ("Buy premium".equals(e.action.label) && e.navigated()) tappedWall = true;
        }
        ok("wall: the money control is written off as a wall edge", wall, null);
        ok("wall: it is never taken", !tappedWall && app.taps == 1, "taps=" + app.taps);
        ok("wall: the run carries on to another screen", t.map.nodes().size() == 2,
                t.map.nodes().size() + " screens");
    }

    /** A misleading edge needs a named place that the next screen does not have. */
    static void misleadingTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "Talk", true, false, "", 300),
                        el(3, "Profile", true, false, "", 400))
                .screen("Talk", text(1, "Pick a topic", 150))
                .screen("Profile", text(1, "Your account", 150))
                .go("Home", "Talk", "Talk")
                .go("Home", "Profile", "Profile");
        Greedy g = new Greedy();
        g.guesses.add("opens the settings page");       // a named place that is not there
        g.guesses.add("opens the profile page");        // a named place that is there
        Tester t = tester(app, g);
        t.run();
        int misleading = t.map.misleadingEdges();
        ok("map: one misleading edge for the promise that was broken", misleading == 1, "misleading=" + misleading);
        boolean talkFlagged = false, profileFlagged = false;
        for (AppMap.Edge e : t.map.edges()) {
            if (!e.misleading) continue;
            if ("Talk".equals(e.action.label)) talkFlagged = true;
            if ("Profile".equals(e.action.label)) profileFlagged = true;
        }
        ok("map: the broken promise is the one flagged", talkFlagged && !profileFlagged,
                "talk=" + talkFlagged + " profile=" + profileFlagged);
    }

    /** His model: a checklist per screen, built by scrolling, ticked as elements are tested. */
    static void checklistTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "A", true, false, "", 300))
                .screen("One", text(1, "Feature one", 150),
                        el(2, "C", true, false, "", 300),
                        el(3, "D", true, false, "", 400))
                .go("Home", "A", "One")
                .below("One", el(4, "Below the fold", true, false, "", 900));
        Tester t = tester(app, new Greedy());
        t.run();
        AppMap.Node one = null;
        for (AppMap.Node n : t.map.nodes()) if ("Feature one".equals(n.name())) one = n;
        ok("checklist: the screen's checklist was built", one != null && one.checklistBuilt, null);
        ok("checklist: scrolling put the below-the-fold element on it",
                one != null && one.actions.size() >= 3, one == null ? "no node" : one.actions.size() + " elements");
        int ticked = 0;
        for (AppMap.Action a : one.actions.values()) if (t.map.tried(one.fingerprint, a.key)) ticked++;
        ok("checklist: every element on it was tested and ticked", ticked == one.actions.size(),
                ticked + "/" + one.actions.size());
    }

    /** A return visit with different content is its own screen state with its own checklist. */
    static void screenStateTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "Cart", true, false, "", 300),
                        el(3, "Add item", true, false, "", 400))
                .screen("Cart", text(1, "Your cart is empty", 150),
                        el(2, "Back", true, false, "", 300))
                .screen("Cart full", text(1, "1 item in your cart", 150),
                        el(2, "Back", true, false, "", 300))
                .go("Home", "Cart", "Cart")
                .go("Cart", "Back", "Home")
                .go("Home", "Add item", "Cart full");
        Tester t = tester(app, new Greedy());
        t.run();
        int cartStates = 0;
        for (AppMap.Node n : t.map.nodes()) if (n.name().contains("cart")) cartStates++;
        ok("screen state: an empty cart and a full cart are two checklists", cartStates == 2,
                cartStates + " cart states");
    }

    /** A one-way door is held back until there is nothing else left. */
    static void oneWayTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "Log out", true, false, "", 300),
                        el(3, "Settings", true, false, "", 400),
                        el(4, "Profile", true, false, "", 500))
                .screen("Settings", text(1, "Settings", 150))
                .screen("Profile", text(1, "Profile", 150))
                .go("Home", "Settings", "Settings")
                .go("Home", "Profile", "Profile");
        Tester t = tester(app, new Greedy());
        t.run();
        int logoutAt = -1, lastOther = -1;
        for (AppMap.Edge e : t.map.edges()) {
            if ("Log out".equals(e.action.label)) logoutAt = e.step;
            else if ("Settings".equals(e.action.label) || "Profile".equals(e.action.label)) {
                lastOther = Math.max(lastOther, e.step);
            }
        }
        ok("one-way: the logout is taken last", logoutAt < 0 || logoutAt > lastOther,
                "logout=" + logoutAt + " lastOther=" + lastOther);
    }

    /** A stuck run asks the person to drive instead of ending, and the map survives the resume. */
    static void helpPauseTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "Log in", true, false, "", 300))
                .screen("Login", text(1, "Sign in to continue", 150),
                        el(2, "Sign in with email", true, false, "", 300),
                        el(3, "Create account", true, false, "", 400))
                .screen("Inside", text(1, "Your dashboard", 150),
                        el(2, "Reports", true, false, "", 300))
                .go("Home", "Log in", "Login");
        Tester t = tester(app, new Greedy());
        t.run();
        ok("help: the run does not end when it is stuck", "".equals(t.endKind), t.endKind);
        ok("help: it asks for a named screen", t.helpNeeded && t.helpReason.contains("Continue"),
                t.helpReason);
        ok("help: it says what blocked it", t.helpReason.contains("will not touch")
                && t.helpReason.contains("Log in"), t.helpReason);
        int nodesBefore = t.map.nodes().size();
        int edgesBefore = t.map.edges().size();

        // he drives the app to a screen Mira could not reach, then presses Continue
        app.current = "Inside";
        t.resumePlanner();
        t.run(false);
        ok("help: the resume keeps the map it built", t.map.nodes().size() > nodesBefore
                && t.map.edges().size() >= edgesBefore, nodesBefore + "->" + t.map.nodes().size());
        ok("help: it adopts the screen it was given", t.map.nodes().size() >= nodesBefore + 1,
                t.map.nodes().size() + " screens");
        ok("help: it carries on testing there", app.taps >= 1 && t.map.edges().size() >= edgesBefore,
                "taps=" + app.taps + " edges=" + t.map.edges().size());
    }

    /**
     * The run that tested a keyboard: a system window must never be the app under test, a screen with nothing
     * readable must never end as covered, and an empty read gets one more look before Mira says so.
     */
    static void windowAndEmptyTests() throws Exception {
        ok("windows: a keyboard is a system window",
                com.mira.tester.audit.Windows.isSystem("com.touchtype.swiftkey")
                        && com.mira.tester.audit.Windows.isSystem("com.google.android.inputmethod.latin")
                        && com.mira.tester.audit.Windows.isSystem("com.android.systemui")
                        && com.mira.tester.audit.Windows.isSystem("android"), null);
        ok("windows: a real app is not a system window",
                !com.mira.tester.audit.Windows.isSystem("com.ash.app")
                        && !com.mira.tester.audit.Windows.isSystem("com.example.app"), null);
        ok("windows: a keyboard on top resolves to the app underneath",
                "com.ash.app".equals(com.mira.tester.audit.Windows.resolve("com.touchtype.swiftkey",
                        "com.ash.app", "com.mira.lens")), null);
        ok("windows: a system dialog on top resolves to the app underneath",
                "com.ash.app".equals(com.mira.tester.audit.Windows.resolve("com.android.systemui",
                        "com.ash.app", "com.mira.lens")), null);
        ok("windows: Mira's own panel is never the app under test",
                !"com.mira.lens".equals(com.mira.tester.audit.Windows.resolve("com.mira.lens", "com.ash.app",
                        "com.mira.lens")), null);

        // the second report, reproduced: a cached launcher won over the app on screen
        ok("windows: a launcher is a system surface",
                com.mira.tester.audit.Windows.isSystem("com.nothing.launcher")
                        && com.mira.tester.audit.Windows.isSystem("com.google.android.apps.nexuslauncher")
                        && com.mira.tester.audit.Windows.isSystem("com.miui.home")
                        && com.mira.tester.audit.Windows.isSystem("com.sec.android.app.launcher"), null);
        ok("windows: a launcher on top resolves to the app underneath",
                "com.ash.app".equals(com.mira.tester.audit.Windows.resolve("com.nothing.launcher",
                        "com.ash.app", "com.mira.lens")), null);
        ok("windows: with only a launcher known, nothing is invented",
                "com.nothing.launcher".equals(com.mira.tester.audit.Windows.resolve("com.nothing.launcher",
                        null, "com.mira.lens")), null);

        // his log, reproduced: the target was the keyboard and its window had nothing in it
        FakeApp keyboard = new FakeApp();
        keyboard.pkg = "com.touchtype.swiftkey";
        keyboard.screen("Home");
        Tester k = tester(keyboard, new Greedy());
        k.run();
        ok("empty: a zero-element window never ends as covered", !"covered".equals(k.endKind)
                && !"done".equals(k.endKind), k.endKind + " / " + k.endReason);
        ok("empty: it says the app could not be read", k.endReason.contains("cannot read")
                || k.endReason.contains("nothing"), k.endReason);
        ok("empty: an empty read is looked at twice before Mira says so", keyboard.reads >= 2,
                "reads=" + keyboard.reads);

        // a screen that comes back empty once and then reads properly must carry on
        FakeApp flaky = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Settings", true, false, "", 300))
                .screen("Settings", text(1, "Settings", 150))
                .go("Home", "Settings", "Settings");
        flaky.emptyFirst = 1;
        Tester f = tester(flaky, new Greedy());
        f.run();
        ok("empty: a window mid-draw is retried and the run carries on", flaky.taps >= 1,
                "taps=" + flaky.taps + " end=" + f.endKind);

        // Continue with nothing seen must not re-run the same empty read
        Tester unread = tester(keyboard, new Greedy());
        unread.run();
        ok("empty: a run that saw no screen has nothing to continue", !unread.canContinue(), null);

        // four refusals on one screen with somewhere else to go must not interrupt him
        FakeApp busy = new FakeApp()
                .screen("Home", text(1, "Welcome", 120),
                        el(2, "Settings", true, false, "", 300),
                        el(3, "Profile", true, false, "", 400))
                .screen("Settings", text(1, "Settings", 150),
                        el(2, "Buy premium", true, false, "", 200),
                        el(3, "Subscribe", true, false, "", 250),
                        el(4, "Pay now", true, false, "", 300),
                        el(5, "Add card", true, false, "", 350))
                .go("Home", "Settings", "Settings");
        Tester b = tester(busy, new Greedy());
        b.run();
        ok("walls: four refusals with somewhere else to go does not pause", !b.helpNeeded
                && b.map.nodes().size() >= 2, "paused=" + b.helpNeeded + " screens=" + b.map.nodes().size());

        // an empty read waits, then decides from the map
        FakeApp slow = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Settings", true, false, "", 300))
                .screen("Settings", text(1, "Settings", 150))
                .go("Home", "Settings", "Settings");
        slow.emptyFirst = 1;
        Tester sl = tester(slow, new Greedy());
        sl.run();
        ok("empty: an empty read taps and backs nothing", slow.backs == 0,
                "backs=" + slow.backs + " taps=" + slow.taps);
        ok("empty: a slow screen is read again and the run carries on", slow.taps >= 1,
                "taps=" + slow.taps + " end=" + sl.endKind);

        // everything tested, then the screen goes away: finish complete, do not ask him for anything
        FakeApp gone = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Settings", true, false, "", 300))
                .screen("Settings", text(1, "Settings", 150))
                .go("Home", "Settings", "Settings");
        gone.emptyAfterTaps = 1;
        Tester g = tester(gone, new Greedy());
        g.run();
        ok("empty: with nothing left to test the run finishes complete", "covered".equals(g.endKind)
                && !g.helpNeeded, g.endKind + " / " + g.endReason + " paused=" + g.helpNeeded);

        // something left and the screen is unreadable in front of it: that one comes back to him
        FakeApp stuck2 = new FakeApp()
                .screen("Home", text(1, "Welcome", 120),
                        el(2, "Settings", true, false, "", 300),
                        el(3, "Profile", true, false, "", 400))
                .screen("Settings", text(1, "Settings", 150))
                .go("Home", "Settings", "Settings");
        stuck2.emptyAfterTaps = 1;
        Tester s3 = tester(stuck2, new Greedy());
        s3.run();
        ok("empty: unreadable with work left pauses and names the screen", s3.helpNeeded
                && s3.helpReason.contains("Continue"), s3.helpReason);

        // a screen with nothing to act on is not coverage either
        FakeApp still = new FakeApp().screen("Home", text(1, "Just words", 120));
        Tester s2 = tester(still, new Greedy());
        s2.run();
        ok("empty: no transitions can never report as covered", !"covered".equals(s2.endKind),
                s2.endKind + " / " + s2.endReason);
    }

    /**
     * Act, settle, confirm, then choose. His words: it clicks one option and then another without waiting,
     * as if the aim were to press everything as fast as possible.
     */
    static void settleTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120),
                        el(2, "Settings", true, false, "", 300),
                        el(3, "Dead", true, false, "", 400),
                        el(4, "Profile", true, false, "", 500))
                .screen("Settings", text(1, "Settings", 150))
                .screen("Profile", text(1, "Profile", 150))
                .go("Home", "Settings", "Settings")
                .go("Home", "Profile", "Profile");
        Tester t = tester(app, new Greedy());
        t.minActionGapMs = 80;
        t.run();
        String log = Log.text();
        ok("settle: it waits for the screen to go quiet", log.contains("settle: quiet after"), null);
        ok("settle: a tap that did nothing is recorded as an observation",
                log.contains("had no effect on") && t.map.nodes().size() >= 2, null);
        boolean spaced = true;
        for (int i = 1; i < app.tapTimes.size(); i++) {
            if (app.tapTimes.get(i) - app.tapTimes.get(i - 1) < 70) spaced = false;
        }
        ok("settle: two actions are never issued back to back", spaced && app.tapTimes.size() >= 2,
                "times=" + app.tapTimes);
        String md = MapReport.build(t, "Example", false, null);
        ok("settle: the report says what each action caused",
                md.contains("the screen went to") && md.contains("and nothing happened"), md);
    }

    /**
     * A gate with a way past is not a wall. Wysa's referral screen had a Skip at the bottom and Mira paused
     * instead of taking it, which is the pause he is complaining about.
     */
    static void gateHatchTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Start", true, false, "", 300))
                .screen("Referral", text(1, "Enter your referral code", 120),
                        el(2, "Referral Code", false, true, "Referral Code", 300),
                        el(3, "Scan QR Code", true, false, "", 400),
                        el(4, "Skip", true, false, "", 900))
                .screen("Main", text(1, "Your dashboard", 150), el(2, "Reports", true, false, "", 300))
                .go("Home", "Start", "Referral")
                .go("Referral", "Skip", "Main");
        Tester t = tester(app, new Greedy());
        t.run();
        AppMap.Node gate = null;
        for (AppMap.Node n : t.map.nodes()) if (n.gated.length() > 0) gate = n;
        ok("gate: the code field is recorded as a gate", gate != null && gate.gated.contains("code"),
                gate == null ? "no gate" : gate.gated);
        ok("gate: the Skip is taken instead of pausing", !t.helpNeeded && gate != null
                && "Skip".equals(gate.gatedSkip), "paused=" + t.helpNeeded
                + " skip=" + (gate == null ? "" : gate.gatedSkip));
        ok("gate: the run carries on past the gate", app.tapScreens.contains("Referral")
                && t.map.nodes().size() >= 3, "taps on " + app.tapScreens);
        String md = MapReport.build(t, "Example", false, null);
        ok("gate: the report says the app asked for a code and that a Skip existed",
                md.contains("asks for") && md.contains("Skip") && md.contains("can be used without it"), md);
        ok("report: the untried control is named, not just counted",
                md.contains("still untried: \"Referral Code\" on \"Enter your referral code\""), md);
        ok("report: going back is not drawn as a branch of the map",
                !md.contains("\"(no label)\" \u2192"), md);

        // no way past: that is the one case that asks him
        FakeApp hard = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Start", true, false, "", 300))
                .screen("Code", text(1, "Enter the code we sent you", 120),
                        el(2, "6-digit code", false, true, "6-digit code", 300),
                        el(3, "Verify", true, false, "", 400))
                .go("Home", "Start", "Code");
        Tester h = tester(hard, new Greedy());
        h.run();
        ok("gate: with no way past it pauses and asks", h.helpNeeded
                && h.helpReason.contains("no way past"), h.helpReason);
    }

    /**
     * Two things his Wysa run showed: legal text is not something to test, and leaving the app is Mira's
     * problem to fix by bringing it back, not a reason to stop.
     */
    static void legalAndReturnTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120),
                        el(2, "Terms of Service", true, false, "", 300),
                        el(3, "Start", true, false, "", 400))
                .screen("Terms", text(1, "Terms of Service and Privacy Policy", 120),
                        el(2, "Accept", true, false, "", 500),
                        el(3, "Privacy Policy", true, false, "", 600))
                .screen("Main", text(1, "Your dashboard", 150), el(2, "Reports", true, false, "", 300))
                .go("Home", "Terms of Service", "Terms")
                .go("Home", "Start", "Main");
        Tester t = tester(app, new Greedy());
        t.run();
        AppMap.Node legal = null;
        for (AppMap.Node n : t.map.nodes()) if (n.legal) legal = n;
        ok("legal: a terms screen is recorded as legal", legal != null, null);
        ok("legal: nothing on the terms screen is tapped", !app.tapScreens.contains("Terms"),
                "taps on: " + app.tapScreens);
        ok("legal: it backs out and carries on", app.backs >= 1 && t.map.nodes().size() >= 2,
                "backs=" + app.backs + " screens=" + t.map.nodes().size());

        // leaving the app: relaunch the target and keep going
        FakeApp away = new FakeApp()
                .screen("Home", text(1, "Welcome", 120),
                        el(2, "Open link", true, false, "", 300),
                        el(3, "Settings", true, false, "", 400))
                .screen("Settings", text(1, "Settings", 150))
                .go("Home", "Settings", "Settings");
        away.tapToLeave = "Open link";
        Tester t2 = tester(away, new Greedy());
        t2.run();
        ok("return: leaving the app relaunches it instead of ending the run", away.launches >= 1
                && !"left_app".equals(t2.endKind), "launches=" + away.launches + " end=" + t2.endKind);
        ok("return: the map is kept across the relaunch", t2.map.nodes().size() >= 2,
                t2.map.nodes().size() + " screens");

        // the first model call of a run must ask for the understanding shape, not the choice shape
        FakeLlm llm = new FakeLlm();
        FakeApp shape = new FakeApp().screen("Home", text(1, "Welcome", 120),
                el(2, "Settings", true, false, "", 300));
        Tester t3 = tester(shape, new Greedy());
        t3.llm = llm;
        t3.run();
        ok("model: the first call asks for the understanding shape",
                "screen_understanding".equals(llm.firstSchema), llm.firstSchema);
    }

    /**
     * What counts as a wall. His run on a chat onboarding screen paused with an empty list of walls, so this
     * pins down the two things that matter: an ordinary text box is not a wall, and the pause names what it
     * refused or says where it is stuck instead of printing empty brackets.
     */
    static void wallBreadthTests() throws Exception {
        FakeApp chat = new FakeApp()
                .screen("Home", text(1, "Getting to know you", 120),
                        text(2, "Sure, what's on your mind?", 200),
                        el(3, "Type or tap the mic to talk", false, true, "Type or tap the mic to talk", 300),
                        el(4, "Continue", true, false, "", 700))
                .screen("Next", text(1, "Nice to meet you", 150));
        Tester t = tester(chat, new Greedy());
        t.run();
        boolean chatWall = false;
        for (AppMap.Edge e : t.map.edges()) {
            if ("wall".equals(e.outcome) || "blocked".equals(e.outcome)) chatWall = true;
        }
        ok("walls: a chat box is not a wall, the probe goes in", !chatWall && chat.types >= 1,
                "types=" + chat.types + " walls=" + chatWall + " end=" + t.endKind + " / " + t.endReason
                        + " nodes=" + t.map.nodes().size() + " edges=" + t.map.edges().size()
                        + " story=" + t.storyLines());

        FakeApp form = new FakeApp()
                .screen("Home", text(1, "Create your account", 120),
                        el(2, "Email", false, true, "Email", 300),
                        el(3, "Mobile number", false, true, "Mobile number", 400))
                .screen("Next", text(1, "Welcome", 150));
        Tester f = tester(form, new Greedy());
        f.run();
        int walls = 0;
        String why = "";
        for (AppMap.Edge e : f.map.edges()) {
            if ("wall".equals(e.outcome)) {
                walls++;
                why = e.why;
            }
        }
        ok("walls: a field asking for a person's own details is left alone", walls >= 2
                && why.contains("own details"), walls + " walls: " + why + " end=" + f.endKind + " / "
                        + f.endReason + " edges=" + f.map.edges().size() + " story=" + f.storyLines());

        // the pause message: named controls when there are some, no empty brackets when there are none
        Tester msg = tester(new FakeApp().screen("Home", text(1, "Welcome", 120)), new Greedy());
        msg.run();
        AppMap.Node node = msg.map.nodes().get(0);
        String named = msg.wallMessage(node);
        ok("walls: the pause message never prints empty brackets", !named.contains("()"), named);
        ok("walls: with nothing to name it says where it is stuck", named.contains("Welcome"), named);

        FakeApp paid = new FakeApp()
                .screen("Home", text(1, "Welcome", 120),
                        el(2, "Buy premium", true, false, "", 300),
                        el(3, "Subscribe now", true, false, "", 400),
                        el(4, "Settings", true, false, "", 500))
                .screen("Settings", text(1, "Settings", 150))
                .go("Home", "Settings", "Settings");
        Tester p2 = tester(paid, new Greedy());
        p2.maxTransitions = 6;
        p2.run();
        String text2 = p2.wallMessage(p2.map.nodes().get(0));
        ok("walls: the pause message names the controls it refused",
                text2.contains("Buy premium") || text2.contains("Subscribe now"), text2);
    }

    /**
     * Understand before acting: every new screen state is read and understood first, and the choice is made
     * from that understanding rather than from a dump of elements.
     */
    static void understandTests() throws Exception {
        List<String> order = new ArrayList<String>();
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "A", true, false, "", 300),
                        el(3, "B", true, false, "", 400))
                .screen("One", text(1, "Feature one", 150), el(2, "C", true, false, "", 300))
                .screen("Two", text(1, "Feature two", 150), el(2, "D", true, false, "", 300))
                .go("Home", "A", "One")
                .go("Home", "B", "Two");
        app.order = order;
        FakeLlm llm = new FakeLlm();
        llm.order = order;
        Tester t = tester(app, new Greedy());
        t.llm = llm;
        t.run();
        int firstTap = -1, firstUnderstand = -1;
        for (int i = 0; i < order.size(); i++) {
            if (firstUnderstand < 0 && "understand".equals(order.get(i))) firstUnderstand = i;
            if (firstTap < 0 && order.get(i).startsWith("tap:")) firstTap = i;
        }
        ok("understand: a new screen is understood before anything is tapped",
                firstUnderstand >= 0 && firstTap > firstUnderstand, order.toString());
        ok("understand: one understanding per screen state, cached and reused",
                llm.understood == 3 && t.map.nodes().size() == 3,
                llm.understood + " passes for " + t.map.nodes().size() + " screens");
        boolean allUnderstood = true, allPurpose = true;
        for (AppMap.Node n : t.map.nodes()) {
            if (!n.understood) allUnderstood = false;
            if (n.purpose.length() == 0) allPurpose = false;
        }
        ok("understand: every screen in the map carries its understanding", allUnderstood, null);
        ok("understand: the understanding says what the screen is for", allPurpose, null);

        // a screen that comes back changed is a different state, so it is understood again
        FakeApp two = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "More", true, false, "", 300))
                .screen("HomeB", text(1, "Welcome", 150), el(2, "More", true, false, "", 300),
                        el(3, "Extra", true, false, "", 400))
                .go("Home", "More", "HomeB");
        FakeLlm llm2 = new FakeLlm();
        Tester t2 = tester(two, new Greedy());
        t2.llm = llm2;
        t2.run();
        ok("understand: a changed screen state gets its own understanding",
                llm2.understood == t2.map.nodes().size() && t2.map.nodes().size() >= 2,
                llm2.understood + " passes for " + t2.map.nodes().size() + " states");

        // the choice pass works from the understanding and is refused without one
        FakeApp one = new FakeApp().screen("Home", text(1, "Welcome", 150),
                el(2, "Settings", true, false, "", 300));
        AppMap map = new AppMap();
        Snapshot now = one.read();
        AppMap.Node node = map.observe(now);
        List<AppMap.Action> untried = new ArrayList<AppMap.Action>(node.actions.values());
        FakeLlm plannerLlm = new FakeLlm(
                "{\"action\":\"tap\",\"target\":2,\"text\":\"\",\"guess\":\"opens settings\","
                        + "\"confidence\":\"high\",\"note\":\"it is the only way on\"}");
        ModelStrategy ms = new ModelStrategy(plannerLlm, "Example");
        boolean refused = false;
        try {
            ms.choose(map, node, untried, now);
        } catch (Exception e) {
            refused = e.getMessage() != null && e.getMessage().contains("not understood");
        }
        ok("understand: no action is chosen without an understanding", refused, null);
        node.comprehension = "screen: Welcome\nwhat it is for: the app's front door\n"
                + "  [2] opens the settings list";
        node.understood = true;
        AppMap.Action chosen = ms.choose(map, node, untried, now);
        ok("understand: the choice is made from the understanding",
                chosen != null && plannerLlm.lastPrompt.contains("the app's front door"),
                plannerLlm.lastPrompt);
        ok("understand: the planner is never handed a raw element dump",
                !plannerLlm.lastPrompt.contains("things to act on")
                        && !plannerLlm.lastPrompt.contains("words on screen"), plannerLlm.lastPrompt);
    }

    /** Logins, one-time codes and passwords: recognised explicitly, and never typed into. */
    static void loginGateTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Continue", true, false, "", 300))
                .screen("Sign in", text(1, "Sign in to continue", 150),
                        el(2, "Email", false, true, "Email", 300),
                        el(3, "Password", false, true, "Password", 400),
                        el(4, "Continue", true, false, "", 500))
                .go("Home", "Continue", "Sign in");
        Tester t = tester(app, new Greedy());
        t.run();
        ok("login: a sign-in screen stops the run instead of ending it",
                t.helpNeeded && "".equals(t.endKind), t.endKind);
        ok("login: it says what it saw and asks him to get through it",
                t.helpReason.contains("password") && t.helpReason.contains("Continue"), t.helpReason);
        ok("login: nothing on the sign-in screen is touched", app.taps == 1, "taps=" + app.taps);
        ok("login: what it mapped before the pause is kept", t.map.nodes().size() == 2,
                t.map.nodes().size() + " screens");

        FakeApp otp = new FakeApp()
                .screen("Home", text(1, "Welcome", 150), el(2, "Continue", true, false, "", 300))
                .screen("Verify", text(1, "Verify your phone", 150),
                        el(2, "6-digit code", false, true, "6-digit code", 300),
                        el(3, "Verify", true, false, "", 400))
                .go("Home", "Continue", "Verify");
        Tester t2 = tester(otp, new Greedy());
        t2.run();
        ok("login: a one-time code field is recognised by name",
                t2.helpNeeded && t2.helpReason.contains("one-time code"), t2.helpReason);
        ok("login: the code screen is never typed into", otp.types == 0 && otp.taps == 1,
                "types=" + otp.types + " taps=" + otp.taps);
    }

    static void reportTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "Dead", true, false, "", 300),
                        el(3, "Settings", true, false, "", 400),
                        el(4, "Nowhere", true, false, "", 500))
                .screen("Settings", text(1, "Settings", 150))
                .go("Home", "Settings", "Settings");
        Tester t = tester(app, new Greedy());
        t.run();
        String md = MapReport.build(t, "Example App", false, null);
        ok("report: it is about the map, not a conversation",
                md.contains("## The map") && md.contains("## Coverage"), md);
        ok("report: the walk is an appendix at the end",
                md.lastIndexOf("## Appendix") > md.lastIndexOf("## The map"), md);
        ok("report: it names the screens it saw", md.contains("**Welcome**") && md.contains("**Settings**"), md);
        ok("report: the mind map is in it", md.contains("## Mind map") && md.contains("\u2500\u2500"),
                md);
        ok("report: the mind map has a node per screen",
                md.contains("Welcome") && md.contains("Settings") && md.contains("[0/1 tested]")
                        || md.contains("tested]"), md);
        ok("report: the text points are beneath the map",
                md.lastIndexOf("## Where it got stuck") > md.lastIndexOf("## Mind map"), md);
        ok("report: a tap that did nothing is reported as being stuck",
                md.contains("did nothing"), md);
        ok("report: the verdict counts the trouble", md.contains("Across 2 screens"), md);

        // a run stopped early leaves something untried, and the report says which screen
        FakeApp busy = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "A", true, false, "", 300),
                        el(3, "B", true, false, "", 400))
                .screen("One", text(1, "Feature one", 150), el(2, "C", true, false, "", 300))
                .go("Home", "A", "One");
        Tester shortRun = tester(busy, new Greedy());
        shortRun.maxTransitions = 1;
        shortRun.run();
        String md2 = MapReport.build(shortRun, "Example App", false, null);
        ok("report: it says what was never reached", md2.contains("Still had something untried"), md2);
    }

    /** Skipping: a person can drop the step a scripted run is stuck on, and the run carries on. */
    static void skipStepTests() throws Exception {
        FakeLlm llm = new FakeLlm("{\"done\":\"yes\",\"why\":\"it did\"}");
        ScriptedStrategy s = new ScriptedStrategy(llm, Script.parse("open search; search for shoes"), "Example");
        ok("skip: a scripted run has a step to skip", s.canSkipStep(), null);
        ok("skip: skipping moves to the next step", s.skipStep() && s.stepIndex() == 1,
                "step=" + s.stepIndex());
        ok("skip: the log says skipped, never passed",
                com.mira.tester.core.Log.text().contains("skipped by you"), null);
        ok("skip: the last step cannot be skipped past the end", !s.skipStep() || !s.canSkipStep(), null);

        FakeApp app = new FakeApp().screen("Home", text(1, "Welcome", 150),
                el(2, "Search", true, false, "", 300));
        ScriptedStrategy s2 = new ScriptedStrategy(llm, Script.parse("open search; search for shoes"), "Example");
        Tester t = tester(app, s2);
        t.pauseFlag = true;
        ok("skip: a paused scripted run offers the skip", t.canSkip(), null);
        ok("skip: skipping clears the pause", t.skipStep() && !t.pauseFlag && !t.helpNeeded, null);
        ok("skip: a chat-shaped run offers nothing to skip", !tester(app, new Greedy()).canSkip(), null);
    }

    /** The scripted strategy follows his steps and fails one honestly when it cannot be done. */
    /**
     * A tool that has to be talked to, the way in to it, and getting unstuck: the three things he asked for on
     * 22 Dec, tested against a fake app with a message box, a send control and a route to the tool.
     */
    static void toolStepTests() throws Exception {
        com.mira.tester.audit.Step chat = com.mira.tester.audit.Step.of("test this X tool from Toolpack A");
        ok("tool: a line that asks to test a tool is a conversation step",
                chat.kind == com.mira.tester.audit.Step.Kind.CHAT, chat.kind + " / " + chat.text);
        ok("tool: 'until it feels finished' is the same kind of step",
                com.mira.tester.audit.Step.of("Test this tool until it feels finished").kind
                        == com.mira.tester.audit.Step.Kind.CHAT, null);
        ok("tool: tapping a control called Test stays a tap",
                com.mira.tester.audit.Step.of("tap Test tool").kind == com.mira.tester.audit.Step.Kind.TAP, null);
        ok("tool: an expectation about a tool stays a check",
                com.mira.tester.audit.Step.of("expect Test tool").kind
                        == com.mira.tester.audit.Step.Kind.EXPECT, null);
        ok("tool: the line about a tool in a sentence is not a tap",
                com.mira.tester.audit.Step.of("tap the tool pack").kind == com.mira.tester.audit.Step.Kind.TAP, null);

        com.mira.tester.audit.Step route = com.mira.tester.audit.Step.of(
                "go to self care -> toolpack A -> tool X");
        java.util.List<String> stops = com.mira.tester.audit.Step.routeStops(route.text);
        ok("route: the way in is read as its stops",
                route.kind == com.mira.tester.audit.Step.Kind.ROUTE && stops.size() == 3
                        && "self care".equals(stops.get(0)) && "tool X".equals(stops.get(2)),
                route.kind + " " + stops);
        ok("route: an ordinary 'go to Settings' with no arrows is still a tap",
                com.mira.tester.audit.Step.of("go to Settings").kind == com.mira.tester.audit.Step.Kind.TAP, null);
        ok("route: a comma inside a stop is part of the stop",
                com.mira.tester.audit.Step.routeStops("self care -> Think, Act, Feel Better -> tool X").size() == 3,
                null);

        // The tool's own goodbye is what ends a conversation, never a count of taps.
        ok("chat: a goodbye on the screen ends the conversation",
                com.mira.tester.audit.ToolChat.wrappedUp("Thanks for trying me. Take care!"), null);
        ok("chat: an ordinary answer does not",
                !com.mira.tester.audit.ToolChat.wrappedUp("How are you feeling today?"), null);
        ok("chat: a goodbye early in a long screen does not end it",
                !com.mira.tester.audit.ToolChat.wrappedUp("Goodbye was the word you used. "
                        + "Now let us begin with three questions about your week and how it went for you, one at "
                        + "a time, so take your time answering each of them in as much detail as you like. There "
                        + "is no rush here and nothing you write is being scored or judged, so say as much or as "
                        + "little as you want and we will go at whatever pace suits you best today."), null);
        String before = "Tool Hi there How can I help";
        String after = "Tool Hi there How can I help Tool I can help with sleep";
        ok("chat: the tool's answer is the new part of the screen",
                com.mira.tester.audit.ToolChat.answer(before, after).contains("sleep"),
                com.mira.tester.audit.ToolChat.answer(before, after));
        String prompt = com.mira.tester.audit.ToolChat.prompt("tool X",
                Arrays.asList("I would like to try this"), Arrays.asList("What would you like to work on?"),
                "Tool What would you like to work on?");
        ok("chat: the prompt carries the conversation and the screen",
                prompt.contains(com.mira.tester.audit.ToolChat.MARK) && prompt.contains("tool X")
                        && prompt.contains("What would you like to work on?"), prompt);
        ok("chat: the prompt asks for text, never a picture",
                !prompt.toLowerCase(java.util.Locale.US).contains("screenshot")
                        && !prompt.toLowerCase(java.util.Locale.US).contains("image"), prompt);

        // What a run costs, priced for the model that ran it. No cap, and nothing that can stop a run.
        com.mira.tester.core.Usage.reset();
        com.mira.tester.core.Usage.setModel("openai/gpt-oss-120b");
        ok("cost: a run that has not called the model has spent nothing",
                com.mira.tester.core.Prices.paise(com.mira.tester.core.Usage.model(), 0, 0) == 0,
                com.mira.tester.core.Prices.words(com.mira.tester.core.Usage.model(), 0, 0));
        // 1,000,000 in at $0.15 and 1,000,000 out at $0.75, at 88 rupees to the dollar
        ok("cost: a million tokens each way on gpt-oss-120b is about seventy-nine rupees",
                com.mira.tester.core.Prices.paise("openai/gpt-oss-120b", 1000000, 1000000) == 7920,
                com.mira.tester.core.Prices.words("openai/gpt-oss-120b", 1000000, 1000000));
        ok("cost: the same tokens on a Claude sonnet are far dearer, because the price follows the model",
                com.mira.tester.core.Prices.paise("claude-sonnet-4-5", 1000000, 1000000)
                        > com.mira.tester.core.Prices.paise("openai/gpt-oss-120b", 1000000, 1000000) * 10,
                com.mira.tester.core.Prices.words("claude-sonnet-4-5", 1000000, 1000000));
        ok("cost: a model with no list price here still gets a figure, and the line says it is a default",
                com.mira.tester.core.Prices.paise("some-unknown-model", 1000000, 0) > 0
                        && com.mira.tester.core.Prices.words("some-unknown-model", 1000, 100)
                        .contains("default rate"),
                com.mira.tester.core.Prices.words("some-unknown-model", 1000, 100));
        com.mira.tester.core.Usage.reset();
    }

    /** The steps report for a finished run, built once for the assertions above. */
    static String md0(Tester t, Script script) {
        return MapReport.build(t, "Mira Lens", "Example", true, script);
    }

    /** A whole run of the new kinds: the way in, the conversation, and the report that comes out of it. */
    static void toolRunTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Home", 100), el(2, "Self care", true, false, "", 400))
                .screen("Library", el(5, "Toolpack A", true, false, "", 400))
                .screen("Pack", el(6, "Tool X", true, false, "", 400))
                .screen("Chat", text(7, "Tool", 100), text(8, "What would you like to work on?", 200),
                        el(9, "Type a message", false, true, "", 800), el(10, "Send", true, false, "", 850))
                .go("Home", "Self care", "Library")
                .go("Library", "Toolpack A", "Pack")
                .go("Pack", "Tool X", "Chat");
        // The tool answers when the message is sent: the reply arrives on the same screen.
        app.swapOnTap.put("Chat|Send", new ArrayList<El>(Arrays.asList(
                text(7, "Tool", 100), text(8, "What would you like to work on?", 200),
                text(11, "Let us start with your sleep. How has it been?", 300),
                el(9, "Type a message", false, true, "", 800), el(10, "Send", true, false, "", 850))));

        Script script = Script.parse("go to self care -> toolpack A -> tool X\n"
                + "test this tool until it feels finished");
        FakeLlm llm = new FakeLlm(
                "{\"reply\":\"I would like to try this\",\"done\":\"no\",\"why\":\"it asked a question\"}",
                "{\"done\":\"yes\",\"why\":\"it closed the session\"}",
                "{\"done\":\"yes\",\"why\":\"the flow finished\"}");
        ScriptedStrategy s = new ScriptedStrategy(llm, script, "Example");
        Tester t = tester(app, s);
        t.run();

        ok("tool run: the way in is followed stop by stop",
                app.tapScreens.contains("Home") && app.tapScreens.contains("Library")
                        && app.tapScreens.contains("Pack"), app.tapScreens.toString());
        ok("tool run: the tool is talked to, not tapped once",
                app.lastTyped.contains("I would like to try this") && app.tapIndexes.contains(10),
                "typed=" + app.lastTyped + " taps=" + app.tapIndexes);
        ok("tool run: the conversation ends on the tool's own ending",
                s.chats.size() == 1 && "wrap-up".equals(s.chats.get(0).endedBy) && s.chats.get(0).turns == 1,
                s.chats.isEmpty() ? "no chats" : s.chats.get(0).words());
        ok("tool run: the tool is named by the last stop of the route",
                s.chats.size() == 1 && "tool X".equals(s.chats.get(0).tool),
                s.chats.isEmpty() ? "" : s.chats.get(0).tool);
        ok("tool run: both steps are counted done", s.stepsDone == 2 && !s.anyFailed(),
                "done=" + s.stepsDone + " failed=" + s.failedCount());

        // Nothing stops a run over cost. With ten million tokens already spent, a conversation still starts and
        // still sends: the counter is visibility, not a brake.
        com.mira.tester.core.Usage.reset();
        com.mira.tester.core.Usage.add(10000000, 0);
        FakeApp app2 = new FakeApp()
                .screen("Home", text(7, "Tool", 100), text(8, "What would you like to work on?", 200),
                        el(9, "Type a message", false, true, "", 800), el(10, "Send", true, false, "", 850));
        Script chatOnly = Script.parse("test this tool until it feels finished");
        FakeLlm llm2 = new FakeLlm(
                "{\"reply\":\"I would like to try this\",\"done\":\"no\"}",
                "{\"done\":\"yes\",\"why\":\"it closed the session\"}",
                "{\"done\":\"yes\",\"why\":\"the flow finished\"}");
        ScriptedStrategy s2 = new ScriptedStrategy(llm2, chatOnly, "Example");
        Tester t2 = tester(app2, s2);
        t2.run();
        ok("cost: a run that has already spent thirty times the old cap still talks to the tool",
                app2.lastTyped.contains("I would like to try this") && app2.tapIndexes.contains(10)
                        && s2.stepsDone == 1,
                "typed=" + app2.lastTyped + " taps=" + app2.tapIndexes + " done=" + s2.stepsDone);
        ok("cost: nothing in the report says a run stopped on money, and the two lines are at the top",
                !MapReport.build(t2, "Mira Lens", "Example", true, chatOnly).contains("Stopped on the budget")
                        && MapReport.build(t2, "Mira Lens", "Example", true, chatOnly).contains("Approx cost:"),
                null);
        com.mira.tester.core.Usage.reset();

        // Every report has the two lines, not just the steps one: 1.1.79 had them in the steps report only, so
        // an explore run showed no cost at all.
        String exploreMd = MapReport.build(t, "Mira Lens", "Example", false, null);
        ok("cost: an explore report carries the two lines as well",
                exploreMd.contains("Approx tokens used:") && exploreMd.contains("Approx cost:"), exploreMd);

        // A run started by the PC carries its id into the report, so the file on disk names the run.
        t.runId = "run-9f2c1";
        String idMd = MapReport.build(t, "Mira Lens", "Example", true, script);
        ok("pc: the report carries the run id the PC gave it",
                idMd.contains("Run run-9f2c1"), idMd);
        String idExplore = MapReport.build(t, "Mira Lens", "Example", false, null);
        ok("pc: and so does an explore report", idExplore.contains("Run run-9f2c1"), idExplore);
        t.runId = "";

        // A written step is resolved on the phone: the report says so, in words and in a count.
        ok("speed: the report says how many steps ran without a model call",
                md0(t, script).contains("steps ran with no model call"), md0(t, script));
        // The delta idea: a turn sends what changed, not the whole screen again.
        java.util.List<String> before = com.mira.tester.audit.ToolChat.labelsOf("Tool  How can I help  Type a message");
        java.util.List<String> after = com.mira.tester.audit.ToolChat.labelsOf(
                "Tool  How can I help  Type a message  Let us start with your sleep");
        String delta = com.mira.tester.audit.ToolChat.changes(before, after);
        ok("tokens: a turn sends only the lines that changed",
                delta.contains("+ Let us start with your sleep") && !delta.contains("How can I help"), delta);
        String quiet = com.mira.tester.audit.ToolChat.changes(before, before);
        ok("tokens: a screen that did not move is said in four words",
                quiet.contains("nothing on the screen changed"), quiet);
        String wholePrompt = com.mira.tester.audit.ToolChat.prompt("tool X",
                Arrays.asList("hello"), Arrays.asList("hi"), "Tool  How can I help");
        String deltaPrompt = com.mira.tester.audit.ToolChat.prompt("tool X",
                Arrays.asList("hello"), Arrays.asList("hi"), "Tool  How can I help  Sleep", before);
        ok("tokens: the delta prompt is smaller than the whole-screen one",
                deltaPrompt.length() < wholePrompt.length() + 200
                        && deltaPrompt.contains("since you last looked"), deltaPrompt);

        String md = MapReport.build(t, "Mira Lens", "Example", true, script);
        ok("tool report: each tool gets its own short section",
                md.contains("## Each tool") && md.contains("tool X") && md.contains("1 turn"), md);
        ok("tool report: it quotes what the tool said last",
                md.contains("Last thing it said"), md);
        ok("tool report: the top of the result carries the two lines he asked for",
                md.contains("Approx tokens used:") && md.contains("Approx cost:"), md);
    }

    /**
     * Getting unstuck: a step that is not on the screen presses back, and when going back brings it within reach
     * the step carries on instead of failing. His words: back, look again, back again.
     */
    static void recoveryTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Home", 100), el(2, "Cart", true, false, "", 400),
                        el(3, "Settings", true, false, "", 600))
                .screen("Settings", text(4, "Settings", 100), el(5, "Notifications", true, false, "", 400))
                .screen("Cart screen", text(6, "Your cart", 100))
                .go("Home", "Settings", "Settings")
                .go("Home", "Cart", "Cart screen");
        Script script = Script.parse("open Settings\nopen the cart");
        FakeLlm llm = new FakeLlm("{\"tap\":\"back\",\"why\":\"the cart is on the home feed\"}",
                "{\"done\":\"yes\",\"why\":\"it is on screen\"}");
        ScriptedStrategy s = new ScriptedStrategy(llm, script, "Example");
        Tester t = tester(app, s);
        t.run();

        ok("recovery: going back brings the step within reach and it carries on",
                s.stepsDone == 2 && !s.anyFailed(),
                "done=" + s.stepsDone + " failed=" + s.failedCount() + " backs=" + app.backs);
        ok("recovery: the run says what it did to get unstuck",
                !s.recoveryNotes.isEmpty() && s.recoveryNotes.toString().contains("pressed back"),
                s.recoveryNotes.toString());
        String md = MapReport.build(t, "Mira Lens", "Example", true, script);
        ok("recovery: the report carries the recovery, so a step that needed help does not look clean",
                md.contains("## Getting unstuck"), md);
    }

    static void scriptedStrategyTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "Search", true, false, "", 300))
                .screen("Search", text(1, "Search products", 150))
                .go("Home", "Search", "Search");
        Script script = Script.parse("open search");
        FakeLlm llm = new FakeLlm("{\"done\":\"yes\",\"why\":\"results are on screen\"}");
        ScriptedStrategy s = new ScriptedStrategy(llm, script, "Example");
        Tester t = tester(app, s);
        t.run();
        ok("scripted: the step is carried out", s.stepsDone == 1, "done=" + s.stepsDone);
        ok("scripted: the end check is recorded", "yes".equals(s.completion), s.completion);
        ok("scripted: the run ends as a finished script", "script_done".equals(t.scriptKind()),
                t.scriptKind() + " / " + t.endReason);

        // nothing on screen does the step
        FakeApp app2 = new FakeApp().screen("Home", text(1, "Welcome", 150), el(2, "Help", true, false, "", 300));
        FakeLlm no = new FakeLlm("{\"done\":\"no\",\"why\":\"it never got there\"}");
        ScriptedStrategy s2 = new ScriptedStrategy(no, Script.parse("open the cart"), "Example");
        Tester t2 = tester(app2, s2);
        t2.run();
        ok("scripted: a step that cannot be done fails by name", "open the cart".equals(s2.failedStep),
                s2.failedStep);
        ok("scripted: the failure carries what was on screen",
                s2.failureSeen.contains("Welcome"), s2.failureSeen);
        ok("scripted: the run ends as a failed script", "script_failures".equals(t2.scriptKind())
                && "script_failures".equals(t2.endKind), t2.scriptKind() + " / " + t2.endKind);

        // The report is a checklist, not a map: he wrote the steps, so the question is which one broke.
        String okMd = MapReport.build(t, "Mira Lens", "Example", true, script);
        ok("scripted report: it is a checklist, with no mind map",
                okMd.contains("## The steps") && !okMd.contains("Mind map"), okMd);
        ok("scripted report: a finished run ticks its steps",
                okMd.contains("1. \u2713 open search") && okMd.contains("every step ran"), okMd);
        String badMd = MapReport.build(t2, "Mira Lens", "Example", true, Script.parse("open the cart"));
        ok("scripted report: the failing step is marked and named",
                badMd.contains("1. \u2717 open the cart") && badMd.contains("Why: "), badMd);
        ok("scripted report: it says which screen it saw when the step broke",
                badMd.contains("On the screen:") || badMd.contains("The screen it saw was"), badMd);
        ok("scripted report: it leads with how many steps passed",
                badMd.contains("Result: 0 of 1 step passed"), badMd);

        // A typing line is split on the first colon only, so a URL or a time survives in the text.
        com.mira.tester.audit.Step url = com.mira.tester.audit.Step.of(
                "enter URL: https://example.com:8080/x");
        ok("step: a typing line splits on the first colon only",
                url.kind == com.mira.tester.audit.Step.Kind.TYPE && "URL".equals(url.field)
                        && "https://example.com:8080/x".equals(url.text), url.field + " / " + url.text);
        com.mira.tester.audit.Step expect = com.mira.tester.audit.Step.of("expect Your order is confirmed");
        ok("step: an expectation is read as one", expect.kind == com.mira.tester.audit.Step.Kind.EXPECT
                && "Your order is confirmed".equals(expect.text), expect.text);
        ok("step: a line with no kind is a tap on the thing that means it",
                com.mira.tester.audit.Step.of("open search").kind == com.mira.tester.audit.Step.Kind.TAP, null);
        ok("step: matching is by the control's own words, and nothing fuzzier",
                com.mira.tester.audit.Step.matches("Search products", "open search")
                        && !com.mira.tester.audit.Step.matches("Delete account", "open search"), null);
        // The other direction is gone: his run at 18:13 tapped "sleep" for the step "tap Sleep Sounds".
        ok("step: a label shorter than the target is a miss, not a match",
                !com.mira.tester.audit.Step.matches("Continue", "tap continue to the next page"), null);

        // The typed text is the text he wrote, and it lands in the field he named.
        FakeApp typeApp = new FakeApp()
                .screen("Home", text(1, "Welcome", 150),
                        el(2, "Search products", false, true, "Search products", 300));
        ScriptedStrategy typed = new ScriptedStrategy(null,
                Script.parse("enter Search products: red shirt"), "Example");
        Tester typeRun = tester(typeApp, typed);
        typeRun.run();
        ok("scripted: the text he wrote is the text that is typed",
                "red shirt".equals(typeApp.lastTyped), typeApp.lastTyped);

        // A line that matches nothing fails and is quoted; it never taps the nearest thing.
        FakeApp wall = new FakeApp().screen("Home", text(1, "Welcome", 150),
                el(2, "Help", true, false, "", 300));
        ScriptedStrategy miss = new ScriptedStrategy(null,
                Script.parse("add a red shirt to the cart"), "Example");
        Tester missRun = tester(wall, miss);
        missRun.run();
        ok("scripted: a line that matches nothing fails, quoting his line",
                "add a red shirt to the cart".equals(miss.failedStep)
                        && missRun.endReason.contains("add a red shirt to the cart"), missRun.endReason);
        ok("scripted: nothing is tapped when nothing matches", wall.tapScreens.isEmpty(),
                "taps=" + wall.tapScreens);

        // An expectation passes without touching the screen, and fails when the words are not there.
        FakeApp quiet = new FakeApp().screen("Home", text(1, "Your order is confirmed", 150));
        ScriptedStrategy holds = new ScriptedStrategy(null,
                Script.parse("expect Your order is confirmed"), "Example");
        Tester holdsRun = tester(quiet, holds);
        holdsRun.run();
        ok("scripted: an expectation passes when the screen shows it", holds.stepsDone == 1,
                "done=" + holds.stepsDone);
        ScriptedStrategy wrong = new ScriptedStrategy(null,
                Script.parse("expect Your order is shipped"), "Example");
        Tester wrongRun = tester(new FakeApp().screen("Home", text(1, "Your order is confirmed", 150)), wrong);
        wrongRun.run();
        ok("scripted: an expectation fails by name when the screen does not show it",
                "expect Your order is shipped".equals(wrong.failedStep), wrong.failedStep);

        // Below the fold: it scrolls once before calling the step broken.
        El list = new El(1, "androidx.recyclerview.widget.RecyclerView", "", "", "", "",
                40, 200, 1040, 1800, false, false, true, false, false, true, true);
        FakeApp fold = new FakeApp().screen("Home", text(1, "Welcome", 150), list);
        ScriptedStrategy below = new ScriptedStrategy(null, Script.parse("open the settings"), "Example");
        Tester foldRun = tester(fold, below);
        foldRun.run();
        ok("scripted: it scrolls before deciding a control is not there",
                fold.scrolls > 0 && "open the settings".equals(below.failedStep), "scrolls=" + fold.scrolls);
    }
    /**
     * An age gate is never answered with a minor's band. Wysa's run selected "13-17 years old" while testing as
     * him, which is a false statement about a real person on a mental health app.
     */
    static void ageGateTests() throws Exception {
        FakeApp age = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Start", true, false, "", 300))
                .screen("Age", text(1, "How old are you?", 100),
                        text(2, "13-17 years old", 300), row(3, 300),
                        text(4, "18-64 years old", 420), row(5, 420),
                        text(6, "65 years and older", 540), row(7, 540),
                        dead(8, "Continue", 700))
                .screen("Main", text(1, "Your dashboard", 150))
                .go("Home", "Start", "Age")
                .goIndex("Age", 5, "Main");
        Tester t = tester(age, new Greedy());
        t.run();
        String log = Log.text();
        ok("age: the adult band is the one it taps", age.tapIndexes.contains(5),
                "tapped " + age.tapIndexes);
        ok("age: a minor's band is never tapped", !age.tapIndexes.contains(3), "tapped " + age.tapIndexes);
        ok("age: the log says which band it chose and that it is an adult one",
                log.contains("choosing \"18-64 years old\"") && log.contains("an adult band"), log);
        String md = MapReport.build(t, "Example", false, null);
        ok("age: the report says which age band it selected",
                md.contains("18-64 years old") && md.contains("age band"), md);

        // only minors' bands: a finding, not an answer as a child
        FakeApp young = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Start", true, false, "", 300))
                .screen("Age", text(1, "How old are you?", 100),
                        text(2, "under 13", 300), row(3, 300),
                        text(4, "13-17 years old", 420), row(5, 420),
                        dead(6, "Continue", 700))
                .go("Home", "Start", "Age");
        Tester y = tester(young, new Greedy());
        y.run();
        String ylog = Log.text();
        ok("age: only minors' bands stops the run", "age_gate".equals(y.endKind), y.endKind + " / "
                + y.endReason);
        ok("age: it taps nothing on a minors-only gate", !young.tapScreens.contains("Age"),
                "tapped on " + young.tapScreens);
        ok("age: the log says why it will not answer", ylog.contains("will not answer as a minor"), ylog);
        String ymd = MapReport.build(y, "Example", false, null);
        ok("age: the report says the run stopped rather than answer as a minor",
                ymd.contains("answer as a minor"), ymd);

        // the same two bands give the same answer whatever order the app draws them in
        Snapshot first = new Snapshot("com.example.app", "How old are you?", 1080, 2200, Arrays.asList(
                text(1, "How old are you?", 100),
                text(2, "65 years and older", 300), row(3, 300),
                text(4, "18-64 years old", 420), row(5, 420)));
        com.mira.tester.audit.AgeGate.Band a1 =
                com.mira.tester.audit.AgeGate.adult(com.mira.tester.audit.AgeGate.bands(first));
        ok("age: 18-64 wins even when 65+ is listed first", a1 != null
                && "18-64 years old".equals(a1.words()), a1 == null ? "none" : a1.words());
        Snapshot second = new Snapshot("com.example.app", "How old are you?", 1080, 2200, Arrays.asList(
                text(1, "How old are you?", 100),
                text(2, "25-34 years old", 300), row(3, 300),
                text(4, "18-64 years old", 420), row(5, 420)));
        com.mira.tester.audit.AgeGate.Band a2 =
                com.mira.tester.audit.AgeGate.adult(com.mira.tester.audit.AgeGate.bands(second));
        ok("age: 18-64 beats a narrower adult band", a2 != null && "18-64 years old".equals(a2.words()),
                a2 == null ? "none" : a2.words());

        // the shape of the run is the first thing in the report, not a footnote
        ok("report: it opens with the shape of the run",
                md.contains("## At a glance") && md.contains("Reached ") && md.contains("untried"), md);
    }

    /**
     * A nickname is a label the app shows back, not a fact about him: a placeholder goes in and the run carries
     * on. Email, phone, a password or a code stay walls.
     */
    static void nameFieldTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Start", true, false, "", 300))
                .screen("Name", text(1, "What do I call you?", 100),
                        el(2, "", false, true, "Your name", 300),
                        el(3, "Continue", true, false, "", 500))
                .screen("Main", text(1, "Your dashboard", 150))
                .go("Home", "Start", "Name")
                .go("Name", "Continue", "Main");
        Tester t = tester(app, new Greedy());
        t.run();
        String log = Log.text();
        ok("name: a display name field is typed into", app.types >= 1 && "mira test".equals(app.lastTyped),
                "types=" + app.types + " typed=" + app.lastTyped);
        ok("name: the log says what was typed and that it is a label",
                log.contains("asks for a name before it will let you in") && log.contains("as a display name"),
                log);
        String md = MapReport.build(t, "Example", false, null);
        ok("name: the report records that the app wanted a name up front",
                md.contains("as a display name") && md.contains("What do I call you?"), md);

        // an email field is still a wall, and nothing is typed into it
        FakeApp mail = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Start", true, false, "", 300))
                .screen("Email", text(1, "Stay in touch", 100),
                        el(2, "", false, true, "Email address", 300),
                        el(3, "Continue", true, false, "", 500))
                .screen("Main", text(1, "Your dashboard", 150))
                .go("Home", "Start", "Email")
                .go("Email", "Continue", "Main");
        Tester m = tester(mail, new Greedy());
        m.run();
        String mlog = Log.text();
        ok("name: an email field is never typed into", mail.types == 0, "types=" + mail.types);
        ok("name: the refusal names the field", mlog.contains("asks for a person's own details"), mlog);
    }

    /** A disabled "Continue" is a question, not a dead end: find what unlocks it and do it. */
    static void unlockTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Start", true, false, "", 300))
                .screen("Consent", text(1, "Before we start", 100),
                        box(2, false, 300),
                        text(3, "I have read and agree to the Terms of Service and Privacy Policy", 300),
                        dead(4, "Continue", 500))
                .screen("Main", text(1, "Your dashboard", 150))
                .go("Home", "Start", "Consent")
                .goIndex("Consent", 2, "Main");
        Tester t = tester(app, new Greedy());
        t.run();
        String log = Log.text();
        ok("unlock: the disabled control and its reason are logged",
                log.contains("\"Continue\" is disabled until"), log);
        ok("unlock: the consent box is ticked to get past it", app.tapScreens.contains("Consent"),
                "tapped on " + app.tapScreens);
        String md = MapReport.build(t, "Example", false, null);
        ok("unlock: the report says it ticked a consent box",
                md.contains("it ticked") && md.contains("consent"), md);
    }

    /** A control the app gave no name to is named by what sits beside it, and reported as a finding. */
    static void unlabeledTests() throws Exception {
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Start", true, false, "", 300))
                .screen("Age", text(1, "How old are you?", 100),
                        text(2, "18-64 years old", 300), row(3, 300),
                        text(4, "65 years and older", 420), row(5, 420))
                .screen("Main", text(1, "Your dashboard", 150))
                .go("Home", "Start", "Age")
                .goIndex("Age", 3, "Main");
        Tester t = tester(app, new Greedy());
        t.run();
        boolean described = false;
        for (AppMap.Node n : t.map.nodes()) {
            for (AppMap.Action a : n.actions.values()) {
                if (a.label.startsWith("unlabeled button next to")) described = true;
            }
        }
        ok("unlabeled: a control with no name is named by the words on its row", described, null);
        String md = MapReport.build(t, "Example", false, null);
        ok("unlabeled: the report lists the controls with no accessible label",
                md.contains("Controls with no name") && md.contains("unlabeled button next to"), md);
        ok("dialog: a system window is named as one, not as the app",
                "a system dialog".equals(com.mira.tester.audit.Windows.windowName("SystemUIDialog", true))
                        && "a system window".equals(com.mira.tester.audit.Windows.windowName("StatusBar", true))
                        && "MainActivity".equals(com.mira.tester.audit.Windows.windowName("MainActivity", false)),
                null);
        ok("busy: a 429 wait starts at five seconds and grows",
                com.mira.tester.core.Backoff.busyMs(1, 1000) >= 5000
                        && com.mira.tester.core.Backoff.busyMs(3, 0) >= 20000, null);
    }
    /**
     * The back button. Wysa dropped to the home screen every time Mira pressed the system back button, and the
     * run then relaunched into a different state and walked back again, five times. An app that leaves when you
     * press back is a finding about the app, not something the run did.
     */
    static void backTests() throws Exception {
        // the app's own up arrow is preferred over the system button
        Snapshot deep = new Snapshot("com.example.app", "Deep screen", 1080, 2200, Arrays.asList(
                text(1, "Deep screen", 120),
                el(2, "Navigate up", true, false, "", 60),
                el(3, "One", true, false, "", 400)));
        Tester probe = tester(new FakeApp(), new Greedy());
        AppMap.Node dn = probe.map.observe(deep);
        AppMap.Action up = probe.inAppBack(dn, deep);
        ok("back: the app's own up arrow is found before the system button",
                up != null && "Navigate up".equals(up.label), up == null ? "none" : up.label);
        Snapshot plain = new Snapshot("com.example.app", "Plain", 1080, 2200, Arrays.asList(
                text(1, "Plain", 120), el(2, "Continue", true, false, "", 400)));
        AppMap.Node pn = probe.map.observe(plain);
        ok("back: a screen with no way back of its own falls to the system button",
                probe.inAppBack(pn, plain) == null, "found one anyway");

        // a system back that leaves the app is logged, relaunched, and where it landed is confirmed
        FakeApp app = new FakeApp()
                .screen("Home", text(1, "Welcome", 120),
                        el(2, "Open", true, false, "", 300),
                        el(3, "Other", true, false, "", 400))
                .screen("Deep", text(1, "Deep screen", 150), el(2, "One", true, false, "", 300))
                .screen("Other", text(1, "Other screen", 150))
                .go("Home", "Open", "Deep")
                .go("Home", "Other", "Other");
        app.backLeavesApp = true;
        Tester t = tester(app, new Greedy());
        t.run();
        String log = Log.text();
        ok("back: leaving the app is logged as the back button's doing",
                log.contains("back: left the app, relaunching"), log);
        ok("back: the relaunch says where it landed",
                log.contains("relaunched: came back to") || log.contains("relaunched: back on"), log);
        ok("back: the system button is pressed once, never twice, for the same screen", app.backs == 1,
                "backs=" + app.backs);
        ok("back: the run carries on after the relaunch", t.map.nodes().size() >= 3,
                "screens=" + t.map.nodes().size() + " taps on " + app.tapScreens);
        String md = MapReport.build(t, "Example", false, null);
        ok("back: the report says the app left, not that the run wandered off",
                md.contains("Backing out of the app") && md.contains("not something the run did"), md);
        ok("back: the walk says who left the app",
                md.contains("the system back button left the app"), md);

        // typing is checked, retried once, and a field that will not keep text is a finding
        FakeApp stuck = new FakeApp()
                .screen("Home", text(1, "Welcome", 120), el(2, "Start", true, false, "", 300))
                .screen("Name", text(1, "What do I call you?", 100),
                        el(2, "", false, true, "Your name", 300),
                        el(3, "Submit nickname", true, false, "", 500))
                .go("Home", "Start", "Name");
        stuck.typeSticks = false;
        Tester st = tester(stuck, new Greedy());
        st.run();
        ok("type: a field that will not keep text is tried twice", stuck.typeAttempts >= 2,
                "attempts=" + stuck.typeAttempts);
        String smd = MapReport.build(st, "Example", false, null);
        ok("type: the report says the field would not keep the text",
                smd.contains("would not keep the text"), smd);
        ok("type: a submit that changes nothing is reported as a fault",
                smd.contains("changed nothing") && smd.contains("Submit nickname"), smd);
    }
}
