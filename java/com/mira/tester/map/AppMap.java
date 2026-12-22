package com.mira.tester.map;

import com.mira.tester.audit.El;
import com.mira.tester.audit.Labels;
import com.mira.tester.audit.Snapshot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The map of the app under test. This is the whole state of a run.
 *
 * A chat tester's state is a transcript, because a conversation is a sequence. An app is not a sequence: it is
 * a graph of screens joined by actions. So the state here is that graph. Nodes are screens, identified by the
 * screen fingerprint and named by the app's own title. Edges are actions with what was observed when they were
 * taken. Every question the tester asks is answered from this map: what have I not tried, where does this lead,
 * what did I never reach, where did the app mislead me.
 */
public final class AppMap {

    /** One action Mira can take on a screen. */
    public static final class Action {
        public final String kind;          // tap | type | scroll | back
        public final int index;
        public final String label;
        public final String key;
        /** The text a typing step asked for. Empty means the probe word, which is what explore uses. */
        public final String text;
        public String guess;
        /** True for an action that may not come back: logging out, clearing, leaving for good. */
        public boolean oneWay;
        /** Which read of the screen this action was grounded on: a tap on a stale element is never made. */
        public int gen = 0;
        /**
         * True for the two actions a conversation step builds itself: typing Mira's own line into the tool's
         * message box, and sending it. They are the point of that step, so the rules that keep Mira out of
         * other people's messages do not apply to them - and nothing else is ever marked this way.
         */
        public boolean inChat = false;
        /** For a "tapAt": the point on the screen, taken from a picture, never guessed. */
        public int x = -1, y = -1;

        public Action(String kind, int index, String label, String guess) {
            this(kind, index, label, guess, "");
        }

        public Action(String kind, int index, String label, String guess, String text) {
            this.kind = kind;
            this.index = index;
            this.label = label == null ? "" : label;
            this.key = key(kind, this.label, index);
            this.guess = guess == null ? "" : guess;
            this.text = text == null ? "" : text;
        }

        public static String key(String kind, String label, int index) {
            String k = kind + ":" + (label == null ? "" : label.trim());
            return k.length() > kind.length() + 1 ? k : k + "@" + index;
        }

        /** A tap at a point the picture reader placed, for a control the tree does not carry. */
        public static Action at(int x, int y, String label) {
            Action a = new Action("tapAt", -1, label, "");
            a.x = x;
            a.y = y;
            return a;
        }

        public Action oneWay(boolean v) {
            oneWay = v;
            return this;
        }

        public String words() {
            if ("scroll".equals(kind)) return "scrolled";
            if ("back".equals(kind)) return "went back";
            if ("type".equals(kind)) return "typed into \"" + label + "\"";
            if ("tapAt".equals(kind)) return "tapped \"" + label + "\" from the picture at " + x + "," + y;
            return "tapped \"" + label + "\"";
        }
    }

    /** What taking an action actually did. */
    public static final class Edge {
        public final String from;
        public final Action action;
        public String to = "";
        public String outcome = "";        // moved | same | left_app | wall | blocked
        public String why = "";
        public boolean misleading;
        public String expectation = "";
        public int step;

        Edge(String from, Action action, int step) {
            this.from = from;
            this.action = action;
            this.step = step;
        }

        public boolean navigated() {
            return "moved".equals(outcome);
        }
    }

    /**
     * How many controls one screen's checklist holds. A page can carry a hundred links; a checklist that long is
     * not a checklist and cannot be ticked in a run. The first ones in reading order are kept, the rest are
     * counted and reported, so the report can say "first 30 of 122".
     */
    public static final int CHECKLIST_CAP = 30;
    /** The site's own chrome: counted, lightly sampled, never the bulk of a screen's checklist. */
    public static final int NAV_CAP = 6;
    public static final int FOOTER_CAP = 4;

    /** One screen. */
    public static final class Node {
        public final String fingerprint;
        public String title = "";
        public String screen = "";
        /** The app's own name for this screen, so states of one screen can be grouped in the report. */
        public String family = "";
        /** True once the checklist was built by scrolling the screen. */
        public boolean checklistBuilt = false;
        /** True once Mira has understood this screen state, before it acts on it. */
        public boolean understood = false;
        /** What the screen is for, in the model's own words. */
        public String purpose = "";
        /** The understanding and the checklist in one: the screen's purpose and what each element appears to do. */
        public String comprehension = "";
        /** What looked wrong on this screen, one short line each. Empty when nothing did. */
        public final java.util.List<String> odd = new java.util.ArrayList<String>();
        /** True once the person was asked to get through a login or code on this screen. */
        public boolean gateAsked = false;
        /** Controls found on this screen beyond the checklist cap: counted, named in the report, not tried. */
        public int moreControls = 0;
        /** The driver's address for this state (a web page's path), when it has one: two states can share a name. */
        public String address = "";
        /** The page's own main heading: the shortest thing that tells two screens of the same title apart. */
        public String heading = "";
        /** The dialog or sheet covering the page when this state was seen, if any. */
        public String overlay = "";
        /** What the driver says makes this screen this screen (address, name, overlay). Empty on the phone. */
        public String identity = "";
        /** Terms, privacy, cookies, licences: a screen nothing a UX test needs lives on. */
        public boolean legal = false;
        /** What this screen asked for that Mira will not give (a code, a password, an account). */
        public String gated = "";
        /** The way past the gate Mira found and took, if there was one. */
        public String gatedSkip = "";
        /** Controls found in the page's own content, beyond the checklist cap. */
        public int contentTotal = 0;
        /** Controls in the site's nav and footer: the chrome, counted separately from the content. */
        public int navTotal = 0, footerTotal = 0;
        /** Controls on this screen the app gives no accessible name: an accessibility finding in the report. */
        public int unlabeled = 0;
        public java.util.List<String> unlabeledNames = new java.util.ArrayList<String>();
        /** The age band Mira chose on a demographic gate, and what it found when it refused to choose one. */
        public String ageChosen = "";
        public String ageFinding = "";
        public boolean ageChecked = false;
        /** "\"Continue\" is disabled until ..." when the way forward was blocked, and what Mira did about it. */
        public String unlockNote = "";
        public String unlockDone = "";
        public boolean unlockTried = false;
        /** How many times the system back button left the app from this screen. One is a finding, two is a habit. */
        public int backExits = 0;
        /** True when a relaunch put Mira on a different screen, so what it tested here is not certain. */
        public boolean uncertain = false;
        /** A control that carries the screen forward and did nothing when it was tapped. */
        public String deadSubmit = "";
        /** A field that would not keep the text typed into it. */
        public String typeFailed = "";
        /** True once the control beside an age band was tried, so a band is never tapped twice for nothing. */
        public boolean ageRetried = false;
        /** True once a placeholder was typed into a name field, and what was typed. */
        public boolean nameTyped = false;
        public boolean nameAsked = false;
        public String nameUsed = "";
        /** What looked wrong on this screen, one line each: measured from the tree, never guessed from pixels. */
        public final java.util.List<String> findings = new java.util.ArrayList<String>();
        /** The picture kept for this screen, by file name, when the run could take one. */
        public String shot = "";
        /** The region each control came from, by action key. */
        public final LinkedHashMap<String, String> regions = new LinkedHashMap<String, String>();
        /** Every control key ever seen on this screen, so a count is a count and not the number of looks. */
        public final java.util.LinkedHashSet<String> seenKeys = new java.util.LinkedHashSet<String>();
        /** Every action seen on this screen, by key. */
        public final LinkedHashMap<String, Action> actions = new LinkedHashMap<String, Action>();
        public int visits = 0;

        Node(String fingerprint) {
            this.fingerprint = fingerprint;
        }

        public String name() {
            if (overlay.length() > 0) {
                return (title.length() > 0 ? overlay + " on " + title : overlay);
            }
            return title.length() > 0 ? title : fingerprint.substring(0, Math.min(6, fingerprint.length()));
        }
    }

    private final Map<String, Node> nodes = new LinkedHashMap<String, Node>();
    private final List<Edge> edges = new ArrayList<Edge>();

    /** Record a screen and the actions it offers. Safe to call on every look. */
    public Node observe(Snapshot s) {
        if (s == null) return null;
        String fp = s.fingerprint();
        Node n = nodes.get(fp);
        if (n == null && s.key != null && s.key.length() > 0) {
            // On the web the driver says what makes a screen a screen: the address (with its query), the page's
            // name, and any dialog over it. Two reads of the same address are the same screen, however many
            // frames the page rendered between them. That is what stops one page becoming five unnamed states.
            for (Node cand : nodes.values()) {
                if (cand.identity.length() > 0 && cand.identity.equals(s.key)) {
                    n = cand;
                    break;
                }
            }
        }
        if (n == null) {
            n = new Node(fp);
            nodes.put(fp, n);
        }
        n.visits++;
        if (s.title().length() > 0) n.title = s.title();
        n.screen = s.screen;
        if (n.heading.length() == 0) n.heading = s.driverHeading.length() > 0 ? s.driverHeading : s.heading();
        if (n.overlay.length() == 0) n.overlay = s.overlay == null ? "" : s.overlay;
        if (n.identity.length() == 0) n.identity = s.key == null ? "" : s.key;
        if (s.driverAddress.length() > 0) n.address = s.driverAddress;
        if (s.key != null && s.key.length() > 0 && n.address.length() == 0) {
            int bar = s.key.indexOf('|');
            n.address = bar > 0 ? s.key.substring(0, bar) : s.key;
        }
        if (n.family.length() == 0) n.family = s.screen.length() > 0 ? s.screen : n.title;
        for (El e : s.actionable()) {
            // An unlabeled control is named by what sits next to it, so the map, the prompt, the log and the
            // report all say "unlabeled button next to \"18-64 years old\"" instead of nothing at all.
            String label = Labels.describe(s, e);
            String kind = e.editable ? "type" : "tap";
            addAction(n, new Action(kind, e.index, label, ""), e.region);
        }
        int unnamed = Labels.unlabeled(s);
        if (unnamed > n.unlabeled) {
            n.unlabeled = unnamed;
            n.unlabeledNames = Labels.unlabeledNames(s);
        }
        return n;
    }

    /**
     * Add one control to a screen's checklist, inside the cap for its region. What does not fit is counted, not
     * lost: the report says how many there were, so a cap never hides the size of a page.
     */
    public boolean addAction(Node n, Action a, String region) {
        String r = region == null ? "" : region;
        if (!n.seenKeys.add(a.key)) return false;          // already counted, whatever the number of looks
        int cap = "nav".equals(r) ? NAV_CAP : ("footer".equals(r) ? FOOTER_CAP : CHECKLIST_CAP);
        if ("nav".equals(r)) n.navTotal++;
        else if ("footer".equals(r)) n.footerTotal++;
        else n.contentTotal++;
        int have = 0;
        for (String k : n.actions.keySet()) {
            String kr = n.regions.get(k);
            if (r.equals(kr == null ? "" : kr)) have++;
        }
        if (have >= cap) {
            if (!"nav".equals(r) && !"footer".equals(r)) n.moreControls++;
            return false;
        }
        n.actions.put(a.key, a);
        n.regions.put(a.key, r);
        return true;
    }

    /**
     * The controls that are the site's own chrome: present on every screen that has any nav, so counting them
     * on each box repeats one big number page after page. They are counted once, and said once.
     */
    public java.util.Set<String> sharedNav() {
        java.util.Set<String> shared = null;
        for (Node n : nodes.values()) {
            java.util.Set<String> mine = new java.util.HashSet<String>();
            for (String k : n.actions.keySet()) {
                if ("nav".equals(n.regions.get(k)) || "footer".equals(n.regions.get(k))) mine.add(k);
            }
            if (mine.isEmpty()) continue;
            if (shared == null) shared = mine;
            else shared.retainAll(mine);
        }
        return shared == null ? new java.util.HashSet<String>() : shared;
    }

    /** Nav controls on this screen that are not the shared site chrome. */
    public int ownNav(Node n) {
        java.util.Set<String> shared = sharedNav();
        int own = 0;
        for (String k : n.actions.keySet()) {
            if (!"nav".equals(n.regions.get(k))) continue;
            if (!shared.contains(k)) own++;
        }
        return own;
    }

    /**
     * Names that tell two screens apart. A screen's own name is used when it is the only one of that name; when
     * several share it, the shortest thing that separates them is added (the page's path, or the driver's
     * address for it), because a map of five boxes all called "React" is not a map.
     */
    public Map<String, String> names() {
        Map<String, List<Node>> byBase = new LinkedHashMap<String, List<Node>>();
        for (Node n : nodes.values()) {
            List<Node> group = byBase.get(n.name());
            if (group == null) {
                group = new ArrayList<Node>();
                byBase.put(n.name(), group);
            }
            group.add(n);
        }
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, List<Node>> e : byBase.entrySet()) {
            List<Node> group = e.getValue();
            if (group.size() == 1) {
                out.put(group.get(0).fingerprint, e.getKey());
                continue;
            }
            for (Node n : group) {
                String diff = differentiator(n, group);
                out.put(n.fingerprint, diff.length() == 0 ? "unnamed screen" : e.getKey() + " \u00b7 " + diff);
            }
        }
        return out;
    }

    /** How many controls appear or disappear between a known screen and this reading. */
    private static int delta(Node known, Snapshot s) {
        int d = 0;
        java.util.Set<String> now = new java.util.HashSet<String>();
        for (El e : s.actionable()) {
            String kind = e.editable ? "type" : "tap";
            String key = Action.key(kind, e.label(), e.index);
            now.add(key);
            if (!known.actions.containsKey(key)) d++;
        }
        for (String k : known.actions.keySet()) if (!now.contains(k)) d++;
        return d;
    }

    private static String addressOf(String key) {
        int bar = key.indexOf('|');
        return bar > 0 ? key.substring(0, bar) : key;
    }

    /** The shortest thing that separates this screen from the others of its name: its heading, then its path. */
    private static String differentiator(Node n, List<Node> group) {
        String heading = n.heading.length() > 0 && !n.heading.equals(n.name()) ? n.heading : "";
        if (heading.length() > 0 && unique(heading, n, group, true)) return heading;
        String path = tail(n.address.length() > 0 ? n.address : n.screen);
        if (path.length() > 0 && unique(path, n, group, false) && !looksLikeClass(path)) return path;
        // Two states of the same page: the control that only this one has is what tells them apart, and it
        // reads like something a person would say ("Search docs", "Cancel"), not like an index.
        String only = onlyHere(n, group);
        if (only.length() > 0) return only;
        // Nothing on the screen tells the two apart: say which visit this is, rather than print a class name
        // or pretend they are the same box.
        int at = group.indexOf(n) + 1;
        if (at > 0) return at + " of " + group.size();
        return heading.length() > 0 ? heading : path;
    }

    /**
     * "AskName", "ClinicalAssessment", "DivergenceOnbActivity": on the phone a screen's fallback identity is a
     * window class, and a class name tells a person nothing. When the only thing that separates two states is
     * one of those, the differing control on the screen is the better name.
     */
    private static boolean looksLikeClass(String s) {
        if (s == null || s.length() < 4) return false;
        if (s.indexOf(' ') >= 0 || s.indexOf('-') >= 0 || s.indexOf('/') >= 0 || s.indexOf('.') >= 0) return false;
        if (!s.matches("[A-Za-z0-9_]+")) return false;
        String lower = s.toLowerCase(java.util.Locale.US);
        if (lower.endsWith("activity") || lower.endsWith("dialog") || lower.endsWith("fragment")
                || lower.endsWith("view") || lower.endsWith("service") || lower.endsWith("layout")
                || lower.endsWith("screen")) return true;
        return s.matches(".*[a-z][A-Z].*");                 // CamelCase is a code name, not a heading
    }

    /** A control on this state that no other state of the same name has. */
    private static String onlyHere(Node n, List<Node> group) {
        for (String key : n.actions.keySet()) {
            boolean elsewhere = false;
            for (Node other : group) {
                if (other == n) continue;
                if (other.actions.containsKey(key)) {
                    elsewhere = true;
                    break;
                }
            }
            if (elsewhere) continue;
            AppMap.Action only = n.actions.get(key);
            if ("type".equals(only.kind)) continue;      // a field's contents are not a screen name
            String label = only.label;
            if (label.length() >= 3 && label.length() <= 24) return label;
        }
        return "";
    }

    private static boolean unique(String candidate, Node n, List<Node> group, boolean heading) {
        for (Node other : group) {
            if (other == n) continue;
            if (heading) {
                String theirs = other.heading.length() > 0 && !other.heading.equals(other.name())
                        ? other.heading : "";
                if (candidate.equals(theirs)) return false;
            } else if (candidate.equals(other.purpose)) {
                return false;
            }
        }
        return true;
    }

    /** The shortest part of an address that names it: the last path segment, not the host or a bare slash. */
    static String tail(String address) {
        if (address == null) return "";
        String a = address.trim();
        int scheme = a.indexOf("://");
        if (scheme >= 0) {
            int slash = a.indexOf('/', scheme + 3);
            a = slash < 0 ? "" : a.substring(slash);
        }
        while (a.endsWith("/")) a = a.substring(0, a.length() - 1);
        int cut = a.lastIndexOf('/');
        String seg = cut >= 0 ? a.substring(cut + 1) : a;
        return seg.length() == 0 ? "" : seg;
    }

    public Node node(String fingerprint) {
        return nodes.get(fingerprint);
    }

    public List<Node> nodes() {
        return new ArrayList<Node>(nodes.values());
    }

    public List<Edge> edges() {
        return new ArrayList<Edge>(edges);
    }

    public List<Edge> edgesFrom(String fingerprint) {
        List<Edge> out = new ArrayList<Edge>();
        for (Edge e : edges) if (e.from.equals(fingerprint)) out.add(e);
        return out;
    }

    /** Has this exact action been taken from this screen before? */
    public boolean tried(String fingerprint, String actionKey) {
        for (Edge e : edges) if (e.from.equals(fingerprint) && e.action.key.equals(actionKey)) return true;
        return false;
    }

    public Edge record(String from, Action action, int step) {
        Edge e = new Edge(from, action, step);
        edges.add(e);
        return e;
    }

    /**
     * The actions safe to take now: everything untried except the one-way doors, which are held back until
     * there is nothing else left anywhere. Taking a logout in the middle of a run ends the run.
     */
    public List<Action> untriedSafe(Node n) {
        List<Action> out = new ArrayList<Action>();
        for (Action a : untried(n)) if (!a.oneWay) out.add(a);
        return out;
    }

    public boolean anySafeUntried() {
        for (Node n : nodes.values()) if (!untriedSafe(n).isEmpty()) return true;
        return false;
    }

    /** The actions on this screen nobody has tried yet, in reading order. */
    public List<Action> untried(Node n) {
        List<Action> out = new ArrayList<Action>();
        if (n == null) return out;
        for (Action a : n.actions.values()) if (!tried(n.fingerprint, a.key)) out.add(a);
        return out;
    }

    /** Screens that still hold something untried. */
    public List<Node> unfinished() {
        List<Node> out = new ArrayList<Node>();
        for (Node n : nodes.values()) if (!untried(n).isEmpty()) out.add(n);
        return out;
    }

    public boolean anyUntried() {
        return !unfinished().isEmpty();
    }

    /** The screen a back from here is known to reach, or "" when that is not known yet. */
    public String backTarget(String fingerprint) {
        for (Edge e : edgesFrom(fingerprint)) {
            if ("back".equals(e.action.kind) && e.navigated()) return e.to;
        }
        return "";
    }

    /** The shortest known way back to a screen with something untried, as a list of screens to walk. */
    public List<String> routeToUnfinished(String from) {
        List<String> out = new ArrayList<String>();
        String at = from;
        for (int hops = 0; hops < 12; hops++) {
            String back = backTarget(at);
            if (back.length() == 0) break;
            out.add(back);
            Node n = nodes.get(back);
            if (n != null && !untried(n).isEmpty()) return out;
            at = back;
        }
        return out;
    }

    public int deadEdges() {
        int n = 0;
        for (Edge e : edges) if ("same".equals(e.outcome)) n++;
        return n;
    }

    public int misleadingEdges() {
        int n = 0;
        for (Edge e : edges) if (e.misleading) n++;
        return n;
    }

    public int walls() {
        int n = 0;
        for (Edge e : edges) if ("wall".equals(e.outcome) || "blocked".equals(e.outcome)) n++;
        return n;
    }

    /** Screens with nothing to act on at all. */
    public List<Node> deadEnds() {
        List<Node> out = new ArrayList<Node>();
        for (Node n : nodes.values()) if (n.actions.isEmpty()) out.add(n);
        return out;
    }

    /** Screens whose only known ways out lead to screens already seen, with nothing untried. */
    public List<Node> onlyLeadsBack() {
        List<Node> out = new ArrayList<Node>();
        for (Node n : nodes.values()) {
            List<Edge> from = edgesFrom(n.fingerprint);
            if (from.isEmpty() || !untried(n).isEmpty()) continue;
            boolean anyNew = false;
            for (Edge e : from) if (e.navigated() && !e.to.equals(n.fingerprint)) anyNew = true;
            if (!anyNew) out.add(n);
        }
        return out;
    }

    public String line() {
        return nodes.size() + " screens, " + edges.size() + " transitions, " + unfinished().size()
                + " with something untried";
    }
}
