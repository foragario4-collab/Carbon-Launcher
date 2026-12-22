package at.carbonos.launcher.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.carbonos.launcher.AppEntry
import at.carbonos.launcher.AppRepository
import at.carbonos.launcher.Prefs
import at.carbonos.launcher.Updater


/** Abgedunkelter Hintergrund; antippen schließt. */
@Composable
fun Scrim(onDismiss: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val c = LocalCarbon.current
    Box(
        Modifier
            .fillMaxSize()
            .background(if (c.dark) Color(0x80000000) else Color(0x402A2722))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = "Schließen",
            ) { onDismiss() },
    ) { content() }
}

@Composable
private fun MenuRow(label: String, icon: String, danger: Boolean = false, onClick: () -> Unit) {
    val c = LocalCarbon.current
    val color = if (danger) (if (c.dark) Color(0xFFFF6961) else Color(0xFFB5453A)) else c.ink
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = TextStyle(fontSize = 16.sp, color = color), modifier = Modifier.weight(1f))
        LineIcon(icon, color, 20.dp)
    }
}

/** Menü nach langem Drücken auf eine App. */
@Composable
fun AppMenu(
    entry: AppEntry,
    repo: AppRepository,
    prefs: Prefs,
    carbon: Boolean,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalCarbon.current
    val onHome = entry.key in prefs.home
    val inDock = entry.key in prefs.dock
    Scrim(onDismiss) {
        Column(
            modifier = Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 300.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppTile(entry, repo, carbon, 72.dp)
            Spacer(Modifier.height(10.dp))
            Text(
                entry.label,
                style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = c.ink, textAlign = TextAlign.Center),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(c.sheet)
                    .border(1.dp, c.stroke, RoundedCornerShape(22.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                if (onHome) {
                    MenuRow("Vom Startbildschirm entfernen", Paths.REMOVE) { prefs.removeFromHome(entry.key); onDismiss() }
                } else if (!inDock) {
                    MenuRow("Zum Startbildschirm", Paths.HOME) { prefs.addToHome(entry.key); onDismiss() }
                }
                Divider()
                if (inDock) {
                    MenuRow("Aus dem Dock nehmen", Paths.DOCK) { prefs.removeFromDock(entry.key); onDismiss() }
                } else {
                    MenuRow("Ins Dock legen", Paths.DOCK) {
                        if (!prefs.addToDock(entry.key)) onShowMessage("Das Dock ist voll – nimm zuerst eine App heraus.")
                        onDismiss()
                    }
                }
                Divider()
                MenuRow("App-Info", Paths.INFO) { repo.openAppInfo(entry); onDismiss() }
                Divider()
                MenuRow("Deinstallieren", Paths.TRASH, danger = true) { repo.uninstall(entry); onDismiss() }
            }
        }
    }
}

@Composable
private fun Divider() {
    val c = LocalCarbon.current
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.hair))
}

@Composable
private fun SectionLabel(text: String) {
    val c = LocalCarbon.current
    Text(
        text.uppercase(),
        style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp, color = c.muted),
        modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val c = LocalCarbon.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(c.surf)
            .border(1.dp, c.stroke, RoundedCornerShape(20.dp))
            .padding(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            val active = i == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(17.dp))
                    .background(if (active) c.accent else Color.Transparent)
                    .clickable(role = Role.RadioButton, onClickLabel = label) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = if (active) FontWeight.Medium else FontWeight.Normal, color = if (active) c.onAccent else c.ink))
            }
        }
    }
}

/** Einstellungen des Launchers als Sheet von unten. */
@Composable
fun SettingsSheet(prefs: Prefs, onDismiss: () -> Unit) {
    val c = LocalCarbon.current
    val context = LocalContext.current
    Scrim(onDismiss) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(c.sheet)
                .border(1.dp, c.stroke, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).width(36.dp).height(5.dp).background(c.faint, CircleShape))
            Spacer(Modifier.height(14.dp))
            Text("Carbon", style = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, color = c.ink))

            SectionLabel("Darstellung")
            Segmented(listOf("System", "Hell", "Dunkel"), prefs.themeMode) { prefs.updateThemeMode(it) }

            SectionLabel("Akzentfarbe")
            val accents = if (c.dark) Accents.dark else Accents.light
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(start = 4.dp)) {
                accents.forEachIndexed { i, col ->
                    val active = i == (if (c.dark) prefs.accentDark else prefs.accentLight)
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .border(if (active) 3.dp else 1.dp, if (active) c.ink else c.stroke, CircleShape)
                            .padding(if (active) 5.dp else 0.dp)
                            .clip(CircleShape)
                            .background(col)
                            .clickable(role = Role.RadioButton, onClickLabel = Accents.names[i]) { prefs.updateAccent(c.dark, i) },
                    )
                }
            }

            SectionLabel("Icons")
            Segmented(listOf("Carbon-Stil", "Original"), prefs.iconStyle) { prefs.updateIconStyle(it) }

            SectionLabel("Raster")
            Segmented(listOf("4 Spalten", "5 Spalten"), if (prefs.columns >= 5) 1 else 0) { prefs.updateColumns(if (it == 1) 5 else 4) }

            SectionLabel("Dock")
            Segmented(listOf("Ohne Namen", "Mit Namen"), if (prefs.dockLabels) 1 else 0) { prefs.updateDockLabels(it == 1) }

            SectionLabel("Hintergrund")
            Segmented(listOf("Carbon-Wellen", "Eigenes Bild"), prefs.wallpaper) { prefs.updateWallpaper(it) }
            if (prefs.wallpaper == 1) {
                Text(
                    "Wähle dein Bild in den Android-Einstellungen unter Hintergrund. Carbon lässt es dann unverändert.",
                    style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = c.muted),
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }

            SectionLabel("Updates")
            UpdateRow()

            Spacer(Modifier.height(24.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(25.dp))
                    .background(c.accent)
                    .clickable(role = Role.Button) {
                        try {
                            context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Throwable) {
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("Als Standard-Startbildschirm festlegen", style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.onAccent))
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Carbon OS · Version ${Updater.currentVersion} · basiert auf GrapheneOS",
                style = TextStyle(fontSize = 12.sp, color = c.muted, textAlign = TextAlign.Center),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
        }
    }
}

/** "Nach Updates suchen": prüft, lädt und installiert in einem Schritt. */
@Composable
private fun UpdateRow() {
    val c = LocalCarbon.current
    val context = LocalContext.current
    val state = Updater.state
    val (label, hint) = when (state) {
        Updater.State.Idle -> "Nach Updates suchen" to "Version ${Updater.currentVersion}"
        Updater.State.Checking -> "Suche …" to "Verbinde mit GitHub"
        Updater.State.UpToDate -> "Nach Updates suchen" to "Du hast die neueste Version (${Updater.currentVersion})."
        is Updater.State.Downloading -> "Wird geladen … ${state.percent} %" to "Gleich geht's los"
        Updater.State.Installing -> "Wird installiert …" to "Carbon startet danach neu."
        Updater.State.NeedsPermission -> "Erlauben" to "Einmalig erlauben, dass Carbon Updates installieren darf."
        is Updater.State.Failed -> "Erneut versuchen" to state.message
    }
    val busy = state is Updater.State.Checking || state is Updater.State.Downloading || state is Updater.State.Installing
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(c.surf)
            .border(1.dp, c.stroke, RoundedCornerShape(22.dp))
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(hint, style = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, color = c.sec), modifier = Modifier.weight(1f).padding(end = 10.dp))
        Box(
            modifier = Modifier
                .height(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(if (busy) c.thick else c.accent)
                .clickable(enabled = !busy, role = Role.Button) {
                    if (state is Updater.State.NeedsPermission) Updater.openInstallPermission(context)
                    else Updater.start(context)
                }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (busy) c.ink else c.onAccent))
        }
    }
}
