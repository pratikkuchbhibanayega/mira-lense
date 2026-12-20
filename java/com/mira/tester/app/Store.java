package com.mira.tester.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import com.mira.tester.core.RunConfig;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Settings and saved reports. Settings live in SharedPreferences on this device only. */
public final class Store {
    private static final String P = "mira";

    private Store() {
    }

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(P, Context.MODE_PRIVATE);
    }

    public static RunConfig config(Context c) {
        SharedPreferences p = prefs(c);
        RunConfig cfg = new RunConfig();
        boolean lens = Flavor.isLens(c);
        cfg.purpose = p.getString("purpose", Flavor.purposeDefault(lens, cfg.purpose));
        cfg.persona = lens ? "" : p.getString("persona", cfg.persona);
        cfg.extra = lens ? "" : p.getString("extra", "");
        cfg.questions = p.getString("questions", "");
        // 20 is the default from v8.3. A phone that still holds the old default of 12 moves once, so the
        // change reaches an existing install; a number the user picked later is left alone.
        int stored = p.getInt("maxTurns", -1);
        if (stored < 0) cfg.maxTurns = 20;
        else if (stored == 12 && !p.getBoolean("turnsDefault20", false)) cfg.maxTurns = 20;
        else cfg.maxTurns = stored;
        if (!p.getBoolean("turnsDefault20", false)) p.edit().putBoolean("turnsDefault20", true).apply();
        cfg.settleSeconds = p.getInt("settle", 4);
        cfg.botRetries = p.getInt("botRetries", cfg.botRetries);
        cfg.botRetryWaitSeconds = p.getInt("botRetryWait", cfg.botRetryWaitSeconds);
        cfg.aiRetries = p.getInt("aiRetries", cfg.aiRetries);
        cfg.aiRetryWaitSeconds = p.getInt("aiRetryWait", cfg.aiRetryWaitSeconds);
        cfg.inputRetries = p.getInt("inputRetries", cfg.inputRetries);
        cfg.inputRetryWaitSeconds = p.getInt("inputRetryWait", cfg.inputRetryWaitSeconds);
        // One app, one job. The chatbot tester always runs the chatbot; Mira Lens never does.
        cfg.mode = Flavor.modeFor(Flavor.isLens(c), p.getString("mode", Flavor.defaultMode(c)));
        cfg.script = p.getString("script", "");
        cfg.exploreMinutes = p.getInt("exploreMinutes", 10);
        cfg.exploreActions = p.getInt("exploreActions", 60);
        return cfg;
    }

    // ---------- provider and its key ----------
    // A key belongs to a provider. Switching provider switches the key with it, so a key pasted for one
    // provider can never be sent to another. An install from before providers existed keeps working: its
    // single key is read as the Groq key until another provider is chosen.

    public static String providerId(Context c) {
        return com.mira.tester.core.Provider.of(prefs(c).getString("provider", "")).id;
    }

    public static void setProvider(Context c, String id) {
        prefs(c).edit().putString("provider", com.mira.tester.core.Provider.of(id).id).apply();
    }

    public static String key(Context c) { return key(c, providerId(c)); }

    /** The key saved for one provider, falling back to the single key older installs carry. */
    public static String key(Context c, String providerId) {
        SharedPreferences p = prefs(c);
        String k = p.getString("key." + com.mira.tester.core.Provider.of(providerId).id, null);
        if (k != null) return k;
        if (com.mira.tester.core.Provider.GROQ.equals(com.mira.tester.core.Provider.of(providerId).id)) {
            return p.getString("key", "");
        }
        return "";
    }

    public static void saveKey(Context c, String providerId, String key) {
        prefs(c).edit().putString("key." + com.mira.tester.core.Provider.of(providerId).id,
                key == null ? "" : key.trim()).apply();
    }

    /** Where a sheet run posts its results, and the token his Apps Script expects. Empty means no write-back. */
    public static String sheetLogUrl(Context c) { return prefs(c).getString("sheetLogUrl", ""); }

    public static void saveSheetLogUrl(Context c, String url) {
        prefs(c).edit().putString("sheetLogUrl", url == null ? "" : url.trim()).apply();
    }

    public static String sheetLogToken(Context c) { return prefs(c).getString("sheetLogToken", ""); }

    public static void saveSheetLogToken(Context c, String token) {
        prefs(c).edit().putString("sheetLogToken", token == null ? "" : token.trim()).apply();
    }

    /** The last run already written back, so one run never writes its column twice. */
    public static String lastSheetRunId(Context c) { return prefs(c).getString("lastSheetRunId", ""); }

    public static void saveLastSheetRunId(Context c, String runId) {
        prefs(c).edit().putString("lastSheetRunId", runId == null ? "" : runId).apply();
    }

    public static String mode(Context c) { return prefs(c).getString("mode", "chat"); }

    public static String script(Context c) { return prefs(c).getString("script", ""); }

    /** The test-case sheet last imported, as the CSV text itself. Kept on the phone, never uploaded. */
    public static String casesCsv(Context c) { return prefs(c).getString("casesCsv", ""); }
    /**
     * The steps a script run follows: what he typed, and when nothing was typed, the imported sheet's rows in
     * order. The setup screen's count and the run both read this, so the number on screen is the number that
     * runs. Before this, an import filled one store and "Run my steps" read another: thirteen steps were counted
     * on the setup screen and the run started with an empty script.
     */
    public static String scriptOrSheet(Context c) {
        String typed = script(c);
        if (typed != null && typed.trim().length() > 0) return typed;
        StringBuilder b = new StringBuilder();
        for (String line : com.mira.tester.audit.Cases.flowLines(casesCsv(c))) b.append(line).append('\n');
        return b.toString();
    }

    /**
     * The steps a run follows, read the way they were written.
     *
     * A sheet cell is one step and its commas are part of the words: "tap Think, Act, Feel Better" is one row
     * and one tap. The typed box is one step per line, or a semicolon between steps.
     */
    public static com.mira.tester.audit.Script scriptForRun(Context c) {
        String typed = script(c);
        if (typed != null && typed.trim().length() > 0) return com.mira.tester.audit.Script.parse(typed);
        return com.mira.tester.audit.Cases.flow(casesCsv(c));
    }

    /** True when those steps come from the imported sheet rather than the typed box. */
    public static boolean stepsFromSheet(Context c) {
        String typed = script(c);
        return (typed == null || typed.trim().length() == 0)
                && !com.mira.tester.audit.Cases.parse(casesCsv(c)).isEmpty();
    }



    public static void saveCasesCsv(Context c, String csv) {
        prefs(c).edit().putString("casesCsv", csv == null ? "" : csv).apply();
    }

    /** Where the sheet came from, so the screen can say it: a file name, or the link that was fetched. */
    public static String casesSource(Context c) { return prefs(c).getString("casesSource", ""); }

    public static void saveCasesSource(Context c, String source) {
        prefs(c).edit().putString("casesSource", source == null ? "" : source).apply();
    }

    public static void saveMode(Context c, String mode, String script) {
        prefs(c).edit().putString("mode", mode).putString("script", script).apply();
    }

    /** Whether one setup section is unfolded. Remembered so the screen reopens as it was left. */
    public static boolean sectionOpen(Context c, String id) {
        return prefs(c).getBoolean(com.mira.tester.core.Sections.key(id),
                com.mira.tester.core.Sections.openByDefault());
    }

    public static void setSectionOpen(Context c, String id, boolean open) {
        prefs(c).edit().putBoolean(com.mira.tester.core.Sections.key(id), open).apply();
    }

    public static String base(Context c) { return base(c, providerId(c)); }

    public static String base(Context c, String providerId) {
        com.mira.tester.core.Provider pv = com.mira.tester.core.Provider.of(providerId);
        return prefs(c).getString("base." + pv.id, pv.base);
    }

    public static void saveBase(Context c, String providerId, String base) {
        com.mira.tester.core.Provider pv = com.mira.tester.core.Provider.of(providerId);
        prefs(c).edit().putString("base." + pv.id,
                base == null || base.trim().length() == 0 ? pv.base : base.trim()).apply();
    }

    public static String model(Context c) { return model(c, providerId(c)); }

    public static String model(Context c, String providerId) {
        com.mira.tester.core.Provider pv = com.mira.tester.core.Provider.of(providerId);
        return prefs(c).getString("model." + pv.id, pv.model);
    }

    public static void saveModel(Context c, String providerId, String model) {
        com.mira.tester.core.Provider pv = com.mira.tester.core.Provider.of(providerId);
        prefs(c).edit().putString("model." + pv.id,
                model == null || model.trim().length() == 0 ? pv.model : model.trim()).apply();
    }

    public static void save(Context c, RunConfig cfg, String key, String base, String model) {
        prefs(c).edit()
                .putString("purpose", cfg.purpose)
                .putString("persona", cfg.persona)
                .putString("extra", cfg.extra)
                .putString("questions", cfg.questions)
                .putInt("maxTurns", cfg.maxTurns)
                .putInt("settle", cfg.settleSeconds)
                .putInt("botRetries", cfg.botRetries)
                .putInt("botRetryWait", cfg.botRetryWaitSeconds)
                .putInt("aiRetries", cfg.aiRetries)
                .putInt("aiRetryWait", cfg.aiRetryWaitSeconds)
                .putInt("inputRetries", cfg.inputRetries)
                .putInt("inputRetryWait", cfg.inputRetryWaitSeconds)
                .apply();
        // The three AI settings belong to the provider that is selected right now.
        String pv = providerId(c);
        saveKey(c, pv, key);
        saveBase(c, pv, base);
        saveModel(c, pv, model);
    }

    // ---------- reports ----------

    public static File reportDir(Context c) {
        File d = new File(c.getFilesDir(), "reports");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static String stamp() {
        return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
    }

    /** The step log for one run, kept next to the reports so it can be shared later. */
    /** The newest logs kept on the phone: old ones are deleted, so a long day of runs cannot fill it. */
    private static final int KEEP_LOGS = 20;

    public static String saveLog(Context c, String text) {
        String name = "mira-log-" + stamp() + ".txt";
        try {
            prune(c, "mira-log-", KEEP_LOGS);
            File f = new File(reportDir(c), name);
            FileOutputStream out = new FileOutputStream(f);
            out.write(text.getBytes("UTF-8"));
            out.close();
            return f.getName();
        } catch (Exception e) {
            return null;
        }
    }

    /** Keeps only the newest {@code keep} files whose names start with the prefix. */
    private static void prune(Context c, String prefix, int keep) {
        try {
            File[] fs = reportDir(c).listFiles();
            if (fs == null) return;
            List<String> names = new ArrayList<String>();
            for (File f : fs) if (f.getName().startsWith(prefix)) names.add(f.getName());
            if (names.size() <= keep) return;
            String[] arr = names.toArray(new String[0]);
            Arrays.sort(arr);
            for (int i = 0; i < arr.length - keep; i++) {
                File old = new File(reportDir(c), arr[i]);
                if (!old.delete()) {
                    com.mira.tester.core.Log.add("storage: could not delete the old log " + arr[i]);
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static String saveReport(Context c, String markdown) {
        return saveReport(c, markdown, null);
    }

    /**
     * Writes the report. A continued conversation passes the name it already has, so the run keeps one report
     * file that is rewritten as it pauses and ends, instead of a second file per tap.
     */
    public static String saveReport(Context c, String markdown, String existingName) {
        String name = existingName != null && existingName.trim().length() > 0
                ? existingName.trim() : "mira-report-" + stamp() + ".md";
        try {
            File f = new File(reportDir(c), name);
            FileOutputStream out = new FileOutputStream(f);
            out.write(markdown.getBytes("UTF-8"));
            out.close();
            return f.getName();
        } catch (Exception e) {
            return null;
        }
    }

    /** The results CSV that sits beside a case report, same name, .csv instead of .md. */
    public static String saveResults(Context c, String reportName, String csv) {
        String name = reportName == null ? "mira-results.csv"
                : reportName.replaceAll("\\.md$", "") + ".csv";
        try {
            File f = new File(reportDir(c), name);
            FileOutputStream out = new FileOutputStream(f);
            out.write(csv.getBytes("UTF-8"));
            out.close();
            return name;
        } catch (Exception e) {
            return null;
        }
    }

    public static String readReport(Context c, String name) {
        try {
            File f = new File(reportDir(c), name);
            byte[] b = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int off = 0;
            while (off < b.length) {
                int r = in.read(b, off, b.length - off);
                if (r < 0) break;
                off += r;
            }
            in.close();
            return new String(b, 0, off, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    public static List<String> listReports(Context c) {
        File[] fs = reportDir(c).listFiles();
        List<String> names = new ArrayList<String>();
        if (fs != null) for (File f : fs) if (f.getName().endsWith(".md")) names.add(f.getName());
        String[] arr = names.toArray(new String[0]);
        Arrays.sort(arr, new Comparator<String>() {
            public int compare(String a, String b) { return b.compareTo(a); }
        });
        return new ArrayList<String>(Arrays.asList(arr));
    }

    public static boolean deleteReport(Context c, String name) {
        try {
            File f = new File(reportDir(c), name);
            boolean gone = f.exists() && f.delete();
            deleteShots(c, name);      // a deleted report must not leave its screenshots behind
            return gone;
        } catch (Exception e) {
            return false;
        }
    }

    /** Removes the pictures that belong to one report. */
    public static void deleteShots(Context c, String reportName) {
        try {
            File dir = new File(Shots.root(c), reportName.replaceAll("\\.md$", ""));
            File[] fs = dir.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            dir.delete();
        } catch (Exception ignored) {
        }
    }

    /** Deletes every saved report on this phone. Returns how many went. */
    public static int clearReports(Context c) {
        int n = 0;
        File[] fs = reportDir(c).listFiles();
        if (fs != null) for (File f : fs) {
            if (f.getName().endsWith(".md") && f.delete()) {
                deleteShots(c, f.getName());
                n++;
            }
        }
        return n;
    }

    /** Copies the report into the phone's Downloads folder so it can be opened or mailed. */
    public static String exportToDownloads(Context c, String name, String markdown) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, "text/markdown");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                ContentResolver cr = c.getContentResolver();
                Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return null;
                OutputStream os = cr.openOutputStream(uri);
                os.write(markdown.getBytes("UTF-8"));
                os.close();
                return "Downloads/" + name;
            }
            File f = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), name);
            FileOutputStream os = new FileOutputStream(f);
            os.write(markdown.getBytes("UTF-8"));
            os.close();
            return f.getAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }
}
