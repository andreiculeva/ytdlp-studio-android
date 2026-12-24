"""Tests stickers: makes packs by touch, reads them the way WhatsApp does, and measures every file against its rules."""
import io, shutil
from media import *
from PIL import Image

for i, f in enumerate(sorted(os.listdir("ci/art"))[:3]):
    shutil.copy(f"ci/art/{f}", f"media/art{i}.jpg")
png("media/half.png", 400, 200, lambda x, y: (0, 90, 255, 255 if x >= 200 else 0))
H = ["-pix_fmt", "yuv420p", "-c:v", "libx264", "-c:a", "aac", "-shortest"]
ff("-f", "lavfi", "-i", "testsrc2=s=1280x720:r=30:d=4", *tone(500, 4), *H, "media/clip.mp4")
ff("-f", "lavfi", "-i", "mandelbrot=s=1080x1080:r=30", "-t", "14", *tone(700, 14), *H, "media/busy.mp4")
ff("-f", "lavfi", "-i", "color=red:s=640x360:r=30:d=40", "-f", "lavfi", "-i", "aevalsrc='.4*sin(2*PI*(400+100*floor(t/5))*t)':s=44100:d=40",
   "-f", "lavfi", "-i", "color=white:s=40x40:r=30:d=40", "-filter_complex", "[0]hue=H='2*PI*floor(t/5)/8'[a];[a][2]overlay=x='mod(t*60,600)':y=300[v]", "-map", "[v]", "-map", "1:a", *H, "media/parts.mp4")          # another colour and tone every five seconds
ff(*tone(900, 12), "-ac", "2", "-b:a", "192k", "media/song.mp3")
g = []
for i in range(10):                                              # a red ball crossing nothing
    im = Image.new("RGBA", (300, 300), (0, 0, 0, 0))
    im.paste((255, 40, 40, 255), (20 + i * 20, 100, 100 + i * 20, 180))
    g.append(im)
g[0].save("media/ball.gif", save_all=True, append_images=g[1:], duration=100, loop=0, disposal=2)
g[0].resize((512, 512)).save("media/ready.webp", save_all=True, append_images=[x.resize((512, 512)) for x in g[1:]], duration=100, quality=80)
begin()
D = dens()
W, Hh = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
AU = "content://com.ytdlpstudio.stickers"


def packs():
    return [x.strip() for x in adb("shell", "ls", f"{BASE}/no_backup/stickers").split() if x.strip().startswith("p")]


def pack(id):
    try:
        return json.loads(adb("shell", "cat", f"{BASE}/no_backup/stickers/{id}/pack.json"))
    except ValueError:
        return {"stickers": []}


def rows(path):
    """What the provider answers, as dictionaries."""
    out = []
    for l in adb("shell", "content", "query", "--uri", f"{AU}/{path}").splitlines():
        if l.startswith("Row:"):
            out.append(dict(p.split("=", 1) for p in re.split(r", (?=[a-z_]+=)", l.split(" ", 2)[2])))
    return out


def asset(id, name):
    return subprocess.run(["adb", "exec-out", "content", "read", "--uri", f"{AU}/stickers_asset/{id}/{name}"], capture_output=True).stdout


def open_pack(id, *files, add=False):
    a = ["shell", "am", "start", "-n", f"{PKG}/.PackActivity", "--es", "pack", id]
    if files:
        a += ["--esal", "uris", ",".join(f"file://{BASE}/cache/t/{f}" for f in files)]
    if add:
        a += ["--ez", "add", "true"]
    adb(*a)
    time.sleep(3)


def valid(id, moving=None):
    """Every rule WhatsApp's own checker has."""
    m = rows(f"metadata/{id}")
    if len(m) != 1:
        return "no pack"
    m = m[0]
    mov = m["animated_sticker_pack"] == "1"
    if moving is not None and mov != moving:
        return f"moving is {mov}"
    tray = asset(id, m["sticker_pack_icon"])
    t = Image.open(io.BytesIO(tray))
    if len(tray) > 50 * 1024 or t.size != (96, 96):
        return "tray"
    for i, s in enumerate(rows(f"stickers/{id}")):
        d = asset(id, s["sticker_file_name"])
        im = Image.open(io.BytesIO(d))
        n = getattr(im, "n_frames", 1)
        ms = 0
        if not im.convert("RGBA").getchannel("A").getbbox():
            return f"{i}: starts empty"
        for k in range(n):
            im.seek(k)
            im.load()
            if n > 1:
                if im.info["duration"] < 8:
                    return f"{i}: short frame"
                ms += im.info["duration"]
        print(f"   sticker {i}: {im.size} {n} pictures {ms} ms {len(d) // 1024} KB, {s}", flush=True)
        if im.size != (512, 512) or len(d) > (500 if mov else 100) * 1024 or (n > 1) != mov or ms > 10000 or not s["sticker_emoji"]:
            return f"{i}: against the rules"
        snd = s.get("sticker_sound_file_name", "NULL")
        if snd not in ("NULL", ""):
            o = asset(id, snd)
            open("out/s.opus", "wb").write(o)
            q = probe("out/s.opus")
            if len(o) > 256 * 1024 or q.get("a") != "opus" or not 0 < q["dur"] <= 10 or o[:4] != b"OggS" or o[28:36] != b"OpusHead":
                return f"{i}: sound"
    return "ok"


def wait_for(n, id, limit=240):
    end = time.time() + limit
    while time.time() < end:
        if len(pack(id)["stickers"]) >= n:
            return True
        if find(r"^That didn't work$", 0):
            print("   ", [t for t, _, _ in nodes()][:12], flush=True)
            return False
        time.sleep(3)
    return False


# ───────────────────────────────────────────── the tab
check("stickers tab", tap(r"^Stickers tab$") and find(r"^Make your own stickers$", 8))
shot("tab_empty")
tap(r"^Make a sticker$")
check("choices for a new sticker", find(r"^Photos, videos or GIFs$", 8))
shot("new_sticker")
back()
P = packs()[0]
check("a first pack is there", len(packs()) == 1 and pack(P)["name"] == "My stickers")
shot("pack_empty")

# ───────────────────────────────────────────── a pack of still pictures
open_pack(P, "art0.jpg", "half.png", "art1.jpg")
check("options for several", find(r"^3 new stickers$", 8))
shot("options_several")
tap(r"^Make sticker$")
check("three stickers made", wait_for(3, P) and find(r"3 stickers added", 10))
time.sleep(2)
shot("pack_still")
check(f"still pack keeps the rules: {valid(P, False)}", valid(P, False) == "ok")
r = rows(f"stickers/{P}")
im = Image.open(io.BytesIO(asset(P, r[1]["sticker_file_name"]))).convert("RGBA")
im.save("shots/zz_half.png")
check(f"see-through stays, content fills the sticker {im.getpixel((4, 4))} {im.getpixel((256, 256))}", im.getpixel((4, 4))[3] == 0 and near(im.getpixel((256, 256))[:3], (0, 90, 255), 14) and im.getpixel((20, 256))[3] > 200)

# ───────────────────────────────────────────── WhatsApp's side
check("nobody else can read the packs", "Permission Denial" in subprocess.run(["adb", "shell", "su", "2000", "content", "query", "--uri", f"{AU}/metadata"], capture_output=True, text=True).stdout + subprocess.run(["adb", "shell", "su", "2000", "content", "query", "--uri", f"{AU}/metadata"], capture_output=True, text=True).stderr)
bad = subprocess.run(["adb", "exec-out", "content", "read", "--uri", f"{AU}/stickers_asset/{P}/pack.json"], capture_output=True)
check("only stickers can be read", b'"id"' not in bad.stdout)
adb("logcat", "-c")
check("ready for WhatsApp", find(r"^Ready for WhatsApp", 10) and tap(r"^Add to WhatsApp$"))
time.sleep(4)
shot("added")
log = adb("logcat", "-d", "-s", "StandIn")
check("WhatsApp took it", "added 3 stickers" in log and "moving 0" in log)
check("the app knows", find(r"^In WhatsApp$", 8))

# ───────────────────────────────────────────── moving ones join: video with sound, GIF, ready-made
v0 = rows(f"metadata/{P}")[0]["image_data_version"]
open_pack(P, "clip.mp4", "ball.gif", "ready.webp")
tap(r"^Make sticker$")
check("moving stickers made", wait_for(6, P))
time.sleep(2)
shot("pack_moving")
check(f"mixed pack keeps the rules: {valid(P, True)}", valid(P, True) == "ok")
check("WhatsApp is told about changes", int(rows(f"metadata/{P}")[0]["image_data_version"]) > int(v0))
r = rows(f"stickers/{P}")
s = pack(P)["stickers"]
check("the video kept its sound, the others have none", r[3]["sticker_sound_file_name"].endswith(".opus") and all(x["sticker_sound_file_name"] == "NULL" for i, x in enumerate(r) if i != 3))
open("out/v.opus", "wb").write(asset(P, r[3]["sticker_sound_file_name"]))
hz = pitch("out/v.opus", 1.0, .5)
check(f"it's the right sound, {hz:.0f} Hz", abs(hz - 500) < 12)
im = Image.open(io.BytesIO(asset(P, r[3]["sticker_file_name"])))
check(f"video sticker is long and smooth enough: {im.n_frames} pictures", im.n_frames >= 30 and 3800 <= s[3]["ms"] <= 4100)
im = Image.open(io.BytesIO(asset(P, r[4]["sticker_file_name"])))
xs = []
for k in range(im.n_frames):
    im.seek(k)
    a = im.convert("RGBA").getchannel("A").point(lambda v: 255 if v > 128 else 0)
    xs.append(a.getbbox()[0])
    small = im.convert("RGBA").getchannel("A").point(lambda v: 255 if v > 16 else 0).getbbox()
    clean = (clean if k else True) and small[2] - small[0] < 190           # nothing of an earlier picture is left behind
check(f"the GIF moves and stays see-through {xs}", xs == sorted(xs) and xs[-1] - xs[0] > 150 and clean and im.convert("RGBA").getpixel((5, 5))[3] == 0)
check("a ready-made sticker isn't squeezed again", s[5]["moves"] and s[5]["bytes"] <= os.path.getsize("media/ready.webp") + 64)

# ───────────────────────────────────────────── which part of a longer video?
def secs(t):
    m, s = t.split(":")
    return int(m) * 60 + float(s)


def part():
    """The chosen start and length, as shown."""
    ts = [t for t, _, _ in nodes()]
    s, l = [t for t in ts if re.match(r"^\d+:\d\d\.\d$", t)], [t for t in ts if re.match(r"^\d+\.\d s$", t)]
    return (secs(s[0]), float(l[0].split()[0])) if s and l else (None, None)


def swipe(x0, y0, x1, y1, ms=900):
    adb("shell", "input", "swipe", *[str(int(v)) for v in (x0, y0, x1, y1, ms)])
    time.sleep(1.5)


def picture():
    return Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("RGB")


def moved(area, wait=1.2):
    a = picture().crop(area)
    time.sleep(wait)
    return a.tobytes() != picture().crop(area).tobytes()


def temps():
    return [x for x in adb("shell", "ls", f"{BASE}/no_backup/projects").split() if x.startswith("tmp")]


time.sleep(4)
open_pack(P, "parts.mp4")
check("asks which part of a video", find(r"^Which part\?$", 40))
time.sleep(4)
shot("part")
check(f"ten seconds from the start to begin with {part()}", part() == (0.0, 10.0))
v = box("Part to use")
stage = box("Pause")
area = (stage[0] + 20, stage[1] + 20, stage[2] - 20, stage[3] - 20)
check("it plays", moved(area))
time.sleep(11)
check("and starts over at the end", moved(area) and box("Pause"))
tap(r"^Pause$")
check("tap to pause", box("Play") and not moved(area))
shot("part_paused")
tap(r"^Play$")
touch((v[0] + v[2]) / 2, v[3] - 33 * D)                         # the small strip of the whole video
s0, l0 = part()
check(f"jumps along the whole video {s0}", 13.5 <= s0 <= 16.5 and l0 == 10)
mid = v[1] + 40 * D
cx = (v[0] + v[2]) / 2
swipe(cx, mid, cx - 80 * D, mid)
s1, l1 = part()
check(f"dragging the strip moves on {s0} to {s1}", s1 > s0 + 1 and l1 == 10)
swipe(v[2] - 27 * D, mid, v[2] - 27 * D - 90 * D, mid)
s2, l2 = part()
check(f"the right end makes it shorter {s2} {l2}", s2 == s1 and 5 < l2 < 9.5)
time.sleep(1)
shot("part_shorter")
half = l2 / 10 * (v[2] - v[0] - 68 * D) / 2                     # the part is in the middle again
swipe(cx - half - 7 * D, mid, cx - half - 7 * D + 40 * D, mid)
s3, l3 = part()
check(f"the left end moves the start only {s3} {l3}", s3 > s2 + .5 and abs(s3 + l3 - s2 - l2) < .15)
for _ in range(3):
    tap(r"^Start later$")
b = box("Longer")
swipe((b[0] + b[2]) / 2, (b[1] + b[3]) / 2, (b[0] + b[2]) / 2, (b[1] + b[3]) / 2, 5000)
s4, l4 = part()
check(f"steps, and never over ten seconds {s4} {l4}", abs(s4 - s3 - .3) < .11 and l4 == 10)
adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
adb("shell", "settings", "put", "system", "user_rotation", "1")
time.sleep(4)
shot("part_sideways")
adb("shell", "settings", "put", "system", "user_rotation", "0")
time.sleep(4)
check("turning the phone keeps the choice", part() == (s4, l4))
shot("part_chosen")
tap(r"^Use this part$")
check("then the look", find(r"^Shape$", 15) and find(r"^Keep the sound$", 3))
shot("part_options")
n0 = len(pack(P)["stickers"])
tap(r"^Make sticker$")
check("made from the part", wait_for(n0 + 1, P) and find(r"^Sticker ready$", 20))
shot("part_ready")
s = pack(P)["stickers"][-1]
open("shots/zz_part.webp", "wb").write(asset(P, s["file"]))
im = Image.open("shots/zz_part.webp").convert("RGBA")
got = im.getpixel((256, 200))
want = pixel("media/parts.mp4", s4 + .05, .5, .3)
check(f"ten full seconds, {s['ms']} ms, {s['bytes'] // 1024} KB", s["ms"] == 10000)
check(f"starts with the right picture {got} {want}", near(got[:3], want, 30) and got[3] == 255)
open("out/w.opus", "wb").write(asset(P, s["sound"]))
hz, tell = [], []
for t in (.3, 9.2):
    if int((s4 + t) / 5) == int((s4 + t + .3) / 5):
        hz.append(round(pitch("out/w.opus", t, .3)))
        tell.append(400 + 100 * int((s4 + t) / 5))
check(f"and the right sound {hz} {tell}, {probe('out/w.opus')['dur']} s", hz and all(abs(a - b) < 15 for a, b in zip(hz, tell)) and 9.8 <= probe("out/w.opus")["dur"] <= 10)
check(f"WhatsApp's rules, with ten seconds: {valid(P, True)}", valid(P, True) == "ok")
check("no working copies left", not temps())
print("log:", [l[31:] for l in adb("logcat", "-d", "-s", "Studio").splitlines()][-12:], flush=True)
tap(r"^Open the pack$")
time.sleep(1)
open_pack(P, "parts.mp4", "busy.mp4", "clip.mp4")
check("several long videos: one after the other", find(r"^1 of 2: parts", 60))
shot("part_several")
tap(r"^Next$")
check("the second one", find(r"^2 of 2: busy", 20) and find(r"^Use this part$", 3))
back()
time.sleep(2)
check("cancelling leaves nothing behind", not temps() and len(pack(P)["stickers"]) == n0 + 1)
b = find(rf"^Sticker {n0 + 1}, with sound$", 8)                  # away again, the rest counts on six
touch((b[1][0] + b[1][2]) / 2, (b[1][1] + b[1][3]) / 2)
swipe_up(.85, .5)
tap(r"^Delete$")
time.sleep(6)
check("back to six", len(pack(P)["stickers"]) == 6)

# ───────────────────────────────────────────── one sticker's options
b = find(r"^Sticker 4, with sound$", 8)
check("sound is marked", b)
touch((b[1][0] + b[1][2]) / 2, (b[1][1] + b[1][3]) / 2)
check("a sticker opens", find(r"^Play sound$", 6) and find(r"^Change the sound$", 2))
tap(r"^Play sound$")
shot("sticker_open")
tap(r"^Emoji$")
tap(r"^🔥$")
shot("emoji")
tap(r"^Done$")
check("emoji are kept", "🔥" in pack(P)["stickers"][3]["emoji"])
b = find(r"^Sticker 6$", 8)
touch((b[1][0] + b[1][2]) / 2, (b[1][1] + b[1][3]) / 2)
swipe_up(.85, .5)
tap(r"^Delete$")
time.sleep(1)
check("delete", len(pack(P)["stickers"]) == 5)
check("undo", tap(r"^Undo$", 4) and len(pack(P)["stickers"]) == 6)
# hold and drag the first one to the third place
a, c = find(r"^Sticker 1$", 5)[1], find(r"^Sticker 3$", 5)[1]
first = pack(P)["stickers"][0]["id"]
x0, y0, x1 = (a[0] + a[2]) // 2, (a[1] + a[3]) // 2, (c[0] + c[2]) // 2
adb("shell", "input", "motionevent", "DOWN", str(x0), str(y0))
time.sleep(1)
for k in range(1, 9):
    adb("shell", "input", "motionevent", "MOVE", str(x0 + (x1 - x0) * k // 8), str(y0))
shot("dragging")
adb("shell", "input", "motionevent", "UP", str(x1), str(y0))
time.sleep(1.5)
check("dragging changes the order", [x["id"] for x in pack(P)["stickers"]].index(first) == 2)

# ───────────────────────────────────────────── from the video editor
adb("shell", "am", "start", "-n", f"{PKG}/.StudioActivity", "--es", "kind", "video", "--es", "sticker", P, "--esal", "uris", f"file://{BASE}/cache/t/busy.mp4")
find(r"^0:1[45]\.\d$", 60)
time.sleep(2)
shot("studio")
check("the editor asks for the part too", tap(r"^Sticker$") and find(r"^Which part\?$", 15))
time.sleep(3)
shot("studio_part")
check("the editor makes stickers", tap(r"^Use this part$") and find(r"^Shape$", 15))
shot("options")
tap(r"^Circle$")
tap(r"^White edge$")
time.sleep(1)
shot("options_circle")
tap(r"^Make sticker$")
check("made in the editor", wait_for(7, P) and find(r"^Sticker ready$", 20))
time.sleep(2)
shot("sticker_ready")
s = pack(P)["stickers"][-1]
d = asset(P, s["file"])
im = Image.open(io.BytesIO(d))
im.seek(3)
q = im.convert("RGBA")
q.save("shots/zz_circle.png")
check(f"a busy video fits: {len(d) // 1024} KB, {im.n_frames} pictures, {s['ms']} ms", 250 * 1024 < len(d) <= 500 * 1024 and im.n_frames >= 40 and s["ms"] == 10000 and s["sound"])
check(f"circle with a white edge {q.getpixel((3, 3))} {q.getpixel((256, 12))}", q.getpixel((3, 3))[3] == 0 and min(q.getpixel((256, 12))) > 225 and q.getpixel((256, 256))[3] == 255)
check("back to the pack", tap(r"^Open the pack$") and find(r"^Add sticker$", 10))
time.sleep(2)
check(f"all still within the rules: {valid(P, True)}", valid(P, True) == "ok")
b = find(r"^Sticker 7, with sound$", 8)
touch((b[1][0] + b[1][2]) / 2, (b[1][1] + b[1][3]) / 2)
swipe_up(.85, .5)
check("can be edited again", tap(r"^Edit again$") and find(r"^0:1[45]\.\d$", 30))
tap(r"^Sticker$")
check("the same part as before", find(r"^Which part\?$", 15) and part() == (0.0, 10.0))
tap(r"^Use this part$")
find(r"^Make it again$", 15)
tap(r"^Rounded$")
n0 = pack(P)["version"]
tap(r"^Make sticker$")
check("made again in place", find(r"^Sticker ready$", 200) and len(pack(P)["stickers"]) == 7 and pack(P)["stickers"][-1]["id"] == s["id"] and pack(P)["stickers"][-1]["file"] != s["file"])
tap(r"^Open the pack$")

# ───────────────────────────────────────────── just words
adb("shell", "am", "force-stop", PKG)
open_pack(P, add=True)
tap(r"^Just words$")
find(r"^Add text$", 15)
adb("shell", "input", "text", "Hello")
tap(r"^Add$")
time.sleep(2)
shot("words")
tap(r"^Sticker$")
find(r"^Shape$", 15)
shot("words_options")
tap(r"^Make sticker$")
check("a sticker of words", wait_for(8, P) and find(r"^Sticker ready$", 20))
shot("words_ready")
tap(r"^Open the pack$")

# ───────────────────────────────────────────── sound from a song
adb("push", "media/song.mp3", "/sdcard/Download/song.mp3")
adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file:///sdcard/Download/song.mp3")
time.sleep(3)
b = find(r"^Sticker 1$", 8)
touch((b[1][0] + b[1][2]) / 2, (b[1][1] + b[1][3]) / 2)
tap(r"^Add a sound$")
tap(r"^From a song$")
time.sleep(3)
shot("picker")
if not find(r"^song\.mp3$", 3):
    tap(r"^Show roots$", 3)
    tap(r"^Downloads$", 3)
check("a song can be picked", tap(r"^song\.mp3$", 8) and find(r"^Which part\?$", 20))
shot("which_part")
tap(r"^Use this part$")
check("the sticker has its sound", find(r"^Play sound$", 40) and pack(P)["stickers"][0]["sound"])
open("out/n.opus", "wb").write(asset(P, pack(P)["stickers"][0]["sound"]))
hz = pitch("out/n.opus", 1.0, .5)
check(f"it's the song, {hz:.0f} Hz", abs(hz - 900) < 15 and abs(probe("out/n.opus")["dur"] - 5) < .1)
back()

# ───────────────────────────────────────────── packs as files
time.sleep(1)
tap(r"^Pack options$")
shot("pack_menu")
was = outputs()
tap(r"^Save as a file$")
check("saved as a file", find(r"^Saved to", 40))
new = sorted(outputs() - was)
check(f"pack file {new}", new and new[-1].endswith(".wastickers"))
if new:
    adb("pull", f"/sdcard/Download/yt-dlp Studio/{new[-1]}", "out/p.wastickers")
    push("out/p.wastickers", f"{BASE}/cache/t/p.wastickers")
    fix()
    open_pack(P, "p.wastickers")
    end = time.time() + 120
    while time.time() < end and (len(packs()) < 2 or len(pack([x for x in packs() if x != P][0])["stickers"]) < 8):
        time.sleep(3)
    time.sleep(3)
    check("a pack file opens", len(packs()) == 2 and find(r"^8 stickers, moving", 20))
    Q = [x for x in packs() if x != P][0]
    check(f"the opened pack keeps the rules: {valid(Q, True)}", valid(Q, True) == "ok")
    x, y = pack(P)["stickers"], pack(Q)["stickers"]
    check("sounds and emoji came along", [bool(k["sound"]) for k in x] == [bool(k["sound"]) for k in y] and [k["emoji"] for k in x] == [k["emoji"] for k in y])
    shot("pack_opened")

# ───────────────────────────────────────────── automatic cut-out: needs a download from Google, so either way it must end well
open_pack(P, "art1.jpg")
tap(r"^Cut out the subject$")
tap(r"^Make sticker$")
time.sleep(4)
shot("cutting")
ok = find(r"^(Sticker ready|That didn't work)$", 200)
print("cut-out says:", [t for t, _, _ in nodes() if len(t) > 22], flush=True)
check("cut-out ends well", ok)
shot("cut_out")
tap(r"^(Done|OK)$")

# ───────────────────────────────────────────── the whole tab, tablets, small phone
adb("shell", "am", "force-stop", PKG)
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
time.sleep(4)
tap(r"^Stickers tab$")
time.sleep(2.5)
shot("tab_full")
check("the tab says what's in WhatsApp", find(r"in WhatsApp$", 8))
tap(r"^Editor tab$")
time.sleep(1)
shot("editor_tab")
adb("shell", "wm", "size", "1600x2560")
adb("shell", "wm", "density", "320")
time.sleep(5)
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
time.sleep(3)
tap(r"^Stickers tab$")
time.sleep(2)
shot("tablet_tab")
open_pack(P)
shot("tablet_pack")
open_pack(P, "parts.mp4")
find(r"^Which part\?$", 40)
time.sleep(3)
shot("tablet_part")
back()
adb("shell", "wm", "size", "720x1280")
time.sleep(4)
open_pack(P)
shot("small_pack")
open_pack(P, "parts.mp4")
find(r"^Which part\?$", 40)
time.sleep(3)
shot("small_part")
back()
adb("shell", "wm", "size", "reset")
adb("shell", "wm", "density", "reset")

crash = adb("logcat", "-d", "-b", "crash")
check("no crashes", PKG not in crash)
open("shots/crash.txt", "w").write(crash)
open("shots/log.txt", "w").write(adb("logcat", "-d")[-600000:])
bad = [r for r in results if not r[1]]
print(f"\n{len(results) - len(bad)}/{len(results)} passed")
sys.exit(1 if bad else 0)
