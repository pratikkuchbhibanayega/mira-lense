package com.mira.tester.app;

import android.graphics.Bitmap;

import com.mira.tester.audit.Eye;
import com.mira.tester.audit.Seen;
import com.mira.tester.core.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * The screen read as a picture, on the phone, with no network and no upload.
 *
 * The model is inside the app (bundled ML Kit text recognition, Latin script), so this works with the phone in
 * flight mode. It is only ever asked when the accessibility tree has nothing that matches the step: the tree is
 * exact, a picture is a guess with evidence.
 *
 * Every failure here is survivable on purpose. If the model cannot load, the screenshot fails, or the OCR
 * throws, this returns null once and stops trying: the run then reports that the control was in neither,
 * which is honest, instead of dying on a screen that is otherwise fine.
 */
final class Ocr implements Eye {

    /** Set when the model or the screenshot path failed, so a broken phone is asked once, not on every step. */
    private static volatile boolean unavailable = false;
    private static volatile String whyUnavailable = "";

    private final MiraService svc;

    Ocr(MiraService svc) {
        this.svc = svc;
    }

    private static volatile boolean said = false;

    /** What the reader found at start-up, by name: a missing class is one named line, not a stack trace. */
    private static void say() {
        if (said) return;
        said = true;
        Log.add("picture: text reader " + have("com.google.mlkit.vision.text.TextRecognition")
                + ", latin model " + have("com.google.mlkit.vision.text.bundled.common.BundledTextRecognizerCreator")
                + ", transport " + have("com.google.android.datatransport.runtime.dagger.internal.Factory")
                + ", inject " + have("javax.inject.Provider"));
    }

    private static String have(String cls) {
        try {
            Class.forName(cls);
            return "present";
        } catch (Throwable t) {
            return "MISSING (" + cls + ": " + t.getClass().getSimpleName() + ")";
        }
    }

    public List<Seen> look() {
        if (unavailable || svc == null) return null;
        say();
        Bitmap bmp = null;
        try {
            // The pacing and the retry on the platform's interval error live in screenshot(), behind one
            // gate, so the report pictures and this reader cannot collide.
            bmp = new AndroidAppUi().screenshot();
        } catch (Throwable t) {
            note("the screenshot could not be taken", t);
            return null;
        }
        if (bmp == null) {
            note("this phone gives no screenshot to an accessibility service", null);
            return null;
        }
        try {
            List<Seen> out = read(bmp);
            if (out == null) return null;
            Log.add("picture: " + out.size() + " lines of text read from the screen");
            return out;
        } catch (Throwable t) {
            note("the on-device text reader failed", t);
            return null;
        } finally {
            try {
                bmp.recycle();
            } catch (Exception ignored) {
            }
        }
    }

    private static List<Seen> read(Bitmap bmp) throws Exception {
        com.google.mlkit.vision.common.InputImage img =
                com.google.mlkit.vision.common.InputImage.fromBitmap(bmp, 0);
        com.google.mlkit.vision.text.TextRecognizer reader =
                com.google.mlkit.vision.text.TextRecognition.getClient(
                        com.google.mlkit.vision.text.latin.TextRecognizerOptions.DEFAULT_OPTIONS);
        com.google.android.gms.tasks.Task<com.google.mlkit.vision.text.Text> task = reader.process(img);
        com.google.mlkit.vision.text.Text text = com.google.android.gms.tasks.Tasks.await(task, 15,
                TimeUnit.SECONDS);
        List<Seen> out = new ArrayList<Seen>();
        if (text == null) return out;
        for (com.google.mlkit.vision.text.Text.TextBlock block : text.getTextBlocks()) {
            for (com.google.mlkit.vision.text.Text.Line line : block.getLines()) {
                android.graphics.Rect box = line.getBoundingBox();
                if (box == null) continue;
                out.add(new Seen(line.getText(), box.left, box.top, box.right, box.bottom));
            }
        }
        return out;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private static void note(String what, Throwable t) {
        unavailable = true;
        whyUnavailable = what + (t == null ? "" : " (" + chain(t) + ")");
        Log.add("picture: no picture reading on this phone - " + whyUnavailable
                + ". The run goes on with the tree only, and it will not be asked again this session.");
    }

    /**
     * The whole cause chain, named, not just the top exception.
     *
     * "Failed to init text recognizer" is ML Kit's wrapper; the reason it failed is one or two causes down, and
     * a log that stops at the wrapper costs a round trip with his phone every time.
     */
    static String chain(Throwable t) {
        StringBuilder b = new StringBuilder();
        Throwable c = t;
        int depth = 0;
        while (c != null && depth < 6) {
            if (b.length() > 0) b.append(" <- ");
            b.append(c.getClass().getSimpleName());
            if (c.getMessage() != null && c.getMessage().length() > 0) b.append(": ").append(c.getMessage());
            c = c.getCause() == c ? null : c.getCause();
            depth++;
        }
        return b.toString();
    }
}
