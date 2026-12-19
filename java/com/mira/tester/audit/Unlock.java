package com.mira.tester.audit;

import java.util.regex.Pattern;

/**
 * When the obvious way forward is disabled, why.
 *
 * On Wysa's age screen "Continue" sat disabled under the bands and Mira never worked out why: a consent box
 * under it was unticked. A control that is greyed out is not a dead end, it is a question - what would make it
 * usable - and most of the time the answer is on the same screen. Ticking a terms box to get through a test is
 * fine and is said out loud in the report. Anything that pays, posts or shares data is not, and a box that asks
 * for the person's own details is named and left for them.
 */
public final class Unlock {

    /** The control that carries the screen forward, by the words apps put on it. */
    private static final Pattern FORWARD = Pattern.compile("(?i)^(continue|next|get started|get going|start|"
            + "begin|done|submit|agree|accept|i agree|save|ok|okay|proceed|finish|verify|confirm|let.?s go|"
            + "count me in|next step|start my journey)(\\s*[\\u203a\\u00bb>\\u2192]|\\.\\.\\.|\\u2026)?$");

    /** A box that records agreement: ticking it is a consent, and it is reported as one. */
    private static final Pattern CONSENT = Pattern.compile("(?i)(terms|privacy|policy|agree|consent|"
            + "i have read|conditions|eula)");

    /** A box that would sign the person up for something: never ticked to get past a screen. */
    private static final Pattern MARKETING = Pattern.compile("(?i)(newsletter|offers|promotions|marketing|"
            + "updates|sms|notifications|reminders|emails from)");

    /** What only the person can supply. */
    private static final Pattern PERSONAL = Pattern.compile("(?i)(name|e-?mail|phone|mobile|age|birth|gender|"
            + "address|code|password|card|number)");

    private Unlock() {
    }

    /** What a disabled forward control is waiting for. */
    public static final class Need {
        public String forward = "";
        public String until = "";
        public El fix;
        public String fixName = "";
        public boolean consent;
        public boolean needsPerson;

        public String words() {
            return "\"" + forward + "\" is disabled until " + until;
        }
    }

    /** True when these words are the control that carries a screen forward. */
    public static boolean isForward(String label) {
        return label != null && FORWARD.matcher(label.trim()).find();
    }

    /** The disabled forward control on this screen and what would unlock it, or null when there is none. */
    public static Need find(Snapshot s) {
        if (s == null) return null;
        Need need = new Need();
        for (El e : s.els) {
            if (!e.visible || e.enabled) continue;
            String l = e.label();
            if (l.length() == 0) continue;
            if (!FORWARD.matcher(l.trim()).find()) continue;
            need.forward = l.trim();
            break;
        }
        if (need.forward.length() == 0) return null;
        for (El e : s.els) {
            if (!e.visible || !e.checkable || e.checked) continue;
            String name = Labels.describe(s, e);
            if (MARKETING.matcher(name).find()) continue;
            if (!CONSENT.matcher(name).find()) continue;
            need.fix = e;
            need.fixName = name;
            need.consent = true;
            need.until = "the \"" + Labels.shortOf(name, 70) + "\" box is ticked";
            return need;
        }
        for (El e : s.els) {
            if (!e.visible || !e.editable) continue;
            if (e.text.length() > 0) continue;
            String name = Labels.describe(s, e);
            need.until = "the \"" + Labels.shortOf(name, 70) + "\" field is filled in";
            need.needsPerson = PERSONAL.matcher(name).find();
            return need;
        }
        // Nothing on the screen explains it. That is a finding for the report, not a reason to interrupt:
        // pausing every time an app greys out a button would be worse than saying what it saw.
        need.until = "something above it is chosen or filled in first";
        return need;
    }
}
