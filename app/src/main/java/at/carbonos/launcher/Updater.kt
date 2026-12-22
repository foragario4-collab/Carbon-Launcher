package at.carbonos.launcher

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Update direkt aus der App: holt die neueste Version von GitHub (Releases)
 * und installiert sie über den Android-PackageInstaller.
 * Ab Android 12 läuft das Update der eigenen App ohne Bestätigungs-Dialog,
 * sobald "Unbekannte Apps installieren" für Carbon einmal erlaubt wurde.
 */
object Updater {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Downloading(val percent: Int) : State
        data object Installing : State
        data object NeedsPermission : State
        data class Failed(val message: String) : State
    }

    var state: State by mutableStateOf(State.Idle)

    val currentVersion: String get() = BuildConfig.VERSION_NAME

    private class Release(val versionCode: Int, val apkUrl: String)

    // Eigener Bereich, damit das Update weiterläuft, auch wenn die Einstellungen geschlossen werden.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun start(context: Context) {
        scope.launch { checkAndInstall(context.applicationContext) }
    }

    /** Prüfen, laden und installieren in einem Schritt. */
    suspend fun checkAndInstall(context: Context) {
        if (state is State.Checking || state is State.Downloading || state is State.Installing) return
        if (!context.packageManager.canRequestPackageInstalls()) {
            state = State.NeedsPermission
            return
        }
        state = State.Checking
        try {
            val release = withContext(Dispatchers.IO) { latestRelease() }
            if (release == null || release.versionCode <= BuildConfig.VERSION_CODE) {
                state = State.UpToDate
                return
            }
            val file = File(context.cacheDir, "carbon-update.apk")
            withContext(Dispatchers.IO) { download(release.apkUrl, file) }
            state = State.Installing
            withContext(Dispatchers.IO) { install(context, file) }
        } catch (t: Throwable) {
            state = State.Failed("Update fehlgeschlagen – bitte Internet prüfen.")
        }
    }

    /** Öffnet die Android-Einstellung, in der Carbon Apps installieren darf. */
    fun openInstallPermission(context: Context) {
        try {
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
        } catch (_: Throwable) {
        }
        state = State.Idle
    }

    private fun latestRelease(): Release? {
        val url = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "CarbonLauncher")
        }
        try {
            if (conn.responseCode != 200) return null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name").trimStart('v', 'V')
            val code = tag.toIntOrNull() ?: return null
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) {
                    return Release(code, a.getString("browser_download_url"))
                }
            }
            return null
        } finally {
            conn.disconnect()
        }
    }

    private fun download(link: String, target: File) {
        fun open(u: URL) = (u.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "CarbonLauncher")
        }
        var url = URL(link)
        var conn = open(url)
        var redirects = 0
        // GitHub leitet Downloads weiter; Weiterleitungen sicherheitshalber selbst folgen.
        while (conn.responseCode in 300..399 && redirects < 5) {
            val next = conn.getHeaderField("Location") ?: break
            conn.disconnect()
            url = URL(url, next)
            conn = open(url)
            redirects++
        }
        try {
            if (conn.responseCode != 200) throw IllegalStateException("HTTP ${conn.responseCode}")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPercent = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        val percent = if (total > 0) ((done * 100) / total).toInt() else 0
                        if (percent != lastPercent) {
                            lastPercent = percent
                            state = State.Downloading(percent)
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("carbon.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val flags = if (Build.VERSION.SDK_INT >= 31) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val callback = PendingIntent.getBroadcast(
                context, sessionId, Intent(context, UpdateReceiver::class.java), flags,
            )
            session.commit(callback.intentSender)
        }
    }
}

/** Antwort des Installers. Muss Android doch nachfragen (z. B. Android 10/11), wird der Dialog gezeigt. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try { context.startActivity(confirm) } catch (_: Throwable) { }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.state = Updater.State.Idle
            else -> Updater.state = Updater.State.Failed("Installation abgebrochen.")
        }
    }
}
