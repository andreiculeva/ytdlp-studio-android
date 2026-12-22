package com.ytdlpstudio;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity implements DownloadManager.Listener {
    private static final int REQ_TREE = 11, REQ_LOGIN = 12;

    private DownloadManager mgr;
    private EditText urlBox;
    private TextView subtitle, destLabel, countLabel, parallelLabel, summaryLabel, emptyView;
    private Button chipVideo, chipAudio, chipVideoOnly;
    private Spinner quick;
    private boolean quickBinding, resumed;
    private AlertDialog problemDlg;
    private String inspectAfterLogin;
    private final JobAdapter adapter = new JobAdapter();

    static final String[] QUALITY_LABELS = {"Best", "2160p (4K)", "1440p", "1080p", "720p", "480p", "360p", "240p", "144p"};
    static final String[] QUALITY_VALUES = {"Best", "2160p", "1440p", "1080p", "720p", "480p", "360p", "240p", "144p"};
    static final String[] AUDIO_LABELS = {"MP3", "M4A (AAC)", "Opus", "FLAC (lossless)", "WAV", "Vorbis (OGG)", "ALAC", "AAC", "Original (no conversion)"};
    static final String[] AUDIO_VALUES = {"mp3", "m4a", "opus", "flac", "wav", "vorbis", "alac", "aac", "best"};

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        mgr = DownloadManager.get(this);
        setContentView(buildUi());
        askPermissions();
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        mgr.addListener(this);
        syncControls();
        onChanged();
    }

    @Override
    protected void onPause() {
        resumed = false;
        mgr.removeListener(this);
        mgr.saveNow();
        super.onPause();
    }

    // ───────────────────────────────────────────── layout
    private View buildUi() {
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);

        // header
        LinearLayout header = Ui.row(this);
        header.setBackgroundColor(Ui.PANEL);
        header.setPadding(dp(18), dp(14), dp(10), dp(14));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher);
        header.addView(logo, Ui.lp(dp(42), dp(42)));
        LinearLayout titles = Ui.column(this);
        titles.setPadding(dp(12), 0, 0, 0);
        titles.addView(Ui.text(this, "yt-dlp Studio", 20, Ui.FG, true));
        subtitle = Ui.text(this, "Starting engine…", 12.5f, Ui.MUTED, false);
        titles.addView(subtitle);
        header.addView(titles, Ui.lp(0, Ui.WRAP, 1));
        Button settings = Ui.button(this, "⚙  Options", false);
        settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        Button editor = Ui.button(this, "✂  Edit", false);
        editor.setOnClickListener(v -> startActivity(new Intent(this, EditorActivity.class)));
        header.addView(editor, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 0, 6, 0));
        header.addView(settings);
        root.addView(header, Ui.lp(Ui.MATCH, Ui.WRAP));

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(android.R.color.transparent);
        list.setClipToPadding(false);
        list.setPadding(dp(14), 0, dp(14), dp(24));
        list.addHeaderView(buildTop(), null, false);
        emptyView = Ui.text(this, "Your queue is empty.\nPaste a link above, or share one to yt-dlp Studio from YouTube, your browser, SoundCloud…", 14, Ui.DIM, false);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(20), dp(36), dp(20), dp(36));
        list.addFooterView(emptyView, null, false);
        list.setAdapter(adapter);
        root.addView(list, Ui.lp(Ui.MATCH, 0, 1));
        return root;
    }

    private View buildTop() {
        LinearLayout top = Ui.column(this);
        top.setPadding(0, dp(14), 0, 0);

        // link card
        LinearLayout card = Ui.card(this);
        urlBox = Ui.edit(this, "Paste links here (one per line)…  or  ytsearch5:lofi mix", true);
        card.addView(urlBox, Ui.lp(Ui.MATCH, Ui.WRAP));
        LinearLayout btns = Ui.row(this);
        Button paste = Ui.button(this, "Paste", false);
        paste.setOnClickListener(v -> paste());
        Button inspect = Ui.button(this, "Formats…", false);
        inspect.setOnClickListener(v -> inspect());
        Button add = Ui.button(this, "＋  Add to queue", true);
        add.setOnClickListener(v -> addFromBox());
        btns.addView(paste, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 0, 8, 0));
        btns.addView(inspect, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 0, 8, 0));
        btns.addView(add, Ui.lp(0, Ui.WRAP, 1));
        card.addView(btns, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 10, 0, 0));

        // quick mode chips
        LinearLayout chips = Ui.row(this);
        chipVideo = Ui.chip(this, "▣ Video", true);
        chipAudio = Ui.chip(this, "♫ Audio", false);
        chipVideoOnly = Ui.chip(this, "▢ Mute", false);
        chipVideo.setOnClickListener(v -> setMode("video"));
        chipAudio.setOnClickListener(v -> setMode("audio"));
        chipVideoOnly.setOnClickListener(v -> setMode("videoonly"));
        chips.addView(chipVideo, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 0, 6, 0));
        chips.addView(chipAudio, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 0, 6, 0));
        chips.addView(chipVideoOnly, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), this, 0, 0, 6, 0));
        quick = Ui.spinner(this, QUALITY_LABELS);
        chips.addView(quick, Ui.lp(0, dp(40), 1));
        card.addView(chips, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 12, 0, 0));
        quick.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (quickBinding) return;
                Opts o = mgr.opts;
                if (o.mode.equals("audio")) o.audioFormat = AUDIO_VALUES[pos];
                else o.quality = QUALITY_VALUES[pos];
                mgr.saveOpts();
                updateSummary();
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });
        summaryLabel = Ui.text(this, "", 12.5f, Ui.MUTED, false);
        summaryLabel.setPadding(dp(2), dp(8), 0, 0);
        summaryLabel.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        card.addView(summaryLabel);
        top.addView(card, Ui.lp(Ui.MATCH, Ui.WRAP));

        // save-to card
        LinearLayout dest = Ui.card(this);
        LinearLayout drow = Ui.row(this);
        LinearLayout dcol = Ui.column(this);
        dcol.addView(Ui.sectionTitle(this, "Save to"));
        destLabel = Ui.text(this, "", 14.5f, Ui.FG, false);
        destLabel.setPadding(0, 0, 0, 0);
        dcol.addView(destLabel);
        drow.addView(dcol, Ui.lp(0, Ui.WRAP, 1));
        Button change = Ui.button(this, "Change folder", true);
        change.setOnClickListener(v -> pickFolder());
        change.setOnLongClickListener(v -> {
            mgr.setDest("");
            syncControls();
            toast("Saving to Download/" + Storage.DEFAULT_SUBDIR);
            return true;
        });
        drow.addView(change);
        dest.addView(drow);
        top.addView(dest, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 10, 0, 0));

        // queue header
        LinearLayout qh = Ui.row(this);
        qh.setPadding(dp(2), dp(18), 0, dp(8));
        LinearLayout qt = Ui.column(this);
        qt.addView(Ui.text(this, "Queue", 18, Ui.FG, true));
        countLabel = Ui.text(this, "", 12.5f, Ui.MUTED, false);
        qt.addView(countLabel);
        qh.addView(qt, Ui.lp(0, Ui.WRAP, 1));
        Button minus = Ui.button(this, "−", false);
        Button plus = Ui.button(this, "+", false);
        parallelLabel = Ui.text(this, "", 13, Ui.FG, true);
        parallelLabel.setGravity(Gravity.CENTER);
        minus.setOnClickListener(v -> {
            mgr.setMaxParallel(mgr.maxParallel - 1);
            syncControls();
        });
        plus.setOnClickListener(v -> {
            mgr.setMaxParallel(mgr.maxParallel + 1);
            syncControls();
        });
        qh.addView(minus, Ui.lp(dp(44), Ui.WRAP));
        qh.addView(parallelLabel, Ui.lp(dp(76), Ui.WRAP));
        qh.addView(plus, Ui.lp(dp(44), Ui.WRAP));
        top.addView(qh, Ui.lp(Ui.MATCH, Ui.WRAP));

        LinearLayout qa = Ui.row(this);
        Button start = Ui.button(this, "▶  Start", true);
        start.setOnClickListener(v -> mgr.startAll());
        Button pause = Ui.button(this, "⏸  Pause all", false);
        pause.setOnClickListener(v -> mgr.pauseAll());
        Button clear = Ui.button(this, "Clear finished", false);
        clear.setOnClickListener(v -> mgr.clearFinished());
        qa.addView(start, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 6, 0));
        qa.addView(pause, Ui.margins(Ui.lp(0, Ui.WRAP, 1), this, 0, 0, 6, 0));
        qa.addView(clear, Ui.lp(0, Ui.WRAP, 1));
        top.addView(qa, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), this, 0, 0, 0, 10));
        return top;
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ───────────────────────────────────────────── state → UI
    private void setMode(String mode) {
        mgr.opts.mode = mode;
        mgr.saveOpts();
        syncControls();
    }

    private void syncControls() {
        Opts o = mgr.opts;
        Ui.styleChip(this, chipVideo, o.mode.equals("video"));
        Ui.styleChip(this, chipAudio, o.mode.equals("audio"));
        Ui.styleChip(this, chipVideoOnly, o.mode.equals("videoonly"));
        quickBinding = true;
        if (o.mode.equals("audio")) {
            quick.setAdapter(Ui.spinnerAdapter(this, AUDIO_LABELS));
            quick.setSelection(Math.max(0, indexOf(AUDIO_VALUES, o.audioFormat)), false);
        } else {
            quick.setAdapter(Ui.spinnerAdapter(this, QUALITY_LABELS));
            quick.setSelection(Math.max(0, indexOf(QUALITY_VALUES, o.quality)), false);
        }
        quick.setEnabled(!o.mode.equals("custom"));
        quick.post(() -> quickBinding = false);
        destLabel.setText(Storage.label(mgr.destUri));
        parallelLabel.setText(mgr.maxParallel + " at once");
        updateSummary();
    }

    private void updateSummary() {
        summaryLabel.setText(mgr.opts.summary() + "   ·   more options ›");
    }

    static int indexOf(String[] a, String v) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(v)) return i;
        return -1;
    }

    @Override
    public void onChanged() {
        List<Job> list = mgr.snapshot();
        adapter.set(list);
        int active = 0, queued = 0, done = 0, failed = 0;
        double speed = 0;
        for (Job j : list) {
            if (j.isActive()) {
                active++;
                speed += j.speed;
            } else if (j.status == Job.St.QUEUED) queued++;
            else if (j.isDone()) done++;
            else if (j.status == Job.St.ERROR) failed++;
        }
        List<String> parts = new ArrayList<>();
        if (active > 0) parts.add(active + " active");
        if (queued > 0) parts.add(queued + " queued");
        if (done > 0) parts.add(done + " done");
        if (failed > 0) parts.add(failed + " failed");
        if (speed > 0) parts.add("↓ " + Fmt.size(speed) + "/s");
        countLabel.setText(parts.isEmpty() ? "Nothing yet" : TextUtils.join("  ·  ", parts));
        emptyView.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
        if (!mgr.engineError.isEmpty()) {
            subtitle.setText(mgr.engineError);
            subtitle.setTextColor(Ui.RED);
        } else if (mgr.engineReady) {
            subtitle.setText("yt-dlp " + mgr.ytdlpVersion + "  ·  FFmpeg ready");
            subtitle.setTextColor(Ui.GREEN);
        } else {
            subtitle.setText("Preparing engine (first launch takes a moment)…");
            subtitle.setTextColor(Ui.MUTED);
        }
        promptLogin(list);
    }

    // ───────────────────────────────────────────── problems & sign-in
    private Problem problemOf(Job j) {
        return Problem.of(j.error, j.url, Accounts.signedIn(this, j.url));
    }

    /** Pops up once per site as soon as a download fails because it needs a login or password. */
    private void promptLogin(List<Job> list) {
        if (!resumed || isFinishing() || (problemDlg != null && problemDlg.isShowing())) return;
        for (Job j : list) {
            if (j.status != Job.St.ERROR || j.prompted) continue;
            j.prompted = true;
            Problem p = problemOf(j);
            if (p.kind != Problem.Kind.LOGIN && p.kind != Problem.Kind.PASSWORD) continue;
            Site s = Site.of(j.url);
            if (p.kind == Problem.Kind.LOGIN && s != null) for (Job k : list) {
                Site ks = Site.of(k.url);
                if (k.status == Job.St.ERROR && ks != null && ks.key.equals(s.key) && problemOf(k).kind == Problem.Kind.LOGIN) k.prompted = true;
            }
            showProblem(j);
            return;
        }
    }

    private void showProblem(Job j) {
        j.prompted = true;
        String log = j.logText();
        String tail = log.length() > 3000 ? "…" + log.substring(log.length() - 3000) : log;
        problemDlg = ProblemDialog.show(this, problemOf(j), j.url, j.realTitle ? j.title : j.url,
                j.error + "\n\n" + tail, new Fixes(j.url) {
                    @Override
                    public void retry() {
                        mgr.retry(j);
                    }

                    @Override
                    public void retryWithPassword(String password) {
                        j.videoPassword = password;
                        mgr.retry(j);
                    }

                    @Override
                    public void bestFormat() {
                        j.opts.formatOverride = "";
                        if (j.opts.mode.equals("custom")) j.opts.mode = "video";
                        mgr.retry(j);
                    }
                });
    }

    private void login(Site s, boolean importFile) {
        startActivityForResult(LoginActivity.intent(this, s, importFile), REQ_LOGIN);
    }

    /** Dialog buttons that work the same for a queued download and for the format picker. */
    private abstract class Fixes implements ProblemDialog.Actions {
        private final String url;

        Fixes(String url) {
            this.url = url;
        }

        @Override
        public void signIn(Site s, boolean importFile) {
            login(s, importFile);
        }

        @Override
        public void updateAndRetry() {
            toast("Updating yt-dlp…");
            mgr.updateYtdlp(msg -> {
                toast(msg);
                if (!isFinishing()) retry();
            });
        }

        @Override
        public void openLink() {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception e) {
                toast("No browser found");
            }
        }

        @Override
        public void options() {
            startActivity(new Intent(MainActivity.this, SettingsActivity.class));
        }

        @Override
        public void pickFolder() {
            MainActivity.this.pickFolder();
        }
    }

    void inspectFailed(String url, String err) {
        problemDlg = ProblemDialog.show(this, Problem.of(err, url, Accounts.signedIn(this, url)), url, null, err, new Fixes(url) {
            @Override
            public void signIn(Site s, boolean importFile) {
                inspectAfterLogin = url;
                super.signIn(s, importFile);
            }

            @Override
            public void retry() {
                Inspect.show(MainActivity.this, url);
            }

            @Override
            public void retryWithPassword(String password) {
                List<String> one = Collections.singletonList(url);
                if (mgr.add(one, mgr.opts, null, password) > 0) toast("Added to the queue");
            }

            @Override
            public void bestFormat() {
                add(Collections.singletonList(url), mgr.opts, null);
            }
        });
    }

    // ───────────────────────────────────────────── adding
    private void paste() {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        ClipData cd = cm == null ? null : cm.getPrimaryClip();
        if (cd == null || cd.getItemCount() == 0) {
            toast("Clipboard is empty");
            return;
        }
        CharSequence t = cd.getItemAt(0).coerceToText(this);
        List<String> urls = Fmt.urls(t == null ? "" : t.toString());
        if (urls.isEmpty()) {
            toast("No link in the clipboard");
            return;
        }
        String cur = urlBox.getText().toString().trim();
        urlBox.setText(cur.isEmpty() ? TextUtils.join("\n", urls) : cur + "\n" + TextUtils.join("\n", urls));
        urlBox.setSelection(urlBox.getText().length());
    }

    private void addFromBox() {
        List<String> urls = Fmt.urls(urlBox.getText().toString());
        if (urls.isEmpty()) {
            toast("Paste a link first");
            return;
        }
        add(urls, mgr.opts, null);
        urlBox.setText("");
    }

    private void add(List<String> urls, Opts o, String title) {
        int n = mgr.add(urls, o, title);
        if (n == 0) toast("Already in the queue");
        else toast("Added " + n + (n == 1 ? " item" : " items") + " · " + o.summary());
        if (!mgr.autostart) toast("Press ▶ Start to begin");
    }

    private void handleIntent(Intent in) {
        if (in == null || !Intent.ACTION_SEND.equals(in.getAction())) return;
        String text = in.getStringExtra(Intent.EXTRA_TEXT);
        String subject = in.getStringExtra(Intent.EXTRA_SUBJECT);
        List<String> urls = Fmt.urls(text);
        setIntent(new Intent(this, MainActivity.class));
        if (urls.isEmpty()) {
            toast("No link found in what was shared");
            return;
        }
        Opts video = mgr.opts.copy();
        if (video.mode.equals("audio") || video.mode.equals("custom")) video.mode = "video";
        Opts audio = mgr.opts.copy();
        audio.mode = "audio";
        String[] items = {
                "▣   Video  ·  " + video.summary(),
                "♫   Audio  ·  " + audio.summary(),
                "⚙   Choose exact format…",
                "Just paste into the box"};
        new AlertDialog.Builder(this)
                .setTitle(urls.size() == 1 ? (subject != null && !subject.isEmpty() ? subject : urls.get(0)) : urls.size() + " links")
                .setItems(items, (d, w) -> {
                    String title = urls.size() == 1 ? subject : null;
                    if (w == 0) add(urls, video, title);
                    else if (w == 1) add(urls, audio, title);
                    else if (w == 2) Inspect.show(this, urls.get(0));
                    else urlBox.setText(TextUtils.join("\n", urls));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void inspect() {
        List<String> urls = Fmt.urls(urlBox.getText().toString());
        if (urls.isEmpty()) {
            toast("Paste a link first");
            return;
        }
        Inspect.show(this, urls.get(0));
    }

    void addFromInspect(List<String> urls, Opts o, String title) {
        add(urls, o, title);
        urlBox.setText("");
    }

    // ───────────────────────────────────────────── folder + permissions
    private void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_TREE);
        } catch (ActivityNotFoundException e) {
            toast("No folder picker available on this device");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_LOGIN) {
            String again = inspectAfterLogin;
            inspectAfterLogin = null;
            String key = res == RESULT_OK && data != null ? data.getStringExtra(LoginActivity.EXTRA_SITE) : null;
            if (key == null) return;
            Site s = Site.byKey(key);
            int n = mgr.retryAfterLogin(s);
            toast("Signed in to " + s.name + (n > 0 ? " · retrying " + n + (n == 1 ? " download" : " downloads") : ""));
            if (again != null) Inspect.show(this, again);
            return;
        }
        if (req == REQ_TREE && res == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (SecurityException ignored) {
            }
            mgr.setDest(uri.toString());
            syncControls();
            toast("Downloads will be saved to " + Storage.label(uri.toString()));
        }
    }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT < 29 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
    }

    // ───────────────────────────────────────────── job actions
    private void openOutput(Job j) {
        List<String[]> outs;
        synchronized (j.outputs) {
            outs = new ArrayList<>(j.outputs);
        }
        if (outs.isEmpty()) {
            toast("No saved file for this item");
            return;
        }
        if (outs.size() == 1) {
            view(outs.get(0));
            return;
        }
        String[] names = new String[outs.size()];
        for (int i = 0; i < names.length; i++) names[i] = outs.get(i)[0];
        new AlertDialog.Builder(this).setTitle("Open").setItems(names, (d, w) -> view(outs.get(w))).show();
    }

    private void editOutputs(Job j) {
        ArrayList<String> uris = new ArrayList<>();
        synchronized (j.outputs) {
            for (String[] o : j.outputs) uris.add(o[1]);
        }
        if (uris.isEmpty()) {
            toast("No saved file for this item");
            return;
        }
        startActivity(new Intent(this, EditorActivity.class).putStringArrayListExtra(EditorActivity.EXTRA_URIS, uris));
    }

    private void view(String[] out) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(Uri.parse(out[1]), out.length > 2 ? out[2] : "*/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, out[0]));
        } catch (Exception e) {
            toast("No app can open this file");
        }
    }

    private void shareOutput(Job j) {
        ArrayList<Uri> uris = new ArrayList<>();
        String mime = "*/*";
        synchronized (j.outputs) {
            for (String[] o : j.outputs) {
                uris.add(Uri.parse(o[1]));
                if (j.outputs.size() == 1 && o.length > 2) mime = o[2];
            }
        }
        if (uris.isEmpty()) {
            toast("Nothing to share yet");
            return;
        }
        Intent i;
        if (uris.size() == 1) {
            i = new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        i.setType(mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Share"));
    }

    private void showLog(Job j) {
        ScrollView sv = new ScrollView(this);
        TextView t = Ui.text(this, j.logText() + (j.error.isEmpty() ? "" : "\nERROR: " + j.error), 11.5f, Ui.FG, false);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setPadding(dp(16), dp(10), dp(16), dp(10));
        sv.addView(t);
        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
        new AlertDialog.Builder(this)
                .setTitle(j.title)
                .setView(sv)
                .setPositiveButton("Close", null)
                .setNeutralButton("Copy", (d, w) -> copy("log", t.getText().toString()))
                .show();
    }

    private void copy(String label, String s) {
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, s));
        toast("Copied");
    }

    private void more(View anchor, Job j) {
        PopupMenu pm = new PopupMenu(this, anchor);
        android.view.Menu m = pm.getMenu();
        if (j.isDone()) {
            m.add(0, 1, 0, "Open");
            m.add(0, 2, 0, "Share");
            m.add(0, 12, 0, "Crop / trim / convert…");
        }
        if (j.isActive()) {
            m.add(0, 3, 0, "Pause");
            m.add(0, 6, 0, "Cancel");
        }
        if (j.status == Job.St.PAUSED || j.status == Job.St.CANCELLED) m.add(0, 4, 0, "Resume");
        if (!j.isActive()) m.add(0, 5, 0, "Retry / download again");
        if (j.status == Job.St.QUEUED || j.status == Job.St.PAUSED) m.add(0, 6, 0, "Cancel");
        if (!j.isActive()) m.add(0, 10, 0, "Apply current options");
        if (j.status == Job.St.ERROR || (j.status == Job.St.PARTIAL && !j.error.isEmpty())) m.add(0, 13, 0, "What went wrong?");
        Site site = Site.of(j.url);
        if (site != null && !j.isActive() && !j.isDone()) m.add(0, 14, 0, "Sign in to " + site.name + "…");
        m.add(0, 7, 0, "Show log");
        m.add(0, 8, 0, "Copy link");
        m.add(0, 9, 0, "Move to top");
        m.add(0, 11, 0, "Remove from list");
        pm.setOnMenuItemClickListener(it -> {
            switch (it.getItemId()) {
                case 1: openOutput(j); break;
                case 2: shareOutput(j); break;
                case 3: mgr.pause(j); break;
                case 4: mgr.resume(j); break;
                case 5: mgr.retry(j); break;
                case 6: mgr.cancel(j); break;
                case 7: showLog(j); break;
                case 8: copy("link", j.url); break;
                case 9: mgr.moveToTop(j); break;
                case 10: j.opts = mgr.opts.copy(); mgr.save(); onChanged(); toast("Options applied — press Retry/Resume"); break;
                case 11: mgr.remove(j); break;
                case 12: editOutputs(j); break;
                case 13: showProblem(j); break;
                case 14: login(site, false); break;
                default: break;
            }
            return true;
        });
        pm.show();
    }

    // ───────────────────────────────────────────── list adapter
    private final class JobAdapter extends BaseAdapter {
        private List<Job> items = Collections.emptyList();

        void set(List<Job> l) {
            items = l;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int i) {
            return items.get(i);
        }

        @Override
        public long getItemId(int i) {
            return items.get(i).id.hashCode();
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(int pos, View v, ViewGroup parent) {
            Holder h;
            if (v == null) {
                h = new Holder();
                v = h.build();
            } else {
                h = (Holder) v.getTag();
            }
            h.bind(items.get(pos));
            return v;
        }
    }

    private final class Holder {
        TextView title, status, preset, details;
        ProgressBar bar;
        Button primary, secondary, more;
        Job job;

        View build() {
            LinearLayout outer = Ui.column(MainActivity.this);
            outer.setPadding(0, 0, 0, dp(10));
            LinearLayout c = Ui.card(MainActivity.this);
            title = Ui.text(MainActivity.this, "", 15, Ui.FG, true);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            c.addView(title);
            LinearLayout r = Ui.row(MainActivity.this);
            status = Ui.text(MainActivity.this, "", 13, Ui.MUTED, true);
            preset = Ui.text(MainActivity.this, "", 12, Ui.DIM, false);
            preset.setGravity(Gravity.END);
            preset.setSingleLine(true);
            preset.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(status, Ui.lp(0, Ui.WRAP, 1));
            r.addView(preset, Ui.lp(0, Ui.WRAP, 1));
            c.addView(r, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), MainActivity.this, 0, 6, 0, 0));
            bar = Ui.progress(MainActivity.this);
            c.addView(bar, Ui.margins(Ui.lp(Ui.MATCH, dp(8)), MainActivity.this, 0, 8, 0, 0));
            details = Ui.text(MainActivity.this, "", 12.5f, Ui.MUTED, false);
            c.addView(details, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), MainActivity.this, 0, 6, 0, 0));
            LinearLayout acts = Ui.row(MainActivity.this);
            primary = Ui.button(MainActivity.this, "", false);
            secondary = Ui.button(MainActivity.this, "", false);
            more = Ui.button(MainActivity.this, "⋯", false);
            acts.addView(primary, Ui.margins(Ui.lp(0, Ui.WRAP, 1), MainActivity.this, 0, 0, 6, 0));
            acts.addView(secondary, Ui.margins(Ui.lp(0, Ui.WRAP, 1), MainActivity.this, 0, 0, 6, 0));
            acts.addView(more, Ui.lp(dp(52), Ui.WRAP));
            c.addView(acts, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), MainActivity.this, 0, 10, 0, 0));
            more.setOnClickListener(x -> more(x, job));
            c.setOnClickListener(x -> more(more, job));
            outer.addView(c);
            outer.setTag(this);
            return outer;
        }

        void bind(Job j) {
            job = j;
            title.setText(j.title);
            preset.setText(j.opts.summary());
            String st;
            int color;
            boolean indeterminate = false;
            switch (j.status) {
                case STARTING: st = "…  " + (j.stage.isEmpty() ? "Starting" : j.stage); color = Ui.BLUE; indeterminate = true; break;
                case DOWNLOADING: st = "↓  Downloading" + (j.plPos.isEmpty() ? "" : "  " + j.plPos); color = Ui.BLUE; break;
                case PROCESSING: st = "⚙  " + (j.stage.isEmpty() ? "Processing" : j.stage); color = Ui.ACCENT_HI; indeterminate = true; break;
                case SAVING: st = "⇣  Saving"; color = Ui.ACCENT_HI; indeterminate = true; break;
                case DONE: st = "✓  Done"; color = Ui.GREEN; break;
                case PARTIAL: st = "!  Done with some errors"; color = Ui.AMBER; break;
                case ERROR: st = "✕  Failed"; color = Ui.RED; break;
                case PAUSED: st = "⏸  Paused"; color = Ui.AMBER; break;
                case CANCELLED: st = "⊘  Cancelled"; color = Ui.DIM; break;
                default: st = "◷  Queued"; color = Ui.MUTED; break;
            }
            if (j.cancelReason != null && j.isActive()) {
                st = "…  Stopping";
                color = Ui.AMBER;
            }
            status.setText(st);
            status.setTextColor(color);

            bar.setIndeterminate(indeterminate);
            bar.setProgress((int) (j.progress * 10));
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(
                    j.isDone() ? Ui.GREEN : j.status == Job.St.ERROR ? Ui.RED : j.status == Job.St.PAUSED ? Ui.AMBER : Ui.ACCENT));
            bar.setVisibility(j.status == Job.St.QUEUED || j.status == Job.St.CANCELLED ? View.GONE : View.VISIBLE);

            List<String> d = new ArrayList<>();
            Problem pr = j.status == Job.St.ERROR ? problemOf(j) : null;
            if (pr != null) {
                d.add(pr.title);
            } else {
                if (j.status == Job.St.DOWNLOADING || j.status == Job.St.PAUSED)
                    d.add(String.format(Locale.US, "%.1f%%", j.progress));
                if (!j.size.isEmpty()) d.add(j.size);
                if (!j.speedTxt.isEmpty()) d.add(j.speedTxt);
                if (!j.eta.isEmpty()) d.add("ETA " + j.eta);
                if (j.isDone()) {
                    synchronized (j.outputs) {
                        if (!j.outputs.isEmpty())
                            d.add(j.outputs.size() == 1 ? j.outputs.get(0)[0] : j.outputs.size() + " files");
                    }
                    if (!j.stage.isEmpty()) d.add(j.stage);
                }
            }
            details.setText(d.isEmpty() ? j.url : TextUtils.join("  ·  ", d));
            details.setTextColor(j.status == Job.St.ERROR ? Ui.RED : Ui.MUTED);
            details.setMaxLines(j.status == Job.St.ERROR ? 3 : 2);

            // contextual buttons
            if (j.isActive()) {
                setBtn(primary, "Pause", () -> mgr.pause(j));
                setBtn(secondary, "Cancel", () -> mgr.cancel(j));
            } else if (j.isDone()) {
                setBtn(primary, "Open", () -> openOutput(j));
                setBtn(secondary, "Share", () -> shareOutput(j));
            } else if (j.status == Job.St.PAUSED) {
                setBtn(primary, "Resume", () -> mgr.resume(j));
                setBtn(secondary, "Cancel", () -> mgr.cancel(j));
            } else if (pr != null) {
                Site s = Site.of(j.url);
                if (pr.kind == Problem.Kind.LOGIN && s != null) setBtn(primary, "Sign in", () -> login(s, false));
                else setBtn(primary, "Retry", () -> mgr.retry(j));
                setBtn(secondary, pr.kind == Problem.Kind.PASSWORD ? "Enter password" : "How to fix", () -> showProblem(j));
            } else if (j.status == Job.St.CANCELLED) {
                setBtn(primary, "Retry", () -> mgr.retry(j));
                setBtn(secondary, "Remove", () -> mgr.remove(j));
            } else {
                setBtn(primary, "Start now", () -> {
                    mgr.moveToTop(j);
                    mgr.startAll();
                });
                setBtn(secondary, "Remove", () -> mgr.remove(j));
            }
        }

        private void setBtn(Button b, String text, Runnable r) {
            b.setText(text);
            b.setOnClickListener(x -> r.run());
        }
    }

    /** Builds the formats / playlist picker dialogs. */
    static final class Inspect {
        static void show(MainActivity a, String url) {
            DownloadManager mgr = DownloadManager.get(a);
            if (!mgr.engineReady) {
                Toast.makeText(a, "Engine is still starting, try again in a moment", Toast.LENGTH_SHORT).show();
                return;
            }
            LinearLayout box = Ui.row(a);
            box.setPadding(Ui.dp(a, 22), Ui.dp(a, 18), Ui.dp(a, 22), Ui.dp(a, 18));
            ProgressBar pb = new ProgressBar(a);
            box.addView(pb, Ui.lp(Ui.dp(a, 32), Ui.dp(a, 32)));
            TextView t = Ui.text(a, "Fetching information…", 14, Ui.FG, false);
            t.setPadding(Ui.dp(a, 16), 0, 0, 0);
            box.addView(t);
            AlertDialog wait = new AlertDialog.Builder(a).setTitle(url).setView(box).setNegativeButton("Cancel", null).show();
            Opts o = mgr.opts.copy();
            mgr.inspect(url, o, json -> {
                if (!wait.isShowing()) return;
                wait.dismiss();
                if (json.has("entries")) playlist(a, url, json);
                else formats(a, url, json);
            }, err -> {
                if (!wait.isShowing()) return;
                wait.dismiss();
                a.inspectFailed(url, err);
            });
        }

        private static void formats(MainActivity a, String url, JSONObject info) {
            JSONArray fa = info.optJSONArray("formats");
            List<JSONObject> fs = new ArrayList<>();
            if (fa != null) for (int i = fa.length() - 1; i >= 0; i--) {
                JSONObject f = fa.optJSONObject(i);
                if (f != null && !"mhtml".equals(f.optString("ext"))) fs.add(f);
            }
            String title = info.optString("title", url);
            String page = info.optString("webpage_url", url);
            Opts base = DownloadManager.get(a).opts.copy();
            if (fs.isEmpty()) {
                a.addFromInspect(Collections.singletonList(page), base, title);
                return;
            }
            String[] labels = new String[fs.size()];
            for (int i = 0; i < fs.size(); i++) {
                JSONObject f = fs.get(i);
                String vc = f.optString("vcodec", "none"), ac = f.optString("acodec", "none");
                boolean hv = !vc.equals("none") && !vc.isEmpty(), ha = !ac.equals("none") && !ac.isEmpty();
                String kind = hv && ha ? "▣" : hv ? "▢" : "♫";
                String res = hv ? (f.has("height") && !f.isNull("height") ? f.optInt("height") + "p" : f.optString("resolution", "video")) : "audio";
                double size = f.optDouble("filesize", Double.NaN);
                if (Double.isNaN(size)) size = f.optDouble("filesize_approx", Double.NaN);
                double tbr = f.optDouble("tbr", Double.NaN);
                StringBuilder sb = new StringBuilder();
                sb.append(kind).append("  ").append(res);
                if (f.has("fps") && !f.isNull("fps") && hv) sb.append(f.optInt("fps")).append("");
                sb.append("  ·  ").append(f.optString("ext"));
                if (hv) sb.append("  ·  ").append(vc.split("\\.")[0]);
                if (ha) sb.append("  ·  ").append(ac.split("\\.")[0]);
                if (!Double.isNaN(tbr)) sb.append("  ·  ").append(Math.round(tbr)).append("k");
                if (!Double.isNaN(size)) sb.append("  ·  ").append(Fmt.size(size));
                sb.append("   [").append(f.optString("format_id")).append("]");
                labels[i] = sb.toString();
            }
            final int[] chosen = {-1};
            new AlertDialog.Builder(a)
                    .setTitle(title)
                    .setSingleChoiceItems(labels, -1, (d, w) -> chosen[0] = w)
                    .setPositiveButton("Download", (d, w) -> {
                        if (chosen[0] < 0) {
                            a.addFromInspect(Collections.singletonList(page), base, title);
                            return;
                        }
                        JSONObject f = fs.get(chosen[0]);
                        String id = f.optString("format_id");
                        String vc = f.optString("vcodec", "none"), ac = f.optString("acodec", "none");
                        boolean hv = !vc.equals("none") && !vc.isEmpty(), ha = !ac.equals("none") && !ac.isEmpty();
                        Opts o = base.copy();
                        o.playlist = false;
                        if (!hv && ha) {
                            o.mode = "audio";
                            o.formatOverride = id;
                        } else {
                            if (!o.mode.equals("video") && !o.mode.equals("videoonly")) o.mode = "video";
                            o.formatOverride = (hv && !ha) ? id + "+ba/" + id : id;
                        }
                        a.addFromInspect(Collections.singletonList(page), o, title);
                    })
                    .setNeutralButton("Best (my options)", (d, w) -> a.addFromInspect(Collections.singletonList(page), base, title))
                    .setNegativeButton("Cancel", null)
                    .show();
        }

        private static void playlist(MainActivity a, String url, JSONObject info) {
            JSONArray ea = info.optJSONArray("entries");
            List<JSONObject> es = new ArrayList<>();
            if (ea != null) for (int i = 0; i < ea.length(); i++) {
                JSONObject e = ea.optJSONObject(i);
                if (e != null) es.add(e);
            }
            String[] labels = new String[es.size()];
            boolean[] checked = new boolean[es.size()];
            for (int i = 0; i < es.size(); i++) {
                JSONObject e = es.get(i);
                double dur = e.optDouble("duration", Double.NaN);
                labels[i] = (i + 1) + ".  " + e.optString("title", e.optString("url")) + (Double.isNaN(dur) ? "" : "   (" + Fmt.eta(dur) + ")");
            }
            Opts base = DownloadManager.get(a).opts.copy();
            String title = info.optString("title", "Playlist") + "  ·  " + es.size() + " items";
            new AlertDialog.Builder(a)
                    .setTitle(title)
                    .setMultiChoiceItems(labels, checked, (d, w, c) -> checked[w] = c)
                    .setPositiveButton("Add selected", (d, w) -> {
                        List<String> urls = new ArrayList<>();
                        for (int i = 0; i < es.size(); i++) if (checked[i]) urls.add(entryUrl(es.get(i)));
                        if (urls.isEmpty()) Toast.makeText(a, "Nothing selected", Toast.LENGTH_SHORT).show();
                        else a.addFromInspect(urls, base, null);
                    })
                    .setNeutralButton("Whole playlist", (d, w) -> {
                        Opts o = base.copy();
                        o.playlist = true;
                        a.addFromInspect(Collections.singletonList(url), o, info.optString("title", null));
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        }

        private static String entryUrl(JSONObject e) {
            String u = e.optString("url", "");
            if (u.contains("://")) return u;
            String wu = e.optString("webpage_url", "");
            if (wu.contains("://")) return wu;
            String id = e.optString("id", u);
            if ("Youtube".equals(e.optString("ie_key")) || id.length() == 11) return "https://www.youtube.com/watch?v=" + id;
            return u.isEmpty() ? id : u;
        }
    }
}
