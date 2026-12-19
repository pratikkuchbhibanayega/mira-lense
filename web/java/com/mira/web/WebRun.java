package com.mira.web;

import com.mira.tester.audit.Understand;
import com.mira.tester.app.HttpLlm;
import com.mira.tester.core.Llm;
import com.mira.tester.core.Log;
import com.mira.tester.core.RunConfig;
import com.mira.tester.map.MapReport;
import com.mira.tester.map.ModelStrategy;
import com.mira.tester.map.Strategy;
import com.mira.tester.map.Tester;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * One web run from the command line: open the page at a phone size, test it with the same brain the phone app
 * uses, write the report and a screenshot. This is the headless path; the panel drives the same class.
 */
public final class WebRun {

    public static void main(String[] args) throws Exception {
        String url = args.length > 0 ? args[0] : "https://example.com";
        int minutes = args.length > 1 ? Integer.parseInt(args[1]) : 4;
        String outDir = args.length > 2 ? args[2] : "/tmp/mira-web/runs";
        int maxActions = args.length > 3 ? Integer.parseInt(args[3]) : 25;

        String driver = System.getenv("MIRA_DRIVER") == null ? "http://127.0.0.1:7777" : System.getenv("MIRA_DRIVER");
        WebAppUi ui = new WebAppUi(driver, 390, 844);
        String key = System.getenv("MIRA_KEY") == null ? "" : System.getenv("MIRA_KEY");
        String base = System.getenv("MIRA_BASE") == null ? "https://api.groq.com/openai/v1" : System.getenv("MIRA_BASE");
        String model = System.getenv("MIRA_MODEL") == null ? "openai/gpt-oss-120b" : System.getenv("MIRA_MODEL");
        boolean stand = key.length() == 0;
        Llm llm = stand ? new StubLlm() : new HttpLlm(base, key, model);

        Log.clear();
        Log.add("mode: explore (web) \u00b7 " + url + " \u00b7 390x844 \u00b7 " + minutes + " min \u00b7 model "
                + (stand ? "STAND-IN (no key configured)" : model));

        ui.open(url);
        Strategy strategy = new ModelStrategy(llm, hostOf(url));
        Tester t = new Tester(ui, strategy, WebAppUi.originOf(url), new Tester.Listener() {
            public void status(String text) {
                System.out.println("[status] " + text);
            }

            public void log(String kind, String text) {
            }
        });
        t.llm = llm;
        t.appName = hostOf(url);
        t.budgetMs = Math.max(1, minutes) * 60000L;
        t.maxTransitions = maxActions;
        t.settleMs = 800;
        t.stillMs = 300;
        t.launchSettleMs = 800;
        t.run();

        File dir = new File(outDir);
        dir.mkdirs();
        String slug = slugOf(url);
        byte[] png = ui.screenshot();
        FileOutputStream fos = new FileOutputStream(new File(dir, slug + ".png"));
        fos.write(png);
        fos.close();
        String report = MapReport.build(t, hostOf(url), false, null);
        Files.write(Paths.get(dir.getAbsolutePath(), slug + ".md"), report.getBytes(StandardCharsets.UTF_8));
        Files.write(Paths.get(dir.getAbsolutePath(), slug + ".log"), Log.text().getBytes(StandardCharsets.UTF_8));
        System.out.println("END " + t.endKind + " \u00b7 " + t.endReason);
        System.out.println("NODES " + t.map.nodes().size() + " EDGES " + t.map.edges().size()
                + " PAUSED " + t.helpNeeded + (t.helpNeeded ? " \u00b7 " + t.helpReason : ""));
        System.out.println("REPORT " + dir.getAbsolutePath() + "/" + slug + ".md");
        System.out.println("SHOT " + dir.getAbsolutePath() + "/" + slug + ".png");
        ui.close();
    }

    static String hostOf(String url) {
        String s = url.replaceFirst("^https?://", "");
        int slash = s.indexOf('/');
        return slash > 0 ? s.substring(0, slash) : s;
    }

    static String slugOf(String url) {
        return hostOf(url).replaceAll("[^a-zA-Z0-9]+", "-");
    }
}
