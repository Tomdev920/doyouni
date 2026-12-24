#!/usr/bin/env python3
"""Drive the installed Doyouni APK on an emulator, take stills, and record what happens.

Text-first: taps come from a uiautomator dump. Arabic is typed through ADBKeyboard
(downloaded here, installed on the emulator) because `adb input text` cannot send it.
The send button is tapped directly -- v1/v2 pressed Enter, which never sent, so the
whole chat battery silently typed into the composer and never asked anything.

Sections run independently: a section that goes wrong is logged and the driver
force-stops, relaunches and carries on, so one bad tap cannot eat the rest of the run.
Usage: driver.py OUT [sections]
"""
import json, os, re, subprocess, sys, time, urllib.request
import xml.etree.ElementTree as ET

OUT = sys.argv[1] if len(sys.argv) > 1 else "out"
WANT = (sys.argv[2] if len(sys.argv) > 2 else "all").lower().strip()
if not WANT:
    WANT = "all"                       # an empty input must mean everything, not nothing
WANTED = set(x.strip() for x in WANT.split(",") if x.strip()) or {"all"}
os.makedirs(OUT, exist_ok=True)
LOG = []
IME = "com.android.adbkeyboard/.AdbIME"
PKG = "app.doyouni"


def sh(*a):
    try:
        return subprocess.run(a, capture_output=True, text=True, timeout=45)
    except Exception as e:
        r = subprocess.CompletedProcess(a, 1, "", "timeout/%r" % e)
        return r


def log(m):
    print(m, flush=True); LOG.append(str(m))


def flush_log():
    open(os.path.join(OUT, "driver.log"), "w").write("\n".join(LOG))


def shot(name):
    p = os.path.join(OUT, name + ".png")
    with open(p, "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f)
    log("shot %s" % p)
    flush_log()


def dump():
    sh("adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml")
    return sh("adb", "shell", "cat", "/sdcard/ui.xml").stdout or ""


def nodes(xml):
    try:
        return list(ET.fromstring(xml).iter("node"))
    except Exception:
        return []


def bounds(n):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds") or "")
    return tuple(map(int, m.groups())) if m else None


def texts(limit=70, xml=None):
    out = []
    for n in nodes(dump() if xml is None else xml):
        t = (n.get("text") or "").strip()
        c = (n.get("content-desc") or "").strip()
        if t or c:
            out.append(t or ("|" + c))
    return out[:limit]


def count_text(s, xml=None):
    return sum(1 for n in nodes(dump() if xml is None else xml)
               if s in ((n.get("text") or "") + (n.get("content-desc") or "")))


def find(text, exact=False, xml=None):
    for n in nodes(dump() if xml is None else xml):
        t = (n.get("text") or "").strip()
        c = (n.get("content-desc") or "").strip()
        if ((t == text) if exact else (text in (t + " " + c))):
            b = bounds(n)
            if b:
                return ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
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


def edits(xml=None):
    """Every EditText on screen, top to bottom then right to left (RTL reading order)."""
    out = []
    for n in nodes(dump() if xml is None else xml):
        if (n.get("class") or "").endswith("EditText"):
            b = bounds(n)
            if b:
                out.append(b)
    out.sort(key=lambda b: (b[1], -b[2]))
    return out


def tap_edit(i=0, label="edit", wait=1.0):
    es = edits()
    if i >= len(es):
        log("MISS %s EditText #%d (found %d) | %s" % (label, i, len(es), " ~ ".join(texts(20))))
        return False
    b = es[i]
    sh("adb", "shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
    log("tap %s EditText #%d at %s" % (label, i, b)); time.sleep(wait); return True


HINT = "اكتب رسالتك"


def type_ar(s):
    """Unicode through ADBKeyboard as base64: the plain --es form loses Arabic in the device shell."""
    import base64
    b = base64.b64encode(s.encode("utf-8")).decode("ascii")
    sh("adb", "shell", "am", "broadcast", "-a", "ADB_INPUT_B64", "--es", "msg", b)
    time.sleep(1.0)


def key(code, wait=1.0):
    sh("adb", "shell", "input", "keyevent", str(code)); time.sleep(wait)


def swipe_up(n=1, y1=1250, y2=700):
    for _ in range(n):
        sh("adb", "shell", "input", "swipe", "360", str(y1), "360", str(y2), "300"); time.sleep(0.8)


def swipe_down(n=1):
    for _ in range(n):
        sh("adb", "shell", "input", "swipe", "360", "700", "360", "1250", "300"); time.sleep(0.8)


def scroll_tap(text, tries=6, wait=1.3):
    """Tap a control that may be below the fold inside a sheet."""
    for _ in range(tries):
        if tap(text, wait=wait):
            return True
        swipe_up(1, 1400, 900)
    log("MISS after scrolling: %r | %s" % (text, " ~ ".join(texts(40))))
    return False


def launch(wait=4.0):
    sh("adb", "shell", "am", "start", "-n", PKG + "/.MainActivity"); time.sleep(wait)


def reset(where="home"):
    """Force-stop, relaunch, and land on a known tab. Never leave the app in the launcher."""
    sh("adb", "shell", "am", "force-stop", PKG); time.sleep(1)
    launch(5)
    if where == "chat":
        tap("الشبح", exact=True, wait=2.0)
    elif where == "list":
        tap("الديون", exact=True, wait=1.5)
    log("reset -> %s | %s" % (where, " ~ ".join(texts(12))))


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
    time.sleep(1.5)
    log("ime setup: %s | %s | current=%s" % (r.returncode, (r.stdout or "").strip()[:60], current_ime()))
    return True


def current_ime():
    return (sh("adb", "shell", "settings", "get", "secure", "default_input_method").stdout or "").strip()


def adb_ime():
    """ADBKeyboard takes Arabic as base64. Anything else gets ASCII through `input text`."""
    return IME in current_ime()


# ---------------- chat ----------------

def send_button(xml=None):
    """The send/mic button sits left of the composer (RTL); find it, or fall back to the slot."""
    ns = nodes(dump() if xml is None else xml)
    comp = None
    for n in ns:
        if (n.get("class") or "").endswith("EditText"):
            comp = bounds(n)
            break
    if not comp:
        return None
    x1, y1, x2, y2 = comp
    cy = (y1 + y2) // 2
    for n in ns:
        if n.get("clickable") != "true":
            continue
        b = bounds(n)
        if not b:
            continue
        bx1, by1, bx2, by2 = b
        if abs((by1 + by2) // 2 - cy) < 70 and (bx1 + bx2) // 2 < x1 and (bx2 - bx1) < 220:
            return ((bx1 + bx2) // 2, (by1 + by2) // 2)
    return (x1 - 45, cy)


def composer_text(xml=None):
    for n in nodes(dump() if xml is None else xml):
        if (n.get("class") or "").endswith("EditText"):
            return (n.get("text") or "").strip()
    return None


def composer_empty(xml=None):
    """Empty means empty: the hint is drawn as the field's text on this app, so it must not count."""
    t = composer_text(xml)
    if t is None:
        return None
    return t == "" or t.startswith(HINT)


def bubble_count(snippet):
    """How many nodes carry this text: 0 = never left the composer, 1 = it is sitting in the field."""
    return count_text(snippet)


def near_composer_nodes():
    ns = nodes(dump())
    comp = None
    for n in ns:
        if (n.get("class") or "").endswith("EditText"):
            comp = bounds(n); break
    if not comp:
        return "no composer"
    x1, y1, x2, y2 = comp
    out = []
    for n in ns:
        b = bounds(n)
        if not b:
            continue
        if abs((b[1] + b[3]) // 2 - (y1 + y2) // 2) < 120:
            out.append("%s%s click=%s text=%r" % ((n.get("class") or "").split(".")[-1], b,
                                                 n.get("clickable"), (n.get("text") or "")[:12]))
    return "composer%s | " % (comp,) + " ; ".join(out[:12])


ASCII = {
    "سجل دين 500 على محمد بكرة": "add debt 500 for mohamed tomorrow",
    "امسح ديون المحل": "delete the shop debts",
    "امسحهم": "delete them",
    "علي زكريا دفع 500": "ali zakaria paid 500",
}


def chat_send(msg, tag, wait=15, shot_after=True):
    before_card = count_text("تأكيد")
    before_ask = count_text("تمام")
    probe = msg[:10]
    if not tap_edit(0, "composer"):
        return False
    typed_with = "b64"
    if adb_ime():
        type_ar(msg)
    else:
        typed_with = "ascii"
        sh("adb", "shell", "input", "text", ASCII.get(msg, msg).replace(" ", "%s"))
        time.sleep(1.0)
    in_field = bubble_count(probe) if typed_with == "b64" else (0 if composer_empty() else 1)
    if in_field == 0:
        tap_edit(0, "composer")
        if adb_ime():
            type_ar(msg)
        else:
            sh("adb", "shell", "input", "text", ASCII.get(msg, msg).replace(" ", "%s"))
            time.sleep(1.0)
        in_field = bubble_count(probe) if typed_with == "b64" else (0 if composer_empty() else 1)
    log("  typed_with=%s ime=%s" % (typed_with, current_ime()[-30:]))
    p = send_button()
    if p:
        tap_xy(p[0], p[1], 1.2, "send")
    time.sleep(1.5)
    # the field not emptying means onSendButton() read an empty composer and went to the mic:
    # drive the IME's own SEND action instead (ADBKeyboard broadcasts the editor action)
    if composer_empty() is False:
        sh("adb", "shell", "am", "broadcast", "-a", "ADB_EDITOR_CODE", "--ei", "code", "4")
        time.sleep(1.5)
        log("  after ADB_EDITOR_CODE: composer_empty=%s" % composer_empty())
    time.sleep(wait)
    after_card = count_text("تأكيد")
    after_ask = count_text("تمام")
    left = bubble_count(probe)
    sent = "YES" if (composer_empty() is not False and left >= 1) else "NO"
    if shot_after:
        shot(tag)
    log("CHAT %r -> in_field=%d left=%d sent=%s card %s (confirm %d->%d, ask %d->%d)"
        % (msg, in_field, left, sent, "YES" if (after_card > before_card or after_ask > before_ask) else "NO",
           before_card, after_card, before_ask, after_ask))
    if sent == "NO":
        log("  STUCK DIAG: " + near_composer_nodes())
    log("  screen: " + " ~ ".join(texts(40)))
    return True


def chat_logcat(tag):
    lc = sh("adb", "logcat", "-d", "-s", "DOYOUNI_CHAT")
    body = lc.stdout or ""
    with open(os.path.join(OUT, "logcat-chat.txt"), "a") as f:
        f.write("\n---- %s ----\n" % tag + body)
    n = len([l for l in body.splitlines() if "DOYOUNI_CHAT" in l])
    log("logcat DOYOUNI_CHAT lines so far (+%d)" % n)
    for line in body.splitlines()[-12:]:
        log("  LC " + line)


# ---------------- sections ----------------

def sec_home():
    reset("home"); shot("01-home-all")
    for txt, name in (("ليّ", "02-home-toMe"), ("متأخرة جدًا", "03-home-vlate"),
                      ("المحل", "04-home-shop"), ("الكل", "05-home-all-again")):
        tap(txt); shot(name)
    swipe_up(2); shot("06-home-scrolled")
    log("home texts: " + " ~ ".join(texts(30)))


def sec_add():
    reset("home")
    tap_xy(85, 1375, 1.6, "FAB")
    shot("11-add-sheet")
    if not tap_edit(0, "name"):
        return
    type_ar("خالد")
    tap_edit(1, "phone"); type_ar("01012345678")
    tap_edit(2, "amount"); type_ar("300")
    shot("11b-add-filled")
    log("add sheet: " + " ~ ".join(texts(40)))
    tap("حفظ", wait=2.0)
    shot("11c-after-save")
    log("after save: " + " ~ ".join(texts(30)))


def sec_detail_invoice():
    reset("list")
    scroll_tap("خالد", tries=3, wait=1.8); shot("12-detail")
    log("detail: " + " ~ ".join(texts(45)))
    if tap("تواصل", wait=1.6):
        shot("12b-contact-sheet")
        log("contact sheet: " + " ~ ".join(texts(30)))
        tap("إرسال فاتورة عبر واتساب", wait=2.5)
        shot("12c-invoice-share")
        log("after invoice tap: " + " ~ ".join(texts(30)))
        key(4, 1.2)
    else:
        log("no تواصل button: debt has no phone")
    key(4, 1.0)


def sec_edit_delete():
    reset("list")
    scroll_tap("خالد", tries=3, wait=1.8)
    if tap("تعديل", wait=1.8):
        shot("13-edit-sheet")
        log("edit sheet: " + " ~ ".join(texts(40)))
        if tap_edit(2, "amount-edit"):
            key(123, 0.4)                                    # move to end of the field
            for _ in range(8):
                key(67, 0.15)                                # clear it
            type_ar("350")
            log("edit field now: " + " ~ ".join(t for t in texts(30) if t.strip().isdigit()))
        shot("13b-edit-typed")
        tap("حفظ", wait=2.0)
        shot("13c-after-edit")
        log("after edit: " + " ~ ".join(texts(40)))
    else:
        log("MISS تعديل")
    key(4, 1.0)
    reset("list")
    scroll_tap("خالد", tries=3, wait=1.8)
    if tap("حذف", wait=1.6):
        shot("14-delete-confirm")
        log("confirm box: " + " ~ ".join(texts(25)))
        tap("تأكيد", wait=2.0)
        shot("14b-after-delete")
        log("after delete: " + " ~ ".join(texts(30)))
    else:
        log("MISS حذف")


def sec_reminders():
    reset("home")
    tap_xy(78, 123, 1.6, "gear")
    shot("15-settings")
    log("settings: " + " ~ ".join(texts(30)))
    if scroll_tap("افحص التذكيرات دلوقتي", tries=5, wait=2.5):
        shot("15b-after-check")
        log("after reminder check: " + " ~ ".join(texts(25)))
    n = sh("adb", "shell", "dumpsys", "notification", "--noredact")
    body = n.stdout or ""
    hits = [l for l in body.splitlines() if "app.doyouni" in l or "doyouni_reminders" in l]
    open(os.path.join(OUT, "notifications.txt"), "w").write("\n".join(hits))
    log("notification lines for app.doyouni: %d" % len(hits))
    for l in hits[:12]:
        log("  NT " + l.strip())
    diag = [t for t in texts(40) if "آخر تشغيل" in t]
    log("remDiag on screen: %s" % (diag or "none"))


def sec_offline():
    sh("adb", "shell", "settings", "put", "global", "airplane_mode_on", "1")
    sh("adb", "shell", "am", "broadcast", "-a", "android.intent.action.AIRPLANE_MODE", "--ez", "state", "true")
    sh("adb", "shell", "svc", "wifi", "disable")
    sh("adb", "shell", "svc", "data", "disable")
    time.sleep(4)
    p = sh("adb", "shell", "ping", "-c", "1", "-W", "3", "8.8.8.8")
    log("offline ping: rc=%s out=%s" % (p.returncode, (p.stdout or "").strip()[:120]))
    reset("home")
    shot("40-offline-home")
    log("offline home: " + " ~ ".join(texts(25)))
    reset("list")
    shot("40b-offline-list")
    log("offline list: " + " ~ ".join(texts(20)))
    reset("chat")
    chat_send("سجل دين 100 على سامي", "41-offline-chat", wait=25)
    err = count_text("مش قادر أوصل للرد")
    log("offline chat: error bubble present=%s | %s" % (bool(err), " ~ ".join(texts(30))))
    chat_logcat("offline")
    sh("adb", "shell", "settings", "put", "global", "airplane_mode_on", "0")
    sh("adb", "shell", "am", "broadcast", "-a", "android.intent.action.AIRPLANE_MODE", "--ez", "state", "false")
    sh("adb", "shell", "svc", "wifi", "enable")
    sh("adb", "shell", "svc", "data", "enable")
    time.sleep(8)
    p = sh("adb", "shell", "ping", "-c", "1", "-W", "3", "8.8.8.8")
    log("back online ping: rc=%s out=%s" % (p.returncode, (p.stdout or "").strip()[:120]))


def sec_chat():
    reset("chat")
    shot("20-chat")
    log("chat screen: " + " ~ ".join(texts(30)))
    for i, (msg, tag) in enumerate([
        ("سجل دين 500 على محمد بكرة", "21-chat-add-1"),
        ("سجل دين 500 على محمد بكرة", "22-chat-add-2"),
        ("سجل دين 500 على محمد بكرة", "23-chat-add-3"),
        ("امسح ديون المحل", "24-chat-bulk-1"),
        ("امسح ديون المحل", "25-chat-bulk-2"),
        ("امسحهم", "26-chat-vague-1"),
        ("امسحهم", "27-chat-vague-2"),
        ("علي زكريا دفع 500", "28-chat-settle"),
    ]):
        chat_send(msg, tag)
    chat_logcat("battery")
    # confirm one card and see whether the debt actually lands
    if find("تأكيد"):
        tap("تأكيد", wait=2.5)
        shot("29-after-confirm")
        log("after confirm: " + " ~ ".join(texts(40)))
    else:
        log("no confirm card on screen to press")
    reset("home")
    shot("30-home-after-chat")
    log("home after chat: " + " ~ ".join(texts(25)))


def sec_layout():
    reset("chat")
    if tap_edit(0, "composer"):
        longmsg = "لو دفعت ألف جنيه الشهر ده والباقي أقسمه على شهرين ينفع ولا لأ، ولو ينفع اعملي خطة"
        if adb_ime():
            type_ar(longmsg)
        else:
            sh("adb", "shell", "input", "text", "if i pay 1000 this month can you split the rest over two months")
            time.sleep(1.0)
        log("layout typed=%s ime=%s" % (composer_empty(), current_ime()[-30:]))
        shot("31-layout-keyboard")          # keyboard still up, long text in the composer
        log("keyboard layout: " + " ~ ".join(texts(20)))
    else:
        log("MISS composer for the layout still")
    key(4, 1.2)
    swipe_up(2)
    shot("32-layout-scrolled")
    log("scrolled: " + " ~ ".join(texts(25)))


def sec_bulkdel():
    """The one path that destroys data: the card lists the rows, confirming must remove exactly those."""
    reset("chat")
    chat_send("امسح ديون المحل", "50-bulk-card", wait=6)
    log("bulk card: " + " ~ ".join(texts(45)))
    if tap("تأكيد", wait=3.0):
        shot("51-after-bulk-confirm")
        log("after bulk confirm: " + " ~ ".join(texts(35)))
    else:
        log("MISS تأكيد on the bulk card")
    reset("home")
    shot("52-home-after-bulk")
    log("home after bulk delete: " + " ~ ".join(texts(30)))
    reset("list")
    shot("53-list-after-bulk")
    log("list after bulk delete: " + " ~ ".join(texts(30)))


SECTIONS = [("home", sec_home), ("add", sec_add), ("detail", sec_detail_invoice),
            ("edit", sec_edit_delete), ("reminders", sec_reminders),
            ("chat", sec_chat), ("layout", sec_layout), ("offline", sec_offline),
            ("bulkdel", sec_bulkdel)]


def main():
    flush_log()                        # a log exists from the first second, whatever happens next
    log(sh("adb", "shell", "dumpsys", "package", PKG).stdout[:200])
    log("sections wanted: %s" % WANT)
    if not setup_ime():
        log("no IME: chat typing will fail")
    for name, fn in SECTIONS:
        if "all" not in WANTED and name not in WANTED:
            continue
        log("=== SECTION %s ===" % name)
        try:
            fn()
        except Exception as e:
            log("SECTION %s raised: %r" % (name, e))
        shot("zz-end-" + name)
        flush_log()
    try:
        adb_inv = sh("adb", "shell", "run-as", PKG, "ls", "-l", "cache/invoices")
        log("invoices: %s" % (adb_inv.stdout or adb_inv.stderr).strip()[:300])
        sh("adb", "pull", "/data/data/%s/cache/invoices" % PKG, os.path.join(OUT, "invoices"))
        log("pulled invoices")
        sh("tar", "-czf", os.path.join(OUT, "invoices.tgz"), "-C", OUT, "invoices")
        sh("rm", "-rf", os.path.join(OUT, "invoices"))
        log("invoices packed: %s" % os.path.exists(os.path.join(OUT, "invoices.tgz")))
    except Exception as e:
        log("invoice pull failed: %r" % e)
    cr = sh("adb", "logcat", "-d", "-b", "crash")
    open(os.path.join(OUT, "crash.txt"), "w").write(cr.stdout or "")
    log("crash buffer lines: %d" % len((cr.stdout or "").splitlines()))
    log("DONE")
    flush_log()


main()
