package com.mira.tester.core;

import java.util.Locale;
import java.util.Map;

/**
 * What the model actually charged for this run, in tokens.
 *
 * Every provider reports it on the answer: usage.prompt_tokens and completion_tokens on the OpenAI shape,
 * usage.input_tokens and output_tokens on Anthropic's. The app used to throw that away and log character counts
 * instead, which is why a run's cost could only be guessed at. Each call adds to the run's total here, the log
 * carries the per-call figure, and the report and the sheet log carry the run's own total.
 *
 * A provider that answers without a usage block still counts as a call: it cost tokens, it just did not say how
 * many, and a report that quietly rounded that to zero would be the kind of number that cannot be trusted.
 */
public final class Usage {
    private static long in, out;
    private static int calls, unreported;
    /** The model this run actually called, so the report can price it rather than guess. */
    private static String model = "";

    private Usage() {
    }

    /** A fresh run starts from zero: one run's tokens are never added to the next one's. */
    public static synchronized void reset() {
        in = 0;
        out = 0;
        calls = 0;
        unreported = 0;
        model = "";
    }

    /** Remembers the model the run is calling. The first call names it; every call is the same one. */
    public static synchronized void setModel(String m) {
        if (model.length() == 0 && m != null && m.trim().length() > 0) model = m.trim();
    }

    public static synchronized String model() {
        return model;
    }

    /** One answered call, with what the provider said it cost. */
    public static synchronized void add(long inTokens, long outTokens) {
        in += Math.max(0, inTokens);
        out += Math.max(0, outTokens);
        calls++;
    }

    /** One answered call that came back without a usage block. */
    public static synchronized void addUnreported() {
        calls++;
        unreported++;
    }

    public static synchronized long in() {
        return in;
    }

    public static synchronized long out() {
        return out;
    }

    public static synchronized long total() {
        return in + out;
    }

    public static synchronized int calls() {
        return calls;
    }

    public static synchronized int unreported() {
        return unreported;
    }

    /** The tokens an OpenAI-shaped body says the call used, or {-1,-1} when it says nothing. */
    public static long[] ofOpenAi(Map<String, Object> root) {
        return usage(root, "prompt_tokens", "completion_tokens");
    }

    /** The tokens an Anthropic-shaped body says the call used, or {-1,-1} when it says nothing. */
    public static long[] ofAnthropic(Map<String, Object> root) {
        return usage(root, "input_tokens", "output_tokens");
    }

    private static long[] usage(Map<String, Object> root, String inKey, String outKey) {
        Object u = root == null ? null : root.get("usage");
        if (!(u instanceof Map)) return new long[]{-1, -1};
        Map<?, ?> m = (Map<?, ?>) u;
        long a = num(m.get(inKey));
        long b = num(m.get(outKey));
        if (a < 0 && b < 0) return new long[]{-1, -1};
        return new long[]{Math.max(0, a), Math.max(0, b)};
    }

    private static long num(Object o) {
        if (o instanceof Number) return ((Number) o).longValue();
        if (o instanceof String) {
            try {
                return Long.parseLong(((String) o).trim());
            } catch (Exception e) {
                return -1;
            }
        }
        return -1;
    }

    /** "1,204 tokens in, 61 out, 1 call" - the report's line, with the split. */
    public static synchronized String words() {
        if (calls == 0) return "no model calls";
        StringBuilder b = new StringBuilder();
        b.append(number(in)).append(" tokens in, ").append(number(out)).append(" out, ")
                .append(calls).append(calls == 1 ? " call" : " calls");
        if (unreported > 0) {
            b.append(" (").append(unreported)
                    .append(unreported == 1 ? " call came" : " calls came")
                    .append(" back without a usage figure)");
        }
        return b.toString();
    }

    /** "1,265 tokens" - the sheet log's header has no room for the split. */
    public static synchronized String shortWords() {
        if (calls == 0) return "no model call";
        if (total() == 0 && unreported > 0) return "tokens not reported";
        return number(total()) + " tokens";
    }

    /** A count with thousands separators, so 1265 reads as 1,265 and a big number is not miscounted. */
    public static String number(long v) {
        return String.format(Locale.US, "%,d", v);
    }
}
