package com.mira.tester.audit;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The controls a tester must never press.
 *
 * A tester is not a customer: a tap that spends money, posts as him, or deletes his data is not a test result,
 * it is damage. The list is matched on whole words, so "Pay now", "Buy", "Place order" and "Delete account"
 * are refused while "Payment methods" (a menu) is left alone... and if a screen has a menu entry that opens a
 * payment page, that page's own Pay button is refused when the run gets there.
 */
public final class Gate {

    private static final Pattern DESTRUCTIVE = Pattern.compile("(?i)\\b("
            + "buy|purchase|pay|order|checkout|subscribe|send|post|publish|delete|remove|donate|transfer"
            + "|place order|confirm order|confirm payment|confirm purchase|complete purchase|book now"
            + "|unsubscribe|deactivate|close account|delete account)\\b");

    private Gate() {
    }

    /** True when pressing this control would spend money, post as the person, or destroy their data. */
    public static boolean destructive(String label) {
        if (label == null) return false;
        String l = label.trim().toLowerCase(Locale.US);
        if (l.length() == 0) return false;
        return DESTRUCTIVE.matcher(l).find();
    }

    /** Why it was refused, in one line a person reads. */
    public static String why(String label) {
        return "refused: destructive control \"" + (label == null ? "" : label.trim())
                + "\" - pressing it would spend money, post as you, or delete something";
    }
}
