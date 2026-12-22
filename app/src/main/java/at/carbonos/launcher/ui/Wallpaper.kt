package at.carbonos.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke

/** Das Carbon-Wellen-Hintergrundbild, als Vektor gezeichnet (scharf auf jeder Bildschirmgröße). */
@Composable
fun CarbonWallpaper(dark: Boolean, modifier: Modifier = Modifier) {
    val base = if (dark) listOf(Color(0xFF121316), Color(0xFF08090A)) else listOf(Color(0xFFF2EDE4), Color(0xFFE2D8C8))
    val bands = if (dark) {
        listOf(
            Color(0xFF2A2C31) to Color(0xFF0A0B0D),
            Color(0xFF0B0C0E) to Color(0xFF24262B),
            Color(0xFF303238) to Color(0xFF0A0B0C),
            Color(0xFF0C0D0F) to Color(0xFF1E2024),
        )
    } else {
        listOf(
            Color(0xFFF8F4EE) to Color(0xFFDDD3C2),
            Color(0xFFE6DDCE) to Color(0xFFF5F0E8),
            Color(0xFFF7F3EC) to Color(0xFFD9CEBC),
            Color(0xFFE4DACA) to Color(0xFFF3EEE6),
        )
    }
    val crest = if (dark) Color(0x99FFFFFF) else Color(0xE6FFFFFF)

    Canvas(modifier.fillMaxSize()) {
        val sx = size.width / 390f
        val sy = size.height / 844f
        fun pt(x: Float, y: Float) = Offset(x * sx, y * sy)

        drawRect(Brush.linearGradient(base, start = Offset.Zero, end = Offset(size.width, size.height)))

        val shapes = listOf(
            floatArrayOf(0f, 330f, 110f, 300f, 190f, 220f, 390f, 140f, 390f, 290f, 250f, 320f, 140f, 410f, 0f, 510f),
            floatArrayOf(0f, 510f, 140f, 410f, 250f, 320f, 390f, 290f, 390f, 470f, 260f, 500f, 150f, 600f, 0f, 700f),
            floatArrayOf(0f, 700f, 150f, 600f, 260f, 500f, 390f, 470f, 390f, 660f, 280f, 690f, 170f, 760f, 90f, 844f),
        )
        shapes.forEachIndexed { i, v ->
            val path = Path().apply {
                moveTo(v[0] * sx, v[1] * sy)
                cubicTo(v[2] * sx, v[3] * sy, v[4] * sx, v[5] * sy, v[6] * sx, v[7] * sy)
                lineTo(v[8] * sx, v[9] * sy)
                cubicTo(v[10] * sx, v[11] * sy, v[12] * sx, v[13] * sy, v[14] * sx, v[15] * sy)
                if (i == 2) lineTo(0f, size.height)
                close()
            }
            val b = path.getBounds()
            drawPath(path, Brush.linearGradient(listOf(bands[i].first, bands[i].second), start = b.topLeft, end = Offset(b.left + b.width * 0.35f, b.bottom)))
        }
        val last = Path().apply {
            moveTo(90f * sx, size.height)
            cubicTo(170f * sx, 760f * sy, 280f * sx, 690f * sy, size.width, 660f * sy)
            lineTo(size.width, size.height)
            close()
        }
        val lb = last.getBounds()
        drawPath(last, Brush.linearGradient(listOf(bands[3].first, bands[3].second), start = lb.topLeft, end = Offset(lb.left + lb.width * 0.35f, lb.bottom)))

        val crests = listOf(
            listOf(pt(0f, 330f), pt(110f, 300f), pt(190f, 220f), pt(390f, 140f)),
            listOf(pt(0f, 510f), pt(140f, 410f), pt(250f, 320f), pt(390f, 290f)),
            listOf(pt(0f, 700f), pt(150f, 600f), pt(260f, 500f), pt(390f, 470f)),
            listOf(pt(90f, 844f), pt(170f, 760f), pt(280f, 690f), pt(390f, 660f)),
        )
        for (c in crests) {
            val p = Path().apply {
                moveTo(c[0].x, c[0].y)
                cubicTo(c[1].x, c[1].y, c[2].x, c[2].y, c[3].x, c[3].y)
            }
            drawPath(p, crest.copy(alpha = crest.alpha * 0.18f), style = Stroke(width = 16f * sx))
            drawPath(p, crest.copy(alpha = crest.alpha * 0.7f), style = Stroke(width = 1.6f * sx))
        }
    }
}
