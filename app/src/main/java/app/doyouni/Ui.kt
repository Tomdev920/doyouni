package app.doyouni

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.*
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.*
import android.widget.*
import kotlin.math.max
import kotlin.math.roundToInt

object C {
    // Exact CSS :root tokens from the web design
    const val bg = 0xFFF0F4F8.toInt()
    const val white = 0xFFFFFFFF.toInt()        // --card
    const val ink = 0xFF1F2933.toInt()          // --ink
    const val navy = 0xFF3D5A78.toInt()         // --navy
    const val navy2 = 0xFF47627F.toInt()        // --navy-2
    const val muted = 0xFF93A0AC.toInt()        // --muted
    const val label = 0xFF8A97A5.toInt()        // --label
    const val body2 = 0xFF5C6875.toInt()        // --body-2
    const val line = 0xFFD9E0E7.toInt()         // --line
    const val border = 0xFFD3DCE4.toInt()       // --border
    const val fieldBorder = 0xFFE4EAF0.toInt()  // --field-border
    const val noteBorder = 0xFFE1E8EF.toInt()   // --note-border
    const val field = 0xFFF7FAFD.toInt()        // --field
    const val soft = 0xFFF4F7FA.toInt()         // --soft
    const val brown = 0xFF6B4226.toInt()        // --brown
    const val brownBg = 0xFFF5E9DE.toInt()      // --brown-bg
    const val green = 0xFF2FB57C.toInt()        // --green
    const val greenBg = 0xFFE4F7EE.toInt()      // --green-bg
    const val greenD = 0xFF1E8F60.toInt()       // --green-d
    const val coral = 0xFFFF5D6C.toInt()        // --coral
    const val coralD = 0xFFE94A59.toInt()       // --coral-d
    const val coralBg = 0xFFFFE9EB.toInt()      // --coral-bg
    const val dash = 0xFFCDD3DC.toInt()         // --dash
    const val rose = 0xFFC0392B.toInt()         // --rose
    const val roseSoft = 0xFFFBEDEA.toInt()     // --rose-soft
    const val tint = 0xFFEDF2F7.toInt()         // --tint
    const val scrim = 0x661F2933.toInt()        // rgba(31,41,51,.40)
    const val soonBg = 0xFFFFF2CC.toInt()       // .sec.soonsec
    const val soonFg = 0xFFB7791F.toInt()       // .sec.soonsec .sec-h
    const val phBg = 0xFFE2E5F6.toInt()         // .cbtn.ph fallback
    const val chatTime = 0xFFA6B1BC.toInt()     // .gh-time
    const val chatDot = 0xFFB7C3CE.toInt()      // .gh-typing i
    const val pillGh = 0xFF1F2933.toInt()       // .pill-github
    const val pillApps = 0xFF6B7F94.toInt()     // .pill-apps
    const val vlGradEnd = 0xFFFFF6F7.toInt()    // .sec.vlsec .card gradient end
    const val shadowInk = 0x291F2933.toInt()    // soft tinted shadow

    // Legacy aliases preserved for references
    const val lav = tint
    const val lav2 = line
    const val gold = 0xFFFFC65C.toInt()
    const val amber = 0xFFF5A524.toInt()
    const val amberBg = soonBg
    const val amberText = soonFg
    const val noteText = body2
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Caps the width of its content (web: max-width) and keeps it centered by the parent. */
class MaxWidthLinear(ctx: Context, private val maxPx: Int) : LinearLayout(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        val size = MeasureSpec.getSize(w)
        super.onMeasure(if (size > maxPx) MeasureSpec.makeMeasureSpec(maxPx, MeasureSpec.EXACTLY) else w, h)
    }
}

class CappedScroll(ctx: Context, private val maxH: Int, private val fillParent: Boolean = false) : ScrollView(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        if (fillParent && MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) {
            super.onMeasure(w, h)
        } else {
            super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
        }
    }
}

/** Wrapping row (web: flex-wrap), RTL aware. */
class Flow(ctx: Context, private val gap: Int) : ViewGroup(ctx) {
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val maxW = MeasureSpec.getSize(wSpec) - paddingLeft - paddingRight
        var x = 0; var y = 0; var rowH = 0; var usedW = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i); if (c.visibility == View.GONE) continue
            c.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            x += c.measuredWidth + gap; rowH = max(rowH, c.measuredHeight); usedW = max(usedW, x - gap)
        }
        val h = y + rowH + paddingTop + paddingBottom
        setMeasuredDimension(if (MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(wSpec) else usedW + paddingLeft + paddingRight, h)
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val maxW = r - l - paddingLeft - paddingRight
        val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        var x = 0; var y = paddingTop; var rowH = 0
        for (i in 0 until childCount) {
            val c = getChildAt(i); if (c.visibility == View.GONE) continue
            if (x > 0 && x + c.measuredWidth > maxW) { x = 0; y += rowH + gap; rowH = 0 }
            val left = if (rtl) paddingLeft + maxW - x - c.measuredWidth else paddingLeft + x
            c.layout(left, y, left + c.measuredWidth, y + c.measuredHeight)
            x += c.measuredWidth + gap; rowH = max(rowH, c.measuredHeight)
        }
    }
}

class Pbar(ctx: Context, private val pct: Float, private val fill: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2
        p.color = C.fieldBorder; c.drawRoundRect(0f, 0f, w, h, r, r, p)
        val fw = w * pct / 100f
        if (fw > 0) {
            p.color = fill
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val l = if (rtl) w - fw else 0f
            c.drawRoundRect(l, 0f, l + fw, h, r, r, p)
        }
    }
}

/** Web .sw / .sw.on: 40.7u x 23.4u, off #E4EAF0, on #3D5A78 (navy), white knob 18.5u. */
class Toggle(ctx: Context, private val ui: Ui, var on: Boolean, private val cb: (Boolean) -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pos = if (on) 1f else 0f
    private var anim: ValueAnimator? = null
    init {
        setOnClickListener {
            on = !on; cb(on)
            anim?.cancel()
            anim = ValueAnimator.ofFloat(pos, if (on) 1f else 0f).apply {
                duration = 180
                addUpdateListener { pos = it.animatedValue as Float; invalidate() }
                start()
            }
        }
    }
    fun set(v: Boolean) { anim?.cancel(); on = v; pos = if (v) 1f else 0f; invalidate() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(ui.u(40.7), ui.u(23.4))
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        // Smooth blend between fieldBorder and navy
        val t = pos.coerceIn(0f, 1f)
        val r0 = Color.red(C.fieldBorder); val g0 = Color.green(C.fieldBorder); val b0 = Color.blue(C.fieldBorder)
        val r1 = Color.red(C.navy); val g1 = Color.green(C.navy); val b1 = Color.blue(C.navy)
        p.color = Color.rgb((r0 + (r1 - r0) * t).toInt(), (g0 + (g1 - g0) * t).toInt(), (b0 + (b1 - b0) * t).toInt())
        c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
        val r = ui.u(18.5) / 2f; val m = ui.u(2.4).toFloat()
        val offX = w - m - r; val onX = m + r
        p.color = C.white
        p.setShadowLayer(ui.u(2.5).toFloat(), 0f, ui.u(1).toFloat(), 0x331F2933)
        c.drawCircle(offX + (onX - offX) * t, h / 2, r, p)
        p.clearShadowLayer()
    }
}

class Ui(val ctx: Context) {
    val dens = ctx.resources.displayMetrics.density
    val widthDp: Int get() = ctx.resources.configuration.screenWidthDp
    private val uBase: Int get() = Math.min(widthDp, 430)
    fun dp(v: Number) = (v.toFloat() * uBase / 390f * dens).roundToInt()
    /** The web build's --u: 1u is 1px on a 390 wide screen and scales with the width. */
    fun u(v: Number): Int = (v.toFloat() * uBase / 390f * dens).roundToInt()
    fun uf(v: Number): Float = v.toFloat() * uBase / 390f * dens
    /** The same unit for text: an sp value that is N px tall on a 390 wide screen. */
    fun usp(v: Number): Float = v.toFloat() * uBase / 390f

    private val faces = HashMap<Int, Typeface>()
    fun face(w: Int): Typeface = faces.getOrPut(w) {
        try {
            Typeface.Builder(ctx.assets, "Alexandria.ttf")
                .setFontVariationSettings("'wght' " + Math.max(100, Math.min(900, w)))
                .build()
                ?: Typeface.create(Typeface.DEFAULT, if (w >= 700) Typeface.BOLD else Typeface.NORMAL)
        } catch (e: Throwable) {
            Typeface.create(Typeface.DEFAULT, if (w >= 700) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    /** Applies soft web-matched elevation shadow tinted with --ink. */
    fun shadow(v: View, elevDp: Float, spotColor: Int = C.shadowInk) {
        v.elevation = uf(elevDp)
        if (Build.VERSION.SDK_INT >= 28) {
            v.outlineAmbientShadowColor = spotColor
            v.outlineSpotShadowColor = spotColor
        }
    }

    fun shape(color: Int, r: Float, stroke: Int = 0, sw: Float = 0f): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = uf(r)
        if (sw > 0) setStroke(max(1, u(sw)), stroke)
    }

    fun shapeTop(color: Int, r: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color); val x = uf(r); cornerRadii = floatArrayOf(x, x, x, x, 0f, 0f, 0f, 0f)
    }

    /** .sec.vlsec .card: linear-gradient(#FFFFFF, #FFF6F7), 2px solid var(--coral), radius 19.9u */
    fun shapeVlCard(r: Float = 19.9f): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(C.white, C.vlGradEnd)
    ).apply {
        cornerRadius = uf(r)
        setStroke(max(2, u(2)), C.coral)
    }

    /** Asymmetric rounded corners for chat bubbles (in RTL: tail at bottom-start). */
    fun shapeCorners(color: Int, tl: Float, tr: Float, br: Float, bl: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadii = floatArrayOf(uf(tl), uf(tl), uf(tr), uf(tr), uf(br), uf(br), uf(bl), uf(bl))
    }

    fun tv(t: CharSequence, size: Float = 14f, w: Int = 600, color: Int = C.ink): TextView = TextView(ctx).apply {
        text = t; setTextSize(TypedValue.COMPLEX_UNIT_SP, usp(size)); typeface = face(w); setTextColor(color)
        includeFontPadding = false; setLineSpacing(0f, 1.25f)
        textDirection = View.TEXT_DIRECTION_RTL
    }

    fun icon(name: String, sizeDp: Number, color: Int): ImageView = ImageView(ctx).apply {
        try {
            val id = ctx.resources.getIdentifier("ic_$name", "drawable", ctx.packageName)
            val d = ctx.getDrawable(id)?.mutate()
            d?.setTint(color)
            setImageDrawable(d)
        } catch (e: Throwable) {}
        layoutParams = LinearLayout.LayoutParams(u(sizeDp), u(sizeDp))
    }

    fun sp(text: String, small: String, smallSize: Float, smallColor: Int, smallWeight: Int = 600): CharSequence {
        val s = SpannableString("$text $small")
        val st = text.length + 1
        s.setSpan(AbsoluteSizeSpan((usp(smallSize) * ctx.resources.displayMetrics.scaledDensity).roundToInt(), false), st, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(ForegroundColorSpan(smallColor), st, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (Build.VERSION.SDK_INT >= 28) {
            s.setSpan(android.text.style.TypefaceSpan(face(smallWeight)), st, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return s
    }

    fun press(v: View, scale: Float = 0.97f) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(scale).scaleY(scale).alpha(0.88f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(130).start()
            }
            false
        }
    }

    fun click(v: View, scale: Float = 0.97f, f: () -> Unit) {
        v.isClickable = true; v.setOnClickListener { f() }; press(v, scale)
    }

    fun lp(w: Int = MATCH, h: Int = WRAP, l: Number = 0, t: Number = 0, r: Number = 0, b: Number = 0, weight: Float = 0f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight).apply { marginStart = u(l); topMargin = u(t); marginEnd = u(r); bottomMargin = u(b) }

    fun vbox(): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun hbox(): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    /**
     * Web .bub + .bub::before: single clean white rounded card with an optional seamless top-center tip.
     */
    fun bubbleWithTip(body: LinearLayout, centered: Boolean = true, showTip: Boolean = true): FrameLayout {
        val wrap = FrameLayout(ctx).apply { clipChildren = false; clipToPadding = false }
        body.background = shape(C.white, 19.9f, C.line, 1f)
        shadow(body, 7f, 0x221F2933)
        if (centered) body.gravity = Gravity.CENTER_HORIZONTAL
        if (showTip) {
            val tip = View(ctx).apply {
                background = object : Drawable() {
                    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.white; style = Paint.Style.FILL }
                    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = C.line
                        style = Paint.Style.STROKE
                        strokeWidth = max(1f, uf(1f))
                        strokeJoin = Paint.Join.ROUND
                        strokeCap = Paint.Cap.ROUND
                    }
                    private val fillPath = Path()
                    private val edgePath = Path()
                    override fun draw(canvas: Canvas) {
                        val w = bounds.width().toFloat()
                        val h = bounds.height().toFloat()
                        val base = h - uf(1.2f)
                        fillPath.reset()
                        fillPath.moveTo(0f, h)
                        fillPath.lineTo(w * 0.5f - uf(2.2), uf(2.2))
                        fillPath.quadTo(w * 0.5f, 0f, w * 0.5f + uf(2.2), uf(2.2))
                        fillPath.lineTo(w, h)
                        fillPath.close()
                        canvas.drawPath(fillPath, p)

                        edgePath.reset()
                        edgePath.moveTo(0f, base)
                        edgePath.lineTo(w * 0.5f - uf(2.2), uf(2.2))
                        edgePath.quadTo(w * 0.5f, 0f, w * 0.5f + uf(2.2), uf(2.2))
                        edgePath.lineTo(w, base)
                        canvas.drawPath(edgePath, st)
                    }
                    override fun setAlpha(alpha: Int) { p.alpha = alpha; st.alpha = alpha }
                    override fun setColorFilter(cf: ColorFilter?) { p.colorFilter = cf; st.colorFilter = cf }
                    @Deprecated("Deprecated in Java")
                    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
                }
            }
            wrap.addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
            wrap.addView(tip, FrameLayout.LayoutParams(u(19), u(10), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = -u(8.2)
            })
            tip.elevation = body.elevation + 0.1f
            tip.outlineProvider = null
        } else {
            wrap.addView(body, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        return wrap
    }

    /** Web .btn-pri: 58.5u pill, --navy, white 14.9u/600, shadow */
    fun btnPri(text: String, f: () -> Unit): TextView = tv(text, 14.9f, 600, C.white).apply {
        gravity = Gravity.CENTER
        background = shape(C.navy, 29.2f)
        shadow(this, 8f, 0x291F2933)
        minimumHeight = u(58.5)
        height = u(58.5)
        click(this, 0.97f, f)
    }

    /** Web .btn-gh: 76.3u x 58.5u pill, white, 1px --border, --body-2 14.6u/500 */
    fun btnGh(text: String, f: () -> Unit): TextView = tv(text, 14.6f, 500, C.body2).apply {
        gravity = Gravity.CENTER
        background = shape(C.white, 29.2f, C.border, 1f)
        minimumHeight = u(58.5)
        height = u(58.5)
        minimumWidth = u(76.3)
        setPadding(u(18), 0, u(18), 0)
        click(this, 0.97f, f)
    }

    /** Web .btn-big: full-width 58.5u pill (solid navy or soft #F4F7FA with #E4EAF0 border) */
    fun btnBig(text: String, solid: Boolean, f: () -> Unit): TextView = tv(text, 14.9f, 600, if (solid) C.white else C.body2).apply {
        gravity = Gravity.CENTER
        background = if (solid) shape(C.navy, 29.2f) else shape(C.soft, 29.2f, C.fieldBorder, 1f)
        if (solid) shadow(this, 8f, 0x291F2933)
        minimumHeight = u(58.5)
        height = u(58.5)
        click(this, 0.97f, f)
    }

    /** Web .btn-row: solid (navy) or soft (#F4F7FA + #E4EAF0 border), 53.7u tall, radius 16u */
    fun btnRow(text: String, solid: Boolean, icon: String? = null, fgOverride: Int? = null, compact: Boolean = false, f: () -> Unit): LinearLayout {
        val bg = if (solid) C.navy else if (compact) C.soft else C.tint
        val fg = fgOverride ?: if (solid) C.white else if (compact) C.body2 else C.navy
        val b = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = if (solid) shape(bg, 16f) else shape(bg, 16f, if (compact) C.fieldBorder else 0, if (compact) 1f else 0f)
            minimumHeight = u(53.7)
            setPadding(u(12), u(13), u(12), u(13))
            if (solid) shadow(this, 6f, 0x2E3D5A78)
        }
        if (icon != null) b.addView(icon(icon, 14f, fg), LinearLayout.LayoutParams(u(14), u(14)).apply { marginEnd = u(6) })
        b.addView(tv(text, if (compact) 12.4f else 15f, if (compact) 600 else 800, fg).apply { gravity = Gravity.CENTER })
        click(b, 0.97f, f)
        return b
    }

    /** Compatibility button matching web visual system (navy primary, soft neutral secondary). */
    fun btn(text: String, style: String, icon: String? = null, small: Boolean = false, f: (() -> Unit)? = null): LinearLayout {
        val (bg, fg, stroke) = when (style) {
            "navy", "coral" -> Triple(C.navy, C.white, 0)
            "danger" -> Triple(C.coralBg, C.coralD, 0)
            "green" -> Triple(C.soft, C.greenD, C.fieldBorder)
            "ghostdanger" -> Triple(C.soft, C.coralD, C.fieldBorder)
            else -> Triple(C.soft, C.body2, C.fieldBorder)
        }
        val b = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = shape(bg, if (small) 16f else 25.1f, stroke, if (stroke != 0) 1f else 0f)
            val pv = if (small) 12 else 14
            minimumHeight = u(if (small) 48 else 53.7)
            setPadding(u(10), u(pv), u(10), u(pv))
            if (style == "navy" || style == "coral") shadow(this, 6f, 0x261F2933)
        }
        if (icon != null) b.addView(icon(icon, 15, fg), LinearLayout.LayoutParams(u(15), u(15)).apply { marginEnd = u(5) })
        b.addView(tv(text, if (small) 12.4f else 13.5f, 600, fg).apply { gravity = Gravity.CENTER })
        if (f != null) click(b, 0.97f, f)
        return b
    }

    fun card(): LinearLayout = vbox().apply {
        background = shape(C.white, 19.9f, C.line, 1f)
        shadow(this, 6f, 0x1E1F2933)
        setPadding(u(14.7), u(14.7), u(14.7), u(14.7))
    }

    /** Web .chip: 24.2u tall, 8.7u pad, 12.1u radius, 10.1u/600 text, 11.5u icon */
    fun chip(text: String, bg: Int, fg: Int, icon: String? = null): LinearLayout = hbox().apply {
        background = shape(bg, 12.1f); setPadding(u(8.7), 0, u(8.7), 0); minimumHeight = u(24.2); gravity = Gravity.CENTER
        if (icon != null) addView(icon(icon, 11.5f, fg), LinearLayout.LayoutParams(u(11.5), u(11.5)).apply { marginEnd = u(4) })
        addView(tv(text, 10.1f, 600, fg))
    }

    /** Web .inp: bg --field (#F7FAFD), 1px solid --field-border (#E4EAF0), radius 16.5u, focus --navy */
    fun inputBg(): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), shape(C.field, 16.5f, C.navy, 1.4f))
        addState(intArrayOf(), shape(C.field, 16.5f, C.fieldBorder, 1f))
    }

    fun edit(hint: String = "", type: Int = android.text.InputType.TYPE_CLASS_TEXT, multiline: Boolean = false, numericStyle: Boolean = false): EditText = EditText(ctx).apply {
        this.hint = hint; setHintTextColor(C.muted)
        inputType = type or (if (multiline) android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, usp(if (numericStyle) 15.6f else 13.5f))
        typeface = face(if (numericStyle) 700 else 500)
        setTextColor(C.ink)
        background = inputBg()
        setPadding(u(14.7), 0, u(14.7), 0)
        minimumHeight = u(49.4)
        includeFontPadding = false
        gravity = if (multiline) Gravity.TOP or Gravity.START else Gravity.CENTER_VERTICAL or Gravity.START
        textDirection = View.TEXT_DIRECTION_RTL
        if (multiline) {
            minHeight = u(58); setPadding(u(14.7), u(12), u(14.7), u(12)); setSingleLine(false)
        } else {
            height = u(49.4); setSingleLine(true)
        }
    }

    /** Web .lbl: margin 13.8u 0 3.6u, font 11.4u/600, --label (#8A97A5) */
    fun label(t: String): TextView = tv(t, 11.4f, 600, C.label).apply {
        layoutParams = lp(t = 13.8, b = 3.6)
    }

    fun field(label: String, input: View): LinearLayout = vbox().apply {
        layoutParams = lp(b = 0); addView(label(label)); addView(input, lp())
    }

    /** Web .note: bg --field, 1px solid --note-border, radius 17.3u, pad 12.1u 14.7u, 11.1u/500 centered */
    fun note(text: CharSequence, bg: Int = C.field, fg: Int = C.body2, icon: String? = null, center: Boolean = true): LinearLayout = hbox().apply {
        background = shape(bg, 17.3f, C.noteBorder, 1f)
        setPadding(u(14.7), u(12.1), u(14.7), u(12.1))
        if (icon != null) addView(icon(icon, 14, fg), LinearLayout.LayoutParams(u(14), u(14)).apply { marginEnd = u(6); gravity = Gravity.CENTER_VERTICAL })
        addView(tv(text, 11.1f, 500, fg).apply {
            setLineSpacing(0f, 1.55f)
            if (center) gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
    }

    /** Web .seg: bg --field, 1px --field-border, radius 19.1u, pad 4.2u */
    fun seg(): LinearLayout = hbox().apply {
        background = shape(C.field, 19.1f, C.fieldBorder, 1f)
        setPadding(u(4.2), u(4.2), u(4.2), u(4.2))
    }

    /** Web .seg-b / .seg-b.on: 40.7u tall, radius 15.6u, active navy + white + shadow */
    fun segBtn(text: String, on: Boolean, onBg: Int = C.navy, onFg: Int = C.white, icon: String? = null, f: () -> Unit): LinearLayout = hbox().apply {
        gravity = Gravity.CENTER
        minimumHeight = u(40.7)
        setPadding(u(6), 0, u(6), 0)
        background = shape(if (on) C.navy else 0x00000000, 15.6f)
        if (on) shadow(this, 4f, 0x241F2933)
        val fg = if (on) C.white else C.body2
        if (icon != null) addView(icon(icon, 14, fg), LinearLayout.LayoutParams(u(14), u(14)).apply { marginEnd = u(4) })
        addView(tv(text, 12.1f, if (on) 600 else 500, fg).apply { gravity = Gravity.CENTER; maxLines = 1 })
        isClickable = true; setOnClickListener { f() }
    }

    /** Web .sec-h: 12.4u/700 --ink */
    fun secH(title: CharSequence, icon: String? = null, color: Int = C.ink): LinearLayout = hbox().apply {
        layoutParams = lp(b = 4); setPadding(u(2), u(6), u(2), u(2))
        if (icon != null) addView(icon(icon, 15, color), LinearLayout.LayoutParams(u(15), u(15)).apply { marginEnd = u(6) })
        addView(tv(title, 12.4f, 700, color))
    }

    fun empty(icon: String, text: String, pad: Int = 36): LinearLayout = vbox().apply {
        gravity = Gravity.CENTER_HORIZONTAL; setPadding(u(20), u(pad), u(20), u(pad))
        addView(icon(icon, 40, C.muted), LinearLayout.LayoutParams(u(40), u(40)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = u(10) })
        addView(tv(text, 13.5f, 600, C.muted).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.55f) })
    }

    fun grid(items: List<View>, cols: Int, gap: Int = 10, rowGap: Float = 9.5f): LinearLayout = vbox().apply {
        var i = 0
        while (i < items.size) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
            for (k in 0 until cols) {
                if (i + k < items.size) {
                    val v = items[i + k]
                    v.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (k > 0) marginStart = u(gap) }
                    row.addView(v)
                } else row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f).apply { if (k > 0) marginStart = u(gap) })
            }
            addView(row, lp(b = if (i + cols < items.size) rowGap else 0f))
            i += cols
        }
    }

    fun avatar(ch: String, toMe: Boolean, size: Int, textSp: Float, radius: Float): TextView = tv(ch, textSp, 700, C.navy2).apply {
        gravity = Gravity.CENTER; background = shape(C.soft, radius)
        layoutParams = LinearLayout.LayoutParams(u(size), u(size))
    }
}
