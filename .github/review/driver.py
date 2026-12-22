#!/usr/bin/env python3
"""Drive the installed Doyouni APK on an emulator, take stills, and record what the chat does.

Text-first: taps come from a uiautomator dump. Arabic is typed through ADBKeyboard
(downloaded here, installed on the emulator) because `adb input text` cannot send it.
The app logs the chat path under DOYOUNI_CHAT, so logcat says exactly what came back."""
import json, os, re, subprocess, sys, time, urllib.request
import xml.etree.ElementTree as ET

OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
os.makedirs(OUT, exist_ok=True)
LOG = []
IME = "com.android.adbkeyboard/.AdbIME"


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


def texts(limit=70):
    out = []
    for n in nodes(dump()):
        t = (n.get("text") or "").strip()
        c = (n.get("content-desc") or "").strip()
        if t or c:
            out.append(t or ("|" + c))
    return out[:limit]


def count_text(s):
    return sum(1 for n in nodes(dump()) if s in ((n.get("text") or "") + (n.get("content-desc") or "")))


def find(text, exact=False):
    for n in nodes(dump()):
        t = (n.get("text") or "").strip()
        c = (n.get("content-desc") or "").strip()
        if ((t == text) if exact else (text in (t + " " + c))):
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
            if m:
                x1, y1, x2, y2 = map(int, m.groups())
                return ((x1 + x2) // 2, (y1 + y2) // 2)
    return None


def tap(text, wait=1.3, exact=False):
    p = find(text, exact)
    if not p:
        log("MISS tap %r | on screen: %s" % (text, " ~ ".join(texts(30))))
        return False
    sh("adb", "shell", "input", "tap", str(p[0]), str(p[1]))
    log("tap %r at %s" % (text, p)); time.sleep(wait); return True


def tap_xy(x, y, wait=1.3, label=""):
    sh("adb", "shell", "input", "tap", str(x), str(y)); log("tap_xy %s,%s %s" % (x, y, label)); time.sleep(wait)


def tap_edit(label="edit", wait=1.0):
    for n in nodes(dump()):
        if n.get("class", "").endswith("EditText"):
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
            if m:
                x1, y1, x2, y2 = map(int, m.groups())
                sh("adb", "shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                log("tap %s EditText" % label); time.sleep(wait); return True
    log("MISS %s EditText | %s" % (label, " ~ ".join(texts(20))))
    return False


def key(code, wait=1.0):
    sh("adb", "shell", "input", "keyevent", str(code)); time.sleep(wait)


def swipe_up(n=1):
    for _ in range(n):
        sh("adb", "shell", "input", "swipe", "360", "1250", "360", "700", "300"); time.sleep(0.9)


def launch():
    sh("adb", "shell", "am", "start", "-n", "app.doyouni/.MainActivity"); time.sleep(4)


def setup_ime():
    apk = "/tmp/ADBKeyboard.apk"
    if not os.path.exists(apk):
        try:
            urllib.request.urlretrieve(
                "https://github.com/senzhk/ADBKeyBoard/raw/master/ADBKeyboard.apk", apk)
        except Exception as e:
            log("ime download failed: %s" % e); return False
    r = sh("adb", "install", "-r", apk)
    sh("adb", "shell", "ime", "enable", IME)
    sh("adb", "shell", "ime", "set", IME)
    log("ime setup: %s | %s" % (r.returncode, (r.stdout or "").strip()[:80]))
    return True


def type_ar(s):
    sh("adb", "shell", "am", "broadcast", "-a", "ADB_INPUT_TEXT", "--es", "msg", s)
    time.sleep(0.7)


def chat_send(msg, tag, wait=14):
    before = count_text("تأكيد")
    if not tap_edit("composer"):
        return False
    type_ar(msg)
    key(66)                      # IME_ACTION_SEND
    time.sleep(wait)
    after = count_text("تأكيد")
    shot(tag)
    log("CHAT %r -> confirm-card %s (before %d after %d)" % (msg, "YES" if after > before else "NO", before, after))
    log("  screen: " + " ~ ".join(texts(35)))
    return True


def main():
    log(sh("adb", "shell", "dumpsys", "package", "app.doyouni").stdout[:160])
    launch(); shot("01-home-all")
    for txt, name in (("ليّ", "02-home-toMe"), ("متأخرة جدًا", "03-home-vlate"),
                      ("المحل", "04-home-shop"), ("الكل", "05-home-all-again")):
        tap(txt); shot(name)
    swipe_up(2); shot("06-home-scrolled")
    tap("الديون", exact=True); shot("07-list")
    tap("احمد البقال"); shot("08-detail")
    key(4); shot("09-back-from-detail")
    tap_edit("search"); type_ar("zzz"); shot("10-list-search-empty")
    key(4); key(4)
    tap("الديون", exact=True)
    tap_xy(85, 1375, 1.6, "FAB"); shot("11-add-sheet")
    log("add sheet: " + " ~ ".join(texts(40)))
    tap("نوع الشخص"); shot("12-add-categories")
    swipe_up(1); shot("13-add-sheet-bottom")
    key(4); key(4); shot("14-after-closing-sheet")

    # ---- chat battery: the two intermittent faults, several runs each ----
    if not setup_ime():
        log("no IME: chat tests skipped")
    else:
        tap("الشبح", exact=True); shot("15-chat")
        log("chat screen: " + " ~ ".join(texts(30)))
        for i, (msg, tag) in enumerate([
            ("سجل دين 500 على محمد بكرة", "16-chat-add-1"),
            ("سجل دين 500 على محمد بكرة", "17-chat-add-2"),
            ("سجل دين 500 على محمد بكرة", "18-chat-add-3"),
            ("امسح ديون المحل", "19-chat-bulk-1"),
            ("امسح ديون المحل", "20-chat-bulk-2"),
            ("امسحهم", "21-chat-vague-1"),
            ("امسحهم", "22-chat-vague-2"),
            ("علي زكريا دفع 500", "23-chat-settle"),
        ]):
            chat_send(msg, tag)
    lc = sh("adb", "logcat", "-d", "-s", "DOYOUNI_CHAT")
    open(os.path.join(OUT, "logcat-chat.txt"), "w").write(lc.stdout or "")
    log("logcat lines: %d" % len((lc.stdout or "").splitlines()))
    for line in (lc.stdout or "").splitlines()[-40:]:
        log("  LC " + line)
    tap("الرئيسية", exact=True); shot("24-home-again")
    sh("adb", "shell", "am", "force-stop", "app.doyouni"); time.sleep(1)
    launch(); shot("25-after-force-stop")
    open(os.path.join(OUT, "driver.log"), "w").write("\n".join(LOG))


main()
