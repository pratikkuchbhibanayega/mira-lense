package com.mira.tester.app;

import android.content.Context;

import com.mira.tester.audit.Script;
import com.mira.tester.map.MapReport;
import com.mira.tester.map.ModelStrategy;
import com.mira.tester.map.ScriptedStrategy;
import com.mira.tester.map.Strategy;
import com.mira.tester.map.Tester;
import com.mira.tester.core.Engine;
import com.mira.tester.core.Llm;
import com.mira.tester.core.Log;
import com.mira.tester.core.RunConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** One run of the tester, shared by the bubble, the settings screen and the report screen. */
public final class MiraRun {
    public enum State {IDLE, RUNNING, DONE, ERROR}

    public static final MiraRun I = new MiraRun();

    /** Nothing has moved for this long: the watchdog stops the run with a readable reason. */
    private static final long IDLE_LIMIT_MS = 180000L;

    private final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();
    /** The last three things Mira did, so a stop can show what led to it instead of only a reason. */
    private final java.util.ArrayDeque<String> recent = new java.util.ArrayDeque<String>();

    private volatile State state = State.IDLE;
    private volatile String status = "Ready";
    private volatile String report = "";
    private volatile String lastError = "";
    private volatile String reportName = "";
    private volatile String logName = "";
    private volatile String targetPkg = "";
    private Engine engine;
    /** The app tester: a map of screens and transitions, not a conversation. */
    /** This run's own id, made when the run starts: the sheet log names it and never repeats it. */
    private String runId = "";
    /**
     * The run id the PC gave us with `am start --es mira_run_id`, if any.
     *
     * It is taken once, at the start of the run, and then cleared: a second run started by hand must get its own
     * id rather than inheriting the last one the PC asked for. When it is set, the run is a PC-started run, and
     * the report is also written to Downloads under that id so a watcher on the laptop can find it.
     */
    public static String forcedRunId = "";
    /** True when this run came in through the PC's intent, so its report is exported for the PC to pull. */
    private boolean pcStarted = false;

    private Tester auditor;
    private String mode = "chat";
    /** The folder this run's pictures go in, renamed to the report's name once there is one. */
    private java.io.File shotDir;
    private String appName = "";
    private Thread worker;
    private Thread watchdog;

    private final Engine.Listener listener = new Engine.Listener() {
        public void log(String kind, String text) {
            // the log viewer reads the shared Log buffer; the report carries the transcript
            record(kind, text);
        }

        public void status(String text) {
            status = text;
            fire();
        }

        public void report(String markdown) {
            report = markdown;
            fire();
        }
    };

    private MiraRun() {
    }

    public void addListener(Runnable r) { listeners.add(r); }

    public void removeListener(Runnable r) { listeners.remove(r); }

    private void fire() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (Exception ignored) {
            }
        }
    }

    /** Keeps the last three actions, from the engine's own log lines. */
    private void record(String kind, String text) {
        if (text == null) return;
        String t = text.replace("\n", " ").trim();
        if (t.length() == 0) return;
        String line;
        if ("usr".equals(kind)) line = "Mira typed: " + t;
        else if ("bot".equals(kind)) line = "The bot said: " + t;
        else if ("act".equals(kind) || "tap".equals(kind)) line = "Mira tapped: " + t;
        else if ("sys".equals(kind)) return;
        else line = t;
        if (line.length() > 140) line = line.substring(0, 139) + "\u2026";
        synchronized (recent) {
            recent.addLast(line);
            while (recent.size() > 3) recent.removeFirst();
        }
    }

    /** The last three actions, oldest first. Empty when the run never got going. */
    public List<String> recentActions() {
        synchronized (recent) {
            return new ArrayList<String>(recent);
        }
    }

    /** Why the run stopped or paused, in full. Never cut: this is the line a person acts on. */
    public String stopReason() {
        Engine e = engine;
        if (e != null && e.endReason != null && e.endReason.trim().length() > 0) return e.endReason.trim();
        Tester a = auditor;
        if (a != null) {
            if (a.helpNeeded && a.helpReason != null && a.helpReason.trim().length() > 0) {
                return a.helpReason.trim();
            }
            if (a.endReason != null && a.endReason.trim().length() > 0) return a.endReason.trim();
        }
        if (lastError != null && lastError.trim().length() > 0) return lastError.trim();
        return "";
    }

    /** One word for the top of the panel: what this run is doing right now. */
    public String stopTitle() {
        if (paused() || (auditor != null && auditor.helpNeeded)) return "Paused";
        if (state == State.ERROR) return "Stopped";
        if (state == State.DONE) {
            Engine e = engine;
            String kind = e != null ? e.endKind : (auditor != null ? auditor.endKind : "");
            if ("giveup".equals(kind) || "manual".equals(kind) || "error".equals(kind)
                    || "wall".equals(kind) || "left_app".equals(kind)) return "Stopped";
            return "Done";
        }
        return "";
    }

    /** True when a paused scripted run has a step that can be skipped. */
    public boolean canSkip() {
        Tester a = auditor;
        return a != null && a.canSkip();
    }

    /** Skips the step Mira is stuck on and carries on. */
    public void skipStep() {
        Tester a = auditor;
        if (a != null && a.skipStep()) {
            status = "Continuing...";
            fire();
        }
    }

    public State state() { return state; }

    /** chat, explore or script. */
    public String mode() { return mode; }

    public String appName() { return appName; }

    /** True when the finished run has a map to carry on with. */
    public boolean canContinue() {
        Tester a = auditor;
        return a != null && a.canContinue();
    }

    /** True while an audit run is paused. */
    public boolean paused() { return auditor != null && auditor.pauseFlag; }

    public void pause() {
        if (auditor != null) {
            auditor.pauseFlag = true;
            status = "Paused";
            fire();
        }
    }

    public void unpause() {
        if (auditor != null) {
            auditor.pauseFlag = false;
            status = "Continuing...";
            fire();
        }
    }

    /** While running this is the live phase, e.g. "Turn 9 of 12 · waiting for the bot (34s)". */
    public String status() {
        Engine e = engine;
        if (state == State.RUNNING && e != null) return e.phaseLabel();
        Tester a = auditor;
        if (state == State.RUNNING && a != null) {
            return (a.pauseFlag ? "Paused \u00b7 " : "") + a.phase();
        }
        return status;
    }

    public String report() { return report; }

    public String reportName() { return reportName; }

    public String logName() { return logName; }

    public String lastError() { return lastError; }

    public String targetPackage() { return targetPkg; }

    public boolean busy() { return state == State.RUNNING; }

    public boolean hasRun() { return engine != null; }

    public float progress() {
        Tester a = auditor;
        if (a != null && !"chat".equals(mode)) return a.progress();
        Engine e = engine;
        return e == null ? 0f : e.progress();
    }

    public String turnLabel() {
        Tester a = auditor;
        if (a != null && !"chat".equals(mode)) return String.valueOf(Math.max(0, a.transitions));
        Engine e = engine;
        if (e == null || e.turn() <= 0) return "M";
        return e.turn() + "/" + e.maxTurns();
    }

    public void stop() {
        // The safest action in the app: set the flags, say so, and let the run unwind. Nothing here may throw.
        try {
            if (engine != null) engine.stopFlag = true;
            if (auditor != null) {
                auditor.stopFlag = true;
                auditor.pauseFlag = false;
            }
            status = "Stopping...";
        } catch (Throwable ignored) {
        }
        try {
            fire();
        } catch (Throwable ignored) {
        }
    }

    public void reset() {
        if (busy()) return;
        state = State.IDLE;
        status = "Ready";
        report = "";
        lastError = "";
        reportName = "";
        logName = "";
        engine = null;
        auditor = null;
        mode = "chat";
        fire();
    }

    /** Starts a fresh run, or continues the previous one when isContinue is true. */
    public synchronized void start(final Context ctx, boolean isContinue) {
        if (busy()) return;
        // One id per run, made here, on the one path every run takes, so the sheet log always has it and can
        // never write the same column twice for one run. A continued run keeps the id it started with.
        if (!isContinue || runId.length() == 0) {
            pcStarted = forcedRunId != null && forcedRunId.trim().length() > 0;
            runId = pcStarted ? forcedRunId.trim()
                    : com.mira.tester.map.RunIds.newId(System.currentTimeMillis());
            forcedRunId = "";
        }
        MiraService svc = MiraService.get();
        if (svc == null) {
            fail("Mira's accessibility service is off. Turn it on in Settings > Accessibility > Mira.",
                    "Accessibility off");
            return;
        }
        RunConfig modeCfg = Store.config(ctx);
        mode = Flavor.modeFor(Flavor.isLens(ctx),
                modeCfg.mode == null || modeCfg.mode.length() == 0 ? Flavor.defaultMode(ctx) : modeCfg.mode);
        if (!"chat".equals(mode)) {
            startAudit(ctx, isContinue, modeCfg);
            return;
        }
        boolean cont = isContinue && engine != null;
        if (!cont) {
            String fg = svc.foregroundPackage();
            if (fg == null || fg.equals(ctx.getPackageName())) {
                fail("Open your chatbot app first, then tap Start. Mira tests whichever app is in front.",
                        "No app in front");
                return;
            }
            svc.setTargetPackage(fg);
            String top = svc.topWindowPackage();
            if (top != null && top.length() > 0 && !top.equals(fg)) {
                Log.add("target: \"" + top + "\" is in front (a keyboard or system window), so Mira tests \""
                        + fg + "\" underneath it");
            }
            targetPkg = fg;
            RunConfig cfg = Store.config(ctx);
            // A fresh run gets a fresh budget for waiting on the provider: a run that gave up on a busy model
            // must not poison the next one.
            HttpLlm.resetBudget();
            Llm llm = new HttpLlm(Store.providerId(ctx), Store.base(ctx), Store.key(ctx), Store.model(ctx));
            engine = new Engine(cfg, new AndroidChatUi(), llm, listener);
            engine.net = new AndroidNet(ctx);
            // The log is never cleared: a person reading it after a stop must still see what happened before.
            Log.add("=== new run ===");
            Log.add("target app: " + fg);
            Log.add("model: " + Store.model(ctx) + " · max turns " + cfg.maxTurns + " · settle "
                    + cfg.settleSeconds + "s");
        } else {
            svc.setTargetPackage(targetPkg);
            Log.add("=== continue ===");
        }
        if (!cont) synchronized (recent) { recent.clear(); }
        state = State.RUNNING;
        status = cont ? "Continuing..." : "Starting...";
        lastError = "";
        fire();

        final boolean runCont = cont;
        final Engine runEngine = engine;
        worker = new Thread(new Runnable() {
            public void run() {
                try {
                    runEngine.run(runCont);
                    state = State.DONE;
                    String why = runEngine.endReason;
                    // A run the app had to give up on says so. Only a conversation that actually ended is "Done".
                    boolean gaveUp = "giveup".equals(runEngine.endKind) || "manual".equals(runEngine.endKind);
                    String lead = gaveUp ? "Stopped" : "Done";
                    status = why == null || why.length() == 0 ? lead + ". Tap Get report."
                            : lead + " · " + (why.length() > 80 ? why.substring(0, 80) + "..." : why);
                    String name = Store.saveReport(ctx, runEngine.reportMd, runCont ? reportName : null);
                    if (name != null) reportName = name;
                    report = runEngine.reportMd;
                    Notify.reportReady(ctx);
                } catch (Throwable e) {
                    CrashLog.write(ctx, e);
                    state = State.ERROR;
                    lastError = e.getMessage() == null ? e.toString() : e.getMessage();
                    status = "Stopped: " + lastError;
                    Log.add("run failed: " + lastError);
                    if (runEngine.reportMd != null && runEngine.reportMd.length() > 0) {
                        report = runEngine.reportMd;
                        String name = Store.saveReport(ctx, runEngine.reportMd, runCont ? reportName : null);
                        if (name != null) reportName = name;
                    }
                } finally {
                    Log.add("run finished: " + state + " · end kind "
                            + (runEngine.endKind.length() > 0 ? runEngine.endKind : "none") + " · "
                            + (runEngine.endReason.length() > 0 ? runEngine.endReason : "no reason recorded"));
                    logName = Store.saveLog(ctx, Log.text());
                    fire();
                }
            }
        }, "mira-run");
        worker.start();

        watchdog = new Thread(new Runnable() {
            public void run() {
                while (state == State.RUNNING && engine == runEngine) {
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException e) {
                        return;
                    }
                    if (engine.idleMs() > IDLE_LIMIT_MS) {
                        engine.watchdog("nothing moved for " + (engine.idleMs() / 1000) + " s while "
                                + engine.phase());
                    }
                }
            }
        }, "mira-watchdog");
        watchdog.start();
    }

    /**
     * Explore and scripted runs. Same panel, same report screen, different loop underneath: a general app has
     * no composer to wait on, so the audit loop works from the screen's structure instead.
     */
    /** The version and code of this build, so every log says which one produced it. */
    static String version(Context ctx) {
        return MainActivity.version(ctx);
    }

    private synchronized void startAudit(final Context ctx, boolean isContinue, RunConfig cfg) {
        MiraService svc = MiraService.get();
        if (svc == null) return;
        if ("cases".equals(mode) && !isContinue) {
            startCases(ctx, svc, cfg);
            return;
        }
        // A script with no steps is not a run. Before this, an empty script started anyway, read one screen and
        // ended with a sentence that sounded like a finding about the app.
        if ("script".equals(mode)) {
            Script script = Store.scriptForRun(ctx);
            if (script.empty()) {
                fail("No steps loaded - write your steps on the Mira screen, or import a sheet and switch to "
                        + "Run cases. Nothing was started.", "No steps loaded");
                return;
            }
        }
        final boolean cont = isContinue && auditor != null;
        if (!cont) {
            String fg = svc.foregroundPackage();
            if (fg == null || fg.equals(ctx.getPackageName())) {
                fail("Open the app you want tested first, then tap Start. Mira tests whichever app is in front.",
                        "No app in front");
                return;
            }
            if (com.mira.tester.audit.Windows.isSystem(fg)) {
                fail("The window in front is a system window (" + fg + "), not an app. Open the app you want "
                        + "tested and tap Start again.", "System window in front");
                return;
            }
            targetPkg = fg;
            svc.setTargetPackage(fg);
            appName = appLabel(ctx, fg);
            AndroidAppUi aui = new AndroidAppUi();
            aui.setPackage(fg);
            // A fresh run gets a fresh budget for waiting on the provider: a run that gave up on a busy model
            // must not poison the next one.
            HttpLlm.resetBudget();
            Llm llm = new HttpLlm(Store.providerId(ctx), Store.base(ctx), Store.key(ctx), Store.model(ctx));
            Strategy strategy = "script".equals(mode)
                    ? new ScriptedStrategy(llm, Store.scriptForRun(ctx), appName)
                    : new ModelStrategy(llm, appName);
            if (strategy instanceof ScriptedStrategy) {
                // The picture reader is the fallback for screens the tree does not describe. It is only asked
                // when nothing in the tree matches a step.
                ((ScriptedStrategy) strategy).setEye(aui.eye());
            }
            auditor = new Tester(aui, strategy, fg, new Tester.Listener() {
                public void status(String text) {
                    status = text;
                    fire();
                }

                public void log(String kind, String text) {
                    // the log viewer reads the shared Log buffer
                }
            });
            final java.io.File runShots = Shots.newRunDir(ctx);
            final int[] shotNo = {0};
            // The same reader, for the words a screen shows that the tree does not carry: the per-screen
            // findings use it, so a label only the picture can see is still reported.
            auditor.eye = aui.eye();
            auditor.shotter = new Tester.Shotter() {
                public String shot(String label, boolean failed) {
                    android.graphics.Bitmap bmp = aui.screenshot();
                    if (bmp == null) return null;
                    return Shots.save(ctx, bmp, runShots, shotNo[0]++, failed, label);
                }
            };
            shotDir = runShots;
            auditor.llm = llm;
            auditor.appName = appName;
            auditor.budgetMs = Math.max(1, cfg.exploreMinutes) * 60000L;
            auditor.maxTransitions = Math.max(5, cfg.exploreActions);
            Log.add("=== new run ===");
            Log.add("mira " + version(ctx) + " \u00b7 mode: " + mode + " \u00b7 app " + appName + " (" + fg
                    + ") \u00b7 window " + cfg.exploreMinutes + " min \u00b7 model " + Store.model(ctx)
                    );
            if ("script".equals(mode)) {
                String steps = Store.scriptOrSheet(ctx);
                Log.add("script: " + (Store.stepsFromSheet(ctx) ? "from the imported sheet, " : "")
                        + com.mira.tester.audit.Steps.of(Store.scriptForRun(ctx)).words() + ": "
                        + (steps == null ? "" : steps.replace("\n", " \u2192 ")));
            }
        } else {
            if (!auditor.canContinue()) {
                // Nothing was seen, so there is nothing to adopt: saying so beats three more identical reads.
                state = State.DONE;
                lastError = "Nothing to continue: this run never saw a screen. Open the app you want tested, "
                        + "then tap New test.";
                status = lastError;
                fire();
                return;
            }
            svc.setTargetPackage(targetPkg);
            auditor.extend(Math.max(1, cfg.exploreMinutes) * 60000L);
            auditor.pauseFlag = false;
            auditor.resumePlanner();
            Log.add("=== continue: another " + cfg.exploreMinutes + " minutes ===");
        }
        if (!cont) synchronized (recent) { recent.clear(); }
        state = State.RUNNING;
        status = cont ? "Continuing..." : "Starting...";
        lastError = "";
        fire();

        final Tester run = auditor;
        final boolean fresh = !cont;
        worker = new Thread(new Runnable() {
            public void run() {
                try {
                    run.run(fresh);
                    state = State.DONE;
                    String why = run.endReason;
                    String lead = "error".equals(run.endKind) || "left_app".equals(run.endKind)
                            || "wall".equals(run.endKind) || "nothing_run".equals(run.endKind)
                            || "script_unreadable".equals(run.endKind)
                            ? "Stopped" : "Done";
                    // A scripted run that got through some steps and not others is neither a stop nor a clean
                    // finish: it finished, with failures, and the count leads.
                    if ("script_failures".equals(run.endKind)) lead = "Finished";
                    status = why == null || why.length() == 0 ? lead + ". Tap Get report."
                            : lead + " \u00b7 " + why;
                    Script script = "script".equals(mode) ? Store.scriptForRun(ctx) : null;
                    java.util.List<com.mira.tester.audit.Cases.Band> bands = Store.stepsFromSheet(ctx)
                            ? com.mira.tester.audit.Cases.bands(Store.casesCsv(ctx)) : null;
                    run.runId = runId;
                    String md = MapReport.build(run, appName, "script".equals(mode), script, bands);
                    // A PC-started run is named by the id the PC gave it, so the file itself says which run it
                    // is and a watcher needs no guessing. A run started by hand keeps the timestamped name.
                    String wanted = cont ? reportName
                            : pcStarted && runId.length() > 0 ? "mira-report-" + runId + ".md" : null;
                    String name = Store.saveReport(ctx, md, wanted);
                    if (name != null) reportName = name;
                    if (pcStarted && name != null) {
                        // The report folder is app-private, and a PC pulling over the device bridge cannot read
                        // it. Downloads is readable, so the PC-started run puts a copy there under the run id.
                        String where = Store.exportToDownloads(ctx, name, md);
                        Log.add(where == null
                                ? "pc: the report could not be copied to Downloads, so only the app's own copy "
                                + "exists"
                                : "pc: the report is at " + where + " for the PC to pull");
                    }
                    Shots.adopt(ctx, shotDir, name);
                    if ("script".equals(mode) && Store.stepsFromSheet(ctx)) {
                        sheetLog(run, script, ctx);
                    }
                    report = md;
                    Notify.reportReady(ctx);
                } catch (Throwable e) {
                    // A run that throws is a stopped run, not a crashed app: keep the trace, save what ran.
                    CrashLog.write(ctx, e);
                    state = State.ERROR;
                    lastError = e.getMessage() == null ? e.toString() : e.getMessage();
                    status = "Stopped: " + lastError;
                    Log.add("run failed: " + lastError);
                } finally {
                    Log.add("run finished: " + state + " \u00b7 end kind " + run.endKind + " \u00b7 "
                            + run.endReason);
                    logName = Store.saveLog(ctx, Log.text());
                    fire();
                }
            }
        }, "mira-map");
        worker.start();
    }

    /**
     * Writes a sheet run back into his spreadsheet, once.
     *
     * The app only posts: his Apps Script does the writing and the colouring. A missing URL, a dead script or a
     * slow answer is one line in the log and nothing else - the report and the PDF are already saved by the time
     * this runs, and a run that tested his app is worth keeping even when the spreadsheet is unreachable.
     */
    private void sheetLog(Tester run, Script script, Context ctx) {
        try {
            String url = Store.sheetLogUrl(ctx);
            if (url == null || url.trim().length() == 0) {
                Log.add("sheet log: not sent - no sheet log URL is set");
                return;
            }
            String thisRun = runId;
            if (thisRun == null || thisRun.length() == 0) {
                // It cannot happen now that the id is made when the run starts, and it still must not stop a
                // write-back: a missing id is made here rather than turning the post into a refusal.
                thisRun = com.mira.tester.map.RunIds.newId(System.currentTimeMillis());
                runId = thisRun;
            }
            if (com.mira.tester.map.SheetLog.alreadyWritten(Store.lastSheetRunId(ctx), thisRun)) {
                Log.add("sheet log: already written for this run, so it is not posted again");
                return;
            }
            String csv = Store.casesCsv(ctx);
            java.util.List<Integer> rows = com.mira.tester.audit.Cases.sheetRows(csv);
            java.util.Set<Integer> failedLines = new java.util.HashSet<Integer>();
            for (com.mira.tester.map.ScriptedStrategy.Failure f : run.scriptFailures()) failedLines.add(f.line);
            java.util.List<com.mira.tester.map.SheetLog.Entry> results = com.mira.tester.map.SheetLog.states(
                    rows, run.scriptLinesDone(), failedLines, script == null ? 0 : script.size());
            if (results.isEmpty()) {
                Log.add("sheet log: not sent - no sheet rows to write");
                return;
            }
            int pass = 0, fail = 0, skip = 0;
            for (com.mira.tester.map.SheetLog.Entry e : results) {
                if ("pass".equals(e.state)) pass++;
                else if ("fail".equals(e.state)) fail++;
                else skip++;
            }
            com.mira.tester.audit.Steps totals = com.mira.tester.audit.Steps.of(script);
            // What the run cost goes in the same header line as what it did: a step count with no price
            // beside it is the number he could not check. The split is in the report; the column has one line.
            String summary = totals.actions + (totals.actions == 1 ? " step" : " steps")
                    + " \u00b7 " + totals.checks + (totals.checks == 1 ? " check" : " checks")
                    + " \u00b7 " + fail + " failed" + (skip == 0 ? "" : " \u00b7 " + skip + " not reached")
                    ;
            String label = new java.text.SimpleDateFormat("d MMM yyyy, h:mm a", java.util.Locale.US)
                    .format(new java.util.Date());
            String line = com.mira.tester.map.SheetLog.send(url, Store.sheetLogToken(ctx), thisRun, "Merged run",
                    label, summary, results, SheetPost.POSTER, 20000);
            Log.add(line);
            if (line.startsWith("sheet log: wrote column")) Store.saveLastSheetRunId(ctx, thisRun);
        } catch (Throwable e) {
            Log.add("sheet log: not sent - " + (e.getMessage() == null ? e.toString() : e.getMessage()));
        }
    }

    /**
     * Runs the imported sheet: every case in order, each from the app's own root screen, and one report that
     * marks each case pass or fail.
     */
    private synchronized void startCases(final Context ctx, MiraService svc, RunConfig cfg) {
        final java.util.List<com.mira.tester.audit.Cases.Case> cases =
                com.mira.tester.audit.Cases.parse(Store.casesCsv(ctx));
        if (cases.isEmpty()) {
            fail("No steps loaded - import a test-case sheet first: use Choose CSV or paste a link on the "
                    + "Mira screen, then switch to Run cases. Nothing was started.", "No sheet imported");
            return;
        }
        String fg = svc.foregroundPackage();
        if (fg == null || fg.equals(ctx.getPackageName()) || com.mira.tester.audit.Windows.isSystem(fg)) {
            fail("Open the app you want tested first, then tap Start. Mira tests whichever app is in front.",
                    "No app in front");
            return;
        }
        targetPkg = fg;
        svc.setTargetPackage(fg);
        appName = appLabel(ctx, fg);
        final AndroidAppUi aui = new AndroidAppUi();
        aui.setPackage(fg);
        final String runApp = appName;
        final java.io.File shotDir = Shots.newRunDir(ctx);
        final int[] shotIndex = {0};
        final Tester.Shotter shotter = new Tester.Shotter() {
            public String shot(String label, boolean failed) {
                android.graphics.Bitmap bmp = aui.screenshot();
                if (bmp == null) return null;
                return Shots.save(ctx, bmp, shotDir, shotIndex[0]++, failed, label);
            }
        };
        final long perCaseMs = Math.max(1, cfg.exploreMinutes) * 60000L;
        final int perCaseActions = Math.max(5, cfg.exploreActions);
        Log.add("=== new run ===");
        Log.add("mira " + version(ctx) + " \u00b7 mode: cases \u00b7 app " + runApp + " (" + fg + ") \u00b7 "
                + cases.size() + " cases \u00b7 model " + Store.model(ctx));
        state = State.RUNNING;
        status = "Running " + cases.size() + (cases.size() == 1 ? " case" : " cases") + "...";
        lastError = "";
        fire();
        worker = new Thread(new Runnable() {
            public void run() {
                try {
                    java.util.List<com.mira.tester.map.CaseRunner.Result> results =
                            com.mira.tester.map.CaseRunner.run(cases, aui, targetPkg, runApp,
                                    new Tester.Listener() {
                                        public void status(String text) {
                                            status = text;
                                            fire();
                                        }

                                        public void log(String kind, String text) {
                                        }
                                    }, perCaseMs, perCaseActions, shotter);
                    int passed = 0;
                    for (com.mira.tester.map.CaseRunner.Result r : results) if (r.passed) passed++;
                    String md = com.mira.tester.map.CaseRunner.report(results,
                            Flavor.isLens(ctx) ? "Mira Lens" : "Mira", runApp,
                            Store.casesSource(ctx));
                    String name = Store.saveReport(ctx, md, null);
                    if (name != null) reportName = name;
                    // The pictures taken during the run belong to the report that came out of it.
                    Shots.adopt(ctx, shotDir, name);
                    // The same rows with a Result column, so the answers can go straight back into the sheet.
                    String csvName = Store.saveResults(ctx, name,
                            com.mira.tester.map.CaseRunner.resultsCsv(results, cases));
                    if (csvName != null) {
                        md = md + "\nThe same rows with a Result column are in " + csvName
                                + ", next to this report, ready to paste back into the sheet.\n";
                        Store.saveReport(ctx, md, name);
                        Log.add("cases: results csv written as " + csvName);
                    }
                    report = md;
                    state = State.DONE;
                    status = passed + " of " + results.size()
                            + (results.size() == 1 ? " case passed" : " cases passed");
                    Notify.reportReady(ctx);
                } catch (Throwable e) {
                    CrashLog.write(ctx, e);
                    state = State.ERROR;
                    lastError = e.getMessage() == null ? e.toString() : e.getMessage();
                    status = "Stopped: " + lastError;
                    Log.add("cases failed: " + lastError);
                } finally {
                    logName = Store.saveLog(ctx, Log.text());
                    fire();
                }
            }
        }, "mira-cases");
        worker.start();
    }

    private static String appLabel(Context ctx, String pkg) {
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            android.content.pm.ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            String label = pm.getApplicationLabel(ai).toString();
            return label == null || label.length() == 0 ? pkg : label;
        } catch (Exception e) {
            return pkg;
        }
    }

    private void fail(String error, String shortStatus) {
        state = State.ERROR;
        lastError = error;
        status = shortStatus;
        Log.add("cannot start: " + error);
        fire();
    }
}
