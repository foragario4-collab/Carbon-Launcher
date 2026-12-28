package at.carbonos.telefon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import kotlin.math.min

/** Ansicht, deren Hintergrund man durch Glas-Knöpfe sieht. back = null: dort gibt es nur einfache Flächen. */
interface Pane {
    val back: Bitmap?
    /** Verkleinerung des Bildes gegenüber dem Bildschirm und Lage seiner Ecke innerhalb der Ansicht. */
    val backScale: Float get() = 0.5f
    val backX: Float get() = 0f
    /** Stark verschwommenes, kleines Abbild für milchige Karten und seine Verkleinerung. */
    val soft: Bitmap? get() = null
    val softScale: Float get() = 1f
    val backY: Float get() = 0f
}

/** Sucht den Hintergrund hinter einer Fläche und rechnet aus, wo sie darauf liegt. */
fun paneOf(d: Drawable, at: FloatArray): Pane? {
    var c: Any? = d.callback
    while (c is Drawable) c = c.callback
    var v: View = c as? View ?: return null
    var x = 0f
    var y = 0f
    while (true) {
        val up = v.parent as? View ?: return null
        x += v.left - up.scrollX
        y += v.top - up.scrollY
        if (up is Pane) {
            at[0] = x - up.backX
            at[1] = y - up.backY
            return up
        }
        v = up
    }
}

/** Nach dem Scrollen liegt anderes hinter dem Glas: alle Flächen darin neu zeichnen. */
fun View.regl() {
    if (background != null) invalidate()
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i)?.regl()
}

object Glass {
    /** Der Lupeneffekt braucht Android 13. Klappt der Shader auf einem Gerät nicht, bleiben normale Flächen. */
    var on = Build.VERSION.SDK_INT >= 33

    fun shader(): RuntimeShader? = if (!on) null else try { RuntimeShader(CODE) } catch (e: Throwable) { on = false; null }

    /**
     * Glas wie eine flache Linse: in der Mitte milchig, am Rand wird der Hintergrund gebogen,
     * dazu ein Lichtsaum oben links und schwächer gegenüber.
     */
    private const val CODE = """
uniform shader back;
uniform float2 size;
uniform float2 org;
uniform float sc;
uniform float r;
uniform float edge;
uniform float one;
uniform float lit;
uniform float4 tint;

float sd(float2 p) {
    float2 h = size * 0.5;
    float2 q = abs(p - h) - h + r;
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}
float3 at(float2 p) { return float3(back.eval((p + org) * sc).rgb); }
float3 soft(float2 p, float k) {
    float3 c = at(p) * 2.0;
    c += at(p + float2(k, 0.0)) + at(p - float2(k, 0.0)) + at(p + float2(0.0, k)) + at(p - float2(0.0, k));
    float m = k * 0.7;
    c += at(p + float2(m, m)) + at(p - float2(m, m)) + at(p + float2(m, -m)) + at(p - float2(m, -m));
    return c * 0.1;
}
half4 main(float2 p) {
    float d = -sd(p);
    if (d < -1.0) { return half4(0.0); }
    float2 g = float2(sd(p + float2(1.0, 0.0)) - sd(p - float2(1.0, 0.0)), sd(p + float2(0.0, 1.0)) - sd(p - float2(0.0, 1.0)));
    float2 n = g / max(length(g), 0.001);
    float t = clamp(1.0 - d / edge, 0.0, 1.0);
    float bend = 1.0 - sqrt(max(0.0, 1.0 - t * t));
    float push = bend * edge * 1.25;
    float2 z = p - n * push;
    float3 mid = mix(soft(z, one * 3.2), soft(z, one * 1.4), 0.5);
    float3 rim = float3(at(p - n * push * 1.06).r, at(z).g, at(p - n * push * 0.94).b);
    float3 c = mix(mid, rim, t * t * 0.8);
    c = mix(c, tint.rgb, tint.a * mix(1.0, tint.a > 0.9 ? 0.94 : 0.72, t * t));
    float f = dot(n, float2(-0.55, -0.835));
    float sp = f * f * (f > 0.0 ? 1.0 : 0.6);
    float line = 1.0 - clamp(abs(d - one * 0.8) / (one * 0.9), 0.0, 1.0);
    c += lit * (line * (0.16 + 0.74 * sp) + t * t * t * (0.05 + 0.16 * sp));
    float a = clamp(d + 0.5, 0.0, 1.0);
    return half4(half3(clamp(c, 0.0, 1.0)) * half(a), half(a));
}
"""
}

/** Glasfläche für Knöpfe. Ohne passenden Hintergrund oder auf älteren Geräten eine normale Fläche mit Lichtkante. */
class Lens(private val fill: Int, private val stroke: Int, private val r: Float) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val q = RectF()
    private val night = Ui.c.dark
    private val milk = Ui.c.milk
    private val plain = Shape(fill, stroke, r)
    private var sh: RuntimeShader? = null
    private var img: Bitmap? = null
    private val at = FloatArray(2)

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val pane = if (Glass.on) paneOf(this, at) else null
        val pic = pane?.back
        val s = if (pic == null) null else sh ?: Glass.shader().also { sh = it }
        if (pic == null || s == null) { flat(canvas); return }
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (img !== pic) {
            img = pic
            s.setInputShader("back", BitmapShader(pic, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
        }
        val solid = fill ushr 24 > 0xF0
        val t = if (solid) fill else milk
        s.setFloatUniform("size", w, h)
        s.setFloatUniform("org", at[0] + b.left, at[1] + b.top)
        s.setFloatUniform("sc", pane.backScale)
        s.setFloatUniform("r", min(px(r), min(w, h) / 2))
        s.setFloatUniform("edge", min(min(w, h) * 0.32f, px(20f)))
        s.setFloatUniform("one", px(1f))
        s.setFloatUniform("lit", if (night) 1f else if (solid) 0.45f else 0.8f)
        s.setFloatUniform("tint", (t shr 16 and 255) / 255f, (t shr 8 and 255) / 255f, (t and 255) / 255f, if (solid) 0.94f else (t ushr 24) / 255f)
        p.shader = s
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        q.set(-1f, -1f, w + 1, h + 1)
        canvas.drawRoundRect(q, 0f, 0f, p)
        canvas.restore()
        p.shader = null
    }

    private fun flat(canvas: Canvas) {
        val b = bounds
        plain.setBounds(b.left, b.top, b.right, b.bottom)
        plain.draw(canvas)
        if (fill == 0) return
        val i = px(0.6f)
        q.set(b.left + i, b.top + i, b.right - i, b.bottom - i)
        val k = min(px(r), min(q.width(), q.height()) / 2)
        p.style = Paint.Style.STROKE
        p.strokeWidth = px(1.2f)
        p.shader = LinearGradient(q.left, q.top, q.right, q.bottom, intArrayOf(alpha(0xFFFFFF, if (night) 0x80 else 0xF0), alpha(0xFFFFFF, 0x14), alpha(0xFFFFFF, if (night) 0x4D else 0xB0)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRoundRect(q, k, k, p)
        p.shader = null
        p.style = Paint.Style.FILL
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/**
 * Echtes Glas über laufendem Inhalt: zeigt live, was dahinter liegt, weich verschwommen und am Rand gebogen.
 * src: Ansichten dahinter, von unten nach oben. base: deckende Farbe, falls das Gerät keine Shader kann.
 */
class LiveGlass(ctx: Context, private val r: Float, private val tint: Int, private val base: Int, private val blur: Float, private val src: () -> List<View>) : View(ctx) {
    private val node = if (Glass.on) RenderNode("glas") else null
    private val sh = Glass.shader()
    private val solid = Shape(base, Ui.c.popSt, r)
    private val under = Ui.c.bg
    private val night = Ui.c.dark
    private val me = IntArray(2)
    private val you = IntArray(2)
    private var ready = false
    private val before = ViewTreeObserver.OnPreDrawListener { record(); true }

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(
        if (MeasureSpec.getMode(w) == MeasureSpec.EXACTLY) MeasureSpec.getSize(w) else 0,
        if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) MeasureSpec.getSize(h) else 0)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(before)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(before)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        ready = false
        val s = sh ?: return
        val n = node ?: return
        if (w == 0 || h == 0) return
        s.setFloatUniform("size", w.toFloat(), h.toFloat())
        s.setFloatUniform("org", 0f, 0f)
        s.setFloatUniform("sc", 1f)
        s.setFloatUniform("r", min(px(r), min(w, h) / 2f))
        s.setFloatUniform("edge", min(min(w, h) * 0.3f, px(20f)))
        s.setFloatUniform("one", px(1f))
        s.setFloatUniform("lit", if (night) 0.8f else 0.7f)
        s.setFloatUniform("tint", (tint shr 16 and 255) / 255f, (tint shr 8 and 255) / 255f, (tint and 255) / 255f, (tint ushr 24) / 255f)
        n.setPosition(0, 0, w, h)
        n.setRenderEffect(RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(s, "back"), RenderEffect.createBlurEffect(px(blur), px(blur), Shader.TileMode.CLAMP)))
        ready = true
    }

    /** Vor jedem Bild merken, was gerade dahinter liegt. Kostet wenig, weil Android die fertigen Teile wiederverwendet. */
    private fun record() {
        val n = node ?: return
        if (!ready || width == 0 || !isShown) return
        val c = n.beginRecording(width, height)
        try {
            c.drawColor(under)
            getLocationInWindow(me)
            for (v in src()) {
                v.getLocationInWindow(you)
                c.save()
                c.translate((you[0] - me[0]).toFloat(), (you[1] - me[1]).toFloat())
                v.draw(c)
                c.restore()
            }
        } catch (e: Exception) {
            // Lieber eine normale Fläche als ein Absturz.
            ready = false
            post { invalidate() }
        } finally { n.endRecording() }
    }

    override fun onDraw(canvas: Canvas) {
        val n = node
        if (n != null && ready && canvas.isHardwareAccelerated) {
            if (!n.hasDisplayList()) record()
            canvas.drawRenderNode(n)
        } else {
            solid.setBounds(0, 0, width, height)
            solid.draw(canvas)
        }
    }
}
