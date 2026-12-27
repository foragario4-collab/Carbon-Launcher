package at.carbonos.telefon

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Update auf Knopfdruck: neueste Version aus den GitHub-Releases laden und über Android installieren.
 * Nur hier geht die App ins Internet, und nur wenn man den Knopf antippt.
 */
object Updater {
    private var busy = false
    private var show: (String) -> Unit = {}

    private class Stop(val text: String) : Exception()

    fun say(s: String) = Hub.main.post { show(s) }

    fun done(s: String) { busy = false; say(s) }

    fun start(ctx: Context, status: (String) -> Unit) {
        show = status
        if (busy) return
        if (Hub.calls.isNotEmpty()) { Dial.toast(ctx, "Bitte zuerst das Gespräch beenden"); return }
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            Dial.toast(ctx, "Bitte einmal erlauben, dann noch einmal tippen")
            Dial.open(ctx, Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.fromParts("package", ctx.packageName, null)))
            return
        }
        busy = true
        say("Suche …")
        val app = ctx.applicationContext
        Thread {
            try { run(app) }
            catch (e: Stop) { done(e.text) }
            catch (e: IOException) { done("Kein Internet") }
            catch (e: SecurityException) { done("Kein Internet") }
            catch (e: Exception) { android.util.Log.w("Telefon", "Update", e); done("Fehlgeschlagen") }
        }.start()
    }

    private fun open(u: String): HttpURLConnection {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "Carbon-Telefon")
        if (c.responseCode != 200) { val r = c.responseCode; c.disconnect(); throw Stop(if (r == 403 || r == 429) "Später versuchen" else "Nicht gefunden") }
        return c
    }

    private fun run(ctx: Context) {
        val c = open("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
        val j = JSONObject(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
        val code = j.getString("tag_name").filter { it.isDigit() }.toIntOrNull() ?: throw Stop("Nicht gefunden")
        if (code <= BuildConfig.VERSION_CODE) throw Stop("Aktuell")
        val list = j.getJSONArray("assets")
        val url = (0 until list.length()).map { list.getJSONObject(it) }
            .firstOrNull { it.getString("name") == "Carbon-Telefon.apk" }?.getString("browser_download_url") ?: throw Stop("Nicht gefunden")

        val file = File(ctx.cacheDir, "update.apk")
        val d = open(url)
        val size = d.contentLength.toLong()
        d.inputStream.use { i ->
            file.outputStream().use { o ->
                val b = ByteArray(64 * 1024)
                var all = 0L
                var last = -1
                while (true) {
                    val n = i.read(b)
                    if (n < 0) break
                    o.write(b, 0, n)
                    all += n
                    val p = if (size > 0) (all * 100 / size).toInt() else 0
                    if (p != last) { last = p; say("Lädt $p %") }
                }
                if (size > 0 && all != size) throw IOException("unvollständig")
            }
        }
        // Nur diese App annehmen. Den Signierschlüssel vergleicht Android selbst beim Installieren.
        if (ctx.packageManager.getPackageArchiveInfo(file.path, 0)?.packageName != ctx.packageName) throw Stop("Falsche Datei")
        if (Hub.calls.isNotEmpty()) throw Stop("Nach dem Anruf")
        say("Installiert …")
        install(ctx, file)
    }

    private fun install(ctx: Context, f: File) {
        val pi = ctx.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        p.setAppPackageName(ctx.packageName)
        p.setSize(f.length())
        p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(p)
        pi.openSession(id).use { s ->
            s.openWrite("base.apk", 0, f.length()).use { o ->
                f.inputStream().use { it.copyTo(o) }
                s.fsync(o)
            }
            val back = PendingIntent.getBroadcast(ctx, id, Intent(ctx, UpdateReceiver::class.java).setAction("status"), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            s.commit(back.intentSender)
        }
        f.delete()
    }
}

class UpdateReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_MY_PACKAGE_REPLACED) return updated(c)
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                Updater.done("Bitte bestätigen")
                i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let { Dial.open(c, it) }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.done("Aktuell")
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.done("Abgebrochen")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Updater.done("Anderer Schlüssel")
            PackageInstaller.STATUS_FAILURE_STORAGE -> Updater.done("Kein Speicherplatz")
            else -> Updater.done("Fehlgeschlagen")
        }
    }

    /** Android schließt die App beim Aktualisieren. Diese Mitteilung sagt Bescheid und öffnet sie wieder. */
    private fun updated(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("update", "Updates", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(c, 0, MainActivity.tab(c, 0), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(4, Notification.Builder(c, "update").setSmallIcon(R.drawable.ic_stat).setContentTitle("Telefon ist aktualisiert")
            .setContentText("Version ${BuildConfig.VERSION_NAME}").setAutoCancel(true).setContentIntent(open).build())
    }
}
