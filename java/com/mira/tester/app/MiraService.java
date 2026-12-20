package com.mira.tester.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import com.mira.tester.core.UiNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the app under test through the accessibility tree and performs the taps.
 * Nothing is captured from the screen; only text the target app already exposes.
 */
public class MiraService extends AccessibilityService {
    private static MiraService instance;

    private volatile String foregroundPkg = null;
    /** The last window that was a real app, so a keyboard or a system dialog cannot become the target. */
    private volatile String lastRealPkg = null;
    /** The class name of the screen the app moved to last, for the report's screen names. */
    private volatile String lastWindowClass = "";
    private volatile String targetPkg = null;

    public static MiraService get() {
        return instance;
    }

    public static boolean enabled(Context c) {
        try {
            String list = Settings.Secure.getString(c.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (list == null) return false;
            String want = c.getPackageName() + "/" + MiraService.class.getName();
            String want2 = c.getPackageName() + "/.app.MiraService";
            return list.contains(want) || list.contains(want2);
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onServiceConnected() {
        instance = this;
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
                info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK;
                setServiceInfo(info);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence p = event.getPackageName();
            // our own overlay windows must not be mistaken for the app under test
            if (p != null && !p.toString().equals(getPackageName())) {
                foregroundPkg = p.toString();
                if (!com.mira.tester.audit.Windows.isSystem(foregroundPkg)) lastRealPkg = foregroundPkg;
            }
            CharSequence c = event.getClassName();
            // A system window's class name is not the app's screen name: "SystemUIDialog" once became the
            // name of a screen the app never had. Only a real app's own window may name a screen.
            if (c != null && p != null && !p.toString().equals(getPackageName())
                    && !com.mira.tester.audit.Windows.isSystem(p.toString())) {
                String full = c.toString();
                int dot = full.lastIndexOf('.');
                lastWindowClass = dot >= 0 ? full.substring(dot + 1) : full;
            }
        }
    }

    public String foregroundPackage() {
        String live = liveWindowPackage();
        if (live != null && live.length() > 0) return live;
        String f = com.mira.tester.audit.Windows.resolve(foregroundPkg, lastRealPkg, getPackageName());
        if (f == null) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null && r.getPackageName() != null
                    && !r.getPackageName().toString().equals(getPackageName())) {
                f = r.getPackageName().toString();
            }
        }
        if (com.mira.tester.audit.Windows.isSystem(f)) {
            f = com.mira.tester.audit.Windows.resolve(f, lastRealPkg, getPackageName());
        }
        return f;
    }

    /**
     * Every window the service can see, with its type and package, for the log. When a read comes back empty
     * this is the line that says whether the app was not there at all or was there and unreadable.
     */
    public String windowPackages() {
        StringBuilder b = new StringBuilder();
        try {
            java.util.List<AccessibilityWindowInfo> wins = getWindows();
            if (wins != null) {
                for (AccessibilityWindowInfo w : wins) {
                    AccessibilityNodeInfo r = w.getRoot();
                    String p = r == null || r.getPackageName() == null ? "?" : r.getPackageName().toString();
                    String type = w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION ? "app"
                            : w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD ? "ime"
                            : w.getType() == AccessibilityWindowInfo.TYPE_SYSTEM ? "system"
                            : String.valueOf(w.getType());
                    if (b.length() > 0) b.append(", ");
                    b.append(type).append(':').append(p).append(w.isFocused() ? "(focused)" : "");
                }
            }
        } catch (Exception e) {
            return "could not list windows: " + e.getMessage();
        }
        return b.length() == 0 ? "none" : b.toString();
    }

    /**
     * The package of the window the user is actually looking at, read live from the window list rather than
     * from the last event. A cached package once made Mira test a keyboard; a cached launcher did it again.
     */
    public String liveWindowPackage() {
        try {
            java.util.List<AccessibilityWindowInfo> wins = getWindows();
            if (wins != null) {
                for (AccessibilityWindowInfo w : wins) {
                    if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    if (!w.isFocused() && !w.isActive()) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r == null || r.getPackageName() == null) continue;
                    String p = r.getPackageName().toString();
                    if (p.equals(getPackageName())) continue;
                    if (!com.mira.tester.audit.Windows.isSystem(p)) return p;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** The raw topmost window, system or not, for the log: it explains what Mira chose not to test. */
    public String topWindowPackage() {
        return foregroundPkg;
    }

    public String targetPackage() {
        return targetPkg;
    }

    public void setTargetPackage(String pkg) {
        targetPkg = pkg;
    }

    /** True when a keyboard window is on screen: the only case where a back press closes the keyboard only. */
    public boolean imeVisible() {
        try {
            java.util.List<AccessibilityWindowInfo> wins = getWindows();
            if (wins == null) return false;
            for (AccessibilityWindowInfo w : wins) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) return true;
            }
        } catch (Exception e) {
            return false;
        }
        return false;
    }

    public String windowTitle() {
        return lastWindowClass == null ? "" : lastWindowClass;
    }

    /** True when the window in front belongs to the phone, not to the app: a dialog, a permission box, the bar. */
    public boolean systemWindowInFront() {
        try {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r == null || r.getPackageName() == null) return false;
            String pk = r.getPackageName().toString();
            return pk.length() > 0 && !pk.equals(getPackageName())
                    && com.mira.tester.audit.Windows.isSystem(pk);
        } catch (Exception e) {
            return false;
        }
    }

    /** The system back action, for leaving a screen Mira should not be on. */
    public boolean back() {
        try {
            return performGlobalAction(GLOBAL_ACTION_BACK);
        } catch (Exception e) {
            return false;
        }
    }

    public int screenHeight() {
        return getResources().getDisplayMetrics().heightPixels;
    }

    public int screenWidth() {
        return getResources().getDisplayMetrics().widthPixels;
    }

    /** The target app's windows, stacked, ready for the screen rules. */
    public CompositeRoot screenRoot() {
        List<UiNode> roots = new ArrayList<UiNode>();
        String pkg = targetPkg;
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins != null) {
                for (AccessibilityWindowInfo w : wins) {
                    if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                    AccessibilityNodeInfo r = w.getRoot();
                    if (r == null) continue;
                    CharSequence p = r.getPackageName();
                    if (pkg != null && p != null && !pkg.contentEquals(p)) continue;
                    roots.add(new A11yNode(r));
                }
            }
        } catch (Exception ignored) {
        }
        if (roots.isEmpty()) {
            try {
                AccessibilityNodeInfo r = getRootInActiveWindow();
                if (r != null) {
                    CharSequence p = r.getPackageName();
                    if (pkg == null || p == null || pkg.contentEquals(p)) roots.add(new A11yNode(r));
                }
            } catch (Exception ignored) {
            }
        }
        return new CompositeRoot(roots, screenWidth(), screenHeight());
    }

    /** How many windows the accessibility service can see right now. For the debug log. */
    public int windowCount() {
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            return wins == null ? 0 : wins.size();
        } catch (Exception e) {
            return 0;
        }
    }

    /** How many of those windows belong to the app under test. For the debug log. */
    public int appWindowCount() {
        int n = 0;
        String pkg = targetPkg;
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins == null) return 0;
            for (AccessibilityWindowInfo w : wins) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null) continue;
                CharSequence p = r.getPackageName();
                if (pkg != null && p != null && !pkg.contentEquals(p)) continue;
                n++;
            }
        } catch (Exception ignored) {
        }
        return n;
    }

    /**
     * The node the app itself considers its focused text field, if any. This survives the moment when
     * a re-rendering chat tree briefly reports its input box as hidden.
     */
    public UiNode focusedInput() {
        try {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r == null) return null;
            AccessibilityNodeInfo f = r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            for (int up = 0; f != null && up < 3; up++) {
                CharSequence c = f.getClassName();
                String cls = c == null ? "" : c.toString();
                if (f.isEditable() || cls.contains("EditText") || cls.contains("TextField")) {
                    return new A11yNode(f);
                }
                f = f.getParent();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Scrolls the chat list forward (towards the newest messages), which is also where the box sits. */
    /**
     * A swipe up inside the content area of the screen: the reading gesture a person uses to see more of a page.
     *
     * It deliberately starts and ends well clear of the bottom of the display. His feed's bottom bar sits there,
     * and a swipe that starts on it taps a tab instead of scrolling: that is how three runs in a row ended on a
     * tab nobody asked for. The band used here is between 35% and 70% of the height, which is content on any
     * phone layout.
     */
    public boolean swipeUp() {
        try {
            int h = screenHeight();
            int w = getResources().getDisplayMetrics().widthPixels;
            if (h <= 0 || w <= 0) return false;
            float x = w / 2f;
            // A slow drag, not a fling: about a third of the screen over 400 ms, which moves roughly one
            // screenful. A fast swipe throws the list past several cards, and the cards it flew past are the
            // ones his checks then could not find.
            float from = h * 0.64f;
            float to = from - (h / 4f);          // a quarter of the screen: one screenful of a card list
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(x, from);
            path.lineTo(x, to);
            android.accessibilityservice.GestureDescription.Builder b =
                    new android.accessibilityservice.GestureDescription.Builder();
            b.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 400));
            return dispatchGesture(b.build(), null, null);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * A swipe down inside the content area, for the walk back to the top of a screen that was read.
     *
     * The same band as the reading swipe, mirrored, and for the same reason: a gesture that starts near the
     * bottom of the display can land on the app's own bar. His run at 17:26 went from a Library screen to Talk
     * while the reading was being walked back to the top, and that is what dropped a check the reading had
     * already found.
     */
    public boolean swipeDown() {
        try {
            int h = screenHeight();
            int w = getResources().getDisplayMetrics().widthPixels;
            if (h <= 0 || w <= 0) return false;
            float x = w / 2f;
            float from = h * 0.36f;
            float to = from + (h / 4f);          // the same quarter of the screen, back up the page
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(x, from);
            path.lineTo(x, to);
            android.accessibilityservice.GestureDescription.Builder b =
                    new android.accessibilityservice.GestureDescription.Builder();
            b.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 400));
            return dispatchGesture(b.build(), null, null);
        } catch (Exception e) {
            return false;
        }
    }

    /** One step back up the page, for the return to the top of a screen that was read. */
    public boolean scrollBackward() {
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins == null) return false;
            for (AccessibilityWindowInfo w : wins) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null) continue;
                AccessibilityNodeInfo s = findScrollable(r, 0);
                if (s != null && s.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public boolean scrollForward() {
        try {
            List<AccessibilityWindowInfo> wins = getWindows();
            if (wins == null) return false;
            for (AccessibilityWindowInfo w : wins) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null) continue;
                AccessibilityNodeInfo s = findScrollable(r, 0);
                if (s != null && s.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static AccessibilityNodeInfo findScrollable(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 30) return null;
        if (n.isScrollable()) return n;
        int c = n.getChildCount();
        for (int k = 0; k < c; k++) {
            AccessibilityNodeInfo found = findScrollable(n.getChild(k), depth + 1);
            if (found != null) return found;
        }
        return null;
    }
}
