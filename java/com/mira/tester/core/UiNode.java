package com.mira.tester.core;

/**
 * Read-only view of one node on another app's screen. Keeps ScreenModel pure Java so the
 * screen-reading rules can be tested without a device.
 */
public interface UiNode {
    String text();

    String desc();

    String cls();

    boolean clickable();

    boolean editable();

    boolean enabled();

    boolean visible();

    /** left, top, right, bottom in screen pixels. */
    int[] bounds();

    int childCount();

    UiNode child(int index);
}
