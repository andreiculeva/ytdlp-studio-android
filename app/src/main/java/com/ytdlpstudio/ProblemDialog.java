package com.ytdlpstudio;

import android.app.Activity;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Explains a failed download in plain words and offers the buttons that can fix it. */
final class ProblemDialog {
    /** What the buttons do; supplied by the screen that shows the sheet. */
    interface Actions {
        void signIn(Site s, boolean importFile);

        void retry();

        void retryWithPassword(String password);

        void updateAndRetry();

        void bestFormat();

        void openLink();

        void options(String group);

        void pickFolder();
    }

    private ProblemDialog() {
    }

    static int icon(Problem.Kind k) {
        switch (k) {
            case LOGIN: return R.drawable.ic_key_round;
            case PASSWORD: return R.drawable.ic_lock;
            case GEO: return R.drawable.ic_globe;
            case NETWORK: return R.drawable.ic_wifi_off;
            case STORAGE: return R.drawable.ic_hard_drive;
            case RATE_LIMIT:
            case UPCOMING: return R.drawable.ic_clock;
            case BLOCKED:
            case DRM: return R.drawable.ic_ban;
            case OUTDATED: return R.drawable.ic_refresh_cw;
            case NO_MEDIA:
            case GONE: return R.drawable.ic_eye_off;
            default: return R.drawable.ic_triangle_alert;
        }
    }

    static Sheet show(Activity a, Problem p, String url, String itemTitle, String details, Actions act) {
        Site site = Site.of(url);
        Sheet s = new Sheet(a);
        LinearLayout head = Ui.row(a);
        head.setGravity(android.view.Gravity.TOP);
        head.addView(Ui.icon(a, icon(p.kind), Ui.ACCENT, 26), Ui.margins(Ui.lp(Ui.dp(a, 26), Ui.dp(a, 26)), a, 0, 0, 14, 0));
        LinearLayout col = Ui.column(a);
        col.addView(Ui.text(a, p.title, 20, Ui.FG, true));
        if (itemTitle != null && !itemTitle.isEmpty()) {
            TextView it = Ui.text(a, itemTitle, 13.5f, Ui.DIM, false);
            it.setMaxLines(1);
            it.setEllipsize(android.text.TextUtils.TruncateAt.END);
            it.setPadding(0, Ui.dp(a, 5), 0, 0);
            col.addView(it);
        }
        head.addView(col, Ui.lp(0, Ui.WRAP, 1));
        s.header(head);
        s.message(p.body);

        boolean saved = Accounts.has(a, site);
        String signIn = site == null ? "" : saved ? "Sign in to " + site.name + " again" : "Sign in to " + site.name;
        int go = Btn.PRIMARY, alt = Btn.TONAL;
        switch (p.kind) {
            case LOGIN:
                if (site != null) {
                    s.button(signIn, R.drawable.ic_log_in, go, () -> act.signIn(site, false));
                    s.button("Use a cookies.txt file", 0, alt, () -> act.signIn(site, true));
                }
                if (saved) s.button("Update yt-dlp and try again", 0, alt, act::updateAndRetry);
                else s.button("Try again", 0, alt, act::retry);
                break;
            case PASSWORD: {
                EditText e = Ui.edit(a, "Video password", false);
                e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                s.add(e);
                s.button("Unlock and download", R.drawable.ic_lock_open, go, null).setOnClickListener(v -> {
                    String w = e.getText().toString();
                    if (w.isEmpty()) e.setError("Enter the password");
                    else s.close(() -> act.retryWithPassword(w));
                });
                break;
            }
            case GEO:
                s.button("Set up a proxy", R.drawable.ic_globe, go, () -> act.options("network"));
                s.button("Try again", 0, alt, act::retry);
                break;
            case STORAGE:
                s.button("Choose another folder", R.drawable.ic_folder, go, act::pickFolder);
                s.button("Try again", 0, alt, act::retry);
                break;
            case FORMAT:
                s.button("Download the best available", R.drawable.ic_download, go, act::bestFormat);
                break;
            case CONVERT:
                s.button("Open options", R.drawable.ic_sliders_horizontal, go, () -> act.options("convert"));
                s.button("Try again", 0, alt, act::retry);
                break;
            case UNSUPPORTED:
            case OUTDATED:
            case UNKNOWN:
                s.button("Update yt-dlp and try again", R.drawable.ic_refresh_cw, go, act::updateAndRetry);
                s.button("Open link in browser", 0, alt, act::openLink);
                break;
            case GONE:
            case NO_MEDIA:
            case DRM:
                s.button("Open link in browser", R.drawable.ic_external_link, go, act::openLink);
                if (p.kind != Problem.Kind.DRM) s.button("Try again", 0, alt, act::retry);
                break;
            default:
                s.button("Try again", R.drawable.ic_rotate_cw, go, act::retry);
                if (p.kind == Problem.Kind.BLOCKED) s.button("Update yt-dlp and try again", 0, alt, act::updateAndRetry);
        }
        if (p.kind != Problem.Kind.LOGIN && p.loginMayHelp && site != null) s.button(signIn, 0, alt, () -> act.signIn(site, false));

        TextView raw = Sheet.code(a, details == null || details.trim().isEmpty() ? "No details" : details.trim());
        raw.setVisibility(View.GONE);
        LinearLayout more = Ui.row(a);
        more.setMinimumHeight(Ui.dp(a, 44));
        more.setPadding(0, 0, Ui.dp(a, 8), 0);
        more.setBackground(Ui.ripple(a, 0, 8));
        View chev = Ui.icon(a, R.drawable.ic_chevron_down, Ui.DIM, 18);
        more.addView(Ui.text(a, "Technical details", 14, Ui.DIM, true));
        more.addView(chev, Ui.margins(Ui.lp(Ui.dp(a, 18), Ui.dp(a, 18)), a, 6, 0, 0, 0));
        more.setOnClickListener(v -> {
            boolean open = raw.getVisibility() != View.VISIBLE;
            raw.setVisibility(open ? View.VISIBLE : View.GONE);
            chev.animate().rotation(open ? 180 : 0).setDuration(180).start();
        });
        s.body.addView(more, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), a, 20, 0, 20, 4));
        s.add(raw);
        return s.show();
    }
}
