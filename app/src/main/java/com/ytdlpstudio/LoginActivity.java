package com.ytdlpstudio;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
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
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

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
    private Button done, desktop;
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
            new AlertDialog.Builder(this).setTitle("Can't open the sign-in page")
                    .setMessage("Android System WebView isn't available on this phone. Update it in the Play Store, or use a cookies.txt file instead.")
                    .setPositiveButton("Use cookies.txt", (d, w) -> explainImport())
                    .setNegativeButton("Close", (d, w) -> finish()).setOnCancelListener(d -> finish()).show();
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
        top.setBackgroundColor(Ui.PANEL);
        top.setPadding(dp(8), dp(10), dp(10), dp(10));
        Button back = Ui.button(this, "‹  Back", false);
        back.setOnClickListener(v -> finish());
        top.addView(back);
        LinearLayout tt = Ui.column(this);
        tt.setPadding(dp(12), 0, dp(8), 0);
        TextView title = Ui.text(this, "Sign in to " + site.name, 17, Ui.FG, true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        tt.addView(title);
        hostLbl = Ui.text(this, "", 12, Ui.MUTED, false);
        hostLbl.setSingleLine(true);
        hostLbl.setEllipsize(TextUtils.TruncateAt.START);
        tt.addView(hostLbl);
        top.addView(tt, Ui.lp(0, Ui.WRAP, 1));
        desktop = Ui.chip(this, "Desktop", false);
        desktop.setContentDescription("Show the desktop version of this page");
        desktop.setOnClickListener(v -> toggleDesktop());
        top.addView(desktop);
        root.addView(top);

        bar = Ui.progress(this);
        bar.setMax(100);
        root.addView(bar, Ui.lp(Ui.MATCH, dp(3)));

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
        bottom.setBackgroundColor(Ui.PANEL);
        bottom.setPadding(dp(14), dp(10), dp(14), dp(12));
        hint = Ui.text(this, "", 12.5f, Ui.MUTED, false);
        bottom.addView(hint);
        LinearLayout acts = Ui.row(this);
        Button file = Ui.button(this, "Use cookies.txt", false);
        file.setOnClickListener(v -> explainImport());
        done = Ui.button(this, "I'm signed in", true);
        done.setOnClickListener(v -> {
            if (pageFailed) web.reload();
            else save(false);
        });
        acts.addView(file, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 8, 0));
        acts.addView(done, Ui.lp(0, Ui.WRAP, 1));
        bottom.addView(acts, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 8, 0, 0));
        root.addView(bottom);
        refresh();
        return root;
    }

    private void showHost(String url) {
        boolean safe = url != null && url.startsWith("https://");
        hostLbl.setText((safe ? "🔒 " : "Not secure · ") + Site.host(url));
        hostLbl.setTextColor(safe ? Ui.GREEN : Ui.RED);
    }

    private void refresh() {
        if (pageFailed) {
            hint.setText(site.name + "'s sign-in page didn't load. Check your connection, or switch between Wi-Fi and mobile data, then reload.");
            hint.setTextColor(Ui.AMBER);
            done.setText("Reload");
            return;
        }
        Boolean in = Accounts.webViewSignedIn(site);
        if (Boolean.TRUE.equals(in)) {
            hint.setText("✓ You're signed in. Tap Save login to use it for downloads.");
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
        Ui.styleChip(this, desktop, desktopMode);
        web.reload();
    }

    private void googleRefused() {
        new AlertDialog.Builder(this).setTitle("Google won't allow this sign-in")
                .setMessage("Google often refuses sign-ins from inside other apps. The other way is to export a cookies.txt file "
                        + "from a browser where you're already signed in, and open it here.")
                .setPositiveButton("Use cookies.txt", (d, w) -> explainImport())
                .setNegativeButton("Keep trying", null).show();
    }

    private void save(boolean force) {
        if (!force && Boolean.FALSE.equals(Accounts.webViewSignedIn(site))) {
            new AlertDialog.Builder(this).setTitle("Not signed in yet?")
                    .setMessage("The page doesn't look signed in to " + site.name + ". Finish signing in first, including any code it asks for.")
                    .setPositiveButton("Continue signing in", null)
                    .setNegativeButton("Save anyway", (d, w) -> save(true)).show();
            return;
        }
        try {
            int n = Accounts.saveFromWebView(this, site, web.getUrl());
            if (n == 0) {
                Toast.makeText(this, "Nothing to save yet. Sign in first.", Toast.LENGTH_LONG).show();
                return;
            }
            succeed();
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't save the login: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void succeed() {
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_SITE, site.key));
        finish();
    }

    // ───────────────────────────────────────────── cookies.txt
    private void explainImport() {
        new AlertDialog.Builder(this).setTitle("Use a cookies.txt file")
                .setMessage("1.  On a computer, open " + site.name + " in a browser where you're signed in.\n\n"
                        + "2.  Export its cookies with an extension that saves the \"Netscape\" cookies.txt format.\n\n"
                        + "3.  Send the file to this phone and pick it here.\n\n"
                        + "Anyone with that file can use your account, so delete it afterwards. Only the " + site.name + " part is kept in the app.")
                .setPositiveButton("Pick file", (d, w) -> {
                    try {
                        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_FILE);
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(this, "No file picker on this phone", Toast.LENGTH_LONG).show();
                        closeIfImport();
                    }
                })
                .setNegativeButton("Cancel", (d, w) -> closeIfImport())
                .setOnCancelListener(d -> closeIfImport()).show();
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
        new AlertDialog.Builder(this).setTitle("Couldn't use that file").setMessage(err)
                .setPositiveButton("Pick another", (d, w) -> explainImport())
                .setNegativeButton("Close", (d, w) -> closeIfImport()).setOnCancelListener(d -> closeIfImport()).show();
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
