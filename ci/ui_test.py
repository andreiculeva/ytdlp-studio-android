"""Drives the installed app on an emulator like a person would and saves screenshots to ./shots."""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET

PKG = "com.ytdlpstudio"
os.makedirs("shots", exist_ok=True)
results, n = [], 0


def adb(*a, binary=False, timeout=90):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")


def shot(name):
    global n
    n += 1
    with open(f"shots/{n:02d}_{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", binary=True))


def nodes():
    for _ in range(4):
        adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
        x = adb("shell", "cat", "/sdcard/u.xml")
        try:
            out = []
            for e in ET.fromstring(x[x.index("<?xml"):].strip()).iter("node"):
                b = list(map(int, re.findall(r"-?\d+", e.get("bounds", "0 0 0 0"))))
                if e.get("package") not in (PKG, "com.android.permissioncontroller", "android", "com.android.systemui"):
                    continue
                out.append((e.get("text") or e.get("content-desc") or "", b, e.get("class", "")))
            stuck = [b for t, b, _ in out if t == "Wait"]
            if stuck:                       # another app on the slow emulator froze: dismiss and look again
                b = stuck[0]
                adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
                time.sleep(2)
                continue
            return out
        except Exception:
            time.sleep(1)
    return []


def find(pat, wait=20):
    end = time.time() + wait
    while True:
        for t, b, c in nodes():
            if re.search(pat, t) and b[2] > b[0] and b[3] > b[1]:
                return t, b
        if time.time() > end:
            return None
        time.sleep(1)


def tap(pat, wait=20):
    f = find(pat, wait)
    if not f:
        return False
    b = f[1]
    adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
    time.sleep(1.5)
    return True


def check(name, ok):
    results.append((name, bool(ok)))
    print(("PASS " if ok else "FAIL ") + name, flush=True)
    if not ok:
        shot("FAIL_" + re.sub(r"\W+", "_", name)[:40])
        print("   on screen:", [t for t, _, _ in nodes() if t][:40], flush=True)
    return ok


def share(url):
    adb("shell", "am", "start", "-a", "android.intent.action.SEND", "-t", "text/plain", "-n", f"{PKG}/.MainActivity",
        "--es", "android.intent.extra.TEXT", f"'{url}'")
    time.sleep(2)


def swipe_up():
    w, h = map(int, re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size")).groups())
    adb("shell", "input", "swipe", str(w // 2), str(int(h * .75)), str(w // 2), str(int(h * .3)), "300")
    time.sleep(1)


adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
adb("logcat", "-c")
adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
ok = check("engine starts", find(r"FFmpeg ready", 180))
shot("main")
if not ok:
    open("shots/log.txt", "w").write(adb("logcat", "-d")[-400000:])
    sys.exit(1)

# ── update yt-dlp first, like the app advises
tap(r"Options")
for _ in range(25):
    if find(r"^yt-dlp engine$", 0):
        break
    swipe_up()
check("update yt-dlp", tap(r"^Update$", 3) and find(r"updated to|already up to date", 120))
adb("shell", "input", "keyevent", "BACK")

# ── a site that wants a login
share("https://www.instagram.com/reel/DAbCdEfGhIj/")
tap(r"Video  ·")
got = find(r"wants you to sign in|No video found|isn't available|refused|blocked|slow down|update", 120)
print("instagram said:", got)
shot("problem_dialog")
check("problem dialog explains the failure", got)
check("dialog offers sign-in", find(r"^Sign in to Instagram$", 5))
tap(r"^Sign in to Instagram$")
check("sign-in page opens", find(r"instagram\.com", 30))
time.sleep(12)
shot("login_page")
tap(r"^I'm signed in$|^Reload$")
time.sleep(5)
if find(r"didn't load", 2):          # Instagram refuses data-centre networks; use the import path's warning instead
    print("instagram login page refused this network", flush=True)
    adb("shell", "input", "keyevent", "BACK")
    BLOCKED = True
else:
    BLOCKED = False
if BLOCKED:
    if find(r"wants you to sign in", 3):
        tap(r"^Close$")
if not BLOCKED:
    check("warns when not signed in", find(r"Not signed in yet", 10))
    shot("not_signed_in")
    tap(r"(?i)^save anyway$")
    check("login saved and download retried", find(r"retrying|Your Instagram login|Failed|Fetching", 30))
    time.sleep(25)
    shot("after_retry")
    if find(r"Technical details", 2):
        tap(r"^Close$")

# ── a complete sign-in on a public practice site (its demo account is printed on the page)
share("https://the-internet.herokuapp.com/login")
tap(r"Video  ·")
check("practice link fails with advice", find(r"How to fix", 90))
tap(r"^Clear finished$")
for _ in range(4):
    if find(r"herokuapp", 2) and find(r"^⋯$", 2):
        break
    swipe_up()
cards = [b for t, b, _ in nodes() if "herokuapp" in t]
dots = [b for t, b, _ in nodes() if t == "⋯" and cards and b[1] > cards[0][1]]
if dots:
    adb("shell", "input", "tap", str((dots[0][0] + dots[0][2]) // 2), str((dots[0][1] + dots[0][3]) // 2))
    time.sleep(1.5)
check("menu offers sign-in", tap(r"^Sign in to herokuapp"))
check("practice login page shows", find(r"^Login Page$", 40))
boxes = [b for t, b, c in nodes() if c.endswith("EditText")]
for b, word in zip(boxes, ("tomsmith", "SuperSecretPassword\\!")):
    adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
    time.sleep(1)
    adb("shell", "input", "text", word)
adb("shell", "input", "keyevent", "66")
check("signed in on the site", find(r"Secure Area", 25))
shot("practice_signed_in")
tap(r"^I'm signed in$")
check("app confirms sign-in", find(r"1 active|How to fix", 20))

# ── do the big sites' login pages load inside the app?
for site in ("Facebook", "X (Twitter)", "TikTok", "YouTube", "Reddit", "Vimeo", "Twitch"):
    tap(r"^⚙  Options$|Options$", 5)
    for _ in range(25):
        if find(r"Sign in to a website", 0):
            break
        swipe_up()
    tap(r"Sign in to a website")
    if tap("^" + re.escape(site) + "$", 5):
        time.sleep(14)
        shot("login_" + re.sub(r"\W", "", site))
        t = [t for t, _, _ in nodes() if t.strip()]
        print("LOGINPAGE", site, "| didn't load" if any("didn't load" in x for x in t) else "| ok", t[:22], flush=True)
    adb("shell", "am", "force-stop", PKG)
    adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
    time.sleep(4)

# ── download a real video, then crop it
share("https://www.w3schools.com/html/mov_bbb.mp4")
tap(r"Video  ·")
check("download finishes", find(r"✓  Done", 120))
shot("downloaded")
for _ in range(4):
    if find(r"^⋯$", 2):
        break
    swipe_up()
rows = [b for t, b, _ in nodes() if t == "Share"]
more = [b for t, b, _ in nodes() if t == "⋯"]
target = next((m for m in more for r in rows if abs(m[1] - r[1]) < 20), None)
if target:
    adb("shell", "input", "tap", str((target[0] + target[2]) // 2), str((target[1] + target[3]) // 2))
    time.sleep(1.5)
check("crop entry in menu", tap(r"Crop / trim"))
check("video loads in editor", find(r"Result: 0:", 60))
time.sleep(6)
shot("editor")
check("open crop", tap(r"Crop / change shape"))
time.sleep(4)
shot("crop_free")
check("pick 9:16", tap(r"^9:16$"))
shot("crop_9_16")
f = find(r"^\d+ × \d+", 5)
print("size shown:", f)
tap(r"^Done$")
check("editor shows crop", find(r"Cropped to 9:16", 10))
check("switched to video output", find(r"Result: .*\.mp4", 5))
time.sleep(3)
shot("editor_cropped")
check("convert", tap(r"Convert$"))
check("crop saved", find(r"1 done", 120))
shot("converted")
adb("shell", "mkdir", "-p", "/sdcard/x")
files = adb("shell", "ls", "/sdcard/Download/yt-dlp\\ Studio/")
print("files:", files)
os.makedirs("out", exist_ok=True)
print(adb("pull", "/sdcard/Download/yt-dlp Studio", "out"))

# ── saved logins screen
adb("shell", "am", "force-stop", PKG)
adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")
time.sleep(4)
check("no old-error popup on launch", not find(r"Technical details", 3))
shot("relaunch")
tap(r"Options")
for _ in range(25):
    if find(r"Sign in to a website", 0):
        break
    swipe_up()
shot("logins")
check("saved login listed", find(r"^herokuapp.com$|^Instagram$", 3))
adb("root")
time.sleep(4)
jar = adb("shell", "cat", f"/data/data/{PKG}/no_backup/logins/herokuapp.com.txt")
check("session cookie captured", "rack.session" in jar and jar.startswith("# Netscape"))
left = adb("shell", "ls", f"/data/data/{PKG}/no_backup/work")
check("no cookie copies left behind", ".cookies" not in left)
while tap(r"^Sign out$", 3):
    pass
check("sign out works", find(r"No saved logins", 8))
check("sign-out deletes the file", "herokuapp" not in adb("shell", "ls", f"/data/data/{PKG}/no_backup/logins"))

crash = adb("logcat", "-d", "-b", "crash")
check("no crashes", PKG not in crash)
open("shots/crash.txt", "w").write(crash)
open("shots/log.txt", "w").write(adb("logcat", "-d")[-400000:])
bad = [r for r in results if not r[1]]
print(f"\n{len(results) - len(bad)}/{len(results)} passed")
sys.exit(1 if bad else 0)
