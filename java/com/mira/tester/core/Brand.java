package com.mira.tester.core;

/**
 * The signature line, bottom left of the app screens and of the floating panel.
 * It is one word, title case, exactly as the owner asked.
 */
public final class Brand {

    /** The whole mark: "Mira". Nothing before it, nothing after it. */
    public static final String MARK = "Mira";

    private Brand() {
    }

    /** True when a mark is the plain word, with no "by ..." tail and no stray space. */
    public static boolean isPlainMark(String mark) {
        return MARK.equals(mark);
    }
}
