"""Drives the downloader on an emulator like a person would and saves screenshots to ./shots."""
from drive import *
import drive

adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
adb("logcat", "-c")
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
launch()
shot("first_start")
for _ in range(60):
    if find(r"^Downloads$", 1) and not find(r"^Getting ready", 0):
        break
    time.sleep(2)
ok = check("engine starts", find(r"Nothing downloaded yet", 5))
shot("home_empty")
if not ok:
    open("shots/log.txt", "w").write(adb("logcat", "-d")[-400000:])
    sys.exit(1)

# ── look at the home sheets
check("quality sheet", tap(r"^Quality$") and find(r"^1080p$", 5))
shot("sheet_quality")
tap(r"^1080p$")
check("quality changed", find(r"^1080p, MP4$", 5))
tap(r"^Audio$")
check("audio mode", find(r"^MP3$", 5))
tap(r"^Video$")
tap(r"^Quality$")
tap(r"^Best$")

# ── options, with yt-dlp updated first like the app advises
tap(r"^Options$")
shot("options")
check("update group opens", group("Updates and about"))
shot("options_about")
check("update yt-dlp (or say why not)", tap(r"^Update yt-dlp$", 3) and find(r"updated to|already up to date|limits how often", 120))
for g in ("Video", "Audio", "Saving files", "Speed and network", "Accent colour"):
    launch("MainActivity")
    tap(r"^Options$")
    check("options: " + g, group(g))
    time.sleep(1)
    shot("options_" + g.replace(" ", "_"))
    back()

# ── a site that wants a login
share("https://www.instagram.com/reel/DAbCdEfGhIj/")
shot("share_sheet")
tap(r"^Video$")
got = find(r"wants you to sign in|No video found|isn't available|refused|blocked|slow down|pdate", 120)
print("instagram said:", got)
shot("problem_dialog")
check("problem sheet explains the failure", got)
tap(r"^How to fix$", 1)
check("sheet offers sign-in", find(r"^Sign in to Instagram$", 5))
tap(r"^Sign in to Instagram$")
check("sign-in page opens", find(r"instagram\.com", 30))
time.sleep(12)
shot("login_page")
if find(r"didn't load|refused this connection|has a problem right now", 2):     # Instagram refuses data-centre networks
    check("refusal is explained in the app", not find(r"ERR_|Webpage not available", 0))
    print("instagram login page refused this network", flush=True)
    tap(r"^Close$")
else:
    tap(r"^I'm signed in$")
    check("warns when not signed in", find(r"Not signed in yet", 10))
    shot("not_signed_in")
    check("no pointless save for Instagram", not find(r"^Save anyway$", 0))
    tap(r"^Not now$")

# ── a public Instagram post, no login: read through the built-in browser
for u in ("https://www.instagram.com/p/aye83DjauH/",):
    launch()
    share(u)
    tap(r"^Video$")
    code = u.split("/")[4]
    got = None
    for _ in range(45):
        ns = [t for t, _, _ in nodes()]
        if "Open" in ns or any(re.search("How to fix|Sign in$|Technical details", t) for t in ns if code) and not any(re.search("Starting|Reading", t) for t in ns):
            got = [t for t in ns if re.search("Instagram|MP4|sign in|available|slow", t)]
            break
        time.sleep(2)
    print("public instagram post", code, "->", got, flush=True)
    check("public Instagram post downloads without a login", find(r"^Video by naomipq$", 1))
    shot("instagram_public_" + code)
    if find(r"Technical details", 1):
        tap(r"Technical details")
        shot("instagram_details_" + code)
        back()

# ── a complete sign-in on a public practice site (its demo account is printed on the page)
share("https://the-internet.herokuapp.com/login")
tap(r"^Video$")
check("practice link fails with advice", find(r"^How to fix$", 90))
if find(r"Technical details", 2):
    back()
swipe_up()
check("open item menu", tap(r"herokuapp", 5))
shot("item_sheet_error")
check("menu offers sign-in", tap(r"^Sign in to herokuapp"))
check("practice login page shows", find(r"^Login Page$", 40))
for k, word in enumerate(("tomsmith", "SuperSecretPassword\\!")):
    boxes = [b for t, b, c in nodes() if c.endswith("EditText")]     # look again: the keyboard moves the page
    if len(boxes) > k:
        b = boxes[k]
        adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
        time.sleep(2)
        adb("shell", "input", "text", word)
        time.sleep(1)
adb("shell", "input", "keyevent", "66")
check("signed in on the site", find(r"Secure Area", 25))
shot("practice_signed_in")
tap(r"^I'm signed in$|^Save login$")
check("app confirms sign-in", find(r"Signed in to herokuapp|downloading|How to fix", 20))
time.sleep(12)

# ── undo
check("remove an item", tap(r"herokuapp", 5) and tap(r"^Remove from the list$"))
shot("undo")
check("undo brings it back", tap(r"^Undo$", 4) and find(r"herokuapp", 5))

# ── download a real video, then crop it
launch()
swipe_up(.35, .85)
tap(r"Paste a link")
adb("shell", "input", "text", "https://www.w3schools.com/html/mov_bbb.mp4")
time.sleep(1)
shot("link_typed")
check("download button", tap(r"^Download$", 5))
check("download finishes", find(r"^mov_bbb$", 60) and find(r"^MP4, best quality, 77", 120))
time.sleep(2)
shot("downloaded")
check("item menu", tap(r"mov_bbb", 5))
shot("item_sheet_done")
check("edit entry in menu", tap(r"^Convert or tag$"))
check("video loads in editor", find(r"^Makes MP3, 0:10", 60))
time.sleep(8)
shot("editor_trim")
tap(r"^Cut out a middle part$")
check("middle cut", find(r"^Remove from$", 5))
shot("editor_cut")
tap(r"^Reset$")
tap(r"^Adjust$")
shot("editor_adjust")
tap(r"^Format$")
shot("editor_format")
tap(r"^Convert to$")
shot("editor_format_sheet")
back()
tap(r"^Tags$")
shot("editor_tags")
tap(r"^Files$")
shot("editor_files")
check("open crop", tap(r"^Crop$"))
time.sleep(4)
shot("crop_free")
check("pick 9:16", tap(r"^9:16$"))
shot("crop_9_16")
print("size shown:", find(r"^\d+ × \d+", 5))
f = find(r"^16:9$", 3)
if f:
    y = str(f[1][1])
    adb("shell", "input", "swipe", "900", y, "150", y, "300")
    time.sleep(1)
if tap(r"^Custom$", 3):
    shot("crop_custom")
    back()
tap(r"^Done$")
check("switched to video, size shown", find(r"^Makes MP4, .* × ", 10))
time.sleep(3)
tap(r"^Trim$")
shot("editor_cropped")
check("convert", tap(r"^Convert$"))
time.sleep(.3)
shot("converting")
check("crop saved", find(r"^Saved$", 120))
shot("converted")
back()

# ── a slow conversion, to see the picture fill with colour
tap(r"^Format$")
tap(r"^Convert to$")
tap(r"^WebM")
tap(r"^Height$")
tap(r"^2160p")
spot = find(r"^Convert$", 5)[1]
running = lambda: "libffmpeg" in adb("shell", "ps", "-A")
tap(r"^Convert$")
time.sleep(6)
shot("converting_slow")
was = running()                     # the screen redraws all the time here, so the button is pressed by position and the process is watched
adb("shell", "input", "tap", str((spot[0] + spot[2]) // 2), str((spot[1] + spot[3]) // 2))
end = time.time() + 25                # a busy emulator can need a while to let go of a 4K picture
while time.time() < end and running(): time.sleep(1)
print("ffmpeg before / after Stop:", was, running(), flush=True)
check("stop converting", was and not running() and find(r"^Convert$", 15) and not find(r"^Saved$", 1))
shot("stopped")
adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
adb("shell", "settings", "put", "system", "user_rotation", "1")
time.sleep(4)
shot("editor_sideways")
adb("shell", "settings", "put", "system", "user_rotation", "0")
time.sleep(3)
back()
adb("shell", "mkdir", "-p", "/sdcard/x")
print("files:", adb("shell", "ls", "/sdcard/Download/yt-dlp\\ Studio/"))
os.makedirs("out", exist_ok=True)
print(adb("pull", "/sdcard/Download/yt-dlp Studio", "out"))

# ── offline and back
adb("shell", "svc", "wifi", "disable")
adb("shell", "svc", "data", "disable")
time.sleep(4)
launch()
check("offline banner", find(r"^You're offline", 15))
share("https://www.w3schools.com/html/movie.mp4")
tap(r"^Video$")
check("download waits for a connection", find(r"^Waiting for a connection$", 15))
shot("offline")
adb("shell", "svc", "wifi", "enable")
adb("shell", "svc", "data", "enable")
check("continues by itself", find(r"^movie$", 90) and not find(r"^You're offline", 0))
time.sleep(5)
shot("online_again")

# ── format and playlist pickers, and a download caught in the act
share("https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8")
tap(r"^Choose a format$")
check("format picker", find(r"^Best match for my options$", 90))
shot("formats")
back()
share("https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8")
tap(r"^Video$")
for i in range(4):                   # the list redraws too often to be read as text here, so look at pictures
    time.sleep(2.5)
    shot(f"downloading_{i}")
check("adaptive download finishes", find(r"^MP4, best quality, .*[GM]B$", 120))
share("https://feeds.simplecast.com/54nAGcIl")
tap(r"^Choose a format$")
check("playlist picker", find(r"^Download all \d+$", 120))
ns = [b for t, b, _ in nodes() if re.match(r"\d+:\d\d", t)]
for b in ns[:2]:
    adb("shell", "input", "tap", "300", str((b[1] + b[3]) // 2))
    time.sleep(1)
check("playlist counts ticks", find(r"^Download 2 items$", 5))
shot("playlist")
back()

# ── saved logins screen
adb("shell", "am", "force-stop", PKG)
launch()
time.sleep(3)
check("no old-error popup on launch", not find(r"Technical details", 3))
tap(r"^Options$")
check("logins group", group("Website logins"))
check("saved login listed", find(r"^herokuapp.com$", 3))
shot("logins")
adb("root")
time.sleep(4)
jar = adb("shell", "cat", f"/data/data/{PKG}/no_backup/logins/herokuapp.com.txt")
check("session cookie captured", "rack.session" in jar and jar.startswith("# Netscape"))
check("no cookie copies left behind", ".cookies" not in adb("shell", "ls", f"/data/data/{PKG}/no_backup/work"))
while tap(r"^Sign out$", 3):
    pass
check("sign out works", find(r"^No saved logins$", 8))
check("sign-out deletes the file", "herokuapp" not in adb("shell", "ls", f"/data/data/{PKG}/no_backup/logins"))

# ── every state a download can be in, by writing the saved queue directly
def job(i, title, status, pct=0, size="", err="", mode="video"):
    return dict(id=f"demo{i}", url=f"https://www.youtube.com/watch?v=demo000000{i}", title=title, status=status, progress=pct, size=size, error=err,
                thumb="", opts=dict(mode=mode, quality="1080p"), outputs=[[title, "content://x/1", "video/mp4"]] if status in ("DONE", "PARTIAL") else [])
import json, html
jobs = [job(0, "Sunrise hike above the clouds, full route with map", "DONE", 100, "412 MB"),
        job(1, "Sailing across the bay in light wind", "PAUSED", 63),
        job(2, "City at night, four hours of rain sounds", "ERROR", 0, "", "ERROR: [youtube] demo: Sign in to confirm your age. This video may be inappropriate for some users. Use --cookies"),
        job(3, "Spring walk", "DONE", 100, "8.4 MB", mode="audio"),
        job(4, "Evening on the coast, episodes 1 to 12", "PARTIAL", 100, "1.9 GB", "ERROR: item 7 unavailable")]
adb("shell", "am", "force-stop", PKG)
xml = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map><string name=\"jobs\">" + html.escape(json.dumps(jobs)) + "</string></map>"
open("studio.xml", "w").write(xml)
base = f"/data/data/{PKG}"
own = adb("shell", "stat", "-c", "%u:%g", base).strip()
adb("push", "studio.xml", f"{base}/shared_prefs/studio.xml")
adb("shell", "mkdir", "-p", f"{base}/cache/thumbs")
for i in range(5):
    adb("push", f"ci/art/{i}.jpg", f"{base}/cache/thumbs/demo{i}.jpg")
adb("shell", "chown", "-R", own, f"{base}/shared_prefs", f"{base}/cache/thumbs")
adb("shell", "restorecon", "-R", base)
launch()
time.sleep(4)
check("saved queue loads", find(r"Sailing across", 10))
shot("queue_states")
swipe_up()
shot("queue_states_2")
tap(r"^Queue actions$")
shot("queue_sheet")
back()
tap(r"City at night")
tap(r"^What went wrong$")
shot("problem_login")
back()
launch()
swipe_up(.35, .85)
swipe_up(.7, .4)
check("missing file explained", tap_row(r"^Sunrise", r"^Open$") and find(r"isn't there any more", 8))
shot("missing_file")
back()
adb("shell", "am", "crash", PKG)
time.sleep(3)
launch()
check("recovers after a crash", find(r"closed unexpectedly", 12))
shot("after_crash")
back()
adb("logcat", "-b", "crash", "-c")        # that one was on purpose
adb("shell", "settings", "put", "system", "font_scale", "1.3")
time.sleep(2)
launch()
shot("bigtext_home")
tap(r"^Queue actions$")
shot("bigtext_sheet")
back()
tap(r"^Options$")
shot("bigtext_options")
back()
launch("EditorActivity", "--esal", "uris", "file:///sdcard/Download/yt-dlp\\ Studio/mov_bbb.mp4")
time.sleep(8)
shot("bigtext_editor")
back()
adb("shell", "settings", "put", "system", "font_scale", "1.0")
# small, short phone
adb("shell", "wm", "size", "720x1280")
adb("shell", "wm", "density", "320")
time.sleep(3)
launch()
shot("small_home")
launch("EditorActivity", "--esal", "uris", f"file:///sdcard/Download/yt-dlp\\ Studio/mov_bbb.mp4")
time.sleep(8)
shot("small_editor")
tap(r"^Adjust$")
shot("small_editor_adjust")
adb("shell", "wm", "size", "reset")
adb("shell", "wm", "density", "reset")

crash = adb("logcat", "-d", "-b", "crash")
check("no crashes", PKG not in crash)
open("shots/crash.txt", "w").write(crash)
open("shots/log.txt", "w").write(adb("logcat", "-d")[-400000:])
bad = [r for r in results if not r[1]]
print(f"\n{len(results) - len(bad)}/{len(results)} passed")
sys.exit(1 if bad else 0)
