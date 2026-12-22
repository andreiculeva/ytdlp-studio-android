"""Shared by the editor tests: makes media, opens projects, exports and measures."""
import json, math, struct, wave
from drive import *

BASE = f"/data/data/{PKG}"
os.makedirs("media", exist_ok=True)
os.makedirs("out", exist_ok=True)
S = 1000000


def ff(*a):
    subprocess.run(["ffmpeg", "-v", "error", "-y", *a], check=True)


def tone(f, d):
    return ["-f", "lavfi", "-i", f"sine=frequency={f}:sample_rate=44100:duration={d}"]


def color(c, d, s="1280x720", r=30):
    return ["-f", "lavfi", "-i", f"color=c={c}:s={s}:r={r}:d={d}"]


def push(src, dst):
    adb("shell", "mkdir", "-p", os.path.dirname(dst))
    adb("push", src, dst)


def fix():
    adb("shell", "chown", "-R", own, f"{BASE}/cache/t", f"{BASE}/no_backup/projects", f"{BASE}/shared_prefs")
    adb("shell", "restorecon", "-R", BASE)


def begin():
    """Starts the app once, then puts the test files where it can read them."""
    global own
    adb("root")
    time.sleep(4)
    adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
    adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    adb("logcat", "-c")
    adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
    time.sleep(12)
    own = adb("shell", "stat", "-c", "%u:%g", BASE).strip()
    for f in os.listdir("media"):
        push(f"media/{f}", f"{BASE}/cache/t/{f}")
    fix()


def studio(*files, project=None, kind=None):
    a = ["shell", "am", "start", "-n", f"{PKG}/.StudioActivity", "-f", "0x10008000"]
    if project:
        a += ["--es", "project", project]
    else:
        a += ["--esal", "uris", ",".join(f"file://{BASE}/cache/t/{f}" for f in files)]
    if kind:
        a += ["--es", "kind", kind]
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


def prefs(**k):
    x = "".join(f'<string name="{a}">{b}</string>' if isinstance(b, str) else f'<int name="{a}" value="{b}" />' for a, b in k.items())
    open("export.xml", "w").write(f"<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>{x}</map>")
    push("export.xml", f"{BASE}/shared_prefs/export.xml")
    fix()


def png(path, w, h, at):
    """Writes a PNG with transparency; at(x, y) gives (r, g, b, a)."""
    import zlib
    raw = b"".join(b"\0" + b"".join(bytes(at(x, y)) for x in range(w)) for y in range(h))
    part = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    open(path, "wb").write(b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + part(b"IDAT", zlib.compress(raw, 1)) + part(b"IEND", b""))


def rgba(f, x, y, s=4):
    """Colour and transparency of a small patch; x and y in pixels."""
    d = subprocess.run(["ffmpeg", "-v", "error", "-i", f, "-frames:v", "1", "-vf", f"format=rgba,crop={s}:{s}:{x - s // 2}:{y - s // 2}", "-f", "rawvideo", "-pix_fmt", "rgba", "-"], capture_output=True).stdout
    return tuple(d[:4])


def tool(name, wait=6):
    """Presses a button in the bottom toolbar, scrolling it sideways to find it."""
    end = time.time() + wait + 25
    w, h = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
    back_, first = False, True
    while time.time() < end:
        for t, b, _ in nodes():
            if t == name and b[3] > h * .8 and b[0] >= 0 and b[2] <= w and b[2] > b[0]:
                adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
                time.sleep(1.8)
                return True
        y = int(h * .925)
        a, z = (.85, .25) if not back_ else (.25, .85)
        was = [t for t, b, _ in nodes() if b[1] > h * .85]
        adb("shell", "input", "swipe", str(int(w * a)), str(y), str(int(w * z)), str(y), "350")
        time.sleep(1)
        if [t for t, b, _ in nodes() if b[1] > h * .85] == was:
            back_ = not back_
    print("   tool not found:", name, flush=True)
    return False
