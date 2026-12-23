"""Taps, looks and checks: shared by the emulator tests."""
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
    time.sleep(1)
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
                if e.get("package") not in (PKG, "com.android.permissioncontroller", "android", "com.android.systemui", "com.android.documentsui", "com.google.android.documentsui"):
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
    find(r"^Just put the link in the box$", 20)      # the home screen has a "Video" of its own


def swipe_up(frm=.75, to=.3):
    w, h = map(int, re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size")).groups())
    adb("shell", "input", "swipe", str(w // 2), str(int(h * frm)), str(w // 2), str(int(h * to)), "300")
    time.sleep(1)


def back():
    adb("shell", "input", "keyevent", "BACK")
    time.sleep(1.2)


def launch(activity="MainActivity", *extra):
    adb("shell", "am", "start", "-n", f"{PKG}/.{activity}", *extra)
    time.sleep(2.5)


def group(name):
    """Opens one group on the Options screen."""
    for _ in range(4):
        if tap(rf"^{name}$", 1):
            return True
        swipe_up()
    return False


def tap_row(pat, desc):
    """Presses the button called desc on the row whose text matches pat."""
    ns = nodes()
    rows = [b for t, b, _ in ns if re.search(pat, t)]
    for r in rows:
        for t, b, _ in ns:
            if re.search(desc, t) and b[1] < r[3] + 60 and b[3] > r[1] - 60:
                adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
                time.sleep(1.5)
                return True
    return False


