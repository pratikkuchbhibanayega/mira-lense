package com.mira.web;

import com.mira.tester.core.Log;
import com.mira.tester.map.MapReport;
import com.mira.tester.map.ModelStrategy;
import com.mira.tester.map.Tester;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;

/**
 * The panel: the same run the phone shows in its bubble, in a browser. Start a page, watch the live view and
 * the log, press Continue when Mira needs a person, then read the mind map.
 */
public final class WebPanel {

    private static volatile Tester tester;
    private static volatile WebAppUi ui;
    private static volatile String problem = "";
    private static volatile String target = "";
    private static volatile boolean running = false;

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        s.createContext("/", WebPanel::index);
        s.createContext("/start", WebPanel::start);
        s.createContext("/continue", WebPanel::resume);
        s.createContext("/state", WebPanel::state);
        s.createContext("/shot", WebPanel::shot);
        s.createContext("/report", WebPanel::report);
        s.createContext("/map", WebPanel::map);
        s.setExecutor(Executors.newFixedThreadPool(4));
        s.start();
        System.out.println("panel on http://127.0.0.1:" + port);
    }

    private static void index(HttpExchange x) throws java.io.IOException {
        send(x, 200, "text/html; charset=utf-8", PAGE.getBytes(StandardCharsets.UTF_8));
    }

    private static void start(HttpExchange x) throws java.io.IOException {
        if (running) {
            send(x, 409, "text/plain", "a run is already going".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String q = x.getRequestURI().getQuery();
        String url = param(q, "url", "");
        int minutes = Integer.parseInt(param(q, "minutes", "5"));
        int actions = Integer.parseInt(param(q, "actions", "40"));
        if (!url.startsWith("http")) url = "https://" + url;
        final String startUrl = url;
        target = WebRun.hostOf(url);
        problem = "";
        Log.clear();
        Log.add("mode: explore (web) \u00b7 " + url + " \u00b7 390x844 \u00b7 " + minutes + " min \u00b7 model "
                + (System.getenv("MIRA_KEY") == null ? "STAND-IN (no key configured)" : System.getenv("MIRA_MODEL")));
        WebAppUi u = new WebAppUi(System.getenv("MIRA_DRIVER") == null ? "http://127.0.0.1:7777"
                : System.getenv("MIRA_DRIVER"), 390, 844);
        com.mira.tester.core.Llm llm = System.getenv("MIRA_KEY") == null
                ? new StubLlm()
                : new com.mira.tester.app.HttpLlm(
                        System.getenv("MIRA_BASE") == null ? "https://api.groq.com/openai/v1"
                                : System.getenv("MIRA_BASE"),
                        System.getenv("MIRA_KEY"),
                        System.getenv("MIRA_MODEL") == null ? "openai/gpt-oss-120b" : System.getenv("MIRA_MODEL"));
        Tester t = new Tester(u, new ModelStrategy(llm, target), WebAppUi.originOf(url), new Tester.Listener() {
            public void status(String text) {
            }

            public void log(String kind, String text) {
            }
        });
        t.llm = llm;
        t.appName = target;
        t.budgetMs = Math.max(1, minutes) * 60000L;
        t.maxTransitions = Math.max(3, actions);
        t.settleMs = 800;
        t.stillMs = 300;
        t.launchSettleMs = 800;
        ui = u;
        tester = t;
        running = true;
        send(x, 200, "text/plain", "started".getBytes(StandardCharsets.UTF_8));
        Thread th = new Thread(new Runnable() {
            public void run() {
                try {
                    u.open(startUrl);
                    t.run();
                } catch (Exception e) {
                    problem = e.getMessage() == null ? e.toString() : e.getMessage();
                } finally {
                    running = false;
                }
            }
        });
        th.setDaemon(true);
        th.start();
    }

    private static void resume(HttpExchange x) throws java.io.IOException {
        Tester t = tester;
        if (t == null || !t.helpNeeded) {
            send(x, 409, "text/plain", "nothing is waiting for you".getBytes(StandardCharsets.UTF_8));
            return;
        }
        t.resumePlanner();
        running = true;
        send(x, 200, "text/plain", "continuing".getBytes(StandardCharsets.UTF_8));
        Thread th = new Thread(new Runnable() {
            public void run() {
                try {
                    t.run(false);
                } catch (Exception e) {
                    problem = e.getMessage() == null ? e.toString() : e.getMessage();
                } finally {
                    running = false;
                }
            }
        });
        th.setDaemon(true);
        th.start();
    }

    private static void state(HttpExchange x) throws java.io.IOException {
        Tester t = tester;
        StringBuilder b = new StringBuilder();
        b.append("{\"running\":").append(running);
        b.append(",\"paused\":").append(t != null && t.helpNeeded);
        b.append(",\"phase\":\"").append(esc(t == null ? "not started" : t.phase())).append('"');
        b.append(",\"shortPhase\":\"").append(esc(t == null ? "not started" : t.phaseShort())).append('"');
        b.append(",\"help\":\"").append(esc(t == null ? "" : t.helpReason)).append('"');
        b.append(",\"ended\":\"").append(esc(t == null ? "" : t.endReason)).append('"');
        b.append(",\"problem\":\"").append(esc(problem)).append('"');
        b.append(",\"target\":\"").append(esc(target)).append('"');
        b.append(",\"nodes\":").append(t == null ? 0 : t.map.nodes().size());
        b.append(",\"edges\":").append(t == null ? 0 : t.map.edges().size());
        b.append(",\"log\":[");
        List<String> lines = Log.snapshot();
        int from = Math.max(0, lines.size() - 40);
        boolean first = true;
        for (int i = from; i < lines.size(); i++) {
            if (!first) b.append(',');
            first = false;
            b.append('"').append(esc(lines.get(i))).append('"');
        }
        b.append("]}");
        send(x, 200, "application/json", b.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void shot(HttpExchange x) throws java.io.IOException {
        WebAppUi u = ui;
        if (u == null) {
            send(x, 404, "text/plain", "no page".getBytes(StandardCharsets.UTF_8));
            return;
        }
        try {
            send(x, 200, "image/png", u.screenshot());
        } catch (Exception e) {
            send(x, 404, "text/plain", ("no picture: " + e.getMessage()).getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void report(HttpExchange x) throws java.io.IOException {
        Tester t = tester;
        String md = t == null ? "no run yet" : MapReport.build(t, target, false, null);
        String html = "<!doctype html><meta charset=utf-8><title>Mira Lens report</title>"
                + "<style>body{background:#111;color:#eee;font:15px/1.5 ui-monospace,monospace;padding:24px}"
                + "pre{white-space:pre-wrap}</style><pre>" + html(md) + "</pre>";
        send(x, 200, "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
    }

    private static void map(HttpExchange x) throws java.io.IOException {
        Tester t = tester;
        String html = t == null ? "<p>no run yet</p>" : WebMap.html(t, target);
        send(x, 200, "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
    }

    private static String param(String query, String key, String dflt) {
        if (query == null) return dflt;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq < 0) continue;
            if (pair.substring(0, eq).equals(key)) {
                try {
                    return java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                } catch (Exception e) {
                    return pair.substring(eq + 1);
                }
            }
        }
        return dflt;
    }

    private static String html(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
    }

    private static void send(HttpExchange x, int code, String type, byte[] body) throws java.io.IOException {
        x.getResponseHeaders().set("content-type", type);
        x.sendResponseHeaders(code, body.length);
        OutputStream os = x.getResponseBody();
        os.write(body);
        os.close();
    }

    private static final String PAGE = "<!doctype html><html><head><meta charset=utf-8>"
            + "<meta name=viewport content='width=device-width,initial-scale=1'>"
            + "<title>Mira Lens for the web</title><style>"
            + "body{margin:0;background:#0e0e10;color:#ececf1;font:14px/1.5 -apple-system,Segoe UI,Roboto,sans-serif}"
            + "header{padding:14px 18px;border-bottom:1px solid #26262b;display:flex;gap:10px;align-items:center;flex-wrap:wrap}"
            + "h1{font-size:15px;margin:0 12px 0 0;font-weight:600;letter-spacing:.2px}"
            + "input{background:#1a1a1f;border:1px solid #2e2e35;color:#ececf1;border-radius:8px;padding:8px 10px;font-size:13px}"
            + "input#url{width:260px}input#min{width:60px}input#act{width:60px}"
            + "button{background:#3b2f2a;border:1px solid #5a463d;color:#f3e9e2;border-radius:8px;padding:8px 14px;font-size:13px;cursor:pointer}"
            + "button:disabled{opacity:.45;cursor:default}"
            + "button#go{background:#5a463d;border-color:#7d6255}"
            + "main{display:flex;gap:18px;padding:18px;align-items:flex-start;flex-wrap:wrap}"
            + ".phone{width:300px;flex:0 0 auto}.phone img{width:300px;border-radius:18px;border:1px solid #2b2b31;background:#000}"
            + ".side{flex:1 1 420px;min-width:320px}"
            + "#status{font-size:13px;color:#b9b9c3;margin-bottom:8px;white-space:pre-wrap}"
            + "#help{display:none;background:#2a2118;border:1px solid #6b4f34;color:#ffd9a8;padding:10px 12px;border-radius:10px;margin-bottom:10px;font-size:13px}"
            + "#log{background:#141418;border:1px solid #24242a;border-radius:10px;padding:10px;height:300px;overflow:auto;"
            + "font:12px/1.5 ui-monospace,SFMono-Regular,monospace;color:#c9c9d3;white-space:pre-wrap}"
            + "a{color:#e8c9a0}"
            + "</style></head><body>"
            + "<header><h1>Mira Lens for the web</h1>"
            + "<input id=url placeholder='site to test' value='https://instinct.com'>"
            + "<input id=min value=5 title='minutes'><input id=act value=40 title='actions'>"
            + "<button id=go>Start</button><button id=cont disabled>Continue</button>"
            + "<a href='/map' target=_blank>mind map</a> <a href='/report' target=_blank>report</a></header>"
            + "<main><div class=phone><img id=shot alt='the page Mira is looking at'></div>"
            + "<div class=side><div id=status>not started</div><div id=help></div><div id=log></div></div></main>"
            + "<script>"
            + "const $=s=>document.querySelector(s);let n=0;"
            + "async function tick(){try{const r=await fetch('/state');const s=await r.json();"
            + "$('#status').textContent=(s.target?('testing '+s.target+'  '):'')+s.phase+'  \\u00b7 '+s.nodes+' screens, '+s.edges+' transitions'"
            + "+(s.ended?('\\nstopped: '+s.ended):'')+(s.problem?('\\nerror: '+s.problem):'');"
            + "$('#cont').disabled=!s.paused;const h=$('#help');"
            + "if(s.paused){h.style.display='block';h.textContent=s.help}else{h.style.display='none'}"
            + "const l=$('#log');const atEnd=l.scrollTop+l.clientHeight>=l.scrollHeight-20;"
            + "l.textContent=(s.log||[]).join('\\n');if(atEnd)l.scrollTop=l.scrollHeight;"
            + "$('#go').disabled=s.running;}catch(e){}}"
            + "setInterval(tick,1200);tick();"
            + "setInterval(()=>{const i=$('#shot');i.src='/shot?n='+(n++)},1500);"
            + "$('#go').onclick=()=>{fetch('/start?url='+encodeURIComponent($('#url').value)+'&minutes='+$('#min').value"
            + "+'&actions='+$('#act').value)};"
            + "$('#cont').onclick=()=>{fetch('/continue')};"
            + "</script></body></html>";
}
