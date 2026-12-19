package com.mira.tester.audit;

/**
 * One line of text found in a picture of the screen, with where it sits.
 *
 * This is what a screen drawn as pixels gives back: words and boxes, never controls. So a picture is only
 * ever used to find a short label the tree did not carry, and the tap goes to the centre of that label's own
 * box - a coordinate the reader placed, never one guessed.
 */
public final class Seen {

    public final String text;
    public final int l, t, r, b;

    public Seen(String text, int l, int t, int r, int b) {
        this.text = text == null ? "" : text.trim();
        this.l = l;
        this.t = t;
        this.r = r;
        this.b = b;
    }

    public int cx() {
        return (l + r) / 2;
    }

    public int cy() {
        return (t + b) / 2;
    }

    public int w() {
        return r - l;
    }

    public int h() {
        return b - t;
    }

    @Override
    public String toString() {
        return "\"" + text + "\" at " + cx() + "," + cy();
    }
}
