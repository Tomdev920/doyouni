#!/usr/bin/env python3
"""Drive the installed Doyouni APK on an emulator and take stills.
Text-first: every tap is resolved from a uiautomator dump, so no hard-coded
coordinates. Typed text is ASCII only (adb input text cannot send Arabic);
Arabic content comes from the seeded state file."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET

OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
os.makedirs(OUT, exist_ok=True)
LOG = []

def sh(*a, **kw):
    return subprocess.run(a, capture_output=True, text=True, **kw)

def log(m):
    print(m, flush=True); LOG.append(str(m))

def shot(name):
    p = os.path.join(OUT, name + ".png")
    with open(p, "wb") as f:
        r = subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f)
    log("shot %s (%s bytes)" % (p, os.path.getsize(p) if os.path.exists(p) else -1))

def dump():
    sh("adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml")
    r = sh("adb", "shell", "cat", "/sdcard/ui.xml")
    return r.stdout or ""

def find(text, xml=None, exact=False):
    xml = dump() if xml is None else xml
    try:
        root = ET.fromstring(xml)
    except Exception:
        return None
    for n in root.iter("node"):
        t = (n.get("text") or "").strip()
        c = (n.get("content-desc") or "").strip()
        hay = t + " " + c
        hit = (t == text) if exact else (text in hay)
        if hit:
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
            if m:
                x1, y1, x2, y2 = map(int, m.groups())
                return ((x1 + x2) // 2, (y1 + y2) // 2)
    return None

def tap(text, wait=1.2, label=None):
    p = find(text)
    if not p:
        log("MISS tap %r" % text); shot("miss-" + re.sub(r"\W+", "_", text)[:24]); return False
    sh("adb", "shell", "input", "tap", str(p[0]), str(p[1]))
    log("tap %r at %s" % (text, p))
    time.sleep(wait); return True

def tap_xy(x, y, wait=1.2, label=""):
    sh("adb", "shell", "input", "tap", str(x), str(y)); log("tap_xy %s,%s %s" % (x, y, label)); time.sleep(wait)

def type_ascii(s):
    sh("adb", "shell", "input", "text", s.replace(" ", "%s")); log("type %r" % s); time.sleep(0.8)

def back(wait=1.2):
    sh("adb", "shell", "input", "keyevent", "4"); time.sleep(wait); log("back")

def swipe_up(n=1):
    for _ in range(n):
        sh("adb", "shell", "input", "swipe", "360", "1250", "360", "700", "300"); time.sleep(0.8)
    log("swipe up x%d" % n)

def launch():
    sh("adb", "shell", "am", "start", "-n", "app.doyouni/.MainActivity"); time.sleep(4); log("launched")

def main():
    log(sh("adb", "shell", "dumpsys", "package", "app.doyouni").stdout[:400])
    launch(); shot("01-home-all")
    for txt, name in (("ليّ", "02-home-toMe"), ("متأخرة جدًا", "03-home-vlate"),
                      ("المحل", "04-home-shop"), ("الكل", "05-home-all-again")):
        tap(txt); shot(name)
    swipe_up(2); shot("06-home-scrolled")
    tap("الديون"); shot("07-list")
    tap("أحمد البقال"); shot("08-detail")
    back(); shot("09-back-from-detail")
    tap("دوّر باسم الشخص"); type_ascii("zzz"); shot("10-list-search-empty")
    back()
    # FAB has no text: it is the round + at the dock's left end
    tap_xy(194, 1483, 1.5, "FAB"); shot("11-add-sheet")
    tap("نوع الشخص أو المكان"); shot("12-add-categories")
    swipe_up(1); shot("13-add-sheet-bottom")
    back(); back()
    tap("الشبح"); shot("14-chat")
    tap("الشبح"); shot("15-chat-again")
    launch(); shot("16-after-relaunch")
    sh("adb", "shell", "am", "force-stop", "app.doyouni"); time.sleep(1); launch(); shot("17-after-force-stop")
    open(os.path.join(OUT, "driver.log"), "w").write("\n".join(LOG))

main()
