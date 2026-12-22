package com.ytdlpstudio;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLException;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.YoutubeDLResponse;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import kotlin.Unit;

/** The download queue: parallel scheduling, yt-dlp execution, progress parsing, saving and cleanup. */
final class DownloadManager {
    interface Listener {
        void onChanged();
    }

    private static DownloadManager instance;

    static synchronized DownloadManager get(Context c) {
        if (instance == null) instance = new DownloadManager(c.getApplicationContext());
        return instance;
    }

    private static final Pattern ITEM = Pattern.compile("Downloading (?:item|video) (\\d+) of (\\d+)");
    private static final Pattern TAG = Pattern.compile("^\\[(\\w+)\\]");
    private static final Map<String, String> STAGES = new HashMap<>();

    static {
        String[][] s = {
                {"Merger", "Merging streams"}, {"ExtractAudio", "Converting audio"},
                {"VideoConvertor", "Re-encoding video"}, {"VideoRemuxer", "Remuxing"},
                {"EmbedThumbnail", "Embedding cover art"}, {"Metadata", "Writing metadata"},
                {"EmbedSubtitle", "Embedding subtitles"}, {"SubtitlesConvertor", "Converting subtitles"},
                {"ThumbnailsConvertor", "Converting thumbnail"}, {"SponsorBlock", "Fetching SponsorBlock"},
                {"ModifyChapters", "Cutting segments"}, {"SplitChapters", "Splitting chapters"},
                {"FixupM3u8", "Fixing container"}, {"FixupM4a", "Fixing container"},
                {"FixupTimestamp", "Fixing timestamps"}, {"FixupDuplicateMoov", "Fixing container"},
                {"MoveFiles", "Finalising"}};
        for (String[] x : s) STAGES.put(x[0], x[1]);
    }

    final Context app;
    final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final List<Job> jobs = new ArrayList<>();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final SharedPreferences prefs;
    private final AtomicBoolean notifyPending = new AtomicBoolean(false);
    private boolean savePending;
    private boolean processing;
    private boolean finishedNotified = true;
    private final Set<String> removed = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    Opts opts;
    int maxParallel;
    boolean autostart;
    String destUri;
    volatile boolean engineReady, online = true;
    volatile String engineError = "";
    volatile String ytdlpVersion = "";

    private DownloadManager(Context app) {
        this.app = app;
        prefs = app.getSharedPreferences("studio", Context.MODE_PRIVATE);
        load();
        File[] stale = workRoot().listFiles((d, n) -> n.endsWith(".cookies") || n.endsWith(".insta"));
        if (stale != null) for (File f : stale) Storage.deleteTree(f);   // left behind if the app was killed
        watchNetwork();
        initEngine();
    }

    // ───────────────────────────────────────────── connection
    private void watchNetwork() {
        try {
            android.net.ConnectivityManager cm = app.getSystemService(android.net.ConnectivityManager.class);
            online = cm.getActiveNetwork() != null;
            cm.registerDefaultNetworkCallback(new android.net.ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(android.net.Network n) {
                    online = true;
                    main.postDelayed(DownloadManager.this::schedule, 1500);      // give it a moment to settle
                }

                @Override
                public void onLost(android.net.Network n) {
                    online = false;
                    changed();
                }
            });
        } catch (RuntimeException e) {
            online = true;                    // can't tell: carry on as usual
        }
    }

    // ───────────────────────────────────────────── engine
    void retryEngine() {
        engineError = "";
        changed();
        initEngine();
    }

    private void initEngine() {
        pool.execute(() -> {
            try {
                YoutubeDL.getInstance().init(app);
                FFmpeg.INSTANCE.init(app);
                String v = YoutubeDL.getInstance().versionName(app);
                ytdlpVersion = v == null ? "bundled" : shortVersion(v);
                engineReady = true;
            } catch (Throwable t) {
                engineError = "The download engine didn't start. Tap to try again. " + (t.getMessage() == null ? "" : t.getMessage());
            }
            main.post(() -> {
                changed();
                schedule();
            });
        });
    }

    private static String shortVersion(String v) {
        return v.startsWith("yt-dlp ") ? v.substring(7) : v;       // the release is named "yt-dlp 2026.12.12"
    }

    void updateYtdlp(Consumer<String> done) {
        pool.execute(() -> {
            String msg;
            try {
                YoutubeDL.UpdateStatus st = YoutubeDL.getInstance().updateYoutubeDL(app, YoutubeDL.UpdateChannel._STABLE);
                String v = YoutubeDL.getInstance().versionName(app);
                if (v != null) ytdlpVersion = shortVersion(v);
                msg = st == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE ? "yt-dlp is already up to date (" + ytdlpVersion + ")"
                        : "yt-dlp updated to " + ytdlpVersion;
            } catch (Throwable t) {
                // Usually GitHub's hourly limit per network, or no connection
                msg = "Couldn't update yt-dlp. Check your connection; GitHub also limits how often it can be asked, so try again in an hour.";
            }
            String m = msg;
            main.post(() -> {
                done.accept(m);
                changed();
            });
        });
    }

    /** Runs `yt-dlp -J --flat-playlist` and returns the JSON (or an error message). */
    void inspect(String url, Opts o, Consumer<JSONObject> ok, Consumer<String> fail) {
        pool.execute(() -> {
            File cookies = new File(workRoot(), "inspect-" + System.nanoTime() + ".cookies"), insta = new File(cookies.getPath() + ".insta");
            String reason = "";
            try {
                YoutubeDLRequest r = new YoutubeDLRequest(url);
                Opts eff = o.copy();
                eff.cookiesPath = Accounts.prepare(app, url, o.cookiesPath, cookies);
                List<String> a = new ArrayList<>();
                InstaBrowser.Result ig = insta(url, insta, eff, () -> false);
                if (ig != null && ig.file != null) r = new YoutubeDLRequest(ig.url);
                reason = ig == null || !ig.telling() ? "" : ig.error;
                a.add("-J");
                a.add("--flat-playlist");
                a.add("--no-warnings");
                a.add(o.playlist ? "--yes-playlist" : "--no-playlist");
                a.addAll(ArgsBuilder.network(eff));
                a.addAll(instaArgs(ig));
                a.add("--");
                r.addCommands(a);
                YoutubeDLResponse resp = YoutubeDL.getInstance().execute(r, null, false, null);
                String out = resp.getOut().trim();
                int brace = out.indexOf('{');
                JSONObject j = new JSONObject(brace > 0 ? out.substring(brace) : out);
                main.post(() -> ok.accept(j));
            } catch (Throwable t) {
                String m = reason.isEmpty() ? firstLine(t.getMessage() == null ? t.toString() : t.getMessage()) : reason;
                main.post(() -> fail.accept(m));
            } finally {
                Storage.deleteTree(cookies);
                Storage.deleteTree(insta);
            }
        });
    }

    // ───────────────────────────────────────────── Instagram
    /** Reads the post through the built-in browser. Null when the link isn't one it handles. */
    private InstaBrowser.Result insta(String url, File file, Opts eff, java.util.function.BooleanSupplier stop) {
        if (!InstaBrowser.handles(url)) return null;
        Site site = Site.byKey("instagram.com");
        if (!InstaBrowser.signedIn() && Accounts.has(app, site)) Accounts.toBrowser(app, site);     // login came from a cookies file
        InstaBrowser.Result r = InstaBrowser.read(app, url, file, stop);
        if (r.file == null && eff.userAgent.trim().isEmpty() && !eff.cookiesPath.isEmpty()) {
            try {                                    // yt-dlp's own attempt should at least introduce itself like the browser that signed in
                eff.userAgent = android.webkit.WebSettings.getDefaultUserAgent(app);
            } catch (RuntimeException ignored) {
            }
        }
        return r;
    }

    private List<String> instaArgs(InstaBrowser.Result r) throws java.io.IOException {
        List<String> a = new ArrayList<>();
        if (r == null || r.file == null) return a;
        a.add("--plugin-dirs");
        a.add(InstaBrowser.plugins(app).getAbsolutePath());
        a.add("--extractor-args");
        a.add("instagram:studio_file=" + r.file.getAbsolutePath());
        return a;
    }

    // ───────────────────────────────────────────── listeners
    void addListener(Listener l) {
        listeners.add(l);
    }

    void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** Throttled UI refresh (max ~3/s). Safe from any thread. */
    void changed() {
        if (notifyPending.compareAndSet(false, true)) {
            main.postDelayed(() -> {
                notifyPending.set(false);
                for (Listener l : listeners) l.onChanged();
            }, 300);
        }
    }

    List<Job> snapshot() {
        synchronized (jobs) {
            return new ArrayList<>(jobs);
        }
    }

    boolean hasWork() {
        synchronized (jobs) {
            for (Job j : jobs) if (j.isActive() || (processing && j.status == Job.St.QUEUED)) return true;
        }
        return false;
    }

    // ───────────────────────────────────────────── queue operations
    int add(List<String> urls, Opts o, String title) {
        return add(urls, o, title, "");
    }

    int add(List<String> urls, Opts o, String title, String videoPassword) {
        int n = 0;
        synchronized (jobs) {
            outer:
            for (String u : urls) {
                if (o.formatOverride.isEmpty()) {
                    for (Job j : jobs) if (j.url.equals(u) && !j.isFinished()) continue outer;
                }
                Job nj = new Job(u, o.copy(), urls.size() == 1 ? title : null);
                nj.videoPassword = videoPassword;
                jobs.add(nj);
                n++;
            }
        }
        if (n > 0) {
            if (autostart) {
                processing = true;
                finishedNotified = false;
            }
            save();
            schedule();
        }
        return n;
    }

    void startAll() {
        synchronized (jobs) {
            for (Job j : jobs) if (j.status == Job.St.PAUSED) j.status = Job.St.QUEUED;
        }
        processing = true;
        finishedNotified = false;
        schedule();
    }

    void pauseAll() {
        processing = false;
        for (Job j : snapshot()) {
            if (j.isActive()) stop(j, Job.St.PAUSED);
            else if (j.status == Job.St.QUEUED) j.status = Job.St.PAUSED;
        }
        changed();
        save();
    }

    void pause(Job j) {
        if (j.isActive()) stop(j, Job.St.PAUSED);
        else if (j.status == Job.St.QUEUED) j.status = Job.St.PAUSED;
        changed();
        save();
    }

    void resume(Job j) {
        if (j.status == Job.St.PAUSED || j.status == Job.St.CANCELLED) j.status = Job.St.QUEUED;
        processing = true;
        finishedNotified = false;
        schedule();
    }

    void retry(Job j) {
        if (j.isActive()) return;
        j.resetForRun();
        synchronized (j.outputs) {
            j.outputs.clear();
        }
        j.status = Job.St.QUEUED;
        processing = true;
        finishedNotified = false;
        schedule();
        save();
    }

    /** After signing in: retries everything from that site that failed for a reason a login can fix. */
    int retryAfterLogin(Site s) {
        int n = 0;
        for (Job j : snapshot()) {
            Site js = Site.of(j.url);
            if (j.status != Job.St.ERROR || js == null || !js.key.equals(s.key)) continue;
            Problem p = Problem.of(j.error, j.url, false);
            if (p.kind != Problem.Kind.LOGIN && !p.loginMayHelp) continue;
            retry(j);
            n++;
        }
        return n;
    }

    void cancel(Job j) {
        if (j.isActive()) stop(j, Job.St.CANCELLED);
        else if (j.status == Job.St.QUEUED || j.status == Job.St.PAUSED) {
            j.status = Job.St.CANCELLED;
            Storage.deleteTree(workDir(j));
        }
        changed();
        save();
    }

    void remove(Job j) {
        removed.add(j.id);
        if (j.isActive()) stop(j, Job.St.CANCELLED);
        else removeNow(j);
    }

    void clearFinished() {
        for (Job j : snapshot()) if (j.isDone() || j.status == Job.St.CANCELLED) removeNow(j);
    }

    void moveToTop(Job j) {
        synchronized (jobs) {
            if (jobs.remove(j)) jobs.add(0, j);
        }
        changed();
        save();
    }

    void setMaxParallel(int n) {
        maxParallel = Math.max(1, Math.min(8, n));
        save();
        schedule();
    }

    void setDest(String uri) {
        destUri = uri == null ? "" : uri;
        save();
        changed();
    }

    private void removeNow(Job j) {
        synchronized (jobs) {
            jobs.remove(j);
        }
        removed.remove(j.id);
        if (!j.isDone()) Storage.deleteTree(workDir(j));
        changed();
        save();
    }

    private void stop(Job j, Job.St reason) {
        j.cancelReason = reason;
        j.stage = "Stopping";
        pool.execute(() -> YoutubeDL.getInstance().destroyProcessById(j.id));
        changed();
    }

    /** Starts queued jobs up to the parallel limit. Main thread. */
    void schedule() {
        if (!engineReady) {
            changed();
            return;
        }
        List<Job> toStart = new ArrayList<>();
        int running = 0;
        boolean anyQueued = false;
        synchronized (jobs) {
            for (Job j : jobs) if (j.isActive()) running++;
            if (processing) {
                for (Job j : jobs) {
                    if (j.status != Job.St.QUEUED) continue;
                    if (running >= maxParallel || !online) {
                        anyQueued = true;
                        break;
                    }
                    j.resetForRun();
                    j.status = Job.St.STARTING;
                    j.stage = "Starting";
                    toStart.add(j);
                    running++;
                }
            }
        }
        for (Job j : toStart) pool.execute(() -> run(j));
        if (running > 0) DownloadService.start(app);
        if (processing && running == 0 && !anyQueued) {
            processing = false;
            queueFinished();
        }
        changed();
    }

    private void queueFinished() {
        if (finishedNotified) return;
        finishedNotified = true;
        int done = 0, failed = 0;
        String login = null;
        for (Job j : snapshot()) {
            if (j.isDone()) done++;
            else if (j.status == Job.St.ERROR) {
                failed++;
                if (!j.prompted) {
                    Problem p = Problem.of(j.error, j.url, Accounts.signedIn(app, j.url));
                    if (p.kind == Problem.Kind.LOGIN) login = p.title;
                }
            }
        }
        DownloadService.notifyFinished(app, done, failed, login);
    }

    // ───────────────────────────────────────────── running one job (worker thread)
    private File workRoot() {
        File f = new File(app.getNoBackupFilesDir(), "work");
        //noinspection ResultOfMethodCallIgnored
        f.mkdirs();
        return f;
    }

    private File workDir(Job j) {
        return new File(workRoot(), j.id);
    }

    File archiveFile() {
        return new File(app.getFilesDir(), "download-archive.txt");
    }

    private void run(Job j) {
        File cookies = new File(workRoot(), j.id + ".cookies"), insta = new File(workRoot(), j.id + ".insta");
        try {
            run(j, cookies, insta);
        } catch (Throwable t) {                 // never leave an item spinning
            j.status = Job.St.ERROR;
            if (j.error.isEmpty()) j.error = t.toString();
            j.log("ERROR: " + t);
            finish(j);
        } finally {
            Storage.deleteTree(cookies);
            Storage.deleteTree(insta);
        }
    }

    private void run(Job j, File cookies, File insta) throws java.io.IOException {
        File work = workDir(j);
        //noinspection ResultOfMethodCallIgnored
        work.mkdirs();
        File printFile = new File(workRoot(), j.id + ".out");
        //noinspection ResultOfMethodCallIgnored
        printFile.delete();
        j.started = System.currentTimeMillis();

        Opts eff = j.opts.copy();
        eff.cookiesPath = Accounts.prepare(app, j.url, j.opts.cookiesPath, cookies);
        List<String> args = ArgsBuilder.build(eff, work, printFile, archiveFile(), false);
        String link = j.url;
        InstaBrowser.Result ig = insta(j.url, insta, eff, () -> j.cancelReason != null);
        if (ig != null) {
            j.log("[browser] " + (ig.file != null ? "Read the post through the built-in browser" : ig.error.isEmpty() ? "Stopped" : ig.error));
            if (ig.file != null) {
                link = ig.url;
                args.addAll(args.size() - 1, instaArgs(ig));
            } else if (!eff.userAgent.equals(j.opts.userAgent)) args = ArgsBuilder.build(eff, work, printFile, archiveFile(), false);
        }
        YoutubeDLRequest req = new YoutubeDLRequest(link);
        List<String> real = new ArrayList<>(args);
        if (!j.videoPassword.isEmpty()) {          // added here so it never shows up in the log
            real.add(real.size() - 1, "--video-password");
            real.add(real.size() - 1, j.videoPassword);
        }
        req.addCommands(real);
        List<String> shown = new ArrayList<>();
        shown.add("yt-dlp");
        shown.addAll(args);
        shown.add(link);
        j.cmd = ArgsBuilder.join(shown);
        j.log("");
        j.log("$ " + j.cmd);
        j.stage = "Reading the link";
        changed();

        boolean ok = false;
        String failMsg = null;
        try {
            if (j.cancelReason != null) throw new YoutubeDL.CanceledException();
            YoutubeDL.getInstance().execute(req, j.id, true, (p, eta, line) -> {
                onLine(j, line);
                if (j.cancelReason != null) YoutubeDL.getInstance().destroyProcessById(j.id);
                return Unit.INSTANCE;
            });
            ok = true;
        } catch (YoutubeDL.CanceledException e) {
            // stopped by the user
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (YoutubeDLException e) {
            failMsg = e.getMessage();
        } catch (Throwable t) {
            failMsg = t.toString();
        }

        if (j.cancelReason != null) {
            j.status = j.cancelReason;
            j.stage = "";
            //noinspection ResultOfMethodCallIgnored
            printFile.delete();
            // Paused items keep their partial files so they can resume; everything else is cleaned up.
            if (j.cancelReason != Job.St.PAUSED) Storage.deleteTree(work);
            finish(j);
            return;
        }
        // yt-dlp reports failure even when only one playlist item failed: keep whatever did finish.
        boolean some = false;
        for (String line : readLines(printFile)) some |= new File(line).isFile();
        if (!ok && j.error.isEmpty()) j.error = firstLine(failMsg);
        if (!ok && !some && ig != null && ig.file == null && ig.telling()) j.error = ig.error;
        if (!ok && !some && !online && Problem.of(j.error, j.url, false).kind == Problem.Kind.NETWORK) {
            j.log("Connection lost. Waiting to continue.");
            j.error = "";
            j.status = Job.St.QUEUED;          // keeps what was downloaded so far
            finish(j);
            return;
        }
        if (!ok && !some) {
            j.status = Job.St.ERROR;
            j.log("ERROR: " + j.error);
            Storage.deleteTree(work);
            //noinspection ResultOfMethodCallIgnored
            printFile.delete();
            finish(j);
            return;
        }

        // ── success: copy only the final file(s) to the user's folder, then delete the work folder
        j.status = Job.St.SAVING;
        j.stage = "Saving to " + Storage.label(destUri);
        changed();
        Set<File> keep = new LinkedHashSet<>();
        for (String line : readLines(printFile)) {
            File f = new File(line.trim());
            if (f.isFile()) keep.add(f);
        }
        collectExtras(j.opts, work, keep);
        long total = 0;
        String saveErr = null;
        for (File f : keep) {
            try {
                String[] r = Storage.save(app, f, destUri);
                synchronized (j.outputs) {
                    j.outputs.add(r);
                }
                total += f.length();
                j.log("[saved] " + r[0] + "  →  " + Storage.label(destUri));
            } catch (Exception e) {
                saveErr = e.getMessage();
                j.log("ERROR: could not save " + f.getName() + ": " + e.getMessage());
            }
        }
        Storage.deleteTree(work);
        //noinspection ResultOfMethodCallIgnored
        printFile.delete();
        j.log("[cleanup] temporary files removed");

        if (total > 0) j.size = Fmt.size(total);
        j.progress = 100f;
        j.stage = "";
        if (keep.isEmpty() && !j.error.isEmpty()) {
            j.status = Job.St.ERROR;
        } else if (keep.isEmpty()) {
            j.status = Job.St.DONE;
            j.stage = "Already downloaded earlier";
        } else if (saveErr != null && j.outputs.isEmpty()) {
            j.status = Job.St.ERROR;
            j.error = "Saving failed: " + saveErr;
        } else if (saveErr != null || !j.error.isEmpty()) {
            j.status = Job.St.PARTIAL;
        } else {
            j.status = Job.St.DONE;
        }
        finish(j);
    }

    private void finish(Job j) {
        j.finished = System.currentTimeMillis();
        j.speed = 0;
        j.speedTxt = "";
        j.eta = "";
        main.post(() -> {
            if (removed.contains(j.id)) removeNow(j);
            save();
            schedule();
        });
    }

    private static String firstLine(String s) {
        if (s == null || s.trim().isEmpty()) return "yt-dlp failed";
        for (String l : s.split("\n")) {
            String t = l.trim();
            if (t.startsWith("ERROR:")) return t.substring(6).trim();
        }
        String t = s.trim();
        int nl = t.indexOf('\n');
        return nl > 0 ? t.substring(0, nl) : t;
    }

    private static List<String> readLines(File f) {
        List<String> out = new ArrayList<>();
        if (!f.isFile()) return out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) if (!l.trim().isEmpty() && !out.contains(l.trim())) out.add(l.trim());
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Adds files the user explicitly asked for (thumbnail, subs, description, info json, chapters). */
    private static void collectExtras(Opts o, File dir, Set<File> keep) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File f : kids) {
            if (f.isDirectory()) {
                collectExtras(o, f, keep);
                continue;
            }
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (n.endsWith(".part") || n.endsWith(".ytdl") || n.contains(".part-frag") || n.contains(".temp.")) continue;
            boolean thumb = n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp");
            boolean sub = n.matches(".*\\.(srt|vtt|ass|ssa|lrc|ttml|srv[123]|json3|sbv)$");
            if ((thumb && o.writeThumb)
                    || (sub && (o.writeSubs || o.autoSubs) && !o.embedSubs)
                    || (n.endsWith(".description") && o.writeDesc)
                    || (n.endsWith(".info.json") && o.writeInfo)
                    || (o.splitChapters && !thumb && !sub && !n.endsWith(".json") && !n.endsWith(".description"))) {
                keep.add(f);
            }
        }
    }

    private void onLine(Job j, String line) {
        if (line.startsWith("[[P]]")) {
            String[] p = (line.substring(5) + "||||||||").split("\\|", 9);
            Double dl = Fmt.num(p[0]), tot = Fmt.num(p[1]), est = Fmt.num(p[2]);
            Double total = tot != null && tot > 0 ? tot : est;
            Double fi = Fmt.num(p[5]), fc = Fmt.num(p[6]);
            if (dl != null && total != null && total > 0) j.progress = (float) Math.min(100, dl / total * 100);
            else if (fi != null && fc != null && fc > 0) j.progress = (float) Math.min(100, fi / fc * 100);
            if (total != null && total > 0) j.size = (tot == null || tot <= 0 ? "~" : "") + Fmt.size(total);
            Double sp = Fmt.num(p[3]);
            j.speed = sp == null ? 0 : sp;
            j.speedTxt = sp == null ? "" : Fmt.size(sp) + "/s";
            j.eta = Fmt.eta(Fmt.num(p[4]));
            if (j.thumbUrl.isEmpty() && p[7].startsWith("http")) j.thumbUrl = p[7].replaceFirst("^http:", "https:");
            String title = p[8].replace("|", "").trim();
            if (!j.realTitle && !title.isEmpty() && !title.equals("NA")) {
                j.title = title;
                j.realTitle = true;
            }
            if (j.cancelReason == null && j.status != Job.St.DOWNLOADING) {
                j.status = Job.St.DOWNLOADING;
                j.stage = "";
            }
            changed();
            return;
        }
        j.log(line);
        Matcher m = ITEM.matcher(line);
        if (m.find()) j.plPos = m.group(1) + "/" + m.group(2);
        m = TAG.matcher(line);
        if (m.find() && j.cancelReason == null) {
            String tag = m.group(1);
            if (STAGES.containsKey(tag)) {
                j.status = Job.St.PROCESSING;
                j.stage = STAGES.get(tag);
                j.speed = 0;
                j.speedTxt = "";
                j.eta = "";
            } else if (tag.equals("download")) {
                int d = line.indexOf("Destination:");
                if (d >= 0) {
                    j.status = Job.St.DOWNLOADING;
                    j.stage = "";
                    j.progress = 0;
                    if (!j.realTitle) {
                        String name = new File(line.substring(d + 12).trim()).getName();
                        int dot = name.lastIndexOf('.');
                        j.title = dot > 0 ? name.substring(0, dot) : name;
                    }
                } else if (line.contains("has already been downloaded")) {
                    j.stage = "Already downloaded";
                    j.progress = 100;
                }
            } else if (j.status == Job.St.STARTING) {
                j.stage = "Reading the link";
            }
        }
        if (line.startsWith("ERROR:")) j.error = line.substring(6).trim();
        changed();
    }

    // ───────────────────────────────────────────── persistence
    void save() {
        if (savePending) return;
        savePending = true;
        main.postDelayed(() -> {
            savePending = false;
            saveNow();
        }, 700);
    }

    void saveNow() {
        JSONArray arr = new JSONArray();
        List<Job> list = snapshot();
        int start = Math.max(0, list.size() - 300);
        for (int i = start; i < list.size(); i++) {
            Job j = list.get(i);
            if (removed.contains(j.id)) continue;
            try {
                arr.put(j.toJson());
            } catch (Exception ignored) {
            }
        }
        prefs.edit()
                .putString("jobs", arr.toString())
                .putString("opts", opts.toJson().toString())
                .putInt("maxParallel", maxParallel)
                .putBoolean("autostart", autostart)
                .putString("destUri", destUri)
                .apply();
    }

    private void load() {
        try {
            opts = Opts.fromJson(new JSONObject(prefs.getString("opts", "{}")));
        } catch (Exception e) {
            opts = new Opts();
        }
        opts.formatOverride = "";
        maxParallel = prefs.getInt("maxParallel", 2);
        autostart = prefs.getBoolean("autostart", true);
        destUri = prefs.getString("destUri", "");
        try {
            JSONArray arr = new JSONArray(prefs.getString("jobs", "[]"));
            for (int i = 0; i < arr.length(); i++) jobs.add(Job.fromJson(arr.getJSONObject(i)));
        } catch (Exception ignored) {
        }
    }

    void saveOpts() {
        save();
    }
}
