package at.carbonos.telefon

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.widget.Toast

/** Anrufen, SMS, Kopieren – von überall in der App nutzbar. */
object Dial {
    fun toast(ctx: Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

    fun call(ctx: Context, number: String): Boolean {
        val n = dialable(number).ifEmpty { number }
        if (n.isEmpty()) { toast(ctx, "Keine Nummer vorhanden"); return false }
        val tm = ctx.getSystemService(TelecomManager::class.java)
        try {
            if (n.startsWith("*#*#") && n.endsWith("#*#*") && n.length > 8) {
                ctx.getSystemService(TelephonyManager::class.java).sendDialerSpecialCode(n.substring(4, n.length - 4))
                return true
            }
            if (n.endsWith("#") && tm.handleMmi(n)) return true
        } catch (e: Exception) { }
        return place(ctx, Uri.fromParts("tel", n, null))
    }

    fun voicemail(ctx: Context) = place(ctx, Uri.fromParts("voicemail", "", null))

    private fun place(ctx: Context, u: Uri): Boolean {
        if (!ctx.has(Manifest.permission.CALL_PHONE)) {
            toast(ctx, "Bitte zuerst „Telefon“ erlauben")
            return false
        }
        return try {
            ctx.getSystemService(TelecomManager::class.java).placeCall(u, Bundle())
            true
        } catch (e: Exception) {
            toast(ctx, "Anruf nicht möglich")
            false
        }
    }

    fun open(ctx: Context, i: Intent) = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        toast(ctx, "Keine passende App gefunden")
    }

    fun sms(ctx: Context, n: String) = open(ctx, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", n, null)))
    fun mail(ctx: Context, a: String) = open(ctx, Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", a, null)))

    fun copy(ctx: Context, n: String) {
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Nummer", n))
    }
}
