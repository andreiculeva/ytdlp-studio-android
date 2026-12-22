package com.ytdlpstudio;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** Every option, grouped into cards. Changes apply to items added afterwards. */
public final class SettingsActivity extends Activity {
    private static final int REQ_TREE = 21, REQ_COOKIES = 22, REQ_LOGIN = 23;
    private DownloadManager mgr;
    private Opts o;
    private TextView destValue, cookiesValue, ytdlpValue;
    private LinearLayout logins;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        mgr = DownloadManager.get(this);
        o = mgr.opts;
        setContentView(build());
    }

    @Override
    protected void onPause() {
        mgr.saveOpts();
        mgr.saveNow();
        super.onPause();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private View build() {
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        LinearLayout bar = Ui.row(this);
        bar.setBackgroundColor(Ui.PANEL);
        bar.setPadding(dp(8), dp(10), dp(16), dp(10));
        Button back = Ui.button(this, "‹  Back", false);
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = Ui.text(this, "Options", 19, Ui.FG, true);
        title.setPadding(dp(14), 0, 0, 0);
        bar.addView(title, Ui.lp(0, Ui.WRAP, 1));
        root.addView(bar);

        ScrollView sv = new ScrollView(this);
        LinearLayout c = Ui.column(this);
        c.setPadding(dp(14), dp(12), dp(14), dp(40));
        sv.addView(c);
        root.addView(sv, Ui.lp(Ui.MATCH, 0, 1));

        // ── format
        LinearLayout k = section(c, "What to download");
        spinner(k, "Mode", new String[]{"Video + Audio", "Audio only", "Video only (no sound)", "Custom format string"},
                new String[]{"video", "audio", "videoonly", "custom"}, () -> o.mode, v -> o.mode = v);
        spinner(k, "Max resolution", MainActivity.QUALITY_LABELS, MainActivity.QUALITY_VALUES, () -> o.quality, v -> o.quality = v);
        spinner(k, "Preferred codec", new String[]{"Any (best available)", "H.264 / AVC (most compatible)", "H.265 / HEVC", "VP9", "AV1"},
                new String[]{"Any", "h264", "h265", "vp9", "av01"}, () -> o.vcodec, v -> o.vcodec = v);
        spinner(k, "Max frame rate", new String[]{"Any", "60", "50", "30", "25", "24"}, null, () -> o.fps, v -> o.fps = v);
        spinner(k, "Merge video+audio into", new String[]{"mp4", "mkv", "webm", "mov"}, null, () -> o.merge, v -> o.merge = v);
        text(k, "Custom format string", "e.g. bv*[height<=1080]+ba/b", () -> o.customFormat, v -> o.customFormat = v);
        note(k, "Codec and resolution are preferences: if not available, the closest match is used.");

        k = section(c, "Audio extraction");
        spinner(k, "Format", MainActivity.AUDIO_LABELS, MainActivity.AUDIO_VALUES, () -> o.audioFormat, v -> o.audioFormat = v);
        spinner(k, "Quality", new String[]{"Best (VBR 0)", "320 kbps", "256 kbps", "192 kbps", "160 kbps", "128 kbps", "96 kbps", "Small (VBR 7)"},
                new String[]{"0", "320K", "256K", "192K", "160K", "128K", "96K", "7"}, () -> o.audioQuality, v -> o.audioQuality = v);
        spinner(k, "Sample rate", new String[]{"Original", "48000", "44100", "32000", "22050"}, null, () -> o.sampleRate, v -> o.sampleRate = v);
        spinner(k, "Channels", new String[]{"Original", "Stereo", "Mono"}, null, () -> o.channels, v -> o.channels = v);
        toggle(k, "Normalise loudness", "EBU R128 (−16 LUFS) so every track plays at a similar volume", () -> o.normalize, v -> o.normalize = v);

        // ── conversion
        k = section(c, "Conversion (FFmpeg)");
        spinner(k, "Convert video to", new String[]{"Keep as downloaded", "mp4", "mkv", "webm", "mov", "avi", "gif"},
                new String[]{"Auto", "mp4", "mkv", "webm", "mov", "avi", "gif"}, () -> o.container, v -> o.container = v);
        toggle(k, "Re-encode", "Off = remux: instant & lossless, only changes the container.\nOn = full re-encode with the settings below (slow on phones).",
                () -> o.recode, v -> o.recode = v);
        spinner(k, "Video encoder", new String[]{"H.264 (libx264)", "H.265 (libx265)", "H.264 hardware (MediaCodec)", "H.265 hardware (MediaCodec)",
                        "VP9 (libvpx)", "AV1 (libaom)", "AV1 (SVT)", "Copy video stream"},
                new String[]{"libx264", "libx265", "h264_mediacodec", "hevc_mediacodec", "libvpx-vp9", "libaom-av1", "libsvtav1", "copy"},
                () -> o.reVcodec, v -> o.reVcodec = v);
        number(k, "Quality (CRF, lower = better)", 0, 63, () -> o.reCrf, v -> o.reCrf = v);
        spinner(k, "Speed preset", new String[]{"ultrafast", "superfast", "veryfast", "faster", "fast", "medium", "slow", "slower", "veryslow"},
                null, () -> o.rePreset, v -> o.rePreset = v);
        spinner(k, "Audio codec", new String[]{"aac", "libopus", "libmp3lame", "flac", "copy"}, null, () -> o.reAcodec, v -> o.reAcodec = v);
        spinner(k, "Audio bitrate", new String[]{"96k", "128k", "160k", "192k", "256k", "320k"}, null, () -> o.reAbitrate, v -> o.reAbitrate = v);
        text(k, "Extra FFmpeg arguments", "e.g. -vf scale=-2:720", () -> o.reExtra, v -> o.reExtra = v);
        note(k, "Hardware encoders are much faster and save battery; CRF is converted to a bitrate for them.");

        // ── extras
        k = section(c, "Embed & metadata");
        toggle(k, "Embed thumbnail / cover art", null, () -> o.embedThumb, v -> o.embedThumb = v);
        toggle(k, "Embed metadata (title, artist…)", null, () -> o.embedMeta, v -> o.embedMeta = v);
        toggle(k, "Embed chapters", null, () -> o.embedChapters, v -> o.embedChapters = v);
        toggle(k, "Also save thumbnail as .jpg", null, () -> o.writeThumb, v -> o.writeThumb = v);
        toggle(k, "Also save description", null, () -> o.writeDesc, v -> o.writeDesc = v);
        toggle(k, "Also save info JSON", null, () -> o.writeInfo, v -> o.writeInfo = v);

        k = section(c, "Subtitles");
        toggle(k, "Download subtitles", null, () -> o.writeSubs, v -> o.writeSubs = v);
        toggle(k, "Include auto-generated", null, () -> o.autoSubs, v -> o.autoSubs = v);
        toggle(k, "Embed into the video", "mp4 / mkv / webm", () -> o.embedSubs, v -> o.embedSubs = v);
        text(k, "Languages", "en.*,it,es   or   all", () -> o.subLangs, v -> o.subLangs = v);
        spinner(k, "Convert to", new String[]{"srt", "ass", "vtt", "lrc", "original"}, null, () -> o.subFormat, v -> o.subFormat = v);

        k = section(c, "SponsorBlock & chapters");
        spinner(k, "SponsorBlock (YouTube)", new String[]{"Off", "Mark as chapters", "Remove segments"},
                new String[]{"Off", "Mark", "Remove"}, () -> o.sponsor, v -> o.sponsor = v);
        text(k, "Categories", "sponsor,intro,outro,selfpromo,interaction…", () -> o.sbCats, v -> o.sbCats = v);
        toggle(k, "Split into one file per chapter", "Great for albums and long mixes", () -> o.splitChapters, v -> o.splitChapters = v);

        k = section(c, "Trim / download a clip");
        toggle(k, "Only download a time range", null, () -> o.section, v -> o.section = v);
        text(k, "Start", "00:01:30", () -> o.secStart, v -> o.secStart = v);
        text(k, "End", "00:02:45  or  inf", () -> o.secEnd, v -> o.secEnd = v);
        toggle(k, "Frame-accurate cuts", "Re-encodes around the cut points (slower)", () -> o.forceKeyframes, v -> o.forceKeyframes = v);

        // ── output
        k = section(c, "Save location & files");
        LinearLayout dr = Ui.row(this);
        LinearLayout dc = Ui.column(this);
        dc.addView(Ui.text(this, "Folder", 14, Ui.FG, false));
        destValue = Ui.text(this, Storage.label(mgr.destUri), 12.5f, Ui.MUTED, false);
        dc.addView(destValue);
        dr.addView(dc, Ui.lp(0, Ui.WRAP, 1));
        Button reset = Ui.button(this, "Default", false);
        reset.setOnClickListener(v -> {
            mgr.setDest("");
            destValue.setText(Storage.label(""));
        });
        Button change = Ui.button(this, "Change", true);
        change.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_TREE);
        });
        dr.addView(reset, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 0, 6, 0));
        dr.addView(change);
        k.addView(dr, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 8));
        EditText tpl = text(k, "File name template", "%(title)s.%(ext)s", () -> o.template, v -> o.template = v);
        Button presets = Ui.button(this, "Template presets…", false);
        String[] tps = {"%(title)s.%(ext)s", "%(title)s [%(id)s].%(ext)s", "%(uploader)s - %(title)s.%(ext)s",
                "%(upload_date>%Y-%m-%d)s - %(title)s.%(ext)s", "%(playlist_index)03d - %(title)s.%(ext)s"};
        presets.setOnClickListener(v -> new AlertDialog.Builder(this).setItems(tps, (d, w) -> tpl.setText(tps[w])).show());
        k.addView(presets, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 0, 0, 6));
        toggle(k, "Download whole playlist", "For links like watch?v=…&list=…", () -> o.playlist, v -> o.playlist = v);
        text(k, "Playlist items", "1-5   ·   1,3,7   ·   -5:  (last five)", () -> o.playlistItems, v -> o.playlistItems = v);
        toggle(k, "Skip unavailable items, keep going", null, () -> o.ignoreErrors, v -> o.ignoreErrors = v);
        toggle(k, "ASCII-only file names", null, () -> o.restrict, v -> o.restrict = v);
        toggle(k, "Remember downloads (archive)", "Skips anything already downloaded — perfect for syncing a channel or playlist",
                () -> o.useArchive, v -> o.useArchive = v);
        Button clearArchive = Ui.button(this, "Clear download archive", false);
        clearArchive.setOnClickListener(v -> {
            File f = mgr.archiveFile();
            boolean ok = !f.exists() || f.delete();
            toast(ok ? "Archive cleared" : "Couldn't clear archive");
        });
        k.addView(clearArchive, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 4, 0, 6));
        toggle(k, "Use download time as file date", "Off = file date is set to the upload date", () -> o.noMtime, v -> o.noMtime = v);
        note(k, "Only the finished file is saved to your folder. Partial downloads, separate video/audio streams and temporary files are deleted automatically.");

        // ── logins
        k = section(c, "Website logins");
        logins = Ui.column(this);
        k.addView(logins);
        Button addLogin = Ui.button(this, "＋  Sign in to a website", true);
        addLogin.setOnClickListener(v -> pickSite());
        k.addView(addLogin, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 6, 0, 0));
        note(k, "For private, age-restricted or members-only content on accounts you own. Logins stay on this phone and are only sent to the website they belong to.");
        showLogins();

        // ── network
        k = section(c, "Network");
        number(k, "Fragment threads (per download)", 1, 32, () -> o.fragThreads, v -> o.fragThreads = v);
        number(k, "Retries", 0, 100, () -> o.retries, v -> o.retries = v);
        text(k, "Speed limit per download", "e.g. 2M or 500K (empty = unlimited)", () -> o.rateLimit, v -> o.rateLimit = v);
        number(k, "Wait between playlist items (s)", 0, 600, () -> o.sleep, v -> o.sleep = v);
        text(k, "Proxy", "http://host:port  or  socks5://host:port", () -> o.proxy, v -> o.proxy = v);
        text(k, "User-Agent", "(default)", () -> o.userAgent, v -> o.userAgent = v);
        LinearLayout cr = Ui.row(this);
        LinearLayout cc = Ui.column(this);
        cc.addView(Ui.text(this, "Cookies file (for sites without a saved login)", 14, Ui.FG, false));
        cookiesValue = Ui.text(this, o.cookiesPath.isEmpty() ? "None" : "cookies.txt loaded", 12.5f, Ui.MUTED, false);
        cc.addView(cookiesValue);
        cr.addView(cc, Ui.lp(0, Ui.WRAP, 1));
        Button pickC = Ui.button(this, "Pick", false);
        pickC.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startActivityForResult(i, REQ_COOKIES);
        });
        pickC.setOnLongClickListener(v -> {
            o.cookiesPath = "";
            cookiesValue.setText("None");
            return true;
        });
        cr.addView(pickC);
        k.addView(cr, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 6, 0, 6));
        toggle(k, "Don't verify HTTPS certificates", null, () -> o.noCheckCert, v -> o.noCheckCert = v);

        // ── advanced / app
        k = section(c, "Advanced");
        text(k, "Extra yt-dlp arguments", "e.g. --match-filter \"duration>60\"", () -> o.extraArgs, v -> o.extraArgs = v);
        Button cmd = Ui.button(this, "Show yt-dlp command", false);
        cmd.setOnClickListener(v -> {
            String s = ArgsBuilder.preview(o, new File("/…/work"), "URL");
            TextView t = Ui.text(this, s, 12, Ui.FG, false);
            t.setTypeface(Typeface.MONOSPACE);
            t.setTextIsSelectable(true);
            t.setPadding(dp(18), dp(12), dp(18), dp(12));
            ScrollView w = new ScrollView(this);
            w.addView(t);
            new AlertDialog.Builder(this).setTitle("Command for current options").setView(w)
                    .setNeutralButton("Copy", (d, x) -> {
                        ClipboardManager cm = getSystemService(ClipboardManager.class);
                        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("cmd", s));
                    })
                    .setPositiveButton("Close", null).show();
        });
        k.addView(cmd, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 6, 0, 0));

        k = section(c, "App");
        number(k, "Parallel downloads", 1, 8, () -> mgr.maxParallel, mgr::setMaxParallel);
        toggle(k, "Start downloading as soon as items are added", null, () -> mgr.autostart, v -> mgr.autostart = v);
        LinearLayout yr = Ui.row(this);
        LinearLayout yc = Ui.column(this);
        yc.addView(Ui.text(this, "yt-dlp engine", 14, Ui.FG, false));
        ytdlpValue = Ui.text(this, mgr.engineReady ? "version " + mgr.ytdlpVersion : "starting…", 12.5f, Ui.MUTED, false);
        yc.addView(ytdlpValue);
        yr.addView(yc, Ui.lp(0, Ui.WRAP, 1));
        Button upd = Ui.button(this, "Update", true);
        upd.setOnClickListener(v -> {
            upd.setEnabled(false);
            ytdlpValue.setText("Updating…");
            mgr.updateYtdlp(msg -> {
                upd.setEnabled(true);
                ytdlpValue.setText(msg);
                toast(msg);
            });
        });
        yr.addView(upd);
        k.addView(yr, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 4, 0, 6));
        note(k, "Sites change often — if downloads start failing, tap Update first.");
        Button resetAll = Ui.button(this, "Reset all options", false);
        resetAll.setTextColor(Ui.RED);
        resetAll.setOnClickListener(v -> new AlertDialog.Builder(this).setMessage("Reset every option to its default?")
                .setPositiveButton("Reset", (d, w) -> {
                    mgr.opts = new Opts();
                    mgr.saveOpts();
                    recreate();
                }).setNegativeButton("Cancel", null).show());
        k.addView(resetAll, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 8, 0, 0));
        TextView about = Ui.text(this, "yt-dlp Studio 1.3 · yt-dlp + Python + FFmpeg run on-device", 12, Ui.DIM, false);
        about.setGravity(Gravity.CENTER);
        about.setPadding(0, dp(18), 0, 0);
        c.addView(about, Ui.lp(Ui.MATCH, Ui.WRAP));
        return root;
    }

    // ───────────────────────────────────────────── website logins
    private void showLogins() {
        logins.removeAllViews();
        for (Site s : Accounts.list(this)) {
            LinearLayout r = Ui.row(this);
            LinearLayout col = Ui.column(this);
            col.addView(Ui.text(this, s.name, 14.5f, Ui.FG, false));
            String when = java.text.DateFormat.getDateInstance().format(new java.util.Date(Accounts.file(this, s).lastModified()));
            col.addView(Ui.text(this, "✓ Signed in · " + when, 12, Ui.GREEN, false));
            r.addView(col, Ui.lp(0, Ui.WRAP, 1));
            Button out = Ui.button(this, "Sign out", false);
            out.setOnClickListener(v -> {
                Accounts.signOut(this, s);
                showLogins();
                toast("Signed out of " + s.name);
            });
            r.addView(out);
            logins.addView(r, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 4, 0, 4));
        }
        if (logins.getChildCount() == 0) logins.addView(Ui.text(this, "No saved logins", 13, Ui.DIM, false));
    }

    private void pickSite() {
        String[] names = new String[Site.KNOWN.length + 1];
        for (int i = 0; i < Site.KNOWN.length; i++) names[i] = Site.KNOWN[i].name;
        names[names.length - 1] = "Another website…";
        new AlertDialog.Builder(this).setTitle("Sign in to").setItems(names, (d, w) -> {
            if (w < Site.KNOWN.length) {
                startActivityForResult(LoginActivity.intent(this, Site.KNOWN[w], false), REQ_LOGIN);
                return;
            }
            EditText e = Ui.edit(this, "example.com", false);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            LinearLayout box = Ui.column(this);
            box.setPadding(dp(22), dp(10), dp(22), 0);
            box.addView(e);
            new AlertDialog.Builder(this).setTitle("Website address").setView(box).setPositiveButton("Open", (d2, w2) -> {
                String u = e.getText().toString().trim();
                if (!u.contains("://")) u = "https://" + u;
                Site s = Site.of(u);
                if (s == null || !s.key.contains(".")) toast("That doesn't look like a website address");
                else startActivityForResult(LoginActivity.intent(this, s, false), REQ_LOGIN);
            }).setNegativeButton("Cancel", null).show();
        }).show();
    }

    // ───────────────────────────────────────────── builders
    private LinearLayout section(LinearLayout parent, String title) {
        LinearLayout k = Ui.card(this);
        k.addView(Ui.sectionTitle(this, title));
        parent.addView(k, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 12));
        return k;
    }

    private TextView label(LinearLayout k, String s) {
        TextView t = Ui.text(this, s, 13, Ui.MUTED, false);
        t.setPadding(dp(2), dp(6), 0, dp(4));
        k.addView(t);
        return t;
    }

    private void note(LinearLayout k, String s) {
        TextView t = Ui.text(this, s, 12, Ui.DIM, false);
        t.setPadding(dp(2), dp(8), 0, 0);
        k.addView(t);
    }

    private void spinner(LinearLayout k, String label, String[] labels, String[] values, Supplier<String> get, Consumer<String> set) {
        String[] vals = values == null ? labels : values;
        label(k, label);
        Spinner s = Ui.spinner(this, labels);
        int idx = MainActivity.indexOf(vals, get.get());
        s.setSelection(Math.max(0, idx), false);
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                set.accept(vals[pos]);
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });
        k.addView(s, Ui.margins(Ui.lp(Ui.MATCH, dp(44)), this, 0, 0, 0, 4));
    }

    private void toggle(LinearLayout k, String label, String hint, Supplier<Boolean> get, Consumer<Boolean> set) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, dp(6), 0, dp(6));
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, label, 14.5f, Ui.FG, false));
        if (hint != null) col.addView(Ui.text(this, hint, 12, Ui.DIM, false));
        r.addView(col, Ui.lp(0, Ui.WRAP, 1));
        Switch sw = new Switch(this);
        Ui.tintSwitch(sw);
        sw.setChecked(get.get());
        sw.setOnCheckedChangeListener((b, v) -> set.accept(v));
        r.addView(sw);
        r.setOnClickListener(v -> sw.toggle());
        k.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP));
    }

    private EditText text(LinearLayout k, String label, String hint, Supplier<String> get, Consumer<String> set) {
        label(k, label);
        EditText e = Ui.edit(this, hint, false);
        e.setText(get.get());
        e.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                set.accept(s.toString());
            }
        });
        k.addView(e, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 4));
        return e;
    }

    private void number(LinearLayout k, String label, int min, int max, IntSupplier get, IntConsumer set) {
        label(k, label);
        LinearLayout r = Ui.row(this);
        Button minus = Ui.button(this, "−", false);
        Button plus = Ui.button(this, "+", false);
        EditText e = Ui.edit(this, "", false);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setGravity(Gravity.CENTER);
        e.setText(String.valueOf(get.getAsInt()));
        e.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                try {
                    int v = Integer.parseInt(s.toString().trim());
                    set.accept(Math.max(min, Math.min(max, v)));
                } catch (NumberFormatException ignored) {
                }
            }
        });
        minus.setOnClickListener(v -> e.setText(String.valueOf(Math.max(min, get.getAsInt() - 1))));
        plus.setOnClickListener(v -> e.setText(String.valueOf(Math.min(max, get.getAsInt() + 1))));
        r.addView(minus, Ui.lp(dp(52), Ui.WRAP));
        r.addView(e, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 6, 0, 6, 0));
        r.addView(plus, Ui.lp(dp(52), Ui.WRAP));
        k.addView(r, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 4));
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_LOGIN) {
            showLogins();
            String key = res == RESULT_OK && data != null ? data.getStringExtra(LoginActivity.EXTRA_SITE) : null;
            if (key != null) {
                int n = mgr.retryAfterLogin(Site.byKey(key));
                toast("Signed in to " + Site.byKey(key).name + (n > 0 ? " · retrying " + n + " failed" : ""));
            }
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_TREE) {
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (SecurityException ignored) {
            }
            mgr.setDest(uri.toString());
            destValue.setText(Storage.label(uri.toString()));
        } else if (req == REQ_COOKIES) {
            try {
                File f = Storage.importFile(this, uri, "cookies.txt");
                o.cookiesPath = f.getAbsolutePath();
                cookiesValue.setText("cookies.txt loaded");
                toast("Cookies loaded");
            } catch (Exception e) {
                toast("Couldn't read that file: " + e.getMessage());
            }
        }
    }
}
