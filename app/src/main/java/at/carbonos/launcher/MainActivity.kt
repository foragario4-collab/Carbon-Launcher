package at.carbonos.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import at.carbonos.launcher.ui.AppDrawer
import at.carbonos.launcher.ui.AppMenu
import at.carbonos.launcher.ui.Dock
import at.carbonos.launcher.ui.HomePager
import at.carbonos.launcher.ui.LocalCarbon
import at.carbonos.launcher.ui.PageDots
import at.carbonos.launcher.ui.SettingsSheet
import at.carbonos.launcher.ui.carbonColors
import at.carbonos.launcher.ui.homePages
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var prefs: Prefs
    private lateinit var repo: AppRepository
    private val homePressed = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        repo = AppRepository(applicationContext, lifecycleScope)
        repo.start()
        setContent { CarbonApp(this, prefs, repo, homePressed) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homePressed.tryEmit(Unit)
    }

    override fun onDestroy() {
        repo.stop()
        super.onDestroy()
    }
}

/** Öffnet die Benachrichtigungen (Wischen nach unten). */
@SuppressLint("WrongConstant")
private fun expandNotifications(context: Context) {
    try {
        val service = context.getSystemService("statusbar")
        val cls = Class.forName("android.app.StatusBarManager")
        cls.getMethod("expandNotificationsPanel").invoke(service)
    } catch (_: Throwable) {
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CarbonApp(activity: ComponentActivity, prefs: Prefs, repo: AppRepository, homePressed: MutableSharedFlow<Unit>) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (prefs.themeMode) { 1 -> false; 2 -> true; else -> systemDark }
    val colors = carbonColors(dark, if (dark) prefs.accentDark else prefs.accentLight)
    val carbon = prefs.iconStyle == 0

    SideEffect {
        val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    // Erste Belegung von Startbildschirm und Dock.
    LaunchedEffect(repo.loaded) {
        if (repo.loaded && !prefs.initialized && repo.apps.isNotEmpty()) {
            val (home, dock) = repo.defaultLayout()
            prefs.setLayout(home, dock)
        }
    }

    // Carbon-Wellen als echtes Android-Hintergrundbild setzen (wechselt mit Hell/Dunkel).
    LaunchedEffect(dark, prefs.wallpaper) {
        val key = if (dark) "dunkel" else "hell"
        if (prefs.wallpaper == 0 && prefs.appliedWallpaper != key) {
            val ok = withContext(Dispatchers.Default) { runCatching { CarbonWallpaper.apply(activity, dark) }.isSuccess }
            if (ok) prefs.markWallpaperApplied(key)
        }
    }

    var drawerOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<AppEntry?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val apps = repo.apps
    val homeItems = prefs.home.mapNotNull { k -> apps.firstOrNull { it.key == k } }
    val dockItems = prefs.dock.mapNotNull { k -> apps.firstOrNull { it.key == k } }
    val pages = homePages(homeItems, prefs.columns)
    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val context = activity

    LaunchedEffect(Unit) {
        homePressed.collect {
            menuFor = null
            settingsOpen = false
            if (drawerOpen) drawerOpen = false else pagerState.animateScrollToPage(0)
        }
    }
    LaunchedEffect(message) {
        if (message != null) { delay(2600); message = null }
    }

    BackHandler(enabled = drawerOpen || settingsOpen || menuFor != null) {
        when {
            menuFor != null -> menuFor = null
            settingsOpen -> settingsOpen = false
            else -> drawerOpen = false
        }
    }

    CompositionLocalProvider(LocalCarbon provides colors) {
        Box(Modifier.fillMaxSize()) {
            // Startbildschirm
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .pointerInput(Unit) {
                        var total = 0f
                        detectVerticalDragGestures(
                            onDragStart = { total = 0f },
                            onDragEnd = {
                                if (total < -120f) drawerOpen = true
                                else if (total > 120f) expandNotifications(context)
                            },
                            onVerticalDrag = { change, amount ->
                                total += amount
                                change.consume()
                            },
                        )
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(onLongPress = { settingsOpen = true })
                    },
            ) {
                HomePager(
                    pages = pages,
                    pagerState = pagerState,
                    repo = repo,
                    carbon = carbon,
                    columns = prefs.columns,
                    onLongPress = { menuFor = it },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                    PageDots(pages.size, pagerState.currentPage)
                }
                Dock(dockItems, repo, carbon, prefs.dockLabels) { menuFor = it }
                Spacer(Modifier.height(16.dp))
            }

            AnimatedVisibility(
                visible = drawerOpen,
                enter = slideInVertically(spring(dampingRatio = 0.86f, stiffness = 420f)) { it / 3 } + fadeIn(),
                exit = slideOutVertically(spring(dampingRatio = 1f, stiffness = 500f)) { it / 3 } + fadeOut(),
            ) {
                val focus = LocalFocusManager.current
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        var total = 0f
                        detectVerticalDragGestures(
                            onDragStart = { total = 0f },
                            onDragEnd = { if (total > 160f) { focus.clearFocus(); drawerOpen = false } },
                            onVerticalDrag = { _, amount -> total += amount },
                        )
                    },
                ) {
                    AppDrawer(
                        apps = apps,
                        repo = repo,
                        carbon = carbon,
                        columns = prefs.columns,
                        onLongPress = { menuFor = it },
                        onOpenSettings = { settingsOpen = true },
                        onClose = {
                            scope.launch { delay(300); drawerOpen = false }
                        },
                    )
                }
            }

            AnimatedVisibility(visible = settingsOpen, enter = fadeIn(), exit = fadeOut()) {
                SettingsSheet(prefs) { settingsOpen = false }
            }

            menuFor?.let { entry ->
                AppMenu(entry, repo, prefs, carbon, onShowMessage = { message = it }) { menuFor = null }
            }

            message?.let { text ->
                Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 120.dp), contentAlignment = Alignment.BottomCenter) {
                    Text(
                        text,
                        style = TextStyle(fontSize = 14.sp, color = colors.onAccent),
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(colors.accent)
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}
