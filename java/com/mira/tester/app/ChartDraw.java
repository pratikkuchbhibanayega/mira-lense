package com.mira.tester.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

import com.mira.tester.core.ReportChart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The three report charts, drawn once for the phone screen and once for the PDF.
 *
 * Everything is laid out from the width it is given: no cell, bar or label is placed at a pixel
 * position measured off a design, so the same code works on a 360dp phone, a tablet and a page of
 * paper. Text that does not fit is wrapped, and a label that would run off the edge is pulled back
 * inside it.
 *
 * Nothing here decides what the charts mean: {@link ReportChart} holds the numbers and the maths.
 */
public final class ChartDraw {

    private static final float PAD = 14;      // inside the card, dp
    private static final float GAP = 6;       // between cells, dp
    private static final float TITLE_SP = 12;
    private static final float LABEL_SP = 9.5f;
    private static final float SMALL_SP = 8.5f;

    private ChartDraw() {
    }

    /** Sizes, colours and fonts for one drawing surface: the screen, or a page of the PDF. */
    public static final class Style {
        /** Pixels per dp: the screen's density, or 1 for the PDF, where one unit is one point. */
        public final float s;
        public final Typeface regular;
        public final Typeface bold;
        public final int ink;
        public final int muted;
        public final int hair;
        public final int good;
        public final int warn;
        public final int none;
        public final int bar;
        public final int white;
        private final Map<String, Paint> cache = new HashMap<String, Paint>();

        Style(float s, Typeface regular, Typeface bold, int ink, int muted, int hair, int good, int warn,
              int none, int bar, int white) {
            this.s = s;
            this.regular = regular;
            this.bold = bold;
            this.ink = ink;
            this.muted = muted;
            this.hair = hair;
            this.good = good;
            this.warn = warn;
            this.none = none;
            this.bar = bar;
            this.white = white;
        }

        public static Style of(Context c) {
            float d = c.getResources().getDisplayMetrics().density;
            return new Style(d, UiKit.regular(c), UiKit.semibold(c), UiKit.TEXT, UiKit.TEXT2, UiKit.HAIR,
                    UiKit.SUCCESS, UiKit.WARN, 0xFF8A8B93, 0xFF9AA5CF, UiKit.INK);
        }

        public static Style points(Typeface regular, Typeface bold) {
            return new Style(1f, regular, bold, 0xFF16171D, 0xFF60616A, 0xFFE3E2DE, 0xFF1E6B45, 0xFF8A5A00,
                    0xFF8A8B93, 0xFF9AA5CF, 0xFFFFFFFF);
        }

        public float dp(float v) {
            return v * s;
        }

        /** A text paint, cached: the same size, weight and colour is measured and drawn many times. */
        public Paint text(float sizeSp, boolean boldFace, int colour) {
            String key = "t" + sizeSp + "|" + boldFace + "|" + colour;
            Paint p = cache.get(key);
            if (p == null) {
                p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setTypeface(boldFace ? bold : regular);
                p.setTextSize(sizeSp * s);
                p.setColor(colour);
                cache.put(key, p);
            }
            return p;
        }

        public Paint fill(int colour) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.FILL);
            p.setColor(colour);
            return p;
        }

        public Paint stroke(float width, int colour) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(width);
            p.setColor(colour);
            return p;
        }
    }

    // ---------- the card the PDF puts round a chart ----------

    public static void card(Canvas c, float x, float y, float w, float h, Style st) {
        c.drawRoundRect(new RectF(x, y, x + w, y + h), st.dp(14), st.dp(14), st.fill(st.white));
        c.drawRoundRect(new RectF(x + 0.4f, y + 0.4f, x + w - 0.4f, y + h - 0.4f), st.dp(14), st.dp(14),
                st.stroke(st.dp(0.8f), st.hair));
    }

    // ---------- entry points ----------

    /** How tall a chart needs to be at this width, 0 when there is nothing to draw. */
    public static float height(String kind, ReportChart d, float w, Style st) {
        if (d == null || d.count() == 0 || w <= 0) return 0;
        if (ReportChart.STRIP.equals(kind)) return stripLayout(d, w, st).height;
        if (ReportChart.TIME.equals(kind)) return barsLayout(d, w, st).height;
        if (ReportChart.ENDINGS.equals(kind)) return donutLayout(d, w, st).height;
        return 0;
    }

    public static void draw(Canvas c, String kind, ReportChart d, float x, float y, float w, Style st) {
        if (d == null || d.count() == 0 || w <= 0) return;
        if (ReportChart.STRIP.equals(kind)) drawStrip(c, d, x, y, w, st);
        else if (ReportChart.TIME.equals(kind)) drawBars(c, d, x, y, w, st);
        else if (ReportChart.ENDINGS.equals(kind)) drawDonut(c, d, x, y, w, st);
    }

    private static int colourOf(int outcome, Style st) {
        if (outcome == ReportChart.SAID_NEW) return st.good;
        if (outcome == ReportChart.REPEATED) return st.warn;
        return st.none;
    }

    private static float inner(float w, Style st) {
        float i = w - st.dp(PAD) * 2;
        return i < st.dp(60) ? Math.max(1, w) : i;
    }

    // ---------- chart 1: reply by reply ----------

    private static final class Strip {
        float cell;
        float gap;
        float titleH;
        float cellsH;
        float legendH;
        float height;
        int cols;
        int rows;
        List<List<Integer>> legend;
    }

    private static Strip stripLayout(ReportChart d, float w, Style st) {
        Strip l = new Strip();
        float avail = inner(w, st);
        l.titleH = st.dp(18);
        l.gap = st.dp(GAP);
        l.cols = ReportChart.cols(d.count(), avail, st.dp(32), l.gap);
        l.cell = ReportChart.cell(avail, l.cols, st.dp(44), l.gap);
        l.rows = ReportChart.rows(d.count(), l.cols);
        l.cellsH = l.rows * l.cell + Math.max(0, l.rows - 1) * l.gap;
        l.legend = legendLines(d, avail, st);
        l.legendH = l.legend.size() * st.dp(16);
        l.height = st.dp(PAD) + l.titleH + st.dp(8) + l.cellsH + st.dp(10) + l.legendH + st.dp(PAD);
        return l;
    }

    /** The legend, wrapped onto as many lines as the width needs. Only the marks that occur. */
    private static List<List<Integer>> legendLines(ReportChart d, float width, Style st) {
        List<Integer> kinds = new ArrayList<Integer>();
        int[] all = new int[]{ReportChart.SAID_NEW, ReportChart.REPEATED, ReportChart.NO_ANSWER,
                ReportChart.UNKNOWN};
        for (int k : all) if (d.countOf(k) > 0) kinds.add(Integer.valueOf(k));
        List<List<Integer>> lines = new ArrayList<List<Integer>>();
        List<Integer> cur = new ArrayList<Integer>();
        float markW = st.dp(11);
        float gapItem = st.dp(14);
        float gapWord = st.dp(5);
        float x = 0;
        for (Integer k : kinds) {
            float item = markW + gapWord + textWidth(ReportChart.outcomeWord(k.intValue()), LABEL_SP, false, st);
            if (!cur.isEmpty() && x + gapItem + item > width) {
                lines.add(cur);
                cur = new ArrayList<Integer>();
                x = 0;
            }
            if (!cur.isEmpty()) x += gapItem;
            cur.add(k);
            x += item;
        }
        if (!cur.isEmpty()) lines.add(cur);
        return lines;
    }

    private static void drawStrip(Canvas c, ReportChart d, float x, float y, float w, Style st) {
        Strip l = stripLayout(d, w, st);
        float pad = st.dp(PAD);
        float left = x + pad;
        text(c, "The conversation, reply by reply", left, y + pad + st.dp(12), TITLE_SP, true, st.ink, st);
        float top = y + pad + l.titleH + st.dp(8);
        for (int i = 0; i < d.count(); i++) {
            int col = i % l.cols;
            int row = i / l.cols;
            drawCell(c, d.replies.get(i), left + col * (l.cell + l.gap), top + row * (l.cell + l.gap), l.cell, st);
        }
        float ly = top + l.cellsH + st.dp(10);
        float markW = st.dp(11);
        float gapItem = st.dp(14);
        float gapWord = st.dp(5);
        for (List<Integer> line : l.legend) {
            float lx = left;
            for (Integer k : line) {
                mark(c, k.intValue(), lx + markW / 2, ly + st.dp(7), st.dp(10), colourOf(k.intValue(), st), st);
                lx += markW + gapWord;
                String word = ReportChart.outcomeWord(k.intValue());
                text(c, word, lx, ly + st.dp(10.5f), LABEL_SP, false, st.muted, st);
                lx += textWidth(word, LABEL_SP, false, st) + gapItem;
            }
            ly += st.dp(16);
        }
    }

    private static void drawCell(Canvas c, ReportChart.Reply r, float x, float y, float cell, Style st) {
        c.drawRoundRect(new RectF(x, y, x + cell, y + cell), st.dp(8), st.dp(8), st.fill(colourOf(r.outcome, st)));
        mark(c, r.outcome, x + cell / 2, y + cell * 0.37f, cell * 0.32f, st.white, st);
        String num = String.valueOf(r.number);
        float sizeSp = cell * 0.30f / st.s;
        text(c, num, x + cell / 2 - textWidth(num, sizeSp, true, st) / 2, y + cell * 0.85f, sizeSp, true,
                st.white, st);
    }

    // ---------- chart 2: how long the bot took ----------

    private static final class Bars {
        float titleH;
        float plotH;
        float axisH;
        float footH;
        float height;
        float colW;
        int every;
        List<String> foot;
    }

    private static Bars barsLayout(ReportChart d, float w, Style st) {
        Bars l = new Bars();
        float avail = inner(w, st);
        l.titleH = st.dp(18);
        l.plotH = st.dp(60);
        l.colW = avail / Math.max(1, d.count());
        // a number that does not fit its own column would sit on top of its neighbour
        float need = textWidth(String.valueOf(d.count()), LABEL_SP, false, st) + st.dp(3);
        l.every = ReportChart.labelEvery(l.colW, need);
        boolean missing = d.timedCount() < d.count();
        boolean roomForWord = l.colW >= st.dp(26);
        l.axisH = missing && roomForWord ? st.dp(26) : st.dp(13);
        l.foot = new ArrayList<String>();
        if (missing && !roomForWord) {
            l.foot = wrap(footText(d), avail, SMALL_SP, false, st);
        }
        l.footH = l.foot.isEmpty() ? 0 : l.foot.size() * st.dp(13) + st.dp(3);
        l.height = st.dp(PAD) + l.titleH + st.dp(8) + l.plotH + st.dp(4) + l.axisH + l.footH + st.dp(PAD);
        return l;
    }

    private static String footText(ReportChart d) {
        StringBuilder b = new StringBuilder("No time recorded for ");
        boolean first = true;
        for (ReportChart.Reply r : d.replies) {
            if (r.ms >= 0) continue;
            if (!first) b.append(", ");
            b.append("reply ").append(r.number);
            first = false;
        }
        return b.append(".").toString();
    }

    private static void drawBars(Canvas c, ReportChart d, float x, float y, float w, Style st) {
        Bars l = barsLayout(d, w, st);
        float pad = st.dp(PAD);
        float left = x + pad;
        float avail = inner(w, st);
        text(c, "How long the bot took to answer", left, y + pad + st.dp(12), TITLE_SP, true, st.ink, st);
        float top = y + pad + l.titleH + st.dp(8);
        float base = top + l.plotH;
        long scale = ReportChart.timeScale(d.slowestMs());

        // the 20 second line: the one place a slow reply is called out
        float fy = base - l.plotH * ReportChart.slowLineFraction(scale);
        Paint dash = st.stroke(st.dp(0.9f), st.hair);
        dash.setPathEffect(new DashPathEffect(new float[]{st.dp(3), st.dp(3)}, 0));
        c.drawLine(left, fy, left + avail, fy, dash);

        float bw = Math.min(st.dp(16), l.colW * 0.56f);
        if (bw < st.dp(4)) bw = st.dp(4);
        for (int i = 0; i < d.count(); i++) {
            ReportChart.Reply r = d.replies.get(i);
            float cx = left + i * l.colW + l.colW / 2;
            float bx = cx - bw / 2;
            if (r.ms >= 0) {
                float h = Math.max(st.dp(2), l.plotH * ReportChart.barFraction(r.ms, scale));
                int colour = r.ms >= ReportChart.SLOW_MS ? st.warn : st.bar;
                c.drawRoundRect(new RectF(bx, base - h, bx + bw, base), st.dp(3), st.dp(3), st.fill(colour));
            } else {
                c.drawRoundRect(new RectF(bx, base - st.dp(3), bx + bw, base), st.dp(1.5f), st.dp(1.5f),
                        st.fill(st.hair));
            }
            if (i % l.every == 0) {
                String num = String.valueOf(r.number);
                text(c, num, cx - textWidth(num, LABEL_SP, false, st) / 2, base + st.dp(11), LABEL_SP, false,
                        st.muted, st);
            }
            if (r.ms < 0 && l.axisH > st.dp(20)) {
                String no = "no time";
                text(c, no, cx - textWidth(no, SMALL_SP, false, st) / 2, base + st.dp(22), SMALL_SP, false,
                        st.muted, st);
            }
        }

        // the labels go on top of the bars, each on its own white patch: a bar never covers a word
        String line = "20s";
        float lw = textWidth(line, SMALL_SP, false, st);
        chip(c, line, Math.max(left, left + avail - lw), fy - st.dp(4), SMALL_SP, false, st.muted, st);

        // the slowest reply, named once, when it is slow enough to be worth naming
        int slowNo = d.slowestNumber();
        if (slowNo > 0 && d.slowestMs() >= ReportChart.SLOW_MS) {
            for (int i = 0; i < d.count(); i++) {
                ReportChart.Reply r = d.replies.get(i);
                if (r.number != slowNo || r.ms < 0) continue;
                float cx = left + i * l.colW + l.colW / 2;
                String t = ReportChart.timeText(r.ms);
                float tw = textWidth(t, LABEL_SP, true, st);
                float tx = cx - tw / 2;
                if (tx < left) tx = left;
                if (tx + tw > left + avail) tx = left + avail - tw;
                float barTop = base - l.plotH * ReportChart.barFraction(r.ms, scale);
                float ty = Math.min(barTop, fy) - st.dp(6);
                if (ty < top + st.dp(9)) ty = top + st.dp(9);
                // keep clear of the "20s" label at the right end of the line
                float room = avail - textWidth("20s", SMALL_SP, false, st) - st.dp(8) - tw;
                if (tx > left + room) tx = left + room;
                if (tx < left) tx = left;
                chip(c, t, tx, ty, LABEL_SP, true, st.warn, st);
                break;
            }
        }

        float fy2 = base + st.dp(13) + st.dp(3);
        for (String fl : l.foot) {
            text(c, fl, left, fy2 + st.dp(8), SMALL_SP, false, st.muted, st);
            fy2 += st.dp(13);
        }
    }

    // ---------- the ring: only for reports saved by v8.8 ----------
    // v8.9 stopped writing it, by the user's decision. It stays here so a report already saved on the
    // phone still opens showing what it showed when it was written, instead of an empty card.

    private static final class Donut {
        float titleH;
        float side;
        float body;
        float captionH;
        float capX;
        float capW;
        float height;
        boolean below;
        List<String> lines;
    }

    private static Donut donutLayout(ReportChart d, float w, Style st) {
        Donut l = new Donut();
        float avail = inner(w, st);
        l.titleH = st.dp(18);
        l.side = Math.min(st.dp(76), avail * 0.45f);
        float beside = avail - l.side - st.dp(14);
        l.lines = new ArrayList<String>();
        if (beside < st.dp(110)) {
            l.below = true;
            l.capX = 0;
            l.capW = avail;
        } else {
            l.capX = l.side + st.dp(14);
            l.capW = beside;
        }
        for (String s : donutSentences(d)) l.lines.addAll(wrap(s, l.capW, 10, false, st));
        l.captionH = l.lines.size() * st.dp(14);
        l.body = l.below ? l.side + st.dp(8) + l.captionH : Math.max(l.side, l.captionH);
        l.height = st.dp(PAD) + l.titleH + st.dp(8) + l.body + st.dp(PAD);
        return l;
    }

    /** One or two plain sentences: what the ring adds up to, in words. */
    private static List<String> donutSentences(ReportChart d) {
        List<String> out = new ArrayList<String>();
        int total = d.count();
        int rep = d.countOf(ReportChart.REPEATED);
        int none = d.countOf(ReportChart.NO_ANSWER);
        if (d.knownOutcomes() == 0) {
            out.add("What each reply did was not recorded for this run.");
            return out;
        }
        if (rep == 0 && none == 0) {
            out.add("All " + total + " replies added something new.");
        } else if (rep > 0) {
            out.add(rep + " of the " + total + " replies added nothing new.");
        }
        if (none > 0) out.add(none == 1 ? "1 reply got no answer." : none + " replies got no answer.");
        return out;
    }

    private static void drawDonut(Canvas c, ReportChart d, float x, float y, float w, Style st) {
        Donut l = donutLayout(d, w, st);
        float pad = st.dp(PAD);
        float left = x + pad;
        text(c, "How the replies went", left, y + pad + st.dp(12), TITLE_SP, true, st.ink, st);
        float top = y + pad + l.titleH + st.dp(8);
        float cx = left + l.side / 2;
        float cy = top + (l.below ? l.side / 2 : l.body / 2);
        float r = l.side / 2;
        RectF box = new RectF(cx - r + st.dp(1), cy - r + st.dp(1), cx + r - st.dp(1), cy + r - st.dp(1));

        int total = d.knownOutcomes();
        if (total <= 0) {
            c.drawArc(box, 0, 360, false, st.stroke(r * 0.40f, st.hair));
        } else {
            Paint ring = st.stroke(r * 0.40f, st.good);
            float start = -90;
            int[] order = new int[]{ReportChart.SAID_NEW, ReportChart.REPEATED, ReportChart.NO_ANSWER,
                    ReportChart.UNKNOWN};
            for (int k : order) {
                int n = d.countOf(k);
                if (n == 0) continue;
                float sweep = ReportChart.sweep(n, total);
                ring.setColor(colourOf(k, st));
                c.drawArc(box, start, sweep, false, ring);
                start += sweep;
            }
        }
        String num = String.valueOf(d.count());
        float numSp = Math.min(16f, Math.max(12f, r * 0.45f / st.s));
        float numBase = cy + numSp * st.s * 0.34f - st.dp(3);
        text(c, num, cx - textWidth(num, numSp, true, st) / 2, numBase, numSp, true, st.ink, st);
        String word = d.count() == 1 ? "reply" : "replies";
        text(c, word, cx - textWidth(word, SMALL_SP, false, st) / 2, numBase + st.dp(11), SMALL_SP, false,
                st.muted, st);

        float ty = l.below ? top + l.side + st.dp(8) + st.dp(10) : cy - l.captionH / 2 + st.dp(10);
        for (String s : l.lines) {
            text(c, s, left + l.capX, ty, 10, false, st.ink, st);
            ty += st.dp(14);
        }
    }

    // ---------- marks and text ----------

    /**
     * The three marks, drawn as shapes rather than typed: a tick, a circular arrow and a dash. A font
     * may not carry the glyph, and a missing glyph in the middle of a chart is a hole.
     */
    private static void mark(Canvas c, int outcome, float cx, float cy, float size, int colour, Style st) {
        Paint p = st.stroke(Math.max(1f, size * 0.16f), colour);
        p.setStrokeCap(Paint.Cap.ROUND);
        if (outcome == ReportChart.SAID_NEW) {
            Path path = new Path();
            path.moveTo(cx - size * 0.42f, cy + size * 0.02f);
            path.lineTo(cx - size * 0.10f, cy + size * 0.34f);
            path.lineTo(cx + size * 0.44f, cy - size * 0.34f);
            c.drawPath(path, p);
        } else if (outcome == ReportChart.REPEATED) {
            float r = size * 0.44f;
            c.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -60, 290, false, p);
            // the head sits at the open end of the circle and points the way the arrow travels
            double a = Math.toRadians(230);
            float hx = cx + (float) (r * Math.cos(a));
            float hy = cy + (float) (r * Math.sin(a));
            float dx = (float) -Math.sin(a);
            float dy = (float) Math.cos(a);
            float nx = -dy;
            float ny = dx;
            float head = size * 0.46f;
            Path tri = new Path();
            tri.moveTo(hx + dx * head, hy + dy * head);
            tri.lineTo(hx + nx * head * 0.72f, hy + ny * head * 0.72f);
            tri.lineTo(hx - nx * head * 0.72f, hy - ny * head * 0.72f);
            tri.close();
            c.drawPath(tri, st.fill(colour));
        } else {
            c.drawLine(cx - size * 0.36f, cy, cx + size * 0.36f, cy, p);
        }
    }

    /** Text on its own patch of card, so nothing drawn before it shows through the letters. */
    private static void chip(Canvas c, String s, float x, float baseline, float sizeSp, boolean boldFace,
                             int colour, Style st) {
        float w = textWidth(s, sizeSp, boldFace, st);
        float h = sizeSp * st.s;
        RectF box = new RectF(x - st.dp(3), baseline - h * 0.98f, x + w + st.dp(3), baseline + h * 0.30f);
        c.drawRoundRect(box, st.dp(3), st.dp(3), st.fill(st.white));
        text(c, s, x, baseline, sizeSp, boldFace, colour, st);
    }

    private static void text(Canvas c, String s, float x, float baseline, float sizeSp, boolean boldFace,
                             int colour, Style st) {
        if (s == null || s.length() == 0) return;
        c.drawText(s, x, baseline, st.text(sizeSp, boldFace, colour));
    }

    private static float textWidth(String s, float sizeSp, boolean boldFace, Style st) {
        if (s == null || s.length() == 0) return 0;
        return st.text(sizeSp, boldFace, 0xFF000000).measureText(s);
    }

    /** Splits text into lines that fit the width: a label never runs off the edge. */
    private static List<String> wrap(String s, float maxW, float sizeSp, boolean boldFace, Style st) {
        List<String> out = new ArrayList<String>();
        if (s == null || s.trim().length() == 0) return out;
        String[] words = s.trim().split("\\s+");
        StringBuilder line = new StringBuilder();
        for (String w : words) {
            String test = line.length() == 0 ? w : line + " " + w;
            if (line.length() > 0 && textWidth(test, sizeSp, boldFace, st) > maxW) {
                out.add(line.toString());
                line = new StringBuilder(w);
            } else {
                line = new StringBuilder(test);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }
}
