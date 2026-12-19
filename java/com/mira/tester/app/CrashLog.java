package com.mira.tester.app;

import android.content.Context;

import com.mira.tester.core.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The last crash, kept where a person can share it.
 *
 * Nobody is going to run logcat for us, so a crash has to leave a note behind: the stack trace, the version
 * and the last lines of the debug log, written by a plain file write the moment the process is going down.
 * On the next launch the start screen offers it with a share button.
 */
public final class CrashLog {

    private static final String FILE = "crash-last.txt";

    private CrashLog() {
    }

    public static File file(Context c) {
        return new File(c.getFilesDir(), FILE);
    }

    public static boolean exists(Context c) {
        try {
            File f = file(c);
            return f.exists() && f.length() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** Called from the uncaught handler. Nothing here may fail in a way that hides the original crash. */
    public static void write(Context c, Throwable t) {
        if (c == null) return;
        try {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            pw.println("Mira crash");
            pw.println("app: " + c.getPackageName() + " " + MainActivity.version(c));
            pw.println("android: " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT
                    + "), " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
            pw.println("when: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
            pw.println();
            if (t != null) t.printStackTrace(pw);
            pw.println();
            pw.println("--- last lines of the debug log ---");
            String log = Log.text();
            if (log == null) log = "";
            if (log.length() > 6000) log = log.substring(log.length() - 6000);
            pw.println(log);
            pw.flush();
            FileOutputStream out = new FileOutputStream(file(c));
            try {
                out.write(sw.toString().getBytes("UTF-8"));
                out.flush();
            } finally {
                out.close();
            }
        } catch (Throwable ignored) {
            // a crash inside the crash writer must not replace the crash itself
        }
    }

    public static String read(Context c) {
        try {
            File f = file(c);
            if (!f.exists()) return "";
            FileInputStream in = new FileInputStream(f);
            try {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                return new String(bos.toByteArray(), "UTF-8");
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return "";
        }
    }

    /** The one line worth putting on the start screen: what kind of crash it was and where. */
    public static String summary(Context c) {
        String text = read(c);
        if (text.length() == 0) return "";
        String[] lines = text.split("\n");
        String where = "";
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            if (l.startsWith("at com.mira")) {
                where = l;
                break;
            }
        }
        String kind = "";
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i].trim();
            if (l.contains("Exception") || l.contains("Error")) {
                kind = l;
                break;
            }
        }
        if (kind.length() > 140) kind = kind.substring(0, 140) + "...";
        if (where.length() > 140) where = where.substring(0, 140) + "...";
        return kind + (where.length() > 0 ? "\n" + where : "");
    }

    public static void clear(Context c) {
        try {
            File f = file(c);
            if (f.exists()) f.delete();
        } catch (Exception ignored) {
        }
    }
}
