@file:OptIn(ExperimentalFoundationApi::class)

package at.carbonos.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.carbonos.launcher.AppEntry
import at.carbonos.launcher.AppRepository
import at.carbonos.launcher.StyledIcon

/** Die Carbon-Icon-Form: weiches Quadrat wie bei iOS (22,5 % Rundung). */
val IconShape: Shape = RoundedCornerShape(percent = 23)

fun Modifier.glass(c: CarbonColors, shape: Shape, fill: Color = c.surf): Modifier =
    this.clip(shape).background(fill).border(1.dp, c.stroke, shape)

@Composable
fun AppTile(entry: AppEntry, repo: AppRepository, carbon: Boolean, size: Dp) {
    val c = LocalCarbon.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val icon = repo.icon(entry, carbon, c.dark, px)
    val shadowColor = if (c.dark) Color.Black else Color(0xFF3C301E)
    Box(
        modifier = Modifier
            .size(size)
            .shadow(elevation = 5.dp, shape = IconShape, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(IconShape)
            .background(
                if (icon == null) Brush.verticalGradient(listOf(c.thick, c.surf))
                else Brush.verticalGradient(listOf(Color(icon.top), Color(icon.bottom)))
            )
            .border(0.5.dp, Color.White.copy(alpha = if (c.dark) 0.08f else 0.35f), IconShape),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Image(
                bitmap = icon.bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = if (icon.mode == StyledIcon.FULL) Modifier.fillMaxSize() else Modifier.fillMaxSize(),
            )
        }
    }
}

/** App-Icon mit Beschriftung, antippen = öffnen, lange drücken = Menü. */
@Composable
fun AppCell(
    entry: AppEntry,
    repo: AppRepository,
    carbon: Boolean,
    iconSize: Dp,
    showLabel: Boolean,
    onLongPress: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalCarbon.current
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .width(iconSize + 24.dp)
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                role = Role.Button,
                onClickLabel = "Öffnen",
                onLongClickLabel = "Optionen",
                onClick = { repo.launch(entry) },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress(entry)
                },
            )
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Top,
    ) {
        AppTile(entry, repo, carbon, iconSize)
        if (showLabel) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = entry.label,
                style = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, color = c.ink, textAlign = TextAlign.Center),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(iconSize + 24.dp),
            )
        }
    }
}
