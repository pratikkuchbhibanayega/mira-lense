package com.mira.tester.audit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The rules that turn an action into a finding, kept apart from the loop so they can be tested and so they
 * cannot quietly grow into noise.
 *
 * A missed expectation is the delicate one. The first version compared the words of the guess with the words on
 * the next screen and called anything with no overlap a finding, which turned five ordinary taps into four
 * findings and made the whole report untrustworthy. The rule now: the guess has to name where it thinks the
 * control goes ("opens search", "goes to settings"), the screen has to be a different screen, and that named
 * destination has to be absent from it. Navigation controls are never candidates, because going back is what
 * Mira does on purpose.
 */
public final class Judge {

    /** Controls whose job is to move around rather than to open something. Never a missed expectation. */
    private static final List<String> NAV = Arrays.asList("back", "close", "cancel", "done", "next",
            "previous", "prev", "up", "skip", "menu", "more", "x", "ok", "got it", "dismiss", "return",
            "scroll", "see all", "show more", "load more", "retry", "try again");

    /** Words that mean "I think this goes somewhere". */
    private static final List<String> DESTINATION_VERBS = Arrays.asList("opens", "open", "goes to", "go to",
            "takes me", "leads to", "shows", "show", "starts", "start", "brings up", "goes back to",
            "returns to", "switches to", "moves to", "goes into", "goes");

    /** A destination only counts when it names a place in the app, not a vague outcome. */
    private static final List<String> PLACES = Arrays.asList("page", "screen", "section", "tab", "list",
            "menu", "settings", "profile", "search", "home", "cart", "basket", "inbox", "feed", "results",
            "result", "detail", "details", "form", "dialog", "popup", "sheet", "panel", "dashboard",
            "account", "login", "signin", "signup", "onboarding", "notifications", "history", "library",
            "chat", "conversation list", "messages", "gallery", "camera", "editor", "checkout", "payment");

    private static final List<String> STOP = Arrays.asList("this", "that", "the", "and", "with", "from",
            "into", "will", "should", "probably", "maybe", "screen", "page", "some", "something", "here",
            "there", "then", "about", "which", "what", "when", "them", "they", "you", "your");

    private Judge() {
    }

    public static boolean navigation(String label) {
        if (label == null) return true;
        String t = label.trim().toLowerCase(Locale.US);
        if (t.length() == 0) return true;
        for (String n : NAV) if (t.equals(n) || t.startsWith(n + " ") || t.endsWith(" " + n)) return true;
        return false;
    }

    /** The place the guess says the control goes, or "" when the guess does not name one. */
    public static String destination(String guess) {
        if (guess == null) return "";
        String g = " " + guess.toLowerCase(Locale.US).replaceAll("[^a-z0-9 ]", " ") + " ";
        int best = -1;
        String bestVerb = "";
        for (String v : DESTINATION_VERBS) {
            int at = g.indexOf(" " + v + " ");
            if (at >= 0 && (best < 0 || at < best)) {
                best = at;
                bestVerb = v;
            }
        }
        if (best < 0) return "";
        String after = g.substring(best + bestVerb.length() + 2).trim();
        // keep only the first clause: "opens the search page so I can..." stops at "so"
        String[] cut = after.split(" (so|because|and then|which|where|to see|in order)\\b");
        return cut.length == 0 ? "" : cut[0].trim();
    }

    /** Words worth comparing, with the filler taken out. */
    public static List<String> words(String s) {
        List<String> out = new ArrayList<String>();
        if (s == null) return out;
        for (String w : s.toLowerCase(Locale.US).replaceAll("[^a-z0-9 ]", " ").split("\\s+")) {
            if (w.length() < 3) continue;
            if (STOP.contains(w)) continue;
            out.add(w);
        }
        return out;
    }

    /**
     * Why this tap is a missed expectation, or null when it is not. Null is the normal answer: an app that
     * behaves sensibly must produce no findings at all.
     */
    public static String missed(String label, String guess, String title, List<String> texts) {
        return missed(label, guess, title, "", texts);
    }

    /**
     * The full rule. `screenName` is the app's own name for the screen (the activity), which often carries the
     * word the guess promised: "Talk" opens WysaChatActivity, so "opens the chat" was right and must not be
     * reported as missed.
     */
    public static String missed(String label, String guess, String title, String screenName,
                                List<String> texts) {
        if (navigation(label)) return null;
        String dest = destination(guess);
        if (dest.length() == 0) return null;               // it did not promise anywhere specific
        List<String> want = words(dest);
        if (want.isEmpty()) return null;
        // "opens a conversation" is an outcome, not a place: only a named place can be missed.
        boolean place = false;
        for (String w : want) if (PLACES.contains(w)) place = true;
        if (!place) return null;
        // A guess that only restates the control's own words is not a promise about a place.
        List<String> labelWords = words(label);
        for (String w : want) if (labelWords.contains(w)) return null;
        StringBuilder seen = new StringBuilder(title == null ? "" : title.toLowerCase(Locale.US));
        if (screenName != null && screenName.length() > 0) {
            seen.append(' ').append(screenName.toLowerCase(Locale.US));
        }
        int n = 0;
        if (texts != null) {
            for (String t : texts) {
                if (n++ > 10) break;
                seen.append(' ').append(t.toLowerCase(Locale.US));
            }
        }
        String screen = seen.toString();
        for (String w : want) if (screen.contains(w)) return null;   // it did land somewhere it named
        return "it looked like it would go to \"" + dest + "\", and the screen after it was \""
                + (title == null ? "" : title) + "\"";
    }
}
