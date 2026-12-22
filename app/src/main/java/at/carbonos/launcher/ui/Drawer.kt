package at.carbonos.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.carbonos.launcher.AppEntry
import at.carbonos.launcher.AppRepository
import kotlinx.coroutines.launch
import java.text.Normalizer

private fun normalize(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()

private fun letterOf(label: String): Char {
    val ch = normalize(label).firstOrNull()?.uppercaseChar() ?: '#'
    return if (ch in 'A'..'Z') ch else '#'
}

@Composable
fun AppDrawer(
    apps: List<AppEntry>,
    repo: AppRepository,
    carbon: Boolean,
    columns: Int,
    onLongPress: (AppEntry) -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val c = LocalCarbon.current
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val filtered = remember(apps, query) {
        val q = normalize(query.trim())
        if (q.isEmpty()) apps else apps.filter { normalize(it.label).contains(q) }
    }
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val letters = remember(apps) { apps.map { letterOf(it.label) }.distinct() }
    val currentLetter by remember(filtered) {
        derivedStateOf { filtered.getOrNull(gridState.firstVisibleItemIndex)?.let { letterOf(it.label) } }
    }
    val iconSize = if (columns >= 5) 52.dp else 60.dp

    Box(
        Modifier
            .fillMaxSize()
            .background(c.veil)
            .statusBarsPadding()
            .imePadding()
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Alle Apps", style = TextStyle(fontSize = 34.sp, lineHeight = 41.sp, color = c.ink), modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(c.thick, CircleShape)
                        .clickable(onClickLabel = "Einstellungen") { onOpenSettings() },
                    contentAlignment = Alignment.Center,
                ) { GearIcon(c.ink) }
            }
            // Suchfeld: Platzhalter verschwindet beim Antippen, damit der Cursor nie durch den Text läuft.
            Box(
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .padding(top = 16.dp)
                    .fillMaxWidth()
                    .height(48.dp)
                    .glass(c, RoundedCornerShape(24.dp))
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SearchIcon(c.muted)
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty() && !focused) {
                            Text("Apps suchen", style = TextStyle(fontSize = 17.sp, color = c.muted))
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 17.sp, color = c.ink),
                            cursorBrush = SolidColor(c.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                filtered.firstOrNull()?.let { repo.launch(it); onClose() }
                            }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics { contentDescription = "Apps suchen" }
                                .onFocusChanged { focused = it.isFocused },
                        )
                    }
                    if (query.isNotEmpty()) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Eingabe löschen") { query = "" },
                            contentAlignment = Alignment.Center,
                        ) { CloseIcon(c.sec) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    items(filtered, key = { it.key }) { app ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                            AppCell(app, repo, carbon, iconSize, true, onLongPress = {
                                focus.clearFocus()
                                onLongPress(it)
                            })
                        }
                    }
                }
                if (query.isEmpty()) {
                    Column(
                        modifier = Modifier.width(28.dp).fillMaxHeight().padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.SpaceEvenly,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        letters.forEach { l ->
                            val active = l == currentLetter
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .background(if (active) c.accent else Color.Transparent, CircleShape)
                                    .clickable(onClickLabel = "Zu $l springen") {
                                        val idx = filtered.indexOfFirst { letterOf(it.label) == l }
                                        if (idx >= 0) scope.launch { gridState.scrollToItem(idx) }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(l.toString(), style = TextStyle(fontSize = 11.sp, color = if (active) c.onAccent else c.sec))
                            }
                        }
                    }
                }
            }
        }
    }
}
