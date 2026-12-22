package com.ytdlpstudio;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.net.http.SslError;
import android.webkit.WebResourceResponse;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * Opens a website's own sign-in page. Once the person is signed in, the session cookies are saved for yt-dlp.
 * Only cookies are kept; the password is typed into the site's own page and never stored.
 */
public final class LoginActivity extends Activity {
    static final String EXTRA_SITE = "site", EXTRA_IMPORT = "import", EXTRA_URL = "url";
    private static final int REQ_FILE = 41;

    private Site site;
    private WebView web;
    private TextView hostLbl, hint;
    private ProgressBar bar;
    private ImageView lock, desktop;
    private Btn done;
    private String mobileUa;
    private boolean desktopMode, googleWarned, importOnly, pageFailed, checking, finished, hadLogin;
    private FrameLayout stage;
    private View trouble;

    static Intent intent(Context c, Site s, boolean importFile) {
        return new Intent(c, LoginActivity.class).putExtra(EXTRA_SITE, s.key).putExtra(EXTRA_URL, s.loginUrl).putExtra(EXTRA_IMPORT, importFile);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String key = getIntent().getStringExtra(EXTRA_SITE);
        if (key == null || key.isEmpty()) {
            finish();
            return;
        }
        String url = getIntent().getStringExtra(EXTRA_URL);
        Site from = Site.of(url);
        site = from != null && from.key.equals(key) ? from : Site.byKey(key);
        importOnly = getIntent().getBooleanExtra(EXTRA_IMPORT, false);
        if (importOnly) {
            setContentView(new View(this));
            if (b == null) explainImport();
            return;
        }
        try {
            setContentView(build());
        } catch (Exception e) {
            // Android System WebView is missing, disabled or mid-update
            setContentView(new View(this));
            Sheet s = new Sheet(this).title("Can't open the sign-in page")
                    .message("Android System WebView isn't available on this phone. Update it in the Play Store, or use a cookies.txt file instead.");
            s.button("Use a cookies.txt file", 0, Btn.PRIMARY, this::explainImport);
            s.button("Close", 0, Btn.TONAL, this::finish);
            s.onCancel(this::finish).show();
            return;
        }
        hadLogin = Boolean.TRUE.equals(Accounts.webViewSignedIn(site));
        web.loadUrl(site.loginUrl);
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private View build() {
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);

        LinearLayout top = Ui.row(this);
        top.setPadding(dp(6), dp(6), dp(8), dp(6));
        ImageView back = Ui.iconButton(this, R.drawable.ic_x, "Close");
        back.setOnClickListener(v -> finish());
        top.addView(back);
        LinearLayout tt = Ui.column(this);
        TextView title = Ui.text(this, "Sign in to " + site.name, 17, Ui.FG, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        tt.addView(title);
        LinearLayout hr = Ui.row(this);
        hr.setPadding(0, dp(3), 0, 0);
        lock = Ui.icon(this, R.drawable.ic_lock, Ui.GREEN, 13);
        hr.addView(lock);
        hostLbl = Ui.text(this, "", 13, Ui.MUTED, false);
        hostLbl.setSingleLine(true);
        hostLbl.setEllipsize(TextUtils.TruncateAt.START);
        hostLbl.setPadding(dp(5), 0, 0, 0);
        hr.addView(hostLbl);
        tt.addView(hr);
        top.addView(tt, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 4, 0, 4, 0));
        desktop = Ui.iconButton(this, R.drawable.ic_monitor, "Show the desktop version");
        desktop.setOnClickListener(v -> toggleDesktop());
        top.addView(desktop);
        ImageView again = Ui.iconButton(this, R.drawable.ic_rotate_cw, "Reload");
        again.setOnClickListener(v -> web.reload());
        top.addView(again);
        root.addView(top);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Ui.LINE));
        bar.setMax(100);
        root.addView(bar, Ui.lp(Ui.MATCH, dp(2)));

        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        mobileUa = ws.getUserAgentString();
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int p) {
                bar.setProgress(p);
                bar.setVisibility(p >= 100 ? View.INVISIBLE : View.VISIBLE);
                refresh();
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String s = r.getUrl().getScheme();
                return !("https".equals(s) || "http".equals(s));      // ignore "open in app" links
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap icon) {
                pageFailed = false;
                hideTrouble();
                showHost(url);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (!r.isForMainFrame() || pageFailed) return;
                String d = String.valueOf(e.getDescription());
                if (d.contains("ERR_HTTP_RESPONSE_CODE_FAILURE")) trouble(429);
                else if (e.getErrorCode() == ERROR_UNSUPPORTED_SCHEME) return;
                else trouble(0);
            }

            @Override
            public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse e) {
                // plenty of sites answer 4xx and still show a usable page, so only step in when it's clearly a refusal
                if (r.isForMainFrame() && (e.getStatusCode() == 429 || e.getStatusCode() >= 500)) trouble(e.getStatusCode());
            }

            @Override
            public void onReceivedSslError(WebView v, SslErrorHandler h, SslError e) {
                h.cancel();
                if (e.getUrl() != null && e.getUrl().equals(v.getUrl())) trouble(-1);
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                recreate();              // Android closed the page to free memory: open it again instead of closing the app
                return true;
            }

            @Override
            public void doUpdateVisitedHistory(WebView v, String url, boolean reload) {
                showHost(url);
                refresh();
                if (!googleWarned && Site.within(Site.host(url), "google.com") && url.contains("/signin/rejected")) {
                    googleWarned = true;
                    googleRefused();
                }
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                refresh();
            }
        });
        stage = new FrameLayout(this);
        stage.addView(web, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        root.addView(stage, Ui.lp(Ui.MATCH, 0, 1));

        LinearLayout bottom = Ui.column(this);
        bottom.setBackgroundColor(Ui.SURFACE);
        bottom.setPadding(dp(16), dp(14), dp(16), dp(14));
        hint = Ui.text(this, "", 13.5f, Ui.MUTED, false);
        bottom.addView(hint);
        LinearLayout acts = Ui.row(this);
        Btn file = new Btn(this, "Use a file", 0, Btn.TONAL);
        Ui.describe(file, "Use a cookies.txt file instead");
        file.setOnClickListener(v -> explainImport());
        done = new Btn(this, "I'm signed in", 0, Btn.PRIMARY);
        done.setOnClickListener(v -> {
            if (pageFailed) web.loadUrl(site.loginUrl);
            else save(false);
        });
        acts.addView(file, Ui.margins(Ui.lp(Ui.WRAP, dp(48)), this, 0, 0, 10, 0));
        acts.addView(done, Ui.lp(0, dp(48), 1));
        bottom.addView(acts, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 12, 0, 0));
        root.addView(bottom);
        refresh();
        return root;
    }

    private void showHost(String url) {
        boolean safe = url != null && url.startsWith("https://");
        hostLbl.setText((safe ? "" : "Not secure: ") + Site.host(url));
        hostLbl.setTextColor(safe ? Ui.MUTED : Ui.RED);
        Ui.setIcon(lock, safe ? R.drawable.ic_lock : R.drawable.ic_lock_open, safe ? Ui.GREEN : Ui.RED);
    }

    // ───────────────────────────────────────────── when the page doesn't load
    private void trouble(int status) {
        pageFailed = true;
        hideTrouble();
        boolean refused = status == 429 || status == 403;
        String title = refused ? site.name + " refused this connection" : status >= 500 ? site.name + " has a problem right now"
                : status == -1 ? "This connection isn't safe" : "The sign-in page didn't load";
        String body = refused ? "It does this to busy or shared networks. Switch between Wi-Fi and mobile data, turn off any VPN, then try again."
                : status >= 500 ? "The website itself reported an error. Try again in a few minutes."
                : status == -1 ? "The website's certificate couldn't be checked, so nothing was opened. Check the date on your phone, or try another network."
                : "Check your internet connection, then try again.";
        LinearLayout l = Ui.empty(this, refused || status == -1 ? R.drawable.ic_ban : status >= 500 ? R.drawable.ic_triangle_alert : R.drawable.ic_wifi_off, title, body);
        l.setBackgroundColor(Ui.BG);
        l.setClickable(true);
        trouble = l;
        stage.addView(l, new FrameLayout.LayoutParams(Ui.MATCH, Ui.MATCH));
        refresh();
    }

    private void hideTrouble() {
        if (trouble != null) stage.removeView(trouble);
        trouble = null;
    }

    // ───────────────────────────────────────────── finishing by itself
    /** Saves as soon as the site has really let the person in, so there's nothing left to press. */
    private void autoFinish() {
        String u = web.getUrl();
        if (finished || checking || u == null) return;
        String path = Uri.parse(u).getPath() == null ? "" : Uri.parse(u).getPath();
        boolean here = false;
        for (String d : site.domains) here |= Site.within(Site.host(u), d);
        if (site.key.equals("instagram.com")) {
            if (here && !path.matches("/(challenge|checkpoint|auth_platform|accounts/(login/two|suspended)).*")) verifyInstagram();
        } else if (!hadLogin && here && !path.matches("(?i).*(login|log_in|signin|challenge|checkpoint|two|verif|flow).*") && web.getProgress() == 100) {
            save(true);
        }
    }

    /** Asks Instagram, from its own page, who is signed in. An old cookie alone proves nothing. */
    private void verifyInstagram() {
        checking = true;
        web.evaluateJavascript("(function(){var s=window.__who;if(s)return s.v;s=window.__who={v:''};"
                + "fetch('/api/v1/accounts/edit/web_form_data/',{credentials:'include',headers:{'X-IG-App-ID':'936619743392459','X-Requested-With':'XMLHttpRequest'}})"
                + ".then(function(r){return r.text().then(function(t){var n='';try{n=JSON.parse(t).form_data.username}catch(e){}"
                + "s.v=n?'ok '+n:(r.status==429||r.status>=500)?'busy':'no'})}).catch(function(){s.v='busy'});return ''})()", v -> {
            if (web == null || finished) return;
            checking = false;
            String a = v == null ? "" : v.replace("\"", "");
            if (a.startsWith("ok ")) {
                String who = a.substring(3).replaceAll("[^A-Za-z0-9._]", "");
                hint.setText("Signed in as " + who);
                if (!hadLogin) {
                    save(true);
                    return;
                }
                checking = true;                         // opened on purpose while signed in: maybe to change account
                Sheet s = new Sheet(this).title("You're signed in as " + who).message("Use this account, or switch if another one can see what you want to download.");
                s.button("Use " + who, 0, Btn.PRIMARY, () -> save(true));
                s.button("Switch account", 0, Btn.TONAL, () -> {
                    hadLogin = checking = false;
                    Accounts.signOut(this, site);
                    web.loadUrl(site.loginUrl);
                });
                s.onCancel(this::finish).show();
            } else if (a.isEmpty()) {
                checking = true;
                web.postDelayed(() -> {
                    checking = false;
                    if (web != null && !finished) refresh();
                }, 700);
            } else if (a.equals("no") && hadLogin) {         // left over from a login Instagram has ended: start clean
                hadLogin = false;
                Accounts.signOut(this, site);
                web.loadUrl(site.loginUrl);
            } else if (a.equals("no")) {
                hint.setText("Instagram hasn't finished signing you in. Complete any step it shows above. If the page looks done, tap Save login.");
                hint.setTextColor(Ui.MUTED);
                checking = true;
                web.postDelayed(() -> {
                    checking = false;
                    if (web != null && !finished) web.evaluateJavascript("window.__who=null", x -> refresh());
                }, 3000);
            }
        });
    }

    private void refresh() {
        if (finished) return;
        if (pageFailed) {
            hint.setText("You can also use a cookies.txt file from a computer.");
            hint.setTextColor(Ui.MUTED);
            done.setText("Try again");
            return;
        }
        Boolean in = Accounts.webViewSignedIn(site);
        if (Boolean.TRUE.equals(in)) {
            if (!checking) {
                hint.setText(site.key.equals("instagram.com") ? "Checking your login with Instagram" : "You're signed in. Tap Save login to use it for downloads.");
                hint.setTextColor(Ui.GREEN);
            }
            done.setText("Save login");
            autoFinish();
        } else {
            hint.setText("Sign in on the page above, with your username and password. The app never saves your password. "
                    + "Sites can limit accounts used for downloading, so consider a second account.");
            hint.setTextColor(Ui.MUTED);
            done.setText("I'm signed in");
        }
    }

    private void toggleDesktop() {
        desktopMode = !desktopMode;
        String ver = "120.0.0.0";
        int i = mobileUa.indexOf("Chrome/");
        if (i >= 0) ver = mobileUa.substring(i + 7).split(" ")[0];
        web.getSettings().setUserAgentString(desktopMode
                ? "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + ver + " Safari/537.36" : null);
        Ui.setIcon(desktop, R.drawable.ic_monitor, desktopMode ? Ui.ACCENT : Ui.FG);
        web.reload();
    }

    private void googleRefused() {
        Sheet s = new Sheet(this).title("Google won't allow this sign-in")
                .message("Google often refuses sign-ins from inside other apps. The other way is to export a cookies.txt file "
                        + "from a browser where you're already signed in, and open it here.");
        s.button("Use a cookies.txt file", 0, Btn.PRIMARY, this::explainImport);
        s.button("Keep trying", 0, Btn.TONAL, null);
        s.show();
    }

    private void save(boolean force) {
        if (!force && Boolean.FALSE.equals(Accounts.webViewSignedIn(site))) {
            Sheet s = new Sheet(this).title("Not signed in yet?")
                    .message("The page doesn't look signed in to " + site.name + ". Finish signing in first, including any code it asks for.");
            s.button("Continue signing in", 0, Btn.PRIMARY, null);
            if (site.key.equals("instagram.com")) s.button("Not now", 0, Btn.TONAL, this::finish);      // without its session cookie there is nothing useful to save
            else s.button("Save anyway", 0, Btn.TONAL, () -> save(true));
            s.show();
            return;
        }
        try {
            int n = Accounts.saveFromWebView(this, site, web.getUrl());
            if (n == 0) {
                Snack.show(this, "Nothing to save yet. Sign in first.");
                return;
            }
            succeed();
        } catch (Exception e) {
            Snack.show(this, "Couldn't save the login: " + e.getMessage());
        }
    }

    private void succeed() {
        finished = true;
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_SITE, site.key));
        finish();
    }

    // ───────────────────────────────────────────── cookies.txt
    private void explainImport() {
        Sheet s = new Sheet(this).title("Use a cookies.txt file")
                .message("1. On a computer, open " + site.name + " in a browser where you're signed in.\n\n"
                        + "2. Export its cookies with an extension that saves the Netscape cookies.txt format.\n\n"
                        + "3. Send the file to this phone and choose it here.\n\n"
                        + "Anyone with that file can use your account, so delete it afterwards. Only the " + site.name + " part is kept in the app.");
        s.button("Choose file", R.drawable.ic_file_text, Btn.PRIMARY, () -> {
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_FILE);
            } catch (ActivityNotFoundException e) {
                Snack.show(this, "This phone has no file picker");
                closeIfImport();
            }
        });
        s.button("Cancel", 0, Btn.TONAL, null);
        s.onCancel(this::closeIfImport).show();
    }

    private void closeIfImport() {
        if (importOnly || web == null) finish();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_FILE) return;
        Uri u = res == RESULT_OK && data != null ? data.getData() : null;
        if (u == null) {
            closeIfImport();
            return;
        }
        String err;
        try {
            if (Accounts.importFile(this, site, u)) {
                Accounts.toBrowser(this, site);
                succeed();
                return;
            }
            err = "That file has no " + site.name + " cookies in it. Make sure you were signed in when exporting, and that it's in Netscape cookies.txt format.";
        } catch (Exception e) {
            err = "Couldn't read that file: " + e.getMessage();
        }
        Sheet s = new Sheet(this).title("Couldn't use that file").message(err);
        s.button("Choose another", 0, Btn.PRIMARY, this::explainImport);
        s.button("Close", 0, Btn.TONAL, null);
        s.onCancel(this::closeIfImport).show();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            WebView w = web;
            web = null;
            stage.removeView(w);
            w.destroy();
        }
        super.onDestroy();
    }
}
