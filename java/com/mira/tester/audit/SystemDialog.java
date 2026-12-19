package com.mira.tester.audit;

import java.util.List;
import java.util.Locale;

/**
 * A dialog that belongs to the system, not to the app: "Allow FreshCart to send you notifications?", "Let
 * FreshCart access your location?", and the rest.
 *
 * These sit in front of the app on first launch, so a run that treats them as "the app went away" dies at the
 * front door. Mira answers them the same way every time: decline. A test must not change the settings on the
 * owner's phone, and what the app asks for before it will show anything is itself a finding worth reporting.
 */
public final class SystemDialog {

    /** Packages that draw system dialogs. A dialog from one of these is never part of the app's own flow. */
    private static final String[] PKGS = {
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.android.systemui"
    };

    /** Labels that mean no. Checked before the allow list, because "Don't allow" contains "allow". */
    private static final String[] DENY = {
            "don't allow", "dont allow", "don\u2019t allow", "deny", "no thanks", "no, thanks", "not now",
            "disagree", "cancel"
    };

    /** Labels that mean yes. Never pressed by Mira. */
    private static final String[] ALLOW = {
            "allow", "while using", "only this time", "this time only", "ok", "got it", "continue", "agree",
            "turn on"
    };

    private SystemDialog() {
    }

    public static boolean isSystem(String pkg) {
        if (pkg == null) return false;
        String p = pkg.toLowerCase(Locale.US);
        for (String s : PKGS) if (p.equals(s)) return true;
        return false;
    }

    /** The button that declines, or null when this screen has none. */
    public static El decline(List<El> els) {
        if (els == null) return null;
        for (String word : DENY) {
            for (El e : els) {
                if (!e.clickable || !e.enabled || !e.visible) continue;
                String label = e.label().trim().toLowerCase(Locale.US);
                if (label.length() == 0) continue;
                if (label.equals(word) || label.startsWith(word)) return e;
            }
        }
        return null;
    }

    /** True when this screen is offering to grant something, which is what makes it a permission dialog. */
    public static boolean looksLikePermissionAsk(List<El> els) {
        if (els == null) return false;
        boolean allow = false, deny = false;
        for (El e : els) {
            if (!e.clickable || !e.visible) continue;
            String label = e.label().trim().toLowerCase(Locale.US);
            for (String w : ALLOW) if (label.equals(w) || label.startsWith(w)) allow = true;
            for (String w : DENY) if (label.equals(w) || label.startsWith(w)) deny = true;
        }
        return allow && deny;
    }

    /** What the dialog is asking for, in a word a person recognises. */
    public static String asked(Snapshot s) {
        StringBuilder all = new StringBuilder();
        if (s != null && s.els != null) {
            for (El e : s.els) all.append(' ').append(e.label().toLowerCase(Locale.US));
        }
        String t = all.toString();
        String[][] words = {
                {"notification", "notifications"}, {"location", "location"}, {"camera", "the camera"},
                {"microphone", "the microphone"}, {"contact", "contacts"}, {"photo", "your photos"},
                {"storage", "your files"}, {"phone", "phone calls"}, {"sms", "messages"},
                {"calendar", "your calendar"}, {"nearby", "nearby devices"}, {"bluetooth", "nearby devices"},
                {"activity", "your physical activity"}, {"background", "running in the background"}
        };
        for (String[] w : words) if (t.contains(w[0])) return w[1];
        return "a permission";
    }
}
