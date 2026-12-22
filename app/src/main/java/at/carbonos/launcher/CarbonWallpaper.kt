package at.carbonos.launcher

import android.app.Activity
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.util.DisplayMetrics

/**
 * Zeichnet die Carbon-Wellen als Bild und setzt es als echtes Android-Hintergrundbild
 * (Startbildschirm und Sperrbildschirm). So sieht man es auch in den Wisch-Animationen des Systems.
 */
object CarbonWallpaper {

    fun apply(activity: Activity, dark: Boolean) {
        val (w, h) = screenSize(activity)
        val bmp = render(w, h, dark)
        val wm = WallpaperManager.getInstance(activity)
        wm.setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
        bmp.recycle()
    }

    private fun screenSize(activity: Activity): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = activity.windowManager.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun c(v: Long): Int = v.toInt()

    fun render(width: Int, height: Int, dark: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val sx = width / 390f
        val sy = height / 844f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val base = if (dark) intArrayOf(c(0xFF121316), c(0xFF08090A)) else intArrayOf(c(0xFFF2EDE4), c(0xFFE2D8C8))
        val bands = if (dark) {
            arrayOf(
                intArrayOf(c(0xFF2A2C31), c(0xFF0A0B0D)),
                intArrayOf(c(0xFF0B0C0E), c(0xFF24262B)),
                intArrayOf(c(0xFF303238), c(0xFF0A0B0C)),
                intArrayOf(c(0xFF0C0D0F), c(0xFF1E2024)),
            )
        } else {
            arrayOf(
                intArrayOf(c(0xFFF8F4EE), c(0xFFDDD3C2)),
                intArrayOf(c(0xFFE6DDCE), c(0xFFF5F0E8)),
                intArrayOf(c(0xFFF7F3EC), c(0xFFD9CEBC)),
                intArrayOf(c(0xFFE4DACA), c(0xFFF3EEE6)),
            )
        }
        val crestColor = if (dark) c(0xFFFFFFFF) else c(0xFFFFFFFF)
        val crestAlpha = if (dark) 0.6f else 0.9f

        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), base[0], base[1], Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)

        val shapes = listOf(
            floatArrayOf(0f, 330f, 110f, 300f, 190f, 220f, 390f, 140f, 390f, 290f, 250f, 320f, 140f, 410f, 0f, 510f),
            floatArrayOf(0f, 510f, 140f, 410f, 250f, 320f, 390f, 290f, 390f, 470f, 260f, 500f, 150f, 600f, 0f, 700f),
            floatArrayOf(0f, 700f, 150f, 600f, 260f, 500f, 390f, 470f, 390f, 660f, 280f, 690f, 170f, 760f, 90f, 844f),
        )
        val bounds = RectF()
        shapes.forEachIndexed { i, v ->
            val path = Path().apply {
                moveTo(v[0] * sx, v[1] * sy)
                cubicTo(v[2] * sx, v[3] * sy, v[4] * sx, v[5] * sy, v[6] * sx, v[7] * sy)
                lineTo(v[8] * sx, v[9] * sy)
                cubicTo(v[10] * sx, v[11] * sy, v[12] * sx, v[13] * sy, v[14] * sx, v[15] * sy)
                if (i == 2) lineTo(0f, height.toFloat())
                close()
            }
            path.computeBounds(bounds, true)
            paint.shader = LinearGradient(
                bounds.left, bounds.top, bounds.left + bounds.width() * 0.35f, bounds.bottom,
                bands[i][0], bands[i][1], Shader.TileMode.CLAMP,
            )
            canvas.drawPath(path, paint)
        }
        val last = Path().apply {
            moveTo(90f * sx, height.toFloat())
            cubicTo(170f * sx, 760f * sy, 280f * sx, 690f * sy, width.toFloat(), 660f * sy)
            lineTo(width.toFloat(), height.toFloat())
            close()
        }
        last.computeBounds(bounds, true)
        paint.shader = LinearGradient(
            bounds.left, bounds.top, bounds.left + bounds.width() * 0.35f, bounds.bottom,
            bands[3][0], bands[3][1], Shader.TileMode.CLAMP,
        )
        canvas.drawPath(last, paint)

        // Lichtkanten der Wellen: breit und zart, darüber eine feine Linie.
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = crestColor
        val crests = listOf(
            floatArrayOf(0f, 330f, 110f, 300f, 190f, 220f, 390f, 140f),
            floatArrayOf(0f, 510f, 140f, 410f, 250f, 320f, 390f, 290f),
            floatArrayOf(0f, 700f, 150f, 600f, 260f, 500f, 390f, 470f),
            floatArrayOf(90f, 844f, 170f, 760f, 280f, 690f, 390f, 660f),
        )
        for (v in crests) {
            val p = Path().apply {
                moveTo(v[0] * sx, v[1] * sy)
                cubicTo(v[2] * sx, v[3] * sy, v[4] * sx, v[5] * sy, v[6] * sx, v[7] * sy)
            }
            paint.alpha = (255 * crestAlpha * 0.18f).toInt()
            paint.strokeWidth = 16f * sx
            canvas.drawPath(p, paint)
            paint.alpha = (255 * crestAlpha * 0.7f).toInt()
            paint.strokeWidth = 1.6f * sx
            canvas.drawPath(p, paint)
        }
        return bmp
    }
}
