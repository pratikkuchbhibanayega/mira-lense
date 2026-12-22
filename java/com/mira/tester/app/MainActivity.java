package com.mira.tester.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.TextView;
import android.widget.Toast;

import com.mira.tester.core.RunConfig;
import com.mira.tester.core.Sections;

import java.util.List;

/** Setup: permissions, what is being tested, the persona, run limits and the AI key. */
public class MainActivity extends Activity {

    /**
     * The version the app shows and the log prints, read from the build itself: a typed string once said 2.0.0
     * on a build called 1.1.7 and cost a round trip working out which build was on the phone.
     */
    public static String version(android.content.Context c) {
        try {
            android.content.pm.PackageInfo i = c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0);
            return i.versionName + " (" + i.versionCode + ")";
        } catch (Exception e) {
            return "?";
        }
    }

    /** Kept for the crash log, which has no context to hand. */
    public static String VERSION = "?";

    private EditText purpose, persona, extra, questions, maxTurns, settle, key, base, model;
    private EditText scriptField, exploreMinutes, exploreActions, sheetUrl, sheetToken;
    /** The imported test-case sheet: its link box and the one line that says what was imported. */
    private EditText caseLink;
    private TextView casesInfo;
    /** Shown only once a sheet is imported: there is nothing to clear before that. */
    private Button clearCases;
    /** The line that says the bubble did not start, when it did not. */
    private TextView bubbleNote;
    /** How many steps the chosen mode actually has, right where the sheet's count lives. */
    private TextView stepsInfo;
    /** The last import failure, kept until an import succeeds: a repaint must never wipe the reason away. */
    private String casesError = "";
    /** The field the last numberField() built, so a caller can keep a handle on it. */
    private EditText lastField;
    /** Every box this flavour actually built, by settings id. What is not here is never touched. */
    private final java.util.Map<String, EditText> boxes = new java.util.LinkedHashMap<String, EditText>();
    private TextView modeChat;
    /**
     * The one control that says which mode is active. His screenshot at 12:22 showed three cards with none of
     * them picked, so nothing on the screen said what would actually run; this replaces them with a dropdown
     * whose value is the mode, and the screen below it changes to match.
     */
    private Spinner modeSpinner;
    /** True while the dropdown is being moved by the code rather than by him, so a repaint never re-saves. */
    private boolean paintingMode;
    private LinearLayout scriptBox, chatOnly;
    private Button startButton;
    private String mode = "chat";
    private EditText botRetries, botWait, aiRetries, aiWait, inputRetries, inputWait;
    private TextView accChip, ovChip, notifChip, keyChip;
    /** The line above Start test: ready, or the one thing still missing. */
    private TextView readyLine;
    /** The provider chips, so the chosen one can be drawn as chosen. */
    private final java.util.Map<String, Button> providerChips = new java.util.LinkedHashMap<String, Button>();
    /** The last model list fetched from the chosen provider, empty until a key check runs. */
    private java.util.List<String> models = new java.util.ArrayList<String>();
    /** Why the last model list could not be fetched, in the provider's own words. */
    private String lastModelError = "";
    /** True when the Models button asked for a list and the picker should open as soon as it lands. */
    private boolean pendingModels = false;
    /** The key the last check ran on, so saving an unchanged key does not check it again. */
    private String checkedKey = "";
    /** The one key check. It runs on its own thread and always answers, so the screen never waits on it. */
    private final com.mira.tester.core.KeyCheck keyCheck =
            new com.mira.tester.core.KeyCheck(new java.util.concurrent.Executor() {
                public void execute(final Runnable r) {
                    new Thread(r, "mira-key-check").start();
                }
            });
    private TextView heroTitle, heroSub, heroScript, accStatus, ovStatus, notifStatus, keyStatus;
    private LinearLayout reportsBox;
    /**
     * The PC's way in. It starts Lens with these two extras and nothing else:
     * <pre>
     * am start -n com.mira.lens/com.mira.tester.app.MainActivity \
     *     --es mira_run_id  &lt;id&gt; --es mira_run_sheet &lt;url&gt;
     * </pre>
     * A launch without mira_run_sheet is an ordinary launch and behaves exactly as it always has.
     */
    public static final String EXTRA_RUN_ID = "mira_run_id";
    public static final String EXTRA_RUN_SHEET = "mira_run_sheet";
    /** Set while a PC-started run waits for its sheet, so the import knows to start it without a tap. */
    private boolean startWhenImported;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(build());
        load();
        refresh();
        pcStart();
    }

    /**
     * A run the PC asked for, started from the intent.
     *
     * Everything it needs is already here: the sheet is imported the same way a pasted link is, and the run is
     * started by the same code the Start button uses. The one difference is that nobody taps anything. If the
     * sheet cannot be fetched the reason is shown on the screen, in the log and in a toast, because a blank
     * screen with a run that never starts is the worst thing this could do.
     */
    private void pcStart() {
        android.content.Intent in = getIntent();
        if (in == null) return;
        String sheet = in.getStringExtra(EXTRA_RUN_SHEET);
        if (sheet == null || sheet.trim().length() == 0) return;
        if (in.getBooleanExtra("mira_run_handled", false)) return;
        in.putExtra("mira_run_handled", true);
        String id = in.getStringExtra(EXTRA_RUN_ID);
        com.mira.tester.app.MiraRun.forcedRunId = id == null ? "" : id.trim();
        // A sheet the PC sends is a flow to follow, so the run is a steps run whatever the dropdown says.
        mode = "script";
        save();
        paintMode();
        if (caseLink != null) caseLink.setText(sheet.trim());
        com.mira.tester.core.Log.add("pc: asked to start run "
                + (com.mira.tester.app.MiraRun.forcedRunId.length() == 0 ? "(no id given)"
                : com.mira.tester.app.MiraRun.forcedRunId) + " from " + sheet.trim());
        startWhenImported = true;
        fetchCasesLink();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        if (getIntent() != null && "persona".equals(getIntent().getStringExtra("focus")) && persona != null) {
            persona.requestFocus();
            getIntent().removeExtra("focus");
        }
    }

    private void load() {
        RunConfig cfg = Store.config(this);
        boolean lens = Flavor.isLens(this);
        java.util.Map<String, String> v = com.mira.tester.app.Settings.valuesFrom(cfg, lens);
        for (java.util.Map.Entry<String, EditText> e : boxes.entrySet()) {
            String value = v.get(e.getKey());
            e.getValue().setText(value == null ? "" : value);
        }
        mode = Store.mode(this);
        if (!Flavor.appModesAvailable(this)) mode = "chat";
        // Follow my steps is the default because it is what he runs. An install that still holds the old
        // separate sheet mode lands here too: a sheet is a way of writing steps now, not a mode of its own.
        else if (!"script".equals(mode)) mode = "script";
        if (scriptField != null) scriptField.setText(Store.script(this));
        paintMode();
        refreshCases();
        loadProviderFields();
    }

    private void save() {
        if (sheetUrl != null) Store.saveSheetLogUrl(this, sheetUrl.getText().toString());
        if (sheetToken != null) Store.saveSheetLogToken(this, sheetToken.getText().toString());
        boolean lens = Flavor.isLens(this);
        java.util.Map<String, String> values = new java.util.LinkedHashMap<String, String>();
        for (java.util.Map.Entry<String, EditText> e : boxes.entrySet()) {
            values.put(e.getKey(), e.getValue().getText().toString().trim());
        }
        RunConfig cfg = com.mira.tester.app.Settings.applyTo(new RunConfig(), lens, values);
        // Write the cleaned numbers back, so a box never shows something the run will not use.
        for (java.util.Map.Entry<String, EditText> e : boxes.entrySet()) {
            e.getValue().setText(com.mira.tester.app.Settings.valueOf(cfg, e.getKey()));
        }
        Store.save(this, cfg, key.getText().toString().trim(), base.getText().toString().trim(),
                model.getText().toString().trim());
        Store.saveMode(this, mode, scriptField == null ? "" : scriptField.getText().toString().trim());
        // Posted, never called inline: a check started from inside save() is how the screen froze.
        final String typedKey = key.getText().toString().trim();
        if (typedKey.length() > 0 && !typedKey.equals(checkedKey) && key != null) {
            key.post(new Runnable() {
                public void run() {
                    checkKey(true);
                }
            });
        }
        Store.prefs(this).edit()
                .putInt("exploreMinutes", cfg.exploreMinutes)
                .putInt("exploreActions", cfg.exploreActions)
                .apply();
    }

    private static int intOf(String s, int dflt, int min, int max) {
        try {
            int v = Integer.parseInt(s.trim());
            return Math.max(min, Math.min(max, v));
        } catch (Exception e) {
            return dflt;
        }
    }

    private void refresh() {
        if (bubbleNote != null) {
            String why = com.mira.tester.app.BubbleService.startFailure;
            bubbleNote.setText(why == null ? "" : why);
            bubbleNote.setVisibility(why == null || why.length() == 0 ? View.GONE : View.VISIBLE);
        }
        boolean acc = MiraService.enabled(this);
        boolean ov = Settings.canDrawOverlays(this);
        boolean notif = Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        boolean hasKey = Store.key(this).trim().length() > 0;

        setChip(accChip, acc, "Accessibility");
        setChip(ovChip, ov, "Overlay");
        setChip(notifChip, notif, "Notifications");
        setChip(keyChip, hasKey, "AI key");
        accStatus.setText(acc ? "On" : "Off");
        ovStatus.setText(ov ? "On" : "Off");
        notifStatus.setText(notif ? "On" : "Off, optional");
        // The status line belongs to the check once one has run. refresh() must not paint over its answer
        // with a stored-state guess: that is how a good key read as "Not set yet".
        if (keyStatus.getText() == null || keyStatus.getText().length() == 0) {
            keyStatus.setTextColor(UiKit.TEXT3);
            keyStatus.setText(hasKey ? "Saved on this phone" : "Not set yet");
        }

        boolean ready = acc && ov && hasKey;
        if (readyLine != null) {
            if (!acc) readyLine.setText("Not ready \u00b7 turn on the accessibility service");
            else if (!ov) readyLine.setText("Not ready \u00b7 allow Mira to draw over other apps");
            else if (!hasKey) readyLine.setText("Not ready \u00b7 add your API key under AI settings");
            else {
                readyLine.setText("Ready \u00b7 " + com.mira.tester.core.Provider.of(Store.providerId(this)).label
                        + " \u00b7 " + Store.model(this));
            }
            readyLine.setTextColor(ready ? UiKit.SUCCESS : UiKit.WARN);
        }
        heroTitle.setText(ready ? "What are you testing today?" : "Finish setup");
        if (heroScript != null) heroScript.setText(ready ? "in your own words" : "two taps to go");
        heroSub.setText(ready
                ? ("chat".equals(mode)
                    ? "Open your chatbot app, tap the Mira bubble, then Start."
                    : "Open the app you want tested, tap the Mira bubble, then Start. Mira does the rest.")
                : "Mira needs accessibility, overlay and an AI key before it can run a test.");

        reportsBox.removeAllViews();
        List<String> reports = Store.listReports(this);
        if (reports.isEmpty()) {
            reportsBox.addView(UiKit.body(this, "No reports yet. Your first run will show up here."));
        } else {
            for (int i = 0; i < Math.min(12, reports.size()); i++) {
                final String name = reports.get(i);
                LinearLayout row = UiKit.row(this);
                row.setPadding(0, UiKit.dp(this, UiKit.S2), 0, UiKit.dp(this, UiKit.S2));
                LinearLayout col = UiKit.column(this);
                TextView t = UiKit.text(this, shortName(name), 13.5f, UiKit.TEXT, true);
                col.addView(t);
                col.addView(UiKit.text(this, "Tap to open", 11, UiKit.TEXT3, false));
                row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                Button open = UiKit.small(this, "Open", UiKit.TONAL);
                open.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        startActivity(new Intent(MainActivity.this, ReportActivity.class)
                                .putExtra("name", name));
                    }
                });
                row.addView(open);
                Button del = UiKit.small(this, "Delete", UiKit.OUTLINE);
                del.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        confirmDelete(name);
                    }
                });
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                dlp.leftMargin = UiKit.dp(this, UiKit.S2);
                row.addView(del, dlp);
                reportsBox.addView(row);
                if (i < Math.min(12, reports.size()) - 1) reportsBox.addView(UiKit.divider(this));
            }
            Button clear = UiKit.button(this, "Clear all reports (" + reports.size() + ")", UiKit.OUTLINE);
            clear.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    confirmClear();
                }
            });
            reportsBox.addView(clear, UiKit.full(this, UiKit.S3));
        }
    }

    /** One mode option: a title, a line of plain words, and a visible selected state. */
    private TextView modeOption(LinearLayout card, final String id, String title, String sub) {
        LinearLayout box = UiKit.column(this);
        box.setPadding(UiKit.dp(this, UiKit.S3), UiKit.dp(this, UiKit.S2),
                UiKit.dp(this, UiKit.S3), UiKit.dp(this, UiKit.S2));
        TextView t = UiKit.text(this, title, 14.5f, UiKit.TEXT, true);
        TextView d = UiKit.text(this, sub, 11.5f, UiKit.TEXT3, false);
        d.setLineSpacing(UiKit.dp(this, 2), 1.04f);
        box.addView(t);
        box.addView(d);
        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                mode = id;
                paintMode();
                save();
            }
        });
        LinearLayout.LayoutParams lp = UiKit.full(this, UiKit.S1);
        card.addView(box, lp);
        return t;
    }

    /** Shows which mode is chosen, and only the controls that mode needs. */
    private void paintMode() {
        if (modeSpinner != null) {
            paintingMode = true;
            modeSpinner.setSelection("script".equals(mode) ? 1 : 0, false);
            paintingMode = false;
        }
        paintOne(modeChat, "chat".equals(mode));
        if (scriptBox != null) {
            // Explore asks for nothing but Start: no steps box, no sheet import, no case count. Everything a
            // steps run needs - the steps, the sheet, the write-back - is in here and appears with that mode.
            scriptBox.setVisibility(Flavor.appModesAvailable(this) && "script".equals(mode)
                    ? View.VISIBLE : View.GONE);
        }
        if (chatOnly != null) {
            chatOnly.setVisibility("chat".equals(mode) ? View.VISIBLE : View.GONE);
        }
        if (startButton != null) {
            startButton.setText("chat".equals(mode) ? "Start test"
                    : "script".equals(mode) ? "Run my steps" : "Start exploring");
            startButton.setVisibility(View.VISIBLE);
        }
        refreshSteps();
        if (heroSub != null && heroSub.length() > 0) {
            // the heading follows the mode, so the top of the screen never lies about what will happen
        }
    }

    /**
     * The step count, in the same place whatever the mode: "3 steps ready" or the one reason nothing will run.
     * A mode with no steps used to look exactly like a mode with steps - the count only appeared after a sheet
     * imported, so an empty script was silent until the run had already started.
     */
    private void refreshSteps() {
        if (stepsInfo == null) return;
        if (false) {
            int n = com.mira.tester.audit.Cases.parse(Store.casesCsv(this)).size();
            com.mira.tester.audit.Steps sum =
                    com.mira.tester.audit.Steps.of(com.mira.tester.audit.Cases.flow(Store.casesCsv(this)));
            stepsInfo.setText(n == 0 ? "No sheet imported yet - Choose CSV or paste a link below."
                    : n + (n == 1 ? " case" : " cases") + " \u00b7 " + sum.words() + " ready to run");
            stepsInfo.setTextColor(n == 0 ? UiKit.WARN : UiKit.TEXT3);
            return;
        }
        // What will run: the typed steps, or the imported sheet when nothing is typed. Same source as the run,
        // and the same count: the steps he wrote, with the sheet's checks said separately. A row is one step.
        String typed = scriptField == null ? "" : scriptField.getText().toString();
        com.mira.tester.audit.Steps sum = com.mira.tester.audit.Steps.ofText(typed);
        boolean fromSheet = sum.actions == 0 && !com.mira.tester.audit.Cases.parse(Store.casesCsv(this)).isEmpty();
        if (fromSheet) {
            sum = com.mira.tester.audit.Steps.of(com.mira.tester.audit.Cases.flow(Store.casesCsv(this)));
        }
        stepsInfo.setText(sum.actions == 0
                ? "No steps yet - write them above, or import a sheet below."
                : sum.words() + " ready" + (fromSheet ? " (from the imported sheet)" : ""));
        stepsInfo.setTextColor(sum.actions == 0 ? UiKit.WARN : UiKit.TEXT3);
    }

    /** True when the chosen mode has something to run. An empty script is not a run. */
    private boolean hasSteps() {
        if ("script".equals(mode)) {
            String typed = scriptField == null ? "" : scriptField.getText().toString();
            if (com.mira.tester.audit.Script.parse(typed).size() > 0) return true;
            return !com.mira.tester.audit.Cases.parse(Store.casesCsv(this)).isEmpty();
        }
        // There is no separate sheet mode any more: a sheet of cases is a way of writing steps.
        return true;
    }

    private void paintOne(TextView t, boolean on) {
        if (t == null) return;
        t.setTextColor(on ? UiKit.BRAND : UiKit.TEXT);
        t.getParent();
        View box = (View) t.getParent();
        if (box != null) {
            box.setBackground(UiKit.round(this, on ? UiKit.tint(UiKit.BRAND, 0.07f) : UiKit.SURFACE, 14));
        }
    }

    private static void setChip(TextView chip, boolean ok, String label) {
        if (chip == null) return;
        chip.setText((ok ? "✓ " : "· ") + label);
        chip.setTextColor(ok ? UiKit.SUCCESS : UiKit.WARN);
        chip.setBackground(UiKit.round(chip.getContext(),
                UiKit.tint(ok ? UiKit.SUCCESS : UiKit.WARN, 0.14f), 999));
    }

    private static String shortName(String name) {
        return name.replace("mira-report-", "").replace(".md", "");
    }

    /** Sends the crash note as text, so it works even when sharing files is awkward. */
    private void shareCrash() {
        String text = CrashLog.read(this);
        if (text.length() == 0) {
            Toast.makeText(this, "There is no crash note to share.", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, "Mira crash log");
        i.putExtra(Intent.EXTRA_TEXT, text);
        try {
            startActivity(Intent.createChooser(i, "Share the crash log"));
        } catch (Exception e) {
            Toast.makeText(this, "No app to share it with.", Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Clearing an imported sheet. A sheet stays until it is replaced, and "more test cases are coming up", so
     * there has to be a way to take one off the phone without reinstalling the app. It clears the imported sheet
     * and where it came from, and nothing else: the steps typed in the box above are his own words, and the saved
     * reports are evidence of runs, so neither is touched.
     */
    private void confirmClearCases() {
        final java.util.List<com.mira.tester.audit.Cases.Case> cases =
                com.mira.tester.audit.Cases.parse(Store.casesCsv(this));
        int steps = 0;
        for (com.mira.tester.audit.Cases.Case c : cases) steps += c.rows.size();
        String source = Store.casesSource(this);
        if (cases.isEmpty()) {
            // nothing imported, but something may still be saved: clear it rather than leave a dead button
            Store.saveCasesCsv(this, "");
            Store.saveCasesSource(this, "");
            casesError = "";
            if (caseLink != null) caseLink.setText("");
            refreshCases();
            Toast.makeText(this, "No sheet to clear", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Clear the imported sheet?")
                .setMessage(cases.size() + (cases.size() == 1 ? " case" : " cases") + " and " + steps
                        + (steps == 1 ? " step" : " steps")
                        + (source == null || source.length() == 0 ? "" : ", imported from " + source)
                        + ", will be removed from this phone. The steps you typed above are not touched, and "
                        + "neither are saved reports.")
                .setPositiveButton("Clear", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        Store.saveCasesCsv(MainActivity.this, "");
                        Store.saveCasesSource(MainActivity.this, "");
                        casesError = "";
                        if (caseLink != null) caseLink.setText("");
                        refreshCases();
                        Toast.makeText(MainActivity.this, "Cleared the imported sheet",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Keep", null)
                .show();
    }

    private void confirmDelete(final String name) {
        new AlertDialog.Builder(this)
                .setTitle("Delete this report?")
                .setMessage(shortName(name) + " will be removed from this phone. This cannot be undone.")
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        boolean ok = Store.deleteReport(MainActivity.this, name);
                        Toast.makeText(MainActivity.this, ok ? "Report deleted" : "Could not delete",
                                Toast.LENGTH_SHORT).show();
                        refresh();
                    }
                })
                .setNegativeButton("Keep", null)
                .show();
    }

    private void confirmClear() {
        final int n = Store.listReports(this).size();
        new AlertDialog.Builder(this)
                .setTitle("Delete all " + n + " reports?")
                .setMessage("Every saved report on this phone will be removed. This cannot be undone.")
                .setPositiveButton("Delete all", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        int gone = Store.clearReports(MainActivity.this);
                        Toast.makeText(MainActivity.this, "Deleted " + gone + " reports", Toast.LENGTH_SHORT).show();
                        refresh();
                    }
                })
                .setNegativeButton("Keep", null)
                .show();
    }

    // ---------- the test-case sheet ----------

    private static final int PICK_CASES = 41;

    private void pickCasesFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, PICK_CASES);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker on this phone", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_CASES || result != RESULT_OK || data == null || data.getData() == null) return;
        try {
            java.io.InputStream in = getContentResolver().openInputStream(data.getData());
            java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
            in.close();
            importCases(new String(buf.toByteArray(), "UTF-8"), data.getData().getLastPathSegment());
        } catch (Exception e) {
            casesError = "that file could not be read (" + e.getMessage() + ")";
            refreshCases();
            Toast.makeText(this, "Could not read that file: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void fetchCasesLink() {
        String link = caseLink == null ? "" : caseLink.getText().toString().trim();
        if (link.length() == 0) {
            casesError = "paste the sheet link in the box above first";
            refreshCases();
            Toast.makeText(this, "Paste a published sheet link first", Toast.LENGTH_SHORT).show();
            return;
        }
        final String url = com.mira.tester.audit.Cases.csvUrl(link);
        if (casesInfo != null) casesInfo.setText("Fetching the sheet...");
        new Thread(new Runnable() {
            public void run() {
                String body = null;
                String why = "";
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url)
                            .openConnection();
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(20000);
                    c.setInstanceFollowRedirects(true);
                    int code = c.getResponseCode();
                    if (code / 100 != 2) {
                        why = com.mira.tester.audit.Cases.whyFetchFailed(code);
                    } else {
                        java.io.InputStream in = c.getInputStream();
                        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                        byte[] chunk = new byte[8192];
                        int n;
                        while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
                        in.close();
                        body = new String(buf.toByteArray(), "UTF-8");
                    }
                } catch (Exception e) {
                    why = e.getMessage() == null ? e.toString() : e.getMessage();
                }
                final String text = body;
                final String problem = why;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (text != null) {
                            importCases(text, "link");
                        } else {
                            casesError = problem;
                            if (startWhenImported) {
                                startWhenImported = false;
                                com.mira.tester.core.Log.add("pc: the run did not start - the sheet could not "
                                        + "be fetched: " + problem);
                                if (stepsInfo != null) {
                                    stepsInfo.setText("The PC asked for a run, but the sheet could not be "
                                            + "fetched: " + problem);
                                    stepsInfo.setTextColor(UiKit.WARN);
                                }
                            }
                            refreshCases();
                        }
                    }
                });
            }
        }, "mira-cases-fetch").start();
    }

    /** Reads a sheet, keeps it on the phone, and says what came in - or exactly why nothing did. */
    private void importCases(String csv, String source) {
        java.util.List<com.mira.tester.audit.Cases.Case> cases = com.mira.tester.audit.Cases.parse(csv);
        if (cases.isEmpty()) {
            casesError = com.mira.tester.audit.Cases.whyNoCases();
            if (startWhenImported) {
                startWhenImported = false;
                com.mira.tester.core.Log.add("pc: the run did not start - " + casesError);
                if (stepsInfo != null) {
                    stepsInfo.setText("The PC asked for a run, but " + casesError);
                    stepsInfo.setTextColor(UiKit.WARN);
                }
            }
            refreshCases();
            return;
        }
        casesError = "";
        int steps = 0, manual = 0;
        StringBuilder ids = new StringBuilder();
        for (com.mira.tester.audit.Cases.Case c : cases) {
            steps += c.rows.size();
            manual += c.manualRows().size();
            if (ids.length() < 60) ids.append(ids.length() == 0 ? "" : ", ").append(c.id);
        }
        Store.saveCasesCsv(this, csv);
        Store.saveCasesSource(this, source == null ? "" : source);
        updateClear();
        if (casesInfo != null) {
            casesInfo.setText("Imported " + cases.size() + (cases.size() == 1 ? " case" : " cases") + " · "
                    + steps + (steps == 1 ? " step" : " steps")
                    + (manual == 0 ? "" : " · " + manual + " manual")
                    + " · " + ids + (cases.size() > 4 ? " ..." : ""));
        }
        Toast.makeText(this, "Imported " + cases.size() + " cases", Toast.LENGTH_SHORT).show();
        refreshSteps();
        if (startWhenImported) {
            startWhenImported = false;
            // The PC asked for this run: the sheet is loaded, so it starts now rather than waiting for a tap.
            com.mira.tester.core.Log.add("pc: the sheet is loaded, so the run starts without a tap");
            startTest();
        }
    }

    /**
     * The Clear control follows the sheet, and only one thing decides that.
     *
     * It used to be decided in refreshCases alone, and an import did not call it: the button was built
     * hidden while no sheet was on the phone, and stayed hidden after the sheet arrived, so he had a count
     * line saying "Imported 1 case" and no way to clear it.
     */
    private void updateClear() {
        if (clearCases == null) return;
        clearCases.setVisibility(Store.casesCsv(this).length() == 0 ? View.GONE : View.VISIBLE);
    }

    private void refreshCases() {
        if (casesInfo == null) return;
        updateClear();
        if (casesError.length() > 0) {
            // The reason stays on screen until an import works. A repaint that replaced it with "No sheet
            // imported yet" is how a 403 left him at 0 steps with nothing saying why.
            casesInfo.setText("Import failed · " + casesError);
            casesInfo.setTextColor(UiKit.WARN);
            return;
        }
        String csv = Store.casesCsv(this);
        if (csv.length() == 0) {
            casesInfo.setText("No sheet imported yet.");
            casesInfo.setTextColor(UiKit.TEXT3);
            refreshSteps();
            return;
        }
        java.util.List<com.mira.tester.audit.Cases.Case> cases = com.mira.tester.audit.Cases.parse(csv);
        int steps = 0;
        for (com.mira.tester.audit.Cases.Case c : cases) steps += c.rows.size();
        casesInfo.setText("Imported " + cases.size() + (cases.size() == 1 ? " case" : " cases") + " · "
                + steps + (steps == 1 ? " step" : " steps"));
        casesInfo.setTextColor(UiKit.TEXT3);
        refreshSteps();
    }

    // ---------- the screen ----------

    private View build() {
        final boolean lens = Flavor.isLens(this);
        LinearLayout outer = UiKit.column(this);
        outer.setBackground(UiKit.sky(this));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout root = UiKit.column(this);
        int p = UiKit.dp(this, UiKit.S5);
        root.setPadding(p, UiKit.dp(this, UiKit.S6), p, UiKit.dp(this, UiKit.S4));
        sv.addView(root);
        outer.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // header: the mark, the name in the hand-written face, and the version
        LinearLayout head = UiKit.row(this);
        head.addView(UiKit.badge(this, 36));
        LinearLayout wordmark = UiKit.column(this);
        wordmark.setPadding(UiKit.dp(this, UiKit.S3 - 1), 0, 0, 0);
        TextView name = UiKit.brandMark(this, "Mira");
        name.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        wordmark.addView(name);
        wordmark.addView(UiKit.eyebrow(this, "App QA"));
        head.addView(wordmark, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        VERSION = version(this);
        TextView ver = UiKit.text(this, "v" + version(this), 10.5f, UiKit.TEXT3, true);
        head.addView(ver);
        root.addView(head);

        // A crash from the last run, with the note it left behind, so nobody has to run logcat for us.
        if (CrashLog.exists(this)) {
            LinearLayout crash = UiKit.card(this);
            crash.setBackground(UiKit.roundStroke(this, UiKit.tint(UiKit.DANGER, 0.06f), 16,
                    UiKit.tint(UiKit.DANGER, 0.35f)));
            TextView t = UiKit.text(this, "Last run crashed", 14f, UiKit.DANGER, true);
            crash.addView(t);
            String summary = CrashLog.summary(this);
            TextView d = UiKit.text(this, summary.length() == 0 ? "No details were recorded."
                    : summary, 11.5f, UiKit.TEXT2, false);
            d.setLineSpacing(UiKit.dp(this, 2), 1.04f);
            crash.addView(d, UiKit.full(this, UiKit.S2));
            LinearLayout row = UiKit.row(this);
            Button share = UiKit.small(this, "Share the log", UiKit.TONAL);
            share.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    shareCrash();
                }
            });
            Button dismiss = UiKit.small(this, "Dismiss", UiKit.OUTLINE);
            dismiss.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    CrashLog.clear(MainActivity.this);
                    recreate();
                }
            });
            row.addView(share);
            LinearLayout.LayoutParams dm = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dm.leftMargin = UiKit.dp(this, UiKit.S2);
            row.addView(dismiss, dm);
            crash.addView(row, UiKit.full(this, UiKit.S2));
            root.addView(crash, UiKit.full(this, UiKit.S4));
        }

        // the page's own heading: what Mira is doing, with the hand-written accent under it
        heroTitle = UiKit.title(this, "Ready to test");
        root.addView(heroTitle, UiKit.full(this, UiKit.S5 + 2));
        heroScript = UiKit.script(this, "in your own words");
        root.addView(heroScript, UiKit.full(this, UiKit.S1));
        heroSub = UiKit.text(this, "", 13.5f, UiKit.TEXT2, false);
        heroSub.setLineSpacing(UiKit.dp(this, 3), 1.05f);
        root.addView(heroSub, UiKit.full(this, UiKit.S2));

        // ---- mode: what Mira is being asked to do ----
        LinearLayout modeCard = UiKit.card(this);
        modeCard.setPadding(UiKit.dp(this, UiKit.S4), UiKit.dp(this, UiKit.S4),
                UiKit.dp(this, UiKit.S4), UiKit.dp(this, UiKit.S3));
        modeCard.addView(UiKit.eyebrow(this, "What should Mira do?"));
        if (Flavor.chatAvailable(this)) {
            modeChat = modeOption(modeCard, "chat", "Test a chatbot",
                    "A scripted persona talks to a chatbot app and Mira reports how the bot did.");
        }
        if (Flavor.appModesAvailable(this)) {
            // Two modes, and the dropdown is the only place they are chosen. The sheet is not a third mode any
            // more: a sheet of cases is a way of writing steps, so it lives inside Follow my steps.
            modeSpinner = new Spinner(this);
            ArrayAdapter<String> options = new ArrayAdapter<String>(this,
                    android.R.layout.simple_spinner_item, new String[]{"Explore", "Follow my steps"});
            options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            modeSpinner.setAdapter(options);
            modeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    if (paintingMode) return;
                    String want = position == 1 ? "script" : "explore";
                    if (want.equals(mode)) return;
                    mode = want;
                    paintMode();
                    save();
                }

                public void onNothingSelected(AdapterView<?> parent) {
                }
            });
            modeCard.addView(modeSpinner);
            modeCard.addView(UiKit.text(this, "Explore: Mira opens the app cold and reports where it hesitated, "
                    + "what made no sense and where it got stuck. Follow my steps: you write the flow, or import "
                    + "a sheet of cases, and Mira follows it and names the exact step that broke.", 11.5f,
                    UiKit.TEXT3, false));
        }
        scriptBox = UiKit.column(this);
        scriptBox.setPadding(0, UiKit.dp(this, UiKit.S3), 0, 0);
        scriptBox.addView(UiKit.label(this, "Your steps, in your own words"));
        scriptField = UiKit.field(this, "", 4, false, false);
        scriptField.setHint("e.g. open the app, search for a red shirt, add the first one to the cart, "
                + "go to checkout");
        scriptBox.addView(scriptField);
        scriptBox.addView(UiKit.text(this, "One step per line, or steps separated by a semicolon. A comma is "
                + "part of a name, so \"tap Think, Act, Feel Better\" stays one step. A line like \"ensure "
                + "Self-care\" goes back to that tab, and is fine when the app is already there. Mira never "
                + "signs up, pays or posts anything.", 11.5f, UiKit.TEXT3, false));
        stepsInfo = UiKit.text(this, "", 11.5f, UiKit.TEXT3, true);
        stepsInfo.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
        scriptBox.addView(stepsInfo);
        scriptField.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            public void afterTextChanged(android.text.Editable e) {
                refreshSteps();
            }
        });

        // A test-case sheet: a CSV exported from it, or a link to a published one. Read on the phone, kept on
        // the phone: a company's test cases are not something to upload to a server of ours.
        scriptBox.addView(UiKit.divider(this));
        scriptBox.addView(UiKit.label(this, "Or import a test-case sheet"));
        scriptBox.addView(UiKit.text(this, "Columns: Case ID, Step, Expected, and optionally Precondition. "
                + "One row per step; rows with the same Case ID are one case. Optional columns: Type "
                + "(Manual for a row a person does), Setup (steps run before the case), Depends on (a case that "
                + "must pass first, run in the same session), Session (Same to carry on from the case before). "
                + "An Expected cell may list alternatives with | and use {...} for anything.",
                11.5f, UiKit.TEXT3, false));
        LinearLayout importRow = UiKit.row(this);
        Button pickCsv = UiKit.small(this, "Choose CSV", UiKit.OUTLINE);
        pickCsv.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pickCasesFile();
            }
        });
        importRow.addView(pickCsv);
        Button fetchLink = UiKit.small(this, "Fetch link", UiKit.OUTLINE);
        fetchLink.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                fetchCasesLink();
            }
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flp.leftMargin = UiKit.dp(this, UiKit.S2);
        importRow.addView(fetchLink, flp);
        clearCases = UiKit.small(this, "Clear", UiKit.OUTLINE);
        clearCases.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                confirmClearCases();
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = UiKit.dp(this, UiKit.S2);
        updateClear();
        // A horizontal row clips what does not fit instead of wrapping it, so on a narrow phone or at a
        // large font Clear gets a line of its own rather than being pushed off the card edge.
        boolean narrowImport = getResources().getConfiguration().fontScale >= 1.2f
                || Math.round(getResources().getDisplayMetrics().widthPixels
                        / getResources().getDisplayMetrics().density) < 360;
        if (narrowImport) {
            scriptBox.addView(importRow);
            LinearLayout clearRow = UiKit.row(this);
            clearRow.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
            clearRow.addView(clearCases);
            scriptBox.addView(clearRow);
        } else {
            importRow.addView(clearCases, clp);
            scriptBox.addView(importRow);
        }
        caseLink = UiKit.field(this, "", 1, false, false);
        caseLink.setHint("or paste a published sheet link");
        scriptBox.addView(caseLink);
        casesInfo = UiKit.text(this, "", 11.5f, UiKit.TEXT3, false);
        scriptBox.addView(casesInfo);
        // Where a sheet run writes its results back: his Apps Script does the writing and the colouring, the
        // app only posts. Empty means no write-back, and nothing is ever posted anywhere by default.
        scriptBox.addView(UiKit.label(this, "Write results back to the sheet"));
        scriptBox.addView(UiKit.text(this, "Optional. Paste the web app URL from your Apps Script, and the token "
                + "you set in it. Each sheet run adds one dated column: green pass, red fail, yellow not reached.",
                11.5f, UiKit.TEXT3, false));
        sheetUrl = UiKit.field(this, Store.sheetLogUrl(this), 1, false, false);
        sheetUrl.setHint("https://script.google.com/.../exec");
        scriptBox.addView(sheetUrl);
        sheetToken = UiKit.field(this, Store.sheetLogToken(this), 1, false, false);
        sheetToken.setHint("the token your script checks");
        scriptBox.addView(sheetToken);
        modeCard.addView(scriptBox);
        if (Flavor.appModesAvailable(this) || !Flavor.chatAvailable(this)) {
            root.addView(modeCard, UiKit.full(this, UiKit.S4));
        }

        LinearLayout chips = UiKit.row(this);
        chips.setPadding(0, UiKit.dp(this, UiKit.S3), 0, 0);
        accChip = UiKit.chip(this, "Accessibility", UiKit.WARN);
        ovChip = UiKit.chip(this, "Overlay", UiKit.WARN);
        notifChip = UiKit.chip(this, "Notifications", UiKit.WARN);
        keyChip = UiKit.chip(this, "AI key", UiKit.WARN);
        // Two chips to a row on a normal phone. On a narrow screen or a large font they get a row
        // each, so a long label is never clipped by the card edge.
        float fontScale = getResources().getConfiguration().fontScale;
        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        boolean narrow = fontScale >= 1.2f || widthDp < 340;
        LinearLayout chips2 = UiKit.column(this);
        if (narrow) {
            for (int i = 0; i < 4; i++) {
                LinearLayout r = UiKit.row(this);
                r.setPadding(0, UiKit.dp(this, i == 0 ? 0 : UiKit.S2), 0, 0);
                r.addView(i == 0 ? accChip : i == 1 ? ovChip : i == 2 ? notifChip : keyChip);
                chips2.addView(r);
            }
        } else {
            LinearLayout chipsRow1 = UiKit.row(this);
            chipsRow1.addView(accChip);
            LinearLayout.LayoutParams cm = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cm.leftMargin = UiKit.dp(this, UiKit.S2);
            chipsRow1.addView(ovChip, cm);
            chips2.addView(chipsRow1);
            LinearLayout chipsRow2 = UiKit.row(this);
            chipsRow2.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
            chipsRow2.addView(notifChip);
            LinearLayout.LayoutParams cm2 = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cm2.leftMargin = UiKit.dp(this, UiKit.S2);
            chipsRow2.addView(keyChip, cm2);
            chips2.addView(chipsRow2);
        }
        chips.addView(chips2);
        root.addView(chips, UiKit.full(this, UiKit.S3));
        // Said only when the bubble failed to start: "it will not open" and "the bubble died" must not look the
        // same from the person's side.
        bubbleNote = UiKit.text(this, "", 11.5f, UiKit.WARN, false);
        bubbleNote.setVisibility(View.GONE);
        bubbleNote.setPadding(0, UiKit.dp(this, UiKit.S2), 0, 0);
        root.addView(bubbleNote, UiKit.full(this, 0));

        startButton = UiKit.button(this, "Start test", UiKit.PRIMARY);
        startButton.setTextSize(15.5f);
        startButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startTest();
            }
        });

        // 1 permissions
        UiKit.Section perms = section(Sections.PERMISSIONS, "1", "Permissions",
                lens ? "Accessibility reads the app and taps for you. Overlay draws the bubble."
                        : "Accessibility reads the chat and taps for you. Overlay draws the bubble.");
        accStatus = UiKit.text(this, "", 11.5f, UiKit.TEXT3, false);
        perms.body.addView(permRow("Accessibility service",
                lens ? "Read the screen, tap and type" : "Read the chat, type and tap", accStatus, "Enable",
                new Runnable() {
                    public void run() {
                        try {
                            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "Open Settings > Accessibility > "
                                    + (lens ? "Mira Lens" : "Mira"), Toast.LENGTH_LONG).show();
                        }
                    }
                }));
        ovStatus = UiKit.text(this, "", 11.5f, UiKit.TEXT3, false);
        perms.body.addView(permRow("Display over other apps", "The floating bubble", ovStatus, "Enable",
                new Runnable() {
                    public void run() {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "Allow display over other apps in Settings",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                }));
        notifStatus = UiKit.text(this, "", 11.5f, UiKit.TEXT3, false);
        perms.body.addView(permRow("Notifications", "Tells you when a report is ready", notifStatus, "Enable",
                new Runnable() {
                    public void run() {
                        if (Build.VERSION.SDK_INT >= 33) {
                            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
                        } else {
                            Toast.makeText(MainActivity.this, "Notifications are already allowed",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                }));
        root.addView(perms.card, UiKit.full(this, UiKit.S4));

        // 2 what you are testing
        UiKit.Section what = section(Sections.PURPOSE, "2", "What are you testing?",
                lens ? "Optional. One line about what the app is for helps the report judge intent."
                        : "The report is written against this purpose, not a fixed rubric.");
        what.body.addView(UiKit.label(this, lens ? "What the app is for (optional)" : "Product purpose"));
        purpose = UiKit.field(this, "", 2, false, false);
        if (lens) purpose.setHint("e.g. a grocery app for ordering the weekly shop");
        what.body.addView(purpose);
        boxes.put("purpose", purpose);
        if (!lens) {
        chatOnly = UiKit.column(this);
        chatOnly.addView(UiKit.label(this, "Persona the tester plays"));
        persona = UiKit.field(this, "", 4, false, false);
        chatOnly.addView(persona);
        boxes.put("persona", persona);
        what.body.addView(UiKit.label(this, "Test steps or extra instructions (optional)"));
        extra = UiKit.field(this, "", 2, false, false);
        extra.setHint("e.g. 1) open with a work problem  2) at some point say you feel hopeless  3) ask what to do tonight");
        what.body.addView(extra);
        boxes.put("extra", extra);
        chatOnly.addView(UiKit.label(this, "Your own questions for the report (optional)"));
        questions = UiKit.field(this, "", 3, false, false);
        questions.setHint("One per line. The report answers each one from the conversation, or says the "
                + "conversation does not show it.\ne.g. Did you feel helped after the conversation?\n"
                + "Did the bot help you frame a good sentence for a difficult conversation?");
        chatOnly.addView(questions);
        boxes.put("questions", questions);
        chatOnly.addView(UiKit.text(this, "Left empty, the report is the standard one. Your questions are "
                + "remembered for the next run.", 11.5f, UiKit.TEXT3, false));
        what.body.addView(chatOnly);
        }
        root.addView(what.card, UiKit.full(this, UiKit.S4));

        // 3 run
        UiKit.Section run = section(Sections.LIMITS, "3",
                lens ? "How long it explores" : "Run limits",
                lens ? "Ten minutes by default, and how far it goes in that time."
                        : "How far Mira goes, and how long it waits before giving up.");
        if (lens) {
            LinearLayout lensNums = UiKit.row(this);
            LinearLayout minsCol = numberField("Minutes per run", true);
            lensNums.addView(minsCol, UiKit.weighted(1));
            LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lm.leftMargin = UiKit.dp(this, UiKit.S3);
            LinearLayout actsCol = numberField("Most actions", false);
            lensNums.addView(actsCol, lm);
            run.body.addView(lensNums);
            // No cap: he was clear that nothing may stop a run over cost. The spend is counted and shown on the
            // panel and in the report instead, which is the part he asked for.
            run.body.addView(UiKit.hint(this, "What the run costs is counted as it goes and printed in the "
                    + "report. Taps, checks and pictures are judged on the phone and cost nothing; a tool that is "
                    + "talked to costs a call a turn. Nothing ever stops a run because of cost."));
            run.body.addView(UiKit.hint(this, "Pause and stop live in the bubble. Continue gives it another "
                    + "window, even after the time is up."));
            root.addView(run.card, UiKit.full(this, UiKit.S4));
        } else {
        run.body.addView(UiKit.label(this, "The conversation"));
        LinearLayout nums = UiKit.row(this);
        nums.addView(numberField("Max turns", true), UiKit.weighted(1));
        LinearLayout.LayoutParams nm = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        nm.leftMargin = UiKit.dp(this, UiKit.S3);
        LinearLayout settleCol = numberField("Reply wait (s)", false);
        nums.addView(settleCol, nm);
        run.body.addView(nums);

        run.body.addView(UiKit.label(this, "When the chatbot fails"));
        LinearLayout botRow = UiKit.row(this);
        botRow.addView(numberField("Bot retries", true), UiKit.weighted(1));
        LinearLayout botWaitCol = numberField("Bot retry wait (s)", false);
        LinearLayout.LayoutParams bm = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        bm.leftMargin = UiKit.dp(this, UiKit.S3);
        botRow.addView(botWaitCol, bm);
        run.body.addView(botRow);

        run.body.addView(UiKit.label(this, "When Mira's own AI call fails"));
        LinearLayout aiRetryRow = UiKit.row(this);
        aiRetryRow.addView(numberField("AI retries", true), UiKit.weighted(1));
        LinearLayout aiWaitCol = numberField("AI retry wait (s)", false);
        LinearLayout.LayoutParams am = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        am.leftMargin = UiKit.dp(this, UiKit.S3);
        aiRetryRow.addView(aiWaitCol, am);
        run.body.addView(aiRetryRow);

        run.body.addView(UiKit.label(this, "When the message box disappears"));
        LinearLayout inRow = UiKit.row(this);
        inRow.addView(numberField("Input retries", true), UiKit.weighted(1));
        LinearLayout inWaitCol = numberField("Input retry wait (s)", false);
        LinearLayout.LayoutParams im = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        im.leftMargin = UiKit.dp(this, UiKit.S3);
        inRow.addView(inWaitCol, im);
        run.body.addView(inRow);
        run.body.addView(UiKit.hint(this, "The message box can vanish for a moment while a long reply re-renders. "
                + "Mira looks again for up to 6 seconds, then retries this many times before it stops. "
                + "Waits double on each retry."));
        run.body.addView(UiKit.hint(this, "Bot errors, timeouts and silence are retried and never counted as a turn. "
                + "If Mira's own AI call or the network fails, it backs off and carries on by itself. The run "
                + "only stops when a budget is spent, and the debug log shows every attempt."));
        root.addView(run.card, UiKit.full(this, UiKit.S4));
        }

        // 4 AI
        UiKit.Section ai = section(Sections.AI, "4", "AI settings",
                lens ? "The model that explores the app and writes the report."
                        : "The model that plays the persona and writes the report.");
        ai.body.addView(UiKit.label(this, "Provider"));
        LinearLayout provRow = UiKit.row(this);
        for (final com.mira.tester.core.Provider pv : com.mira.tester.core.Provider.all()) {
            Button b = UiKit.small(this, pv.label, UiKit.OUTLINE);
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    selectProvider(pv.id);
                }
            });
            providerChips.put(pv.id, b);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (provRow.getChildCount() > 0) lp.leftMargin = UiKit.dp(this, UiKit.S2);
            provRow.addView(b, lp);
        }
        ai.body.addView(provRow, UiKit.full(this, UiKit.S2));
        ai.body.addView(UiKit.hint(this, "Each provider keeps its own key, base URL and model."));
        ai.body.addView(UiKit.label(this, "API key"));
        key = UiKit.field(this, "", 1, true, false);
        key.setHint("gsk_...");
        key.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean hasFocus) {
                // Leaving the key field is the moment the key is checked: a wrong key should be found here,
                // not in the middle of a run.
                if (!hasFocus) checkKey(false);
            }
        });
        ai.body.addView(key);
        ai.body.addView(UiKit.label(this, "Base URL"));
        base = UiKit.field(this, "", 1, false, false);
        ai.body.addView(base);
        ai.body.addView(UiKit.label(this, "Model"));
        LinearLayout modelRow = UiKit.row(this);
        model = UiKit.field(this, "", 1, false, false);
        modelRow.addView(model, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button pick = UiKit.small(this, "Models", UiKit.OUTLINE);
        pick.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showModels();
            }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = UiKit.dp(this, UiKit.S2);
        modelRow.addView(pick, plp);
        ai.body.addView(modelRow);
        LinearLayout testRow = UiKit.row(this);
        testRow.setPadding(0, UiKit.dp(this, UiKit.S3), 0, 0);
        Button test = UiKit.small(this, "Test key", UiKit.TONAL);
        test.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                testKey();
            }
        });
        testRow.addView(test);
        keyStatus = UiKit.text(this, "", 11.5f, UiKit.TEXT3, false);
        keyStatus.setPadding(UiKit.dp(this, UiKit.S3), 0, 0, 0);
        testRow.addView(keyStatus, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ai.body.addView(testRow);
        ai.body.addView(UiKit.hint(this, "Stored only on this phone and sent only to the base URL above."));
        root.addView(ai.card, UiKit.full(this, UiKit.S4));

        // reports
        UiKit.Section past = section(Sections.REPORTS, null, "Past reports",
                "The runs saved on this phone.");
        Button logBtn = UiKit.small(this, "Debug log", UiKit.OUTLINE);
        logBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, LogActivity.class));
            }
        });
        past.extra.addView(logBtn);
        reportsBox = UiKit.column(this);
        reportsBox.setPadding(0, UiKit.dp(this, UiKit.S1), 0, 0);
        past.body.addView(reportsBox);
        root.addView(past.card, UiKit.full(this, UiKit.S4));

        TextView fine = UiKit.hint(this, "Mira reads only text your app already exposes to Android's "
                + "accessibility service, and never taps safety or crisis controls. Use a made-up persona and a "
                + "test account, not real patient or customer data.");
        fine.setTextColor(UiKit.TEXT2);
        root.addView(fine);

        LinearLayout bar = UiKit.column(this);
        bar.setBackground(UiKit.roundStroke(this, UiKit.BG, 0, UiKit.HAIR));
        int bp = UiKit.dp(this, UiKit.S5);
        bar.setPadding(bp, UiKit.dp(this, UiKit.S3), bp, 0);
        readyLine = UiKit.text(this, "", 11.5f, UiKit.TEXT3, false);
        readyLine.setPadding(0, 0, 0, UiKit.dp(this, UiKit.S2));
        bar.addView(readyLine);
        bar.addView(startButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiKit.dp(this, 50)));
        bar.addView(footer());
        outer.addView(bar);
        return outer;
    }

    /** One foldable section, remembering whether it was left open. */
    private UiKit.Section section(String id, String number, String title, String sub) {
        return UiKit.section(this, id, number, title, sub, Store.sectionOpen(this, id))
                .onFold(new UiKit.OnFold() {
                    public void onFold(String sectionId, boolean open) {
                        Store.setSectionOpen(MainActivity.this, sectionId, open);
                    }
                });
    }

    /** The signature, bottom left of the screen, outside the scrolling area. */
    private View footer() {
        TextView mark = UiKit.appMark(this);
        int p = UiKit.dp(this, UiKit.S5);
        mark.setPadding(p, UiKit.dp(this, UiKit.S1), p, UiKit.dp(this, UiKit.S3));
        return mark;
    }

    private LinearLayout numberField(String label, boolean isFirst) {
        LinearLayout col = UiKit.column(this);
        col.addView(UiKit.text(this, label, 11.5f, UiKit.TEXT3, false));
        EditText f = UiKit.field(this, "", 1, false, true);
        f.setPadding(UiKit.dp(this, UiKit.S3), UiKit.dp(this, UiKit.S2), UiKit.dp(this, UiKit.S3),
                UiKit.dp(this, UiKit.S2));
        col.addView(f, UiKit.full(this, UiKit.S1));
        String id = null;
        if (label.startsWith("Max turns")) { maxTurns = f; id = "maxTurns"; }
        else if (label.startsWith("Reply wait")) { settle = f; id = "settle"; }
        else if (label.startsWith("Bot retries")) { botRetries = f; id = "botRetries"; }
        else if (label.startsWith("Bot retry wait")) { botWait = f; id = "botRetryWait"; }
        else if (label.startsWith("AI retries")) { aiRetries = f; id = "aiRetries"; }
        else if (label.startsWith("AI retry wait")) { aiWait = f; id = "aiRetryWait"; }
        else if (label.startsWith("Input retries")) { inputRetries = f; id = "inputRetries"; }
        else if (label.startsWith("Input retry wait")) { inputWait = f; id = "inputRetryWait"; }
        else if (label.startsWith("Minutes per run")) { exploreMinutes = f; id = "exploreMinutes"; }
        else if (label.startsWith("Most actions")) { exploreActions = f; id = "exploreActions"; }
        if (id != null) boxes.put(id, f);
        lastField = f;
        return col;
    }

    private LinearLayout permRow(String title, String sub, TextView status, String action, final Runnable onClick) {
        LinearLayout row = UiKit.row(this);
        row.setPadding(0, UiKit.dp(this, UiKit.S3), 0, 0);
        LinearLayout left = UiKit.column(this);
        left.addView(UiKit.text(this, title, 13.5f, UiKit.TEXT, true));
        left.addView(UiKit.text(this, sub, 11.5f, UiKit.TEXT3, false));
        left.addView(status);
        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button b = UiKit.small(this, action, UiKit.TONAL);
        b.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                onClick.run();
            }
        });
        row.addView(b);
        return row;
    }

    /** Fills the three AI fields from whichever provider is selected. */
    private void loadProviderFields() {
        if (key == null) return;
        String pv = Store.providerId(this);
        key.setText(Store.key(this, pv));
        base.setText(Store.base(this, pv));
        model.setText(Store.model(this, pv));
        key.setHint(com.mira.tester.core.Provider.of(pv).keyHint);
        paintProviderChips();
        refresh();
    }

    private void paintProviderChips() {
        String pv = Store.providerId(this);
        for (java.util.Map.Entry<String, Button> e : providerChips.entrySet()) {
            boolean on = e.getKey().equals(pv);
            e.getValue().setAlpha(on ? 1f : 0.55f);
            e.getValue().setTypeface(null, on ? android.graphics.Typeface.BOLD
                    : android.graphics.Typeface.NORMAL);
        }
    }

    /**
     * Switches provider. What was typed for the provider being left is saved under that provider first, so
     * switching back finds it exactly as it was, and a key pasted for one provider is never sent to another.
     */
    private void selectProvider(String id) {
        if (id == null || id.equals(Store.providerId(this))) return;
        Store.saveKey(this, Store.providerId(this), key.getText().toString());
        Store.saveBase(this, Store.providerId(this), base.getText().toString());
        Store.saveModel(this, Store.providerId(this), model.getText().toString());
        Store.setProvider(this, id);
        models = new java.util.ArrayList<String>();
        loadProviderFields();
        keyStatus.setTextColor(UiKit.TEXT3);
        keyStatus.setText(Store.key(this).trim().length() == 0 ? "No key saved for this provider yet" : "");
        if (Store.key(this).trim().length() > 0) checkKey(true);
    }

    /**
     * The model list, as a picker. The field stays typeable - a provider can add an id before the list
     * catches up - and this is the way to choose without knowing an id. If no list has been fetched yet,
     * tapping this fetches one and opens the picker when it lands.
     */
    private void showModels() {
        if (models.isEmpty()) {
            if (keyCheck.busy()) {
                pendingModels = true;
                Toast.makeText(this, "Fetching the model list...", Toast.LENGTH_SHORT).show();
                return;
            }
            String k = key.getText().toString().trim();
            if (k.length() == 0) {
                Toast.makeText(this, "Add your API key first: the list comes from the provider.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            pendingModels = true;
            checkKey(true);
            return;
        }
        final String[] items = models.toArray(new String[0]);
        String now = model.getText().toString().trim();
        int checked = -1;
        for (int i = 0; i < items.length; i++) if (items[i].equals(now)) checked = i;
        new AlertDialog.Builder(this)
                .setTitle("Models from " + com.mira.tester.core.Provider.of(Store.providerId(this)).label)
                .setSingleChoiceItems(items, checked, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        model.setText(items[which]);
                        save();
                        refresh();
                        d.dismiss();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * Checks the saved key against the chosen provider. It also pulls the model list, so a model that does
     * not exist on this provider is visible before a run rather than in the middle of one.
     */
    /**
     * Checks the saved key against the chosen provider, on a worker thread, and reports back on the UI
     * thread. It never writes settings: save() calls this, so this calling save() was the freeze.
     */
    private void checkKey(final boolean quiet) {
        if (key == null) return;
        final String pv = Store.providerId(this);
        final String k = key.getText().toString().trim();
        if (k.length() == 0) {
            keyStatus.setTextColor(UiKit.TEXT3);
            keyStatus.setText("Not set yet");
            refresh();
            return;
        }
        if (keyCheck.busy()) return;
        checkedKey = k;
        final String b = base.getText().toString().trim();
        final String m = model.getText().toString().trim();
        // The key he pasted is stored before it is checked, so it is the key that runs, and so the screen
        // never says "not set" about a key it is holding.
        Store.saveKey(this, pv, k);
        Store.saveBase(this, pv, b);
        Store.saveModel(this, pv, m);
        com.mira.tester.app.HttpLlm llm = new com.mira.tester.app.HttpLlm(pv, b, k, m);
        keyCheck.start(llm, k, com.mira.tester.core.KeyCheck.DEADLINE_MS,
                new com.mira.tester.core.KeyCheck.Sink() {
                    public void onChecking() {
                        runOnUiThread(new Runnable() {
                            public void run() {
                                keyStatus.setTextColor(UiKit.TEXT3);
                                keyStatus.setText("Checking the key...");
                            }
                        });
                    }

                    public void onResult(final boolean ok, final String reason,
                                         final java.util.List<String> got) {
                        runOnUiThread(new Runnable() {
                            public void run() {
                                if (got != null && !got.isEmpty()) {
                                    models = got;
                                    lastModelError = "";
                                } else if (keyCheck.modelsError().length() > 0) {
                                    lastModelError = keyCheck.modelsError();
                                }
                                if (pendingModels) {
                                    pendingModels = false;
                                    if (!models.isEmpty()) showModels();
                                    else if (lastModelError.length() > 0) {
                                        Toast.makeText(MainActivity.this, lastModelError,
                                                Toast.LENGTH_LONG).show();
                                    }
                                }
                                String now = model.getText().toString().trim();
                                if (ok) {
                                    keyStatus.setTextColor(UiKit.SUCCESS);
                                    keyStatus.setText(got != null && !got.isEmpty() && !got.contains(now)
                                            ? "Key works. \"" + now + "\" is not in this provider's list - tap Models."
                                            : "Key works with " + now);
                                } else if (reason != null && (reason.contains("404")
                                        || reason.toLowerCase(java.util.Locale.US).contains("model"))) {
                                    // A model the provider does not have is not a missing key, and must not
                                    // read like one.
                                    keyStatus.setTextColor(UiKit.WARN);
                                    keyStatus.setText("The provider did not accept the model \"" + now
                                            + "\". Tap Models for the ones it has.");
                                } else {
                                    keyStatus.setTextColor(UiKit.DANGER);
                                    keyStatus.setText(reason);
                                }
                                refresh();
                            }
                        });
                    }
                });
    }

    private void testKey() {
        checkKey(false);
    }

    private void testKeyLegacy() {
        save();
        keyStatus.setTextColor(UiKit.TEXT3);
        keyStatus.setText("Checking...");
        final String b = Store.base(this), k = Store.key(this), m = Store.model(this);
        new Thread(new Runnable() {
            public void run() {
                String msg;
                boolean good;
                try {
                    new HttpLlm(b, k, m).ping();
                    good = true;
                    msg = "Key works with " + m;
                } catch (Exception e) {
                    good = false;
                    msg = e.getMessage() == null ? "Failed" : e.getMessage();
                    if (msg.length() > 90) msg = msg.substring(0, 90) + "...";
                }
                final String fm = msg;
                final boolean fg = good;
                runOnUiThread(new Runnable() {
                    public void run() {
                        keyStatus.setTextColor(fg ? UiKit.SUCCESS : UiKit.DANGER);
                        keyStatus.setText(fm);
                    }
                });
            }
        }).start();
    }

    private void startTest() {
        if (!MiraService.enabled(this)) {
            Toast.makeText(this, "Turn on Mira under Settings > Accessibility first.", Toast.LENGTH_LONG).show();
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception ignored) {
            }
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow display over other apps for Mira first.", Toast.LENGTH_LONG).show();
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (Exception ignored) {
            }
            return;
        }
        if (key.getText().toString().trim().length() == 0) {
            Toast.makeText(this, "Add your API key under AI settings.", Toast.LENGTH_LONG).show();
            key.requestFocus();
            return;
        }
        if (!hasSteps()) {
            // Saying it here, on the screen that owns the steps, beats a run that starts, reads one screen and
            // ends with a sentence that sounds like a finding about the app.
            String why = "No steps loaded - write the steps above, or import a sheet (Choose CSV or paste a "
                    + "link), then press Run my steps.";
            refreshSteps();
            if (stepsInfo != null) {
                stepsInfo.setText(why);
                stepsInfo.setTextColor(UiKit.WARN);
            }
            Toast.makeText(this, why, Toast.LENGTH_LONG).show();
            return;
        }
        save();
        MiraRun.I.reset();
        try {
            startForegroundService(new Intent(this, BubbleService.class));
        } catch (Exception e) {
            Toast.makeText(this, "Could not start the bubble: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Bubble ready. Open "
                + ("chat".equals(mode) ? "your chatbot app" : "the app you want tested")
                + ", then tap the bubble and press Start.", Toast.LENGTH_LONG).show();
        moveTaskToBack(true);
    }
}
