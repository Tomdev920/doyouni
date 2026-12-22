package app.doyouni

import app.doyouni.R
import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

class MainActivity : Activity() {
    companion object {
        const val RC_NOTIF = 11
        const val RC_EXPORT = 12
        const val RC_IMPORT = 13
        const val RC_CONTACTS_PERM = 14
        const val RC_PICK = 15
        const val RC_EXPORT_ICS = 16
        const val PRE_IMPORT = "before-import.json"
    }

    lateinit var ui: Ui
    var state: JSONObject = Dm.newState()
    private var curTab = "home"
    private var curFilter = "all"
    private var curSearch = ""
    private var curDetail: String? = null
    private var imeOpen = false
    fun isComFilterActive(): Boolean = curTab == "home" && curFilter == "com"
    private lateinit var root: FrameLayout
    private lateinit var scroll: ScrollView
    private lateinit var main: LinearLayout
    private lateinit var navBar: FrameLayout
    private lateinit var chatHost: FrameLayout
    private lateinit var toastView: TextView
    private var bellBadge: View? = null
    private var listBody: LinearLayout? = null
    private var pendingExportJson: String? = null
    private var pendingExportIcs: String? = null
    private var onPicked: ((String, String) -> Unit)? = null
    private var remSheet: Sheet? = null
    private var detailSheet: Sheet? = null
    val wideUi get() = ui.widthDp >= 700
    val colsUi get() = if (ui.widthDp >= 1000) 3 else if (ui.widthDp >= 700) 2 else 1
    private val wide get() = wideUi
    private val cols get() = colsUi
    val comms by lazy { Comms(this) }
    private var chatScreen: ChatScreen? = null
    private var cachedHomeGhost: View? = null
    private var homeBubTitle: TextView? = null
    private var homeBubSub: TextView? = null
    private var lastAutoSyncMs = 0L
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private val debts get() = Dm.list(state.optJSONArray("debts"))
    private fun find(id: String?) = debts.firstOrNull { it.optString("id") == id }
    private val vl get() = Dm.vlDays(state)

    // ---------------- lifecycle ----------------
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        ui = Ui(this)
        window.statusBarColor = C.bg
        window.navigationBarColor = C.white
        if (Build.VERSION.SDK_INT >= 23) {
            @Suppress("DEPRECATION")
            var flags = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= 26) {
                @Suppress("DEPRECATION")
                flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = flags
        }
        Dm.parseState(Store.load(this))?.let { state = it; if (Dm.migrate(state)) Store.save(this, state.toString()) }
        buildShell()
        render()
        Reminders.ensureChannel(this)
        val p = Store.prefs(this)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            && !p.getBoolean("asked_notif2", false)
        ) {
            p.edit().putBoolean("asked_notif2", true).putBoolean("asked_notif", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), RC_NOTIF)
        }
        handleIntent(intent)
        registerNetCallback()
        autoSync()
        // a phone that was off or asleep at the reminder minute catches up as soon as the app is opened
        window.decorView.post { try { Reminders.fireDue(this, "فتح التطبيق") } catch (e: Exception) { } }
        root.postDelayed(object : Runnable {
            override fun run() {
                renderBell()
                if (curTab == "home") render()
                autoSync()
                root.postDelayed(this, 5 * 60 * 1000L)
            }
        }, 5 * 60 * 1000L)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        handleIntent(i)
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val data = i.data
        if (data != null) {
            val frag = data.fragment.orEmpty()
            val query = data.query.orEmpty()
            val raw = if (frag.contains("access_token")) frag else query
            if (raw.contains("type=recovery") && raw.contains("access_token=")) {
                val tok = Regex("access_token=([^&]+)").find(raw)?.groupValues?.getOrNull(1)?.let { Uri.decode(it) }
                if (!tok.isNullOrEmpty()) {
                    i.data = null
                    root.postDelayed({ openSetPassword(tok) }, 300)
                }
            }
        }
        if (i.hasExtra("debtId")) {
            val id = i.getStringExtra("debtId")
            val pay = i.getBooleanExtra("pay", false)
            i.removeExtra("debtId")
            if (find(id) != null) {
                curDetail = id
                show("home")
                openDetail(id!!, autoPay = pay && !Dm.settled(find(id)!!))
            }
        }
    }

    private fun registerNetCallback() {
        try {
            val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    runOnUiThread { autoSync(force = false) }
                }
            }
            cm.registerNetworkCallback(NetworkRequest.Builder().build(), cb)
            netCb = cb
        } catch (_: Exception) {}
    }

    private fun unregisterNetCallback() {
        val cb = netCb ?: return
        netCb = null
        try {
            val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {}
    }

    private fun autoSync(force: Boolean = false) {
        if (!Sync.linked(this)) return
        val now = System.currentTimeMillis()
        if (!force && now - lastAutoSyncMs < 60_000L) return
        lastAutoSyncMs = now
        Sync.sync(
            this,
            getState = { state },
            applyState = { newSt ->
                state = newSt
                save(notifySync = false)
                render()
            }
        ) { /* silent background sync */ }
    }

    override fun onResume() {
        super.onResume()
        Reminders.fireDue(this)
        renderBell()
        autoSync()
        if (remSheet?.dlg?.isShowing == true) {
            remSheet?.dlg?.dismiss()
            openBell()
        }
        if (curTab == "chat") chatScreen?.onResume() else startHomeMp()
    }

    override fun onPause() {
        super.onPause()
        chatScreen?.onPause()
        pauseHomeMp()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterNetCallback()
        releaseHomeMp()
        chatScreen?.release()
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        cachedHomeGhost = null
        buildShell()
        render()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when (curTab) {
            "chat" -> show("home")
            "list" -> show("home")
            else -> finish()
        }
    }

    // ---------------- state ----------------
    fun save(notifySync: Boolean = true) {
        Dm.migrate(state)   // every write collapses the retired 'shop' category into 'mobile'
        Store.save(this, state.toString())
        if (notifySync) Sync.noteSave(this, state)
        Reminders.reschedule(this)
    }

    /** The system toast (about 3.5 s, drawn above any open sheet) for messages that must not be missed. */
    fun bigToast(m: String) {
        try { android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_LONG).show() } catch (e: Exception) { }
        toast(m)
    }

    fun toast(m: String) {
        toastView.text = m
        toastView.visibility = View.VISIBLE
        toastView.animate().cancel()
        toastView.alpha = 0f
        toastView.translationY = ui.uf(-12)
        toastView.animate().alpha(1f).translationY(0f).setDuration(200).withEndAction {
            toastView.postDelayed({
                toastView.animate().alpha(0f).setDuration(200).withEndAction { toastView.visibility = View.GONE }.start()
            }, 2000)
        }.start()
    }

    // ---------------- shell ----------------
    private fun buildShell() {
        root = FrameLayout(this).apply {
            setBackgroundColor(C.bg)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            clipChildren = false
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            clipChildren = false
        }
        val col = MaxWidthLinear(this, ui.dp(if (wide) 1080 else 430)).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            setBackgroundColor(C.bg)
        }
        col.addView(buildHeader(), ui.lp())
        main = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            setPadding(0, 0, 0, ui.u(110))
        }
        col.addView(main, ui.lp(h = WRAP))
        scroll.addView(col, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_HORIZONTAL))
        root.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))

        chatHost = FrameLayout(this).apply { visibility = View.GONE }
        root.addView(chatHost, FrameLayout.LayoutParams(MATCH, MATCH))
        chatScreen?.let { cs ->
            (cs.view.parent as? ViewGroup)?.removeView(cs.view)
            chatHost.addView(cs.view, FrameLayout.LayoutParams(MATCH, MATCH))
            chatHost.visibility = if (curTab == "chat") View.VISIBLE else View.GONE
            scroll.visibility = if (curTab == "chat") View.GONE else View.VISIBLE
        }

        navBar = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        val dockWidth = if (wide) min(ui.dp(430), resources.displayMetrics.widthPixels) else MATCH
        root.addView(
            navBar,
            FrameLayout.LayoutParams(dockWidth, ui.u(112), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        )

        // Exact web #toast: bg --ink, white 12.1u/500, radius 14u, top 66u
        toastView = ui.tv("", 12.1f, 500, C.white).apply {
            background = ui.shape(C.ink, 14f)
            setPadding(ui.u(16), ui.u(10), ui.u(16), ui.u(10))
            visibility = View.GONE
            ui.shadow(this, 8f, 0x301F2933)
            gravity = Gravity.CENTER
            maxWidth = ui.u(320)
        }
        root.addView(
            toastView,
            FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = ui.u(66)
            }
        )
        setContentView(root)
        // platform insets only: no androidx, so the app is Android SDK + Kotlin and nothing else
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                val imeVisible = insets.isVisible(WindowInsets.Type.ime()) || ime.bottom > 0
                v.setPadding(bars.left, bars.top, bars.right, max(bars.bottom, ime.bottom))
                if (curTab == "chat") chatScreen?.onKeyboardChanged(imeVisible)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        root.requestApplyInsets()
        // The IME insets from the listener above proved unreliable on device (the keyboard was up while
        // it still reported closed), so the keyboard state is taken from the layout instead: with
        // adjustResize the root loses height exactly when the IME opens.
        root.viewTreeObserver.addOnGlobalLayoutListener {
            // re-evaluated on every layout pass, from the root's own height: a frame read can latch
            val screenH = resources.displayMetrics.heightPixels
            val frame = android.graphics.Rect().also { root.getWindowVisibleDisplayFrame(it) }.height()
            val rootH = root.height
            val open = (screenH - frame > screenH * 0.15) || (rootH > 0 && screenH - rootH > screenH * 0.15)
            imeOpen = open
            chatScreen?.onKeyboardChanged(open)
        }
    }

    /** Exact web .hdr: padding 19.9u 21.7u 0, gap 10u, title 16.5u/700, sub 10.4u/500 --muted, buttons 41.6u. */
    private fun buildHeader(): View {
        val h = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setBackgroundColor(C.bg)
            setPadding(ui.u(21.7), ui.u(19.9), ui.u(21.7), 0)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            clipChildren = false
        }
        val bt = ui.vbox()
        bt.addView(ui.tv("ديوني", 16.5f, 700, C.ink))
        bt.addView(ui.tv("فلوسك، ليك وعليك، في مكان واحد.", 10.4f, 500, C.muted), ui.lp(t = 2.1))
        row.addView(bt, LinearLayout.LayoutParams(0, WRAP, 1f))

        val actions = ui.hbox().apply { clipChildren = false }
        val bellFrame = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        val bell = iconBtn("bell")
        ui.click(bell, 0.9f) { openBell() }
        bellFrame.addView(bell, FrameLayout.LayoutParams(ui.u(41.6), ui.u(41.6)))
        // Subtle web .icb .dot (6.5u rose circle at top-start of bell button)
        val dot = View(this).apply {
            background = ui.shape(C.rose, 99f, C.white, 1.2f)
            visibility = View.GONE
        }
        bellBadge = dot
        bellFrame.addView(
            dot,
            FrameLayout.LayoutParams(ui.u(7.5), ui.u(7.5), Gravity.TOP or Gravity.RIGHT).apply {
                topMargin = ui.u(8)
                rightMargin = ui.u(9)
            }
        )
        actions.addView(bellFrame, LinearLayout.LayoutParams(ui.u(41.6), ui.u(41.6)))

        val gear = iconBtn("gear")
        ui.click(gear, 0.9f) { openSettings() }
        actions.addView(gear, LinearLayout.LayoutParams(ui.u(41.6), ui.u(41.6)).apply { marginStart = ui.u(7.8) })
        row.addView(actions, LinearLayout.LayoutParams(WRAP, WRAP))
        h.addView(row, ui.lp())
        return h
    }

    private fun iconBtn(name: String): FrameLayout = FrameLayout(this).apply {
        background = ui.shape(C.white, 99f, C.line, 1f)
        ui.shadow(this, 6f, 0x201F2933)
        val i = ui.icon(name, 17.3f, C.navy2)
        addView(i, FrameLayout.LayoutParams(ui.u(17.3), ui.u(17.3), Gravity.CENTER))
    }

    /** Exact web .dock + .fab: height 79.7u, top radius 29.5u, padding 0 19.9u 0 93.6u (physical L/R), FAB on physical left. */
    private fun updateNav() {
        navBar.removeAllViews()
        if (curTab == "chat") {
            navBar.visibility = View.GONE
            return
        }
        navBar.visibility = View.VISIBLE

        fun tab(name: String, label: String, icon: String): View = ui.vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val on = curTab == name
            val col = if (on) C.navy else C.muted
            addView(ui.icon(icon, 17.3f, col), LinearLayout.LayoutParams(ui.u(17.3), ui.u(17.3)))
            addView(
                ui.tv(label, 10.1f, if (on) 700 else 500, col).apply { gravity = Gravity.CENTER },
                ui.lp(t = 4.2)
            )
            minimumWidth = ui.u(60.7)
            ui.click(this, 0.94f) { show(name) }
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = ui.shapeTop(C.white, 29.5f).apply {
                setStroke(Math.max(1, ui.u(1)), C.line)
            }
            ui.shadow(this, 8f, 0x241F2933)
            // Physical padding matching CSS: padding: 0 19.9u 0 93.6u (left reserved for FAB)
            setPadding(ui.u(93.6), 0, ui.u(19.9), 0)
        }
        bar.addView(tab("home", "الرئيسية", "home"), LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(tab("list", "الديون", "list"), LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(ghostTab("chat", "الشبح"), LinearLayout.LayoutParams(0, WRAP, 1f))
        navBar.addView(bar, FrameLayout.LayoutParams(MATCH, ui.u(79.7), Gravity.BOTTOM))

        // FAB ring: 53.7u navy circle + 5.2u white outer ring (box-shadow 0 0 0 5.2u #FFF)
        // Must have higher elevation than dock bar so Android renders the FAB strictly ON TOP of the bar.
        val fab = FrameLayout(this).apply {
            background = ui.shape(C.navy, 99f)
            ui.shadow(this, 14f, 0x381F2933)
            contentDescription = "إضافة دين"
            addView(ui.icon("plus", 20.8f, C.white), FrameLayout.LayoutParams(ui.u(20.8), ui.u(20.8), Gravity.CENTER))
        }
        ui.click(fab, 0.9f) { openAddForm(null) }
        val ring = FrameLayout(this).apply {
            background = ui.shape(C.white, 99f)
            setPadding(ui.u(5.2), ui.u(5.2), ui.u(5.2), ui.u(5.2))
            ui.shadow(this, 12f, 0x261F2933)
            addView(fab, FrameLayout.LayoutParams(ui.u(53.7), ui.u(53.7), Gravity.CENTER))
        }
        navBar.addView(
            ring,
            FrameLayout.LayoutParams(ui.u(64.1), ui.u(64.1), Gravity.BOTTOM or Gravity.LEFT).apply {
                bottomMargin = ui.u(45.1 - 5.2)
                leftMargin = ui.u(19.9 - 5.2)
            }
        )
        ring.bringToFront()
    }

    /** Exact web .tab .gchip: 26u white circle with shadow holding 22u ghost image. */
    private fun ghostTab(name: String, label: String): View {
        val on = curTab == name
        val chip = FrameLayout(this).apply {
            background = ui.shape(C.white, 99f)
            ui.shadow(this, 3f, 0x1A1F2933)
            clipToOutline = true
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ghost_tab)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, FrameLayout.LayoutParams(ui.u(22), ui.u(22), Gravity.CENTER))
        }
        val col = ui.vbox().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            minimumWidth = ui.u(60.7)
            addView(chip, LinearLayout.LayoutParams(ui.u(26), ui.u(26)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(
                ui.tv(label, 10.1f, if (on) 700 else 500, if (on) C.navy else C.muted).apply { gravity = Gravity.CENTER },
                ui.lp(t = 4.2)
            )
        }
        ui.click(col, 0.94f) { show(name) }
        return col
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        val focused = currentFocus ?: root
        imm?.hideSoftInputFromWindow(focused.windowToken, 0)
        focused.clearFocus()
    }

    private fun show(tab: String) {
        curTab = tab
        if (tab == "chat") {
            if (chatScreen == null) {
                chatScreen = ChatScreen(this)
                chatHost.addView(chatScreen!!.view, FrameLayout.LayoutParams(MATCH, MATCH))
            }
            pauseHomeMp()
            window.statusBarColor = C.bg
            root.setBackgroundColor(C.bg)
            chatHost.visibility = View.VISIBLE
            scroll.visibility = View.GONE
            navBar.visibility = View.GONE
            chatScreen?.onResume()
            render()
            return
        }
        hideKeyboard()
        window.statusBarColor = C.bg
        root.setBackgroundColor(C.bg)
        chatHost.visibility = View.GONE
        scroll.visibility = View.VISIBLE
        render()
        if (curTab == "home") startHomeMp()
        scroll.scrollTo(0, 0)
    }

    private fun renderBell() {
        val n = Dm.reminders(state).size
        bellBadge?.visibility = if (n == 0) View.GONE else View.VISIBLE
    }

    fun showHomeFromChat() {
        show("home")
    }

    fun render() {
        // Keep cachedHomeGhost attached at index 0 on Home so its TextureView/SurfaceTexture is never destroyed.
        if (curTab == "home" && cachedHomeGhost != null && main.childCount > 0 && main.getChildAt(0) === cachedHomeGhost) {
            for (i in main.childCount - 1 downTo 1) main.removeViewAt(i)
        } else {
            main.removeAllViews()
        }
        listBody = null
        if (curTab == "chat") {
            updateNav()
            renderBell()
            return
        }
        when (curTab) {
            "home" -> renderHome()
            "list" -> renderList()
            else -> renderHome()
        }
        updateNav()
        renderBell()
    }

    // ---------------- shared widgets ----------------
    /** Exact web .card: padding 14.7u, radius 19.9u, shadow; .vl has gradient #FFF->#FFF6F7 + 2px #FF5D6C border; .pbar rose=onMe, navy2=toMe. */
    private fun debtCard(d: JSONObject): View {
        val rem = Dm.remaining(d)
        val tot = Dm.total(d)
        val paid = tot - rem
        val pct = if (tot > 0) Math.min(100.0, paid / tot * 100).toFloat() else 0f
        val toMe = d.optString("direction") == "toMe"
        val vlc = Dm.isVeryLate(state, d)
        val shop = Dm.isShop(d)

        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = if (vlc) ui.shapeVlCard(19.9f) else ui.shape(C.white, 19.9f, C.line, 1f)
            ui.shadow(this, 6f, 0x1E1F2933)
            setPadding(ui.u(14.7), ui.u(14.7), ui.u(14.7), ui.u(14.7))
            isClickable = true
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        val nm = ui.vbox()
        val nameRow = ui.hbox()
        nameRow.addView(
            ui.icon("cat_" + Dm.catId(d), 17.3f, if (shop) C.brown else C.navy2),
            LinearLayout.LayoutParams(ui.u(17.3), ui.u(17.3)).apply { marginEnd = ui.u(6.9) }
        )
        nameRow.addView(
            ui.tv(d.optString("person"), 13.5f, 600, C.ink).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            },
            LinearLayout.LayoutParams(0, WRAP, 1f)
        )
        nm.addView(nameRow)
        nm.addView(
            ui.tv(
                Dm.catLabel(Dm.catId(d)) + " · " + (if (toMe) "ليك" else "عليك"),
                10.1f, 500, if (shop) C.brown else C.muted
            ).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
            ui.lp(t = 2, l = 23.9)
        )
        top.addView(nm, LinearLayout.LayoutParams(0, WRAP, 1f))

        val amt = ui.vbox().apply { gravity = Gravity.LEFT }
        val amountTxt = Dm.fmt(rem)
        val isSm = amountTxt.length > 9
        amt.addView(
            ui.tv(
                ui.sp(amountTxt, "ج.م", if (isSm) 8f else 9.5f, C.muted, 600),
                if (isSm) 10.6f else 15.6f, 700, if (vlc) C.coralD else C.ink
            ).apply { maxLines = 1 }
        )
        amt.addView(
            ui.tv((if (toMe) "ليّ" else "عليّا") + " · من " + Dm.fmt(tot), 10.1f, 500, C.muted).apply { maxLines = 1 },
            ui.lp(t = 3)
        )
        top.addView(amt, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ui.u(10) })

        if (d.optString("phone").isNotEmpty()) {
            val acts = ui.hbox()
            fun cbtn(icon: String, bg: Int, fg: Int, kind: String): View {
                val b = FrameLayout(this).apply {
                    background = ui.shape(bg, 10.4f)
                    addView(ui.icon(icon, 15f, fg), FrameLayout.LayoutParams(ui.u(15), ui.u(15), Gravity.CENTER))
                }
                ui.click(b, 0.9f) { cardCall(d, kind) }
                return b
            }
            acts.addView(cbtn("wa", C.greenBg, C.greenD, "wa"), LinearLayout.LayoutParams(ui.u(30.3), ui.u(30.3)).apply { marginEnd = ui.u(6.9) })
            acts.addView(cbtn("phone", C.phBg, C.navy2, "ph"), LinearLayout.LayoutParams(ui.u(30.3), ui.u(30.3)))
            top.addView(acts, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ui.u(6.9) })
        }
        c.addView(top)

        val chips = Flow(this, ui.u(5.5))
        chips.addView(cardChip(d))
        when (Dm.prio(d)) {
            2 -> chips.addView(chipV("أولوية عالية", C.tint, C.navy, "flag"))
            1 -> chips.addView(chipV("مهم", C.soft, C.body2, "flag"))
        }
        c.addView(chips, ui.lp(t = 9.5))

        // Exact web .pbar: rose (#C0392B) for onMe, navy-2 (#47627F) for toMe; hidden if settled or pct <= 0
        if (!Dm.settled(d) && pct > 0f) {
            val barColor = if (toMe) C.navy2 else C.rose
            c.addView(
                Pbar(this, pct, barColor),
                LinearLayout.LayoutParams(MATCH, ui.u(5.2)).apply { topMargin = ui.u(10.4) }
            )
        }
        ui.click(c, 0.99f) {
            val id = d.optString("id")
            curDetail = id
            openDetail(id)
        }
        return c
    }

    /** Exact web .chip: 24.2u tall, 8.7u pad, 12.1u radius, 10.1u/600 text, 11.5u icon. */
    private fun chipV(text: String, bg: Int, fg: Int, icon: String? = null): View = ui.hbox().apply {
        background = ui.shape(bg, 12.1f)
        setPadding(ui.u(8.7), 0, ui.u(8.7), 0)
        minimumHeight = ui.u(24.2)
        gravity = Gravity.CENTER
        if (icon != null) {
            addView(ui.icon(icon, 11.5f, fg), LinearLayout.LayoutParams(ui.u(11.5), ui.u(11.5)).apply { marginEnd = ui.u(4) })
        }
        addView(ui.tv(text, 10.1f, 600, fg))
    }

    /** Exact web chipFor(d): clock/check icons + late/soon/done/active colors. */
    private fun cardChip(d: JSONObject): View {
        val st = Dm.status(d)
        return when (st) {
            "done" -> chipV("تم السداد", C.soft, C.muted, "check")
            "late" -> {
                val dd = -Dm.diffDays(Dm.due(d))
                val t = if (dd == 1) "متأخر يوم" else if (dd == 2) "متأخر يومين" else if (dd <= 10) "متأخر $dd أيام" else "متأخر $dd يوم"
                chipV(t, C.roseSoft, C.rose, "clock")
            }
            "soon" -> {
                val dd = Dm.diffDays(Dm.due(d))
                val t = if (dd == 0) "السداد النهارده" else "فاضل " + Dm.dayWord(dd)
                chipV(t, C.tint, C.navy, "clock")
            }
            else -> {
                if (Dm.due(d).isNotEmpty()) chipV(Dm.daysLeftTxt(d, true), C.soft, C.body2, "clock")
                else chipV("بدون موعد", C.soft, C.body2)
            }
        }
    }

    // ---------------- home pieces ----------------
    private val secClosed = HashSet<String>()
    private var homeMp: android.media.MediaPlayer? = null
    private var homeTex: TextureView? = null

    /** Exact web .sec-h .sec-tg: 12.4u/700 title + bold navy (n) + optional coral-d sub + 19u downward chev rotating 90deg when closed. */
    private fun collapsible(
        sec: LinearLayout,
        key: String,
        title: String,
        n: Int,
        color: Int,
        body: View,
        sub: String? = null
    ) {
        val tt = SpannableString("$title ($n)").apply {
            val st = title.length + 1
            setSpan(ForegroundColorSpan(C.navy), st, length, 0)
            setSpan(StyleSpan(Typeface.BOLD), st, length, 0)
        }
        val head = ui.hbox().apply {
            setPadding(ui.u(2), ui.u(6), ui.u(2), ui.u(2))
            minimumHeight = ui.u(32)
        }
        val titleWrap = Flow(this, ui.u(7))
        titleWrap.addView(ui.tv(tt, 12.4f, 700, color))
        if (sub != null) titleWrap.addView(ui.tv(sub, 10.2f, 500, C.coralD))
        head.addView(titleWrap, LinearLayout.LayoutParams(0, WRAP, 1f))
        val chev = ui.icon("chevdn", 19f, C.muted).apply {
            rotation = if (secClosed.contains(key)) 90f else 0f
        }
        head.addView(chev, LinearLayout.LayoutParams(ui.u(19), ui.u(19)).apply { marginStart = ui.u(8) })
        body.visibility = if (secClosed.contains(key)) View.GONE else View.VISIBLE
        ui.click(head, 0.99f) {
            if (secClosed.remove(key)) {
                body.visibility = View.VISIBLE
                chev.animate().rotation(0f).setDuration(180).start()
            } else {
                secClosed.add(key)
                body.visibility = View.GONE
                chev.animate().rotation(90f).setDuration(180).start()
            }
        }
        sec.addView(head)
        sec.addView(body)
    }

    private var homeMpPrepared = false
    private var homeSurf: android.view.Surface? = null

    private fun startHomeMp() {
        if (!homeMpPrepared || homeSurf == null) return
        try {
            homeMp?.let { if (!it.isPlaying) it.start() }
        } catch (_: Exception) {}
    }

    private fun pauseHomeMp() {
        if (!homeMpPrepared) return
        try {
            homeMp?.let { if (it.isPlaying) it.pause() }
        } catch (_: Exception) {}
    }

    private fun releaseHomeMp() {
        homeMpPrepared = false
        try { homeMp?.setSurface(null) } catch (_: Exception) {}
        try { homeMp?.release() } catch (_: Exception) {}
        homeMp = null
        try { homeSurf?.release() } catch (_: Exception) {}
        homeSurf = null
    }

    /** Exact web #homeTop: cached TextureView+MediaPlayer with strict SurfaceTexture/MediaPlayer lifecycle safety. */
    private fun homeGhost(hasDebts: Boolean, late: List<JSONObject>, soonFirst: JSONObject?): View {
        val (titleTxt, subTxt) = when {
            !hasDebts -> "لسه مفيش ديون متسجلة." to "اضغط + وسجّل أول دين، ليك أو عليك."
            late.isNotEmpty() -> {
                val first = late[0]
                ("عندك ${late.size} ${if (late.size == 1) "دين متأخر" else "ديون متأخرة"}.") to
                    ("أقربهم ${first.optString("person")} · ${Dm.fmt(Dm.remaining(first))} ج.م")
            }
            soonFirst != null -> {
                val days = Dm.diffDays(Dm.due(soonFirst))
                val remTxt = Dm.fmt(Dm.remaining(soonFirst))
                ("أقرب موعد سداد: ${soonFirst.optString("person")}.") to
                    ("فاضل ${Dm.dayWord(days)} · $remTxt ج.م")
            }
            else -> "مفيش ديون متأخرة أو قريبة السداد، كل حاجة تحت السيطرة." to
                "تقدر تضيف دين جديد من زرار + أو تراجع كل الديون من صفحة الديون."
        }
        val existing = cachedHomeGhost
        if (existing != null) {
            homeBubTitle?.text = titleTxt
            homeBubSub?.text = subTxt
            if (existing.parent !== main) {
                (existing.parent as? ViewGroup)?.removeView(existing)
                return existing
            }
            return existing
        }

        val wrap = ui.vbox().apply { clipChildren = false; clipToPadding = false }
        val stage = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        val tv = TextureView(this)
        homeTex = tv
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                try {
                    try { homeMp?.setSurface(null) } catch (_: Exception) {}
                    try { homeSurf?.release() } catch (_: Exception) {}
                    val sf = android.view.Surface(st)
                    homeSurf = sf
                    val cur = homeMp
                    if (cur != null && homeMpPrepared) {
                        cur.setSurface(sf)
                        if (curTab == "home") startHomeMp()
                        return
                    }
                    releaseHomeMp()
                    val sf2 = android.view.Surface(st)
                    homeSurf = sf2
                    val afd = assets.openFd("ghost/ghost-neutral.mp4")
                    val mp = android.media.MediaPlayer()
                    mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                    mp.isLooping = true
                    mp.setVolume(0f, 0f)
                    mp.setSurface(sf2)
                    mp.setOnErrorListener { _, _, _ ->
                        homeMpPrepared = false
                        releaseHomeMp()
                        true
                    }
                    mp.setOnPreparedListener {
                        homeMpPrepared = true
                        if (curTab == "home" && homeSurf != null) {
                            startHomeMp()
                        }
                    }
                    homeMp = mp
                    mp.prepareAsync()
                } catch (_: Exception) {
                    releaseHomeMp()
                }
            }
            override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                // Always detach MediaPlayer surface BEFORE the system abandons the SurfaceTexture BufferQueue.
                releaseHomeMp()
                return true
            }
            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
        }
        stage.addView(
            tv,
            FrameLayout.LayoutParams(ui.u(274), ui.u(274), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = ui.u(-23)
            }
        )
        wrap.addView(stage, LinearLayout.LayoutParams(MATCH, ui.u(235)).apply { topMargin = ui.u(-3.5) })

        val tView = ui.tv(titleTxt, 14.2f, 600, C.ink).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.45f)
        }
        val sView = ui.tv(subTxt, 13.2f, 500, C.body2).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.45f)
        }
        homeBubTitle = tView
        homeBubSub = sView
        val inner = ui.vbox().apply {
            setPadding(ui.u(17.3), ui.u(12.5), ui.u(17.3), ui.u(13.9))
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ui.tv("الشبح", 10.7f, 500, C.muted).apply { gravity = Gravity.CENTER })
            addView(tView, ui.lp(t = 3.5))
            addView(sView, ui.lp(t = 2))
        }
        val bub = ui.bubbleWithTip(inner, centered = true)
        wrap.addView(
            bub,
            LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = ui.u(-41.6)
                marginStart = ui.u(23.4)
                marginEnd = ui.u(23.4)
            }
        )
        ui.click(bub, 0.98f) { show("chat") }
        cachedHomeGhost = wrap
        return wrap
    }

    /** Exact web .strip: عليك | ليك عند الناس | ديون المحل. Each cell is also the filter for its own set. */
    private fun homeStrip(onMe: Double, toMe: Double, shopSum: Double, onPick: (String) -> Unit): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ui.shape(C.white, 19.9f, C.line, 1f)
            ui.shadow(this, 6f, 0x1E1F2933)
            setPadding(0, ui.u(13), 0, ui.u(13))
        }
        fun cell(raw: Double, label: String, first: Boolean, key: String) {
            if (!first) {
                card.addView(
                    View(this).apply { setBackgroundColor(C.line) },
                    LinearLayout.LayoutParams(Math.max(1, ui.u(1)), MATCH)
                )
            }
            val txt = Dm.fmt(raw)
            val isSm = txt.length > 9
            val box = ui.vbox().apply {
                gravity = Gravity.CENTER
                setPadding(ui.u(4), 0, ui.u(4), 0)
                addView(
                    ui.tv(
                        ui.sp(txt, "ج.م", if (isSm) 7.5f else 9.5f, C.ink, 600),
                        if (isSm) 9.6f else 16.5f, 700, C.ink
                    ).apply { gravity = Gravity.CENTER; maxLines = 1 }
                )
                addView(ui.tv(label, 10.1f, 500, C.muted).apply { gravity = Gravity.CENTER; maxLines = 1 }, ui.lp(t = 5.2))
            }
            ui.click(box, 0.98f) { onPick(key) }
            card.addView(box, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        cell(onMe, "عليك", true, "onMe")
        cell(toMe, "ليك عند الناس", false, "toMe")
        cell(shopSum, "ديون المحل", false, "shop")
        return card
    }

    /** Exact web .pills / .pill geometry. */
    private fun pillsRow(includeCom: Boolean, onPick: (String) -> Unit): View {
        val allDefs = listOf(
            "all" to "الكل",
            "toMe" to "ليّ",
            "onMe" to "عليّا",
            "vlate" to "متأخرة جدًا",
            "shop" to "المحل",
            "com" to "الالتزامات"
        )
        val defs = if (includeCom) allDefs else allDefs.filter { it.first != "com" }
        val activeFilter = if (!includeCom && curFilter == "com") "all" else curFilter
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(ui.u(21.7), ui.u(18.2), ui.u(21.7), 0)
            addView(row)
        }
        val views = HashMap<String, TextView>()
        fun style() {
            for ((k, v) in views) {
                val on = k == activeFilter
                v.background = ui.shape(if (on) C.navy else C.white, 29.2f, if (on) C.navy else C.border, 1f)
                v.setTextColor(if (on) C.white else C.body2)
                v.typeface = ui.face(if (on) 600 else 500)
            }
        }
        defs.forEachIndexed { idx, (k, t) ->
            val p = ui.tv(t, 11.4f, 500, C.body2).apply {
                gravity = Gravity.CENTER
                setPadding(ui.u(9.5), 0, ui.u(9.5), 0)
                minimumHeight = ui.u(33.8)
                maxLines = 1
            }
            ui.click(p, 0.95f) { curFilter = k; onPick(k) }
            views[k] = p
            row.addView(p, LinearLayout.LayoutParams(WRAP, ui.u(33.8)).apply { if (idx < defs.lastIndex) marginEnd = ui.u(4) })
        }
        style()
        return hs
    }

    /** 0 = very late, 1 = late, 2 = due soon, 3 = everything else. Only for ordering. */
    private fun rank(d: JSONObject): Int = when {
        Dm.status(d) == "late" && Dm.isVeryLate(state, d) -> 0
        Dm.status(d) == "late" -> 1
        Dm.status(d) == "soon" -> 2
        else -> 3
    }

    private fun filterLabel(k: String) = when (k) {
        "toMe" -> "ليّ"; "onMe" -> "عليّا"; "vlate" -> "متأخرة جدًا"; "shop" -> "المحل"
        "com" -> "الالتزامات"; else -> "الكل"
    }

    private fun renderHome() {
        // The three cells are the whole account, and each one is the same set its pill shows, so a cell
        // and the list can never disagree. Tapping a cell applies that filter.
        val act = debts.filter { !Dm.settled(it) }
        val toMe = act.filter { it.optString("direction") == "toMe" }.sumOf { Dm.remaining(it) }
        val onMe = act.filter { it.optString("direction") == "onMe" }.sumOf { Dm.remaining(it) }
        val shopSum = act.filter { Dm.isShop(it) }.sumOf { Dm.remaining(it) }
        val late = act.filter { Dm.due(it).isNotEmpty() && Dm.diffDays(Dm.due(it)) < 0 }
        val soonFirst = act.filter { Dm.due(it).isNotEmpty() && Dm.diffDays(Dm.due(it)) >= 0 }
            .minByOrNull { Dm.diffDays(Dm.due(it)) }

        val ghost = homeGhost(debts.isNotEmpty(), late, soonFirst)
        if (ghost.parent !== main) main.addView(ghost)
        main.addView(
            homeStrip(onMe, toMe, shopSum) { k -> curFilter = k; render() },
            ui.lp(t = 18.2, l = 21.7, r = 21.7)
        )
        main.addView(pillsRow(includeCom = true) { render() }, ui.lp())

        val onlyCom = curFilter == "com"
        val hasCom = Com.list(state).isNotEmpty()

        // One predicate per pill, each on one dimension only. Nothing borrows another pill's rule and no
        // pill silently hides a bucket: «ليّ» is every debt owed to him (shop included), «المحل» is the
        // shop only, «متأخرة جدًا» is every very-late debt whatever its direction or category.
        val view = debts.filter { d ->
            if (Dm.settled(d)) return@filter false
            when (curFilter) {
                "toMe" -> d.optString("direction") == "toMe"
                "onMe" -> d.optString("direction") == "onMe"
                "vlate" -> Dm.isVeryLate(state, d)
                "shop" -> Dm.isShop(d)
                "com" -> false
                else -> true
            }
        }
        val viewSum = view.sumOf { Dm.remaining(it) }

        if (!onlyCom && debts.isNotEmpty()) {
            // the filter's own count and total, so the screen and the filter can never disagree
            main.addView(
                ui.tv(filterLabel(curFilter) + " · " + view.size + " دين · " + Dm.fmt(viewSum) + " ج.م", 11.2f, 600, C.muted)
                    .apply { gravity = Gravity.CENTER },
                ui.lp(t = 13, l = 21.7, r = 21.7)
            )
        }

        if (!onlyCom && view.isEmpty() && debts.isNotEmpty()) {
            main.addView(
                ui.tv("مفيش ديون في الفلتر ده.", 12.4f, 600, C.muted).apply { gravity = Gravity.CENTER },
                ui.lp(t = 18, b = 8, l = 21.7, r = 21.7)
            )
        }

        // One-time nudge for the un-merged bucket: a single dismissible line, never a modal on launch.
        if (!onlyCom && catSplitIds().isNotEmpty() && !catCardDismissed()) {
            val row = ui.hbox().apply {
                background = ui.shape(C.brownBg, 16f)
                setPadding(ui.u(12), ui.u(10), ui.u(12), ui.u(10))
            }
            row.addView(ui.icon("cat_shop", 16f, C.brown), LinearLayout.LayoutParams(ui.u(16), ui.u(16)).apply { marginEnd = ui.u(8) })
            row.addView(
                ui.tv("ديون المحل — مين فيهم موبايلات؟", 11.8f, 600, C.brown).apply { maxLines = 2 },
                LinearLayout.LayoutParams(0, WRAP, 1f)
            )
            val go = ui.tv("راجعهم", 11.8f, 700, C.white).apply {
                gravity = Gravity.CENTER
                background = ui.shape(C.brown, 99f)
                setPadding(ui.u(11), ui.u(6), ui.u(11), ui.u(6))
            }
            ui.click(go, 0.96f) { openCatSplit() }
            row.addView(go, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ui.u(8) })
            val x = ui.icon("x", 13f, C.brown)
            ui.click(x, 0.95f) {
                state.getJSONObject("settings").put("catCardDismissed", true); save(); render()
            }
            row.addView(x, LinearLayout.LayoutParams(ui.u(15), ui.u(15)).apply { marginStart = ui.u(10) })
            main.addView(row, ui.lp(t = 10, l = 21.7, r = 21.7))
        }

        // One section, one place: every recorded debt under «الديون المسجلة», worst first. No debt is pulled
        // out into a second coloured block that quietly takes it away from the totals above it.
        if (!onlyCom && view.isNotEmpty()) {
            val cardsHost = ui.vbox().apply { setPadding(ui.u(21.7), ui.u(12), ui.u(21.7), 0) }
            val sec = ui.vbox().apply {
                background = ui.shape(C.white, 22f, C.line, 1f)
                setPadding(ui.u(12), ui.u(12), ui.u(12), ui.u(12))
            }
            val sorted = view.sortedWith(Comparator { a, b ->
                val x = rank(a) - rank(b)
                if (x != 0) x else Dm.diffDays(Dm.due(a)) - Dm.diffDays(Dm.due(b))
            })
            val body = ui.grid(sorted.map { debtCard(it) }, cols, gap = 10, rowGap = 9.5f)
                .apply { setPadding(0, ui.u(6), 0, 0) }
            collapsible(sec, "debts", "الديون المسجلة", view.size, C.navy, body)
            cardsHost.addView(sec, ui.lp(b = 9.5))
            main.addView(cardsHost, ui.lp())
        }

        // Commitments section styled identically to web #commSec
        comms.renderHomeSection(main)

        val showHint = if (onlyCom) !hasCom else debts.isEmpty()
        if (showHint) {
            val hint = if (onlyCom) "مفيش التزامات متسجلة. اضغط + واختار «التزام» وسجّل واحد."
            else "تقدر تضيف دين جديد من زرار + أو تراجع كل الديون من صفحة الديون."
            main.addView(
                ui.tv(hint, 10.4f, 500, C.muted).apply {
                    gravity = Gravity.CENTER
                    setLineSpacing(0f, 1.55f)
                },
                LinearLayout.LayoutParams(ui.u(302), WRAP).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    topMargin = ui.u(28)
                    bottomMargin = ui.u(18)
                }
            )
        }
    }

    // ---------------- list ----------------
    private fun renderList() {
        val sr = ui.hbox().apply {
            background = ui.shape(C.white, 18.2f, C.line, 1f)
            ui.shadow(this, 6f, 0x1E1F2933)
            setPadding(ui.u(15.6), 0, ui.u(15.6), 0)
            minimumHeight = ui.u(49.4)
        }
        sr.addView(ui.icon("search", 17.3f, C.muted), LinearLayout.LayoutParams(ui.u(17.3), ui.u(17.3)).apply { marginEnd = ui.u(9.5) })
        val et = EditText(this).apply {
            hint = "دوّر باسم الشخص..."
            setHintTextColor(C.muted)
            background = null
            setPadding(0, 0, 0, 0)
            typeface = ui.face(500)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ui.usp(13.5f))
            setTextColor(C.ink)
            includeFontPadding = false
            setSingleLine(true)
            setText(curSearch)
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { curSearch = s.toString().trim(); fillList() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        sr.addView(et, LinearLayout.LayoutParams(0, MATCH, 1f))
        main.addView(
            sr,
            LinearLayout.LayoutParams(MATCH, ui.u(49.4)).apply {
                topMargin = ui.u(19.1)
                marginStart = ui.u(21.7)
                marginEnd = ui.u(21.7)
            }
        )
        main.addView(pillsRow(includeCom = false) { renderListRefresh() }, ui.lp())
        listBody = ui.vbox().apply { setPadding(ui.u(21.7), ui.u(16), ui.u(21.7), 0) }
        main.addView(listBody, ui.lp())
        fillList()
    }

    private fun renderListRefresh() {
        main.removeAllViews()
        renderList()
    }

    /** Exact web #listEmpty: ghost image (235u) + .bub.under with diamond tip & centered copy. */
    private fun listEmptyBubble(): View {
        val wrap = ui.vbox().apply {
            clipChildren = false
            clipToPadding = false
            setPadding(0, ui.u(16), 0, 0)
        }
        val stage = FrameLayout(this).apply { clipChildren = false }
        val img = ImageView(this).apply {
            setImageResource(R.drawable.ghost_tab)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        stage.addView(img, FrameLayout.LayoutParams(ui.u(210), ui.u(210), Gravity.CENTER))
        wrap.addView(stage, LinearLayout.LayoutParams(MATCH, ui.u(220)))

        val none = debts.isEmpty()
        val inner = ui.vbox().apply {
            setPadding(ui.u(17.3), ui.u(12.5), ui.u(17.3), ui.u(13.9))
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ui.tv("الشبح", 10.7f, 500, C.muted).apply { gravity = Gravity.CENTER })
            addView(
                ui.tv(if (none) "لسه مفيش ديون متسجلة." else "مفيش نتائج مطابقة.", 14.2f, 600, C.ink)
                    .apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.45f) },
                ui.lp(t = 3.5)
            )
            addView(
                ui.tv(if (none) "اضغط + وسجّل أول دين، لك أو عليك." else "جرّب اسم تاني أو غيّر الفلتر.", 13.2f, 500, C.body2)
                    .apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.45f) },
                ui.lp(t = 2)
            )
        }
        wrap.addView(
            ui.bubbleWithTip(inner, centered = true),
            LinearLayout.LayoutParams(MATCH, WRAP).apply {
                topMargin = ui.u(-26)
                marginStart = ui.u(1.7)
                marginEnd = ui.u(1.7)
            }
        )
        return wrap
    }

    private fun fillList() {
        val lb = listBody ?: return
        lb.removeAllViews()
        var list = debts
        // same single-dimension predicates as home, so a pill means the same thing on both screens
        list = when (curFilter) {
            "toMe" -> list.filter { it.optString("direction") == "toMe" }
            "onMe" -> list.filter { it.optString("direction") == "onMe" }
            "vlate" -> list.filter { Dm.isVeryLate(state, it) }
            "shop" -> list.filter { Dm.isShop(it) }
            else -> list
        }
        if (curSearch.isNotEmpty()) list = list.filter { it.optString("person").contains(curSearch) || it.optString("notes").contains(curSearch) }
        val o = mapOf("late" to 1, "soon" to 2, "active" to 3, "done" to 4)
        list = list.sortedWith(Comparator { a, b ->
            val sa = if (Dm.isVeryLate(state, a)) 0 else o[Dm.status(a)]!!
            val sb = if (Dm.isVeryLate(state, b)) 0 else o[Dm.status(b)]!!
            if (sa != sb) return@Comparator sa - sb
            if (sa < 4 && Dm.prio(a) != Dm.prio(b)) return@Comparator Dm.prio(b) - Dm.prio(a)
            val da = Dm.due(a)
            val db = Dm.due(b)
            if (da.isNotEmpty() && db.isNotEmpty() && da != db) return@Comparator if (da < db) -1 else 1
            val ca = a.optString("createdAt")
            val cb = b.optString("createdAt")
            if (ca == cb) 0 else if (cb < ca) -1 else 1
        })
        if (list.isEmpty()) lb.addView(listEmptyBubble())
        else if (curFilter == "shop") {
            val sec = ui.vbox().apply {
                background = ui.shape(C.brownBg, 22f)
                setPadding(ui.u(12), ui.u(12), ui.u(12), ui.u(12))
            }
            val body = ui.grid(list.map { debtCard(it) }, cols, gap = 10, rowGap = 9.5f).apply { setPadding(0, ui.u(6), 0, 0) }
            collapsible(sec, "shoplist", "ديون المحل", list.count { !Dm.settled(it) }, C.brown, body)
            lb.addView(sec)
        } else if (curFilter == "toMe") {
            val sec = ui.vbox().apply {
                background = ui.shape(C.greenBg, 22f)
                setPadding(ui.u(12), ui.u(12), ui.u(12), ui.u(12))
            }
            val body = ui.grid(list.map { debtCard(it) }, cols, gap = 10, rowGap = 9.5f).apply { setPadding(0, ui.u(6), 0, 0) }
            collapsible(sec, "tomelist", "فلوس ليّ", list.count { !Dm.settled(it) }, C.greenD, body)
            lb.addView(sec)
        } else lb.addView(ui.grid(list.map { debtCard(it) }, cols, gap = 10, rowGap = 9.5f))
    }

    // ---------------- sheets ----------------
    /** Exact web .ov / .sheet / .grab / .sh-h / .sh-x / .sh-f: white sheet, top 26u radius, #CDD3DC grabber, soft 36.4u close circle. */
    inner class Sheet {
        val dlg = Dialog(this@MainActivity, R.style.SheetDlg)
        val body = ui.vbox()
        var header: View? = null
        var footer: View? = null
        var fillHeight = false

        fun title(t: String) {
            val grab = View(this@MainActivity).apply { background = ui.shape(C.dash, 2.3f) }
            val hCol = ui.vbox().apply {
                addView(
                    grab,
                    LinearLayout.LayoutParams(ui.u(45.1), ui.u(4.5)).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        topMargin = ui.u(2.6)
                        bottomMargin = ui.u(9.5)
                    }
                )
                addView(ui.hbox().apply {
                    setPadding(0, ui.u(1.7), 0, ui.u(5.2))
                    addView(ui.tv(t, 15.6f, 700, C.ink), LinearLayout.LayoutParams(0, WRAP, 1f))
                    val xb = FrameLayout(this@MainActivity).apply {
                        background = ui.shape(C.soft, 99f)
                        contentDescription = "إغلاق"
                        addView(ui.icon("x", 15.6f, C.body2), FrameLayout.LayoutParams(ui.u(15.6), ui.u(15.6), Gravity.CENTER))
                    }
                    ui.click(xb, 0.9f) { dismiss() }
                    addView(xb, LinearLayout.LayoutParams(ui.u(36.4), ui.u(36.4)).apply { marginStart = ui.u(6.9) })
                }, ui.lp())
            }
            header = hCol
        }

        fun add(v: View, lp: LinearLayout.LayoutParams = ui.lp()) = body.addView(v, lp)

        fun row(vararg v: View, bottom: Number = 0, top: Number = 6): LinearLayout {
            val r = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
            v.forEachIndexed { i, x ->
                r.addView(x, LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (i > 0) marginStart = ui.u(8.7) })
            }
            body.addView(r, ui.lp(t = top, b = bottom))
            return r
        }

        fun dismiss() = dlg.dismiss()

        fun show() {
            val r = FrameLayout(this@MainActivity).apply {
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setBackgroundColor(C.scrim)
                setOnClickListener { dlg.dismiss() }
            }
            val screenH = resources.displayMetrics.heightPixels
            val sheetTop = ui.u(93.6)
            val maxH = if (fillHeight) screenH - sheetTop else (screenH * 0.88).toInt()
            val hv = header
            val fv = footer
            val hp = ui.u(21.7)
            val sc = CappedScroll(
                this@MainActivity,
                maxH - ui.u(if (hv != null) 70 else 12) - ui.u(if (fv != null) 97 else 0),
                fillParent = fillHeight
            ).apply {
                isVerticalScrollBarEnabled = false
                isClickable = true
            }
            body.setPadding(hp, ui.u(if (hv != null) 4 else 14), hp, ui.u(16))
            sc.addView(body, FrameLayout.LayoutParams(MATCH, WRAP))

            val holder = ui.vbox().apply {
                background = ui.shapeTop(C.white, 26f)
                ui.shadow(this, 16f, 0x381F2933)
                clipToOutline = true
                isClickable = true
            }
            if (hv != null) {
                hv.setPadding(hp, ui.u(8.7), hp, ui.u(4))
                holder.addView(hv, ui.lp())
            }
            holder.addView(sc, if (fillHeight) LinearLayout.LayoutParams(MATCH, 0, 1f) else ui.lp())
            if (fv != null) {
                holder.addView(View(this@MainActivity).apply { setBackgroundColor(C.line) }, LinearLayout.LayoutParams(MATCH, Math.max(1, ui.u(1))))
                fv.setPadding(hp, ui.u(14), hp, ui.u(19.9))
                fv.setBackgroundColor(C.white)
                holder.addView(fv, ui.lp())
            }
            val sheetW = min(ui.dp(430), resources.displayMetrics.widthPixels)
            val sheetLp = FrameLayout.LayoutParams(
                sheetW,
                if (fillHeight) screenH - sheetTop else WRAP,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
            r.addView(holder, sheetLp)
            dlg.setContentView(r)
            dlg.window?.apply {
                setLayout(MATCH, MATCH)
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                setBackgroundDrawableResource(android.R.color.transparent)
            }
            dlg.show()
            holder.translationY = ui.uf(64)
            holder.alpha = 0.85f
            holder.animate().translationY(0f).alpha(1f).setDuration(240).start()
        }
    }

    /**
     * سداد / زيادة in a sheet of its own, with the save button pinned in the footer so it is always reachable.
     * If the sheet is dismissed with an amount typed and nothing saved, it says so instead of dropping it silently.
     */
    private fun openMovementSheet(debtId: String, mode: String) {
        val d = find(debtId) ?: return
        var saved = false
        val s = Sheet()
        s.title(if (mode == "inc") "زيادة المبلغ" else "سداد / تنقيص")
        s.add(ui.note("${d.optString("person")} — المتبقي ${Dm.fmt(Dm.remaining(d))} ج.م"), ui.lp(t = 4, b = 12))
        val amt = ui.edit("0", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, numericStyle = true)
        val dv = DateVal(Dm.todayStr())
        val note = ui.edit("مثال: دفعة أولى")
        s.add(ui.field(if (mode == "inc") "قيمة الزيادة" else "مبلغ السداد", amt))
        s.add(dateField("التاريخ", dv, false))
        s.add(ui.field("ملاحظة (اختياري)", note))
        s.footer = ui.hbox().apply {
            addView(ui.btnPri("حفظ الحركة") {
                val v = parseNum(amt.text.toString())
                if (v == null || !(v > 0)) { toast("اكتب مبلغ صحيح"); return@btnPri }
                val mvDate = dv.v ?: Dm.todayStr()
                val mvNote = note.text.toString().trim()
                if (mode == "inc") {
                    arr(d, "increases").put(JSONObject().put("id", Dm.uid()).put("amount", v).put("date", mvDate).put("note", mvNote))
                    toast("تمت إضافة الزيادة")
                } else {
                    val left = Dm.remaining(d)
                    if (v > left + 0.004) { toast("المبلغ أكبر من المتبقي (${Dm.fmt(left)} ج.م)"); return@btnPri }
                    arr(d, "payments").put(JSONObject().put("id", Dm.uid()).put("amount", v).put("date", mvDate).put("note", mvNote))
                    toast(if (Dm.remaining(d) <= 0.004) "اتسدد الدين بالكامل" else "تم تسجيل السداد")
                }
                saved = true
                save(); render(); s.dismiss(); openDetail(debtId)
            }, LinearLayout.LayoutParams(0, ui.u(58.5), 1f))
            addView(ui.btnGh("إلغاء") {
                val typed = !saved && parseNum(amt.text.toString()) != null
                s.dismiss()
                if (typed) bigToast("الحركة ما اتسجلتش — المبلغ اللي كتبته مش محفوظ")
            }, LinearLayout.LayoutParams(WRAP, ui.u(58.5)).apply { marginStart = ui.u(8.7) })
        }
        s.show()
        amt.requestFocus()
    }

    private fun confirmBox(t: String, x: String, ok: String = "danger", cb: () -> Unit) {
        val s = Sheet()
        s.title(t)
        s.add(ui.note(x), ui.lp(t = 8, b = 12))
        s.footer = ui.hbox().apply {
            addView(ui.btnPri("تأكيد") { s.dismiss(); cb() }, LinearLayout.LayoutParams(0, ui.u(58.5), 1f))
            addView(ui.btnGh("رجوع") { s.dismiss() }, LinearLayout.LayoutParams(WRAP, ui.u(58.5)).apply { marginStart = ui.u(8.7) })
        }
        s.show()
    }

    private class DateVal(var v: String?)

    /** Exact web .inp.tap date field: bg --field, 1px --field-border, radius 16.5u, 49.4u tall, cal icon at end. */
    private fun dateField(label: String, dv: DateVal, optional: Boolean, onChange: (() -> Unit)? = null): View {
        val row = ui.hbox().apply {
            background = ui.shape(C.field, 16.5f, C.fieldBorder, 1f)
            setPadding(ui.u(14.7), 0, ui.u(14.7), 0)
            minimumHeight = ui.u(49.4)
        }
        val t = ui.tv("", 12.5f, 600, C.ink).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        fun upd() {
            val s = dv.v
            if (s.isNullOrEmpty()) {
                t.text = "اختار التاريخ"
                t.setTextColor(C.muted)
                t.typeface = ui.face(500)
            } else {
                t.text = Dm.fmtDate(s)
                t.setTextColor(C.ink)
                t.typeface = ui.face(600)
            }
        }
        upd()
        row.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(ui.icon("cal", 14f, C.navy2), LinearLayout.LayoutParams(ui.u(14), ui.u(14)).apply { marginStart = ui.u(6) })
        ui.click(row, 0.99f) {
            val cur = dv.v?.takeIf { it.isNotEmpty() }?.let { Dm.parseD(it) } ?: LocalDate.now()
            val dp = DatePickerDialog(this, { _, y, m, d ->
                dv.v = String.format("%04d-%02d-%02d", y, m + 1, d)
                upd()
                onChange?.invoke()
            }, cur.year, cur.monthValue - 1, cur.dayOfMonth)
            if (optional) dp.setButton(DialogInterface.BUTTON_NEUTRAL, "مسح") { _, _ ->
                dv.v = null
                upd()
                onChange?.invoke()
            }
            dp.show()
        }
        return ui.field(label, row)
    }

    /** Exact web .inp.tap select field with downward chevron. */
    private fun selectField(label: String, options: List<String>, get: () -> Int, set: (Int) -> Unit, hint: (() -> String)? = null): View {
        val wrap = ui.vbox()
        wrap.addView(ui.label(label))
        val row = ui.hbox().apply {
            background = ui.shape(C.field, 16.5f, C.fieldBorder, 1f)
            setPadding(ui.u(14.7), 0, ui.u(14.7), 0)
            minimumHeight = ui.u(49.4)
        }
        val t = ui.tv(options[get()], 12.5f, 600, C.ink)
        val hintTv = if (hint != null) ui.tv(hint(), 10.4f, 500, C.muted) else null
        row.addView(t, LinearLayout.LayoutParams(0, WRAP, 1f))
        row.addView(ui.icon("chevdn", 15.6f, C.navy2), LinearLayout.LayoutParams(ui.u(15.6), ui.u(15.6)).apply { marginStart = ui.u(6) })
        ui.click(row, 0.99f) {
            AlertDialog.Builder(this).setTitle(label).setSingleChoiceItems(options.toTypedArray(), get()) { dlg, which ->
                set(which)
                t.text = options[which]
                if (hintTv != null && hint != null) hintTv.text = hint()
                dlg.dismiss()
            }.show()
        }
        wrap.addView(row, ui.lp(h = ui.u(49.4)))
        if (hintTv != null) wrap.addView(hintTv, ui.lp(t = 5))
        return wrap
    }

    private fun numStr(n: Double) = if (n == Math.floor(n) && !n.isInfinite()) n.toLong().toString() else n.toString()
    private fun parseNum(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

    // ---------------- detail (exact web #ovDetail bottom sheet) ----------------
    private class Mv(val inc: Boolean, val o: JSONObject)

    private fun openDetail(id: String, autoPay: Boolean = false) {
        val d = find(id) ?: return
        curDetail = id
        detailSheet?.dlg?.dismiss()
        val s = Sheet()
        detailSheet = s
        s.fillHeight = true
        s.title(d.optString("person"))

        val rem = Dm.remaining(d)
        val tot = Dm.total(d)
        val paid = tot - rem
        val addT = Math.max(0.0, tot - d.optDouble("amount", 0.0))
        val toMe = d.optString("direction") == "toMe"
        val settled = Dm.settled(d)
        val shop = Dm.isShop(d)

        fun detLine(l: String, v: String, vColor: Int = C.ink, vWeight: Int = 700, padTop: Float = 4f): LinearLayout = ui.hbox().apply {
            gravity = Gravity.TOP
            setPadding(0, ui.u(padTop), 0, ui.u(4))
            addView(ui.tv(l, 11.6f, 500, C.body2).apply { maxLines = 1 }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = ui.u(10) })
            addView(ui.tv(v, 11.6f, vWeight, vColor).apply { gravity = Gravity.END; setLineSpacing(0f, 1.45f) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }

        // Top summary line
        s.add(
            detLine(
                if (toMe) "فلوس ليك عنده" else "فلوس عليك ليه",
                if (settled) "اتسدد بالكامل" else "${Dm.fmt(rem)} ج.م متبقي",
                if (settled) C.greenD else C.ink,
                700,
                0f
            )
        )

        // Bordered .break breakdown box
        val brk = ui.vbox().apply {
            background = ui.shape(C.soft, 16.5f, C.line, 1f)
            setPadding(ui.u(13), ui.u(8), ui.u(13), ui.u(8))
        }
        brk.addView(detLine("المبلغ الأصلي", "${Dm.fmt(d.optDouble("amount", 0.0))} ج.م"))
        brk.addView(detLine("زيادات", (if (addT > 0) "+ " else "") + "${Dm.fmt(addT)} ج.م", if (addT > 0) C.coralD else C.ink))
        brk.addView(detLine("الإجمالي", "${Dm.fmt(tot)} ج.م"))
        brk.addView(detLine("المسدد لحد دلوقتي", "${Dm.fmt(paid)} ج.م", C.greenD))
        brk.addView(detLine("المتبقي", "${Dm.fmt(rem)} ج.م", C.coralD))
        s.add(brk, ui.lp(t = 10))

        // Meta lines
        val reg = if (d.optString("createdAt").isNotEmpty()) Dm.fmtDate(d.optString("createdAt")) else "—"
        val dueTxt = if (Dm.due(d).isNotEmpty()) Dm.fmtDate(Dm.due(d)) else "من غير موعد سداد"
        val prioTxt = listOf("عادية", "مهمة", "عالية").getOrElse(Dm.prio(d)) { "عادية" }
        val remLine = if (d.optBoolean("remind", false)) "مفعّل — ${Dm.remSummary(d)}" else "مقفول"

        val metaDates = ui.hbox().apply { gravity = Gravity.TOP; setPadding(0, ui.u(4), 0, ui.u(4)) }
        metaDates.addView(ui.tv("سُجّل $reg", 11.6f, 500, C.body2).apply { setLineSpacing(0f, 1.4f) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = ui.u(8) })
        metaDates.addView(ui.tv("السداد $dueTxt", 11.6f, 500, C.body2).apply { gravity = Gravity.END; setLineSpacing(0f, 1.4f) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        s.add(metaDates, ui.lp(t = 10))
        s.add(detLine("الأولوية", prioTxt))
        s.add(detLine("التذكير", remLine, C.body2, 500))

        // Chips
        val chips = Flow(this, ui.u(5.5))
        chips.addView(
            chipV(
                Dm.catLabel(Dm.catId(d)),
                if (shop) C.brownBg else C.soft,
                if (shop) C.brown else C.body2,
                "cat_" + Dm.catId(d)
            )
        )
        if (d.optString("phone").isNotEmpty()) {
            chips.addView(chipV(d.optString("phone"), C.soft, C.body2))
        }
        s.add(chips, ui.lp(t = 10))

        val notes = d.optString("notes")
        if (notes.isNotEmpty()) {
            s.add(ui.label("ملاحظة"))
            s.add(ui.note(notes, center = false))
        }

        // The payment / increase form is its own sheet with a pinned footer: the save action can never
        // hide behind the sticky «إغلاق» row again. (Audit finding, 21 Dec.)
        var payMode = "pay"
        val payBox = ui.vbox().apply { visibility = View.GONE }
        val payLbl = ui.label("مبلغ السداد")
        val payAmt = ui.edit("0", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, numericStyle = true)
        val payDv = DateVal(Dm.todayStr())
        val payNote = ui.edit("مثال: دفعة أولى")
        payBox.addView(payLbl)
        payBox.addView(payAmt, ui.lp())
        payBox.addView(dateField("التاريخ", payDv, false))
        payBox.addView(ui.field("ملاحظة (اختياري)", payNote))
        val payActs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        payActs.addView(ui.btnRow("حفظ الحركة", solid = true, compact = true) {
            val v = parseNum(payAmt.text.toString())
            if (v == null || !(v > 0)) { toast("اكتب مبلغ صحيح"); return@btnRow }
            val mvDate = payDv.v ?: Dm.todayStr()
            val mvNote = payNote.text.toString().trim()
            if (payMode == "inc") {
                arr(d, "increases").put(JSONObject().put("id", Dm.uid()).put("amount", v).put("date", mvDate).put("note", mvNote))
                toast("تمت إضافة الزيادة")
            } else {
                val left = Dm.remaining(d)
                if (v > left + 0.004) { toast("المبلغ أكبر من المتبقي (${Dm.fmt(left)} ج.م)"); return@btnRow }
                arr(d, "payments").put(JSONObject().put("id", Dm.uid()).put("amount", v).put("date", mvDate).put("note", mvNote))
                toast(if (Dm.remaining(d) <= 0.004) "اتسدد الدين بالكامل" else "تم تسجيل السداد")
            }
            save(); render(); openDetail(id)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        payActs.addView(ui.btnRow("إلغاء", solid = false, compact = true) {
            payBox.visibility = View.GONE
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.u(8.7) })
        payBox.addView(payActs, ui.lp(t = 12))

        fun openInlineBox(mode: String) {
            openMovementSheet(id, mode)
        }

        // Action row 1: زيادة المبلغ | سداد / تنقيص
        val acts1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        acts1.addView(ui.btnRow("زيادة المبلغ", solid = false, compact = true) { openInlineBox("inc") }, LinearLayout.LayoutParams(0, WRAP, 1f))
        acts1.addView(ui.btnRow("سداد / تنقيص", solid = true, compact = true) { openInlineBox("pay") }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.u(8.7) })
        s.add(acts1, ui.lp(t = 12))

        // Action row 2: اتسدد بالكامل | تواصل مع ...
        val acts2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        acts2.addView(ui.btnRow("اتسدد بالكامل", solid = false, compact = true) { settleFull(d) }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (d.optString("phone").isNotEmpty()) {
            acts2.addView(
                ui.btnRow("تواصل مع ${d.optString("person")}", solid = false, fgOverride = C.greenD, compact = true) { openContact() },
                LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.u(8.7) }
            )
        }
        s.add(acts2, ui.lp(t = 10))
        s.add(payBox, ui.lp(t = 4))
        if (autoPay) root.post { openMovementSheet(id, "pay") }

        // Movements list
        val moves = (Dm.payments(d).map { Mv(false, it) } + Dm.increases(d).map { Mv(true, it) })
            .sortedWith(Comparator { a, b ->
                val x = a.o.optString("date"); val y = b.o.optString("date")
                if (y < x) -1 else if (y > x) 1 else 0
            })
        s.add(ui.tv("سجل الحركات (${moves.size})", 11.4f, 600, C.label), ui.lp(t = 16, b = 8))
        if (moves.isEmpty()) {
            s.add(ui.tv("مفيش حركات متسجلة لسه.", 11.6f, 500, C.muted).apply {
                gravity = Gravity.CENTER; setPadding(0, ui.u(8), 0, ui.u(8))
            })
        } else {
            for (m in moves) {
                val p = m.o
                val row = ui.hbox().apply {
                    background = ui.shape(C.white, 16.5f, C.line, 1f)
                    setPadding(ui.u(12), ui.u(9.5), ui.u(12), ui.u(9.5))
                }
                val pic = FrameLayout(this).apply {
                    background = ui.shape(if (m.inc) C.coralBg else C.greenBg, 10f)
                    addView(
                        ui.icon(if (m.inc) "plus" else "minus", 14f, if (m.inc) C.coralD else C.greenD),
                        FrameLayout.LayoutParams(ui.u(14), ui.u(14), Gravity.CENTER)
                    )
                }
                row.addView(pic, LinearLayout.LayoutParams(ui.u(30), ui.u(30)).apply { marginEnd = ui.u(9.5) })
                val pi = ui.vbox()
                pi.addView(ui.tv((if (m.inc) "زيادة + " else "سداد − ") + Dm.fmt(p.optDouble("amount", 0.0)) + " ج.م", 12.4f, 700, C.ink))
                val nt = p.optString("note")
                pi.addView(ui.tv(Dm.fmtDate(p.optString("date")) + (if (nt.isNotEmpty()) " · $nt" else ""), 10.2f, 500, C.muted), ui.lp(t = 2))
                row.addView(pi, LinearLayout.LayoutParams(0, WRAP, 1f))
                val del = FrameLayout(this).apply {
                    contentDescription = "حذف"
                    addView(ui.icon("trash", 14f, C.muted), FrameLayout.LayoutParams(ui.u(14), ui.u(14), Gravity.CENTER))
                }
                ui.click(del, 0.9f) { if (m.inc) delInc(d, p.optString("id")) else delPayment(d, p.optString("id")) }
                row.addView(del, LinearLayout.LayoutParams(ui.u(28), ui.u(28)).apply { marginStart = ui.u(6) })
                s.add(row, ui.lp(b = 7))
            }
        }

        // Single-row .det-acts matching web: تعديل | للتقويم (if due date exists) | حذف
        val acts3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        acts3.addView(ui.btnRow("تعديل", solid = false, icon = "edit", compact = true) {
            s.dismiss()
            openAddForm(d)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (Dm.due(d).isNotEmpty() && !Dm.settled(d)) {
            acts3.addView(ui.btnRow("التقويم", solid = false, icon = "cal", compact = true) {
                exportIcs(d)
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.u(8.7) })
        }
        acts3.addView(ui.btnRow("حذف", solid = false, icon = "trash", fgOverride = C.coralD, compact = true) {
            delDebt(d)
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.u(8.7) })
        s.add(acts3, ui.lp(t = 16))

        s.footer = ui.hbox().apply {
            addView(ui.btnPri("إغلاق") { s.dismiss() }, LinearLayout.LayoutParams(MATCH, ui.u(58.5)))
        }
        s.show()
    }

    // ---------------- unified add / edit sheet (exact web #ovAdd) ----------------
    private fun openAddForm(d: JSONObject?) {
        val s = Sheet()
        s.fillHeight = true
        s.title(if (d != null) "تعديل الدين" else "إضافة دين جديد")

        var kind = "debt"
        val debtBox = ui.vbox()
        val commBox = ui.vbox().apply { visibility = View.GONE }

        // Top Kind Seg (دين | التزام) shown when adding new, matching #fKind
        if (d == null) {
            val kindHost = ui.vbox()
            var saveDebtBtn: TextView? = null
            var saveCommBtn: TextView? = null
            fun syncKind() {
                kindHost.removeAllViews()
                val sg = ui.seg()
                sg.addView(ui.segBtn("دين", kind == "debt") {
                    kind = "debt"; syncKind()
                }, LinearLayout.LayoutParams(0, ui.u(40.7), 1f))
                sg.addView(ui.segBtn("التزام", kind == "comm") {
                    kind = "comm"; syncKind()
                }, LinearLayout.LayoutParams(0, ui.u(40.7), 1f).apply { marginStart = ui.u(4.2) })
                kindHost.addView(sg)
                debtBox.visibility = if (kind == "debt") View.VISIBLE else View.GONE
                commBox.visibility = if (kind == "comm") View.VISIBLE else View.GONE
                saveDebtBtn?.visibility = if (kind == "debt") View.VISIBLE else View.GONE
                saveCommBtn?.visibility = if (kind == "comm") View.VISIBLE else View.GONE
            }
            s.add(ui.field("النوع", kindHost))
            s.add(debtBox)
            s.add(commBox)

            // Save handlers assigned below
            var saveDebtFn: () -> Unit = {}
            var saveCommFn: () -> Unit = {}

            saveDebtBtn = ui.btnPri("حفظ") { saveDebtFn() }
            saveCommBtn = ui.btnPri("حفظ الالتزام") { saveCommFn() }.apply { visibility = View.GONE }
            s.footer = ui.hbox().apply {
                addView(saveDebtBtn, LinearLayout.LayoutParams(0, ui.u(58.5), 1f))
                addView(saveCommBtn, LinearLayout.LayoutParams(0, ui.u(58.5), 1f))
                addView(ui.btnGh("إلغاء") { s.dismiss() }, LinearLayout.LayoutParams(WRAP, ui.u(58.5)).apply { marginStart = ui.u(8.7) })
            }
            syncKind()
            fillDebtFields(debtBox, d) { saveDebtFn = it }
            fillCommFields(commBox) { saveCommFn = it }
        } else {
            s.add(debtBox)
            var saveDebtFn: () -> Unit = {}
            fillDebtFields(debtBox, d) { saveDebtFn = it }
            s.footer = ui.hbox().apply {
                addView(ui.btnPri("حفظ") { saveDebtFn() }, LinearLayout.LayoutParams(0, ui.u(58.5), 1f))
                addView(ui.btnGh("إلغاء") { s.dismiss() }, LinearLayout.LayoutParams(WRAP, ui.u(58.5)).apply { marginStart = ui.u(8.7) })
            }
        }
        s.show()
        activeAddSheet = s
    }

    private var activeAddSheet: Sheet? = null

    private fun fillDebtFields(host: LinearLayout, d: JSONObject?, onBindSave: (() -> Unit) -> Unit) {
        var dir = d?.optString("direction") ?: "onMe"
        var prio = d?.let { Dm.prio(it) } ?: 0
        val cfg = Dm.remCfg(d ?: JSONObject())
        val before = cfg.before.toMutableSet()
        var dueTimes = cfg.dueTimes
        var overTimes = cfg.overTimes
        val created = DateVal(d?.optString("createdAt") ?: Dm.todayStr())
        val dueV = DateVal(d?.let { Dm.due(it) }?.takeIf { it.isNotEmpty() })

        // Direction seg (navy active)
        val segHost = ui.vbox()
        fun segDir() {
            segHost.removeAllViews()
            val sg = ui.seg()
            sg.addView(ui.segBtn("فلوس عليّ (أنا المدين)", dir == "onMe") { dir = "onMe"; segDir() }, LinearLayout.LayoutParams(0, ui.u(40.7), 1f))
            sg.addView(ui.segBtn("فلوس ليّ (أنا الدائن)", dir == "toMe") { dir = "toMe"; segDir() }, LinearLayout.LayoutParams(0, ui.u(40.7), 1f).apply { marginStart = ui.u(4.2) })
            segHost.addView(sg)
        }
        segDir()
        host.addView(ui.field("نوع الدين", segHost))

        val fPerson = ui.edit("مثال: أحمد محمود").apply { setText(d?.optString("person") ?: "") }
        host.addView(ui.field("اسم الشخص", fPerson))

        // Category picker button + 3-column tiles (.tiles / .tile / .tile.on)
        var cat = if (d != null) Dm.catId(d) else "person"
        var catOpen = false
        val catHost = ui.vbox()
        fun catUi() {
            catHost.removeAllViews()
            val btn = ui.hbox().apply {
                background = ui.shape(C.field, 16.5f, C.fieldBorder, 1f)
                setPadding(ui.u(14.7), 0, ui.u(14.7), 0)
                minimumHeight = ui.u(49.4)
                addView(ui.icon("cat_$cat", 15.6f, if (cat == "mobile") C.brown else C.navy2), LinearLayout.LayoutParams(ui.u(15.6), ui.u(15.6)).apply { marginEnd = ui.u(6) })
                addView(ui.tv(Dm.catLabel(cat) + " · اختيار رمز", 12.5f, 600, C.ink), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(ui.icon(if (catOpen) "chevup" else "chevdn", 15.6f, C.navy2), LinearLayout.LayoutParams(ui.u(15.6), ui.u(15.6)))
            }
            ui.click(btn, 0.99f) { catOpen = !catOpen; catUi() }
            catHost.addView(btn, ui.lp(h = ui.u(49.4)))

            if (catOpen) {
                val tilesBox = ui.vbox()
                for (r in Dm.CATS.chunked(3)) {
                    val lr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    for (i in 0 until 3) {
                        if (i < r.size) {
                            val (id, label) = r[i]
                            val on = id == cat
                            val cell = ui.vbox().apply {
                                gravity = Gravity.CENTER
                                minimumHeight = ui.u(70.2)
                                background = ui.shape(C.white, 17.3f, if (on) C.navy else C.fieldBorder, if (on) 1.6f else 1f)
                                addView(ui.icon("cat_$id", 17f, if (on) C.navy else C.navy2), LinearLayout.LayoutParams(ui.u(17), ui.u(17)))
                                addView(ui.tv(label, 10.9f, if (on) 700 else 500, if (on) C.navy else C.body2).apply { gravity = Gravity.CENTER }, ui.lp(t = 5.5))
                            }
                            ui.click(cell, 0.96f) { cat = id; catOpen = false; catUi() }
                            lr.addView(cell, LinearLayout.LayoutParams(0, ui.u(70.2), 1f).apply { if (i > 0) marginStart = ui.u(8.7) })
                        } else {
                            lr.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { if (i > 0) marginStart = ui.u(8.7) })
                        }
                    }
                    tilesBox.addView(lr, ui.lp(t = 8.7))
                }
                catHost.addView(tilesBox)
            }
        }
        catUi()
        host.addView(ui.field("نوع الشخص أو المكان (اختياري)", catHost))

        // Phone input (.inp with phone icon + user picker icon inside)
        val phoneRow = ui.hbox().apply {
            background = ui.shape(C.field, 16.5f, C.fieldBorder, 1f)
            setPadding(ui.u(14.7), 0, ui.u(10), 0)
            minimumHeight = ui.u(49.4)
        }
        phoneRow.addView(ui.icon("phone", 14f, C.navy2), LinearLayout.LayoutParams(ui.u(14), ui.u(14)).apply { marginEnd = ui.u(8.7) })
        val fPhone = EditText(this).apply {
            hint = "مثال: 01012345678"
            setHintTextColor(C.muted)
            inputType = InputType.TYPE_CLASS_PHONE
            setText(d?.optString("phone") ?: "")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, ui.usp(13.5f))
            typeface = ui.face(500)
            setTextColor(C.ink)
            background = null
            setPadding(0, 0, 0, 0)
            includeFontPadding = false
            setSingleLine(true)
            textDirection = View.TEXT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
        }
        phoneRow.addView(fPhone, LinearLayout.LayoutParams(0, MATCH, 1f))
        val pickBtn = FrameLayout(this).apply {
            contentDescription = "من جهات الاتصال"
            addView(ui.icon("user", 15f, C.navy2), FrameLayout.LayoutParams(ui.u(15), ui.u(15), Gravity.CENTER))
        }
        ui.click(pickBtn, 0.9f) {
            pickContact { number, name ->
                fPhone.setText(number)
                if (fPerson.text.toString().trim().isEmpty() && name.isNotEmpty()) fPerson.setText(name)
            }
        }
        phoneRow.addView(pickBtn, LinearLayout.LayoutParams(ui.u(36), ui.u(36)))
        host.addView(ui.field("رقم التليفون (اختياري)", phoneRow))

        val fAmount = ui.edit("0", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, numericStyle = true)
            .apply { setText(d?.let { numStr(it.optDouble("amount", 0.0)) } ?: "") }
        host.addView(ui.field("المبلغ (ج.م)", fAmount))

        // Collapsible "خيارات إضافية" (.coll)
        val more = ui.vbox()
        val hasExtra = d != null && (Dm.due(d).isNotEmpty() || d.optString("notes").isNotEmpty() || Dm.prio(d) > 0)
        more.visibility = if (hasExtra) View.VISIBLE else View.GONE
        val collChev = ui.icon("chevup", 15.6f, C.navy2).apply { rotation = if (more.visibility == View.VISIBLE) 0f else 180f }
        val collBtn = ui.hbox().apply {
            gravity = Gravity.CENTER
            background = ui.shape(C.field, 16.5f, C.fieldBorder, 1f)
            minimumHeight = ui.u(49.4)
            addView(ui.tv("خيارات إضافية", 13.2f, 600, C.ink))
            addView(collChev, LinearLayout.LayoutParams(ui.u(15.6), ui.u(15.6)).apply { marginStart = ui.u(6) })
        }
        ui.click(collBtn, 0.98f) {
            val open = more.visibility != View.VISIBLE
            more.visibility = if (open) View.VISIBLE else View.GONE
            collChev.animate().rotation(if (open) 0f else 180f).setDuration(180).start()
        }
        host.addView(collBtn, ui.lp(t = 15.6, h = ui.u(49.4)))

        val fr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fr.addView(dateField("تاريخ التسجيل", created, false), LinearLayout.LayoutParams(0, WRAP, 1f))
        fr.addView(dateField("موعد السداد (اختياري)", dueV, true), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.u(9.5) })
        more.addView(fr, ui.lp())

        val fNotes = ui.edit("اكتب ملاحظة...").apply { setText(d?.optString("notes") ?: "") }
        val noteWrap = ui.vbox().apply { visibility = if (!d?.optString("notes").isNullOrEmpty()) View.VISIBLE else View.GONE }
        noteWrap.addView(fNotes, ui.lp(t = 9.5))
        val addNoteBtn = ui.hbox().apply {
            gravity = Gravity.CENTER
            background = ui.shape(C.soft, 16.5f, C.fieldBorder, 1f)
            minimumHeight = ui.u(49.4)
            visibility = if (!d?.optString("notes").isNullOrEmpty()) View.GONE else View.VISIBLE
            addView(ui.tv("إضافة ملاحظة", 13.2f, 600, C.body2))
        }
        ui.click(addNoteBtn, 0.98f) {
            noteWrap.visibility = View.VISIBLE
            addNoteBtn.visibility = View.GONE
            fNotes.requestFocus()
        }
        more.addView(addNoteBtn, ui.lp(t = 9.5, h = ui.u(49.4)))
        more.addView(noteWrap, ui.lp())
        host.addView(more, ui.lp())

        // Priority seg (.seg — navy active, flag icon)
        val prioHost = ui.vbox()
        fun segPrio() {
            prioHost.removeAllViews()
            val sg = ui.seg()
            sg.addView(ui.segBtn("عالية", prio == 2, icon = "flag") { prio = 2; segPrio() }, LinearLayout.LayoutParams(0, ui.u(40.7), 1f))
            sg.addView(ui.segBtn("مهمة", prio == 1) { prio = 1; segPrio() }, LinearLayout.LayoutParams(0, ui.u(40.7), 1f).apply { marginStart = ui.u(4.2) })
            sg.addView(ui.segBtn("عادية", prio == 0) { prio = 0; segPrio() }, LinearLayout.LayoutParams(0, ui.u(40.7), 1f).apply { marginStart = ui.u(4.2) })
            prioHost.addView(sg)
        }
        segPrio()
        host.addView(ui.field("الأولوية", prioHost))
        host.addView(
            ui.tv("الدين عالي الأولوية لو اتأخر بيظهر فورًا في قسم «الديون المتأخرة جدًا».", 10.1f, 500, C.muted)
                .apply { setLineSpacing(0f, 1.55f) },
            ui.lp(t = 6.9, l = 2.6, r = 2.6)
        )

        // Remind toggle (.tgl + navy .sw) + .autorow + #remBlock
        var remindOn = d?.optBoolean("remind", false) ?: true
        var remOpen = false
        val remCfgBox = ui.vbox().apply { visibility = View.GONE }
        val autoTxt = ui.tv("", 13.2f, 500, C.body2)
        val tg = Toggle(this, ui, remindOn) { remindOn = it }
        val sw = ui.hbox().apply {
            background = ui.shape(C.field, 16.5f, C.fieldBorder, 1f)
            setPadding(ui.u(14.7), 0, ui.u(14.7), 0)
            minimumHeight = ui.u(49.4)
            addView(ui.tv("تفعيل التذكير بالموعد", 13.2f, 600, C.ink), LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(tg)
        }
        host.addView(sw, ui.lp(t = 14.7, h = ui.u(49.4)))

        fun syncAuto() {
            val same = before.toSortedSet().toList() == listOf(1, 2, 5, 10) && dueTimes == 3 && overTimes == 1
            autoTxt.text = if (same) "شغّال" else "مخصص"
        }
        syncAuto()
        val autoRow = ui.hbox().apply {
            background = ui.shape(C.white, 16.5f, C.fieldBorder, 1f)
            setPadding(ui.u(14.7), 0, ui.u(14.7), 0)
            minimumHeight = ui.u(49.4)
            addView(ui.tv("تذكير تلقائي: ", 13.2f, 600, C.ink))
            addView(autoTxt, LinearLayout.LayoutParams(0, WRAP, 1f))
            val editLink = ui.tv("تعديل", 12.5f, 600, C.navy).apply {
                paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
                setPadding(ui.u(6), ui.u(8), ui.u(6), ui.u(8))
            }
            ui.click(editLink, 0.94f) {
                remOpen = !remOpen
                remCfgBox.visibility = if (remOpen) View.VISIBLE else View.GONE
            }
            addView(editLink)
        }
        host.addView(autoRow, ui.lp(t = 9.5, h = ui.u(49.4)))

        val beforeHost = ui.vbox()
        fun beforeOpts() {
            beforeHost.removeAllViews()
            val row = ui.hbox()
            for ((idx, n) in listOf(2, 3, 5, 7, 10, 1).withIndex()) {
                val on = before.contains(n)
                val b = ui.tv(n.toString(), 12.5f, 600, if (on) C.white else C.body2).apply {
                    gravity = Gravity.CENTER
                    background = ui.shape(if (on) C.navy else C.white, 12.1f, if (on) C.navy else C.fieldBorder, 1f)
                }
                ui.click(b, 0.94f) {
                    if (before.contains(n)) before.remove(n) else before.add(n)
                    beforeOpts(); syncAuto()
                }
                row.addView(b, LinearLayout.LayoutParams(ui.u(38.1), ui.u(38.1)).apply { if (idx > 0) marginStart = ui.u(6.6) })
            }
            beforeHost.addView(row)
        }
        beforeOpts()
        remCfgBox.addView(ui.field("ذكّرني قبل الموعد بـ (أيام)", beforeHost))

        val dueHints = listOf("الساعات: 9 ص", "الساعات: 9 ص، 6 م", "الساعات: 9 ص، 2 م، 7 م", "الساعات: 8 ص، 12 م، 4 م، 8 م")
        remCfgBox.addView(
            selectField(
                "مرات التذكير يوم السداد",
                listOf("مرة واحدة (9 ص)", "مرتين (9 ص، 6 م)", "3 مرات (9 ص، 2 م، 7 م)", "4 مرات (8 ص، 12 ظ، 4 م، 8 م)"),
                { (dueTimes - 1).coerceIn(0, 3) },
                { dueTimes = it + 1; syncAuto() },
                { dueHints.getOrElse(dueTimes - 1) { "" } }
            )
        )
        val overHints = listOf("الساعات: 10 ص", "الساعات: 10 ص، 7 م", "الساعات: 9 ص، 2 م، 8 م")
        remCfgBox.addView(
            selectField(
                "بعد الموعد (لو اتأخر) ذكّرني كل يوم لحد السداد",
                listOf("مرة في اليوم", "مرتين في اليوم", "3 مرات في اليوم"),
                { (overTimes - 1).coerceIn(0, 2) },
                { overTimes = it + 1; syncAuto() },
                { overHints.getOrElse(overTimes - 1) { "" } }
            )
        )
        host.addView(remCfgBox, ui.lp(b = 8))

        onBindSave {
            val person = fPerson.text.toString().trim()
            val amount = parseNum(fAmount.text.toString())
            if (person.isEmpty()) { toast("اكتب اسم الشخص"); return@onBindSave }
            if (amount == null || !(amount > 0)) { toast("اكتب مبلغ صحيح"); return@onBindSave }
            val phone = fPhone.text.toString().trim()
            val rem = JSONObject()
                .put("before", JSONArray(before.sortedDescending()))
                .put("dueTimes", dueTimes)
                .put("overTimes", overTimes)
            val o = d ?: JSONObject().put("id", Dm.uid())
            if (phone.isEmpty()) o.remove("phone") else o.put("phone", phone)
            o.put("person", person)
                .put("amount", amount)
                .put("cat", cat)
                .put("direction", dir)
                .put("createdAt", created.v ?: Dm.todayStr())
                .put("dueDate", dueV.v?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                .put("notes", fNotes.text.toString().trim())
                .put("remind", remindOn)
                .put("rem", rem)
                .put("priority", prio)
            if (d == null) {
                o.put("payments", JSONArray())
                state.getJSONArray("debts").put(o)
                toast("اتسجل الدين")
            } else {
                toast("تم التعديل")
            }
            save()
            activeAddSheet?.dismiss()
            render()
        }
    }

    /** Commitment fields embedded inside unified #ovAdd sheet, matching web #commFields atom-for-atom. */
    private fun fillCommFields(host: LinearLayout, onBindSave: (() -> Unit) -> Unit) {
        val fTitle = ui.edit("مثال: مدرس الرياضيات")
        host.addView(ui.field("اسم الالتزام", fTitle))

        var shape = "monthly"
        val shapeHost = ui.vbox()
        val amountLbl = ui.label("المبلغ الشهري (ج.م)")
        val fAmount = ui.edit("0", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, numericStyle = true)
        val monthlyBox = ui.vbox()
        val fDay = ui.edit("5", InputType.TYPE_CLASS_NUMBER, numericStyle = true).apply { setText("5") }
        monthlyBox.addView(ui.field("يوم الاستحقاق في الشهر", fDay))
        monthlyBox.addView(ui.tv("بيتكرر كل شهر لحد ما توقفه.", 10.4f, 500, C.muted), ui.lp(t = 5))

        val splitBox = ui.vbox().apply { visibility = View.GONE }
        val fMonths = ui.edit("12", InputType.TYPE_CLASS_NUMBER, numericStyle = true).apply { setText("12") }
        splitBox.addView(ui.field("عدد الشهور", fMonths))
        splitBox.addView(ui.tv("المبلغ بيتقسم على الشهور، وكل شهر بتدفع جزء.", 10.4f, 500, C.muted), ui.lp(t = 5))

        fun syncShape() {
            amountLbl.text = if (shape == "monthly") "المبلغ الشهري (ج.م)" else "المبلغ الكلي (ج.م)"
            monthlyBox.visibility = if (shape == "monthly") View.VISIBLE else View.GONE
            splitBox.visibility = if (shape == "split") View.VISIBLE else View.GONE
            shapeHost.removeAllViews()
            val sg = ui.seg()
            sg.addView(ui.segBtn("شهري متكرر", shape == "monthly") { shape = "monthly"; syncShape() }, LinearLayout.LayoutParams(0, ui.u(40.7), 1f))
            sg.addView(ui.segBtn("مبلغ مقسوم على شهور", shape == "split") { shape = "split"; syncShape() }, LinearLayout.LayoutParams(0, ui.u(40.7), 1f).apply { marginStart = ui.u(4.2) })
            shapeHost.addView(sg)
        }
        syncShape()
        host.addView(ui.field("شكل الالتزام", shapeHost))
        host.addView(amountLbl)
        host.addView(fAmount, ui.lp())
        host.addView(monthlyBox, ui.lp())
        host.addView(splitBox, ui.lp())

        onBindSave {
            val title = fTitle.text.toString().trim()
            val amount = parseNum(fAmount.text.toString())
            if (title.isEmpty()) { toast("اكتب اسم الالتزام"); return@onBindSave }
            if (amount == null || !(amount > 0)) { toast("اكتب مبلغ صحيح"); return@onBindSave }
            val day = Math.max(1, Math.min(28, fDay.text.toString().trim().toIntOrNull() ?: 5))
            val c = JSONObject().put("id", Dm.uid()).put("title", title).put("amount", amount)
                .put("kind", shape).put("catLabel", "التزام").put("icon", "clock")
                .put("active", true).put("payments", JSONArray()).put("createdAt", Dm.todayStr()).put("dueDay", day)
            if (shape == "split") c.put("months", Math.max(2, Math.min(60, fMonths.text.toString().trim().toIntOrNull() ?: 12)))
            c.put("nextDue", Com.nextDueFor(day))
            Com.arr(state).put(c)
            save()
            activeAddSheet?.dismiss()
            render()
            toast("تم حفظ الالتزام")
        }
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

    // ---- payments / deletes ----
    private fun arr(d: JSONObject, k: String): JSONArray {
        var a = d.optJSONArray(k)
        if (a == null) { a = JSONArray(); d.put(k, a) }
        return a
    }

    private fun removeById(d: JSONObject, k: String, id: String) {
        val a = d.optJSONArray(k) ?: return
        val n = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i)
            if (o != null && o.optString("id") != id) n.put(o)
        }
        d.put(k, n)
    }

    private fun delInc(d: JSONObject, id: String) {
        val it = Dm.increases(d).firstOrNull { x -> x.optString("id") == id } ?: return
        if (Dm.total(d) - it.optDouble("amount", 0.0) < Dm.paid(d) - 0.004) {
            toast("مينفعش، المسدد أكبر من الإجمالي بعد الحذف"); return
        }
        confirmBox("حذف الزيادة؟", "الزيادة هتتشال من السجل والمتبقي هيقل بنفس القيمة.") {
            removeById(d, "increases", id); save(); render(); toast("اتحذفت الزيادة")
            openDetail(d.optString("id"))
        }
    }

    private fun delPayment(d: JSONObject, id: String) {
        confirmBox("حذف عملية السداد؟", "العملية هتتشال من السجل والمبلغ هيرجع للمتبقي.") {
            removeById(d, "payments", id); save(); render(); toast("اتحذفت العملية")
            openDetail(d.optString("id"))
        }
    }

    private fun settleFull(d: JSONObject) {
        val rem = Dm.remaining(d)
        if (rem <= 0.004) { toast("الدين متسدد بالكامل"); return }
        confirmBox("سداد كامل؟", "هيتسجل سداد بقيمة ${Dm.fmt(rem)} ج.م وهيتقفل الدين.", "navy") {
            arr(d, "payments").put(JSONObject().put("id", Dm.uid()).put("amount", rem).put("date", Dm.todayStr()).put("note", "سداد كامل"))
            save(); render(); toast("اتسدد الدين بالكامل")
            openDetail(d.optString("id"))
        }
    }

    private fun delDebt(d: JSONObject) {
        confirmBox("حذف الدين؟", "هيتمسح دين ${d.optString("person")} بكل سجل سداده. مفيش رجوع.") {
            val id = d.optString("id")
            val a = state.getJSONArray("debts")
            val n = JSONArray()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i)
                if (o != null && o.optString("id") != id) n.put(o)
            }
            state.put("debts", n)
            curDetail = null
            detailSheet?.dismiss()
            save()
            render()
            toast("اتحذف الدين")
        }
    }

    // ---- contact (call / whatsapp) ----
    private fun waText(dg: String, d: JSONObject): String {
        val url = Dm.waUrl(dg, d)
        val i = url.indexOf("text=")
        return if (i < 0) "" else Uri.decode(url.substring(i + 5))
    }

    private fun openContact() {
        val d = find(curDetail) ?: return
        val phone = d.optString("phone")
        if (phone.isEmpty()) return
        val dg = Dm.phoneDigits(phone)
        if (dg.length < 7 || dg.length > 15) { toast("رقم التليفون مش صالح"); return }
        val s = Sheet()
        s.title("تواصل")
        s.add(ui.note("${d.optString("person")} — $phone"), ui.lp(t = 8, b = 12))
        s.add(ui.btnRow("مكالمة تليفون", solid = true, icon = "phone") { s.dismiss(); openDial(dg) }, ui.lp(b = 9.5))
        s.add(ui.btnRow("محادثة واتساب", solid = false, icon = "wa", fgOverride = C.greenD) { s.dismiss(); openWhatsApp(dg, waText(dg, d)) }, ui.lp(b = 9.5))
        s.add(ui.btnRow("إرسال فاتورة عبر واتساب", solid = false, icon = "wa", fgOverride = C.greenD) {
            s.dismiss(); shareInvoice(d)
        }, ui.lp(b = 4))
        s.add(ui.note("واتساب مش بياخد رقم وصورة مع بعض، فهتختار المحادثة بنفسك بعد ما الصورة تتفتح — " +
            "ولو عايز المحادثة تكون متفتحة من الأول، استخدم «محادثة واتساب» وهات الصورة من المعرض."), ui.lp(b = 12))
        s.add(ui.btnRow("إلغاء", solid = false) { s.dismiss() })
        s.show()
    }

    /**
     * One card per direction that exists with this person, drawn in the app and shared as image/png.
     * WhatsApp can be given the app or the recipient, never both, so the share opens its chat picker.
     */
    private fun shareInvoice(d: JSONObject) {
        val person = d.optString("person")
        val all = Dm.list(state.optJSONArray("debts")).filter { it.optString("person") == person }
        val onMe = all.filter { it.optString("direction") == "onMe" }
        val toMe = all.filter { it.optString("direction") == "toMe" }
        if (onMe.isEmpty() && toMe.isEmpty()) { toast("مفيش ديون مع $person"); return }
        val uris = ArrayList<Uri>()
        try {
            if (onMe.isNotEmpty()) uris.add(Uri.parse("content://" + Invoice.AUTHORITY + "/" + Invoice.write(this, person, "onMe", onMe).name))
            if (toMe.isNotEmpty()) uris.add(Uri.parse("content://" + Invoice.AUTHORITY + "/" + Invoice.write(this, person, "toMe", toMe).name))
        } catch (e: Exception) { toast("تعذّر تجهيز الفاتورة"); return }
        val send = if (uris.size == 1)
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        send.type = "image/png"
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val waIntent = Intent(send).setPackage("com.whatsapp")
        val waThere = waIntent.resolveActivity(packageManager) != null
        if (waThere && openLink(waIntent)) return
        // no WhatsApp here: say so, then let the system chooser take it (it is a chooser, not a save dialog —
        // on a bare device the only handler can be the file manager, which is what the emulator saw)
        if (!waThere) toast("واتساب مش متسطّب — هيفتح اختيار التطبيقات")
        if (!openLink(Intent.createChooser(send, "إرسال الفاتورة"))) toast("مفيش تطبيق يتبعت عليه الصورة")
    }

    private fun openLink(i: Intent): Boolean {
        try { startActivity(i); return true } catch (e: Exception) {}
        try { val a2 = Intent(i); a2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(a2); return true } catch (e: Exception) {}
        return false
    }

    private fun copyLink(url: String, what: String) {
        try {
            val cb = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cb.setPrimaryClip(android.content.ClipData.newPlainText(what, url))
        } catch (e: Exception) {}
        toast("مفيش تطبيق يفتحه — نسخت الرابط: $url")
    }

    private fun openWhatsApp(dg: String, text: String) {
        val enc = Uri.encode(text)
        val tries = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$dg" + if (text.isNotEmpty()) "?text=$enc" else "")),
            Intent(Intent.ACTION_VIEW, Uri.parse("whatsapp://send?phone=$dg" + if (text.isNotEmpty()) "&text=$enc" else "")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=$dg" + if (text.isNotEmpty()) "&text=$enc" else ""))
        )
        for (i in tries) if (openLink(i)) return
        copyLink("https://wa.me/$dg", "واتساب")
    }

    private fun openDial(dg: String) {
        val tries = listOf(
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:+$dg")),
            Intent(Intent.ACTION_VIEW, Uri.parse("tel:+$dg")),
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:$dg"))
        )
        for (i in tries) if (openLink(i)) return
        copyLink("+$dg", "رقم التليفون")
    }

    private fun cardCall(d: JSONObject, kind: String) {
        val phone = d.optString("phone")
        if (phone.isEmpty()) { toast("مفيش رقم محفوظ للشخص ده"); return }
        val dg = Dm.phoneDigits(phone)
        if (dg.length < 7 || dg.length > 15) { toast("رقم التليفون مش صالح"); return }
        if (kind == "wa") openWhatsApp(dg, waText(dg, d)) else openDial(dg)
    }

    // ---- reminders / notifications (exact web #ovRem styling) ----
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

    private fun openBell() {
        val s = Sheet()
        remSheet = s
        s.fillHeight = true
        s.title("التذكيرات")
        s.add(ui.note(notifStateText()), ui.lp(t = 4, b = 10))
        val rs = Dm.reminders(state)
        if (rs.isEmpty()) {
            val wrap = ui.vbox().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, ui.u(28), 0, ui.u(20))
            }
            wrap.addView(ImageView(this).apply {
                setImageResource(R.drawable.ghost_tab)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(ui.u(149), ui.u(149)))
            val inner = ui.vbox().apply {
                setPadding(ui.u(17.3), ui.u(12.5), ui.u(17.3), ui.u(13.9))
                gravity = Gravity.CENTER_HORIZONTAL
                addView(ui.tv("الشبح", 10.7f, 500, C.muted).apply { gravity = Gravity.CENTER })
                addView(ui.tv("مفيش تذكيرات دلوقتي.", 14.2f, 600, C.ink).apply { gravity = Gravity.CENTER }, ui.lp(t = 3.5))
                addView(ui.tv("كل الديون في الأمان.", 13.2f, 500, C.body2).apply { gravity = Gravity.CENTER }, ui.lp(t = 2))
            }
            wrap.addView(ui.bubbleWithTip(inner, centered = true), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ui.u(-20) })
            s.add(wrap)
        } else {
            for (r in rs) {
                val d = r.d
                val item = ui.hbox().apply {
                    background = ui.shape(C.white, 16.5f, C.fieldBorder, 1f)
                    setPadding(ui.u(14.7), ui.u(12.1), ui.u(14.7), ui.u(12.1))
                }
                item.addView(
                    ui.icon("cat_" + Dm.catId(d), 17.3f, C.navy2),
                    LinearLayout.LayoutParams(ui.u(17.3), ui.u(17.3)).apply { marginEnd = ui.u(10) }
                )
                val tx = ui.vbox()
                tx.addView(ui.tv(d.optString("person"), 12.5f, 600, C.ink).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                val whenTxt = when (r.kind) {
                    "vlate" -> "متأخر جدًا ${Dm.lateWord(r.days)}"
                    "late" -> "متأخر ${Dm.lateWord(r.days)}"
                    "today" -> "السداد النهارده"
                    else -> "فاضل ${Dm.dayWord(r.days)}"
                }
                tx.addView(
                    ui.tv("${Dm.fmtDate(Dm.due(d))} · $whenTxt", 10.1f, 500, C.muted).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                    ui.lp(t = 2)
                )
                item.addView(tx, LinearLayout.LayoutParams(0, WRAP, 1f))
                item.addView(ui.tv("${Dm.fmt(Dm.remaining(d))} ج.م", 12.5f, 700, C.ink), ui.lp(w = WRAP, l = 10))
                ui.click(item, 0.98f) { s.dismiss(); openDetail(d.optString("id")) }
                s.add(item, ui.lp(b = 9.5))
            }
        }
        val foot = ui.vbox()
        if (notifPerm() != "granted") {
            foot.addView(
                ui.btnBig(if (notifPerm() == "denied") "فتح إعدادات الإشعارات" else "تفعيل إشعارات النظام", true) { askNotif() },
                ui.lp(b = 9.5)
            )
        }
        foot.addView(ui.btnBig("تم", false) { s.dismiss() }, ui.lp())
        s.footer = foot
        s.show()
    }

    // ---- settings / sync / backup (exact web #ovSet & #ovAcc styling) ----
    private fun syncStatusText(): Triple<String, Int, Int> {
        return if (!Sync.linked(this)) {
            Triple("المزامنة متوقفة — مفيش حساب مربوط.", C.muted, C.soft)
        } else {
            val em = Sync.email(this)
            val pend = Sync.pending(this)
            val ls = Sync.lastSync(this)
            val lsTxt = if (ls > 0L) {
                val mins = ((System.currentTimeMillis() - ls) / 60000L).coerceAtLeast(0L)
                when {
                    mins < 1 -> "آخر مزامنة: دلوقتي"
                    mins < 60 -> "آخر مزامنة: من $mins دقيقة"
                    else -> "آخر مزامنة: من ${mins / 60} ساعة"
                }
            } else "لسه ما اتزامنش"
            val pTxt = if (pend > 0) " · $pend تعديل في الانتظار" else ""
            Triple("متصل بحساب $em — $lsTxt$pTxt", C.navy2, C.tint)
        }
    }

    private fun runSync(onDone: (() -> Unit)? = null) {
        if (!Sync.linked(this)) {
            toast("اربط التطبيق بحساب الأول")
            openAccount()
            return
        }
        toast("جاري المزامنة...")
        Sync.sync(
            this,
            getState = { state },
            applyState = { newSt ->
                state = newSt
                save(notifySync = false)
                render()
            }
        ) { res ->
            if (res.ok) {
                val bits = ArrayList<String>()
                if (res.pulled > 0) bits.add("نزل ${res.pulled}")
                if (res.pushed > 0) bits.add("طلع ${res.pushed}")
                if (res.acked > 0) bits.add("${res.acked} كانوا موجودين")
                toast(if (bits.isEmpty()) "كل حاجة متزامنة ✓" else "المزامنة: " + bits.joinToString(" · "))
            } else {
                toast(res.msg)
            }
            onDone?.invoke()
        }
    }

    private fun openAccount() {
        val s = Sheet()
        s.title("ربط التطبيق بحساب")
        s.add(
            ui.note("اربط ديوني بحساب (إيميل وباسورد) عشان بياناتك تنتقل لأي جهاز تاني أو للويب وتفضل محفوظة لو مسحت التطبيق. التطبيق بيشتغل أوفلاين عادي، وبيزامن نفسه أول ما النت يرجع."),
            ui.lp(t = 4, b = 10)
        )
        val linkedNow = Sync.linked(this)
        if (!linkedNow) {
            val fEmail = ui.edit("name@example.com", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            val fPass = ui.edit("6 حروف على الأقل", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            var showPw = false
            val pwRow = ui.hbox().apply {
                background = ui.inputBg()
                minimumHeight = ui.u(49.4)
                setPadding(ui.u(14.7), 0, ui.u(8), 0)
            }
            fPass.background = null
            fPass.setPadding(0, 0, ui.u(8), 0)
            val eyeTxt = ui.tv("إظهار", 11.2f, 600, C.navy2).apply {
                setPadding(ui.u(8), ui.u(6), ui.u(8), ui.u(6))
            }
            ui.click(eyeTxt, 0.94f) {
                showPw = !showPw
                fPass.inputType = InputType.TYPE_CLASS_TEXT or (if (showPw) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD)
                fPass.typeface = ui.face(500)
                fPass.setSelection(fPass.text.length)
                eyeTxt.text = if (showPw) "إخفاء" else "إظهار"
            }
            pwRow.addView(fPass, LinearLayout.LayoutParams(0, ui.u(49.4), 1f))
            pwRow.addView(eyeTxt)

            s.add(ui.field("الإيميل", fEmail))
            s.add(ui.label("الباسوورد"))
            s.add(pwRow, ui.lp(b = 14))

            s.add(ui.btnBig("تسجيل دخول", true) {
                val em = fEmail.text.toString().trim()
                val pw = fPass.text.toString()
                if (em.isEmpty() || !em.contains("@")) { toast("اكتب إيميل صحيح"); return@btnBig }
                if (pw.length < 6) { toast("الباسورد لازم 6 حروف على الأقل"); return@btnBig }
                toast("جاري تسجيل الدخول...")
                Sync.signIn(this, em, pw) { res ->
                    if (res.ok) {
                        toast("تم الربط بنجاح ✓")
                        s.dismiss()
                        runSync()
                    } else toast(res.msg)
                }
            }, ui.lp(b = 9))

            s.add(ui.btnBig("إنشاء حساب جديد", false) {
                val em = fEmail.text.toString().trim()
                val pw = fPass.text.toString()
                if (em.isEmpty() || !em.contains("@")) { toast("اكتب إيميل صحيح"); return@btnBig }
                if (pw.length < 6) { toast("الباسورد لازم 6 حروف على الأقل"); return@btnBig }
                toast("جاري إنشاء الحساب...")
                Sync.signUp(this, em, pw) { res ->
                    if (res.ok) {
                        toast("تم إنشاء الحساب وربطه ✓")
                        s.dismiss()
                        runSync()
                    } else toast(res.msg)
                }
            }, ui.lp(b = 9))

            s.add(ui.btnBig("نسيت الباسوورد", false) {
                val em = fEmail.text.toString().trim()
                if (em.isEmpty() || !em.contains("@")) { toast("اكتب إيميلك الأول"); return@btnBig }
                Sync.recover(this, em) { res -> toast(res.msg) }
            }, ui.lp(b = 8))
        } else {
            val (txt, fg, bg) = syncStatusText()
            s.add(ui.note(txt, bg = bg, fg = fg, center = false), ui.lp(t = 6, b = 14))
            s.add(ui.btnBig("مزامنة الآن", true) {
                runSync { s.dismiss(); openAccount() }
            }, ui.lp(b = 9))
            s.add(ui.btnBig("تسجيل خروج", false) {
                confirmBox("تسجيل خروج؟", "بياناتك المحلية هتفضل زي ما هي على الجهاز، بس المزامنة هتتوقف لحد ما تربط الحساب تاني.") {
                    Sync.signOut(this)
                    s.dismiss()
                    toast("اتسجل خروج")
                }
            }, ui.lp(b = 10))
        }

        val confs = Sync.conflicts(this)
        if (confs.isNotEmpty()) {
            s.add(ui.secH("تعارضات المزامنة (${confs.size})"))
            confs.forEachIndexed { idx, c ->
                val card = ui.vbox().apply {
                    background = ui.shape(C.white, 12f, C.fieldBorder, 1f)
                    setPadding(ui.u(11), ui.u(9), ui.u(11), ui.u(9))
                }
                val who = if (c.optString("winner") == "remote") "اتاخدت نسخة السحابة" else "اتاخدت نسختك المحلية"
                card.addView(ui.tv(who, 11.6f, 700, C.ink))
                card.addView(ui.tv("المحلي: ${c.optString("local")}\nالسحابة: ${c.optString("remote")}", 10.4f, 500, C.body2).apply {
                    setLineSpacing(0f, 1.45f)
                }, ui.lp(t = 3))
                val actRow = ui.hbox()
                val restoreLocal = c.optJSONObject("lostLocal")
                if (restoreLocal != null) {
                    val rb = ui.tv("رجّع النسخة المحلية", 10.8f, 700, C.navy).apply {
                        background = ui.shape(C.tint, 15f)
                        setPadding(ui.u(12), ui.u(6), ui.u(12), ui.u(6))
                    }
                    ui.click(rb, 0.96f) {
                        val kind = c.optString("kind")
                        val id = c.optString("id")
                        when (kind) {
                            "settings" -> state.put("settings", restoreLocal)
                            "commitment" -> {
                                val arr = Com.arr(state)
                                var hit = false
                                for (i in 0 until arr.length()) {
                                    if (arr.optJSONObject(i)?.optString("id") == id) { arr.put(i, restoreLocal); hit = true; break }
                                }
                                if (!hit) arr.put(restoreLocal)
                            }
                            else -> {
                                val arr = state.optJSONArray("debts") ?: JSONArray().also { state.put("debts", it) }
                                var hit = false
                                for (i in 0 until arr.length()) {
                                    if (arr.optJSONObject(i)?.optString("id") == id) { arr.put(i, restoreLocal); hit = true; break }
                                }
                                if (!hit) arr.put(restoreLocal)
                            }
                        }
                        Sync.dropConflict(this, idx)
                        save(); render(); s.dismiss(); openAccount(); toast("رجعت النسخة المحلية")
                    }
                    actRow.addView(rb, ui.lp(w = WRAP, r = 8))
                }
                val db = ui.tv("تجاهل", 10.8f, 600, C.muted).apply {
                    background = ui.shape(C.soft, 15f)
                    setPadding(ui.u(12), ui.u(6), ui.u(12), ui.u(6))
                }
                ui.click(db, 0.96f) {
                    Sync.dropConflict(this, idx)
                    s.dismiss(); openAccount()
                }
                actRow.addView(db, ui.lp(w = WRAP))
                card.addView(actRow, ui.lp(t = 8))
                s.add(card, ui.lp(b = 8))
            }
        }
        s.show()
    }

    private fun openSetPassword(token: String) {
        val s = Sheet()
        s.title("تعيين باسورد جديد")
        s.add(ui.note("اكتب الباسورد الجديد لحسابك (6 حروف على الأقل)."), ui.lp(t = 4, b = 10))
        val f1 = ui.edit("الباسورد الجديد", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val f2 = ui.edit("تأكيد الباسورد", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        s.add(ui.field("الباسورد الجديد", f1))
        s.add(ui.field("تأكيد الباسورد", f2), ui.lp(b = 14))
        s.add(ui.btnBig("حفظ الباسورد", true) {
            val p1 = f1.text.toString()
            val p2 = f2.text.toString()
            if (p1.length < 6) { toast("الباسورد لازم 6 حروف على الأقل"); return@btnBig }
            if (p1 != p2) { toast("الباسوردين مش متطابقين"); return@btnBig }
            Sync.setPassword(this, token, p1) { res ->
                toast(res.msg)
                if (res.ok) s.dismiss()
            }
        }, ui.lp(b = 9))
        s.add(ui.btnBig("بعدين", false) { s.dismiss() })
        s.show()
    }

    private fun catSplitIds(): List<String> {
        val a = state.optJSONObject("settings")?.optJSONArray("catSplitIds") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until a.length()) {
            val id = a.optString(i)
            if (id.isNotEmpty() && find(id) != null) out.add(id)
        }
        return out
    }

    private fun catCardDismissed(): Boolean =
        state.optJSONObject("settings")?.optBoolean("catCardDismissed", false) ?: false

    /**
     * The one-time «محل / موبايلات» split. 8.7 merged the two buckets into one key, so every row from that
     * version is parked in «المحل» and its id is remembered. Nothing here is guessed: every row starts on
     * «المحل», only the ticks are written, and dismissing writes nothing at all.
     */
    private fun openCatSplit() {
        val rows = catSplitIds().mapNotNull { find(it) }.sortedBy { it.optString("person") }
        if (rows.isEmpty()) { toast("مفيش ديون محتاجة مراجعة"); return }
        val s = Sheet()
        s.title("ديون المحل — مين فيهم موبايلات؟")
        s.add(
            ui.note("دي الديون اللي كانت متسجلة «محل» قبل التحديث، وكانت كلها بتتحسب على المحل. " +
                "علّم على اللي منها ديون موبايلات، والباقي يفضل ديون المحل زي ما هو.", center = false),
            ui.lp(t = 2, b = 12)
        )
        val chosen = HashMap<String, String>()
        for (d in rows) {
            val id = d.optString("id")
            var sel = "shop"
            val note = d.optString("notes").trim()
            val col = ui.vbox().apply {
                addView(ui.tv(d.optString("person"), 13.4f, 700, C.ink).apply { maxLines = 1 })
                if (note.isNotEmpty()) addView(ui.tv(note, 10.4f, 500, C.muted).apply { maxLines = 1 }, ui.lp(t = 2))
            }
            val amt = ui.tv(Dm.fmt(Dm.remaining(d)) + " ج.م", 13.2f, 700, C.navy)
            val chipShop = ui.tv("المحل", 11.4f, 600, C.white).apply {
                gravity = Gravity.CENTER; setPadding(ui.u(10), ui.u(7), ui.u(10), ui.u(7))
            }
            val chipMob = ui.tv("موبايلات", 11.4f, 600, C.body2).apply {
                gravity = Gravity.CENTER; setPadding(ui.u(10), ui.u(7), ui.u(10), ui.u(7))
            }
            fun paint() {
                chipShop.background = ui.shape(if (sel == "shop") C.navy else C.soft, 99f)
                chipShop.setTextColor(if (sel == "shop") C.white else C.body2)
                chipMob.background = ui.shape(if (sel == "mobile") C.navy else C.soft, 99f)
                chipMob.setTextColor(if (sel == "mobile") C.white else C.body2)
            }
            ui.click(chipShop, 0.96f) { sel = "shop"; chosen.remove(id); paint() }
            ui.click(chipMob, 0.96f) { sel = "mobile"; chosen[id] = "mobile"; paint() }
            paint()
            val chips = ui.hbox().apply {
                addView(chipShop)
                addView(chipMob, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ui.u(5) })
            }
            val row = ui.hbox().apply {
                background = ui.shape(C.white, 16f, C.line, 1f)
                setPadding(ui.u(10), ui.u(9), ui.u(10), ui.u(9))
                addView(amt)
                addView(col, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = ui.u(10); marginEnd = ui.u(8) })
                addView(chips)
            }
            s.add(row, ui.lp(b = 8))
        }
        s.add(ui.btnRow("سيبها كلها محل", solid = false) { s.dismiss() }, ui.lp(t = 6, b = 8))
        s.add(ui.btnRow("تمام · " + rows.size + " ديون", solid = true) {
            for ((id, cat) in chosen) find(id)?.put("cat", cat)
            state.optJSONObject("settings")?.put("catSplitIds", JSONArray())
            save(); s.dismiss(); render()
            toast(if (chosen.isEmpty()) "كلهم فضلوا ديون محل" else "اتحول " + chosen.size + " دين لموبايلات")
        }, ui.lp(b = 4))
        s.add(ui.note("لو قفلت الشاشة، كلهم يفضلوا ديون محل وتقدر ترجع تعملها من الإعدادات.", center = false), ui.lp(t = 6, b = 2))
        s.show()
    }

    private fun openSettings() {
        val s = Sheet()
        s.title("الإعدادات والنسخ الاحتياطي")
        s.add(
            ui.note("بياناتك متخزنة محليًا على جهازك بس. خد نسخة احتياطية كل فترة، وتقدر ترجعها على أي جهاز وهي نفس ملف النسخة بتاع تطبيق الأندرويد ونسخة الويب."),
            ui.lp(t = 4, b = 12)
        )
        s.add(ui.btnRow(if (Sync.linked(this)) "إدارة الحساب والمزامنة" else "ربط التطبيق بحسابي", solid = false) {
            s.dismiss(); openAccount()
        }, ui.lp(b = 10))
        s.add(ui.btnRow("تزامن دلوقتي", solid = true) {
            runSync { s.dismiss(); openSettings() }
        }, ui.lp(b = 8))
        val (stTxt, stFg, stBg) = syncStatusText()
        s.add(ui.tv(stTxt, 10.4f, 600, stFg).apply {
            background = ui.shape(stBg, 11f)
            setPadding(ui.u(11), ui.u(8), ui.u(11), ui.u(8))
            setLineSpacing(0f, 1.45f)
        }, ui.lp(b = 10))

        if (catSplitIds().isNotEmpty()) {
            s.add(ui.btnRow("مراجعة ديون المحل", solid = false) { s.dismiss(); openCatSplit() }, ui.lp(b = 8))
        }
        s.add(ui.btnRow("تصدير نسخة احتياطية", solid = true) { s.dismiss(); exportData() }, ui.lp(b = 10))
        s.add(ui.btnRow("استيراد نسخة", solid = false) {
            s.dismiss()
            try {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), RC_IMPORT)
            } catch (e: Exception) { toast("تعذّر فتح مدير الملفات") }
        }, ui.lp(b = 6))
        if (File(filesDir, PRE_IMPORT).exists()) {
            s.add(ui.btnRow("رجّع بيانات ما قبل آخر استيراد", solid = false) { s.dismiss(); confirmRestore() }, ui.lp(b = 6))
        }

        val fv = ui.edit("7", InputType.TYPE_CLASS_NUMBER, numericStyle = true).apply { setText(vl.toString()) }
        s.add(ui.field("الدين يتحسب «متأخر جدًا» بعد (أيام تأخير)", fv))
        s.add(ui.btnRow("حفظ", solid = false) {
            val v = fv.text.toString().trim().toIntOrNull()
            if (v == null || v < 1) { toast("اكتب عدد أيام صحيح"); return@btnRow }
            state.getJSONObject("settings").put("vlateDays", v)
            save(); render(); toast("اتحفظ")
        }, ui.lp(t = 12, b = 10))
        val remDiag = Store.prefs(this).getString("remDiag", "") ?: ""
        if (remDiag.isNotEmpty()) {
            s.add(ui.note("آخر تشغيل للتذكيرات: $remDiag"), ui.lp(t = 4, b = 6))
        }
        s.add(ui.btnRow("افحص التذكيرات دلوقتي", solid = false) {
            Reminders.fireDue(this, "يدوي")
            val d = Store.prefs(this).getString("remDiag", "") ?: ""
            s.dismiss(); openSettings()
            bigToast("التذكيرات: $d")
        }, ui.lp(b = 8))
        val lastExport = Store.prefs(this).getString("lastExport", "") ?: ""
        if (lastExport.isNotEmpty()) {
            s.add(ui.note("آخر تصدير: $lastExport"), ui.lp(t = 2, b = 10))
        }
        s.add(ui.btnRow("إرسال إشعار تجريبي", solid = true) {
            if (notifPerm() != "granted") { toast("فعّل إذن الإشعارات الأول عشان التجربة"); askNotif(); return@btnRow }
            Reminders.postTest(this)
            toast("اتبعت إشعار تجريبي، بص على شريط الإشعارات")
        }, ui.lp(b = 10))
        s.add(ui.btnRow("تواصل مع المطور", solid = false) {
            s.dismiss()
            openLink(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/201065290347")))
        }, ui.lp(b = 10))
        s.add(ui.btnRow("صل على النبي ﷺ", solid = false) { toast("اللهم صلِّ وسلم على نبينا محمد ﷺ") }, ui.lp(b = 10))
        s.add(ui.btnRow("إغلاق", solid = false) { s.dismiss() }, ui.lp(b = 12))
        s.show()
    }

    private fun icsStamp(d: LocalDate, h: Int): String =
        String.format("%04d%02d%02dT%02d0000", d.year, d.monthValue, d.dayOfMonth, h.coerceIn(0, 23))

    private fun exportIcs(d: JSONObject) {
        val dueIso = Dm.due(d)
        if (dueIso.isNullOrEmpty()) { toast("مفيش موعد سداد محفوظ للدين ده"); return }
        val due = Dm.parseD(dueIso)
        val today = LocalDate.now()
        val cfg = Dm.remCfg(d)
        val before = cfg.before
        val dueTimes = cfg.dueTimes.coerceIn(1, 4)
        val overTimes = cfg.overTimes.coerceIn(0, 3)
        val title = (if (d.optString("direction") == "toMe") "تحصيل من " else "سداد لـ ") + d.optString("person")
        val body = "المتبقي ${Dm.fmt(Dm.remaining(d))} ج.م"
        val dueSlots = mapOf(1 to listOf(9), 2 to listOf(9, 18), 3 to listOf(9, 14, 19), 4 to listOf(8, 12, 16, 20))
        val overSlots = mapOf(0 to emptyList(), 1 to listOf(10), 2 to listOf(10, 19), 3 to listOf(9, 14, 20))
        val events = ArrayList<String>()
        fun addEv(dt: LocalDate, h: Int, label: String, rrule: String = "") {
            val endH = min(23, h + 1)
            val lines = mutableListOf(
                "BEGIN:VEVENT",
                "UID:${d.optString("id")}-${icsStamp(dt, h)}@doyouni",
                "DTSTAMP:${icsStamp(today, 0)}Z",
                "DTSTART:${icsStamp(dt, h)}",
                "DTEND:${icsStamp(dt, endH)}",
                "SUMMARY:$label — $title",
                "DESCRIPTION:$body"
            )
            if (rrule.isNotEmpty()) lines.add(rrule)
            lines.addAll(listOf("BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:$title", "TRIGGER:PT0S", "END:VALARM", "END:VEVENT"))
            events.add(lines.joinToString("\r\n"))
        }
        for (n in before) {
            if (n <= 0) continue
            val dt = due.minusDays(n.toLong())
            if (!dt.isBefore(today)) addEv(dt, 9, "باقي ${Dm.dayWord(n)}")
        }
        (dueSlots[dueTimes] ?: listOf(9)).forEach { h -> addEv(due, h, "موعد السداد النهارده") }
        val after = due.plusDays(1)
        (overSlots[overTimes] ?: emptyList()).forEach { h -> addEv(after, h, "متأخر — لسه ما اتسددش", "RRULE:FREQ=DAILY;COUNT=60") }

        val cal = buildString {
            append("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//Doyouni//AR\r\nCALSCALE:GREGORIAN\r\n")
            events.forEach { append(it).append("\r\n") }
            append("END:VCALENDAR")
        }
        pendingExportIcs = cal
        val safeName = d.optString("person", "debt").trim().replace(Regex("\\s+"), "_")
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/calendar")
            .putExtra(Intent.EXTRA_TITLE, "doyouni-$safeName.ics")
        try { startActivityForResult(i, RC_EXPORT_ICS) } catch (_: Exception) { toast("تعذّر حفظ ملف التقويم") }
    }

    /**
     * An import replaces the whole state, so it is shown first with what it carries and what happens to
     * his data. The current state is written to before-import.json just before the swap, and the settings
     * sheet offers it back. Importing twice cannot duplicate anything: the second import replaces again.
     */
    private class MergeResult(val merged: JSONObject, val added: Int, val kept: Int, val revived: List<String>, val blocked: Int)

    private fun confirmImport(st: JSONObject) {
        val (deliberate, undo) = Sync.tombstoneSets(this)
        val m = mergeState(state, st, deliberate, undo)
        val addedDeb = (m.merged.optJSONArray("debts")?.length() ?: 0) - (state.optJSONArray("debts")?.length() ?: 0)
        val addedCom = (m.merged.optJSONArray("commitments")?.length() ?: 0) - (state.optJSONArray("commitments")?.length() ?: 0)
        val s = Sheet()
        s.title("استيراد نسخة")
        s.add(ui.note("الملف فيه ${st.optJSONArray("debts")?.length() ?: 0} دين و ${st.optJSONArray("commitments")?.length() ?: 0} التزام.\n" +
            "الاستيراد بيضيف اللي مش موجود عندك ويسيب اللي موجود زي ما هو.\n" +
            "هيتضاف: $addedDeb دين و $addedCom التزام.\n" +
            "وفيه ${m.kept} دين موجودين عندك أصلاً — مش هيتلمسوا ومش هيتكرروا." +
            (if (m.blocked > 0) "\nوفيه ${m.blocked} دين مسحتهم بنفسك — مش هيرجعوا." else "") +
            "\nوهنحفظ نسخة من بياناتك الحالية قبل الإضافة، وتقدر ترجعها من الإعدادات."),
            ui.lp(t = 4, b = 12))
        s.add(ui.btnRow(if (addedDeb + addedCom == 0) "مفيش حاجة جديدة تضيفها" else "تأكيد الإضافة", solid = true) {
            s.dismiss()
            if (addedDeb + addedCom > 0) doImport(m) else toast("مفيش حاجة جديدة — كله موجود عندك بالفعل")
        }, ui.lp(b = 8))
        s.add(ui.btnRow("إلغاء", solid = false) { s.dismiss() })
        s.show()
    }

    /**
     * Union by id. A record already here is left exactly as it is. A record only in the file is added —
     * unless he deleted it himself (a deliberate tombstone). A record that a restore removed (an undo
     * tombstone) is added back and revived, so import → undo → import works instead of silently adding nothing.
     * Settings come with the file: importing a backup should restore the backup's settings too.
     */
    private fun mergeState(local: JSONObject, incoming: JSONObject, deliberate: Set<String>, undo: Set<String>): MergeResult {
        val out = JSONObject(local.toString())
        var added = 0; var kept = 0; var blocked = 0
        val revived = ArrayList<String>()
        for (key in listOf("debts", "commitments")) {
            val dst = out.optJSONArray(key) ?: JSONArray().also { out.put(key, it) }
            val have = HashSet<String>()
            for (i in 0 until dst.length()) dst.optJSONObject(i)?.optString("id")?.let { if (it.isNotEmpty()) have.add(it) }
            val src = incoming.optJSONArray(key) ?: continue
            for (i in 0 until src.length()) {
                val r = src.optJSONObject(i) ?: continue
                val id = r.optString("id")
                if (id.isNotEmpty() && have.contains(id)) { kept++; continue }
                if (id.isNotEmpty() && deliberate.contains(id)) { blocked++; continue }
                dst.put(JSONObject(r.toString())); added++
                if (id.isNotEmpty() && undo.contains(id)) revived.add(id)
            }
        }
        incoming.optJSONObject("settings")?.let { inc ->
            val st = out.optJSONObject("settings") ?: JSONObject().also { out.put("settings", it) }
            val it = inc.keys()
            while (it.hasNext()) { val k = it.next(); st.put(k, inc.opt(k)) }
        }
        return MergeResult(out, added, kept, revived, blocked)
    }

    private fun doImport(m: MergeResult) {
        // the safety net first, from the state as it is right now, before anything is merged or saved.
        // If it cannot be written the import does not happen: no import without an undo.
        val backupOk = try {
            File(filesDir, PRE_IMPORT).writeText(JSONObject(state.toString()).toString(), Charsets.UTF_8)
            true
        } catch (e: Exception) { false }
        if (!backupOk) { toast("مش قادر أحفظ نسخة احتياطية — الاستيراد اتوقف"); return }
        state = m.merged
        // records this import brings back must stop being tombstones, or the push would keep them deleted
        Sync.revive(this, m.revived)
        Sync.markImport()
        save()
        render()
        toast(if (m.added == 0) "مفيش حاجة جديدة — كله موجود عندك" else "اتضاف ${m.added} — و ${m.kept} كانوا موجودين قبل كده")
        // the sheet's dismissal animates; render again after it so the screen cannot stay on the old snapshot
        root.post { render() }
        if (Sync.linked(this)) pushAfterImport(0)
    }

    /** Push the imported state, waiting out a sync that is still finishing. Gives up quietly: the state is on disk. */
    private fun pushAfterImport(tries: Int) {
        Sync.sync(
            this,
            getState = { state },
            applyState = { newSt -> state = newSt; save(notifySync = false); render() }
        ) { res ->
            if (!res.ok && tries < 5 && (res.msg.contains("بالفعل") || res.msg.contains("سبق"))) {
                root.postDelayed({ pushAfterImport(tries + 1) }, 1200)
            } else if (res.ok) {
                toast(if (res.pushed > 0) "طلع ${res.pushed} للحساب" + (if (res.acked > 0) " · ${res.acked} كانوا موجودين" else "") else "كله كان موجود على الحساب")
            } else if (tries == 0) {
                toast("البيانات على الجهاز — هتتزامن أول ما النت يرجع")
            }
        }
    }

    /** Undo is destructive: the restored copy replaces what is on the device now. */
    private fun confirmRestore() {
        val s = Sheet()
        s.title("رجوع لبيانات ما قبل الاستيراد")
        s.add(ui.note("ده هيرجّع بياناتك زي ما كانت قبل آخر استيراد، واللي اتضاف بعده هيتشال من الجهاز.\n" +
            "متأكد؟"), ui.lp(t = 4, b = 12))
        s.add(ui.btnRow("أيوة، رجّعها", solid = true) { s.dismiss(); restorePreImport() }, ui.lp(b = 8))
        s.add(ui.btnRow("لأ، سيبها", solid = false) { s.dismiss() })
        s.show()
    }

    private fun restorePreImport() {
        val f = File(filesDir, PRE_IMPORT)
        val st = if (f.exists()) Dm.parseState(try { f.readText(Charsets.UTF_8) } catch (e: Exception) { "" }) else null
        if (st == null) { toast("مفيش نسخة سابقة"); return }
        // what this restore removes: tagged as undo tombstones, so a later import can bring them back
        val keep = HashSet<String>()
        for (key in listOf("debts", "commitments")) {
            val a = st.optJSONArray(key) ?: continue
            for (i in 0 until a.length()) a.optJSONObject(i)?.optString("id")?.let { if (it.isNotEmpty()) keep.add(it) }
        }
        val removed = ArrayList<String>()
        for (key in listOf("debts", "commitments")) {
            val a = state.optJSONArray(key) ?: continue
            for (i in 0 until a.length()) a.optJSONObject(i)?.optString("id")?.let { if (it.isNotEmpty() && !keep.contains(it)) removed.add(it) }
        }
        state = st; save(); render()
        Sync.tagUndo(this, removed)
        toast("رجعت بيانات ما قبل الاستيراد")
    }

    /**
     * Writes the backup straight into the phone's Downloads folder with a name that carries the time as well
     * as the date, so a second export the same day can never overwrite the first, and tells the user where it went.
     * (Audit finding, 21 Dec: the file used to land wherever the save dialog pointed, with nothing on screen.)
     */
    private fun exportData() {
        val json = state.toString(2)
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd-HHmm", java.util.Locale.US).format(java.util.Date())
        val name = "doyouni-backup-$stamp.json"
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw RuntimeException("insert")
                contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                values.clear()
                values.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            } else {
                // Android 8/9: the public Downloads folder needs a permission the app may not hold, so try it and
                // fall back to the app's own folder rather than failing with nothing on screen
                var shown = "Download/$name"
                try {
                    val dir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    java.io.File(dir, name).writeText(json, Charsets.UTF_8)
                } catch (e2: Exception) {
                    val dir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                    dir.mkdirs()
                    java.io.File(dir, name).writeText(json, Charsets.UTF_8)
                    shown = dir.absolutePath + "/" + name
                }
                Store.prefs(this).edit().putString("lastExport", "$shown · " +
                    java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.US).format(java.util.Date())).apply()
                bigToast("اتصدّرت في $shown")
                return
            }
            Store.prefs(this).edit().putString("lastExport", "Download/$name · " +
                java.text.SimpleDateFormat("d MMM HH:mm", java.util.Locale.US).format(java.util.Date())).apply()
            bigToast("اتصدّرت في Download/$name")
        } catch (e: Exception) {
            Store.prefs(this).edit().putString("lastExport", "فشل الحفظ · ${e.javaClass.simpleName}").apply()
            bigToast("تعذّر حفظ النسخة الاحتياطية")
        }
    }

    // ---------------- results ----------------
    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        if (rc == RC_NOTIF) {
            Reminders.fireDue(this)
            if (remSheet?.dlg?.isShowing == true) { remSheet?.dlg?.dismiss(); openBell() }
        }
        chatScreen?.onPermissionResult(rc, r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED)
        if (rc == RC_CONTACTS_PERM) {
            if (r.isNotEmpty() && r[0] == PackageManager.PERMISSION_GRANTED) launchPicker()
            else toast("محتاج إذن جهات الاتصال عشان تختار رقم. تقدر تكتب الرقم بإيدك")
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(rc: Int, res: Int, data: Intent?) {
        super.onActivityResult(rc, res, data)
        val uri = data?.data
        when (rc) {
            RC_PICK -> if (res == RESULT_OK && uri != null) {
                try {
                    contentResolver.query(
                        uri,
                        arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME),
                        null, null, null
                    )?.use { c ->
                        if (c.moveToFirst()) {
                            val num = (c.getString(0) ?: "").replace(Regex("[\\s\\-().]"), "")
                            onPicked?.invoke(num, c.getString(1) ?: "")
                        }
                    }
                } catch (e: Exception) { toast("تعذّر قراءة جهة الاتصال. اكتب الرقم بإيدك") }
            }
            RC_EXPORT -> {
                if (res == RESULT_OK && uri != null && pendingExportJson != null) {
                    try {
                        contentResolver.openOutputStream(uri, "wt")?.use { it.write(pendingExportJson!!.toByteArray(Charsets.UTF_8)) }
                        toast("اتصدّرت نسخة احتياطية")
                    } catch (e: Exception) { toast("تعذّر حفظ الملف") }
                }
                pendingExportJson = null
            }
            RC_EXPORT_ICS -> {
                if (res == RESULT_OK && uri != null && pendingExportIcs != null) {
                    try {
                        contentResolver.openOutputStream(uri, "wt")?.use { it.write(pendingExportIcs!!.toByteArray(Charsets.UTF_8)) }
                        toast("افتح الملف عشان يضاف للتقويم")
                    } catch (e: Exception) { toast("تعذّر حفظ ملف التقويم") }
                }
                pendingExportIcs = null
            }
            RC_IMPORT -> if (res == RESULT_OK && uri != null) {
                val txt = try { contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "" }
                          catch (e: Exception) { "" }
                val st = if (txt.isEmpty()) null else Dm.parseState(txt)
                if (st == null) toast("الملف مش صالح — لازم يكون ملف نسخة JSON من التطبيق")
                else confirmImport(st)
            }
        }
    }
}
