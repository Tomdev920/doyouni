package app.doyouni

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * The share card he picked: one person, one direction, drawn natively with Canvas.
 * Everything on it comes from fields the app already stores — no invented field, no blank placeholder.
 */
object Invoice {
    const val AUTHORITY = "app.doyouni.fileprovider"

    private const val W = 1080
    private const val MARGIN = 72f
    private const val PAD = 56f
    private const val GROUND = 0xFFF0F4F8.toInt()
    private const val NAVY = 0xFF3D5A78.toInt()
    private const val INK = 0xFF1F2933.toInt()
    private const val BODY = 0xFF5B6672.toInt()
    private const val MUTED = 0xFF8A94A0.toInt()
    private const val CORAL = 0xFFFF5D6C.toInt()
    private const val CORAL_SOFT = 0xFFFFE4E6.toInt()
    private const val GREEN = 0xFF2E7D5B.toInt()
    private const val RED = 0xFFD64545.toInt()
    private const val LINE = 0xFFDCE3EA.toInt()
    private const val QR = 200f          // 200 px on a 1080 px card, from a 900 px asset (37 modules)

    private fun face(ctx: Context, w: Int): Typeface = try {
        Typeface.Builder(ctx.assets, "Alexandria.ttf")
            .setFontVariationSettings("'wght' " + Math.max(100, Math.min(900, w)))
            .build() ?: Typeface.create(Typeface.DEFAULT, if (w >= 700) Typeface.BOLD else Typeface.NORMAL)
    } catch (e: Throwable) { Typeface.create(Typeface.DEFAULT, if (w >= 700) Typeface.BOLD else Typeface.NORMAL) }

    private class Txt(val c: Canvas, val ctx: Context) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { isSubpixelText = true }
        fun draw(s: String, x: Float, y: Float, size: Float, w: Int, color: Int, align: Paint.Align) {
            p.typeface = face(ctx, w); p.textSize = size; p.color = color; p.textAlign = align
            c.drawText(s, x, y, p)
        }
        fun width(s: String, size: Float, w: Int): Float {
            p.typeface = face(ctx, w); p.textSize = size
            return p.measureText(s)
        }
        fun height(size: Float): Float = size * 1.35f
    }

    private fun directionLabel(dir: String): Pair<String, String> = if (dir == "onMe")
        "ليك عندي" to "الإجمالي اللي عليّا ليه"
    else
        "عليك ليّ" to "الإجمالي اللي عليك ليّ"

    /** fit the name: shrink to fit, then wrap to a second line rather than ever overflow */
    /** emoji and other symbols are not in Alexandria; the system sans has them, so the name falls back for those */
    private fun hasEmoji(s: String): Boolean = s.codePoints().anyMatch { it > 0x2100 }

    private fun nameLines(t: Txt, name: String, maxW: Float): Pair<List<String>, Float> {
        var size = 96f
        while (size > 46f && t.width(name, size, 800) > maxW) size -= 4f
        if (t.width(name, size, 800) <= maxW) return listOf(name) to size
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2) return listOf(name) to 46f
        var best = listOf(name)
        var bestSize = 46f
        for (cut in 1 until words.size) {
            val a = words.subList(0, cut).joinToString(" ")
            val b = words.subList(cut, words.size).joinToString(" ")
            var s = 76f
            while (s > 34f && (t.width(a, s, 800) > maxW || t.width(b, s, 800) > maxW)) s -= 4f
            if (s > bestSize) { best = listOf(a, b); bestSize = s }
        }
        return best to bestSize
    }

    private fun tornLine(c: Canvas, y: Float, x0: Float, x1: Float, up: Boolean, paint: Paint) {
        val p = Path()
        val teeth = 22
        val step = (x1 - x0) / teeth
        val amp = 16f
        p.moveTo(x0, y)
        var i = 0
        while (i < teeth) {
            val xa = x0 + step * i
            val dir = if ((i % 2 == 0) == up) -amp else amp
            p.quadTo(xa + step / 2, y + dir, xa + step, y)
            i++
        }
        p.lineTo(x1, if (up) y + 120f else y - 120f)
        p.lineTo(x0, if (up) y + 120f else y - 120f)
        p.close()
        c.drawPath(p, paint)
    }

    private fun dotted(c: Canvas, y: Float, x0: Float, x1: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LINE; strokeWidth = 4f; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE; pathEffect = android.graphics.DashPathEffect(floatArrayOf(1f, 14f), 0f) }
        c.drawLine(x0, y, x1, y, p)
    }

    private fun money(n: Double): String = Dm.fmt(n)

    private var qrCache: Bitmap? = null
    private fun qr(ctx: Context): Bitmap? {
        qrCache?.let { if (!it.isRecycled) return it }
        return try { BitmapFactory.decodeResource(ctx.resources, R.drawable.qr_download).also { qrCache = it } } catch (e: Throwable) { null }
    }

    private var iconCache: Bitmap? = null
    /** the app's real launcher art, decoded once */
    private fun icon(ctx: Context): Bitmap? {
        iconCache?.let { if (!it.isRecycled) return it }
        return try {
            BitmapFactory.decodeResource(ctx.resources, R.drawable.ic_launcher_fg).also { iconCache = it }
        } catch (e: Throwable) { null }
    }

    /** shrink to fit, then ellipsise: a title can never run into the amount column */
    private fun fitText(t: Txt, s: String, size: Float, maxW: Float, minSize: Float): Pair<String, Float> {
        var sz = size
        while (sz > minSize && t.width(s, sz, 700) > maxW) sz -= 2f
        if (t.width(s, sz, 700) <= maxW) return s to sz
        var cut = s.length
        while (cut > 1 && t.width(s.substring(0, cut) + "…", sz, 700) > maxW) cut--
        return (s.substring(0, cut).trimEnd() + "…") to sz
    }

    /**
     * Draws one card. `debts` are that person's debts in `dir` only.
     */
    fun render(ctx: Context, person: String, dir: String, debts: List<JSONObject>, today: String): Bitmap {
        val innerL = MARGIN + PAD
        val innerR = W - MARGIN - PAD
        val maxW = innerR - innerL
        val probe = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val tp = Txt(Canvas(probe), ctx)
        val (names, nameSize) = nameLines(tp, person, maxW)

        val total = debts.sumOf { Dm.total(it) }
        val paid = debts.sumOf { Dm.paid(it) }
        val remaining = debts.sumOf { Dm.remaining(it) }

        // ---- measure ----
        var h = MARGIN + PAD
        h += 70f + 18f                                   // ghost
        h += tp.height(46f) + 6f + tp.height(30f) + 26f  // wordmark + subtitle
        h += 26f                                          // dotted rule
        h += tp.height(nameSize) * names.size + 18f
        h += 62f + 20f                                    // badge
        h += tp.height(34f) + 8f + tp.height(132f) + 34f  // label + total
        for (d in debts) {
            h += tp.height(42f) + 4f + tp.height(30f) + 18f
            h += (Dm.increases(d).size + Dm.payments(d).size) * (tp.height(34f) + 12f)
        }
        h += 24f + tp.height(38f) + 22f                   // dotted rule + paid row
        h += 120f + 26f                                   // remaining box
        h += tp.height(34f) + 8f + tp.height(30f) + 26f + QR + PAD + MARGIN
        val H = Math.max(1400, Math.ceil(h.toDouble()).toInt() + 120)

        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(GROUND)
        val t = Txt(c, ctx)

        val paperTop = 96f
        val paperBot = H - 96f
        val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val r = RectF(MARGIN, paperTop, W - MARGIN, paperBot)
        c.drawRoundRect(r, 10f, 10f, paper)
        tornLine(c, paperTop, MARGIN, W - MARGIN, true, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        tornLine(c, paperBot, MARGIN, W - MARGIN, false, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })

        var y = paperTop + PAD
        // ghost mark
        val gx = W / 2f
        val ic = icon(ctx)
        if (ic != null && !ic.isRecycled) {
            val d = 68f
            val sh = BitmapShader(ic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val mtx = Matrix().apply {
                setScale(d / ic.width, d / ic.height)
                postTranslate(gx - d / 2f, y)
            }
            sh.setLocalMatrix(mtx)
            c.drawCircle(gx, y + d / 2f, d / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = sh })
            c.drawCircle(gx, y + d / 2f, d / 2f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LINE; style = Paint.Style.STROKE; strokeWidth = 2f })
        }
        y += 70f + 18f

        t.draw("ديوني", gx, y + t.height(46f) * 0.72f, 46f, 800, INK, Paint.Align.CENTER); y += t.height(46f) + 6f
        t.draw("كشف حساب", gx, y + t.height(30f) * 0.72f, 30f, 500, MUTED, Paint.Align.CENTER); y += t.height(30f) + 26f
        dotted(c, y, innerL, innerR); y += 26f

        // name, centred, never overflowing
        val nameFace = if (hasEmoji(person)) Typeface.create("sans-serif", Typeface.BOLD) else null
        for (ln in names) {
            if (nameFace != null) {
                val pp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = nameFace; textSize = nameSize; color = INK; textAlign = Paint.Align.CENTER
                }
                c.drawText(ln, W / 2f, y + t.height(nameSize) * 0.74f, pp)
            } else t.draw(ln, W / 2f, y + t.height(nameSize) * 0.74f, nameSize, 800, INK, Paint.Align.CENTER)
            y += t.height(nameSize)
        }
        y += 18f

        // direction badge, centred
        val (badge, totalLabel) = directionLabel(dir)
        val bw = t.width(badge, 38f, 700) + 56f
        val bx = W / 2f - bw / 2f
        val pill = RectF(bx, y, bx + bw, y + 62f)
        c.drawRoundRect(pill, 31f, 31f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CORAL_SOFT })
        t.draw(badge, W / 2f, y + 62f * 0.66f, 38f, 700, CORAL, Paint.Align.CENTER)
        y += 62f + 20f

        // total
        t.draw(totalLabel, W / 2f, y + t.height(34f) * 0.72f, 34f, 500, MUTED, Paint.Align.CENTER); y += t.height(34f) + 8f
        t.draw(money(total), W / 2f, y + t.height(132f) * 0.76f, 132f, 800, NAVY, Paint.Align.CENTER); y += t.height(132f) + 34f

        // debts and their payments
        for (d in debts) {
            val rawLabel = d.optString("notes").ifEmpty { "دين" }
            val amountTxt = money(Dm.total(d))
            val amountW = t.width(amountTxt, 44f, 700)
            val (label, labelSize) = fitText(t, rawLabel, 42f, maxW - amountW - 24f, 28f)
            t.draw(label, innerR, y + t.height(42f) * 0.72f, labelSize, 700, INK, Paint.Align.RIGHT)
            t.draw(amountTxt, innerL, y + t.height(42f) * 0.72f, 44f, 700, INK, Paint.Align.LEFT)
            y += t.height(42f) + 4f
            val created = d.optString("createdAt")
            val due = d.optString("dueDate")
            val whenTxt = buildString {
                if (created.isNotEmpty()) append("سُجّل ").append(Dm.fmtDate(created))
                if (due.isNotEmpty()) { if (isNotEmpty()) append(" · "); append("بيستحق ").append(Dm.fmtDate(due)) }
            }
            if (whenTxt.isNotEmpty()) {
                t.draw(whenTxt, innerR, y + t.height(30f) * 0.72f, 30f, 500, MUTED, Paint.Align.RIGHT)
            }
            y += t.height(30f) + 18f
            for (inc in Dm.increases(d)) {
                val idate = inc.optString("date")
                t.draw(if (idate.isEmpty()) "زيادة" else "زيادة " + Dm.fmtDate(idate), innerR,
                    y + t.height(34f) * 0.72f, 34f, 600, RED, Paint.Align.RIGHT)
                t.draw("+" + money(inc.optDouble("amount", 0.0)), innerL,
                    y + t.height(34f) * 0.72f, 40f, 700, RED, Paint.Align.LEFT)
                y += t.height(34f) + 12f
            }
            for (p in Dm.payments(d)) {
                val pdate = p.optString("date")
                t.draw(if (pdate.isEmpty()) "دفعة" else "دفعة " + Dm.fmtDate(pdate), innerR,
                    y + t.height(34f) * 0.72f, 34f, 600, GREEN, Paint.Align.RIGHT)
                t.draw("-" + money(p.optDouble("amount", 0.0)), innerL,
                    y + t.height(34f) * 0.72f, 40f, 700, GREEN, Paint.Align.LEFT)
                y += t.height(34f) + 12f
            }
        }

        dotted(c, y, innerL, innerR); y += 24f
        t.draw("المدفوع", innerR, y + t.height(38f) * 0.72f, 38f, 600, BODY, Paint.Align.RIGHT)
        t.draw(money(paid) + " ج.م", innerL, y + t.height(38f) * 0.72f, 40f, 700, INK, Paint.Align.LEFT)
        y += t.height(38f) + 22f

        // remaining box
        val box = RectF(innerL, y, innerR, y + 120f)
        c.drawRoundRect(box, 26f, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.TRANSPARENT })
        c.drawRoundRect(box, 26f, 26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = NAVY; style = Paint.Style.STROKE; strokeWidth = 5f })
        t.draw("المتبقي", innerR - 34f, y + 120f * 0.63f, 40f, 700, NAVY, Paint.Align.RIGHT)
        t.draw(money(remaining), innerL + 34f, y + 120f * 0.68f, 64f, 800, NAVY, Paint.Align.LEFT)
        y += 120f + 26f

        t.draw("ديوني — تطبيق متابعة الفلوس", gx, y + t.height(34f) * 0.72f, 34f, 600, BODY, Paint.Align.CENTER)
        y += t.height(34f) + 8f
        t.draw(Dm.fmtDate(today), gx, y + t.height(30f) * 0.72f, 30f, 500, MUTED, Paint.Align.CENTER)
        y += t.height(30f) + 26f
        // the QR points at the download page, encoded once and shipped as a PNG so it works offline.
        // drawn on white with its own quiet margin, and large enough to survive WhatsApp's recompression.
        val qb = qr(ctx)
        if (qb != null && !qb.isRecycled) {
            val dst = RectF(gx - QR / 2f, y, gx + QR / 2f, y + QR)
            c.drawBitmap(qb, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        }

        probe.recycle()
        return bmp
    }

    /** renders and writes the PNG into the app cache, returning the file to share */
    fun write(ctx: Context, person: String, dir: String, debts: List<JSONObject>): File {
        val bmp = render(ctx, person, dir, debts, Dm.todayStr())
        val dirFile = File(ctx.cacheDir, "invoices").apply { mkdirs() }
        val safe = person.replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(40).ifEmpty { "person" }
        val f = File(dirFile, "doyouni-$safe-${if (dir == "onMe") "alayk" else "lak"}.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return f
    }
}

/** Minimal read-only provider so WhatsApp can be handed a content:// URI for the generated PNG. */
class FileShareProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileFor(uri: Uri): File? {
        val name = uri.lastPathSegment ?: return null
        val ctx = context ?: return null
        return File(File(ctx.cacheDir, "invoices"), name)
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val f = fileFor(uri) ?: return null
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "image/png"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
        val f = fileFor(uri) ?: return null
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val row = arrayOfNulls<Any>(cols.size)
        cols.forEachIndexed { i, col ->
            row[i] = when (col) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }
        return MatrixCursor(cols).apply { addRow(row) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int = 0
}
