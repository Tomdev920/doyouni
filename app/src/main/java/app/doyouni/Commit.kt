package app.doyouni

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * الالتزام — monthly recurring or a total split over N months.
 * Same JSON shape as the web build (state.commitments) so a backup moves between them untouched.
 * Commitments are never added into the debt total; they get their own monthly line on home.
 */
object Com {
    fun list(st: JSONObject): List<JSONObject> = Dm.list(st.optJSONArray("commitments"))
    fun arr(st: JSONObject): JSONArray {
        var a = st.optJSONArray("commitments")
        if (a == null) { a = JSONArray(); st.put("commitments", a) }
        return a!!
    }
    fun active(c: JSONObject): Boolean = c.optBoolean("active", true)
    fun kind(c: JSONObject): String = if (c.optString("kind") == "split") "split" else "monthly"
    fun perMonth(c: JSONObject): Double {
        val months = Math.max(1, c.optInt("months", 1))
        return if (kind(c) == "monthly") c.optDouble("amount", 0.0) else Math.round(c.optDouble("amount", 0.0) / months).toDouble()
    }
    fun payments(c: JSONObject): List<JSONObject> = Dm.list(c.optJSONArray("payments"))
    fun paidOf(c: JSONObject): Double = payments(c).sumOf { it.optDouble("amount", 0.0) }
    fun leftOf(c: JSONObject): Double = if (kind(c) == "monthly") 0.0 else Math.max(0.0, c.optDouble("amount", 0.0) - paidOf(c))
    fun monthsLeftOf(c: JSONObject): Int =
        if (kind(c) == "monthly") 0 else Math.max(0, c.optInt("months", 0) - payments(c).size)
    fun monthlyTotal(st: JSONObject): Double = list(st).filter { active(it) }.sumOf { perMonth(it) }

    private fun lastDay(y: Int, m: Int): Int = LocalDate.of(y, m, 1).lengthOfMonth()
    fun addMonths(iso: String, n: Int): String {
        val d = Dm.parseD(iso)
        val x = d.withDayOfMonth(1).plusMonths(n.toLong())
        val day = Math.min(d.dayOfMonth, x.lengthOfMonth())
        return x.withDayOfMonth(day).toString()
    }
    fun nextDueFor(day: Int): String {
        val t = LocalDate.now(); val dd = Math.max(1, Math.min(28, day))
        var d = LocalDate.of(t.year, t.monthValue, Math.min(dd, lastDay(t.year, t.monthValue)))
        if (d < t) {
            val nx = t.withDayOfMonth(1).plusMonths(1)
            d = LocalDate.of(nx.year, nx.monthValue, Math.min(dd, lastDay(nx.year, nx.monthValue)))
        }
        return d.toString()
    }
    fun nextDue(c: JSONObject): String {
        val n = c.optString("nextDue"); if (n.isNotEmpty()) return n
        return nextDueFor(c.optInt("dueDay", 5))
    }
    fun payAmount(c: JSONObject): Double =
        if (kind(c) == "monthly") c.optDouble("amount", 0.0) else Math.min(perMonth(c), leftOf(c))

    /** Pay this month: log it, roll nextDue one month forward, close a split when its months run out. */
    fun pay(st: JSONObject, c: JSONObject): Boolean {
        if (!active(c)) return false
        val amt = payAmount(c)
        if (amt <= 0.004) return false
        var a = c.optJSONArray("payments"); if (a == null) { a = JSONArray(); c.put("payments", a) }
        a.put(JSONObject().put("id", Dm.uid()).put("date", Dm.todayStr()).put("amount", amt))
        c.put("nextDue", addMonths(nextDue(c), 1))
        if (kind(c) == "split" && monthsLeftOf(c) <= 0) { c.put("active", false); c.put("closedAt", Dm.todayStr()) }
        return true
    }
    fun sub(c: JSONObject): String {
        val done = !active(c)
        return if (kind(c) == "monthly")
            "كل شهر · يوم ${c.optInt("dueDay", 5)}" + (if (done) "" else " · الجاي ${Dm.fmtDate(nextDue(c))}")
        else "فاضل ${monthsLeftOf(c)} من ${c.optInt("months", 0)} شهر" + (if (done) "" else " · الجاي ${Dm.fmtDate(nextDue(c))}")
    }
}

/** The التزام UI: the home section, its cards, the detail sheet and the add form. */
class Comms(private val a: MainActivity) {
    private val ui get() = a.ui
    private val st get() = a.state

    fun renderHomeSection(host: LinearLayout) {
        val all = Com.list(st)
        if (all.isEmpty()) return
        val total = Com.monthlyTotal(st)
        val line = ui.hbox().apply {
            background = ui.shape(C.white, 16f); elevation = ui.dp(2).toFloat()
            setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11))
            addView(ui.tv("التزاماتك الشهرية", 12.5f, 700, C.muted), LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(ui.tv(ui.sp(Dm.fmt(total), "ج.م في الشهر", 10, C.muted), 15f, 900, C.navy))
        }
        host.addView(line, ui.lp(t = 14).apply { marginStart = ui.dp(2); marginEnd = ui.dp(2) })
        val sec = ui.vbox()
        val head = ui.secH("الالتزامات", "clock", C.navy)
        head.addView(View(a), LinearLayout.LayoutParams(0, 1, 1f))
        head.addView(ui.tv("مش محسوبة في إجمالي الدين", 10.5f, 700, C.coralD))
        sec.addView(head)
        sec.addView(ui.grid(all.sortedBy { Com.nextDue(it) }.map { card(it) }, if (a.colsUi >= 2) a.colsUi else 1), ui.lp(t = 4))
        host.addView(sec, ui.lp(t = 18))
    }

    fun card(c: JSONObject): View {
        val done = !Com.active(c)
        val monthly = Com.kind(c) == "monthly"
        val amt = if (monthly) c.optDouble("amount", 0.0) else Com.leftOf(c)
        val v = ui.card().apply { layoutParams = ui.lp(b = 10); if (done) alpha = 0.55f }
        val row = ui.hbox()
        val info = ui.vbox()
        val nm = ui.hbox()
        nm.addView(ui.icon("clock", 16, C.navy2), LinearLayout.LayoutParams(ui.dp(16), ui.dp(16)).apply { marginEnd = ui.dp(5) })
        nm.addView(ui.tv(c.optString("title"), 15f, 800).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, WRAP, 1f))
        info.addView(nm)
        val fl = Flow(a, ui.dp(6))
        fl.addView(ui.chip(if (monthly) "شهري متكرر" else "مقسوم على ${c.optInt("months", 0)} شهر", C.lav, C.navy2))
        if (done) fl.addView(ui.chip("خلص", C.greenBg, C.greenD))
        info.addView(fl, ui.lp(t = 4))
        info.addView(ui.tv(Com.sub(c), 11.5f, 700, C.muted).apply { setLineSpacing(0f, 1.4f) }, ui.lp(t = 3))
        val amtCol = ui.vbox().apply { gravity = Gravity.START }
        amtCol.addView(ui.tv(ui.sp(Dm.fmt(amt), "ج.م", 10, C.muted), 15f, 900, C.navy).apply { background = ui.shape(C.lav, 12f); setPadding(ui.dp(10), ui.dp(5), ui.dp(10), ui.dp(5)) })
        amtCol.addView(ui.tv(if (monthly) "الشهر ده" else "الباقي", 11f, 700, C.muted), ui.lp(t = 2))
        row.addView(amtCol, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = ui.dp(12) })
        row.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f))
        v.addView(row)
        if (!done) {
            val b = ui.btn("ادفع الشهر ده", "green", "check", true) { payNow(c) }
            v.addView(b, ui.lp(t = 10))
        }
        ui.click(v, 0.98f) { open(c) }
        return v
    }

    fun payNow(c: JSONObject) {
        if (!Com.pay(st, c)) { a.toast("الالتزام متوقف"); return }
        val closed = !Com.active(c)
        a.save(); a.render()
        a.toast(if (closed) "خلصت الالتزام كله، اتقفل" else "تم تسجيل دفع الشهر ده")
    }

    fun open(c: JSONObject) {
        val s = a.Sheet(); s.title(c.optString("title"))
        val monthly = Com.kind(c) == "monthly"
        val note = if (monthly)
            "التزام شهري — ${Dm.fmt(c.optDouble("amount", 0.0))} ج.م كل شهر، يوم ${c.optInt("dueDay", 5)}. بيتجدد لوحده لحد ما توقفه."
        else
            "مبلغ ${Dm.fmt(c.optDouble("amount", 0.0))} ج.م مقسوم على ${c.optInt("months", 0)} شهر — ${Dm.fmt(Com.perMonth(c))} ج.م في الشهر."
        s.add(ui.note(note), ui.lp(b = 14))
        fun kv(l: String, v: String, col: Int = C.navy): View = ui.hbox().apply {
            background = ui.shape(C.white, 14f); setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11)); layoutParams = ui.lp(b = 8)
            addView(ui.tv(l, 13f, 700), LinearLayout.LayoutParams(0, WRAP, 1f)); addView(ui.tv(v, 13f, 900, col))
        }
        s.add(kv(if (Com.active(c)) "الدفعة الجاية" else "الحالة", if (Com.active(c)) Dm.fmtDate(Com.nextDue(c)) else "متوقف"))
        if (!monthly) {
            s.add(kv("الباقي", "${Dm.fmt(Com.leftOf(c))} ج.م"))
            s.add(kv("الشهور", "${Com.monthsLeftOf(c)} من ${c.optInt("months", 0)}"))
        }
        val fa = ui.edit("0", android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL)
            .apply { setText(Dm.fmt(c.optDouble("amount", 0.0)).replace(",", "")) }
        s.add(ui.field("المبلغ ${if (monthly) "الشهري" else "الكلي"} (ج.م)", fa), ui.lp(t = 6))
        s.row(ui.btn("حفظ المبلغ", "ghost") {
            val v = fa.text.toString().trim().replace(',', '.').toDoubleOrNull()
            if (v == null || !(v > 0)) { a.toast("اكتب مبلغ صحيح"); return@btn }
            c.put("amount", v); a.save(); s.dismiss(); a.render(); a.toast("تم تعديل المبلغ")
        }, top = 6, bottom = 12)
        s.add(ui.secH("سجل الدفع (${Com.payments(c).size})"))
        val pays = Com.payments(c).reversed()
        if (pays.isEmpty()) s.add(ui.tv("لسه مفيش دفعات.", 13f, 700, C.muted).apply { gravity = Gravity.CENTER; setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16)) })
        for (p in pays) {
            s.add(ui.hbox().apply {
                background = ui.shape(C.white, 14f); setPadding(ui.dp(14), ui.dp(11), ui.dp(14), ui.dp(11)); layoutParams = ui.lp(b = 8)
                addView(ui.tv(Dm.fmtDate(p.optString("date")), 12.5f, 700, C.muted), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(ui.tv("${Dm.fmt(p.optDouble("amount", 0.0))} ج.م", 13f, 900, C.greenD))
            })
        }
        s.row(ui.btn(if (Com.active(c)) "إيقاف مؤقت" else "استئناف", "ghost") {
            if (Com.active(c)) { c.put("active", false); c.put("paused", true) }
            else {
                c.put("active", true); c.put("paused", false)
                c.put("nextDue", Com.nextDueFor(c.optInt("dueDay", Dm.parseD(Com.nextDue(c)).dayOfMonth)))
            }
            a.save(); s.dismiss(); a.render(); a.toast(if (Com.active(c)) "رجع يشتغل" else "متوقف مؤقتًا")
        }, top = 12, bottom = 10)
        s.row(ui.btn("إيقاف نهائي", "ghostdanger") {
            c.put("active", false); c.put("paused", false); c.put("stopped", true)
            a.save(); s.dismiss(); a.render(); a.toast("الالتزام وقف خلاص")
        }, bottom = 10)
        if (Com.active(c)) s.row(ui.btn("ادفع الشهر ده", "coral") { s.dismiss(); payNow(c) }, bottom = 10)
        s.row(ui.btn("إغلاق", "ghost") { s.dismiss() })
        s.show()
    }

    fun form() {
        val s = a.Sheet(); s.title("إضافة التزام")
        val fTitle = ui.edit("مثال: إيجار الشقة")
        s.add(ui.field("اسم الالتزام", fTitle))
        var shape = "monthly"
        val host = ui.vbox()
        val fAmount = ui.edit("0", android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val amountLbl = ui.tv("المبلغ الشهري (ج.م)", 12.5f, 800, C.navy2)
        val fDay = ui.edit("5", android.text.InputType.TYPE_CLASS_NUMBER).apply { setText("5") }
        val fMonths = ui.edit("12", android.text.InputType.TYPE_CLASS_NUMBER).apply { setText("12") }
        val splitBox = ui.field("عدد الشهور", fMonths).apply { visibility = View.GONE }
        fun sync() {
            amountLbl.text = if (shape == "monthly") "المبلغ الشهري (ج.م)" else "المبلغ الكلي (ج.م)"
            splitBox.visibility = if (shape == "split") View.VISIBLE else View.GONE
            host.removeAllViews()
            val sg = ui.seg()
            sg.addView(ui.segBtn("شهري متكرر", shape == "monthly", C.lav, C.navy2) { shape = "monthly"; sync() }, LinearLayout.LayoutParams(0, WRAP, 1f))
            sg.addView(ui.segBtn("مبلغ مقسوم على شهور", shape == "split", C.lav, C.navy2) { shape = "split"; sync() }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.dp(4) })
            host.addView(sg)
            host.addView(ui.tv(if (shape == "monthly") "بيتكرر كل شهر لحد ما توقفه." else "المبلغ بيتقسم على الشهور، وكل شهر بتدفع جزء.",
                11.5f, 700, C.muted), ui.lp(t = 6))
        }
        sync(); s.add(ui.field("نوع الالتزام", host))
        s.add(amountLbl, ui.lp(b = 6))
        s.add(fAmount, ui.lp(b = 14))
        s.add(ui.field("يوم الاستحقاق في الشهر (1-28)", fDay))
        s.add(splitBox)
        s.row(ui.btn("حفظ", "coral") {
            val title = fTitle.text.toString().trim()
            val amount = fAmount.text.toString().trim().replace(',', '.').toDoubleOrNull()
            if (title.isEmpty()) { a.toast("اكتب اسم الالتزام"); return@btn }
            if (amount == null || !(amount > 0)) { a.toast("اكتب مبلغ صحيح"); return@btn }
            val day = Math.max(1, Math.min(28, fDay.text.toString().trim().toIntOrNull() ?: 5))
            val c = JSONObject().put("id", Dm.uid()).put("title", title).put("amount", amount)
                .put("kind", shape).put("catLabel", "التزام").put("icon", "clock")
                .put("active", true).put("payments", JSONArray()).put("createdAt", Dm.todayStr()).put("dueDay", day)
            if (shape == "split") c.put("months", Math.max(2, Math.min(60, fMonths.text.toString().trim().toIntOrNull() ?: 12)))
            c.put("nextDue", Com.nextDueFor(day))
            Com.arr(st).put(c)
            a.save(); s.dismiss(); a.render(); a.toast("تم حفظ الالتزام")
        }, ui.btn("إلغاء", "ghost") { s.dismiss() })
        s.show()
    }
}
