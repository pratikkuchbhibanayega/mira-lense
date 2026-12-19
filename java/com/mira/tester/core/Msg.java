package com.mira.tester.core;

public final class Msg {
    public final String role;
    public final String content;

    public Msg(String role, String content) {
        this.role = role;
        this.content = content;
    }
}
