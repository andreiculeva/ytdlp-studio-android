"""Tests the video editor: edits by touch, then measures what it exports."""
from media import *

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

begin()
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
tool("Speed")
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
tool("Filters")
time.sleep(1.5)
shot("panel_filters")
check("filter picked", tap(r"^Vivid$"))
shot("filter_vivid")
tap(r"^Cancel filters$")
tool("Adjust")
shot("panel_adjust")
tap(r"^Apply adjust$")
tool("Volume")
shot("panel_volume")
tap(r"^Apply volume$")
tap(r"^Done with this item$")
tool("Canvas")
check("canvas panel", tap(r"^9:16$"))
time.sleep(1.5)
shot("canvas_9_16")
tap(r"^Apply canvas$")
tool("Text")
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
tool("Style")
shot("panel_text_style")
tap(r"^Bebas$")
time.sleep(1)
shot("text_bebas")
tap(r"^Apply text style$")
tool("Animate")
tap(r"^Pop$")
time.sleep(2)
shot("panel_animate")
tap(r"^Apply animation$")
tap(r"^Done with this item$")
tool("Shapes")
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
for fmt, want in (("hevc", "h264"), ("webm", "vp9"), ("gif", "gif"), ("mkv", "h264"), ("mov", "h264")):
    adb("shell", "am", "force-stop", PKG)
    prefs(format=fmt, size=480, fps=24, quality=0, gifSize=480, gifFps=12)
    studio(project="full")
    find(r"^0:11\.6$", 20)
    tap(r"^Export$")
    r = probe(export())
    check(f"export as {fmt}", r.get("v") == want and abs(r.get("dur", 0) - 11.6) < .4)
for fmt, want in (("mp3", "mp3"), ("wav", "pcm_s16le")):
    adb("shell", "am", "force-stop", PKG)
    prefs(format=fmt, size=480, fps=24, quality=0, gifSize=480, gifFps=12)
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
check("reverse", tool("Reverse") and not find(r"That didn't work", 20))
time.sleep(3)
shot("reversed")
check("freeze", tool("Freeze") and find(r"^0:05\.\d$", 25))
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
tap(r"^Editor tab$")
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
