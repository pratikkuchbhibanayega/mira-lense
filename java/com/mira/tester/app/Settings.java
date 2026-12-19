package com.mira.tester.app;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Which settings a flavour shows.
 *
 * This exists so the app tester cannot quietly grow chatbot settings again. Mira Lens reads a run length, an
 * action budget, an optional line about the app, and the model. It never reads turns, reply waits, bot retries
 * or a persona, so none of those may appear in its settings screen. The list below is asserted by a test.
 */
public final class Settings {

    /** Fields that only mean something when testing a chatbot. */
    public static final List<String> CHAT_ONLY = Arrays.asList(
            "maxTurns", "settle", "botRetries", "botRetryWait", "persona", "questions",
            "inputRetries", "inputRetryWait", "extra");

    /** The fields Mira Lens actually reads. */
    public static final List<String> LENS = Arrays.asList(
            "purpose", "exploreMinutes", "exploreActions", "model", "key", "base");

    /** The fields the chatbot tester shows. */
    public static final List<String> CHAT = Arrays.asList(
            "purpose", "persona", "extra", "questions", "maxTurns", "settle", "botRetries", "botRetryWait",
            "aiRetries", "aiRetryWait", "inputRetries", "inputRetryWait", "model", "key", "base");

    private Settings() {
    }

    public static List<String> fieldsFor(boolean lens) {
        return new ArrayList<String>(lens ? LENS : CHAT);
    }

    public static boolean shows(boolean lens, String field) {
        return fieldsFor(lens).contains(field);
    }

    /**
     * The values a screen holds, by field id. A field the flavour does not show is simply absent, which is the
     * whole point: the settings screen fills and reads only what it built, so a missing box can never be
     * touched. This is what crashed Mira Lens 1.0.1 on launch: it still wrote into chatbot boxes it no longer
     * built.
     */
    public static java.util.Map<String, String> valuesFrom(com.mira.tester.core.RunConfig cfg, boolean lens) {
        java.util.Map<String, String> v = new java.util.LinkedHashMap<String, String>();
        for (String id : fieldsFor(lens)) v.put(id, valueOf(cfg, id));
        return v;
    }

    /** One field's value as the screen shows it. */
    public static String valueOf(com.mira.tester.core.RunConfig cfg, String id) {
        if (cfg == null || id == null) return "";
        if ("purpose".equals(id)) return cfg.purpose == null ? "" : cfg.purpose;
        if ("persona".equals(id)) return cfg.persona == null ? "" : cfg.persona;
        if ("extra".equals(id)) return cfg.extra == null ? "" : cfg.extra;
        if ("questions".equals(id)) return cfg.questions == null ? "" : cfg.questions;
        if ("maxTurns".equals(id)) return String.valueOf(cfg.maxTurns);
        if ("settle".equals(id)) return String.valueOf(cfg.settleSeconds);
        if ("botRetries".equals(id)) return String.valueOf(cfg.botRetries);
        if ("botRetryWait".equals(id)) return String.valueOf(cfg.botRetryWaitSeconds);
        if ("aiRetries".equals(id)) return String.valueOf(cfg.aiRetries);
        if ("aiRetryWait".equals(id)) return String.valueOf(cfg.aiRetryWaitSeconds);
        if ("inputRetries".equals(id)) return String.valueOf(cfg.inputRetries);
        if ("inputRetryWait".equals(id)) return String.valueOf(cfg.inputRetryWaitSeconds);
        if ("exploreMinutes".equals(id)) return String.valueOf(cfg.exploreMinutes);
        if ("exploreActions".equals(id)) return String.valueOf(cfg.exploreActions);
        return "";
    }

    /**
     * The values a screen holds written back into a config. A value that is missing keeps the default, so an
     * empty screen is a valid screen and never a crash.
     */
    public static com.mira.tester.core.RunConfig applyTo(com.mira.tester.core.RunConfig cfg, boolean lens,
                                                         java.util.Map<String, String> v) {
        if (cfg == null) return null;
        java.util.Map<String, String> values = v == null ? new java.util.LinkedHashMap<String, String>() : v;
        for (String id : fieldsFor(lens)) {
            String raw = values.get(id);
            if (raw == null) continue;
            if ("purpose".equals(id)) cfg.purpose = raw.trim();
            else if ("persona".equals(id)) cfg.persona = raw.trim();
            else if ("extra".equals(id)) cfg.extra = raw.trim();
            else if ("questions".equals(id)) cfg.questions = raw.trim();
            else if ("maxTurns".equals(id)) cfg.maxTurns = intOf(raw, cfg.maxTurns, 2, 60);
            else if ("settle".equals(id)) cfg.settleSeconds = intOf(raw, cfg.settleSeconds, 1, 20);
            else if ("botRetries".equals(id)) cfg.botRetries = intOf(raw, cfg.botRetries, 0, 20);
            else if ("botRetryWait".equals(id)) {
                cfg.botRetryWaitSeconds = intOf(raw, cfg.botRetryWaitSeconds, 1, 120);
            } else if ("aiRetries".equals(id)) cfg.aiRetries = intOf(raw, cfg.aiRetries, 1, 20);
            else if ("aiRetryWait".equals(id)) cfg.aiRetryWaitSeconds = intOf(raw, cfg.aiRetryWaitSeconds, 1, 60);
            else if ("inputRetries".equals(id)) cfg.inputRetries = intOf(raw, cfg.inputRetries, 0, 10);
            else if ("inputRetryWait".equals(id)) {
                cfg.inputRetryWaitSeconds = intOf(raw, cfg.inputRetryWaitSeconds, 0, 30);
            } else if ("exploreMinutes".equals(id)) cfg.exploreMinutes = intOf(raw, cfg.exploreMinutes, 1, 30);
            else if ("exploreActions".equals(id)) cfg.exploreActions = intOf(raw, cfg.exploreActions, 5, 400);
        }
        return cfg;
    }

    static int intOf(String s, int dflt, int min, int max) {
        try {
            int v = Integer.parseInt(s == null ? "" : s.trim());
            return Math.max(min, Math.min(max, v));
        } catch (Exception e) {
            return dflt;
        }
    }

    /** True when a label or hint belongs to the chatbot world and must not appear in Mira Lens. */
    public static boolean chatWord(String text) {
        if (text == null) return false;
        String t = text.toLowerCase(java.util.Locale.US);
        return t.contains("chatbot") || t.contains("persona") || t.contains("conversation")
                || t.contains("message box") || t.contains("bot retr") || t.contains("max turns")
                || t.contains("reply wait") || t.contains("cbt") || t.contains("the bot");
    }
}
