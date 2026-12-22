package com.ytdlpstudio;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads one Instagram post through the phone's own browser engine, with the login saved there.
 * Instagram refuses programs that don't connect like a real browser, even with a valid login, so yt-dlp
 * alone can't do this on Android. The answer goes to yt-dlp through a small plugin (assets/plugins).
 */
final class InstaBrowser {
    private static final Pattern POST = Pattern.compile("/(?:p|tv|reels?)/([A-Za-z0-9_-]{5,})");
    private static final Pattern STORY = Pattern.compile("/stories/([^/?#]+)(?:/(\\d+))?");
    private static final String ABC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    /** One at a time: a burst of page loads looks bad to Instagram and is heavy on the phone. */
    private static final Object LOCK = new Object();

    /** Either a file for yt-dlp with the link it belongs to, or the reason there isn't one. */
    static final class Result {
        String url, error = "";
        File file;

        /** True when the reason is worth more to the person than whatever yt-dlp says afterwards. */
        boolean telling() {
            return error.matches("Instagram: (checkpoint required|session expired|login required|post does not exist|timed out|unable to connect.*|http error 429.*)");
        }
    }

    private InstaBrowser() {
    }

    static boolean handles(String url) {
        if (!Site.within(Site.host(url), "instagram.com")) return false;
        return POST.matcher(url).find() || STORY.matcher(url).find() || url.contains("/share/");
    }

    static boolean signedIn() {
        try {
            return Boolean.TRUE.equals(Accounts.webViewSignedIn(Site.byKey("instagram.com")));
        } catch (RuntimeException e) {
            return false;               // no WebView on this phone
        }
    }

    static File plugins(Context c) throws IOException {
        File dir = new File(c.getNoBackupFilesDir(), "plugins/studio/yt_dlp_plugins/extractor");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File f = new File(dir, "studio_instagram.py");
        try (InputStream in = c.getAssets().open("plugins/studio/yt_dlp_plugins/extractor/studio_instagram.py"); FileOutputStream os = new FileOutputStream(f)) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) os.write(b, 0, n);
        }
        return new File(c.getNoBackupFilesDir(), "plugins");
    }

    static String mediaId(String code) {
        String s = code.length() > 28 ? code.substring(0, code.length() - 28) : code;
        BigInteger n = BigInteger.ZERO;
        for (char ch : s.toCharArray()) n = n.shiftLeft(6).add(BigInteger.valueOf(Math.max(0, ABC.indexOf(ch))));
        return n.toString();
    }

    /** Worker thread only. Blocks until the post was read, refused, or 50 seconds passed. */
    static Result read(Context app, String url, File out, BooleanSupplier stop) {
        synchronized (LOCK) {
            Result r = new Result();
            if (stop.getAsBoolean()) return r;
            Session s = new Session(app, url);
            s.main.post(s::start);
            try {
                long end = System.currentTimeMillis() + 50_000;
                while (!s.done.await(300, TimeUnit.MILLISECONDS)) {
                    if (stop.getAsBoolean() || System.currentTimeMillis() > end) break;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            s.main.post(s::close);
            if (stop.getAsBoolean()) return r;
            r.error = s.error.isEmpty() && s.answer == null ? "Instagram: timed out" : s.error;
            if (s.answer == null) return r;
            try {
                JSONObject data = new JSONObject().put("items", s.answer);
                Matcher m = POST.matcher(s.finalUrl);
                if (m.find()) {
                    data.put("id", m.group(1));
                    r.url = "https://www.instagram.com/p/" + m.group(1) + "/";
                } else {
                    data.put("story", "story").put("title", s.title);
                    r.url = url;
                }
                try (FileOutputStream os = new FileOutputStream(out)) {
                    os.write(data.toString().getBytes(StandardCharsets.UTF_8));
                }
                r.file = out;
                r.error = "";
            } catch (Exception e) {
                r.error = "Instagram: " + e.getMessage();
            }
            return r;
        }
    }

    // ───────────────────────────────────────────── the page (main thread)
    private static final class Session {
        final Context app;
        final String url;
        final Handler main = new Handler(Looper.getMainLooper());
        final CountDownLatch done = new CountDownLatch(1);
        volatile JSONArray answer;
        volatile String error = "", finalUrl, title = "";
        private WebView web;
        private int httpStatus;
        private String netError = "";
        private String script;

        Session(Context app, String url) {
            this.app = app;
            this.url = url;
            finalUrl = url;
        }

        @SuppressLint("SetJavaScriptEnabled")
        void start() {
            try {
                script = Assets.text(app, "instagram.js");
                web = new WebView(app);
                WebSettings ws = web.getSettings();
                ws.setJavaScriptEnabled(true);
                ws.setDomStorageEnabled(true);
                ws.setBlockNetworkImage(true);
                ws.setAllowFileAccess(false);
                ws.setAllowContentAccess(false);
                CookieManager.getInstance().setAcceptCookie(true);
                web.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
                web.layout(0, 0, 1080, 1920);
                web.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                        Uri u = r.getUrl();
                        return !"https".equals(u.getScheme()) || !Site.within(String.valueOf(u.getHost()), "instagram.com");
                    }

                    @Override
                    public void onPageStarted(WebView v, String u, Bitmap b) {
                        httpStatus = 0;
                        netError = "";
                    }

                    @Override
                    public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                        if (r.isForMainFrame()) netError = String.valueOf(e.getDescription());
                    }

                    @Override
                    public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse e) {
                        if (r.isForMainFrame()) httpStatus = e.getStatusCode();
                    }

                    @Override
                    public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                        fail("Instagram: the browser engine stopped");
                        return true;
                    }
                });
                web.loadUrl(url);
                main.postDelayed(poll, 900);
            } catch (Throwable t) {
                fail("Instagram: no browser engine");       // WebView missing, disabled or being updated
            }
        }

        private final Runnable poll = new Runnable() {
            @Override
            public void run() {
                if (web == null) return;
                if (!netError.isEmpty() && httpStatus == 0) {
                    fail(netError.contains("ERR_HTTP_RESPONSE_CODE_FAILURE") ? "Instagram: http error 429, too many requests" : "Instagram: unable to connect (" + netError + ")");
                    return;
                }
                if (httpStatus == 429) {
                    fail("Instagram: http error 429, too many requests");
                    return;
                }
                if (httpStatus == 404) {
                    fail("Instagram: post does not exist");
                    return;
                }
                String cur = web.getUrl() == null ? url : web.getUrl();
                String c = pathCode(cur);
                if (c == null) c = pathCode(url);
                Matcher st = STORY.matcher(url);
                boolean story = c == null && st.find();
                String run = script.replace("$MEDIA", c == null ? "" : mediaId(c)).replace("$IN", String.valueOf(signedIn()))
                        .replace("$USER", story ? js(st.group(1)) : "").replace("$STORY", story && st.group(2) != null ? st.group(2) : "");
                String code = c;
                web.evaluateJavascript(run, v -> {
                    if (web == null) return;
                    if (!handle(v, cur, code)) main.postDelayed(poll, 700);
                });
            }
        };

        private static String js(String s) {
            return s.replaceAll("[^A-Za-z0-9._]", "");
        }

        private static String pathCode(String u) {
            Matcher m = u.contains("/share/") ? null : POST.matcher(u);
            return m != null && m.find() ? m.group(1) : null;
        }

        /** Returns true when there's nothing more to wait for. */
        private boolean handle(String value, String cur, String code) {
            try {
                Object v = new org.json.JSONTokener(value).nextValue();          // a JSON string holding JSON
                if (!(v instanceof String) || ((String) v).isEmpty()) return false;
                JSONObject o = new JSONObject((String) v);
                if (!o.optBoolean("done")) return false;
                JSONArray items = o.optJSONArray("items");
                if (items != null && items.length() > 0) {
                    title = o.optString("title");
                    finalUrl = code != null ? "https://www.instagram.com/p/" + code + "/" : cur;
                    answer = items;
                    done.countDown();
                    return true;
                }
                String why = o.optString("error");
                fail("Instagram: " + (why.isEmpty() ? "nothing found" : why));
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        private void fail(String why) {
            error = why;
            done.countDown();
        }

        void close() {
            main.removeCallbacks(poll);
            WebView w = web;
            web = null;
            if (w == null) return;
            try {
                w.stopLoading();
                w.destroy();
            } catch (RuntimeException ignored) {
            }
        }
    }
}
