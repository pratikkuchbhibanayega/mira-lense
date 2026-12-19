package com.mira.tester.core;

/** Whether the phone currently has a network. Kept behind an interface so the loop is testable. */
public interface Net {
    boolean online();

    Net ALWAYS = new Net() {
        public boolean online() {
            return true;
        }
    };
}
