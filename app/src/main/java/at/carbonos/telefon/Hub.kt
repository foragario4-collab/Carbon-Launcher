package at.carbonos.telefon

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class Form { NONE, POP, MINI, FULL }

/** Zustand aller laufenden Anrufe. Einzige Quelle für Pop-up, Vollbild und Mitteilung. */
object Hub {
    val main = Handler(Looper.getMainLooper())
    private val io = Executors.newCachedThreadPool()
    val calls = ArrayList<Call>()
    private val who = HashMap<Call, Person>()
    private val listeners = LinkedHashSet<() -> Unit>()
    var svc: CallService? = null
    var audio: CallAudioState? = null
    var form = Form.NONE
    /** Ist das Vollbild gerade wirklich zu sehen? */
    var onScreen = false
    var sheet = ""
        set(v) { field = v; if (v != "note") noteP = null }
    /** Für wen die offene Notiz ist. Bleibt gleich, auch wenn inzwischen ein anderer Anruf vorne ist. */
    private var noteP: Person? = null
    /** Durchwahl mit „;“: Ziffern, die erst nach Nachfrage gesendet werden. */
    var wait: Pair<Call, String>? = null
    /** Soll angenommen werden, sobald der andere Anruf wirklich weg ist. */
    private var next: Call? = null
    var ended: CallVm? = null
    /** Wurde der letzte Anruf angenommen oder selbst gewählt? Nur dann gibt es „Anruf beendet“. */
    var talked = false
    /** War der letzte Anruf ein Testanruf? */
    private var test = false

    fun listen(f: () -> Unit) { listeners.add(f) }
    fun forget(f: () -> Unit) { listeners.remove(f) }
    fun changed() { listeners.toList().forEach { it() } }

    @Suppress("DEPRECATION")
    fun state(c: Call) = c.state

    fun numberOf(c: Call): String = c.details?.handle?.schemeSpecificPart?.let { Uri.decode(it).substringBefore(',').substringBefore(';') } ?: ""

    fun add(ctx: Context, c: Call) {
        calls.add(c)
        test = TestCall.isTest(c)
        ended = null
        if (TestCall.isTest(c)) { who[c] = TestCall.person(c); return }
        val n = numberOf(c)
        who[c] = fallback(c, n)
        val job = find(ctx, c, n)
        // Kurz warten, damit gleich der Name statt der Nummer erscheint.
        try { job.get(250, TimeUnit.MILLISECONDS)?.let { who[c] = it } } catch (e: Exception) { }
    }

    /** Sucht den Kontakt. Kommt der Name erst später an, erfahren es Pop-up und Vollbild. */
    private fun find(ctx: Context, c: Call, n: String) = io.submit(java.util.concurrent.Callable<Person?> {
        val p = Repo.lookup(ctx, n)
        if (p != null) main.post {
            if (c in calls && who[c] != p) {
                who[c] = p
                svc?.update()
                changed()
            }
        }
        p
    })

    /** Nummer kann bei gewählten Anrufen erst später bekannt sein. */
    fun details(ctx: Context, c: Call) {
        if (TestCall.isTest(c)) return
        val n = numberOf(c)
        if (who[c]?.number != n && n.isNotEmpty()) {
            who[c] = fallback(c, n)
            find(ctx, c, n)
        }
    }

    private fun fallback(c: Call, n: String): Person {
        if (TestCall.isTest(c)) return TestCall.person(c)
        if (c.details?.handle?.scheme == "voicemail" || n.isNotEmpty() && isVoicemail(n)) return Person("Mailbox", n)
        if (n.isEmpty()) return Person("Unterdrückte Nummer", "", known = false)
        val net = c.details?.callerDisplayName
        return if (!net.isNullOrBlank() && plain(net) != plain(n)) Person(net, n, Repo.fmt(n), known = false) else Person(Repo.fmt(n), n, known = false)
    }

    private fun isVoicemail(n: String) = try {
        val v = svc?.getSystemService(TelecomManager::class.java)?.getVoiceMailNumber(null)
        !v.isNullOrEmpty() && plain(v) == plain(n)
    } catch (e: Exception) { false }

    fun remove(c: Call) {
        val p = person(c)
        calls.remove(c)
        who.remove(c)
        if (wait?.first === c) wait = null
        takeNext()
        if (calls.isEmpty()) {
            val t = c.details?.connectTimeMillis ?: 0L
            ended = if (talked) CallVm(p, Phase.END, endSecs = if (t > 0) (System.currentTimeMillis() - t) / 1000 else 0, note = Prefs.note(p.number), noteName = noteP?.name ?: "", canPop = false) else null
            // Wer gerade eine Notiz tippt, tippt nach dem Auflegen einfach weiter.
            if (ended == null || sheet != "note") sheet = ""
        }
    }

    private fun takeNext() {
        val n = next ?: return
        next = null
        if (n in calls && state(n) == Call.STATE_RINGING) n.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    /** Sichert einen angefangenen Text, wenn das Notizfeld von etwas anderem verdrängt wird. */
    fun keepNote(s: String) { if (!test) noteP?.let { Prefs.setNote(it.number, s.trim()) } }

    fun person(c: Call): Person =
        if (c.details?.hasProperty(Call.Details.PROPERTY_CONFERENCE) == true) Person("Konferenz", "", "${c.children.size} Personen")
        else who[c] ?: fallback(c, numberOf(c))

    private val top get() = calls.filter { it.parent == null && state(it) != Call.STATE_DISCONNECTED }
    val ringing get() = top.firstOrNull { state(it) == Call.STATE_RINGING }
    val held get() = top.firstOrNull { state(it) == Call.STATE_HOLDING }
    val active get() = top.firstOrNull { state(it) != Call.STATE_RINGING && state(it) != Call.STATE_HOLDING }
    val current get() = active ?: held

    fun vm(): CallVm? {
        val ctx = svc ?: return ended
        val ring = ringing
        val cur = current
        val c = cur ?: ring ?: return ended
        val p = person(c)
        val t = c.details?.connectTimeMillis ?: 0L
        val ph = when {
            c === ring -> Phase.RING
            state(c) == Call.STATE_SELECT_PHONE_ACCOUNT -> Phase.SIM
            state(c) == Call.STATE_HOLDING -> Phase.HOLD
            state(c) == Call.STATE_ACTIVE || t > 0 -> Phase.ACTIVE
            else -> Phase.DIAL
        }
        val other = held.takeIf { it != null && it !== c }
        val locked = ctx.locked()
        return CallVm(
            p, ph, t,
            mute = audio?.isMuted ?: false,
            spk = audio?.route == CallAudioState.ROUTE_SPEAKER,
            canHold = c.details?.can(Call.Details.CAPABILITY_HOLD) ?: false,
            canMerge = other != null && (c.conferenceableCalls.isNotEmpty() || c.details?.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) == true),
            other = other?.let { person(it) },
            second = if (cur != null) ring?.let { person(it) } else null,
            routes = ctx.routes(),
            sims = if (ph == Phase.SIM) ctx.sims().map { it.second } else emptyList(),
            quick = if (ph == Phase.RING) Prefs.quick else emptyList(),
            swipe = ph == Phase.RING && locked && Prefs.flag("swipe", true),
            canPop = !locked && ctx.overlayOk(),
            note = Prefs.note((noteP ?: p).number),
            noteName = noteP?.name ?: "",
            wait = wait?.takeIf { it.first === c }?.second ?: ""
        )
    }

    /** Alle Knöpfe landen hier. Rückgabe true = Vollbild soll verschwinden. */
    fun act(ctx: Context, a: A, x: Any? = null) {
        val s = svc
        val cur = current
        val ring = ringing
        val p = (cur ?: ring)?.let { person(it) } ?: ended?.p
        if (test && a in setOf(A.QUICK, A.OWN_MSG, A.MESSAGE, A.REMIND, A.BLOCK, A.REDIAL, A.CONTACT, A.NOTE)) {
            // Beim Testanruf nichts Echtes auslösen: keine SMS, keine Sperre, keine Erinnerung.
            sheet = ""
            Dial.toast(ctx, "Nur ein Testanruf")
            if (ring != null && cur == null && (a == A.QUICK || a == A.OWN_MSG || a == A.REMIND || a == A.BLOCK)) ring.reject(false, null)
            s?.update()
            changed()
            return
        }
        // Ohne Nummer geht manches nicht. Dann nichts tun und es sagen, statt einfach aufzulegen.
        val needs = a in setOf(A.QUICK, A.OWN_MSG, A.MESSAGE, A.REMIND, A.BLOCK, A.REDIAL, A.CONTACT) || a == A.SHEET && (x == "quick" || x == "note")
        if (!test && needs && p?.number.isNullOrEmpty()) {
            Dial.toast(ctx, "Ohne Nummer nicht möglich")
            return
        }
        when (a) {
            A.ACCEPT -> ring?.answer(VideoProfile.STATE_AUDIO_ONLY)
            A.DECLINE -> ring?.reject(false, null)
            A.QUICK -> { sheet = ""; ring?.reject(true, x as String) }
            A.OWN_MSG -> { sheet = ""; ring?.reject(false, null); p?.let { Dial.sms(ctx, it.number) } }
            A.REMIND -> if (p != null) { ring?.reject(false, null); Remind.set(ctx, p); Dial.toast(ctx, "Erinnerung in ${Remind.span()}") }
            A.SILENCE -> { silence(ctx); Dial.toast(ctx, "Lautlos") }
            A.BLOCK -> if (p != null && p.number.isNotEmpty()) {
                sheet = ""
                Dial.toast(ctx, if (Repo.block(ctx, p.number, true)) "Nummer gesperrt" else "Sperren nicht möglich")
                if (ring != null && cur == null) ring.reject(false, null) else cur?.disconnect()
            }
            A.HANG -> {
                sheet = ""
                // Bei der SIM-Auswahl abgebrochen: es gab kein Gespräch, also auch kein „Beendet“.
                if (cur != null && state(cur) == Call.STATE_SELECT_PHONE_ACCOUNT && calls.size == 1) talked = false
                if (cur != null) cur.disconnect() else ring?.reject(false, null) }
            A.SPEAKER -> s?.speaker()
            A.MUTE -> s?.setMuted(!(audio?.isMuted ?: false))
            A.HOLD -> if (cur != null) { if (state(cur) == Call.STATE_HOLDING) cur.unhold() else cur.hold() }
            A.TONE -> cur?.let { c ->
                // Schnell getippt: den alten Ton sauber beenden, sonst schneidet sein Ende den neuen ab.
                toneEnd?.let { main.removeCallbacks(it); it.run() }
                c.playDtmfTone(x as Char)
                toneEnd = Runnable { c.stopDtmfTone(); toneEnd = null }.also { main.postDelayed(it, 160) }
            }
            A.WAIT -> { wait?.let { it.first.postDialContinue(x as Boolean) }; wait = null }
            A.SWAP -> held?.unhold()
            A.MERGE -> if (cur != null) {
                val o = cur.conferenceableCalls.firstOrNull()
                if (o != null) cur.conference(o) else cur.mergeConference()
            }
            A.TAKE_HOLD -> ring?.answer(VideoProfile.STATE_AUDIO_ONLY)
            A.TAKE_END -> {
                next = ring
                if (cur == null) takeNext() else { cur.disconnect(); main.postDelayed({ takeNext() }, 3000) }
            }
            A.REFUSE -> ring?.reject(false, null)
            A.ROUTE -> { sheet = ""; s?.pickRoute(x as Int) }
            A.SIM -> cur?.let { c -> s?.sims()?.getOrNull(x as Int)?.let { c.phoneAccountSelected(it.first, false) } }
            A.SHEET -> {
                sheet = x as String
                if (sheet == "note") noteP = p
                if (sheet.isNotEmpty() && sheet != "quick" && form != Form.FULL) s?.full()
            }
            A.FULL -> { sheet = ""; s?.full() }
            A.POP -> { sheet = ""; s?.pop(Form.POP) }
            A.MINI -> { sheet = ""; s?.pop(Form.MINI) }
            A.ADD -> { sheet = ""; s?.pop(Form.MINI); Dial.open(ctx, MainActivity.tab(ctx, 1)) }
            A.MESSAGE -> { sheet = ""; if (ended == null) s?.pop(Form.MINI); p?.let { Dial.sms(ctx, it.number) } }
            A.CONTACT -> { sheet = ""; s?.pop(Form.MINI); p?.let { Dial.open(ctx, MainActivity.person(ctx, it.number)) } }
            A.NOTE -> {
                val q = noteP ?: p
                q?.let { Prefs.setNote(it.number, x as String) }
                if (q?.number == ended?.p?.number) ended = ended?.copy(note = x as String)
                sheet = ""
            }
            A.REDIAL -> p?.let { Dial.call(ctx, it.number) }
            A.DONE -> { sheet = ""; ended = null }
        }
        s?.update()
        changed()
    }

    private var toneEnd: Runnable? = null

    fun silence(ctx: Context) = try { TestCall.quiet(); ctx.getSystemService(TelecomManager::class.java).silenceRinger() } catch (e: SecurityException) { }
}
