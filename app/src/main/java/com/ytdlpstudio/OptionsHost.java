package com.ytdlpstudio;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Every option, in groups that open in place. A page of its own on phones; on large screens the main page shows it
 * beside the queue. Changes apply to downloads added afterwards.
 */
abstract class OptionsHost extends Activity {
    private static final int REQ_TREE = 21, REQ_COOKIES = 22, REQ_LOGIN = 23;
    private static final int URL_TYPE = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI;
    private DownloadManager mgr;
    private Opts o;
    private ValueRow destRow, cookiesRow;
    private LinearLayout page, cluster;
    private ScrollView scroll;
    private Runnable refreshLogins = () -> {
    };
    private String open = "";
    private Group openGroup;

    private final List<Group> groups = new ArrayList<>();

    /** Something here was changed. */
    void optionsChanged() {
    }

    String openOptions() {
        return openGroup == null ? "" : openGroup.key;
    }

    /** Brings this page in line after the options were changed elsewhere. */
    void syncOptions() {
        for (Group g : groups) g.sub.setText(g.summary.get());
        if (openGroup != null) openGroup.refill();
    }

    void showOptions(String key) {
        for (Group g : groups) if (g.key.equals(key)) {
            if (openGroup != g) g.toggle();
            else scroll.smoothScrollTo(0, Math.max(0, g.top() - dp(8)));
        }
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private void say(String s) {
        Snack.show(this, s);
    }

    // ───────────────────────────────────────────── groups that open in place
    private final class Group {
        final String key;
        final LinearLayout box, body;
        final TextView sub;
        final ImageView chev;
        final Supplier<String> summary;
        final Consumer<Form> fill;

        Group(String key, int icon, String title, Supplier<String> summary, Consumer<Form> fill) {
            this.key = key;
            this.summary = summary;
            this.fill = fill;
            box = Ui.column(OptionsHost.this);
            LinearLayout h = Ui.row(OptionsHost.this);
            h.setMinimumHeight(dp(64));
            h.setPadding(dp(16), dp(10), dp(14), dp(10));
            h.setBackground(Ui.ripple(OptionsHost.this, 0, 14));
            h.addView(Ui.icon(OptionsHost.this, icon, Ui.FG, 22), Ui.margins(Ui.lp(dp(22), dp(22)), OptionsHost.this, 0, 0, 16, 0));
            LinearLayout col = Ui.column(OptionsHost.this);
            col.addView(Ui.text(OptionsHost.this, title, 15.5f, Ui.FG, true));
            sub = Ui.text(OptionsHost.this, summary.get(), 13.5f, Ui.MUTED, false);
            Form.ellipsize(sub, 1);
            sub.setPadding(0, dp(3), 0, 0);
            col.addView(sub);
            h.addView(col, Ui.lp(0, Ui.WRAP, 1));
            chev = Ui.icon(OptionsHost.this, R.drawable.ic_chevron_down, Ui.DIM, 20);
            h.addView(chev);
            h.setOnClickListener(v -> toggle());
            box.addView(h);
            body = Ui.column(OptionsHost.this);
            body.setBackgroundColor(0xFF1F2328);
            body.setVisibility(View.GONE);
            box.addView(body);
        }

        void sync() {
            sub.setText(summary.get());
            optionsChanged();
        }

        void refill() {
            body.removeAllViews();
            fill.accept(new Form(OptionsHost.this, body, this::sync));
        }

        int top() {
            return box.getTop() + ((View) box.getParent()).getTop();
        }

        void expand(boolean on) {
            if (on && body.getChildCount() == 0) fill.accept(new Form(OptionsHost.this, body, this::sync));
            body.setVisibility(on ? View.VISIBLE : View.GONE);
            chev.animate().rotation(on ? 180 : 0).setDuration(200).start();
        }

        void toggle() {
            boolean on = body.getVisibility() != View.VISIBLE;
            TransitionManager.beginDelayedTransition(page, new AutoTransition().setOrdering(AutoTransition.ORDERING_TOGETHER).setDuration(200));
            if (openGroup != null && openGroup != this) openGroup.expand(false);
            expand(on);
            openGroup = on ? this : null;
            if (on) page.postDelayed(() -> scroll.smoothScrollTo(0, Math.max(0, top() - dp(8))), 220);
        }
    }

    private void cluster() {
        cluster = Ui.column(this);
        cluster.setBackground(Ui.round(this, Ui.SURFACE, 14));
        cluster.setClipToOutline(true);
        page.addView(cluster, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 14));
    }

    private void group(String key, int icon, String title, Supplier<String> summary, Consumer<Form> fill) {
        if (cluster.getChildCount() > 0) cluster.addView(Ui.line(this), Ui.margins(Ui.lp(Ui.MATCH, Math.max(1, dp(.75f))), this, 54, 0, 0, 0));
        Group g = new Group(key, icon, title, summary, fill);
        groups.add(g);
        cluster.addView(g.box);
        if (key.equals(open)) {
            g.expand(true);
            openGroup = g;
        }
    }

    private static String name(String[] labels, String[] vals, String v) {
        return labels[Math.max(0, MainActivity.indexOf(vals, v))];
    }

    private static String list(String none, Object... pairs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) if ((Boolean) pairs[i]) sb.append(sb.length() > 0 ? ", " : "").append(pairs[i + 1]);
        if (sb.length() == 0) return none;
        return Character.toUpperCase(sb.charAt(0)) + sb.substring(1);
    }

    /** Back button and title used by the plain screens. */
    static LinearLayout topBar(Activity a, String title) {
        LinearLayout bar = Ui.row(a);
        bar.setPadding(Ui.dp(a, 6), Ui.dp(a, 6), Ui.dp(a, 8), Ui.dp(a, 6));
        View back = Ui.iconButton(a, R.drawable.ic_chevron_left, "Back");
        back.setOnClickListener(v -> a.finish());
        bar.addView(back);
        TextView t = Ui.text(a, title, 21, Ui.FG, true);
        bar.addView(t, Ui.margins(Ui.lp(0, Ui.WRAP, 1), a, 4, 0, 0, 0));
        return bar;
    }

    /** Everything, in a view that scrolls by itself. `open` is the group to start with. */
    final ScrollView optionsPage(String open) {
        mgr = DownloadManager.get(this);
        o = mgr.opts;
        this.open = open == null ? "" : open;
        groups.clear();
        openGroup = null;
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        page = Ui.column(this);
        page.setPadding(dp(16), dp(6), dp(16), dp(32));
        scroll.addView(page);
        String[] modeL = {"Video with sound", "Audio only", "Video without sound", "Custom format"}, modeV = {"video", "audio", "videoonly", "custom"};
        cluster();
        group("video", R.drawable.ic_film, "Video", () -> o.mode.equals("custom") ? "Custom format: " + o.customFormat
                : o.merge.toUpperCase(Locale.ROOT) + ", " + (o.quality.equals("Best") ? "best quality" : "up to " + o.quality), f -> {
            f.select("What to download", modeL, modeV, () -> o.mode, v -> o.mode = v);
            f.select("Highest quality", MainActivity.QUALITY_LABELS, MainActivity.QUALITY_VALUES, () -> o.quality, v -> o.quality = v);
            f.select("File type", new String[]{"MP4", "MKV", "WebM", "MOV"}, new String[]{"mp4", "mkv", "webm", "mov"}, () -> o.merge, v -> o.merge = v);
            f.select("Preferred codec", new String[]{"Best available", "H.264 (plays everywhere)", "H.265 / HEVC", "VP9", "AV1"},
                    new String[]{"Any", "h264", "h265", "vp9", "av01"}, () -> o.vcodec, v -> o.vcodec = v);
            f.select("Highest frame rate", new String[]{"Any", "60 fps", "50 fps", "30 fps", "25 fps", "24 fps"}, new String[]{"Any", "60", "50", "30", "25", "24"}, () -> o.fps, v -> o.fps = v);
            f.text("Custom format", "A yt-dlp format rule. Used when What to download is set to Custom format.", "bv*[height<=1080]+ba/b", "Not set", Sheet.CODE, () -> o.customFormat, v -> o.customFormat = v);
            f.note("When a site doesn't offer your exact choice, the closest match is used.");
        });
        group("audio", R.drawable.ic_music, "Audio", () -> name(MainActivity.AUDIO_LABELS, MainActivity.AUDIO_VALUES, o.audioFormat) + (o.normalize ? ", even loudness" : ""), f -> {
            f.select("Format", MainActivity.AUDIO_LABELS, MainActivity.AUDIO_VALUES, () -> o.audioFormat, v -> o.audioFormat = v);
            f.select("Quality", new String[]{"Best", "320 kbps", "256 kbps", "192 kbps", "160 kbps", "128 kbps", "96 kbps", "Smallest file"},
                    new String[]{"0", "320K", "256K", "192K", "160K", "128K", "96K", "7"}, () -> o.audioQuality, v -> o.audioQuality = v);
            f.select("Sample rate", RATE_L, RATE_V, () -> o.sampleRate, v -> o.sampleRate = v);
            f.select("Channels", new String[]{"Original", "Stereo", "Mono"}, null, () -> o.channels, v -> o.channels = v);
            f.toggle("Even out loudness", "Every track plays at a similar volume", () -> o.normalize, v -> o.normalize = v);
        });
        String[] contL = {"Keep as downloaded", "MP4", "MKV", "WebM", "MOV", "AVI", "Animated GIF"}, contV = {"Auto", "mp4", "mkv", "webm", "mov", "avi", "gif"};
        group("convert", R.drawable.ic_refresh_cw, "Convert after download", () -> o.container.equals("Auto") ? "Off" : "To " + name(contL, contV, o.container) + (o.recode ? ", re-encoded" : ""), f -> {
            f.select("Convert videos to", contL, contV, () -> o.container, v -> o.container = v);
            f.toggle("Re-encode", "Off: only the file type changes, instantly and without quality loss. On: uses the settings below, which is slow on phones.", () -> o.recode, v -> o.recode = v);
            f.select("Video encoder", new String[]{"H.264", "H.265", "H.264, hardware", "H.265, hardware", "VP9", "AV1 (libaom)", "AV1 (SVT)", "Keep the original video"},
                    new String[]{"libx264", "libx265", "h264_mediacodec", "hevc_mediacodec", "libvpx-vp9", "libaom-av1", "libsvtav1", "copy"}, () -> o.reVcodec, v -> o.reVcodec = v);
            f.number("Compression", "Lower looks better, higher is smaller", 0, 63, () -> o.reCrf, v -> o.reCrf = v);
            f.select("Encoding speed", SPEED_L, SPEED_V, () -> o.rePreset, v -> o.rePreset = v);
            f.select("Audio encoder", new String[]{"AAC", "Opus", "MP3", "FLAC", "Keep the original audio"}, new String[]{"aac", "libopus", "libmp3lame", "flac", "copy"}, () -> o.reAcodec, v -> o.reAcodec = v);
            f.select("Audio bitrate", new String[]{"96 kbps", "128 kbps", "160 kbps", "192 kbps", "256 kbps", "320 kbps"}, new String[]{"96k", "128k", "160k", "192k", "256k", "320k"}, () -> o.reAbitrate, v -> o.reAbitrate = v);
            f.text("Extra FFmpeg arguments", "Added to the conversion command.", "-vf scale=-2:720", "None", Sheet.CODE, () -> o.reExtra, v -> o.reExtra = v);
            f.note("Hardware encoders are much faster and use less battery.");
        });

        cluster();
        group("files", R.drawable.ic_folder, "Saving files", () -> Storage.label(mgr.destUri), f -> {
            destRow = new ValueRow(this, 0, "Folder", Storage.label(mgr.destUri), this::folderSheet);
            f.add(destRow);
            String[] tl = {"Title", "Title and video ID", "Uploader, then title", "Date, then title", "Playlist number, then title"};
            String[] tv = {"%(title)s.%(ext)s", "%(title)s [%(id)s].%(ext)s", "%(uploader)s - %(title)s.%(ext)s", "%(upload_date>%Y-%m-%d)s - %(title)s.%(ext)s", "%(playlist_index)03d - %(title)s.%(ext)s"};
            ValueRow[] nr = new ValueRow[1];
            Supplier<String> cur = () -> {
                int i = MainActivity.indexOf(tv, o.template);
                return i < 0 ? o.template : tl[i];
            };
            nr[0] = new ValueRow(this, 0, "File names", cur.get(), () -> {
                Sheet s = new Sheet(this).title("File names");
                for (int i = 0; i < tl.length; i++) {
                    int n = i;
                    s.item(0, tl[i], null, Ui.FG, tv[i].equals(o.template), () -> {
                        o.template = tv[n];
                        nr[0].set(cur.get());
                    });
                }
                s.item(0, "Write your own", o.template, () -> Sheet.input(this, "File name template", "Uses yt-dlp's template fields.", tv[0], o.template, Sheet.CODE, "Save", v -> {
                    o.template = v.isEmpty() ? tv[0] : v;
                    nr[0].set(cur.get());
                }));
                s.show();
            });
            f.add(nr[0]);
            f.toggle("Download whole playlists", "For links that point to one video inside a playlist", () -> o.playlist, v -> o.playlist = v);
            f.text("Playlist items", "Choose which items to download. Examples: 1-5 for the first five, 1,3,7 for single items, -5: for the last five.", "1-5", "All", Sheet.CODE, () -> o.playlistItems, v -> o.playlistItems = v);
            f.toggle("Keep going when an item fails", null, () -> o.ignoreErrors, v -> o.ignoreErrors = v);
            f.toggle("Skip what I already downloaded", "Handy for keeping up with a channel or playlist", () -> o.useArchive, v -> o.useArchive = v);
            f.toggle("Simple file names", "Only plain letters, numbers and dashes", () -> o.restrict, v -> o.restrict = v);
            f.toggle("Date files by download time", "Off: files carry the date the video was published", () -> o.noMtime, v -> o.noMtime = v);
            f.action(R.drawable.ic_history, "Forget download history", "Lets you download everything again", () -> {
                File h = mgr.archiveFile();
                say(!h.exists() || h.delete() ? "Download history cleared" : "Couldn't clear the history");
            });
            f.note("Only the finished file is kept. Partial and temporary files are deleted for you.");
        });
        group("logins", R.drawable.ic_key_round, "Website logins", () -> {
            List<Site> l = Accounts.list(this);
            if (l.isEmpty()) return "None saved";
            StringBuilder sb = new StringBuilder();
            for (Site s : l) sb.append(sb.length() > 0 ? ", " : "").append(s.name);
            return sb.toString();
        }, f -> {
            LinearLayout rows = Ui.column(this);
            f.add(rows);
            refreshLogins = () -> {
                rows.removeAllViews();
                for (Site s : Accounts.list(this)) rows.addView(loginRow(s));
                if (rows.getChildCount() == 0) {
                    TextView t = Ui.text(this, "No saved logins", 15, Ui.MUTED, false);
                    t.setPadding(dp(16), dp(16), dp(16), dp(16));
                    rows.addView(t);
                }
                if (openGroup != null) openGroup.sync();
            };
            refreshLogins.run();
            f.action(R.drawable.ic_plus, "Sign in to a website", null, this::pickSite);
            f.note("For private, age-restricted or members-only content on accounts you own. Logins stay on this phone and are only sent to the website they belong to.");
        });

        cluster();
        group("subs", R.drawable.ic_captions, "Subtitles", () -> o.writeSubs || o.autoSubs ? "On, " + o.subLangs : "Off", f -> {
            f.toggle("Download subtitles", null, () -> o.writeSubs, v -> o.writeSubs = v);
            f.toggle("Include automatic subtitles", "Machine-made ones, when there is nothing better", () -> o.autoSubs, v -> o.autoSubs = v);
            f.toggle("Put them inside the video", "Works with MP4, MKV and WebM", () -> o.embedSubs, v -> o.embedSubs = v);
            f.text("Languages", "Language codes separated by commas, or all.", "en.*,it,es", "Any", Sheet.CODE, () -> o.subLangs, v -> o.subLangs = v);
            f.select("Subtitle format", new String[]{"SRT", "ASS", "VTT", "LRC", "Original"}, new String[]{"srt", "ass", "vtt", "lrc", "original"}, () -> o.subFormat, v -> o.subFormat = v);
        });
        group("tags", R.drawable.ic_image, "Cover art and tags", () -> list("Off", o.embedThumb, "cover art", o.embedMeta, "title and artist", o.embedChapters, "chapters"), f -> {
            f.toggle("Add cover art", null, () -> o.embedThumb, v -> o.embedThumb = v);
            f.toggle("Add title, artist and date", null, () -> o.embedMeta, v -> o.embedMeta = v);
            f.toggle("Add chapters", null, () -> o.embedChapters, v -> o.embedChapters = v);
            f.toggle("Save the picture as a separate JPG", null, () -> o.writeThumb, v -> o.writeThumb = v);
            f.toggle("Save the description as a text file", null, () -> o.writeDesc, v -> o.writeDesc = v);
            f.toggle("Save all details as a JSON file", null, () -> o.writeInfo, v -> o.writeInfo = v);
        });
        String[] sbL = {"Off", "Mark as chapters", "Cut out"}, sbV = {"Off", "Mark", "Remove"};
        group("sponsor", R.drawable.ic_bookmark, "Sponsors and chapters", () -> list("Off", !o.sponsor.equals("Off"), "sponsors " + (o.sponsor.equals("Mark") ? "marked" : "cut out"), o.splitChapters, "one file per chapter"), f -> {
            f.select("Sponsored parts on YouTube", sbL, sbV, () -> o.sponsor, v -> o.sponsor = v);
            f.text("What counts", "SponsorBlock categories separated by commas: sponsor, selfpromo, interaction, intro, outro, preview, music_offtopic, filler.", "sponsor,selfpromo", "None", Sheet.CODE, () -> o.sbCats, v -> o.sbCats = v);
            f.toggle("One file per chapter", "Good for albums and long mixes", () -> o.splitChapters, v -> o.splitChapters = v);
        });
        group("clip", R.drawable.ic_scissors, "Download only a clip", () -> o.section ? "From " + o.secStart + " to " + o.secEnd : "Off", f -> {
            f.toggle("Download only a part", null, () -> o.section, v -> o.section = v);
            f.text("Start", "Hours, minutes and seconds.", "00:01:30", "Beginning", Sheet.CODE, () -> o.secStart, v -> o.secStart = v);
            f.text("End", "Hours, minutes and seconds, or inf for the end of the video.", "00:02:45", "End of video", Sheet.CODE, () -> o.secEnd, v -> o.secEnd = v);
            f.toggle("Cut exactly on time", "Slower, because the video around the cuts is re-encoded", () -> o.forceKeyframes, v -> o.forceKeyframes = v);
        });

        cluster();
        group("network", R.drawable.ic_gauge, "Speed and network", () -> (mgr.maxParallel == 1 ? "One at a time" : mgr.maxParallel + " at once") + (o.rateLimit.isEmpty() ? "" : ", limited to " + o.rateLimit) + (o.proxy.isEmpty() ? "" : ", proxy on"), f -> {
            f.number("Downloads at the same time", null, 1, 8, () -> mgr.maxParallel, mgr::setMaxParallel);
            f.toggle("Start as soon as I add a link", null, () -> mgr.autostart, v -> mgr.autostart = v);
            f.number("Connections per download", "More can be faster", 1, 32, () -> o.fragThreads, v -> o.fragThreads = v);
            f.number("Retries", null, 0, 100, () -> o.retries, v -> o.retries = v);
            f.text("Speed limit", "For each download. Use K or M, for example 500K or 2M.", "2M", "None", Sheet.CODE, () -> o.rateLimit, v -> o.rateLimit = v);
            f.number("Pause between playlist items", "In seconds", 0, 600, () -> o.sleep, v -> o.sleep = v);
            f.text("Proxy", "Routes downloads through another address, for example to reach videos blocked in your country.", "socks5://host:port", "None", URL_TYPE, () -> o.proxy, v -> o.proxy = v);
            f.text("Browser identity", "The User-Agent sent to websites.", "Mozilla/5.0 …", "Default", Sheet.CODE, () -> o.userAgent, v -> o.userAgent = v);
            cookiesRow = new ValueRow(this, 0, "Cookies file", o.cookiesPath.isEmpty() ? "None" : "Loaded", () -> {
                Sheet s = new Sheet(this).title("Cookies file").message("Used for sites without a saved login.");
                s.item(R.drawable.ic_file_text, "Choose a cookies.txt file", null, () -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQ_COOKIES));
                if (!o.cookiesPath.isEmpty()) s.item(R.drawable.ic_trash_2, "Stop using it", null, Ui.RED, false, () -> {
                    o.cookiesPath = "";
                    cookiesRow.set("None");
                });
                s.show();
            });
            f.add(cookiesRow);
            f.toggle("Ignore certificate errors", "Less secure. Only for sites you trust.", () -> o.noCheckCert, v -> o.noCheckCert = v);
        });
        int[] ai = {getSharedPreferences("look", MODE_PRIVATE).getInt("accent", 0)};
        group("look", R.drawable.ic_palette, "Accent colour", () -> Ui.ACCENT_NAMES[ai[0]], f -> f.add(swatches(ai[0])));
        group("advanced", R.drawable.ic_terminal, "Advanced", () -> o.extraArgs.isEmpty() ? "Command line" : o.extraArgs, f -> {
            f.text("Extra yt-dlp arguments", "Added to every download.", "--match-filter \"duration>60\"", "None", Sheet.CODE, () -> o.extraArgs, v -> o.extraArgs = v);
            f.action(R.drawable.ic_terminal, "Show the yt-dlp command", null, () -> Sheet.log(this, "Command for these options", ArgsBuilder.preview(o, new File("/…/work"), "URL")));
            f.action(R.drawable.ic_undo_2, "Reset all options", "Logins and downloads are kept", () -> Sheet.confirm(this, "Reset all options?", "Every option goes back to how it was when you installed the app.", "Reset", () -> {
                mgr.opts = new Opts();
                mgr.saveOpts();
                recreate();
            }));
        });
        group("about", R.drawable.ic_info, "Updates and about", () -> mgr.engineReady ? "yt-dlp " + mgr.ytdlpVersion.replace("yt-dlp ", "") : "Starting", f -> {
            TextView[][] t = new TextView[1][];
            boolean[] busy = {false};
            t[0] = f.action(R.drawable.ic_refresh_cw, "Update yt-dlp", "Try this first when downloads start failing", () -> {
                if (busy[0]) return;
                busy[0] = true;
                t[0][1].setText("Updating");
                mgr.updateYtdlp(msg -> {
                    busy[0] = false;
                    t[0][1].setText(msg);
                    if (openGroup != null) openGroup.sync();
                });
            });
            f.action(R.drawable.ic_file_text, "Licences", null, this::licences);
            String v = "";
            try {
                v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            } catch (Exception ignored) {
            }
            f.note("yt-dlp Studio " + v + ". Downloads and conversions run on this phone with yt-dlp and FFmpeg.");
        });
        if (openGroup != null) scroll.post(() -> scroll.scrollTo(0, Math.max(0, openGroup.top() - dp(8))));
        return scroll;
    }

    static final String[] RATE_L = {"Original", "48 kHz", "44.1 kHz", "32 kHz", "22.05 kHz"}, RATE_V = {"Original", "48000", "44100", "32000", "22050"};
    static final String[] SPEED_L = {"Fastest, larger file", "Superfast", "Very fast", "Faster", "Fast", "Medium", "Slow", "Slower", "Slowest, smaller file"},
            SPEED_V = {"ultrafast", "superfast", "veryfast", "faster", "fast", "medium", "slow", "slower", "veryslow"};

    private View swatches(int sel) {
        LinearLayout r = Ui.row(this);
        r.setPadding(dp(8), dp(12), dp(8), dp(14));
        for (int i = 0; i < Ui.ACCENTS.length; i++) {
            int n = i;
            LinearLayout cell = Ui.column(this);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            FrameLayout dot = new FrameLayout(this);
            dot.setBackground(Ui.round(this, Ui.ACCENTS[i], 22));
            if (i == sel) dot.addView(Ui.icon(this, R.drawable.ic_check, Ui.ON_ACCENT, 22), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
            cell.addView(dot, Ui.lp(dp(44), dp(44)));
            TextView t = Ui.text(this, Ui.ACCENT_NAMES[i], 13, i == sel ? Ui.FG : Ui.MUTED, i == sel);
            t.setPadding(0, dp(7), 0, 0);
            cell.addView(t, Ui.lp(Ui.WRAP, Ui.WRAP));
            cell.setSelected(i == sel);
            Ui.press(cell);
            cell.setOnClickListener(v -> {
                if (n == sel) return;
                Ui.tick(v);
                Ui.setAccent(this, n);
                recreate();
            });
            r.addView(cell, Ui.lp(0, Ui.WRAP, 1));
        }
        return r;
    }

    private void licences() {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(getAssets().open("licenses.txt")))) {
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
        } catch (IOException e) {
            sb.append("Couldn't open the licence file");
        }
        Sheet s = new Sheet(this).title("Licences");
        TextView t = Ui.text(this, sb.toString().trim(), 13, Ui.MUTED, false);
        t.setLineSpacing(0, 1.35f);
        s.add(t).show();
    }

    // ───────────────────────────────────────────── website logins
    private View loginRow(Site s) {
        LinearLayout r = Ui.row(this);
        r.setPadding(dp(16), dp(8), dp(10), dp(8));
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, s.name, 15, Ui.FG, true));
        String when = java.text.DateFormat.getDateInstance().format(new java.util.Date(Accounts.file(this, s).lastModified()));
        TextView t = Ui.text(this, "Signed in on " + when, 13, Ui.MUTED, false);
        t.setPadding(0, dp(3), 0, 0);
        col.addView(t);
        r.addView(col, Ui.lp(0, Ui.WRAP, 1));
        Btn out = new Btn(this, "Sign out", 0, Btn.TONAL).small();
        out.setOnClickListener(v -> {
            Accounts.signOut(this, s);
            refreshLogins.run();
            say("Signed out of " + s.name);
        });
        r.addView(out);
        return r;
    }

    private void pickSite() {
        Sheet s = new Sheet(this).title("Sign in to");
        for (Site k : Site.KNOWN) s.item(0, k.name, null, () -> startActivityForResult(LoginActivity.intent(this, k, false), REQ_LOGIN));
        s.divider();
        s.item(R.drawable.ic_globe, "Another website", null, () -> Sheet.input(this, "Website address", null, "example.com", "", URL_TYPE, "Open sign-in page", v -> {
            String u = v.contains("://") ? v : "https://" + v;
            Site w = Site.of(u);
            if (w == null || !w.key.contains(".")) say("That doesn't look like a website address");
            else startActivityForResult(LoginActivity.intent(this, w, false), REQ_LOGIN);
        }));
        s.show();
    }

    // ───────────────────────────────────────────── folder & files
    private void folderSheet() {
        Sheet s = new Sheet(this).title("Save to").message(Storage.label(mgr.destUri));
        s.item(R.drawable.ic_folder_open, "Choose another folder", "On this phone or an SD card", () -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), REQ_TREE));
        if (!mgr.destUri.isEmpty()) s.item(R.drawable.ic_undo_2, "Use the default folder", "Download/" + Storage.DEFAULT_SUBDIR, () -> setDest(""));
        s.show();
    }

    private void setDest(String uri) {
        mgr.setDest(uri);
        if (destRow != null) destRow.set(Storage.label(uri));
        optionsChanged();
        if (openGroup != null) openGroup.sync();
    }

    private void pick(Intent i, int req) {
        try {
            startActivityForResult(i, req);
        } catch (android.content.ActivityNotFoundException e) {
            say("This phone has no file picker");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_LOGIN) {
            refreshLogins.run();
            String key = res == RESULT_OK && data != null ? data.getStringExtra(LoginActivity.EXTRA_SITE) : null;
            if (key != null) {
                int n = mgr.retryAfterLogin(Site.byKey(key));
                say("Signed in to " + Site.byKey(key).name + (n > 0 ? ". Retrying " + n + (n == 1 ? " download." : " downloads.") : ""));
            }
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_TREE) {
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (SecurityException ignored) {
            }
            setDest(uri.toString());
        } else if (req == REQ_COOKIES) {
            try {
                File f = Storage.importFile(this, uri, "cookies.txt");
                o.cookiesPath = f.getAbsolutePath();
                if (cookiesRow != null) cookiesRow.set("Loaded");
                say("Cookies loaded");
            } catch (Exception e) {
                say("Couldn't read that file: " + e.getMessage());
            }
        }
    }
}
