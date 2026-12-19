package com.mira.tester.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;

import com.mira.tester.core.Brand;
import com.mira.tester.core.ReportChart;
import com.mira.tester.core.ReportDoc;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The report as a PDF: the same sections, the same headings, the same bold lead-ins, on white paper
 * with the mark at the foot of every page.
 *
 * A PDF is also the answer to a text share that arrives cut in half: a file is handed over whole, so
 * the report can be forwarded without any message-length limit touching it. Every block of the
 * markdown is drawn here; nothing is trimmed to fit a page, pages are added instead.
 */
public final class ReportPdf {

    private static final int PAGE_W = 595;      // A4, in points
    private static final int PAGE_H = 842;
    private static final float LEFT = 52;
    private static final float RIGHT = 52;
    /** The first line of the page body: below the printed band at the top of every page. */
    private static final float TOP = 96;
    private static final float BOTTOM = 74;

    private static final int INK = 0xFF16171D;
    private static final int BODY = 0xFF2E3038;
    private static final int MUTED = 0xFF60616A;
    private static final int ACCENT = 0xFF2A3AA5;
    private static final int HAIR = 0xFFE3E2DE;
    private static final int WHITE = 0xFFFFFFFF;

    private static Typeface SANS = Typeface.SANS_SERIF;
    private static Typeface SEMI = Typeface.DEFAULT_BOLD;
    private static Typeface SCRIPT = Typeface.create(Typeface.SERIF, Typeface.ITALIC);

    /** Takes the app's own faces, so the paper and the screen look like the same product. */
    public static void useFonts(Context c) {
        if (c == null) return;
        SANS = UiKit.regular(c);
        SEMI = UiKit.semibold(c);
        SCRIPT = UiKit.script(c);
        CHART_STYLE = null;
    }

    private ReportPdf() {
    }

    private static final class Word {
        final String text;
        final boolean bold;
        final float size;

        Word(String text, boolean bold, float size) {
            this.text = text;
            this.bold = bold;
            this.size = size;
        }
    }

    /** The chart style for paper: one point per unit, so the same drawing code serves the screen. */
    private static ChartDraw.Style CHART_STYLE;

    private static ChartDraw.Style chartStyle() {
        if (CHART_STYLE == null || CHART_STYLE.regular != SANS || CHART_STYLE.bold != SEMI) {
            CHART_STYLE = ChartDraw.Style.points(SANS, SEMI);
        }
        return CHART_STYLE;
    }

    private static final class Line {
        final List<Word> words = new ArrayList<Word>();
        float indent;
        float height;
        float spaceBefore;
        boolean bullet;
        boolean rule;
        int color = BODY;
        /** Set on a line that holds a chart: the kind, and the numbers behind it. */
        String chart;
        ReportChart chartData;
    }

    private static final Map<String, Paint> PAINTS = new HashMap<String, Paint>();

    private static Paint paintFor(float size, boolean bold) {
        String key = size + "|" + bold;
        Paint p = PAINTS.get(key);
        if (p == null) {
            p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(bold ? SEMI : SANS);
            p.setTextSize(size);
            PAINTS.put(key, p);
        }
        return p;
    }

    /** The finished PDF, whole, in memory. */
    public static byte[] build(String markdown, String ref) throws Exception {
        List<Line> lines = layout(markdown, ref);
        List<List<Line>> pages = paginate(lines);
        int score = scoreOf(markdown);
        PdfDocument doc = new PdfDocument();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < pages.size(); i++) {
            PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, i + 1).create();
            PdfDocument.Page page = doc.startPage(info);
            draw(page.getCanvas(), pages.get(i), i + 1, pages.size(), score, ref);
            doc.finishPage(page);
        }
        doc.writeTo(out);
        doc.close();
        return out.toByteArray();
    }

    /** Writes the PDF into the app's cache and returns the file, ready to be handed to a share sheet. */
    public static File write(Context c, String markdown, String ref, String fileName) throws Exception {
        useFonts(c);
        File dir = new File(c.getCacheDir(), "share");
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, fileName);
        FileOutputStream os = new FileOutputStream(f);
        os.write(build(markdown, ref));
        os.close();
        return f;
    }

    private static float contentWidth() {
        return PAGE_W - LEFT - RIGHT;
    }

    private static List<Line> layout(String markdown, String ref) {
        List<Line> out = new ArrayList<Line>();
        List<ReportDoc.Block> blocks = ReportDoc.parse(markdown);
        boolean refPending = ref != null && ref.trim().length() > 0;
        for (ReportDoc.Block b : blocks) {
            if (b.kind == ReportDoc.RULE) {
                Line l = new Line();
                l.rule = true;
                l.height = 16;
                l.spaceBefore = 8;
                out.add(l);
                continue;
            }
            String forced = null;
            if (b.kind == ReportDoc.CHART) {
                String kind = ReportChart.kindOf(b.text());
                ReportChart data = ReportChart.decode(b.text());
                float h = (data == null || kind.length() == 0) ? 0
                        : ChartDraw.height(kind, data, contentWidth(), chartStyle());
                if (h > 0) {
                    float room = PAGE_H - TOP - BOTTOM - 24;
                    Line l = new Line();
                    l.chart = kind;
                    l.chartData = data;
                    l.height = Math.min(h, room) + 20;
                    l.spaceBefore = 12;
                    out.add(l);
                    continue;
                }
                // a chart that cannot be drawn still says what it showed
                forced = data == null ? "This chart could not be read." : data.plainLines(kind);
            }
            float size;
            float leading;
            float before;
            float indent = 0;
            int color;
            boolean bold = false;
            switch (b.kind) {
                case ReportDoc.TITLE:
                    size = 21;
                    leading = 27;
                    before = 2;
                    color = INK;
                    bold = true;
                    break;
                case ReportDoc.HEADING:
                    size = 11.5f;
                    leading = 16;
                    before = 17;
                    color = ACCENT;
                    bold = true;
                    break;
                case ReportDoc.SUBHEADING:
                    size = 12;
                    leading = 17;
                    before = 11;
                    color = INK;
                    bold = true;
                    break;
                case ReportDoc.BULLET:
                    size = 10.5f;
                    leading = 15.5f;
                    before = 4;
                    color = BODY;
                    indent = 14;
                    break;
                default:
                    size = 10.5f;
                    leading = 15.5f;
                    before = 6;
                    color = BODY;
                    break;
            }
            List<Word> words = new ArrayList<Word>();
            if (forced != null) {
                for (String w : forced.split("\\s+")) {
                    if (w.length() > 0) words.add(new Word(w, false, size));
                }
            } else {
                for (ReportDoc.Run r : b.runs) {
                    String[] parts = r.text.trim().split("\\s+");
                    for (String w : parts) {
                        if (w.length() > 0) words.add(new Word(w, r.bold, size));
                    }
                }
            }
            if (!words.isEmpty()) {
                boolean bullet = b.kind == ReportDoc.BULLET;
                Line cur = newLine(indent, leading, before, bullet, color);
                float x = 0;
                float avail = contentWidth() - indent;
                for (Word w : words) {
                    float ww = paintFor(w.size, w.bold).measureText(w.text);
                    float space = paintFor(w.size, w.bold).measureText(" ");
                    if (x > 0 && x + space + ww > avail) {
                        out.add(cur);
                        cur = newLine(indent, leading, 0, false, color);
                        x = 0;
                    }
                    if (x > 0) x += space;
                    cur.words.add(w);
                    x += ww;
                }
                out.add(cur);
            }
            if (refPending && b.kind == ReportDoc.TITLE) {
                Line l = newLine(0, 15, 3, false, MUTED);
                for (String w : ("Run " + ref.trim()).split("\\s+")) {
                    if (w.length() > 0) l.words.add(new Word(w, false, 9.5f));
                }
                out.add(l);
                refPending = false;
            }
        }
        if (out.isEmpty()) {
            Line l = newLine(0, 16, 0, false, BODY);
            l.words.add(new Word("The report is empty.", false, 10.5f));
            out.add(l);
        }
        return out;
    }

    private static Line newLine(float indent, float height, float spaceBefore, boolean bullet, int color) {
        Line l = new Line();
        l.indent = indent;
        l.height = height;
        l.spaceBefore = spaceBefore;
        l.bullet = bullet;
        l.color = color;
        return l;
    }

    private static List<List<Line>> paginate(List<Line> lines) {
        List<List<Line>> pages = new ArrayList<List<Line>>();
        List<Line> cur = new ArrayList<Line>();
        float y = TOP;
        for (Line l : lines) {
            float need = (cur.isEmpty() ? 0 : l.spaceBefore) + l.height;
            if (!cur.isEmpty() && y + need > PAGE_H - BOTTOM) {
                pages.add(cur);
                cur = new ArrayList<Line>();
                y = TOP;
                need = l.height;
            }
            cur.add(l);
            y += need;
        }
        if (!cur.isEmpty()) pages.add(cur);
        if (pages.isEmpty()) pages.add(new ArrayList<Line>());
        return pages;
    }

    /** The score, when the report carries one, so the paper shows it the way the screen does. */
    static int scoreOf(String md) {
        if (md == null) return -1;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)(?:score|quality)[^0-9\\n]{0,24}(\\d{1,2})\\s*/\\s*10").matcher(md);
        if (m.find()) {
            try {
                int v = Integer.parseInt(m.group(1));
                return v >= 0 && v <= 10 ? v : -1;
            } catch (Exception ignored) {
                return -1;
            }
        }
        return -1;
    }

    private static void draw(Canvas c, List<Line> lines, int pageNo, int pages, int score, String ref) {
        c.drawColor(WHITE);
        Paint hair = paintFor(1, false);
        hair.setColor(HAIR);
        hair.setStrokeWidth(0.7f);

        // the printed band: the mark, the name, and the score tag on the right
        float bandY = 46;
        Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        disc.setColor(ACCENT);
        c.drawCircle(LEFT + 9, bandY - 4, 9, disc);
        Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
        glyph.setColor(WHITE);
        glyph.setStyle(Paint.Style.STROKE);
        glyph.setStrokeWidth(0.9f);
        RectF bubble = new RectF(LEFT + 3.4f, bandY - 9.4f, LEFT + 12.4f, bandY - 2.6f);
        c.drawRoundRect(bubble, 1.4f, 1.4f, glyph);
        c.drawCircle(LEFT + 7.2f, bandY - 6.4f, 1.7f, glyph);
        c.drawLine(LEFT + 8.6f, bandY - 5f, LEFT + 10.6f, bandY - 3f, glyph);

        Paint name = new Paint(Paint.ANTI_ALIAS_FLAG);
        name.setTypeface(SCRIPT);
        name.setTextSize(17);
        name.setColor(ACCENT);
        c.drawText(Brand.MARK, LEFT + 24, bandY + 1, name);

        Paint meta = paintFor(7.5f, true);
        meta.setColor(MUTED);
        meta.setLetterSpacing(0.08f);
        String metaText = "CHATBOT QA REPORT";
        float metaW = meta.measureText(metaText);
        float tagW = score >= 0 ? 34 : 0;
        c.drawText(metaText, PAGE_W - RIGHT - metaW - (score >= 0 ? tagW + 10 : 0), bandY, meta);
        meta.setLetterSpacing(0);

        if (score >= 0) {
            Paint tagBg = new Paint(Paint.ANTI_ALIAS_FLAG);
            tagBg.setColor(ACCENT);
            RectF tag = new RectF(PAGE_W - RIGHT - tagW, bandY - 12, PAGE_W - RIGHT, bandY + 4);
            c.drawRoundRect(tag, 5, 5, tagBg);
            Paint num = new Paint(Paint.ANTI_ALIAS_FLAG);
            num.setTypeface(SCRIPT);
            num.setTextSize(15);
            num.setColor(WHITE);
            c.drawText(String.valueOf(score), tag.left + 6, bandY + 1, num);
            Paint of = paintFor(7, true);
            of.setColor(WHITE);
            c.drawText("/10", tag.left + 18, bandY, of);
        }
        c.drawLine(LEFT, TOP - 26, PAGE_W - RIGHT, TOP - 26, hair);

        float y = TOP;
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            if (i > 0) y += l.spaceBefore;
            if (l.rule) {
                c.drawLine(LEFT, y + 6, PAGE_W - RIGHT, y + 6, hair);
                y += l.height;
                continue;
            }
            if (l.chart != null) {
                float h = l.height - 20;
                try {
                    ChartDraw.card(c, LEFT, y + 4, contentWidth(), h, chartStyle());
                    ChartDraw.draw(c, l.chart, l.chartData, LEFT, y + 4, contentWidth(), chartStyle());
                } catch (Throwable t) {
                    // the words still go on the page
                    Paint p = paintFor(10.5f, false);
                    p.setColor(BODY);
                    c.drawText(l.chartData == null ? "This chart could not be drawn."
                            : l.chartData.plainLines(l.chart), LEFT, y + 18, p);
                }
                y += l.height;
                continue;
            }
            float base = y + l.height * 0.72f;
            float x = LEFT + l.indent;
            if (l.bullet) {
                Paint dot = paintFor(10.5f, false);
                dot.setColor(ACCENT);
                c.drawText("\u2022", LEFT + 3, base, dot);
            }
            for (Word w : l.words) {
                Paint p = paintFor(w.size, w.bold);
                p.setColor(l.color);
                c.drawText(w.text, x, base, p);
                x += p.measureText(w.text) + p.measureText(" ");
            }
            y += l.height;
        }

        // foot: the mark in the hand-written face on the left, the page count on the right
        float footY = PAGE_H - 42;
        c.drawLine(LEFT, footY - 12, PAGE_W - RIGHT, footY - 12, hair);
        Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
        mark.setTypeface(SCRIPT);
        mark.setTextSize(11);
        mark.setColor(ACCENT);
        c.drawText(Brand.MARK, LEFT, footY, mark);
        Paint pn = paintFor(8.5f, false);
        pn.setColor(MUTED);
        String right = pageNo + " / " + pages;
        c.drawText(right, PAGE_W - RIGHT - pn.measureText(right), footY, pn);
    }
}
