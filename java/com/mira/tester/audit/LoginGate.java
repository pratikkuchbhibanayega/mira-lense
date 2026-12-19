package com.mira.tester.audit;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The screens Mira must never touch: logins, one-time codes, passwords, phone verification.
 *
 * Detection is explicit, not a guess from the model: a field that asks for a code or a password, or a screen
 * whose own words are about signing in while it carries a field to fill. When one is recognised the run stops
 * and asks the person to get through it, because typing there is the one thing Mira is never allowed to do.
 */
public final class LoginGate {

    private static final Pattern CODE_FIELD = Pattern.compile("(?i)(one[- ]?time|otp|verification code|"
            + "verify code|verification|6[- ]?digit|\\bcode\\b|authenticator|passcode|pass code)");

    private static final Pattern PASSWORD_FIELD = Pattern.compile("(?i)(password|passphrase|\\bpin\\b)");

    private static final Pattern SIGNIN_WORDS = Pattern.compile("(?i)(sign ?in|log ?in|login|sign ?up|"
            + "create account|verify your (phone|number|account)|phone verification|two[- ]factor|2fa|"
            + "authentication|enter the code|forgot password)");

    /** Fields that only want a label shown back: a nickname, a display name. A placeholder goes in those. */
    private static final Pattern LABEL_FIELD = Pattern.compile("(?i)(nick ?name|display name|preferred name|"
            + "what do i call you|call you|your name|first name|full name|persona|chat name|screen name|"
            + "profile name|buddy name|name\\b)");

    /** True when every field on the screen only wants a label, so the screen is not a sign-in wall. */
    static boolean onlyLabels(Snapshot s) {
        boolean any = false;
        for (El e : s.fields()) {
            any = true;
            String words = (e.label() + " " + e.hint + " " + e.id).trim();
            if (!LABEL_FIELD.matcher(words).find()) return false;
        }
        return any;
    }

    /** "" when the screen is safe to act on, otherwise what Mira saw that it will not touch. */
    public static String detect(Snapshot s) {
        if (s == null) return "";
        for (El e : s.fields()) {
            String words = (e.label() + " " + e.hint + " " + e.id).toLowerCase(Locale.US);
            if (PASSWORD_FIELD.matcher(words).find()) {
                return "a password field" + named(e);
            }
            if (CODE_FIELD.matcher(words).find()) {
                return "a one-time code field" + named(e);
            }
        }
        boolean hasField = !s.fields().isEmpty();
        if (hasField && !onlyLabels(s)) {
            StringBuilder all = new StringBuilder(s.title());
            for (String t : s.texts()) all.append(' ').append(t);
            String words = all.toString().toLowerCase(Locale.US);
            if (SIGNIN_WORDS.matcher(words).find()) {
                return "a sign-in screen" + (s.title().length() > 0 ? " (\"" + s.title() + "\")" : "");
            }
        }
        return "";
    }

    private static String named(El e) {
        String l = e.label();
        return l.length() > 0 ? " (\"" + l + "\")" : "";
    }
}
