package app.doyouni

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.*
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.min

class MainActivity : Activity() {
    companion object { const val RC_NOTIF = 11; const val RC_EXPORT = 12; const val RC_IMPORT = 13; const val RC_CONTACTS_PERM = 14; const val RC_PICK = 15 }

    lateinit var ui: Ui
    private var state: JSONObject = Dm.newState()
    private var curTab = "home"; private var curFilter = "toMe"; private var curSearch = ""; private var curDetail: String? = null
    private lateinit var root: FrameLayout
    private lateinit var scroll: ScrollView
    private lateinit var main: LinearLayout
    private lateinit var navBar: FrameLayout
    private lateinit var toastView: TextView
    private lateinit var statsHolder: LinearLayout
    private var bellBadge: TextView? = null
    private var listBody: LinearLayout? = null
    private var pendingExportJson: String? = null
    private var onPicked: ((String, String) -> Unit)? = null
    private var remSheet: Sheet? = null
    private val wide get() = ui.widthDp >= 700
    private val cols get() = if (ui.widthDp >= 1000) 3 else if (ui.widthDp >= 700) 2 else 1
    private val debts get() = Dm.list(state.optJSONArray("debts"))
    private fun find(id: String?) = debts.firstOrNull { it.optString("id") == id }
    private val vl get() = Dm.vlDays(state)

    // ---------------- lifecycle ----------------
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        Dm.parseState(Store.load(this))?.let { state = it }
        buildShell(); render()
        Reminders.ensureChannel(this)
        // First entry: show the system notification permission popup right away (Android 13+).
        val p = Store.prefs(this)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            && !p.getBoolean("asked_notif2", false)) {
            p.edit().putBoolean("asked_notif2", true).putBoolean("asked_notif", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), RC_NOTIF)
        }
        handleIntent(intent)
        root.postDelayed(object : Runnable { override fun run() { renderBell(); if (curTab == "home") render(); root.postDelayed(this, 5 * 60 * 1000L) } }, 5 * 60 * 1000L)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); handleIntent(i) }
    private fun handleIntent(i: Intent?) {
        if (i != null && i.hasExtra("debtId")) {
            val id = i.getStringExtra("debtId"); val pay = i.getBooleanExtra("pay", false)
            i.removeExtra("debtId")
            if (find(id) != null) {
                curDetail = id; curTab = "detail"; render(); scroll.scrollTo(0, 0)
                if (pay && !Dm.settled(find(id)!!)) openPay()
            }
        }
    }
    override fun onResume() { super.onResume(); Reminders.fireDue(this); renderBell(); if (remSheet?.dlg?.isShowing == true) { remSheet?.dlg?.dismiss(); openBell() } }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); buildShell(); render() }
    override fun onBackPressed() {
        when (curTab) { "detail" -> show("list"); "list" -> show("home"); else -> finish() }
    }

    // ---------------- state ----------------
    private fun save() { Store.save(this, state.toString()); Reminders.reschedule(this) }
    private fun toast(m: String) {
        toastView.text = m; toastView.visibility = View.VISIBLE
        toastView.animate().cancel(); toastView.alpha = 0f; toastView.translationY = ui.dp(-20).toFloat()
        toastView.animate().alpha(1f).translationY(0f).setDuration(250).withEndAction {
            toastView.postDelayed({ toastView.animate().alpha(0f).setDuration(250).withEndAction { toastView.visibility = View.GONE }.start() }, 2000)
        }.start()
    }

    // ---------------- shell ----------------
    private fun buildShell() {
        root = FrameLayout(this).apply { setBackgroundColor(C.bg); layoutDirection = View.LAYOUT_DIRECTION_RTL; clipChildren = false }
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; clipChildren = false }
        val col = MaxWidthLinear(this, ui.dp(1080)).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; setBackgroundColor(C.bg) }
        col.addView(buildHeader(), ui.lp())
        main = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false
            val h = if (ui.widthDp <= 360) 12 else if (wide) 32 else 16
            setPadding(ui.dp(h), ui.dp(if (wide) 52 else 44), ui.dp(h), ui.dp(if (wide) 130 else 120))
            elevation = ui.dp(8).toFloat() }
        col.addView(main, ui.lp(h = WRAP))
        scroll.addView(col, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_HORIZONTAL))
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        navBar = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        root.addView(navBar, FrameLayout.LayoutParams(if (wide) min(ui.dp(560), resources.displayMetrics.widthPixels) else MATCH, ui.dp(108), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { if (wide) bottomMargin = ui.dp(14) })
        toastView = ui.tv("", 13f, 800, C.white).apply { background = ui.shape(C.navy, 99f); setPadding(ui.dp(22), ui.dp(11), ui.dp(22), ui.dp(11)); visibility = View.GONE; elevation = ui.dp(8).toFloat(); gravity = Gravity.CENTER }
        root.addView(toastView, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = ui.dp(if (wide) 20 else 14) })
        setContentView(root)
    }

    private fun buildHeader(): View {
        val h = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(C.navy, C.navy2)).apply {
                val r = ui.dp(if (wide) 32 else 26).toFloat(); cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r) }
            if (wide) setPadding(ui.dp(32), ui.dp(22), ui.dp(32), ui.dp(0)) else if (ui.widthDp <= 360) setPadding(ui.dp(12), ui.dp(14), ui.dp(12), ui.dp(0)) else setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(0)) }
        val row = ui.hbox().apply { clipChildren = false }
        val brand = ui.hbox()
        brand.addView(ui.tv("د", 22f, 900, C.white).apply { gravity = Gravity.CENTER; background = ui.shape(C.coral, 14f); elevation = ui.dp(3).toFloat() }, LinearLayout.LayoutParams(ui.dp(42), ui.dp(42)).apply { marginEnd = ui.dp(10) })
        val bt = ui.vbox()
        bt.addView(ui.tv("ديوني", if (wide) 22f else 19f, 800, C.white))
        if (ui.widthDp > 360) bt.addView(ui.tv("فلوسك، ليك وعليك، في مكان واحد", if (wide) 12.5f else 11f, 600, 0xFFC9CEDE.toInt()))
        brand.addView(bt)
        row.addView(brand, LinearLayout.LayoutParams(0, WRAP, 1f))
        val gear = iconBtn("gear"); ui.click(gear, 0.9f) { openSettings() }
        val bellFrame = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        val bell = iconBtn("bell"); ui.click(bell, 0.9f) { openBell() }
        bellFrame.addView(bell, FrameLayout.LayoutParams(ui.dp(40), ui.dp(40)))
        bellBadge = ui.tv("0", 11f, 800, C.white).apply { gravity = Gravity.CENTER; background = ui.shape(C.coral, 9f, C.navy2, 2f); minWidth = ui.dp(18); minHeight = ui.dp(18); setPadding(ui.dp(4), 0, ui.dp(4), 0); visibility = View.GONE }
        bellFrame.addView(bellBadge, FrameLayout.LayoutParams(WRAP, ui.dp(18), Gravity.TOP or Gravity.LEFT).apply { topMargin = -ui.dp(4); leftMargin = -ui.dp(4) })
        row.addView(gear, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)))
        row.addView(bellFrame, LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)).apply { marginStart = ui.dp(8) })
        h.addView(row, ui.lp())
        statsHolder = ui.vbox()
        h.addView(statsHolder, ui.lp(t = 12, b = -36))
        return h
    }
    private fun iconBtn(name: String): FrameLayout = FrameLayout(this).apply {
        background = ui.shape(0x1AFFFFFF, 13f)
        val i = ui.icon(name, 20, C.white)
        addView(i, FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER))
    }

    private fun updateNav() {
        navBar.removeAllViews()
        fun tab(name: String, label: String, icon: String): View = ui.vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val col = if (curTab == name) C.navy else C.muted
            addView(ui.icon(icon, 23, col), LinearLayout.LayoutParams(ui.dp(23), ui.dp(23)))
            addView(ui.tv(label, 11f, 800, col).apply { gravity = Gravity.CENTER }, ui.lp(t = 3))
            minimumWidth = ui.dp(if (ui.widthDp <= 360) 52 else 64)
            ui.click(this, 0.95f) { show(name) }
        }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; elevation = ui.dp(10).toFloat()
            background = if (wide) ui.shape(C.white, 26f) else ui.shapeTop(C.white, 26f)
            val hp = if (wide) 40 else if (ui.widthDp <= 360) 12 else 30
            setPadding(ui.dp(hp), ui.dp(10), ui.dp(hp), ui.dp(12)) }
        bar.addView(tab("home", "الرئيسية", "home"), LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(View(this), LinearLayout.LayoutParams(ui.dp(82), 1))
        bar.addView(tab("list", "الديون", "list"), LinearLayout.LayoutParams(0, WRAP, 1f))
        navBar.addView(bar, FrameLayout.LayoutParams(MATCH, ui.dp(64), Gravity.BOTTOM))
        val fab = FrameLayout(this).apply { background = ui.shape(C.coral, 20f); elevation = ui.dp(3).toFloat(); contentDescription = "إضافة دين"
            addView(ui.icon("plus", 26, C.white), FrameLayout.LayoutParams(ui.dp(26), ui.dp(26), Gravity.CENTER)) }
        ui.click(fab, 0.88f) { openDebtForm(null) }
        val ring = FrameLayout(this).apply { background = ui.shape(C.white, 26f); setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6)); clipChildren = false; elevation = ui.dp(10).toFloat() }
        ring.addView(fab, FrameLayout.LayoutParams(ui.dp(58), ui.dp(58)))
        navBar.addView(ring, FrameLayout.LayoutParams(ui.dp(70), ui.dp(70), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    }

    private fun show(tab: String) { curTab = tab; render(); scroll.scrollTo(0, 0) }
    private fun renderBell() {
        val n = Dm.reminders(state).size
        bellBadge?.visibility = if (n == 0) View.GONE else View.VISIBLE
        bellBadge?.text = n.toString()
    }
    private fun render() {
        main.removeAllViews(); listBody = null
        when (curTab) { "home" -> renderHome(); "list" -> renderList(); "detail" -> renderDetail() }
        updateNav(); renderBell()
    }

    // ---------------- shared widgets ----------------
    private fun statusChip(d: JSONObject): View {
        val st = Dm.status(d)
        if (st == "done") return ui.chip("مسدد", C.lav, C.muted, "check")
        if (st == "late") { val dd = -Dm.diffDays(Dm.due(d)); val t = "متأخر جدًا"
            return if (Dm.isVeryLate(state, d)) ui.chip(if (dd == 1) "متأخر يوم" else if (dd == 2) "متأخر يومين" else if (dd <= 10) "متأخر $dd أيام" else "متأخر $dd يوم", C.coral, C.white)
            else ui.chip("متأخر ${Dm.lateWord(dd)}", C.coralBg, C.coralD) }
        if (st == "soon") { val dd = Dm.diffDays(Dm.due(d)); return if (dd == 0) ui.chip("مستحق النهارده", C.amberBg, C.amberText) else ui.chip("باقي ${Dm.dayWord(dd)}", C.amberBg, C.amberText) }
        if (Dm.due(d).isNotEmpty()) { val dl = Dm.daysLeftTxt(d, true); return ui.chip(Dm.fmtDate(Dm.due(d)) + (if (dl.isNotEmpty()) " · $dl" else ""), C.lav, C.navy2) }
        return ui.chip("من غير موعد", C.lav, C.navy2)
    }
    private fun prioChip(d: JSONObject): View? = when (Dm.prio(d)) { 2 -> ui.chip("أولوية عالية", C.coralBg, C.coralD, "fire"); 1 -> ui.chip("مهمة", C.amberBg, C.amberText, "star"); else -> null }
    private fun initial(d: JSONObject) = d.optString("person").trim().firstOrNull()?.toString() ?: "؟"

    private fun debtCard(d: JSONObject): View {
        val rem = Dm.remaining(d); val tot = Dm.total(d); val paid = tot - rem; val pct = if (tot > 0) Math.min(100.0, paid / tot * 100).toFloat() else 0f
        val toMe = d.optString("direction") == "toMe"
        val dir = if (toMe) "لي" else "عليّ"
        val vlc = Dm.isVeryLate(state, d)
        val c = ui.card().apply { layoutParams = ui.lp(b = if (vlc) 8 else 10); if (vlc) setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8)) }
        if (vlc) c.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(C.white, 0xFFFFF6F7.toInt())).apply { cornerRadius = ui.dp(16).toFloat(); setStroke(ui.dp(2), C.coral) }
        val row = ui.hbox()
        val hasPhone = d.optString("phone").isNotEmpty()
        val bw = if (vlc) 34 else 40; val bh = if (vlc) 26 else 34; val bg = if (vlc) 4 else 6; val bis = if (vlc) 14 else 17
        fun callBtn(icon: String, bgCol: Int, kind: String): FrameLayout {
            val b = FrameLayout(this).apply { background = ui.shape(if (hasPhone) bgCol else 0xFFDFE2EE.toInt(), if (vlc) 9f else 12f); addView(ui.icon(icon, bis, if (hasPhone) C.white else C.muted), FrameLayout.LayoutParams(ui.dp(bis), ui.dp(bis), Gravity.CENTER)) }
            ui.click(b, 0.9f) { cardCall(d, kind) }
            return b
        }
        val callCol = ui.vbox()
        callCol.addView(callBtn("wa", C.green, "wa"), LinearLayout.LayoutParams(ui.dp(bw), ui.dp(bh)))
        callCol.addView(callBtn("phone", C.navy, "ph"), LinearLayout.LayoutParams(ui.dp(bw), ui.dp(bh)).apply { topMargin = ui.dp(bg) })
        val info = ui.vbox()
        val nameRow = ui.hbox()
        nameRow.addView(ui.icon("cat_" + Dm.catId(d), 16, if (Dm.isShop(d)) C.brown else C.navy2), LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)).apply { marginEnd = ui.dp(5) })
        nameRow.addView(ui.tv(d.optString("person"), if (vlc) 14f else 15f, 800).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (Dm.catId(d) != "person") nameRow.addView(ui.chip(Dm.catLabel(Dm.catId(d)), if (Dm.isShop(d)) C.brownBg else C.lav, if (Dm.isShop(d)) C.brown else C.muted), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ui.dp(6) })
        info.addView(nameRow)
        val fl = Flow(this, ui.dp(6)); fl.addView(statusChip(d)); prioChip(d)?.let { fl.addView(it) }
        info.addView(fl, ui.lp(t = if (vlc) 2 else 4))
        val amt = ui.vbox().apply { gravity = Gravity.START }
        amt.addView(ui.tv(ui.sp(Dm.fmt(rem), "ج.م", if (vlc) 11 else 10, if (!toMe) C.coralD else C.muted), if (vlc) (if (toMe) 20f else 23f) else 15f, 900, if (!toMe) C.coralD else C.navy).apply { gravity = Gravity.START; background = ui.shape(if (toMe) C.lav else C.coralBg, 12f); setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5)) })
        amt.addView(ui.tv("$dir · من ${Dm.fmt(tot)}", 11f, 700, C.muted).apply { gravity = Gravity.START }, ui.lp(t = 2))
        row.addView(amt, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = ui.dp(12) })
        row.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(callCol, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ui.dp(if (vlc) 10 else 12) })
        c.addView(row, ui.lp())
        if (!Dm.settled(d)) c.addView(Pbar(this, pct, if (toMe) C.green else C.gold), ui.lp(h = ui.dp(if (vlc) 4 else 6), t = if (vlc) 6 else 10))
        ui.click(c, 0.98f) { curDetail = d.optString("id"); show("detail") }
        return c
    }

    private fun stat(icon: String, bg: Int, fg: Int, v: CharSequence, label: String): View = ui.card().apply {
        setPadding(ui.dp(if (wide) 18 else if (ui.widthDp <= 360) 11 else 14), ui.dp(if (wide) 18 else 14), ui.dp(if (wide) 18 else 14), ui.dp(if (wide) 18 else 14))
        elevation = ui.dp(2).toFloat()
        val ic = FrameLayout(context).apply { background = ui.shape(bg, 11f); addView(ui.icon(icon, 18, fg), FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER)) }
        addView(ic, ui.lp(w = ui.dp(34), h = ui.dp(34), b = 8))
        addView(ui.tv(v, if (wide) 21f else if (ui.widthDp <= 360) 15f else 17f, 900))
        addView(ui.tv(label, 12f, 700, C.muted), ui.lp(t = 2))
    }

    // ---------------- home ----------------
    private val secClosed = HashSet<String>()
    private fun collapsible(sec: LinearLayout, key: String, title: String, n: Int, icon: String, color: Int, body: View) {
        val tt = android.text.SpannableString("$title ($n)").apply { val st = title.length + 1; setSpan(android.text.style.ForegroundColorSpan(C.navy), st, length, 0); setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), st, length, 0) }
        val head = ui.secH(tt, icon, color)
        val chev = ui.tv(if (secClosed.contains(key)) "‹" else "⌄", 18f, 900, C.muted)
        head.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)); head.addView(chev)
        head.minimumHeight = ui.dp(40)
        body.visibility = if (secClosed.contains(key)) View.GONE else View.VISIBLE
        ui.click(head, 0.99f) { if (secClosed.remove(key)) { body.visibility = View.VISIBLE; chev.text = "⌄" } else { secClosed.add(key); body.visibility = View.GONE; chev.text = "‹" } }
        sec.addView(head); sec.addView(body)
    }
    private fun renderHome() {
        val act = debts.filter { !Dm.settled(it) }
        val toMe = act.filter { it.optString("direction") == "toMe" && !Dm.isShop(it) }.sumOf { Dm.remaining(it) }
        val onMe = act.filter { it.optString("direction") == "onMe" && !Dm.isShop(it) }.sumOf { Dm.remaining(it) }
        val late = act.filter { Dm.status(it) == "late" }
        val vlate = late.filter { Dm.isVeryLate(state, it) }; val late2 = late.filter { !Dm.isVeryLate(state, it) }
        val byPrio = Comparator<JSONObject> { a, b -> val x = Dm.prio(b) - Dm.prio(a); if (x != 0) x else Dm.diffDays(Dm.due(a)) - Dm.diffDays(Dm.due(b)) }
        val soon = act.filter { Dm.status(it) == "soon" }
        val shopAll = debts.filter { Dm.isShop(it) }
        val shop = shopAll.filter { !Dm.settled(it) }
        val shopSum = shop.sumOf { Dm.remaining(it) }
        val stats = listOf(
            stat("arrow_up", C.greenBg, C.green, ui.sp(Dm.fmt(toMe), "ج.م", 11, C.muted), "فلوس ليك عند الناس"),
            stat("arrow_down", C.coralBg, C.coralD, ui.sp(Dm.fmt(onMe), "ج.م", 11, C.muted), "فلوس عليك للناس"),
            )
        val sc = 2
        statsHolder.removeAllViews(); statsHolder.addView(ui.grid(stats, sc, if (wide) 16 else 12).apply { elevation = ui.dp(3).toFloat() }, ui.lp().apply { marginStart = ui.dp(2); marginEnd = ui.dp(2) })
        main.addView(stat("cat_mobile", C.brownBg, C.brown, ui.sp(Dm.fmt(shopSum), "ج.م", 11, C.muted), "ديون المحل"), ui.lp(t = 12).apply { marginStart = ui.dp(2); marginEnd = ui.dp(2) })
        if (vlate.isNotEmpty()) {
            val sec = ui.vbox().apply { background = ui.shape(C.coralBg, 22f); setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(2)) }
            collapsible(sec, "vl", "الديون المتأخرة جدًا", vlate.size, "alert", C.coralD, ui.grid(vlate.sortedWith(byPrio).map { debtCard(it) }, cols))
            main.addView(sec, ui.lp(t = 22))
        }
        if (shopAll.isNotEmpty()) {
            val sec = ui.vbox().apply { background = ui.shape(C.brownBg, 22f); setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(2)) }
            collapsible(sec, "shop", "ديون المحل", shop.size, "cat_mobile", C.brown, ui.grid(shopAll.sortedWith(byPrio).map { debtCard(it) }, cols))
            main.addView(sec, ui.lp(t = 22))
        }
        if (late2.isNotEmpty()) {
            val sec = ui.vbox(); sec.addView(ui.secH("متأخر — محتاج متابعة", "clock"))
            sec.addView(ui.grid(late2.sortedWith(byPrio).map { debtCard(it) }, cols)); main.addView(sec, ui.lp(t = 22))
        }
        if (soon.isNotEmpty()) {
            val sec = ui.vbox().apply { background = ui.shape(0xFFFFF2CC.toInt(), 22f); setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(2)) }
            collapsible(sec, "soon", "يقترب موعد سدادها", soon.size, "cal", 0xFFB7791F.toInt(), ui.grid(soon.sortedBy { Dm.diffDays(Dm.due(it)) }.map { debtCard(it) }, cols)); main.addView(sec, ui.lp(t = 22))
        }
        if (debts.isEmpty()) main.addView(ui.empty("hand", "لسه مفيش ديون متسجلة.\nاضغط + وسجّل أول دين، ليك أو عليك."), ui.lp(t = 22))
        else if (vlate.isEmpty() && late2.isEmpty() && soon.isEmpty() && shopAll.isEmpty()) main.addView(ui.empty("relax", "مفيش ديون متأخرة أو قريبة السداد، كل حاجة تحت السيطرة.\nتقدر تضيف دين جديد من زرار + أو تراجع كل الديون من صفحة الديون."), ui.lp(t = 22))
    }

    // ---------------- list ----------------
    private fun renderList() {
        val sr = ui.hbox().apply { background = ui.shape(C.white, 16f); elevation = ui.dp(2).toFloat(); setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11)) }
        sr.addView(ui.icon("search", 18, C.muted), LinearLayout.LayoutParams(ui.dp(18), ui.dp(18)).apply { marginEnd = ui.dp(8) })
        val et = EditText(this).apply { hint = "دوّر باسم الشخص..."; setHintTextColor(C.muted); background = null; setPadding(0, 0, 0, 0); typeface = ui.face(600); setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(C.navy); includeFontPadding = false; setSingleLine(true); setText(curSearch); textDirection = View.TEXT_DIRECTION_RTL; gravity = Gravity.START
            addTextChangedListener(object : TextWatcher { override fun afterTextChanged(s: Editable?) { curSearch = s.toString().trim(); fillList() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}; override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {} }) }
        sr.addView(et, LinearLayout.LayoutParams(0, WRAP, 1f))
        main.addView(sr, LinearLayout.LayoutParams(if (ui.widthDp >= 1000) ui.dp(520) else MATCH, WRAP).apply { bottomMargin = ui.dp(12) })
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val defs = listOf("toMe" to "لي", "onMe" to "عليّ", "shop" to "ديون المحل")
        val views = HashMap<String, TextView>()
        fun style() { for ((k, v) in views) { val on = k == curFilter; v.background = ui.shape(if (on) C.navy else C.white, 99f); v.setTextColor(if (on) C.white else C.muted) } }
        for ((k, t) in defs) {
            val v = ui.tv(t, 12.5f, 800, C.muted).apply { setPadding(ui.dp(15), ui.dp(8), ui.dp(15), ui.dp(8)); elevation = ui.dp(1).toFloat(); maxLines = 1 }
            views[k] = v; ui.click(v, 0.96f) { curFilter = k; style(); fillList() }
            chips.addView(v, ui.lp(w = WRAP).apply { marginEnd = ui.dp(8) })
        }
        style()
        val hs = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(0, ui.dp(2), 0, ui.dp(10)); addView(chips) }
        main.addView(hs, ui.lp())
        listBody = ui.vbox(); main.addView(listBody, ui.lp()); fillList()
    }
    private fun fillList() {
        val lb = listBody ?: return
        lb.removeAllViews()
        var list = debts
        list = when (curFilter) {
            "toMe" -> list.filter { it.optString("direction") == "toMe" && !Dm.isShop(it) && !Dm.settled(it) }
            "onMe" -> list.filter { it.optString("direction") == "onMe" && !Dm.isShop(it) && !Dm.settled(it) }
            "shop" -> list.filter { Dm.isShop(it) }
            else -> list
        }
        if (curSearch.isNotEmpty()) list = list.filter { it.optString("person").contains(curSearch) || it.optString("notes").contains(curSearch) }
        val o = mapOf("late" to 1, "soon" to 2, "active" to 3, "done" to 4)
        list = list.sortedWith(Comparator { a, b ->
            val sa = if (Dm.isVeryLate(state, a)) 0 else o[Dm.status(a)]!!; val sb = if (Dm.isVeryLate(state, b)) 0 else o[Dm.status(b)]!!
            if (sa != sb) return@Comparator sa - sb
            if (sa < 4 && Dm.prio(a) != Dm.prio(b)) return@Comparator Dm.prio(b) - Dm.prio(a)
            val da = Dm.due(a); val db = Dm.due(b)
            if (da.isNotEmpty() && db.isNotEmpty() && da != db) return@Comparator if (da < db) -1 else 1
            val ca = a.optString("createdAt"); val cb = b.optString("createdAt")
            if (ca == cb) 0 else if (cb < ca) -1 else 1 })
        if (list.isEmpty()) lb.addView(ui.empty("search", "مفيش نتائج مطابقة."))
        else if (curFilter == "shop") {
            val sec = ui.vbox().apply { background = ui.shape(C.brownBg, 22f); setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(2)) }
            collapsible(sec, "shoplist", "ديون المحل", list.count { !Dm.settled(it) }, "cat_mobile", C.brown, ui.grid(list.map { debtCard(it) }, cols))
            lb.addView(sec)
        } else lb.addView(ui.grid(list.map { debtCard(it) }, cols))
    }

    // ---------------- detail ----------------
    private class Mv(val inc: Boolean, val o: JSONObject)
    private fun renderDetail() {
        val d = find(curDetail)
        if (d == null) { curTab = "list"; renderList(); return }
        val wrap = MaxWidthLinear(this, ui.dp(if (wide) 720 else 640)).apply { orientation = LinearLayout.VERTICAL }
        val back = ui.hbox()
        val bb = FrameLayout(this).apply { background = ui.shape(C.white, 12f); elevation = ui.dp(2).toFloat(); addView(ui.icon("chev", 18, C.navy), FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER)) }
        ui.click(bb, 0.9f) { show("list") }
        back.addView(bb, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { marginEnd = ui.dp(8) })
        back.addView(ui.tv("تفاصيل الدين", 17f, 900))
        wrap.addView(back, ui.lp(b = 14))
        val rem = Dm.remaining(d); val tot = Dm.total(d); val paid = tot - rem; val pct = if (tot > 0) Math.min(100.0, paid / tot * 100).toFloat() else 0f
        val addT = tot - d.optDouble("amount", 0.0); val toMe = d.optString("direction") == "toMe"
        val hero = ui.vbox().apply { background = ui.shape(C.white, 22f); elevation = ui.dp(2).toFloat(); setPadding(ui.dp(18), ui.dp(18), ui.dp(18), ui.dp(18)); gravity = Gravity.CENTER_HORIZONTAL }
        hero.addView(ui.avatar(initial(d), toMe, 64, 27f, 22f), LinearLayout.LayoutParams(ui.dp(64), ui.dp(64)).apply { bottomMargin = ui.dp(10) })
        hero.addView(ui.tv(d.optString("person"), 19f, 900).apply { gravity = Gravity.CENTER })
        hero.addView(ui.chip(Dm.catLabel(Dm.catId(d)), C.lav, C.navy2, "cat_" + Dm.catId(d)), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ui.dp(6); gravity = Gravity.CENTER_HORIZONTAL })
        hero.addView(ui.tv(if (toMe) "فلوس ليك عنده" else "فلوس عليك ليه", 12.5f, 800, if (toMe) C.green else C.coralD).apply { gravity = Gravity.CENTER }, ui.lp(t = 2))
        if (Dm.settled(d)) {
            val r = ui.hbox().apply { gravity = Gravity.CENTER }
            r.addView(ui.icon("party", 20, C.navy), LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).apply { marginEnd = ui.dp(6) })
            r.addView(ui.tv("اتسدد بالكامل", 26f, 900)); hero.addView(r, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ui.dp(10) })
        } else hero.addView(ui.tv(ui.sp(Dm.fmt(rem), "ج.م متبقي", 12, C.muted), 26f, 900).apply { gravity = Gravity.CENTER }, ui.lp(t = 10))
        hero.addView(statusChip(d), LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ui.dp(3) })
        hero.addView(Pbar(this, pct, if (toMe) C.green else C.gold), ui.lp(h = ui.dp(6), t = 12))
        val due = Dm.due(d)
        val meta = "سُجّل ${Dm.fmtDate(d.optString("createdAt"))}" + (if (due.isNotEmpty()) " · السداد ${Dm.fmtDate(due)}" + (Dm.daysLeftTxt(d).let { if (it.isNotEmpty()) "\n$it" else "" }) else " · من غير موعد سداد") +
            "\nالأولوية: ${listOf("عادية", "مهمة", "عالية").getOrElse(Dm.prio(d)) { "عادية" }}" +
            "\nالتذكير: ${if (d.optBoolean("remind", false)) "مفعّل — " + Dm.remSummary(d) else "مقفول"}"
        hero.addView(ui.tv(meta, 12f, 700, C.muted).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.6f) }, ui.lp(t = 6))
        wrap.addView(hero, ui.lp())
        fun kv(l: String, v: String, col: Int = C.navy): View = ui.hbox().apply {
            background = ui.shape(C.white, 14f); setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11)); layoutParams = ui.lp(b = 8)
            addView(ui.tv(l, 13f, 700), LinearLayout.LayoutParams(0, WRAP, 1f)); addView(ui.tv(v, 13f, 900, col)) }
        val sec = ui.vbox()
        sec.addView(kv("المبلغ الأصلي", "${Dm.fmt(d.optDouble("amount", 0.0))} ج.م"))
        if (addT > 0) { sec.addView(kv("زيادات", "+ ${Dm.fmt(addT)} ج.م", C.coralD)); sec.addView(kv("الإجمالي", "${Dm.fmt(tot)} ج.م")) }
        sec.addView(kv("المسدد لحد دلوقتي", "${Dm.fmt(paid)} ج.م", C.green))
        sec.addView(kv("المتبقي", "${Dm.fmt(rem)} ج.م", if (rem > 0) C.coralD else C.green))
        wrap.addView(sec, ui.lp(t = 22))
        val notes = d.optString("notes")
        if (notes.isNotEmpty()) wrap.addView(ui.note(notes, C.lav, C.navy2, "note"), ui.lp(b = 14))
        if (d.optString("phone").isNotEmpty()) wrap.addView(ui.btn("تواصل مع ${d.optString("person")}", "navy", "phone", true) { openContact() }, ui.lp(b = 12))
        val acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val bi = ui.btn("زيادة المبلغ", "green", "plus") { openInc() }.apply { setPadding(ui.dp(8), ui.dp(13), ui.dp(8), ui.dp(13)) }
        acts.addView(bi, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (!Dm.settled(d)) acts.addView(ui.btn("سداد / تنقيص", "coral", "minus") { openPay() }.apply { setPadding(ui.dp(8), ui.dp(13), ui.dp(8), ui.dp(13)) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.dp(10) })
        else acts.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = ui.dp(10) })
        wrap.addView(acts, ui.lp(t = 6, b = 14))
        val moves = (Dm.payments(d).map { Mv(false, it) } + Dm.increases(d).map { Mv(true, it) }).sortedWith(Comparator { a, b -> val x = a.o.optString("date"); val y = b.o.optString("date"); if (y < x) -1 else if (y > x) 1 else 0 })
        wrap.addView(ui.secH("سجل الحركات (${moves.size})"))
        if (moves.isEmpty()) wrap.addView(ui.tv("مفيش حركات متسجلة لسه.", 14f, 700, C.muted).apply { gravity = Gravity.CENTER; setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20)) }, ui.lp())
        for (m in moves) {
            val p = m.o
            val row = ui.hbox().apply { background = ui.shape(C.white, 16f); setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12)); layoutParams = ui.lp(b = 8) }
            val pic = FrameLayout(this).apply { background = ui.shape(if (m.inc) C.coralBg else C.greenBg, 12f)
                addView(ui.icon(if (m.inc) "plus" else "minus", 17, if (m.inc) C.coralD else C.green), FrameLayout.LayoutParams(ui.dp(17), ui.dp(17), Gravity.CENTER)) }
            row.addView(pic, LinearLayout.LayoutParams(ui.dp(36), ui.dp(36)).apply { marginEnd = ui.dp(10) })
            val pi = ui.vbox()
            pi.addView(ui.tv((if (m.inc) "زيادة + " else "سداد − ") + Dm.fmt(p.optDouble("amount", 0.0)) + " ج.م", 14f, 900))
            val nt = p.optString("note")
            pi.addView(ui.tv(Dm.fmtDate(p.optString("date")) + (if (nt.isNotEmpty()) " · $nt" else ""), 11.5f, 700, C.muted))
            row.addView(pi, LinearLayout.LayoutParams(0, WRAP, 1f))
            val x = FrameLayout(this).apply { background = ui.shape(C.lav, 9f); addView(ui.icon("x", 14, C.muted), FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER)) }
            ui.click(x, 0.9f) { if (m.inc) delInc(d, p.optString("id")) else delPayment(d, p.optString("id")) }
            row.addView(x, LinearLayout.LayoutParams(ui.dp(28), ui.dp(28)).apply { marginStart = ui.dp(10) })
            wrap.addView(row)
        }
        val br = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        br.addView(ui.btn("حذف", "ghostdanger", "x", true) { delDebt(d) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        br.addView(ui.btn("تعديل", "ghost") { openDebtForm(d) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.dp(10) })
        if (!Dm.settled(d)) br.addView(ui.btn("سداد كامل", "navy") { settleFull(d) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.dp(10) })
        wrap.addView(br, ui.lp(t = 14))
        main.addView(wrap, LinearLayout.LayoutParams(MATCH, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
    }

    // ---------------- sheets ----------------
    inner class Sheet {
        val dlg = Dialog(this@MainActivity, R.style.SheetDlg)
        val body = ui.vbox()
        var header: View? = null
        var footer: View? = null
        fun title(t: String) {
            val grab = View(this@MainActivity).apply { background = ui.shape(C.lav, 99f) }
            body.addView(grab, LinearLayout.LayoutParams(ui.dp(40), ui.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(10) })
            val hr = ui.hbox()
            hr.addView(ui.tv(t, 17f, 900), LinearLayout.LayoutParams(0, WRAP, 1f))
            val xb = FrameLayout(this@MainActivity).apply { background = ui.shape(C.lav, 10f) }
            xb.addView(ui.icon("x", 14, C.muted), FrameLayout.LayoutParams(ui.dp(14), ui.dp(14), Gravity.CENTER))
            ui.click(xb, 0.9f) { dismiss() }
            hr.addView(xb, LinearLayout.LayoutParams(ui.dp(30), ui.dp(30)).apply { marginStart = ui.dp(10) })
            body.addView(hr, ui.lp(b = 16))
        }
        fun add(v: View, lp: LinearLayout.LayoutParams = ui.lp()) = body.addView(v, lp)
        fun row(vararg v: View, bottom: Number = 0, top: Number = 6): LinearLayout {
            val r = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
            v.forEachIndexed { i, x -> r.addView(x, LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (i > 0) marginStart = ui.dp(10) }) }
            body.addView(r, ui.lp(t = top, b = bottom)); return r
        }
        fun dismiss() = dlg.dismiss()
        fun show() {
            val r = FrameLayout(this@MainActivity).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL; setOnClickListener { dlg.dismiss() } }
            val maxH = (resources.displayMetrics.heightPixels * 0.88).toInt()
            val hv = header
            val fv = footer
            val sc = CappedScroll(this@MainActivity, (if (hv != null) maxH - ui.dp(64) else maxH) - (if (fv != null) ui.dp(76) else 0)).apply { isVerticalScrollBarEnabled = false; isClickable = true }
            val pad = if (wide) 24 else 18; val vp = if (wide) 24 else 20
            body.setPadding(ui.dp(pad), if (hv != null) 0 else ui.dp(vp), ui.dp(pad), ui.dp(vp))
            sc.addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
            val holder = ui.vbox().apply { background = if (wide) ui.shape(C.bg, 26f) else ui.shapeTop(C.bg, 26f); clipToOutline = true; isClickable = true }
            if (hv != null) { hv.setPadding(ui.dp(pad), ui.dp(vp - 6), ui.dp(pad), ui.dp(10)); holder.addView(hv, ui.lp()) }
            holder.addView(sc, ui.lp())
            if (fv != null) { fv.setPadding(ui.dp(pad), ui.dp(12), ui.dp(pad), ui.dp(14)); fv.setBackgroundColor(C.bg); fv.elevation = ui.dp(6).toFloat(); holder.addView(fv, ui.lp()) }
            r.addView(holder, FrameLayout.LayoutParams(min(ui.dp(520), resources.displayMetrics.widthPixels), WRAP, if (wide) Gravity.CENTER else (Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)))
            dlg.setContentView(r)
            dlg.window?.apply { setLayout(MATCH, MATCH); setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }
            dlg.show()
            holder.translationY = ui.dp(60).toFloat(); holder.alpha = 0f
            holder.animate().translationY(0f).alpha(1f).setDuration(260).start()
        }
    }

    private fun confirmBox(t: String, x: String, ok: String = "danger", cb: () -> Unit) {
        val s = Sheet(); s.title(t)
        s.add(ui.tv(x, 13.5f, 700, C.muted).apply { setLineSpacing(0f, 1.5f) }, ui.lp(b = 18))
        s.row(ui.btn("رجوع", "ghost") { s.dismiss() }, ui.btn("تأكيد", ok) { s.dismiss(); cb() })
        s.show()
    }

    private class DateVal(var v: String?)
    private fun dateField(label: String, dv: DateVal, optional: Boolean): View {
        val t = ui.tv("", 14f, 600).apply { background = ui.shape(C.white, 14f); setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12)) }
        fun upd() { val s = dv.v; if (s.isNullOrEmpty()) { t.text = "اختر التاريخ"; t.setTextColor(C.muted) } else { t.text = Dm.fmtDate(s); t.setTextColor(C.navy) } }
        upd()
        ui.click(t, 0.99f) {
            val cur = dv.v?.takeIf { it.isNotEmpty() }?.let { Dm.parseD(it) } ?: LocalDate.now()
            val dp = DatePickerDialog(this, { _, y, m, d -> dv.v = String.format("%04d-%02d-%02d", y, m + 1, d); upd() }, cur.year, cur.monthValue - 1, cur.dayOfMonth)
            if (optional) dp.setButton(DialogInterface.BUTTON_NEUTRAL, "مسح") { _, _ -> dv.v = null; upd() }
            dp.show()
        }
        return ui.field(label, t)
    }
    private fun selectField(label: String, options: List<String>, get: () -> Int, set: (Int) -> Unit, last: Boolean = false): View {
        val t = ui.tv(options[get()], 14f, 700).apply { background = ui.shape(C.white, 14f); setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12)) }
        ui.click(t, 0.99f) {
            AlertDialog.Builder(this).setTitle(label).setSingleChoiceItems(options.toTypedArray(), get()) { dlg, which -> set(which); t.text = options[which]; dlg.dismiss() }.show()
        }
        return ui.field(label, t).apply { if (last) layoutParams = ui.lp(b = 0) }
    }
    private fun numStr(n: Double) = if (n == Math.floor(n) && !n.isInfinite()) n.toLong().toString() else n.toString()
    private fun parseNum(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

    // ---- debt form ----
    private fun openDebtForm(d: JSONObject?) {
        val s = Sheet()
        var saveFn: () -> Unit = {}
        s.header = ui.vbox().apply {
            addView(View(this@MainActivity).apply { background = ui.shape(0xFFC5CAE0.toInt(), 3f) }, LinearLayout.LayoutParams(ui.dp(44), ui.dp(5)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = ui.dp(10) })
            addView(ui.hbox().apply {
                addView(ui.tv(if (d != null) "تعديل الدين" else "إضافة دين جديد", 18f, 900), LinearLayout.LayoutParams(0, WRAP, 1f))
                val x = FrameLayout(this@MainActivity).apply { background = ui.shape(C.white, 19f); elevation = ui.dp(1).toFloat(); contentDescription = "إغلاق"
                    addView(ui.icon("x", 18, C.navy2), FrameLayout.LayoutParams(ui.dp(18), ui.dp(18), Gravity.CENTER)) }
                ui.click(x, 0.9f) { s.dismiss() }
                addView(x, LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)))
            }, ui.lp())
        }
        var dir = d?.optString("direction") ?: "onMe"
        var prio = d?.let { Dm.prio(it) } ?: 0
        val cfg = Dm.remCfg(d ?: JSONObject())
        val before = cfg.before.toMutableSet()
        var dueTimes = cfg.dueTimes; var overTimes = cfg.overTimes
        val created = DateVal(d?.optString("createdAt") ?: Dm.todayStr()); val dueV = DateVal(d?.let { Dm.due(it) }?.takeIf { it.isNotEmpty() })
        val segHost = ui.vbox()
        fun segDir() { segHost.removeAllViews()
            val sg = ui.seg()
            sg.addView(ui.segBtn("فلوس عليّ (أنا المدين)", dir == "onMe", C.coralBg, C.coralD) { dir = "onMe"; segDir() }, LinearLayout.LayoutParams(0, WRAP, 1f))
            sg.addView(ui.segBtn("فلوس لي (أنا الدائن)", dir == "toMe", C.greenBg, C.green) { dir = "toMe"; segDir() }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.dp(4) })
            segHost.addView(sg) }
        segDir(); s.add(ui.field("نوع الدين", segHost))
        val fPerson = ui.edit("مثال: أحمد محمود").apply { setText(d?.optString("person") ?: "") }
        s.add(ui.field("اسم الشخص", fPerson))
        var cat = if (d != null) Dm.catId(d) else "person"
        val catHost = ui.vbox()
        var catOpen = false
        fun catUi() { catHost.removeAllViews()
            val tgl = ui.btn(Dm.catLabel(cat) + " · اختيار رمز", "ghost", "cat_$cat", true) { catOpen = !catOpen; catUi() }
            catHost.addView(tgl)
            if (catOpen) {
                val rows = Dm.CATS.chunked(3)
                for (r in rows) {
                    val lr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    r.forEachIndexed { i, (id, label) ->
                        val on = id == cat
                        val cell = ui.vbox().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(ui.dp(4), ui.dp(10), ui.dp(4), ui.dp(10))
                            background = if (on) ui.shape(C.lav, 14f, C.navy, 2f) else ui.shape(C.white, 14f)
                            addView(ui.icon("cat_$id", 24, if (id == "mobile") C.brown else if (on) C.navy else C.muted), LinearLayout.LayoutParams(ui.dp(24), ui.dp(24)))
                            addView(ui.tv(label, 12f, 800, if (on) C.navy else C.muted).apply { gravity = Gravity.CENTER }, ui.lp(t = 6)) }
                        ui.click(cell, 0.96f) { cat = id; catOpen = false; catUi() }
                        lr.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (i > 0) marginStart = ui.dp(8) })
                    }
                    catHost.addView(lr, ui.lp(t = 8))
                }
            } }
        catUi(); s.add(ui.field("نوع الشخص أو المكان (اختياري)", catHost))
        val fPhone = ui.edit("مثال: 01012345678", InputType.TYPE_CLASS_PHONE).apply { setText(d?.optString("phone") ?: ""); textDirection = View.TEXT_DIRECTION_LTR; gravity = Gravity.CENTER_VERTICAL or Gravity.START }
        fPhone.setPaddingRelative(fPhone.paddingStart, fPhone.paddingTop, ui.dp(56), fPhone.paddingBottom)
        val phoneBox = FrameLayout(this); phoneBox.addView(fPhone, FrameLayout.LayoutParams(MATCH, WRAP))
        val pick = FrameLayout(this).apply { background = ui.shape(C.lav, 12f); contentDescription = "اختار من جهات الاتصال"
            addView(ui.icon("user", 20, C.navy2), FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER)) }
        ui.click(pick, 0.97f) {
            pickContact { number, name -> fPhone.setText(number); if (fPerson.text.toString().trim().isEmpty() && name.isNotEmpty()) fPerson.setText(name) }
        }
        phoneBox.addView(pick, FrameLayout.LayoutParams(ui.dp(42), ui.dp(42), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = ui.dp(6) })
        s.add(ui.field("رقم التليفون (اختياري)", phoneBox))
        val fAmount = ui.edit("0", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL).apply { setText(d?.let { numStr(it.optDouble("amount", 0.0)) } ?: "") }
        s.add(ui.field("المبلغ (ج.م)", fAmount))
        val more = ui.vbox()
        val hasExtra = d != null && (!Dm.due(d).isNullOrEmpty() || d.optString("notes").isNotEmpty() || Dm.prio(d) > 0)
        more.visibility = if (hasExtra) View.VISIBLE else View.GONE
        var moreBtn: TextView? = null
        fun moreLbl() { moreBtn?.text = if (more.visibility == View.VISIBLE) "خيارات إضافية  ▴" else "خيارات إضافية  ▾" }
        moreBtn = ui.tv("", 14f, 800, C.navy2).apply { gravity = Gravity.CENTER; background = ui.shape(C.lav, 14f); setPadding(ui.dp(14), ui.dp(13), ui.dp(14), ui.dp(13)) }
        moreLbl()
        ui.click(moreBtn, 0.98f) { more.visibility = if (more.visibility == View.VISIBLE) View.GONE else View.VISIBLE; moreLbl() }
        s.add(moreBtn, ui.lp(b = 14)); s.add(more)
        val fr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fr.addView(dateField("تاريخ التسجيل", created, false), LinearLayout.LayoutParams(0, WRAP, 1f))
        fr.addView(dateField("موعد السداد (اختياري)", dueV, true), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.dp(10) })
        more.addView(fr, ui.lp())
        val fNotes = ui.edit("اختياري: سبب الدين، طريقة السداد...", multiline = true).apply { setText(d?.optString("notes") ?: "") }
        val notesField = ui.field("ملاحظات", fNotes)
        val hasNote = !d?.optString("notes").isNullOrEmpty()
        var noteBtn: View? = null
        noteBtn = ui.btn("إضافة ملاحظة", "ghost", small = true) { notesField.visibility = View.VISIBLE; noteBtn?.visibility = View.GONE; fNotes.requestFocus() }
        notesField.visibility = if (hasNote) View.VISIBLE else View.GONE
        noteBtn?.visibility = if (hasNote) View.GONE else View.VISIBLE
        more.addView(noteBtn, ui.lp(b = 14)); more.addView(notesField, ui.lp())
        val prioHost = ui.vbox()
        fun segPrio() { prioHost.removeAllViews()
            val sg = ui.seg()
            sg.addView(ui.segBtn("عادية", prio == 0, C.lav, C.navy2) { prio = 0; segPrio() }, LinearLayout.LayoutParams(0, WRAP, 1f))
            sg.addView(ui.segBtn("مهمة", prio == 1, C.amberBg, C.amberText) { prio = 1; segPrio() }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.dp(4) })
            sg.addView(ui.segBtn("عالية", prio == 2, C.coralBg, C.coralD, "fire") { prio = 2; segPrio() }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.dp(4) })
            prioHost.addView(sg)
            prioHost.addView(ui.tv("الدين عالي الأولوية لو اتأخر بيظهر فورًا في قسم \"الديون المتأخرة جدًا\".", 11.5f, 700, C.muted).apply { setLineSpacing(0f, 1.5f) }, ui.lp(t = 6)) }
        segPrio(); more.addView(ui.field("الأولوية", prioHost), ui.lp())
        val remCfgBox = ui.vbox().apply { background = ui.shape(C.lav, 18f); setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12)) }
        var remindOn = d?.optBoolean("remind", false) ?: true
        var remOpen = false
        val remDefTxt = ui.tv("", 13f, 800, C.noteText)
        val remStrip = ui.hbox().apply { background = ui.shape(C.amberBg, 12f); setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10)); gravity = Gravity.CENTER_VERTICAL }
        remStrip.addView(remDefTxt, LinearLayout.LayoutParams(0, WRAP, 1f))
        fun syncRem() {
            remCfgBox.visibility = if (remindOn && remOpen) View.VISIBLE else View.GONE
            remStrip.visibility = if (remindOn && !remOpen) View.VISIBLE else View.GONE
            val same = before.toSortedSet().toList() == listOf(1, 2, 5, 10) && dueTimes == 3 && overTimes == 1
            val sm = Dm.remSummary(JSONObject().put("rem", JSONObject().put("before", JSONArray(before.sortedDescending())).put("dueTimes", dueTimes).put("overTimes", overTimes)))
            remDefTxt.text = if (same) "تذكير تلقائي: مفعّل" else "تذكير مخصص: مفعّل"
        }
        remStrip.addView(ui.tv("تعديل", 13f, 900, C.coralD).apply { paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG; setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4)) }.also { v -> ui.click(v, 0.95f) { remOpen = true; syncRem() } }, LinearLayout.LayoutParams(WRAP, WRAP))
        val tg = Toggle(this, ui, remindOn) { remindOn = it; syncRem() }
        val sw = ui.hbox().apply { background = ui.shape(C.white, 14f); setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            addView(ui.tv("فعّل التذكير بالموعد", 13.5f, 800), LinearLayout.LayoutParams(0, WRAP, 1f)); addView(tg) }
        more.addView(sw, ui.lp(b = 14))
        val beforeHost = ui.vbox()
        fun beforeOpts() { beforeHost.removeAllViews()
            val fl = Flow(this, ui.dp(7))
            for (n in listOf(10, 7, 5, 3, 2, 1)) {
                val on = before.contains(n)
                val b = ui.tv(n.toString(), 13f, 800, if (on) C.white else C.muted).apply { gravity = Gravity.CENTER; background = ui.shape(if (on) C.navy else C.white, 12f); minWidth = ui.dp(52); setPadding(ui.dp(14), ui.dp(9), ui.dp(14), ui.dp(9)) }
                ui.click(b, 0.95f) { if (before.contains(n)) before.remove(n) else before.add(n); beforeOpts() }
                fl.addView(b)
            }
            beforeHost.addView(fl) }
        beforeOpts()
        remCfgBox.addView(ui.field("ذكّرني قبل الموعد بـ (أيام)", beforeHost))
        remCfgBox.addView(selectField("مرات التذكير يوم السداد", listOf("مرة واحدة (9 ص)", "مرتين (9 ص، 6 م)", "3 مرات (9 ص، 2 م، 7 م)", "4 مرات (8 ص، 12 ظ، 4 م، 8 م)"), { dueTimes - 1 }, { dueTimes = it + 1 }))
        remCfgBox.addView(selectField("بعد الموعد (لو اتأخر) ذكّرني كل يوم لحد السداد", listOf("مرة في اليوم", "مرتين في اليوم", "3 مرات في اليوم"), { overTimes - 1 }, { overTimes = it + 1 }, true))
        syncRem()
        more.addView(remStrip, ui.lp(b = 14))
        more.addView(remCfgBox, ui.lp(b = 14))
        saveFn = save@{
            val person = fPerson.text.toString().trim()
            val amount = parseNum(fAmount.text.toString())
            if (person.isEmpty()) { toast("اكتب اسم الشخص"); return@save }
            if (amount == null || !(amount > 0)) { toast("اكتب مبلغ صحيح"); return@save }
            val phone = fPhone.text.toString().trim()
            val rem = JSONObject().put("before", JSONArray(before.sortedDescending())).put("dueTimes", dueTimes).put("overTimes", overTimes)
            val o = d ?: JSONObject().put("id", Dm.uid())
            if (phone.isEmpty()) o.remove("phone") else o.put("phone", phone)
            o.put("person", person).put("amount", amount).put("cat", cat).put("direction", dir).put("createdAt", created.v ?: Dm.todayStr())
                .put("dueDate", dueV.v?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL).put("notes", fNotes.text.toString().trim())
                .put("remind", remindOn).put("rem", rem).put("priority", prio)
            if (d == null) { o.put("payments", JSONArray()); state.getJSONArray("debts").put(o); toast("اتسجل الدين") } else toast("تم التعديل")
            save(); s.dismiss(); render()
        }
        s.footer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL
            addView(ui.btn("حفظ", "coral") { saveFn() }, LinearLayout.LayoutParams(0, WRAP, 2f))
            addView(ui.btn("إلغاء", "ghost") { s.dismiss() }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.dp(10) }) }
        s.show()
    }

    // ---- contact import ----
    private fun pickContact(cb: (String, String) -> Unit) {
        onPicked = cb
        val p = Store.prefs(this)
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            if (p.getBoolean("asked_contacts", false) && !shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) {
                toast("إذن جهات الاتصال مقفول. فعّله من إعدادات التطبيق أو اكتب الرقم بإيدك")
                try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } catch (e: Exception) {}
                return
            }
            p.edit().putBoolean("asked_contacts", true).apply()
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), RC_CONTACTS_PERM)
            return
        }
        launchPicker()
    }
    private fun launchPicker() {
        try { startActivityForResult(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), RC_PICK) }
        catch (e: Exception) { toast("مفيش تطبيق جهات اتصال متاح. اكتب الرقم بإيدك") }
    }

    // ---- payments ----
    private fun openPay() {
        val d = find(curDetail) ?: return
        val s = Sheet(); s.title("سداد / تنقيص من المبلغ")
        val fa = ui.edit("0", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        s.add(ui.field("المبلغ المسدد (ج.م)", fa))
        s.row(ui.btn("إلغاء", "ghost") { s.dismiss() }, ui.btn("سداد", "coral") {
            val amt = parseNum(fa.text.toString())
            if (amt == null || !(amt > 0)) { toast("اكتب مبلغ صحيح"); return@btn }
            val rem = Dm.remaining(d)
            if (amt > rem + 0.004) { toast("المبلغ أكبر من المتبقي (${Dm.fmt(rem)} ج.م)"); return@btn }
            arr(d, "payments").put(JSONObject().put("id", Dm.uid()).put("amount", amt).put("date", Dm.todayStr()).put("note", ""))
            save(); s.dismiss(); toast(if (Dm.remaining(d) <= 0.004) "اتسدد الدين بالكامل" else "اتسجل السداد"); render()
        })
        s.show()
    }
    private fun arr(d: JSONObject, k: String): JSONArray { var a = d.optJSONArray(k); if (a == null) { a = JSONArray(); d.put(k, a) }; return a!! }
    private fun openInc() {
        val d = find(curDetail) ?: return
        val s = Sheet(); s.title("زيادة المبلغ")
        s.add(ui.note("المتبقي على ${d.optString("person")}: ${Dm.fmt(Dm.remaining(d))} ج.م — المبلغ المضاف هيزوّد الإجمالي والمتبقي."), ui.lp(b = 14))
        val fa = ui.edit("0", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        s.add(ui.field("المبلغ المضاف (ج.م)", fa))
        val dv = DateVal(Dm.todayStr()); s.add(dateField("التاريخ", dv, false))
        val fn = ui.edit("اختياري"); s.add(ui.field("ملاحظة", fn))
        s.row(ui.btn("إلغاء", "ghost") { s.dismiss() }, ui.btn("إضافة", "coral") {
            val amt = parseNum(fa.text.toString())
            if (amt == null || !(amt > 0)) { toast("اكتب مبلغ صحيح"); return@btn }
            arr(d, "increases").put(JSONObject().put("id", Dm.uid()).put("amount", amt).put("date", dv.v ?: Dm.todayStr()).put("note", fn.text.toString().trim()))
            save(); s.dismiss(); toast("اتزوّد المبلغ"); render()
        })
        s.show()
    }
    private fun removeById(d: JSONObject, k: String, id: String) {
        val a = d.optJSONArray(k) ?: return; val n = JSONArray()
        for (i in 0 until a.length()) { val o = a.optJSONObject(i); if (o != null && o.optString("id") != id) n.put(o) }
        d.put(k, n)
    }
    private fun delInc(d: JSONObject, id: String) {
        val it = Dm.increases(d).firstOrNull { x -> x.optString("id") == id } ?: return
        if (Dm.total(d) - it.optDouble("amount", 0.0) < Dm.paid(d) - 0.004) { toast("مينفعش، المسدد أكبر من الإجمالي بعد الحذف"); return }
        confirmBox("حذف الزيادة؟", "الزيادة هتتشال من السجل والمتبقي هيقل بنفس القيمة.") { removeById(d, "increases", id); save(); render(); toast("اتحذفت الزيادة") }
    }
    private fun delPayment(d: JSONObject, id: String) {
        confirmBox("حذف عملية السداد؟", "العملية هتتشال من السجل والمبلغ هيرجع للمتبقي.") { removeById(d, "payments", id); save(); render(); toast("اتحذفت العملية") }
    }
    private fun settleFull(d: JSONObject) {
        val rem = Dm.remaining(d)
        confirmBox("سداد كامل؟", "هيتسجل سداد بقيمة ${Dm.fmt(rem)} ج.م وهيتقفل الدين.", "navy") {
            arr(d, "payments").put(JSONObject().put("id", Dm.uid()).put("amount", rem).put("date", Dm.todayStr()).put("note", "سداد كامل"))
            save(); render(); toast("اتسدد الدين بالكامل") }
    }
    private fun delDebt(d: JSONObject) {
        confirmBox("حذف الدين؟", "هيتمسح دين ${d.optString("person")} بكل سجل سداده. مفيش رجوع.") {
            val id = d.optString("id"); val a = state.getJSONArray("debts"); val n = JSONArray()
            for (i in 0 until a.length()) { val o = a.optJSONObject(i); if (o != null && o.optString("id") != id) n.put(o) }
            state.put("debts", n); curDetail = null; save(); show("list"); toast("اتحذف الدين") }
    }

    // ---- contact (call / whatsapp) ----
    private fun openContact() {
        val d = find(curDetail) ?: return
        val phone = d.optString("phone"); if (phone.isEmpty()) return
        val dg = Dm.phoneDigits(phone)
        if (dg.length < 7 || dg.length > 15) { toast("رقم التليفون مش صالح"); return }
        val s = Sheet(); s.title("تواصل")
        s.add(ui.note("${d.optString("person")} — $phone"), ui.lp(b = 14))
        s.row(ui.btn("مكالمة تليفون", "navy", "phone") { s.dismiss(); openLink(Intent(Intent.ACTION_DIAL, Uri.parse("tel:+$dg"))) }, bottom = 10, top = 0)
        s.row(ui.btn("محادثة واتساب", "green", "wa") { s.dismiss(); openLink(Intent(Intent.ACTION_VIEW, Uri.parse(Dm.waUrl(dg, d)))) }, bottom = 10, top = 0)
        s.row(ui.btn("إلغاء", "ghost") { s.dismiss() })
        s.show()
    }
    private fun openLink(i: Intent) { try { startActivity(i) } catch (e: Exception) { toast("مفيش تطبيق يفتح الرابط ده") } }
    private fun cardCall(d: JSONObject, kind: String) {
        val phone = d.optString("phone")
        if (phone.isEmpty()) { toast("مفيش رقم محفوظ للشخص ده"); return }
        val dg = Dm.phoneDigits(phone)
        if (dg.length < 7 || dg.length > 15) { toast("رقم التليفون مش صالح"); return }
        if (kind == "wa") openLink(Intent(Intent.ACTION_VIEW, Uri.parse(Dm.waUrl(dg, d))))
        else openLink(Intent(Intent.ACTION_DIAL, Uri.parse("tel:+$dg")))
    }

    // ---- reminders / notifications ----
    private fun notifPerm(): String {
        val nm = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        val perm = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (perm && nm.areNotificationsEnabled()) return "granted"
        if (Build.VERSION.SDK_INT >= 33 && !perm && !Store.prefs(this).getBoolean("asked_notif", false)) return "default"
        return "denied"
    }
    private fun notifStateText() = when (notifPerm()) {
        "granted" -> "إشعارات التذكير شغّالة. هتوصلك تنبيهات المتأخر والمستحق حتى والتطبيق مقفول."
        "denied" -> "إذن الإشعارات مقفول. فعّله من إعدادات الأندرويد عشان توصلك التذكيرات والتطبيق مقفول."
        else -> "فعّل إذن الإشعارات عشان توصلك تنبيهات السداد والتطبيق مقفول."
    }
    private fun askNotif() {
        val p = Store.prefs(this)
        val denied = Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (denied && (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) || !p.getBoolean("asked_notif", false))) {
            p.edit().putBoolean("asked_notif", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), RC_NOTIF)
        } else {
            toast("الإشعارات مترفوضة من النظام: فعّلها من إعدادات التطبيق")
            try { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) } catch (e: Exception) {}
        }
    }
    private data class Five(val a: Int, val b: Int, val c: String, val d: String, val e: String)
    private fun openBell() {
        val s = Sheet(); remSheet = s; s.title("التذكيرات")
        s.add(ui.note(notifStateText()), ui.lp(b = 14))
        val rs = Dm.reminders(state)
        if (rs.isEmpty()) s.add(ui.empty("relax", "مفيش تذكيرات دلوقتي.\nكل الديون في الأمان.", 26))
        for (r in rs) {
            val nm = r.d.optString("person"); val rem = Dm.fmt(Dm.remaining(r.d))
            val f = when (r.kind) {
                "vlate" -> Five(C.coral, C.white, "alert", "$nm — متأخر جدًا ${Dm.lateWord(r.days)}", "المتبقي $rem ج.م · أولوية عالية")
                "late" -> Five(C.coralBg, C.coralD, "clock", "$nm — متأخر ${Dm.lateWord(r.days)}", "المتبقي $rem ج.م · فتّش عليه")
                "today" -> Five(C.amberBg, C.amberText, "cal", "$nm — موعد السداد النهارده", "المتبقي $rem ج.م")
                else -> Five(C.lav, C.navy, "bell", "$nm — باقي ${Dm.dayWord(r.days)} على السداد", "المتبقي $rem ج.م" + (if (r.hit) " · تذكير النهارده" else ""))
            }
            val item = ui.hbox().apply { background = if (r.kind == "vlate") ui.shape(C.white, 16f, C.coral, 2f) else ui.shape(C.white, 16f); setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12)) }
            val box = FrameLayout(this).apply { background = ui.shape(f.a, 13f); addView(ui.icon(f.c, 19, f.b), FrameLayout.LayoutParams(ui.dp(19), ui.dp(19), Gravity.CENTER)) }
            item.addView(box, LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)).apply { marginEnd = ui.dp(11) })
            val tx = ui.vbox(); tx.addView(ui.tv(f.d, 13f, 800).apply { setLineSpacing(0f, 1.4f) }); tx.addView(ui.tv(f.e, 11.5f, 700, C.muted))
            item.addView(tx, LinearLayout.LayoutParams(0, WRAP, 1f))
            s.add(item, ui.lp(b = 9))
        }
        if (notifPerm() != "granted") s.add(ui.btn(if (notifPerm() == "denied") "فتح إعدادات الإشعارات" else "تفعيل إشعارات النظام", "coral") { askNotif() }, ui.lp(t = 6))
        s.row(ui.btn("تم", "navy") { s.dismiss() }, top = 8)
        s.show()
    }

    // ---- settings / backup ----
    private fun openSettings() {
        val s = Sheet(); s.title("الإعدادات والنسخ الاحتياطي")
        s.add(ui.note("بياناتك متخزنة محليًا على جهازك بس. خد نسخة احتياطية كل فترة، وتقدر ترجعها على أي جهاز، وهي نفس ملف النسخة بتاع تطبيق الأندرويد ونسخة الويب."), ui.lp(b = 14))
        s.row(ui.btn("تصدير نسخة احتياطية", "navy") { s.dismiss(); exportData() }, bottom = 10)
        s.row(ui.btn("استيراد نسخة", "ghost") {
            s.dismiss()
            try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), RC_IMPORT) } catch (e: Exception) { toast("تعذّر فتح مدير الملفات") }
        }, bottom = 10)
        val fv = ui.edit("", InputType.TYPE_CLASS_NUMBER).apply { setText(vl.toString()) }
        s.add(ui.field("الدين يتحسب \"متأخر جدًا\" بعد (أيام تأخير)", fv), ui.lp(t = 6))
        s.row(ui.btn("حفظ", "ghost") {
            val v = fv.text.toString().trim().toIntOrNull()
            if (v == null || v < 1) { toast("اكتب عدد أيام صحيح"); return@btn }
            state.getJSONObject("settings").put("vlateDays", v); save(); render(); toast("اتحفظ")
        }, bottom = 10)
        s.row(ui.btn("إرسال إشعار تجريبي", "navy") {
            if (notifPerm() != "granted") { toast("فعّل إذن الإشعارات الأول عشان التجربة"); askNotif(); return@btn }
            Reminders.postTest(this); toast("اتبعت إشعار تجريبي، بص على شريط الإشعارات")
        }, top = 6, bottom = 10)
        s.row(ui.btn("تواصل مع المطور", "green", "wa") { s.dismiss(); openLink(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/201065290347"))) }, top = 6, bottom = 10)
        s.row(ui.btn("صل على النبي ﷺ", "ghost") { toast("اللهم صل وسلم على نبينا محمد ﷺ") }, bottom = 10)
        s.row(ui.btn("إغلاق", "ghost") { s.dismiss() })
        s.show()
    }
    private fun exportData() {
        pendingExportJson = state.toString(2)
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "doyouni-backup-${Dm.todayStr()}.json")
        try { startActivityForResult(i, RC_EXPORT) } catch (e: Exception) { toast("تعذّر فتح مدير الملفات") }
    }

    // ---------------- results ----------------
    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        if (rc == RC_NOTIF) { Reminders.fireDue(this); if (remSheet?.dlg?.isShowing == true) { remSheet?.dlg?.dismiss(); openBell() } }
        if (rc == RC_CONTACTS_PERM) {
            if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) launchPicker()
            else toast("محتاج إذن جهات الاتصال عشان تختار رقم. تقدر تكتب الرقم بإيدك")
        }
    }
    override fun onActivityResult(rc: Int, res: Int, data: Intent?) {
        super.onActivityResult(rc, res, data)
        val uri = data?.data
        when (rc) {
            RC_PICK -> if (res == RESULT_OK && uri != null) {
                try {
                    contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val num = (c.getString(0) ?: "").replace(Regex("[\\s\\-().]"), "")
                            onPicked?.invoke(num, c.getString(1) ?: "")
                        }
                    }
                } catch (e: Exception) { toast("تعذّر قراءة جهة الاتصال. اكتب الرقم بإيدك") }
            }
            RC_EXPORT -> {
                if (res == RESULT_OK && uri != null && pendingExportJson != null) {
                    try { contentResolver.openOutputStream(uri, "wt")?.use { it.write(pendingExportJson!!.toByteArray(Charsets.UTF_8)) }; toast("اتصدّرت نسخة احتياطية") }
                    catch (e: Exception) { toast("تعذّر حفظ الملف") }
                }
                pendingExportJson = null
            }
            RC_IMPORT -> if (res == RESULT_OK && uri != null) {
                try {
                    val txt = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                    val st = Dm.parseState(txt)
                    if (st != null) { state = st; save(); render(); toast("اتستوردت البيانات") } else toast("الملف مش صالح")
                } catch (e: Exception) { toast("الملف مش صالح") }
            }
        }
    }
}
