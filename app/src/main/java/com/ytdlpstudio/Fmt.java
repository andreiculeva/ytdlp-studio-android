package com.ytdlpstudio;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Formatting + parsing helpers. */
final class Fmt {
    private static final Pattern SEARCH = Pattern.compile("^[a-z0-9]*search[0-9a-z]*:", Pattern.CASE_INSENSITIVE);
    private static final Pattern URL_IN_TEXT = Pattern.compile("(https?://[^\\s<>\"']+|www\\.[^\\s<>\"']+)", Pattern.CASE_INSENSITIVE);

    private Fmt() {
    }

    static Double num(String s) {
        if (s == null) return null;
        try {
            double d = Double.parseDouble(s.trim());
            return Double.isNaN(d) ? null : d;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String size(double n) {
        if (n < 0) return "";
        String[] u = {"B", "KB", "MB", "GB", "TB"};
        int i = 0;
        while (n >= 1024 && i < u.length - 1) {
            n /= 1024;
            i++;
        }
        return i == 0 ? String.format(Locale.US, "%.0f %s", n, u[i]) : String.format(Locale.US, "%.1f %s", n, u[i]);
    }

    static String eta(Double s) {
        if (s == null || s < 0) return "";
        long t = s.longValue();
        long h = t / 3600, m = (t % 3600) / 60, sec = t % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, sec) : String.format(Locale.US, "%02d:%02d", m, sec);
    }

    /** Extracts links (or ytsearch: queries) from arbitrary pasted/shared text. */
    static List<String> urls(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\\r?\\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (SEARCH.matcher(line).find()) {
                if (!out.contains(line)) out.add(line);
                continue;
            }
            Matcher m = URL_IN_TEXT.matcher(line);
            while (m.find()) {
                String u = m.group(1);
                while (u.endsWith(".") || u.endsWith(",") || u.endsWith(")")) u = u.substring(0, u.length() - 1);
                if (u.toLowerCase(Locale.ROOT).startsWith("www.")) u = "https://" + u;
                if (!out.contains(u)) out.add(u);
            }
        }
        return out;
    }
}
