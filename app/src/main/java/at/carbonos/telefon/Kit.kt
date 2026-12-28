package at.carbonos.telefon

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Farben aus dem Carbon-OS-Design-System. */
class Colors(val dark: Boolean, island: Boolean = false) {
    private fun p(d: Long, h: Long) = (if (dark) d else h).toInt()
    val bg = p(0xFF0D0E10, 0xFFECE6DA)
    val ink = p(0xFFF2F2F4, 0xFF2A2722)
    val ink2 = p(0xC7EBEBF5, 0xD92A2722)
    val mut = p(0xBDEBEBF5, 0xCC2A2722)
    val faint = p(0x4DEBEBF5, 0x592A2722)
    val ac = p(0xFFA9D2F2, 0xFF5E7D4E)
    val aci = p(0xFF0B1A26, 0xFFFFFFFF)
    val act = p(0xFFA9D2F2, 0xFF4F6B41)
    val ok = p(0xFF1FA548, 0xFF3F7D3B)
    val no = p(0xFFE0453B, 0xFFB5453A)
    val okt = p(0xFF30D158, 0xFF3A6E37)
    val not = p(0xFFFF6961, 0xFFA63C32)
    val gl = p(0x14FFFFFF, 0x94FFFFFF)
    val thick = p(0x24FFFFFF, 0xC7FFFFFF)
    val st = p(0x1FFFFFFF, 0xD9FFFFFF)
    val hair = p(0x14FFFFFF, 0x1A2A2722)
    /** In der Notch reines Schwarz, damit die Kamera unsichtbar darin verschwindet. */
    val pop = if (island) 0xFF000000.toInt() else p(0xFF191A1D, 0xFFF6F2EA)
    /** Unterer, hellerer Ton der Pop-up-Fläche. */
    val popLow = if (island) 0xFF262A32.toInt() else p(0xFF26292F, 0xFFFFFFFF)
    val popSt = p(0x26FFFFFF, 0x1F2A2722)
    /** Milchton des Glases. */
    val milk = p(0x3DD4DEEA, 0xB3FFFFFF)
    val inPop = p(0x14FFFFFF, 0xCCFFFFFF)
    val inPopSt = p(0x1FFFFFFF, 0x1F2A2722)
    val tapc = p(0x33FFFFFF, 0x242A2722)
    val shadow = p(0x73000000, 0x33493A22)
    val white = 0xFFFFFFFF.toInt()
    val waveTint = p(0xFFA9D2F2, 0xFFB7A47E)
    private val tints = if (dark) longArrayOf(0xFFA9D2F2, 0xFFB9D3A3, 0xFFF0B79A, 0xFFD6BEE6, 0xFFE3CFA3)
    else longArrayOf(0xFF2F6690, 0xFF5E7D4E, 0xFFA4552F, 0xFF6E4A7E, 0xFF8A6A2E)
    fun tint(i: Int) = tints[i % 5].toInt()
    val onTint = p(0xFF0B1A26, 0xFFFFFFFF)
}

object Ui {
    var d = 1f
    /** Höhe des Bildschirms in dp: auf kleinen Anzeigen rückt alles etwas zusammen. */
    var h = 900f
    var w = 412f
    val small get() = h < 770f
    /** Rundung der Bildschirmecken dieses Handys in dp, vom System gemeldet. 0 = eckig oder unbekannt. */
    var cornerTop = 0f
    var cornerBottom = 0f

    /** Rundung für eine Fläche, die mit diesem Abstand in der Ecke liegt: beide Bögen haben denselben Mittelpunkt. */
    fun nested(corner: Float, gap: Float, other: Float) = if (corner < 12f) other else (corner - gap).coerceIn(20f, 72f)
    var c = Colors(true)
    var light: Typeface = Typeface.DEFAULT
    var reg: Typeface = Typeface.DEFAULT
    var med: Typeface = Typeface.DEFAULT
    private val black = Colors(true, true)

    /** Baut etwas in den Farben der Notch, egal ob das Handy hell oder dunkel ist. */
    fun island(on: Boolean, f: () -> Unit) {
        val old = c
        if (on) c = black
        try { f() } finally { c = old }
    }
}

const val MATCH = -1
const val WRAP = -2
const val PILL = 999f

fun px(v: Float) = v * Ui.d
fun dp(v: Int): Int = if (v < 0) v else (v * Ui.d + 0.5f).toInt()
fun alpha(c: Int, a: Int) = (c and 0xFFFFFF) or (a shl 24)

/* ---------- Layout-Helfer ---------- */

fun <T : View> LinearLayout.add(v: T, w: Int = WRAP, h: Int = WRAP, wt: Float = 0f, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0, g: Int = -1): T {
    val p = LinearLayout.LayoutParams(dp(w), dp(h), wt)
    p.setMargins(dp(l), dp(t), dp(r), dp(b))
    if (g >= 0) p.gravity = g
    addView(v, p)
    return v
}

fun <T : View> FrameLayout.put(v: T, w: Int = MATCH, h: Int = MATCH, g: Int = Gravity.TOP or Gravity.LEFT, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): T {
    val p = FrameLayout.LayoutParams(dp(w), dp(h), g)
    p.setMargins(dp(l), dp(t), dp(r), dp(b))
    addView(v, p)
    return v
}

fun View.pad(l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) = setPadding(dp(l), dp(t), dp(r), dp(b))

fun row(ctx: Context, g: Int = Gravity.CENTER_VERTICAL, f: LinearLayout.() -> Unit = {}): LinearLayout {
    val v = LinearLayout(ctx)
    v.orientation = LinearLayout.HORIZONTAL
    v.gravity = g
    v.isBaselineAligned = false
    v.f()
    return v
}

fun col(ctx: Context, g: Int = Gravity.TOP or Gravity.LEFT, f: LinearLayout.() -> Unit = {}): LinearLayout {
    val v = LinearLayout(ctx)
    v.orientation = LinearLayout.VERTICAL
    v.gravity = g
    v.f()
    return v
}

/** Schrift in dp statt sp: Anruf-Bildschirme dürfen bei großer Systemschrift nie überlaufen. */
fun text(ctx: Context, s: String, size: Float, color: Int = Ui.c.ink, w: Int = 400, center: Boolean = false, lines: Int = 1): TextView {
    val v = TextView(ctx)
    style(v, size, color, w)
    if (lines == 1) v.setSingleLine(true) else v.maxLines = lines
    v.ellipsize = TextUtils.TruncateAt.END
    if (center) v.gravity = Gravity.CENTER
    v.text = s
    return v
}

fun style(v: TextView, size: Float, color: Int, w: Int) {
    v.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size))
    v.setTextColor(color)
    v.typeface = if (w <= 300) Ui.light else if (w >= 500) Ui.med else Ui.reg
    v.includeFontPadding = false
}

fun field(ctx: Context, hint: String, value: String, type: Int, lines: Int = 1): EditText {
    val v = EditText(ctx)
    style(v, 17f, Ui.c.ink, 400)
    v.background = null
    v.setPadding(0, 0, 0, 0)
    v.inputType = type
    if (lines == 1) v.setSingleLine(true)
    v.gravity = if (lines == 1) Gravity.CENTER_VERTICAL or Gravity.LEFT else Gravity.TOP or Gravity.LEFT
    v.hint = hint
    v.setHintTextColor(Ui.c.mut)
    v.setText(value)
    v.setSelection(value.length)
    return v
}

/* ---------- Flächen ---------- */

/** Runde Fläche mit feinem Rand. up/down: Zeile einer Gruppe, die nach oben/unten weitergeht. */
/** low: Farbe am unteren Rand, der Verlauf läuft von oben nach unten. cam: Kamera in der Fläche (Mitte x, Mitte y, Radius in Pixeln), bis unter sie bleibt es fill. */
class Shape(val fill: Int, val stroke: Int, val r: Float, val up: Boolean = false, val down: Boolean = false, val low: Int = 0, val cam: FloatArray? = null) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val q = RectF()
    /** Milchige Karte: zeigt den Hintergrund weich verschwommen, damit Text darauf ruhig steht. */
    private val frost = fill != 0 && (fill == Ui.c.gl || fill == Ui.c.thick)
    private val strong = fill == Ui.c.thick
    private val night = Ui.c.dark
    private val at = FloatArray(2)
    private val m = Matrix()

    /** Verschwommenes Bild und Milchton. false: kein passender Hintergrund. */
    private fun milky(canvas: Canvas, rad: Float): Boolean {
        val pane = paneOf(this, at) ?: return false
        val pic = pane.soft ?: return false
        m.setScale(pane.softScale, pane.softScale)
        m.postTranslate(-at[0], -at[1])
        p.style = Paint.Style.FILL
        p.color = 0xFFFFFFFF.toInt()
        p.isFilterBitmap = true
        p.shader = BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }
        canvas.drawRoundRect(q, rad, rad, p)
        p.shader = null
        p.color = if (night) alpha(0xD4DEEA, if (strong) 0x4A else 0x26) else alpha(0xFFFFFF, if (strong) 0xD9 else 0x9E)
        canvas.drawRoundRect(q, rad, rad, p)
        return true
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val sw = if (stroke == 0) 0f else maxOf(1f, px(1f))
        val far = px(80f)
        q.set(b.left + sw / 2, b.top + sw / 2, b.right - sw / 2, b.bottom - sw / 2)
        if (up) q.top -= far
        if (down) q.bottom += far
        val rad = min(px(r), min(q.width(), q.height()) / 2)
        canvas.save()
        canvas.clipRect(b)
        val ice = frost && milky(canvas, rad)
        if (fill != 0 && !ice) {
            p.style = Paint.Style.FILL
            p.color = fill
            // Nach unten etwas heller: gibt der Fläche Tiefe.
            val from = maxOf(q.height() * 0.35f, if (cam != null) min(cam[1] + cam[2] + px(3f), q.height() * 0.7f) else 0f)
            if (low != 0) p.shader = LinearGradient(0f, q.top + from, 0f, q.bottom, fill, low, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(q, rad, rad, p)
            p.shader = null
        }
        if (stroke != 0) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = sw
            p.color = stroke
            canvas.drawRoundRect(q, rad, rad, p)
            if (ice && !up) {
                // Licht fällt von oben auf die Kante.
                val hi = if (night) 0x73 else 0xFF
                p.color = 0xFFFFFFFF.toInt()
                p.strokeWidth = px(1.2f)
                p.shader = LinearGradient(0f, q.top, 0f, q.top + px(34f), alpha(0xFFFFFF, hi), alpha(0xFFFFFF, 0), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(q, rad, rad, p)
                p.shader = null
            }
        }
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Fläche mit Tipp-Markierung, die immer die ganze runde Form ausfüllt. */
fun tapShape(fill: Int, stroke: Int, r: Float, up: Boolean = false, down: Boolean = false): Drawable =
    RippleDrawable(ColorStateList.valueOf(Ui.c.tapc), Shape(fill, stroke, r, up, down), Shape(Ui.c.white, 0, r, up, down))

/** Dasselbe für runde Knöpfe, aber aus Glas. */
fun tapGlass(fill: Int, stroke: Int, r: Float): Drawable =
    RippleDrawable(ColorStateList.valueOf(Ui.c.tapc), Lens(fill, stroke, r), Shape(Ui.c.white, 0, r))

val ease = PathInterpolator(0.32f, 0.72f, 0f, 1f)

fun View.tap(desc: String? = null, shrink: Boolean = true, f: () -> Unit) {
    isClickable = true
    if (desc != null) contentDescription = desc
    setOnClickListener { f() }
    if (shrink) setOnTouchListener { v, e ->
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(120).start()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(200).start()
        }
        false
    }
}

/** Verschwindender Inhalt nimmt keine Tipps mehr an. */
fun View.off() {
    isEnabled = false
    setOnTouchListener(null)
    if (this !is android.widget.AdapterView<*>) setOnClickListener(null)
    isClickable = false
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    if (this is android.view.ViewGroup) for (i in 0 until childCount) getChildAt(i)?.off()
}

/* ---------- Symbole ---------- */

object I {
    private const val C = "a8.5 8.5 0 1 0 0-17 8.5 8.5 0 0 0 0 17z"
    const val phone = "M5 4h3.5l1.8 4.5-2.3 1.6a12 12 0 0 0 5.9 5.9l1.6-2.3L20 15.5V19a1.6 1.6 0 0 1-1.7 1.6C10.6 20 4 13.4 3.4 5.7A1.6 1.6 0 0 1 5 4z"
    const val spk = "M4 9.5v5h3.5l4.5 4v-13l-4.5 4zM15.5 9a4.2 4.2 0 0 1 0 6M18 6.5a7.8 7.8 0 0 1 0 11"
    const val mic = "M9 9V6.5a3 3 0 0 1 6 0V11M14.6 13.6A3 3 0 0 1 9 12M5.5 11.5a6.5 6.5 0 0 0 10.7 5M18.5 11.5c0 .9-.2 1.7-.5 2.5M12 18v3M4 4l16 16"
    const val pause = "M8.5 5.5v13M15.5 5.5v13"
    const val play = "M8 5.5v13l10.5-6.5z"
    const val keys = "M6 6h.01M12 6h.01M18 6h.01M6 12h.01M12 12h.01M18 12h.01M6 18h.01M12 18h.01M18 18h.01"
    const val add = "M10 11.5a3.75 3.75 0 1 0 0-7.5 3.75 3.75 0 0 0 0 7.5zM3.5 20c.4-3.6 3-5.5 6.5-5.5s6.1 1.9 6.5 5.5M19 8v6M16 11h6"
    const val user = "M12 11.5a3.75 3.75 0 1 0 0-7.5 3.75 3.75 0 0 0 0 7.5zM5 20c.4-3.6 3.2-5.5 7-5.5s6.6 1.9 7 5.5"
    const val msg = "M12 4.5c-4.7 0-8.5 3-8.5 6.9 0 2.2 1.2 4.1 3.1 5.4L6 20.5l4-2.4c.7.1 1.3.2 2 .2 4.7 0 8.5-3 8.5-6.9S16.7 4.5 12 4.5z"
    const val more = "M6 12h.01M12 12h.01M18 12h.01"
    const val clock = "M12 20.5${C}M12 7.5V12l3 2"
    const val belloff = "M7 7.5A6 6 0 0 0 6 11c0 3.7-1.8 5.5-1.8 5.5h12.3M9.5 5.5A6 6 0 0 1 18 11c0 1.2.2 2.2.5 3M10 19.5a2.3 2.3 0 0 0 4 0M4 4l16 16"
    const val down = "M6 9.5l6 6 6-6"
    const val up = "M6 14.5l6-6 6 6"
    const val right = "M9.5 6l6 6-6 6"
    const val left = "M14.5 6l-6 6 6 6"
    const val exp = "M14 4.5h5.5V10M10 19.5H4.5V14M19.5 4.5l-6 6M4.5 19.5l6-6"
    const val plus = "M12 5v14M5 12h14"
    const val minus = "M5 12h14"
    const val cross = "M6 6l12 12M18 6L6 18"
    const val check = "M5 12.5l4.5 4.5L19 7.5"
    const val find = "M11 17.5a6.5 6.5 0 1 0 0-13 6.5 6.5 0 0 0 0 13zM16 16l4 4"
    const val slid = "M4 7.5h8.5M17.5 7.5H20M4 16.5h2.5M11.5 16.5H20M15 10a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5zM9 19a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5z"
    const val info = "M12 20.5${C}M12 11v5M12 8h.01"
    const val head = "M4.5 15v-3a7.5 7.5 0 0 1 15 0v3M4.5 14.5h3v5H6A1.5 1.5 0 0 1 4.5 18zM19.5 14.5h-3v5H18a1.5 1.5 0 0 0 1.5-1.5z"
    const val car = "M4 16.5v-4L6 7h12l2 5.5v4zM4 12.5h16M7 16.5v2M17 16.5v2"
    const val ear = "M8 3.5h8A1.5 1.5 0 0 1 17.5 5v14a1.5 1.5 0 0 1-1.5 1.5H8A1.5 1.5 0 0 1 6.5 19V5A1.5 1.5 0 0 1 8 3.5zM10.5 6h3"
    const val inn = "M17 7l-9 9M8 9v7h7"
    const val out = "M7 17l9-9M9 8h7v7"
    const val del = "M9 6h10.5v12H9l-5.5-6zM12 10l4 4M16 10l-4 4"
    const val block = "M12 20.5${C}M6 6l12 12"
    const val merge = "M7 4.5v3.5c0 3.5 5 3.5 5 7.5v4M17 4.5v3.5c0 3.5-5 3.5-5 7.5"
    const val swap = "M8 19.5v-15M4.5 8L8 4.5 11.5 8M16 4.5v15M12.5 16l3.5 3.5 3.5-3.5"
    const val note = "M4.5 19.5l1-4.5L16 4.5l3.5 3.5L9 18.5z"
    const val mail = "M4 6h16v12H4zM4 7l8 6 8-6"
    const val trash = "M5 7h14M9.5 7V4.5h5V7M7 7l.8 12.5h8.4L17 7"
}

private val token = Regex("[MmLlHhVvCcSsAaZz]|[-+]?(?:\\d+\\.?\\d*|\\.\\d+)")

/** Kleiner SVG-Pfad-Leser für die Symbole oben. */
fun svgPath(d: String): Path {
    val t = token.findAll(d).map { it.value }.toList()
    val out = Path()
    var i = 0
    var cmd = 'M'
    var x = 0f; var y = 0f; var sx = 0f; var sy = 0f; var cx = 0f; var cy = 0f
    var prev = ' '
    fun n() = t[i++].toFloat()
    while (i < t.size) {
        if (t[i][0].isLetter()) cmd = t[i++][0]
        val rel = cmd.isLowerCase()
        val ox = if (rel) x else 0f
        val oy = if (rel) y else 0f
        when (cmd.uppercaseChar()) {
            'M' -> { x = ox + n(); y = oy + n(); sx = x; sy = y; out.moveTo(x, y); prev = 'M'; cmd = if (rel) 'l' else 'L'; continue }
            'L' -> { x = ox + n(); y = oy + n(); out.lineTo(x, y) }
            'H' -> { x = ox + n(); out.lineTo(x, y) }
            'V' -> { y = oy + n(); out.lineTo(x, y) }
            'C' -> {
                val x1 = ox + n(); val y1 = oy + n(); cx = ox + n(); cy = oy + n(); x = ox + n(); y = oy + n()
                out.cubicTo(x1, y1, cx, cy, x, y)
            }
            'S' -> {
                val smooth = prev == 'C' || prev == 'S'
                val x1 = if (smooth) 2 * x - cx else x
                val y1 = if (smooth) 2 * y - cy else y
                cx = ox + n(); cy = oy + n(); x = ox + n(); y = oy + n()
                out.cubicTo(x1, y1, cx, cy, x, y)
            }
            'A' -> {
                val r = n(); n(); n(); val large = n() != 0f; val sweep = n() != 0f
                val ex = ox + n(); val ey = oy + n()
                arc(out, x, y, r, large, sweep, ex, ey)
                x = ex; y = ey
            }
            'Z' -> { out.close(); x = sx; y = sy }
        }
        prev = cmd.uppercaseChar()
    }
    return out
}

/** Kreisbogen als Bézierkurven (alle Symbole nutzen nur echte Kreise). */
private fun arc(o: Path, x0: Float, y0: Float, r0: Float, large: Boolean, sweep: Boolean, x1: Float, y1: Float) {
    val dx = (x0 - x1) / 2.0; val dy = (y0 - y1) / 2.0
    val h = sqrt(dx * dx + dy * dy)
    if (h < 1e-6) return
    val r = maxOf(r0.toDouble(), h)
    var k = sqrt(maxOf(0.0, r * r - h * h)) / h
    if (large == sweep) k = -k
    val cx = k * dy + (x0 + x1) / 2.0
    val cy = -k * dx + (y0 + y1) / 2.0
    val a0 = Math.atan2(y0 - cy, x0 - cx)
    var da = Math.atan2(y1 - cy, x1 - cx) - a0
    if (sweep && da < 0) da += 2 * PI
    if (!sweep && da > 0) da -= 2 * PI
    val seg = Math.ceil(abs(da) / (PI / 2) - 1e-6).toInt().coerceAtLeast(1)
    val s = da / seg
    val q = 4.0 / 3.0 * tan(s / 4)
    var a = a0
    for (j in 0 until seg) {
        val b = a + s
        o.cubicTo(
            (cx + r * (cos(a) - q * sin(a))).toFloat(), (cy + r * (sin(a) + q * cos(a))).toFloat(),
            (cx + r * (cos(b) + q * sin(b))).toFloat(), (cy + r * (sin(b) - q * cos(b))).toFloat(),
            (cx + r * cos(b)).toFloat(), (cy + r * sin(b)).toFloat()
        )
        a = b
    }
}

class Icon(ctx: Context, d: String, private val size: Float, color: Int, private val filled: Boolean = false, private val rot: Float = 0f) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var path = Path()
    private var width0 = 2f
    var d: String = ""
        set(v) {
            if (field == v) return
            field = v
            path = svgPath(v)
            width0 = if (v == I.keys || v == I.more) 3.2f else 2f
            invalidate()
        }
    var color: Int = color
        set(v) { field = v; invalidate() }

    init {
        this.d = d
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(px(size).toInt(), px(size).toInt())
    override fun onDraw(canvas: Canvas) {
        p.color = color
        p.style = if (filled) Paint.Style.FILL else Paint.Style.STROKE
        p.strokeWidth = width0
        canvas.save()
        canvas.scale(width / 24f, height / 24f)
        if (rot != 0f) canvas.rotate(rot, 12f, 12f)
        canvas.drawPath(path, p)
        canvas.restore()
    }
}

/* ---------- Personen ---------- */

data class Person(
    val name: String,
    val number: String,
    val label: String = "",
    val photo: Bitmap? = null,
    val known: Boolean = true,
    val contactId: Long = 0
) {
    val tint: Int get() = if (known) ((name.trim().hashCode() * -1640531527) ushr 16) % 5 else 4
    val color: Int get() = Ui.c.tint(tint)
    val initials: String
        get() {
            if (!known) return "?"
            val w = name.split(' ', '-').map { p -> p.dropWhile { !it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
            if (w.isEmpty()) return "?"
            return (w.first().take(1) + if (w.size > 1) w.last().take(1) else "").uppercase()
        }
}

class Avatar(ctx: Context, private val size: Float, private val font: Float, private val ring: Float = 0f) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val b = Rect()
    private var who: Person? = null
    private var shader: BitmapShader? = null
    private val m = Matrix()
    private val col = Ui.c
    var icon: Path? = null
    var dim = 1f
        set(v) { field = v; invalidate() }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun set(w: Person): Avatar {
        if (w != who) {
            who = w
            shader = w.photo?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            invalidate()
        }
        return this
    }

    override fun onMeasure(w: Int, h: Int) {
        val want = px(size + 2 * ring).toInt()
        fun fit(s: Int) = if (MeasureSpec.getMode(s) == MeasureSpec.UNSPECIFIED) want else min(want, MeasureSpec.getSize(s))
        val s = min(fit(w), fit(h))
        setMeasuredDimension(s, s)
    }

    override fun onDraw(canvas: Canvas) {
        val w = who ?: return
        val tone = col.tint(w.tint)
        val k = width / (size + 2 * ring)
        val c = width / 2f
        val r = size / 2 * k
        val a = (dim * 255).toInt()
        p.style = Paint.Style.FILL
        p.shader = null
        if (ring > 0) {
            p.color = alpha(tone, 0x14)
            canvas.drawCircle(c, c, r + ring * k, p)
            p.color = alpha(tone, 0x2E)
            canvas.drawCircle(c, c, r + ring * 0.44f * k, p)
        }
        val s = shader
        val ph = w.photo
        if (s != null && ph != null) {
            val z = 2 * r / min(ph.width, ph.height)
            m.setScale(z, z)
            m.postTranslate(c - ph.width * z / 2, c - ph.height * z / 2)
            s.setLocalMatrix(m)
            p.color = alpha(0xFFFFFF, a)
            p.shader = s
            canvas.drawCircle(c, c, r, p)
            p.shader = null
        } else {
            p.color = alpha(tone, a)
            canvas.drawCircle(c, c, r, p)
        }
        val ic = icon
        if (ic != null) {
            p.color = if (ph != null) col.white else col.onTint
            p.style = Paint.Style.STROKE
            p.strokeCap = Paint.Cap.ROUND
            p.strokeWidth = 1.8f
            canvas.save()
            canvas.translate(c, c)
            val z = r * 0.86f / 24f
            canvas.scale(z, z)
            canvas.translate(-12f, -12f)
            canvas.drawPath(ic, p)
            canvas.restore()
        } else if (ph == null) {
            p.color = col.onTint
            p.typeface = if (font >= 40) Ui.light else Ui.reg
            p.textSize = font * k
            p.textAlign = Paint.Align.CENTER
            p.getTextBounds("H", 0, 1, b)
            canvas.drawText(w.initials, c, c + b.height() / 2f, p)
        }
    }
}

/** Wellen-Hintergrund aus Carbon OS. */
class Waves(ctx: Context, private val hideCam: Boolean = false) : View(ctx) {
    // hideCam: oben echtes Schwarz, in dem die Kamera verschwindet. Läuft nach unten unsichtbar in den Hintergrund aus.
    private var top: LinearGradient? = null
    private val fills = ArrayList<Pair<Path, LinearGradient>>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var tint = Ui.c.waveTint
        set(v) { if (field != v) { field = v; build(); invalidate() } }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = build()

    private fun build() {
        fills.clear()
        pic = null
        dull = null
        if (width == 0 || height == 0) return
        top = if (hideCam && Ui.c.dark) LinearGradient(0f, px(90f), 0f, px(260f), 0xFF000000.toInt(), Ui.c.bg, Shader.TileMode.CLAMP) else null
        val sx = width / 390f; val sy = height / 844f
        val a = if (Ui.c.dark) 0x2B else 0x42
        for (w in list) {
            val path = Path()
            val n = w.first
            path.moveTo(n[0] * sx, n[1] * sy)
            path.cubicTo(n[2] * sx, n[3] * sy, n[4] * sx, n[5] * sy, n[6] * sx, n[7] * sy)
            path.cubicTo(n[8] * sx, n[9] * sy, n[10] * sx, n[11] * sy, n[12] * sx, n[13] * sy)
            path.lineTo(430 * sx, 864 * sy)
            path.lineTo(-20 * sx, 864 * sy)
            path.close()
            val y = w.second * sy
            fills.add(path to LinearGradient(0f, y, 0f, y + (864 * sy - y) * 0.6f, alpha(tint, a), alpha(tint, 0), Shader.TileMode.CLAMP))
        }
    }

    private var pic: Bitmap? = null
    private var dull: Bitmap? = null
    /** Ganz klein gerechnet: vergrößert wirkt es wie durch Milchglas. */
    fun blurred(): Bitmap? = dull ?: picture()?.let { a ->
        // Stufenweise klein und wieder größer: so entsteht ein weicher Verlauf ohne sichtbare Kanten.
        var b = a
        repeat(5) { b = Bitmap.createScaledBitmap(b, maxOf(2, b.width / 2), maxOf(2, b.height / 2), true) }
        repeat(3) { b = Bitmap.createScaledBitmap(b, b.width * 2, b.height * 2, true) }
        b.also { dull = it }
    }
    val blurScale get() = dull?.let { width / it.width.toFloat() } ?: 1f
    /** Halb so großes Abbild für die Glas-Knöpfe. */
    fun picture(): Bitmap? {
        if (width == 0 || height == 0) return null
        return pic ?: Bitmap.createBitmap((width + 1) / 2, (height + 1) / 2, Bitmap.Config.ARGB_8888).also {
            val c = Canvas(it)
            c.scale(0.5f, 0.5f)
            onDraw(c)
            pic = it
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Ui.c.bg)
        top?.let {
            p.style = Paint.Style.FILL
            p.color = Color.WHITE
            p.shader = it
            canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), px(260f)), 0f, 0f, p)
            p.shader = null
        }
        for ((path, g) in fills) {
            p.style = Paint.Style.FILL
            p.color = Color.WHITE
            p.shader = g
            canvas.drawPath(path, p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = px(1f)
            p.color = alpha(tint, if (Ui.c.dark) 0x42 else 0x66)
            canvas.drawPath(path, p)
        }
    }

    private companion object {
        fun w(top: Float, vararg f: Float) = f to top
        val list = listOf(
            w(208f, -20f, 250f, 70f, 170f, 150f, 350f, 250f, 260f, 350f, 170f, 390f, 170f, 430f, 210f),
            w(303f, -20f, 350f, 90f, 260f, 160f, 450f, 270f, 350f, 380f, 250f, 400f, 280f, 430f, 300f),
            w(400f, -20f, 470f, 70f, 390f, 190f, 560f, 290f, 460f, 390f, 360f, 400f, 390f, 430f, 410f),
            w(530f, -20f, 600f, 100f, 510f, 180f, 680f, 290f, 590f, 400f, 500f, 410f, 530f, 430f, 540f)
        )
    }
}

/** Die kleinen Sprach-Balken in der Mini-Leiste. */
class Bars(ctx: Context, private val moving: Boolean) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val h0 = floatArrayOf(10f, 18f, 22f, 14f, 8f)
    private val green = Ui.c.okt
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(px(27f).toInt(), px(22f).toInt())
    override fun onDraw(canvas: Canvas) {
        p.color = green
        val t = System.nanoTime() / 1e9
        for (i in 0..4) {
            val k = if (moving) (0.7 + 0.3 * sin(t * 5 + i * 1.7)).toFloat() else 1f
            val h = px(h0[i]) * k
            val x = px(i * 6f)
            canvas.drawRoundRect(RectF(x, (height - h) / 2, x + px(3f), (height + h) / 2), px(1.5f), px(1.5f), p)
        }
        if (moving) postInvalidateOnAnimation()
    }
}

/* ---------- Knöpfe ---------- */

/** Runder Knopf mit Symbol. */
fun iconBtn(ctx: Context, d: String, size: Int, icon: Float, desc: String, fill: Int = Ui.c.gl, stroke: Int = Ui.c.st, color: Int = Ui.c.ink, filled: Boolean = false, rot: Float = 0f, f: () -> Unit): FrameLayout {
    val v = FrameLayout(ctx)
    v.background = if (fill == 0) tapShape(0, 0, PILL) else tapGlass(fill, stroke, PILL)
    v.minimumWidth = dp(size)
    v.minimumHeight = dp(size)
    v.put(Icon(ctx, d, icon, color, filled, rot), WRAP, WRAP, Gravity.CENTER)
    v.tap(desc, true, f)
    return v
}

fun callBtn(ctx: Context, accept: Boolean, size: Int, icon: Float, desc: String, f: () -> Unit) =
    iconBtn(ctx, I.phone, size, icon, desc, if (accept) Ui.c.ok else Ui.c.no, 0, Ui.c.white, true, if (accept) 0f else 135f, f)

/** Pille mit optionalem Symbol. */
fun pill(ctx: Context, s: String, size: Float, d: String? = null, icon: Float = 19f, fill: Int = Ui.c.gl, stroke: Int = Ui.c.st, color: Int = Ui.c.ink, w: Int = 400, filled: Boolean = false, rot: Float = 0f, side: Int = 18, gap: Int = 8, f: () -> Unit): LinearLayout {
    val v = row(ctx, Gravity.CENTER)
    v.background = if (fill == 0) tapShape(fill, stroke, PILL) else tapGlass(fill, stroke, PILL)
    v.pad(side, 0, side, 0)
    if (d != null) v.add(Icon(ctx, d, icon, color, filled, rot), r = gap)
    v.add(text(ctx, s, size, color, w))
    v.tap(s, true, f)
    return v
}

/** Rundes Bedienelement mit Beschriftung darunter, ein/aus. */
class Toggle(ctx: Context, size: Int, icon: Float, label: Float, private val inPop: Boolean, f: () -> Unit) : LinearLayout(ctx) {
    private val btn = FrameLayout(ctx)
    private val ic = Icon(ctx, I.more, icon, Ui.c.ink)
    private val tx = text(ctx, "", label, w = if (label >= 14f || inPop) 500 else 400, center = true)
    private var last: Boolean? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false
        btn.put(ic, WRAP, WRAP, Gravity.CENTER)
        btn.tap(null, true, f)
        add(btn, size, size)
        tx.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        add(tx, WRAP, WRAP, t = 6)
    }

    fun set(d: String, s: String, on: Boolean, enabled: Boolean = true): Toggle {
        ic.d = d
        tx.text = s
        btn.contentDescription = if (on) "$s, ein" else s
        btn.isEnabled = enabled
        alpha = if (enabled) 1f else 0.4f
        if (last != on) {
            last = on
            val c = Ui.c
            btn.background = if (on) tapGlass(c.ink, 0, PILL)
            else tapGlass(if (inPop) c.inPop else c.gl, if (inPop) c.inPopSt else c.st, PILL)
            ic.color = if (on) (if (c.dark) c.bg else c.white) else c.ink
        }
        return this
    }
}

/** iOS-artiger Schalter. */
class Switch(ctx: Context, on: Boolean) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var pos = if (on) 1f else 0f
    private var from = pos
    private var start = 0L
    var on = on
        set(v) { if (field != v) { field = v; from = pos; start = System.nanoTime(); invalidate() } }
    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(px(52f).toInt(), px(32f).toInt())
    override fun onDraw(canvas: Canvas) {
        val to = if (on) 1f else 0f
        val t = if (start == 0L) 1f else min(1f, (System.nanoTime() - start) / 220e6f)
        pos = from + (to - from) * (1 - (1 - t) * (1 - t) * (1 - t))
        val c = Ui.c
        p.color = if (on) c.ac else c.thick
        val r = height / 2f
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), r, r, p)
        p.color = if (on) c.aci else if (c.dark) c.ink else 0xFF8A857B.toInt()
        canvas.drawCircle(r + pos * (width - 2 * r), r, px(13f), p)
        if (t < 1f) postInvalidateOnAnimation()
    }
}

/** Lässt eine Bewegung wie eine Feder ankommen. */
class SpringMove(private val secs: Float, private val response: Float, private val damping: Float) : android.animation.TimeInterpolator {
    override fun getInterpolation(x: Float) = if (x >= 1f) 1f else spring(x * secs, response, damping)
}

/** Reihe gleich breiter Felder, unter der eine Glas-Markierung zum gewählten Feld gleitet. */
class Slider(ctx: Context, private val n: Int, inset: Int, private var at: Int) : FrameLayout(ctx) {
    private val mark = View(ctx)
    val cells = row(ctx)

    init {
        mark.background = tapGlass(Ui.c.ac, 0, PILL)
        put(row(ctx) {
            clipChildren = false
            pad(inset, inset, inset, inset)
            add(mark, 0, MATCH, 1f)
            for (i in 1 until n) add(View(ctx), 0, MATCH, 1f)
        })
        cells.pad(inset, inset, inset, inset)
        put(cells)
    }

    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(c, l, t, r, b)
        if (c) { mark.animate().cancel(); mark.translationX = at * mark.width.toFloat() }
    }

    fun slide(to: Int) {
        at = to
        if (mark.width == 0) return
        mark.animate().translationX(to * mark.width.toFloat()).setDuration(620).setInterpolator(SpringMove(0.62f, 0.38f, 0.8f)).start()
    }
}

/** Zwei-Wege-Auswahl als Pille. */
fun segment(ctx: Context, a: String, b: String, first: Boolean, f: (Boolean) -> Unit): FrameLayout {
    var on = first
    val v = Slider(ctx, 2, 4, if (first) 0 else 1)
    v.background = Shape(Ui.c.gl, Ui.c.st, PILL)
    val c = Ui.c
    val l = listOf(a, b).map { text(ctx, it, 16f, c.ink, 500, center = true) }
    fun draw() {
        for ((i, t) in l.withIndex()) {
            val me = on == (i == 0)
            t.setTextColor(if (me) c.aci else c.ink)
            t.contentDescription = if (me) "${t.text}, ausgewählt" else t.text
        }
    }
    for ((i, t) in l.withIndex()) {
        t.tap(null, false) { if (on != (i == 0)) { on = i == 0; v.slide(i); draw(); f(on) } }
        v.cells.add(t, 0, MATCH, 1f)
    }
    draw()
    return v
}
