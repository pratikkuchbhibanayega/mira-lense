package com.mira.tester.core;

import java.util.Locale;

/**
 * What a run cost, priced for the model that actually ran it.
 *
 * He asked for two lines at the top of the report: the tokens used, and an approximate cost according to the
 * model. So this is a price list, not a budget: nothing here can stop a run, and no figure is charged to
 * anything. Tokens are the provider's own numbers, read off each answer; the price is the model's list price.
 *
 * A model that is not in the list still gets a figure, at a middle-of-the-road rate, and the line says it was a
 * default rather than pretending to know. Prices are list prices per million tokens, in rupees at the rate
 * below, and the report calls the result approximate because it is.
 */
public final class Prices {

    /** Rupees to the dollar, for turning a list price into the currency he thinks in. */
    private static final int RUPEES_PER_DOLLAR = 88;

    /** The rate used for a model nobody has priced here. */
    private static final double DEFAULT_IN_USD = 0.60;
    private static final double DEFAULT_OUT_USD = 0.90;

    private Prices() {
    }

    /** One model's list price, in dollars per million tokens. */
    private static double[] usd(String model) {
        String m = model == null ? "" : model.toLowerCase(Locale.US);
        if (m.length() == 0) return null;
        // Groq's hosted open models: what he has actually run.
        if (m.contains("gpt-oss-120b")) return new double[]{0.15, 0.75};
        if (m.contains("gpt-oss-20b")) return new double[]{0.10, 0.50};
        if (m.contains("llama-3.3-70b") || m.contains("llama3.3-70b")) return new double[]{0.59, 0.79};
        if (m.contains("llama-3.1-8b") || m.contains("llama3.1-8b")) return new double[]{0.05, 0.08};
        if (m.contains("qwen")) return new double[]{0.29, 0.59};
        if (m.contains("kimi")) return new double[]{0.60, 2.50};
        // Anthropic.
        if (m.contains("opus")) return new double[]{15.00, 75.00};
        if (m.contains("sonnet")) return new double[]{3.00, 15.00};
        if (m.contains("haiku")) return new double[]{0.80, 4.00};
        // OpenAI.
        if (m.contains("gpt-4o-mini") || m.contains("gpt-4.1-mini")) return new double[]{0.15, 0.60};
        if (m.contains("gpt-4o") || m.contains("gpt-4.1")) return new double[]{2.50, 10.00};
        // Google.
        if (m.contains("flash")) return new double[]{0.30, 2.50};
        if (m.contains("gemini")) return new double[]{1.25, 10.00};
        return null;
    }

    /** True when this model has a list price here, so the report need not call the figure a default. */
    public static boolean known(String model) {
        return usd(model) != null;
    }

    /** What the tokens cost, in paise, for the model that ran. */
    public static long paise(String model, long tokensIn, long tokensOut) {
        double[] p = usd(model);
        if (p == null) p = new double[]{DEFAULT_IN_USD, DEFAULT_OUT_USD};
        double dollars = (Math.max(0, tokensIn) / 1000000.0) * p[0]
                + (Math.max(0, tokensOut) / 1000000.0) * p[1];
        return Math.round(dollars * RUPEES_PER_DOLLAR * 100);
    }

    /** "₹0.42 for gpt-oss-120b", or "₹0.42 for gpt-oss-120b (list price)". */
    public static String words(String model, long tokensIn, long tokensOut) {
        String name = model == null || model.trim().length() == 0 ? "the model" : model.trim();
        return rupees(paise(model, tokensIn, tokensOut)) + " for " + name
                + (known(model) ? "" : " (a default rate: this model has no list price here)");
    }

    /** Paise as rupees, always two decimals, so "₹0.30" never reads as "₹0.3". */
    public static String rupees(long paise) {
        return String.format(Locale.US, "\u20b9%.2f", paise / 100.0);
    }
}
