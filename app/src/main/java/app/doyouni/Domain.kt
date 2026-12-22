package app.doyouni

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.*

/** Local state: same JSON shape as the web app's localStorage "doyouni.v1" and the backup file. File and prefs names are unchanged from v1.0/1.1, so existing data carries over. */
object Store {
    private const val FILE = "doyouni_state.json"
    const val PREFS = "doyouni_prefs"
    @Synchronized fun load(c: Context): String {
        val f = File(c.filesDir, FILE)
        return try { if (f.exists()) f.readText(Charsets.UTF_8) else "" } catch (e: Exception) { "" }
    }
    @Synchronized fun save(c: Context, json: String) {
        val f = File(c.filesDir, FILE); val t = File(c.filesDir, "$FILE.tmp")
        try { t.outputStream().use { it.write(json.toByteArray(Charsets.UTF_8)); it.fd.sync() } } catch (e: Exception) { return }
        if (!t.renameTo(f)) { f.delete(); t.renameTo(f) }
    }
    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

fun JSONObject.sOpt(k: String): String = if (isNull(k)) "" else optString(k, "")

object Dm {
    fun newState(): JSONObject = JSONObject().put("debts", JSONArray()).put("meta", JSONObject().put("lastNotif", JSONObject())).put("settings", JSONObject())
    fun parseState(json: String): JSONObject? = try {
        val o = JSONObject(json)
        if (o.optJSONArray("debts") == null) null else {
            if (o.optJSONObject("meta") == null) o.put("meta", JSONObject().put("lastNotif", JSONObject()))
            if (o.optJSONObject("settings") == null) o.put("settings", JSONObject())
            o
        }
    } catch (e: Exception) { null }

    fun list(a: JSONArray?): List<JSONObject> { val out = ArrayList<JSONObject>(); if (a != null) for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }; return out }
    fun payments(d: JSONObject) = list(d.optJSONArray("payments"))
    fun increases(d: JSONObject) = list(d.optJSONArray("increases"))
    fun total(d: JSONObject) = d.optDouble("amount", 0.0) + increases(d).sumOf { it.optDouble("amount", 0.0) }
    fun paid(d: JSONObject) = payments(d).sumOf { it.optDouble("amount", 0.0) }
    fun remaining(d: JSONObject) = Math.max(0.0, total(d) - paid(d))
    fun settled(d: JSONObject) = remaining(d) <= 0.004
    fun prio(d: JSONObject) = d.optInt("priority", 0)
    fun due(d: JSONObject): String = d.sOpt("dueDate")

    fun uid(): String = java.lang.Long.toString(System.currentTimeMillis(), 36) + java.lang.Long.toString((Math.random() * 1e9).toLong() + 36L * 36 * 36 * 36, 36).take(5)
    fun todayStr(): String = LocalDate.now().toString()
    fun parseD(s: String): LocalDate = try { LocalDate.parse(s) } catch (e: Exception) { LocalDate.now() }
    fun diffDays(s: String): Int = ChronoUnit.DAYS.between(LocalDate.now(), parseD(s)).toInt()
    fun fmtDate(s: String): String = try {
        val d = parseD(s)
        val f = SimpleDateFormat("d MMMM yyyy", Locale.forLanguageTag("ar-EG-u-ca-gregory-nu-latn"))
        val c = Calendar.getInstance(); c.clear(); c.set(d.year, d.monthValue - 1, d.dayOfMonth)
        f.format(c.time)
    } catch (e: Exception) { s }
    fun fmt(n: Double): String {
        val f = DecimalFormat("#,##0.##", DecimalFormatSymbols(Locale.US))
        return f.format(Math.round(n * 100) / 100.0)
    }
    fun status(d: JSONObject): String {
        if (settled(d)) return "done"
        val due = due(d); if (due.isEmpty()) return "active"
        val dd = diffDays(due)
        return if (dd < 0) "late" else if (dd <= 3) "soon" else "active"
    }
    fun vlDays(st: JSONObject): Int = Math.max(1, st.optJSONObject("settings")?.optInt("vlateDays", 7) ?: 7)
    fun isVeryLate(st: JSONObject, d: JSONObject): Boolean {
        if (settled(d)) return false
        val due = due(d); if (due.isEmpty()) return false
        val dd = diffDays(due); if (dd >= 0) return false
        return prio(d) == 2 || (-dd) >= vlDays(st)
    }
    class RemCfg(val before: List<Int>, val dueTimes: Int, val overTimes: Int)
    fun remCfg(d: JSONObject): RemCfg {
        val r = d.optJSONObject("rem")
        val b = r?.optJSONArray("before")
        val before = if (b != null) (0 until b.length()).map { b.optInt(it) } else listOf(10, 5, 2, 1)
        val dt = r?.optInt("dueTimes", 0) ?: 0; val ot = r?.optInt("overTimes", 0) ?: 0
        return RemCfg(before, if (dt > 0) Math.min(4, dt) else 3, if (ot > 0) Math.min(3, ot) else 1)
    }
    val SLOTS = mapOf(1 to intArrayOf(9), 2 to intArrayOf(9, 18), 3 to intArrayOf(9, 14, 19), 4 to intArrayOf(8, 12, 16, 20))
    val OSLOTS = mapOf(1 to intArrayOf(10), 2 to intArrayOf(10, 19), 3 to intArrayOf(9, 14, 20))
    fun dayWord(n: Int) = if (n == 1) "يوم" else if (n == 2) "يومين" else "$n " + (if (n <= 10) "أيام" else "يوم")
    // Two separate buckets, because they are two different piles of money:
    //   shop   = «المحل»        — the shop's own debts. This is the only thing «ديون المحل» counts.
    //   mobile = «موبايلات»     — phone/mobile debts. Never counted as shop.
    // 8.7 merged the two into one key ("mobile"), so every row written before this version has to be
    // un-merged. We cannot tell which old row was a phone and which was the shop, so the merge is undone
    // as: old rows become «المحل» (the label they were shown under) and their ids are remembered in
    // settings.catSplitIds so the app can ask the owner once which of them are phones.
    val CATS = listOf("teacher" to "مدرس", "tire" to "محل كاوتش", "market" to "سوبر ماركت", "baker" to "خباز", "shop" to "المحل", "mobile" to "موبايلات", "person" to "شخص عادي")
    fun isShop(d: JSONObject): Boolean = catId(d) == "shop"
    fun catId(d: JSONObject): String {
        val c = d.optString("cat")
        return if (CATS.any { it.first == c }) c else "person"
    }

    /** un-merge 8.7's single bucket, once, and remember which rows came out of it */
    fun migrate(st: JSONObject): Boolean {
        var changed = false
        val settings = st.optJSONObject("settings") ?: JSONObject().also { st.put("settings", it) }
        if (settings.optInt("catSplit", 0) >= 2) return false
        val ids = settings.optJSONArray("catSplitIds") ?: JSONArray().also { settings.put("catSplitIds", it) }
        for (d in list(st.optJSONArray("debts"))) {
            val c = d.optString("cat")
            if (c == "mobile" || c == "shop") {
                d.put("cat", "shop")            // the label it was shown under in 8.7
                ids.put(d.optString("id"))
                changed = true
            }
        }
        settings.put("catSplit", 2)
        return true
    }
    fun catLabel(id: String) = CATS.firstOrNull { it.first == id }?.second ?: id
    fun daysLeftTxt(d: JSONObject, short: Boolean = false): String {
        val due = due(d); if (due.isEmpty() || settled(d)) return ""
        val n = diffDays(due); if (n < 0) return ""
        if (n == 0) return "السداد النهارده"
        val w = if (n == 1) "يوم واحد" else if (n == 2) "يومين" else if (n <= 10) "$n أيام" else "$n يوم"
        return "فاضل $w" + (if (short) "" else " على السداد")
    }
    fun lateWord(n: Int) = if (n == 1) "يوم" else if (n == 2) "يومين" else "$n " + (if (n <= 10) "أيام" else "يوم")

    class Rem(val d: JSONObject, val kind: String, val days: Int, val hit: Boolean = false)
    fun reminders(st: JSONObject): List<Rem> {
        val out = ArrayList<Rem>()
        for (d in list(st.optJSONArray("debts"))) {
            val due = due(d)
            if (settled(d) || !d.optBoolean("remind", false) || due.isEmpty()) continue
            val dd = diffDays(due); val cfg = remCfg(d)
            if (dd < 0) out.add(Rem(d, if (isVeryLate(st, d)) "vlate" else "late", -dd))
            else if (dd == 0) out.add(Rem(d, "today", 0))
            else if (cfg.before.isNotEmpty() && dd <= cfg.before.max()!!) out.add(Rem(d, "soon", dd, cfg.before.contains(dd)))
        }
        val ord = mapOf("vlate" to 0, "late" to 1, "today" to 2, "soon" to 3)
        return out.sortedWith(Comparator { a, b -> val x = ord[a.kind]!! - ord[b.kind]!!; if (x != 0) x else b.days - a.days })
    }
    fun remSummary(d: JSONObject): String {
        val c = remCfg(d)
        val b = c.before.sortedDescending().joinToString("، ")
        return (if (b.isNotEmpty()) "قبل $b يوم، " else "") + "يوم السداد ${c.dueTimes} مرات، وبعد التأخير ${c.overTimes}× يوميًا لحد السداد"
    }
    /** Normalise like the web app: Egypt default, leading 0 -> 20, 00/+ prefixes. */
    fun phoneDigits(p: String): String {
        var x = p.replace(Regex("[^\\d+]"), "")
        if (x.startsWith("+")) return x.substring(1).replace(Regex("\\D"), "")
        x = x.replace(Regex("\\D"), "")
        if (x.startsWith("00")) return x.substring(2)
        if (x.startsWith("0")) return "20" + x.substring(1)
        return x
    }
    /** WhatsApp deep link with a contextual prefilled message, same wording as the web app. */
    fun waUrl(dg: String, d: JSONObject): String {
        val rem = remaining(d)
        if (rem <= 0.004) return "https://wa.me/$dg"
        val pays = d.optJSONArray("payments")
        var lp: JSONObject? = null
        if (pays != null) for (i in 0 until pays.length()) { val p = pays.optJSONObject(i) ?: continue; val cur = lp; if (cur == null || p.optString("date") >= cur.optString("date")) lp = p }
        val onMe = d.optString("direction") == "onMe"
        val t = if (lp != null && lp!!.optDouble("amount") > 0.004) {
            val a = lp!!.optDouble("amount")
            "كان ${if (onMe) "عليا" else "عليك"} ${fmt(rem + a)}، اتدفع ${fmt(a)}، الباقي ${fmt(rem)}"
        } else (if (onMe) "باقي عليا " else "عليك ") + fmt(rem) + " ج.م"
        return "https://wa.me/$dg?text=" + android.net.Uri.encode(t)
    }
}
