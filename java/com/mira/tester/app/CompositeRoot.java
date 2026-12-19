package com.mira.tester.app;

import com.mira.tester.core.UiNode;

import java.util.ArrayList;
import java.util.List;

/** The target app's windows stacked in reading order, so one screen can span several windows. */
public class CompositeRoot implements UiNode {
    private final List<UiNode> roots;
    private final int[] b;

    public CompositeRoot(List<UiNode> roots, int w, int h) {
        this.roots = new ArrayList<UiNode>(roots);
        this.b = new int[]{0, 0, w, h};
    }

    public String text() { return null; }

    public String desc() { return null; }

    public String cls() { return "root"; }

    public boolean clickable() { return false; }

    public boolean editable() { return false; }

    public boolean enabled() { return true; }

    public boolean visible() { return true; }

    public int[] bounds() { return b; }

    public int childCount() { return roots.size(); }

    public UiNode child(int i) { return roots.get(i); }
}
