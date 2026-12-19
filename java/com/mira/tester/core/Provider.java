package com.mira.tester.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The AI providers Mira can run on.
 *
 * One product, three providers, one set of settings: the provider decides the base URL, the shape of the
 * request and the models on offer, so nothing else in the app has to know which one is in use. Groq and
 * xAI both speak the OpenAI chat-completions shape; Anthropic does not, so its request and response are
 * built in HttpLlm and not here.
 *
 * A key belongs to a provider, never to the app: switching provider switches the key, the base and the
 * model with it, so a key pasted for one provider can never be sent to another.
 */
public final class Provider {

    public static final String GROQ = "groq";
    public static final String XAI = "xai";
    public static final String ANTHROPIC = "anthropic";

    /** The key as stored, for a provider that was chosen before this existed. */
    public static final String DEFAULT = GROQ;

    public final String id;
    public final String label;
    public final String base;
    public final String model;
    /** What a key looks like, for the field's hint. Never the key itself. */
    public final String keyHint;
    /** Models offered before the list is fetched, so the picker is never empty offline. */
    public final List<String> models;

    private Provider(String id, String label, String base, String model, String keyHint, List<String> models) {
        this.id = id;
        this.label = label;
        this.base = base;
        this.model = model;
        this.keyHint = keyHint;
        this.models = models;
    }

    private static final Provider GROQ_P = new Provider(GROQ, "Groq", "https://api.groq.com/openai/v1",
            "openai/gpt-oss-120b", "gsk_...", Arrays.asList(
            "openai/gpt-oss-120b", "openai/gpt-oss-20b", "llama-3.3-70b-versatile"));

    // Checked against xAI's model page on 14 Dec 2026: grok-4.7 is the current id. Only ids verified there
    // are seeded; the live /models call is the real list.
    private static final Provider XAI_P = new Provider(XAI, "xAI (Grok)", "https://api.x.ai/v1",
            "grok-4.7", "xai-...", Arrays.asList("grok-4.7"));

    // The ids Anthropic lists as current, checked against its model overview on 14 Dec 2026. An older id
    // such as claude-sonnet-4-5 is not offered here: a stale id fails with 404 and reads like a bad key.
    private static final Provider ANTHROPIC_P = new Provider(ANTHROPIC, "Anthropic (Claude)",
            "https://api.anthropic.com/v1", "claude-sonnet-5-5", "sk-ant-...", Arrays.asList(
            "claude-sonnet-5-5", "claude-opus-5-5", "claude-haiku-5-5", "claude-opus-5", "claude-sonnet-5",
            "claude-fable-5-2"));

    public static List<Provider> all() {
        return new ArrayList<Provider>(Arrays.asList(GROQ_P, XAI_P, ANTHROPIC_P));
    }

    /** The provider with this id, or Groq for an id nobody recognises (an install from before this). */
    public static Provider of(String id) {
        if (id != null) {
            for (Provider p : all()) if (p.id.equals(id.trim().toLowerCase(java.util.Locale.US))) return p;
        }
        return GROQ_P;
    }

    /** True when the provider speaks the OpenAI chat-completions shape. */
    public boolean openAi() {
        return !ANTHROPIC.equals(id);
    }

    public boolean anthropic() {
        return ANTHROPIC.equals(id);
    }

    public String chatUrl() {
        return base + (anthropic() ? "/messages" : "/chat/completions");
    }

    public String modelsUrl() {
        return base + "/models";
    }

    /** The labels in the order the picker shows them. */
    public static List<String> labels() {
        List<String> out = new ArrayList<String>();
        for (Provider p : all()) out.add(p.label);
        return out;
    }

    /** The provider whose label this is, or null. */
    public static Provider byLabel(String label) {
        if (label == null) return null;
        for (Provider p : all()) if (p.label.equals(label.trim())) return p;
        return null;
    }
}
