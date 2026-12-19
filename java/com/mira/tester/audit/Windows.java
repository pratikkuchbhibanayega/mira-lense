package com.mira.tester.audit;

import java.util.Locale;

/**
 * Which window is the app a person is looking at.
 *
 * A keyboard, the status bar, the notification shade, a permission dialog or a volume overlay can all be the
 * topmost window. None of them is an app to test: when one of them is on top, the app underneath is the target.
 * Getting this wrong once made Mira test a keyboard and report the map as covered.
 */
public final class Windows {

    private static final String[] SYSTEM = {
            "com.touchtype", "com.google.android.inputmethod", "com.android.inputmethod",
            "com.google.android.systemui", "com.android.systemui",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.android.phone", "com.android.server.telecom", "com.android.settings.intelligence",
            "com.android.incallui", "com.google.android.dialer", "com.android.keyguard",
            "com.android.launcher", "com.google.android.apps.nexuslauncher", "com.teslacoilsw.launcher",
            "com.miui.home", "com.sec.android.app.launcher", "com.oneplus.launcher", "com.oppo.launcher",
            "com.vivo.launcher", "com.transsion.launcher", "com.android.quickstep", "com.android.launcher3"
    };

    /** True for windows that are never an app under test: input methods, system chrome, system dialogs. */
    public static boolean isSystem(String pkg) {
        if (pkg == null || pkg.length() == 0) return true;
        String p = pkg.toLowerCase(Locale.US);
        if ("android".equals(p)) return true;
        for (String s : SYSTEM) if (p.startsWith(s)) return true;
        // Home is a system surface whatever the phone maker calls it: Nothing, Xiaomi, Samsung, OnePlus and
        // friends all ship a launcher under their own package name.
        if (p.contains("launcher") || p.endsWith(".home") || p.contains("quickstep")) return true;
        return false;
    }

    /**
     * What to call the window in front. A class name is a poor screen name and a system window's class name is
     * not the app's screen at all: "SystemUIDialog" was printed as if the app were on a screen by that name.
     */
    public static String windowName(String cls, boolean systemWindow) {
        if (cls == null || cls.length() == 0) return "";
        if (!systemWindow) return cls;
        return isDialogClass(cls) ? "a system dialog" : "a system window";
    }

    /** True for window classes that are dialogs: a box over the app, not a screen of it. */
    public static boolean isDialogClass(String cls) {
        if (cls == null) return false;
        String c = cls.toLowerCase(Locale.US);
        return c.contains("dialog") || c.contains("alert") || c.contains("popup") || c.contains("permission");
    }

    /**
     * The app to test: the top window when it is a real app, otherwise the last real app seen, so a keyboard
     * sliding up does not change what Mira is testing.
     */
    public static String resolve(String top, String lastReal, String self) {
        if (top != null && top.length() > 0 && !isSystem(top) && !top.equals(self)) return top;
        if (lastReal != null && lastReal.length() > 0 && !isSystem(lastReal) && !lastReal.equals(self)) {
            return lastReal;
        }
        return top == null ? "" : top;
    }
}
