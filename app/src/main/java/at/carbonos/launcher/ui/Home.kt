@file:OptIn(ExperimentalFoundationApi::class)

package at.carbonos.launcher.ui

import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.carbonos.launcher.AppEntry
import at.carbonos.launcher.AppRepository
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

const val ROWS_FIRST_PAGE = 3
const val ROWS_OTHER_PAGES = 5

/** Teilt die Startbildschirm-Apps auf Seiten auf (Seite 1 hat oben das Uhr-Widget). */
fun homePages(items: List<AppEntry>, columns: Int): List<List<AppEntry>> {
    val first = items.take(columns * ROWS_FIRST_PAGE)
    val rest = items.drop(first.size).chunked(columns * ROWS_OTHER_PAGES)
    return listOf(first) + rest
}

@Composable
fun HomePager(
    pages: List<List<AppEntry>>,
    pagerState: PagerState,
    repo: AppRepository,
    carbon: Boolean,
    columns: Int,
    onLongPress: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val iconSize = if (columns >= 5) 52.dp else 60.dp
    HorizontalPager(state = pagerState, modifier = modifier, beyondViewportPageCount = 1) { page ->
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (page == 0) {
                Spacer(Modifier.height(8.dp))
                ClockWidget()
                Spacer(Modifier.weight(1f))
            } else {
                Spacer(Modifier.height(24.dp))
            }
            AppGrid(pages.getOrElse(page) { emptyList() }, columns, iconSize, repo, carbon, onLongPress)
            if (page != 0) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
fun AppGrid(
    items: List<AppEntry>,
    columns: Int,
    iconSize: Dp,
    repo: AppRepository,
    carbon: Boolean,
    onLongPress: (AppEntry) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                for (i in 0 until columns) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                        row.getOrNull(i)?.let { AppCell(it, repo, carbon, iconSize, true, onLongPress) }
                    }
                }
            }
        }
    }
}

@Composable
fun ClockWidget() {
    val c = LocalCarbon.current
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalDateTime.now()
            delay((60 - now.second).coerceAtLeast(1) * 1000L)
        }
    }
    val time = now.format(DateTimeFormatter.ofPattern("HH:mm"))
    val date = now.format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glass(c, RoundedCornerShape(26.dp))
            .clickable(onClickLabel = "Uhr öffnen") {
                try {
                    context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Throwable) {
                }
            }
            .padding(horizontal = 22.dp, vertical = 18.dp),
    ) {
        Text(time, style = TextStyle(fontSize = 64.sp, lineHeight = 68.sp, fontWeight = FontWeight.Light, color = c.ink, letterSpacing = (-1).sp))
        Text(date, style = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, color = c.sec))
    }
}

@Composable
fun PageDots(count: Int, current: Int) {
    val c = LocalCarbon.current
    if (count <= 1) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            Box(Modifier.size(7.dp).background(if (i == current) c.ink else c.faint, CircleShape))
        }
    }
}

@Composable
fun Dock(items: List<AppEntry>, repo: AppRepository, carbon: Boolean, showLabels: Boolean, onLongPress: (AppEntry) -> Unit) {
    val c = LocalCarbon.current
    Row(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .glass(c, RoundedCornerShape(32.dp), c.thin)
            .padding(vertical = if (showLabels) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until 4) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                items.getOrNull(i)?.let { AppCell(it, repo, carbon, 60.dp, showLabels, onLongPress) }
            }
        }
    }
}
