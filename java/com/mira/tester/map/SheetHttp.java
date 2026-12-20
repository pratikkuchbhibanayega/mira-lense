package com.mira.tester.map;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * The post as his Apps Script actually answers it.
 *
 * A Google Apps Script web app answers a POST with 302 and a Location on script.googleusercontent.com, and the
 * JSON is only at that Location. A client that stops at the first response gets nothing back, and a client that
 * lets the HTTP library follow the 302 itself turns the POST into a GET and loses the body. So the hop is done
 * by hand: POST, read the Location, then GET it, and read the JSON from there.
 */
public final class SheetHttp {

    private SheetHttp() {
    }

    public static SheetLog.Poster poster() {
        return new SheetLog.Poster() {
            public String post(String url, String body, int timeoutMs) throws Exception {
                return send(url, body, timeoutMs);
            }
        };
    }

    static String send(String url, String body, int timeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(Math.min(timeoutMs, 15000));
        c.setReadTimeout(timeoutMs);
        c.setInstanceFollowRedirects(false);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        OutputStream out = c.getOutputStream();
        out.write(body.getBytes("UTF-8"));
        out.close();
        int code = c.getResponseCode();
        if (code / 100 == 2) return read(c.getInputStream());
        if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
            String to = c.getHeaderField("Location");
            if (to == null || to.length() == 0) throw new Exception("the script redirected without a Location");
            String again = read(get(to, timeoutMs));
            if (again.length() > 0) return again;
            // Some deployments answer the redirect target only once; the redirect itself is not an error.
            return "";
        }
        String why = read(c.getErrorStream());
        throw new Exception("the script answered HTTP " + code + (why.length() == 0 ? "" : " - " + first(why)));
    }

    private static InputStream get(String url, int timeoutMs) throws Exception {
        HttpURLConnection g = (HttpURLConnection) new URL(url).openConnection();
        g.setRequestMethod("GET");
        g.setConnectTimeout(Math.min(timeoutMs, 15000));
        g.setReadTimeout(timeoutMs);
        g.setInstanceFollowRedirects(false);
        int code = g.getResponseCode();
        if (code / 100 != 2) {
            String why = read(g.getErrorStream());
            throw new Exception("the script's answer could not be read (HTTP " + code + ")"
                    + (why.length() == 0 ? "" : " - " + first(why)));
        }
        return g.getInputStream();
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
        in.close();
        return new String(buf.toByteArray(), "UTF-8");
    }

    private static String first(String s) {
        String t = s == null ? "" : s.replace('\n', ' ').trim();
        return t.length() <= 120 ? t : t.substring(0, 119) + "\u2026";
    }
}
