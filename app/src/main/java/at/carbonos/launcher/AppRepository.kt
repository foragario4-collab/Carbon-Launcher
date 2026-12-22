package at.carbonos.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

class AppEntry(
    val key: String,
    val label: String,
    val packageName: String,
    val component: ComponentName,
    val user: UserHandle,
    val info: LauncherActivityInfo,
)

/** Liest alle startbaren Apps (auch Arbeitsprofil) und hält ihre aufbereiteten Icons. */
class AppRepository(private val context: Context, private val scope: CoroutineScope) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val collator: Collator = Collator.getInstance(Locale.GERMAN).apply { strength = Collator.PRIMARY }

    var apps: List<AppEntry> by mutableStateOf(emptyList())
        private set
    var loaded: Boolean by mutableStateOf(false)
        private set

    private val icons = mutableStateMapOf<String, StyledIcon>()
    private val pending = HashSet<String>()

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    fun start() {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        reload()
    }

    fun stop() {
        launcherApps.unregisterCallback(callback)
    }

    fun reload() {
        scope.launch {
            val list = withContext(Dispatchers.IO) { queryApps() }
            apps = list
            icons.clear()
            pending.clear()
            loaded = true
        }
    }

    private fun queryApps(): List<AppEntry> {
        val result = ArrayList<AppEntry>()
        for (user in launcherApps.profiles) {
            val serial = userManager.getSerialNumberForUser(user)
            for (info in launcherApps.getActivityList(null, user)) {
                val cn = info.componentName
                if (cn.packageName == context.packageName) continue
                result += AppEntry(
                    key = "${cn.flattenToString()}|$serial",
                    label = info.label?.toString()?.trim().orEmpty().ifEmpty { cn.packageName },
                    packageName = cn.packageName,
                    component = cn,
                    user = user,
                    info = info,
                )
            }
        }
        return result.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    fun byKey(key: String): AppEntry? = apps.firstOrNull { it.key == key }

    private fun iconKey(e: AppEntry, carbon: Boolean, dark: Boolean) = "${e.key}|$carbon|$dark"

    /** Liefert das Icon, falls schon fertig; sonst wird es im Hintergrund erzeugt. */
    fun icon(e: AppEntry, carbon: Boolean, dark: Boolean, sizePx: Int): StyledIcon? {
        val k = iconKey(e, carbon, dark)
        icons[k]?.let { return it }
        if (pending.add(k)) {
            scope.launch {
                val styled = withContext(Dispatchers.Default) {
                    runCatching {
                        val d = e.info.getIcon(context.resources.displayMetrics.densityDpi)
                        IconStyler.style(d, carbon, dark, sizePx)
                    }.getOrNull()
                }
                if (styled != null) icons[k] = styled
            }
        }
        return null
    }

    fun launch(e: AppEntry) {
        try {
            launcherApps.startMainActivity(e.component, e.user, null, null)
        } catch (t: Throwable) {
            Toast.makeText(context, "App lässt sich nicht öffnen", Toast.LENGTH_SHORT).show()
        }
    }

    fun openAppInfo(e: AppEntry) {
        try {
            launcherApps.startAppDetailsActivity(e.component, e.user, null, null)
        } catch (_: Throwable) {
        }
    }

    fun uninstall(e: AppEntry) {
        try {
            val i = Intent(Intent.ACTION_DELETE, Uri.parse("package:${e.packageName}"))
                .putExtra(Intent.EXTRA_USER, e.user)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
        } catch (_: Throwable) {
            Toast.makeText(context, "Deinstallieren nicht möglich", Toast.LENGTH_SHORT).show()
        }
    }

    /** Erste Belegung: Telefon, Nachrichten, Browser, Kamera ins Dock, der Rest auf den Startbildschirm. */
    fun defaultLayout(): Pair<List<String>, List<String>> {
        val wanted = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE),
        )
        val dock = ArrayList<String>()
        for (intent in wanted) {
            val pkg = defaultPackage(intent) ?: continue
            val entry = apps.firstOrNull { it.packageName == pkg && it.key !in dock } ?: continue
            dock += entry.key
        }
        for (k in apps.map { it.key }) {
            if (dock.size >= Prefs.DOCK_SIZE) break
            if (k !in dock) dock += k
        }
        val home = apps.map { it.key }.filter { it !in dock }.take(24)
        return home to dock
    }

    private fun defaultPackage(intent: Intent): String? = try {
        context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName
            ?.takeIf { it != "android" }
    } catch (_: Throwable) {
        null
    }
}
