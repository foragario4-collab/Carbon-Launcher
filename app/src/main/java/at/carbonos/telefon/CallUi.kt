package at.carbonos.telefon

import android.content.Context
import android.view.animation.PathInterpolator
import android.graphics.RenderEffect
import android.graphics.Matrix
import android.graphics.BitmapShader
import android.graphics.Bitmap
import android.animation.ValueAnimator
import android.animation.AnimatorListenerAdapter
import android.animation.Animator
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.min

enum class Phase { RING, DIAL, ACTIVE, HOLD, END, SIM }

data class Route(val id: Int, val name: String, val icon: String, val on: Boolean)

/** Alles, was die Anruf-Ansichten wissen müssen. */
data class CallVm(
    val p: Person,
    val phase: Phase,
    val since: Long = 0,
    val endSecs: Long = 0,
    val mute: Boolean = false,
    val spk: Boolean = false,
    val canHold: Boolean = true,
    val canMerge: Boolean = false,
    val other: Person? = null,
    val second: Person? = null,
    val routes: List<Route> = emptyList(),
    val sims: List<String> = emptyList(),
    val quick: List<String> = emptyList(),
    val swipe: Boolean = false,
    val canPop: Boolean = true,
    val note: String = "",
    val noteName: String = "",
    val wait: String = ""
)

enum class A {
    ACCEPT, DECLINE, QUICK, OWN_MSG, REMIND, SILENCE, BLOCK, HANG, SPEAKER, MUTE, HOLD, TONE, ADD, MESSAGE, NOTE,
    ROUTE, SWAP, MERGE, TAKE_HOLD, TAKE_END, REFUSE, FULL, POP, MINI, SHEET, REDIAL, DONE, CONTACT, SIM, WAIT
}

typealias Act = (A, Any?) -> Unit

fun clock(secs: Long): String {
    val s = maxOf(0, secs)
    val two = { n: Long -> n.toString().padStart(2, '0') }
    return if (s >= 3600) "${s / 3600}:${two(s / 60 % 60)}:${two(s % 60)}" else "${s / 60}:${two(s % 60)}"
}

fun statusOf(v: CallVm): String {
    val t = if (v.since > 0) clock((System.currentTimeMillis() - v.since) / 1000) else "0:00"
    return when (v.phase) {
        Phase.RING -> "Eingehender Anruf"
        Phase.DIAL -> "Ruft an …"
        Phase.SIM -> "SIM-Karte wählen"
        Phase.HOLD -> "Pausiert · $t"
        Phase.END -> if (v.endSecs > 0) "Beendet · ${clock(v.endSecs)}" else "Beendet"
        Phase.ACTIVE -> t
    }
}

/**
 * Zeichnet, was um und auf einer schwebenden Fläche liegt: weicher Schatten oder indirektes Licht außen,
 * Lichtkante wie bei Glas und innen eine leichte Wölbung. Die Fläche q darf sich bei jedem Bild ändern.
 */
class Skin(private val moving: Boolean) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val e = RectF()
    private val night = Ui.c.dark
    private val dark = Ui.c.shadow
    private val fill = Ui.c.pop
    private val t0 = System.nanoTime()
    val q = RectF()
    var rad = 0f
    /** Weicher Schatten nach unten, 0 = keiner. */
    var blur = 20f
    /** Farbe der indirekten Beleuchtung, rundherum überall gleich hell (0 = keine), und wie kräftig sie ist. */
    var glow = 0
    var power = 1f
    /** Atmet langsam, solange es klingelt. */
    var breathe = false
    /** 1 = echtes Schwarz ohne Aufhellung innen, auf OLED sind die Pixel dort aus. */
    var black = 0f
    /** Kamera (Mitte x, Mitte y, Radius). Die Stelle bleibt trotz Lichteffekten echt schwarz. */
    var cam: FloatArray? = null

    val alive get() = moving && breathe && glow != 0

    private fun ring(canvas: Canvas, inset: Float, width: Float) {
        e.set(q.left + inset, q.top + inset, q.right - inset, q.bottom - inset)
        val k = maxOf(0f, rad - inset)
        p.style = Paint.Style.STROKE
        p.strokeWidth = width
        canvas.drawRoundRect(e, k, k, p)
    }

    private fun secs() = if (moving && breathe) (System.nanoTime() - t0) / 1e9 else 0.0
    private fun light() = power * (0.86 + 0.14 * kotlin.math.sin(secs() * 2.4)).toFloat()

    /** Außen, vor der Fläche zeichnen. */
    fun under(canvas: Canvas) {
        if (blur > 0f && !(night && glow != 0)) {
            p.style = Paint.Style.FILL
            p.color = fill
            p.setShadowLayer(px(blur), 0f, px(blur * 0.4f), dark)
            canvas.drawRoundRect(q, rad, rad, p)
            p.clearShadowLayer()
        }
        if (glow != 0) {
            // Viele hauchdünne Ringe, die nach außen weich auslaufen.
            val a = light() * 27
            for (i in 1..HALO) {
                p.color = alpha(glow, (a * (1 - i / (HALO + 1f))).toInt())
                ring(canvas, 0f, px(i * 2.2f))
            }
        }
    }

    /** Kanten und Licht, nach dem Inhalt zeichnen. */
    fun over(canvas: Canvas) {
        val w = 0xFFFFFF
        val open = 1 - black
        if (night && open > 0.01f) {
            p.color = 0xFFFFFFFF.toInt()
            p.shader = LinearGradient(0f, q.top, 0f, q.bottom, alpha(w, 0x02), alpha(w, (0x0D * open).toInt()), Shader.TileMode.CLAMP)
            for (i in 1..5) ring(canvas, px(i * 1.25f + 0.5f), px(i * 2.5f))
            p.shader = null
        }
        // Das Licht vom Rand darf die Kamera nicht berühren, sonst sieht man ihren Kreis.
        val c = cam
        if (c != null && open > 0.01f) {
            val far = c[2] + px(7f)
            p.style = Paint.Style.FILL
            p.color = 0xFFFFFFFF.toInt()
            p.shader = RadialGradient(c[0], c[1], far, intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt(), 0), floatArrayOf(0f, (c[2] + px(1.5f)) / far, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(c[0], c[1], far, p)
            p.shader = null
        }
        if (glow == 0) {
            p.color = 0xFFFFFFFF.toInt()
            p.shader = LinearGradient(q.left, q.top, q.left + q.width() * 0.75f, q.bottom,
                intArrayOf(alpha(w, if (night) 0x8C else 0xFF), alpha(w, if (night) 0x2B else 0xB0), alpha(w, if (night) 0x24 else 0x90), alpha(w, if (night) 0xB8 else 0xFF)),
                floatArrayOf(0f, 0.35f, 0.6f, 1f), Shader.TileMode.CLAMP)
            ring(canvas, px(0.75f), px(1.5f))
            p.shader = null
        } else {
            // Das Licht streift auch die Innenkante, dazu eine feine, überall gleiche Linie.
            if (open > 0.01f) for (i in 1..5) { p.color = alpha(glow, (light() * 11 * open).toInt()); ring(canvas, px(i * 0.9f), px(i * 1.8f)) }
            p.color = alpha(glow, (light() * 200).toInt())
            ring(canvas, px(0.6f), px(1.2f))
        }
    }

    private companion object { const val HALO = 12 }
}

/** Legt eine Skin um sein erstes Kind. */
class PopHost(ctx: Context, private val r: Float, glow: Int, moving: Boolean) : FrameLayout(ctx), Pane {
    override val back: Bitmap? get() = null
    private val skin = Skin(moving).also { it.glow = glow; it.breathe = moving }

    init {
        setWillNotDraw(false)
        clipToPadding = false
        clipChildren = false
    }

    override fun onDraw(canvas: Canvas) {
        val c = getChildAt(0) ?: return
        skin.q.set(c.left.toFloat(), c.top.toFloat(), c.right.toFloat(), c.bottom.toFloat())
        skin.rad = min(px(r), min(skin.q.width(), skin.q.height()) / 2)
        skin.under(canvas)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (childCount == 0) return
        skin.over(canvas)
        if (skin.alive) postInvalidateOnAnimation()
    }
}

/** Bewegung wie eine Feder: schnell los, minimal darüber hinaus, ruhig ankommen. t in Sekunden. */
fun spring(t: Float, response: Float, damping: Float): Float {
    if (t <= 0f) return 0f
    val w = 2 * Math.PI / response
    val d = w * Math.sqrt(1.0 - damping * damping)
    val e = Math.exp(-damping * w * t)
    return (1 - e * (Math.cos(d * t) + damping * w / d * Math.sin(d * t))).toFloat()
}

fun soft(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k

/* ===================== Pop-up von oben ===================== */

enum class Pop { RING, QUICK, CALL, MINI }

/**
 * Kamera-Ausschnitt, alles in dp. top: Höhe der Statusleiste, cam: Breite der Kamera, mid: Mitte der Kamera von oben.
 * cx: Mitte der Kamera von links. r: Rundung der Pop-up-Ecken, passend zur Bildschirmecke.
 * touch: Darf das Pop-up auch auf Höhe der Statusleiste angetippt werden?
 */
data class Notch(val top: Int, val cam: Int, val mid: Int, val touch: Boolean, val cx: Int = 206, val r: Float = 40f, val dot: Int = 0) {
    // dot: so viel bleibt rechts für Androids Zugriffspunkt (Mikrofon, Kamera, Standort) frei, ab Bildschirmrand.

    /** Innenabstand, bei dem runde Knöpfe überall gleich weit von der Rundung weg sind. */
    val pad: Int get() = maxOf(14, Math.ceil((r - 22 - (r - 28) / 1.41421f).toDouble()).toInt())
    /** Höhe der Mini-Leiste: immer etwas größer als die Kamera. */
    val bar: Int get() = maxOf(36, cam.coerceAtMost(60) + 8)

    companion object { const val GAP = 6 }
}

/** Versteht, was in einem Namen zusammengehört. */
object Naming {
    private val tied = setOf("von", "vom", "van", "de", "der", "den", "di", "da", "del", "la", "le", "el", "al", "bin", "ibn", "zu", "zum", "zur", "und", "u.", "&", "+", "-", "st.")
    private val title = setOf("dr.", "dr", "prof.", "prof", "mag.", "mag", "ing.", "dipl.-ing.", "di", "med.", "univ.", "herr", "frau", "fr.", "hr.", "familie", "fam.")
    private val tail = setOf("gmbh", "kg", "ag", "og", "eu", "e.u.", "jun.", "sen.", "jr.", "sr.", "bsc", "msc", "ma", "mba", "gesmbh")

    /** Nummern und Hinweise wie „Unterdrückte Nummer“ gehören immer in eine Zeile. */
    fun whole(p: Person) = p.name.none { it.isLetter() } || !p.known && (p.name.startsWith("Unterdrückt") || p.name.contains("Nummer"))

    fun cuts(p: Person): List<Pair<String, String>> {
        val w = p.name.split(' ').filter { it.isNotEmpty() }
        if (whole(p) || w.size < 2) return emptyList()
        return (1 until w.size).map { w.take(it).joinToString(" ") to w.drop(it).joinToString(" ") }
    }

    /** Wie unnatürlich ist diese Trennung? 0 = Vorname / Nachname. */
    fun cost(a: String, b: String): Float {
        val x = a.lowercase().split(' ')
        val y = b.lowercase().split(' ')
        var c = 0f
        if (x.last() in tied) c += 500
        if (y.all { it in tail } || y[0] in tail) c += 200
        if (x.all { it in title }) c += 60
        // „Eva Maria / Huber“ vor „Eva / Maria Huber“, „Anna / van der Berg“ bleibt beisammen.
        c += 25 * y.dropLast(1).count { it !in tied && it !in tail }.let { if (y.last() in tail) it - 1 else it }.coerceAtLeast(0)
        return c
    }
}

/**
 * Das Pop-up ist eine einzige Fläche, die zwischen ihren Formen fließt: aus der Kamera heraus, vom Klingeln ins Gespräch,
 * klein um die Kamera und zurück. Der alte Inhalt löst sich dabei weich auf, der neue erscheint.
 *
 * Gerechnet wird in einem gedachten Raum, der so breit wie das große Fenster ist (Mitte = Bildschirmmitte).
 * Während der Bewegung ist das Fenster groß genug für beide Formen, danach schrumpft es auf das Nötige,
 * damit man daneben alles antippen kann. frame meldet dem Dienst jede Änderung von winW, winH und winX.
 */
class PopView(ctx: Context, private val moving: Boolean, var notch: Notch? = null, private val act: Act) : FrameLayout(ctx), Pane {
    private var key: Any? = null
    private val live = ArrayList<(CallVm) -> Unit>()
    private var vm: CallVm? = null
    private var x0 = 0f
    private var y0 = 0f
    private var mode = Pop.RING

    var frame: () -> Unit = {}
    var winW = 0
        private set
    var winH = 0
        private set
    var winX = 0
        private set

    private var skin: Skin? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val from = RectF()
    private val to = RectF()
    private var radFrom = 0f
    private var radTo = 0f
    private var body: View? = null
    private var gone: View? = null
    private val goneAt = RectF()
    private var face: Bitmap? = null
    private var faceOld: Bitmap? = null
    private var mixed = 1f
    private var run: ValueAnimator? = null
    private var waiting = false
    private var leaving = false

    override val back: Bitmap? get() = face
    override val backX: Float get() = to.left - left0()
    override val backY: Float get() = to.top

    init {
        clipChildren = false
        clipToPadding = false
        setWillNotDraw(false)
    }

    /** Breite des großen Fensters, gleichzeitig Breite des gedachten Raums. */
    private val full get() = min(px(Ui.w), px(460f)).toInt()
    private fun left0() = full / 2 + winX - winW / 2
    /** Mitte der Kamera im gedachten Raum. */
    private fun camX(n: Notch) = full / 2 + px(n.cx.toFloat()) - px(Ui.w) / 2

    fun show(v: CallVm, m: Pop) = Ui.island(notch != null) { build(v, m) }

    private fun build(v: CallVm, m: Pop) {
        val notch = notch
        val k = listOf(m, notch, v.p, v.quick.takeIf { m == Pop.QUICK })
        vm = v
        if (k != key) {
            // Nur der Name kam nach: Inhalt tauschen, nicht noch einmal aufklappen.
            val same = key != null && mode == m
            val first = key == null
            key = k
            mode = m
            live.clear()
            if (m == Pop.RING || m == Pop.CALL) plan(v.p, m, notch) else beside = false
            val b = when (m) {
                Pop.RING -> ring(v)
                Pop.QUICK -> quick(v)
                Pop.CALL -> call(v)
                Pop.MINI -> if (notch != null && notch.touch) island(v, notch) else mini(v)
            }
            // Die schwarze Fläche reicht bis ganz nach oben. Liegt sie über der Statusleiste, rückt auch der Inhalt hoch:
            // kurze Namen neben die Kamera, lange direkt darunter. Sonst beginnt er unter der Statusleiste.
            if (notch != null && m != Pop.MINI) {
                val side = notch.pad
                val y = if (beside) side - 2 else (if (notch.touch) notch.mid + notch.cam.coerceAtMost(60) / 2 + 6 else notch.top + 8) - Notch.GAP
                b.pad(side, maxOf(y, side - 2), side, side)
            }
            b.isClickable = true
            live.forEach { it(v) }
            place(b, v, same, first)
        }
        live.forEach { it(v) }
    }

    private fun place(b: View, v: CallVm, same: Boolean, first: Boolean) {
        val notch = notch
        val big = mode != Pop.MINI
        val s = skin ?: Skin(moving).also { skin = it }
        val old = body
        // Dort anfangen, wo die Fläche gerade ist, auch mitten in einer Bewegung.
        if (first) start(from, notch) else from.set(s.q)
        radFrom = if (first) from.height() / 2 else s.rad
        measureTo(b, notch, big)
        radTo = min(px(notch?.r ?: 36f), min(to.width(), to.height()) / 2)
        s.blur = if (big) 20f else 9f
        s.glow = if (notch != null || mode == Pop.RING || mode == Pop.QUICK) v.p.color else 0
        s.breathe = mode == Pop.RING || mode == Pop.QUICK
        // Kamera innerhalb der Fläche. Bei sehr breiter Notch oder ohne Kamera gibt es keinen Punkt, um den es schwarz sein muss.
        s.cam = notch?.takeIf { it.cam <= 70 }?.let { floatArrayOf(camX(it), px(it.mid.toFloat()), px(it.cam / 2f)) }
        run?.cancel()
        gone?.let { removeView(it) }
        gone = null
        if (old != null) {
            if (same || !moving) removeView(old)
            else { gone = old; goneAt.set(old.left + left0().toFloat(), old.top.toFloat(), old.right + left0().toFloat(), old.bottom.toFloat()); old.off() }
        }
        faceOld = if (same) null else face
        face = if (big) paint(v.p.color, notch) else null
        body = b
        addView(b, LayoutParams(WRAP, WRAP, 0))
        val power = if (s.breathe) 1f else 0.62f
        val black = if (notch != null && !big) 1f else 0f
        if (same || !moving) { settle(power, black); return }
        val p0 = if (first) power else s.power
        val b0 = if (first) 1f else s.black
        s.q.set(from)
        s.rad = radFrom
        mixed = 0f
        window(maxOf(from.bottom, to.bottom))
        val grow = to.width() * to.height() >= from.width() * from.height()
        val a = ValueAnimator.ofFloat(0f, 0.72f)
        a.duration = 720
        a.interpolator = android.view.animation.LinearInterpolator()
        a.addUpdateListener { step(it.animatedValue as Float, grow, p0, power, b0, black) }
        a.addListener(object : AnimatorListenerAdapter() {
            private var stopped = false
            override fun onAnimationCancel(x: Animator) { stopped = true }
            override fun onAnimationEnd(x: Animator) { if (!stopped) settle(power, black) }
        })
        run = a
        step(0f, grow, p0, power, b0, black)
        // Beim ersten Mal erst loslaufen, wenn das Fenster wirklich da ist, sonst fehlt der Anfang der Bewegung.
        if (isAttachedToWindow) a.start() else waiting = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (waiting) { waiting = false; postOnAnimation { run?.start() } }
    }

    /** Woraus das Pop-up wächst und wohin es verschwindet: die Kamera, ohne Kamera der obere Bildschirmrand. */
    private fun start(o: RectF, n: Notch?) {
        if (n == null) { o.set(full / 2 - px(70f), -px(64f), full / 2 + px(70f), -px(20f)); return }
        val h = px(minOf(n.cam, 60) + 2f)
        val w = px(n.cam.coerceIn(20, 200) + 2f)
        val y = px(n.mid.toFloat())
        o.set(camX(n) - w / 2, y - h / 2, camX(n) + w / 2, y + h / 2)
    }

    /** Größe und Lage der fertigen Form. */
    private fun measureTo(b: View, n: Notch?, big: Boolean) {
        val side = px(if (big && n != null) Notch.GAP.toFloat() else 12f)
        val room = (full - 2 * side).toInt()
        b.measure(MeasureSpec.makeMeasureSpec(room, if (big) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val w = b.measuredWidth.toFloat()
        val h = b.measuredHeight.toFloat()
        val y = px(when {
            n == null -> 6f
            big -> Notch.GAP.toFloat()
            n.touch -> maxOf(2, n.mid - n.bar / 2).toFloat()
            else -> n.top + 6f
        })
        val cx = if (!big && n != null && n.touch) camX(n) else full / 2f
        val x = Math.round(cx - w / 2).toFloat()
        to.set(x, Math.round(y).toFloat(), x + w, Math.round(y) + h)
    }

    /** Ein Bild der Bewegung. t in Sekunden. */
    private fun step(t: Float, grow: Boolean, p0: Float, p1: Float, b0: Float, b1: Float) {
        val s = skin ?: return
        // Beim Öffnen eilt die Breite voraus, beim Schließen die Höhe. Das wirkt wie ein Tropfen statt wie ein Rechteck.
        val kx = spring(t, if (grow) 0.38f else 0.46f, 0.82f)
        val ky = spring(t, if (grow) 0.46f else 0.38f, 0.84f)
        val cx = mix(from.centerX(), to.centerX(), kx)
        val w = maxOf(px(8f), mix(from.width(), to.width(), kx))
        val top = mix(from.top, to.top, ky)
        val h = maxOf(px(8f), mix(from.height(), to.height(), ky))
        s.q.set(cx - w / 2, top, cx + w / 2, top + h)
        s.rad = min(mix(radFrom, radTo, soft(t / 0.3f)), min(w, h) / 2)
        mixed = soft((t - 0.02f) / 0.26f)
        s.power = mix(p0, p1, mixed)
        s.black = mix(b0, b1, mixed)
        gone?.let {
            val k = soft((t - 0.02f) / 0.18f)
            it.alpha = 1 - k
            fade(it, if (grow) 1 + 0.05f * k else 1 - 0.16f * k, goneAt, k)
        }
        body?.let {
            val k = if (leaving) 1f else soft((t - 0.05f) / 0.2f)
            it.alpha = k
            fade(it, if (grow) 0.9f + 0.1f * kx else 1.12f - 0.12f * ky, to, 1 - k)
        }
        invalidate()
    }

    /** Skaliert um die Mitte oben und zeichnet weich, solange sich der Inhalt auflöst. */
    private fun fade(v: View, scale: Float, at: RectF, blur: Float) {
        v.pivotX = at.width() / 2
        v.pivotY = min(at.height() / 2, px(40f))
        v.scaleX = scale
        v.scaleY = scale
        val r = px(9f) * blur
        v.setRenderEffect(if (r > 1f) RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP) else null)
    }

    private fun settle(power: Float, black: Float) {
        val s = skin ?: return
        run = null
        gone?.let { removeView(it) }
        gone = null
        faceOld = null
        mixed = 1f
        s.q.set(to)
        s.rad = radTo
        s.power = power
        s.black = black
        body?.let { it.alpha = 1f; it.scaleX = 1f; it.scaleY = 1f; it.setRenderEffect(null) }
        window(to.bottom)
        invalidate()
    }

    /** Passt das Fenster an. In Ruhe ist die kleine Leiste nur so breit wie nötig. */
    private fun window(bottom: Float) {
        val slim = mode == Pop.MINI && run == null && !leaving && gone == null && mixed == 1f
        val w = if (slim) to.width().toInt() + 2 * dp(12) else full
        val x = if (slim) Math.round(to.centerX() - full / 2f) else 0
        val h = Math.ceil(bottom.toDouble()).toInt() + dp(if (slim && notch != null) 24 else 32)
        if (w == winW && h == winH && x == winX) return
        winW = w
        winH = h
        winX = x
        requestLayout()
        frame()
    }

    override fun onMeasure(w: Int, h: Int) {
        val b = body
        // Ändert sich der Inhalt (z. B. die Zeit wird länger), wächst die Fläche ohne Bewegung mit.
        if (b != null && run == null && !waiting && !leaving) {
            val a = to.width()
            val c = to.height()
            measureTo(b, notch, mode != Pop.MINI)
            if (a != to.width() || c != to.height()) {
                radTo = min(px(notch?.r ?: 36f), min(to.width(), to.height()) / 2)
                skin?.let { it.q.set(to); it.rad = radTo }
                post { if (run == null && !leaving) window(to.bottom) }
            }
        } else b?.measure(MeasureSpec.makeMeasureSpec(to.width().toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(to.height().toInt(), MeasureSpec.EXACTLY))
        gone?.measure(MeasureSpec.makeMeasureSpec(goneAt.width().toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(goneAt.height().toInt(), MeasureSpec.EXACTLY))
        setMeasuredDimension(winW, winH)
    }

    override fun onLayout(c: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val x = left0()
        gone?.layout(goneAt.left.toInt() - x, goneAt.top.toInt(), goneAt.right.toInt() - x, goneAt.bottom.toInt())
        body?.layout(to.left.toInt() - x, to.top.toInt(), to.right.toInt() - x, to.bottom.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val s = skin ?: return
        canvas.save()
        canvas.translate(-left0().toFloat(), 0f)
        s.under(canvas)
        p.style = Paint.Style.FILL
        p.shader = null
        p.color = if (notch != null) BLACK else plain
        canvas.drawRoundRect(s.q, s.rad, s.rad, p)
        faceOld?.let { face(canvas, it, 1f) }
        if (faceOld != null && face == null) {
            p.color = alpha(if (notch != null) BLACK else plain, (mixed * 255).toInt())
            canvas.drawRoundRect(s.q, s.rad, s.rad, p)
        }
        face?.let { face(canvas, it, mixed) }
        canvas.restore()
    }

    private val plain = Ui.c.pop

    private fun face(canvas: Canvas, b: Bitmap, a: Float) {
        val s = skin ?: return
        if (a <= 0f) return
        val m = Matrix()
        // Wird die Fläche beim Wachsen höher als ihr Bild, dehnt es sich mit.
        m.setScale(2f, maxOf(2f, s.q.height() / b.height))
        m.postTranslate(s.q.centerX() - b.width, s.q.top)
        p.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }
        p.color = alpha(0xFFFFFF, (a * 255).toInt())
        canvas.drawRoundRect(s.q, s.rad, s.rad, p)
        p.shader = null
    }

    override fun dispatchDraw(canvas: Canvas) {
        val s = skin ?: return
        val x = left0().toFloat()
        canvas.save()
        if (run != null || waiting) {
            // Nur während der Bewegung: Inhalt ragt nicht über die wachsende Fläche hinaus.
            clip.reset()
            clip.addRoundRect(RectF(s.q.left - x, s.q.top, s.q.right - x, s.q.bottom), s.rad, s.rad, Path.Direction.CW)
            canvas.clipPath(clip)
        }
        super.dispatchDraw(canvas)
        canvas.restore()
        canvas.save()
        canvas.translate(-x, 0f)
        s.over(canvas)
        canvas.restore()
        if (s.alive) postInvalidateOnAnimation()
    }

    /**
     * Malt die Fläche in halber Auflösung: oben die ruhige Farbe (in der Notch echtes Schwarz bis unter die Kamera),
     * nach unten milchig heller mit einem Hauch der Farbe des Anrufers und zarten Wellen. Die Glas-Knöpfe brechen genau dieses Bild.
     */
    private fun paint(color: Int, n: Notch?): Bitmap {
        val w = maxOf(1, (to.width() / 2).toInt())
        val h = maxOf(1, (to.height() / 2).toInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(0.5f, 0.5f)
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        val fw = to.width()
        val fh = to.height()
        val top = if (n != null) BLACK else Ui.c.pop
        c.drawColor(top)
        val y = if (n != null) min(px(n.mid + n.cam.coerceAtMost(60) / 2f + 3) - to.top, fh * 0.6f) else fh * 0.2f
        val all = RectF(0f, 0f, fw + 2, fh + 2)
        q.shader = LinearGradient(0f, y, 0f, fh, alpha(Ui.c.popLow, 0), Ui.c.popLow, Shader.TileMode.CLAMP)
        c.drawRoundRect(all, 0f, 0f, q)
        q.shader = LinearGradient(0f, y, 0f, fh, alpha(color, 0), alpha(color, if (Ui.c.dark) 0x30 else 0x24), Shader.TileMode.CLAMP)
        c.drawRoundRect(all, 0f, 0f, q)
        val z = fh - y
        for (i in 0..2) {
            val o = y + z * (0.12f + 0.3f * i)
            val w1 = Path()
            w1.moveTo(-px(8f), o + z * 0.30f)
            w1.cubicTo(fw * 0.22f, o - z * 0.05f, fw * 0.36f, o + z * 0.62f, fw * 0.62f, o + z * 0.30f)
            w1.cubicTo(fw * 0.80f, o + z * 0.08f, fw * 0.92f, o + z * 0.06f, fw + px(8f), o + z * 0.18f)
            w1.lineTo(fw + px(8f), fh + px(8f))
            w1.lineTo(-px(8f), fh + px(8f))
            w1.close()
            q.style = Paint.Style.FILL
            q.shader = LinearGradient(0f, o, 0f, fh, alpha(color, if (Ui.c.dark) 0x1C else 0x20), alpha(color, 0), Shader.TileMode.CLAMP)
            c.drawPath(w1, q)
            q.shader = null
            q.style = Paint.Style.STROKE
            q.strokeWidth = px(1f)
            q.color = alpha(color, 0x2E)
            c.drawPath(w1, q)
        }
        return bmp
    }

    fun tick() { vm?.let { v -> Ui.island(notch != null) { live.forEach { it(v) } } } }

    /** Fließt zurück in die Kamera; danach entfernt der Dienst das Fenster. */
    fun leave() {
        val s = skin ?: return
        val b = body ?: return
        run?.cancel()
        gone?.let { removeView(it) }
        gone = b
        goneAt.set(to)
        body = null
        b.off()
        leaving = true
        from.set(s.q)
        radFrom = s.rad
        start(to, notch)
        radTo = to.height() / 2
        faceOld = face
        face = null
        mixed = 0f
        window(maxOf(from.bottom, to.bottom))
        if (!moving) { visibility = INVISIBLE; return }
        val p0 = s.power
        val b0 = s.black
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 280
        a.interpolator = PathInterpolator(0.4f, 0f, 0.6f, 1f)
        a.addUpdateListener {
            val k = it.animatedValue as Float
            val w = mix(from.width(), to.width(), k)
            val h = mix(from.height(), to.height(), soft(k * 1.1f))
            val cx = mix(from.centerX(), to.centerX(), k)
            val y = mix(from.top, to.top, k)
            s.q.set(cx - w / 2, y, cx + w / 2, y + h)
            s.rad = min(mix(radFrom, radTo, k), min(w, h) / 2)
            mixed = soft(k * 2f)
            s.power = mix(p0, 0f, k)
            s.black = mix(b0, if (notch != null) 1f else 0f, mixed)
            b.alpha = 1 - soft(k * 2.4f)
            fade(b, 1 - 0.3f * k, goneAt, soft(k * 2.4f))
            invalidate()
        }
        run = a
        a.start()
    }

    /** Wischen: nach oben kleiner, nach unten Vollbild. */
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (leaving) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - y0
                if (abs(dy) > px(28f) && abs(dy) > abs(e.rawX - x0) * 1.5f) {
                    val a = if (dy > 0) A.FULL else if (mode == Pop.CALL) A.MINI else if (mode == Pop.RING) A.SILENCE else null
                    if (a != null) post { act(a, null) }
                    y0 = e.rawY
                    x0 = -100000f
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent) = false

    /** Fertig berechneter Platz für den Namen. h: feste Höhe, damit die letzte Zeile sicher unter der Kamera beginnt. 0 = mittig. */
    private class Name(val lines: List<String>, val size: Float, val h: Int = 0)

    /** Steht die Person gerade links neben der Kamera? */
    private var beside = false
    /** So weit rücken die Knöpfe nach links, damit der Zugriffspunkt frei steht. */
    private var dodge = 0
    private var name = Name(emptyList(), 17f)

    private val ruler = Paint(Paint.ANTI_ALIAS_FLAG)
    private companion object { const val SMALL = 19f; const val CALL = 52; const val BLACK = 0xFF000000.toInt(); const val APART = 16 }
    private fun wide(s: String, size: Float): Float {
        ruler.typeface = Ui.med
        ruler.textSize = px(size)
        return ruler.measureText(s) / Ui.d + 1
    }

    /**
     * Bei jedem Anrufer derselbe Aufbau: oben klein „Ruft an“ (im Gespräch die Zeit) neben der Kamera,
     * darunter groß der Name auf der vollen Breite. Lange Namen werden zuerst etwas kleiner und dann
     * an einer sinnvollen Stelle auf zwei Zeilen verteilt. Nummern werden nie geteilt.
     */
    private fun plan(p: Person, m: Pop, n: Notch?) {
        val ring = m == Pop.RING
        val avatar = if (ring) 54 else 50
        val buttons = if (ring) 2 * CALL + 8 + APART else 104
        val gap = if (n != null) Notch.GAP else 12
        val pad = n?.pad ?: 14
        val x = gap + pad + avatar + 12f
        val end = min(Ui.w, 460f) - gap - pad - buttons - 6
        val s = p.name.trim()
        val cuts = Naming.cuts(p).map { (a, b) -> Triple(a, b, Naming.cost(a, b)) }
        fun cut(size: Float, ok: (String, String) -> Boolean) = cuts.filter { ok(it.first, it.second) }
            .minByOrNull { maxOf(wide(it.first, size), wide(it.second, size)) + it.third }
        beside = false
        dodge = 0
        val free = if (n != null) maxOf(0, n.dot - gap - pad) else 0
        if (n != null && n.touch && Ui.w <= 460 && end - free + 6 >= n.cx + n.cam / 2f + 6) {
            val toCam = n.cx - n.cam / 2f - 8 - x
            val full = end - free - x
            val top = gap + pad - 2f
            val camEnd = n.mid + n.cam.coerceAtMost(60) / 2f + 2
            // Nötige Höhe, damit die zweite Zeile unter der Kamera beginnt. null = ginge nur mit einem Loch im Layout.
            fun room(first: Float, second: Float, tail: Float): Int? {
                val mid = top + (avatar - first - 2 - second - tail) / 2 + first + 2
                if (mid >= camEnd) return 0
                val h = maxOf(avatar.toFloat(), camEnd - top + second + tail, first + 2 + second + tail + 3)
                return if (h <= avatar + 14) Math.ceil(h.toDouble()).toInt() else null
            }
            fun take(x: Name) { beside = true; dodge = free; name = x }
            for (z in floatArrayOf(21f, 20f, 19f, 18f, 17f, 16f, 15f, 14f, 13f)) {
                // Teilbare Namen lieber auf zwei Zeilen als winzig.
                if (z < 16f && cuts.isNotEmpty()) break
                val h = room(SMALL, z * 1.26f, 0f)
                if (h != null && wide(s, z) <= full) return take(Name(listOf(s), z, h))
            }
            for (z in floatArrayOf(18f, 17f, 16f, 15f, 14f, 13f)) {
                val h = room(SMALL + z * 1.26f, z * 1.26f, 0f) ?: continue
                cut(z) { a, b -> wide(a, z) <= toCam && wide(b, z) <= full }?.let { return take(Name(listOf(it.first, it.second), z, h)) }
            }
        }
        val w = end - x
        name = listOf(21f, 20f, 19f, 18f, 17f, 16f).firstOrNull { wide(s, it) <= w }?.let { Name(listOf(s), it) }
            ?: listOf(18f, 17f, 16f, 15f, 14f).firstNotNullOfOrNull { z -> cut(z) { a, b -> wide(a, z) <= w && wide(b, z) <= w }?.let { Name(listOf(it.first, it.second), z) } }
            ?: Name(listOf(s), if (wide(s, 14f) <= w) 14f else 13f)
    }

    /** Kleine Zeile oben, Name darunter. Immer gleich, egal wer anruft. */
    private fun who(small: View) = col(context, if (name.h > 0) Gravity.BOTTOM else Gravity.CENTER_VERTICAL) {
        add(small, MATCH, b = 2)
        for (l in name.lines) add(text(context, l, name.size, w = 500), MATCH)
    }

    private fun btn(s: String, d: String, f: () -> Unit) =
        pill(context, s, if (Ui.w < 390) 14.5f else 16f, d, if (Ui.w < 390) 20f else 22f, Ui.c.inPop, Ui.c.inPopSt, w = 500, side = 2, gap = 6, f = f)

    private fun ring(v: CallVm) = col(context) {
        pad(14, 14, 14, 14)
        add(row(context) {
            add(row(context) {
                add(Avatar(context, 54f, 20f).set(v.p), r = 12)
                add(who(text(context, "Ruft an", 15f, Ui.c.ink2)), 0, if (name.h > 0) name.h else WRAP, 1f)
                tap("${v.p.name}, im Vollbild öffnen", false) { act(A.FULL, null) }
            }, 0, WRAP, 1f)
            add(callBtn(context, false, CALL, 28f, "Ablehnen") { act(A.DECLINE, null) }, CALL, CALL, l = 8)
            add(callBtn(context, true, CALL, 28f, "Annehmen") { act(A.ACCEPT, null) }, CALL, CALL, l = APART, r = dodge)
        }, MATCH)
        add(row(context) {
            add(btn("Nachricht", I.msg) { act(A.SHEET, "quick") }, 0, 50, 1f)
            add(btn("Erinnern", I.clock) { act(A.REMIND, null) }, 0, 50, 1f, l = 8)
            if (v.p.known || v.p.number.isEmpty()) add(btn("Lautlos", I.belloff) { act(A.SILENCE, null) }, 0, 50, 1f, l = 8)
            else add(btn("Sperren", I.block) { act(A.BLOCK, null) }, 0, 50, 1f, l = 8)
        }, MATCH, t = 12)
    }

    private fun quick(v: CallVm) = col(context) {
        pad(14, 14, 14, 14)
        add(row(context) {
            add(text(context, "Ablehnen mit Nachricht", 17f, w = 500), 0, WRAP, 1f, l = 6)
            add(iconBtn(context, I.up, 44, 20f, "Zurück", Ui.c.inPop, Ui.c.inPopSt) { act(A.SHEET, "") }, 44, 44)
        }, MATCH)
        add(quickRows(context, v, act), MATCH, t = 10)
    }

    private fun call(v: CallVm) = col(context) {
        pad(14, 14, 14, 14)
        add(row(context) {
            add(Avatar(context, 50f, 20f).set(v.p), r = 12)
            val st = text(context, "", 15f, Ui.c.okt)
            live.add { st.text = statusOf(it).replace("Pausiert", "Pause"); st.setTextColor(if (it.phase == Phase.ACTIVE) Ui.c.okt else Ui.c.ink2) }
            add(who(st), 0, if (name.h > 0) name.h else WRAP, 1f)
            add(iconBtn(context, I.up, 44, 25f, "Klein machen", Ui.c.inPop, Ui.c.inPopSt) { act(A.MINI, null) }, 44, 44, l = 8)
            add(iconBtn(context, I.exp, 44, 23f, "Vollbild", Ui.c.inPop, Ui.c.inPopSt) { act(A.FULL, null) }, 44, 44, l = 8, r = dodge)
        }, MATCH)
        // Nur das Übliche. Tasten, Notiz, zweiter Anruf usw. gibt es im Vollbild.
        add(row(context, Gravity.TOP) {
            clipChildren = false
            for (k in listOf("spk", "mute", "hold")) add(control(context, k, 66, 32f, if (Ui.w < 390) 11.5f else 14f, true, live, act), 0, WRAP, 1f)
            add(col(context, Gravity.CENTER_HORIZONTAL) {
                clipChildren = false
                add(callBtn(context, false, 66, 34f, "Auflegen") { act(A.HANG, null) }, 66, 66)
                add(text(context, "Auflegen", if (Ui.w < 390) 11.5f else 14f, w = 500).apply { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, t = 6)
            }, 0, WRAP, 1f)
        }, MATCH, t = 16)
    }

    /** Schmale Leiste rund um die Kamera: links die Person, rechts die Zeit. */
    private fun island(v: CallVm, n: Notch) = row(context) {
        add(row(context, Gravity.CENTER_VERTICAL or Gravity.LEFT) {
            pad(4, 0, 0, 0)
            add(Avatar(context, n.bar - 8f, 14f).set(v.p))
        }, 68, n.bar)
        add(View(context), if (n.cam > 120) 30 else n.cam, 1)
        add(row(context, Gravity.CENTER_VERTICAL or Gravity.RIGHT) {
            pad(0, 0, 12, 0)
            val t = text(context, "", 16f, Ui.c.okt, 500)
            add(t)
            live.add {
                t.text = if (it.phase == Phase.DIAL) "Ruft an" else if (it.phase == Phase.HOLD) "Pause" else statusOf(it)
                t.setTextColor(if (it.phase == Phase.ACTIVE) Ui.c.okt else Ui.c.ink2)
            }
        }, 68, n.bar)
        tap("Anruf mit ${v.p.name} öffnen", false) { act(A.POP, null) }
    }

    private fun mini(v: CallVm) = row(context) {
        pad(5, 5, 5, 5)
        add(row(context) {
            add(Avatar(context, 44f, 16f).set(v.p))
            add(Bars(context, moving), l = 12)
            val t = text(context, "", 17f, w = 500, center = true)
            t.minWidth = dp(44)
            add(t, l = 12)
            live.add { t.text = if (it.phase == Phase.DIAL) "Ruft an" else if (it.phase == Phase.HOLD) "Pause" else statusOf(it) }
            tap("Anruf mit ${v.p.name} öffnen", false) { act(A.POP, null) }
        }, WRAP, 44)
        add(callBtn(context, false, 44, 21f, "Auflegen") { act(A.HANG, null) }, 44, 44, l = 12)
    }
}

private fun quickRows(ctx: Context, v: CallVm, act: Act): View {
    val all = v.quick + "Eigene Nachricht …"
    return col(ctx) {
        for ((i, s) in all.withIndex()) {
            val r = row(ctx) {
                pad(16, 8, 16, 8)
                minimumHeight = dp(52)
                add(text(ctx, s, 16f, if (i == all.size - 1) Ui.c.act else Ui.c.ink, lines = 2), 0, WRAP, 1f)
                tap(s, false) { if (i == all.size - 1) act(A.OWN_MSG, null) else act(A.QUICK, s) }
            }
            r.background = tapShape(Ui.c.inPop, Ui.c.inPopSt, 22f, i > 0, i < all.size - 1)
            add(r, MATCH)
        }
    }
}

/** Ein Knopf im Gespräch, hält sich selbst aktuell. */
private fun control(ctx: Context, k: String, size: Int, icon: Float, label: Float, pop: Boolean, live: ArrayList<(CallVm) -> Unit>, act: Act): Toggle {
    val t = Toggle(ctx, size, icon, label, pop) {
        when (k) {
            "spk" -> act(A.SPEAKER, null)
            "mute" -> act(A.MUTE, null)
            "hold" -> act(A.HOLD, null)
            "keys" -> act(A.SHEET, "keys")
            "note" -> act(A.SHEET, "note")
            "add" -> act(A.ADD, null)
            "msg" -> act(A.MESSAGE, null)
            else -> act(A.SHEET, "more")
        }
    }
    live.add { v ->
        val talking = v.phase == Phase.ACTIVE || v.phase == Phase.HOLD
        when (k) {
            "spk" -> t.set(I.spk, "Lautsprecher", v.spk)
            "mute" -> t.set(I.mic, "Stumm", v.mute)
            "hold" -> if (v.phase == Phase.HOLD) t.set(I.play, "Fortsetzen", true) else t.set(I.pause, "Pause", false, v.canHold && talking)
            "keys" -> t.set(I.keys, "Tasten", false, talking)
            "note" -> t.set(I.note, "Notiz", false)
            "add" -> t.set(I.add, "Hinzufügen", false, talking && v.other == null)
            "msg" -> t.set(I.msg, "Nachricht", false)
            else -> t.set(I.more, "Mehr", false)
        }
    }
    return t
}

/* ===================== Vollbild ===================== */

class FullView(ctx: Context, private val act: Act, private val moving: Boolean = false) : FrameLayout(ctx), Pane {
    private val waves = Waves(ctx, true)
    private val body = FrameLayout(ctx)
    /** Liegt über dem Wellenbild: Knöpfe darin sind normale Flächen, kein Glas auf den Wellen. */
    private val sheet = object : FrameLayout(ctx), Pane { override val back: Bitmap? get() = null }
    override val back: Bitmap? get() = waves.picture()
    override val soft: Bitmap? get() = waves.blurred()
    override val softScale: Float get() = waves.blurScale
    private val live = ArrayList<(CallVm) -> Unit>()
    private var key: Any? = null
    private var sheetKey: Any? = null
    private var vm: CallVm? = null
    private var tones = ""
    private var top0 = 0
    private var bot0 = 0

    init {
        put(waves)
        put(body)
        put(sheet)
        sheet.clipToPadding = false
        sheet.clipChildren = false
    }

    /** Abstände für Statusleiste, Kamera, Navigation und Tastatur (in Pixeln). */
    fun insets(top: Int, bottom: Int) {
        if (top == top0 && bottom == bot0) return
        top0 = top
        bot0 = bottom
        body.setPadding(0, top, 0, min(bottom, dp(60)))
        sheet.setPadding(0, top, 0, bottom)
    }

    fun show(v: CallVm, sh: String) {
        vm = v
        waves.tint = v.p.color
        val keys = sh == "keys" && v.phase != Phase.END && v.phase != Phase.RING
        if (!keys) tones = ""
        val k = listOf(v.p, v.other, v.phase == Phase.RING, v.phase == Phase.END, keys, v.swipe, v.canPop, v.canMerge)
        if (k != key) {
            key = k
            live.clear()
            val old = body.getChildAt(body.childCount - 1)
            while (body.childCount > 1) body.removeViewAt(0)
            val next: View = body.put(when {
                v.phase == Phase.RING -> ring(v)
                v.phase == Phase.END -> ended(v)
                keys -> pad(v)
                else -> talk(v)
            })
            if (old != null) swap(old, next)
        }
        val s: Any? = when {
            v.second != null -> v.second
            v.phase == Phase.SIM -> v.sims
            v.wait.isNotEmpty() -> "wait " + v.wait
            sh == "more" -> listOf("more", v.routes)
            sh == "note" -> "note"
            sh == "quick" && v.phase == Phase.RING -> v.quick
            else -> null
        }
        if (s != sheetKey) {
            val anim = (s is List<*> && s.firstOrNull() == "more") != (sheetKey is List<*> && (sheetKey as List<*>).firstOrNull() == "more") || s == null || sheetKey == null
            // Zweiter Anruf oder Nachfrage verdrängt das Notizfeld: Text sichern.
            if (sh == "note" && sheetKey == "note") draft()?.let { keep(it) }
            noteField = null
            sheetKey = s
            sheet.removeAllViews()
            when {
                v.second != null -> secondCall(v.second)
                v.phase == Phase.SIM -> bottom("Mit welcher SIM anrufen?", anim, "Abbrechen", { act(A.HANG, null) }) { simRows(v) }
                v.wait.isNotEmpty() -> bottom("Weitere Ziffern senden?", anim, null, {}) { waitRows(v) }
                s == null -> {}
                sh == "more" -> bottom("Ton über", anim) { moreRows(v) }
                sh == "note" -> bottom("Notiz zu ${v.noteName.ifEmpty { v.p.name }}", anim) { noteBox(v) }
                else -> bottom("Ablehnen mit Nachricht", anim) { quickRows(context, v, act) }
            }
        }
        live.forEach { it(v) }
    }

    /** Weicher Übergang zwischen Klingeln, Gespräch, Tasten und „Beendet“. */
    private fun swap(old: View, next: View) {
        if (!moving) { body.removeView(old); return }
        old.off()
        old.animate().cancel()
        old.pivotX = body.width / 2f
        old.pivotY = body.height * 0.4f
        old.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).setDuration(170).withEndAction { body.removeView(old) }.start()
        next.alpha = 0f
        next.pivotX = body.width / 2f
        next.pivotY = body.height * 0.4f
        next.scaleX = 1.05f
        next.scaleY = 1.05f
        next.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(70).setDuration(380).setInterpolator(ease).start()
    }

    fun tick() = vm?.let { v -> live.forEach { it(v) } }

    private fun collapse(v: CallVm, f: FrameLayout) {
        if (v.canPop) f.put(iconBtn(context, I.down, 44, 22f, "Als Pop-up zeigen") { act(A.POP, null) }, 44, 44, l = 20, t = 8)
    }

    private fun title(l: LinearLayout, v: CallVm, size: Float) {
        val st = text(context, "", 18f, Ui.c.ink2, center = true)
        l.add(st, MATCH)
        live.add { st.text = if (it.phase == Phase.RING) listOf("Eingehender Anruf", it.p.label).filter { s -> s.isNotEmpty() }.joinToString(" · ") else statusOf(it) }
        val len = v.p.name.length
        var fs = if (len > 24) size * 0.62f else if (len > 16) size * 0.78f else size
        // Eine Nummer bleibt in einer Zeile, und kein Wort bricht mittendrin um.
        val one = Naming.whole(v.p)
        val ruler = Paint(Paint.ANTI_ALIAS_FLAG)
        ruler.typeface = Ui.light
        ruler.textSize = px(100f)
        val w = (if (one) listOf(v.p.name) else v.p.name.split(' ')).maxOf { ruler.measureText(it) } / Ui.d
        if (w > 0) fs = min(fs, (Ui.w - 48) / w * 100f)
        // Sehr lange Namen so klein, dass sie sicher auf zwei Zeilen passen.
        val all = ruler.measureText(v.p.name) / Ui.d
        if (!one && all > 0) fs = min(fs, (Ui.w - 48) * 1.6f / all * 100f)
        l.add(text(context, v.p.name, fs, w = 300, center = true, lines = if (one) 1 else 2), MATCH, t = 6)
    }

    private fun ring(v: CallVm) = FrameLayout(context).apply {
        put(col(context, Gravity.CENTER_HORIZONTAL) {
            pad(20, 60, 20, 24)
            clipToPadding = false
            title(this, v, 46f)
            add(FrameLayout(context).apply { put(Avatar(context, 188f, 76f, 32f).set(v.p), WRAP, WRAP, Gravity.CENTER) }, MATCH, 0, 1f, t = 8, b = 8)
            add(row(context) {
                add(pill(context, "Nachricht", 17f, I.msg, 23f, w = 500) { act(A.SHEET, "quick") }, WRAP, 50)
                add(pill(context, "Erinnern", 17f, I.clock, 23f, w = 500) { act(A.REMIND, null) }, WRAP, 50, l = 10)
            }, b = if (v.swipe) 32 else 36)
            if (v.swipe) {
                add(Slide(context, "Zum Annehmen wischen") { act(A.ACCEPT, null) }, 330, 84)
                add(text(context, "Ablehnen", 17f, Ui.c.not, 500, center = true).apply {
                    background = tapShape(0, 0, PILL)
                    pad(24, 0, 24, 0)
                    tap("Ablehnen") { act(A.DECLINE, null) }
                }, WRAP, 48, t = 8)
            } else add(row(context) {
                add(big(false, "Ablehnen", A.DECLINE), 84)
                add(View(context), 0, 1, 1f)
                add(big(true, "Annehmen", A.ACCEPT), 84)
            }, 290)
        })
        collapse(v, this)
    }

    private fun big(ok: Boolean, s: String, a: A) = col(context, Gravity.CENTER_HORIZONTAL) {
        add(callBtn(context, ok, 84, 38f, s) { act(a, null) }, 84, 84)
        add(text(context, s, 16f, w = 500).apply { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, t = 8)
    }

    private fun talk(v: CallVm) = FrameLayout(context).apply {
        put(col(context, Gravity.CENTER_HORIZONTAL) {
            pad(20, 60, 20, 24)
            clipToPadding = false
            if (v.other == null) {
                title(this, v, 38f)
                add(FrameLayout(context).apply {
                    val a = Avatar(context, 148f, 58f, 28f).set(v.p)
                    val ic = svgPath(I.pause)
                    live.add { a.icon = if (it.phase == Phase.HOLD) ic else null; a.dim = if (it.phase == Phase.HOLD) 0.6f else 1f }
                    put(a, WRAP, WRAP, Gravity.CENTER)
                }, MATCH, 0, 1f, t = 8, b = 8)
            } else {
                add(two(v, v.other), MATCH, WRAP, t = 8)
                add(View(context), 1, 0, 1f)
            }
            for ((i, r) in listOf(listOf("spk", "mute", "hold"), listOf("keys", "add", "note"), listOf("msg", "", "more")).withIndex())
                add(row(context, Gravity.TOP) {
                    clipChildren = false
                    for ((j, k) in r.withIndex()) {
                        val b: View = if (k.isEmpty()) col(context, Gravity.CENTER_HORIZONTAL) {
                            add(callBtn(context, false, 78, 38f, "Auflegen") { act(A.HANG, null) }, 78, 78)
                            add(text(context, "Auflegen", 14.5f, w = 500).apply { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, t = 6)
                        } else control(context, k, 78, 37f, 14.5f, false, live, act)
                        add(b, 98, WRAP, l = if (j == 0) 0 else 14)
                    }
                }, t = if (i == 0) 0 else if (Ui.small) 10 else 18)
        })
        collapse(v, this)
    }

    private fun two(v: CallVm, o: Person) = col(context) {
        add(row(context) {
            pad(16, 16, 16, 16)
            background = Shape(Ui.c.gl, Ui.c.st, 26f)
            add(Avatar(context, 60f, 22f).set(v.p), r = 14)
            add(col(context) {
                add(text(context, v.p.name, 22f, w = 500), MATCH)
                val t = text(context, "", 15f, Ui.c.okt)
                add(t, MATCH, t = 2)
                live.add { t.text = statusOf(it) }
            }, 0, WRAP, 1f)
        }, MATCH)
        add(row(context) {
            pad(16, 12, 16, 12)
            background = Shape(Ui.c.gl, Ui.c.st, 26f)
            add(Avatar(context, 44f, 16f).set(o).apply { dim = 0.6f }, r = 14)
            add(col(context) {
                add(text(context, o.name, 17f, Ui.c.ink2), MATCH)
                add(text(context, "Gehalten", 13f, Ui.c.mut), MATCH, t = 2)
            }, 0, WRAP, 1f)
        }, MATCH, t = 10)
        add(row(context) {
            add(pill(context, "Tauschen", 15f, I.swap, 20f, w = 500) { act(A.SWAP, null) }, 0, 50, 1f)
            if (v.canMerge) add(pill(context, "Verbinden", 15f, I.merge, 20f, w = 500) { act(A.MERGE, null) }, 0, 50, 1f, l = 10)
        }, MATCH, t = 10)
    }

    private fun pad(v: CallVm) = FrameLayout(context).apply {
        put(col(context, Gravity.CENTER_HORIZONTAL) {
            pad(20, 60, 20, 24)
            title(this, v, 38f)
            val out = text(context, tones.ifEmpty { " " }, 34f, w = 300, center = true)
            add(out, MATCH, 0, 1f)
            add(Pad(context, 76, 30, 14) { c -> tones = (tones + c).takeLast(14); out.text = tones; act(A.TONE, c) })
            add(row(context) {
                add(View(context), 76, 1)
                add(callBtn(context, false, 76, 34f, "Auflegen") { act(A.HANG, null) }, 76, 76, l = 30)
                add(text(context, "Schließen", 14f, center = true).apply {
                    background = tapShape(0, 0, PILL)
                    tap("Tasten schließen") { act(A.SHEET, "") }
                }, 76, 76, l = 30)
            }, t = 14)
        })
        collapse(v, this)
    }

    private fun ended(v: CallVm) = col(context, Gravity.CENTER_HORIZONTAL) {
        pad(20, 60, 20, 24)
        title(this, v, 38f)
        add(FrameLayout(context).apply { put(Avatar(context, 148f, 58f, 28f).set(v.p), WRAP, WRAP, Gravity.CENTER) }, MATCH, 0, 1f, t = 8, b = 8)
        add(row(context, Gravity.TOP) {
            clipChildren = false
            for ((i, x) in listOf(Triple("Nochmal", I.phone, A.REDIAL), Triple("Nachricht", I.msg, A.MESSAGE), Triple("Notiz", I.note, A.NOTE)).withIndex())
                add(Toggle(context, 76, 30f, 13f, false) { if (x.third == A.NOTE) act(A.SHEET, "note") else act(x.third, null) }.set(x.second, x.first, false), 88, WRAP, l = if (i == 0) 0 else 28)
        }, b = 36)
        add(pill(context, "Fertig", 17f, fill = Ui.c.ac, stroke = 0, color = Ui.c.aci, w = 500) { act(A.DONE, null) }, MATCH, 56)
    }

    /* ---------- Karten und Menüs über dem Gespräch ---------- */

    private fun secondCall(p: Person) {
        val r = Ui.nested(Ui.cornerTop, 12f, 36f)
        val host = PopHost(context, r, p.color, true)
        host.pad(12, 6, 12, 32)
        host.put(col(context) {
            pad(16, 16, 16, 12)
            background = Shape(Ui.c.pop, 0, r, low = Ui.c.popLow)
            isClickable = true
            add(row(context) {
                add(Avatar(context, 52f, 19f).set(p), r = 12)
                add(col(context) {
                    add(text(context, p.name, 17f, w = 500), MATCH)
                    add(text(context, "Zweiter Anruf", 13f, Ui.c.mut), MATCH, t = 2)
                }, 0, WRAP, 1f)
            }, MATCH, b = 14)
            add(pill(context, "Halten und annehmen", 16f, fill = Ui.c.ok, stroke = 0, color = Ui.c.white, w = 500) { act(A.TAKE_HOLD, null) }, MATCH, 50)
            add(pill(context, "Beenden und annehmen", 16f, fill = Ui.c.inPop, stroke = Ui.c.inPopSt, w = 500) { act(A.TAKE_END, null) }, MATCH, 50, t = 8)
            add(pill(context, "Ablehnen", 16f, fill = 0, stroke = 0, color = Ui.c.not, w = 500) { act(A.REFUSE, null) }, MATCH, 46, t = 4)
        }, MATCH, WRAP)
        sheet.put(host, MATCH, WRAP)
        host.translationY = -px(320f)
        host.animate().translationY(0f).setDuration(480).setInterpolator(ease).start()
    }

    private fun bottom(title: String, anim: Boolean, out: String? = "Schließen", close: () -> Unit = { act(A.SHEET, "") }, body: () -> View) {
        val scrim = View(context)
        scrim.setBackgroundColor(0x66000000)
        sheet.put(scrim)
        // Abdunklung reicht auch unter Status- und Navigationsleiste.
        (scrim.layoutParams as LayoutParams).setMargins(0, -top0, 0, -bot0)
        sheet.clipToPadding = false
        scrim.tap(out, false) { close() }
        val box = panel(context, title, body()) { listOf(waves, this@FullView.body) }
        sheet.put(box, MATCH, WRAP, Gravity.BOTTOM, 12, 12, 12, 12)
        if (anim) {
            scrim.alpha = 0f
            scrim.animate().alpha(1f).setDuration(250).start()
            box.translationY = px(420f)
            box.animate().translationY(0f).setDuration(450).setInterpolator(ease).start()
        }
    }

    private fun moreRows(v: CallVm) = col(context) {
        add(row(context) {
            for ((i, r) in v.routes.take(4).withIndex()) {
                val c = Ui.c
                val fg = if (r.on) (if (c.dark) c.bg else c.white) else c.ink
                add(col(context, Gravity.CENTER) {
                    background = if (r.on) tapShape(c.ink, 0, 22f) else tapShape(c.inPop, c.inPopSt, 22f)
                    pad(4, 0, 4, 0)
                    add(Icon(context, r.icon, 25f, fg))
                    add(text(context, r.name, 11.5f, fg, center = true), MATCH, t = 7)
                    tap(if (r.on) "${r.name}, ausgewählt" else r.name) { act(A.ROUTE, r.id) }
                }, 0, 78, 1f, l = if (i == 0) 0 else 6)
            }
        }, MATCH, b = 12)
        add(rows(context, listOf(
            Item("Notiz zum Gespräch", I.note) { act(A.SHEET, "note") },
            Item("Kontakt anzeigen", I.user) { act(A.CONTACT, null) },
            Item("Nachricht senden", I.msg) { act(A.MESSAGE, null) },
            Item("Nummer sperren", I.block) { act(A.BLOCK, null) }
        ), true), MATCH)
    }

    private fun simRows(v: CallVm) = rows(context, v.sims.mapIndexed { i, s -> Item(s, I.phone) { act(A.SIM, i) } } + Item("Abbrechen", I.cross) { act(A.HANG, null) }, true)

    private fun waitRows(v: CallVm) = rows(context, listOf(
        Item("${v.wait} senden", I.keys) { act(A.WAIT, true) },
        Item("Nicht senden", I.up) { act(A.WAIT, false) }
    ), true)

    private var noteField: android.widget.EditText? = null
    /** Nimmt einen angefangenen Notiztext entgegen, wenn das Feld verdrängt wird. */
    var keep: (String) -> Unit = {}
    /** Was gerade im offenen Notizfeld steht. */
    fun draft(): String? = noteField?.text?.toString()

    private fun noteBox(v: CallVm) = col(context) {
        val e = field(context, "Schreib etwas auf …", v.note, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 5)
        noteField = e
        e.background = Shape(Ui.c.inPop, Ui.c.inPopSt, 22f)
        e.pad(16, 14, 16, 14)
        add(e, MATCH, 128)
        add(pill(context, "Sichern", 17f, fill = Ui.c.ac, stroke = 0, color = Ui.c.aci, w = 500) { act(A.NOTE, e.text.toString().trim()) }, MATCH, 52, t = 12)
    }
}

/** Knopf zum Wischen am Sperrbildschirm. */
class Slide(ctx: Context, s: String, private val done: () -> Unit) : FrameLayout(ctx) {
    private val label = text(ctx, s, 17f, Ui.c.ink2, center = true)
    private val knob = iconKnob(ctx)
    private var x0 = 0f

    init {
        background = Shape(Ui.c.gl, Ui.c.st, PILL)
        contentDescription = "Annehmen"
        put(label, l = 84, r = 24)
        put(knob, 72, 72, l = 6, t = 6)
        // Nur für TalkBack (Doppeltipp nimmt an) – normales Antippen macht nichts.
        isClickable = true
    }

    private fun iconKnob(ctx: Context) = FrameLayout(ctx).apply {
        background = Shape(Ui.c.ok, 0, PILL)
        put(Icon(ctx, I.phone, 34f, Ui.c.white, true), WRAP, WRAP, Gravity.CENTER)
    }

    override fun performClick(): Boolean { done(); return true }

    override fun onInterceptTouchEvent(e: MotionEvent) = true

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val max = (width - knob.width - 2 * px(6f))
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (e.x > knob.right + px(24f)) return false
                x0 = e.x
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (e.x - x0).coerceIn(0f, max)
                knob.translationX = dx
                label.alpha = (1 - dx / (max * 0.6f)).coerceIn(0f, 1f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (e.actionMasked == MotionEvent.ACTION_UP && knob.translationX > max * 0.75f) {
                    knob.animate().translationX(max).setDuration(100).start()
                    done()
                } else {
                    knob.animate().translationX(0f).setDuration(260).setInterpolator(ease).start()
                    label.animate().alpha(1f).setDuration(260).start()
                }
            }
        }
        return true
    }
}

/* ===================== Gemeinsam mit der App ===================== */

/** Zifferntasten 1–9, *, 0, #. */
class Pad(ctx: Context, size: Int, gapX: Int, gapY: Int, long: ((Char) -> Boolean)? = null, f: (Char) -> Unit) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL
        clipChildren = false
        val sub = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "+", "")
        for (y in 0..3) add(row(ctx) {
            clipChildren = false
            for (x in 0..2) {
                val c = "123456789*0#"[y * 3 + x]
                val k = col(ctx, Gravity.CENTER) {
                    background = tapGlass(Ui.c.gl, Ui.c.st, PILL)
                    add(text(ctx, c.toString(), 34f, w = 300, center = true).apply { if (c == '*') translationY = px(5f) })
                    val s = sub[y * 3 + x]
                    if (s.isNotEmpty()) add(text(ctx, s, 11f, Ui.c.mut, 500, center = true).apply { letterSpacing = 0.12f }, t = -2)
                    tap(c.toString()) {
                        performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                        f(c)
                    }
                    if (long != null) setOnLongClickListener { long(c) }
                }
                add(k, size, size, l = if (x == 0) 0 else gapX)
            }
        }, t = if (y == 0) 0 else gapY)
    }
}

class Item(val name: String, val icon: String? = null, val value: String = "", val color: Int? = null, val sub: String = "", val go: () -> Unit)

/** Gruppe antippbarer Zeilen in einer runden Karte. */
fun rows(ctx: Context, items: List<Item>, inPop: Boolean = false, chevron: Boolean = false): LinearLayout = col(ctx) {
    val c = Ui.c
    for ((i, it) in items.withIndex()) {
        val r = FrameLayout(ctx)
        val up = i > 0
        val down = i < items.size - 1
        r.background = tapShape(if (inPop) c.inPop else c.gl, if (inPop) c.inPopSt else c.st, if (inPop) 24f else 26f, up, down)
        if (up) r.put(View(ctx).apply { setBackgroundColor(c.hair) }, MATCH, 1, l = 1, r = 1)
        r.put(row(ctx) {
            pad(16, 8, 16, 8)
            minimumHeight = dp(58)
            if (it.icon != null) add(Icon(ctx, it.icon, 25f, it.color ?: c.act), r = 14)
            add(col(ctx) {
                if (it.sub.isNotEmpty()) add(text(ctx, it.sub, 14f, c.mut), MATCH, b = 3)
                add(text(ctx, it.name, 17.5f, it.color ?: c.ink, lines = 3), MATCH)
            }, 0, WRAP, 1f)
            if (it.value.isNotEmpty()) add(text(ctx, it.value, 15.5f, c.mut), l = 8)
            if (chevron) add(Icon(ctx, I.right, 20f, c.mut), l = 6)
        }, MATCH, WRAP)
        r.tap(null, false, it.go)
        add(r, MATCH)
    }
}

/** Karte, die von unten kommt: milchiges Glas über den Ansichten src. */
fun panel(ctx: Context, title: String, body: View, src: () -> List<View>): FrameLayout {
    val r = Ui.nested(Ui.cornerBottom, 12f, 36f).coerceIn(28f, 48f)
    val f = FrameLayout(ctx)
    f.put(LiveGlass(ctx, r, alpha(Ui.c.pop, 0xB8), Ui.c.pop, 28f, src))
    f.put(sheetBody(ctx, title, body), MATCH, WRAP)
    f.isClickable = true
    return f
}

private fun sheetBody(ctx: Context, title: String, body: View): LinearLayout = col(ctx) {
    pad(12, 10, 12, 12)
    isClickable = true
    add(View(ctx).apply { background = Shape(Ui.c.faint, 0, PILL) }, 36, 5, g = Gravity.CENTER_HORIZONTAL)
    add(text(ctx, title, 15f, Ui.c.ink2, 500), MATCH, l = 4, t = 14, b = 12, r = 4)
    add(body, MATCH)
}
