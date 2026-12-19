package com.mira.tester.audit;

import com.mira.tester.core.Json;
import com.mira.tester.core.Llm;
import com.mira.tester.core.Msg;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The understanding pass: before Mira acts on a screen it reads the whole thing and says what it is.
 *
 * This is a separate model call from the choice, and it comes first, on every new screen state. It answers:
 * what is this screen, what is it for, and what does each thing on it appear to do. That answer is the
 * checklist Mira then works through, so the two are one artifact. The choice pass gets this understanding and
 * nothing else: it never sees a raw element dump to pick the first tappable thing from.
 */
public final class Understand {

    /** A marker in the prompt, so the request is recognisable in logs and in tests. */
    public static final String MARK = "UNDERSTAND THE SCREEN";

    private static final String SYSTEM =
            "You are Mira, looking at one screen of an Android app before touching anything.\n"
            + "Read everything on the screen and say what it is: the screen's name, what the screen is for in "
            + "one plain sentence, and what each element appears to do. Mark the ones a person could tap or "
            + "type into. Describe what you can see; do not invent features the screen does not show.\n"
            + "If the screen is asking for a login, a one-time code, a password or a phone number, say so "
            + "plainly in the purpose.\n"
            + "Then look at the screen as a designed interface, not just as a list of things: where the "
            + "elements sit relative to each other, and anything that looks wrong. Worth naming: text that is "
            + "cut off or clipped, controls overlapping or crowded together, a control with no label or a name "
            + "that could mean two things, something that looks tappable and is not (or the reverse), two "
            + "controls that do the same job looking different, something important pushed off the screen or "
            + "below the fold, a tap target far smaller than the ones beside it.\n"
            + "Write each one as a single short line in plain words, naming the element. No scores, no "
            + "paragraphs, no advice. If the screen looks fine, return an empty list - a clean screen says "
            + "nothing.\n"
            + "Reply with JSON only.";

    /** What Mira understood about one screen state. */
    public static final class Result {
        public String screen = "";
        public String purpose = "";
        public final LinkedHashMap<Integer, String> appears = new LinkedHashMap<Integer, String>();
        /** What looks wrong on this screen, one short line each. Empty when nothing does. */
        public final List<String> odd = new ArrayList<String>();

        /** The checklist: the same words the planner is given. */
        public String words() {
            StringBuilder b = new StringBuilder();
            if (screen.length() > 0) b.append("screen: ").append(screen).append('\n');
            if (purpose.length() > 0) b.append("what it is for: ").append(purpose).append('\n');
            for (Map.Entry<Integer, String> e : appears.entrySet()) {
                b.append("  [").append(e.getKey()).append("] ").append(e.getValue()).append('\n');
            }
            return b.toString().trim();
        }
    }

    public static Result run(Llm llm, Snapshot s) throws Exception {
        return run(llm, s.title(), s.els);
    }

    /** Understand the whole screen, including what was only found by scrolling. */
    public static Result run(Llm llm, String title, List<El> els) throws Exception {
        // Each pass carries its own schema. The understanding pass used to inherit the choice pass's schema,
        // so the provider rejected the first answer of every run ("missing properties action, target, ...")
        // and the round trip was wasted.
        llm.useSchema(AuditSchemas.UNDERSTAND_NAME, AuditSchemas.UNDERSTAND);
        List<Msg> msgs = new ArrayList<Msg>();
        msgs.add(new Msg("system", SYSTEM));
        msgs.add(new Msg("user", prompt(title, els)));
        return parse(llm.complete(msgs, true), title);
    }

    /** Everything on the screen, in reading order, so the understanding is of the whole screen. */
    static String prompt(String title, List<El> all) {
        StringBuilder b = new StringBuilder();
        b.append(MARK).append('\n');
        b.append("The screen's own title: ").append(title.length() == 0 ? "(none)" : title)
                .append('\n');
        b.append("Everything on it, in reading order:\n");
        List<El> els = new ArrayList<El>(all);
        java.util.Collections.sort(els, new java.util.Comparator<El>() {
            public int compare(El a, El c) {
                if (a.t != c.t) return a.t < c.t ? -1 : 1;
                return a.l < c.l ? -1 : (a.l == c.l ? 0 : 1);
            }
        });
        Snapshot whole = new Snapshot("", title, 0, 0, els);
        for (El e : els) {
            String l = e.label();
            if (l.length() == 0 && !e.editable && !e.clickable) continue;
            b.append("  [").append(e.index).append("] ").append(e.role()).append(": \"")
                    .append(shortOf(e.label().length() == 0 ? Labels.describe(whole, e) : l, 120)).append("\"")
                    .append(e.clickable ? " (can be tapped)" : "")
                    .append(e.editable ? " (can be typed into)" : "")
                    .append(e.enabled ? "" : " (greyed out)")
                    .append('\n');
        }
        b.append("\nReply with JSON only:\n");
        b.append("{\"screen\":\"the name of this screen\",\"purpose\":\"one plain sentence on what it is "
                + "for\",\"elements\":[{\"index\":<number>,\"appears\":\"what it seems to do\","
                + "\"clickable\":true|false}],\"odd\":[\"one short line per thing that looks wrong, or an "
                + "empty list\"]}");
        return b.toString();
    }

    public static Result parse(String reply, String title) {
        Result r = new Result();
        Map<String, Object> m = Json.parseObject(reply);
        r.screen = Json.str(m, "screen", "").trim();
        r.purpose = Json.str(m, "purpose", "").trim();
        Object els = m.get("elements");
        if (els instanceof List) {
            for (Object o : (List<?>) els) {
                if (!(o instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> e = (Map<String, Object>) o;
                int idx = intOf(e.get("index"));
                String appears = Json.str(e, "appears", "").trim();
                if (idx < 0 || appears.length() == 0) continue;
                boolean clickable = Json.bool(e, "clickable");
                r.appears.put(idx, appears + (clickable ? "" : " (not tappable)"));
            }
        }
        Object odd = m.get("odd");
        if (odd instanceof List) {
            for (Object o : (List<?>) odd) {
                String line = o == null ? "" : String.valueOf(o).replace('\n', ' ').trim();
                if (line.length() == 0) continue;
                if (line.length() > 160) line = line.substring(0, 159) + "\u2026";
                r.odd.add(line);
                if (r.odd.size() >= 6) break;
            }
        }
        if (r.screen.length() == 0) r.screen = title;
        return r;
    }

    /** If the model cannot describe the screen, Mira still has its own reading of it, plainly labelled. */
    public static String fallback(Snapshot s) {
        return s.brief(40);
    }

    private static int intOf(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return Integer.parseInt(String.valueOf(o).trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private static String shortOf(String s, int max) {
        String one = s.replace('\n', ' ').trim();
        return one.length() <= max ? one : one.substring(0, max - 1) + "\u2026";
    }
}
