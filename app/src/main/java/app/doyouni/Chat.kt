package app.doyouni

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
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
        const val RC_MIC = 21
        // clip timing constants, same as the web build
        const val G_BLINK = 1333.0; const val G_BLINK_END = 1417.0
        const val G_HAPPY_START = 2416; const val G_NEUTRAL_START = 1416
        const val FIRST_TOKEN_MS = 2500
        const val TOTAL_MS = 90000
    }
    private val ui = a.ui
    private val main = Handler(Looper.getMainLooper())
    val view: FrameLayout
    private lateinit var stage: FrameLayout
    private lateinit var bubbleBody: TextView
    private lateinit var thread: LinearLayout
    private lateinit var threadScroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: FrameLayout
    private lateinit var typingCard: View
    private var backBtn: View? = null
    private val vids = LinkedHashMap<String, TextureView>()
    private val mps = LinkedHashMap<String, MediaPlayer>()
    private var gState = "neutral"; private var gBusy = false; private var gPending: String? = null
    private var chat: JSONArray = JSONArray()
    private var busy = false
    private var recognizer: SpeechRecognizer? = null
    private var dictating = false          // long-listening: tap once, keeps writing into the input, tap again to stop
    private var dictBase = ""              // what was already in the box before dictation started
    private var dictFinal = ""             // the committed phrases so far
    private val dictPhrases = ArrayList<String>()   // each phrase lands once, even after a restart
    private var netFails = 0
    private val surfs = LinkedHashMap<String, Surface>()

    init {
        view = FrameLayout(a).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL; setBackgroundColor(C.bg) }
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        col.addView(buildStage(), LinearLayout.LayoutParams(MATCH, ui.u(337)))
        thread = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(ui.u(15.6), ui.u(12.1), ui.u(15.6), ui.u(12.1)) }
        threadScroll = ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(thread, FrameLayout.LayoutParams(MATCH, WRAP)) }
        col.addView(threadScroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        col.addView(buildComposer(), LinearLayout.LayoutParams(MATCH, WRAP))
        view.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        backBtn?.bringToFront()
        loadChat(); renderThread(); idleBubble()
    }

    // ---------------- ghost stage ----------------
    private fun buildStage(): View {
        stage = FrameLayout(a).apply { clipChildren = false }
        val vidBox = SquareBox(a)
        for ((key, asset) in listOf("neutral" to "ghost/ghost-neutral.mp4", "happy" to "ghost/ghost-happy.mp4",
                "bridge" to "ghost/flash-cross-bridge.mp4", "bridgeR" to "ghost/flash-cross-bridge-reverse.mp4")) {
            val tv = TextureView(a)
            vids[key] = tv
            tv.alpha = if (key == "neutral") 1f else 0f
            tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                    try { val sf = Surface(st); surfs[key] = sf; mps[key]?.setSurface(sf) } catch (e: Exception) {}
                }
                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
            vidBox.addView(tv, FrameLayout.LayoutParams(MATCH, MATCH))
            try {
                val afd = a.assets.openFd(asset)
                val mp = MediaPlayer()
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length); afd.close()
                mp.isLooping = key == "neutral" || key == "happy"
                mp.setVolume(0f, 0f)
                mp.prepare()
                mps[key] = mp
                if (key == "neutral") { mp.start() }
            } catch (e: Exception) { }
        }
        stage.addView(vidBox, FrameLayout.LayoutParams(MATCH, MATCH).apply { marginStart = ui.u(11); marginEnd = ui.u(11) })
        val bub = ui.vbox().apply {
            background = ui.shape(C.white, 19.9f); elevation = ui.dp(4).toFloat()
            setPadding(ui.u(17.3), ui.u(12.1), ui.u(17.3), ui.u(14.2))
            addView(ui.tv("الشبح", ui.usp(11.44f), 500, C.muted))
            bubbleBody = ui.tv("قول لي أي حاجة عن ديونك.", ui.usp(16.29f), 500, C.body2).apply { setLineSpacing(0f, 1.75f) }
            addView(bubbleBody, ui.lp(t = 2))
        }
        val back = FrameLayout(a).apply {
            background = ui.shape(C.white, 99f); elevation = ui.dp(3).toFloat(); contentDescription = "رجوع"
            addView(ui.icon("chev", 17.3f, C.navy), FrameLayout.LayoutParams(ui.u(17.3), ui.u(17.3), Gravity.CENTER))
        }
        ui.click(back, 0.9f) { a.showHomeFromChat() }
        backBtn = back
        view.addView(back, FrameLayout.LayoutParams(ui.u(41.6), ui.u(41.6), Gravity.TOP or Gravity.RIGHT).apply { topMargin = ui.u(16.5); marginEnd = ui.u(19.9) })
        stage.setOnLongClickListener {
            dbg = true
            if (gState == "happy") { gBusy = false; gPending = null; gState = "neutral"; showNeutral() }
            else { gBusy = false; gPending = null; gState = "happy"; showHappy() }
            main.postDelayed({ toast(clipReport()) }, 600)
            true
        }
        stage.addView(bub, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply {
            marginStart = ui.u(18.4); marginEnd = ui.u(18.4); bottomMargin = ui.dp(2)
        })
        return stage
    }

    /** While he types, the ghost hero folds away so the messages take the full height. */
    private fun heroVisible(show: Boolean) {
        stage.visibility = if (show) View.VISIBLE else View.GONE
        // with the hero folded the thread reaches the top, so it needs room for the back circle
        threadScroll.setPadding(0, if (show) 0 else ui.u(58), 0, 0)
        main.postDelayed({ threadScroll.fullScroll(View.FOCUS_DOWN) }, 60)
    }

    private fun idleBubble() { bubbleBody.text = "قول لي أي حاجة عن ديونك."; bubbleBody.setTextColor(0xFF5C6875.toInt()) }
    private fun sayBubble(t: String, soft: Boolean = true) {
        bubbleBody.text = t
        bubbleBody.setTextColor(if (soft) 0xFF5C6875.toInt() else C.navy)
    }

    private fun ghostTo(state: String) {
        if (state == gState) return
        if (gBusy) { gPending = state; return }
        gBusy = true
        val n = vids["neutral"]; val h = vids["happy"]
        if (state == "happy") {
            waitBlink {
                val br = mps["bridge"]
                if (br == null) { showHappy(); return@waitBlink }
                vids["bridge"]?.alpha = 1f
                try { br.seekTo(0); br.start() } catch (e: Exception) { showHappy() }
                watchEnd(br) { vids["bridge"]?.alpha = 0f; showHappy() }
            }
        } else {
            val br = mps["bridgeR"]
            if (br == null) { showNeutral(); return }
            vids["bridgeR"]?.alpha = 1f
            try { br.seekTo(0); br.start() } catch (e: Exception) { showNeutral() }
            watchEnd(br) { vids["bridgeR"]?.alpha = 0f; showNeutral() }
        }
        gState = state
    }
    private fun done() {
        gBusy = false
        val p = gPending; gPending = null
        if (p != null) ghostTo(p)
    }
    private fun showHappy() {
        vids["neutral"]?.alpha = 0f; vids["happy"]?.alpha = 1f
        try { mps["neutral"]?.pause() } catch (e: Exception) {}
        playFrom("happy", G_HAPPY_START)
        done()
    }
    private fun showNeutral() {
        vids["happy"]?.alpha = 0f; vids["neutral"]?.alpha = 1f
        try { mps["happy"]?.pause() } catch (e: Exception) {}
        playFrom("neutral", G_NEUTRAL_START)
        done()
    }

    /** The clip's surface can go missing (a TextureView that was hidden, a player that was primed before
     *  its surface existed). Re-attach it, play, and if the player still reports not-playing, rebuild it once. */
    private fun ensureSurface(key: String) {
        val mp = mps[key] ?: return
        val tv = vids[key] ?: return
        val sf = surfs[key]
        if (sf != null && sf.isValid) { try { mp.setSurface(sf) } catch (e: Exception) {} }
        else if (tv.isAvailable) {
            try { val s = Surface(tv.surfaceTexture); surfs[key] = s; mp.setSurface(s) } catch (e: Exception) {}
        }
    }
    private fun rebuildClip(key: String) {
        val asset = when (key) {
            "happy" -> "ghost/ghost-happy.mp4"; "neutral" -> "ghost/ghost-neutral.mp4"
            "bridge" -> "ghost/flash-cross-bridge.mp4"; else -> "ghost/flash-cross-bridge-reverse.mp4"
        }
        try { mps[key]?.release() } catch (e: Exception) {}
        try {
            val afd = a.assets.openFd(asset)
            val mp = MediaPlayer()
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length); afd.close()
            mp.isLooping = key == "neutral" || key == "happy"
            mp.setVolume(0f, 0f)
            mp.prepare()
            mps[key] = mp
            ensureSurface(key)
        } catch (e: Exception) {}
    }
    private fun playFrom(key: String, start: Int) {
        ensureSurface(key)
        try { mps[key]?.seekTo(start); mps[key]?.start() } catch (e: Exception) {}
        main.postDelayed({
            if (!isPlaying(key)) {
                rebuildClip(key)
                try { mps[key]?.seekTo(start); mps[key]?.start() } catch (e: Exception) {}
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

    // ---------------- composer + voice ----------------
    private fun buildComposer(): View {
        val row = ui.hbox().apply {
            background = ui.shape(C.bg, 0f)
            setPadding(ui.u(15.6), ui.u(9.5), ui.u(15.6), ui.u(9.5))
        }
        input = EditText(a).apply {
            hint = "اكتب رسالتك..."; setHintTextColor(C.muted)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, ui.usp(14.9f)); typeface = ui.face(500); setTextColor(C.ink)
            background = ui.shape(C.white, 22.5f, C.border, 1f)
            setPadding(ui.u(15.6), ui.u(9.5), ui.u(15.6), ui.u(9.5)); includeFontPadding = false
            textDirection = View.TEXT_DIRECTION_RTL; gravity = Gravity.CENTER_VERTICAL or Gravity.START
            imeOptions = EditorInfo.IME_ACTION_SEND
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val has = !s.isNullOrBlank()
                    if (!dictating) sendIcon.setImageResource(if (has) R.drawable.ic_send else R.drawable.ic_mic)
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
                if (has) { heroVisible(false); main.postDelayed({ threadScroll.fullScroll(View.FOCUS_DOWN) }, 250) }
                else heroVisible(true)
            }
        }
        sendIcon = ImageView(a).apply { setImageResource(R.drawable.ic_mic); setColorFilter(C.white) }
        sendBtn = FrameLayout(a).apply {
            background = ui.shape(C.navy, 99f)
            addView(sendIcon, FrameLayout.LayoutParams(ui.u(19.9), ui.u(19.9), Gravity.CENTER))
        }
        ui.click(sendBtn, 0.92f) { onSendButton() }
        row.addView(input, LinearLayout.LayoutParams(0, ui.u(45), 1f))
        row.addView(sendBtn, LinearLayout.LayoutParams(ui.u(45), ui.u(45)).apply { marginStart = ui.u(8.7) })
        return row
    }
    private lateinit var sendIcon: ImageView

    private fun onSendButton() {
        if (dictating) { stopDictation(); return }
        val txt = input.text.toString().trim()
        if (txt.isEmpty()) { startVoice(); return }
        input.setText("")
        send(txt)
    }

    private val recListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { if (dictating) sayBubble("بسمعك... اتكلم براحتك", false) }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onError(error: Int) {
            if (!dictating) return
            if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) {
                netFails++
                if (netFails >= 2) { stopDictation(); toast("التحويل الصوتي محتاج إنترنت أو حزمة اللغة العربية متحمّلة على الجهاز"); return }
            }
            val wait = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SERVER -> 350L
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> 900L
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 900L
                else -> -1L
            }
            if (wait < 0) { stopDictation(); toast("مش قادر أسمع، جرّب تاني") }
            else main.postDelayed({ if (dictating) listenOnce() }, wait)
        }
        override fun onResults(results: Bundle?) {
            if (!dictating) return
            val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            netFails = 0
            if (t.isNotEmpty() && dictPhrases.lastOrNull() != t && !dictFinal.endsWith(t)) {
                dictPhrases.add(t)
                dictFinal = dictPhrases.joinToString(" ")
                input.setText(dictated(dictFinal)); input.setSelection(input.text.length)
            }
            // a restart too soon makes the service hand back the same phrase again
            main.postDelayed({ if (dictating) listenOnce() }, 420)
        }
        override fun onPartialResults(partialResults: Bundle?) {
            if (!dictating) return
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            if (t.isNotEmpty()) {
                input.setText(dictated(t)); input.setSelection(input.text.length)
                sayBubble(t, false)
            }
        }
    }

    /** what the box shows while dictating: what he typed before, then every phrase committed so far, then the live one */
    private fun dictated(partial: String = ""): String =
        listOf(dictBase, dictFinal, partial).filter { it.isNotBlank() }.joinToString(" ")

    private fun listenOnce() {
        if (!dictating) return
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 4000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1500L)
            // on-device Arabic pack when the phone has one; the service still uses the network when it does not
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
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
        dictating = true; dictBase = input.text.toString().trim(); dictFinal = ""; dictPhrases.clear(); netFails = 0
        sendIcon.setImageResource(R.drawable.ic_stop)
        sayBubble("بسمعك... اتكلم براحتك ودوس المايك تاني لما تخلص", false)
        listenOnce()
    }

    /** Tap the mic again: stop listening, keep every phrase in the box. Nothing is sent from here. */
    private fun stopDictation() {
        dictating = false
        try { recognizer?.stopListening() } catch (e: Exception) {}
        try { recognizer?.cancel() } catch (e: Exception) {}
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

    private fun renderThread() {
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

    private fun bubbleView(m: JSONObject): View {
        val me = m.optString("role") == "me"
        val wrap = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (me) Gravity.END else Gravity.START
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = ui.dp(10) }
        }
        val card = ui.vbox().apply {
            background = ui.shape(if (me) C.navy else C.white, 19.9f)
            if (!me) elevation = ui.dp(2).toFloat()
            setPadding(ui.u(16.46), ui.u(10.4), ui.u(16.46), ui.u(11.8))
        }
        val soft = m.optBoolean("soft", false)
        card.addView(ui.tv(m.optString("text"), ui.usp(15.6f), 500, if (me) C.white else if (soft) C.body2 else C.ink)
            .apply { setLineSpacing(0f, 1.72f) })
        val plan = m.optJSONArray("plan")
        if (plan != null && plan.length() > 0) card.addView(planCard(plan), ui.lp(t = 9))
        val advice = m.optString("advice")
        if (advice.isNotEmpty()) card.addView(ui.tv(advice, ui.usp(12.1f), 500, if (me) 0xFFD7DCEF.toInt() else C.body2)
            .apply { setLineSpacing(0f, 1.75f) }, ui.lp(t = 8))
        if (m.optBoolean("links", false)) card.addView(linksCard(), ui.lp(t = 8))
        wrap.addView(card, LinearLayout.LayoutParams(WRAP, WRAP).apply { if (me) gravity = Gravity.END })
        wrap.addView(ui.tv(clock(m.optLong("ts", System.currentTimeMillis())), ui.usp(10.4f), 500, C.muted), ui.lp(t = 3))
        return wrap
    }

    private fun planCard(plan: JSONArray): View {
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ui.shape(C.field, 13.9f, C.line, 1f)
            setPadding(ui.dp(6), ui.dp(9), ui.dp(6), ui.dp(9))
        }
        for (i in 0 until plan.length()) {
            val p = plan.optJSONObject(i) ?: continue
            val cell = ui.vbox().apply {
                gravity = Gravity.CENTER
                addView(ui.tv(p.optString("n"), ui.usp(12.8f), 700, C.ink).apply { gravity = Gravity.CENTER })
                addView(ui.tv(p.optString("l"), ui.usp(9f), 500, C.muted).apply { gravity = Gravity.CENTER }, ui.lp(t = 3))
            }
            if (i > 0) {
                val sep = View(a).apply { setBackgroundColor(0xFFDCE3EC.toInt()) }
                row.addView(sep, LinearLayout.LayoutParams(ui.dp(1), MATCH).apply { topMargin = ui.dp(2); bottomMargin = ui.dp(2) })
            }
            row.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        return row
    }

    private fun linksCard(): View {
        val box = ui.vbox()
        val links = listOf("البورتفوليو" to "https://tamer.is-a.dev/", "جيتهاب" to "https://github.com/Tomdev920", "صفحة التطبيقات" to "https://tomdev920.github.io/tamer-apps/")
        for ((label, url) in links) {
            val b = ui.hbox().apply {
                background = ui.shape(C.navy2, 20f); setPadding(ui.dp(12), ui.dp(9), ui.dp(12), ui.dp(9))
                layoutParams = ui.lp(b = 6)
                addView(ui.tv(label, 12.5f, 700, C.white), LinearLayout.LayoutParams(0, WRAP, 1f))
                addView(ui.tv("↗", 12.5f, 900, C.white))
            }
            ui.click(b, 0.97f) { try { a.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) } catch (e: Exception) {} }
            box.addView(b)
        }
        return box
    }

    private fun typingView(): View {
        val wrap = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = ui.dp(10) }
        }
        val card = ui.hbox().apply {
            background = ui.shape(C.white, 20f); elevation = ui.dp(2).toFloat()
            setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
        }
        card.addView(ui.tv("• • •", ui.usp(15.6f), 900, 0xFFB7C3CE.toInt()))
        wrap.addView(card, LinearLayout.LayoutParams(WRAP, WRAP))
        return wrap
    }

    // ---------------- send ----------------
    var lastFirstTokenMs = 0L; var lastTotalMs = 0L; var lastProvider = ""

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
        val local = if (wantsPlan && (it.strategy != null || it.extra != null || it.budget != null)) localPlan(t) else null
        if (local != null) { pushBot(local.text, local.plan, local.advice); return }

        busy = true; renderThread()
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", sysPrompt()))
        val from = Math.max(0, chat.length() - 13)
        for (i in from until chat.length()) {
            val m = chat.optJSONObject(i) ?: continue
            msgs.put(JSONObject().put("role", if (m.optString("role") == "me") "user" else "assistant").put("content", m.optString("text")))
        }
        val withLinks = Regex("مين\\s*(اللي\\s*)?(عملك|عملها|عامل|مطور|مبرمج)|مين\\s*توم|مين\\s*هو\\s*توم|لينك|لينكات|روابط|حسابك|بورتفوليو|جيتهاب|github|portfolio", RegexOption.IGNORE_CASE).containsMatchIn(t)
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
                pushBot(parsed.text + extraAsk, plan, parsed.advice, withLinks, parsed.mood == "happy")
            } else {
                pushBot("مش قادر أوصل للرد دلوقتي. جرّب تاني كمان شوية.", null, null, false, false, soft = true, err = true)
            }
        }
    }

    private fun pushBot(text: String, plan: JSONArray?, advice: String?, links: Boolean = false, happy: Boolean = true,
                        soft: Boolean = false, err: Boolean = false) {
        val m = JSONObject().put("role", "bot").put("text", text).put("ts", System.currentTimeMillis())
        if (plan != null) m.put("plan", plan)
        if (!advice.isNullOrEmpty()) m.put("advice", advice)
        if (links) m.put("links", true)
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
                val watchdogFired = AtomicBoolean(false)
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL(PROXY).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"; connectTimeout = 8000; readTimeout = TOTAL_MS
                        doOutput = true; setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("Accept", "text/event-stream, application/json")
                    }
                    val body = JSONObject().put("messages", messages).put("stream", true).toString()
                    conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    if (code < 200 || code >= 300) throw RuntimeException("http_$code")
                    val ctype = conn.contentType ?: ""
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
                                        val snapshot = sb.toString()
                                        main.post { onDelta(snapshot) }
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
                    val out = sb.toString()
                    main.post { cb(true, out, provider) }
                    return@Thread
                } catch (e: Exception) {
                    if (attempt == 2) { main.post { cb(false, "", provider) }; return@Thread }
                } finally {
                    try { conn?.disconnect() } catch (e: Exception) {}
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
    private class Reply(val text: String, val advice: String?, val figures: List<String>?, val strategy: String?, val mood: String?)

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
                "months" -> out.put(JSONObject().put("n", r.months.toString()).put("l", if (r.months == 1) "شهر" else "شهور"))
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
        var strategy: String? = null; var mood: String? = null
        var body = raw.trim()
        val mm = Regex("^(?:MOOD|mood|المزاج)\\s*[:：]\\s*(neutral|happy|sad|surprised)\\b[ \\t]*(?:\\r?\\n)?").find(body)
        if (mm != null) { mood = mm.groupValues[1].lowercase(); body = body.substring(mm.range.last + 1).trim() }
        val rest = ArrayList<String>()
        for (line in body.split("\n")) {
            val m = Regex("^\\s*(TEXT|FIGURES|ADVICE|STRATEGY|BUDGET)\\s*:\\s*(.*)$", RegexOption.IGNORE_CASE).find(line)
            if (m == null) { if (line.trim().isNotEmpty()) rest.add(line.trim()); continue }
            val k = m.groupValues[1].uppercase(); val v = m.groupValues[2].trim()
            when (k) {
                "TEXT" -> text = if (text.isEmpty()) v else "$text $v"
                "ADVICE" -> advice = v
                "FIGURES" -> figs = v.split(",", "،", " ").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                "STRATEGY" -> { val s = v.lowercase(); strategy = if (s.contains("smallest")) "smallest" else if (s.contains("highest")) "highest" else null }
            }
        }
        if (text.isEmpty()) text = rest.joinToString(" ")
        return Reply(text, advice, figs, strategy, mood)
    }

    private fun debtSummary(): String {
        val on = onMeList(); val to = toMeList()
        val o = JSONObject()
        o.put("owedTotal", Math.round(on.sumOf { it.amount }).toInt())
        o.put("lentTotal", Math.round(to.sumOf { it.amount }).toInt())
        val da = JSONArray()
        for (d in on) da.put(JSONObject().put("n", d.person).put("orig", Math.round(d.total).toInt())
            .put("left", Math.round(d.amount).toInt()).put("due", if (d.due.isNullOrEmpty()) JSONObject.NULL else d.due).put("prio", d.prio))
        o.put("debts", da)
        val la = JSONArray()
        for (d in to) la.put(JSONObject().put("n", d.person).put("orig", Math.round(d.total).toInt())
            .put("left", Math.round(d.amount).toInt()).put("due", if (d.due.isNullOrEmpty()) JSONObject.NULL else d.due).put("prio", d.prio))
        o.put("lent", la)
        val coms = JSONArray()
        for (c in Com.list(st()).filter { Com.active(it) }) {
            coms.put(JSONObject().put("n", c.optString("title")).put("kind", Com.kind(c))
                .put("perMonth", Math.round(Com.perMonth(c)).toInt()).put("next", Com.nextDue(c))
                .put("left", if (Com.kind(c) == "split") Math.round(Com.leftOf(c)).toInt() else JSONObject.NULL)
                .put("monthsLeft", if (Com.kind(c) == "split") Com.monthsLeftOf(c) else JSONObject.NULL))
        }
        o.put("commitments", JSONObject().put("monthlyTotal", Math.round(Com.monthlyTotal(st())).toInt()).put("items", coms))
        val b = st().optJSONObject("settings")?.optDouble("budget", 0.0) ?: 0.0
        o.put("monthlyBudget", if (b > 0) Math.round(b).toInt() else JSONObject.NULL)
        o.put("today", Dm.todayStr())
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
            "لو سأل عن إجمالي اللي عليه أو اللي ليه: اكتب TEXT و FIGURES: total,toMe، من غير أي رقم في TEXT."
    }

    fun onResume() { try { mps["neutral"]?.start() } catch (e: Exception) {} }
    fun onPause() {
        try { mps["neutral"]?.pause(); mps["happy"]?.pause() } catch (e: Exception) {}
        if (dictating) stopDictation()
    }
    fun release() { for (mp in mps.values) { try { mp.release() } catch (e: Exception) {} }; mps.clear() }
}
