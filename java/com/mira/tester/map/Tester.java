package com.mira.tester.map;

import com.mira.tester.audit.AgeGate;
import com.mira.tester.audit.AppUi;
import com.mira.tester.audit.El;
import com.mira.tester.audit.Labels;
import com.mira.tester.audit.Unlock;
import com.mira.tester.audit.Judge;
import com.mira.tester.audit.Look;
import com.mira.tester.audit.Pixels;
import com.mira.tester.audit.Snapshot;
import com.mira.tester.audit.SystemDialog;
import com.mira.tester.audit.LoginGate;
import com.mira.tester.audit.Understand;
import com.mira.tester.core.Backoff;
import com.mira.tester.core.ChangeWatch;
import com.mira.tester.core.Llm;
import com.mira.tester.core.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The app tester's driver. The unit of work is a transition, not a turn:
 *
 *   read the screen, record it in the map, choose an action, record what the screen became, judge that edge.
 *
 * There is no conversation anywhere in here. The state is the map. A screen with nothing new is not a reason to
 * stop: it is a reason to walk back to the nearest screen in the map that still has something untried. The run
 * ends when nothing untried is reachable, or when the clock says so.
 */
public final class Tester {

    /** Controls that lead to money, an account, a commitment or something published to other people. */
    private static final Pattern WALL = Pattern.compile("(?i)(^|\\W)(pay|payment|buy|purchase|checkout|"
            + "place order|order now|subscribe|subscription|upgrade|premium|pro trial|free trial|add card|"
            + "card details|billing|sign ?up|sign ?in|log ?in|login|create account|register|"
            + "continue with google|continue with facebook|continue with apple|allow|permission|delete|remove|"
            + "unsubscribe|post|publish|share|send|call|dial|invite|block|report|log ?out|sign ?out)(\\W|$)");

    /**
     * Fields that ask for something true about the person. These are the only fields Mira will not type into:
     * the probe is harmless, but a real app would take it as a number, a code or a date of birth, and that is
     * the user's own information. The test is whether the app learns something true, not whether the field has
     * a friendly name.
     */
    private static final Pattern IDENTITY_FIELD = Pattern.compile("(?i)(e-?mail|phone|mobile|contact number|"
            + "user ?name|address|city|state|pin ?code|zip|postal|password|passcode|one[- ]?time|otp|"
            + "verification code|\\bcode\\b|cvv|card|expiry|expires|ifsc|account number|aadhaar|aadhar|"
            + "\\bpan\\b|ssn|date of birth|dob|birth|\\bage\\b|gender|salary|upi|iban|routing|tax|gst|passport|"
            + "licen[cs]e number)");

    /**
     * Fields that only want a label the app shows back: a nickname, a display name, "what do I call you". A
     * nickname is not a fact about him, so a placeholder gets past it and the run carries on. It is logged and
     * reported, because an app that wants a name before it will let you in is worth knowing about.
     */
    private static final Pattern LABEL_FIELD = Pattern.compile("(?i)(nick ?name|display name|preferred name|"
            + "what do i call you|call you|your name|first name|full name|persona|chat name|screen name|"
            + "profile name|buddy name|name\\b)");

    /** Actions that may not come back: taking one mid-run ends the run, so they go last. */
    private static final Pattern ONE_WAY = Pattern.compile("(?i)(^|\\W)(log ?out|sign ?out|logout|signout|"
            + "delete account|delete my account|clear (all )?(data|history|chat)|reset|start over|"
            + "uninstall|exit|quit|close app|deactivate|disable account)(\\W|$)");

    /**
     * Screens that are legal text: terms, privacy, cookies, licences, agreements. A person testing the app's
     * experience learns nothing there, so Mira records the screen, backs out and carries on.
     */
    private static final Pattern LEGAL = Pattern.compile("(?i)(terms( of (service|use))?|conditions|"
            + "privacy|policy|cookies?|eula|licen[cs]e|licences|legal|agreement|disclaimer|imprint)");

    /** Ways past a gate that do not commit to anything: the escape hatches apps offer and people use. */
    private static final Pattern ESCAPE = Pattern.compile("(?i)(^|\\W)(skip|not now|maybe later|later|"
            + "no thanks|no, thanks|continue without|without code|without a code|close|dismiss|not right now|"
            + "remind me later|maybe next time)(\\W|$)|^(x|\\u00d7)$");

    /** A control inside the app that goes back a screen: an up arrow, a back control. */
    private static final Pattern UP_WORDS = Pattern.compile("(?i)^(navigate up|up|back|go back|back arrow|"
            + "arrow back|previous|previous screen|return)$|^[\\u2190\\u2039\\u276e\\u276c\\u21e6\\u25c0\\u00ab<]$");

    /** A control inside the app that closes what is on screen. */
    private static final Pattern CLOSE_WORDS = Pattern.compile("(?i)^(close|dismiss|x|\\u00d7|\\u2715|\\u2716)$");

    /** A control that carries a form forward, so a tap that does nothing on it is worth reporting. */
    private static final Pattern SUBMIT = Pattern.compile("(?i)^(submit|save|confirm|create|join|start|continue|"
            + "next|done|finish|apply)(\\s+\\w+){0,2}$");

    /** A probe that cannot be mistaken for a person's real information. */
    public static final String PROBE = "mira test";

    public interface Listener {
        void status(String text);

        void log(String kind, String text);
    }

    private final AppUi ui;
    private final Strategy strategy;
    private final Listener listener;
    private final String targetPkg;
    /** The model Mira thinks with. Both passes use it: understanding a screen, then choosing an action. */
    public Llm llm;
    /** The app's name, for the prompts. */
    public String appName = "";

    /** What the app asked the phone for, in the order it asked: reported as findings, never granted. */
    public final java.util.List<String> dialogs = new java.util.ArrayList<String>();

    public final AppMap map = new AppMap();
    public long budgetMs = 10 * 60 * 1000L;
    public int maxTransitions = 80;
    public long settleMs = 5000;
    /** How long the screen must be still before Mira reads it: no change for this long. */
    public long quietMs = 600;
    /** Never read sooner than this after an action, even if the screen looks still. */
    public long settleFloorMs = 400;
    /** Never wait longer than this for a screen to stop moving. */
    public long settleCapMs = 3000;
    /** Never issue two actions closer together than this. */
    public long minActionGapMs = 1000;
    private long lastActionAt = 0;
    /** How long a screen is given to draw before it is called unreadable: a slow screen is not an empty one. */
    public long emptyWaitMs = 10000;
    /** How often the tree is read again while waiting for a screen to draw. */
    public long drawPollMs = 200;
    /**
     * How long the screen is given to actually change after a tap, before the tap is called a no-op.
     *
     * A tap can land and the window sit perfectly still while the work happens off screen; the next screen
     * arrives a second later. "Quiet" is not "changed", so nothing is judged until the screen really moved.
     */
    public long changeWaitMs = 10000;
    /** The same window for a typing step: a field that shows a validation message does it quickly. */
    public long typeChangeWaitMs = 2500;
    /** The same window for Mira's own scrolling: a scroll that reveals nothing has nothing to wait for. */
    public long scrollChangeWaitMs = 1500;
    /** The same window when Mira is exploring rather than following his steps: time is the budget there. */
    public long exploreChangeWaitMs = 5000;
    /**
     * How long the element set has to hold still before the screen counts as arrived.
     *
     * A partial render looks like a whole new screen, and in his app the real destination comes about a second
     * after the first flicker. This is the wait that makes the difference between judging a step on the screen
     * it reached and judging it on half of it.
     */
    public long stableMs = 1500;
    /**
     * How long the screen has to hold still before anything at all is called failed.
     *
     * His rule, and it is his call: a false failure costs him the whole sheet, so a failure waits. A step that
     * works never pays this - only a failure does, and only after the screen has gone this long without moving.
     * A change inside the window restarts the clock.
     */
    public long stillBeforeFailMs = 10000;
    /**
     * A shorter change window for one action, when Mira is trying several points on the same row.
     *
     * An age row is reported in pieces and the pieces have to be tried in turn; waiting the full tap window for
     * each one would spend half a minute on a single row. Zero means the normal window.
     */
    private long quickChangeMs = 0;
    public long stillMs = 400;
    public long launchSettleMs = 1200;
    public volatile boolean stopFlag = false;
    public volatile boolean pauseFlag = false;
    /** True when the run has stopped and is asking the person to take it somewhere it cannot reach. */
    public volatile boolean helpNeeded = false;
    public volatile String helpReason = "";

    public String endKind = "";
    public String endReason = "";
    public int transitions = 0;
    public long startedAt = 0;
    public String startScreen = "";
    /** The generation of the read the run is acting on: an element from an older read is never used. */
    private int genNow = 0;

    private int modelFailures = 0;
    private int blockedTries = 0;
    /** The screen the gate last stepped aside on, so it says it once instead of on every read. */
    private String gateHeldOn = "";
    /** The screen as it was last read, so a screen that animates is not mistaken for a new one. */
    private Snapshot lastScreen;
    /** Findings already reported in this run: one line per distinct problem, ever. */
    private final java.util.Set<String> said = new java.util.HashSet<String>();
    /** The shortest gap between two pictures of different screens, so an animating screen cannot eat the run. */
    public long shotMinGapMs = 1200;
    private long lastShotAt = 0;
    /** The last picture kept, so a screen that is only animating points at the same picture. */
    private String previousShot = "";
    private int relaunches = 0;
    private int noChoice = 0;
    private String here = "";
    private final List<AppMap.Edge> story = new ArrayList<AppMap.Edge>();

    public Tester(AppUi ui, Strategy strategy, String targetPkg, Listener listener) {
        this.ui = ui;
        this.strategy = strategy;
        this.targetPkg = targetPkg == null ? "" : targetPkg;
        this.listener = listener;
        if (strategy instanceof ScriptedStrategy) {
            // A check reads the whole screen, so the scripted strategy needs the driver as well as the hold.
            ((ScriptedStrategy) strategy).ui = ui;
            ((ScriptedStrategy) strategy).tester = this;
            // The scripted strategy holds before it calls a step failed, and this is what it holds on.
            ((ScriptedStrategy) strategy).stiller = new ScriptedStrategy.Stiller() {
                public Snapshot waitStill(String what) throws Exception {
                    return waitForFailureCheck(what);
                }
            };
        }
    }

    /** The state of the run without the map counts, for a panel that shows the counts beside it. */
    public String phaseShort() {
        if (helpNeeded) return "paused";
        long left = Math.max(0, budgetMs - (System.currentTimeMillis() - startedAt));
        String wait = strategy.waiting();
        if (wait != null && wait.length() > 0) return wait;
        return strategy.phase() + " \u00b7 " + (left / 60000) + ":"
                + String.format(Locale.US, "%02d", (left / 1000) % 60) + " left";
    }

    public String phase() {
        if (helpNeeded) return "Needs you: " + helpReason;
        long left = Math.max(0, budgetMs - (System.currentTimeMillis() - startedAt));
        String wait = strategy.waiting();
        if (wait != null && wait.length() > 0) return wait;
        return strategy.phase() + " \u00b7 " + map.nodes().size() + " screens \u00b7 "
                + (left / 60000) + ":" + String.format(Locale.US, "%02d", (left / 1000) % 60) + " left";
    }

    public float progress() {
        if (startedAt == 0) return 0f;
        float byTime = Math.min(1f, (System.currentTimeMillis() - startedAt) / (float) budgetMs);
        float byWork = Math.min(1f, transitions / (float) Math.max(1, maxTransitions));
        return Math.max(byTime, byWork);
    }

    public void extend(long extraMs) {
        budgetMs += extraMs;
    }

    /** The story so far, one line per transition: an appendix for the report, never its body. */
    /** Where the pictures go. Null in a run without a camera, which is every harness test. */
    public interface Shotter {
        String shot(String label, boolean failed);
    }

    public Shotter shotter;
    /** How many pictures a run may keep. Findings are kept before clean screens when the cap is reached. */
    public int shotCap = 40;
    /** The picture reader, for the words a screen shows that the tree does not carry. */
    public com.mira.tester.audit.Eye eye;
    private final java.util.List<String> shotNames = new java.util.ArrayList<String>();
    private int shotCount = 0;

    /** The pictures this run took, in order. */
    public java.util.List<String> shotNames() {
        return shotNames;
    }

    /** False while the screen in front is not the app's, or is a wall Mira has flagged. */
    private boolean lastScreenSafe = true;

    /**
     * Every screen Mira lands on gets a picture, one per distinct screen state, up to a cap.
     *
     * A ten minute explore run can pass dozens of screens and a phone is not a server: the set is capped, and
     * the screens with findings are kept first, because a picture of a clean screen is worth less than a picture
     * of a broken one.
     */
    /** Where that control is on the screen as it is now, or null when the point cannot be re-read. */
    private int[] freshPoint(AppMap.Action action) {
        if (eye == null || action == null || action.label == null || action.label.length() == 0) return null;
        try {
            java.util.List<com.mira.tester.audit.Seen> seen = eye.look();
            com.mira.tester.audit.Seen hit = com.mira.tester.audit.Picture.find(seen, action.label);
            return hit == null ? null : new int[]{hit.cx(), hit.cy()};
        } catch (Exception e) {
            return null;
        }
    }

    /** The control that carries this screen forward: Continue, Next, Done. */
    private static El forwardControl(Snapshot now) {
        if (now == null) return null;
        for (El e : now.els) {
            if (!e.visible || !e.clickable) continue;
            String l = e.label().trim().toLowerCase(Locale.US);
            if (l.equals("continue") || l.equals("next") || l.equals("done") || l.equals("submit")
                    || l.equals("confirm")) return e;
        }
        // His Continue is a full-width outlined button near the bottom, and its words are not always in the tree.
        // The bottom-most wide control is the next best thing, and it is the one whose colour changes when the
        // screen becomes ready.
        El lowest = null;
        for (El e : now.els) {
            if (!e.visible || !e.clickable) continue;
            if (e.r - e.l < now.width / 2 || e.b - e.t < 40) continue;
            if (e.t < now.height / 2) continue;
            if (lowest == null || e.t > lowest.t) lowest = e;
        }
        return lowest;
    }

    /** A small patch of the screen over this control, averaged down, or null when pixels are not available. */
    private int[] sampleRect(El e, Snapshot now) {
        if (e == null || now == null) return null;
        int x = Math.max(0, e.l), y = Math.max(0, e.t);
        int w = Math.min(now.width, e.r) - x, h = Math.min(now.height, e.b) - y;
        if (w < 2 || h < 2) return null;
        try {
            return ui.sample(x, y, w, h, 12, 6);
        } catch (Exception ex) {
            return null;
        }
    }

    /** The words a picture of this screen carries, joined, or "" when there is no reader. Never a reason to fail. */
    private String pictureText(Snapshot now) {
        java.util.List<com.mira.tester.audit.Seen> seen = pictureLines(now);
        if (seen == null || seen.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (com.mira.tester.audit.Seen s : seen) b.append(s.text).append(' ');
        return b.toString().trim();
    }

    /** The words a picture of this screen carries, or null when there is no reader. Never a reason to fail. */
    private java.util.List<com.mira.tester.audit.Seen> pictureLines(Snapshot now) {
        if (eye == null || now == null) return null;
        try {
            return eye.look();
        } catch (Exception e) {
            return null;
        }
    }

    /** Screens already looked at, so a screen met twice is neither looked at nor photographed twice. */
    private final java.util.Set<String> looked = new java.util.HashSet<String>();

    /**
     * A screen Mira has not seen before: what looks wrong on it, and its picture.
     *
     * Called wherever a screen is first met, not only from the walk. A scripted run reads the screen to check
     * whether a tap landed, and that read is often the first sight of the next screen; when only the walk took
     * pictures, half the flow's screens arrived at the report with "no picture kept for this screen". One rule,
     * one place: the same screen is never looked at or photographed twice, a screen that is only the last one
     * moving gets no picture of its own, and nothing outside the app under test is ever photographed.
     */
    private void lookAt(AppMap.Node node, Snapshot now, boolean sameAsLast) {
        if (node == null || now == null || !looked.add(node.fingerprint)) return;
        if (sameAsLast) {
            Log.add("read: \"" + node.name() + "\" is the same screen as the last read, moving on its own, "
                    + "so no new picture and no new look");
            node.shot = previousShot;
            return;
        }
        if (node.gated != null && node.gated.length() > 0) {
            // A wall: a login, a code, a payment. Its picture is a copy of something private, so there is none.
            lastScreenSafe = false;
            Log.add("read: \"" + node.name() + "\" is a wall, so no picture and no look");
            return;
        }
        lastScreenSafe = now.pkg != null && now.pkg.equals(targetPkg);
        if (!lastScreenSafe) {
            Log.add("read: \"" + node.name() + "\" is not \"" + shortName() + "\", so no picture and no look");
            return;
        }
        // what looks wrong on it, measured from the tree and the picture's words, one line each
        java.util.List<String> found = Look.findings(now, pictureLines(now));
        int freshLines = 0;
        for (String line : found) {
            if (!said.add(line)) continue;             // one line per distinct problem, ever
            node.findings.add(line);
            freshLines++;
            Log.add("look: \"" + node.name() + "\": " + line);
        }
        if (freshLines < found.size()) {
            Log.add("look: \"" + node.name() + "\": " + (found.size() - freshLines)
                    + " finding(s) already reported on another screen, not repeated");
        }
        capture(node.name(), false, true);
        node.shot = shotNames.isEmpty() ? "" : shotNames.get(shotNames.size() - 1);
        previousShot = node.shot;
    }

    private void capture(String label, boolean failed) {
        capture(label, failed, false);
    }

    /**
     * A picture of the screen in front.
     *
     * {@code freshScreen} is a screen Mira has not seen before: the gap below exists to stop nine pictures of one
     * screen that animates on its own, and a screen that is new has already been told apart from the last one by
     * the similarity check, so it is always worth a picture. Without this a flow that moves quickly lost the
     * pictures of half its screens, and the report could only say "no picture kept for this screen".
     */
    private void capture(String label, boolean failed, boolean freshScreen) {
        if (shotter == null || shotCount >= shotCap) return;
        if (!failed && !freshScreen && System.currentTimeMillis() - lastShotAt < shotMinGapMs) {
            Log.add("shot: not taken for \"" + label + "\" - another picture was taken less than "
                    + shotMinGapMs + " ms ago");
            return;
        }
        // A picture is a copy of whatever is on the phone. A login screen, a private chat or a system prompt
        // has no business being saved, so anything flagged as a wall, and anything that is not the app under
        // test, is never captured.
        if (!lastScreenSafe) {
            Log.add("shot: not taken - the screen in front is not the app's, or it is a wall");
            return;
        }
        try {
            String name = shotter.shot(label, failed);
            if (name != null) {
                shotNames.add(name);
                shotCount++;
                lastShotAt = System.currentTimeMillis();
            }
        } catch (Exception ignored) {
            // a picture is evidence, never a reason for a run to fail
        }
    }

    /** Every word this run has seen on screen, capped. Used to tell a bad expectation from a broken app. */
    private final StringBuilder seen = new StringBuilder();

    public String seenText() {
        return seen.toString();
    }

    private void remember(Snapshot s) {
        if (s == null || seen.length() > 60000) return;
        for (com.mira.tester.audit.El e : s.els) {
            String label = e.label();
            if (label.length() > 0) seen.append(label).append(' ');
        }
    }

    /** The fingerprint of the screen in front, so a report can name the screen a run stopped on. */
    /** For the report: the taps that changed nothing, so a later failure can be read as their consequence. */
    public java.util.List<String> scriptChangedNothing() {
        if (strategy instanceof ScriptedStrategy) return ((ScriptedStrategy) strategy).changedNothingTaps();
        return new java.util.ArrayList<String>();
    }

    /** For the report: which swipe found each check the whole-screen reading satisfied, and its picture. */
    public java.util.Map<String, String> scriptSwipeEvidence() {
        if (strategy instanceof ScriptedStrategy) return ((ScriptedStrategy) strategy).swipeEvidence;
        return new java.util.HashMap<String, String>();
    }

    public String screenHere() {
        return here;
    }

    public List<String> storyLines() {
        List<String> out = new ArrayList<String>();
        for (AppMap.Edge e : story) {
            StringBuilder b = new StringBuilder();
            b.append(e.step).append(". ");
            AppMap.Node from = map.node(e.from);
            String here = from == null ? "?" : from.name();
            if ("back".equals(e.action.kind)) {
                b.append("went back from \"").append(here).append('"');
            } else {
                b.append(e.action.words()).append(" on \"").append(here).append('"');
            }
            if (e.navigated()) {
                AppMap.Node to = map.node(e.to);
                b.append(" \u2192 the screen went to \"").append(to == null ? "?" : to.name()).append('"');
            } else if ("same".equals(e.outcome) && "type".equals(e.action.kind)) {
                // Typing that the field took is not a failed step: the screen simply stays where it is.
                b.append(from != null && from.typeFailed.length() > 0
                        ? " and the field would not keep it"
                        : ", and the field took the text");
            } else if ("same".equals(e.outcome)) {
                b.append(" and nothing happened");
            } else if ("wall".equals(e.outcome) || "blocked".equals(e.outcome)) {
                b.append(" \u2192 left alone: ").append(e.why);
            } else if ("left_app".equals(e.outcome)) {
                b.append("back".equals(e.action.kind)
                        ? " \u2192 the system back button left the app, so Mira relaunched"
                        : " \u2192 the screen left the app");
            }
            if (e.misleading) b.append(" (not what it looked like)");
            out.add(b.toString());
        }
        return out;
    }

    public void run() {
        run(true);
    }

    /**
     * Continue: the person has taken the app to a screen Mira could not reach, so it adopts whatever is on
     * screen now, builds that screen's checklist and carries on. The map it built before the pause is kept:
     * this is a continuation, not a fresh run.
     */
    /** True when there is a map to carry on with. A run that never saw a screen has nothing to adopt. */
    /** The strategy in charge, so the panel can ask it what it is on. */
    public Strategy strategy() { return strategy; }

    /** True when the run is paused on a scripted step that a person could skip. */
    public boolean canSkip() {
        return strategy instanceof ScriptedStrategy && ((ScriptedStrategy) strategy).canSkipStep()
                && (pauseFlag || helpNeeded);
    }

    /** Skips the step Mira is stuck on and lets the run carry on. False when there is no such step. */
    public boolean skipStep() {
        if (!(strategy instanceof ScriptedStrategy)) return false;
        boolean ok = ((ScriptedStrategy) strategy).skipStep();
        if (ok) {
            helpNeeded = false;
            helpReason = "";
            pauseFlag = false;
        }
        return ok;
    }

    public boolean canContinue() {
        return !map.nodes().isEmpty();
    }

    public void resumePlanner() {
        strategy.resume();
        helpNeeded = false;
        helpReason = "";
        pauseFlag = false;
        noChoice = 0;
        Log.add("resumed by you: adopting the screen in front and carrying on with the same map ("
                + map.line() + ")");
    }

    /** Stop and ask the person to drive: honest, specific, and only when Mira truly cannot go on. */
    private void pauseForHelp(String reason) {
        helpReason = reason;
        helpNeeded = true;
        pauseFlag = true;
        Log.add("needs you: " + reason);
        say("Needs you: " + reason);
    }

    /**
     * Which behaviour this build carries, printed once per run.
     *
     * A device log is the only evidence of what ran, and a log that looks like an older build cannot be told
     * from an older build. This line makes the next log say which code is live, instead of leaving it a guess.
     */
    /** The id of this run, printed in the report so a file on disk can be matched to the run that made it. */
    public String runId = "";

    /**
     * How long each script line took, in milliseconds, and which line was in front when the run last moved.
     *
     * Measured where the line changes rather than inside every branch that can finish a step: one place, so the
     * number cannot disagree with itself. This is what turns "a run feels slow" into a figure per step.
     */
    public final java.util.Map<Integer, Long> stepMs = new java.util.HashMap<Integer, Long>();
    private int timedLine = -1;
    private long timedLineAt = 0;

    /** Records the time the line that has just been left behind took. Called on every turn of the loop. */
    private void trackLine() {
        if (!(strategy instanceof ScriptedStrategy)) return;
        int now = ((ScriptedStrategy) strategy).lineNow();
        if (now == timedLine) return;
        if (timedLine >= 0 && timedLineAt > 0) {
            stepMs.put(timedLine, System.currentTimeMillis() - timedLineAt);
        }
        timedLine = now;
        timedLineAt = System.currentTimeMillis();
    }

    public static final String BUILD_MARKER = "gate=value-only place=anchor expect=picture+ocr edge=clamped look=quiet age=consume-past-checks wait=still model=budget report=pictures sheet=clear cases=complex expect=forms check=soft script=quiet check=whole-screen swipe=content retry=previous sweep=until-progress stop=live swipe=drag launch=guarded loop=guarded tap=fails swipe=evidence ensure=tab reading=stands tap=where-read steps=verbatim match=one-way picture=one-way back=once fail=next-only sweep=adaptive back=arrow-only report=cases budget=said sheetlog=post sheetlog=302-hop runid=at-start ensure=never-fails chat=until-goodbye-20 route=stops recover=back-twice cost=counted tool=report";

    public void run(boolean fresh) {
        startedAt = System.currentTimeMillis();
        stopFlag = false;
        Log.add("run: this build is " + BUILD_MARKER);
        try {
            if (fresh) {
                if (!ui.launch(targetPkg)) {
                    Log.add("launch: " + targetPkg + " has no launch screen Mira can ask for, so it carries "
                            + "on with the screen in front");
                }
                sleep(launchSettleMs);
            } else {
                Log.add("=== continue ===");
            }
            while (!stopFlag) {
                if (pauseFlag) {
                    say(helpNeeded ? "Needs you: " + helpReason : "Paused \u00b7 " + phase());
                    // Waiting for a person ends this loop: Continue starts a fresh one on the same map. A manual
                    // pause keeps the loop alive, which is what makes Pause/Resume work mid-run.
                    if (helpNeeded) break;
                    sleep(400);
                    continue;
                }
                if (System.currentTimeMillis() - startedAt > budgetMs) {
                    end("time", "The " + (budgetMs / 60000) + " minute run finished. " + map.line() + ".");
                    break;
                }
                if (transitions >= maxTransitions) {
                    end("budget", "Reached the limit of " + maxTransitions + " transitions. " + map.line() + ".");
                    break;
                }
                if (strategy.done()) {
                    end("done", strategy instanceof ScriptedStrategy
                            ? scriptReason((ScriptedStrategy) strategy) : "The strategy has nothing left.");
                    break;
                }
                Snapshot now = ui.read();
                genNow = now.gen;
                // A screen that has just changed and has nothing to press is a screen that has not finished
                // drawing: the words arrive first, the buttons after them. Judging a step against that is how
                // a real button gets reported missing. Wait for the controls, up to the same window.
                if (clickables(now) == 0 && System.currentTimeMillis() - lastActionAt < emptyWaitMs) {
                    Snapshot drawn = waitForControls(now);
                    if (stopFlag || pauseFlag) continue;
                    now = drawn;
                    genNow = now.gen;
                }
                if (now.els.isEmpty()) {
                    // An empty read is never a cue to act: no tap, no back, no guess. A slow screen and an
                    // unreadable one look the same for a moment, so wait, look again, and decide from the map.
                    String where = now.screen == null || now.screen.length() == 0 ? "this screen" : "\"" + now.screen + "\"";
                    Log.add("read: nothing on " + where + " yet; waiting up to " + (emptyWaitMs / 1000)
                            + " s for it to draw");
                    say("Waiting for the screen to load");
                    Snapshot again = readDrawn(where);
                    if (stopFlag || pauseFlag) continue;   // a person stopped or paused while Mira waited
                    Log.add("read: after the wait, " + (again.els.isEmpty() ? "still nothing"
                            : again.els.size() + " elements") + " on " + where);
                    if (again.els.isEmpty() && strategy instanceof ScriptedStrategy) {
                        // The scripted strategy records this screen as unreadable against the step in front of
                        // it and moves on, so it has to see the empty read rather than a wait loop here.
                        now = again;
                    } else if (again.els.isEmpty()) {
                        boolean left = map.anyUntried() || map.anySafeUntried() || !map.unfinished().isEmpty();
                        if (!left) {
                            if (transitions == 0) {
                                end("unreadable", "Mira cannot read this app: " + where + " shows nothing to "
                                        + "accessibility, so there is nothing to test. That is a finding about "
                                        + "the app, not a finished run.");
                            } else {
                                end("covered", "Nothing untried is left anywhere Mira can reach. The last screen "
                                        + where + " could not be read, so it is counted as unread rather than "
                                        + "untested. " + map.line() + ".");
                            }
                            break;
                        }
                        if (!again.pkg.equals(targetPkg) && again.pkg.length() > 0 && relaunches < 3
                                && ui.launch(targetPkg)) {
                            relaunches++;
                            Log.add("read: " + where + " is not the app under test; bringing \"" + shortName()
                                    + "\" back and carrying on with the same map");
                            sleep(launchSettleMs);
                            continue;
                        }
                        pauseForHelp("I cannot read " + where + ": it is in front of me and shows nothing I "
                                + "can name, and there is still something to test. Take me to a screen you want "
                                + "tested and press Continue.");
                        break;
                    }
                    now = again;
                    genNow = now.gen;
                }
                if (stopFlag || pauseFlag) continue;
                // A system dialog is neither the app nor a screen of it. Decline it, remember what it asked
                // for, and carry on: treating it as "the app went away" is how a run died at the front door.
                if (SystemDialog.isSystem(now.pkg) || SystemDialog.looksLikePermissionAsk(now.els)) {
                    El deny = SystemDialog.decline(now.els);
                    AppMap.Node on = map.node(here);
                    if (deny != null) {
                        String what = SystemDialog.asked(now);
                        if (!dialogs.contains(what)) dialogs.add(what);
                        Log.add("system dialog: the app asked for " + what
                                + (on == null ? "" : " on \"" + on.name() + "\"")
                                + "; Mira declined it (\"" + deny.label() + "\") and carries on");
                        say("Declined the app's request for " + what);
                        ui.tap(deny.index);
                        lastActionAt = System.currentTimeMillis();
                        transitions++;
                        sleep(stillMs);
                        continue;
                    }
                    if (SystemDialog.isSystem(now.pkg)) {
                        Log.add("system dialog: nothing to decline on it, so Mira backs out of it");
                        ui.back();
                        sleep(stillMs);
                        continue;
                    }
                }
                if (!now.pkg.equals(targetPkg) && now.pkg.length() > 0) {
                    if ((map.anyUntried() || map.anySafeUntried()) && relaunches < 3) {
                        relaunches++;
                        Log.add("left the app (" + now.pkg + "); bringing \"" + shortName() + "\" back and "
                                + "carrying on with the same map");
                        say("Bringing the app back");
                        relaunchAndConfirm(map.node(here));
                        continue;
                    }
                    end("left_app", "The screen belongs to another app (" + now.pkg + ") and Mira could not "
                            + "bring \"" + shortName() + "\" back. " + map.line() + ".");
                    break;
                }
                remember(now);
                lastScreenSafe = now.pkg != null && now.pkg.equals(targetPkg);
                int before = map.nodes().size();
                // A carousel, a ticking banner or a sliding card animates on its own, so every read looks a
                // little different. Similarity, not equality: the same activity with almost the same words is
                // the same screen, and it must not become a new node with its own picture and its own findings
                // nine times over.
                // A carousel, a ticking banner or a sliding card animates on its own, so every read looks a
                // little different. Similarity, not equality: when a read is almost the same as the last one it
                // gets no new picture and no new look, because nine pictures of one moving screen are nine times
                // the cost and nine copies of the same finding. The map itself is untouched: the same rules as
                // before decide what counts as a screen.
                boolean sameAsLast = lastScreen != null && sameScreen(lastScreen, now);
                lastScreen = now;
                AppMap.Node node = map.observe(now);
                if (node.gated != null && node.gated.length() > 0) lastScreenSafe = false;
                if (map.nodes().size() > before) lookAt(node, now, sameAsLast);
                markOneWay(node);
                here = node.fingerprint;
                if (isLegal(now)) {
                    node.legal = true;
                    transitions++;
                    Log.add("legal: \"" + node.name() + "\" is legal text; recorded, backed out of, not explored");
                    say("Left the legal text alone");
                    ui.back();
                    sleep(stillMs);
                    continue;
                }
                String gate = LoginGate.detect(now);
                String sheetTypes = gate.length() > 0 && strategy instanceof ScriptedStrategy
                        ? ((ScriptedStrategy) strategy).nextTypedValue(now) : "";
                boolean valueInField = gate.length() > 0 && strategy instanceof ScriptedStrategy
                        && ((ScriptedStrategy) strategy).valueAlreadyInField(now);
                if (gate.length() > 0 && sheetTypes.length() > 0) {
                    // His sheet gave the value for this field. That is his own test data, not a credential Mira
                    // invented, so the gate steps aside for it and the step is carried out as written.
                    Log.add("gate: \"" + node.name() + "\" shows " + gate + ", but the sheet types the value "
                            + "into that field (\"" + sheetTypes + "\"), so Mira does that instead of skipping "
                            + "the screen");
                } else if (gate.length() > 0 && valueInField) {
                    // The value is already in the field: the work this screen needed is done, so the gate says
                    // so once and gets out of the way instead of stopping at the same wall on every read.
                    if (!node.fingerprint.equals(gateHeldOn)) {
                        gateHeldOn = node.fingerprint;
                        Log.add("gate: \"" + node.name() + "\" shows " + gate + ", and the value the sheet gave "
                                + "is already in that field, so Mira carries on with the next step");
                    }
                } else if (gate.length() > 0) {
                    node.gateAsked = true;
                    node.gated = gate;
                    AppMap.Action hatch = escapeHatch(node);
                    if (hatch != null && !map.tried(node.fingerprint, hatch.key)) {
                        // A gate with a way past is not a wall: take the hatch, keep the finding, carry on.
                        node.gatedSkip = hatch.label;
                        Log.add("gate: \"" + node.name() + "\" shows " + gate + "; taking the escape hatch \""
                                + hatch.label + "\" instead of asking");
                        transition(node, hatch, now);
                        continue;
                    }
                    if (hatch != null) {
                        // The way past was already taken. Taking it again only bounces between two screens until
                        // the action budget is gone, which wastes the run and makes the report describe a loop.
                        node.gatedSkip = hatch.label;
                        Log.add("gate: the way past \"" + hatch.label + "\" on \"" + node.name()
                                + "\" was already taken, so Mira leaves this screen and looks elsewhere");
                        if (walkBackForMore(true)) continue;
                        end("covered", "Everything Mira is willing to try has been tried. \"" + node.name()
                                + "\" still shows " + gate + ", which Mira never types, and its way past was "
                                + "already taken, so nothing new is behind it. " + map.line() + ".");
                        break;
                    }
                    pauseForHelp("This screen needs you: it shows " + gate + ", and Mira never types a login, a "
                            + "code or a password. There is no way past it on this screen. Get through it, open "
                            + "the screen you want tested, and press Continue. Everything Mira has mapped so far "
                            + "is kept.");
                    break;
                }
                // An age or demographic gate is never answered with a minor's band.
                String age = ageStep(node, now);
                if ("stop".equals(age)) break;
                if ("act".equals(age)) continue;
                // A name field is a label, not a fact about him: a placeholder gets past it.
                String named = nameStep(node, now);
                if ("act".equals(named)) continue;
                // The obvious way forward is disabled: find what unlocks it before going anywhere else.
                String unlock = unlockStep(node, now);
                if ("stop".equals(unlock)) break;
                if ("act".equals(unlock)) continue;
                if (!node.understood) {
                    if (strategy instanceof ScriptedStrategy) {
                        // A scripted run does not explore. Building the checklist scrolls the screen to find what
                        // is below the fold, and on a screen with a bottom bar a scroll lands on the bar and
                        // moves the app: his run walked from the feed to Talk to Support to My Journey that way,
                        // and then every check in his sheet was answered against the wrong screen. The script
                        // says what to do next, so there is nothing to understand here; the look only observes.
                        node.understood = true;
                    } else if (!understand(node)) {
                        continue;
                    }
                }
                if (map.nodes().size() == 1 && startScreen.length() == 0) {
                    // the fingerprint, not the name: two screens can share a name, and the report draws the
                    // tree from the screen the run actually started on
                    startScreen = node.fingerprint;
                    say("Exploring " + shortName() + " \u00b7 " + node.name());
                }
                List<AppMap.Action> untried = map.untriedSafe(node);
                if (untried.isEmpty() && !map.anySafeUntried()) untried = map.untried(node);
                AppMap.Action chosen;
                trackLine();
                try {
                    chosen = strategy.choose(map, node, untried, now);
                    modelFailures = 0;
                } catch (Exception e) {
                    modelFailures++;
                    String why = e.getMessage() == null ? e.toString() : e.getMessage();
                    long wait = Backoff.waitMs(modelFailures, 0);
                    boolean budgetLeft = System.currentTimeMillis() - startedAt < budgetMs;
                    Log.add("model: call failed (" + why + "), waiting " + Backoff.words(wait) + " (failure "
                            + modelFailures + ")");
                    say("waiting for the model (retry " + modelFailures + ", " + Backoff.words(wait) + ")");
                    if (!budgetLeft) {
                        end("error", "The model kept failing until the time ran out: " + why);
                        break;
                    }
                    sleep(wait);
                    continue;
                }
                if (chosen == null || "stop".equals(chosen.kind)) {
                    if (strategy instanceof ScriptedStrategy && !strategy.done()) {
                        // The step was recorded and the script moved on. Nothing else to do here: read the
                        // screen again and take the next step.
                        continue;
                    }
                    if (strategy.done()) {
                        end("done", strategy instanceof ScriptedStrategy
                                ? scriptReason((ScriptedStrategy) strategy) : "Nothing worth trying here.");
                        break;
                    }
                    // Nothing chosen here yet. A scripted run gets its honest attempts on this screen before
                    // Mira gives up on it and looks elsewhere.
                    noChoice++;
                    if (untried.isEmpty() || noChoice > 4) {
                        noChoice = 0;
                        if (!walkBackForMore()) {
                            finishOrAsk();
                            break;
                        }
                    }
                    continue;
                }
                noChoice = 0;
                if ("back".equals(chosen.kind)) {
                    walkBack(chosen);
                    continue;
                }
                transition(node, chosen, now);
            }
            if (stopFlag && endKind.length() == 0) end("manual", "Stopped by you.");
        } catch (Exception e) {
            String m = e.getMessage() == null ? e.toString() : e.getMessage();
            Log.add("run failed: " + m);
            end("error", "Mira could not carry on: " + m);
        }
        // The screen the run stopped on, kept as a picture: a failure is worth more with the screen that caused
        // it than with a description of it.
        if (strategy instanceof ScriptedStrategy) {
            ScriptedStrategy sc = (ScriptedStrategy) strategy;
            if (sc.failedStep.length() > 0) capture(sc.failedStep, true);
        }
        if (endKind.length() == 0 && !helpNeeded) end("done", "The run finished. " + map.line() + ".");
        if (endKind.length() == 0) Log.add("paused for you; the map is kept (" + map.line() + ")");
    }

    /** Flag the actions that may not come back. */
    private void markOneWay(AppMap.Node node) {
        for (AppMap.Action a : node.actions.values()) {
            if (!"tap".equals(a.kind)) continue;
            if (ONE_WAY.matcher(a.label == null ? "" : a.label).find()) a.oneWay = true;
        }
    }

    /**
     * Build this screen's checklist the way a person reads it: look at what is there, scroll down, add what
     * appears, and keep going until the screen stops offering anything new. Most screens continue below the
     * fold, and a checklist built from the first view is a checklist of the top half.
     */
    private List<El> buildChecklist(AppMap.Node node) throws Exception {
        node.checklistBuilt = true;
        List<El> all = new ArrayList<El>();
        java.util.Set<Integer> have = new java.util.HashSet<Integer>();
        int before = node.actions.size();
        for (int i = 0; i < 4; i++) {
            Snapshot here = i == 0 ? readDrawn("\"" + node.name() + "\"") : ui.read();
            if (!here.fingerprint().equals(node.fingerprint)) break;   // the screen changed under us
            addEls(all, have, here);
            ui.scroll();
            Snapshot next = ui.read();
            addEls(all, have, next);
            AppMap.Node seen = map.observe(next);
        lookAt(seen, next, false);
            for (AppMap.Action a : seen.actions.values()) {
                String region = seen.regions.get(a.key);
                map.addAction(node, a, region);                // found, capped by region, counted if it does not fit
            }
            if (node.actions.size() == before) break;
            before = node.actions.size();
        }
        ui.toTop();                                                 // back to the top of the screen
        markOneWay(node);
        Log.add("checklist: \"" + node.name() + "\" has " + node.actions.size() + " elements, "
                + untriedCount(node) + " to test");
        return all;
    }

    private static void addEls(List<El> all, java.util.Set<Integer> have, Snapshot s) {
        for (El e : s.els) if (have.add(e.index)) all.add(e);
    }

    /**
     * Understand before acting: read the whole screen and say what it is, once per screen state.
     *
     * The understanding is cached on the node and reused for that state. A changed state is a new node, so it
     * gets its own understanding. Returns false when the screen changed while Mira was reading it, so the loop
     * looks again rather than planning from a stale reading.
     */
    private boolean understand(AppMap.Node node) throws Exception {
        List<El> all = buildChecklist(node);
        if (llm == null) {
            node.understood = true;
            return true;
        }
        Snapshot now = ui.read();
        if (!now.fingerprint().equals(node.fingerprint)) return false;
        Understand.Result r;
        try {
            r = Understand.run(llm, node.title, all);
        } catch (Exception e) {
            String why = e.getMessage() == null ? e.toString() : e.getMessage();
            Log.add("understand: the model could not describe this screen (" + why
                    + "), so Mira reads it directly");
            node.comprehension = Understand.fallback(now);
            node.understood = true;
            return true;
        }
        if (r.screen.length() > 0 && node.title.length() == 0) node.title = r.screen;
        node.purpose = r.purpose;
        node.comprehension = r.words();
        node.odd.clear();
        node.odd.addAll(r.odd);
        if (!r.odd.isEmpty()) {
            Log.add("observation: \"" + node.name() + "\" - " + r.odd.size()
                    + (r.odd.size() == 1 ? " thing looks wrong" : " things look wrong") + ": "
                    + r.odd.get(0));
        }
        for (AppMap.Action a : node.actions.values()) {
            String appears = r.appears.get(a.index);
            if (appears != null && a.guess.length() == 0) a.guess = appears;
        }
        node.understood = true;
        Log.add("understood \"" + node.name() + "\": " + (node.purpose.length() == 0 ? "(no purpose given)"
                : node.purpose));
        say("Understood " + node.name() + " \u00b7 " + phase());
        return true;
    }

    /**
     * A legal screen: its own title says so, or most of the words on it are legal words. A link that happens to
     * say "Terms of Service" on an ordinary screen does not make that screen legal.
     */
    static boolean isLegal(Snapshot s) {
        if (s == null) return false;
        if (LEGAL.matcher(s.title()).find()) return true;
        int hits = 0, total = 0;
        for (El e : s.els) {
            if (!e.visible || e.clickable || e.editable) continue;
            String l = e.label();
            if (l.length() < 3 || El.dynamic(l)) continue;
            total++;
            if (LEGAL.matcher(l).find()) hits++;
        }
        if (total >= 2 && hits * 3 >= total * 2) return true;
        // a document shown as one picture: nothing to name and nothing to act on
        if (!s.actionable().isEmpty() || s.els.isEmpty()) return false;
        for (El e : s.els) {
            if (!e.visible) continue;
            String role = e.role();
            if ("icon".equals(role) || "loading".equals(role)) continue;
            if (e.label().length() > 0) return false;
        }
        return true;
    }

    private int untriedCount(AppMap.Node node) {
        return map.untried(node).size();
    }

    /** One transition: record the screen before, act, record what the screen became, judge the edge. */
    private void transition(AppMap.Node node, AppMap.Action action, Snapshot before) throws Exception {
        if (action.gen > 0 && genNow > 0 && action.gen != genNow) {
            // The control was read before the screen changed. Pressing it would be pressing whatever is at that
            // index now, which is how a tester taps the wrong thing and then blames the app.
            Log.add("act: the screen changed since \"" + action.label + "\" was read, so Mira reads it again "
                    + "instead of using a stale element");
            say("The screen moved, reading it again");
            return;
        }
        El el = null;
        for (El e : before.actionable()) if (e.index == action.index) el = e;
        String refusal = refusal(action, el);
        if (refusal != null && action.inChat) {
            // A conversation step exists to talk to the tool: its own message and its own send are what the step
            // is for, and neither carries anything about him. Everything else on the screen keeps the rule.
            Log.add("chat: \"" + action.label + "\" is part of testing this tool, so the rule about sending "
                    + "messages does not hold it back");
            refusal = null;
        }
        if (refusal != null && "type".equals(action.kind) && strategy instanceof ScriptedStrategy
                && ((ScriptedStrategy) strategy).sheetValue(action.text)) {
            // The value is his, written in his sheet for this step. Nothing is invented, so the rule that keeps
            // Mira out of a person's own details does not apply to it.
            Log.add("safety: \"" + action.label + "\" takes the value his sheet gave for this step, so Mira "
                    + "types it instead of leaving the field alone");
            refusal = null;
        }
        AppMap.Edge edge = map.record(node.fingerprint, action, transitions + 1);
        action.oneWay = action.oneWay || (!action.inChat
                && ONE_WAY.matcher(action.label == null ? "" : action.label).find());
        transitions++;
        if (refusal != null) {
            edge.outcome = "tap".equals(action.kind) || "type".equals(action.kind) ? "wall" : "blocked";
            edge.why = refusal;
            edge.to = node.fingerprint;
            story.add(edge);
            blockedTries++;
            Log.add("safety: left \"" + action.label + "\" alone - " + refusal);
            say("Left it alone: " + action.label);
            if (blockedTries >= 4) {
                // Four refusals on one screen is not a reason to interrupt him if there is somewhere else to
                // go: look for another screen first, and only ask when the map really has nothing left.
                blockedTries = 0;
                if (!walkBackForMore()) {
                    pauseForHelp(wallMessage(node));
                }
            }
            return;
        }
        if ("tap".equals(action.kind) && el != null) {
            // The screen can re-render between the read and the tap. Tapping a stale index is how Mira ends up
            // pressing something it never chose, so the element is checked once more before it is used.
            El still = null;
            for (El e : ui.read().actionable()) if (e.index == el.index) still = e;
            if (still == null || !still.label().equals(el.label())) {
                Log.add("act: \"" + el.label() + "\" is not where it was when Mira read the screen; reading "
                        + "again instead of tapping");
                return;
            }
        }
        long since = System.currentTimeMillis() - lastActionAt;
        if (lastActionAt > 0 && since < minActionGapMs) {
            sleep(minActionGapMs - since);
        }
        say(action.words());
        Snapshot after;
        if ("type".equals(action.kind) && el != null) {
            after = typeInto(node, el, before, action.text);
        } else {
            if ("tap".equals(action.kind) && el != null) ui.tap(el.index);
            else if ("tapAt".equals(action.kind)) {
                // A card that slides moves the button between the read and the tap. The point is re-read from the
                // screen as it is now, and the log says when it had moved, instead of pressing the old place.
                int[] fresh = freshPoint(action);
                if (fresh != null && (Math.abs(fresh[0] - action.x) > 8 || Math.abs(fresh[1] - action.y) > 8)) {
                    Log.add("tap: \"" + action.label + "\" had moved to " + fresh[0] + "," + fresh[1]
                            + " (it was at " + action.x + "," + action.y + "), so the tap goes to where it is now");
                }
                if (fresh == null) ui.tapAt(action.x, action.y);
                else ui.tapAt(fresh[0], fresh[1]);
            }
            else if ("scroll".equals(action.kind)) ui.scroll();
            else if ("totop".equals(action.kind)) ui.toTop();
            else if ("sideways".equals(action.kind)) ui.scrollSideways();
            lastActionAt = System.currentTimeMillis();
            after = settle(before);
        }
        // A change is not a finished screen. His app draws its screens in a webview: the tap starts something,
        // the element set moves a little on the same activity, and the destination arrives a second later. A
        // partial render looks exactly like a whole new screen, and judging a step against it fails a step that
        // worked. So before anything is judged, the screen has to stop changing.
        if (!leftApp(after)) {
            if (after.fingerprint().equals(before.fingerprint())) {
                // Nothing has changed yet: a tap that did nothing is information, not a cue to press the next
                // thing - but a screen that has gone quiet has not necessarily finished either, so wait for it.
                long window = changeWindow(action);
                Log.add("changed: \"" + node.name() + "\" is still unchanged after tapping \"" + action.label
                        + "\"; waiting up to " + (window / 1000) + " s for the screen to change");
                Snapshot again = waitForChange(before, window, action.label);
                if (again != null) after = again;
            }
            if (!after.fingerprint().equals(before.fingerprint())) after = settleToStable(after, action);
        }
        String afterPkg = after.pkg == null ? "" : after.pkg;
        if (afterPkg.length() > 0 && !afterPkg.equals(targetPkg)) {
            edge.outcome = "left_app";
            edge.to = after.fingerprint();
            edge.why = "the screen now belongs to " + afterPkg;
            Log.add("changed: \"" + node.name()
                    + "\" -> left the app for " + afterPkg);
        } else if ("type".equals(action.kind) && after.fingerprint().equals(before.fingerprint())
                && holdsText(after, action.text == null || action.text.length() == 0 ? PROBE : action.text)) {
            // Typing into a field does not change the screen's structure - the field's contents are state, not
            // structure - so the screen looks the same before and after. The text being in the field is the
            // evidence that the step was carried out, and it is the only evidence there is.
            edge.outcome = "moved";
            edge.why = "the field kept the text that was typed into it";
            edge.to = after.fingerprint();
            Log.add("changed: the field \"" + action.label + "\" kept \""
                    + (action.text == null ? "" : action.text) + "\", so the typing landed");
        } else if (after.fingerprint().equals(before.fingerprint())) {
            edge.outcome = "same";
            edge.why = "the screen stayed exactly as it was";
            Log.add("act: tapping \"" + action.label + "\" had no effect on \"" + node.name() + "\"");
            if (Unlock.isForward(action.label) || SUBMIT.matcher(action.label).find()) {
                node.deadSubmit = action.label;
                Log.add("finding: \"" + action.label + "\" on \"" + node.name()
                        + "\" did nothing when it was tapped");
            }
        } else {
            edge.outcome = "moved";
            edge.to = after.fingerprint();
            AppMap.Node dest = map.observe(after);
        lookAt(dest, after, false);
            // The activity name staying the same is not the screen staying the same: an app whose screens are
            // drawn by a webview keeps one activity the whole way through. So the element set decides, and the
            // log says which kind of change it was instead of calling it unchanged.
            Log.add(after.screen.equals(before.screen)
                    ? "changed: the content on \"" + node.name() + "\" changed (same activity, "
                            + before.els.size() + " elements before, " + after.els.size() + " after)"
                    : "changed: \"" + node.name() + "\" -> \"" + dest.name() + "\"");
            String why = Judge.missed(action.label, action.guess, dest.title, dest.screen, after.texts());
            if (why != null) {
                edge.misleading = true;
                edge.expectation = why;
                Log.add("map: \"" + action.label + "\" went somewhere else than it looked: " + why);
            }
        }
        story.add(edge);
        strategy.observed(map, edge);
        if (strategy.done() && !(strategy instanceof ScriptedStrategy)) {
            // nothing: the loop checks done() at the top
        }
        // Leaving the app is recorded on the edge, but the run does not end here: the loop brings the app
        // back and carries on with the same map, and only gives up if it cannot.
        say(phase());
    }

    /**
     * What to tell the person when the run keeps meeting things Mira will not touch. It names them, because a
     * pause whose list is empty tells them nothing; when there is nothing to name it says where it is stuck
     * instead of printing empty brackets.
     */
    /** The way past this screen that does not commit to anything, if it offers one. */
    AppMap.Action escapeHatch(AppMap.Node node) {
        for (AppMap.Action a : node.actions.values()) {
            if (a.oneWay || !"tap".equals(a.kind)) continue;
            String label = a.label == null ? "" : a.label.trim();
            if (label.length() == 0) continue;
            if (!ESCAPE.matcher(label).find()) continue;
            if (WALL.matcher(label).find()) continue;
            return a;
        }
        return null;
    }

    /** True when at least one control was actually used, as opposed to every attempt being refused. */
    boolean anyActionTaken() {
        for (AppMap.Edge e : map.edges()) {
            if ("moved".equals(e.outcome) || "same".equals(e.outcome) || "left_app".equals(e.outcome)) return true;
        }
        return false;
    }

    public String wallMessage(AppMap.Node node) {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<String>();
        for (AppMap.Edge e : map.edges()) {
            if (!"wall".equals(e.outcome) && !"blocked".equals(e.outcome)) continue;
            String label = e.action.label == null ? "" : e.action.label.trim();
            if (label.length() > 0) names.add("\"" + label + "\"");
        }
        StringBuilder who = new StringBuilder();
        int n = 0;
        for (String s : names) {
            if (n++ > 0) who.append(", ");
            if (n > 4) {
                who.append("and ").append(names.size() - 3).append(" more");
                break;
            }
            who.append(s);
        }
        String place = node == null ? "this screen" : "\"" + node.name() + "\"";
        if (who.length() == 0) {
            return "I cannot get past " + place + " without doing something Mira will not do (an account, a "
                    + "payment, a code, or sending something to someone). Take me to a screen you want tested "
                    + "and press Continue.";
        }
        return "On " + place + " I will not touch " + who + ". Take me to a screen you want tested and press "
                + "Continue.";
    }

    /** Why this action must not happen, or null when it is fine. */
    String refusal(AppMap.Action action, El el) {
        String label = action.label == null ? "" : action.label;
        if ("tap".equals(action.kind) && label.length() > 0 && WALL.matcher(label).find()) {
            return "tapping \"" + label + "\" would commit to something: money, an account, or sending "
                    + "something to someone";
        }
        if ("type".equals(action.kind)) {
            String hint = (label + " " + (el == null ? "" : el.hint)).trim();
            if (IDENTITY_FIELD.matcher(hint).find()) {
                return "the field \"" + label + "\" asks for a person's own details, and Mira never types those "
                        + "into an app";
            }
        }
        return null;
    }

    /**
     * Wait for the screen to stop moving, then read it. A screen that is still animating reads as a half-built
     * one, and acting on that is how a run looks like it is racing through controls without watching results.
     */

    /**
     * An age or demographic gate is never answered with a minor's band.
     *
     * The Wysa run picked "13-17 years old" while testing as him: a false statement about a real person on a
     * mental health app. So an adult band is chosen deliberately and said out loud, and an app that offers only
     * minors' bands stops the run with a finding instead of being answered as a child.
     */
    /**
     * The distinct points on an age row, in the order a person would try them: the words themselves, the small
     * circle at either end of the row (the radio), and only then the container that spans it.
     */
    private java.util.List<AppMap.Action> ageTries(AppMap.Node node, Snapshot now, AgeGate.Band band) {
        java.util.List<AppMap.Action> out = new java.util.ArrayList<AppMap.Action>();
        String words = band.words();
        El label = AgeGate.labelFor(now, words);
        if (label == null) label = AgeGate.rowLabelFor(now, band.control);
        if (label != null) {
            int cx = (label.l + label.r) / 2, cy = (label.t + label.b) / 2;
            AppMap.Action point = AppMap.Action.at(cx, cy, words);
            point.gen = now.gen;
            out.add(point);
            Log.add("gate: \"" + words + "\" is tried first at the words themselves, " + cx + "," + cy);
        }
        // The radio: a small clickable box whose middle sits on the row.
        int cy = label != null ? (label.t + label.b) / 2 : (band.control.t + band.control.b) / 2;
        for (El e : now.actionable()) {
            if (e.index == band.control.index) continue;
            int ec = (e.t + e.b) / 2;
            if (ec < cy - 40 || ec > cy + 40) continue;
            int w = e.r - e.l, h = e.b - e.t;
            if (w > 120 || h > 120 || w < 8 || h < 8) continue;          // the circle, not the row behind it
            Log.add("gate: the radio on the \"" + words + "\" row is the small control at " + ((e.l + e.r) / 2)
                    + "," + ec + "; trying that next");
            out.add(actionAt(node, e.index, "tap", "choosing an adult age band"));
        }
        out.add(actionAt(node, band.control.index, "tap", "choosing an adult age band"));
        return out;
    }

    /**
     * The tap a person would make on an age row.
     *
     * A radio row is one target, but the tree often reports it as a label with an empty tap target beside it -
     * and that empty node is what Mira used to press, which moved nothing and made the band look untappable. The
     * label itself comes first when it can be pressed, then the smallest box that holds it, and only when
     * nothing there is pressable does the tap land on the label's own point.
     */
    private AppMap.Action ageTarget(AppMap.Node node, Snapshot now, AgeGate.Band band) {
        String words = band.words();
        El control = band.control;
        El label = AgeGate.labelFor(now, words);
        if (label == null) label = AgeGate.rowLabelFor(now, control);   // the words on that row, by place
        if (label != null) {
            Log.add("age: the row for \"" + words + "\" reads \"" + label.label() + "\" at " + label.l + ","
                    + label.t + "-" + label.r + "," + label.b + "; the control Mira found is "
                    + (control.label().length() == 0 ? "an empty node" : "\"" + control.label() + "\"")
                    + " at " + control.l + "," + control.t + "-" + control.r + "," + control.b);
        }
        if (label != null && !control.label().equals(words)) {
            if (label.actionable()) {
                Log.add("gate: \"" + words + "\" is its own control, so Mira taps the label, not the empty node "
                        + "beside it");
                return actionAt(node, label.index, "tap", "choosing an adult age band");
            }
            El box = AgeGate.boxAround(now, label);
            if (box != null && box.index != control.index) {
                Log.add("gate: \"" + words + "\" is tapped on the row that holds it (control " + box.index + ")");
                return actionAt(node, box.index, "tap", "choosing an adult age band");
            }
            if (box == null) {
                int cx = (label.l + label.r) / 2, cy = (label.t + label.b) / 2;
                Log.add("gate: nothing around \"" + words + "\" can be pressed, so Mira taps the words "
                        + "themselves at " + cx + "," + cy);
                AppMap.Action a = AppMap.Action.at(cx, cy, words);
                a.gen = now.gen;
                return a;
            }
        }
        return actionAt(node, control.index, "tap", "choosing an adult age band");
    }

    private String ageStep(AppMap.Node node, Snapshot now) throws Exception {
        if (node.ageChecked) return "";
        if (!AgeGate.isAgeScreen(now)) return "";
        List<AgeGate.Band> bands = AgeGate.bands(now);
        node.ageChecked = true;
        if (bands.isEmpty()) return "";
        AgeGate.Band adult = AgeGate.adult(bands);
        StringBuilder offered = new StringBuilder();
        for (AgeGate.Band b : bands) {
            if (offered.length() > 0) offered.append(", ");
            offered.append('"').append(b.words()).append('"');
        }
        if (adult == null) {
            node.ageFinding = "offers only " + offered + ", so the run stopped there rather than answer as a "
                    + "minor";
            Log.add("gate: \"" + node.name() + "\" asks for an age band and offers only " + offered
                    + "; Mira will not answer as a minor, so the run stops here");
            end("age_gate", "The app asks for an age band and offers only " + offered + ". Answering one would "
                    + "mean saying you are a child on your own account, so Mira stopped rather than pretend. "
                    + map.line() + ".");
            return "stop";
        }
        Log.add("gate: \"" + node.name() + "\" asks for an age band; choosing \"" + adult.words()
                + "\" (an adult band) out of " + offered);
        // A radio row is reported in pieces: the words, a small circle at one end, and a container that spans
        // the row. Any of them may be the thing that takes the tap, so each distinct point is tried in turn and
        // the first one that changes the screen wins - rather than one attempt and a long wait on each.
        node.ageRetried = true;
        java.util.List<AppMap.Action> tries = ageTries(node, now, adult);
        boolean taken = false;
        String picBefore = pictureText(now);
        El forward = forwardControl(now);
        int[] rowBefore = sampleRect(adult.control, now);
        int[] buttonBefore = sampleRect(forward, now);
        if (rowBefore != null) {
            Log.add("age: watching the row's pixels (" + (forward == null ? "no forward control found"
                    : "and \"" + forward.label() + "\", which is " + (Pixels.colourless(buttonBefore)
                    ? "greyed out" : "drawn as usable")) + ")");
        }
        for (AppMap.Action a : tries) {
            quickChangeMs = Math.max(1200, Math.min(3000, stillMs * 3));
            transition(node, a, now);
            quickChangeMs = 0;
            AppMap.Edge last = map.edges().isEmpty() ? null : map.edges().get(map.edges().size() - 1);
            if (last != null && "moved".equals(last.outcome)) {
                taken = true;
                break;
            }
            Snapshot after = ui.read();
            if (!after.fingerprint().equals(now.fingerprint())) {
                taken = true;
                break;
            }
            // The same nodes in the same places, but the row is now marked as chosen: a card that turned blue
            // and grew a tick is a selection, and the state is what says so.
            if (AgeGate.rowChosen(after, adult)) {
                Log.add("gate: \"" + adult.words() + "\" is now marked as chosen on the screen, so the band "
                        + "took even though no element was added or moved");
                node.ageChosen = adult.words();
                taken = true;
                break;
            }
            // The pixels: a chosen card turns blue and grows a tick, and neither of those is an element. This
            // is local, a small crop averaged down, and it is the only evidence his app gives.
            int[] rowAfter = sampleRect(adult.control, after);
            if (rowBefore != null && rowAfter != null && Pixels.changed(rowBefore, rowAfter, 24, 3)) {
                Log.add("age: the row's own pixels changed after tapping \"" + adult.words() + "\", so the band "
                        + "took");
                node.ageChosen = adult.words();
                taken = true;
                break;
            }
            int[] buttonAfter = sampleRect(forward, after);
            if (buttonBefore != null && buttonAfter != null && Pixels.colourless(buttonBefore)
                    && !Pixels.colourless(buttonAfter)) {
                Log.add("age: \"" + (forward == null ? "the forward control" : forward.label())
                        + "\" went from greyed out to drawn as usable, so the band took");
                node.ageChosen = adult.words();
                taken = true;
                break;
            }
            String picAfter = pictureText(after);
            if (picBefore.length() > 0 && picAfter.length() > 0 && !picAfter.equals(picBefore)) {
                Log.add("gate: the words in the picture changed after tapping \"" + adult.words()
                        + "\", so the band took");
                node.ageChosen = adult.words();
                taken = true;
                break;
            }
            now = after;
        }
        // One decision, made once, from what the tries actually saw. Re-deciding it here from the last edge is
        // how the same millisecond came to hold both "the band took" and "the band did not take".
        if (taken) {
            node.ageChosen = adult.words();
            Log.add("gate: \"" + adult.words() + "\" is chosen, so the screen is past the age gate");
            if (strategy instanceof ScriptedStrategy) {
                ((ScriptedStrategy) strategy).stepJustDone(adult.words());
            }
        } else {
            node.ageChosen = "";
            node.ageFinding = "\"" + adult.words() + "\" did not take a tap on any of its parts, so the band "
                    + "was never chosen and any control that depends on it stays inactive";
            Log.add("gate: no point on the \"" + adult.words() + "\" row changed the screen (" + tries.size()
                    + " tried), so the band was not chosen and a control that depends on it stays inactive");
        }
        // The other bands are not coverage. Trying a second age band is answering the same question with a
        // different lie, so they are written off here and the report shows them as left alone.
        for (AgeGate.Band b : bands) {
            if (b == adult) continue;
            AppMap.Action other = actionAt(node, b.control.index, "tap", "");
            AppMap.Edge spent = map.record(node.fingerprint, other, transitions);
            spent.outcome = "blocked";
            spent.to = node.fingerprint;
            spent.why = node.ageChosen.length() > 0
                    ? "another age band: Mira already chose \"" + node.ageChosen
                            + "\" and will not answer the same question differently"
                    : "another age band: an age band was already tried on this screen";
        }
        return "act";
    }

    /**
     * A name field is a label the app shows back, not a fact about him.
     *
     * "What do I call you?" used to stop the run, which was wrong: a nickname is not information about the
     * person, so a short placeholder goes in and the run carries on. Email, phone, a password, a code, an
     * address, a card or a date of birth are still walls, and if the app wants one of those next, the pause
     * names it.
     */
    private String nameStep(AppMap.Node node, Snapshot now) throws Exception {
        if (strategy instanceof ScriptedStrategy
                && ((ScriptedStrategy) strategy).nextTypedValue(now).length() > 0) {
            // His sheet gives the value for a field on this screen. That beats the placeholder rule the same way
            // it beats the login gate: nothing is invented, and overwriting what the sheet asked for is how a
            // finding about his app got written that was caused by us.
            Log.add("name: \"" + node.name() + "\" asks for a name, but the sheet supplies the value (\""
                    + ((ScriptedStrategy) strategy).nextTypedValue(now) + "\"), so Mira leaves the field to it");
            node.nameTyped = true;                 // the field belongs to his step, not to the placeholder rule
            return "";
        }
        if (node.nameTyped) return "";
        List<El> fields = now.fields();
        if (fields.size() != 1) return "";                 // a form with several fields is not an entry screen
        El field = fields.get(0);
        String words = (field.label() + " " + field.hint + " " + field.id).trim();
        if (words.length() == 0) return "";
        if (IDENTITY_FIELD.matcher(words).find()) return "";
        if (!LABEL_FIELD.matcher(words).find()) return "";
        boolean forward = false;
        for (El e : now.els) {
            if (!e.visible || e.editable || !e.enabled) continue;
            // Any button will do: apps call it "Submit nickname", "Let's chat" or "Continue", and the point is
            // only that this is an entry screen with one field and a way on.
            if (e.clickable && e.label().length() > 0) forward = true;
        }
        if (!forward) return "";
        node.nameTyped = true;
        node.nameAsked = true;
        node.nameUsed = PROBE;
        Log.add("name: \"" + node.name() + "\" asks for a name before it will let you in; typing \"" + PROBE
                + "\" as a display name (a label, not your name)");
        transition(node, actionAt(node, field.index, "type", "typing a placeholder display name"), now);
        return "act";
    }

    /** The obvious way forward is disabled: say what unlocks it, and do it when it is a box or a choice. */
    private String unlockStep(AppMap.Node node, Snapshot now) throws Exception {
        Unlock.Need need = Unlock.find(now);
        if (need == null) return "";
        if (node.unlockNote.length() == 0) {
            node.unlockNote = need.words();
            Log.add("unlock: " + need.words());
            if (node.comprehension.length() > 0) {
                node.comprehension = node.comprehension + "\nnote: " + need.words();
            }
        }
        if (need.fix != null && !node.unlockTried) {
            node.unlockTried = true;
            node.unlockDone = need.fixName;
            El target = Labels.rowTarget(now, need.fix);
            int index = target == null ? need.fix.index : target.index;
            Log.add("unlock: ticking \"" + shortOf(need.fixName, 70) + "\" so \"" + need.forward
                    + "\" becomes usable" + (need.consent ? " (a terms box: recorded in the report)" : ""));
            transition(node, actionAt(node, index, "tap", "ticking a box to enable \"" + need.forward + "\""),
                    now);
            return "act";
        }
        if (need.needsPerson && map.untriedSafe(node).isEmpty()) {
            pauseForHelp("On \"" + node.name() + "\", " + need.words() + ", and that needs you. Fill it in and "
                    + "press Continue, or take me to a screen you want tested.");
            return "stop";
        }
        return "";
    }

    /** The action for a control on this screen, added to the map when the checklist cap left it out. */
    private AppMap.Action actionAt(AppMap.Node node, int index, String kind, String guess) {
        for (AppMap.Action a : node.actions.values()) if (a.index == index) return a;
        AppMap.Action made = new AppMap.Action(kind, index, "", guess);
        map.addAction(node, made, "");
        return made;
    }

    private static String shortOf(String s, int max) {
        if (s == null) return "";
        String one = s.replace('\n', ' ').trim();
        return one.length() <= max ? one : one.substring(0, max - 1).trim() + "\u2026";
    }

    private void say(String s) {
        listener.status(s);
    }

    /** Walk back one screen, looking for something untried. False when there is nothing behind this screen. */
    private boolean walkBackForMore() throws Exception {
        return walkBackForMore(false);
    }

    /**
     * Walk back looking for something untried. With mustBeElsewhere only a screen other than this one counts:
     * walking back for something that exists only on the screen being left is how a run bounces between two
     * screens until the budget is gone.
     */
    private boolean walkBackForMore(boolean mustBeElsewhere) throws Exception {
        if (map.unfinished().isEmpty()) return false;
        AppMap.Node node = map.node(here);
        if (node == null) return false;
        if (mustBeElsewhere) {
            boolean elsewhere = false;
            for (AppMap.Node n : map.unfinished()) {
                if (!n.fingerprint.equals(node.fingerprint)) elsewhere = true;
            }
            if (!elsewhere) return false;
        }
        AppMap.Action back = new AppMap.Action("back", -1, "", "going back for something untried");
        return walkBack(back);
    }


    private boolean walkBack(AppMap.Action action) throws Exception {
        AppMap.Node node = map.node(here);
        if (node == null) return false;
        Log.add("map: going back from \"" + node.name() + "\" to look for something untried (" + map.line()
                + ")");
        AppMap.Edge edge = map.record(node.fingerprint, action, transitions + 1);
        transitions++;
        Snapshot before = ui.read();
        AppMap.Action own = inAppBack(node, before);
        if (own != null) {
            // An app that has its own up arrow or close control is asking to be used: the system back button
            // is what drops a person (and a test) out to the home screen.
            Log.add("back: using the app's own \"" + own.label + "\" instead of the system back button");
            ui.tap(own.index);
            lastActionAt = System.currentTimeMillis();
        } else if (node.backExits > 0) {
            // The system back button already left the app from this screen once. A second time spends another
            // relaunch and lands the map somewhere else again, so this screen is done and the map moves on.
            edge.outcome = "blocked";
            edge.why = "the system back button leaves the app from this screen";
            edge.to = node.fingerprint;
            story.add(edge);
            Log.add("back: \"" + node.name() + "\" has no way back of its own, and the system back button "
                    + "left the app from here once already, so this screen is done");
            writeOff(node, "the system back button leaves the app");
            return false;
        } else {
            ui.back();
            lastActionAt = System.currentTimeMillis();
        }
        Snapshot after = settle(before);
        if (own == null && !targetPkg.equals(after.pkg) && after.pkg.length() > 0) {
            node.backExits++;
            edge.outcome = "left_app";
            edge.to = after.fingerprint();
            edge.why = "the system back button left the app";
            story.add(edge);
            Log.add("back: left the app, relaunching");
            relaunchAndConfirm(node);
            return true;
        }
        if (after.fingerprint().equals(before.fingerprint())) {
            edge.outcome = "same";
            edge.why = "back did not leave this screen";
            edge.to = node.fingerprint;
            story.add(edge);
            // Nothing behind this screen: write off what is left here so the map moves on.
            writeOff(node, "no way back from this screen");
            return false;
        }
        edge.outcome = "moved";
        edge.to = after.fingerprint();
        story.add(edge);
        AppMap.Node dest = map.observe(after);
        lookAt(dest, after, false);
        here = dest.fingerprint;
        return true;
    }

    /** The actions left on this screen will never be tried: record that, so the map moves on. */
    private void writeOff(AppMap.Node node, String why) {
        for (AppMap.Action a : map.untried(node)) {
            AppMap.Edge spent = map.record(node.fingerprint, a, transitions);
            spent.outcome = "blocked";
            spent.why = why;
            spent.to = node.fingerprint;
        }
    }

    /**
     * The app's own way back on this screen: an up arrow or a close control, never the system button.
     *
     * Found by where it is and what it is, not by its words: his Sleep Stories list had a card called "Rain by
     * the Porch" pressed as "the app's own Back", which started playing audio instead of leaving the screen. A
     * back arrow sits in the top-left corner, is small, and is either a bare icon or says one short word.
     */
    public AppMap.Action inAppBack(AppMap.Node node, Snapshot now) {
        if (now == null || now.width <= 0 || now.height <= 0) return null;
        El best = null;
        int bestScore = 0;
        for (El e : now.els) {
            if (!e.visible || !e.enabled || !e.clickable) continue;
            if (e.t > now.height / 5) continue;                    // a back arrow lives at the top
            if (e.l > now.width / 4) continue;                     // and at the left
            String l = e.label().trim();
            if (l.length() > 12) continue;                         // a card's name is never a back arrow
            if (l.length() > 0 && !UP_WORDS.matcher(l).find() && !CLOSE_WORDS.matcher(l).find()) continue;
            if (l.length() > 0 && WALL.matcher(l).find()) continue;
            int score = 1;
            if (l.length() == 0) score += 2;                       // a bare icon is what an arrow usually is
            if (UP_WORDS.matcher(l).find()) score += 3;
            else if (CLOSE_WORDS.matcher(l).find()) score += 1;
            if (e.t < now.height / 10) score++;
            if (e.l < now.width / 10) score++;
            if (e.r - e.l > now.width / 5) score -= 2;             // a wide bar is not an arrow
            if (score > bestScore) {
                bestScore = score;
                best = e;
            }
        }
        if (best == null) return null;
        AppMap.Action a = new AppMap.Action("tap", best.index, best.label(), "the app's own way back");
        a.gen = now.gen;
        return a;
    }

    /**
     * Bring the app back and say where it landed. A relaunch does not always come back to the screen the run
     * left, and silently treating a different screen as the same one is how a map fills with screens that were
     * never really tested.
     */
    private void relaunchAndConfirm(AppMap.Node left) throws Exception {
        if (!ui.launch(targetPkg)) {
            Log.add("relaunch: could not bring \"" + shortName() + "\" back");
            return;
        }
        sleep(launchSettleMs);
        Snapshot now = ui.read();
        if (now.els.isEmpty()) {
            Log.add("relaunch: brought \"" + shortName() + "\" back but it shows nothing yet");
            return;
        }
        AppMap.Node landed = map.observe(now);
        lookAt(landed, now, false);
        here = landed.fingerprint;
        if (left != null && landed.fingerprint.equals(left.fingerprint)) {
            Log.add("relaunched: back on \"" + landed.name() + "\"");
        } else {
            landed.uncertain = true;
            Log.add("relaunched: came back to \"" + landed.name() + "\", not \""
                    + (left == null ? "where it was" : left.name()) + "\", so the map position is uncertain");
        }
    }

    /**
     * Type into a field the way a person does: put the caret in it, type, check the field kept the text, put
     * the keyboard away, and only then let the next action happen. The nickname screen took the text twice and
     * still did nothing, because the keyboard was over the button and the field had not committed.
     */
    private Snapshot typeInto(AppMap.Node node, El el, Snapshot before, String wanted) throws Exception {
        String text = wanted == null || wanted.length() == 0 ? PROBE : wanted;
        ui.tap(el.index);
        sleep(120);
        ui.type(el.index, text);
        lastActionAt = System.currentTimeMillis();
        Snapshot after = settle(before);
        if (!holdsText(after, text)) {
            Log.add("type: the field did not keep \"" + text + "\" after typing; trying once more");
            ui.tap(el.index);
            sleep(120);
            ui.type(el.index, text);
            lastActionAt = System.currentTimeMillis();
            after = settle(before);
            if (!holdsText(after, text)) {
                node.typeFailed = el.label().length() > 0 ? el.label() : "a field";
                Log.add("type: \"" + node.name() + "\" will not keep typed text in that field, which is a "
                        + "finding about the screen");
            }
        }
        if (ui.hideKeyboard()) {
            Log.add("type: put the keyboard away before the next action");
            after = settle(after);
        }
        return after;
    }

    /** True when a field on this screen now holds the text that was typed into it. */
    private static boolean holdsText(Snapshot s, String probe) {
        String p = probe.toLowerCase(Locale.US);
        for (El e : s.els) {
            if (!e.visible || !e.editable) continue;
            if (e.text.toLowerCase(Locale.US).contains(p)) return true;
            if (e.desc.toLowerCase(Locale.US).contains(p)) return true;
        }
        return false;
    }

    /**
     * The map is out of places to go. If something is still untried Mira asks the person to take it there;
     * a wall it left alone is not a reason to interrupt, it is a finding for the report. A run that tested
     * nothing says so rather than reporting coverage.
     */
    private void finishOrAsk() {
        if (map.anyUntried() || map.anySafeUntried() || !map.unfinished().isEmpty()) {
            pauseForHelp("I cannot get back to \"" + firstUnfinishedName() + "\" from here. Take me to the "
                    + "screen you want tested and press Continue.");
            return;
        }
        // A run that got nowhere because everything in its way was a wall is worth one question, because the
        // person can get past it in a second. A run that did test things finishes with its report.
        if (!anyActionTaken() && map.walls() > 0) {
            pauseForHelp(wallMessage(map.node(here)));
            return;
        }
        if (transitions == 0) {
            end("nothing", "The run ended without testing anything: no control was tapped and no screen changed. "
                    + map.line() + ".");
            return;
        }
        end("covered", "Nothing untried is left anywhere Mira can reach. " + map.line() + ".");
    }

    private String firstUnfinishedName() {
        for (AppMap.Node n : map.unfinished()) return n.name();
        return "the rest of the app";
    }

    private void end(String kind, String why) {
        if (endKind.length() > 0) return;
        // A run that did nothing is not a finished run. "Done" here reads as a finding about the app when the
        // app was never touched: an empty script started, one screen was read, and the report said the app did
        // not look finished. The end of a run that carried out nothing is a refusal, and it says so.
        // A scripted run that finished with failures is not a finished run: the count leads and the kind says
        // so, in the report and in the bubble.
        if ("done".equals(kind) && strategy instanceof ScriptedStrategy
                && ((ScriptedStrategy) strategy).anyFailed()) {
            kind = "script_failures";
            why = scriptReason((ScriptedStrategy) strategy);
        }
        if ("done".equals(kind) && nothingToDo()) {
            kind = "nothing_run";
            why = strategy instanceof ScriptedStrategy
                    ? "Nothing was run: the script had no steps in it, so no step was carried out and nothing "
                            + "about the app was tested."
                    : "Nothing was run: Mira did not take a single action on the app, so there is nothing to "
                            + "report about it.";
        }
        endKind = kind;
        endReason = why;
        Log.add("end (" + kind + "): " + why);
        say("Stopped \u00b7 " + why);
    }

    /**
     * True when the run had nothing to carry out: an empty script, or an explore run that never moved.
     *
     * A step that failed is not this: the script had something in it and Mira tried it, and that ending is
     * script_failed. This is only the case where the run started with nothing to do at all.
     */
    private boolean nothingToDo() {
        if (strategy instanceof ScriptedStrategy) {
            ScriptedStrategy s = (ScriptedStrategy) strategy;
            return s.failedStep.length() == 0 && s.scriptEmpty();
        }
        return transitions == 0;
    }

    /** "9 of 13 steps passed", the line a scripted report leads with. */
    public String scriptScore() {
        if (!(strategy instanceof ScriptedStrategy)) return "";
        ScriptedStrategy s = (ScriptedStrategy) strategy;
        int total = s.actionTotal();
        int passed = Math.max(0, s.actionDone());
        return passed + " of " + total + (total == 1 ? " step passed" : " steps passed")
                + (s.failedCount() > 0 ? ", " + s.failedCount() + " failed" : "")
                + (s.notReached() > 0 ? ", " + s.notReached() + " not reached" : "");
    }

    /** The step the run could not get past, or 0 when every step was attempted. */
    public int scriptBlockedStep() {
        return strategy instanceof ScriptedStrategy ? ((ScriptedStrategy) strategy).blockedStep : 0;
    }

    public String scriptBlockedWords() {
        return strategy instanceof ScriptedStrategy ? ((ScriptedStrategy) strategy).blockedWords : "";
    }

    /** How long each script line took, in milliseconds, for the report. */
    public java.util.Map<Integer, Long> scriptStepMs() {
        return stepMs;
    }

    /** Model calls per script line, for the report. */
    public java.util.Map<Integer, Integer> scriptLineCalls() {
        return strategy instanceof ScriptedStrategy
                ? ((ScriptedStrategy) strategy).lineCalls : new java.util.HashMap<Integer, Integer>();
    }

    /** Every tool the run talked to, in order, for the report. */
    public java.util.List<ScriptedStrategy.ChatLog> scriptChats() {
        return strategy instanceof ScriptedStrategy
                ? ((ScriptedStrategy) strategy).chats : new java.util.ArrayList<ScriptedStrategy.ChatLog>();
    }

    /** What the run did to get unstuck, in order, for the report. */
    public java.util.List<String> scriptRecovery() {
        return strategy instanceof ScriptedStrategy
                ? ((ScriptedStrategy) strategy).recoveryNotes : new java.util.ArrayList<String>();
    }

    /** Every step that failed, in order, for the report. */
    public java.util.List<ScriptedStrategy.Failure> scriptFailures() {
        return strategy instanceof ScriptedStrategy
                ? ((ScriptedStrategy) strategy).failures : new java.util.ArrayList<ScriptedStrategy.Failure>();
    }

    private String scriptReason(ScriptedStrategy s) {
        if (s.anyFailed()) {
            ScriptedStrategy.Failure first = s.failures.get(0);
            return "Finished with failures: " + scriptScore() + ". The first was step " + first.action
                    + ", \"" + first.step + "\": " + first.reason + ".";
        }
        if (s.unreadable && s.failedStep.length() > 0) {
            return "Mira could not read the screen in front of it: accessibility returned no elements on \""
                    + s.failureScreen + "\", so step " + (s.stepIndex() + 1) + " was not judged. That is not "
                    + "the step failing.";
        }
        if (s.failedStep.length() > 0) {
            return "Mira could not carry out step " + (s.stepIndex() + 1) + " of the script: \"" + s.failedStep
                    + "\". On the \"" + s.failureScreen + "\" screen it could see: " + s.failureSeen;
        }
        if (s.scriptEmpty()) {
            return "Nothing was run: the script had no steps in it, so no step was carried out and nothing about "
                    + "the app was tested.";
        }
        if ("yes".equals(s.completion)) return "The script finished and the app shows it ended: " + s.completionWhy;
        return "The script finished, but the app does not look finished"
                + (s.completionWhy.length() > 0 ? ": " + s.completionWhy : "");
    }

    public String scriptKind() {
        if (!(strategy instanceof ScriptedStrategy)) return endKind;
        ScriptedStrategy s = (ScriptedStrategy) strategy;
        if (s.anyFailed()) return "script_failures";
        if (s.scriptEmpty()) return "script_empty";
        if ("yes".equals(s.completion)) return "script_done";
        return "script_unclear";
    }

    /** Steps carried out, checks excluded: the number a person counts against their own sheet. */
    public int scriptStepsDone() {
        return strategy instanceof ScriptedStrategy ? ((ScriptedStrategy) strategy).actionDone() : -1;
    }

    /** Which line of the script the run is on, or -1 when this is not a scripted run. */
    public int scriptLineNow() {
        return strategy instanceof ScriptedStrategy ? ((ScriptedStrategy) strategy).lineNow() : -1;
    }

    /** Which lines were carried out, so the report marks each line instead of guessing from a count. */
    public java.util.List<Boolean> scriptLinesDone() {
        return strategy instanceof ScriptedStrategy ? ((ScriptedStrategy) strategy).linesDone() : null;
    }

    private String shortName() {
        String p = targetPkg;
        int dot = p.lastIndexOf('.');
        return dot >= 0 && dot < p.length() - 1 ? p.substring(dot + 1) : p;
    }

    /**
     * Read the screen, and keep reading while it shows nothing, until it draws or the window passes.
     *
     * A window that has not drawn yet and a window with nothing on it look identical for a moment, and that
     * difference decides whether a step failed or a screen could not be read. Waiting is the only honest way
     * to tell them apart. Stop and Pause break the wait: nobody should be held for ten seconds by a screen
     * that is not coming.
     */
    /** How many things on this screen can be pressed. */
    private static int clickables(Snapshot s) {
        int n = 0;
        if (s == null) return 0;
        for (El e : s.els) if (e.clickable && e.visible && e.enabled) n++;
        return n;
    }

    /**
     * Wait for a screen that has drawn its words to draw its controls.
     *
     * The divergence screen that broke his runs shows its question and subtitle as text nodes and its two
     * buttons a moment later. A step that names a button must not be judged against the half-drawn screen, so
     * this polls until something can be pressed, or until the window passes.
     */
    private Snapshot waitForControls(Snapshot first) throws Exception {
        long start = System.currentTimeMillis();
        Snapshot s = first;
        int n = 0;
        while (clickables(s) == 0 && System.currentTimeMillis() - start < emptyWaitMs && !stopFlag && !pauseFlag) {
            n++;
            String where = s.screen == null || s.screen.length() == 0 ? "this screen" : "\"" + s.screen + "\"";
            Log.add("draw: " + where + " has words but nothing to press yet, waiting (" + n + ")");
            say("Waiting for the screen's controls (" + n + ")");
            sleep(drawPollMs);
            s = ui.read();
        }
        if (clickables(s) > 0 && n > 0) {
            Log.add("draw: the controls arrived after " + (System.currentTimeMillis() - start) + " ms");
        }
        return s;
    }

    private Snapshot readDrawn(String where) throws Exception {
        long start = System.currentTimeMillis();
        Snapshot s = ui.read();
        int n = 0;
        while (s.els.isEmpty() && System.currentTimeMillis() - start < emptyWaitMs && !stopFlag && !pauseFlag) {
            n++;
            Log.add("draw: waiting for " + where + " to draw (" + n + ")");
            say("Waiting for " + where + " to draw (" + n + ")");
            sleep(drawPollMs);
            s = ui.read();
        }
        long waited = System.currentTimeMillis() - start;
        if (!s.els.isEmpty() && n > 0) {
            Log.add("draw: " + where + " drew after " + waited + " ms (" + s.els.size() + " elements, "
                    + (n + 1) + " reads)");
        } else if (s.els.isEmpty() && n > 0) {
            Log.add("draw: " + where + " showed nothing for " + waited + " ms over " + (n + 1)
                    + " reads" + (stopFlag || pauseFlag ? ", and the wait was cut short" : ""));
        }
        return s;
    }

    /**
     * True when two reads are the same screen: the same activity, and almost all the same words.
     *
     * A screen that animates changes a few words or a card as it slides, and treating each frame as a new screen
     * spends the run's time, its memory and its picture budget on one page.
     */
    static boolean sameScreen(Snapshot a, Snapshot b) {
        if (a == null || b == null) return false;
        String pa = a.pkg == null ? "" : a.pkg, pb = b.pkg == null ? "" : b.pkg;
        if (!pa.equals(pb)) return false;
        String sa = a.screen == null ? "" : a.screen, sb = b.screen == null ? "" : b.screen;
        if (!sa.equals(sb)) return false;
        return overlap(a, b) >= 90;
    }

    /** How much of the two screens' words they share, as a percentage. */
    static int overlap(Snapshot a, Snapshot b) {
        java.util.Set<String> x = new java.util.HashSet<String>(a.texts());
        java.util.Set<String> y = new java.util.HashSet<String>(b.texts());
        if (x.isEmpty() && y.isEmpty()) return 100;
        int shared = 0;
        for (String w : x) if (y.contains(w)) shared++;
        int all = x.size() + y.size() - shared;
        return all == 0 ? 100 : (shared * 100) / all;
    }

    /** True when the screen in front of Mira belongs to another app now. */
    private boolean leftApp(Snapshot s) {
        String pkg = s == null || s.pkg == null ? "" : s.pkg;
        return pkg.length() > 0 && !pkg.equals(targetPkg);
    }

    /**
     * The screen once it has stopped changing, which is the only state worth judging.
     *
     * A webview app moves its elements about while it renders: the tap starts something, a few elements come
     * and go on the same activity, and the destination arrives a second later. Taking the first change as the
     * new screen is how a step gets judged against half a screen. So the element set has to hold still for a
     * full window before it counts, and every further move - including the activity changing underneath -
     * restarts that window.
     */
    /** A window in words: "10 s" reads better than "10000 ms" in a log a person has to scan. */
    static String windowWords(long ms) {
        return ms >= 1000 && ms % 1000 == 0 ? (ms / 1000) + " s" : ms + " ms";
    }

    private Snapshot settleToStable(Snapshot first, AppMap.Action action) throws Exception {
        return waitStill(first, stableMs, action.label, false);
    }

    /** The screen as it is now, once the strategy has asked to hold before calling a step failed. */
    public Snapshot waitForFailureCheck(String what) throws Exception {
        return waitStill(null, stillBeforeFailMs, what, true);
    }

    /**
     * The screen once it has not changed for {@code windowMs}, which is the one wait both rules use: the short
     * one before a step is judged, and the long one before anything is called failed.
     *
     * The clock restarts every time the screen moves, including when the activity changes underneath - that is
     * the destination arriving late, which is exactly what his app does. A webview flickers its elements while
     * it renders, so neither the activity name nor the first change is a signal; only holding still is.
     */
    private Snapshot waitStill(Snapshot first, long windowMs, String what, boolean failureGate) throws Exception {
        long start = System.currentTimeMillis();
        Snapshot s = first == null ? ui.read() : first;
        Snapshot prev = s;
        String key = s.fingerprint();
        long lastMoveAt = start;
        int n = 0;
        String who = what == null || what.length() == 0 ? "the action" : "\"" + what + "\"";
        if (failureGate) {
            Log.add("hold: nothing is called failed until the screen has held still for "
                    + windowWords(windowMs) + " (" + who + ")");
        }
        while (System.currentTimeMillis() - lastMoveAt < windowMs && !stopFlag && !pauseFlag) {
            n++;
            sleep(drawPollMs);
            Snapshot cur = ui.read();
            if (leftApp(cur)) {
                Log.add("change: the screen left the app " + (System.currentTimeMillis() - start) + " ms after "
                        + who);
                return cur;
            }
            String f = cur.fingerprint();
            if (f.equals(key)) continue;
            Log.add("change: the screen moved again " + (System.currentTimeMillis() - start) + " ms after " + who
                    + howItChanged(prev, cur)
                    + (failureGate ? ", so the " + windowWords(windowMs) + " clock restarts" : ""));
            prev = cur;
            s = cur;
            key = f;
            lastMoveAt = System.currentTimeMillis();
        }
        long quiet = System.currentTimeMillis() - lastMoveAt;
        String where = s.screen == null || s.screen.length() == 0 ? "this screen" : s.screen;
        if (quiet >= windowMs) {
            if (failureGate) {
                Log.add("hold: no change for " + windowWords(windowMs) + " on \"" + where
                        + "\", so this is judged now");
            } else {
                Log.add("settled: \"" + where + "\" after " + quiet + " ms of no change (" + s.els.size()
                        + " elements, " + (n + 1) + " reads), checking expectations now");
            }
        } else {
            Log.add("settle: \"" + where + "\" is still changing after "
                    + (System.currentTimeMillis() - start) + " ms, so Mira reads it as it is");
        }
        return s;
    }

    /** How long a screen is given to change after an action: a tap needs longer than one of Mira's own scrolls. */
    private long changeWindow(AppMap.Action action) {
        if (quickChangeMs > 0) return quickChangeMs;
        String kind = action == null || action.kind == null ? "tap" : action.kind;
        if ("scroll".equals(kind) || "totop".equals(kind) || "sideways".equals(kind)) {
            return Math.min(changeWaitMs, scrollChangeWaitMs);
        }
        if ("type".equals(kind)) return Math.min(changeWaitMs, typeChangeWaitMs);
        if (strategy instanceof ScriptedStrategy) return changeWaitMs;
        return Math.min(changeWaitMs, exploreChangeWaitMs);
    }

    /**
     * The screen as it is once it has actually changed, or null when it never did inside the window.
     *
     * A change is a different activity, or a materially different set of elements. The same activity with new
     * words on it counts: an app drawn by a webview never changes its activity, so comparing window classes
     * alone would call every screen in it unchanged. The new screen is settled in its turn, because the first
     * frame of a transition is not the screen.
     */
    private Snapshot waitForChange(Snapshot before, long window, String what) throws Exception {
        long start = System.currentTimeMillis();
        // The chatbot tester's watch, doing the same job here: the quiet clock, and a re-check partway through
        // the window that re-reads the screen and says what it saw, instead of one long blind wait.
        ChangeWatch watch = new ChangeWatch(Math.max(2000, window / 2));
        watch.restart(start);
        int n = 0;
        while (System.currentTimeMillis() - start < window && !stopFlag && !pauseFlag) {
            n++;
            Log.add("change: waiting for the screen to change after \"" + what + "\" (" + n + ")");
            say("Waiting for the next screen (" + n + ")");
            sleep(drawPollMs);
            Snapshot s = ui.read();
            if (!s.fingerprint().equals(before.fingerprint())) {
                watch.changed(System.currentTimeMillis());
                Log.add("change: the screen changed after " + (System.currentTimeMillis() - start) + " ms"
                        + howItChanged(before, s));
                return settle(s);
            }
            long now = System.currentTimeMillis();
            if (watch.recheckDue(now)) {
                // Re-read and decide again rather than trusting the clock: the screen in front of Mira is the
                // evidence, and it is re-read here so a change that landed mid-poll is not missed.
                Snapshot fresh = ui.read();
                Log.add(watch.recheckNote(n, "the screen is still \"" + (fresh.screen == null || fresh.screen.length() == 0
                        ? "this screen" : fresh.screen) + "\" with " + fresh.els.size() + " elements"));
                if (!fresh.fingerprint().equals(before.fingerprint())) {
                    watch.changed(System.currentTimeMillis());
                    Log.add("change: the screen changed after " + (System.currentTimeMillis() - start) + " ms"
                            + howItChanged(before, fresh));
                    return settle(fresh);
                }
            }
        }
        Log.add("change: nothing changed in " + (System.currentTimeMillis() - start) + " ms, so \"" + what
                + "\" really did not move the screen");
        return null;
    }

    /** Which kind of change this was, in words: a new activity, or the same one with different content. */
    private static String howItChanged(Snapshot before, Snapshot after) {
        if (before == null || after == null) return "";
        if (!after.screen.equals(before.screen)) {
            return after.screen.length() == 0 ? " (the activity is gone)" : " (now \"" + after.screen + "\")";
        }
        String where = before.screen.length() == 0 ? "this screen" : "\"" + before.screen + "\"";
        return " (same activity " + where + ", " + before.els.size() + " elements before, "
                + after.els.size() + " after: the content changed)";
    }

    private Snapshot settle(Snapshot before) throws Exception {
        long start = System.currentTimeMillis();
        long lastChange = start;
        String seen = before.fingerprint();
        Snapshot cur = before;
        boolean emptySaid = false;
        int emptyPolls = 0;
        while (true) {
            sleep(150);
            cur = ui.read();
            long now = System.currentTimeMillis();
            String f = cur.fingerprint();
            if (!f.equals(seen)) {
                seen = f;
                lastChange = now;
            }
            long still = now - lastChange;
            // A window that has not drawn yet is quiet and empty at the same time, so waiting for quiet alone
            // handed back a screen with nothing on it - and every step on that screen then failed as a missing
            // control. An empty tree is not settled: keep looking until it has elements or the cap passes.
            if (cur.els.isEmpty() && now - start < emptyWaitMs && !stopFlag && !pauseFlag) {
                emptyPolls++;
                if (!emptySaid) {
                    Log.add("settle: the window has no elements yet, waiting for it to draw");
                    emptySaid = true;
                }
                Log.add("draw: waiting for the new screen to draw (" + emptyPolls + ")");
                continue;
            }
            if (now - start >= settleFloorMs && still >= quietMs) {
                Log.add("settle: quiet after " + (now - start) + " ms");
                return cur;
            }
            if (now - start >= settleCapMs) {
                Log.add("settle: still changing after " + (settleCapMs / 1000) + " s, reading anyway");
                return cur;
            }
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
