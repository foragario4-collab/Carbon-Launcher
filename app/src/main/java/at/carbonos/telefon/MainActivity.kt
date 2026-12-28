package at.carbonos.telefon

import android.Manifest
import android.app.Activity
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity(), Host {
    private lateinit var view: AppView
    private val io = Executors.newSingleThreadExecutor()
    override var contacts: List<Contact> = emptyList()
    override var logs: List<LogItem> = emptyList()
    private var photoDone: ((Bitmap) -> Unit)? = null
    private var ringFor: Contact? = null
    private var pending: Intent? = null
    private var watching = false
    @Volatile private var front = false
    private val load = Runnable { reload() }
    private val watch = object : ContentObserver(Hub.main) {
        override fun onChange(self: Boolean) {
            Hub.main.removeCallbacks(load)
            Hub.main.postDelayed(load, 300)
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this)
        Ui.setup(this)
        edgeToEdge()
        view = AppView(this, this)
        view.setOnApplyWindowInsetsListener { _, i ->
            view.insets(i.systemWindowInsetTop, i.systemWindowInsetBottom)
            i
        }
        setContentView(view)
        if (b == null) {
            pending = intent
            if (!isDialer()) view.openSetup()
        }
        reload()
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        pending = i
        handle()
    }

    override fun onResume() {
        super.onResume()
        front = true
        observe()
        Hub.main.removeCallbacks(load)
        Hub.main.post(load)
    }

    override fun onPause() {
        front = false
        super.onPause()
    }

    override fun onDestroy() {
        if (watching) contentResolver.unregisterContentObserver(watch)
        Hub.main.removeCallbacks(load)
        io.shutdown()
        super.onDestroy()
    }

    private fun observe() {
        if (watching || !has(Manifest.permission.READ_CONTACTS) || !has(Manifest.permission.READ_CALL_LOG)) return
        watching = true
        contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, watch)
        contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, watch)
    }

    private fun reload() {
        if (io.isShutdown) return
        io.execute {
            val c = try { Repo.contacts(this) } catch (e: Exception) { emptyList() }
            val l = try { Repo.logs(this, Repo.byNumber(c)) } catch (e: Exception) { emptyList() }
            // Nur wenn man die App wirklich sieht, sonst verschwindet die Meldung über verpasste Anrufe ungelesen.
            if (front && isDialer()) {
                Repo.seen(this)
                try { getSystemService(TelecomManager::class.java).cancelMissedCallsNotification() } catch (e: SecurityException) { }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                contacts = c
                logs = l
                view.refresh()
                val plain = pending?.action.let { it == null || it == Intent.ACTION_MAIN }
                handle()
                if (plain) maybeAskNotch()
            }
        }
    }

    private fun handle() {
        val i = pending ?: return
        pending = null
        val num = i.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart ?: ""
        when (i.action) {
            Intent.ACTION_DIAL, Intent.ACTION_VIEW -> if (num.isNotEmpty()) view.openDial(num) else if (i.type == CallLog.Calls.CONTENT_TYPE) view.openTab(0) else view.openTab(2)
            Intent.ACTION_CALL_BUTTON -> view.openTab(0)
            "tab" -> view.openTab(i.getIntExtra("tab", 0))
            "person" -> i.getStringExtra("number")?.let { n -> view.openPerson(Repo.byNumber(contacts)[numKey(n)] ?: Person(Repo.fmt(n), n, known = false)) }
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() { if (!view.back()) super.onBackPressed() }

    /* ---------- Einrichtung ---------- */

    private fun isDialer() = getSystemService(TelecomManager::class.java).defaultDialerPackage == packageName

    private val base = arrayOf(
        Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG
    )

    private var asked = HashSet<String>()

    private fun ask(vararg p: String) {
        val open = p.filter { !has(it) }
        if (open.isEmpty()) return
        if (open.all { it in asked && !shouldShowRequestPermissionRationale(it) })
            Dial.open(this, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        else {
            asked.addAll(open)
            requestPermissions(open.toTypedArray(), 1)
        }
    }

    @Suppress("DEPRECATION")
    override fun setup(): List<Step> = buildList {
        add(Step("Standard-Telefon-App", "Nur so kann die App Anrufe annehmen, pausieren und verbinden.", isDialer()) {
            startActivityForResult(getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_DIALER), 2)
        })
        add(Step("Telefon, Kontakte, Anrufliste", "Bleibt alles auf dem Handy. Ins Internet geht die App nur, wenn du nach Updates suchst.", base.all { has(it) }) { ask(*base) })
        add(Step("Pop-up über anderen Apps", "Damit der Anruf von oben erscheint, egal was gerade offen ist.", Settings.canDrawOverlays(this@MainActivity)) {
            Dial.open(this@MainActivity, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)))
        })
        if (Build.VERSION.SDK_INT >= 33) add(Step("Mitteilungen", "Für den Sperrbildschirm und Erinnerungen.", has("android.permission.POST_NOTIFICATIONS")) { ask("android.permission.POST_NOTIFICATIONS") })
        add(Step("Geräte in der Nähe", "Freiwillig. Zeigt Kopfhörer und Auto beim Umschalten mit Namen.", has("android.permission.BLUETOOTH_CONNECT"), true) { ask("android.permission.BLUETOOTH_CONNECT") })
        add(Step("Ganz oben in der Notch", "Freiwillig. Damit bleiben auch das laufende Gespräch und die Mini-Leiste rund um die Kamera. Das darf nur eine Bedienungshilfe. Sie liest nichts mit.", notchOn(), true) { view.askNotch() })
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        observe()
        reload()
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(code: Int, res: Int, data: Intent?) {
        super.onActivityResult(code, res, data)
        when (code) {
            2 -> {
                reload()
                // Gleich nach dem Festlegen den Rest abfragen, statt jeden Punkt einzeln antippen zu lassen.
                if (isDialer()) ask(*base, *(if (Build.VERSION.SDK_INT >= 33) arrayOf("android.permission.POST_NOTIFICATIONS") else emptyArray()))
            }
            3 -> data?.data?.let { u ->
                val done = photoDone
                io.execute {
                    val b = square(u)
                    runOnUiThread { if (b != null) done?.invoke(b) else Dial.toast(this, "Foto konnte nicht geladen werden") }
                }
            }
            4 -> if (res == RESULT_OK) ringFor?.let {
                val u: Uri? = data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
                Repo.setRingtone(this, it, if (u == Settings.System.DEFAULT_RINGTONE_URI) null else u ?: Uri.EMPTY)
                reload()
            }
        }
    }

    private fun square(u: Uri): Bitmap? = try {
        val full = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, u)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val m = minOf(info.size.width, info.size.height)
            if (m > 720) d.setTargetSize(info.size.width * 720 / m, info.size.height * 720 / m)
        }
        val s = minOf(full.width, full.height)
        Bitmap.createBitmap(full, (full.width - s) / 2, (full.height - s) / 2, s, s)
    } catch (e: Exception) { null }

    /* ---------- Host ---------- */

    override fun call(number: String) { Dial.call(this, number) }
    override fun sms(number: String) { Dial.sms(this, number) }
    override fun mail(to: String) { Dial.mail(this, to) }
    override fun copy(number: String) = Dial.copy(this, number)
    override fun block(number: String, on: Boolean) { if (!Repo.block(this, number, on)) Dial.toast(this, "Geht nur als Standard-Telefon-App") }
    override fun isBlocked(number: String) = Repo.blocked(this).any { numKey(it) == numKey(number) }
    override fun blocked() = Repo.blocked(this)
    override fun deleteLogs(ids: List<Long>) { Repo.deleteLogs(this, ids); reload() }
    override fun extra(c: Contact) = Repo.extra(this, c)
    override fun save(d: Draft) {
        io.execute {
            val ok = Repo.save(this, d)
            runOnUiThread { if (!ok) Dial.toast(this, "Kontakt konnte nicht gesichert werden"); reload() }
        }
    }
    override fun delete(c: Contact) { Repo.delete(this, c); reload() }

    @Suppress("DEPRECATION")
    override fun pickPhoto(done: (Bitmap) -> Unit) {
        photoDone = done
        try { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 3) }
        catch (e: Exception) { Dial.toast(this, "Keine Foto-App gefunden") }
    }

    @Suppress("DEPRECATION")
    override fun pickRingtone(c: Contact) {
        ringFor = c
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_RINGTONE)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Klingelton für ${c.person.name}")
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Repo.ringtone(this, c) ?: Settings.System.DEFAULT_RINGTONE_URI)
        try { startActivityForResult(i, 4) } catch (e: Exception) { Dial.toast(this, "Kein Klingelton-Wähler gefunden") }
    }

    override fun note(number: String) = Prefs.note(number)
    override fun setNote(number: String, s: String) = Prefs.setNote(number, s)
    override fun flag(k: String, def: Boolean) = Prefs.flag(k, def)
    override fun setFlag(k: String, v: Boolean) = Prefs.setFlag(k, v)
    override fun remindMinutes() = Prefs.remind
    override fun setRemindMinutes(m: Int) { Prefs.remind = m }
    override fun quick() = Prefs.quick
    override fun setQuick(l: List<String>) { Prefs.quick = l }
    override fun testSecs() = Prefs.testSecs
    override fun test(kind: Int, secs: Int) { Prefs.testSecs = secs; TestCall.plan(this, kind, secs) }
    private var notchAsked = false

    /** Aus den Einstellungen lesen: der Dienst selbst startet erst kurz nach der App. */
    override fun notchOn(): Boolean {
        val me = ComponentName(this, NotchService::class.java)
        val l = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return l.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    override fun notchOpen() {
        // Springt in der Liste gleich zum richtigen Eintrag und hebt ihn hervor.
        val key = ComponentName(this, NotchService::class.java).flattenToString()
        val b = Bundle()
        b.putString(":settings:fragment_args_key", key)
        Dial.open(this, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(":settings:fragment_args_key", key).putExtra(":settings:show_fragment_args", b))
    }

    override fun notchHelp() {
        Toast.makeText(this, "Oben rechts auf die drei Punkte, dann „Eingeschränkte Einstellungen zulassen“", Toast.LENGTH_LONG).show()
        Dial.open(this, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    override fun notchNever() = Prefs.setFlag("notchNo", true)

    /** Einmal pro Start fragen, erst wenn das Nötigste eingerichtet ist und kein Anruf läuft. */
    private fun maybeAskNotch() {
        if (notchOn()) { view.notchDone(); return }
        if (notchAsked || Prefs.flag("notchNo", false) || !Prefs.flag("notch", true) || !Prefs.flag("popup", true)) return
        if (!isDialer() || !Settings.canDrawOverlays(this) || Hub.calls.isNotEmpty()) return
        notchAsked = true
        view.askNotch()
    }

    override val iconNames get() = AppIcon.names
    override fun iconPicture(i: Int) = AppIcon.picture(this, i)
    override fun icon() = AppIcon.current(this)
    override fun setIcon(i: Int) = AppIcon.set(this, i)
    override val version get() = BuildConfig.VERSION_NAME
    override fun update(status: (String) -> Unit) = Updater.start(this, status)
    override fun voicemail() { Dial.voicemail(this) }
    override fun hideKeyboard(v: View) { getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0) }
    override fun showKeyboard(v: View) {
        v.postDelayed({
            v.requestFocus()
            getSystemService(InputMethodManager::class.java).showSoftInput(v, 0)
        }, 80)
    }

    companion object {
        private fun i(c: Context, a: String) = Intent(c, MainActivity::class.java).setAction(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        fun tab(c: Context, t: Int): Intent = i(c, "tab").putExtra("tab", t)
        fun person(c: Context, n: String): Intent = i(c, "person").setData(Uri.fromParts("tel", n, null)).putExtra("number", n)
    }
}
