package at.carbonos.telefon

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.RingtoneManager
import android.net.Uri
import android.provider.BlockedNumberContract.BlockedNumbers
import android.provider.CallLog.Calls
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun Context.has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

/** Lesen und Schreiben von Kontakten, Anrufliste und gesperrten Nummern. */
object Repo {
    private val de = Locale.GERMANY

    /* Kontaktfotos merken, sonst lädt jede Rückkehr in die App alle neu. Neues Foto = neue Adresse. */
    private val photos = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()

    fun photo(ctx: Context, uri: String?): Bitmap? = if (uri.isNullOrEmpty()) null else photos[uri] ?: try {
        ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) }?.also { photos[uri] = it }
    } catch (e: Exception) { null }

    /** Nummer lesbar schreiben: +43 660 5550142 */
    fun fmt(n: String): String = android.telephony.PhoneNumberUtils.formatNumber(n, Locale.getDefault().country.ifEmpty { "AT" }) ?: n

    private fun label(ctx: Context, type: Int, own: String?): String = when (type) {
        Phone.TYPE_MOBILE -> "Mobil"
        Phone.TYPE_HOME -> "Privat"
        Phone.TYPE_WORK -> "Arbeit"
        Phone.TYPE_WORK_MOBILE -> "Arbeit mobil"
        Phone.TYPE_MAIN -> "Hauptnummer"
        else -> Phone.getTypeLabel(ctx.resources, type, own ?: "Nummer").toString()
    }

    fun contacts(ctx: Context): List<Contact> {
        if (!ctx.has(Manifest.permission.READ_CONTACTS)) return emptyList()
        class B(val lookup: String, val name: String, val photo: String?, val sort: String, val nums: ArrayList<Num> = ArrayList())
        val m = LinkedHashMap<Long, B>()
        ctx.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf("_id", "lookup", "display_name", "photo_thumb_uri", "display_name_alt"), "in_visible_group=1 OR has_phone_number=1", null, null
        )?.use { q ->
            while (q.moveToNext()) {
                val n = q.getString(2)?.trim()?.ifEmpty { null } ?: continue
                m[q.getLong(0)] = B(q.getString(1) ?: "", n, q.getString(3), q.getString(4) ?: n)
            }
        }
        ctx.contentResolver.query(Phone.CONTENT_URI, arrayOf("contact_id", "data1", "data2", "data3", "_id"), null, null, "is_super_primary DESC, is_primary DESC, _id")?.use { q ->
            while (q.moveToNext()) {
                val b = m[q.getLong(0)] ?: continue
                val n = q.getString(1) ?: continue
                if (b.nums.none { numKey(it.number) == numKey(n) }) b.nums.add(Num(n, label(ctx, q.getInt(2), q.getString(3)), q.getInt(2), q.getLong(4)))
            }
        }
        return m.map { (id, b) ->
            val n = b.nums.firstOrNull()
            Contact(id, b.lookup, Person(b.name, n?.number ?: "", n?.label ?: "", photo(ctx, b.photo), true, id), b.nums, b.sort)
        }
    }

    fun byNumber(l: List<Contact>): Map<String, Person> {
        val m = HashMap<String, Person>()
        for (c in l) for (n in c.numbers) m.putIfAbsent(numKey(n.number), c.person.copy(number = n.number, label = n.label))
        return m
    }

    /** Einzelner schneller Nachschlag für eingehende Anrufe. */
    fun lookup(ctx: Context, number: String): Person? {
        if (number.isEmpty() || !ctx.has(Manifest.permission.READ_CONTACTS)) return null
        return try { byPhone(ctx, number) } catch (e: Exception) { null } ?: try { similar(ctx, number) } catch (e: Exception) { null }
    }

    /** Ist die Nummer ein Kontakt? null = lässt sich gerade nicht sagen (keine Erlaubnis oder Fehler). */
    fun known(ctx: Context, number: String): Boolean? {
        if (!ctx.has(Manifest.permission.READ_CONTACTS)) return null
        if (number.isEmpty()) return false
        return try { (byPhone(ctx, number) ?: similar(ctx, number)) != null } catch (e: Exception) { null }
    }

    private fun byPhone(ctx: Context, number: String): Person? {
        val u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return ctx.contentResolver.query(u, arrayOf("_id", "display_name", "type", "label", "photo_uri"), null, null, null)?.use { q ->
            if (!q.moveToFirst()) null
            else Person(q.getString(1) ?: number, number, label(ctx, q.getInt(2), q.getString(3)), photo(ctx, q.getString(4)), true, q.getLong(0))
        }
    }

    /** Gleiche Nummer, anders gespeichert (0660 … oder +43 660 …): vergleicht wie die Anrufliste die letzten Ziffern. */
    private fun similar(ctx: Context, number: String): Person? {
        val k = numKey(number)
        if (k.length < 7) return null
        return ctx.contentResolver.query(Phone.CONTENT_URI, arrayOf("contact_id", "display_name", "data1", "data2", "data3", "photo_uri"), null, null, null)?.use { q ->
            while (q.moveToNext()) {
                if (numKey(q.getString(2) ?: continue) != k) continue
                return Person(q.getString(1) ?: continue, number, label(ctx, q.getInt(3), q.getString(4)), photo(ctx, q.getString(5)), true, q.getLong(0))
            }
            null
        }
    }

    /** Wie viele Kalendertage ist das her? */
    private fun age(t: Long): Int {
        fun mid(x: Long) = Calendar.getInstance().apply { timeInMillis = x; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        return Math.round((mid(System.currentTimeMillis()) - mid(t)) / 86400000.0).toInt()
    }

    private fun exact(t: Long): String {
        val time = SimpleDateFormat("HH:mm", de).format(Date(t))
        return if (age(t) <= 0) "Heute, $time" else day(t) + ", " + time
    }

    private fun day(t: Long): String {
        val a = Calendar.getInstance()
        val b = Calendar.getInstance().apply { timeInMillis = t }
        val diff = age(t)
        val f = when {
            diff <= 0 -> "HH:mm"
            diff == 1 -> return "Gestern"
            diff < 7 -> if (Ui.w < 390) "EEE" else "EEEE"
            a.get(Calendar.YEAR) == b.get(Calendar.YEAR) -> "d. MMM"
            else -> "dd.MM.yy"
        }
        return SimpleDateFormat(f, de).format(Date(t))
    }

    fun logs(ctx: Context, names: Map<String, Person>): List<LogItem> {
        if (!ctx.has(Manifest.permission.READ_CALL_LOG)) return emptyList()
        class R(val id: Long, val num: String, val kind: Int, val date: Long, val dur: Long, val cached: String?, val loc: String)
        val all = ArrayList<R>()
        ctx.contentResolver.query(Calls.CONTENT_URI, arrayOf("_id", "number", "type", "date", "duration", "name", "geocoded_location"), null, null, "date DESC")?.use { q ->
            while (q.moveToNext() && all.size < 1000) {
                val kind = when (q.getInt(2)) { Calls.OUTGOING_TYPE -> 1; Calls.MISSED_TYPE -> 2; 5, 6 -> 3; else -> 0 }
                all.add(R(q.getLong(0), q.getString(1) ?: "", kind, q.getLong(3), q.getLong(4), q.getString(5), q.getString(6) ?: ""))
            }
        }
        val out = ArrayList<LogItem>()
        var i = 0
        while (i < all.size) {
            val a = all[i]
            var j = i + 1
            while (j < all.size && numKey(all[j].num) == numKey(a.num) && all[j].kind == a.kind && age(all[j].date) == age(a.date)) j++
            val n = j - i
            val known = names[numKey(a.num)]
            val hidden = a.num.isEmpty() || a.num.startsWith("-")
            val p = known?.copy(number = a.num) ?: Person(if (hidden) "Unterdrückt" else a.cached?.takeIf { it.isNotEmpty() } ?: fmt(a.num), a.num, a.loc, known = !hidden && !a.cached.isNullOrEmpty())
            val base = if (known != null) known.label else a.loc
            val txt = when (a.kind) {
                2 -> if (n > 1) "Verpasst ($n)" else listOf("Verpasst", if (known == null) a.loc else "").filter { it.isNotEmpty() }.joinToString(", ")
                3 -> "Abgelehnt" + if (n > 1) " ($n)" else ""
                else -> listOf(base.ifEmpty { if (a.kind == 1) "Ausgehend" else "Eingehend" } + (if (n > 1) " ($n)" else ""), if (n == 1 && a.dur > 0) length(a.dur) else "").filter { it.isNotEmpty() }.joinToString(", ")
            }
            out.add(LogItem(all.subList(i, j).map { it.id }, p, a.kind, day(a.date), txt, hidden, exact(a.date)))
            i = j
        }
        return out
    }

    private fun length(s: Long) = if (s < 60) "$s Sek." else if (s < 3600) "${s / 60} Min." else "${s / 3600} Std. ${s / 60 % 60} Min."

    fun deleteLogs(ctx: Context, ids: List<Long>) = tryIt {
        ctx.contentResolver.delete(Calls.CONTENT_URI, "_id IN (${ids.joinToString(",")})", null)
    }

    fun seen(ctx: Context) = tryIt {
        ctx.contentResolver.update(Calls.CONTENT_URI, ContentValues().apply { put("new", 0); put("is_read", 1) }, "new=1 AND type=${Calls.MISSED_TYPE}", null)
    }

    fun extra(ctx: Context, c: Contact): Extra {
        var mail = ""; var firm = ""; var first = ""; var last = ""; var ring = ""
        try {
            ctx.contentResolver.query(Data.CONTENT_URI, arrayOf("mimetype", "data1", "data2", "data3"), "contact_id=?", arrayOf(c.id.toString()), null)?.use { q ->
                while (q.moveToNext()) when (q.getString(0)) {
                    Email.CONTENT_ITEM_TYPE -> if (mail.isEmpty()) mail = q.getString(1) ?: ""
                    Organization.CONTENT_ITEM_TYPE -> if (firm.isEmpty()) firm = q.getString(1) ?: ""
                    StructuredName.CONTENT_ITEM_TYPE -> if (first.isEmpty() && last.isEmpty()) { first = q.getString(2) ?: ""; last = q.getString(3) ?: "" }
                }
            }
            ctx.contentResolver.query(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, c.id), arrayOf("custom_ringtone"), null, null, null)?.use { q ->
                if (q.moveToFirst()) q.getString(0)?.takeIf { it.isNotEmpty() }?.let { ring = RingtoneManager.getRingtone(ctx, Uri.parse(it))?.getTitle(ctx) ?: "" }
            }
        } catch (e: Exception) { }
        if (first.isEmpty() && last.isEmpty() && firm != c.person.name) first = c.person.name
        return Extra(mail, firm, ring, first, last)
    }

    fun ringtone(ctx: Context, c: Contact): Uri? = try {
        ctx.contentResolver.query(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, c.id), arrayOf("custom_ringtone"), null, null, null)?.use { q ->
            if (q.moveToFirst()) q.getString(0)?.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) } else null
        }
    } catch (e: Exception) { null }

    fun setRingtone(ctx: Context, c: Contact, u: Uri?) = tryIt {
        ctx.contentResolver.update(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, c.id), ContentValues().apply { put("custom_ringtone", u?.toString()) }, null, null)
    }

    /** Kontakt anlegen oder ändern. Unveränderte Angaben (z. B. E-Mail) bleiben erhalten. */
    fun save(ctx: Context, d: Draft): Boolean = tryIt {
        val cr = ctx.contentResolver
        val ops = ArrayList<ContentProviderOperation>()
        val old = d.contact
        var raw = 0L
        if (old != null) cr.query(RawContacts.CONTENT_URI, arrayOf("_id"), "contact_id=? AND deleted=0", arrayOf(old.id.toString()), "_id")?.use { if (it.moveToFirst()) raw = it.getLong(0) }
        if (raw == 0L) ops.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue("account_type", null).withValue("account_name", null).build())

        fun insert(mime: String): ContentProviderOperation.Builder {
            val b = ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue("mimetype", mime)
            return if (raw == 0L) b.withValueBackReference("raw_contact_id", 0) else b.withValue("raw_contact_id", raw)
        }
        fun rowOf(mime: String): Long {
            var id = 0L
            if (raw != 0L) cr.query(Data.CONTENT_URI, arrayOf("_id"), "raw_contact_id=? AND mimetype=?", arrayOf(raw.toString(), mime), "_id")?.use { if (it.moveToFirst()) id = it.getLong(0) }
            return id
        }
        fun at(id: Long) = ContentUris.withAppendedId(Data.CONTENT_URI, id)
        fun put(mime: String, keep: Boolean, v: Map<String, Any?>) {
            val id = rowOf(mime)
            if (!keep) { if (id != 0L) ops.add(ContentProviderOperation.newDelete(at(id)).build()); return }
            val b = if (id != 0L) ContentProviderOperation.newUpdate(at(id)) else insert(mime)
            v.forEach { (k, x) -> b.withValue(k, x) }
            ops.add(b.build())
        }
        val f = d.first.trim(); val l = d.last.trim()
        put(StructuredName.CONTENT_ITEM_TYPE, (f + l).isNotEmpty(), mapOf("data2" to f, "data3" to l))
        put(Organization.CONTENT_ITEM_TYPE, d.firm.isNotBlank(), mapOf("data1" to d.firm.trim(), "data2" to Organization.TYPE_WORK))
        d.photo?.takeIf { d.photoNew }?.let { ph ->
            val o = ByteArrayOutputStream()
            ph.compress(Bitmap.CompressFormat.JPEG, 88, o)
            put(Photo.CONTENT_ITEM_TYPE, true, mapOf("data15" to o.toByteArray()))
        }
        val stay = d.numbers.map { it.dataId }
        old?.numbers?.filter { it.dataId != 0L && it.dataId !in stay }?.forEach { ops.add(ContentProviderOperation.newDelete(at(it.dataId)).build()) }
        for (n in d.numbers) {
            val was = old?.numbers?.firstOrNull { it.dataId == n.dataId && n.dataId != 0L }
            if (was == n) continue
            val b = if (was != null) ContentProviderOperation.newUpdate(at(n.dataId)) else insert(Phone.CONTENT_ITEM_TYPE)
            ops.add(b.withValue("data1", n.number.trim()).withValue("data2", n.type).withValue("data3", if (n.type == 0) n.label else null).build())
        }
        cr.applyBatch(ContactsContract.AUTHORITY, ops)
        saveNote(d)
    }

    /** Die Notiz bleibt bei der Nummer, zu der sie gehört, auch wenn diese gerade geändert wurde. */
    private fun saveNote(d: Draft) {
        val txt = d.note.trim()
        val from = d.contact?.numbers?.firstOrNull { d.noteNum.isNotEmpty() && numKey(it.number) == numKey(d.noteNum) }
        val same = from?.let { f -> d.numbers.firstOrNull { it.dataId == f.dataId && f.dataId != 0L } ?: d.numbers.firstOrNull { numKey(it.number) == numKey(f.number) } }
        if (same != null) {
            if (numKey(same.number) != numKey(d.noteNum)) Prefs.setNote(d.noteNum, "")
            Prefs.setNote(same.number, txt)
        } else d.numbers.firstOrNull()?.let {
            // Neue oder gelöschte Nummer: nie eine vorhandene Notiz überschreiben oder leeren.
            if (txt.isNotEmpty() && (from == null || Prefs.note(it.number).isEmpty())) Prefs.setNote(it.number, txt)
        }
    }

    fun delete(ctx: Context, c: Contact) = tryIt {
        ctx.contentResolver.delete(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, c.lookup), null, null)
    }

    /* Gesperrte Nummern: gemeinsame Liste des Systems, nur für die Standard-Telefon-App. */
    fun blocked(ctx: Context): List<String> = try {
        val l = ArrayList<String>()
        ctx.contentResolver.query(BlockedNumbers.CONTENT_URI, arrayOf(BlockedNumbers.COLUMN_ORIGINAL_NUMBER), null, null, null)?.use { while (it.moveToNext()) it.getString(0)?.let { n -> l.add(n) } }
        l
    } catch (e: Exception) { emptyList() }

    fun block(ctx: Context, n: String, on: Boolean) = tryIt {
        val cr = ctx.contentResolver
        if (on) cr.insert(BlockedNumbers.CONTENT_URI, ContentValues().apply { put(BlockedNumbers.COLUMN_ORIGINAL_NUMBER, n) })
        else blocked(ctx).filter { numKey(it) == numKey(n) }.forEach { cr.delete(BlockedNumbers.CONTENT_URI, BlockedNumbers.COLUMN_ORIGINAL_NUMBER + "=?", arrayOf(it)) }
    }

    private fun tryIt(f: () -> Unit): Boolean = try { f(); true } catch (e: Exception) { android.util.Log.w("Telefon", "Vorgang fehlgeschlagen", e); false }
}
