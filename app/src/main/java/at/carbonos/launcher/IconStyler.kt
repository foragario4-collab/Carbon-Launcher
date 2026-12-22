package at.carbonos.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette

/**
 * Ein fertig aufbereitetes Icon.
 * [mode]: TILE = Motiv auf Verlaufs-Kachel, FULL = Original randlos in Carbon-Form,
 * PLAIN = Original klein auf heller/dunkler Kachel (alte Icons ohne Ebenen).
 */
class StyledIcon(
    val bitmap: ImageBitmap,
    val top: Int,
    val bottom: Int,
    val mode: Int,
) {
    companion object {
        const val TILE = 0
        const val FULL = 1
        const val PLAIN = 2
    }
}

/**
 * Wandelt das echte Icon einer App in den Carbon-Stil um:
 * 1. einfarbige Ebene (Android "Themed Icons"), falls die App eine hat,
 * 2. sonst die Vordergrund-Ebene als Silhouette,
 * 3. die Kachelfarbe kommt aus der Hauptfarbe des Original-Icons.
 */
object IconStyler {
    private const val GRAPHITE = 0xFF4A4845.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val DARK_TOP = 0xFF2E2F33.toInt()
    private const val DARK_BOTTOM = 0xFF1A1B1E.toInt()
    private const val LIGHT_TOP = 0xFFFFFFFF.toInt()
    private const val LIGHT_BOTTOM = 0xFFF1EDE6.toInt()

    /** Ebenen von Adaptive Icons sind 108dp groß, sichtbar sind die mittleren 72dp. */
    private const val LAYER_PAD = 0.25f

    fun style(icon: Drawable, carbon: Boolean, dark: Boolean, sizePx: Int): StyledIcon {
        val size = sizePx.coerceAtLeast(48)
        val plainTop = if (dark) DARK_TOP else LIGHT_TOP
        val plainBottom = if (dark) DARK_BOTTOM else LIGHT_BOTTOM

        if (icon !is AdaptiveIconDrawable) {
            // Altes Icon ohne Ebenen: klein auf neutraler Kachel.
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val inset = (size * 0.14f).toInt()
            icon.setBounds(inset, inset, size - inset, size - inset)
            icon.draw(Canvas(bmp))
            return StyledIcon(bmp.asImageBitmap(), plainTop, plainBottom, StyledIcon.PLAIN)
        }

        if (!carbon) {
            return StyledIcon(renderFull(icon, size).asImageBitmap(), plainTop, plainBottom, StyledIcon.FULL)
        }

        val base = tileColor(icon)
        val glyphColor = if (dark) ColorUtils.blendARGB(base, WHITE, 0.45f) else WHITE
        val top = if (dark) DARK_TOP else ColorUtils.blendARGB(base, WHITE, 0.18f)
        val bottom = if (dark) DARK_BOTTOM else ColorUtils.blendARGB(base, 0xFF000000.toInt(), 0.12f)

        val mono: Drawable? = if (Build.VERSION.SDK_INT >= 33) icon.monochrome else null
        if (mono != null) {
            val glyph = renderLayer(mono, size, glyphColor)
            return StyledIcon(glyph.asImageBitmap(), top, bottom, StyledIcon.TILE)
        }

        val fg = icon.foreground
        if (fg != null) {
            val fgBitmap = renderLayer(fg, size, null)
            // Füllt der Vordergrund fast alles aus, ergibt eine Silhouette nur einen Klecks:
            // dann lieber das Original randlos in Carbon-Form.
            if (coverage(fgBitmap) < 0.55f) {
                return StyledIcon(tint(fgBitmap, glyphColor).asImageBitmap(), top, bottom, StyledIcon.TILE)
            }
        }
        return StyledIcon(renderFull(icon, size).asImageBitmap(), plainTop, plainBottom, StyledIcon.FULL)
    }

    /** Hauptfarbe: bevorzugt der Hintergrund der App, sonst die kräftigste Farbe im Icon. */
    private fun tileColor(icon: AdaptiveIconDrawable): Int {
        var base = 0
        val bg = icon.background
        if (bg != null) {
            val bgBitmap = renderLayer(bg, 32, null)
            val dominant = Palette.from(bgBitmap).generate().getDominantColor(0)
            if (dominant != 0 && !isNearWhite(dominant)) base = dominant
        }
        if (base == 0) {
            val p = Palette.from(renderFull(icon, 48)).generate()
            base = p.vibrantSwatch?.rgb
                ?: p.darkVibrantSwatch?.rgb
                ?: p.dominantSwatch?.rgb?.takeIf { !isNearWhite(it) }
                ?: GRAPHITE
        }
        // Weißes Motiv muss lesbar bleiben.
        if (ColorUtils.calculateLuminance(base) > 0.55) {
            base = ColorUtils.blendARGB(base, 0xFF000000.toInt(), 0.3f)
        }
        return base or 0xFF000000.toInt()
    }

    private fun isNearWhite(color: Int): Boolean = ColorUtils.calculateLuminance(color) > 0.85

    private fun renderLayer(d: Drawable, size: Int, tintColor: Int?): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pad = (size * LAYER_PAD).toInt()
        val drawable = if (tintColor != null) d.mutate() else d
        if (tintColor != null) {
            drawable.colorFilter = PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
        }
        drawable.setBounds(-pad, -pad, size + pad, size + pad)
        drawable.draw(canvas)
        if (tintColor != null) drawable.colorFilter = null
        return bmp
    }

    private fun renderFull(icon: AdaptiveIconDrawable, size: Int): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pad = (size * LAYER_PAD).toInt()
        icon.background?.let { it.setBounds(-pad, -pad, size + pad, size + pad); it.draw(canvas) }
        icon.foreground?.let { it.setBounds(-pad, -pad, size + pad, size + pad); it.draw(canvas) }
        return bmp
    }

    private fun tint(src: Bitmap, color: Int): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        }
        Canvas(out).drawBitmap(src, 0f, 0f, paint)
        return out
    }

    private fun coverage(bmp: Bitmap): Float {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        var filled = 0
        for (px in pixels) if ((px ushr 24) > 40) filled++
        return filled.toFloat() / pixels.size
    }
}
