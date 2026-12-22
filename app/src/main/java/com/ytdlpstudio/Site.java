package com.ytdlpstudio;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A website the user can sign in to. Known sites have exact login pages; anything else gets a generic entry. */
final class Site {
    final String key, name, loginUrl;
    /** Hosts that belong to the site. */
    final String[] domains;
    /** Pairs of {URL to read cookies from, cookie domain to write them for}. */
    final String[][] cookies;
    /** Cookies that only exist once signed in (empty = we can't tell automatically). */
    final String[] auth;

    private Site(String key, String name, String loginUrl, String[] domains, String[][] cookies, String... auth) {
        this.key = key;
        this.name = name;
        this.loginUrl = loginUrl;
        this.domains = domains;
        this.cookies = cookies;
        this.auth = auth;
    }

    static final Site[] KNOWN = {
            new Site("instagram.com", "Instagram", "https://www.instagram.com/accounts/login/",
                    new String[]{"instagram.com", "instagr.am"},
                    new String[][]{{"https://www.instagram.com/", ".instagram.com"}}, "sessionid"),
            new Site("facebook.com", "Facebook", "https://m.facebook.com/login/",
                    new String[]{"facebook.com", "fb.watch", "fb.com"},
                    new String[][]{{"https://www.facebook.com/", ".facebook.com"}}, "c_user"),
            new Site("x.com", "X (Twitter)", "https://x.com/i/flow/login",
                    new String[]{"x.com", "twitter.com", "t.co"},
                    new String[][]{{"https://x.com/", ".x.com"}, {"https://x.com/", ".twitter.com"}}, "auth_token"),
            new Site("tiktok.com", "TikTok", "https://www.tiktok.com/login",
                    new String[]{"tiktok.com"},
                    new String[][]{{"https://www.tiktok.com/", ".tiktok.com"}}, "sessionid"),
            new Site("youtube.com", "YouTube",
                    "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fm.youtube.com%2F",
                    new String[]{"youtube.com", "youtu.be", "youtube-nocookie.com"},
                    new String[][]{{"https://www.youtube.com/", ".youtube.com"}, {"https://www.google.com/", ".google.com"}},
                    "SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID"),
            new Site("reddit.com", "Reddit", "https://www.reddit.com/login/",
                    new String[]{"reddit.com", "redd.it"},
                    new String[][]{{"https://www.reddit.com/", ".reddit.com"}}, "reddit_session"),
            new Site("vimeo.com", "Vimeo", "https://vimeo.com/log_in",
                    new String[]{"vimeo.com"},
                    new String[][]{{"https://vimeo.com/", ".vimeo.com"}}, "vimeo"),
            new Site("twitch.tv", "Twitch", "https://www.twitch.tv/login",
                    new String[]{"twitch.tv"},
                    new String[][]{{"https://www.twitch.tv/", ".twitch.tv"}}, "auth-token"),
            new Site("soundcloud.com", "SoundCloud", "https://soundcloud.com/signin",
                    new String[]{"soundcloud.com"},
                    new String[][]{{"https://soundcloud.com/", ".soundcloud.com"}}, "oauth_token"),
    };

    static String host(String url) {
        if (url == null) return "";
        String s = url.trim();
        int p = s.indexOf("://");
        if (p < 0) return "";
        s = s.substring(p + 3);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                s = s.substring(0, i);
                break;
            }
        }
        s = s.substring(s.lastIndexOf('@') + 1);
        int colon = s.indexOf(':');
        if (colon >= 0) s = s.substring(0, colon);
        return s.toLowerCase(Locale.ROOT);
    }

    static boolean within(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    /** example.com from www.example.com, bbc.co.uk from www.bbc.co.uk. */
    static String registrable(String host) {
        if (host.matches("[0-9.]+")) return host;
        String[] p = host.split("\\.");
        int n = p.length;
        if (n <= 2) return host;
        boolean second = p[n - 1].length() == 2 && p[n - 2].matches("co|com|org|net|gov|edu|ac|or|ne|go");
        int take = second ? 3 : 2;
        StringBuilder sb = new StringBuilder();
        for (int i = n - take; i < n; i++) sb.append(sb.length() > 0 ? "." : "").append(p[i]);
        return sb.toString();
    }

    /** The site a link belongs to, or null when it isn't a web link (e.g. a ytsearch: query → YouTube). */
    static Site of(String url) {
        if (url == null) return null;
        if (url.toLowerCase(Locale.ROOT).startsWith("ytsearch")) return byKey("youtube.com");
        String h = host(url);
        if (h.isEmpty()) return null;
        for (Site s : KNOWN) for (String d : s.domains) if (within(h, d)) return s;
        return generic(h, url);
    }

    static Site byKey(String key) {
        for (Site s : KNOWN) if (s.key.equals(key)) return s;
        return generic(key, "https://" + key + "/");
    }

    private static Site generic(String host, String url) {
        String d = registrable(host);
        List<String[]> c = new ArrayList<>();
        c.add(new String[]{"https://" + d + "/", "." + d});
        c.add(new String[]{"https://www." + d + "/", "." + d});
        if (!host.equals(d) && !host.equals("www." + d)) c.add(new String[]{"https://" + host + "/", "." + d});
        String start = url.startsWith("http") ? url : "https://" + host + "/";     // the link itself normally leads to the login
        return new Site(d, d, start, new String[]{d}, c.toArray(new String[0][]));
    }

    boolean owns(String host) {
        for (String d : domains) if (within(host, d)) return true;
        for (String[] c : cookies) if (within(host, c[1].substring(1))) return true;
        return false;
    }
}
