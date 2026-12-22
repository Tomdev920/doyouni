#!/usr/bin/env python3
"""Drive the installed Doyouni APK on an emulator and take stills.
Text-first: taps are resolved from a uiautomator dump. When a target is missing the
driver logs every visible text on screen, so one run is enough to see what is there.
Typed text is ASCII only (adb input text cannot send Arabic); Arabic content is seeded."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET

OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
os.makedirs(OUT, exist_ok=True)
LOG = []


def sh(*a):
    return subprocess.run(a, capture_output=True, text=True)


def log(m):
    print(m, flush=True); LOG.append(str(m))


def shot(name):
    p = os.path.join(OUT, name + ".png")
    with open(p, "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f)
    log("shot %s" % p)


def dump():
    sh("adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml")
    return sh("adb", "shell", "cat", "/sdcard/ui.xml").stdout or ""


def nodes(xml):
    try:
        return list(ET.fromstring(xml).iter("node"))
    except Exception:
        return []


def texts(xml=None, limit=60):
    ns = nodes(dump() if xml is None else xml)
    out = []
    for n in ns:
        t = (n.get("text") or "").strip()
        c = (n.get("content-desc") or "").strip()
        if t or c:
            out.append((t or "") + (("|" + c) if c else ""))
    return out[:limit]


def find(text, xml=None, exact=False):
    ns = nodes(dump() if xml is None else xml)
    for n in ns:
        t = (n.get("text") or "").strip()
        c = (n.get("content-desc") or "").strip()
        hit = (t == text) if exact else (text in (t + " " + c))
        if hit:
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
            if m:
                x1, y1, x2, y2 = map(int, m.groups())
                return ((x1 + x2) // 2, (y1 + y2) // 2)
    return None


def tap(text, wait=1.3):
    p = find(text)
    if not p:
        log("MISS tap %r | on screen: %s" % (text, " ~ ".join(texts())))
        return False
    sh("adb", "shell", "input", "tap", str(p[0]), str(p[1]))
    log("tap %r at %s" % (text, p)); time.sleep(wait); return True


def tap_xy(x, y, wait=1.3, label=""):
    sh("adb", "shell", "input", "tap", str(x), str(y)); log("tap_xy %s,%s %s" % (x, y, label)); time.sleep(wait)


def tap_edit(wait=1.2, label="edit"):
    for n in nodes(dump()):
        if n.get("class", "").endswith("EditText"):
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
            if m:
                x1, y1, x2, y2 = map(int, m.groups())
                sh("adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                log("tap %s EditText at %s" % (label, ((x1 + x2) // 2, (y1 + y2) // 2)))
                time.sleep(wait); return True
    log("MISS %s EditText | on screen: %s" % (label, " ~ ".join(texts())))
    return False


def type_ascii(s):
    sh("adb", "shell", "input", "text", s.replace(" ", "%s")); log("type %r" % s); time.sleep(0.8)


def key(code, wait=1.2):
    sh("adb", "shell", "input", "keyevent", str(code)); time.sleep(wait)


def swipe_up(n=1):
    for _ in range(n):
        sh("adb", "shell", "input", "swipe", "360", "1250", "360", "700", "300"); time.sleep(0.9)
    log("swipe up x%d" % n)


def launch():
    sh("adb", "shell", "am", "start", "-n", "app.doyouni/.MainActivity"); time.sleep(4); log("launched")


def main():
    log(sh("adb", "shell", "dumpsys", "package", "app.doyouni").stdout[:200])
    launch(); shot("01-home-all")
    for txt, name in (("ليّ", "02-home-toMe"), ("متأخرة جدًا", "03-home-vlate"),
                      ("المحل", "04-home-shop"), ("الكل", "05-home-all-again")):
        tap(txt); shot(name)
    swipe_up(2); shot("06-home-scrolled")
    swipe_up(1)
    tap("الديون"); shot("07-list")
    tap("احمد البقال"); shot("08-detail")
    key(4); shot("09-back-from-detail")
    # search: the hint is not in the dump, so hit the EditText itself
    tap_edit(label="search"); type_ascii("zzz"); shot("10-list-search-empty")
    key(4)                       # clear focus / close keyboard
    key(4)                       # leave the list if the keyboard closed it
    tap("الديون"); shot("10b-list-back")
    # the round + at the dock's left end, read off the 720x1600 stills
    tap_xy(85, 1375, 1.6, "FAB"); shot("11-add-sheet")
    log("add sheet texts: " + " ~ ".join(texts()))
    tap("نوع الشخص"); shot("12-add-categories")
    swipe_up(1); shot("13-add-sheet-bottom")
    key(4); key(4); shot("14-after-closing-sheet")
    tap("الشبح"); shot("15-chat")
    log("chat texts: " + " ~ ".join(texts()))
    tap_edit(label="chat composer")
    type_ascii("hello"); key(66); time.sleep(12); shot("16-chat-sent")
    tap("الرئيسية"); shot("17-home-again")
    sh("adb", "shell", "am", "force-stop", "app.doyouni"); time.sleep(1)
    launch(); shot("18-after-force-stop")
    open(os.path.join(OUT, "driver.log"), "w").write("\n".join(LOG))


main()
