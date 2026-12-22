package com.mira.tester.app;

import android.content.Context;

/**
 * Which app this build is.
 *
 * Mira is the chatbot tester he already has on his phone. Mira Lens is a separate app, its own package and
 * its own icon, for testing any app. They share this codebase but never touch each other: different package
 * means different data, different settings and a different accessibility entry, so installing or updating one
 * cannot replace the other.
 */
public final class Flavor {

    /** The app tester's package. Everything else is the chatbot tester. */
    public static final String LENS_PKG = "com.mira.lens";

    private Flavor() {
    }

    public static boolean isLens(Context c) {
        return c != null && LENS_PKG.equals(c.getPackageName());
    }

    /** The chatbot mode only belongs in the chatbot tester. */
    public static boolean chatAvailable(Context c) {
        return !isLens(c);
    }

    /**
     * Explore and Follow my steps belong to Mira Lens only. The chatbot tester he already has keeps exactly
     * one mode, so a chat release can never turn into a three-mode app by accident.
     */
    public static boolean appModesAvailable(Context c) {
        return isLens(c);
    }

    /**
     * The one rule that decides a run's mode, kept pure so it can be tested: the chatbot tester always runs
     * the chatbot, and Mira Lens only ever runs Explore or Follow my steps.
     */
    public static String modeFor(boolean lens, String asked) {
        if (!lens) return "chat";
        return "script".equals(asked) ? "script" : "explore";
    }

    /** The product-purpose default. The chatbot tester has one; Mira Lens starts blank. */
    public static String purposeDefault(boolean lens, String chatDefault) {
        return lens ? "" : chatDefault;
    }

    /** What a fresh install of this app should start on. */
    public static String defaultMode(Context c) {
        // Follow my steps, because that is what he actually runs. Explore is one tap away in the dropdown.
        return isLens(c) ? "script" : "chat";
    }
}
