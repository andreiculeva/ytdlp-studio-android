package com.ytdlpstudio;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.UUID;

/** One item in the download queue. */
final class Job {
    enum St { QUEUED, STARTING, DOWNLOADING, PROCESSING, SAVING, DONE, PARTIAL, ERROR, PAUSED, CANCELLED }

    final String id;
    final String url;
    Opts opts;
    String title;
    boolean realTitle;

    volatile St status = St.QUEUED;
    volatile String stage = "";
    volatile float progress = 0f;     // 0..100
    volatile String size = "";
    volatile String speedTxt = "";
    volatile double speed = 0;
    volatile String eta = "";
    volatile String plPos = "";
    volatile St cancelReason = null;
    volatile String error = "";
    volatile long started, finished;
    volatile String cmd = "";
    /** Address of the site's artwork, once known. */
    volatile String thumbUrl = "";
    /** Typed by the user for a locked video. Kept in memory only, never saved or logged. */
    volatile String videoPassword = "";
    /** The sign-in dialog already popped up by itself for this failure. */
    volatile boolean prompted;

    private final LinkedList<String> log = new LinkedList<>();
    /** Saved outputs: [displayName, contentUri, mime]. */
    final List<String[]> outputs = new ArrayList<>();

    Job(String url, Opts opts, String title) {
        this(UUID.randomUUID().toString().substring(0, 12), url, opts, title);
    }

    private Job(String id, String url, Opts opts, String title) {
        this.id = id;
        this.url = url;
        this.opts = opts;
        this.title = title != null && !title.isEmpty() ? title : url;
        this.realTitle = title != null && !title.isEmpty();
    }

    boolean isActive() {
        return status == St.STARTING || status == St.DOWNLOADING || status == St.PROCESSING || status == St.SAVING;
    }

    /** The real title, or a short form of the link until it's known. */
    String shown() {
        if (realTitle) return title;
        if (url.startsWith("ytsearch")) return url.substring(url.indexOf(':') + 1);
        String s = url.replaceFirst("^https?://(www\\.|m\\.)?", "");
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    boolean isFinished() {
        return status == St.DONE || status == St.PARTIAL || status == St.ERROR || status == St.CANCELLED;
    }

    boolean isDone() {
        return status == St.DONE || status == St.PARTIAL;
    }

    void log(String line) {
        synchronized (log) {
            log.add(line);
            while (log.size() > 3000) log.removeFirst();
        }
    }

    String logText() {
        StringBuilder sb = new StringBuilder();
        synchronized (log) {
            for (String l : log) sb.append(l).append('\n');
        }
        return sb.toString();
    }

    void resetForRun() {
        stage = "";
        progress = 0f;
        size = speedTxt = eta = plPos = "";
        speed = 0;
        error = "";
        cancelReason = null;
        prompted = false;
    }

    JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("url", url);
        o.put("title", realTitle ? title : "");
        o.put("status", status.name());
        o.put("progress", (double) progress);
        o.put("size", size);
        o.put("error", error);
        o.put("thumb", thumbUrl);
        o.put("opts", opts.toJson());
        JSONArray outs = new JSONArray();
        synchronized (outputs) {
            for (String[] f : outputs) {
                JSONArray x = new JSONArray();
                for (String s : f) x.put(s);
                outs.put(x);
            }
        }
        o.put("outputs", outs);
        return o;
    }

    static Job fromJson(JSONObject o) throws JSONException {
        Job j = new Job(o.getString("id"), o.getString("url"), Opts.fromJson(o.optJSONObject("opts")), o.optString("title", ""));
        try {
            j.status = St.valueOf(o.optString("status", "PAUSED"));
        } catch (IllegalArgumentException e) {
            j.status = St.PAUSED;
        }
        if (j.isActive() || j.status == St.QUEUED) j.status = St.PAUSED;   // app was closed mid-download
        j.progress = (float) o.optDouble("progress", 0);
        j.size = o.optString("size", "");
        j.error = o.optString("error", "");
        j.thumbUrl = o.optString("thumb", "");
        j.prompted = true;               // don't greet people with old errors when the app starts
        JSONArray outs = o.optJSONArray("outputs");
        if (outs != null) {
            for (int i = 0; i < outs.length(); i++) {
                JSONArray x = outs.getJSONArray(i);
                String[] f = new String[x.length()];
                for (int k = 0; k < f.length; k++) f[k] = x.getString(k);
                j.outputs.add(f);
            }
        }
        return j;
    }
}
