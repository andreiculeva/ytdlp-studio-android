"""Tests the video editor: edits by touch, then measures what it exports."""
import json, math, struct, wave
from drive import *

BASE = f"/data/data/{PKG}"
os.makedirs("media", exist_ok=True)
os.makedirs("out", exist_ok=True)


def ff(*a):
    subprocess.run(["ffmpeg", "-v", "error", "-y", *a], check=True)


def tone(f, d):
    return ["-f", "lavfi", "-i", f"sine=frequency={f}:sample_rate=44100:duration={d}"]


def color(c, d, s="1280x720", r=30):
    return ["-f", "lavfi", "-i", f"color=c={c}:s={s}:r={r}:d={d}"]


H = ["-pix_fmt", "yuv420p", "-c:v", "libx264", "-c:a", "aac", "-shortest"]
ff(*color("0xC02020", 4), *tone(440, 4), *H, "media/red.mp4")
ff(*color("0x20A040", 4), *tone(660, 4), *H, "media/green.mp4")
ff(*color("0x2040C0", 4, "720x1280"), *tone(880, 4), *H, "media/blue.mp4")
ff("-f", "lavfi", "-i", "testsrc2=s=1920x1080:r=30:d=8", *tone(300, 8), *H, "-g", "60", "media/pattern.mp4")
# stored sideways, with a note to turn it: left half yellow when shown upright
ff("-f", "lavfi", "-i", "color=c=yellow:s=640x360:r=30:d=3,drawbox=x=320:y=0:w=320:h=360:color=purple:t=fill,transpose=2", *H[:-1], "media/t.mp4")
ff("-display_rotation", "-90", "-i", "media/t.mp4", "-c", "copy", "media/turned.mp4")
ff("-f", "lavfi", "-i", "testsrc2=s=640x480:r=25:d=3", *tone(500, 3), "-c:v", "mpeg4", "-c:a", "mp3", "media/old.avi")
ff(*tone(1000, 20), "-b:a", "192k", "media/song.mp3")
ff("-f", "lavfi", "-i", "color=c=orange:s=800x600:d=1", "-frames:v", "1", "media/pic.png")

adb("root")
time.sleep(4)
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
adb("logcat", "-c")
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
time.sleep(12)
own = adb("shell", "stat", "-c", "%u:%g", BASE).strip()


def push(src, dst):
    adb("shell", "mkdir", "-p", os.path.dirname(dst))
    adb("push", src, dst)


for f in os.listdir("media"):
    push(f"media/{f}", f"{BASE}/cache/t/{f}")


def fix():
    adb("shell", "chown", "-R", own, f"{BASE}/cache/t", f"{BASE}/no_backup/projects", f"{BASE}/shared_prefs")
    adb("shell", "restorecon", "-R", BASE)


fix()


def studio(*files, project=None):
    a = ["shell", "am", "start", "-n", f"{PKG}/.StudioActivity", "-f", "0x10008000"]
    if project:
        a += ["--es", "project", project]
    else:
        a += ["--esal", "uris", ",".join(f"file://{BASE}/cache/t/{f}" for f in files)]
    adb(*a)
    time.sleep(3)


def box(desc):
    for t, b, _ in nodes():
        if t == desc:
            return b
    return None


def touch(x, y):
    adb("shell", "input", "tap", str(int(x)), str(int(y)))
    time.sleep(1.3)


def clock():
    v = [t for t, _, _ in nodes() if re.match(r"^\d+:\d\d\.\d$", t)]
    f = lambda t: int(t.split(":")[0]) * 60 + float(t.split(":")[1])
    return [f(t) for t in v[:2]] if len(v) >= 2 else [None, None]


def dens():
    m = re.findall(r"density: (\d+)", adb("shell", "wm", "density"))
    return int(m[-1]) / 160


# ───────────────────────────────────────────── editing by touch
studio("red.mp4", "green.mp4", "blue.mp4")
check("three clips added", find(r"^0:12\.0$", 90))
time.sleep(3)
shot("editor")
D = dens()
tl = box("Timeline")
main_y = tl[1] + 57 * D
mid = (tl[0] + tl[2]) / 2

tap(r"^Play$")
time.sleep(1)
shot("playing")
tap(r"^Pause$", 3)
c = clock()
print("clock after playing:", c)
check("playback moves", c[0] and c[0] > .8)
check("no preview trouble", not find(r"preview had a problem|couldn't be played|can't show", 0))

tap(r"^Go to start$")
adb("shell", "input", "swipe", str(int(mid + 150)), str(int(main_y)), str(int(mid + 150 - 62 * D * .9)), str(int(main_y)), "900")
time.sleep(2)
tap(r"^Edit$")
check("clip selected", find(r"^Done with this item$", 5) and find(r"^Speed$", 2))
shot("clip_selected")
tap(r"^Split$")
time.sleep(1)
shot("split")
tap(r"^Speed$")
shot("panel_speed")
check("speed panel", tap(r"^2×$"))
time.sleep(1)
shot("speed_2x")
tap(r"^Apply speed$")
c = clock()
print("length after 2x:", c)
check("speed shortens the video", c[1] and c[1] < 11.9)
tap(r"^Undo$")
check("undo", abs((clock()[1] or 0) - 12) < .15)
tap(r"^Redo$")
check("redo", (clock()[1] or 99) < 11.9)
tap(r"^Filters$")
time.sleep(1.5)
shot("panel_filters")
check("filter picked", tap(r"^Vivid$"))
shot("filter_vivid")
tap(r"^Cancel filters$")
tap(r"^Adjust$")
shot("panel_adjust")
tap(r"^Apply adjust$")
tap(r"^Volume$")
shot("panel_volume")
tap(r"^Apply volume$")
tap(r"^Done with this item$")
for _ in range(3):
    if find(r"^Canvas$", 1):
        break
    b = box("Text") or box("Split")
    adb("shell", "input", "swipe", str(int(mid + 300)), str(b[1]), str(int(mid - 350)), str(b[1]), "300")
    time.sleep(1)
tap(r"^Canvas$")
check("canvas panel", tap(r"^9:16$"))
time.sleep(1.5)
shot("canvas_9_16")
tap(r"^Apply canvas$")
for _ in range(3):
    if find(r"^Text$", 1):
        break
    b = box("Canvas") or box("Filters")
    adb("shell", "input", "swipe", str(int(mid - 350)), str(b[1]), str(int(mid + 300)), str(b[1]), "300")
    time.sleep(1)
tap(r"^Text$")
time.sleep(1)
adb("shell", "input", "text", "Hello%sworld")
shot("text_input")
check("text added", tap(r"^Add$", 5) and find(r"^Style$", 8))
time.sleep(1)
shot("text_on_stage")
st = box("Preview")
if st:                      # drag it upwards
    cx, cy = (st[0] + st[2]) // 2, (st[1] + st[3]) // 2
    adb("shell", "input", "swipe", str(cx), str(cy), str(cx), str(cy - int((st[3] - st[1]) * .3)), "400")
    time.sleep(1)
tap(r"^Style$")
shot("panel_text_style")
tap(r"^Bebas$")
time.sleep(1)
shot("text_bebas")
tap(r"^Apply text style$")
tap(r"^Animate$")
tap(r"^Pop$")
time.sleep(2)
shot("panel_animate")
tap(r"^Apply animation$")
tap(r"^Done with this item$")
tap(r"^Shapes$")
shot("shapes")
tap(r"^star$")
time.sleep(1.5)
shot("star")
tap(r"^Done with this item$")
# transition between the first two clips: scrub to a join, tap the square on it
tap(r"^Go to start$")
adb("shell", "input", "swipe", str(int(mid + 260)), str(int(main_y)), str(int(mid + 260 - 62 * D * 2)), str(int(main_y)), "900")
time.sleep(1.5)
shot("scrubbed")
tap(r"^Go to end$")
time.sleep(1)
shot("at_end")

tap(r"^Export$")
time.sleep(1.5)
shot("export_sheet")


def outputs():
    return set(x.strip() for x in adb("shell", "ls", "/sdcard/Download/yt-dlp\\ Studio/").splitlines() if x.strip() and "No such" not in x)


def export(limit=420):
    """Presses Export in the open sheet and returns the file it made."""
    was = outputs()
    b = [b for t, b, _ in nodes() if t == "Export"]
    if not b:
        return None
    touch((b[-1][0] + b[-1][2]) / 2, (b[-1][1] + b[-1][3]) / 2)
    time.sleep(3)
    shot("exporting")
    end = time.time() + limit
    while time.time() < end:
        ts = [t for t, _, _ in nodes()]
        if "Saved" in ts:
            new = outputs() - was
            back()
            if not new:
                return None
            n = sorted(new)[-1]
            adb("pull", f"/sdcard/Download/yt-dlp Studio/{n}", f"out/{n}")
            return f"out/{n}"
        if any("didn't finish" in t for t in ts):
            print("export failed:", ts, flush=True)
            shot("export_failed")
            back()
            return None
        time.sleep(3)
    return None


def back():
    adb("shell", "input", "keyevent", "BACK")
    time.sleep(1.2)


def probe(f):
    if not f:
        return {}
    j = json.loads(subprocess.run(["ffprobe", "-v", "error", "-print_format", "json", "-show_streams", "-show_format", f], capture_output=True, text=True).stdout or "{}")
    r = {"dur": float(j.get("format", {}).get("duration", 0))}
    for s in j.get("streams", []):
        if s["codec_type"] == "video":
            r.update(v=s["codec_name"], w=s["width"], h=s["height"], fps=s["avg_frame_rate"])
        else:
            r.update(a=s["codec_name"])
    print(f, r, flush=True)
    return r


def pixel(f, t, x, y):
    """Average colour of a small patch at time t; x and y are fractions."""
    d = subprocess.run(["ffmpeg", "-v", "error", "-ss", str(t), "-i", f, "-frames:v", "1", "-vf", f"crop=iw/20:ih/20:iw*{x}-iw/40:ih*{y}-ih/40,scale=1:1", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], capture_output=True).stdout
    return tuple(d[:3])


def near(c, want, tol=38):
    return len(c) == 3 and all(abs(a - b) <= tol for a, b in zip(c, want))


def pitch(f, t, d=.6):
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-ss", str(t), "-t", str(d), "-i", f, "-ac", "1", "-ar", "48000", "p.wav"])
    w = wave.open("p.wav")
    s = struct.unpack(f"<{w.getnframes()}h", w.readframes(w.getnframes()))
    if not s or max(map(abs, s)) < 200:
        return 0
    x = [i for i in range(1, len(s)) if s[i - 1] < 0 <= s[i]]
    return (len(x) - 1) * 48000 / (x[-1] - x[0]) if len(x) > 2 else 0


f = export()
r = probe(f)
check("export makes a file", r.get("v") == "h264" and r.get("a") == "aac")
check("export has the right shape", r.get("w") == 1080 and r.get("h") == 1920)
if f:
    ff("-i", f, "-vf", "fps=1,scale=180:-1,tile=12x1", "-frames:v", "1", "shots/zz_export_strip.png")

# ───────────────────────────────────────────── a project with everything, checked by measuring the result
P = f"{BASE}/no_backup/projects/full/media"
for m in ("red.mp4", "green.mp4", "blue.mp4", "pattern.mp4", "turned.mp4", "song.mp3", "pic.png"):
    push(f"media/{m}", f"{P}/{m}")
S = 1000000


def clip(f, w, h, a, b, **k):
    return dict(id=k.pop("id", f), path=f"/data/user/0/{PKG}/no_backup/projects/full/media/{f}", name=f, image=False, hasAudio=k.pop("hasAudio", True), w=w, h=h, srcDur=k.pop("src", 4 * S), **{"in": int(a * S), "out": int(b * S)}, **k)


full = dict(id="full", name="Everything", updated=1, ratioW=16, ratioH=9, blurBack=False, backColor=-16777216, clips=[
    clip("red.mp4", 1280, 720, 0, 3, trans="fade", transLen=int(.9 * S)),                                   # 0..3
    clip("green.mp4", 1280, 720, 0, 4, speed=2.0, trans="left", transLen=S // 2),                  # 2..4
    clip("blue.mp4", 720, 1280, 1, 3),                                                              # 3.5..5.5, black bars left and right
    clip("turned.mp4", 640, 360, 0, 2, src=3 * S, hasAudio=False),                                  # 5.5..7.5
    clip("red.mp4", 1280, 720, 0, 2, id="mono", filter="mono", vol=0),                              # 7.5..9.5
    dict(id="pic", path=f"/data/user/0/{PKG}/no_backup/projects/full/media/pic.png", name="pic", image=True, hasAudio=False, w=800, h=600, srcDur=600 * S, **{"in": 0}, out=2 * S, fill=True),   # 9.5..11.5
], layers=[
    dict(id="sq", kind="shape", shape="rect", start=int(.2 * S), len=S, x=-.35, y=-.35, color=-1, scale=1.0),
    dict(id="pip", kind="video", path=f"/data/user/0/{PKG}/no_backup/projects/full/media/pattern.mp4", start=int(7.6 * S), len=2 * S, srcDur=8 * S, w=1920, h=1080, x=.3, y=.3, scale=.6, **{"in": S}),
    dict(id="txt", kind="text", text="Everything", start=int(9.7 * S), len=int(1.8 * S), color=-1, animIn="pop"),
], sounds=[dict(id="song", path=f"/data/user/0/{PKG}/no_backup/projects/full/media/song.mp3", name="Song", start=int(7.6 * S), srcDur=20 * S, **{"in": 0}, out=4 * S, vol=.8)])
open("full.json", "w").write(json.dumps(full))
push("full.json", f"{BASE}/no_backup/projects/full/project.json")


def prefs(**k):
    x = "".join(f'<string name="{a}">{b}</string>' if isinstance(b, str) else f'<int name="{a}" value="{b}" />' for a, b in k.items())
    open("export.xml", "w").write(f"<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>{x}</map>")
    push("export.xml", f"{BASE}/shared_prefs/export.xml")
    fix()


adb("shell", "am", "force-stop", PKG)
prefs(format="mp4", size=720, fps=30, quality=1)
studio(project="full")
check("saved project opens", find(r"^0:11\.6$", 20))
time.sleep(3)
shot("full_project")
tap(r"^Export$")
f = export()
r = probe(f)
check("720p export", (r.get("w"), r.get("h")) == (1280, 720) and abs(r["dur"] - 11.6) < .15)
if f:
    ff("-i", f, "-vf", "fps=2,scale=240:-1,tile=8x3", "-frames:v", "1", "shots/zz_full_strip.png")
    RED, GREEN, BLUE = (192, 32, 32), (32, 160, 64), (32, 64, 192)
    for name, t, x, y, want in [("red first", 1.5, .5, .5, RED), ("white shape", .7, .15, .15, (255, 255, 255)), ("half way through the fade", 2.55, .5, .5, (112, 96, 48)), ("green, twice as fast", 3.2, .5, .5, GREEN),
                                ("blue portrait in the middle", 4.7, .5, .5, BLUE), ("black at its sides", 4.7, .1, .5, (0, 0, 0)), ("turned video: left", 6.5, .2, .5, (255, 255, 0)), ("turned video: right", 6.5, .8, .5, (128, 0, 128)),
                                ("mono filter", 8.6, .3, .3, (75, 75, 75)), ("picture fills", 10.0, .1, .1, (255, 165, 0))]:
        p = pixel(f, t, x, y)
        check(f"colour: {name} {p}", near(p, want))
    for name, t, want in [("first clip", .5, 440), ("sped-up clip keeps its pitch", 3.0, 660), ("third clip", 4.3, 880), ("silent clip", 6.2, 0), ("music under a muted clip", 8.5, 1000)]:
        hz = pitch(f, t, .4)
        check(f"sound: {name} {hz:.0f} Hz", abs(hz - want) < 12)
for fmt, want in (("hevc", "hevc"), ("webm", "vp9"), ("gif", "gif"), ("mkv", "h264"), ("mov", "h264")):
    adb("shell", "am", "force-stop", PKG)
    prefs(format=fmt, size=480, fps=24, quality=0)
    studio(project="full")
    find(r"^0:11\.6$", 20)
    tap(r"^Export$")
    r = probe(export())
    check(f"export as {fmt}", r.get("v") == want and abs(r.get("dur", 0) - 11.6) < .4)
for fmt, want in (("mp3", "mp3"), ("wav", "pcm_s16le")):
    adb("shell", "am", "force-stop", PKG)
    prefs(format=fmt, size=480, fps=24, quality=0)
    studio(project="full")
    find(r"^0:11\.6$", 20)
    tap(r"^Export$")
    r = probe(export())
    check(f"export as {fmt}", r.get("a") == want and abs(r.get("dur", 0) - 11.6) < .2)

# ───────────────────────────────────────────── the harder tools
studio("old.avi")
check("old AVI is converted and opens", find(r"^0:03\.\d$", 90))
time.sleep(2)
tap(r"^Edit$")
for _ in range(3):
    if find(r"^Reverse$", 1):
        break
    t = box("Timeline")
    adb("shell", "input", "swipe", str(int(mid + 300)), str(int(t[3] + 34 * D)), str(int(mid - 350)), str(int(t[3] + 34 * D)), "300")
    time.sleep(1)
check("reverse", tap(r"^Reverse$") and not find(r"That didn't work", 20))
time.sleep(3)
shot("reversed")
check("freeze", tap(r"^Freeze$") and find(r"^0:05\.\d$", 25))
shot("frozen")
adb("shell", "pm", "grant", PKG, "android.permission.RECORD_AUDIO")
tap(r"^Done with this item$")

# ───────────────────────────────────────────── tablets
adb("shell", "am", "force-stop", PKG)
prefs(format="mp4", size=720, fps=30, quality=1)
adb("shell", "wm", "size", "1600x2560")
adb("shell", "wm", "density", "320")
time.sleep(4)
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
time.sleep(5)
check("tablet: options are on the main page", find(r"^Speed and network$", 5) and find(r"^Paste link$", 1))
shot("tablet_home")
tap(r"^Saving files$")
time.sleep(1)
shot("tablet_home_options")
tap(r"^Quality$")
shot("tablet_sheet")
back()
tap(r"^Edit videos and convert files$")
time.sleep(2)
shot("tablet_projects")
studio(project="full")
time.sleep(4)
shot("tablet_editor")
check("tablet: controls stay visible", find(r"^Filters$", 5) and find(r"^Canvas$", 1))
adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
adb("shell", "settings", "put", "system", "user_rotation", "1")
time.sleep(4)
shot("tablet_editor_landscape")
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity", "-f", "0x10008000")
time.sleep(5)
shot("tablet_home_landscape")
adb("shell", "settings", "put", "system", "user_rotation", "0")
adb("shell", "wm", "size", "720x1280")
adb("shell", "wm", "density", "320")
time.sleep(3)
studio(project="full")
time.sleep(4)
shot("small_editor")
adb("shell", "settings", "put", "system", "user_rotation", "1")
time.sleep(4)
shot("small_editor_landscape")
adb("shell", "settings", "put", "system", "user_rotation", "0")
adb("shell", "wm", "size", "reset")
adb("shell", "wm", "density", "reset")

crash = adb("logcat", "-d", "-b", "crash")
check("no crashes", PKG not in crash)
open("shots/crash.txt", "w").write(crash)
open("shots/log.txt", "w").write(adb("logcat", "-d")[-600000:])
bad = [r for r in results if not r[1]]
print(f"\n{len(results) - len(bad)}/{len(results)} passed")
sys.exit(1 if bad else 0)
