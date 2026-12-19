package com.mira.tester.audit;

/**
 * What the auditor is allowed to do to the app under test. Implemented on the phone by the accessibility
 * service, and in the tests by a fake screen, so the whole loop can be exercised without a device.
 *
 * Every action names an element index from the last read. Nothing acts on a label the model made up.
 */
public interface AppUi {
    /** The screen as it is right now. */
    Snapshot read() throws Exception;

    boolean tap(int index) throws Exception;

    boolean type(int index, String text) throws Exception;

    /**
     * A tap at a point, used only for a control found in a picture of the screen. The point always comes from
     * text the picture reader placed; the driver never invents one.
     */
    default boolean tapAt(int x, int y) throws Exception {
        return false;
    }

    /**
     * A small patch of the screen as a coarse grid of average colours, or null when the driver cannot see pixels.
     *
     * Used only to tell whether a tap that changed nothing in the tree did anything at all, and whether a
     * control is drawn as usable. Everything is local: nothing is sent anywhere.
     */
    default int[] sample(int x, int y, int w, int h, int cols, int rows) {
        return null;
    }

    /** The screen as a picture, for the screens the tree does not describe. Null when there is none. */
    default Eye eye() {
        return null;
    }

    boolean scroll() throws Exception;

    boolean back() throws Exception;

    /** Look across the screen, for a row that scrolls sideways. False when the driver cannot do it. */
    default boolean scrollSideways() throws Exception {
        return false;
    }

    /** Back to the top of the screen after a scroll pass, when the driver can do that. */
    default boolean toTop() throws Exception {
        return false;
    }

    /**
     * Put the on-screen keyboard away, when the driver can tell it is up. A keyboard covering the bottom of the
     * screen hides the button a person would press next, and a tap lands on the keyboard instead of the button.
     */
    default boolean hideKeyboard() throws Exception {
        return false;
    }

    /** Brings the app under test to the front. */
    boolean launch(String pkg) throws Exception;

    /**
     * A fresh start: the app's own root screen, not wherever it was left. Used between test cases, because a
     * case that starts on the previous case's last screen reports on the app's state instead of its flow.
     */
    default boolean launchFresh(String pkg) throws Exception {
        return launch(pkg);
    }

    String pkg() throws Exception;

    int screenHeight();

    int screenWidth();
}
