package app.doyouni

import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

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
    fun paused(c: JSONObject): Boolean = !active(c) && c.optBoolean("paused", false)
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

    fun sameMonth(a: String?, b: String?): Boolean {
        val x = a.orEmpty()
        val y = b.orEmpty()
        return x.length >= 7 && y.length >= 7 && x.substring(0, 7) == y.substring(0, 7)
    }

    fun paidThisMonth(c: JSONObject): Boolean =
        kind(c) == "monthly" && payments(c).any { sameMonth(it.optString("date"), Dm.todayStr()) }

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
    fun pay(st: JSONObject, c: JSONObject, force: Boolean = false): String {
        if (!active(c)) return "stopped"
        if (kind(c) == "monthly" && paidThisMonth(c) && !force) return "already"
        val amt = payAmount(c)
        if (amt <= 0.004) return "invalid"
        var a = c.optJSONArray("payments"); if (a == null) { a = JSONArray(); c.put("payments", a) }
        a.put(JSONObject().put("id", Dm.uid()).put("date", Dm.todayStr()).put("amount", amt))
        c.put("nextDue", addMonths(nextDue(c), 1))
        if (kind(c) == "split" && monthsLeftOf(c) <= 0) { c.put("active", false); c.put("closedAt", Dm.todayStr()) }
        return "ok"
    }

    fun deletePayment(c: JSONObject, index: Int): Boolean {
        val arr = c.optJSONArray("payments") ?: return false
        if (index < 0 || index >= arr.length()) return false
        arr.remove(index)
        if (kind(c) == "monthly") {
            c.put("nextDue", addMonths(nextDue(c), -1))
        }
        if (!active(c) && !c.optBoolean("stopped", false)) {
            c.put("active", true)
            c.put("paused", false)
            c.remove("closedAt")
        }
        return true
    }

    fun sub(c: JSONObject): String {
        val done = !active(c)
        return if (kind(c) == "monthly")
            "كل شهر · يوم ${c.optInt("dueDay", 5)}" + (if (done) "" else " · الجاي ${Dm.fmtDate(nextDue(c))}")
        else "فاضل ${monthsLeftOf(c)} من ${c.optInt("months", 0)} شهر" + (if (done) "" else " · الجاي ${Dm.fmtDate(nextDue(c))}")
    }
}

/** The التزام UI styled atom-for-atom to match the web design (#commSec, .comm-line, .card.comm, .cpay, #ovCom). */
class Comms(private val a: MainActivity) {
    private val ui get() = a.ui
    private val st get() = a.state

    fun renderHomeSection(host: LinearLayout) {
        val all = Com.list(st)
        if (all.isEmpty() || !a.isComFilterActive()) return
        val wrap = ui.vbox().apply {
            setPadding(ui.u(21.7), ui.u(10), ui.u(21.7), 0)
        }
        val total = Com.monthlyTotal(st)
        val line = ui.hbox().apply {
            background = ui.shape(C.white, 16.5f, C.line, 1f)
            ui.shadow(this, 4f, 0x161F2933)
            setPadding(ui.u(14), ui.u(11), ui.u(14), ui.u(11))
            addView(ui.tv("التزاماتك الشهرية", 11.6f, 600, C.muted), LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(ui.tv(ui.sp(Dm.fmt(total), "ج.م في الشهر", 9.8f, C.muted, 600), 14f, 800, C.navy))
        }
        wrap.addView(line, ui.lp(b = 10))

        val head = ui.hbox().apply {
            setPadding(ui.u(2), ui.u(6), ui.u(2), ui.u(4))
            addView(ui.tv("الالتزامات", 12.4f, 700, C.ink))
            addView(ui.tv("مش محسوبة في إجمالي الدين", 10.2f, 500, C.coralD), ui.lp(w = WRAP, l = 7))
        }
        wrap.addView(head, ui.lp(b = 2))
        val cols = if (a.colsUi >= 2) a.colsUi else 1
        wrap.addView(ui.grid(all.sortedBy { Com.nextDue(it) }.map { card(it) }, cols, gap = 10, rowGap = 9.5f), ui.lp(t = 2))
        host.addView(wrap, ui.lp())
    }

    fun card(c: JSONObject): View {
        val done = !Com.active(c)
        val paused = Com.paused(c)
        val paidNow = Com.paidThisMonth(c)
        val monthly = Com.kind(c) == "monthly"
        val amt = if (monthly) c.optDouble("amount", 0.0) else Com.leftOf(c)
        val amtStr = Dm.fmt(amt)
        val smallAmt = amtStr.length > 9

        val v = ui.vbox().apply {
            background = ui.shape(C.white, 19.9f, C.line, 1f)
            ui.shadow(this, 6f, 0x1E1F2933)
            setPadding(ui.u(14.7), ui.u(14.7), ui.u(14.7), ui.u(14.7))
            if (done) alpha = 0.55f
        }

        val top = ui.hbox().apply { gravity = Gravity.TOP }
        val info = ui.vbox()
        val nm = ui.hbox()
        nm.addView(ui.icon("clock", 17.3f, C.navy2), LinearLayout.LayoutParams(ui.u(17.3), ui.u(17.3)).apply { marginEnd = ui.u(6.6) })
        nm.addView(ui.tv(c.optString("title"), 13.5f, 600, C.ink).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        info.addView(nm)
        info.addView(ui.tv("التزام · التزام", 10.1f, 500, C.muted), ui.lp(l = 23.9, t = 2))

        val amtCol = ui.vbox().apply { gravity = Gravity.END }
        amtCol.addView(ui.tv(ui.sp(amtStr, "ج.م", 9.5f, C.muted, 600), if (smallAmt) 10.6f else 15.6f, 700, C.navy).apply {
            maxLines = 1
        })
        amtCol.addView(ui.tv(if (monthly) "الشهر ده" else "الباقي", 10.1f, 500, C.muted), ui.lp(w = WRAP, t = 2))

        top.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f))
        top.addView(amtCol, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ui.u(10) })
        v.addView(top)

        val fl = Flow(a, ui.u(6))
        fl.addView(ui.chip(if (monthly) "شهري متكرر" else "مقسوم على ${c.optInt("months", 0)} شهر", C.tint, C.navy))
        if (paused) fl.addView(ui.chip("متوقف مؤقتًا", C.field, C.muted))
        else if (done) fl.addView(ui.chip("خلص", C.greenBg, C.greenD))
        v.addView(fl, ui.lp(l = 23.9, t = 8))

        v.addView(ui.tv(Com.sub(c), 10.1f, 500, C.muted).apply { setLineSpacing(0f, 1.4f) }, ui.lp(l = 23.9, t = 6))

        when {
            paused -> {
                val pBtn = ui.tv("متوقف مؤقتًا", 12.4f, 700, C.muted).apply {
                    gravity = Gravity.CENTER
                    background = ui.shape(C.field, 12f)
                    setPadding(ui.u(10), ui.u(10), ui.u(10), ui.u(10))
                    minimumHeight = ui.u(42)
                }
                v.addView(pBtn, ui.lp(t = 9))
            }
            done -> Unit
            paidNow -> {
                val paidBtn = ui.tv("دفعت شهر ده ✓", 12.4f, 800, C.navy2).apply {
                    gravity = Gravity.CENTER
                    background = ui.shape(C.field, 12f)
                    setPadding(ui.u(10), ui.u(10), ui.u(10), ui.u(10))
                    minimumHeight = ui.u(42)
                }
                ui.click(paidBtn, 0.99f) {
                    a.toast("شهر ده اتدفع خلاص — افتح الالتزام لو عايز تسجل الشهر الجاي")
                }
                v.addView(paidBtn, ui.lp(t = 9))
            }
            else -> {
                val payBtn = ui.tv("ادفع الشهر ده", 12.4f, 800, C.white).apply {
                    gravity = Gravity.CENTER
                    background = ui.shape(C.navy, 12f)
                    setPadding(ui.u(10), ui.u(10), ui.u(10), ui.u(10))
                    minimumHeight = ui.u(42)
                }
                ui.click(payBtn, 0.98f) { payNow(c, force = false) }
                v.addView(payBtn, ui.lp(t = 9))
            }
        }
        ui.click(v, 0.98f) { open(c) }
        return v
    }

    fun payNow(c: JSONObject, force: Boolean = false, reopen: Boolean = false) {
        when (Com.pay(st, c, force)) {
            "stopped" -> { a.toast("الالتزام متوقف"); return }
            "already" -> { a.toast("شهر ده اتدفع خلاص — افتح الالتزام لو عايز تسجل الشهر الجاي"); return }
            "invalid" -> { a.toast("مبلغ الالتزام غير صالح"); return }
        }
        val closed = !Com.active(c)
        a.save(); a.render()
        if (reopen) open(c)
        a.toast(if (closed) "خلصت الالتزام كله، اتقفل" else "تم تسجيل دفع الشهر ده")
    }

    fun open(c: JSONObject) {
        val s = a.Sheet(); s.title(c.optString("title"))
        val monthly = Com.kind(c) == "monthly"
        val paidNow = Com.paidThisMonth(c)
        val note = if (monthly)
            "التزام شهري — ${Dm.fmt(c.optDouble("amount", 0.0))} ج.م كل شهر، يوم ${c.optInt("dueDay", 5)}. بيتجدد لوحده لحد ما توقفه."
        else
            "مبلغ ${Dm.fmt(c.optDouble("amount", 0.0))} ج.م مقسوم على ${c.optInt("months", 0)} شهر — ${Dm.fmt(Com.perMonth(c))} ج.م في الشهر."
        s.add(ui.note(note), ui.lp(t = 4, b = 12))

        fun kv(l: String, v: String, col: Int = C.navy): View = ui.hbox().apply {
            background = ui.shape(C.white, 16.5f, C.fieldBorder, 1f)
            setPadding(ui.u(14), ui.u(11), ui.u(14), ui.u(11))
            layoutParams = ui.lp(b = 10)
            addView(ui.tv(l, 11.6f, 600, C.muted), LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(ui.tv(v, 14f, 800, col))
        }
        s.add(kv(if (Com.active(c)) "الدفعة الجاية" else "الحالة", if (Com.active(c)) Dm.fmtDate(Com.nextDue(c)) else if (Com.paused(c)) "متوقف مؤقتًا" else "متوقف"))
        if (!monthly) {
            s.add(kv("الباقي", "${Dm.fmt(Com.leftOf(c))} ج.م"))
            s.add(kv("الشهور", "${Com.monthsLeftOf(c)} من ${c.optInt("months", 0)}"))
        }

        val fa = ui.edit("0", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, numericStyle = true)
            .apply { setText(Dm.fmt(c.optDouble("amount", 0.0)).replace(",", "")) }
        s.add(ui.field("المبلغ ${if (monthly) "الشهري" else "الكلي"} (ج.م)", fa), ui.lp(t = 2))
        s.add(ui.btnRow("حفظ المبلغ", solid = false, compact = true) {
            val v = fa.text.toString().trim().replace(',', '.').toDoubleOrNull()
            if (v == null || !(v > 0)) { a.toast("اكتب مبلغ صحيح"); return@btnRow }
            c.put("amount", v); a.save(); s.dismiss(); a.render(); open(c); a.toast("تم تعديل المبلغ")
        }, ui.lp(t = 10, b = 12))

        s.add(ui.secH("سجل الدفع (${Com.payments(c).size})"))
        val rawPays = Com.payments(c)
        if (rawPays.isEmpty()) {
            s.add(ui.tv("لسه مفيش دفعات.", 11.6f, 500, C.muted).apply {
                gravity = Gravity.CENTER; setPadding(ui.u(16), ui.u(16), ui.u(16), ui.u(16))
            })
        } else {
            val hist = ui.vbox()
            for (idx in rawPays.lastIndex downTo 0) {
                val p = rawPays[idx]
                val row = ui.hbox().apply {
                    background = ui.shape(C.field, 10f)
                    setPadding(ui.u(11), ui.u(6), ui.u(6), ui.u(6))
                }
                row.addView(ui.tv(Dm.fmtDate(p.optString("date")), 11.6f, 600, C.muted), LinearLayout.LayoutParams(0, WRAP, 1f))
                row.addView(ui.tv("${Dm.fmt(p.optDouble("amount", 0.0))} ج.م", 11.6f, 600, C.greenD))
                val delBtn = FrameLayout(a).apply {
                    contentDescription = "حذف الدفعة"
                    addView(ui.icon("trash", 13.5f, C.muted), FrameLayout.LayoutParams(ui.u(13.5), ui.u(13.5), Gravity.CENTER))
                }
                ui.click(delBtn, 0.9f) {
                    if (Com.deletePayment(c, idx)) {
                        a.save(); s.dismiss(); a.render(); open(c); a.toast("اتشالت الدفعة")
                    }
                }
                row.addView(delBtn, LinearLayout.LayoutParams(ui.u(32), ui.u(32)).apply { marginStart = ui.u(6) })
                hist.addView(row, ui.lp(b = 7))
            }
            s.add(hist, ui.lp(t = 4, b = 4))
        }

        if (monthly && Com.active(c) && paidNow) {
            s.add(ui.btnRow("سجل دفعة الشهر الجاي", solid = false, compact = true) {
                s.dismiss()
                payNow(c, force = true, reopen = true)
            }, ui.lp(t = 10, b = 0))
        }

        s.add(ui.btnRow(if (Com.active(c)) "إيقاف مؤقت" else "استئناف", solid = false, compact = true) {
            if (Com.active(c)) { c.put("active", false); c.put("paused", true) }
            else {
                c.put("active", true); c.put("paused", false); c.put("stopped", false)
                c.put("nextDue", Com.nextDueFor(c.optInt("dueDay", Dm.parseD(Com.nextDue(c)).dayOfMonth)))
            }
            a.save(); s.dismiss(); a.render(); open(c); a.toast(if (Com.active(c)) "رجع يشتغل" else "متوقف مؤقتًا")
        }, ui.lp(t = 10, b = 0))

        s.add(ui.btnRow("إيقاف نهائي", solid = false, fgOverride = C.coralD, compact = true) {
            c.put("active", false); c.put("paused", false); c.put("stopped", true)
            a.save(); s.dismiss(); a.render(); open(c); a.toast("الالتزام وقف خلاص")
        }, ui.lp(t = 10, b = 6))

        s.footer = ui.hbox().apply {
            if (Com.active(c)) {
                if (paidNow) {
                    val paidDis = ui.tv("دفعت شهر ده ✓", 14.2f, 600, C.navy2).apply {
                        gravity = Gravity.CENTER
                        background = ui.shape(C.field, 29.2f, C.fieldBorder, 1f)
                        minimumHeight = ui.u(58.5)
                        height = ui.u(58.5)
                        alpha = 0.85f
                    }
                    addView(paidDis, LinearLayout.LayoutParams(0, ui.u(58.5), 1f))
                } else {
                    addView(ui.btnPri("ادفع الشهر ده") { s.dismiss(); payNow(c, force = false, reopen = true) }, LinearLayout.LayoutParams(0, ui.u(58.5), 1f))
                }
                addView(ui.btnGh("إغلاق") { s.dismiss() }, LinearLayout.LayoutParams(WRAP, ui.u(58.5)).apply { marginStart = ui.u(8.7) })
            } else {
                addView(ui.btnPri("إغلاق") { s.dismiss() }, LinearLayout.LayoutParams(0, ui.u(58.5), 1f))
            }
        }
        s.show()
    }

    fun form() {
        val s = a.Sheet(); s.title("إضافة التزام")
        val fTitle = ui.edit("مثال: إيجار الشقة")
        s.add(ui.field("اسم الالتزام", fTitle))
        var shape = "monthly"
        val host = ui.vbox()
        val fAmount = ui.edit("0", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, numericStyle = true)
        val amountLbl = ui.label("المبلغ الشهري (ج.م)")
        val fDay = ui.edit("5", InputType.TYPE_CLASS_NUMBER, numericStyle = true).apply { setText("5") }
        val fMonths = ui.edit("12", InputType.TYPE_CLASS_NUMBER, numericStyle = true).apply { setText("12") }
        val splitBox = ui.field("عدد الشهور", fMonths).apply { visibility = View.GONE }
        fun sync() {
            amountLbl.text = if (shape == "monthly") "المبلغ الشهري (ج.م)" else "المبلغ الكلي (ج.م)"
            splitBox.visibility = if (shape == "split") View.VISIBLE else View.GONE
            host.removeAllViews()
            val sg = ui.seg()
            sg.addView(ui.segBtn("شهري متكرر", shape == "monthly") { shape = "monthly"; sync() }, LinearLayout.LayoutParams(0, WRAP, 1f))
            sg.addView(ui.segBtn("مبلغ مقسوم على شهور", shape == "split") { shape = "split"; sync() }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.u(4) })
            host.addView(sg)
            host.addView(ui.tv(if (shape == "monthly") "بيتكرر كل شهر لحد ما توقفه." else "المبلغ بيتقسم على الشهور، وكل شهر بتدفع جزء.",
                10.5f, 500, C.muted), ui.lp(t = 6))
        }
        sync(); s.add(ui.field("نوع الالتزام", host))
        s.add(amountLbl)
        s.add(fAmount, ui.lp())
        s.add(ui.field("يوم الاستحقاق في الشهر (1-28)", fDay))
        s.add(splitBox)
        s.footer = ui.hbox().apply {
            addView(ui.btnPri("حفظ") {
                val title = fTitle.text.toString().trim()
                val amount = fAmount.text.toString().trim().replace(',', '.').toDoubleOrNull()
                if (title.isEmpty()) { a.toast("اكتب اسم الالتزام"); return@btnPri }
                if (amount == null || !(amount > 0)) { a.toast("اكتب مبلغ صحيح"); return@btnPri }
                val day = Math.max(1, Math.min(28, fDay.text.toString().trim().toIntOrNull() ?: 5))
                val c = JSONObject().put("id", Dm.uid()).put("title", title).put("amount", amount)
                    .put("kind", shape).put("catLabel", "التزام").put("icon", "clock")
                    .put("active", true).put("payments", JSONArray()).put("createdAt", Dm.todayStr()).put("dueDay", day)
                if (shape == "split") c.put("months", Math.max(2, Math.min(60, fMonths.text.toString().trim().toIntOrNull() ?: 12)))
                c.put("nextDue", Com.nextDueFor(day))
                Com.arr(st).put(c)
                a.save(); s.dismiss(); a.render(); a.toast("تم حفظ الالتزام")
            }, LinearLayout.LayoutParams(0, ui.u(58.5), 1f))
            addView(ui.btnGh("إلغاء") { s.dismiss() }, LinearLayout.LayoutParams(WRAP, ui.u(58.5)).apply { marginStart = ui.u(8.7) })
        }
        s.show()
    }
}
