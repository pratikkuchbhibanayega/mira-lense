package com.mira.tester.core;

import java.util.Map;

/**
 * A non-retryable HTTP error from the AI provider, kept whole so the caller can look inside it.
 * Groq answers 400 "json_validate_failed" when the model produced something that was not JSON;
 * the body usually still carries the model's attempt in failed_generation, which can be salvaged.
 */
public class LlmError extends Exception {
    public final int code;
    public final String body;

    public LlmError(int code, String body) {
        super("AI error " + code + ": " + shortBody(body));
        this.code = code;
        this.body = body == null ? "" : body;
    }

    /** The provider rejected the JSON the model produced. Retrying with a stricter ask can work. */
    public boolean jsonValidateFailed() {
        return body.contains("json_validate_failed") || body.contains("Failed to generate JSON");
    }

    /** The model's rejected attempt, when the provider echoed it back. */
    public String failedGeneration() {
        Map<String, Object> m = Plan.parseQuiet(body);
        if (m == null) return null;
        Object err = m.get("error");
        if (!(err instanceof Map)) return null;
        Object fg = ((Map<?, ?>) err).get("failed_generation");
        return fg instanceof String ? (String) fg : null;
    }

    /** A usable plan recovered from the rejected output, or null. */
    public Plan failedGenerationPlan() {
        String fg = failedGeneration();
        if (fg == null || fg.trim().length() == 0) return null;
        return Plan.from(fg);
    }

    private static String shortBody(String b) {
        if (b == null) return "";
        String s = b.replace("\n", " ").replace("\r", " ");
        return s.length() <= 180 ? s : s.substring(0, 180) + "...";
    }
}
