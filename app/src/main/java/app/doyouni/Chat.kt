package app.doyouni

import app.doyouni.R
import android.Manifest
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * الشبح — the native Kotlin chat: ghost video state machine, voice input, streaming replies
 * through our Worker proxy, bubbles with timings, the plan card and the error card.
 * No provider key ships in the APK: the app only knows the proxy URL.
 */

/** Every ghost clip is 640x640. The box is square and bottom-aligned, which is what object-fit:contain does on the web. */
class SquareBox(ctx: android.content.Context) : FrameLayout(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, h)
        val side = measuredWidth
        for (i in 0 until childCount) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY))
        }
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val side = measuredWidth
        val left = (r - l - side) / 2
        val top = (b - t) - side
        for (i in 0 until childCount) getChildAt(i).layout(left, top, left + side, top + side)
    }
}

class ChatScreen(private val a: MainActivity) {
    companion object {
        const val PROXY = "https://ghost-chat-proxy.tom-salawat.workers.dev"
        // one tag for the whole chat path, so a field report ("no card", "empty reply") can be read off logcat
        const val LOGTAG = "DOYOUNI_CHAT"
        const val RC_MIC = 21
        // clip timing constants, same as the web build
        const val G_BLINK = 1333.0; const val G_BLINK_END = 1417.0
        const val G_HAPPY_START = 2416; const val G_NEUTRAL_START = 1416
        // A stall watchdog, not a speed limit: the web only retries when a request FAILS, so a slow first
        // token never costs it a second round trip. At 2.5 s this killed and repeated healthy requests.
        const val FIRST_TOKEN_MS = 20000
        const val DELTA_MIN_MS = 70L   // coalesce stream deltas: one UI update per ~70 ms, not one per token
        const val TOTAL_MS = 90000
    }
    private val ui = a.ui
    private val main = Handler(Looper.getMainLooper())
    val view: FrameLayout
    private lateinit var stage: FrameLayout
    private lateinit var vidBox: SquareBox
    private lateinit var topFade: View
    private lateinit var bubbleBody: TextView
    private var vidBoxRef: View? = null
    private var bubRef: View? = null
    private lateinit var thread: LinearLayout
    private lateinit var threadScroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: FrameLayout
    private lateinit var sugsBar: View
    private lateinit var composerOuter: View
    private lateinit var composerBar: View
    private var imeOpen = false
    private var backBtn: View? = null
    private val vids = LinkedHashMap<String, TextureView>()
    private val mps = LinkedHashMap<String, MediaPlayer>()
    private val prepared = HashSet<String>()
    private val attachedSurf = HashMap<String, Surface>()
    private val typingAnims = ArrayList<AnimatorSet>()
    private var gState = "neutral"; private var gBusy = false; private var gPending: String? = null
    private var gFrom = "neutral"; private var gToken = 0
    private var chat: JSONArray = JSONArray()
    private var busy = false
    private var recognizer: SpeechRecognizer? = null
    // ---- dictation, mirroring the web build's dictation block (ghost-worker, openRecognition) ----
    // Tap once and it keeps listening: a phrase lands, the session restarts 300 ms later with the box as its
    // committed prefix, and the next phrase lands after it. Tap again to stop.
    private var dictating = false
    private var dictBase = ""              // committed prefix: the box content when the current session started
    private var sessFinal = ""             // this session's finals
    private var sessInterim = ""           // this session's interim, which replaces itself
    private var dictStartMs = 0L
    private var manualStop = false         // we ended it, so a late error from the service is noise
    private var restartTimer: Runnable? = null
    private var netFails = 0
    private var triedOffline = false
    private val DICTATE_MAX_MS = 180000L
    private val surfs = LinkedHashMap<String, Surface>()

    init {
        view = FrameLayout(a).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL; setBackgroundColor(C.bg) }
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false; clipToPadding = false
            setBackgroundColor(C.bg)
        }
        val stageView = buildStage()
        val maxStageW = Math.min(ui.widthDp, 430)
        val approxScreenH = a.resources.displayMetrics.heightPixels / ui.dens
        val availH = Math.max(120f, (approxScreenH - 352f) * 347f / 400f)
        val slotW = Math.min(maxStageW - 12f, availH)
        val stageH = (slotW * 400f / 347f).coerceIn(220f, 344f)
        col.addView(stageView, LinearLayout.LayoutParams(MATCH, ui.dp(stageH)))

        val midWrap = FrameLayout(a).apply { setBackgroundColor(C.bg) }
        thread = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.u(20), ui.u(8), ui.u(20), ui.u(8))
        }
        threadScroll = ScrollView(a).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setBackgroundColor(C.bg)
            addView(thread, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        midWrap.addView(threadScroll, FrameLayout.LayoutParams(MATCH, MATCH))
        topFade = View(a).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(C.bg, Color.argb(0, Color.red(C.bg), Color.green(C.bg), Color.blue(C.bg)))
            )
            isClickable = false
            isFocusable = false
        }
        midWrap.addView(topFade, FrameLayout.LayoutParams(MATCH, ui.u(18), Gravity.TOP))
        col.addView(midWrap, LinearLayout.LayoutParams(MATCH, 0, 1f))
        sugsBar = buildSuggestions()
        col.addView(sugsBar, LinearLayout.LayoutParams(MATCH, WRAP))
        composerOuter = buildComposer()
        col.addView(composerOuter, LinearLayout.LayoutParams(MATCH, WRAP))
        view.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        backBtn?.bringToFront()
        loadChat(); renderThread(); idleBubble()
    }

    // ---------------- ghost stage ----------------
    private fun buildStage(): View {
        stage = FrameLayout(a).apply { clipChildren = false; clipToPadding = false; setBackgroundColor(C.bg) }
        vidBox = SquareBox(a).apply {
            scaleX = 1.02f
            scaleY = 1.02f
            post {
                pivotX = width * 0.5f
                pivotY = height * 0.08f
            }
        }
        for ((key, asset) in listOf("neutral" to "ghost/ghost-neutral.mp4", "happy" to "ghost/ghost-happy.mp4",
                "bridge" to "ghost/flash-cross-bridge.mp4", "bridgeR" to "ghost/flash-cross-bridge-reverse.mp4")) {
            val tv = TextureView(a)
            vids[key] = tv
            tv.alpha = if (key == "neutral") 1f else 0f
            tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    try {
                        val mp = mps[key]
                        if (mp != null) try { mp.setSurface(null) } catch (_: Exception) {}
                        attachedSurf.remove(key)
                        try { surfs.remove(key)?.release() } catch (_: Exception) {}
                        val sf = Surface(st)
                        surfs[key] = sf
                        if (mp != null) {
                            mp.setSurface(sf)
                            attachedSurf[key] = sf
                        }
                    } catch (_: Exception) {}
                }
                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    try { mps[key]?.setSurface(null) } catch (_: Exception) {}
                    attachedSurf.remove(key)
                    try { surfs.remove(key)?.release() } catch (_: Exception) {}
                    return true
                }
                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
            vidBox.addView(tv, FrameLayout.LayoutParams(MATCH, MATCH))
            try {
                val afd = a.assets.openFd(asset)
                val mp = MediaPlayer()
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length); afd.close()
                mp.isLooping = key == "neutral" || key == "happy"
                mp.setVolume(0f, 0f)
                mp.setOnErrorListener { _, _, _ ->
                    prepared.remove(key)
                    attachedSurf.remove(key)
                    true
                }
                mp.setOnPreparedListener {
                    prepared.add(key)
                    ensureSurface(key)
                    if (key == "neutral" && gState == "neutral" && !imeOpen && surfs[key]?.isValid == true) {
                        safeStart(it)
                    }
                }
                mps[key] = mp
                mp.prepareAsync()
            } catch (_: Exception) {}
        }
        val maxStageW = Math.min(ui.widthDp, 430)
        val approxScreenH = a.resources.displayMetrics.heightPixels / ui.dens
        val availW = Math.max(120f, (approxScreenH - 352f) * 347f / 400f)
        val sideDp = Math.min(maxStageW - 12f, availW).coerceIn(220f, 340f)
        val vidSize = ui.dp(sideDp)
        stage.addView(vidBox, FrameLayout.LayoutParams(vidSize, vidSize, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = ui.u(42)
        })
        val bubBody = ui.vbox().apply {
            setPadding(ui.u(16), ui.u(11.2), ui.u(16), ui.u(13.1))
            addView(ui.tv("الشبح", 10.6f, 500, C.muted).apply {
                gravity = Gravity.START
                setLineSpacing(0f, 1.45f)
            })
            bubbleBody = ui.tv("قول لي أي حاجة — أو دوس على المايك.", 14.8f, 500, C.ink).apply {
                gravity = Gravity.START
                setLineSpacing(0f, 1.65f)
                // the bubble sits at the bottom of a fixed-height stage, so a long answer used to be cut
                // mid-word. It now stops at a clean ellipsis; the full text is in the thread card.
                maxLines = 6
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(bubbleBody, ui.lp(t = 2.4))
        }
        val bub = ui.bubbleWithTip(bubBody, centered = false, showTip = true)
        val back = FrameLayout(a).apply {
            background = ui.shape(C.white, 99f, C.line, 1f)
            ui.shadow(this, 6f, 0x201F2933)
            contentDescription = "رجوع"
            addView(ui.icon("back", 17.3f, C.navy2), FrameLayout.LayoutParams(ui.u(17.3), ui.u(17.3), Gravity.CENTER))
        }
        ui.click(back, 0.9f) { a.showHomeFromChat() }
        backBtn = back
        view.addView(back, FrameLayout.LayoutParams(ui.u(41.6), ui.u(41.6), Gravity.TOP or Gravity.RIGHT).apply {
            topMargin = ui.u(14); rightMargin = ui.u(19.9)
        })
        stage.setOnLongClickListener {
            dbg = true
            if (gState == "happy") { gBusy = false; gPending = null; gState = "neutral"; showNeutral() }
            else { gBusy = false; gPending = null; gState = "happy"; showHappy() }
            main.postDelayed({ toast(clipReport()) }, 600)
            true
        }
        vidBoxRef = vidBox
        bubRef = bub
        stage.addView(bub, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply {
            marginStart = ui.u(17); marginEnd = ui.u(17); bottomMargin = ui.u(4)
        })
        // measured, not guessed: the clip's box ends 6u above the bubble, and shrinks if it does not fit
        stage.post {
            val lp = vidBox.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                val room = stage.height - bub.height - ui.u(10)
                if (room > ui.u(120) && lp.height > room) { lp.height = room; lp.width = room }
                lp.bottomMargin = bub.height + ui.u(6)
                vidBox.layoutParams = lp
            }
        }
        return stage
    }

    /** Called by MainActivity when real IME insets open or close so the input rises tightly above the keyboard. */
    fun onKeyboardChanged(open: Boolean) {
        if (imeOpen == open) return
        imeOpen = open
        heroVisible(!open)
        val lp = composerBar.layoutParams as? FrameLayout.LayoutParams
        if (lp != null) {
            lp.bottomMargin = ui.u(if (open) 10 else 20)
            composerBar.layoutParams = lp
        }
        if (open) {
            main.postDelayed({ threadScroll.fullScroll(View.FOCUS_DOWN) }, 60)
            main.postDelayed({ threadScroll.fullScroll(View.FOCUS_DOWN) }, 220)
        }
    }

    /** While the keyboard is open, the ghost hero and quick suggestions fold away so the messages take the full height. */
    private fun heroVisible(show: Boolean) {
        stage.visibility = if (show) View.VISIBLE else View.GONE
        // A GONE TextureView loses its Surface, so a clip that "played" while the keyboard was open
        // never reached the screen. Replay the current state as soon as the hero is back.
        if (show) main.postDelayed({
            if (gState == "happy") playFrom("happy", G_HAPPY_START) else playFrom("neutral", G_NEUTRAL_START)
        }, 200)
        sugsBar.visibility = if (show) View.VISIBLE else View.GONE
        // with the hero folded the thread reaches the top, so it needs room and a taller fade mask under the back circle
        threadScroll.setPadding(0, if (show) 0 else ui.u(64), 0, 0)
        val flp = topFade.layoutParams as? FrameLayout.LayoutParams
        if (flp != null) {
            flp.height = ui.u(if (show) 18 else 52)
            topFade.layoutParams = flp
        }
        main.postDelayed({ threadScroll.fullScroll(View.FOCUS_DOWN) }, 60)
    }

    private fun idleBubble() { bubbleBody.text = "قول لي أي حاجة — أو دوس على المايك."; bubbleBody.setTextColor(C.ink) }
    private fun sayBubble(t: String, soft: Boolean = true) {
        bubbleBody.text = t
        bubbleBody.setTextColor(if (soft) C.body2 else C.ink)
        fitStage()
    }

    /** keep the ghost clip above the bubble, whatever height the bubble took this time */
    private fun fitStage() {
        val vb = vidBoxRef ?: return
        val bubV = bubRef ?: return
        stage.post {
            val lp = vb.layoutParams as? FrameLayout.LayoutParams ?: return@post
            val room = stage.height - bubV.height - ui.u(10)
            if (room > ui.u(120) && lp.height > room) { lp.height = room; lp.width = room }
            lp.bottomMargin = bubV.height + ui.u(6)
            vb.layoutParams = lp
        }
    }

    private fun ghostTo(state: String) {
        android.util.Log.d("ghost", "ghostTo($state) from=$gState busy=$gBusy ime=$imeOpen prepared=$prepared")
        if (state == gState) return
        if (gBusy) {
            // asking for the state we were in before the current transition started means the
            // transition is pointless: cancel it instead of queueing another bridge behind it
            if (state == gFrom) {
                gToken++
                gBusy = false; gPending = null; gState = state
                if (state == "happy") { vids["neutral"]?.alpha = 0f; vids["happy"]?.alpha = 1f; playFrom("happy", G_HAPPY_START) }
                else { vids["happy"]?.alpha = 0f; vids["neutral"]?.alpha = 1f; playFrom("neutral", G_NEUTRAL_START) }
                vids["bridge"]?.alpha = 0f; vids["bridgeR"]?.alpha = 0f
                return
            }
            gPending = state; return
        }
        gFrom = gState
        gBusy = true
        val n = vids["neutral"]; val h = vids["happy"]
        // Deterministic: the bridge gets its own duration plus a margin, and that timer — not a
        // completion callback and not the blink poll — is what shows the next state.
        if (state == "happy") {
            val br = mps["bridge"]
            if (br == null || !prepared.contains("bridge")) { gState = state; showHappy(); return }
            ensureSurface("bridge")
            vids["bridge"]?.alpha = 1f
            val my = ++gToken
            var fired = false
            val go = {
                if (!fired && my == gToken) {
                    fired = true
                    vids["bridge"]?.alpha = 0f
                    showHappy()
                }
            }
            val dur = try { br.duration } catch (_: Exception) { 0 }
            try { br.seekTo(0); br.start() } catch (_: Exception) { go() }
            main.postDelayed({ go() }, (if (dur > 0) dur.toLong() else 375L) + 60L)
            watchEnd(br) { go() }   // early trigger only; the timer above always fires
        } else {
            val br = mps["bridgeR"]
            if (br == null || !prepared.contains("bridgeR")) { gState = state; showNeutral(); return }
            ensureSurface("bridgeR")
            vids["bridgeR"]?.alpha = 1f
            val my = ++gToken
            var fired = false
            val go = {
                if (!fired && my == gToken) {
                    fired = true
                    vids["bridgeR"]?.alpha = 0f
                    showNeutral()
                }
            }
            val dur = try { br.duration } catch (_: Exception) { 0 }
            try { br.seekTo(0); br.start() } catch (_: Exception) { go() }
            main.postDelayed({ go() }, (if (dur > 0) dur.toLong() else 375L) + 60L)
            watchEnd(br) { go() }
        }
        gState = state
    }
    private fun done() {
        gBusy = false
        val p = gPending; gPending = null
        if (p != null) ghostTo(p)
    }
    private fun safePause(mp: MediaPlayer?) {
        if (mp == null) return
        try {
            if (mp.isPlaying) mp.pause()
        } catch (_: Exception) {}
    }
    private fun safeStart(mp: MediaPlayer?) {
        if (mp == null) return
        try {
            if (!mp.isPlaying) mp.start()
        } catch (_: Exception) {}
    }
    private fun showHappy() {
        android.util.Log.d("ghost", "showHappy prepared=${prepared.contains("happy")} surf=${surfs["happy"]?.isValid} ime=$imeOpen stage=${stage.visibility}")
        vids["neutral"]?.alpha = 0f; vids["happy"]?.alpha = 1f
        vidBox.animate().scaleX(1.02f).scaleY(1.02f).setDuration(480).start()
        safePause(mps["neutral"])
        playFrom("happy", G_HAPPY_START)
        done()
    }
    private fun showNeutral() {
        vids["happy"]?.alpha = 0f; vids["neutral"]?.alpha = 1f
        vidBox.animate().scaleX(1.0f).scaleY(1.0f).setDuration(480).start()
        safePause(mps["happy"])
        playFrom("neutral", G_NEUTRAL_START)
        done()
    }

    /** The clip's surface can go missing (a TextureView that was hidden, a player that was primed before
     *  its surface existed). Re-attach it, play, and if the player still reports not-playing, rebuild it once. */
    private fun ensureSurface(key: String) {
        val mp = mps[key] ?: return
        val tv = vids[key] ?: return
        var sf = surfs[key]
        if (sf == null || !sf.isValid) {
            if (!tv.isAvailable) return
            try {
                sf?.release()
                sf = Surface(tv.surfaceTexture)
                surfs[key] = sf
            } catch (_: Exception) { return }
        }
        if (attachedSurf[key] === sf) return
        try {
            mp.setSurface(sf)
            attachedSurf[key] = sf
        } catch (_: Exception) {}
    }
    private fun rebuildClip(key: String) {
        val asset = when (key) {
            "happy" -> "ghost/ghost-happy.mp4"; "neutral" -> "ghost/ghost-neutral.mp4"
            "bridge" -> "ghost/flash-cross-bridge.mp4"; else -> "ghost/flash-cross-bridge-reverse.mp4"
        }
        prepared.remove(key)
        attachedSurf.remove(key)
        try { mps[key]?.setSurface(null) } catch (_: Exception) {}
        try { mps[key]?.release() } catch (_: Exception) {}
        try {
            val afd = a.assets.openFd(asset)
            val mp = MediaPlayer()
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length); afd.close()
            mp.isLooping = key == "neutral" || key == "happy"
            mp.setVolume(0f, 0f)
            mp.setOnErrorListener { _, _, _ ->
                prepared.remove(key)
                attachedSurf.remove(key)
                true
            }
            mp.prepare()
            mps[key] = mp
            prepared.add(key)
            ensureSurface(key)
        } catch (_: Exception) {}
    }
    private fun playFrom(key: String, start: Int) {
        android.util.Log.d("ghost", "playFrom($key,$start) prepared=${prepared.contains(key)} surf=${surfs[key]?.isValid} tvAvailable=${vids[key]?.isAvailable}")
        if (!prepared.contains(key)) return
        ensureSurface(key)
        try { mps[key]?.seekTo(start); mps[key]?.start() } catch (_: Exception) {}
        main.postDelayed({
            if (prepared.contains(key) && !isPlaying(key)) {
                rebuildClip(key)
                try { mps[key]?.seekTo(start); mps[key]?.start() } catch (_: Exception) {}
            }
            if (dbg) toast(clipReport())
        }, 450)
    }
    private fun isPlaying(key: String): Boolean = try { mps[key]?.isPlaying ?: false } catch (e: Exception) { false }

    /** What the player actually reports — shown on the device while the debug affordance is on. */
    private fun clipReport(): String {
        fun line(k: String): String {
            val mp = mps[k]
            val pos = try { mp?.currentPosition ?: -1 } catch (e: Exception) { -1 }
            val dur = try { mp?.duration ?: -1 } catch (e: Exception) { -1 }
            val sf = surfs[k]?.isValid == true
            return "$k:${if (isPlaying(k)) "PLAY" else "STOP"}/$pos/$dur/${if (sf) "s" else "NOS"}"
        }
        // one line: a toast only shows two lines, and this has to be readable in a device screenshot
        return "g=$gState b=$gBusy " + listOf("neutral", "happy", "bridge", "bridgeR").joinToString(" | ") { line(it) }
    }
    private var dbg = false
    private fun toast(m: String) { try { Toast.makeText(a, m, Toast.LENGTH_LONG).show() } catch (e: Exception) {} }
    /** Wait for the neutral clip's blink so the cross-flash lands on it, as the web build does. */
    private fun waitBlink(then: () -> Unit) {
        val t0 = System.currentTimeMillis()
        val n = mps["neutral"]
        val r = object : Runnable {
            override fun run() {
                val t = try { n?.currentPosition?.toDouble() ?: 0.0 } catch (e: Exception) { 0.0 }
                if ((t >= G_BLINK - 20 && t <= G_BLINK_END) || System.currentTimeMillis() - t0 > 700) { then(); return }
                main.postDelayed(this, 40)
            }
        }
        main.postDelayed(r, 40)
    }
    private fun watchEnd(mp: MediaPlayer, then: () -> Unit) {
        val r = object : Runnable {
            override fun run() {
                val pos = try { mp.currentPosition } catch (e: Exception) { 0 }
                val dur = try { mp.duration } catch (e: Exception) { 0 }
                if (dur <= 0 || pos >= dur - 40) { then(); return }
                main.postDelayed(this, 40)
            }
        }
        main.postDelayed(r, 40)
    }

    // ---------------- quick suggestions + floating white composer + voice ----------------
    private fun buildSuggestions(): View {
        val scroll = HorizontalScrollView(a).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            clipChildren = false
            setPadding(ui.u(20), ui.u(4), ui.u(20), ui.u(9))
        }
        val row = ui.hbox().apply { clipChildren = false }
        val sugs = listOf(
            "أسجل دين" to "أسجل دين جديد",
            "مين عليّا؟" to "مين عليّا؟",
            "إيه أسرع خطة؟" to "إيه أسرع خطة أسدد بيها؟"
        )
        sugs.forEachIndexed { idx, (label, prompt) ->
            val chip = ui.tv(label, 11.6f, 600, C.navy2).apply {
                gravity = Gravity.CENTER
                background = ui.shape(C.white, 15f, C.line, 1f)
                ui.shadow(this, 3f, 0x161F2933)
                setPadding(ui.u(13), 0, ui.u(13), 0)
                minimumHeight = ui.u(30)
                height = ui.u(30)
                maxLines = 1
            }
            ui.click(chip, 0.96f) { send(prompt) }
            row.addView(chip, LinearLayout.LayoutParams(WRAP, ui.u(30)).apply {
                if (idx > 0) marginStart = ui.u(7.2)
            })
        }
        scroll.addView(row, ViewGroup.LayoutParams(WRAP, WRAP))
        return scroll
    }

    private fun buildComposer(): View {
        val bar = ui.hbox().apply {
            background = ui.shape(C.white, 27f, C.line, 1f)
            ui.shadow(this, 8f, 0x221F2933)
            setPadding(ui.u(7), 0, ui.u(16), 0)
        }
        composerBar = bar
        input = EditText(a).apply {
            hint = "اكتب رسالتك..."; setHintTextColor(C.muted)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, ui.usp(15.6f))
            typeface = ui.face(500); setTextColor(C.ink)
            background = null
            setPadding(ui.u(7.2), 0, ui.u(7.2), 0)
            includeFontPadding = false
            textDirection = View.TEXT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            imeOptions = EditorInfo.IME_ACTION_SEND
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val has = !s.isNullOrBlank()
                    sendIcon.setImageResource(if (has) R.drawable.ic_send else if (dictating) R.drawable.ic_stop else R.drawable.ic_mic)
                    if (has && gState == "happy") ghostTo("neutral")
                    if (!has) idleBubble()
                }
                override fun beforeTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) {}
                override fun onTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) {}
            })
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) { onSendButton(); true } else false
            }
            setOnFocusChangeListener { _, has ->
                if (has) { main.postDelayed({ threadScroll.fullScroll(View.FOCUS_DOWN) }, 220) }
            }
        }
        sendIcon = ImageView(a).apply { setImageResource(R.drawable.ic_mic); setColorFilter(C.white) }
        sendBtn = FrameLayout(a).apply {
            background = ui.shape(C.navy, 99f)
            addView(sendIcon, FrameLayout.LayoutParams(ui.u(16.8), ui.u(16.8), Gravity.CENTER))
        }
        ui.click(sendBtn, 0.92f) { onSendButton() }
        bar.addView(input, LinearLayout.LayoutParams(0, MATCH, 1f))
        bar.addView(sendBtn, LinearLayout.LayoutParams(ui.u(40), ui.u(40)))
        val outer = FrameLayout(a).apply { clipChildren = false; clipToPadding = false }
        outer.addView(bar, FrameLayout.LayoutParams(MATCH, ui.u(54)).apply {
            leftMargin = ui.u(20); rightMargin = ui.u(20); bottomMargin = ui.u(20)
        })
        return outer
    }
    private lateinit var sendIcon: ImageView

    /** web chatSend.onclick: text present -> send; else listening -> stop; else start listening */
    private fun onSendButton() {
        val txt = input.text.toString().trim()
        if (txt.isNotEmpty()) {
            if (dictating) stopDictation()
            input.setText("")
            send(txt)
            return
        }
        if (dictating) { stopDictation(); return }
        startVoice()
    }

    private val recListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { if (dictating) sayBubble("سامعك... اتكلم براحتك", false) }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onError(error: Int) {
            // a session we ended ourselves is not a failure: our own cancel comes back as ERROR_CLIENT
            if (manualStop || !dictating) return
            when (error) {
                // a pause is not an error: the web restarts on no-speech, and so do we
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> endSession()
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                    if (!triedOffline) { triedOffline = true; endSession(offline = true); return }
                    stopDictation()
                    toast("التحويل الصوتي محتاج إنترنت أو حزمة اللغة العربية متحمّلة على الجهاز")
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { stopDictation(); toast("محتاج إذن المايك") }
                else -> { stopDictation(); toast("السمع وقع. اكتبها في الخانة تحت.") }
            }
        }
        override fun onResults(results: Bundle?) {
            if (manualStop || !dictating) return
            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            if (t.isNotEmpty()) sessFinal = (sessFinal + " " + t).trim()
            sessInterim = ""
            applyDictation()
            endSession()
        }
        override fun onPartialResults(partialResults: Bundle?) {
            if (manualStop || !dictating) return
            sessInterim = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            applyDictation()
        }
    }

    /** base + phrase, with the overlap between the end of base and the start of phrase removed (web: joinNew) */
    private fun joinVoice(base: String, add: String): String {
        val a = base.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val b = add.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (b.isEmpty()) return a.joinToString(" ")
        if (a.isEmpty()) return b.joinToString(" ")
        for (k in Math.min(a.size, b.size) downTo 1) {
            if (a.subList(a.size - k, a.size).joinToString(" ") == b.subList(0, k).joinToString(" ")) {
                return (a + b.drop(k)).joinToString(" ")
            }
        }
        return (a + b).joinToString(" ")
    }

    /** committed prefix + this session's finals + its interim: the box always shows exactly this */
    private fun applyDictation() {
        val text = joinVoice(dictBase, (sessFinal + " " + sessInterim).trim())
        input.setText(text)
        input.setSelection(input.text.length)
        if (text.isNotEmpty()) sayBubble(text, false)
    }

    /**
     * A session ended on its own (a phrase landed, or a pause). What is in the box becomes the committed
     * prefix, this session's state is cleared, and a new session starts 300 ms later - the web's onend path.
     * That reset is what makes the re-heard tail harmless: the new session has nothing of its own to repeat.
     */
    private fun endSession(offline: Boolean = false) {
        if (!dictating) return
        dictBase = input.text.toString().trim()
        sessFinal = ""; sessInterim = ""
        restartTimer?.let { main.removeCallbacks(it) }
        if (System.currentTimeMillis() - dictStartMs >= DICTATE_MAX_MS) { stopDictation(); return }
        val r = Runnable { if (dictating) listenOnce(offline) }
        restartTimer = r
        main.postDelayed(r, 300)
    }

    private fun listenOnce(offline: Boolean = false) {
        if (!dictating) return
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
            if (offline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
            // online first; the offline pack is a second attempt, not the default
        }
        try { recognizer?.startListening(i) }
        catch (e: Exception) { main.postDelayed({ if (dictating) listenOnce() }, 600) }
    }

    private fun startVoice() {
        if (dictating) { stopDictation(); return }
        if (android.os.Build.VERSION.SDK_INT >= 23 && a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), RC_MIC); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(a)) { toast("التحويل الصوتي مش متاح على الجهاز ده"); return }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(a)
            recognizer?.setRecognitionListener(recListener)
        }
        manualStop = false; dictating = true; dictStartMs = System.currentTimeMillis()
        dictBase = input.text.toString().trim(); sessFinal = ""; sessInterim = ""; netFails = 0; triedOffline = false
        sendBtn.background = ui.shape(0xFF33506C.toInt(), 99f, 0x293D5A78, 4.5f)
        sendIcon.setImageResource(R.drawable.ic_stop)
        sayBubble("بسمعك... اتكلم براحتك ودوس المايك تاني لما تخلص", false)
        listenOnce()
    }

    /** Tap the mic again: stop listening, keep every phrase in the box. Nothing is sent from here. */
    /** always leave a mic the user can press again */
    private fun resetMicButton() {
        try {
            sendIcon.setImageResource(if (input.text.isNullOrBlank()) R.drawable.ic_mic else R.drawable.ic_send)
            sendBtn.background = ui.shape(C.navy, 99f)
        } catch (_: Exception) {}
    }

    private fun stopDictation() {
        manualStop = true
        dictating = false
        restartTimer?.let { main.removeCallbacks(it) }
        try { recognizer?.stopListening() } catch (e: Exception) {}
        try { recognizer?.cancel() } catch (e: Exception) {}
        sendBtn.background = ui.shape(C.navy, 99f)
        sendIcon.setImageResource(if (input.text.isNullOrBlank()) R.drawable.ic_mic else R.drawable.ic_send)
        idleBubble()
        if (input.text.isNotBlank()) input.setSelection(input.text.length)
    }
    fun onPermissionResult(rc: Int, granted: Boolean) {
        if (rc == RC_MIC) { if (granted) startVoice() else a.toast("محتاج إذن المايك عشان تتكلم") }
    }

    // ---------------- thread ----------------
    private fun loadChat() {
        val raw = Store.prefs(a).getString("chat_v1", "")
        chat = try { if (raw.isNullOrEmpty()) JSONArray() else JSONArray(raw) } catch (e: Exception) { JSONArray() }
        if (chat.length() == 0) { chat = seedChat() }
    }
    private fun saveChat() { Store.prefs(a).edit().putString("chat_v1", chat.toString()).apply() }

    private fun seedChat(): JSONArray {
        val on = onMeList()
        val arr = JSONArray()
        if (on.isEmpty()) {
            arr.put(JSONObject().put("role", "bot").put("text", "لسه مفيش ديون عندي أشوفها. سجّل أول دين وأنا أحسبلك خطة تسديد بالأرقام.").put("ts", System.currentTimeMillis() - 60000))
            return arr
        }
        val big = on.maxByOrNull { it.amount }!!
        val budget = Math.max(100.0, Math.round(big.amount / 6 / 100) * 100.0)
        val base = computePlan("smallest", budget, listOf(big), 0.0)
        val extra = budget * 2
        val res = computePlan("smallest", budget, listOf(big), extra)
        val now = System.currentTimeMillis()
        arr.put(JSONObject().put("role", "me").put("text", "عندي دين ${fmtI(big.amount)} ج.م ومش عارف أطّلع نفسي منّه.").put("ts", now - 120000))
        arr.put(JSONObject().put("role", "bot").put("text", planText(base, false)).put("plan", figuresFor(base, null, 0.0)).put("ts", now - 90000))
        arr.put(JSONObject().put("role", "me").put("text", "ولو دفعت أكتر الشهر ده؟").put("ts", now - 60000))
        arr.put(JSONObject().put("role", "bot").put("text", whatIfText(res, base, extra))
            .put("plan", figuresFor(res, listOf("extra", "after", "months"), extra)).put("ts", now - 30000))
        return arr
    }

    private fun stopTypingAnims() {
        for (set in typingAnims) {
            try { set.cancel() } catch (_: Exception) {}
        }
        typingAnims.clear()
    }

    private fun renderThread() {
        stopTypingAnims()
        thread.removeAllViews()
        for (i in 0 until chat.length()) thread.addView(bubbleView(chat.optJSONObject(i) ?: continue))
        if (busy) thread.addView(typingView())
        main.post { threadScroll.post { threadScroll.fullScroll(View.FOCUS_DOWN) } }
    }

    private fun clock(ts: Long): String {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = ts }
        val h = c.get(java.util.Calendar.HOUR_OF_DAY); val m = c.get(java.util.Calendar.MINUTE)
        val sfx = if (h < 12) "ص" else "م"
        var h12 = h % 12; if (h12 == 0) h12 = 12
        return "$h12:" + (if (m < 10) "0$m" else "$m") + " $sfx"
    }

    private fun addRichText(card: LinearLayout, raw: String, fg: Int) {
        val parts = Regex("```(?:[a-zA-Z0-9_+-]+)?\\n?([\\s\\S]*?)```")
        var last = 0
        for (m in parts.findAll(raw)) {
            val before = raw.substring(last, m.range.first).trim()
            if (before.isNotEmpty()) {
                card.addView(ui.tv(before, 14.5f, 500, fg).apply { setLineSpacing(0f, 1.72f) })
            }
            val code = m.groupValues[1].trimEnd()
            val hsv = HorizontalScrollView(a).apply {
                isHorizontalScrollBarEnabled = false
                background = ui.shape(0xFF0F1720.toInt(), 11.2f)
                setPadding(ui.u(11.2), ui.u(9.6), ui.u(11.2), ui.u(9.6))
                layoutDirection = View.LAYOUT_DIRECTION_LTR
            }
            hsv.addView(TextView(a).apply {
                text = code
                setTextColor(0xFFE9EFF5.toInt())
                typeface = Typeface.MONOSPACE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, ui.usp(11.2f))
                setLineSpacing(0f, 1.65f)
                setTextIsSelectable(true)
                textDirection = View.TEXT_DIRECTION_LTR
                gravity = Gravity.LEFT
            })
            card.addView(hsv, ui.lp(t = 8, b = 2))
            last = m.range.last + 1
        }
        val tail = raw.substring(last).let { if (last == 0) it else it.trim() }
        if (tail.isNotEmpty() || last == 0) {
            card.addView(ui.tv(tail, 14.5f, 500, fg).apply { setLineSpacing(0f, 1.72f) }, if (last > 0) ui.lp(t = 6) else ui.lp())
        }
    }

    private fun bubbleView(m: JSONObject): View {
        val me = m.optString("role") == "me"
        val wrap = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (me) Gravity.END else Gravity.START
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = ui.u(8) }
        }
        val maxBubbleW = (Math.min(ui.widthDp, 430) * 0.84f * ui.dens).toInt()
        val card = MaxWidthLinear(a, maxBubbleW).apply {
            orientation = LinearLayout.VERTICAL
            background = if (me) ui.shapeCorners(C.navy, 18.4f, 18.4f, 18.4f, 6.7f)
                else ui.shapeCorners(C.white, 18.4f, 18.4f, 6.7f, 18.4f).apply {
                    setStroke(Math.max(1, ui.u(1)), C.line)
                }
            ui.shadow(this, 6f, if (me) 0x2E3D5A78 else 0x1E1F2933)
            setPadding(ui.u(15.2), ui.u(9.6), ui.u(15.2), ui.u(10.9))
        }
        val soft = m.optBoolean("soft", false)
        addRichText(card, m.optString("text"), if (me) C.white else if (soft) C.body2 else C.ink)
        val plan = m.optJSONArray("plan")
        if (plan != null && plan.length() > 0) card.addView(planCard(plan), ui.lp(t = 8.7))
        val advice = m.optString("advice")
        if (advice.isNotEmpty()) card.addView(ui.tv(advice, 12.1f, 500, if (me) 0xFFD7DCEF.toInt() else C.body2)
            .apply { setLineSpacing(0f, 1.75f) }, ui.lp(t = 8))
        if (m.optBoolean("links", false)) {
            if (Store.prefs(a).getBoolean("linksOpen", false)) card.addView(linksCard(), ui.lp(t = 9.6))
            else {
                val open = FrameLayout(a).apply {
                    background = ui.shape(C.lav, 99f)
                    minimumHeight = ui.u(34)
                    addView(ui.tv("اضغط هنا لرؤية المعلومات", 12.4f, 700, C.navy), FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
                }
                ui.click(open, 0.96f) {
                    Store.prefs(a).edit().putBoolean("linksOpen", true).apply()
                    renderThread()
                }
                card.addView(open, ui.lp(t = 9.6))
            }
        }
        val act = m.optJSONObject("action")
        if (act != null && !m.optBoolean("actionDone", false)) card.addView(confirmCard(m, act), ui.lp(t = 9.6))
        wrap.addView(card, LinearLayout.LayoutParams(WRAP, WRAP).apply { if (me) gravity = Gravity.END })
        wrap.addView(ui.tv(clock(m.optLong("ts", System.currentTimeMillis())), 9.6f, 500, C.chatTime),
            ui.lp(w = WRAP, l = 6.4, r = 6.4, t = 2.6))
        return wrap
    }

    private fun planCard(plan: JSONArray): View {
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ui.shape(C.field, 13.9f, C.noteBorder, 1f)
            setPadding(0, ui.u(7.8), 0, ui.u(7.8))
        }
        for (i in 0 until plan.length()) {
            val p = plan.optJSONObject(i) ?: continue
            val cell = ui.vbox().apply {
                gravity = Gravity.CENTER
                addView(ui.tv(p.optString("n"), 12.8f, 700, C.ink).apply { gravity = Gravity.CENTER })
                addView(ui.tv(p.optString("l"), 9f, 500, C.muted).apply { gravity = Gravity.CENTER }, ui.lp(t = 3))
            }
            if (i > 0) {
                val sep = View(a).apply { setBackgroundColor(C.line) }
                row.addView(sep, LinearLayout.LayoutParams(Math.max(1, ui.u(1)), MATCH))
            }
            row.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        return row
    }

    /** ACTION: one small JSON object. Anything malformed is dropped, never guessed. */
    private fun parseAction(v: String): JSONObject? {
        val body = v.trim().removePrefix("`").removeSuffix("`").trim()
        val j = try { JSONObject(body) } catch (_: Exception) {
            try {
                val a = body.indexOf('{'); val b = body.lastIndexOf('}')
                if (a >= 0 && b > a) JSONObject(body.substring(a, b + 1)) else return proseAction(body)
            } catch (_: Exception) { return proseAction(body) }
        }
        // some replies nest the fields: {"type":"add","data":{"الاسم":...}}
        j.optJSONObject("data")?.let { d ->
            val it = d.keys()
            while (it.hasNext()) { val k = it.next(); if (!j.has(k)) j.put(k, d.opt(k)) }
        }
        // the model sometimes mirrors the Arabic keys it sees in the state, or says "type" instead of "op"
        fun pick(vararg keys: String): String {
            for (k in keys) if (j.has(k) && !j.isNull(k)) return j.optString(k).trim()
            return ""
        }
        var op = pick("op", "type", "العملية").lowercase()
        when {
            op.contains("deletemany") || op.contains("delete_all") || op.contains("deleteall") ||
                op.contains("كل") || op.contains("bulk") -> op = "deleteMany"
            op.contains("add") || op.contains("سجل") || op.contains("إضافة") || op.contains("اضافة") -> op = "add"
            op.contains("settle") || op.contains("pay") || op.contains("سدد") || op.contains("سداد") || op.contains("دفع") -> op = "settle"
            op.contains("delete") || op.contains("امسح") || op.contains("مسح") || op.contains("حذف") -> op = "delete"
            op.contains("edit") || op.contains("عدل") || op.contains("تعديل") -> op = "edit"
            op.contains("ask") || op.contains("clarify") || op.contains("سؤال") -> op = "ask"
        }
        if (op !in listOf("add", "edit", "delete", "deleteMany", "settle", "ask")) return null
        // the scope of a bulk action is a filter the app resolves itself, never a list the model made up
        val w = j.optJSONObject("where") ?: j.optJSONObject("filter") ?: j.optJSONObject("النطاق")
        if (w != null) {
            val w2 = JSONObject()
            val wk = w.keys()
            while (wk.hasNext()) {
                val k = wk.next()
                when (k) {
                    "cat", "الفئة", "فئة" -> w2.put("cat", w.optString(k))
                    "person", "name", "الاسم", "الشخص" -> w2.put("person", w.optString(k))
                    "direction", "الاتجاه" -> w2.put("direction", if (w.optString(k).contains("ليا") || w.optString(k).lowercase().contains("tome")) "toMe" else "onMe")
                    "vlate", "متأخر" -> w2.put("vlate", w.optBoolean(k, false))
                    "settled", "مسدد" -> w2.put("settled", w.optBoolean(k, false))
                    else -> if (w.has(k)) w2.put(k, w.opt(k))
                }
            }
            j.put("where", w2)
        }
        val id = pick("id", "ID", "المعرف", "معرف")
        if (op == "delete" && id.isEmpty()) {
            // no id: try the name, and if the name is not exactly one debt, ask instead of guessing
            val nm = pick("person", "name", "الاسم", "الشخص")
            val hits = if (nm.isEmpty()) emptyList() else Dm.list(st().optJSONArray("debts"))
                .filter { it.optString("person").trim() == nm.trim() }
            if (hits.size == 1) j.put("id", hits[0].optString("id")) else j.put("op", "ask")
        } else if (op !in listOf("add", "ask", "deleteMany") && id.isEmpty()) return null
        if (id.isNotEmpty()) j.put("id", id)
        val person = pick("person", "name", "الاسم", "الشخص")
        if (person.isNotEmpty()) j.put("person", person)
        val amountTxt = pick("amount", "المبلغ", "المتبقي")
        if (amountTxt.isNotEmpty()) amountTxt.toDoubleOrNull()?.let { j.put("amount", it) }
        val dirTxt = pick("direction", "الاتجاه")
        if (dirTxt.isNotEmpty()) {
            j.put("direction", if (dirTxt.contains("ليا") || dirTxt.lowercase().contains("tome")) "toMe" else "onMe")
        }
        val due = pick("due", "التاريخ", "السداد", "تاريخ")
        if (due.isNotEmpty()) j.put("due", due)
        j.put("op", op)
        if (op == "deleteMany" && resolveWhere(j).isEmpty()) j.put("op", "ask")
        return j
    }

    /**
     * The model sometimes answers ACTION in prose («سداد كامل الدين لأحمد (id: t0001abcd)»).
     * If that prose names an id that really exists on the device, the operation is unambiguous, so take it.
     */
    private fun proseAction(body: String): JSONObject? {
        val idm = Regex("\\b(t[0-9a-z]{8,})\\b").find(body)?.groupValues?.get(1) ?: return null
        if (findDebt(idm) == null) return null
        val t = body.lowercase()
        val op = when {
            t.contains("سداد") || t.contains("سدد") || t.contains("settle") -> "settle"
            t.contains("مسح") || t.contains("امسح") || t.contains("حذف") || t.contains("delete") -> "delete"
            t.contains("تعديل") || t.contains("عدل") || t.contains("edit") -> "edit"
            else -> return null
        }
        return JSONObject().put("op", op).put("id", idm)
    }

    private fun findDebt(id: String): JSONObject? {
        val arr = st().optJSONArray("debts") ?: return null
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i) ?: continue
            if (d.optString("id") == id) return d
        }
        return null
    }

    /**
     * The scope of a bulk action, resolved by the app from the model's filter against the real debts.
     * A scope with no filter is not a scope: "delete everything" is never implied.
     */
    private fun resolveWhere(act: JSONObject): List<JSONObject> {
        val all = Dm.list(st().optJSONArray("debts"))
        val ids = act.optJSONArray("ids")
        if (ids != null && ids.length() > 0) {
            val set = HashSet<String>()
            for (i in 0 until ids.length()) set.add(ids.optString(i))
            return all.filter { set.contains(it.optString("id")) }
        }
        // the model puts the scope inside "where" about half the time and at the top level the rest,
        // so read both: {"op":"deleteMany","where":{"cat":"shop"}} and {"op":"deleteMany","cat":"shop"}
        val w = act.optJSONObject("where") ?: JSONObject()
        val cat = w.optString("cat").ifEmpty { act.optString("cat") }
        val person = w.optString("person").ifEmpty { act.optString("person") }.trim()
        val dir = w.optString("direction").ifEmpty { act.optString("direction") }
        val vlate = w.optBoolean("vlate", act.optBoolean("vlate", false))
        val settledOnly = w.optBoolean("settled", act.optBoolean("settled", false))
        var out = all
        if (cat.isNotEmpty()) out = out.filter { Dm.catId(it) == cat }
        if (person.isNotEmpty()) out = out.filter { it.optString("person").trim() == person }
        if (dir.isNotEmpty()) out = out.filter { it.optString("direction") == dir }
        if (vlate) out = out.filter { Dm.isVeryLate(st(), it) }
        if (settledOnly) out = out.filter { Dm.settled(it) }
        val hasScope = cat.isNotEmpty() || person.isNotEmpty() || dir.isNotEmpty() || vlate || settledOnly
        return if (hasScope) out else emptyList()
    }

    /** One plain Arabic line saying exactly what will happen. */
    private fun actionLine(act: JSONObject): String {
        val op = act.optString("op")
        val id = act.optString("id")
        val target = findDebt(id)
        val person = act.optString("person").ifEmpty { target?.optString("person").orEmpty() }
        val amount = if (act.has("amount")) act.optDouble("amount") else target?.let { Dm.remaining(it) } ?: 0.0
        return when (op) {
            "add" -> "أسجّل دين جديد: $person · ${Dm.fmt(amount)} ج.م" +
                (act.optString("due").ifEmpty { "" }.let { if (it.isEmpty()) "" else " · السداد ${Dm.fmtDate(it)}" })
            "edit" -> {
                val bits = ArrayList<String>()
                if (act.has("amount")) bits.add("المبلغ ${Dm.fmt(act.optDouble("amount"))} ج.م")
                if (act.optString("due").isNotEmpty()) bits.add("السداد ${Dm.fmtDate(act.optString("due"))}")
                if (act.has("prio")) bits.add("الأولوية " + listOf("عادية", "مهمة", "عالية").getOrElse(act.optInt("prio")) { "عادية" })
                if (act.optString("person").isNotEmpty()) bits.add("الاسم ${act.optString("person")}")
                if (act.optString("note").isNotEmpty()) bits.add("ملاحظة")
                "أعدّل ${person.ifEmpty { "الدين" }}: " + bits.joinToString("، ")
            }
            "delete" -> "أمسح دين $person · ${Dm.fmt(amount)} ج.م"
            "settle" -> {
                val rem = target?.let { Dm.remaining(it) } ?: 0.0
                val part = if (act.optBoolean("partial", false)) act.optDouble("amount", 0.0) else 0.0
                if (part > 0.004 && part < rem - 0.004)
                    "أسجّل دفعة ${Dm.fmt(part)} ج.م من $person · المتبقي ${Dm.fmt(rem - part)} ج.م"
                else "أسجّل $person كمسدد بالكامل · ${Dm.fmt(amount)} ج.م"
            }
            "deleteMany" -> {
                val rows = resolveWhere(act)
                if (rows.isEmpty()) "مفيش ديون بالمواصفات دي."
                else {
                    val total = rows.sumOf { Dm.remaining(it) }
                    val shown = rows.take(8).joinToString("\n") { "• ${it.optString("person")} — ${Dm.fmt(Dm.remaining(it))} ج.م" }
                    "أمسح ${rows.size} دين · المجموع ${Dm.fmt(total)} ج.م:\n" + shown +
                        (if (rows.size > 8) "\nو${rows.size - 8} غيرهم" else "")
                }
            }
            "ask" -> act.optString("text").ifEmpty { "أمسح مين بالظبط؟ حدد الاسم أو النوع (مثلاً «ديون المحل»)." }
            else -> ""
        }
    }

    private fun confirmCard(m: JSONObject, act: JSONObject): View {
        val card = ui.vbox().apply {
            background = ui.shape(C.lav, 14f, C.line, 1f)
            setPadding(ui.u(12), ui.u(10), ui.u(12), ui.u(10))
        }
        card.addView(ui.tv(actionLine(act), 13.2f, 600, C.ink).apply { setLineSpacing(0f, 1.55f) })
        val row = ui.hbox().apply { layoutParams = ui.lp(t = 9) }
        fun btn(text: String, bg: Int, fg: Int, cb: () -> Unit): View {
            val b = FrameLayout(a).apply {
                background = ui.shape(bg, 99f)
                addView(ui.tv(text, 12.6f, 700, fg).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
                minimumHeight = ui.u(34)
            }
            ui.click(b, 0.95f) { cb() }
            return b
        }
        if (act.optString("op") == "ask") {
            row.addView(btn("تمام", C.navy, C.white) {
                m.put("actionDone", true); saveChat(); renderThread()
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            card.addView(row)
            return card
        }
        row.addView(btn("تأكيد", C.navy, C.white) {
            m.put("actionDone", true)
            val ok = applyAction(act)
            saveChat(); renderThread(); a.render()
            if (ok) pushBot("تم.", null, null, happy = false) else pushBot("مش عارف أنفّذ الطلب ده، ملقيتهوش.", null, null, happy = false, soft = true)
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = ui.u(8) })
        row.addView(btn("إلغاء", C.white, C.navy2) {
            m.put("actionDone", true)
            saveChat(); renderThread()
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        card.addView(row)
        return card
    }

    /** The same state the sheets write, nothing more: the sheets stay the source of truth for shape. */
    private fun applyAction(act: JSONObject): Boolean {
        val arr = st().optJSONArray("debts") ?: return false
        val op = act.optString("op")
        try {
            when (op) {
                "add" -> {
                    val person = act.optString("person").trim()
                    val amount = act.optDouble("amount", 0.0)
                    if (person.isEmpty() || amount <= 0) return false
                    val d = JSONObject()
                        .put("id", Dm.uid()).put("person", person).put("amount", amount)
                        .put("cat", act.optString("cat").ifEmpty { "person" })
                        .put("direction", if (act.optString("direction") == "toMe") "toMe" else "onMe")
                        .put("createdAt", Dm.todayStr())
                        .put("dueDate", act.optString("due").ifEmpty { JSONObject.NULL })
                        .put("notes", act.optString("note"))
                        .put("remind", true).put("priority", act.optInt("prio", 0))
                        .put("payments", JSONArray())
                    arr.put(d)
                }
                "edit" -> {
                    val d = findDebt(act.optString("id")) ?: return false
                    if (act.optString("person").isNotEmpty()) d.put("person", act.optString("person").trim())
                    if (act.has("amount")) d.put("amount", act.optDouble("amount"))
                    if (act.optString("due").isNotEmpty()) d.put("dueDate", act.optString("due"))
                    if (act.has("prio")) d.put("priority", act.optInt("prio"))
                    if (act.optString("direction").isNotEmpty()) d.put("direction", if (act.optString("direction") == "toMe") "toMe" else "onMe")
                    if (act.optString("note").isNotEmpty()) d.put("notes", act.optString("note"))
                }
                "delete" -> {
                    val id = act.optString("id")
                    var idx = -1
                    for (i in 0 until arr.length()) if (arr.optJSONObject(i)?.optString("id") == id) { idx = i; break }
                    if (idx < 0) return false
                    arr.remove(idx)
                }
                "deleteMany" -> {
                    val rows = resolveWhere(act)
                    if (rows.isEmpty()) return false
                    val set = rows.map { it.optString("id") }.toHashSet()
                    for (i in arr.length() - 1 downTo 0) {
                        val did = arr.optJSONObject(i)?.optString("id")
                        if (did != null && set.contains(did)) arr.remove(i)
                    }
                }
                "ask" -> return false
                "settle" -> {
                    val d = findDebt(act.optString("id")) ?: return false
                    val rem = Dm.remaining(d)
                    val part = if (act.optBoolean("partial", false)) act.optDouble("amount", 0.0) else 0.0
                    val pay = if (part > 0.004 && part < rem - 0.004) part else rem
                    if (pay > 0.004) {
                        val pays = d.optJSONArray("payments") ?: JSONArray().also { d.put("payments", it) }
                        pays.put(JSONObject().put("id", Dm.uid()).put("amount", pay).put("date", Dm.todayStr())
                            .put("note", if (pay < rem - 0.004) "دفعة من الشبح" else "تسوية من الشبح"))
                    }
                }
                else -> return false
            }
            a.save(); return true
        } catch (_: Exception) { return false }
    }

    private fun linksCard(): View {
        val box = ui.vbox()
        val links = listOf(
            Triple("البورتفوليو", "https://tamer.is-a.dev/", C.navy) to "globe",
            Triple("جيتهاب", "https://github.com/Tomdev920", C.pillGh) to "github",
            Triple("صفحة التطبيقات", "https://tomdev920.github.io/tamer-apps/", C.pillApps) to "apps"
        )
        links.forEachIndexed { idx, (link, icon) ->
            val (label, url, bg) = link
            val b = ui.hbox().apply {
                background = ui.shape(bg, 17.6f)
                ui.shadow(this, 4f, 0x241F2933)
                setPadding(ui.u(12), 0, ui.u(12), 0)
                minimumHeight = ui.u(35.2)
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = ui.lp(h = ui.u(35.2), b = if (idx < links.lastIndex) 6.4 else 0)
                addView(ui.icon(icon, 16f, C.white), LinearLayout.LayoutParams(ui.u(16), ui.u(16)).apply { marginEnd = ui.u(8.8) })
                addView(ui.tv(label, 11.8f, 600, C.white), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(ui.tv("↗", 12.5f, 700, 0xCCFFFFFF.toInt()))
            }
            ui.click(b, 0.97f) { try { a.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) } catch (e: Exception) {} }
            box.addView(b)
        }
        return box
    }

    private fun typingView(): View {
        val wrap = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = ui.u(8) }
        }
        val dots = ui.hbox().apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = ui.u(14.4)
        }
        for (i in 0 until 3) {
            val dot = View(a).apply {
                background = ui.shape(C.chatDot, 99f)
                alpha = 0.32f
            }
            dots.addView(dot, LinearLayout.LayoutParams(ui.u(5.5), ui.u(5.5)).apply {
                if (i > 0) marginStart = ui.u(3.5)
            })
            val animA = ObjectAnimator.ofFloat(dot, "alpha", 0.32f, 1f).apply {
                duration = 500; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE
                startDelay = i * 150L
            }
            val animY = ObjectAnimator.ofFloat(dot, "translationY", 0f, -ui.uf(2)).apply {
                duration = 500; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE
                startDelay = i * 150L
            }
            val set = AnimatorSet().apply { playTogether(animA, animY); start() }
            typingAnims.add(set)
        }
        val card = ui.hbox().apply {
            background = ui.shapeCorners(C.white, 18.4f, 18.4f, 6.7f, 18.4f).apply {
                setStroke(Math.max(1, ui.u(1)), C.line)
            }
            ui.shadow(this, 6f, 0x1E1F2933)
            setPadding(ui.u(15.2), ui.u(11), ui.u(15.2), ui.u(11))
            addView(dots)
        }
        wrap.addView(card, LinearLayout.LayoutParams(WRAP, WRAP))
        return wrap
    }

    // ---------------- send ----------------
    var lastFirstTokenMs = 0L; var lastTotalMs = 0L; var lastProvider = ""


    // ---------------- deterministic «سجل دين …» ----------------
    private val AR_MONTH = mapOf(
        "يناير" to 1, "فبراير" to 2, "مارس" to 3, "أبريل" to 4, "ابريل" to 4, "مايو" to 5, "يونيو" to 6,
        "يوليو" to 7, "أغسطس" to 8, "اغسطس" to 8, "سبتمبر" to 9, "أكتوبر" to 10, "اكتوبر" to 10,
        "نوفمبر" to 11, "ديسمبر" to 12
    )

    /** Understands «النهاردة», «بكرة», «بعد بكرة», «بعد ٣ يوم», «24 ديسمبر», «24/12». Null when it cannot. */
    private fun arDate(t: String): String? {
        val today = java.time.LocalDate.now()
        val p = t
        if (Regex("بعد\\s*بكرة|بعد\\s*بكره").containsMatchIn(p)) return today.plusDays(2).toString()
        if (Regex("النهاردة|النهارده|اليوم").containsMatchIn(p)) return today.toString()
        if (Regex("بكرة|بكره|غدا|غداً|غدًا").containsMatchIn(p)) return today.plusDays(1).toString()
        Regex("بعد\\s*(\\d{1,3})\\s*(?:يوم|أيام|ايام)").find(p)?.let {
            return today.plusDays(it.groupValues[1].toLong()).toString()
        }
        Regex("(\\d{1,2})\\s*[/-]\\s*(\\d{1,2})(?:\\s*[/-]\\s*(\\d{2,4}))?").find(p)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
            var y = m.groupValues[3].toIntOrNull() ?: today.year
            if (y < 100) y += 2000
            return try { java.time.LocalDate.of(y, mo, d).toString() } catch (e: Exception) { null }
        }
        for ((name, mo) in AR_MONTH) {
            val m = Regex("(\\d{1,2})\\s*" + name).find(p) ?: continue
            val d = m.groupValues[1].toInt()
            var cand = try { java.time.LocalDate.of(today.year, mo, d) } catch (e: Exception) { null } ?: return null
            if (cand.isBefore(today)) cand = try { java.time.LocalDate.of(today.year + 1, mo, d) } catch (e: Exception) { cand }
            return cand.toString()
        }
        return null
    }

    /**
     * «سجل دين 500 على محمد مستحق النهاردة» handled in the app, without the model, so a date phrase the model
     * stumbles on can never turn into silence. Returns (text to show, action) or null when this is not an add.
     */
    private fun localAdd(t: String): Pair<String, JSONObject>? {
        val starts = Regex("^\\s*(?:يا\\s*)?(?:الشبح|شبح)?\\s*(سجل|سجّل|سجللي|سجّلي|اضف|أضف|ضيف|احسب|احسبلي)(?=\\s|$)").containsMatchIn(t)
        if (!starts) return null
        val debtWord = Regex("دين|قرض|فلوس|مبلغ").containsMatchIn(t)
        if (!debtWord) return null
        val numM = Regex("(\\d+(?:[.,]\\d+)?)").find(t)
        val amount = numM?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
        val afterOn = Regex("(?:على|علي)\\s+(.+)$").find(t)?.groupValues?.get(1)
            ?: Regex("\\sل(\\S+)").find(t)?.groupValues?.get(1) ?: ""
        val person = afterOn
            .split(Regex("\\s+(?=مستحق|بقيمة|بمبلغ|بـ|باقي|في\\s|يوم\\s|النهاردة|النهارده|بكرة|بكره|غدا|بعد|تاريخ|رقم)"))
            .firstOrNull().orEmpty()
            .replace(Regex("[\\d٠-٩]+.*$"), "")
            .trim().trim('،', ',', '.', '!', '?', '؟')
        if (amount == null || amount <= 0 || person.length < 2) {
            return Pair("محتاج المبلغ واسم الشخص عشان أسجّل الدين. مثال: «سجل دين 500 على محمد مستحق 24 ديسمبر».", JSONObject())
        }
        val hasDateWords = Regex("مستحق|النهاردة|النهارده|اليوم|بكرة|بكره|غدا|غداً|بعد|\\d{1,2}\\s*[/-]|" +
            AR_MONTH.keys.joinToString("|")).containsMatchIn(t)
        val due = if (hasDateWords) arDate(t) else null
        val act = JSONObject().put("op", "add").put("person", person).put("amount", amount)
            .put("direction", if (Regex("ليا|ليّ|لي\\b|عندي").containsMatchIn(t)) "toMe" else "onMe")
            .put("cat", "person")
        if (due != null) act.put("due", due)
        var line = "أسجّل دين جديد: $person · ${Dm.fmt(amount)} ج.م"
        line += if (due != null) " · السداد ${Dm.fmtDate(due)}" else " · من غير تاريخ سداد"
        if (hasDateWords && due == null) line += "\nمش فاهم التاريخ اللي كتبته، فهسجله من غير تاريخ — تقدر تعدّله بعد الحفظ."
        return Pair(line, act)
    }

    // ---------------- local delete / settle: the app decides the scope, the model is only a second route ----------------

    /** Debts whose person matches the name the user said: exact first, then a unique contains either way. */
    private fun matchDebts(name: String): List<JSONObject> {
        val n = name.trim().trim('،', ',', '.')
        if (n.length < 2) return emptyList()
        val all = Dm.list(st().optJSONArray("debts"))
        val exact = all.filter { it.optString("person").trim() == n }
        if (exact.isNotEmpty()) return exact
        return all.filter {
            val p = it.optString("person").trim()
            p.isNotEmpty() && (p.contains(n) || n.contains(p))
        }
    }

    /** «المحل» / «محل كاوتش» / «الخباز» as a category id, longest label first so «محل كاوتش» wins over «المحل». */
    private fun catFromText(s: String): String? {
        for ((id, label) in Dm.CATS.sortedByDescending { it.second.length }) {
            if (s.contains(label)) return id
        }
        return null
    }

    /**
     * «امسح ديون المحل» / «امسح احمد البقال» / «امسحهم».
     * The scope is resolved by the app against the real debts, and a request with no scope asks instead of deleting.
     */
    private fun localDelete(t: String): Pair<String, JSONObject>? {
        val vague = Regex("""^\s*(?:يا\s*)?(?:الشبح|شبح)?\s*(?:امسح|إمسح|امسحي|احذف|شيل|مسح)\s*(?:هم|ها|ه|كلهم|كله|الكل|كل\s*حاجة|كل\s*حاجه|كل|ديوني|الديون|ديون)\s*\z""").containsMatchIn(t)
        val verb = Regex("""^\s*(?:يا\s*)?(?:الشبح|شبح)?\s*(?:امسح|إمسح|امسحي|احذف|شيل|مسح|امسحلي)(?=\s|\z)""").containsMatchIn(t)
        if (!vague && !verb) return null
        if (vague) {
            // a request with no scope gets an asking card, never a silent nothing
            val q = "أمسح مين بالظبط؟ قولي الاسم أو النوع، مثلاً «امسح ديون المحل»."
            return Pair(q, JSONObject().put("op", "ask").put("text", q))
        }
        if (Dm.list(st().optJSONArray("debts")).isEmpty()) return Pair("مفيش ديون مسجلة عندك أصلاً.", JSONObject())
        val body = t.replace(Regex("""^\s*(?:يا\s*)?(?:الشبح|شبح)?\s*(?:امسح|إمسح|امسحي|احذف|شيل|مسح|امسحلي)\s*"""), "")
        val cat = catFromText(body)
        if (cat != null) {
            val act = JSONObject().put("op", "deleteMany").put("where", JSONObject().put("cat", cat))
            return Pair(actionLine(act), act)
        }
        val name = body.replace(Regex("""^(?:كل\s+)?(?:دين|ديون|الديون)\s+(?:ال)?"""), "")
            .replace(Regex("""\s+من\s+عندي.*\z"""), "")
            .trim().trim('،', ',', '.', '!', '?', '؟')
        val hits = matchDebts(name)
        if (hits.size == 1) {
            val d = hits[0]
            val act = JSONObject().put("op", "delete").put("id", d.optString("id"))
                .put("person", d.optString("person")).put("amount", Dm.remaining(d))
            return Pair(actionLine(act), act)
        }
        if (hits.size > 1) return Pair("عندك ${hits.size} ديون بالاسم ده. افتح شاشة الديون وحدد أنهي واحد.", JSONObject())
        return Pair("مفيش دين بالاسم ده. قولي اسم صاحبه أو النوع، مثلاً «امسح ديون المحل».", JSONObject())
    }

    /** «علي زكريا دفع 500» / «محمد سدد 200»: a payment the app records itself, full or partial. */
    private fun localSettle(t: String): Pair<String, JSONObject>? {
        val m = Regex("""^\s*(?:يا\s*)?(?:الشبح|شبح)?\s*(.+?)\s*(?:دفع|دفعت|سدّد|سدد|سددت|حوّل|حول)\s*(\d+(?:[.,]\d+)?)""").find(t)
            ?: return null
        val name = m.groupValues[1].trim().trim('،', ',')
        if (name.length < 2) return null
        val amt = m.groupValues[2].replace(',', '.').toDoubleOrNull() ?: return null
        if (amt <= 0) return null
        val hits = matchDebts(name)
        if (hits.size != 1) {
            val line = if (hits.isEmpty()) "مفيش دين باسم $name عندك."
            else "عندك ${hits.size} ديون بالاسم ده. افتح شاشة الديون وحدد أنهي واحد."
            return Pair(line, JSONObject())
        }
        val d = hits[0]
        val rem = Dm.remaining(d)
        if (rem <= 0.004) return Pair("دين ${d.optString("person")} مسدد بالكامل أصلاً.", JSONObject())
        val act = JSONObject().put("op", "settle").put("id", d.optString("id")).put("person", d.optString("person"))
        if (amt < rem - 0.004) {
            act.put("amount", amt).put("partial", true)
            return Pair("أسجّل دفعة ${Dm.fmt(amt)} ج.م من ${d.optString("person")} · المتبقي ${Dm.fmt(rem - amt)} ج.م", act)
        }
        return Pair(actionLine(act), act)
    }

    private fun send(text: String) {
        val t = text.trim(); if (t.isEmpty() || busy) return
        chat.put(JSONObject().put("role", "me").put("text", t).put("ts", System.currentTimeMillis()))
        saveChat(); renderThread(); ghostTo("neutral"); sayBubble("...")
        val it = parseIntent(t)
        val wantsPlan = Regex("خطة|خطط|أسدد|اسدد|سداد|أبدأ|ابدا|أبدا|قسط|أقسط|اقسط|أدفع|ادفع|دفع|شهر").containsMatchIn(it.t)
        val askTotal = Regex("عليا\\s*كام|علي\\s*كام|كام\\s*عليا|كام\\s*علي\\b|لكام|كام\\s*ليا|ليا\\s*كام|إجمالي|اجمالي|مجموع|كام\\s*دين|كام\\s*فلوس").containsMatchIn(it.t)
        if (askTotal) {
            val on = onMeList(); val to = toMeList()
            if (on.isEmpty() && to.isEmpty()) {
                pushBot("لسه مفيش ديون مسجلة عندي. سجّل أول دين وأنا أحسبلك كل حاجة.", null, null)
            } else {
                var s = "عليك ${fmtI(on.sumOf { it.total })} ج.م في ${on.size} ديون"
                if (to.isNotEmpty()) s += "، ولك ${fmtI(to.sumOf { it.total })} ج.م عند ${to.size} أشخاص"
                s += "."
                val plan = JSONArray()
                    .put(JSONObject().put("n", fmtI(on.sumOf { it.total })).put("l", "عليك"))
                    .put(JSONObject().put("n", fmtI(to.sumOf { it.total })).put("l", "لك"))
                pushBot(s, plan, null)
            }
            return
        }
        // «مين عليا؟» / «مين ليا؟» — answered from the state, so the names can never be invented
        val whoOn = Regex("مين\\s*(اللي\\s*)?(عليا|عليّ|علي)\\b|مين\\s*(اللي\\s*)?عليه").containsMatchIn(t)
        val whoTo = Regex("مين\\s*(اللي\\s*)?(ليا|ليّ|لي)\\b|مين\\s*(اللي\\s*)?ليه").containsMatchIn(t)
        if (whoOn || whoTo) {
            val on = onMeList(); val to = toMeList()
            if (whoOn) {
                if (on.isEmpty()) pushBot("مفيش حد عليك دلوقتي.", null, null)
                else {
                    val names = on.sortedByDescending { it.amount }.take(6)
                        .joinToString("، ") { "${it.person} ${fmtI(it.amount)} ج.م" }
                    pushBot("عليك ${on.size} ${if (on.size == 1) "دين" else "ديون"} بإجمالي ${fmtI(on.sumOf { it.amount })} ج.م: $names.", null, null)
                }
            } else {
                if (to.isEmpty()) pushBot("مفيش حد ليك عليه حاجة دلوقتي.", null, null)
                else {
                    val names = to.sortedByDescending { it.amount }.take(6)
                        .joinToString("، ") { "${it.person} ${fmtI(it.amount)} ج.م" }
                    pushBot("ليك عند ${to.size} ${if (to.size == 1) "شخص" else "أشخاص"} بإجمالي ${fmtI(to.sumOf { it.amount })} ج.م: $names.", null, null)
                }
            }
            return
        }

        // «سجل دين …» — the app records it, so a phrase like «مستحق النهاردة» can never end in silence
        localAdd(t)?.let { (line, act) ->
            if (act.has("op")) pushBot(line, null, null, happy = false, action = act)
            else pushBot(line, null, null, happy = false, soft = true)
            return
        }

        // «امسح …» and «<name> دفع …»: the app resolves the scope and builds the card, so these never wait on the model
        localDelete(t)?.let { (line, act) ->
            if (act.has("op")) pushBot(line, null, null, happy = false, action = act)
            else pushBot(line, null, null, happy = false, soft = true)
            return
        }
        localSettle(t)?.let { (line, act) ->
            if (act.has("op")) pushBot(line, null, null, happy = false, action = act)
            else pushBot(line, null, null, happy = false, soft = true)
            return
        }

        // «لخص لي ديون شهر كذا» — the app computes it; the model only phrases numbers it is given
        monthSummary(t)?.let { pushBot(it, null, null, happy = false); return }

        val local = if (wantsPlan && (it.strategy != null || it.extra != null || it.budget != null)) localPlan(t) else null
        if (local != null) { pushBot(local.text, local.plan, local.advice); return }

        busy = true; renderThread()
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", sysPrompt()))
        val from = Math.max(0, chat.length() - 12)   // web: chat.slice(-12)
        for (i in from until chat.length()) {
            val m = chat.optJSONObject(i) ?: continue
            msgs.put(JSONObject().put("role", if (m.optString("role") == "me") "user" else "assistant").put("content", m.optString("text")))
        }
        // the web's asksForLinks list, plus طورك/طوره which the old pattern missed because it required the م
        val withLinks = Regex(
            "عرفني\\s*بنفسك|عرّفني\\s*بنفسك|مين\\s*(انت|أنت|إنت)|(انت|أنت|إنت)\\s*مين|مين\\s*(هو\\s*)?توم|" +
            "مين\\s*(اللي\\s*)?(عملك|عملها|عامل|عاملك|مطورك|مبرمجك|صممك|خلقك|خالقك|وراك|صاحبك|صاحب\\s*التطبيق)|(طورك|طوره|طوره\\b)|(اتعمل|اتعملت)\\s*(ازاي|إزاي)?|عمل\\s*التطبيق|(اللي\\s*)?(ورا|صاحب)\\s*التطبيق|صاحبه|who\\s*(made|built|created|developed)\\s*you|" +
            "(معلومات|بيانات)(ك|\\s*عنك|\\s*عن\\s*نفسك)|تواصل|نتواصل|أتواصل|اتواصل|تواصلك|كلمك|أكلمك|اكلمك|أوصلك|اوصلك|" +
            "(ا|إ|أ)?يميل|بريد(ك)?|جيميل|gmail|e-?mail|رقم\\s*(تليفون|موبايل)?ك|(تليفون|موبايل)ك|واتساب|واتس|whatsapp|" +
            "حساب(ك|اتك)|سوشيال|سوشل|انستجرام|انستقرام|instagram|تويتر|twitter|فيسبوك|facebook|لينكد\\s*ان|linkedin|" +
            "موقع(ك)?|صفحت(ك)?|ويب\\s*سايت|website|لينك|لينكات|روابط|رابط|بورتفوليو|جيتهاب|github|portfolio|contact|reach",
            RegexOption.IGNORE_CASE).containsMatchIn(t)
        val t0 = System.currentTimeMillis()
        call(msgs,
            onFirst = {
                if (lastFirstTokenMs == 0L) {
                    lastFirstTokenMs = System.currentTimeMillis() - t0
                    ghostTo("happy")   // the happy swap fires on the first delta, not when the answer lands
                }
            },
            onDelta = { partial ->
                val txt = partial.trim()
                if (txt.isNotEmpty()) { sayBubble(txt, false) }
            }) { ok, reply, provider ->
            lastTotalMs = System.currentTimeMillis() - t0; lastProvider = provider
            busy = false
            if (ok && reply.trim().isNotEmpty()) {
                val parsed = parseReply(reply)
                var plan: JSONArray? = null; var extraAsk = ""
                val budget = it.budget ?: st().optJSONObject("settings")?.optDouble("budget", 0.0) ?: 0.0
                val strategy = parsed.strategy
                if (strategy != null) {
                    val targets = pickTargets(targetNums(it))
                    st().getJSONObject("settings").put("strategy", strategy); a.save()
                    if (targets.isNotEmpty() && budget > 0) {
                        plan = figuresFor(computePlan(strategy, budget, targets, 0.0), parsed.figures, 0.0)
                    } else extraAsk = "\nقد إيه تقدر تدفع كل شهر؟"
                }
                // the card fires on the fixed phrase the prompt asks for, or on the keyword fallbacks (reply, then his wording)
                val aboutDev = reply.contains("اللي طورني") || replyLooksAboutDev(reply)
                val act = parsed.action
                // an action request that produced no card must never end in silence, and a reply with no TEXT
                // line must never render as an empty bubble
                val askedForAction = Regex("سجل|سجّل|ضيف|أضف|امسح|احذف|مسح|عدل|عدّل|سدد|سداد|دفع|حول")
                    .containsMatchIn(t)
                android.util.Log.i(LOGTAG, "reply len=" + reply.length + " textLen=" + parsed.text.trim().length +
                    " action=" + (act?.optString("op") ?: "none") + " ok=$ok")
                var body = parsed.text.trim()
                if (body.isEmpty()) {
                    body = if (act != null) "جاهز أنفّذ اللي طلبته — راجع الكارت اللي تحت وأكد."
                    else "مش قادر أطلع رد واضح المرة دي. جرّب تسألني بطريقة تانية."
                }
                if (act == null && askedForAction) {
                    body += "\n\nمقدرتش أجهّز كارت التأكيد من الرد ده، فمحصلش أي تغيير في بياناتك. " +
                        "قولي تاني: مين، وكام، وإمتى."
                }
                pushBot(body + extraAsk, plan, parsed.advice, withLinks || aboutDev, parsed.mood == "happy", action = act)
            } else {
                android.util.Log.i(LOGTAG, "no_reply ok=$ok len=" + reply.length)
                pushBot("مش قادر أوصل للرد دلوقتي. جرّب تاني كمان شوية.", null, null, false, false, soft = true, err = true)
            }
        }
    }

    /** fallback for when the fixed phrase is missing: the reply itself is talking about the developer or his links */
    private fun replyLooksAboutDev(reply: String): Boolean = Regex(
        "تامر|توم|المبرمج|مبرمج|مطوّر|مطور|صالح|اللينكات|لينكات|روابط|github|linkedin|لينكد|بورتفوليو|portfolio|" +
        "ايميل|إيميل|بريد|واتساب|whatsapp|تواصل",
        RegexOption.IGNORE_CASE).containsMatchIn(reply)

    private fun pushBot(text: String, plan: JSONArray?, advice: String?, links: Boolean = false, happy: Boolean = true,
                        soft: Boolean = false, err: Boolean = false, action: JSONObject? = null) {
        val m = JSONObject().put("role", "bot").put("text", text).put("ts", System.currentTimeMillis())
        if (plan != null) m.put("plan", plan)
        if (!advice.isNullOrEmpty()) m.put("advice", advice)
        if (links) m.put("links", true)
        if (action != null) m.put("action", action)
        if (soft) m.put("soft", true)
        chat.put(m); saveChat()
        busy = false; renderThread()
        if (err) { ghostTo("neutral"); sayBubble("مش قادر أوصل للرد دلوقتي.", true) } else { ghostTo("happy"); idleBubble() }
        if (err && lastTotalMs == 0L) lastTotalMs = 0
    }

    // ---------------- network: stream through the proxy, JSON fallback ----------------
    private fun call(messages: JSONArray, onFirst: () -> Unit, onDelta: (String) -> Unit, cb: (Boolean, String, String) -> Unit) {
        Thread {
            var attempt = 0
            while (attempt < 2) {
                attempt++
                val sb = StringBuilder(); var provider = ""; var first = false
                var lastEmit = 0L
                var okConn = false
                val watchdogFired = AtomicBoolean(false)
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL(PROXY).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"; connectTimeout = 8000; readTimeout = TOTAL_MS
                        doOutput = true; setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("Accept", "text/event-stream, application/json")
                        // OFF by default. Nothing is sent unless a key is stored in prefs AND the switch is on,
                        // so this cannot change today's behaviour. When it is on, the Worker must reject a
                        // request whose x-doyouni-key is missing or different with 401 and spend no quota.
                        val pk = Store.prefs(a).getString("proxyKey", "") ?: ""
                        if (pk.isNotEmpty() && Store.prefs(a).getBoolean("proxyKeyOn", false)) {
                            setRequestProperty("x-doyouni-key", pk)
                        }
                    }
                    val body = JSONObject().put("messages", messages).put("stream", true).toString()
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    val ctype = conn.contentType ?: ""
                    android.util.Log.i(LOGTAG, "http=$code ctype=$ctype attempt=$attempt")
                    // a non-2xx body is not a reply: without this the error page was read as the assistant's
                    // words, which is one way an empty or nonsense bubble could reach the screen
                    if (code < 200 || code >= 300) throw RuntimeException("http_$code")
                    val sse = ctype.contains("event-stream")
                    if (attempt == 1) {
                        val c = conn
                        Thread {
                            try {
                                Thread.sleep(FIRST_TOKEN_MS.toLong())
                                if (!first) { watchdogFired.set(true); try { c.disconnect() } catch (e: Exception) {} }
                            } catch (e: Exception) {}
                        }.start()
                    }
                    val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
                    if (sse) {
                        var line = reader.readLine()
                        while (line != null) {
                            if (line.startsWith("data:")) {
                                val payload = line.substring(5).trim()
                                if (payload == "[DONE]") break
                                try {
                                    val o = JSONObject(payload)
                                    if (o.has("provider")) provider = o.optString("provider")
                                    val d = when {
                                        o.has("delta") -> o.optString("delta")
                                        o.has("text") -> o.optString("text")
                                        o.has("content") -> o.optString("content")
                                        o.has("reply") -> o.optString("reply")
                                        else -> ""
                                    }
                                    if (d.isNotEmpty()) {
                                        if (!first) { first = true; main.post { onFirst() } }
                                        sb.append(d)
                                        // one UI update per DELTA_MIN_MS: the proxy sends ~300 deltas a second,
                                        // and a setText + Arabic reshape for each of them puts the main thread
                                        // seconds behind the stream
                                        val now = System.currentTimeMillis()
                                        if (now - lastEmit >= DELTA_MIN_MS) {
                                            lastEmit = now
                                            val snapshot = sb.toString()
                                            main.post { onDelta(snapshot) }
                                        }
                                    }
                                } catch (e: Exception) { }
                            }
                            line = reader.readLine()
                        }
                    } else {
                        val whole = reader.readText()
                        val o = try { JSONObject(whole) } catch (e: Exception) { null }
                        if (o != null) {
                            provider = o.optString("provider")
                            val r = o.optString("reply")
                            if (r.isNotEmpty()) { sb.append(r); main.post { onFirst() }; main.post { onDelta(r) } }
                        }
                    }
                    reader.close()
                    if (sb.toString().trim().isEmpty() && attempt == 1) continue
                    okConn = true
                    val out = sb.toString()
                    main.post { onDelta(out) }
                    main.post { cb(true, out, provider) }
                    return@Thread
                } catch (e: Exception) {
                    if (attempt == 2) { main.post { cb(false, "", provider) }; return@Thread }
                } finally {
                    // a finished response is left alone so HttpURLConnection returns the socket to its pool:
                    // the web page keeps its connection warm, and disconnecting here paid a fresh TLS
                    // handshake on every single message
                    if (!okConn) try { conn?.disconnect() } catch (e: Exception) {}
                }
            }
            main.post { cb(false, "", "") }
        }.start()
    }

    // ---------------- reading his words + the local plan maths ----------------
    private class Tgt(val id: String, val person: String, val amount: Double, val total: Double, val due: String?, val prio: Int)
    private class Plan(val strategy: String, val budget: Double, val firstExtra: Double, val left0: Double,
                       val remaining: Double, val months: Int, val cycleCount: Int, val names: List<String>)
    private class Words(val t: String, val strategy: String?, val budget: Double?, val extra: Double?, val nums: List<Double>)
    private class Reply(val text: String, val advice: String?, val figures: List<String>?, val strategy: String?, val mood: String?, val action: JSONObject? = null, val about: Boolean = false)

    private fun st(): JSONObject = a.state
    private fun onMeList(): List<Tgt> = st().optJSONArray("debts").let { arr ->
        Dm.list(arr).filter { !Dm.settled(it) && it.optString("direction") == "onMe" }
            .map { Tgt(it.optString("id"), it.optString("person"), Dm.remaining(it), Dm.total(it), Dm.due(it), Dm.prio(it)) }
    }
    private fun toMeList(): List<Tgt> = st().optJSONArray("debts").let { arr ->
        Dm.list(arr).filter { !Dm.settled(it) && it.optString("direction") == "toMe" }
            .map { Tgt(it.optString("id"), it.optString("person"), Dm.remaining(it), Dm.total(it), Dm.due(it), Dm.prio(it)) }
    }
    private fun fmtI(n: Double): String = Dm.fmt(Math.round(n).toDouble())
    private fun arMonths(n: Int): String = when { n == 1 -> "شهر واحد"; n == 2 -> "شهرين"; n <= 10 -> "$n شهور"; else -> "$n شهر" }

    private fun orderFor(list: List<Tgt>, strategy: String): List<Tgt> {
        val dueOf = { x: Tgt -> if (x.due.isNullOrEmpty()) Long.MAX_VALUE else Dm.parseD(x.due).toEpochDay() }
        return if (strategy == "highest") list.sortedWith(compareBy({ -it.prio }, { dueOf(it) }, { it.amount }))
        else list.sortedWith(compareBy({ it.amount }, { -it.prio }, { dueOf(it) }))
    }

    private fun computePlan(strategy: String, budget: Double, targets: List<Tgt>, firstExtra: Double): Plan {
        val ordered = orderFor(targets, strategy)
        val bal = DoubleArray(ordered.size) { ordered[it].amount }
        val left0 = bal.sum()
        var extra = Math.max(0.0, Math.min(firstExtra, left0))
        var ex = extra
        for (i in bal.indices) { if (ex <= 0) break; val pay = Math.min(bal[i], ex); bal[i] -= pay; ex -= pay }
        val remaining = Math.max(0.0, left0 - extra)
        val months = if (budget > 0) Math.ceil(remaining / budget).toInt() else 0
        var cycle = 0; var guard = 0
        while (bal.any { it > 0.5 } && guard++ < 600) {
            cycle++
            var avail = budget
            for (i in bal.indices) {
                if (bal[i] <= 0.5) continue
                val pay = Math.min(bal[i], avail)
                if (pay <= 0) break
                bal[i] -= pay; avail -= pay
                if (avail <= 0.5) break
            }
        }
        val names = ordered.map { it.person }.distinct()
        return Plan(strategy, budget, extra, left0, remaining, months, cycle, names)
    }

    private fun figuresFor(r: Plan, figs: List<String>?, extra: Double): JSONArray {
        val want = (if (figs.isNullOrEmpty()) listOf("total", "monthly", "months") else figs).take(3)
        val out = JSONArray()
        for (k in want) {
            when (k) {
                "total" -> out.put(JSONObject().put("n", fmtI(r.left0)).put("l", "المتبقي ج.م"))
                "monthly" -> out.put(JSONObject().put("n", fmtI(r.budget)).put("l", "كل شهر ج.م"))
                "months" -> {
                    val last = r.remaining - r.budget * Math.max(0, r.months - 1)
                    val lbl = when {
                        r.months <= 0 -> "شهور"
                        r.months == 1 -> "شهر"
                        Math.abs(last - r.budget) < 1.0 -> "شهور"
                        else -> "شهور (آخر شهر ${fmtI(last)} ج.م)"
                    }
                    out.put(JSONObject().put("n", r.months.toString()).put("l", lbl))
                }
                "remaining" -> out.put(JSONObject().put("n", fmtI(r.remaining)).put("l", "الباقي ج.م"))
                "extra" -> out.put(JSONObject().put("n", fmtI(extra)).put("l", "الشهر ده ج.م"))
                "after" -> out.put(JSONObject().put("n", fmtI(r.budget)).put("l", "بعد كده ج.م"))
            }
        }
        return out
    }

    private fun planText(r: Plan, lead: Boolean): String {
        val names = r.names
        if (names.size <= 1) return "خلّينا نقسّمه على شهور. لو سدّدت ${fmtI(r.budget)} ج.م كل شهر، تخلص في ${r.months} شهور."
        val head = if (lead) (if (r.strategy == "highest") "هنبدأ بالأعلى فائدة عشان الزيادة بتاكلك أكتر. " else "هنبدأ بالأصغر عشان تقفل ديون أكتر بسرعة. ") else ""
        return head + "الترتيب: " + names.joinToString(" ← ") + ". بـ ${fmtI(r.budget)} ج.م كل شهر تخلص في ${r.months} شهور."
    }

    private fun whatIfText(r: Plan, base: Plan, extra: Double): String {
        val diff = base.months - r.months
        var tail = ""
        if (diff == 1) tail = " تخلص قبل الموعد بشهر."
        else if (diff == 2) tail = " تخلص قبل الموعد بشهرين."
        else if (diff > 2) tail = " تخلص قبل الموعد بـ$diff شهور."
        return "لو دفعت ${fmtI(extra)} ج.م الشهر ده، الباقي ${fmtI(r.remaining)} ج.م يبقى ${r.months} شهور × ${fmtI(r.budget)} ج.م.$tail"
    }

    private fun arDigits(t: String): String {
        val sb = StringBuilder()
        for (c in t) {
            sb.append(when (c) {
                in '\u0660'..'\u0669' -> ('0' + (c - '\u0660'))
                in '\u06F0'..'\u06F9' -> ('0' + (c - '\u06F0'))
                else -> c
            })
        }
        return sb.toString()
    }
    private fun numsIn(t: String): List<Double> =
        Regex("(\\d[\\d,]*)").findAll(t).mapNotNull { it.groupValues[1].replace(",", "").toDoubleOrNull() }.toList()

    private fun parseIntent(text: String): Words {
        val t = arDigits(text)
        var strategy: String? = null
        if (Regex("أصغر|اصغر|الأصغر|الاصغر").containsMatchIn(t)) strategy = "smallest"
        else if (Regex("فايدة|فائدة|أعلى|اعلى|الأعلى|الاعلى").containsMatchIn(t)) strategy = "highest"
        var budget: Double? = null
        Regex("(\\d[\\d,]*)\\s*(?:ج\\.?\\s*م|جنيه)?\\s*(?:كل شهر|في الشهر|بالشهر|للشهر|شهريا|شهريًا|الشهر)").find(t)?.let {
            budget = it.groupValues[1].replace(",", "").toDoubleOrNull()
        }
        var extra: Double? = null
        Regex("(?:دفعت|أدفع|ادفع|سددت|أسدد)\\s*(\\d[\\d,]*)").find(t)?.let {
            extra = it.groupValues[1].replace(",", "").toDoubleOrNull()
        }
        return Words(t, strategy, budget, extra, numsIn(t))
    }
    private fun targetNums(w: Words): List<Double> = w.nums.filter { n -> n != w.budget && n != w.extra }
    private fun pickTargets(nums: List<Double>): List<Tgt> {
        val all = onMeList()
        for (n in nums) {
            val hit = all.filter { Math.abs(it.amount - n) < 1 || Math.abs(it.total - n) < 1 }
            if (hit.isNotEmpty()) return hit
        }
        return all
    }

    private class Local(val text: String, val plan: JSONArray?, val advice: String?)

    private fun localPlan(text: String): Local? {
        val it = parseIntent(text)
        val targets = pickTargets(targetNums(it))
        if (targets.isEmpty()) return null
        val settings = st().optJSONObject("settings") ?: JSONObject().also { st().put("settings", it) }
        val budget = it.budget ?: settings.optDouble("budget", 0.0)
        val strategy = it.strategy ?: settings.optString("strategy", "smallest").ifEmpty { "smallest" }
        if (it.strategy != null) settings.put("strategy", strategy)
        if (it.budget != null) settings.put("budget", it.budget)
        a.save()
        if (budget <= 0) return Local("تمام. قولّي تقدر تدفع كام كل شهر وأنا أحسبلك الخطة بالأرقام.", null, null)
        val base = computePlan(strategy, budget, targets, 0.0)
        val extra = it.extra
        if (extra != null && extra > budget) {
            val res = computePlan(strategy, budget, targets, extra)
            return Local(whatIfText(res, base, extra), figuresFor(res, listOf("extra", "after", "months"), extra),
                "الدفعة الزيادة بتقصّر الخطة، بس خلّي معاك احتياطي للمصاريف.")
        }
        return Local(planText(base, it.strategy != null), figuresFor(base, null, 0.0), null)
    }

    private fun parseReply(raw: String): Reply {
        var text = ""; var advice: String? = null; var figs: List<String>? = null
        var strategy: String? = null; var mood: String? = null; var action: JSONObject? = null
        var body = raw.trim()
        val mm = Regex("^(?:MOOD|mood|المزاج)\\s*[:：]\\s*(neutral|happy|sad|surprised)\\b[ \\t]*(?:\\r?\\n)?").find(body)
        if (mm != null) { mood = mm.groupValues[1].lowercase(); body = body.substring(mm.range.last + 1).trim() }
        val rest = ArrayList<String>()
        for (line in body.split("\n")) {
            val clean = line.trim().trimStart('*', '#', '-', '_', '`', ' ')
            val m = Regex("^\\s*(TEXT|FIGURES|ADVICE|STRATEGY|BUDGET|ACTION)\\s*:\\s*(.*)$", RegexOption.IGNORE_CASE).find(clean)
            if (m == null) { if (line.trim().isNotEmpty()) rest.add(line.trim()); continue }
            val k = m.groupValues[1].uppercase(); val v = m.groupValues[2].trim()
            when (k) {
                "TEXT" -> text = if (text.isEmpty()) v else "$text $v"
                "ADVICE" -> advice = v
                "FIGURES" -> figs = v.split(",", "،", " ").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                "STRATEGY" -> { val s = v.lowercase(); strategy = if (s.contains("smallest")) "smallest" else if (s.contains("highest")) "highest" else null }
                "ACTION" -> action = parseAction(v)
            }
        }
        if (text.isEmpty()) text = rest.joinToString(" ")
        return Reply(text, advice, figs, strategy, mood, action)
    }

    /** Month names in Egyptian Arabic → month number, plus a summary the app computes itself. */
    private fun monthSummary(text: String): String? {
        val months = listOf("يناير" to 1, "فبراير" to 2, "مارس" to 3, "أبريل" to 4, "ابريل" to 4, "مايو" to 5,
            "يونيو" to 6, "يونيه" to 6, "يوليو" to 7, "يوليه" to 7, "أغسطس" to 8, "اغسطس" to 8,
            "سبتمبر" to 9, "أكتوبر" to 10, "اكتوبر" to 10, "نوفمبر" to 11, "ديسمبر" to 12)
        val asks = Regex("لخص|ملخص|كل الديون|ديون شهر|اللي في شهر").containsMatchIn(text)
        if (!asks) return null
        val hit = months.firstOrNull { text.contains(it.first) } ?: return null
        val y = Regex("(20\\d{2})").find(text)?.groupValues?.get(1)?.toInt() ?: java.time.LocalDate.now().year
        val m = hit.second
        val rows = ArrayList<Pair<String, JSONObject>>()
        for (d in Dm.list(st().optJSONArray("debts"))) {
            val due = Dm.due(d); if (due.isEmpty()) continue
            val ld = Dm.parseD(due)
            if (ld.year == y && ld.monthValue == m) rows.add((if (d.optString("direction") == "toMe") "لك" else "عليك") to d)
        }
        if (rows.isEmpty()) return "مفيش ديون مستحقة في ${hit.first} $y."
        val onSum = rows.filter { it.first == "عليك" }.sumOf { Dm.remaining(it.second) }
        val toSum = rows.filter { it.first == "لك" }.sumOf { Dm.remaining(it.second) }
        val sb = StringBuilder("ديون ${hit.first} $y: ${rows.size} دين.\n")
        if (onSum > 0) sb.append("عليك ${Dm.fmt(onSum)} ج.م\n")
        if (toSum > 0) sb.append("لك ${Dm.fmt(toSum)} ج.م\n")
        for ((dir, d) in rows.sortedBy { Dm.due(it.second) }) {
            sb.append("• ${d.optString("person")} — ${Dm.fmt(Dm.remaining(d))} ج.م ($dir) · ${Dm.fmtDate(Dm.due(d))}\n")
        }
        return sb.toString().trim()
    }

    private fun debtSummary(): String {
        val on = onMeList(); val to = toMeList()
        val o = JSONObject()
        o.put("عليا_الاجمالي", Math.round(on.sumOf { it.amount }).toInt())
        o.put("ليا_الاجمالي", Math.round(to.sumOf { it.amount }).toInt())
        // the three numbers the home shows, computed here and nowhere else
        val all = Dm.list(st().optJSONArray("debts")).filter { !Dm.settled(it) }
        o.put("المحل_الاجمالي", Math.round(all.filter { (Dm.catId(it) == "shop") }.sumOf { Dm.remaining(it) }).toInt())
        val da = JSONArray()
        for (d in on) {
            val c = findDebt(d.id)?.optString("cat").orEmpty()
            da.put(JSONObject().put("id", d.id).put("الاسم", d.person).put("الفئة", Dm.catLabel(c))
                .put("الاتجاه", "عليا").put("الأصل", Math.round(d.total).toInt())
                .put("المتبقي", Math.round(d.amount).toInt())
                .put("السداد", if (d.due.isNullOrEmpty()) JSONObject.NULL else d.due).put("الأولوية", d.prio))
        }
        o.put("ديون_عليا", da)
        val la = JSONArray()
        for (d in to) {
            val c = findDebt(d.id)?.optString("cat").orEmpty()
            la.put(JSONObject().put("id", d.id).put("الاسم", d.person).put("الفئة", Dm.catLabel(c))
                .put("الاتجاه", "ليا").put("الأصل", Math.round(d.total).toInt())
                .put("المتبقي", Math.round(d.amount).toInt())
                .put("السداد", if (d.due.isNullOrEmpty()) JSONObject.NULL else d.due).put("الأولوية", d.prio))
        }
        o.put("ديون_ليا", la)
        val coms = JSONArray()
        for (c in Com.list(st()).filter { Com.active(it) }) {
            coms.put(JSONObject().put("id", c.optString("id")).put("الاسم", c.optString("title")).put("النوع", Com.kind(c))
                .put("perMonth", Math.round(Com.perMonth(c)).toInt()).put("next", Com.nextDue(c))
                .put("left", if (Com.kind(c) == "split") Math.round(Com.leftOf(c)).toInt() else JSONObject.NULL)
                .put("monthsLeft", if (Com.kind(c) == "split") Com.monthsLeftOf(c) else JSONObject.NULL))
        }
        o.put("الالتزامات", JSONObject().put("الشهري_الاجمالي", Math.round(Com.monthlyTotal(st())).toInt()).put("العناصر", coms))
        val b = st().optJSONObject("settings")?.optDouble("budget", 0.0) ?: 0.0
        o.put("ميزانية_الشهر", if (b > 0) Math.round(b).toInt() else JSONObject.NULL)
        o.put("النهاردة", Dm.todayStr())
        return o.toString()
    }

    private fun sysPrompt(): String {
        val identity = "انت «الشبح»، الشخصية الكارتونية بتاعة تطبيق «ديوني»، وصاحبه تامر مطوّر بيبني تطبيقات ومواقع. " +
            "بتتكلم مصري عامي، ودود وخفيف الدم، ومختصر في الكلام العادي. " +
            "أول سطر في ردك يكون المزاج لوحده بالشكل ده بالظبط: MOOD: neutral أو MOOD: happy، وبعد السطر ده الرد نفسه. " +
            "happy بس لو الرد إيجابي أو مضحك أو مشجّع، وأي حاجة تانية (زعل، قلق، مفاجأة) تبقى neutral. " +
            "لو حد سأل مين عملك أو مين المطوّر، الإجابة: المبرمج تامر محمد صالح، المعروف بـ«توم». متخترعش اسم تاني أبدًا. " +
            "ولو سأل عن لينكاته، قول إن اللينكات تحت في الكارت اللي هيظهرلك."
        return identity + "\n" +
            "قاعدة صارمة: انت مش بتحسب أرقام ولا بتقسم شهور ولا بتكتب أي مبلغ. التطبيق هو اللي بيحسب كل رقم.\n" +
            "بس التسجيل مش حساب: لو المستخدم طلب تسجيل دين جديد، أو تعديل دين، أو مسحه، أو سداده، ده مش ممنوع عليك. " +
            "إنت اللي بتقترح العملية في سطر ACTION، والتطبيق بيعرضها عليه وينفّذها لما يدوس تأكيد.\n" +
            "ممنوع تمامًا تقول له «افتح التطبيق ودوس على زرار الإضافة» أو «سجّله بنفسك» — ده شغل التطبيق وإحنا اللي بنعمله.\n" +
            "ديون المستخدم الحقيقية على الجهاز (JSON — دي الأرقام الوحيدة المسموح تستخدمها):\n" + debtSummary() + "\n\n" +
            "لو سأل عن اللي عليه، أو عن دين معين، أو مين، أو كام فاضل، أو إمتى الموعد: جاوب من البلوك ده بالظبط. ممنوع تخترع أي رقم.\n" +
            "شكل ردك ثابت، سطر لكل حاجة، وبالترتيب ده:\n" +
            "TEXT: جملة أو جملتين شرح بالعامية، من غير أي رقم محسوب.\n" +
            "FIGURES: total,monthly,months   (اختياري، اختار من: total المتبقي، monthly كل شهر، months عدد الشهور، remaining الباقي، extra الشهر ده، after بعد كده. اختار ٣ بحد أقصى وبالترتيب اللي تحبه. من غير أي أرقام.)\n" +
            "ADVICE: سطر نصيحة واحد بكلام عادي.\n" +
            "STRATEGY: smallest أو highest   (لو فيه خطة سداد)\n" +
            "BUDGET: رقم   (لو المستخدم ذكر مبلغ شهري)\n\n" +
            "الترتيبين: smallest = أصغر مبلغ الأول (تقفل ديون أكتر بسرعة)، highest = أعلى فائدة/زيادة الأول.\n" +
            "لو السؤال مش عن خطة سداد: اكتب TEXT و ADVICE بس، وسيب FIGURES و STRATEGY بعيد خالص.\n" +
            "لو سأل عن إجمالي اللي عليه أو اللي ليه: اكتب TEXT و FIGURES: total,toMe، من غير أي رقم في TEXT.\n\n" +
            "عبارة ثابتة: أي سؤال عن اللي عملك أو طوّرك أو صاحب التطبيق أو مين وراه، ردك لازم يحتوي على العبارة «اللي طورني» " +
            "بالظبط (مثال: «اللي طورني تامر محمد صالح، المعروف بـتوم»). العبارة دي هي اللي بتطلّع كارت اللينكات، فمتغيّرهاش " +
            "ومتترجمهاش ومتكتبهاش بصيغة تانية.\n" +
            "الباقي في الرد يفضل طبيعي ومتنوع زي أي رد تاني: متخليش الرد كله قالب واحد، العبارة بس هي الثابتة.\n" +
            "ولو السؤال مش عنك ولا عن مطوّرك، متكتبش العبارة خالص.\n\n" +
            "شرح مفاتيح البيانات اللي بتوصلك في رسالة system (اقراها بالعربي ده مش إنجليزي):\n" +
            "عليا_الاجمالي = إجمالي اللي عليه أنا. ليا_الاجمالي = إجمالي اللي ليا عند الناس. المحل_الاجمالي = إجمالي ديون المحل.\n" +
            "ديون_عليا = قايمة الديون اللي عليا. ديون_ليا = قايمة اللي ليا. الالتزامات = الالتزامات الشهرية (الشهري_الاجمالي مجموعها).\n" +
            "ميزانية_الشهر = اللي بقدر أدفعه كل شهر. النهاردة = تاريخ اليوم.\n" +
            "في كل دين: الاسم، الفئة، الاتجاه (عليا أو ليا)، الأصل، المتبقي، السداد، الأولوية، وid.\n" +
            "أمثلة:\n" +
            "لو سأل: «ليا كام؟» → الرقم من ليا_الاجمالي. لو سأل: «عليا كام؟» → من عليا_الاجمالي.\n" +
            "لو سأل: «ديون المحل كام؟» → من المحل_الاجمالي، أو اجمع المتبقي في الصفوف اللي الفئة بتاعتها محل.\n" +
            "لو سأل عن شهر معين، الأرقام هتوصلك جاهزة من التطبيق في رسالة system؛ إنت بس تصيغها.\n" +
            "كلمة total في FIGURES معناها الإجمالي اللي المستخدم سأل عنه في السؤال ده، مش دايماً عليا.\n\n" +
            "ACTION — سطر واحد في آخر الرد، ومطلوب إلزامي لو المستخدم طلب تسجيل أو تعديل أو مسح أو سداد دين. " +
            "لو طلب حاجة زي كده وانت مبعتش ACTION، الطلب ده ضاع.\n" +
            "ACTION: {\"op\":\"add|edit|delete|settle\",\"id\":\"معرف الدين من البيانات اللي فوق\",\"person\":\"الاسم\",\"amount\":0,\"due\":\"YYYY-MM-DD\",\"prio\":0,\"direction\":\"onMe|toMe\",\"note\":\"\"}\n" +
            "كل حقل مش لازم تكتبه سيبه برة. add مش محتاج id. edit و delete و settle لازم يكون فيهم id موجود في البيانات اللي فوق بالظبط — لو مش متأكد من الـid متكتبش ACTION خالص.\n" +
            "إنت مش بتنفّذ حاجة: التطبيق بيعرض للمستخدم اللي هيتعمل ويستنى تأكيده. متكتبش في TEXT إنك عملت حاجة قبل التأكيد.\n" +
            "أمثلة على اللي مطلوب منك:\n" +
            "المستخدم: «سجل دين 500 على محمد» → ACTION: {\"op\":\"add\",\"person\":\"محمد\",\"amount\":500,\"direction\":\"onMe\"}\n" +
            "المستخدم: «محمد دفع 200» → ACTION: {\"op\":\"settle\",\"id\":\"id محمد من البيانات\"}\n" +
            "المستخدم: «امسح دين الصيدلية» → ACTION: {\"op\":\"delete\",\"id\":\"id الصيدلية من البيانات\"}\n" +
            "أي رقم في ACTION لازم يكون زي ما المستخدم قاله أو من البيانات، وإنت مش بتحسب إجمالي ولا خطط.\n" +
            "لو المستخدم سأل عن ملخص شهر معين، التطبيق هو اللي هيبعتلك الأرقام في رسالة system، وإنت بس تصيغها.\n\n" +
            "تنسيق صارم للرد (مهم جدًا، التطبيق بيقرا الرد سطر سطر):\n" +
            "ممنوع أي نجوم أو ** أو # أو أي تنسيق ماركداون، وممنوع تكتب ACTION جوه جملة.\n" +
            "سطر ACTION لازم يبدأ بالحرف ACTION بعديه نقطتين مباشرة، وبعده JSON صحيح على سطر واحد، بالشكل ده بالظبط:\n" +
            "ACTION: {\"op\":\"add\",\"person\":\"محمد\",\"amount\":500,\"direction\":\"onMe\"}\n" +
            "في ACTION استخدم المفاتيح الإنجليزية دي بالظبط: op, id, person, amount, direction, due, prio, note. " +
            "ممنوع تستخدم المفاتيح العربية (الاسم، المبلغ، الاتجاه) جوه ACTION.\n" +
            "القيم المسموحة لـ op: add, edit, delete, deleteMany, settle, ask. ولو مش قادر تكتب JSON صحيح، متكتبش سطر ACTION خالص.\n" +
            "الحذف الجماعي: لو المستخدم طلب مسح مجموعة، اكتب op بـ deleteMany وحط النطاق في where، والتطبيق هو اللي هيجيب الديون ويوريهاله قبل ما يمسح:\n" +
            "ACTION: {\"op\":\"deleteMany\",\"where\":{\"cat\":\"shop\"}}   ← كل ديون المحل\n" +
            "ACTION: {\"op\":\"deleteMany\",\"where\":{\"person\":\"علي زكريا\"}}   ← كل ديون شخص واحد\n" +
            "ACTION: {\"op\":\"deleteMany\",\"where\":{\"direction\":\"onMe\"}}   ← كل اللي عليه\n" +
            "ACTION: {\"op\":\"deleteMany\",\"where\":{\"vlate\":true}}   ← كل المتأخر جدًا\n" +
            "المفاتيح المسموحة جوه where: cat (shop أو mobile أو person أو teacher أو tire أو market أو baker)، person، direction، vlate، settled.\n" +
            "ممنوع تمامًا تكتب deleteMany من غير where محدد، وممنوع تحط قايمة ids من عندك.\n" +
            "لو الطلب مش واضح — «امسحهم»، «امسح الكل»، «شيل الديون دي» من غير ما يقول أي ديون — اكتب ACTION: {\"op\":\"ask\"} " +
            "وفي TEXT اسأله يحدد: اسم الشخص، ولا المحل، ولا اللي عليه، ولا المتأخر جدًا. متخمنش النطاق أبدًا: مسح الدين الغلط أسوأ من إنك تسأل.\n" +
            "ونفس الكلام لو المسح لدين واحد والاسم مش موجود في البيانات: ask، مش delete.\n" +
            "لو مفيش عملية مطلوبة، متكتبش سطر ACTION خالص."
    }

    fun onResume() {
        val k = if (gState == "happy") "happy" else "neutral"
        if (prepared.contains(k)) safeStart(mps[k])
    }
    fun onPause() {
        safePause(mps["neutral"])
        safePause(mps["happy"])
        safePause(mps["bridge"])
        safePause(mps["bridgeR"])
        if (dictating) stopDictation()
    }
    fun release() {
        stopTypingAnims()
        main.removeCallbacksAndMessages(null)
        prepared.clear()
        attachedSurf.clear()
        for (mp in mps.values) {
            try { mp.setSurface(null) } catch (_: Exception) {}
            try { mp.release() } catch (_: Exception) {}
        }
        mps.clear()
        for (sf in surfs.values) { try { sf.release() } catch (_: Exception) {} }
        surfs.clear()
    }
}
