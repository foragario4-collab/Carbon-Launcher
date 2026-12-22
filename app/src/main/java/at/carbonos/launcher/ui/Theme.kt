package at.carbonos.launcher.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Farben aus dem Carbon-OS-Baukasten (Hell/Dunkel). */
@Immutable
data class CarbonColors(
    val dark: Boolean,
    val bg: Color,
    val ink: Color,
    val sec: Color,
    val muted: Color,
    val faint: Color,
    val surf: Color,
    val thin: Color,
    val thick: Color,
    val sheet: Color,
    val stroke: Color,
    val hair: Color,
    val accent: Color,
    val onAccent: Color,
    val veil: Color,
)

object Accents {
    val names = listOf("Salbei", "Ozean", "Terrakotta", "Pflaume", "Sand")
    val light = listOf(Color(0xFF5E7D4E), Color(0xFF2F6690), Color(0xFFA4552F), Color(0xFF6E4A7E), Color(0xFF8A6A2E))
    val dark = listOf(Color(0xFFB9D3A3), Color(0xFFA9D2F2), Color(0xFFF0B79A), Color(0xFFD6BEE6), Color(0xFFE3CFA3))
}

fun carbonColors(dark: Boolean, accentIndex: Int): CarbonColors {
    val i = accentIndex.coerceIn(0, Accents.names.size - 1)
    return if (dark) {
        CarbonColors(
            dark = true,
            bg = Color(0xFF0D0E10),
            ink = Color(0xFFF2F2F4),
            sec = Color(0xC7EBEBF5),
            muted = Color(0x99EBEBF5),
            faint = Color(0x4DEBEBF5),
            surf = Color(0x14FFFFFF),
            thin = Color(0x0DFFFFFF),
            thick = Color(0x24FFFFFF),
            sheet = Color(0xF2121316),
            stroke = Color(0x1FFFFFFF),
            hair = Color(0x1AFFFFFF),
            accent = Accents.dark[i],
            onAccent = Color(0xFF0B1A26),
            veil = Color(0xB30D0E10),
        )
    } else {
        CarbonColors(
            dark = false,
            bg = Color(0xFFECE6DA),
            ink = Color(0xFF2A2722),
            sec = Color(0xD92A2722),
            muted = Color(0xB32A2722),
            faint = Color(0x592A2722),
            surf = Color(0x94FFFFFF),
            thin = Color(0x6BFFFFFF),
            thick = Color(0xC7FFFFFF),
            sheet = Color(0xF5F0EBE2),
            stroke = Color(0xD9FFFFFF),
            hair = Color(0x1F2A2722),
            accent = Accents.light[i],
            onAccent = Color(0xFFFFFFFF),
            veil = Color(0xB8ECE6DA),
        )
    }
}

val LocalCarbon = staticCompositionLocalOf { carbonColors(false, 0) }
