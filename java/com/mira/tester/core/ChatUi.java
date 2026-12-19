package com.mira.tester.core;

import java.util.List;

/** What the engine is allowed to do to the app under test. */
public interface ChatUi {
    /** Visible text lines of the chat screen, top to bottom. */
    List<String> readLines() throws Exception;

    boolean hasInput() throws Exception;

    /** Types text into the message box and sends it. Returns false if it could not send. */
    boolean typeAndSend(String text) throws Exception;

    /**
     * Waits up to ms for a message box to be readable, refreshing the screen the way the real app does.
     * True when one is there now.
     */
    boolean waitForInput(long ms) throws Exception;

    /** Why the last typeAndSend failed, in words a person can read. Null when it worked. */
    String lastSendProblem();

    /** True when that failure was "no message box on screen", not a send attempt that did not take. */
    boolean lastFailureWasInputMissing();

    /** Taps the chatbot's own Retry / Try again control if one is on screen. */
    boolean tapRetry() throws Exception;

    /** Taps a tappable option (quick-reply pill/button) by its label. */
    boolean tapOption(String label) throws Exception;

    /** Tappable options currently on screen, in order. */
    List<String> options() throws Exception;

    /**
     * Where the message box is on screen, in words, or null when there is none. The engine quotes this back
     * to the model when it claims there is nothing to type into.
     */
    default String inputWhere() { return null; }

    /**
     * The message box even when the app reports it hidden or disabled, which happens for a moment while a
     * chat re-renders after a long reply. A box that is there is a box that can be typed into.
     */
    default boolean hasInputLoose() throws Exception { return hasInput(); }

    /**
     * What the last screen read actually saw, in words, for the debug log: windows, nodes, editable boxes.
     * Empty when the reader has nothing to add.
     */
    default String inputDiagnosis() { return ""; }

    /**
     * The chatbot's own side of the conversation, for reading a reply. A message Mira just sent sits on the
     * tester's side, and reading it back as the reply is what made the bot appear to parrot the tester.
     */
    default List<String> readReplyLines() throws Exception { return readLines(); }

    /**
     * Every tappable control the screen reader can see, with its class, text, description and bounds, one per
     * line. Written to the debug log when Mira finds no options, so the next run says what the screen really
     * exposes instead of leaving it to a guess.
     */
    default String controlsDump() { return ""; }
}
