package app.doyouni

import app.doyouni.R
import android.app.*
import android.content.*
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.*

/** Per-debt reminder schedule (same rules as the web app) + classic Android notifications. */
object Reminders {
    const val CHANNEL = "doyouni_reminders"
    const val ACT_ALARM = "app.doyouni.ALARM"
    const val ACT_SNOOZE = "app.doyouni.SNOOZE"
    const val ACT_REPOST = "app.doyouni.REPOST"
    const val SNOOZE_MS = 2L * 60 * 60 * 1000
    private const val HORIZON = 45

    fun dayStart(ms: Long): Calendar = Calendar.getInstance().apply {
        timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    fun ds(c: Calendar) = String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    fun parse(s: String): Calendar {
        val p = s.split("-")
        return Calendar.getInstance().apply { set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt(), 0, 0, 0); set(Calendar.MILLISECOND, 0) }
    }
    fun daysBetween(from: Calendar, to: Calendar): Int {
        val a = from.clone() as Calendar; val b = to.clone() as Calendar
        a.set(Calendar.HOUR_OF_DAY, 12); b.set(Calendar.HOUR_OF_DAY, 12)
        return Math.round((b.timeInMillis - a.timeInMillis) / 86400000.0).toInt()
    }

    fun readState(c: Context): JSONObject? { val j = Store.load(c); return if (j.isEmpty()) null else Dm.parseState(j) }

    class Ev(val time: Long, val key: String, val debtId: String)

    fun events(st: JSONObject, now: Long, horizon: Int): List<Ev> {
        val out = ArrayList<Ev>()
        val today = dayStart(now)
        for (d in Dm.list(st.optJSONArray("debts"))) {
            if (Dm.settled(d) || !d.optBoolean("remind", false)) continue
            val due = Dm.due(d); if (due.isEmpty()) continue
            val dueC = parse(due)
            val cfg = Dm.remCfg(d)
            val before = cfg.before.toSet()
            for (k in 0..horizon) {
                val day = today.clone() as Calendar; day.add(Calendar.DAY_OF_MONTH, k)
                val dd = daysBetween(day, dueC)
                val slots: IntArray; val tag: String
                if (dd < 0) { slots = Dm.OSLOTS[cfg.overTimes]!!; tag = "o" }
                else if (dd == 0) { slots = Dm.SLOTS[cfg.dueTimes]!!; tag = "d" }
                else if (before.contains(dd)) { slots = intArrayOf(9); tag = "b$dd" }
                else continue
                for (s in slots.indices) {
                    val t = day.clone() as Calendar; t.set(Calendar.HOUR_OF_DAY, slots[s])
                    val id = d.optString("id")
                    out.add(Ev(t.timeInMillis, "$id:$tag:${ds(day)}:$s", id))
                }
            }
        }
        out.sortBy { it.time }
        return out
    }

    private fun alarmPi(c: Context): PendingIntent =
        PendingIntent.getBroadcast(c, 1, Intent(c, AlarmReceiver::class.java).setAction(ACT_ALARM), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun setAlarm(c: Context, at: Long, pi: PendingIntent) {
        (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    @Synchronized fun reschedule(c: Context) {
        val now = System.currentTimeMillis()
        val st = readState(c)
        val pi = alarmPi(c)
        (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi)
        val tomorrow = dayStart(now); tomorrow.add(Calendar.DAY_OF_MONTH, 1); tomorrow.set(Calendar.MINUTE, 5)
        var next = tomorrow.timeInMillis
        if (st != null) {
            cleanupNotifications(c, st)
            for (e in events(st, now, HORIZON)) if (e.time > now && e.time < next) { next = e.time; break }
        }
        setAlarm(c, next, pi)
    }

    private fun cleanupNotifications(c: Context, st: JSONObject) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val live = HashSet<Int>()
        for (d in Dm.list(st.optJSONArray("debts"))) if (!Dm.settled(d)) live.add(notifId(d.optString("id")))
        for (sbn in nm.activeNotifications) if (sbn.id != 0 && !live.contains(sbn.id)) nm.cancel(sbn.id)
    }

    @Synchronized fun fireDue(c: Context, src: String = "") {
        val now = System.currentTimeMillis()
        var diag = "state=first-run (مفيش بيانات محفوظة لسه)"
        try {
            val st = readState(c)
            if (st != null) {
                val p = Store.prefs(c)
                val posted = HashSet(p.getStringSet("posted", HashSet<String>())!!)
                val today = ds(dayStart(now))
                val it = posted.iterator()
                while (it.hasNext()) { val k = it.next(); val parts = k.split(":"); if (parts.size < 4 || parts[2] < today) it.remove() }
                // catch-up: yesterday's slots count too, so a phone that was asleep or off at the slot minute
                // still gets the reminder when it next runs instead of silently losing the day
                val from = dayStart(now).timeInMillis - 86400000L
                val candidates = ArrayList<Ev>()
                candidates.addAll(events(st, now, 0))
                candidates.addAll(events(st, now - 86400000L, 0))
                candidates.sortBy { it.time }
                val latest = LinkedHashMap<String, Ev>()
                for (e in candidates) {
                    if (e.time > now || e.time < from || posted.contains(e.key)) continue
                    latest[e.debtId] = e
                }
                var dueCount = 0
                for (e in candidates) if (e.time <= now && e.time >= from && !posted.contains(e.key)) dueCount++
                var n = 0
                for (id in latest.keys) {
                    val ev = latest[id]!!
                    // hard stop: a slot at or before the last one already shown for this debt is never shown again,
                    // even if the posted set were ever lost
                    if (p.getLong("lastPost_$id", 0L) >= ev.time) {
                        for (e in candidates) if (e.debtId == id && e.time <= ev.time) posted.add(e.key)
                        continue
                    }
                    for (d in Dm.list(st.optJSONArray("debts"))) {
                        if (id == d.optString("id") && post(c, st, d)) {
                            // consume the whole backlog up to this slot, not only the slot that posted: otherwise
                            // the earlier slots stay "unposted" and fire again on the next open (8.6 bug)
                            for (e in candidates) if (e.debtId == id && e.time <= ev.time) posted.add(e.key)
                            p.edit().putLong("lastPost_$id", ev.time).commit()
                            n++
                        }
                    }
                }
                p.edit().putStringSet("posted", posted).commit()
                diag = "state=ok debts=${Dm.list(st.optJSONArray("debts")).size} due=$dueCount posted=$n"
            }
        } catch (e: Exception) {
            diag = "error=${e.javaClass.simpleName}"
        }
        Store.prefs(c).edit()
            .putString("remDiag", (if (src.isEmpty()) "" else "$src · ") + diag + " · " +
                java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.US).format(java.util.Date()))
            .apply()
        reschedule(c)
    }

    fun notifId(debtId: String) = 1000 + (debtId.hashCode() and 0x3FFFFFF)

    fun ensureChannel(c: Context) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "تذكيرات السداد", NotificationManager.IMPORTANCE_HIGH)
            ch.description = "تنبيهات المواعيد والديون المتأخرة"
            nm.createNotificationChannel(ch)
        }
    }

    fun openPi(c: Context, id: String, pay: Boolean, rc: Int): PendingIntent {
        val i = Intent(c, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra("debtId", id).putExtra("pay", pay)
        i.data = android.net.Uri.parse("doyouni://debt/" + id + (if (pay) "/pay" else ""))
        return PendingIntent.getActivity(c, rc, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun post(c: Context, st: JSONObject, d: JSONObject): Boolean {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        ensureChannel(c)
        val id = d.optString("id"); val person = d.optString("person")
        val rem = Dm.remaining(d); val tot = Dm.total(d)
        val pct = if (tot > 0) Math.min(100L, Math.round((tot - rem) / tot * 100)).toInt() else 0
        val prio = d.optInt("priority", 0)
        val toMe = "toMe" == d.optString("direction")
        val due = Dm.due(d)
        var state = ""; var urgent = false
        if (due.isNotEmpty()) {
            val dd = daysBetween(dayStart(System.currentTimeMillis()), parse(due))
            if (dd < 0) {
                val vlate = prio == 2 || (-dd) >= Dm.vlDays(st)
                state = (if (vlate) "متأخر جدًا " else "متأخر ") + Dm.lateWord(-dd); urgent = true
            } else if (dd == 0) { state = "موعد السداد النهارده"; urgent = true }
            else state = "باقي " + Dm.dayWord(dd) + " على السداد"
        }
        val title = person + (if (state.isEmpty()) "" else " — $state")
        // collapsed heads-up is one line on a 360dp screen: the total only goes in the expanded body,
        // otherwise the last figure is clipped with an ellipsis ("من 70..")
        val line = "المتبقي " + Dm.fmt(rem) + " ج.م"
        val big = StringBuilder(line)
        big.append("\n").append(if (toMe) "فلوس ليك عنده" else "فلوس عليك ليه")
        big.append("\nالأولوية: ").append(if (prio == 2) "عالية" else if (prio == 1) "مهمة" else "عادية")
        if (due.isNotEmpty()) big.append("\nموعد السداد: ").append(due)
        big.append("\nتم سداد ").append(pct).append("%")
        val b = Notification.Builder(c, CHANNEL)
        b.setSmallIcon(R.drawable.ic_stat_bell)
            .setColor(if (urgent) 0xFFE94A59.toInt() else 0xFF1A1F3F.toInt())
            .setContentTitle(title).setContentText(line)
            .setStyle(Notification.BigTextStyle().bigText(big.toString()))
            .setProgress(100, pct, false)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true).setOnlyAlertOnce(false).setShowWhen(true)
            .setContentIntent(openPi(c, id, false, notifId(id) * 4))
            .addAction(Notification.Action.Builder(null, "سداد", openPi(c, id, true, notifId(id) * 4 + 1)).build())
            .addAction(Notification.Action.Builder(null, "تأجيل", snoozePi(c, id)).build())
            .addAction(Notification.Action.Builder(null, "تفاصيل", openPi(c, id, false, notifId(id) * 4 + 3)).build())
        return try { nm.notify(notifId(id), b.build()); true } catch (e: Exception) { false }
    }

    fun postTest(c: Context) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        ensureChannel(c)
        val i = Intent(c, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = "كده هتوصلك تذكيرات السداد باسم الشخص والمبلغ المتبقي وموعده. لو وصلك الإشعار ده يبقى كل حاجة شغّالة."
        val b = Notification.Builder(c, CHANNEL)
        b.setSmallIcon(R.drawable.ic_stat_bell)
            .setColor(0xFF1A1F3F.toInt())
            .setContentTitle("ديوني — إشعار تجريبي")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true).setShowWhen(true)
            .setContentIntent(pi)
        nm.notify(0, b.build())
    }

    private fun snoozePi(c: Context, id: String): PendingIntent {
        val i = Intent(c, ActionReceiver::class.java).setAction(ACT_SNOOZE).putExtra("debtId", id)
        i.data = android.net.Uri.parse("doyouni://snooze/$id")
        return PendingIntent.getBroadcast(c, notifId(id) * 4 + 2, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun repostPi(c: Context, id: String): PendingIntent {
        val i = Intent(c, ActionReceiver::class.java).setAction(ACT_REPOST).putExtra("debtId", id)
        i.data = android.net.Uri.parse("doyouni://repost/$id")
        return PendingIntent.getBroadcast(c, 7, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    fun snooze(c: Context, id: String) {
        (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(notifId(id))
        setAlarm(c, System.currentTimeMillis() + SNOOZE_MS, repostPi(c, id))
    }
    fun repost(c: Context, id: String) {
        val st = readState(c) ?: return
        for (d in Dm.list(st.optJSONArray("debts"))) if (id == d.optString("id") && !Dm.settled(d)) post(c, st, d)
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getStringExtra("debtId") ?: return
        if (Reminders.ACT_SNOOZE == i.action) Reminders.snooze(c, id) else if (Reminders.ACT_REPOST == i.action) Reminders.repost(c, id)
    }
}
class BootReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { Reminders.fireDue(c, "تشغيل/تحديث") } }
class AlarmReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { Reminders.fireDue(c, "منبّه") } }
