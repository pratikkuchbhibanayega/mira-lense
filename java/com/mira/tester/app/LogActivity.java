package com.mira.tester.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.mira.tester.core.Log;
import com.mira.tester.core.LogFilter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The step log: what Mira read, what it tapped, what the AI returned, and why it stopped. */
public class LogActivity extends Activity {

    private TextView body;
    private ScrollView scroller;
    private EditText search;
    private TextView count;
    private String phase = LogFilter.ALL;
    private final Map<String, Button> chips = new LinkedHashMap<String, Button>();
    private final Runnable listener = new Runnable() {
        public void run() {
            runOnUiThread(new Runnable() {
                public void run() {
                    refresh();
                }
            });
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = UiKit.column(this);
        root.setBackground(UiKit.sky(this));
        int p = UiKit.dp(this, UiKit.S5);
        root.setPadding(p, UiKit.dp(this, UiKit.S4), p, UiKit.dp(this, UiKit.S3));

        LinearLayout bar = UiKit.row(this);
        Button back = UiKit.small(this, "‹  Back", UiKit.OUTLINE);
        back.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back);
        root.addView(bar);

        LinearLayout head = UiKit.column(this);
        head.setPadding(0, UiKit.dp(this, UiKit.S4), 0, 0);
        head.addView(UiKit.title(this, "Debug log"));
        head.addView(UiKit.text(this, "Every step, newest at the bottom. Share this if something goes wrong.",
                11.5f, UiKit.TEXT3, false));
        if (Log.dropped() > 0) {
            head.addView(UiKit.text(this, "The log keeps the last " + Log.MAX_LINES
                    + " lines, so the first " + Log.dropped() + " are gone. What is below is complete.",
                    11.5f, UiKit.TEXT3, false));
        }
        root.addView(head);

        // Filter by phase, then search inside what is left. The log is one long list otherwise.
        LinearLayout filters = UiKit.row(this);
        filters.setPadding(0, UiKit.dp(this, UiKit.S3), 0, 0);
        for (final String id : LogFilter.phases()) {
            Button chip = UiKit.small(this, LogFilter.label(id), UiKit.OUTLINE);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    phase = id;
                    paintChips();
                    refresh();
                }
            });
            chips.put(id, chip);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (filters.getChildCount() > 0) lp.leftMargin = UiKit.dp(this, UiKit.S2);
            filters.addView(chip, lp);
        }
        root.addView(filters);

        search = UiKit.field(this, "", 1, false, false);
        search.setHint("Search the log");
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable e) {
                refresh();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = UiKit.dp(this, UiKit.S2);
        root.addView(search, slp);

        count = UiKit.text(this, "", 11.5f, UiKit.TEXT3, false);
        count.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
        root.addView(count);
        paintChips();

        LinearLayout card = UiKit.card(this);
        card.setPadding(UiKit.dp(this, UiKit.S3), UiKit.dp(this, UiKit.S3),
                UiKit.dp(this, UiKit.S3), UiKit.dp(this, UiKit.S3));
        scroller = new ScrollView(this);
        body = new TextView(this);
        body.setTextSize(10.5f);
        body.setTextColor(UiKit.TEXT2);
        body.setTypeface(android.graphics.Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        body.setLineSpacing(UiKit.dp(this, 2), 1f);
        scroller.addView(body);
        card.addView(scroller, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(card, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout row = UiKit.row(this);
        row.setPadding(0, UiKit.dp(this, UiKit.S3), 0, 0);
        Button share = UiKit.button(this, "Share", UiKit.PRIMARY);
        share.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                Intent s = new Intent(Intent.ACTION_SEND);
                s.setType("text/plain");
                s.putExtra(Intent.EXTRA_SUBJECT, "Mira debug log");
                s.putExtra(Intent.EXTRA_TEXT, Log.text());
                startActivity(Intent.createChooser(s, "Share log"));
            }
        });
        row.addView(share, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button save = UiKit.button(this, "Save .txt", UiKit.TONAL);
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String name = Store.saveLog(LogActivity.this, Log.text());
                String path = name == null ? null : Store.exportToDownloads(LogActivity.this, name, Log.text());
                Toast.makeText(LogActivity.this, path == null ? "Could not save" : "Saved to " + path,
                        Toast.LENGTH_LONG).show();
            }
        });
        LinearLayout.LayoutParams sm = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        sm.leftMargin = UiKit.dp(this, UiKit.S2);
        row.addView(save, sm);

        Button copy = UiKit.button(this, "Copy", UiKit.OUTLINE);
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("Mira log", Log.text()));
                Toast.makeText(LogActivity.this, "Copied", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams cm2 = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cm2.leftMargin = UiKit.dp(this, UiKit.S2);
        row.addView(copy, cm2);
        root.addView(row);

        TextView foot = UiKit.appMark(this);
        foot.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
        root.addView(foot);

        setContentView(root);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Log.addListener(listener);
        refresh();
    }

    @Override
    protected void onPause() {
        Log.removeListener(listener);
        super.onPause();
    }

    /** The chosen phase is the one drawn solid; the rest are quiet, so the row reads at a glance. */
    private void paintChips() {
        for (Map.Entry<String, Button> e : chips.entrySet()) {
            boolean on = e.getKey().equals(phase);
            e.getValue().setAlpha(on ? 1f : 0.55f);
            e.getValue().setTypeface(null, on ? android.graphics.Typeface.BOLD
                    : android.graphics.Typeface.NORMAL);
        }
    }

    private void refresh() {
        List<String> all = Log.snapshot();
        List<String> kept = LogFilter.apply(all, phase, search == null ? "" : search.getText().toString());
        StringBuilder b = new StringBuilder();
        for (String line : kept) b.append(line).append('\n');
        body.setText(b.toString());
        if (count != null) {
            count.setText(LogFilter.ALL.equals(phase) && (search == null || search.getText().length() == 0)
                    ? all.size() + " lines"
                    : "Showing " + kept.size() + " of " + all.size() + " lines \u00b7 "
                    + LogFilter.label(phase));
        }
        scroller.post(new Runnable() {
            public void run() {
                scroller.fullScroll(View.FOCUS_DOWN);
            }
        });
    }
}
