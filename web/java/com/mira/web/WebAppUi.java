package com.mira.web;

import com.mira.tester.audit.AppUi;
import com.mira.tester.audit.El;
import com.mira.tester.audit.Snapshot;
import com.mira.tester.core.Json;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The hands for the web build: the same AppUi the phone implements with the accessibility service, here backed
 * by a headless Chrome at a phone size. Read the page into elements, act on one by index, screenshot it.
 *
 * Nothing above this class knows the difference between a phone screen and a web page.
 */
public final class WebAppUi implements AppUi {

    private final String driver;
    private final int width, height;
    private String startUrl = "";
    private String origin = "";
    private int w = 390, h = 844;

    public WebAppUi(String driverBase, int width, int height) {
        this.driver = driverBase.endsWith("/") ? driverBase.substring(0, driverBase.length() - 1) : driverBase;
        this.width = width;
        this.height = height;
        this.w = width;
        this.h = height;
    }

    public void open(String url) throws Exception {
        startUrl = url;
        origin = originOf(url);
        Map<String, Object> req = new LinkedHashMap<String, Object>();
        req.put("url", url);
        req.put("width", width);
        req.put("height", height);
        Map<String, Object> r = post("/open", req);
        if (!Boolean.TRUE.equals(r.get("ok"))) {
            throw new IllegalStateException("the page did not open: " + Json.str(r, "error", "unknown"));
        }
    }

    public Snapshot read() throws Exception {
        Map<String, Object> r = post("/observe", new LinkedHashMap<String, Object>());
        List<El> els = new ArrayList<El>();
        Object list = r.get("els");
        if (list instanceof List) {
            for (Object o : (List<?>) list) {
                if (!(o instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> e = (Map<String, Object>) o;
                El el = new El(intOf(e, "index"), Json.str(e, "cls", ""), Json.str(e, "id", ""),
                        Json.str(e, "text", ""), Json.str(e, "desc", ""), Json.str(e, "hint", ""),
                        intOf(e, "l"), intOf(e, "t"), intOf(e, "r"), intOf(e, "b"),
                        Json.bool(e, "clickable"), Json.bool(e, "editable"), Json.bool(e, "scrollable"),
                        Json.bool(e, "checkable"), Json.bool(e, "checked"), Json.bool(e, "enabled"),
                        !e.containsKey("visible") || Json.bool(e, "visible"));
                el.region = Json.str(e, "region", "");
                els.add(el);
            }
        }
        w = intOf(r, "width") > 0 ? intOf(r, "width") : width;
        h = intOf(r, "height") > 0 ? intOf(r, "height") : height;
        // On the web the page's own title is the screen's name, exactly as an app's title is on the phone;
        // the address without its query string is the fallback and the report's identifier.
        String title = Json.str(r, "title", "").trim();
        String screen = title.length() > 0 ? title : pathOf(Json.str(r, "screen", startUrl));
        // On the web the site is the app: the origin is the boundary, exactly as the package name is on the
        // phone. A tap that lands on another origin is leaving the product under test, not a new screen of it.
        String at = Json.str(r, "screen", startUrl);
        if (at.startsWith("http")) origin = originOf(at);
        Snapshot snap = new Snapshot(origin.length() > 0 ? origin : "web", screen, w, h, els);
        snap.nameFromDriver = true;
        snap.driverHeading = Json.str(r, "heading", "").trim();
        snap.overlay = Json.str(r, "overlay", "").trim();
        // The web's own identity for a screen state: the address, the page's title, and the controls on it.
        // Text is left out, because live pages rewrite text (counters, rotating banners) without changing.
        snap.key = at + "|" + screen + "|ov:" + snap.overlay;
        snap.driverAddress = pathOf(at);
        return snap;
    }

    static String stateKey(String url, String title, List<El> els) {
        List<String> acts = new ArrayList<String>();
        for (El e : els) {
            if (!e.visible || !(e.clickable || e.editable)) continue;
            acts.add(e.cls + "|" + e.label());
        }
        java.util.Collections.sort(acts);
        StringBuilder b = new StringBuilder(pathOf(url)).append('|').append(title).append('|');
        int n = 0;
        for (String a : acts) {
            if (n++ >= 60) break;
            b.append(a).append(';');
        }
        return b.toString();
    }

    /** The page's address without its query string: a page is the same page after a parameter changes. */
    static String pathOf(String url) {
        if (url == null || url.length() == 0) return "web";
        int q = url.indexOf('?');
        return q > 0 ? url.substring(0, q) : url;
    }

    public boolean tap(int index) throws Exception {
        return act("tap", index, "");
    }

    public boolean type(int index, String text) throws Exception {
        return act("type", index, text);
    }

    public boolean scroll() throws Exception {
        return act("scroll", -1, "");
    }

    public boolean back() throws Exception {
        return act("back", -1, "");
    }

    public boolean toTop() throws Exception {
        return act("top", -1, "");
    }

    private boolean act(String kind, int index, String text) throws Exception {
        Map<String, Object> req = new LinkedHashMap<String, Object>();
        req.put("kind", kind);
        req.put("index", index);
        req.put("text", text);
        Map<String, Object> r = post("/act", req);
        return Boolean.TRUE.equals(r.get("ok"));
    }

    public boolean launch(String pkg) throws Exception {
        if (startUrl.length() == 0) return false;
        open(startUrl);
        return true;
    }

    public String pkg() {
        return origin.length() > 0 ? origin : "web";
    }

    /**
     * The site under test: the registrable domain, which is what a package name is on the phone.
     * A subdomain is part of the same product (app.instinct.com belongs to instinct.com), a different
     * domain is leaving it. Two-label suffixes only: a co.uk style suffix would need a public suffix list.
     */
    public static String originOf(String url) {
        if (url == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^https?://([^/]+)").matcher(url.trim());
        if (!m.find()) return "";
        String host = m.group(1).toLowerCase(java.util.Locale.US);
        int colon = host.indexOf(':');
        if (colon > 0) host = host.substring(0, colon);
        if (host.startsWith("www.")) host = host.substring(4);
        String[] parts = host.split("\\.");
        if (parts.length <= 2) return host;
        String last2 = parts[parts.length - 2] + "." + parts[parts.length - 1];
        String[] twoLabel = {"co.uk", "org.uk", "ac.uk", "co.in", "net.in", "org.in", "co.jp", "com.au",
                "net.au", "com.br", "co.nz", "com.sg", "co.za", "com.mx"};
        for (String t : twoLabel) {
            if (t.equals(last2) && parts.length >= 3) {
                return parts[parts.length - 3] + "." + last2;
            }
        }
        return last2;
    }

    public int screenHeight() {
        return h;
    }

    public int screenWidth() {
        return w;
    }

    /** The last thing on screen, as a PNG, for the live view and the report. */
    public byte[] screenshot() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(driver + "/shot").openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        InputStream in = c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toByteArray();
    }

    public void close() {
        try {
            post("/close", new LinkedHashMap<String, Object>());
        } catch (Exception e) {
            // the browser is going away anyway
        }
    }

    private Map<String, Object> post(String path, Map<String, Object> body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(driver + path).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setRequestProperty("content-type", "application/json");
        byte[] bytes = Json.write(body).getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(bytes.length);
        OutputStream os = c.getOutputStream();
        os.write(bytes);
        os.close();
        InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while (in != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
        if (in != null) in.close();
        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        return Json.parseObject(text);
    }

    private static int intOf(Map<String, Object> m, String k) {
        Object o = m.get(k);
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return (int) Double.parseDouble(String.valueOf(o));
        } catch (Exception e) {
            return 0;
        }
    }
}
