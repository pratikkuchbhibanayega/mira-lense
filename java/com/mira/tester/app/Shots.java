package com.mira.tester.app;

import android.content.Context;
import android.graphics.Bitmap;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * The pictures a run takes: one when a step fails, and one for each screen it passed through.
 *
 * They are kept in a folder per report, so a report and its pictures are always found together, and the names
 * carry the order, whether it is the failing screen, and the step it belongs to. Downscaled on the way in: a
 * full phone screenshot is about ten megabytes and a run can take a dozen.
 */
public final class Shots {

    /** Wide enough to read a label, small enough that a dozen cost nothing. */
    private static final int MAX_WIDTH = 720;

    private Shots() {
    }

    public static File root(Context c) {
        File d = new File(c.getFilesDir(), "shots");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** The folder a report's pictures live in, named after the report without its extension. */
    public static File dirFor(Context c, String reportName) {
        String base = reportName == null ? "run" : reportName.replaceAll("\\.md$", "");
        File d = new File(root(c), base);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /**
     * Saves one picture. The name is ordered so a plain filename sort puts the failing screen first and then
     * the walk in the order it happened: 000-fail-<label>.png, then 001-pass-..., 002-pass-...
     */
    public static String save(Context c, Bitmap shot, File dir, int index, boolean failed, String label) {
        if (shot == null || dir == null) return null;
        try {
            Bitmap small = shot;
            if (shot.getWidth() > MAX_WIDTH) {
                int h = Math.max(1, Math.round(shot.getHeight() * (MAX_WIDTH / (float) shot.getWidth())));
                small = Bitmap.createScaledBitmap(shot, MAX_WIDTH, h, true);
            }
            String name = String.format(java.util.Locale.US, "%03d-%s-%s.png", index,
                    failed ? "fail" : "pass", slug(label));
            File f = new File(dir, name);
            FileOutputStream out = new FileOutputStream(f);
            small.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.close();
            if (small != shot) small.recycle();
            shot.recycle();
            return name;
        } catch (Exception e) {
            return null;
        }
    }

    /** A folder for a run whose report does not have a name yet. */
    public static File newRunDir(Context c) {
        File d = new File(root(c), "run-" + System.currentTimeMillis());
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Renames the run's folder to the report's name, so a report and its pictures are always together. */
    public static void adopt(Context c, File runDir, String reportName) {
        if (runDir == null || reportName == null || reportName.length() == 0) return;
        try {
            File target = new File(root(c), reportName.replaceAll("\\.md$", ""));
            if (target.exists()) return;
            if (!runDir.renameTo(target)) {
                // A different filesystem or a lock: copy the names across so the gallery still finds them.
                target.mkdirs();
                File[] fs = runDir.listFiles();
                if (fs != null) for (File f : fs) f.renameTo(new File(target, f.getName()));
            }
        } catch (Exception ignored) {
        }
    }

    /** Every picture for a report, failing screen first, then the walk in order. */
    public static List<File> forReport(Context c, String reportName) {
        File dir = dirFor(c, reportName);
        File[] files = dir.listFiles();
        List<File> out = new ArrayList<File>();
        if (files == null) return out;
        out.addAll(Arrays.asList(files));
        java.util.Collections.sort(out, new Comparator<File>() {
            public int compare(File a, File b) {
                boolean af = a.getName().contains("-fail-");
                boolean bf = b.getName().contains("-fail-");
                if (af != bf) return af ? -1 : 1;          // the failing screen is pinned first
                return a.getName().compareTo(b.getName());
            }
        });
        return out;
    }

    /** What a picture is of, in words: the step it belongs to. */
    public static String caption(File f) {
        String n = f.getName().replaceAll("\\.png$", "");
        String[] parts = n.split("-", 3);
        String kind = parts.length > 1 && "fail".equals(parts[1]) ? "Stopped here" : "Passed through";
        String label = parts.length > 2 ? parts[2].replace('_', ' ').trim() : "";
        return label.length() == 0 ? kind : kind + " \u00b7 " + label;
    }

    public static String slug(String label) {
        String s = label == null ? "" : label.toLowerCase(java.util.Locale.US)
                .replaceAll("[^a-z0-9]+", "_");
        if (s.length() > 40) s = s.substring(0, 40);
        s = s.replaceAll("^_+|_+$", "");
        return s.length() == 0 ? "screen" : s;
    }
}
