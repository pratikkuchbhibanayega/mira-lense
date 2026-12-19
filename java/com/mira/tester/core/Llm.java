package com.mira.tester.core;

import java.util.List;

public interface Llm {
    /** OpenAI-compatible chat completion. jsonMode asks for a JSON object back. */
    String complete(List<Msg> messages, boolean jsonMode) throws Exception;

    /**
     * The strict JSON shape the next call must produce. Each mode has its own: a chatbot plan is not an
     * explore decision, and asking for the wrong one is how every explore call failed its schema.
     */
    default void useSchema(String name, String schemaJson) {
    }

    /** The models this key can use. Empty when the provider cannot say. */
    default java.util.List<String> models() throws Exception {
        return new java.util.ArrayList<String>();
    }

    /** What the model client is waiting on right now, or "" when it is not waiting. */
    default String waiting() {
        return "";
    }
}
