package com.ytdlpstudio;

import android.content.Context;
import android.net.Uri;
import android.webkit.CookieManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Saved website logins: one cookies file per site, kept in private storage that is never backed up. */
final class Accounts {
    private Accounts() {
    }

    private static File dir(Context c) {
        File d = new File(c.getNoBackupFilesDir(), "logins");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    static File file(Context c, Site s) {
        return new File(dir(c), s.key + ".txt");
    }

    static boolean has(Context c, Site s) {
        return s != null && file(c, s).isFile();
    }

    static boolean signedIn(Context c, String url) {
        return has(c, Site.of(url));
    }

    static List<Site> list(Context c) {
        List<Site> out = new ArrayList<>();
        String[] names = dir(c).list();
        if (names != null) {
            java.util.Arrays.sort(names);
            for (String n : names) if (n.endsWith(".txt")) out.add(Site.byKey(n.substring(0, n.length() - 4)));
        }
        return out;
    }

    /** True/false when the site has a known sign-in cookie, null when we can't tell. */
    static Boolean webViewSignedIn(Site s) {
        if (s.auth.length == 0) return null;
        CookieManager cm = CookieManager.getInstance();
        for (String[] src : s.cookies) {
            Map<String, String> m = CookieText.parse(cm.getCookie(src[0]));
            for (String a : s.auth) {
                String v = m.get(a);
                if (v != null && !v.isEmpty() && !v.equals("\"\"")) return true;
            }
        }
        return false;
    }

    /** Saves the cookies the in-app browser holds for the site. Returns how many there were. */
    static int saveFromWebView(Context c, Site s, String currentUrl) throws IOException {
        CookieManager cm = CookieManager.getInstance();
        cm.flush();
        Map<String, String> lines = new java.util.LinkedHashMap<>();
        for (String[] src : s.cookies) collect(lines, cm.getCookie(src[0]), src[1]);
        if (currentUrl != null && s.owns(Site.host(currentUrl))) collect(lines, cm.getCookie(currentUrl), "." + Site.registrable(Site.host(currentUrl)));
        if (lines.isEmpty()) return 0;
        StringBuilder sb = new StringBuilder(CookieText.HEADER);
        for (String l : lines.values()) sb.append(l);
        write(file(c, s), sb.toString());
        return lines.size();
    }

    private static void collect(Map<String, String> lines, String header, String domain) {
        for (Map.Entry<String, String> e : CookieText.parse(header).entrySet())
            lines.put(domain + "|" + e.getKey(), CookieText.line(domain, e.getKey(), e.getValue()));
    }

    /** Imports a cookies.txt, keeping only the lines for this site. Returns false if it has none. */
    static boolean importFile(Context c, Site s, Uri uri) throws IOException {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("Cannot read file");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 5_000_000) throw new IOException("That file is too big to be a cookies.txt");
            }
            String kept = CookieText.filter(new String(bo.toByteArray(), StandardCharsets.UTF_8), s);
            if (kept == null) return false;
            write(file(c, s), kept);
            return true;
        }
    }

    /** Puts a saved login into the in-app browser too (for logins that came from a cookies.txt). */
    static void toBrowser(Context c, Site s) {
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new java.io.FileInputStream(file(c, s)), StandardCharsets.UTF_8))) {
            CookieManager cm = CookieManager.getInstance();
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("#HttpOnly_")) l = l.substring(10);
                String[] f = l.split("\t", -1);
                if (l.startsWith("#") || f.length != 7) continue;
                String host = f[0].startsWith(".") ? f[0].substring(1) : f[0];
                cm.setCookie("https://" + host + "/", f[5] + "=" + f[6] + "; Domain=" + host + "; Path=" + f[2] + "; Secure");
            }
            cm.flush();
        } catch (Exception ignored) {
            // no WebView, or an unreadable file: yt-dlp still gets the file itself
        }
    }

    /** Forgets the login both in our file and in the in-app browser. */
    static void signOut(Context c, Site s) {
        //noinspection ResultOfMethodCallIgnored
        file(c, s).delete();
        try {
            CookieManager cm = CookieManager.getInstance();
            for (String[] src : s.cookies) {
                String host = Site.host(src[0]);
                for (String name : CookieText.parse(cm.getCookie(src[0])).keySet()) {
                    String gone = name + "=; Max-Age=0; Path=/; Secure";
                    cm.setCookie(src[0], gone);
                    cm.setCookie(src[0], gone + "; Domain=" + host);
                    cm.setCookie(src[0], gone + "; Domain=." + Site.registrable(host));
                }
            }
            cm.flush();
        } catch (Exception ignored) {
            // no WebView on this device: nothing to clear there
        }
    }

    /**
     * Gives one yt-dlp run its own copy of the right cookies (yt-dlp rewrites the file when it exits, so
     * parallel downloads must not share one). Returns the path, or "" when there is nothing to use.
     */
    static String prepare(Context c, String url, String fallbackPath, File copy) {
        Site s = Site.of(url);
        File src = has(c, s) ? file(c, s) : fallbackPath == null || fallbackPath.trim().isEmpty() ? null : new File(fallbackPath);
        if (src == null || !src.isFile()) return "";
        try {
            Storage.copy(src, new FileOutputStream(copy));
            return copy.getAbsolutePath();
        } catch (IOException e) {
            return "";
        }
    }

    private static void write(File f, String text) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (OutputStream os = new FileOutputStream(tmp)) {
            os.write(text.getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(f)) throw new IOException("Could not save the login");
    }
}
