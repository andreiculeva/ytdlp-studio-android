package com.ytdlpstudio;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Explains a failed download in plain words and offers the buttons that can fix it. */
final class ProblemDialog {
    /** What the buttons do; supplied by the screen that shows the dialog. */
    interface Actions {
        void signIn(Site s, boolean importFile);

        void retry();

        void retryWithPassword(String password);

        void updateAndRetry();

        void bestFormat();

        void openLink();

        void options();

        void pickFolder();
    }

    private ProblemDialog() {
    }

    static AlertDialog show(Activity a, Problem p, String url, String itemTitle, String details, Actions act) {
        Site site = Site.of(url);
        LinearLayout box = Ui.column(a);
        int pad = Ui.dp(a, 20);
        box.setPadding(pad, pad, pad, Ui.dp(a, 12));
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        AlertDialog dlg = new AlertDialog.Builder(a).setView(sv).create();

        boolean amber = p.kind == Problem.Kind.LOGIN || p.kind == Problem.Kind.PASSWORD || p.kind == Problem.Kind.UPCOMING || p.kind == Problem.Kind.RATE_LIMIT;
        LinearLayout head = Ui.row(a);
        TextView icon = Ui.text(a, p.kind == Problem.Kind.LOGIN || p.kind == Problem.Kind.PASSWORD ? "🔑" : p.kind == Problem.Kind.UPCOMING ? "⏰" : "!", 20, amber ? Ui.AMBER : Ui.RED, true);
        icon.setGravity(android.view.Gravity.CENTER);
        icon.setBackground(Ui.round(a, amber ? 0x33FFB547 : 0x33FF5D73, 22));
        head.addView(icon, Ui.lp(Ui.dp(a, 44), Ui.dp(a, 44)));
        TextView title = Ui.text(a, p.title, 18, Ui.FG, true);
        title.setPadding(Ui.dp(a, 12), 0, 0, 0);
        head.addView(title, Ui.lp(0, Ui.WRAP, 1));
        box.addView(head);
        if (itemTitle != null && !itemTitle.isEmpty()) {
            TextView it = Ui.text(a, itemTitle, 12.5f, Ui.DIM, false);
            it.setMaxLines(2);
            it.setEllipsize(android.text.TextUtils.TruncateAt.END);
            it.setPadding(0, Ui.dp(a, 12), 0, 0);
            box.addView(it);
        }
        TextView body = Ui.text(a, p.body, 14.5f, Ui.FG, false);
        body.setLineSpacing(0, 1.15f);
        body.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 10));
        box.addView(body);

        boolean saved = Accounts.has(a, site);
        switch (p.kind) {
            case LOGIN:
                if (site != null) {
                    btn(box, dlg, saved ? "Sign in to " + site.name + " again" : "Sign in to " + site.name, true, () -> act.signIn(site, false));
                    btn(box, dlg, "Use a cookies.txt file", false, () -> act.signIn(site, true));
                }
                if (saved) btn(box, dlg, "Update yt-dlp and try again", false, act::updateAndRetry);
                btn(box, dlg, "Try again", false, act::retry);
                break;
            case PASSWORD: {
                EditText e = Ui.edit(a, "Video password", false);
                e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                box.addView(e, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 4, 0, 4));
                Button b = add(box, "Unlock and download", true);
                b.setOnClickListener(v -> {
                    String s = e.getText().toString();
                    if (s.isEmpty()) {
                        e.setError("Enter the password");
                        return;
                    }
                    dlg.dismiss();
                    act.retryWithPassword(s);
                });
                break;
            }
            case GEO:
                btn(box, dlg, "Set up a proxy in Options", true, act::options);
                btn(box, dlg, "Try again", false, act::retry);
                break;
            case STORAGE:
                btn(box, dlg, "Choose another folder", true, act::pickFolder);
                btn(box, dlg, "Try again", false, act::retry);
                break;
            case FORMAT:
                btn(box, dlg, "Download the best available", true, act::bestFormat);
                break;
            case CONVERT:
                btn(box, dlg, "Open Options", true, act::options);
                btn(box, dlg, "Try again", false, act::retry);
                break;
            case UNSUPPORTED:
            case OUTDATED:
            case UNKNOWN:
                btn(box, dlg, "Update yt-dlp and try again", true, act::updateAndRetry);
                btn(box, dlg, "Open link in browser", false, act::openLink);
                break;
            case GONE:
            case NO_MEDIA:
            case DRM:
                btn(box, dlg, "Open link in browser", true, act::openLink);
                if (p.kind != Problem.Kind.DRM) btn(box, dlg, "Try again", false, act::retry);
                break;
            default:
                btn(box, dlg, "Try again", true, act::retry);
                if (p.kind == Problem.Kind.BLOCKED) btn(box, dlg, "Update yt-dlp and try again", false, act::updateAndRetry);
        }
        if (p.kind != Problem.Kind.LOGIN && p.loginMayHelp && site != null)
            btn(box, dlg, (saved ? "Sign in to " + site.name + " again" : "Sign in to " + site.name), false, () -> act.signIn(site, false));

        TextView raw = Ui.text(a, details == null || details.trim().isEmpty() ? "No details" : details.trim(), 11.5f, Ui.MUTED, false);
        raw.setTypeface(Typeface.MONOSPACE);
        raw.setTextIsSelectable(true);
        raw.setBackground(Ui.round(a, Ui.ENTRY, 10));
        int q = Ui.dp(a, 10);
        raw.setPadding(q, q, q, q);
        raw.setVisibility(View.GONE);
        Button more = Ui.button(a, "Technical details  ▾", false);
        more.setBackground(null);
        more.setTextColor(Ui.MUTED);
        more.setOnClickListener(v -> {
            boolean open = raw.getVisibility() != View.VISIBLE;
            raw.setVisibility(open ? View.VISIBLE : View.GONE);
            more.setText(open ? "Technical details  ▴" : "Technical details  ▾");
        });
        LinearLayout foot = Ui.row(a);
        foot.addView(more, Ui.lp(0, Ui.WRAP, 1));
        Button close = Ui.button(a, "Close", false);
        close.setBackground(null);
        close.setOnClickListener(v -> dlg.dismiss());
        foot.addView(close);
        box.addView(foot, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 4, 0, 0));
        box.addView(raw, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), a, 0, 4, 0, 8));
        dlg.show();
        if (dlg.getWindow() != null) dlg.getWindow().setBackgroundDrawable(
                new android.graphics.drawable.InsetDrawable(Ui.round(a, Ui.CARD, 20, Ui.BORDER), Ui.dp(a, 16)));
        return dlg;
    }

    private static Button add(LinearLayout box, String text, boolean primary) {
        Button b = Ui.button(box.getContext(), text, primary);
        box.addView(b, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), box.getContext(), 0, 4, 0, 4));
        return b;
    }

    private static void btn(LinearLayout box, AlertDialog dlg, String text, boolean primary, Runnable r) {
        add(box, text, primary).setOnClickListener(v -> {
            dlg.dismiss();
            r.run();
        });
    }
}
