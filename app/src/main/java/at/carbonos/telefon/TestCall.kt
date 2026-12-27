package at.carbonos.telefon

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.telecom.Call
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

/**
 * Testanruf: läuft durch das echte Telefonsystem von Android, aber nie ins Netz.
 * Niemand wird angerufen, es kostet nichts und steht nicht in der Anrufliste.
 */
object TestCall {
    const val NORMAL = 0

    private fun handle(c: Context) = PhoneAccountHandle(ComponentName(c, TestService::class.java), "test")

    fun isTest(c: Call?) = c?.details?.accountHandle?.componentName?.className == TestService::class.java.name

    /** Anrufe anderer Apps (z. B. Signal) laufen in deren eigener Oberfläche. */
    fun foreign(c: Call) = c.details.hasProperty(Call.Details.PROPERTY_SELF_MANAGED) && !isTest(c)

    fun plan(c: Context, kind: Int, secs: Int) {
        val tm = c.getSystemService(TelecomManager::class.java)
        if (tm.defaultDialerPackage != c.packageName) { Dial.toast(c, "Bitte zuerst als Standard-Telefon-App festlegen"); return }
        if (secs <= 0) { ring(c, kind); return }
        val pi = PendingIntent.getBroadcast(c, 0, Intent(c, TestReceiver::class.java).putExtra("kind", kind), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val at = System.currentTimeMillis() + secs * 1000L
        val am = c.getSystemService(AlarmManager::class.java)
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
        Dial.toast(c, "Testanruf in $secs Sek.")
    }

    fun ring(c: Context, kind: Int) {
        val tm = c.getSystemService(TelecomManager::class.java)
        try {
            val x = Bundle()
            // Ohne diese Angabe zeigt Android den Anruf der Telefon-App nicht.
            x.putBoolean("android.telecom.extra.ADD_SELF_MANAGED_CALLS_TO_INCALLSERVICE", true)
            tm.registerPhoneAccount(PhoneAccount.builder(handle(c), "Testanruf")
                .setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
                .addSupportedUriScheme("test")
                .setExtras(x).build())
            val b = Bundle()
            b.putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri.fromParts("test", "anruf$kind", null))
            tm.addNewIncomingCall(handle(c), b)
        } catch (e: Exception) {
            android.util.Log.w("Telefon", "Testanruf", e)
            Dial.toast(c, "Testanruf nicht möglich")
        }
    }

    /** Auswahl im Testanruf: Titel und wer anruft. */
    val kinds = listOf(
        "Normaler Name" to Person("Max Mustermann", "", "Testanruf"),
        "Kurzer Name" to Person("Mama", "", "Testanruf"),
        "Langer Name" to Person("Alexandra Hohensteiner", "", "Testanruf"),
        "Sehr langer Name" to Person("Dr. Eva-Maria Schönberger-Huber", "", "Testanruf"),
        "Firma" to Person("Installateur Berger GmbH", "", "Testanruf"),
        "Nummer" to Person("+43 660 5550142", "", known = false),
        "Ohne Nummer" to Person("Unterdrückte Nummer", "", known = false),
        "Zweiter Anruf" to Person("Erika Musterfrau", "", "Testanruf")
    )

    fun person(c: Call): Person = kinds.getOrElse(Hub.numberOf(c).removePrefix("anruf").toIntOrNull() ?: 0) { kinds[0] }.second

    /* Android klingelt bei Testanrufen nicht selbst. */
    private var tone: Ringtone? = null

    fun loud(c: Context) {
        quiet()
        tone = RingtoneManager.getRingtone(c, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
            audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
            isLooping = true
            play()
        }
    }

    fun quiet() { tone?.stop(); tone = null }
}

class TestReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Prefs.init(c)
        TestCall.ring(c, i.getIntExtra("kind", TestCall.NORMAL))
    }
}

class TestService : ConnectionService() {
    override fun onCreateIncomingConnection(h: PhoneAccountHandle?, r: ConnectionRequest?): Connection {
        val x = TestConnection(this)
        x.setAddress(r?.address, TelecomManager.PRESENTATION_ALLOWED)
        x.setRinging()
        if (Hub.current == null) TestCall.loud(this)
        return x
    }

    override fun onCreateIncomingConnectionFailed(h: PhoneAccountHandle?, r: ConnectionRequest?) {
        Prefs.init(this)
        Dial.toast(this, "Android hat den Testanruf abgelehnt")
    }
}

class TestConnection(private val ctx: Context) : Connection() {
    private val timeout = Runnable { end(DisconnectCause.MISSED) }
    private val seen = Runnable {
        if (Hub.calls.none { TestCall.isTest(it) }) { Dial.toast(ctx, "Android hat den Testanruf nicht gezeigt"); end(DisconnectCause.ERROR) }
    }

    init {
        connectionProperties = PROPERTY_SELF_MANAGED
        connectionCapabilities = CAPABILITY_HOLD or CAPABILITY_SUPPORT_HOLD or CAPABILITY_MUTE
        audioModeIsVoip = true
        Hub.main.postDelayed(timeout, 60_000)
        Hub.main.postDelayed(seen, 5_000)
    }

    private fun end(why: Int) {
        if (state == STATE_DISCONNECTED) return
        TestCall.quiet()
        Hub.main.removeCallbacks(timeout)
        Hub.main.removeCallbacks(seen)
        setDisconnected(DisconnectCause(why))
        destroy()
    }

    override fun onAnswer(video: Int) = onAnswer()
    override fun onAnswer() {
        TestCall.quiet()
        Hub.main.removeCallbacks(timeout)
        setActive()
    }
    override fun onReject() = end(DisconnectCause.REJECTED)
    override fun onReject(msg: String?) = end(DisconnectCause.REJECTED)
    override fun onDisconnect() = end(DisconnectCause.LOCAL)
    override fun onAbort() = end(DisconnectCause.CANCELED)
    override fun onHold() = setOnHold()
    override fun onUnhold() = setActive()
    override fun onSilence() = TestCall.quiet()
}
