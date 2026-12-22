"""Tests the photo and sound editors, the Editor tab and GIFs: by touch, then by measuring what comes out."""
from media import *

png("media/half.png", 200, 200, lambda x, y: (0, 0, 255, 255 if x >= 100 else 0))
png("media/soft.png", 200, 200, lambda x, y: (0, 200, 0, 128))
png("media/red.png", 200, 200, lambda x, y: (255, 0, 0, 255))
import shutil
for i, f in enumerate(sorted(os.listdir("ci/art"))[:3]):
    shutil.copy(f"ci/art/{f}", f"media/art{i}.jpg")
H = ["-pix_fmt", "yuv420p", "-c:v", "libx264", "-c:a", "aac", "-shortest"]
ff("-f", "lavfi", "-i", "testsrc2=s=1280x720:r=30:d=4", *tone(500, 4), *H, "media/clip.mp4")
ff(*tone(500, 6), "-ac", "2", "-b:a", "192k", "media/a.mp3")
ff(*tone(800, 6), "-ac", "2", "-b:a", "192k", "media/b.mp3")
begin()
D = dens()
W, Hh = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])


def swipe(x0, y0, x1, y1, ms=500):
    adb("shell", "input", "swipe", *[str(int(v)) for v in (x0, y0, x1, y1, ms)])
    time.sleep(1)


def project(name, media, j):
    P = f"{BASE}/no_backup/projects/{name}/media"
    for m in media:
        push(f"media/{m}", f"{P}/{m}")
    open("p.json", "w").write(json.dumps(dict(id=name, updated=1, **j)))
    push("p.json", f"{BASE}/no_backup/projects/{name}/project.json")
    fix()


def at(name, f):
    return f"/data/user/0/{PKG}/no_backup/projects/{name}/media/{f}"


# ───────────────────────────────────────────── the Editor tab
check("editor tab at the bottom right", tap(r"^Editor tab$") and find(r"^Edit photo$", 8))
b = box("Editor tab")
check("it really is at the bottom right", b and b[0] > W * .45 and b[3] > Hh * .85)
shot("editor_tab")
check("photo editor opens", tap(r"^Edit photo$") and find(r"^Start with a photo$", 15))
shot("photo_start")
tap(r"^Empty canvas$")
shot("photo_canvases")
check("empty canvas", tap(r"^Square$") and find(r"^Layers$", 8) and tool("Text"))
adb("shell", "input", "text", "Transparent")
tap(r"^Add$")
time.sleep(1.5)
shot("photo_text_on_checks")

# ───────────────────────────────────────────── layers, transparency and blending, measured
im = lambda f, **k: dict(id=k.pop("id", f), kind="image", name=f, path=at("ph", f), w=200, h=200, start=0, len=3 * S, **k)
project("ph", ["half.png", "soft.png", "red.png"], dict(name="Mix", kind="photo", pw=1000, ph=800, clear=True, layers=[
    im("half.png", x=-.25, y=0),                                    # 50..450 x 200..600, only the right half is there
    im("soft.png", x=.25, y=0),                                     # 550..950 x 200..600, half see-through
    im("red.png", x=-.25, y=-.125, scale=.5, blend=1),              # 150..350 x 200..400, multiplied
    im("red.png", id="gone", x=0, y=.4, scale=.3, hidden=True),
    im("red.png", id="turn", x=.25, y=.4, scale=.25, angle=45, round=.5),   # a disc at 750, 720
]))
adb("shell", "am", "force-stop", PKG)
prefs(photo=0)
studio(project="ph")
time.sleep(3)
shot("photo_mix")
tap(r"^Export$")
time.sleep(1)
shot("photo_export_sheet")
f = export()
r = probe(f)
check("photo exports as PNG in full size", r.get("v") == "png" and (r.get("w"), r.get("h")) == (1000, 800))
if f:
    shutil.copy(f, "shots/zz_mix.png")
    for name, x, y, want in [("nothing there", 20, 20, (None, None, None, 0)), ("see-through half of a picture", 100, 500, (None, None, None, 0)), ("solid half", 400, 500, (0, 0, 255, 255)), ("half see-through stays so", 750, 400, (0, 200, 0, 128)),
                             ("multiply on a colour", 300, 300, (0, 0, 0, 255)), ("multiply on nothing", 200, 300, (255, 0, 0, 255)), ("hidden layer", 500, 720, (None, None, None, 0)), ("round corners: middle", 750, 720, (255, 0, 0, 255)), ("round corners: corner", 793, 677, (None, None, None, 0))]:
        c = rgba(f, x, y)
        check(f"pixel: {name} {c}", len(c) == 4 and all(w is None or abs(a - w) <= 12 for a, w in zip(c, want)))
for i, (fmt, codec) in enumerate((("jpg", "mjpeg"), ("webp", "webp")), 1):
    adb("shell", "am", "force-stop", PKG)
    prefs(photo=i)
    studio(project="ph")
    time.sleep(2)
    tap(r"^Export$")
    f = export()
    r = probe(f)
    ok = r.get("v") == codec
    if ok and i == 1:
        ok = near(rgba(f, 20, 20)[:3], (255, 255, 255), 8)
    check(f"photo as {fmt}", ok)

# ───────────────────────────────────────────── the tools, by touch
adb("shell", "am", "force-stop", PKG)
prefs(photo=0)
studio("art0.jpg", kind="photo")
time.sleep(4)
check("photo opens", find(r"^Layers$", 20) and not find(r"^Start with a photo$", 0))
shot("photo_open")
for n in ("Filters", "Adjust", "Colours", "Curves", "Canvas", "Collage"):
    check(f"{n} panel", tool(n))
    time.sleep(1)
    if n == "Colours":
        tap(r"^Blue tones$", 3)
    if n == "Curves":
        c = box("Curve")
        print("curve box", c, flush=True)
        if c:
            swipe(c[0] + (c[2] - c[0]) * .73, c[1] + (c[3] - c[1]) * .3, c[0] + (c[2] - c[0]) * .73, c[1] + (c[3] - c[1]) * .12)
    shot(f"photo_{n.lower()}")
    if n == "Curves":
        c = box("Curve")
        touch(c[0] + (c[2] - c[0]) * .5, c[1] + (c[3] - c[1]) * .3)
        swipe(c[0] + (c[2] - c[0]) * .5, c[1] + (c[3] - c[1]) * .5, c[0] + (c[2] - c[0]) * .5, c[1] + (c[3] - c[1]) * .2, 1500)
        shot("photo_curves_2")
        check("curves reset", tap(r"^Reset curves$"))
    tap(rf"^Apply {n.lower()}$")
st = box("Preview")
touch((st[0] + st[2]) / 2, (st[1] + st[3]) / 2)
check("tapping the photo selects it", find(r"^Done with this item$", 5))
shot("photo_selected")
check("cut out opens", tool("Cut out") and find(r"^Find the subject$", 20))
shot("cut_open")
tap(r"^Find the subject$")
time.sleep(2)
shot("cut_finding")
for _ in range(20):
    t = [t for t, _, _ in nodes()]
    if not any("Looking" in x or "Getting" in x for x in t):
        break
    time.sleep(4)
if find(r"still downloading", 1):
    time.sleep(60)
    tap(r"^Find the subject$")
    time.sleep(70)
print("cut-out says:", [t for t, _, _ in nodes() if len(t) > 25], flush=True)
shot("cut_subject")
v = box("Picture")
cx, cy = (v[0] + v[2]) / 2, (v[1] + v[3]) / 2
swipe(v[0] + 40, cy - 100, v[2] - 40, cy - 100, 900)
shot("cut_brushed")
tap(r"^Wand$")
touch(cx, cy + 120)
time.sleep(2)
shot("cut_wand")
tap(r"^Done$")
check("cut-out comes back", find(r"^Done with this item$", 40))
time.sleep(2)
shot("cut_done")
check("retouch opens", tool("Retouch") and find(r"^Remove$", 20))
v = box("Picture")
swipe(v[0] + (v[2] - v[0]) * .3, cy + 200, v[0] + (v[2] - v[0]) * .45, cy + 200, 700)
time.sleep(4)
shot("retouch_removed")
tap(r"^Pixelate$")
swipe(v[0] + (v[2] - v[0]) * .55, cy - 60, v[0] + (v[2] - v[0]) * .75, cy - 40, 700)
shot("retouch_pixelate")
tap(r"^Done$")
check("retouch comes back", find(r"^Done with this item$", 40))
time.sleep(1)
for n in ("Frame", "Blend", "Effects"):
    check(f"{n} panel", tool(n))
    if n == "Frame":
        c = box("Shadow") or box("Border")
    shot(f"photo_{n.lower()}")
    tap(rf"^Apply {n.lower()}$")
tap(r"^Done with this item$")
check("draw opens", tool("Draw") and find(r"^Neon$", 20))
tap(r"^Neon$")
v = box("Picture")
swipe(v[0] + 200, cy, v[2] - 200, cy - 200, 700)
tap(r"^Arrow$")
swipe(v[0] + 250, cy + 250, v[2] - 300, cy + 100, 700)
shot("draw")
tap(r"^Done$")
check("drawing becomes a layer", find(r"^Done with this item$", 30))
time.sleep(1.5)
shot("draw_done")
tap(r"^Layers$")
time.sleep(1)
shot("layers_panel")
check("layers can be hidden", tap(r"^Hide layer$") and find(r"^Show layer$", 4))
tap(r"^Apply layers$")
tap(r"^Export$")
f = export()
r = probe(f)
if f:
    shutil.copy(f, "shots/zz_photo.png")
    d = subprocess.run(["ffmpeg", "-v", "error", "-i", f, "-vf", "format=rgba,alphaextract,scale=32:32", "-frames:v", "1", "-f", "rawvideo", "-pix_fmt", "gray", "-"], capture_output=True).stdout
    check(f"cut-out is see-through in the file ({min(d)}..{max(d)})", min(d) < 20 and max(d) > 200)
    c = [rgba(f, *q)[3] for q in ((20, 60), (20, 100), (100, 250), (460, 250))]
    check(f"the wand took the sky and left the hills {c}", c[0] < 20 and c[1] < 20 and c[2] > 240 and c[3] > 240)
adb("shell", "am", "force-stop", PKG)
studio("art0.jpg", "art1.jpg", "art2.jpg", kind="photo")
check("several photos make a collage", find(r"^Space between$", 30))
time.sleep(2)
shot("collage")

# ───────────────────────────────────────────── sound
snd = lambda f, a, **k: dict(id=k.pop("id", f), name=f, path=at("au", f), start=int(a * S), srcDur=6 * S, **{"in": k.pop("i", 0), "out": k.pop("o", 3 * S)}, **k)
project("au", ["a.mp3", "b.mp3"], dict(name="Mixdown", kind="audio", sounds=[
    snd("a.mp3", 0, tone=[0, 0, 0, 12, 0, 0]),                      # 0..3, an octave up
    snd("b.mp3", 3, tone=[0, 0, 0, 0, 0, -1]),                       # 3..6, left only
    snd("a.mp3", 6, id="fade", fadeIn=2 * S, fadeOut=S, speed=1.5),  # 6..8
]))
adb("shell", "am", "force-stop", PKG)
prefs(audioFormat="flac")
studio(project="au")
check("sound project opens", find(r"^0:08\.0$", 20))
tap(r"^Play$")
time.sleep(2)
shot("sound_playing")
tap(r"^Pause$", 3)
check("sound plays without a picture", (clock()[0] or 0) > .8)
tap(r"^Go to start$")
check("sound can be picked", tool("Edit") and find(r"^Done with this item$", 4))
shot("sound_selected")
check("tone panel", tool("Sound") and find(r"^More bass$", 4))
shot("sound_tone")
tap(r"^Cancel pitch and tone$")
tap(r"^Volume$")
shot("sound_volume")
tap(r"^Cancel volume$")
tap(r"^Export$")
time.sleep(1)
shot("sound_export")
f = export()
r = probe(f)
check("sound as FLAC", r.get("a") == "flac" and abs(r["dur"] - 8) < .1)
if f:
    for name, t, want in [("octave up", 1.2, 1000), ("one side", 4.5, 800), ("faster, same pitch", 7.0, 500)]:
        hz = pitch(f, t, .4)
        check(f"sound: {name} {hz:.0f} Hz", abs(hz - want) < 14)

    def level(t, ch):
        d = subprocess.run(["ffmpeg", "-v", "error", "-ss", str(t), "-t", "0.3", "-i", f, "-ac", "2", "-f", "s16le", "-"], capture_output=True).stdout
        v = struct.unpack(f"<{len(d) // 2}h", d)[ch::2]
        return 20 * math.log10(max(1, math.sqrt(sum(x * x for x in v) / max(1, len(v)))) / 32768)
    check(f"balance {level(4.5, 0):.0f} / {level(4.5, 1):.0f} dB", level(4.5, 0) > level(4.5, 1) + 30)
    check(f"fade in {level(6.2, 0):.0f} / {level(7.1, 0):.0f} dB", level(6.2, 0) < level(7.1, 0) - 8 and level(7.85, 0) < level(7.1, 0) - 8)
tool("Edit")
for n in ("Remove background noise", "Even out the volume", "Remove the singer", "Play backwards"):
    tool("Clean up")
    if n == "Remove background noise":
        shot("sound_clean")
    check(n, tap(rf"^{n}$") and find(r"^Done\. Undo", 40))
    time.sleep(3)

# ───────────────────────────────────────────── GIF
adb("shell", "am", "force-stop", PKG)
prefs(gifSize=240, gifFps=10, colors=64)
adb("shell", "am", "start", "-n", f"{PKG}/.StudioActivity", "-f", "0x10008000", "--ez", "gif", "true", "--esal", "uris", f"file://{BASE}/cache/t/clip.mp4")
find(r"^0:04\.0$", 40)
time.sleep(2)
tap(r"^Export$")
time.sleep(1)
shot("gif_sheet")
f = export()
r = probe(f)
check("GIF", r.get("v") == "gif" and r.get("h") == 240 and r.get("fps") == "10/1" and abs(r["dur"] - 4) < .3)

# ───────────────────────────────────────────── tablets
adb("shell", "am", "force-stop", PKG)
adb("shell", "wm", "size", "1600x2560")
adb("shell", "wm", "density", "320")
time.sleep(4)
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
time.sleep(5)
tap(r"^Editor tab$")
time.sleep(2)
shot("tablet_editor_tab")
studio(project="ph")
time.sleep(4)
check("tablet: photo tools stay open", find(r"^Transparent$", 5))
shot("tablet_photo")
studio(project="au")
time.sleep(3)
tap(r"^Edit$")
time.sleep(1)
shot("tablet_sound")
adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
adb("shell", "settings", "put", "system", "user_rotation", "1")
time.sleep(3)
studio(project="ph")
time.sleep(4)
shot("tablet_photo_landscape")
adb("shell", "settings", "put", "system", "user_rotation", "0")
time.sleep(4)
check("tablet: turning it keeps the editor open", find(r"^Transparent$", 5))
shot("tablet_photo_turned_back")
back()
time.sleep(3)
check("leaving saves a cover picture", "cover.jpg" in adb("shell", "ls", f"{BASE}/no_backup/projects/ph/"))
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
time.sleep(3)
tap(r"^Editor tab$")
time.sleep(2)
shot("tablet_projects")
adb("shell", "wm", "size", "720x1280")
time.sleep(3)
studio(project="ph")
time.sleep(4)
shot("small_photo")
adb("shell", "settings", "put", "system", "user_rotation", "1")
time.sleep(4)
shot("small_photo_landscape")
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
