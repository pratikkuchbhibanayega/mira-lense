package com.mira.tester.app;

import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.AccessibilityNodeInfo;

import com.mira.tester.audit.AppUi;
import com.mira.tester.audit.El;
import com.mira.tester.audit.Snapshot;
import com.mira.tester.core.Log;
import com.mira.tester.core.UiNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The audit loop's hands on the phone: read the app under test through the accessibility tree, and act only
 * on an element index Mira just read. Nothing here taps by label, so a control the model invented cannot be
 * touched.
 */
public final class AndroidAppUi implements AppUi {

    private final Map<Integer, UiNode> byIndex = new HashMap<Integer, UiNode>();
    private String pkg = "";
    /** Which read of the screen this is: every element carries it, and a tap must use the current one. */
    private int generation = 0;
    /** One gate for every capture on this phone, whichever path asks for it. */
    private static final Object SHOT_LOCK = new Object();
    /** The platform refuses captures closer together than this, with error 3. */
    private static final long MIN_SHOT_GAP_MS = 1500;
    private static long lastShotAt = 0;
    /** The last refusal code from the platform, so a retry only happens for the interval case. */
    private static int lastError = 0;

    public void setPackage(String p) {
        this.pkg = p == null ? "" : p;
    }

    private MiraService svc() {
        MiraService s = MiraService.get();
        if (s == null) throw new IllegalStateException("Mira's accessibility service is off. Turn it on in "
                + "Settings > Accessibility > Mira.");
        return s;
    }

    public String pkg() {
        MiraService s = MiraService.get();
        if (s == null) return pkg;
        String f = s.foregroundPackage();
        return f == null ? pkg : f;
    }

    public int screenHeight() {
        return svc().screenHeight();
    }

    public int screenWidth() {
        return svc().screenWidth();
    }

    public Snapshot read() {
        MiraService s = svc();
        generation++;
        UiNode root = s.screenRoot();
        List<El> els = new ArrayList<El>();
        byIndex.clear();
        int[] next = new int[]{1};
        walk(root, els, next, 0);
        String p = s.targetPackage() == null ? "" : s.targetPackage();
        if (els.isEmpty()) {
            // The line that settles an empty read: was the app not on screen, or on screen and unreadable?
            Log.add("read: nothing readable for target \"" + p + "\". Windows on screen: " + s.windowPackages());
        }
        String screen = s.windowTitle();
        if (s.systemWindowInFront()) {
            // The phone's own dialog is in front: say so, instead of borrowing the app's last screen name.
            screen = com.mira.tester.audit.Windows.windowName(
                    screen.length() == 0 ? "Dialog" : screen, true);
        }
        Snapshot snap = new Snapshot(p, screen, s.screenWidth(), s.screenHeight(), els);
        snap.gen = generation;
        for (El e : els) e.gen = generation;
        return snap;
    }

    /**
     * Put the keyboard away before the next action. Only done when a keyboard window is actually up, because
     * the back press that closes a keyboard would navigate the app when there is none.
     */
    public boolean hideKeyboard() {
        MiraService s = MiraService.get();
        if (s == null || !s.imeVisible()) return false;
        boolean pressed = s.back();
        try {
            Thread.sleep(250);
        } catch (InterruptedException ignored) {
        }
        return pressed;
    }

    private void walk(UiNode n, List<El> out, int[] next, int depth) {
        if (n == null || depth > 40 || out.size() > 400) return;
        boolean visible = n.visible();
        String text = n.text() == null ? "" : n.text().trim();
        String desc = n.desc() == null ? "" : n.desc().trim();
        String cls = n.cls() == null ? "" : n.cls();
        boolean editable = n.editable();
        boolean clickable = n.clickable();
        boolean hasWords = text.length() > 0 || desc.length() > 0;
        boolean worth = visible && (hasWords || editable || clickable);
        if (worth) {
            int[] b = n.bounds();
            if (b[2] - b[0] > 0 && b[3] - b[1] > 0) {
                int index = next[0]++;
                El el = new El(index, cls, idOf(n), text, desc, hintOf(n), b[0], b[1], b[2], b[3],
                        clickable, editable, n.cls() != null && cls.toLowerCase(java.util.Locale.US)
                        .contains("scroll"), checkableOf(n), checkedOf(n), n.enabled(), visible);
                el.selected = selectedOf(n);
                out.add(el);
                byIndex.put(index, n);
            }
        }
        int c = n.childCount();
        for (int i = 0; i < c; i++) walk(n.child(i), out, next, depth + 1);
    }

    private static String idOf(UiNode n) {
        try {
            AccessibilityNodeInfo a = ((A11yNode) n).n;
            String id = a.getViewIdResourceName();
            if (id == null) return "";
            int slash = id.indexOf('/');
            return slash >= 0 ? id.substring(slash + 1) : id;
        } catch (Exception e) {
            return "";
        }
    }

    private static String hintOf(UiNode n) {
        try {
            AccessibilityNodeInfo a = ((A11yNode) n).n;
            CharSequence h = a.getHintText();
            return h == null ? "" : h.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean checkableOf(UiNode n) {
        try {
            return ((A11yNode) n).n.isCheckable();
        } catch (Exception e) {
            return false;
        }
    }

    /** A chosen card or row is "selected" rather than "checked" on many apps, and it looks identical otherwise. */
    private static boolean selectedOf(UiNode n) {
        try {
            return ((A11yNode) n).n.isSelected();
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean checkedOf(UiNode n) {
        try {
            return ((A11yNode) n).n.isChecked();
        } catch (Exception e) {
            return false;
        }
    }

    public boolean tap(int index) {
        UiNode n = byIndex.get(index);
        if (n == null) {
            Log.add("tap: element " + index + " is no longer on screen");
            return false;
        }
        try {
            AccessibilityNodeInfo a = ((A11yNode) n).n;
            if (a.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                Log.add("tap: clicked " + index + " \"" + labelOf(n) + "\"");
                return true;
            }
        } catch (Exception ignored) {
        }
        // A control that does not accept a click action still responds to a finger on it.
        int[] b = n.bounds();
        boolean ok = tapAt((b[0] + b[2]) / 2, (b[1] + b[3]) / 2);
        Log.add("tap: " + (ok ? "touched" : "could not touch") + " " + index + " \"" + labelOf(n) + "\" at "
                + (b[0] + b[2]) / 2 + "," + (b[1] + b[3]) / 2);
        return ok;
    }

    private static String labelOf(UiNode n) {
        String t = n.text() == null ? "" : n.text().trim();
        if (t.length() > 0) return t;
        String d = n.desc() == null ? "" : n.desc().trim();
        return d;
    }

    public boolean type(int index, String text) {
        UiNode n = byIndex.get(index);
        if (n == null) return false;
        try {
            AccessibilityNodeInfo a = ((A11yNode) n).n;
            a.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
            Bundle b = new Bundle();
            b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            if (a.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) {
                Log.add("type: set \"" + text + "\" into " + index);
                return true;
            }
        } catch (Exception ignored) {
        }
        int[] b = n.bounds();
        tapAt((b[0] + b[2]) / 2, (b[1] + b[3]) / 2);
        sleep(300);
        try {
            UiNode again = svc().focusedInput();
            if (again == null) return false;
            AccessibilityNodeInfo a = ((A11yNode) again).n;
            Bundle bb = new Bundle();
            bb.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            boolean ok = a.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, bb);
            Log.add("type: " + (ok ? "set" : "could not set") + " \"" + text + "\" after tapping the field");
            return ok;
        } catch (Exception e) {
            Log.add("type: failed: " + e);
            return false;
        }
    }

    /**
     * One screenful more, read the way a person reads it: a swipe inside the content area, clear of the bottom
     * bar. The old route asked the first scrollable node it found to scroll forward, and on his feed that was a
     * pager or a tab strip: the app moved to another tab instead of the page moving. The swipe is tried first,
     * and the node route stays as a fallback for a screen where a gesture is not delivered.
     */
    public boolean scroll() {
        try {
            if (svc().swipeUp()) return true;
        } catch (Exception ignored) {
        }
        try {
            return svc().scrollForward();
        } catch (Exception e) {
            return false;
        }
    }

    public boolean back() {
        return svc().back();
    }

    /**
     * Back to the top of the screen, a step at a time and slowly.
     *
     * The return used to be a single jump, which read as the screen being thrown about. It now walks up in small
     * steps with a pause between them, and stops as soon as a step changes nothing - which is the top.
     */
    public boolean toTop() {
        try {
            String before = null;
            boolean moved = false;
            for (int i = 0; i < 8; i++) {
                // A gesture inside the content area, never a node asked to scroll. The node route took the
                // first scrollable thing it found, and on his Library screen that was a tab strip: walking the
                // reading back to the top moved the app to Talk and threw away a check the reading had found.
                if (!svc().swipeDown()) break;
                moved = true;
                sleep(180);
                String now = read().fingerprint();
                if (now.equals(before)) break;      // nothing moved: this is the top
                before = now;
            }
            return moved;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * A picture of the screen, for the checks that need pixels. API 30 and above only, and it needs
     * canTakeScreenshot in the accessibility config, which this app now declares. Returns null rather than
     * throwing when the phone is older, the window is protected, or the capture times out.
     */
    /**
     * One screenshot, behind one gate.
     *
     * The platform refuses a capture taken too soon after the previous one (error 3, INTERVAL_TIME_SHORT), and
     * there are two callers - the report pictures and the text reader - so a per-caller gap is not enough. The
     * gate here is static and holds the whole capture, so no two captures can overlap or sit inside the
     * platform's interval. Error 3 is retried after the gap rather than being reported as a dead end.
     */
    /**
     * A patch of the screen as a coarse colour grid, for the judgements only pixels can settle: did a card change
     * colour when it was chosen, is that button drawn as usable yet. Local only - nothing leaves the phone.
     */
    public int[] sample(int x, int y, int w, int h, int cols, int rows) {
        try {
            android.graphics.Bitmap full = screenshot();
            if (full == null) return null;
            int left = Math.max(0, x), top = Math.max(0, y);
            int width = Math.min(w, full.getWidth() - left), height = Math.min(h, full.getHeight() - top);
            if (width < 2 || height < 2) return null;
            int[] argb = new int[width * height];
            full.getPixels(argb, 0, width, left, top, width, height);
            return com.mira.tester.audit.Pixels.sample(argb, width, height, cols, rows);
        } catch (Exception e) {
            return null;
        }
    }

    public android.graphics.Bitmap screenshot() {
        if (android.os.Build.VERSION.SDK_INT < 30) return null;
        synchronized (SHOT_LOCK) {
            for (int attempt = 0; attempt < 3; attempt++) {
                long since = System.currentTimeMillis() - lastShotAt;
                if (since < MIN_SHOT_GAP_MS) sleep(MIN_SHOT_GAP_MS - since);
                lastShotAt = System.currentTimeMillis();
                android.graphics.Bitmap bmp = captureOnce();
                if (bmp != null) return bmp;
                if (lastError != 3) return null;          // not the interval: a real refusal, say so once
                Log.add("shot: the platform asked for a longer gap (error 3), waiting "
                        + (MIN_SHOT_GAP_MS / 1000) + " s and trying again");
                sleep(MIN_SHOT_GAP_MS);
            }
            return null;
        }
    }

    /** One capture, no gate: only ever called from screenshot(). */
    private android.graphics.Bitmap captureOnce() {
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        final android.graphics.Bitmap[] out = new android.graphics.Bitmap[1];
        java.util.concurrent.Executor exec = new java.util.concurrent.Executor() {
            public void execute(Runnable r) {
                new Thread(r, "mira-shot").start();
            }
        };
        try {
            svc().takeScreenshot(android.view.Display.DEFAULT_DISPLAY, exec,
                    new android.accessibilityservice.AccessibilityService.TakeScreenshotCallback() {
                        public void onSuccess(
                                android.accessibilityservice.AccessibilityService.ScreenshotResult result) {
                            lastError = 0;
                            try {
                                android.hardware.HardwareBuffer buffer = result.getHardwareBuffer();
                                android.graphics.Bitmap bmp = android.graphics.Bitmap.wrapHardwareBuffer(
                                        buffer, result.getColorSpace());
                                if (bmp != null) out[0] = bmp.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
                                buffer.close();
                            } catch (Exception e) {
                                Log.add("shot: could not read the capture (" + e.getMessage() + ")");
                            } finally {
                                latch.countDown();
                            }
                        }

                        public void onFailure(int errorCode) {
                            lastError = errorCode;
                            Log.add("shot: the screen could not be captured (error " + errorCode + " - "
                                    + shotError(errorCode) + ")");
                            latch.countDown();
                        }
                    });
            latch.await(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            Log.add("shot: no screenshot on this phone (" + e.getMessage() + ")");
            return null;
        }
        return out[0];
    }

    /** A swipe across the middle of the screen, for a row that scrolls sideways. */
    public boolean scrollSideways() {
        try {
            int h = svc().screenHeight();
            int w = svc().getResources().getDisplayMetrics().widthPixels;
            int y = h / 2;
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(w * 0.8f, y);
            path.lineTo(w * 0.2f, y);
            android.accessibilityservice.GestureDescription.Builder b =
                    new android.accessibilityservice.GestureDescription.Builder();
            b.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 220));
            svc().dispatchGesture(b.build(), null, null);
            return true;
        } catch (Exception e) {
            Log.add("scroll: sideways move failed (" + e.getMessage() + ")");
            return false;
        }
    }

    public boolean launchFresh(String p) {
        try {
            Intent i = svc().getPackageManager().getLaunchIntentForPackage(p);
            if (i == null) {
                Log.add("launch: " + p + " has no launch screen Mira can ask for, so it carries on with the "
                        + "screen in front");
                return true;
            }
            // Clear the task so the app starts at its root screen. The process may still be alive, so the
            // report says "relaunched", never "restarted cold": without a rooted device Mira cannot kill it.
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            svc().startActivity(i);
            Log.add("launch: fresh start for " + p + " (task cleared)");
            return true;
        } catch (Exception e) {
            Log.add("launch: could not start " + p + " (" + e.getMessage() + ")");
            return false;
        }
    }

    public boolean launch(String p) {
        try {
            // Already in the app: do not restart it and lose the screen he left it on.
            String front = svc().foregroundPackage();
            if (front != null && front.equals(p)) {
                Log.add("launch: " + p + " is already in front, so Mira starts from what is on screen");
                return true;
            }
            Intent i = svc().getPackageManager().getLaunchIntentForPackage(p);
            if (i == null) {
                // Some apps expose no launch intent to another app, and Mira can still read and tap the
                // screen in front, so this is a note and not a failure.
                Log.add("launch: " + p + " has no launch screen Mira can ask for, so it carries on with the "
                        + "screen in front");
                return true;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            svc().startActivity(i);
            Log.add("launch: opened " + p);
            return true;
        } catch (Exception e) {
            Log.add("launch failed: " + e);
            return false;
        }
    }

    /**
     * The screen as a picture, through on-device OCR. Null when there is no screenshot on this phone or the
     * OCR is not available: the caller then says the control was in neither, instead of guessing.
     */
    public com.mira.tester.audit.Eye eye() {
        return new Ocr(svc());
    }

    public boolean tapAt(int x, int y) {
        try {
            Path p = new Path();
            p.moveTo(Math.max(1, x), Math.max(1, y));
            GestureDescription.Builder gb = new GestureDescription.Builder();
            gb.addStroke(new GestureDescription.StrokeDescription(p, 0, 60));
            return svc().dispatchGesture(gb.build(), null, null);
        } catch (Exception e) {
            return false;
        }
    }

    /** The platform's own meaning for a refused screenshot, so the log says which one it was. */
    static String shotError(int code) {
        switch (code) {
            case 1: return "an internal error in the phone's screenshot path";
            case 2: return "this service has no access to take screenshots";
            case 3: return "taken too soon after the last one - the platform's own rate limit";
            case 4: return "no such display";
            case 5: return "no such window";
            case 6: return "a secure window - the app marks this screen as unphotographable";
            default: return "error code " + code;
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    /** A rect as words, for the debug log. */
    static String rect(UiNode n) {
        int[] b = n.bounds();
        return new Rect(b[0], b[1], b[2], b[3]).toShortString();
    }
}
