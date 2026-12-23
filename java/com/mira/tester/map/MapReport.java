package com.mira.tester.map;

import com.mira.tester.audit.Script;
import com.mira.tester.audit.Step;
import com.mira.tester.audit.Steps;

import java.util.ArrayList;
import java.util.List;

/**
 * The report, built from the map.
 *
 * This is not a conversation review. It says what the run covered, what it never reached, where it got stuck,
 * and where the app misled it, all read off the graph. The transition list is an appendix at the end, because
 * the map is the product and the walk is only the evidence for it.
 */
public final class MapReport {

    private MapReport() {
    }

    public static String build(Tester t, String appName, boolean scripted, Script script) {
        return build(t, null, appName, scripted, script, null);
    }

    /**
     * His two lines, at the top of every report: what the run used, and what that came to for the model it ran.
     *
     * They live here rather than in one builder because 1.1.79 put them in the steps report only, so an explore
     * run showed no cost at all - which is exactly what he reported at 1:32 PM on 22 Dec. A run that made no
     * model call still prints them, as zero, so "no cost" can never again mean "no lines".
     */
    private static void runLine(StringBuilder b, Tester t) {
        if (t == null || t.runId == null || t.runId.trim().length() == 0) return;
        b.append("Run ").append(t.runId.trim()).append('\n').append('\n');
    }

    private static void costLines(StringBuilder b) {
        b.append("Approx tokens used: ").append(com.mira.tester.core.Usage.number(
                com.mira.tester.core.Usage.total()))
                .append(" (").append(com.mira.tester.core.Usage.number(com.mira.tester.core.Usage.in()))
                .append(" in, ").append(com.mira.tester.core.Usage.number(com.mira.tester.core.Usage.out()))
                .append(" out, ").append(com.mira.tester.core.Usage.calls())
                .append(com.mira.tester.core.Usage.calls() == 1 ? " call" : " calls").append(")\n");
        b.append("Approx cost: ");
        if (com.mira.tester.core.Usage.calls() == 0) {
            // A run of taps and checks calls nothing, so there is no model to price it against. Saying that is
            // better than a rupee figure attached to a model that never ran.
            b.append(com.mira.tester.core.Prices.rupees(0)).append(" (no model calls this run)");
        } else {
            b.append(com.mira.tester.core.Prices.words(com.mira.tester.core.Usage.model(),
                    com.mira.tester.core.Usage.in(), com.mira.tester.core.Usage.out()));
        }
        b.append('\n').append('\n');
    }

    /** A sheet run also says which of his cases passed, so he does not have to count steps to find out. */
    public static String build(Tester t, String appName, boolean scripted, Script script,
                               java.util.List<com.mira.tester.audit.Cases.Band> bands) {
        return build(t, null, appName, scripted, script, bands);
    }

    public static String build(Tester t, String product, String appName, boolean scripted, Script script) {
        return build(t, product, appName, scripted, script, null);
    }

    public static String build(Tester t, String product, String appName, boolean scripted, Script script,
                               java.util.List<com.mira.tester.audit.Cases.Band> bands) {
        if (scripted) return steps(t, product, appName, script, bands);
        AppMap map = t.map;
        StringBuilder b = new StringBuilder();
        b.append("# ").append(product == null || product.length() == 0 ? "Mira" : product)
                .append(" \u00b7 ").append(appName).append('\n');
        b.append(scripted ? "scripted run\n\n" : "first-time exploration\n\n");
        runLine(b, t);
        costLines(b);
        names = map.names();
        // The verdict leads, in one sentence, before any map: this is the line a person repeats to someone else.
        if (!scripted) b.append(verdict(t)).append("\n\n");
        glance(b, t);
        // The map comes first: it is the product. The text points sit beneath it, then the walk.
        b.append("## Mind map\n");
        b.append("```\n").append(mindMap(t)).append("```\n\n");
        b.append("Every screen is a node with its own checklist: tested and untested elements are listed on it, "
                + "\u26a0 marks a control that promised somewhere else, \u26d4 a wall left alone, and dead marks "
                + "a screen with nothing to act on.\n\n");
        int shared = map.sharedNav().size();
        if (shared > 0) {
            b.append("The site's own nav and footer (").append(shared).append(" controls) are the same on every "
                    + "page, so they are counted once here rather than on every box.\n\n");
        }
        exploration(b, t);
        coverage(b, map, t);
        b.append("## The map\n");
        names = map.names();
        for (AppMap.Node n : map.nodes()) {
            int tried = 0;
            for (AppMap.Action a : n.actions.values()) if (map.tried(n.fingerprint, a.key)) tried++;
            b.append("- **").append(named(n)).append("** \u00b7 ").append(tried).append(" of ")
                    .append(n.actions.size()).append(" actions tried \u00b7 ");
            List<AppMap.Edge> out = map.edgesFrom(n.fingerprint);
            if (out.isEmpty()) {
                b.append("no way on found");
            } else {
                int moved = 0;
                for (AppMap.Edge e : out) if (e.navigated()) moved++;
                b.append(moved).append(" leading somewhere");
                if (map.deadEnds().contains(n)) b.append(", nothing to act on");
            }
            b.append('\n');
        }
        b.append('\n');
        b.append("## Appendix: the walk\n");
        List<String> story = t.storyLines();
        if (story.isEmpty()) {
            b.append("(no transitions were recorded)\n");
        } else {
            for (String s : story) b.append(s).append('\n');
        }
        return b.toString();
    }

    /**
     * The mind map: every screen a node, every tested action a branch, drawn as a tree so it survives as text.
     * Screens are grouped by the app's own name for them, so two states of one screen sit together.
     */
    /**
     * The report at a glance: how much of the app it reached, what it could not get past, and what that leaves
     * unknown. A report is read in a couple of minutes, and this is the part a person acts on.
     */
    private static void glance(StringBuilder b, Tester t) {
        AppMap map = t.map;
        int screens = map.nodes().size();
        int tried = 0, total = 0, untried = 0;
        for (AppMap.Node n : map.nodes()) {
            total += n.actions.size();
            for (AppMap.Action a : n.actions.values()) if (map.tried(n.fingerprint, a.key)) tried++;
            untried += map.untried(n).size();
        }
        b.append("## At a glance\n");
        b.append("- Reached ").append(screens).append(screens == 1 ? " screen" : " screens")
                .append(" and tried ").append(tried).append(" of ").append(total).append(" controls.\n");
        String stop = stopLine(t);
        if (stop.length() > 0) b.append("- ").append(stop).append('\n');
        if (untried == 0) {
            b.append("- Nothing it could reach is left untried.\n");
        } else {
            b.append("- ").append(untried).append(untried == 1 ? " control is" : " controls are")
                    .append(" still untried");
            List<String> where = new ArrayList<String>();
            List<String> names = new ArrayList<String>();
            for (AppMap.Node n : map.unfinished()) {
                where.add("\"" + named(n) + "\"");
                for (AppMap.Action a : map.untried(n)) {
                    String label = a.label == null || a.label.length() == 0 ? "(no label)" : a.label;
                    String one = "\"" + label + "\" on \"" + named(n) + "\"";
                    if (!names.contains(one)) names.add(one);
                }
            }
            if (!names.isEmpty() && names.size() <= 4) {
                // Naming the control is the point: "1 control is still untried" is a number with no handle on
                // it, and the person reading cannot act on a number.
                b.append(": ");
                for (int i = 0; i < names.size(); i++) {
                    if (i > 0) b.append(i == names.size() - 1 ? " and " : ", ");
                    b.append(names.get(i));
                }
                b.append('.');
            } else if (where.isEmpty()) {
                b.append('.');
            } else {
                b.append(" on ");
                for (int i = 0; i < where.size() && i < 3; i++) {
                    if (i > 0) b.append(", ");
                    b.append(where.get(i));
                }
                if (where.size() > 3) b.append(" and ").append(where.size() - 3).append(" more");
                b.append('.');
            }
            b.append('\n');
        }
        String unknown = unknownLine(t, untried);
        if (unknown.length() > 0) b.append("- ").append(unknown).append('\n');
        b.append('\n');
    }

    /** What stopped the run, in one line a person can act on. */
    private static String stopLine(Tester t) {
        AppMap map = t.map;
        if (t.helpNeeded && t.helpReason.length() > 0) {
            return "It is waiting for you: " + firstSentence(withoutLead(t.helpReason));
        }
        AppMap.Node wall = null;
        for (AppMap.Node n : map.nodes()) {
            if (n.gated.length() > 0 && n.gatedSkip.length() == 0) wall = n;
        }
        if (wall != null) {
            return "It could not get past \"" + named(wall) + "\", which asks for " + wall.gated
                    + ". Mira never types that, so everything behind it is unknown.";
        }
        if ("age_gate".equals(t.endKind)) {
            return "It stopped at an age gate that offers only minors' bands, rather than answer as a minor.";
        }
        if ("time".equals(t.endKind)) return "The clock ran out before the map was finished.";
        if ("budget".equals(t.endKind)) return "It reached the limit of actions for one run.";
        if ("covered".equals(t.endKind)) {
            // A run can finish with one control left on purpose: a gate field it will not type into. Saying
            // "nothing was left untried" next to "1 control is still untried" is the report contradicting itself.
            return map.anyUntried()
                    ? "It finished: nothing is left that Mira is willing to try."
                    : "It finished: nothing it could reach was left untried.";
        }
        if ("left_app".equals(t.endKind)) return "It could not get back into the app.";
        if ("nothing_run".equals(t.endKind)) {
            return "Nothing was run: there were no steps to follow, so nothing about the app was tested.";
        }
        if (t.endReason != null && t.endReason.length() > 0) return firstSentence(t.endReason);
        return "";
    }

    /** "1.4 s" for a step, or "" when the step never ran. */
    private static String timeWords(java.util.Map<Integer, Long> ms, int line) {
        if (ms == null) return "";
        Long took = ms.get(line);
        if (took == null || took <= 0) return "";
        long v = took;
        if (v < 1000) return v + " ms";
        return String.format(java.util.Locale.US, "%.1f s", v / 1000.0);
    }

    /**
     * How much of a steps run needed the model.
     *
     * A written step - tap Continue, expect Welcome - is resolved on the phone: the control is found by its
     * words, tapped, the screen waited for, the text matched. The only model calls in a steps run are the
     * end-of-flow judgement, each turn of a tool that is talked to, and the way-home question when the ladder
     * gets that far. Saying that in the report is what stops the next person believing every step costs a call.
     */
    private static String noModelLine(Tester t, Script script) {
        java.util.Map<Integer, Integer> calls = t.scriptLineCalls();
        int steps = 0, withCalls = 0;
        for (int i = 0; script != null && i < script.size(); i++) {
            if (Step.of(script.step(i)).kind == Step.Kind.EXPECT) continue;
            steps++;
            if (calls != null && calls.get(i) != null && calls.get(i) > 0) withCalls++;
        }
        if (steps == 0) return "";
        int total = 0;
        if (calls != null) for (Integer n : calls.values()) if (n != null) total += n;
        StringBuilder b = new StringBuilder();
        b.append("Model calls: ").append(total).append(" for the whole run \u00b7 ");
        b.append(steps - withCalls).append(" of ").append(steps).append(" steps ran with no model call");
        if (withCalls > 0) {
            b.append(" (the rest talked to a tool or asked the way home)");
        }
        b.append('.');
        return b.toString();
    }

    /** What is still not known, said plainly: an untried control is a thing nobody has seen the other side of. */
    private static String unknownLine(Tester t, int untried) {
        if (untried == 0) return "";
        AppMap.Node wall = null;
        for (AppMap.Node n : t.map.nodes()) {
            if (n.gated.length() > 0 && n.gatedSkip.length() == 0) wall = n;
        }
        StringBuilder b = new StringBuilder("What you still do not know: what the ");
        b.append(untried).append(untried == 1 ? " untried control does" : " untried controls do");
        if (wall != null) b.append(", and everything past \"").append(named(wall)).append("\"");
        b.append('.');
        return b.toString();
    }

    /** Drop the pause's own opening, so the glance line does not say "waiting for you: this needs you". */
    private static String withoutLead(String s) {
        String one = s == null ? "" : s.trim();
        for (String lead : new String[]{"This screen needs you: ", "Needs you: "}) {
            if (one.startsWith(lead)) return one.substring(lead.length()).trim();
        }
        return one;
    }

    /** The first sentence of a longer explanation, for a line that has to stay one line. */
    private static String firstSentence(String s) {
        if (s == null) return "";
        String one = s.replace('\n', ' ').trim();
        int dot = one.indexOf(". ");
        if (dot > 40 && dot < 200) return one.substring(0, dot + 1);
        return one.length() <= 180 ? one : one.substring(0, 177).trim() + "\u2026";
    }

    static String mindMap(Tester t) {
        AppMap map = t.map;
        names = map.names();
        StringBuilder b = new StringBuilder();
        AppMap.Node root = map.node(t.startScreen.length() > 0 ? t.startScreen : "");
        AppMap.Node first = root;
        if (first == null) {
            // the start screen is the one with no incoming edge, else the first seen
            java.util.Set<String> reached = new java.util.HashSet<String>();
            for (AppMap.Edge e : map.edges()) if (e.navigated()) reached.add(e.to);
            for (AppMap.Node n : map.nodes()) if (!reached.contains(n.fingerprint)) {
                first = n;
                break;
            }
            if (first == null && !map.nodes().isEmpty()) first = map.nodes().get(0);
        }
        if (first == null) return "(nothing was seen)\n";
        java.util.Set<String> drawn = new java.util.LinkedHashSet<String>();
        draw(b, map, first, "", true, drawn, 0);
        // any screen not reachable from the start is still worth showing
        for (AppMap.Node n : map.nodes()) {
            if (drawn.contains(n.fingerprint)) continue;
            b.append("\n").append(n.name()).append(" (reached another way)\n");
            draw(b, map, n, "", true, drawn, 1);
        }
        return b.toString();
    }

    /** The names of this report's screens, so two screens of the same name stay apart. */
    private static java.util.Map<String, String> names = new java.util.HashMap<String, String>();

    private static String named(AppMap.Node n) {
        String s = names.get(n.fingerprint);
        return s == null ? n.name() : s;
    }

    private static void draw(StringBuilder b, AppMap map, AppMap.Node node, String prefix, boolean last,
                             java.util.Set<String> drawn, int depth) {
        if (node == null || depth > 6 || drawn.contains(node.fingerprint)) return;
        drawn.add(node.fingerprint);
        if (depth > 0) {
            b.append(prefix).append(last ? "\u2514\u2500\u2500 " : "\u251c\u2500\u2500 ");
        }
        b.append(named(node));
        int tested = 0;
        for (AppMap.Action a : node.actions.values()) if (map.tried(node.fingerprint, a.key)) tested++;
        b.append("  [").append(tested).append('/').append(node.actions.size()).append(" tested]");
        int inContent = 0;
        for (String k : node.actions.keySet()) {
            String r = node.regions.get(k);
            if (r == null || r.length() == 0 || "content".equals(r)) inContent++;
        }
        int contentTotal = Math.max(node.contentTotal, inContent);
        if (contentTotal > inContent) {
            b.append("  (first ").append(inContent).append(" of ").append(held(contentTotal))
                    .append(" in the content");
            int own = map.ownNav(node);
            if (own > 0) b.append(", ").append(own).append(" of its own in the nav");
            if (node.footerTotal > 0) b.append(", ").append(node.footerTotal).append(" in the footer");
            b.append(')');
        } else {
            int own = map.ownNav(node);
            if (own > 0) b.append("  (").append(own).append(" in the nav)");
        }
        if (map.deadEnds().contains(node)) b.append("  dead");
        b.append('\n');
        List<AppMap.Edge> children = new ArrayList<AppMap.Edge>();
        java.util.Set<String> seenBranch = new java.util.HashSet<String>();
        for (AppMap.Edge e : map.edgesFrom(node.fingerprint)) {
            // One branch per control per destination: a control tapped twice is one branch, not two, or the
            // tree repeats itself and stops being a map.
            if (!e.navigated() || e.to.equals(node.fingerprint)) continue;
            if ("back".equals(e.action.kind)) continue;      // going back is not a control on this screen
            if (!seenBranch.add(e.action.key + "\u2192" + e.to)) continue;
            children.add(e);
        }
        List<AppMap.Action> untested = new ArrayList<AppMap.Action>();
        for (AppMap.Action a : node.actions.values()) {
            if (!map.tried(node.fingerprint, a.key)) untested.add(a);
        }
        String childPrefix = depth == 0 ? "" : prefix + (last ? "    " : "\u2502   ");
        int shownUntested = Math.min(untested.size(), 8);
        boolean more = untested.size() > shownUntested;
        int total = shownUntested + (more ? 1 : 0) + Math.min(children.size(), 9);
        int drawnItems = 0;
        int u = 0;
        for (AppMap.Action a : untested) {
            if (u++ >= shownUntested) break;
            drawnItems++;
            b.append(childPrefix).append(drawnItems == total ? "\u2514\u2500\u2500 " : "\u251c\u2500\u2500 ")
                    .append("\u2717 \"").append(a.label).append("\" untested")
                    .append(a.oneWay ? " (one-way, held to the end)" : "").append('\n');
        }
        if (more) {
            drawnItems++;
            b.append(childPrefix).append(drawnItems == total ? "\u2514\u2500\u2500 " : "\u251c\u2500\u2500 ")
                    .append("and ").append(untested.size() - shownUntested).append(" more untested\n");
        }
        for (AppMap.Edge e : children) {
            drawnItems++;
            if (drawnItems > total) {
                b.append(childPrefix).append("\u2514\u2500\u2500 and more\n");
                break;
            }
            AppMap.Node dest = map.node(e.to);
            String mark = e.misleading ? " \u26a0" : "";
            if ("wall".equals(e.outcome)) mark = " \u26d4";
            boolean lastItem = drawnItems == total;
            b.append(childPrefix).append(lastItem ? "\u2514\u2500\u2500 " : "\u251c\u2500\u2500 ")
                    .append('"').append(e.action.label.length() == 0 ? "(no label)" : e.action.label).append('"')
                    .append(" \u2192 ").append(dest == null ? "?" : named(dest)).append(mark).append('\n');
            draw(b, map, dest, childPrefix + (lastItem ? "    " : "\u2502   "), true, drawn, depth + 1);
        }
    }

    private static void exploration(StringBuilder b, Tester t) {
        AppMap map = t.map;
        java.util.Set<String> saidOnce = new java.util.HashSet<String>();
        List<String> stuck = new ArrayList<String>();
        for (AppMap.Node n : map.deadEnds()) {
            stuck.add("\"" + named(n) + "\" has nothing to act on: no button, no field, no list to move.");
        }
        for (AppMap.Node n : map.onlyLeadsBack()) {
            stuck.add("\"" + named(n) + "\" only leads back to screens already seen.");
        }
        for (AppMap.Edge e : map.edges()) {
            if ("same".equals(e.outcome) && "tap".equals(e.action.kind)) {
                AppMap.Node from = map.node(e.from);
                stuck.add("Tapping \"" + e.action.label + "\" on \"" + (from == null ? "?" : named(from))
                        + "\" did nothing.");
            }
        }
        b.append("## Where it got stuck\n");
        if (stuck.isEmpty()) {
            b.append("Nowhere: every screen it reached had a way on.\n\n");
        } else {
            int n = 0;
            for (String s : stuck) {
                if (n++ >= 6) break;
                if (!saidOnce.add(s)) continue;
                b.append("- ").append(s).append('\n');
            }
            b.append('\n');
        }

        List<String> misled = new ArrayList<String>();
        for (AppMap.Edge e : map.edges()) {
            if (!e.misleading) continue;
            AppMap.Node from = map.node(e.from);
            AppMap.Node to = map.node(e.to);
            misled.add("\"" + e.action.label + "\" on \"" + (from == null ? "?" : from.name())
                    + "\" looked like it would go somewhere else: " + e.expectation
                    + (to == null ? "" : ". It landed on \"" + to.name() + "\"") + ".");
        }
        java.util.List<AppMap.Node> gates = new java.util.ArrayList<AppMap.Node>();
        for (AppMap.Node n : map.nodes()) if (n.gated.length() > 0) gates.add(n);
        if (!gates.isEmpty()) {
            b.append("## Where the app gates you\n");
            for (AppMap.Node n : gates) {
                b.append("- \"").append(named(n)).append("\" asks for ").append(n.gated);
                if (n.gatedSkip.length() > 0) {
                    b.append("; there was a \"").append(n.gatedSkip).append("\" and Mira took it, so the app "
                            + "can be used without it.\n");
                } else {
                    b.append("; there is no way past it on that screen, so everything behind it is unknown.\n");
                }
            }
            b.append('\n');
        }

        java.util.List<AppMap.Node> picked = new java.util.ArrayList<AppMap.Node>();
        for (AppMap.Node n : map.nodes()) {
            if (n.ageChosen.length() > 0 || n.ageFinding.length() > 0 || n.unlockDone.length() > 0
                    || n.unlockNote.length() > 0 || n.nameUsed.length() > 0) picked.add(n);
        }
        if (!picked.isEmpty()) {
            b.append("## What Mira chose for you\n");
            java.util.Set<String> said = new java.util.HashSet<String>();
            for (AppMap.Node n : picked) {
                if (n.ageChosen.length() > 0) {
                    String line = "- On \"" + named(n) + "\" it selected the \"" + n.ageChosen + "\" age "
                            + "band, because a minor's band is not something to select on your account.";
                    if (said.add(line)) b.append(line).append('\n');
                }
                if (n.ageFinding.length() > 0) {
                    b.append("- On \"").append(named(n)).append("\" ").append(n.ageFinding).append(".\n");
                }
                if (n.nameUsed.length() > 0 && said.add("name:" + n.nameUsed)) {
                    String line = "- On \"" + named(n) + "\" it typed \"" + n.nameUsed + "\" as a display "
                            + "name. The app asks for a name before it will let you in, and a nickname is a "
                            + "label it shows back, not a fact about you. It is worth knowing an app wants one "
                            + "before it shows you anything.";
                    b.append(line).append('\n');
                }
                if (n.unlockDone.length() > 0) {
                    b.append("- On \"").append(named(n)).append("\" it ticked \"").append(n.unlockDone)
                            .append("\" to make \"").append(forwardOf(n.unlockNote)).append("\" usable. That "
                                    + "box is a consent: the app now records that you agreed to its terms.\n");
                } else if (n.unlockNote.length() > 0) {
                    b.append("- On \"").append(named(n)).append("\" ").append(n.unlockNote).append(".\n");
                }
            }
            b.append('\n');
        }

        if (t.dialogs != null && !t.dialogs.isEmpty()) {
            b.append("## What the app asked for first\n");
            b.append("Before it would show its own screens, the app asked for ");
            for (int i = 0; i < t.dialogs.size(); i++) {
                if (i > 0) b.append(i == t.dialogs.size() - 1 ? " and " : ", ");
                b.append(t.dialogs.get(i));
            }
            b.append(". Mira declines every one of these, because a test must not change the settings on the "
                    + "phone, so the run went on without them. Anything the app hides until they are granted is "
                    + "untested, not missing.\n\n");
        }

        java.util.List<AppMap.Node> unnamed = new java.util.ArrayList<AppMap.Node>();
        for (AppMap.Node n : map.nodes()) if (n.unlabeled > 0) unnamed.add(n);
        if (!unnamed.isEmpty()) {
            b.append("## Controls with no name\n");
            b.append("These controls carry no label of their own, so a screen reader has nothing to read out, "
                    + "and Mira had to describe them by what sits beside them. Worth fixing in the app.\n");
            for (AppMap.Node n : unnamed) {
                b.append("- \"").append(named(n)).append("\": ").append(n.unlabeled).append(" unlabeled");
                int shown = 0;
                for (String s : n.unlabeledNames) {
                    if (shown >= 2) break;
                    b.append(shown == 0 ? ", for example " : "; ").append(s);
                    shown++;
                }
                b.append('\n');
            }
            b.append('\n');
        }

        java.util.List<AppMap.Node> exited = new java.util.ArrayList<AppMap.Node>();
        java.util.List<AppMap.Node> uncertain = new java.util.ArrayList<AppMap.Node>();
        for (AppMap.Node n : map.nodes()) {
            if (n.backExits > 0) exited.add(n);
            if (n.uncertain) uncertain.add(n);
        }
        if (!exited.isEmpty()) {
            b.append("## Backing out of the app\n");
            b.append("On these screens the system back button left the app instead of going back a screen, so "
                    + "Mira had to relaunch it and carry on from wherever it landed. That is a finding about "
                    + "the app, not something the run did by itself.\n");
            for (AppMap.Node n : exited) {
                b.append("- \"").append(named(n)).append("\"");
                if (n.backExits > 1) b.append(" (").append(n.backExits).append(" times)");
                b.append('\n');
            }
            if (!uncertain.isEmpty()) {
                b.append("After a relaunch Mira came back to a different screen on ");
                int k = 0;
                for (AppMap.Node n : uncertain) {
                    if (k++ > 0) b.append(", ");
                    b.append("\"").append(named(n)).append("\"");
                }
                b.append(", so what it saw there is recorded but its place in the map is uncertain.\n");
            }
            b.append('\n');
        }

        java.util.List<AppMap.Node> dead = new java.util.ArrayList<AppMap.Node>();
        for (AppMap.Node n : map.nodes()) if (n.deadSubmit.length() > 0 || n.typeFailed.length() > 0) dead.add(n);
        if (!dead.isEmpty()) {
            b.append("## Controls that did nothing\n");
            b.append("A control that carries a form forward and changes nothing when it is tapped, or a field "
                    + "that will not keep text, is a real fault in the app.\n");
            for (AppMap.Node n : dead) {
                if (n.deadSubmit.length() > 0) {
                    b.append("- On \"").append(named(n)).append("\", tapping \"").append(n.deadSubmit)
                            .append("\" changed nothing.\n");
                }
                if (n.typeFailed.length() > 0) {
                    b.append("- On \"").append(named(n)).append("\", the field \"").append(n.typeFailed)
                            .append("\" would not keep the text typed into it.\n");
                }
            }
            b.append('\n');
        }

        java.util.List<String> legal = new java.util.ArrayList<String>();
        for (AppMap.Node n : map.nodes()) if (n.legal) legal.add(n.name());
        if (!legal.isEmpty()) {
            b.append("## Left alone: legal text\n");
            b.append("Terms, privacy and licence screens are recorded but not explored, because nothing a "
                    + "person needs from a UX test lives there: ");
            int k = 0;
            for (String name : legal) {
                if (k++ > 0) b.append(", ");
                b.append("\"").append(name).append("\"");
            }
            b.append(".\n\n");
        }

        b.append("## Where the app misled it\n");
        if (misled.isEmpty()) {
            b.append("Nowhere: every control it tried went where its label suggested.\n\n");
        } else {
            for (String s : misled) b.append("- ").append(s).append('\n');
            b.append('\n');
        }

        List<String> walls = new ArrayList<String>();
        for (AppMap.Edge e : map.edges()) {
            if (!"wall".equals(e.outcome) && !"blocked".equals(e.outcome)) continue;
            if (e.why == null || e.why.startsWith("no way back")) continue;
            AppMap.Node from = map.node(e.from);
            walls.add("\"" + e.action.label + "\" on \"" + (from == null ? "?" : from.name()) + "\": " + e.why
                    + ".");
        }
        if (!walls.isEmpty()) {
            b.append("## Walls it left alone\n");
            for (String s : walls) b.append("- ").append(s).append('\n');
            b.append('\n');
        }
    }

    /** A case's name cut to fit one line, without cutting a word in half. */
    private static String shorten(String s, int max) {
        String t = s == null ? "" : s.replace('\n', ' ').trim();
        if (t.length() <= max) return t;
        int cut = t.lastIndexOf(' ', max);
        if (cut < max / 2) cut = max;
        return t.substring(0, cut).trim() + "\u2026";
    }

    /**
     * A scripted run reports as a checklist, not a map.
     *
     * He wrote the steps, so the only questions worth answering are which step broke, what was on the screen at
     * that moment, and what Mira had just done. The map of everything else is noise around that answer.
     */
    private static String steps(Tester t, String product, String appName, Script script,
                               java.util.List<com.mira.tester.audit.Cases.Band> bands) {
        StringBuilder b = new StringBuilder();
        b.append("# ").append(product == null || product.length() == 0 ? "Mira" : product)
                .append(" \u00b7 ").append(appName).append('\n');
        b.append("follow my steps\n\n");
        runLine(b, t);
        costLines(b);
        // The run's own end kind wins: a screen that could not be read is ended by the loop, before the step
        // ever reaches the strategy, so the strategy's own kind would still say "unclear".
        String kind = "script_unreadable".equals(t.endKind) ? "script_unreadable" : t.scriptKind();
        int done = Math.max(0, t.scriptStepsDone());
        Steps sum = Steps.of(script);
        int total = sum.actions;
        int at = Math.min(Steps.actionAt(script, Math.max(0, t.scriptLineNow())), Math.max(1, total));
        java.util.List<ScriptedStrategy.Failure> fails = t.scriptFailures();
        b.append("Result: ");
        // The clock is not the app's fault, and a report that reads like a failure when the time ran out is a
        // report that blames the app under test. It says what it stopped at and which step it was on.
        if ("time".equals(t.endKind) || "budget".equals(t.endKind)) {
            String why = t.endReason == null || t.endReason.length() == 0 ? "" : " (" + t.endReason + ")";
            b.append("stopped at the time budget, on step ").append(at).append(" of ").append(total)
                    .append(why).append(". What it covered is below: the steps after that were never attempted, "
                    + "so they are not failures of the app.\n\n");
        } else if ("script_failures".equals(kind)) {
            b.append(t.scriptScore()).append(".\n\n");
        } else if ("script_failed".equals(kind)) {
            b.append("stopped at step ").append(at).append(" of ").append(total).append(".\n\n");
        } else if ("script_unreadable".equals(kind)) {
            b.append("stopped at step ").append(at).append(" of ").append(total)
                    .append(": the screen could not be read. That is not the step failing.\n\n");
        } else if ("script_empty".equals(kind)) {
            b.append("nothing ran. The script had no steps in it, so no step was carried out and nothing about "
                    + "the app was tested.\n\n");
        } else if ("script_done".equals(kind)) {
            if (fails.isEmpty()) {
                // A clean run leads with what it got through: that is the line he repeats to someone else.
                b.append("every step ran and every check held: ").append(total)
                        .append(total == 1 ? " step" : " steps")
                        .append(sum.checks > 0 ? ", " + sum.checks + (sum.checks == 1 ? " check" : " checks") : "")
                        .append(", nothing failed.\n\n");
            } else {
                b.append("every step ran, and the app shows the flow finished.\n\n");
            }
        } else if (total == 0) {
            b.append("there was nothing to follow.\n\n");
        } else if (done >= total) {
            if (fails.isEmpty()) {
                b.append("every step ran and every check held: ").append(total)
                        .append(total == 1 ? " step" : " steps")
                        .append(sum.checks > 0 ? ", " + sum.checks + (sum.checks == 1 ? " check" : " checks") : "")
                        .append(", nothing failed.\n\n");
            } else {
                b.append("every step ran, but the app does not look finished.\n\n");
            }
        } else {
            b.append("stopped after step ").append(done).append(" of ").append(total).append(".\n\n");
        }



        // Each tool that was talked to, in his terms: what it was, how the conversation went, how it ended and
        // what it last said. This is the per-tool report he asked for, inside the run's own report.
        java.util.List<ScriptedStrategy.ChatLog> chats = t.scriptChats();
        if (!chats.isEmpty()) {
            b.append("## Each tool\n");
            for (ScriptedStrategy.ChatLog c : chats) {
                b.append("- ").append(c.words()).append(" (step ").append(c.line + 1).append(")\n");
                String last = c.lastHeard();
                if (last.length() > 0) {
                    b.append("  Last thing it said: \"").append(shorten(last, 180)).append("\"\n");
                }
                if (!c.said.isEmpty()) {
                    b.append("  Mira sent: \"").append(shorten(c.said.get(0), 140)).append("\"\n");
                }
            }
            b.append('\n');
        }
        if (!t.scriptRecovery().isEmpty()) {
            b.append("## Getting unstuck\n");
            for (String r : t.scriptRecovery()) b.append("- ").append(r).append('\n');
            b.append('\n');
        }

        if (bands != null && !bands.isEmpty()) {
            b.append("## Each case in the sheet\n");
            java.util.List<Boolean> marks = t.scriptLinesDone();
            boolean anything = false;
            for (com.mira.tester.audit.Cases.Band band : bands) {
                int steps = 0, checks = 0, stepsDone = 0, checksMissing = 0;
                boolean stopped = false;
                for (int i = band.from; i < band.from + band.count && i < script.size(); i++) {
                    String line = script.step(i);
                    boolean isCheck = Step.of(line).kind == Step.Kind.EXPECT;
                    boolean passed = marks != null && i < marks.size() && Boolean.TRUE.equals(marks.get(i));
                    boolean failed = failureAt(fails, i) != null;
                    if (isCheck) {
                        checks++;
                        if (failed) checksMissing++;
                    } else {
                        steps++;
                        if (passed) stepsDone++;
                        if (failed) stopped = true;
                    }
                }
                if (steps == 0) continue;
                anything = true;
                b.append("- ").append(band.id);
                if (band.name.length() > 0) b.append(' ').append(shorten(band.name, 48));
                b.append(" \u00b7 ").append(steps).append(steps == 1 ? " step" : " steps");
                if (checks > 0) b.append(", ").append(checks).append(checks == 1 ? " check" : " checks");
                b.append(" \u00b7 ");
                if (stopped) b.append("stopped here");
                else if (stepsDone == steps && checksMissing == 0) b.append("all passed");
                else if (stepsDone == 0) b.append("not reached");
                else if (checksMissing > 0) {
                    b.append(checksMissing).append(checksMissing == 1 ? " check missing" : " checks missing");
                } else {
                    b.append(stepsDone).append(" of ").append(steps).append(" steps ran");
                }
                b.append('\n');
            }
            if (anything) b.append('\n');
        }
        b.append(noModelLine(t, script)).append('\n');
        b.append("## The steps\n");
        java.util.List<Boolean> linesDone = t.scriptLinesDone();
        int now = t.scriptLineNow();
        int number = 0;
        for (int i = 0; i < (script == null ? 0 : script.size()); i++) {
            String stepLine = script.step(i);
            boolean isCheck = Step.of(stepLine).kind == Step.Kind.EXPECT;
            boolean passed = linesDone != null && i < linesDone.size() && Boolean.TRUE.equals(linesDone.get(i));
            boolean failed = ("script_failed".equals(kind) || "script_unreadable".equals(kind)) && i == now
                    || failureAt(fails, i) != null;
            if (isCheck) {
                // A check is not a step: it is marked under the step it belongs to, unnumbered, so the
                // numbers match the rows he wrote.
                b.append("   \u00b7 check ").append(passed ? "\u2713" : failed ? "\u2717" : "\u00b7")
                        .append(' ').append(Steps.checkText(stepLine)).append('\n');
                if (failed) {
                    String cause = changedNothingBefore(t, i);
                    if (cause.length() > 0) {
                        b.append("     the \"").append(cause).append("\" tap before this changed nothing, so "
                                + "this check was answered on the screen that tap left behind\n");
                    }
                }
                String found = t.scriptSwipeEvidence().get(Steps.checkText(stepLine));
                if (passed && found != null && found.length() > 0) {
                    // A pass that came from the whole-screen reading is auditable: which swipe, and its picture.
                    b.append("     found by reading the screen: ").append(found).append('\n');
                    int picAt = found.indexOf("picture ");
                    if (picAt >= 0) {
                        String name = found.substring(picAt + "picture ".length()).trim();
                        if (name.length() > 0) {
                            b.append("     ").append(com.mira.tester.core.ShotMark.marker(name, false)).append('\n');
                        }
                    }
                }
            } else {
                number++;
                String mark = passed ? "\u2713" : failed ? "\u2717" : "\u00b7";
                b.append(number).append(". ").append(mark).append(' ').append(stepLine);
                if (!passed && !failed) {
                    b.append(fails.isEmpty() ? "" : "  (not reached)");
                }
                // How long the step took, and whether it needed the model at all. A written step is resolved on
                // the phone, so the answer is normally "no model" and the number is what the settle cost.
                String took = timeWords(t.scriptStepMs(), i);
                Integer callCount = t.scriptLineCalls() == null ? null : t.scriptLineCalls().get(i);
                int calls = callCount == null ? 0 : callCount;
                if (took.length() > 0 || calls > 0) {
                    b.append("  \u00b7 ").append(took);
                    if (calls == 0) {
                        if (took.length() > 0) b.append(", no model call");
                    } else {
                        b.append(took.length() == 0 ? "" : ", ").append(calls)
                                .append(calls == 1 ? " model call" : " model calls");
                    }
                }
                b.append('\n');
            }
            ScriptedStrategy.Failure why = failureAt(fails, i);
            if (why != null) {
                b.append("   Why: ").append(why.reason).append('\n');
                int previousAction = previousFailedAction(fails, why);
                if (previousAction > 0) {
                    b.append("   It failed straight after step ").append(previousAction)
                            .append(" failed, so it may be a consequence of that one.\n");
                }
            }
            if (failed && Step.of(stepLine).kind == Step.Kind.EXPECT) {
                // A check that failed after a tap that changed nothing reads differently from one that failed
                // out of the blue: the cause is named, so nobody has to work out the chain.
                String cause = changedNothingBefore(t, i);
                if (cause.length() > 0) {
                    b.append("   The \"").append(cause).append("\" tap before this changed nothing, so this check "
                            + "was answered on the screen that tap left behind.\n");
                }
            }
            if (failed && fails.isEmpty()) {
                String screen = failingScreen(t);
                b.append("   Stopped here.");
                if (screen.length() > 0) b.append(" The screen it saw was \"").append(screen).append("\"");
                b.append('\n');
                java.util.List<String> controls = failingTexts(t);
                if (!controls.isEmpty()) {
                    b.append("   The controls it could see:\n");
                    for (String line : controls) b.append("   \u00b7 ").append(line).append('\n');
                }
                java.util.List<String> last = lastActions(t, 3);
                if (!last.isEmpty()) {
                    b.append("   The last things Mira did:\n");
                    for (String line : last) b.append("   \u00b7 ").append(line).append('\n');
                }
            }
        }
        if (total == 0) b.append("(no steps were written)\n");
        if (!fails.isEmpty()) {
            // A failed action stops the case; a failed check does not. The two are reported apart, because
            // "it could not get past this" and "this was not on the screen" call for different work.
            ScriptedStrategy.Failure firstAction = null;
            java.util.List<ScriptedStrategy.Failure> missing = new java.util.ArrayList<ScriptedStrategy.Failure>();
            for (ScriptedStrategy.Failure f : fails) {
                if (Step.of(f.step).kind == Step.Kind.EXPECT) missing.add(f);
                else if (firstAction == null) firstAction = f;
            }
            if (firstAction != null) {
                if (t.scriptBlockedStep() > 0) {
                    b.append("\n").append("The run could not get past step ").append(t.scriptBlockedStep())
                            .append(" (\"").append(t.scriptBlockedWords()).append("\"): the screen did not change "
                                    + "after it, so the steps after it were never attempted and are marked not "
                                    + "reached, not failed.\n");
                }
                b.append("\n").append("## The first step that failed\n");
                b.append("Step ").append(firstAction.action).append(": \"").append(firstAction.step).append("\"\n");
                b.append("Why: ").append(firstAction.reason).append('\n');
                if (firstAction.screen.length() > 0) {
                    b.append("On the screen: \"").append(firstAction.screen).append("\"\n");
                }
                java.util.List<String> controls = failingTexts(t);
                if (!controls.isEmpty()) {
                    b.append("What was on it:\n");
                    for (String line : controls) b.append("\u00b7 ").append(line).append('\n');
                }
                b.append('\n');
            }
            if (!missing.isEmpty()) {
                b.append("\n").append("## What was missing\n");
                b.append("Every check the screen did not answer, in the order the run met them. The steps after "
                        + "each one still ran: a check is a look at the screen, not a door.\n\n");
                for (ScriptedStrategy.Failure f : missing) {
                    b.append("- step ").append(f.action).append(" check: \"").append(f.step).append("\" \u00b7 ")
                            .append(f.reason).append('\n');
                }
                b.append('\n');
            }
        }
        if ("script_unreadable".equals(kind)) {
            b.append("\n").append("What this means: the screen was in front of Mira and accessibility returned "
                    + "no elements for it, so the step was never tested. A control that is missing and a screen "
                    + "that cannot be read are different findings, and only the first one is about the app.\n");
        }
        if (sum.checks > 0) {
            b.append('\n').append("The sheet asked for ").append(sum.checks)
                    .append(sum.checks == 1 ? " check on the screen" : " checks on the screen")
                    .append(" as well; each one is marked under its step.\n");
        }
        b.append('\n');

        b.append(observed(t));
        b.append(screens(t));
        b.append(modelNote());
        b.append("## How it ended\n");
        b.append(t.endReason == null || t.endReason.length() == 0 ? "The run ended without a reason recorded."
                : t.endReason).append("\n\n");
        return b.toString();
    }

    /**
     * What looked wrong on the screens the run passed through, one line each, with the screen it was on.
     *
     * This is the observation half of the understanding pass: the model reads the screen as a designed
     * interface before anything is tapped, and what it notices reaches the report instead of staying in the
     * run. A clean screen says nothing, so a quiet section means nothing was wrong, not that nobody looked.
     */
    static String observed(Tester t) {
        StringBuilder b = new StringBuilder();
        int count = 0;
        for (AppMap.Node n : t.map.nodes()) {
            for (String line : n.odd) {
                if (count == 0) b.append("## What looked wrong\n");
                count++;
                b.append("- ").append(n.name()).append(": ").append(line).append('\n');
            }
        }
        if (count > 0) b.append('\n');
        return b.toString();
    }

    /**
     * Each screen with its picture and what looked wrong on it.
     *
     * He asked for a screenshot of every screen with its inconsistencies marked, so every screen is listed, not
     * only the broken ones - a clean screen is listed as clean rather than dropped. What the findings can be is
     * stated once, plainly: this is the element tree, its geometry and the picture's words. It is not a look at
     * colour, contrast or styling.
     */
    static String screens(Tester t) {
        StringBuilder b = new StringBuilder();
        if (t.map.nodes().isEmpty()) return "";
        java.util.List<AppMap.Node> flagged = new java.util.ArrayList<AppMap.Node>();
        java.util.List<AppMap.Node> clean = new java.util.ArrayList<AppMap.Node>();
        for (AppMap.Node n : t.map.nodes()) (n.findings.isEmpty() ? clean : flagged).add(n);
        b.append("## Each screen, with its picture\n");
        b.append("Every screen the run reached is here, with the picture it took of it. What is marked is "
                + "measured: the element tree, where things sit, and the words a picture of the screen carries. It is "
                + "not a look at colour, contrast or styling - those need pixels and a different kind of check, so "
                + "nothing here claims them.\n\n");
        if (!flagged.isEmpty()) {
            b.append("### Screens with something marked\n");
            b.append("These are the findings, in the order the run met them.\n\n");
            for (AppMap.Node n : flagged) {
                b.append("#### ").append(n.name()).append('\n');
                b.append(picture(n, true)).append('\n');
                for (String line : n.findings) b.append("- ").append(line).append('\n');
                b.append('\n');
            }
        }
        if (!clean.isEmpty()) {
            b.append("### Screens with nothing marked\n");
            b.append("Shown smaller: they are the record of what the run passed through, not findings.\n\n");
            for (AppMap.Node n : clean) {
                b.append("#### ").append(n.name()).append('\n');
                b.append(picture(n, false)).append('\n');
                b.append("- Nothing measured as wrong on this screen.\n\n");
            }
        }
        b.append(flagged.size()).append(flagged.size() == 1 ? " screen has something marked on it"
                : " screens have something marked on them").append(" of ").append(t.map.nodes().size())
                .append(".\n\n");
        return b.toString();
    }

    /** The nearest tap that changed nothing before this line, in words, or "". */
    private static String changedNothingBefore(Tester t, int line) {
        String best = "";
        for (String entry : t.scriptChangedNothing()) {
            int bar = entry.indexOf('|');
            if (bar <= 0) continue;
            int at;
            try {
                at = Integer.parseInt(entry.substring(0, bar).trim());
            } catch (Exception e) {
                continue;
            }
            if (at <= line) best = entry.substring(bar + 1);
        }
        return best;
    }

    /** One screen's picture as the report carries it: a marker the paper draws and the screen names. */
    private static String picture(AppMap.Node n, boolean prominent) {
        if (n.shot == null || n.shot.length() == 0) return "- No picture kept for this screen.";
        return com.mira.tester.core.ShotMark.marker(n.shot, prominent);
    }

    /**
     * One line when the run stopped using the model partway through, so a report never implies a model was
     * judging screens it never saw.
     */
    static String modelNote() {
        if (!com.mira.tester.app.HttpLlm.gaveUp) return "";
        return "## The model was not used for the whole run\n"
                + "The provider was over its budget for the minute, so after a short wait Mira carried on without "
                + "it. Steps were matched, tapped and checked locally, which needs no model; the written "
                + "observations and the end-of-flow judgement are the parts that are missing from this run.\n\n";
    }

    /** The failure recorded against a script line, or null. */    /** The failure recorded against a script line, or null. */    /** The failure recorded against a script line, or null. */
    private static ScriptedStrategy.Failure failureAt(java.util.List<ScriptedStrategy.Failure> fails, int line) {
        if (fails == null) return null;
        for (ScriptedStrategy.Failure f : fails) if (f.line == line) return f;
        return null;
    }

    /** The step number of the failure immediately before this one, when it was the step just before. */
    private static int previousFailedAction(java.util.List<ScriptedStrategy.Failure> fails,
                                            ScriptedStrategy.Failure f) {
        if (fails == null) return 0;
        ScriptedStrategy.Failure before = null;
        for (ScriptedStrategy.Failure other : fails) {
            if (other.action < f.action) before = other;
        }
        return before != null && before.action == f.action - 1 ? before.action : 0;
    }

    /** The screen the failing step was on, as the app named it. */
    private static String failingScreen(Tester t) {
        AppMap.Node node = t.map.node(t.screenHere());
        return node == null ? "" : node.name();
    }

    /** What a person could read on that screen, so the failure can be judged without a screenshot. */
    private static java.util.List<String> failingTexts(Tester t) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        AppMap.Node node = t.map.node(t.screenHere());
        if (node == null) return out;
        for (AppMap.Action a : node.actions.values()) {
            String label = a.label == null ? "" : a.label.trim();
            if (label.length() == 0) continue;
            String line = "\"" + label + "\"";
            if (!out.contains(line)) out.add(line);
            if (out.size() >= 6) break;
        }
        return out;
    }

    /** The last few things Mira did, oldest first, from the walk it recorded. */
    private static java.util.List<String> lastActions(Tester t, int n) {
        java.util.List<String> story = t.storyLines();
        java.util.List<String> out = new java.util.ArrayList<String>();
        int from = Math.max(0, story.size() - n);
        for (int i = from; i < story.size(); i++) out.add(story.get(i));
        return out;
    }

    private static void coverage(StringBuilder b, AppMap map, Tester t) {
        int tried = 0, known = 0;
        for (AppMap.Node n : map.nodes()) {
            known += n.actions.size();
            for (AppMap.Action a : n.actions.values()) if (map.tried(n.fingerprint, a.key)) tried++;
        }
        b.append("## Coverage\n");
        b.append(map.nodes().size()).append(map.nodes().size() == 1 ? " screen" : " screens")
                .append(", ").append(tried).append(" of ").append(known).append(" controls tried, ")
                .append(map.edges().size()).append(" transitions.\n");
        List<AppMap.Node> unfinished = map.unfinished();
        if (unfinished.isEmpty()) {
            b.append("Every screen it reached was finished.\n\n");
        } else {
            b.append("Still had something untried when the run stopped: ");
            int n = 0;
            for (AppMap.Node node : unfinished) {
                if (n++ > 0) b.append(", ");
                if (n > 6) {
                    b.append("and ").append(unfinished.size() - 6).append(" more");
                    break;
                }
                b.append('"').append(named(node)).append('"');
            }
            b.append(".\n\n");
        }
        if (t.helpNeeded) {
            b.append("Paused for you: ").append(t.helpReason).append("\n\n");
            b.append(gateAdvice(t));
        } else if (t.endReason.length() > 0) {
            b.append("Ended: ").append(t.endReason).append("\n\n");
        }
        b.append("No pictures: the map and the words on each screen carry every point, so a screenshot would "
                + "repeat them rather than replace them.\n\n");
    }

    /**
     * A run that stopped at a login gate still has to be worth reading: what it mapped, what the gate hides,
     * and the two ways to get more out of the next run.
     */
    /** The forward control named inside an unlock note: "\"Continue\" is disabled until ...". */
    private static String forwardOf(String note) {
        if (note == null) return "the way forward";
        int a = note.indexOf('"');
        int c = a < 0 ? -1 : note.indexOf('"', a + 1);
        return c > a ? note.substring(a + 1, c) : "the way forward";
    }

    static String gateAdvice(Tester t) {
        String why = t.helpReason == null ? "" : t.helpReason;
        boolean gate = why.contains("sign-in") || why.contains("password") || why.contains("code")
                || why.contains("log in") || why.contains("login");
        if (!gate) return "";
        StringBuilder b = new StringBuilder();
        AppMap map = t.map;
        b.append("## Why this run is short\n");
        b.append("Mira stopped at a gate it is not allowed to pass, so everything behind that gate is unknown, "
                + "not tested and not found wanting. What it mapped before the gate: ");
        int n = 0;
        for (AppMap.Node node : map.nodes()) {
            if (n++ > 0) b.append(", ");
            b.append("\"").append(named(node)).append("\"");
        }
        b.append(" (").append(map.nodes().size()).append(" screen").append(map.nodes().size() == 1 ? "" : "s")
                .append(", ").append(map.edges().size()).append(" transition")
                .append(map.edges().size() == 1 ? "" : "s").append(").\n\n");
        b.append("To get a useful run on this product, do one of these:\n");
        b.append("- Get past the gate yourself, then press Continue: the map keeps what it already had and "
                + "carries on from where you left it.\n");
        b.append("- Or start the run from the screen you actually care about, so the first screen Mira sees is "
                + "the one you want tested.\n\n");
        return b.toString();
    }

    /** A number a person can hold: past a hundred, "100+" says as much as 617 and reads better. */
    static String held(int n) {
        return n > 100 ? "100+" : String.valueOf(n);
    }

    /** One sentence about the run, from the map alone. */
    static String verdict(Tester t) {
        AppMap map = t.map;
        int dead = map.deadEdges(), misled = map.misleadingEdges(), walls = map.walls();
        int stuck = map.deadEnds().size() + map.onlyLeadsBack().size();
        int screens = map.nodes().size();
        if (dead == 0 && misled == 0 && stuck == 0) {
            return "Across " + screens + " screens a first-time user could always find a way on, and every "
                    + "control went where its label said.";
        }
        List<String> parts = new ArrayList<String>();
        if (stuck > 0) parts.add(stuck + (stuck == 1 ? " place with no way on" : " places with no way on"));
        if (dead > 0) parts.add(dead + (dead == 1 ? " tap that did nothing" : " taps that did nothing"));
        if (misled > 0) parts.add(misled + (misled == 1 ? " control that went somewhere else"
                : " controls that went somewhere else"));
        if (walls > 0) parts.add(walls + (walls == 1 ? " wall left alone" : " walls left alone"));
        StringBuilder b = new StringBuilder();
        b.append("Across ").append(screens).append(" screens: ");
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) b.append(i == parts.size() - 1 ? " and " : ", ");
            b.append(parts.get(i));
        }
        b.append('.');
        return b.toString();
    }
}
