package com.ytdlpstudio;

import java.util.LinkedHashMap;
import java.util.Map;

/** Converts cookies to and from the Netscape cookies.txt format yt-dlp reads. */
final class CookieText {
    static final String HEADER = "# Netscape HTTP Cookie File\n";

    private CookieText() {
    }

    /** "a=1; b=2" → {a:1, b:2}. */
    static Map<String, String> parse(String header) {
        Map<String, String> m = new LinkedHashMap<>();
        if (header == null) return m;
        for (String part : header.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq <= 0) continue;
            m.put(p.substring(0, eq).trim(), p.substring(eq + 1).trim());
        }
        return m;
    }

    /** Expiry 0 marks a session cookie: we don't know the real date, and the site enforces it anyway. */
    static String line(String domain, String name, String value) {
        return domain + "\tTRUE\t/\tTRUE\t0\t" + clean(name) + "\t" + clean(value) + "\n";
    }

    private static String clean(String s) {
        return s.replace("\t", "").replace("\n", "").replace("\r", "");
    }

    /** Keeps only the lines of a cookies.txt that belong to the site. Returns null if there are none. */
    static String filter(String text, Site site) {
        StringBuilder sb = new StringBuilder(HEADER);
        int n = 0;
        for (String raw : text.split("\\r?\\n")) {
            String l = raw.startsWith("#HttpOnly_") ? raw.substring(10) : raw;
            if (l.startsWith("#") || l.trim().isEmpty()) continue;
            String[] f = l.split("\t", -1);
            if (f.length != 7) continue;
            String d = f[0].startsWith(".") ? f[0].substring(1) : f[0];
            if (!site.owns(d.toLowerCase(java.util.Locale.ROOT))) continue;
            sb.append(raw).append('\n');
            n++;
        }
        return n == 0 ? null : sb.toString();
    }
}
