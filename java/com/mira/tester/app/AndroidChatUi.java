package com.mira.tester.app;

import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;

import com.mira.tester.core.ChatUi;
import com.mira.tester.core.Log;
import com.mira.tester.core.ScreenModel;
import com.mira.tester.core.UiNode;

import java.util.ArrayList;
import java.util.List;

/** ChatUi backed by the accessibility service: read the screen, set the text, tap send or an option. */
public class AndroidChatUi implements ChatUi {

    /** How long one input lookup keeps polling before it gives up. */
    private static final long LOOKUP_MS = 6000;
    private static final long POLL_MS = 250;

    private String lastProblem = null;
    private boolean lastInputMissing = false;
    private String lastLook = "no look yet";

    public String lastSendProblem() { return lastProblem; }

    public boolean lastFailureWasInputMissing() { return lastInputMissing; }

    private MiraService svc() {
        MiraService s = MiraService.get();
        if (s == null) throw new IllegalStateException("Mira's accessibility service is off. "
                + "Turn it on in Settings > Accessibility > Mira.");
        return s;
    }

    private UiNode root() {
        return svc().screenRoot();
    }

    public List<String> readLines() {
        List<String> v = ScreenModel.lines(root());
        return v == null ? new ArrayList<String>() : v;
    }

    public List<String> readReplyLines() {
        List<String> v = ScreenModel.replyLines(root(), svc().screenWidth());
        return v == null ? new ArrayList<String>() : v;
    }

    public boolean hasInput() {
        return ScreenModel.input(root()) != null;
    }

    public List<String> options() {
        return ScreenModel.options(root(), svc().screenHeight());
    }

    public String inputWhere() {
        UiNode in = ScreenModel.input(root());
        return in == null ? null : bounds(in);
    }

    public boolean hasInputLoose() {
        UiNode r = root();
        return ScreenModel.input(r) != null || ScreenModel.inputLoose(r) != null;
    }

    /** What the screen read saw, so a "no input box" conclusion can be checked afterwards. */
    public String inputDiagnosis() {
        UiNode r = root();
        int appWindows = svc().appWindowCount();
        boolean strict = ScreenModel.input(r) != null;
        boolean loose = ScreenModel.inputLoose(r) != null;
        // an empty tree counts as one node (the composite root); say zero instead of flattering it
        int nodes = appWindows == 0 ? 0 : ScreenModel.nodeCount(r);
        return appWindows + "/" + svc().windowCount() + " app windows, " + nodes + " nodes, "
                + (appWindows == 0 ? 0 : ScreenModel.editableCount(r)) + " editable, box="
                + (strict ? "yes" : loose ? "there but reported hidden" : "no")
                + (appWindows == 0 ? ", nothing of the app's window is readable" : "");
    }

    /**
     * Every tappable control the reader can see: class, text, description, clickable and bounds. This is the
     * line that ends the guessing when a screen's buttons are not being picked up.
     */
    public String controlsDump() {
        UiNode r = root();
        List<UiNode> clickables = new ArrayList<UiNode>();
        ScreenModel.collectControls(r, clickables);
        StringBuilder b = new StringBuilder();
        b.append(clickables.size()).append(" tappable controls");
        if (clickables.isEmpty()) b.append(": none in the tree");
        for (int i = 0; i < Math.min(12, clickables.size()); i++) {
            UiNode n = clickables.get(i);
            int[] bo = n.bounds();
            b.append("\n  ").append(i + 1).append(". ").append(n.cls())
                    .append(" text=\"").append(ScreenModel.label(n)).append("\"")
                    .append(" desc=\"").append(n.desc() == null ? "" : n.desc().trim()).append("\"")
                    .append(" visible=").append(n.visible())
                    .append(" enabled=").append(n.enabled())
                    .append(" bounds=[").append(bo[0]).append(",").append(bo[1]).append(",").append(bo[2])
                    .append(",").append(bo[3]).append("]");
        }
        return b.toString();
    }

    public boolean waitForInput(long ms) {
        return findInput(ms) != null;
    }

    public boolean typeAndSend(String text) throws Exception {
        lastProblem = null;
        lastInputMissing = false;
        UiNode in = findInput(LOOKUP_MS);
        if (in == null) {
            lastInputMissing = true;
            lastProblem = "Mira could not find the message box on the chat screen (" + lastLook + ")";
            Log.add("send: no text box on screen (" + lastLook + ")");
            return false;
        }
        UiNode voice = ScreenModel.voiceControl(root(), in);
        Log.add("send: text box at " + bounds(in)
                + (voice == null ? ", no voice control in the row" : ", voice control at " + bounds(voice)));
        if (!setText(in, text)) {
            Log.add("send: the app refused the text");
            lastProblem = "Mira found the message box but the app refused the text";
            return false;
        }
        boolean ok = sendIt(text, voice, 0);
        if (!ok) {
            lastProblem = "Mira typed the message but could not send it, after trying the send button, "
                    + "the keyboard's send action and a tap where the voice button was";
        }
        return ok;
    }

    /**
     * Wysa shows the mic until the box has text, then swaps in the send button. So: poll for a
     * real send control, fall back to the keyboard's send action, then tap the spot the mic had.
     * One retry, and every step is logged.
     */
    private boolean sendIt(String text, UiNode voice, int round) throws Exception {
        for (int i = 0; i < 15; i++) {
            if (!stillHolding(text)) {
                Log.add("send: sent" + (i == 0 ? "" : " after " + (i * 200) + " ms"));
                return true;
            }
            UiNode send = ScreenModel.send(root(), ScreenModel.input(root()));
            if (send != null) {
                Log.add("send: button \"" + ScreenModel.label(send) + "\" at " + bounds(send)
                        + (i == 0 ? "" : " after " + (i * 200) + " ms"));
                if (!click(send)) {
                    Log.add("send: no click action, tapping it");
                    tapCenter(send);
                }
                Thread.sleep(450);
                if (!stillHolding(text)) {
                    Log.add("send: ok");
                    return true;
                }
                Log.add("send: tapped it, the text is still in the box");
                break;
            }
            Thread.sleep(200);
        }

        if (stillHolding(text)) {
            Log.add("send: no send button, asking the keyboard to send");
            imeSend();
            Thread.sleep(450);
            if (!stillHolding(text)) {
                Log.add("send: sent with the keyboard action");
                return true;
            }
        }

        if (stillHolding(text) && voice != null) {
            Log.add("send: tapping the spot where the voice button was " + bounds(voice));
            tapCenter(voice);
            Thread.sleep(550);
            if (!stillHolding(text)) {
                Log.add("send: sent from that spot");
                return true;
            }
        }

        if (round == 0) {
            Log.add("send: nothing worked, retrying once");
            Thread.sleep(700);
            UiNode in2 = ScreenModel.input(root());
            UiNode voice2 = in2 == null ? null : ScreenModel.voiceControl(root(), in2);
            return sendIt(text, voice2 == null ? voice : voice2, 1);
        }
        Log.add("send: gave up, the message is still in the box");
        return false;
    }

    /**
     * Finds the message box the way a person would: look again, and again, while the chat re-renders.
     * Each poll refreshes the tree from scratch. Between polls Mira gets its own panel out of the way,
     * tries the node the app says has input focus, accepts an editable node the app is reporting as
     * hidden, and nudges the chat list to its newest end. Every step is counted for the debug log.
     */
    private UiNode findInput(long budgetMs) {
        long start = System.currentTimeMillis();
        boolean collapsed = false;
        boolean scrolled = false;
        boolean composerTapped = false;
        int poll = 0;
        int windows = 0;
        int appWindows = 0;
        int nodes = 0;
        int editables = 0;
        while (true) {
            poll++;
            UiNode root = root();                       // a fresh tree, never a stale one
            nodes = ScreenModel.nodeCount(root);
            editables = ScreenModel.editableCount(root);
            try {
                windows = svc().windowCount();
                appWindows = svc().appWindowCount();
            } catch (Exception ignored) {
            }

            UiNode in = ScreenModel.input(root);
            String how = "text box";
            if (in == null) {
                in = focusedInput();
                how = "focused text field";
            }
            if (in == null) {
                in = ScreenModel.inputLoose(root);
                how = "editable node the app was reporting as hidden";
            }
            if (in != null) {
                if (poll > 1) {
                    Log.add("input lookup: found the " + how + " on poll " + poll + " after "
                            + (System.currentTimeMillis() - start) + " ms (" + appWindows + "/" + windows
                            + " app windows, " + nodes + " nodes, " + editables + " editable)");
                }
                lastLook = appWindows + "/" + windows + " app windows, " + nodes + " nodes, "
                        + editables + " editable, found on poll " + poll;
                return in;
            }

            if (!collapsed && appWindows == 0) {
                // Only when the app's own window cannot be read at all, and only once: collapsing used to be
                // tried on every lookup and left the tree emptier than it found it (0 app windows, 1 node,
                // 31 s of retries). If the read does not come back, the panel goes back and Mira reads with
                // it open, which is what worked before.
                collapsed = true;
                if (BubbleService.collapseIfExpanded()) {
                    Log.add("input lookup: the app window was not readable, so Mira's own panel was collapsed "
                            + "to clear the view");
                    try {
                        Thread.sleep(400);
                    } catch (InterruptedException e) {
                        return null;
                    }
                    if (svc().appWindowCount() == 0) {
                        boolean back = BubbleService.restorePanel();
                        Log.add("input lookup: collapsing the panel did not restore the read ("
                                + svc().appWindowCount() + "/" + svc().windowCount() + " app windows, "
                                + ScreenModel.nodeCount(root()) + " nodes), so the panel is "
                                + (back ? "back and Mira keeps reading with it open" : "still closed"));
                    }
                    continue;
                }
            }

            if (!composerTapped && poll >= 2) {
                // The app may not expose its composer as a text field at all: a clickable pill with a hint inside,
                // and the real field appears once it is tapped. Tapping it is not a guess: the label has to be an
                // input hint and the row has to be wide and at the foot of the screen.
                composerTapped = true;
                UiNode row = ScreenModel.composer(root, svc().screenHeight());
                if (row != null) {
                    Log.add("input lookup: the composer is not exposed as a text field, so Mira taps the row \""
                            + ScreenModel.controlLabel(row) + "\" to bring the field up");
                    tapCenter(row);
                    try {
                        Thread.sleep(400);
                    } catch (InterruptedException e) {
                        return null;
                    }
                    continue;
                }
            }

            if (!scrolled && poll >= 3) {
                scrolled = true;
                boolean ok = false;
                try {
                    ok = svc().scrollForward();
                } catch (Exception e) {
                    Log.add("input lookup: scroll failed: " + e);
                }
                if (ok) {
                    Log.add("input lookup: scrolled the chat to its newest messages");
                    continue;
                }
            }

            if (System.currentTimeMillis() - start >= budgetMs) {
                lastLook = appWindows + "/" + windows + " app windows, " + nodes + " nodes, "
                        + editables + " editable, " + poll + " looks over "
                        + (System.currentTimeMillis() - start) + " ms, panel "
                        + (BubbleService.panelExpanded() ? "still open" : "closed");
                Log.add("input lookup: gave up, " + lastLook);
                return null;
            }
            try {
                Thread.sleep(POLL_MS);
            } catch (InterruptedException e) {
                return null;
            }
        }
    }

    /** The node the app itself says has input focus, which survives a tree that reports it hidden. */
    private UiNode focusedInput() {
        try {
            UiNode f = svc().focusedInput();
            if (f == null) return null;
            if (!(f instanceof A11yNode)) return null;
            String cls = f.cls() == null ? "" : f.cls();
            if (!f.editable() && !cls.contains("EditText") && !cls.contains("TextField")) return null;
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    private boolean setText(UiNode in, String text) throws Exception {
        AccessibilityNodeInfo node = ((A11yNode) in).n;
        try {
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        } catch (Exception ignored) {
        }
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        boolean set = false;
        try {
            set = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
        } catch (Exception ignored) {
        }
        if (!set) {
            Log.add("send: set text refused, tapping the box first");
            tapCenter(in);
            Thread.sleep(250);
            try {
                UiNode again = ScreenModel.input(root());
                AccessibilityNodeInfo n2 = again == null ? node : ((A11yNode) again).n;
                set = n2.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
            } catch (Exception ignored) {
            }
        }
        if (set) Thread.sleep(250);
        return set;
    }

    /** The keyboard's own send/enter action on the message box. */
    private void imeSend() {
        try {
            UiNode in = ScreenModel.input(root());
            if (in == null || !(in instanceof A11yNode)) return;
            AccessibilityNodeInfo node = ((A11yNode) in).n;
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            if (android.os.Build.VERSION.SDK_INT < 30) {
                Log.add("send: this Android version has no keyboard send action");
                return;
            }
            // The platform exposes this as an AccessibilityAction object; performAction takes its id.
            int imeEnter = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId();
            boolean ok = node.performAction(imeEnter);
            Log.add("send: keyboard send action " + (ok ? "accepted" : "refused"));
        } catch (Exception e) {
            Log.add("send: keyboard send action failed: " + e);
        }
    }

    private static String bounds(UiNode n) {
        int[] b = n.bounds();
        return "(" + b[0] + "," + b[1] + "-" + b[2] + "," + b[3] + ")";
    }

    public boolean tapRetry() throws Exception {
        UiNode retry = ScreenModel.retryControl(root());
        if (retry == null) return false;
        Log.add("send: tapping the bot's \"" + ScreenModel.label(retry) + "\" control");
        if (!click(retry)) tapCenter(retry);
        Thread.sleep(300);
        return true;
    }

    public boolean tapOption(String label) throws Exception {
        UiNode target = findByLabel(label);
        if (target == null) return false;
        if (!click(target)) tapCenter(target);
        Thread.sleep(300);
        return true;
    }

    /** Text currently sitting in the message box (empty when it was sent). */
    private boolean stillHolding(String text) {
        try {
            UiNode in = ScreenModel.input(root());
            if (in == null) return false;
            String t = ScreenModel.label(in);
            return t != null && t.trim().equals(text.trim());
        } catch (Exception e) {
            return false;
        }
    }

    private UiNode findByLabel(String label) {
        List<UiNode> clickables = new ArrayList<UiNode>();
        collect(root(), clickables, 0);
        for (UiNode n : clickables) {
            if (ScreenModel.controlLabel(n).equalsIgnoreCase(label)) return n;
        }
        for (UiNode n : clickables) {
            if (ScreenModel.controlLabel(n).toLowerCase().contains(label.toLowerCase())) return n;
        }
        return null;
    }

    private void collect(UiNode n, List<UiNode> out, int depth) {
        if (n == null || depth > 60) return;
        if (!n.visible()) return;
        if (n.clickable() && ScreenModel.controlLabel(n).length() > 0) out.add(n);
        int c = n.childCount();
        for (int k = 0; k < c; k++) collect(n.child(k), out, depth + 1);
    }

    private boolean click(UiNode n) {
        if (!(n instanceof A11yNode)) return false;
        AccessibilityNodeInfo node = ((A11yNode) n).n;
        for (int up = 0; node != null && up < 4; up++) {
            if (node.isClickable()) {
                try {
                    if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
                } catch (Exception ignored) {
                }
            }
            node = node.getParent();
        }
        return false;
    }

    private void tapCenter(UiNode n) {
        int[] b = n.bounds();
        int x = (b[0] + b[2]) / 2;
        int y = (b[1] + b[3]) / 2;
        try {
            Path p = new Path();
            p.moveTo(Math.max(1, x), Math.max(1, y));
            GestureDescription.Builder gb = new GestureDescription.Builder();
            gb.addStroke(new GestureDescription.StrokeDescription(p, 0, 60));
            svc().dispatchGesture(gb.build(), null, null);
        } catch (Exception ignored) {
        }
    }
}
