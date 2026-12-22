package com.mira.tester.app;

import com.mira.tester.core.Backoff;
import com.mira.tester.core.Json;
import com.mira.tester.core.Llm;
import com.mira.tester.core.LlmError;
import com.mira.tester.core.Log;
import com.mira.tester.core.Msg;
import com.mira.tester.core.Provider;
import com.mira.tester.core.Usage;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Map;

/**
 * OpenAI-compatible chat completions over plain HttpURLConnection (Groq by default).
 * Every call is timed and logged, and no call is allowed to hang for long: a stalled request is
 * what looked like a freeze in v1.
 */
public class HttpLlm implements Llm {
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 60000;
    /** How many times one call may be retried on a busy provider. A 429 is a normal Tuesday here. */
    private static final int ATTEMPTS = 8;
    /**
     * How many times one call is retried when the provider says it is over its budget.
     *
     * A 429 comes with a suggested wait measured in minutes, and eight of those is a whole run spent asleep. Two
     * tries with a short backoff, then the run falls through to the local path, which needs no model.
     */
    private static final int BUSY_ATTEMPTS = 2;
    /** How long this run may spend waiting on the provider at all. Reset at the start of every run. */
    public static final com.mira.tester.core.ModelBudget BUDGET = new com.mira.tester.core.ModelBudget();
    /** True once the run has given up on the model, so the report can say so instead of implying it was used. */
    public static volatile boolean gaveUp = false;

    /** A fresh budget for a fresh run. */
    public static void resetBudget() {
        BUDGET.reset();
        gaveUp = false;
        // One run's tokens are never added to the next one's: the total is read once, at the end, and a stale
        // figure there would be worse than no figure at all.
        Usage.reset();
    }
    /** A small floor between calls, so a fast run does not hammer the provider into a 429. */
    private static final long MIN_GAP_MS = 700;

    /** The exact object the chatbot tester's decision must have. Strict mode makes Groq enforce it. */
    /** What this client is waiting on right now, for the panel: "retry 3/8, 8 s". */
    private volatile String waiting = "";
    private volatile long lastCallEnded = 0;

    public String waiting() {
        return waiting;
    }

    /** The schema in force for this planner: the chatbot plan unless the caller sets its own. */
    private volatile String schemaName = "plan";
    private volatile String schemaBody = null;

    /** Sets the strict JSON shape for the calls this planner makes. */
    public void useSchema(String name, String json) {
        if (name == null || name.length() == 0 || json == null || json.length() == 0) return;
        schemaName = name;
        schemaBody = json;
    }

    /** The chatbot plan shape, used when no caller has set one. */
    private static final String CHAT_SCHEMA_BODY = "{\"type\":\"object\",\"properties\":{"
            + "\"action\":{\"type\":\"string\",\"enum\":[\"type\",\"click\"]},"
            + "\"message\":{\"type\":\"string\"},"
            + "\"option\":{\"type\":\"string\"},"
            + "\"end\":{\"type\":\"boolean\"},"
            + "\"reason\":{\"type\":\"string\"}},"
            + "\"required\":[\"action\",\"message\",\"option\",\"end\",\"reason\"],"
            + "\"additionalProperties\":false}";

    /** "schema" uses structured outputs; providers that reject it get a plain JSON object. */
    private static volatile String jsonStyle = "schema";

    /**
     * True once a provider has said a sampling parameter is not accepted. The next request is built without
     * temperature, which is a genuinely different body, and the answer is what decides whether that worked.
     */
    private volatile boolean noSampling = false;

    private final String base;
    private final String key;
    private final String model;
    /** Which provider this client talks to: it decides the URL, the headers and the body's shape. */
    private final Provider provider;

    /** An OpenAI-compatible client with no provider label: used by tests and by a custom base URL. */
    public HttpLlm(String base, String key, String model) {
        this(null, base, key, model);
    }

    /** The client for a chosen provider. A null or unknown id falls back to the OpenAI shape. */
    public HttpLlm(String providerId, String base, String key, String model) {
        this.provider = providerId == null ? null : Provider.of(providerId);
        String fallbackBase = this.provider == null ? "" : this.provider.base;
        this.base = base == null || base.trim().length() == 0
                ? fallbackBase.replaceAll("/+$", "") : base.replaceAll("/+$", "");
        this.key = key == null ? "" : key.trim();
        this.model = model == null ? "" : model.trim();
    }

    /** The provider in force, or null for a plain OpenAI-compatible base. */
    public Provider provider() { return provider; }

    private boolean anthropic() {
        return provider != null && provider.anthropic();
    }

    public String complete(List<Msg> messages, boolean jsonMode) throws Exception {
        try {
            return call(messages, jsonMode, ATTEMPTS);
        } catch (LlmError e) {
            // Not every OpenAI-compatible provider knows json_schema. Fall back once, then stay there.
            if (jsonMode && !anthropic() && "schema".equals(jsonStyle) && e.code == 400) {
                // A real change: the next body asks for a plain JSON object instead of a strict schema.
                Log.add("provider rejected the strict JSON schema, falling back to a plain JSON object");
                jsonStyle = "object";
                return call(messages, jsonMode, ATTEMPTS);
            }
            throw e;
        }
    }

    /** True when the provider's complaint is about a parameter it no longer takes, not about the request. */
    public static boolean rejectsSampling(String body) {
        if (body == null) return false;
        String b = body.toLowerCase(java.util.Locale.US);
        return (b.contains("temperature") || b.contains("top_p") || b.contains("sampling"))
                && (b.contains("deprecated") || b.contains("not supported") || b.contains("unsupported")
                || b.contains("unrecognized") || b.contains("unknown") || b.contains("invalid_request"));
    }

    private String responseFormat(boolean jsonMode) {
        if (!jsonMode) return "";
        if ("schema".equals(jsonStyle)) {
            String body = schemaBody == null ? CHAT_SCHEMA_BODY : schemaBody;
            return ",\"response_format\":{\"type\":\"json_schema\",\"json_schema\":{\"name\":\""
                    + schemaName + "\",\"strict\":true,\"schema\":" + body + "}}";
        }
        return ",\"response_format\":{\"type\":\"json_object\"}";
    }

    /** Cheap "is the key and model working" check for the settings screen. */
    public String ping() throws Exception {
        java.util.List<Msg> m = new java.util.ArrayList<Msg>();
        m.add(new Msg("user", "Reply with the single word: ok"));
        return call(m, false, 1);
    }

    private String call(List<Msg> messages, boolean jsonMode, int attempts) throws Exception {
        if (gaveUp) {
            // The budget for this run is spent. Every later call would only be another wait, so it is refused
            // here and the caller uses the local path it already has.
            throw new com.mira.tester.core.LlmError(429, "the model was over its budget for this run");
        }
        if (key.length() == 0) throw new IllegalStateException("Add your API key in AI settings.");
        if (base.length() == 0) throw new IllegalStateException("Add the API base URL in AI settings.");

        Usage.setModel(model);
        String body = requestBody(messages, jsonMode);
        Log.add("AI request: " + (provider == null ? "openai-compatible" : provider.label) + " model=" + model
                + " messages=" + messages.size() + " chars=" + body.length() + " json=" + jsonMode);

        Exception last = null;
        for (int a = 0; a < attempts; a++) {
            pace();
            long t0 = System.currentTimeMillis();
            try {
                HttpURLConnection con = (HttpURLConnection) new URL(endpoint()).openConnection();
                con.setRequestMethod("POST");
                con.setRequestProperty("Content-Type", "application/json");
                if (anthropic()) {
                    con.setRequestProperty("x-api-key", key);
                    con.setRequestProperty("anthropic-version", "2023-06-01");
                } else {
                    con.setRequestProperty("Authorization", "Bearer " + key);
                }
                con.setDoOutput(true);
                con.setConnectTimeout(CONNECT_TIMEOUT_MS);
                con.setReadTimeout(READ_TIMEOUT_MS);
                OutputStream os = con.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.close();
                int code = con.getResponseCode();
                long ms = System.currentTimeMillis() - t0;
                Log.add("AI http " + code + " in " + ms + " ms (attempt " + (a + 1) + "/" + attempts + ")");
                if (code == 429 || code >= 500) {
                    long retryAfter = retryAfterMs(con);
                    con.disconnect();
                    if (BUDGET.exhausted()) {
                        gaveUp = true;
                        Log.add("AI busy (" + code + ") and this run has already waited "
                                + (BUDGET.spentMs() / 1000) + " s on the provider, so Mira carries on without the "
                                + "model: the scripted path needs none of it");
                        throw new LlmError(code, "the model's budget for this run was spent");
                    }
                    if (a + 1 >= Math.min(attempts, BUSY_ATTEMPTS)) {
                        gaveUp = true;
                        Log.add("AI busy (" + code + ") on the last of " + Math.min(attempts, BUSY_ATTEMPTS)
                                + " busy attempts, so Mira carries on without the model for the rest of the run");
                        throw new LlmError(code, "the model was busy");
                    }
                    long wait = BUDGET.clip(Backoff.busyMs(a + 1, retryAfter));
                    if (!BUDGET.spend(wait)) {
                        gaveUp = true;
                        Log.add("AI busy (" + code + ") and the waiting budget for this run is spent, so Mira "
                                + "carries on without the model");
                        throw new LlmError(code, "the model's budget for this run was spent");
                    }
                    waiting = "waiting for the model (retry " + (a + 1) + "/" + attempts + ", "
                            + Backoff.words(wait) + ")";
                    Log.add("AI busy (" + code + "): the provider's per-minute budget, waiting "
                            + Backoff.words(wait) + " before retry " + (a + 1) + "/" + attempts
                            + (retryAfter > 0 ? " (it asked for " + Backoff.words(retryAfter) + ")" : ""));
                    sleep(wait);
                    waiting = "";
                    continue;
                }
                InputStream in = code >= 400 ? con.getErrorStream() : con.getInputStream();
                String text = readAll(in);
                con.disconnect();
                if (code >= 400) {
                    Log.add("AI error body: " + shorten(text, 300));
                    if (code == 400 && !noSampling && rejectsSampling(text)) {
                        noSampling = true;
                        Log.add("AI: the provider will not take temperature, so the request is rebuilt without "
                                + "it and sent once more (attempt " + (a + 2) + "/" + attempts + ")");
                        continue;
                    }
                    // Any other 4xx is the request, not the moment: retrying it only makes a person wait.
                    Log.add("AI: " + code + " is not retryable, so the call stops here");
                    throw new LlmError(code, text);
                }
                String content = anthropic() ? anthropicText(text) : openAiText(text);
                Log.add("AI reply in " + (System.currentTimeMillis() - t0) + " ms, " + content.length() + " chars");
                lastCallEnded = System.currentTimeMillis();
                return content;
            } catch (LlmError e) {
                Log.add("AI error: " + e.getMessage());
                throw e;
            } catch (IllegalStateException e) {
                Log.add("AI error: " + e.getMessage());
                throw e;
            } catch (Exception e) {
                last = e;
                Log.add("AI attempt " + (a + 1) + " failed after " + (System.currentTimeMillis() - t0)
                        + " ms: " + e);
                if (a + 1 < attempts) {
                    long wait = Backoff.waitMs(a + 1, 0);
                    waiting = "waiting for the model (retry " + (a + 1) + "/" + attempts + ", "
                            + Backoff.words(wait) + ")";
                    Log.add("waiting " + Backoff.words(wait) + " before retry " + (a + 1) + "/" + attempts);
                    sleep(wait);
                    waiting = "";
                }
            }
        }
        throw last == null ? new IllegalStateException("AI request failed") : last;
    }

    /** The URL a completion is posted to. Public so the shape can be checked without a network. */
    public String endpoint() {
        return anthropic() ? base + "/messages" : base + "/chat/completions";
    }

    /**
     * The request body. Groq and xAI take the chat-completions shape; Anthropic takes its own, with the
     * system prompt kept apart from the turns and a max_tokens that is not optional there.
     */
    /** The request body. Public so the shape can be checked without a network. */
    public String requestBody(List<Msg> messages, boolean jsonMode) {
        StringBuilder body = new StringBuilder();
        body.append("{\"model\":").append(Json.quote(model));
        // Anthropic rejects temperature on its current models, so it is never sent there; anywhere else it
        // is dropped for good the first time a provider says it will not take it.
        if (!anthropic() && !noSampling) body.append(",\"temperature\":").append(jsonMode ? "0.8" : "0.3");
        if (anthropic()) {
            body.append(",\"max_tokens\":").append(jsonMode ? 8192 : 4096);
            StringBuilder system = new StringBuilder();
            for (Msg m : messages) {
                if ("system".equals(m.role)) {
                    if (system.length() > 0) system.append("\n\n");
                    system.append(m.content);
                }
            }
            if (jsonMode) {
                if (system.length() > 0) system.append("\n\n");
                system.append(jsonInstruction());
            }
            if (system.length() > 0) body.append(",\"system\":").append(Json.quote(system.toString()));
            body.append(",\"messages\":[");
            boolean first = true;
            for (Msg m : messages) {
                if ("system".equals(m.role)) continue;
                if (!first) body.append(',');
                first = false;
                body.append("{\"role\":").append(Json.quote("assistant".equals(m.role) ? "assistant" : "user"))
                        .append(",\"content\":").append(Json.quote(m.content)).append('}');
            }
            body.append(']');
            body.append('}');
            return body.toString();
        }
        body.append(",\"messages\":[");
        for (int i = 0; i < messages.size(); i++) {
            if (i > 0) body.append(',');
            body.append("{\"role\":").append(Json.quote(messages.get(i).role))
                    .append(",\"content\":").append(Json.quote(messages.get(i).content)).append('}');
        }
        body.append(']');
        body.append(responseFormat(jsonMode));
        body.append('}');
        return body.toString();
    }

    /**
     * Anthropic has no response_format, so the shape is asked for in words and the reply is still checked
     * by the caller. The schema is the same one the strict mode would have enforced.
     */
    private String jsonInstruction() {
        String shape = schemaBody == null ? CHAT_SCHEMA_BODY : schemaBody;
        return "Reply with one JSON object and nothing else: no prose, no code fence. It must match this "
                + "JSON schema exactly, with every required field present: " + shape;
    }

    private String openAiText(String text) throws Exception {
        Object root = Json.parse(text);
        if (!(root instanceof Map)) throw new IllegalStateException("Unexpected AI response");
        Map<String, Object> m = (Map<String, Object>) root;
        Object choices = m.get("choices");
        if (!(choices instanceof List) || ((List<?>) choices).isEmpty()) {
            throw new IllegalStateException("AI response had no choices");
        }
        Map<String, Object> first = (Map<String, Object>) ((List<?>) choices).get(0);
        Map<String, Object> msg = (Map<String, Object>) first.get("message");
        String content = Json.str(msg, "content", "");
        if (content.length() == 0) throw new IllegalStateException("AI returned an empty reply");
        record(Usage.ofOpenAi(m));
        return content;
    }

    private String anthropicText(String text) throws Exception {
        Object root = Json.parse(text);
        if (!(root instanceof Map)) throw new IllegalStateException("Unexpected AI response");
        Object content = ((Map<String, Object>) root).get("content");
        if (!(content instanceof List) || ((List<?>) content).isEmpty()) {
            throw new IllegalStateException("AI response had no content");
        }
        StringBuilder out = new StringBuilder();
        for (Object part : (List<?>) content) {
            if (!(part instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) part;
            if (!"text".equals(m.get("type"))) continue;
            Object t = m.get("text");
            if (t instanceof String) out.append((String) t);
        }
        String s = out.toString();
        if (s.length() == 0) throw new IllegalStateException("AI returned an empty reply");
        record(Usage.ofAnthropic((Map<String, Object>) root));
        return s;
    }

    /**
     * What this call cost, in the provider's own numbers.
     *
     * Read off the answer the app already parsed: no extra request, no estimate, and no arithmetic of ours in
     * the figure. A provider that answers without a usage block is counted as a call and said to have reported
     * nothing, because that is the honest state of it.
     */
    private static void record(long[] u) {
        if (u == null || (u[0] < 0 && u[1] < 0)) {
            Usage.addUnreported();
            Log.add("AI tokens: this provider answered without a usage figure");
            return;
        }
        Usage.add(u[0], u[1]);
        Log.add("AI tokens: " + Usage.number(u[0]) + " in, " + Usage.number(u[1]) + " out (this run so far: "
                + Usage.words() + ")");
    }

    /** The models this key can use, newest first as the provider lists them. Empty when it cannot say. */
    public java.util.List<String> models() throws Exception {
        if (key.length() == 0) throw new IllegalStateException("Add your API key in AI settings.");
        HttpURLConnection con = (HttpURLConnection) new URL(base + "/models").openConnection();
        con.setRequestMethod("GET");
        con.setConnectTimeout(CONNECT_TIMEOUT_MS);
        con.setReadTimeout(20000);
        if (anthropic()) {
            con.setRequestProperty("x-api-key", key);
            con.setRequestProperty("anthropic-version", "2023-06-01");
        } else {
            con.setRequestProperty("Authorization", "Bearer " + key);
        }
        int code = con.getResponseCode();
        String text = readAll(code >= 400 ? con.getErrorStream() : con.getInputStream());
        con.disconnect();
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (code >= 400) {
            Log.add("model list refused (" + code + "): " + shorten(text, 200));
            throw new LlmError(code, text);
        }
        Object root = Json.parse(text);
        if (!(root instanceof Map)) return out;
        Object data = ((Map<String, Object>) root).get("data");
        if (!(data instanceof List)) return out;
        for (Object o : (List<?>) data) {
            if (!(o instanceof Map)) continue;
            Object id = ((Map<?, ?>) o).get("id");
            if (id instanceof String && ((String) id).trim().length() > 0) out.add((String) id);
        }
        Log.add("model list: " + out.size() + " from " + (provider == null ? base : provider.label));
        return out;
    }

    /** A small floor between calls: the next one waits if the last one came back too quickly. */
    private void pace() {
        long since = System.currentTimeMillis() - lastCallEnded;
        if (lastCallEnded > 0 && since < MIN_GAP_MS) {
            long wait = MIN_GAP_MS - since;
            try {
                Thread.sleep(wait);
            } catch (InterruptedException ignored) {
            }
        }
        lastCallEnded = System.currentTimeMillis();
    }

    private static long retryAfterMs(HttpURLConnection con) {
        try {
            String h = con.getHeaderField("Retry-After");
            if (h == null) return 0;
            h = h.trim();
            try {
                return Long.parseLong(h) * 1000L;
            } catch (NumberFormatException e) {
                return 0;                       // an HTTP date: not worth parsing, backoff is fine
            }
        } catch (Exception e) {
            return 0;
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(Math.max(0, ms));
        } catch (InterruptedException ignored) {
        }
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        in.close();
        return new String(out.toByteArray(), "UTF-8");
    }

    private static String shorten(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n) + "...";
    }
}
