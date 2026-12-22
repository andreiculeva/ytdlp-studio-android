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
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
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
    private boolean desktopMode, googleWarned, importOnly, pageFailed;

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
                showHost(url);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (!r.isForMainFrame()) return;
                pageFailed = true;
                refresh();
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
        root.addView(web, Ui.lp(Ui.MATCH, 0, 1));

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
            if (pageFailed) web.reload();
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

    private void refresh() {
        if (pageFailed) {
            hint.setText(site.name + "'s sign-in page didn't load. Check your connection, or switch between Wi-Fi and mobile data, then reload.");
            hint.setTextColor(Ui.ACCENT);
            done.setText("Reload");
            return;
        }
        Boolean in = Accounts.webViewSignedIn(site);
        if (Boolean.TRUE.equals(in)) {
            hint.setText("You're signed in. Tap Save login to use it for downloads.");
            hint.setTextColor(Ui.GREEN);
            done.setText("Save login");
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
            s.button("Save anyway", 0, Btn.TONAL, () -> save(true));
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
            ((LinearLayout) web.getParent()).removeView(web);
            web.destroy();
        }
        super.onDestroy();
    }
}
