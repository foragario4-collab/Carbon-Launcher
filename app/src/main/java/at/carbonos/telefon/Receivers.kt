package at.carbonos.telefon

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.Call
import android.telecom.CallScreeningService

/** Knöpfe in der Mitteilung. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Prefs.init(c)
        if (i.action == "callback") {
            val n = i.getStringExtra("number") ?: return
            c.getSystemService(NotificationManager::class.java).cancel(numKey(n), 3)
            Dial.call(c, n)
            return
        }
        val a = A.values().firstOrNull { it.name == i.action } ?: return
        Hub.act(c, a)
        if (a == A.ACCEPT && Hub.form == Form.FULL) Hub.svc?.full()
    }
}

/** „Erinnern“: meldet sich nach der eingestellten Zeit. */
object Remind {
    fun span(): String { val m = Prefs.remind; return if (m % 60 == 0) "${m / 60} Std." else if (m > 60) "${m / 60} Std. ${m % 60} Min." else "$m Min." }

    fun set(ctx: Context, p: Person) {
        if (p.number.isEmpty()) return
        val i = Intent(ctx, RemindReceiver::class.java).setAction("remind:" + p.number).putExtra("name", p.name).putExtra("number", p.number)
        val pi = PendingIntent.getBroadcast(ctx, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val at = System.currentTimeMillis() + Prefs.remind * 60_000L
        val am = ctx.getSystemService(AlarmManager::class.java)
        try { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
    }
}

class RemindReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val name = i.getStringExtra("name") ?: return
        val number = i.getStringExtra("number") ?: return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("remind", "Erinnerungen", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(c, 0, MainActivity.person(c, number), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val call = PendingIntent.getBroadcast(c, numKey(number).hashCode(), Intent(c, ActionReceiver::class.java).setAction("callback").putExtra("number", number), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(c, "remind")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("$name zurückrufen")
            .setContentText("Du wolltest daran erinnert werden.")
            .setCategory(Notification.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Anrufen", call).build())
            .build()
        nm.notify(numKey(number), 3, n)
    }
}

/** „Unbekannte lautlos“: Anrufe ohne Kontakt klingeln nicht, erscheinen aber. */
class ScreenService : CallScreeningService() {
    override fun onScreenCall(d: Call.Details) {
        Prefs.init(this)
        val n = d.handle?.schemeSpecificPart ?: ""
        val quiet = Prefs.flag("unknown", false) && Repo.lookup(this, n) == null
        respondToCall(d, CallResponse.Builder().setSilenceCall(quiet).build())
    }
}
