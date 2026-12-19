package com.mira.tester.app;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import com.mira.tester.core.UiNode;

/** Adapts one accessibility node to the pure-Java UiNode the screen rules understand. */
public class A11yNode implements UiNode {
    public final AccessibilityNodeInfo n;

    public A11yNode(AccessibilityNodeInfo n) {
        this.n = n;
    }

    public String text() {
        CharSequence t = n.getText();
        return t == null ? null : t.toString();
    }

    public String desc() {
        CharSequence d = n.getContentDescription();
        return d == null ? null : d.toString();
    }

    public String cls() {
        CharSequence c = n.getClassName();
        return c == null ? "" : c.toString();
    }

    public boolean clickable() { return n.isClickable(); }

    public boolean editable() { return n.isEditable() || cls().contains("EditText"); }

    public boolean enabled() { return n.isEnabled(); }

    public boolean visible() { return n.isVisibleToUser(); }

    public int[] bounds() {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        return new int[]{r.left, r.top, r.right, r.bottom};
    }

    public int childCount() { return n.getChildCount(); }

    public UiNode child(int i) {
        AccessibilityNodeInfo c = n.getChild(i);
        return c == null ? null : new A11yNode(c);
    }
}
