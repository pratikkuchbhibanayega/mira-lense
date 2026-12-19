package com.mira.web;

import com.mira.tester.map.AppMap;
import com.mira.tester.map.Tester;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The mind map as a page: the same tree the report prints, drawn as boxes and lines, so the shape of the
 * product is one look rather than a wall of text. Read-only; it is a view of the map, not another run.
 */
final class WebMap {

    private static final int COL = 310, ROW = 84, BOX_W = 224, BOX_H = 66;

    static String html(Tester t, String title) {
        return "<!doctype html><meta charset='utf-8'><title>Mira Lens \u00b7 map</title>"
                + "<style>body{margin:0;background:#0e0e10;color:#ececf1;font:13px/1.45 -apple-system,"
                + "Segoe UI,Roboto,sans-serif}h1{font-size:15px;font-weight:600;margin:16px 20px 4px}"
                + "p.small{margin:0 20px 12px;color:#9a9aa5;font-size:12px}"
                + "svg{display:block}a{color:#e8c9a0}</style>"
                + "<h1>Mira Lens \u00b7 " + esc(title) + "</h1>"
                + "<p class='small'>One box per screen, one line per control that went somewhere. The count on a "
                + "box is how much of that screen's checklist was ticked; what did not fit the checklist is "
                + "counted beside it.</p>"
                + svg(t) + "</body>";
    }

    static String svg(Tester t) {
        AppMap map = t.map;
        AppMap.Node root = map.node(t.startScreen == null ? "" : t.startScreen);
        if (root == null && !map.nodes().isEmpty()) root = map.nodes().get(0);
        if (root == null) return "<p class='small'>Nothing was seen.</p>";

        Map<String, String> names = map.names();
        Map<String, Integer> depth = new LinkedHashMap<String, Integer>();
        Map<String, Integer> row = new LinkedHashMap<String, Integer>();
        order(map, root, 0, depth, row, new HashSet<String>());

        boolean separate = false;
        int separatorRow = -1;
        int nextRow = rowsUsed(row) + 1;
        for (AppMap.Node n : map.nodes()) {
            if (depth.containsKey(n.fingerprint)) continue;
            if (!separate) {
                separate = true;
                separatorRow = nextRow - 1;
            }
            depth.put(n.fingerprint, 0);
            row.put(n.fingerprint, nextRow++);
            for (AppMap.Edge e : map.edgesFrom(n.fingerprint)) {
                if (!e.navigated() || depth.containsKey(e.to) || e.to.equals(n.fingerprint)) continue;
                depth.put(e.to, 1);
                row.put(e.to, nextRow++);
            }
        }

        int maxDepth = 0;
        for (Integer d : depth.values()) maxDepth = Math.max(maxDepth, d);
        int rows = rowsUsed(row);
        int rowH = rows > 18 ? 62 : 96;
        int boxH = rows > 18 ? 50 : BOX_H;
        // Labels only when there are few lines: past a dozen edges they pile up and a label that cannot be read
        // cleanly is worse than no label. The report names every control anyway.
        boolean labels = map.nodes().size() <= 12 && map.edges().size() <= 12;
        int width = (maxDepth + 1) * COL + 90;
        int height = Math.max(rows, 1) * rowH + 70;

        StringBuilder b = new StringBuilder();
        b.append("<svg width='").append(width).append("' height='").append(height)
                .append("' viewBox='0 0 ").append(width).append(' ').append(height)
                .append("' xmlns='http://www.w3.org/2000/svg'>");
        b.append("<defs><marker id='ar' viewBox='0 0 8 8' refX='7' refY='4' markerWidth='6' markerHeight='6' "
                + "orient='auto'><path d='M0,0 L8,4 L0,8 z' fill='#4a4a55'/></marker></defs>");

        if (separate) {
            int y = 20 + separatorRow * rowH + 44;
            b.append("<text x='20' y='").append(y).append("' fill='#7c7c88' font-size='11'>")
                    .append("Screens reached again, on their own: not part of the tree above, so they are drawn "
                            + "apart.").append("</text>");
        }

        java.util.List<int[]> plates = new java.util.ArrayList<int[]>();
        for (AppMap.Edge e : map.edges()) {
            if (!e.navigated()) continue;
            Integer fd = depth.get(e.from), td = depth.get(e.to);
            Integer fr = row.get(e.from), tr = row.get(e.to);
            if (fd == null || td == null || fr == null || tr == null) continue;
            int x1 = 20 + fd * COL + BOX_W, y1 = 20 + fr * rowH + boxH / 2;
            int x2 = 20 + td * COL, y2 = 20 + tr * rowH + boxH / 2;
            int mid = (x1 + x2) / 2;
            b.append("<path d='M").append(x1).append(',').append(y1).append(" C").append(mid).append(',')
                    .append(y1).append(' ').append(mid).append(',').append(y2).append(' ').append(x2)
                    .append(',').append(y2).append("' fill='none' stroke='")
                    .append(e.misleading ? "#8a6a2f" : "#3a3a44")
                    .append("' stroke-width='1.4' marker-end='url(#ar)'/>");
            String label = e.action.label.length() > 18 ? e.action.label.substring(0, 17) + "\u2026"
                    : e.action.label;
            if (labels && label.length() > 0 && !landsOnBox(label, (x1 + x2) / 2, (y1 + y2) / 2, depth, row,
                    rowH, boxH)) {
                // a third of the way along the curve: near the control that was tapped, clear of both boxes
                int cx = x1 + (x2 - x1) / 2, cy = (y1 + y2) / 2;
                int lw = Math.min(label.length() * 5 + 12, 130);
                b.append("<rect x='").append(cx - lw / 2).append("' y='").append(cy - 14)
                        .append("' rx='3' width='").append(lw).append("' height='14' fill='#0e0e10'/>");
                b.append("<text x='").append(cx).append("' y='").append(cy - 3)
                        .append("' fill='#8a8a96' font-size='10' text-anchor='middle'>").append(esc(label))
                        .append("</text>");
            }
        }

        for (AppMap.Node n : map.nodes()) {
            Integer d = depth.get(n.fingerprint), r = row.get(n.fingerprint);
            if (d == null || r == null) continue;
            int x = 20 + d * COL, y = 20 + r * rowH;
            int tested = 0;
            for (AppMap.Action a : n.actions.values()) if (map.tried(n.fingerprint, a.key)) tested++;
            boolean dead = map.deadEnds().contains(n);
            String name = names.containsKey(n.fingerprint) ? names.get(n.fingerprint) : n.name();
            java.util.List<String> title = lines(name, 30);
            b.append("<g><rect x='").append(x).append("' y='").append(y).append("' rx='10' width='")
                    .append(BOX_W).append("' height='").append(boxH).append("' fill='")
                    .append(dead ? "#1b1b20" : "#191920").append("' stroke='")
                    .append(dead ? "#4a3030" : "#2e2e37").append("'/>");
            if (n.address.length() > 0) {
                b.append("<text x='").append(x + BOX_W - 10).append("' y='").append(y + 14)
                        .append("' fill='#6f6f7a' font-size='9.5' text-anchor='end'>")
                        .append(esc(clamp(shortPath(n.address), 20))).append("</text>");
            }
            for (int i = 0; i < title.size(); i++) {
                b.append("<text x='").append(x + 12).append("' y='").append(y + 30 + i * 14)
                        .append("' fill='#ececf1' font-size='12' font-weight='600'>")
                        .append(esc(title.get(i))).append("</text>");
            }
            b.append("<text x='").append(x + 12).append("' y='").append(y + 30 + title.size() * 14 + 6)
                    .append("' fill='#9a9aa5' font-size='10.5'>").append(esc(counts(map, n, tested)))
                    .append("</text>");
            b.append("</g>");
        }
        b.append("</svg>");
        return b.toString();
    }

    /** What a box says under its name: what was ticked, and how big the page really was. */
    private static String counts(AppMap map, AppMap.Node n, int tested) {
        int inContent = 0;
        for (String k : n.actions.keySet()) {
            String reg = n.regions.get(k);
            if (reg == null || reg.length() == 0 || "content".equals(reg)) inContent++;
        }
        int total = Math.max(n.contentTotal, inContent);
        StringBuilder s = new StringBuilder();
        s.append(tested).append('/').append(n.actions.size()).append(" tested");
        if (total > inContent) {
            s.append("  \u00b7 first ").append(inContent).append(" of ")
                    .append(total > 100 ? "100+" : String.valueOf(total)).append(" in the content");
        }
        int own = map.ownNav(n);
        if (own > 0) s.append("  \u00b7 ").append(own).append(" nav");
        return s.toString();
    }

    private static void order(AppMap map, AppMap.Node n, int d, Map<String, Integer> depth,
                              Map<String, Integer> row, Set<String> seen) {
        if (n == null || seen.contains(n.fingerprint) || d > 8) return;
        seen.add(n.fingerprint);
        depth.put(n.fingerprint, d);
        row.put(n.fingerprint, seen.size() - 1);
        for (AppMap.Edge e : map.edgesFrom(n.fingerprint)) {
            if (!e.navigated() || e.to.equals(n.fingerprint)) continue;
            order(map, map.node(e.to), d + 1, depth, row, seen);
        }
    }

    private static int rowsUsed(Map<String, Integer> row) {
        int max = 0;
        for (Integer r : row.values()) max = Math.max(max, r + 1);
        return max;
    }

    /** A label that would sit on a box, or on another label, is dropped: an unreadable label is worse than none. */
    private static boolean landsOnBox(String label, int cx, int cy, Map<String, Integer> depth,
                                      Map<String, Integer> row, int rowH, int boxH) {
        int lw = Math.min(label.length() * 5 + 12, 130);
        int l = cx - lw / 2, r = cx + lw / 2, t = cy - 14, b = cy;
        for (String fp : depth.keySet()) {
            Integer d = depth.get(fp), rr = row.get(fp);
            if (d == null || rr == null) continue;
            int bx = 20 + d * COL, by = 20 + rr * rowH;
            if (r > bx - 4 && l < bx + BOX_W + 4 && b > by - 2 && t < by + boxH + 2) return true;
        }
        return false;
    }

    private static String clamp(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "\u2026";
    }

    private static String shortPath(String a) {
        String s = a.replaceFirst("^https?://[^/]+", "");
        if (s.length() == 0) return "/";
        return s.length() > 24 ? s.substring(0, 23) + "\u2026" : s;
    }

    /**
     * A name over at most two lines, broken between words and never inside one: a name cut mid-word reads as a
     * broken screen. If it still does not fit, the tail goes, not the middle of a word.
     */
    static java.util.List<String> lines(String name, int maxChars) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String[] words = name.trim().split("\\s+");
        StringBuilder line = new StringBuilder();
        for (String w : words) {
            if (line.length() > 0 && line.length() + 1 + w.length() > maxChars) {
                out.add(line.toString());
                line.setLength(0);
                if (out.size() == 1) {
                    // second line: keep what fits, drop whole words
                    if (w.length() > maxChars) {
                        out.add(w.substring(0, maxChars - 1) + "\u2026");
                        return out;
                    }
                }
            }
            if (line.length() > 0) line.append(' ');
            line.append(w);
        }
        if (line.length() > 0) out.add(line.toString());
        if (out.isEmpty()) out.add(name);
        if (out.size() > 2) {
            out = new java.util.ArrayList<String>(out.subList(0, 2));
            String second = out.get(1);
            out.set(1, second.length() > maxChars - 1 ? second.substring(0, maxChars - 1) + "\u2026" : second);
        }
        return out;
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;")
                .replace("\"", "&quot;");
    }
}
