package app.doyouni

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Offline-first Supabase Auth & Sync engine ported verbatim from the web build (DYSYNC).
 * Local state remains the source of truth; web and Android share the exact same backend & RPC.
 */
object Sync {
    private const val SB_URL = "https://xwypqinceedtoqprppos.supabase.co"
    private const val SB_KEY =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6Inh3eXBxaW5jZWVkdG9xcHJwcG9zIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTY1MDM1NTQsImV4cCI6MjExMjA3OTU1NH0.DSrW34bts7UnjYbRRKV0NE12UUGxMuBpfmueihNMEa8"
    private const val PREFS = "doyouni_sync"
    private const val KEY_META = "meta_v1"

    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var busy = false
    // An import replaces the whole state and must win. Every sync records the epoch it started under;
    // if an import happened in the meantime the sync aborts instead of writing its old snapshot back
    // (noteSave would otherwise stamp the imported records as deleted) and its pull is never applied.
    @Volatile private var epoch = 0
    fun markImport() { epoch++ }

    data class AuthResult(val ok: Boolean, val msg: String = "")
    data class SyncResult(
        val ok: Boolean,
        val msg: String = "",
        val pushed: Int = 0,
        val pulled: Int = 0,
        val acked: Int = 0,
        val auth: Boolean = false
    )

    private fun meta(ctx: Context): JSONObject {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_META, "") ?: ""
        val o = try {
            if (raw.isEmpty()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
        if (o.optJSONObject("recs") == null) o.put("recs", JSONObject())
        if (o.optString("device").isEmpty()) {
            o.put("device", "and-" + Random.nextInt(100000, 999999).toString(36))
        }
        if (!o.has("seq")) o.put("seq", 0L)
        if (o.optJSONArray("conflicts") == null) o.put("conflicts", JSONArray())
        return o
    }

    private fun saveMeta(ctx: Context, m: JSONObject) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_META, m.toString())
            .apply()
    }

    fun canon(v: Any?): String {
        return when (v) {
            null, JSONObject.NULL -> "null"
            is Boolean -> if (v) "true" else "false"
            is Number -> {
                val d = v.toDouble()
                if (d.isFinite() && d == Math.rint(d) && abs(d) < 9e15) {
                    d.toLong().toString()
                } else {
                    v.toString()
                }
            }
            is String -> JSONObject.quote(v)
            is JSONArray -> {
                val sb = StringBuilder("[")
                for (i in 0 until v.length()) {
                    if (i > 0) sb.append(',')
                    sb.append(canon(v.opt(i)))
                }
                sb.append(']').toString()
            }
            is JSONObject -> {
                val keys = ArrayList<String>()
                val it = v.keys()
                while (it.hasNext()) keys.add(it.next())
                keys.sort()
                val sb = StringBuilder("{")
                var first = true
                for (k in keys) {
                    if (!v.has(k)) continue
                    if (!first) sb.append(',')
                    first = false
                    sb.append(JSONObject.quote(k)).append(':').append(canon(v.opt(k)))
                }
                sb.append('}').toString()
            }
            else -> JSONObject.quote(v.toString())
        }
    }

    private fun cloneObj(o: JSONObject): JSONObject = JSONObject(o.toString())

    private fun records(st: JSONObject, m: JSONObject): LinkedHashMap<String, Pair<String, JSONObject>> {
        val out = LinkedHashMap<String, Pair<String, JSONObject>>()
        val debts = st.optJSONArray("debts")
        if (debts != null) {
            for (i in 0 until debts.length()) {
                val d = debts.optJSONObject(i) ?: continue
                val id = d.optString("id")
                if (id.isNotEmpty()) out[id] = "debt" to cloneObj(d)
            }
        }
        val comms = st.optJSONArray("commitments")
        if (comms != null) {
            for (i in 0 until comms.length()) {
                val c = comms.optJSONObject(i) ?: continue
                val id = c.optString("id")
                if (id.isNotEmpty()) {
                    val copy = cloneObj(c).put("syncKind", "commitment")
                    out[id] = "debt" to copy
                }
            }
        }
        val settings = st.optJSONObject("settings") ?: JSONObject()
        val recs = m.optJSONObject("recs") ?: JSONObject()
        if (settings.length() > 0 || recs.has("settings")) {
            out["settings"] = "settings" to cloneObj(settings)
        }
        return out
    }

    private fun brief(kind: String, d: JSONObject?): String {
        if (d == null) return "—"
        if (kind == "settings") return "الإعدادات"
        val amt = d.optDouble("amount", 0.0).roundToLong()
        return if (kind == "commitment") "${d.optString("title", "التزام")} · $amt ج.م"
        else "${d.optString("person", "دين")} · $amt ج.م"
    }

    private fun noteConflict(
        m: JSONObject,
        id: String,
        kind: String,
        winner: String,
        localData: JSONObject?,
        remoteData: JSONObject?
    ) {
        val arr = m.optJSONArray("conflicts") ?: JSONArray().also { m.put("conflicts", it) }
        val filtered = JSONArray()
        filtered.put(
            JSONObject()
                .put("id", id)
                .put("kind", kind)
                .put("winner", winner)
                .put("at", System.currentTimeMillis())
                .put("local", brief(kind, localData))
                .put("remote", brief(kind, remoteData))
                .put("lostLocal", localData ?: JSONObject.NULL)
                .put("remoteData", remoteData ?: JSONObject.NULL)
        )
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            if (c.optString("id") == id && c.optString("kind") == kind) continue
            if (filtered.length() >= 20) break
            filtered.put(c)
        }
        m.put("conflicts", filtered)
    }

    fun noteSave(ctx: Context, state: JSONObject) {
        try {
            val m = meta(ctx)
            val recs = m.optJSONObject("recs") ?: JSONObject().also { m.put("recs", it) }
            val cur = records(state, m)
            val now = System.currentTimeMillis()
            for ((id, pair) in cur) {
                val (kind, data) = pair
                val str = canon(data)
                val kk = if (data.optString("syncKind") == "commitment") "commitment" else kind
                val r = recs.optJSONObject(id)
                if (r == null) {
                    recs.put(
                        id,
                        JSONObject()
                            .put("rev", 0L)
                            .put("seen", str)
                            .put("changedAt", now)
                            .put("editedAt", now)
                            .put("deleted", false)
                            .put("kind", kk)
                    )
                } else if (r.optBoolean("deleted", false) || r.optString("seen") != str) {
                    r.put("seen", str)
                        .put("deleted", false)
                        .put("changedAt", now)
                        .put("editedAt", now)
                        .put("kind", kk)
                }
            }
            val keys = ArrayList<String>()
            val it = recs.keys()
            while (it.hasNext()) keys.add(it.next())
            for (id in keys) {
                if (id == "settings") continue
                val r = recs.optJSONObject(id) ?: continue
                if (!cur.containsKey(id) && !r.optBoolean("deleted", false)) {
                    r.put("deleted", true).put("changedAt", now).put("seen", JSONObject.NULL)
                }
            }
            saveMeta(ctx, m)
        } catch (_: Exception) {
        }
    }

    /** ids he deleted on purpose: a merge must never bring these back */
    fun tombstones(ctx: Context): MutableSet<String> {
        val out = HashSet<String>()
        try {
            val recs = meta(ctx).optJSONObject("recs") ?: return out
            val it = recs.keys()
            while (it.hasNext()) {
                val id = it.next()
                if (recs.optJSONObject(id)?.optBoolean("deleted", false) == true) out.add(id)
            }
        } catch (_: Exception) {}
        return out
    }

    /**
     * Tombstones, split by why the record went: «deliberate» is a delete he made himself and nothing may
     * bring it back; «undo» is a record that a restore removed, which a later import is allowed to add again.
     */
    fun tombstoneSets(ctx: Context): Pair<Set<String>, Set<String>> {
        val deliberate = HashSet<String>(); val undo = HashSet<String>()
        try {
            val recs = meta(ctx).optJSONObject("recs") ?: return deliberate to undo
            val it = recs.keys()
            while (it.hasNext()) {
                val id = it.next(); val r = recs.optJSONObject(id) ?: continue
                if (!r.optBoolean("deleted", false)) continue
                if (r.optBoolean("undo", false)) undo.add(id) else deliberate.add(id)
            }
        } catch (_: Exception) {}
        return deliberate to undo
    }

    /** the restore removed these: tag their tombstones so an import can bring them back later */
    fun tagUndo(ctx: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        try {
            val m = meta(ctx); val recs = m.optJSONObject("recs") ?: return
            var ch = false
            for (id in ids) {
                val r = recs.optJSONObject(id) ?: continue
                if (r.optBoolean("deleted", false) && !r.optBoolean("undo", false)) { r.put("undo", true); ch = true }
            }
            if (ch) saveMeta(ctx, m)
        } catch (_: Exception) {}
    }

    /** an import brought a record back: clear its tombstone so it is pushed again instead of staying deleted */
    fun revive(ctx: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        try {
            val m = meta(ctx); val recs = m.optJSONObject("recs") ?: return
            var ch = false
            for (id in ids) {
                val r = recs.optJSONObject(id) ?: continue
                r.put("deleted", false).put("undo", false).put("seen", JSONObject.NULL)
                    .put("changedAt", System.currentTimeMillis())
                ch = true
            }
            if (ch) saveMeta(ctx, m)
        } catch (_: Exception) {}
    }

    fun linked(ctx: Context): Boolean {
        val sess = meta(ctx).optJSONObject("session") ?: return false
        return sess.optString("refresh").isNotEmpty()
    }

    fun email(ctx: Context): String {
        val sess = meta(ctx).optJSONObject("session") ?: return ""
        return sess.optString("email")
    }

    fun lastSync(ctx: Context): Long = meta(ctx).optLong("lastSync", 0L)

    fun pending(ctx: Context): Int {
        val recs = meta(ctx).optJSONObject("recs") ?: return 0
        var n = 0
        val it = recs.keys()
        while (it.hasNext()) {
            val r = recs.optJSONObject(it.next())
            if (r != null && r.optLong("changedAt", 0L) > 0L) n++
        }
        return n
    }

    fun conflicts(ctx: Context): List<JSONObject> = Dm.list(meta(ctx).optJSONArray("conflicts"))

    fun dropConflict(ctx: Context, idx: Int) {
        val m = meta(ctx)
        val arr = m.optJSONArray("conflicts") ?: return
        val out = JSONArray()
        for (i in 0 until arr.length()) if (i != idx) out.put(arr.get(i))
        m.put("conflicts", out)
        saveMeta(ctx, m)
    }

    fun clearConflicts(ctx: Context) {
        val m = meta(ctx)
        m.put("conflicts", JSONArray())
        saveMeta(ctx, m)
    }

    private data class HttpRes(val ok: Boolean, val status: Int, val json: JSONObject?)

    private fun http(path: String, body: JSONObject? = null, tok: String? = null, method: String = "POST"): HttpRes {
        val conn = (URL(SB_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10000
            readTimeout = 20000
            setRequestProperty("apikey", SB_KEY)
            setRequestProperty("Content-Type", "application/json")
            if (!tok.isNullOrEmpty()) setRequestProperty("Authorization", "Bearer $tok")
            if (body != null && method != "GET") {
                doOutput = true
            }
        }
        return try {
            if (body != null && method != "GET") {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val txt = if (stream != null) BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() } else ""
            val j = try { if (txt.isBlank()) null else JSONObject(txt) } catch (_: Exception) { null }
            HttpRes(code in 200..299, code, j)
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }

    private fun setSession(ctx: Context, m: JSONObject, j: JSONObject) {
        val prev = m.optJSONObject("session")
        val user = j.optJSONObject("user")
        val expSec = j.optLong("expires_in", 3600L)
        val sess = JSONObject()
            .put("access", j.optString("access_token"))
            .put("refresh", j.optString("refresh_token"))
            .put("exp", System.currentTimeMillis() + expSec * 1000L)
            .put("email", user?.optString("email")?.takeIf { it.isNotEmpty() } ?: prev?.optString("email").orEmpty())
            .put("uid", user?.optString("id")?.takeIf { it.isNotEmpty() } ?: prev?.optString("uid").orEmpty())
        m.put("session", sess)
        saveMeta(ctx, m)
    }

    private fun errMsg(r: HttpRes): String {
        val j = r.json ?: return "حصل خطأ (${r.status})"
        val msg = listOf("msg", "error_description", "message", "error")
            .joinToString(" ") { j.optString(it) }
            .lowercase()
        return when {
            msg.contains("invalid login") -> "الإيميل أو الباسورد غلط"
            msg.contains("already registered") || msg.contains("already been registered") -> "الإيميل ده مسجل قبل كده، سجّل دخول"
            msg.contains("password") && (msg.contains("least") || msg.contains("weak")) -> "الباسورد ضعيف، لازم 6 حروف على الأقل"
            msg.contains("valid email") || msg.contains("invalid email") -> "الإيميل مش صالح"
            r.status == 429 || msg.contains("rate limit") -> "محاولات كتير، جرّب بعد شوية"
            else -> "حصل خطأ (${r.status})"
        }
    }

    fun signIn(ctx: Context, email: String, pw: String, cb: (AuthResult) -> Unit) {
        exec.execute {
            val res = try {
                val r = http("/auth/v1/token?grant_type=password", JSONObject().put("email", email).put("password", pw))
                if (r.ok && r.json?.optString("access_token").orEmpty().isNotEmpty()) {
                    setSession(ctx, meta(ctx), r.json!!)
                    AuthResult(true)
                } else {
                    AuthResult(false, errMsg(r))
                }
            } catch (_: Exception) {
                AuthResult(false, "مفيش إنترنت")
            }
            main.post { cb(res) }
        }
    }

    fun signUp(ctx: Context, email: String, pw: String, cb: (AuthResult) -> Unit) {
        exec.execute {
            val res = try {
                val r = http("/auth/v1/signup", JSONObject().put("email", email).put("password", pw))
                if (!r.ok) {
                    AuthResult(false, errMsg(r))
                } else if (r.json?.optString("access_token").orEmpty().isNotEmpty()) {
                    setSession(ctx, meta(ctx), r.json!!)
                    AuthResult(true)
                } else {
                    val r2 = http("/auth/v1/token?grant_type=password", JSONObject().put("email", email).put("password", pw))
                    if (r2.ok && r2.json?.optString("access_token").orEmpty().isNotEmpty()) {
                        setSession(ctx, meta(ctx), r2.json!!)
                        AuthResult(true)
                    } else {
                        AuthResult(false, "اتعمل الحساب — راجع إيميلك للتأكيد وبعدها سجّل دخول")
                    }
                }
            } catch (_: Exception) {
                AuthResult(false, "مفيش إنترنت")
            }
            main.post { cb(res) }
        }
    }

    fun recover(ctx: Context, email: String, cb: (AuthResult) -> Unit) {
        exec.execute {
            val res = try {
                val r = http("/auth/v1/recover", JSONObject().put("email", email))
                if (r.ok) AuthResult(true, "بعتنالك لينك إعادة التعيين على إيميلك")
                else AuthResult(false, errMsg(r))
            } catch (_: Exception) {
                AuthResult(false, "مفيش إنترنت")
            }
            main.post { cb(res) }
        }
    }

    fun setPassword(ctx: Context, accessToken: String, newPw: String, cb: (AuthResult) -> Unit) {
        exec.execute {
            val res = try {
                val r = http("/auth/v1/user", JSONObject().put("password", newPw), tok = accessToken, method = "PUT")
                if (r.ok) {
                    val user = r.json
                    if (user != null) {
                        val m = meta(ctx)
                        val sess = m.optJSONObject("session")
                        if (sess != null && user.optString("email").isNotEmpty()) {
                            sess.put("email", user.optString("email"))
                            saveMeta(ctx, m)
                        }
                    }
                    AuthResult(true, "اتغيّر الباسورد بنجاح ✓")
                } else {
                    AuthResult(false, errMsg(r))
                }
            } catch (_: Exception) {
                AuthResult(false, "مفيش إنترنت")
            }
            main.post { cb(res) }
        }
    }

    fun signOut(ctx: Context) {
        val m = meta(ctx)
        m.remove("session")
        m.put("recs", JSONObject())
        m.put("seq", 0L)
        saveMeta(ctx, m)
    }

    private fun refreshToken(ctx: Context, m: JSONObject, force: Boolean = false): Pair<String?, Boolean> {
        val sess = m.optJSONObject("session") ?: return null to true
        val refresh = sess.optString("refresh")
        if (refresh.isEmpty()) return null to true
        if (!force && sess.optLong("exp", 0L) - 60000L > System.currentTimeMillis()) {
            val acc = sess.optString("access")
            if (acc.isNotEmpty()) return acc to false
        }
        val r = http("/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", refresh))
        if (!r.ok || r.json?.optString("access_token").orEmpty().isEmpty()) {
            if (r.status == 400 || r.status == 401 || r.status == 403) {
                m.remove("session")
                saveMeta(ctx, m)
                return null to true
            }
            return null to false
        }
        setSession(ctx, m, r.json!!)
        return r.json!!.optString("access_token") to false
    }

    fun sync(
        ctx: Context,
        getState: () -> JSONObject,
        applyState: (JSONObject) -> Unit,
        cb: (SyncResult) -> Unit
    ) {
        if (busy) {
            cb(SyncResult(false, "المزامنة شغالة بالفعل..."))
            return
        }
        busy = true
        val ep = epoch
        val stSnapshot = try { cloneObj(getState()) } catch (_: Exception) { Dm.newState() }
        exec.execute {
            val result = try {
                if (epoch != ep) {
                    main.post { busy = false; cb(SyncResult(false, "الاستيراد سبق المزامنة — هيعيد المحاولة")) }
                    return@execute
                }
                val m = meta(ctx)
                if (m.optJSONObject("session")?.optString("refresh").orEmpty().isEmpty()) {
                    main.post { busy = false; cb(SyncResult(false, "مش مربوط بحساب")) }
                    return@execute
                }
                val st0 = stSnapshot
                noteSave(ctx, st0)
                val m2 = meta(ctx)
                val (tok0, authErr0) = try {
                    refreshToken(ctx, m2)
                } catch (_: Exception) {
                    main.post { busy = false; cb(SyncResult(false, "مفيش إنترنت")) }
                    return@execute
                }
                if (tok0.isNullOrEmpty()) {
                    main.post {
                        busy = false
                        cb(SyncResult(false, if (authErr0) "سجّل دخول تاني" else "مفيش إنترنت", auth = authErr0))
                    }
                    return@execute
                }
                var tok = tok0
                val recs = m2.optJSONObject("recs") ?: JSONObject().also { m2.put("recs", it) }
                val cur = records(st0, m2)
                val pushed = HashMap<String, Pair<String, Boolean>>()
                val items = JSONArray()
                val it = recs.keys()
                while (it.hasNext()) {
                    val id = it.next()
                    val rm = recs.optJSONObject(id) ?: continue
                    val changedAt = rm.optLong("changedAt", 0L)
                    if (changedAt <= 0L) continue
                    val tsIso = Instant.ofEpochMilli(changedAt).toString()
                    if (rm.optBoolean("deleted", false)) {
                        items.put(
                            JSONObject()
                                .put("id", id)
                                .put("kind", rm.optString("kind", "debt"))
                                .put("data", JSONObject())
                                .put("deleted", true)
                                .put("base_rev", rm.optLong("rev", 0L))
                                .put("client_ts", tsIso)
                                .put("device", m2.optString("device"))
                        )
                        pushed[id] = "{}" to true
                    } else {
                        val cpair = cur[id] ?: continue
                        val (ckind, cdata) = cpair
                        items.put(
                            JSONObject()
                                .put("id", id)
                                .put("kind", ckind)
                                .put("data", cdata)
                                .put("deleted", false)
                                .put("base_rev", rm.optLong("rev", 0L))
                                .put("client_ts", tsIso)
                                .put("device", m2.optString("device"))
                        )
                        pushed[id] = canon(cdata) to false
                    }
                }
                val payload = JSONObject().put("items", items).put("last_seq", m2.optLong("seq", 0L))
                var r = http("/rest/v1/rpc/doyouni_sync", payload, tok)
                if (r.status == 401) {
                    val (t2, a2) = refreshToken(ctx, m2, force = true)
                    if (t2.isNullOrEmpty()) {
                        main.post {
                            busy = false
                            cb(SyncResult(false, if (a2) "سجّل دخول تاني" else "مفيش إنترنت", auth = a2))
                        }
                        return@execute
                    }
                    tok = t2
                    r = http("/rest/v1/rpc/doyouni_sync", payload, tok)
                }
                if (!r.ok || r.json == null) {
                    main.post { busy = false; cb(SyncResult(false, "فشلت المزامنة (${r.status})")) }
                    return@execute
                }

                // Apply remote delta
                val st = cloneObj(st0)
                val debtsArr = st.optJSONArray("debts") ?: JSONArray().also { st.put("debts", it) }
                val commsArr = st.optJSONArray("commitments") ?: JSONArray().also { st.put("commitments", it) }
                val remoteRecs = r.json!!.optJSONArray("records") ?: JSONArray()
                var pulled = 0
                var acked = 0
                val now = System.currentTimeMillis()
                for (i in 0 until remoteRecs.length()) {
                    val rec = remoteRecs.optJSONObject(i) ?: continue
                    val id = rec.optString("id")
                    val rKind = rec.optString("kind", "debt")
                    val rDel = rec.optBoolean("deleted", false)
                    val rData = rec.optJSONObject("data") ?: JSONObject()
                    val rRev = rec.optLong("rev", 0L)
                    val rUpdatedMs = try {
                        Instant.parse(rec.optString("updated_at")).toEpochMilli()
                    } catch (_: Exception) {
                        now
                    }

                    val rm = recs.optJSONObject(id) ?: JSONObject()
                        .put("rev", 0L)
                        .put("seen", JSONObject.NULL)
                        .put("changedAt", 0L)
                        .put("deleted", false)
                        .put("kind", rKind)
                        .also { recs.put(id, it) }

                    val p = pushed[id]
                    val rCanon = if (rDel) "{}" else canon(rData)
                    val same = p != null && p.second == rDel && (rDel || rCanon == p.first)
                    if (same) {
                        rm.put("rev", rRev)
                        acked++
                        if (rm.optString("seen") == p!!.first || (p.second && rm.optBoolean("deleted", false))) {
                            rm.put("changedAt", 0L)
                        }
                        continue
                    }

                    val isCom = rData.optString("syncKind") == "commitment"
                    val kindNow = if (isCom) "commitment" else rKind
                    val localDirty = rm.optLong("changedAt", 0L) > 0L
                    val remoteNewer = rUpdatedMs > rm.optLong("changedAt", 0L)
                    val pushedDiffers = p != null && !p.second && !rDel && rCanon != p.first
                    val unsentCollides = localDirty && (p == null || rm.optString("seen") != p.first) && !rDel && rCanon != (p?.first)
                    val editedAt = rm.optLong("editedAt", 0L)
                    val localData = cur[id]?.second
                    val replacedRecent = editedAt > 0L && (now - editedAt) < 15 * 60 * 1000L && !rDel && localData != null && rCanon != canon(localData)

                    if (pushedDiffers || unsentCollides || replacedRecent) {
                        noteConflict(m2, id, kindNow, if (remoteNewer) "remote" else "local", localData, rData)
                        if (!remoteNewer) {
                            rm.put("rev", rRev)
                            continue
                        }
                    }

                    rm.put("rev", rRev).put("kind", kindNow).put("changedAt", 0L)
                    pulled++
                    if (rKind == "settings") {
                        st.put("settings", cloneObj(rData))
                        rm.put("seen", canon(rData)).put("deleted", false)
                        continue
                    }
                    val target = when {
                        rDel && findIdx(commsArr, id) >= 0 -> commsArr
                        rDel && findIdx(debtsArr, id) >= 0 -> debtsArr
                        isCom || (rDel && rm.optString("kind") == "commitment") -> commsArr
                        else -> debtsArr
                    }
                    val idx = findIdx(target, id)
                    if (rDel) {
                        if (idx >= 0) target.remove(idx)
                        rm.put("deleted", true).put("seen", JSONObject.NULL)
                    } else {
                        val cleanData = cloneObj(rData)
                        if (idx >= 0) target.put(idx, cleanData) else target.put(cleanData)
                        rm.put("deleted", false).put("seen", canon(cleanData))
                    }
                }
                m2.put("seq", r.json!!.optLong("seq", m2.optLong("seq", 0L)))
                m2.put("lastSync", System.currentTimeMillis())
                saveMeta(ctx, m2)
                SyncResult(true, pushed = items.length(), pulled = pulled, acked = acked).also {
                    if (pulled > 0 && epoch == ep) {
                        main.post { applyState(st) }
                    }
                }
            } catch (_: Exception) {
                SyncResult(false, "مفيش إنترنت")
            }
            main.post {
                busy = false
                cb(result)
            }
        }
    }

    private fun findIdx(arr: JSONArray, id: String): Int {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == id) return i
        }
        return -1
    }
}
