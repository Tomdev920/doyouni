package app.doyouni

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.graphics.drawable.*
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.*
import android.widget.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object C {
    // Colours are the web build's own tokens (design tokens file, section 2), not approximations.
    const val navy = 0xFF3D5A78.toInt(); const val navy2 = 0xFF47627F.toInt()
    const val lav = 0xFFEDF2F7.toInt(); const val lav2 = 0xFFD9E0E7.toInt()
    const val coral = 0xFFFF5D6C.toInt(); const val coralD = 0xFFE94A59.toInt()
    const val gold = 0xFFFFC65C.toInt(); const val muted = 0xFF93A0AC.toInt()
    const val bg = 0xFFF0F4F8.toInt(); const val green = 0xFF2FB57C.toInt(); const val amber = 0xFFF5A524.toInt()
    const val white = 0xFFFFFFFF.toInt()
    const val greenBg = 0xFFE4F7EE.toInt(); const val greenD = 0xFF1E8F60.toInt()
    const val coralBg = 0xFFFFE9EB.toInt(); const val amberBg = 0xFFFFF2CC.toInt()
    const val brown = 0xFF6B4226.toInt(); const val brownBg = 0xFFF5E9DE.toInt()
    const val amberText = 0xFFB97A0A.toInt(); const val noteText = 0xFF8A6200.toInt()
    const val ink = 0xFF1F2933.toInt(); const val body2 = 0xFF5C6875.toInt()
    const val line = 0xFFD9E0E7.toInt(); const val border = 0xFFD3DCE4.toInt()
    const val field = 0xFFF7FAFD.toInt(); const val soft = 0xFFF4F7FA.toInt()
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

class CappedScroll(ctx: Context, private val maxH: Int) : ScrollView(ctx) {
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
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
        p.color = 0xFFE1E8EF.toInt(); c.drawRoundRect(0f, 0f, w, h, r, r, p)
        val fw = w * pct / 100f
        if (fw > 0) {
            p.color = fill
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            val l = if (rtl) w - fw else 0f
            c.drawRoundRect(l, 0f, l + fw, h, r, r, p)
        }
    }
}

class Toggle(ctx: Context, private val ui: Ui, var on: Boolean, private val cb: (Boolean) -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pos = if (on) 1f else 0f
    init {
        setOnClickListener {
            on = !on; cb(on)
            ValueAnimator.ofFloat(pos, if (on) 1f else 0f).apply { duration = 180; addUpdateListener { pos = it.animatedValue as Float; invalidate() }; start() }
        }
    }
    fun set(v: Boolean) { on = v; pos = if (v) 1f else 0f; invalidate() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(ui.dp(46), ui.dp(26))
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.color = if (pos > 0.5f) C.green else C.lav2
        c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
        val r = ui.dp(10).toFloat(); val m = ui.dp(3).toFloat()
        val offX = w - m - r; val onX = m + r
        p.color = C.white
        c.drawCircle(offX + (onX - offX) * pos, h / 2, r, p)
    }
}

class Ui(val ctx: Context) {
    val dens = ctx.resources.displayMetrics.density
    val widthDp: Int get() = ctx.resources.configuration.screenWidthDp
    private val uBase: Int get() = Math.min(widthDp, 430)
    fun dp(v: Number) = (v.toFloat() * uBase / 390f * dens).roundToInt()
    /** The web build's --u: 1u is 1px on a 390 wide screen and scales with the width. */
    fun u(v: Number): Int = (v.toFloat() * uBase / 390f * dens).roundToInt()
    /** The same unit for text: an sp value that is N px tall on a 390 wide screen. */
    fun usp(v: Number): Float = v.toFloat() * uBase / 390f
    private val faces = HashMap<Int, Typeface>()
    fun face(w: Int): Typeface = faces.getOrPut(w) {
        try {
            Typeface.Builder(ctx.assets, "Alexandria.ttf").setFontVariationSettings("'wght' " + Math.max(100, Math.min(900, w))).build()
                ?: Typeface.create(Typeface.DEFAULT, if (w >= 700) Typeface.BOLD else Typeface.NORMAL)
        } catch (e: Throwable) { Typeface.create(Typeface.DEFAULT, if (w >= 700) Typeface.BOLD else Typeface.NORMAL) }
    }

    fun shape(color: Int, r: Float, stroke: Int = 0, sw: Float = 0f): GradientDrawable = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat(); if (sw > 0) setStroke(dp(sw), stroke)
    }
    fun shapeTop(color: Int, r: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color); val x = dp(r).toFloat(); cornerRadii = floatArrayOf(x, x, x, x, 0f, 0f, 0f, 0f)
    }

    fun tv(t: CharSequence, size: Float = 14f, w: Int = 600, color: Int = C.navy): TextView = TextView(ctx).apply {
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
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    fun sp(text: String, small: String, smallSize: Int, smallColor: Int): CharSequence {
        val s = SpannableString("$text $small")
        val st = text.length + 1
        s.setSpan(AbsoluteSizeSpan(smallSize, true), st, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(ForegroundColorSpan(smallColor), st, s.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return s
    }

    fun press(v: View, scale: Float = 0.97f) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(scale).scaleY(scale).setDuration(100).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
    }
    fun click(v: View, scale: Float = 0.97f, f: () -> Unit) { v.isClickable = true; v.setOnClickListener { f() }; press(v, scale) }

    fun lp(w: Int = MATCH, h: Int = WRAP, l: Number = 0, t: Number = 0, r: Number = 0, b: Number = 0, weight: Float = 0f): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h, weight).apply { marginStart = dp(l); topMargin = dp(t); marginEnd = dp(r); bottomMargin = dp(b) }

    fun vbox(): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun hbox(): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    /** .btn: style = coral|navy|ghost|danger|green */
    fun btn(text: String, style: String, icon: String? = null, small: Boolean = false, f: (() -> Unit)? = null): LinearLayout {
        val (bg, fg) = when (style) {
            "coral" -> C.coral to C.white; "navy" -> C.navy to C.white; "danger" -> C.coralBg to C.coralD
            "green" -> C.greenBg to C.greenD; "ghostdanger" -> C.lav to C.coralD; else -> C.lav to C.navy2
        }
        val b = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = shape(bg, 16f)
            val pv = if (small) 11 else 14
            setPadding(dp(8), dp(pv), dp(8), dp(pv))
            if (style == "coral") elevation = dp(3).toFloat()
        }
        if (icon != null) b.addView(icon(icon, 17, fg), LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(5) })
        b.addView(tv(text, if (small) 13f else 15f, 900, fg).apply { gravity = Gravity.CENTER })
        if (f != null) click(b, 0.97f, f)
        return b
    }

    fun card(): LinearLayout = vbox().apply { background = shape(C.white, 20f); elevation = dp(2).toFloat(); setPadding(dp(14), dp(14), dp(14), dp(14)) }

    fun chip(text: String, bg: Int, fg: Int, icon: String? = null): LinearLayout = hbox().apply {
        background = shape(bg, 99f); setPadding(dp(9), dp(3), dp(9), dp(3)); gravity = Gravity.CENTER
        if (icon != null) addView(icon(icon, 13, fg), LinearLayout.LayoutParams(dp(13), dp(13)).apply { marginEnd = dp(4) })
        addView(tv(text, 11f, 800, fg))
    }

    fun inputBg(): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), shape(C.white, 14f, C.navy, 2f))
        addState(intArrayOf(), shape(C.white, 14f, 0x00000000, 2f))
    }
    fun edit(hint: String = "", type: Int = android.text.InputType.TYPE_CLASS_TEXT, multiline: Boolean = false): EditText = EditText(ctx).apply {
        this.hint = hint; setHintTextColor(C.muted); inputType = type or (if (multiline) android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, usp(14f)); typeface = face(600); setTextColor(C.ink)
        background = inputBg(); setPadding(dp(14), dp(12), dp(14), dp(12))
        includeFontPadding = false; gravity = if (multiline) Gravity.TOP or Gravity.START else Gravity.CENTER_VERTICAL or Gravity.START
        textDirection = View.TEXT_DIRECTION_RTL
        if (multiline) { minHeight = dp(70); setSingleLine(false) } else setSingleLine(true)
    }
    fun label(t: String): TextView = tv(t, 12.5f, 800, C.navy2).apply { layoutParams = lp(b = 6) }
    fun field(label: String, input: View): LinearLayout = vbox().apply {
        layoutParams = lp(b = 14); addView(label(label)); addView(input, lp())
    }
    fun note(text: CharSequence, bg: Int = C.amberBg, fg: Int = C.noteText, icon: String? = null): LinearLayout = hbox().apply {
        background = shape(bg, 14f); setPadding(dp(14), dp(11), dp(14), dp(11))
        if (icon != null) addView(icon(icon, 15, fg), LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(5); gravity = Gravity.TOP })
        addView(tv(text, 12f, 700, fg).apply { setLineSpacing(0f, 1.5f) }, LinearLayout.LayoutParams(0, WRAP, 1f))
    }
    fun seg(): LinearLayout = hbox().apply { background = shape(C.white, 14f); setPadding(dp(4), dp(4), dp(4), dp(4)) }
    fun segBtn(text: String, on: Boolean, onBg: Int, onFg: Int, icon: String? = null, f: () -> Unit): LinearLayout = hbox().apply {
        gravity = Gravity.CENTER; setPadding(dp(4), dp(10), dp(4), dp(10))
        background = shape(if (on) onBg else 0x00000000, 11f)
        val fg = if (on) onFg else C.muted
        addView(tv(text, 13f, 800, fg).apply { gravity = Gravity.CENTER })
        if (icon != null) addView(icon(icon, 14, fg), LinearLayout.LayoutParams(dp(14), dp(14)).apply { marginStart = dp(3) })
        isClickable = true; setOnClickListener { f() }
    }
    fun secH(title: CharSequence, icon: String? = null, color: Int = C.navy): LinearLayout = hbox().apply {
        layoutParams = lp(b = 10); setPadding(dp(2), 0, dp(2), 0)
        if (icon != null) addView(icon(icon, 17, color), LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(5) })
        addView(tv(title, 15f, 800, color))
    }
    fun empty(icon: String, text: String, pad: Int = 48): LinearLayout = vbox().apply {
        gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(20), dp(pad), dp(20), dp(pad))
        addView(icon(icon, 44, C.muted), LinearLayout.LayoutParams(dp(44), dp(44)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(10) })
        addView(tv(text, 14f, 700, C.muted).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.55f) })
    }
    fun grid(items: List<View>, cols: Int, gap: Int = 12, rowGap: Int = 10): LinearLayout = vbox().apply {
        var i = 0
        while (i < items.size) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
            for (k in 0 until cols) {
                if (i + k < items.size) {
                    val v = items[i + k]
                    // keep the card's own shape, only give it the row's width; the row owns the vertical gap
                    v.layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (k > 0) marginStart = dp(gap) }
                    row.addView(v)
                } else row.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f).apply { if (k > 0) marginStart = dp(gap) })
            }
            addView(row, lp(b = rowGap))
            i += cols
        }
    }
    fun avatar(ch: String, toMe: Boolean, size: Int, textSp: Float, radius: Float): TextView = tv(ch, textSp, 900, C.white).apply {
        gravity = Gravity.CENTER; background = shape(if (toMe) C.green else C.coral, radius)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }
}
