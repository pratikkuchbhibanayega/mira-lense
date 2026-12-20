package com.mira.tester.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import com.mira.tester.core.ReportChart;
import com.mira.tester.core.ReportDoc;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shows a QA report (or a "what Mira can read" check) with the score, share, save and copy. */
public class ReportActivity extends Activity {

    /** The PDF the user asked to save, held while the system file picker is open. */
    private byte[] pendingPdf;
    private static final int REQ_SAVE_PDF = 71;
    /** Above this many characters a text copy is cut on the way out; the PDF has no such limit. */
    static final int COPY_LIMIT = ReportDoc.COPY_LIMIT;

    private String body = "";
    private String fileName = "mira-report.md";
    private boolean readCheck = false;
    private boolean fromList = false;

    public static void showText(Context c, String title, String text) {
        c.startActivity(new Intent(c, ReportActivity.class)
                .putExtra("title", title)
                .putExtra("text", text)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = getIntent();
        String title = "QA report";
        if (i.hasExtra("text")) {
            readCheck = true;
            title = i.getStringExtra("title");
            body = i.getStringExtra("text");
        } else if (i.hasExtra("name")) {
            fileName = i.getStringExtra("name");
            fromList = true;
            body = Store.readReport(this, fileName);
        } else {
            body = MiraRun.I.report();
            if (MiraRun.I.reportName() != null && MiraRun.I.reportName().length() > 0) {
                fileName = MiraRun.I.reportName();
            }
        }
        if (body == null || body.trim().length() == 0) body = "Nothing here yet. Run a test first.";

        LinearLayout root = UiKit.column(this);
        root.setBackground(UiKit.sky(this));
        int p = UiKit.dp(this, UiKit.S5);
        root.setPadding(p, UiKit.dp(this, UiKit.S4), p, UiKit.dp(this, UiKit.S3));

        // app bar
        LinearLayout bar = UiKit.row(this);
        Button back = UiKit.small(this, "‹  Back", UiKit.OUTLINE);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back);
        bar.addView(UiKit.spacer(this));
        if (fromList) {
            Button del = UiKit.small(this, "Delete", UiKit.DANGER_STYLE);
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    confirmDelete();
                }
            });
            bar.addView(del);
        }
        root.addView(bar);

        // header: the mark, the report name, and the score as the one blue tag
        int quality = scoreOf(body, "Score");
        if (quality < 0) quality = scoreOf(body, "Quality");
        LinearLayout head = UiKit.row(this);
        head.setPadding(0, UiKit.dp(this, UiKit.S4), 0, 0);
        head.addView(UiKit.badge(this, 34));
        LinearLayout headCol = UiKit.column(this);
        headCol.setPadding(UiKit.dp(this, UiKit.S3 - 1), 0, 0, 0);
        headCol.addView(UiKit.text(this, readCheck ? title : "QA report", 14.5f, UiKit.TEXT, true));
        headCol.addView(UiKit.text(this, readCheck
                ? "The text Mira could read on that screen."
                : fileName.replace("mira-report-", "Run ").replace(".md", ""),
                11.5f, UiKit.TEXT3, false));
        head.addView(headCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (!readCheck && quality >= 0) head.addView(scoreTag(quality));
        root.addView(head);

        ScrollView sv = new ScrollView(this);
        LinearLayout doc = UiKit.column(this);
        doc.setPadding(0, UiKit.dp(this, UiKit.S4), 0, UiKit.dp(this, UiKit.S2));
        fillDoc(doc);
        sv.addView(doc);
        root.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        boolean tight = narrow();
        LinearLayout actions = tight ? UiKit.column(this) : UiKit.row(this);
        actions.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
        Button share = UiKit.button(this, "Share", UiKit.PRIMARY);
        share.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (readCheck) shareText();
                else sharePdf();
            }
        });
        Button save = UiKit.button(this, readCheck ? "Save .md" : "Save PDF", UiKit.TONAL);
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (readCheck) {
                    String path = Store.exportToDownloads(ReportActivity.this, fileName, body);
                    Toast.makeText(ReportActivity.this, path == null ? "Could not save" : "Saved to " + path,
                            Toast.LENGTH_LONG).show();
                } else {
                    savePdf();
                }
            }
        });


        // The pictures from the run: the failing screen first, then the screens it passed through. A gallery,
        // not pictures inside the report, so the report stays a document and the evidence stays checkable.
        final boolean hasShots = !readCheck && Shots.forReport(this, fileName).size() > 0;
        Button screens = null;
        if (hasShots) {
            screens = UiKit.button(this, "Screens (" + Shots.forReport(this, fileName).size() + ")",
                    UiKit.TONAL);
            screens.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    ShotsActivity.open(ReportActivity.this, fileName);
                }
            });
        }

        Button copy = UiKit.button(this, "Copy", UiKit.OUTLINE);
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                copyText();
            }
        });
        if (tight) {
            // one control per row: at a large font three labels do not fit side by side
            actions.addView(share, match());
            if (!readCheck) actions.addView(save, UiKit.full(this, UiKit.S2));
            if (screens != null) actions.addView(screens, UiKit.full(this, UiKit.S2));
            actions.addView(copy, UiKit.full(this, UiKit.S2));
        } else {
            actions.addView(share, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (!readCheck) {
                LinearLayout.LayoutParams sm = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                sm.leftMargin = UiKit.dp(this, UiKit.S2);
                actions.addView(save, sm);
            }
            LinearLayout.LayoutParams cm2 = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            cm2.leftMargin = UiKit.dp(this, UiKit.S2);
            if (screens != null) {
                LinearLayout.LayoutParams shm = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                shm.leftMargin = UiKit.dp(this, UiKit.S2);
                actions.addView(screens, shm);
            }
            actions.addView(copy, cm2);
        }
        root.addView(actions);

        TextView foot = UiKit.appMark(this);
        foot.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
        root.addView(foot);

        setContentView(root);
    }

    /** True on a small phone or at a large font scale, where side-by-side controls stop fitting. */
    private boolean narrow() {
        float fontScale = getResources().getConfiguration().fontScale;
        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        return fontScale >= 1.2f || widthDp < 340;
    }

    /**
     * The report as it reads on a phone: the text in cards, each chart in its own card between them,
     * in the order the report puts them. A chart that cannot be read becomes its plain line, so the
     * report still reads.
     */
    private void fillDoc(LinearLayout doc) {
        List<String> segs = split(body);
        boolean first = true;
        for (String seg : segs) {
            String trimmed = seg.trim();
            if (trimmed.length() == 0) continue;
            View card;
            if (ReportChart.isMarker(trimmed)) {
                ChartView chart = ChartView.make(this, trimmed);
                LinearLayout box = UiKit.card(this);
                if (chart != null) {
                    // fill the card's width: the chart lays itself out from the width it is given
                    box.addView(chart, new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                } else {
                    box.addView(textView(plainLine(trimmed)));
                }
                card = box;
            } else {
                LinearLayout box = UiKit.card(this);
                box.addView(textView(seg));
                card = box;
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (!first) lp.topMargin = UiKit.dp(this, UiKit.S3);
            doc.addView(card, lp);
            first = false;
        }
        if (first) {
            LinearLayout box = UiKit.card(this);
            box.addView(textView(body));
            doc.addView(box);
        }
    }

    private TextView textView(String md) {
        TextView tv = new TextView(this);
        tv.setTextSize(14);
        tv.setTextColor(UiKit.TEXT);
        tv.setLineSpacing(UiKit.dp(this, 4), 1.06f);
        tv.setText(render(md));
        tv.setTextIsSelectable(true);
        return tv;
    }

    /** A chart line that cannot be drawn still says what it showed. */
    static String plainLine(String marker) {
        ReportChart d = ReportChart.decode(marker);
        return d == null ? "This chart could not be read." : d.plainLines(ReportChart.kindOf(marker));
    }

    /** The report split at its chart markers: text, marker, text, marker, text. */
    static List<String> split(String md) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        String[] lines = md == null ? new String[0] : md.split("\n", -1);
        for (String line : lines) {
            if (ReportChart.isMarker(line)) {
                if (cur.length() > 0) {
                    out.add(cur.toString());
                    cur.setLength(0);
                }
                out.add(line.trim());
            } else {
                cur.append(line).append('\n');
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static LinearLayout.LayoutParams match() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    /** The score as the one blue tag: a hand-written number, out of ten. */
    private LinearLayout scoreTag(int value) {
        LinearLayout tag = UiKit.row(this);
        tag.setBackground(UiKit.round(this, UiKit.BRAND, 9));
        int ph = UiKit.dp(this, UiKit.S2 + 2), pv = UiKit.dp(this, UiKit.S1 + 1);
        tag.setPadding(ph, pv, ph, pv);
        TextView num = UiKit.text(this, String.valueOf(value), 22, UiKit.INK, false);
        num.setTypeface(UiKit.script(this));
        num.setIncludeFontPadding(false);
        tag.addView(num);
        TextView outOf = UiKit.text(this, "/10", 10.5f, UiKit.INK, true);
        outOf.setAlpha(0.85f);
        outOf.setPadding(UiKit.dp(this, 1), UiKit.dp(this, 6), 0, 0);
        tag.addView(outOf);
        return tag;
    }

    /** A score tile: the number, the name, and where the number came from. */
    private LinearLayout scoreTile(String label, int value, int tone, String source) {
        LinearLayout tile = UiKit.column(this);
        tile.setBackground(UiKit.roundStroke(this, UiKit.tint(tone, 0.10f), 16, UiKit.tint(tone, 0.35f)));
        int p = UiKit.dp(this, UiKit.S3);
        tile.setPadding(p, p, p, p);
        tile.addView(UiKit.text(this, label.toUpperCase(java.util.Locale.US), 10, tone, true));
        LinearLayout num = UiKit.row(this);
        num.setGravity(Gravity.BOTTOM);
        num.setPadding(0, UiKit.dp(this, UiKit.S1), 0, 0);
        num.addView(UiKit.text(this, String.valueOf(value), 26, UiKit.TEXT, true));
        TextView outOf = UiKit.text(this, "/10", 13, UiKit.TEXT3, true);
        outOf.setPadding(UiKit.dp(this, 2), 0, 0, UiKit.dp(this, 4));
        num.addView(outOf);
        tile.addView(num);
        tile.addView(UiKit.text(this, source, 10.5f, UiKit.TEXT3, false));
        return tile;
    }

    /** Reads "<name> 8/10" out of the report header. */
    static int scoreOf(String md, String name) {
        if (md == null) return -1;
        Matcher m = Pattern.compile("(?i)" + name + "[^0-9\\n]{0,24}(\\d{1,2})\\s*/\\s*10").matcher(md);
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

    // ---------- export ----------

    /** Where this report's pictures are: the folder named after the report, so the paper can draw them. */
    /** A file size in the words a person uses: 240 KB, 3.4 MB. */
    static String mb(long bytes) {
        if (bytes < 1024 * 1024) return Math.max(1, Math.round(bytes / 1024f)) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024f * 1024f));
    }

    private File shotsDir() {
        return com.mira.tester.app.Shots.dirFor(this, fileName);
    }

    /** The report as a file, handed to the share sheet whole: a PDF has no message-length limit. */
    private void sharePdf() {
        try {
            ReportPdf.useFonts(this);
            File f = ReportPdf.write(this, body, runRef(), pdfFileName(), shotsDir());
            Uri u = ShareProvider.uriFor(f);
            Intent s = new Intent(Intent.ACTION_SEND);
            s.setType("application/pdf");
            s.putExtra(Intent.EXTRA_STREAM, u);
            s.putExtra(Intent.EXTRA_SUBJECT, "Mira QA report");
            s.setClipData(ClipData.newUri(getContentResolver(), "Mira QA report", u));
            s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            com.mira.tester.core.Log.add("report: the pdf is " + mb(f.length()) + " with "
                    + ReportPdf.lastPictures + (ReportPdf.lastPictures == 1 ? " picture" : " pictures"));
            startActivity(Intent.createChooser(s, "Share report as PDF"));
        } catch (Exception e) {
            Toast.makeText(this, "Could not build the PDF: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** The same PDF, written wherever the user points the system file picker. */
    private void savePdf() {
        try {
            ReportPdf.useFonts(this);
            ReportPdf.useFonts(this);
            pendingPdf = ReportPdf.build(body, runRef(), shotsDir());
        } catch (Exception e) {
            Toast.makeText(this, "Could not build the PDF: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/pdf");
        i.putExtra(Intent.EXTRA_TITLE, pdfFileName());
        startActivityForResult(i, REQ_SAVE_PDF);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SAVE_PDF) return;
        if (res != RESULT_OK || data == null || data.getData() == null || pendingPdf == null) {
            pendingPdf = null;
            return;
        }
        try {
            OutputStream os = getContentResolver().openOutputStream(data.getData());
            os.write(pendingPdf);
            os.flush();
            os.close();
            com.mira.tester.core.Log.add("report: the pdf is " + mb(pendingPdf.length) + " with "
                    + ReportPdf.lastPictures + (ReportPdf.lastPictures == 1 ? " picture" : " pictures"));
            Toast.makeText(this, "Saved " + pdfFileName() + " (" + mb(pendingPdf.length) + ", "
                    + ReportPdf.lastPictures + (ReportPdf.lastPictures == 1 ? " picture" : " pictures") + ")",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not save the PDF: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
        pendingPdf = null;
    }

    /** The whole report as text, or a plain refusal when it is long enough to be cut on the way out. */
    private void copyText() {
        final int n = body.length();
        if (!ReportDoc.copyFits(n)) {
            new AlertDialog.Builder(this)
                    .setTitle("Too long to copy as text")
                    .setMessage("This report is " + n + " characters. Most apps cut text that long when it is "
                            + "pasted, so a copy would give you part of a report. Share or Save hands over the "
                            + "complete PDF instead.")
                    .setPositiveButton("Share PDF", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) {
                            sharePdf();
                        }
                    })
                    .setNegativeButton("Close", null)
                    .show();
            return;
        }
        // a text copy carries the charts as one plain line each, never the raw marker
        String copy = ReportChart.plainFromMarkdown(body);
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Mira report", copy));
        Toast.makeText(this, "Copied the complete report (" + n + " characters)", Toast.LENGTH_SHORT).show();
    }

    /** The read-check screen is a few lines: plain text is the right shape for it. */
    private void shareText() {
        Intent s = new Intent(Intent.ACTION_SEND);
        s.setType("text/plain");
        s.putExtra(Intent.EXTRA_SUBJECT, "Mira read check");
        s.putExtra(Intent.EXTRA_TEXT, body);
        startActivity(Intent.createChooser(s, "Share"));
    }

    /** mira-report-20261210-134101.md becomes mira-report-20261210-134101.pdf. */
    String pdfFileName() {
        return ReportDoc.pdfName(fileName);
    }

    /** The run id, printed under the title of the PDF so a forwarded copy still says which run it was. */
    String runRef() {
        return ReportDoc.runRef(fileName);
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("Delete this report?")
                .setMessage(fileName.replace("mira-report-", "").replace(".md", "")
                        + " will be removed from this phone. This cannot be undone.")
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Store.deleteReport(ReportActivity.this, fileName);
                        Toast.makeText(ReportActivity.this, "Report deleted", Toast.LENGTH_SHORT).show();
                        finish();
                    }
                })
                .setNegativeButton("Keep", null)
                .show();
    }

    /** Small Markdown renderer: headings, bullets, rules, tables-ish lines and **bold**. */
    static CharSequence render(String md) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = md.split("\n", -1);
        for (String raw : lines) {
            String line = raw;
            if (line.startsWith("# ")) {
                append(out, "\n" + line.substring(2), 1.6f, true, UiKit.TEXT);
                out.append("\n");
            } else if (line.startsWith("## ")) {
                append(out, "\n" + line.substring(3).toUpperCase(java.util.Locale.US), 0.92f, true, UiKit.BRAND);
                out.append("\n");
            } else if (line.startsWith("### ")) {
                append(out, "\n" + line.substring(4), 1.08f, true, UiKit.TEXT);
                out.append("\n");
            } else if (com.mira.tester.core.ShotMark.isMarker(line.trim())) {
                append(out, "\u25A3  Picture: " + com.mira.tester.core.ShotMark.nameOf(line.trim()),
                        0.9f, false, UiKit.TEXT3);
                out.append("\n");
            } else if (line.trim().equals("---")) {
                append(out, "──────────────", 0.85f, false, UiKit.HAIR);
                out.append("\n");
            } else if (line.startsWith("- ") || line.startsWith("* ")) {
                append(out, "•  " + line.substring(2), 1f, false, UiKit.TEXT2);
                out.append("\n");
            } else {
                append(out, line, 1f, false, UiKit.TEXT2);
                out.append("\n");
            }
        }
        return out;
    }

    private static void append(SpannableStringBuilder sb, String text, float size, boolean bold, int color) {
        int start = sb.length();
        sb.append(text);
        int end = sb.length();
        if (size != 1f) sb.setSpan(new RelativeSizeSpan(size), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) sb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        // inline **bold**
        int from = start;
        while (true) {
            int a = sb.toString().indexOf("**", from);
            if (a < 0 || a + 2 > end) break;
            int b = sb.toString().indexOf("**", a + 2);
            if (b < 0 || b + 2 > end) break;
            sb.delete(b, b + 2);
            sb.delete(a, a + 2);
            end -= 4;
            sb.setSpan(new StyleSpan(Typeface.BOLD), a, b - 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            from = b - 2;
        }
    }
}
