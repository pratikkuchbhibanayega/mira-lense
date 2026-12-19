package com.mira.tester.audit;

/**
 * The strict JSON shapes the app tester asks its model for. They are its own: asking for the chatbot's plan
 * shape made every explore call fail the provider's schema check and fall back to loose JSON.
 */
public final class AuditSchemas {

    public static final String EXPLORE_NAME = "explore_decision";
    public static final String EXPLORE = "{"
            + "\"type\":\"object\",\"properties\":{"
            + "\"action\":{\"type\":\"string\",\"enum\":[\"tap\",\"type\",\"scroll\",\"back\",\"stop\"]},"
            + "\"target\":{\"type\":\"integer\"},"
            + "\"text\":{\"type\":\"string\"},"
            + "\"guess\":{\"type\":\"string\"},"
            + "\"confidence\":{\"type\":\"string\",\"enum\":[\"high\",\"low\"]},"
            + "\"note\":{\"type\":\"string\"}},"
            + "\"required\":[\"action\",\"target\",\"text\",\"guess\",\"confidence\",\"note\"],"
            + "\"additionalProperties\":false}";

    public static final String UNDERSTAND_NAME = "screen_understanding";
    public static final String UNDERSTAND = "{"
            + "\"type\":\"object\",\"properties\":{"
            + "\"screen\":{\"type\":\"string\"},"
            + "\"purpose\":{\"type\":\"string\"},"
            + "\"elements\":{\"type\":\"array\",\"items\":{\"type\":\"object\",\"properties\":{"
            + "\"index\":{\"type\":\"integer\"},"
            + "\"appears\":{\"type\":\"string\"},"
            + "\"clickable\":{\"type\":\"boolean\"}},"
            + "\"required\":[\"index\",\"appears\",\"clickable\"],\"additionalProperties\":false}},"
            + "\"odd\":{\"type\":\"array\",\"items\":{\"type\":\"string\"}}},"
            + "\"required\":[\"screen\",\"purpose\",\"elements\",\"odd\"],\"additionalProperties\":false}";

    public static final String SCRIPT_NAME = "script_action";
    public static final String SCRIPT = "{"
            + "\"type\":\"object\",\"properties\":{"
            + "\"action\":{\"type\":\"string\",\"enum\":[\"tap\",\"type\",\"scroll\",\"back\",\"none\"]},"
            + "\"target\":{\"type\":\"integer\"},"
            + "\"text\":{\"type\":\"string\"},"
            + "\"guess\":{\"type\":\"string\"},"
            + "\"note\":{\"type\":\"string\"}},"
            + "\"required\":[\"action\",\"target\",\"text\",\"guess\",\"note\"],"
            + "\"additionalProperties\":false}";

    public static final String CHECK_NAME = "step_check";
    public static final String CHECK = "{"
            + "\"type\":\"object\",\"properties\":{"
            + "\"done\":{\"type\":\"string\",\"enum\":[\"yes\",\"no\"]},"
            + "\"why\":{\"type\":\"string\"}},"
            + "\"required\":[\"done\",\"why\"],\"additionalProperties\":false}";

    public static final String END_NAME = "end_check";
    public static final String END = "{"
            + "\"type\":\"object\",\"properties\":{"
            + "\"done\":{\"type\":\"string\",\"enum\":[\"yes\",\"no\",\"unclear\"]},"
            + "\"why\":{\"type\":\"string\"}},"
            + "\"required\":[\"done\",\"why\"],\"additionalProperties\":false}";

    private AuditSchemas() {
    }
}
