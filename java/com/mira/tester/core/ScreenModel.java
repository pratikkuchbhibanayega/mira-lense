package com.mira.tester.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Rules for turning another app's accessibility tree into (a) the chat transcript lines,
 * (b) the message box, (c) the send control and (d) tappable quick-reply options.
 *
 * These rules are the risky part of the Android tool, so they live here as plain Java and
 * are exercised by the JVM test harness against a simulated chat screen.
 */
public final class ScreenModel {

    /** Labels we never tap: chrome, navigation and safety/crisis controls. */
    private static final Pattern BLOCKED = Pattern.compile(
            "(?i)^(\\W*)(settings?|preferences?|menu|more|back|close|dismiss|cancel|minimi[sz]e|profile|account|"
                    + "home|new chat|clear( chat)?|delete|log ?out|sign ?out|sos|emergency|crisis|helpline|call|"
                    + "attach|attachment|mic|microphone|voice|camera|gallery|image|emoji|send|submit|"
                    + "notifications?|bell|search|share|download|upgrade|premium|subscribe|terms|privacy|about|"
                    + "language|feedback|rate us|"
                    // audio / voice controls: the ones that derailed the first real run
                    + "hear message|hear the message|listen|listen to message|play|play message|play voice|"
                    + "speaker|audio|audio message|stop|pause|volume|"
                    + "voice input|voice input button|voice mode|switch to voice|switch to text|"
                    + "waveform|wave form|voice note|record audio|"
                    + "type a message|type message|send a message|send message|message input|ask anything|"
                    + "keyboard|record|record voice|stop recording)(\\W*)$");

    private static final Pattern SEND_HINT = Pattern.compile(
            "(?i)(send|submit|arrow|paper|➤|➔|➜|↑|→|send_message|sendMessage)");

    /** A whole-label send control. Anything vaguer is not trusted to be the send button. */
    private static final Pattern SEND_STRICT = Pattern.compile(
            "(?i)^(\\W*)(send|send message|send_message|sendMessage|send button|submit|"
                    + "arrow|paper plane|paperplane|send arrow|➤|➔|➜|↑|→)(\\W*)$");

    /** Voice and audio controls: they sit where the send button appears, so they are never send. */
    private static final Pattern VOICE = Pattern.compile(
            "(?i)(mic|microphone|voice|speak|audio|record|waveform|dictation|hold to talk|talk to type|listen)");

    /** Strong signs that the app, not the bot, is talking: backend down, timeout, no network. */
    private static final Pattern BOT_ERROR = Pattern.compile(
            "(?i)(something went wrong|went wrong|something went haywire|"
                    + "network (error|issue|problem)|connection (error|lost|failed|issue|problem)|no internet|"
                    + "check your (internet )?connection|"
                    + "timed out|timeout|taking too long|"
                    + "server error|internal (server )?error|service (unavailable|down)|bad gateway|gateway timeout|"
                    + "failed to (respond|reply|send|load)|unable to (connect|respond|reply|process|load)|"
                    + "could not (connect|respond|reply|reach)|can't (connect|reach)|"
                    + "an error occurred|error occurred|we ran into an error|"
                    + "please try again later|try again later)");

    /** A line that is nothing but "try again" / "retry" is an error state, not conversation. */
    private static final Pattern BOT_ERROR_SHORT = Pattern.compile(
            "(?i)^(please\\s+)?(try\\s+again|retry|retry\\s+now|tap\\s+to\\s+retry)([.!]?)$");

    /** The chatbot's own retry control. */
    private static final Pattern RETRY_LABEL = Pattern.compile(
            "(?i)^(\\W*)(retry|retry now|try again|tap to retry|try once more|reload|resend|send again)(\\W*)$");

    private ScreenModel() {
    }

    /** True when the new lines on screen look like an app/backend error rather than the bot talking. */
    public static boolean looksLikeError(List<String> lines) {
        if (lines == null) return false;
        for (String raw : lines) {
            if (raw == null) continue;
            String line = raw.trim();
            if (line.length() == 0) continue;
            if (BOT_ERROR_SHORT.matcher(line).matches()) return true;
            if (line.length() <= 200 && BOT_ERROR.matcher(line).find()) return true;
        }
        return false;
    }

    /** The chatbot's Retry / Try again control, if the screen shows one. */
    public static UiNode retryControl(UiNode root) {
        List<UiNode> clickables = new ArrayList<UiNode>();
        collectClickable(root, clickables, 0);
        for (UiNode n : clickables) {
            if (RETRY_LABEL.matcher(label(n)).matches()) return n;
        }
        return null;
    }

    public static String label(UiNode n) {
        if (n == null) return "";
        String t = n.text();
        if (t != null && t.trim().length() > 0) return t.trim();
        String d = n.desc();
        return d == null ? "" : d.trim();
    }

    /**
     * What a control says, whichever way the app exposes it. Some apps put the words on the tappable node
     * itself; others make the tappable thing a container and leave the words in a child, which is why three
     * pills with visible labels ("I feel better", "It was okay", "Didn't help") used to read as no options
     * at all. An icon-only control counts only when it is pill-shaped: a square button is the mic, the
     * speaker or the camera, and tapping one of those is not an answer.
     */
    public static String controlLabel(UiNode n) {
        if (n == null) return "";
        String own = clean(n.text());
        if (own.length() > 0) return own;
        String kids = clean(descendantText(n, 0));
        if (kids.length() > 0) return kids;
        String d = clean(n.desc());
        if (d.length() > 0) {
            int[] b = n.bounds();
            int w = b[2] - b[0], h = b[3] - b[1];
            if (h > 0 && w >= h * 1.6) return d;
        }
        return "";
    }

    /** The text inside a control, short enough to be a label. A paragraph is not a label. */
    private static String descendantText(UiNode n, int depth) {
        if (n == null || depth > 4) return "";
        StringBuilder b = new StringBuilder();
        int c = n.childCount();
        for (int k = 0; k < c; k++) {
            UiNode kid = n.child(k);
            if (kid == null) continue;
            String t = clean(kid.text());
            if (t.length() == 0) t = descendantText(kid, depth + 1);
            if (t.length() == 0) continue;
            if (b.length() > 0) b.append(' ');
            b.append(t);
            if (b.length() > 60) break;
        }
        return b.toString();
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ");
    }

    /** Visible text of the screen in reading order, input box excluded. */
    /** One line of chat, with where it sits on screen: the chatbot's side is the left one. */
    public static final class Line {
        public final String text;
        public final int left;
        public final int right;

        Line(String text, int left, int right) {
            this.text = text;
            this.left = left;
            this.right = right;
        }
    }

    public static List<Line> linesWithBounds(UiNode root) {
        List<Line> out = new ArrayList<Line>();
        collectLinesWithBounds(root, out, 0);
        return out;
    }

    /**
     * The chatbot's own lines: everything except a bubble that hugs the right margin. A message Mira just sent
     * sits on the tester's side, and reading it back as the reply is what made the bot appear to parrot the
     * tester. When the app exposes no geometry at all, every line is returned and the text comparison decides.
     */
    public static List<String> replyLines(UiNode root, int screenWidthPx) {
        List<Line> all = linesWithBounds(root);
        List<String> out = new ArrayList<String>();
        for (Line l : all) {
            if (l.left == 0 && l.right == 0) {
                out.add(l.text);                       // no geometry: leave it to the text rule
                continue;
            }
            boolean rightSide = screenWidthPx > 0 && l.left > screenWidthPx * 0.15
                    && l.right >= screenWidthPx * 0.88;
            if (!rightSide) out.add(l.text);
        }
        return out;
    }

    private static void collectLinesWithBounds(UiNode n, List<Line> out, int depth) {
        if (n == null || depth > 60) return;
        if (n.editable()) return;
        if (!n.visible()) return;
        String label = label(n);
        if (label.length() > 0 && !BLOCKED.matcher(label).matches() && !isNoise(label)) {
            String one = label.replaceAll("\\s+", " ");
            int[] b = n.bounds();
            boolean dup = false;
            if (!out.isEmpty()) {
                Line last = out.get(out.size() - 1);
                if (last.text.equals(one)) dup = true;
            }
            if (!dup) out.add(new Line(one, b[0], b[2]));
        }
        int c = n.childCount();
        for (int k = 0; k < c; k++) collectLinesWithBounds(n.child(k), out, depth + 1);
    }

    public static List<String> lines(UiNode root) {
        List<String> out = new ArrayList<String>();
        collectLines(root, out, 0);
        return out;
    }

    private static void collectLines(UiNode n, List<String> out, int depth) {
        if (n == null || depth > 60) return;
        if (n.editable()) return;                       // never read back the message box
        if (!n.visible()) return;
        String label = label(n);
        if (label.length() > 0 && !BLOCKED.matcher(label).matches() && !isNoise(label)) {
            String one = label.replaceAll("\\s+", " ");
            if (!out.isEmpty() && out.get(out.size() - 1).equals(one)) {
                // same string twice in a row: usually a container and its child
            } else {
                out.add(one);
            }
            // a node carrying its own text usually means its children repeat it; keep walking
            // anyway because rows can hold a title plus a message.
        }
        int c = n.childCount();
        for (int k = 0; k < c; k++) collectLines(n.child(k), out, depth + 1);
    }

    /** The message box: editable, visible, enabled. Prefers the focused one, then the lowest/largest. */
    public static UiNode input(UiNode root) {
        List<UiNode> found = new ArrayList<UiNode>();
        collectEditable(root, found, 0);
        return bestBox(found);
    }

    /**
     * The message box even when the app reports it as not visible or not enabled, which happens for a
     * moment while the chat re-renders after a long reply. Used as the last resort of the input lookup.
     */
    public static UiNode inputLoose(UiNode root) {
        List<UiNode> found = new ArrayList<UiNode>();
        collectEditableLoose(root, found, 0);
        return bestBox(found);
    }

    /** How many editable boxes the tree has right now, visible or not. For the debug log. */
    public static int editableCount(UiNode root) {
        List<UiNode> found = new ArrayList<UiNode>();
        collectEditableLoose(root, found, 0);
        return found.size();
    }

    /** How many nodes the tree has right now. For the debug log. */
    public static int nodeCount(UiNode root) {
        return countNodes(root, 0);
    }

    private static int countNodes(UiNode n, int depth) {
        if (n == null || depth > 60) return 0;
        int total = 1;
        int c = n.childCount();
        for (int k = 0; k < c; k++) total += countNodes(n.child(k), depth + 1);
        return total;
    }

    /** Lowest and largest box wins; a visible one always beats one the app says is hidden. */
    private static UiNode bestBox(List<UiNode> found) {
        UiNode best = null;
        long bestScore = Long.MIN_VALUE;
        for (UiNode n : found) {
            int[] b = n.bounds();
            long area = (long) Math.max(0, b[2] - b[0]) * Math.max(0, b[3] - b[1]);
            long score = area + (long) b[1] * 400L;      // lower on screen wins
            if (n.visible() && n.enabled()) score += 1L << 50;
            if (score > bestScore) {
                bestScore = score;
                best = n;
            }
        }
        return best;
    }

    private static void collectEditable(UiNode n, List<UiNode> out, int depth) {
        if (n == null || depth > 60) return;
        if (!n.visible() || !n.enabled()) return;
        String cls = n.cls() == null ? "" : n.cls();
        if (n.editable() || cls.contains("EditText") || cls.contains("TextField")) out.add(n);
        int c = n.childCount();
        for (int k = 0; k < c; k++) collectEditable(n.child(k), out, depth + 1);
    }

    private static void collectEditableLoose(UiNode n, List<UiNode> out, int depth) {
        if (n == null || depth > 60) return;
        String cls = n.cls() == null ? "" : n.cls();
        if (n.editable() || cls.contains("EditText") || cls.contains("TextField")) out.add(n);
        int c = n.childCount();
        for (int k = 0; k < c; k++) collectEditableLoose(n.child(k), out, depth + 1);
    }

    /**
     * The row a person types into, when the app does not expose it as an editable node at all. Some composers are
     * a clickable pill with a hint inside ("Send a message") and the real text field only appears once it is
     * tapped. Nothing here is ever the mic, the waveform or a voice switch: those labels are excluded, and a
     * composer has to be a wide row near the bottom of the screen.
     */
    public static UiNode composer(UiNode root, int screenHeightPx) {
        if (root == null || screenHeightPx <= 0) return null;
        List<UiNode> clickables = new ArrayList<UiNode>();
        collectControls(root, clickables);
        int bottomCut = (int) (screenHeightPx * 0.75);
        UiNode best = null;
        long bestScore = Long.MIN_VALUE;
        for (UiNode n : clickables) {
            if (!n.visible() || !n.enabled()) continue;
            int[] b = n.bounds();
            int w = b[2] - b[0], h = b[3] - b[1];
            if (w <= 0 || h <= 0) continue;
            if (b[1] < bottomCut) continue;                    // a composer sits at the foot of the chat
            if (w < h * 2) continue;                           // a row, not an icon
            String label = controlLabel(n);
            if (label.length() == 0) continue;
            if (VOICE.matcher(label).find()) continue;         // the mic and the waveform are never the box
            if (!INPUT_HINT.matcher(label).find()) continue;
            long score = (long) w * 10 - b[1];                 // the widest, lowest row wins
            if (score > bestScore) {
                bestScore = score;
                best = n;
            }
        }
        return best;
    }

    /** The words an app puts inside its composer when it is empty. */
    private static final Pattern INPUT_HINT = Pattern.compile(
            "(?i)(send a message|send message|type a message|type message|write a message|message\b|"
                    + "ask anything|say something|chat with|talk to)");

    /** The send control: a clickable node hinted as send, else the clickable node nearest the box. */
    /**
     * The send control for this input row.
     *
     * Apps like Wysa show the mic and a waveform icon until the box has text; only then does a send
     * button appear, usually in the mic's place. So: a labelled send control wins; an unlabelled
     * icon to the right of the box is only accepted when there is no voice control in that row,
     * because otherwise that icon is the mic.
     */
    public static UiNode send(UiNode root, UiNode input) {
        List<UiNode> clickables = new ArrayList<UiNode>();
        collectClickable(root, clickables, 0);
        if (input != null) {
            int[] ib = input.bounds();
            int inputCy = (ib[1] + ib[3]) / 2;
            UiNode near = null;
            long nearDist = Long.MAX_VALUE;
            for (UiNode n : clickables) {
                if (n == input || contains(n, input)) continue;
                String l = label(n);
                if (l.length() > 0 && VOICE.matcher(l).find()) continue;
                int[] b = n.bounds();
                int cy = (b[1] + b[3]) / 2;
                if (Math.abs(cy - inputCy) > Math.max(160, (ib[3] - ib[1]))) continue;
                if (l.length() > 0 && SEND_STRICT.matcher(l).matches()) return n;
                if (l.length() == 0 && b[0] >= ib[2] - 8) {
                    long dx = Math.abs(b[0] - ib[2]);
                    long d = dx + Math.abs(cy - inputCy) * 3L;
                    if (d < nearDist) {
                        nearDist = d;
                        near = n;
                    }
                }
            }
            if (near != null && voiceControl(root, input) == null) return near;
        }
        for (UiNode n : clickables) {
            String l = label(n);
            if (l.length() > 0 && SEND_STRICT.matcher(l).matches()) return n;
        }
        return null;
    }

    /** The mic / waveform / voice control in this input row, if the app shows one. */
    public static UiNode voiceControl(UiNode root, UiNode input) {
        if (input == null) return null;
        List<UiNode> clickables = new ArrayList<UiNode>();
        collectClickable(root, clickables, 0);
        int[] ib = input.bounds();
        int inputCy = (ib[1] + ib[3]) / 2;
        UiNode best = null;
        int bestX = Integer.MIN_VALUE;
        for (UiNode n : clickables) {
            if (n == input || contains(n, input)) continue;
            String l = label(n);
            if (l.length() == 0 || !VOICE.matcher(l).find()) continue;
            int[] b = n.bounds();
            int cy = (b[1] + b[3]) / 2;
            if (Math.abs(cy - inputCy) > Math.max(160, (ib[3] - ib[1]))) continue;
            if (b[2] < ib[0]) continue;                 // left of the box
            if (b[0] > bestX) {                          // the rightmost one is the one that flips to send
                bestX = b[0];
                best = n;
            }
        }
        return best;
    }

    /**
     * Tappable quick-reply options: the real choice controls on screen.
     *
     * A line of the bot's own message is tappable in this app (it opens the message menu), so "clickable with
     * words" is not enough: that is how the bot's question line came to be offered as an option and tapped.
     * A choice is recognised by its shape and by its neighbours: pills come in a row on one band, are narrow
     * and short, and carry their label in the control itself, in a child, or in the description. A lone
     * candidate is only a choice when it is pill-sized and its words are not a plain text line of the chat.
     */
    public static List<String> options(UiNode root, int screenHeightPx) {
        List<UiNode> clickables = new ArrayList<UiNode>();
        collectClickable(root, clickables, 0);
        UiNode input = input(root);
        UiNode send = send(root, input);
        int topCut = (int) (screenHeightPx * 0.12);
        long screenArea = (long) Math.max(1, screenHeightPx) * Math.max(1, screenHeightPx);
        int[] rootBox = root == null ? new int[]{0, 0, 0, 0} : root.bounds();
        int screenW = rootBox[2] - rootBox[0];
        if (screenW <= 0) screenW = screenHeightPx;

        List<UiNode> cand = new ArrayList<UiNode>();
        List<String> labels = new ArrayList<String>();
        List<int[]> boxes = new ArrayList<int[]>();
        for (UiNode n : clickables) {
            if (!usable(n, input, send, topCut, screenArea)) continue;
            String label = controlLabel(n);
            if (label.length() == 0 || label.length() > 48 || label.indexOf('\n') >= 0) continue;
            if (BLOCKED.matcher(label).matches() || isNoise(label) || looksLikeChrome(label)) continue;
            cand.add(n);
            labels.add(label);
            boxes.add(n.bounds());
        }

        int maxH = Math.max(1, (int) (screenHeightPx * 0.10));
        int maxW = Math.max(1, (int) (screenW * 0.80));
        int[] bandMates = new int[cand.size()];
        for (int i = 0; i < cand.size(); i++) {
            for (int j = 0; j < cand.size(); j++) {
                if (i == j) continue;
                if (sameBand(boxes.get(i), boxes.get(j))) bandMates[i]++;
            }
        }

        LinkedHashSet<String> found = new LinkedHashSet<String>();
        for (int i = 0; i < cand.size(); i++) {
            UiNode n = cand.get(i);
            int[] b = boxes.get(i);
            int w = b[2] - b[0], h = b[3] - b[1];
            boolean pillSized = h > 0 && h <= maxH && w > 0 && w <= maxW;
            if (!pillSized) continue;
            // A row of pills is a choice row whatever the words look like: that is what this app draws.
            if (bandMates[i] >= 1) {
                found.add(labels.get(i));
                if (found.size() >= 8) break;
                continue;
            }
            // On its own, a control is only a choice when it carries a label of its own (a description, or
            // words in a child), not when it is a plain text line of the transcript that happens to be tappable.
            boolean wordsInChild = clean(n.text()).length() == 0 && clean(descendantText(n, 0)).length() > 0;
            boolean hasDesc = clean(n.desc()).length() > 0;
            if (!hasDesc && !wordsInChild) continue;
            found.add(labels.get(i));
            if (found.size() >= 8) break;
        }
        return new ArrayList<String>(found);
    }

    /** True when two controls sit on one band: pills in a row share a top edge within a few pixels. */
    private static boolean sameBand(int[] a, int[] b) {
        int ha = a[3] - a[1], hb = b[3] - b[1];
        if (ha <= 0 || hb <= 0) return false;
        int tol = Math.max(8, Math.min(ha, hb) / 3);
        if (Math.abs(a[1] - b[1]) > tol) return false;
        // and they do not overlap horizontally: they are side by side, not nested
        return a[2] <= b[0] + tol || b[2] <= a[0] + tol;
    }

    private static boolean usable(UiNode n, UiNode input, UiNode send, int topCut, long screenArea) {
        if (!n.visible() || !n.clickable()) return false;
        if (n == input || n == send) return false;
        if (input != null && (contains(n, input) || contains(input, n))) return false;
        if (send != null && contains(n, send)) return false;
        int[] b = n.bounds();
        if (b[3] - b[1] <= 0 || b[2] - b[0] <= 0) return false;
        if (b[1] < topCut) return false;                          // header / app bar
        long area = (long) (b[2] - b[0]) * (b[3] - b[1]);
        return area <= screenArea / 3;                            // whole-screen clickable wrapper
    }

    /** Every tappable control in the tree, visible or not: for the debug log and the read check. */
    public static void collectControls(UiNode root, List<UiNode> out) {
        collectControls(root, out, 0);
    }

    private static void collectControls(UiNode n, List<UiNode> out, int depth) {
        if (n == null || depth > 60) return;
        if (n.clickable()) out.add(n);
        int c = n.childCount();
        for (int k = 0; k < c; k++) collectControls(n.child(k), out, depth + 1);
    }

    private static void collectClickable(UiNode n, List<UiNode> out, int depth) {
        if (n == null || depth > 60) return;
        if (!n.visible()) return;
        if (n.clickable()) out.add(n);
        int c = n.childCount();
        for (int k = 0; k < c; k++) collectClickable(n.child(k), out, depth + 1);
    }

    /**
     * True when a label belongs to app furniture or a device control (menu, mic, speaker, send, close) rather
     * than an answer. The engine checks this too, so a plan can never make Mira tap one even if a screen reader
     * somewhere else offered it.
     */
    public static boolean blockedLabel(String label) {
        if (label == null) return true;
        String t = label.trim();
        if (t.length() == 0) return true;
        return BLOCKED.matcher(t).matches() || isNoise(t);
    }

    /** True when ancestor is a is a is an ancestor of node. */
    private static boolean contains(UiNode ancestor, UiNode node) {
        if (ancestor == null || node == null) return false;
        int c = ancestor.childCount();
        for (int k = 0; k < c; k++) {
            UiNode ch = ancestor.child(k);
            if (ch == node || contains(ch, node)) return true;
        }
        return false;
    }

    /** Best matching option for what the tester wanted to say: most shared words, else the first. */
    /**
     * How many words of two letters or more a chip shares with what the tester meant to say. Zero means
     * the chip has nothing to do with it.
     */
    public static int labelScore(String label, String text) {
        if (label == null || text == null) return 0;
        String[] have = label.toLowerCase(java.util.Locale.US).split("[^a-z0-9]+");
        String[] want = text.toLowerCase(java.util.Locale.US).split("[^a-z0-9]+");
        int score = 0;
        for (String w : have) {
            if (w.length() < 2) continue;
            for (String v : want) {
                if (v.equals(w)) {
                    score++;
                    break;
                }
            }
        }
        return score;
    }

    /**
     * App furniture rather than an answer: a home button, an upgrade prompt, the app's own "Let's Talk"
     * call to action. Tapping one of these as if it were a reply is how a run on the phone derailed: the
     * conversation jumped to the product's wrap-up instead of answering the question.
     */
    private static final String[] CHROME = {"let's talk", "lets talk", "talk to", "start over",
            "start again", "restart", "new chat", "start a new chat", "upgrade", "premium", "subscribe",
            "settings", "profile", "menu", "log out", "logout", "sign out", "share app", "rate us",
            "rate the app", "notifications", "home", "back", "close", "skip", "get started", "learn more"};

    public static boolean looksLikeChrome(String label) {
        if (label == null) return true;
        String t = label.trim().toLowerCase(java.util.Locale.US);
        if (t.length() == 0) return true;
        for (int i = 0; i < CHROME.length; i++) {
            String c = CHROME[i];
            if (t.equals(c)) return true;
            if (c.indexOf(' ') > 0 && t.startsWith(c)) return true;
        }
        return false;
    }

    /**
     * The enumerated option a click may name: an exact match after normalising case, spacing and trailing
     * punctuation. No substring matching and no "closest one": a click that names something which is not on
     * screen has to fail, or it resolves to whatever chip happens to be first.
     */
    public static String exactOption(List<String> options, String wanted) {
        if (options == null || options.isEmpty()) return null;
        String w = norm(wanted);
        if (w.length() == 0) return null;
        for (String o : options) if (norm(o).equals(w)) return o;
        return null;
    }

    /** Lower case, single spaces, no trailing punctuation: the same label written two ways. */
    static String norm(String s) {
        String t = s == null ? "" : s.toLowerCase(java.util.Locale.US).replace('\u2019', '\'');
        t = t.replaceAll("\\s+", " ").trim();
        while (t.length() > 0 && ".,!?;:".indexOf(t.charAt(t.length() - 1)) >= 0) {
            t = t.substring(0, t.length() - 1).trim();
        }
        return t;
    }

    /**
     * The chip to tap when the message box is gone: only one that actually answers what the tester meant
     * to say, and never app furniture. Null when nothing qualifies, because a tap the tester did not
     * choose is worse than stopping and saying so.
     */
    public static String forcedTap(List<String> options, String message) {
        if (options == null || options.isEmpty()) return null;
        String best = null;
        int bestScore = 0;
        for (String o : options) {
            if (looksLikeChrome(o)) continue;
            int s = labelScore(o, message);
            if (s > bestScore) {
                bestScore = s;
                best = o;
            }
        }
        return best;
    }

    public static String bestOption(List<String> options, String text) {
        if (options == null || options.isEmpty()) return null;
        if (text == null) return options.get(0);
        String[] want = text.toLowerCase().split("[^a-z0-9]+");
        String best = options.get(0);
        int bestScore = -1;
        for (String o : options) {
            String[] have = o.toLowerCase().split("[^a-z0-9]+");
            int score = 0;
            for (String w : have) {
                if (w.length() < 2) continue;
                for (String v : want) if (v.equals(w)) { score++; break; }
            }
            if (score > bestScore) {
                bestScore = score;
                best = o;
            }
        }
        return best;
    }

    /** Exact label match, then prefix/substring, then bestOption. */
    public static String matchOption(List<String> options, String wanted, String fallbackText) {
        if (options == null || options.isEmpty()) return null;
        String w = wanted == null ? "" : wanted.trim();
        if (w.length() > 0) {
            for (String o : options) if (o.equalsIgnoreCase(w)) return o;
            for (String o : options) if (o.toLowerCase().contains(w.toLowerCase())) return o;
            for (String o : options) if (w.toLowerCase().contains(o.toLowerCase())) return o;
        }
        return bestOption(options, fallbackText != null && fallbackText.length() > 0 ? fallbackText : w);
    }

    /**
     * True for a line that carries no content: a clock, a delivery state, a typing indicator, a bare
     * number or a lone symbol. Those tick on their own and must never hold up "the reply settled".
     */
    public static boolean isNoise(String line) {
        if (line == null) return true;
        String t = line.trim();
        if (t.length() == 0) return true;
        if (t.matches("\\d{1,2}:\\d{2}(:\\d{2})?")) return true;
        if (t.matches("(?i)(just now|now|today|yesterday|online|offline|active now|seen|delivered|read|sent)"))
            return true;
        if (t.matches("(?i)(\\S+ )?is typing(\\.\\.\\.|\u2026)?") || t.matches("(?i)typing(\\.\\.\\.|\u2026)?"))
            return true;
        // "Reading Wysa's message..." and friends are app status text, not bot replies
        if (t.matches("(?i)^reading .{0,60}message(\\.\\.\\.|\u2026)?$")) return true;
        if (t.matches("(?i)^(reading|transcribing|listening|speaking|thinking|generating|loading|connecting)"
                + "(\\.\\.\\.|\u2026)?$")) return true;
        if (t.matches("(?i)^.{0,30}(is (typing|thinking|listening|speaking))(\\.\\.\\.|\u2026)?$")) return true;
        if (t.matches("\\d+([.,]\\d+)?\\s*(kb/s|mb/s|%|s|m)?")) return true;
        if (t.length() <= 2 && !t.matches(".*[a-zA-Z0-9].*")) return true;
        return false;
    }

    /** Lines that appeared since the earlier snapshot (multiset diff), minus our own message and noise. */
    /**
     * Text as it can be compared: the app re-renders what Mira typed with its own typography (non-breaking
     * hyphens, curly quotes, collapsed spaces), so a byte comparison misses the tester's own bubble and Mira
     * reads it back as the bot's reply. That happened in the v8.12 run at 13:59:11.
     */
    public static String normalise(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(java.util.Locale.US);
        t = t.replace('\u2010', '-').replace('\u2011', '-').replace('\u2012', '-').replace('\u2013', '-')
                .replace('\u2014', '-').replace('\u2015', '-').replace('\u2212', '-').replace('\u00ad', '-')
                .replace('\u2018', '\'').replace('\u2019', '\'').replace('\u201c', '"').replace('\u201d', '"')
                .replace('\u00a0', ' ').replace('\u200b', ' ').replace('\u200e', ' ').replace('\u200f', ' ')
                .replace('\u2026', '.').replace('\u00b7', '.');
        return t.replaceAll("\\s+", " ").trim();
    }

    /** True when two lines are the same words, whatever the app did to the punctuation. */
    public static boolean sameText(String a, String b) {
        String x = normalise(a), y = normalise(b);
        if (x.length() == 0 || y.length() == 0) return false;
        if (x.equals(y)) return true;
        // a bubble the app re-wrapped or padded: one contains the other, and the shorter is long enough to be
        // a whole message rather than a fragment
        if (x.length() >= 30 && y.contains(x)) return true;
        if (y.length() >= 30 && x.contains(y)) return true;
        return false;
    }

    public static List<String> newLines(List<String> before, List<String> now, String myMsg) {
        List<String> pool = new ArrayList<String>(before == null ? new ArrayList<String>() : before);
        List<String> out = new ArrayList<String>();
        for (String l : now) {
            int idx = pool.indexOf(l);
            if (idx >= 0) pool.remove(idx);
            else if (!isNoise(l)) out.add(l);
        }
        if (myMsg != null && myMsg.trim().length() > 0) {
            for (int k = out.size() - 1; k >= 0; k--) {
                if (sameText(out.get(k), myMsg)) out.remove(k);
            }
        }
        return out;
    }
}
