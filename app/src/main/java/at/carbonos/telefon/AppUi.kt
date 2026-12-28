package at.carbonos.telefon

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable

data class Num(val number: String, val label: String, val type: Int, val dataId: Long = 0)

data class Contact(val id: Long, val lookup: String, val person: Person, val numbers: List<Num>, val sort: String)

/** kind: 0 angenommen, 1 gewählt, 2 verpasst, 3 abgelehnt/gesperrt */
data class LogItem(val ids: List<Long>, val person: Person, val kind: Int, val whenText: String, val sub: String, val hidden: Boolean = false, val exact: String = whenText)

class Draft(
    var contact: Contact? = null,
    var first: String = "",
    var last: String = "",
    var firm: String = "",
    var numbers: MutableList<Num> = mutableListOf(),
    var note: String = "",
    /** Zu welcher Nummer die Notiz gehört. */
    var noteNum: String = "",
    var photo: Bitmap? = null,
    var photoNew: Boolean = false
)

/** Details, die nur die Kontaktkarte braucht. */
class Extra(val email: String = "", val firm: String = "", val ringtone: String = "", val first: String = "", val last: String = "")

/** Was die Oberfläche vom System braucht. */
interface Host {
    val contacts: List<Contact>
    val logs: List<LogItem>
    fun call(number: String)
    fun sms(number: String)
    fun mail(to: String)
    fun copy(number: String)
    fun block(number: String, on: Boolean)
    fun isBlocked(number: String): Boolean
    fun blocked(): List<String>
    fun deleteLogs(ids: List<Long>)
    fun extra(c: Contact): Extra
    fun save(d: Draft)
    fun delete(c: Contact)
    fun pickPhoto(done: (Bitmap) -> Unit)
    fun pickRingtone(c: Contact)
    fun note(number: String): String
    fun setNote(number: String, s: String)
    fun flag(k: String, def: Boolean): Boolean
    fun setFlag(k: String, v: Boolean)
    fun remindMinutes(): Int
    fun setRemindMinutes(m: Int)
    fun quick(): List<String>
    fun setQuick(l: List<String>)
    fun hideKeyboard(v: View)
    fun showKeyboard(v: View)
    /** null = alles eingerichtet */
    fun setup(): List<Step>
    fun voicemail()
    /** Ist die Bedienungshilfe für „Ganz oben in der Notch“ eingeschaltet? */
    fun notchOn(): Boolean
    fun notchOpen()
    fun notchHelp()
    fun notchNever()
    val iconNames: List<String>
    fun iconPicture(i: Int): Drawable?
    fun icon(): Int
    fun setIcon(i: Int)
    val version: String
    fun testSecs(): Int
    fun test(kind: Int, secs: Int)
    fun update(status: (String) -> Unit)
}

class Step(val title: String, val sub: String, val done: Boolean, val optional: Boolean = false, val go: () -> Unit)

/** Namen vergleichbar machen: Kovač = kovac, Müller = muller = mueller, Đurić = duric = djuric. */
object Find {
    private val marks = Regex("\\p{M}+")
    private val short = mapOf('ß' to "ss", 'đ' to "d", 'ð' to "d", 'ł' to "l", 'ø' to "o", 'æ' to "ae", 'œ' to "oe", 'ı' to "i", 'þ' to "th")
    private val long = short + mapOf('ä' to "ae", 'ö' to "oe", 'ü' to "ue", 'đ' to "dj")

    private fun fold(s: String, m: Map<Char, String>): String {
        val b = StringBuilder()
        for (ch in java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC).lowercase()) b.append(m[ch] ?: ch.toString())
        return java.text.Normalizer.normalize(b, java.text.Normalizer.Form.NFD).replace(marks, "")
    }
    fun fold(s: String) = fold(s, short)

    private fun words(s: String) = s.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    /** 0 = passt nicht, 2 = Wortanfang, 1 = irgendwo im Namen. Reihenfolge der Wörter ist egal. */
    fun score(name: String, q: String): Int = maxOf(score(fold(name, short), fold(q, short), 0), score(fold(name, long), fold(q, long), 0))

    private fun score(name: String, q: String, none: Int): Int {
        val t = words(q)
        if (t.isEmpty()) return none
        val w = words(name)
        if (t.all { x -> w.any { it.startsWith(x) } }) return 2
        return if (t.all { x -> name.contains(x) }) 1 else none
    }

    /** Buchstabe für die Überschrift: Klammern, Emojis und Akzente zählen nicht. */
    fun letter(name: String): Char {
        val c = fold(name).firstOrNull { it.isLetterOrDigit() }?.uppercaseChar() ?: return '#'
        return if (c in 'A'..'Z') c else '#'
    }
}

object T9 {
    private val map = HashMap<Char, Char>().apply {
        listOf("abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz").forEachIndexed { i, s -> s.forEach { put(it, '2' + i) } }
    }
    private fun digits(s: String) = Find.fold(s).map { map[it] ?: if (it in '0'..'9') it else ' ' }.joinToString("")
    fun hit(name: String, q: String) = digits(name).split(' ').any { it.startsWith(q) }
}

/** So wird gewählt: Buchstaben werden zu Ziffern (0800 TAXI), „,“ (Pause) und „;“ (Warten) bleiben für Durchwahlen erhalten, die (0) in +43 (0) 660 fällt weg. */
fun dialable(n: String): String = n.trim().let { if (it.startsWith("+") || it.startsWith("00")) it.replace("(0)", "") else it }.lowercase().map { ch ->
    when (ch) {
        in 'a'..'z' -> "22233344455566677778889999"[ch - 'a']
        else -> ch
    }
}.joinToString("").filter { it.isDigit() || it in "+*#,;" }

fun plain(n: String) = n.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }

/** Gleiche Nummer, egal ob 0660…, +43 660… oder 0043 660… */
fun numKey(n: String): String = plain(dialable(n).substringBefore(',').substringBefore(';')).let { if (it.length > 8 && it[0] != '*' && it[0] != '#') it.takeLast(8) else it }

/** Zeile mit Person, wird beim Scrollen wiederverwendet. */
private class PersonRow(ctx: Context, log: Boolean) : FrameLayout(ctx) {
    private val hair = View(ctx)
    private val av = Avatar(ctx, if (log) 46f else 42f, if (log) 18f else 17f)
    private val name = text(ctx, "", 18f, w = 500)
    private val dir = Icon(ctx, I.inn, 16f, Ui.c.mut)
    private val sub = text(ctx, "", 14.5f, Ui.c.mut)
    private val time = text(ctx, "", 14f, Ui.c.mut)
    private val info = FrameLayout(ctx)
    private var shape = -1

    init {
        hair.setBackgroundColor(Ui.c.hair)
        put(hair, MATCH, 1, l = 1, r = 1)
        put(row(ctx) {
            pad(12, 0, if (log) 4 else 12, 0)
            add(av, r = 12)
            add(col(ctx) {
                add(name, MATCH)
                if (log) add(row(ctx) { add(dir, r = 4); add(sub, 0, WRAP, 1f) }, MATCH, t = 2)
            }, 0, WRAP, 1f)
            if (log) {
                add(time, l = 8)
                info.background = tapShape(0, 0, PILL)
                info.put(Icon(ctx, I.info, 25f, Ui.c.act), WRAP, WRAP, Gravity.CENTER)
                add(info, 44, 44, l = 2)
            }
        }, MATCH, if (log) 70 else 62)
    }

    fun base(p: Person, up: Boolean, down: Boolean) {
        val s = (if (up) 1 else 0) + (if (down) 2 else 0)
        if (s != shape) {
            shape = s
            background = tapShape(Ui.c.gl, Ui.c.st, if (time.parent != null) 26f else 22f, up, down)
            hair.visibility = if (up) VISIBLE else GONE
        }
        av.set(p)
        name.text = p.name
    }

    fun log(l: LogItem, up: Boolean, down: Boolean, open: () -> Unit) {
        base(l.person, up, down)
        name.setTextColor(if (l.kind == 2) Ui.c.not else Ui.c.ink)
        dir.d = if (l.kind == 1) I.out else if (l.kind == 3) I.block else I.inn
        sub.text = l.sub
        time.text = l.whenText
        contentDescription = "${l.person.name}, ${l.sub}, ${l.whenText}, anrufen"
        info.tap("Kontakt anzeigen", true, open)
    }
}

/** A–Z-Leiste rechts. */
private class Rail(ctx: Context, private val go: (Char) -> Unit) : LinearLayout(ctx) {
    private var last = ' '
    init {
        orientation = VERTICAL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        for (c in 'A'..'Z') add(text(ctx, c.toString(), 12f, Ui.c.act, 500, center = true), MATCH, 0, 1f)
    }
    override fun onInterceptTouchEvent(e: MotionEvent) = true
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = (e.y / height * 26).toInt().coerceIn(0, 25)
        val c = 'A' + i
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { last = ' '; parent.requestDisallowInterceptTouchEvent(true) }
        if (c != last && e.actionMasked != MotionEvent.ACTION_UP) { last = c; go(c) }
        return true
    }
}

/** Die ganze App-Oberfläche: Anrufe, Kontakte, Ziffern und alle Unterseiten. */
class AppView(ctx: Context, private val h: Host) : FrameLayout(ctx), Pane {
    private val c get() = Ui.c
    private val page = FrameLayout(ctx)
    private val waves = Waves(ctx)
    /** Menüs darin liegen auf eigenem Glas, nicht direkt auf den Wellen. */
    private val over = object : FrameLayout(ctx), Pane { override val back: Bitmap? get() = null }
    override val back: Bitmap? get() = waves.picture()
    override val soft: Bitmap? get() = waves.blurred()
    override val softScale: Float get() = waves.blurScale
    private val stack = ArrayList<() -> View>()
    private var top0 = 0
    private var bot0 = 0
    private var ime = false
    /** Höhe der Navigationsleiste in dp. Inhalte laufen darunter durch, statt abgeschnitten zu werden. */
    private var under = 0
    private var tab = 0
    private val slider = Slider(ctx, 3, 5, 0)
    private val marks = ArrayList<Triple<Icon, TextView, View>>()
    /** Leiste unten: bleibt immer dieselbe, Inhalt läuft sichtbar darunter durch. */
    private val nav = FrameLayout(ctx)
    private var missed = false
    private var dial = ""
    private var query = ""
    private val pos = IntArray(3)
    private var list: ListView? = null
    private var editing = false
    private var refreshList: (() -> Unit)? = null

    init {
        put(waves)
        put(page)
        buildNav()
        put(nav, MATCH, NAV, Gravity.BOTTOM, 20, 0, 20, 12)
        put(over)
        root()
    }

    fun insets(top: Int, bottom: Int) {
        ime = bottom > dp(120)
        nav.visibility = if (ime) View.GONE else View.VISIBLE
        if (stack.isEmpty() && tab == 1) refreshList?.invoke()
        if (top == top0 && bottom == bot0) return
        top0 = top
        bot0 = bottom
        page.setPadding(0, top, 0, if (ime) bottom else 0)
        val u = if (ime) under else (bottom / Ui.d + 0.5f).toInt()
        if (u != under) {
            under = u
            (nav.layoutParams as LayoutParams).bottomMargin = dp(12 + under)
            nav.requestLayout()
            if (!editing) { if (stack.isEmpty()) { keepPos(); show(tabs()) } else show(topPage()) }
        }
        over.setPadding(0, top, 0, bottom)
    }

    /* ---------- Navigation ---------- */

    private fun show(v: View, anim: Int = 0) {
        while (page.childCount > 1) page.removeViewAt(0)
        val old = page.getChildAt(0)
        page.put(v)
        if (old == null) return
        if (anim == 0) { page.removeView(old); return }
        // Vorwärts taucht man in die Seite ein, zurück tritt man einen Schritt zurück. Reiter blenden nur weich über.
        val deep = if (anim == 1) 0.07f else if (anim == -1) -0.07f else 0f
        old.off()
        old.animate().cancel()
        v.alpha = 0f
        for (x in listOf(old, v)) { x.pivotX = width / 2f; x.pivotY = height * 0.4f }
        old.animate().alpha(0f).scaleX(1 + deep).scaleY(1 + deep).setDuration(180).withEndAction { page.removeView(old) }.start()
        v.scaleX = if (deep == 0f) 0.985f else 1 - deep
        v.scaleY = v.scaleX
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(50).setDuration(400).setInterpolator(ease).start()
    }

    private fun buildNav() {
        nav.isClickable = true
        nav.put(LiveGlass(context, PILL, alpha(c.pop, if (c.dark) 0x8C else 0x80), c.pop, 5f) { listOf(waves, page) })
        nav.put(slider)
        for ((i, x) in listOf("Anrufe" to I.clock, "Kontakte" to I.user, "Ziffern" to I.keys).withIndex()) {
            val ic = Icon(context, x.second, 27f, c.ink)
            val tx = text(context, x.first, 13f, c.ink, 500)
            val cell = col(context, Gravity.CENTER) {
                add(ic)
                add(tx, t = 3)
                tap(x.first, false) { if (i != tab) switchTab(i) }
            }
            marks.add(Triple(ic, tx, cell))
            slider.cells.add(cell, 0, MATCH, 1f)
        }
        lit()
    }

    private fun lit() {
        for ((i, m) in marks.withIndex()) {
            val on = i == tab
            m.first.color = if (on) c.aci else c.ink
            m.second.setTextColor(if (on) c.aci else c.ink)
            m.third.contentDescription = if (on) "${m.second.text}, ausgewählt" else m.second.text
        }
    }

    /** Auf Unterseiten gleitet die Leiste nach unten weg. */
    private fun navTo(up: Boolean) {
        nav.off(up)
        nav.animate().translationY(if (up) 0f else px(NAV + 40f) + dp(under)).setDuration(if (up) 480 else 300).setInterpolator(ease).start()
    }
    private fun View.off(up: Boolean) { importantForAccessibility = if (up) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }

    private fun switchTab(t: Int) {
        h.hideKeyboard(this)
        keepPos()
        tab = t
        slider.slide(t)
        lit()
        root(2)
    }

    private fun root(anim: Int = 0) {
        editing = false
        stack.clear()
        navTo(true)
        show(tabs(), anim)
    }

    private fun push(b: () -> View) {
        h.hideKeyboard(this)
        keepPos()
        refreshList = null
        stack.add(b)
        navTo(false)
        show(b(), 1)
    }

    fun back(): Boolean {
        if (over.childCount > 0) { close(); return true }
        h.hideKeyboard(this)
        if (stack.isEmpty()) {
            if (tab == 1 && query.isNotEmpty()) { query = ""; root(); return true }
            return false
        }
        editing = false
        stack.removeAt(stack.size - 1)
        if (stack.isEmpty()) root(-1) else show(topPage(), -1)
        return true
    }

    private fun topPage(): View = stack[stack.size - 1]()

    private fun home() {
        h.hideKeyboard(this)
        root(-1)
    }

    /** Daten haben sich geändert. */
    fun refresh() {
        if (editing || over.childCount > 0) return
        val r = refreshList
        if (stack.isEmpty() && r != null) r()
        else if (stack.isNotEmpty()) {
            val y = (page.getChildAt(page.childCount - 1) as? ScrollView)?.scrollY ?: 0
            show(topPage())
            page.getChildAt(page.childCount - 1)?.let { v -> v.post { v.scrollTo(0, y) } }
        } else { keepPos(); show(tabs()) }
    }

    private fun keepPos() { list?.let { pos[tab] = it.firstVisiblePosition } }

    fun openTab(t: Int) { keepPos(); close(); tab = t; slider.slide(t); lit(); root() }
    fun openDial(n: String) { dial = dialable(n); openTab(2) }
    fun openPerson(p: Person) { close(); push { contact(p) } }
    fun openNew(n: String) { close(); edit(Draft(numbers = mutableListOf(Num(n, "Mobil", 2)))) }
    fun openSetup() { close(); push { setup() } }

    /* ---------- Reiter ---------- */

    private fun tabs(): View = FrameLayout(context).apply {
        list = null
        refreshList = null
        when (tab) {
            0 -> calls(this)
            1 -> people(this)
            else -> digits(this)
        }
    }

    private fun head(title: String) = row(context) {
        add(text(context, title, 35f, w = 500), 0, WRAP, 1f)
        add(iconBtn(context, I.plus, 46, 26f, "Neuer Kontakt") { edit(Draft()) }, 46, 46, l = 8)
        add(iconBtn(context, I.slid, 46, 26f, "Einstellungen") { push { settings() } }, 46, 46, l = 8)
    }

    private fun listView(top: Int) = ListView(context).apply {
        divider = null
        dividerHeight = 0
        selector = ColorDrawable(0)
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        overScrollMode = OVER_SCROLL_IF_CONTENT_SCROLLS
        cacheColorHint = 0
        pad(20, top, 20, NAV + 34 + under)
    }

    private fun empty(s: String, sub: String) = col(context, Gravity.CENTER) {
        add(text(context, s, 22f, w = 500, center = true), MATCH)
        add(text(context, sub, 16f, c.mut, center = true, lines = 3), MATCH, t = 6)
        pad(40, 0, 40, NAV + 34 + under)
    }

    private fun calls(f: FrameLayout) {
        val box = FrameLayout(context)
        var data = emptyList<LogItem>()
        val lv = listView(4)
        val ad = object : BaseAdapter() {
            override fun getCount() = data.size
            override fun getItem(i: Int) = data[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, g: ViewGroup): View {
                val r = old as? PersonRow ?: PersonRow(context, true)
                val l = data[i]
                r.log(l, i > 0, i < data.size - 1) { openPerson(l.person) }
                r.setOnClickListener { if (l.hidden) toastHidden() else h.call(l.person.number) }
                r.setOnLongClickListener { logMenu(l); true }
                return r
            }
        }
        val none = empty("Keine Anrufe", "Hier erscheinen deine Anrufe.")
        fun fill() {
            data = if (missed) h.logs.filter { it.kind == 2 } else h.logs
            ad.notifyDataSetChanged()
            none.visibility = if (data.isEmpty()) View.VISIBLE else View.GONE
        }
        lv.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(l: AbsListView?, state: Int) {}
            override fun onScroll(l: AbsListView?, a: Int, b: Int, c: Int) { lv.regl() }
        })
        lv.adapter = ad
        list = lv
        refreshList = { fill() }
        box.put(lv)
        box.put(none)
        fill()
        lv.setSelection(pos[0])
        f.put(col(context) {
            add(head("Anrufe"), MATCH, 48, l = 20, t = 8, r = 20, b = 16)
            add(segment(context, "Alle", "Verpasst", !missed) { missed = !it; fill(); lv.setSelection(0) }, MATCH, 48, l = 20, r = 20, b = 12)
            add(box, MATCH, 0, 1f)
        })
    }

    private fun toastHidden() = message("Unterdrückte Nummer", "Diese Nummer wurde nicht mitgeschickt. Du kannst sie nicht zurückrufen.")

    private fun logMenu(l: LogItem) = menu(l.person.name, buildList {
        if (!l.hidden) {
            add(Item("Anrufen", I.phone) { close(); h.call(l.person.number) })
            add(Item("Nachricht senden", I.msg) { close(); h.sms(l.person.number) })
            add(Item("Nummer kopieren", I.note) { close(); h.copy(l.person.number) })
        }
        add(Item("Eintrag löschen", I.trash, color = c.not) { close(); h.deleteLogs(l.ids) })
    })

    private fun people(f: FrameLayout) {
        var rows: List<Any> = emptyList()
        val lv = listView(0)
        val ad = object : BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(i: Int) = rows[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getViewTypeCount() = 2
            override fun getItemViewType(i: Int) = if (rows[i] is String) 0 else 1
            override fun isEnabled(i: Int) = rows[i] is Contact
            override fun getView(i: Int, old: View?, g: ViewGroup): View {
                val x = rows[i]
                if (x is Contact) {
                    val r = old as? PersonRow ?: PersonRow(context, false)
                    r.base(x.person, rows.getOrNull(i - 1) is Contact, rows.getOrNull(i + 1) is Contact)
                    r.contentDescription = x.person.name
                    r.setOnClickListener { openPerson(x.person) }
                    return r
                }
                val t = old as? TextView ?: text(context, "", 15f, c.mut, 500).apply { pad(12, 14, 12, 7) }
                t.text = x as String
                return t
            }
        }
        val none = FrameLayout(context)
        var rail: View? = null
        var clear: View? = null
        fun fill() {
            val q = query.trim()
            if (q.isEmpty()) {
                val out = ArrayList<Any>()
                var k = ' '
                for (p in sorted()) {
                    val s = Find.letter(p.person.name)
                    if (s != k) { k = s; out.add(s.toString()) }
                    out.add(p)
                }
                rows = out
            } else {
                val num = if (q.any { it.isLetter() }) "" else plain(q)
                rows = sorted().map { p ->
                    val n = num.length > 1 && p.numbers.any { x -> val a = plain(x.number); a.contains(num) || (a.startsWith("+") && ("0" + a.drop(3)).contains(num)) }
                    p to maxOf(Find.score(p.person.name, q), if (n) 1 else 0)
                }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
            }
            lv.pad(20, if (q.isEmpty()) 0 else 8, if (q.isEmpty()) 28 else 20, NAV + 34 + under)
            ad.notifyDataSetChanged()
            none.removeAllViews()
            if (rows.isEmpty()) none.put(if (q.isEmpty()) empty("Keine Kontakte", "Mit dem Plus oben legst du einen an.") else empty("Nichts gefunden", "Kein Kontakt passt zu „$q“."))
            none.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
            rail?.visibility = if (q.isEmpty() && !ime && rows.isNotEmpty()) View.VISIBLE else View.GONE
            clear?.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
        }
        lv.adapter = ad
        list = lv
        refreshList = { fill() }
        lv.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(l: AbsListView?, state: Int) { if (state == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) h.hideKeyboard(lv) }
            override fun onScroll(l: AbsListView?, a: Int, b: Int, c: Int) { lv.regl() }
        })
        lv.pad(20, 0, 28, NAV + 34 + under)
        f.put(col(context) {
            add(head("Kontakte"), MATCH, 48, l = 20, t = 8, r = 20, b = 16)
            add(row(context) {
                background = Shape(c.gl, c.st, PILL)
                pad(14, 0, 0, 0)
                add(Icon(context, I.find, 23f, c.ink2), r = 10)
                val e = field(context, "Name oder Nummer", query, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
                e.imeOptions = EditorInfo.IME_ACTION_SEARCH
                e.onText { query = it; fill(); lv.setSelection(0) }
                e.setOnEditorActionListener { _, _, _ -> h.hideKeyboard(e); true }
                add(e, 0, MATCH, 1f)
                val x = iconBtn(context, I.cross, 44, 18f, "Suche leeren", 0, 0, c.mut) { e.setText("") }
                clear = x
                add(x, 44, 44)
            }, MATCH, 48, l = 20, r = 20, b = 4)
            add(FrameLayout(context).apply {
                put(lv)
                put(none)
                val r = Rail(context) { ch ->
                    val i = rows.indexOfFirst { it is String && it[0] >= ch }
                    if (i >= 0) lv.setSelection(i)
                }
                rail = r
                put(r, 26, MATCH, Gravity.RIGHT, 0, 12, 2, NAV + 34 + under)
            }, MATCH, 0, 1f)
        })
        fill()
        lv.setSelection(pos[1])
    }

    private var sortedFrom: List<Contact>? = null
    private var sortedList = emptyList<Contact>()

    /** Nach dem angezeigten Namen, A bis Z, der Rest unter # am Ende. */
    private fun sorted(): List<Contact> {
        val all = h.contacts
        if (sortedFrom !== all) {
            sortedFrom = all
            val col = java.text.Collator.getInstance(java.util.Locale.GERMANY)
            sortedList = all.map { Triple(Find.letter(it.person.name).let { ch -> if (ch == '#') 'Z' + 1 else ch }, col.getCollationKey(Find.fold(it.person.name)), it) }
                .sortedWith { x, y -> if (x.first != y.first) x.first.compareTo(y.first) else x.second.compareTo(y.second) }.map { it.third }
        }
        return sortedList
    }

    private fun digits(f: FrameLayout) {
        val num = text(context, " ", 38f, w = 300, center = true)
        num.ellipsize = android.text.TextUtils.TruncateAt.START
        val key = if (Ui.small) 68 else 78
        val hint = text(context, " ", 15f, c.act, center = true)
        val del = iconBtn(context, I.del, key, 28f, "Ziffer löschen", 0, 0) { dial = dial.dropLast(1) }
        var match: Pair<Person, String>? = null
        fun draw() {
            num.text = pretty(dial).ifEmpty { " " }
            num.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(if (dial.length > 15) 26f else if (dial.length > 12) 31f else 38f))
            match = find(dial)
            val m = match
            hint.text = if (m != null) m.first.name else if (dial.length > 4) "Kontakt anlegen" else " "
            hint.isEnabled = m != null || dial.length > 4
            del.visibility = if (dial.isEmpty()) View.INVISIBLE else View.VISIBLE
        }
        del.setOnClickListener { dial = dial.dropLast(1); draw() }
        del.setOnLongClickListener { dial = ""; draw(); true }
        hint.background = tapShape(0, 0, PILL)
        hint.pad(18, 0, 18, 0)
        hint.tap(null, true) {
            val m = match
            if (m != null) { dial = dialable(m.second); draw() } else if (dial.length > 4) openNew(dial)
        }
        num.setOnLongClickListener { if (dial.isNotEmpty()) h.copy(dial); true }
        f.put(col(context, Gravity.CENTER_HORIZONTAL) {
            pad(20, 0, 20, NAV + 34 + under)
            add(View(context), 1, 0, 1f)
            add(num, MATCH)
            add(hint, WRAP, 40, t = 2, b = 10)
            add(Pad(context, key, 28, if (Ui.small) 10 else 14, { k ->
                if (k == '0' && dial.isEmpty()) { dial = "+"; draw(); true }
                else if (k == '1' && dial.isEmpty()) { h.voicemail(); true } else false
            }) { k -> if (dial.length < 40) dial += k; draw() })
            add(row(context) {
                add(View(context), key, 1)
                add(callBtn(context, true, key, 34f, "Anrufen") {
                    if (dial.isNotEmpty()) h.call(dial)
                    else h.logs.firstOrNull { it.kind == 1 }?.let { dial = dialable(it.person.number); draw() }
                }, key, key, l = 28)
                add(del, key, key, l = 28)
            }, t = 14, b = 16)
        })
        draw()
        refreshList = { draw() }
    }

    private fun find(q: String): Pair<Person, String>? {
        if (q.length < 3) return null
        for (k in h.contacts) for (n in k.numbers) {
            val p = plain(n.number)
            if (p.startsWith(q) || (q.length > 5 && numKey(p) == numKey(q)) || (q[0] == '0' && p.startsWith("+") && p.length > 3 && ("0" + p.drop(3)).startsWith(q))) return k.person to n.number
        }
        if (q.all { it in '2'..'9' }) h.contacts.firstOrNull { it.numbers.isNotEmpty() && T9.hit(it.person.name, q) }?.let { return it.person to it.numbers[0].number }
        return null
    }

    /* ---------- Kontaktkarte ---------- */

    private fun bar(right: View? = null, onBack: () -> Unit = { back() }) = row(context) {
        add(iconBtn(context, I.left, 46, 26f, "Zurück") { onBack() }, 46, 46)
        add(View(context), 0, 1, 1f)
        if (right != null) add(right, WRAP, 46)
    }

    private fun scroll(f: LinearLayout.() -> Unit) = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        isFillViewport = true
        clipToPadding = false
        setOnScrollChangeListener { v, _, _, _, _ -> v.regl() }
        put(col(context, Gravity.TOP or Gravity.LEFT) { pad(20, 8, 20, 32 + under); f() }, MATCH, WRAP)
    }

    private fun contactOf(p: Person) = h.contacts.firstOrNull { p.contactId != 0L && it.id == p.contactId }
        ?: h.contacts.firstOrNull { k -> p.number.isNotEmpty() && k.numbers.any { numKey(it.number) == numKey(p.number) } }

    private fun contact(p0: Person): View {
        val k = contactOf(p0)
        val p = k?.person ?: p0
        val nums = k?.numbers ?: listOf(Num(p0.number, p0.label.ifEmpty { "Nummer" }, 2)).filter { it.number.isNotEmpty() }
        val x = k?.let { h.extra(it) } ?: Extra()
        val main = nums.firstOrNull { numKey(it.number) == numKey(p0.number) }?.number ?: nums.firstOrNull()?.number ?: ""
        val keys = nums.map { numKey(it.number) }
        val mine = h.logs.filter { !it.hidden && numKey(it.person.number) in keys }
        return scroll {
            add(bar(pill(context, if (k != null) "Bearbeiten" else "Sichern", 16.5f, w = 500) {
                if (k != null) edit(Draft(k, x.first, x.last, x.firm, k.numbers.toMutableList(), h.note(main), main, p.photo)) else openNew(main)
            }), MATCH)
            add(Avatar(context, 120f, 46f).set(p), g = Gravity.CENTER_HORIZONTAL, t = 8)
            add(text(context, p.name, 32f, w = 500, center = true, lines = 2), MATCH, t = 14)
            val sub = mine.firstOrNull()?.let { "Zuletzt: ${it.exact.replaceFirstChar { ch -> ch.lowercase() }.let { t -> if (t.startsWith("heute") || t.startsWith("gestern")) t else it.exact }}" } ?: x.firm
            add(text(context, sub, 16f, c.mut, center = true), MATCH, t = 5, b = 24)
            val acts = buildList {
                if (main.isNotEmpty()) {
                    add(Triple("Anrufen", I.phone) { h.call(main) })
                    add(Triple("Nachricht", I.msg) { h.sms(main) })
                }
                if (x.email.isNotEmpty()) add(Triple("E-Mail", I.mail) { h.mail(x.email) })
            }
            if (acts.isNotEmpty()) add(row(context) {
                for ((i, a) in acts.withIndex()) add(col(context, Gravity.CENTER) {
                    background = tapGlass(c.gl, c.st, 24f)
                    add(Icon(context, a.second, 28f, c.act))
                    add(text(context, a.first, 14.5f, w = 500), t = 5)
                    tap(a.first) { a.third() }
                }, 0, 80, 1f, l = if (i == 0) 0 else 10)
            }, MATCH, b = 20)
            val info = ArrayList<Item>()
            for (n in nums) info.add(Item(n.number, sub = n.label) { h.call(n.number) })
            if (x.email.isNotEmpty()) info.add(Item(x.email, sub = "E-Mail") { h.mail(x.email) })
            if (x.firm.isNotEmpty() && mine.isNotEmpty()) info.add(Item(x.firm, sub = "Firma") {})
            if (k != null) info.add(Item(x.ringtone.ifEmpty { "Standard" }, sub = "Klingelton") { h.pickRingtone(k) })
            if (main.isNotEmpty()) info.add(Item(h.note(main).ifEmpty { "Notiz schreiben" }, sub = "Notiz") { noteSheet(p, main) })
            if (info.isNotEmpty()) add(rows(context, info), MATCH, b = 16)
            if (main.isNotEmpty()) {
                val b = h.isBlocked(main)
                val more = ArrayList<Item>()
                if (mine.isNotEmpty()) more.add(Item("Anrufverlauf") { push { history(p, keys) } })
                more.add(Item(if (b) "Freigeben" else if (k != null) "Kontakt blockieren" else "Nummer blockieren", color = if (b) c.act else c.not) {
                    if (b) { nums.forEach { h.block(it.number, false) }; refresh() }
                    else ask("${p.name} blockieren?", "Anrufe und Nachrichten von dieser Nummer kommen nicht mehr durch.", "Blockieren") { nums.forEach { h.block(it.number, true) }; refresh() }
                })
                add(rows(context, more), MATCH)
            }
        }
    }

    private fun history(p: Person, keys: List<String>): View = scroll {
        add(bar(), MATCH)
        add(text(context, "Anrufverlauf", 35f, w = 500), MATCH, t = 16)
        add(text(context, p.name, 15f, c.mut), MATCH, t = 2, b = 20)
        val l = h.logs.filter { !it.hidden && numKey(it.person.number) in keys }
        add(rows(context, l.map { x ->
            Item(when (x.kind) { 1 -> "Ausgehend"; 2 -> "Verpasst"; 3 -> "Abgelehnt"; else -> "Eingehend" },
                if (x.kind == 1) I.out else if (x.kind == 3) I.block else I.inn, x.exact, if (x.kind == 2) c.not else null, "") { logMenu(x) }
        }), MATCH)
    }

    /* ---------- Bearbeiten ---------- */

    private fun edit(d: Draft) {
        if (d.numbers.isEmpty()) d.numbers.add(Num("", "Mobil", 2))
        push { editor(d) }
        editing = true
    }

    private fun EditText.onText(f: (String) -> Unit) = addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) = f(s.toString())
    })

    private fun line(v: View, i: Int, n: Int): View = FrameLayout(context).apply {
        background = Shape(c.gl, c.st, 26f, i > 0, i < n - 1)
        if (i > 0) put(View(context).apply { setBackgroundColor(c.hair) }, MATCH, 1, l = 1, r = 1)
        put(v, MATCH, 56, l = 16, r = 16)
    }

    private fun editor(d: Draft): View {
        val names = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        return scroll {
            add(row(context) {
                add(pill(context, "Abbrechen", 16.5f, side = 16) { back() }, WRAP, 44)
                add(View(context), 0, 1, 1f)
                add(pill(context, "Fertig", 16.5f, fill = c.ac, stroke = 0, color = c.aci, w = 500, side = 20) {
                    if ((d.first + d.last + d.firm).isBlank()) message("Name fehlt", "Gib einen Vornamen, Nachnamen oder eine Firma ein.")
                    else {
                        // Eigene Liste: die Felder auf dem Bildschirm zeigen noch auf die alte.
                        d.numbers = d.numbers.filter { plain(it.number).isNotEmpty() }.toMutableList()
                        editing = false
                        h.save(d)
                        back()
                    }
                }, WRAP, 44)
            }, MATCH)
            add(text(context, if (d.contact == null) "Neuer Kontakt" else "Bearbeiten", 35f, w = 500), MATCH, t = 20, b = 20)
            val pic = FrameLayout(context)
            fun drawPic() {
                pic.removeAllViews()
                val ph = d.photo
                if (ph != null) pic.put(Avatar(context, 104f, 40f).set(Person("", "", photo = ph)), 104, 104)
                else {
                    pic.background = Shape(c.gl, c.st, PILL)
                    val ic = Icon(context, I.user, 46f, c.mut)
                    pic.put(ic, WRAP, WRAP, Gravity.CENTER)
                }
            }
            drawPic()
            val pick = { h.hideKeyboard(this); h.pickPhoto { d.photo = it; d.photoNew = true; pic.background = null; drawPic() } }
            pic.tap("Foto wählen") { pick() }
            add(pic, 104, 104, g = Gravity.CENTER_HORIZONTAL)
            add(pill(context, "Foto wählen", 15f, fill = 0, stroke = 0, color = c.act, w = 500) { pick() }, WRAP, 44, g = Gravity.CENTER_HORIZONTAL, t = 4, b = 14)
            add(line(field(context, "Vorname", d.first, names).apply { onText { d.first = it } }, 0, 3), MATCH, 56)
            add(line(field(context, "Nachname", d.last, names).apply { onText { d.last = it } }, 1, 3), MATCH, 56)
            add(line(field(context, "Firma", d.firm, names).apply { onText { d.firm = it } }, 2, 3), MATCH, 56, b = 16)
            val box = col(context)
            fun drawNums(focus: Boolean) {
                box.removeAllViews()
                val n = d.numbers.size + 1
                for (i in d.numbers.indices) {
                    var type: TextView? = null
                    val r = row(context) {
                        val t = text(context, d.numbers[i].label, 17f, c.act)
                        t.gravity = Gravity.CENTER_VERTICAL
                        t.minWidth = dp(64)
                        type = t
                        t.tap("Art der Nummer: ${d.numbers[i].label}", false) {
                            val o = listOf("Mobil" to 2, "Privat" to 1, "Arbeit" to 3)
                            val nx = o[(o.indexOfFirst { it.second == d.numbers[i].type } + 1) % 3]
                            d.numbers[i] = d.numbers[i].copy(label = nx.first, type = nx.second)
                            type?.text = nx.first
                        }
                        add(t, WRAP, MATCH, r = 14)
                        val e = field(context, "Nummer", d.numbers[i].number, InputType.TYPE_CLASS_PHONE)
                        e.onText { d.numbers[i] = d.numbers[i].copy(number = it) }
                        add(e, 0, MATCH, 1f)
                        if (d.numbers.size > 1) add(iconBtn(context, I.minus, 44, 20f, "Nummer entfernen", 0, 0, c.not) { d.numbers.removeAt(i); drawNums(false) }, 44, 44)
                        if (focus && i == d.numbers.size - 1) h.showKeyboard(e)
                    }
                    box.add(line(r, i, n), MATCH, 56)
                }
                val more = FrameLayout(context)
                more.background = tapShape(c.gl, c.st, 26f, true, false)
                more.put(View(context).apply { setBackgroundColor(c.hair) }, MATCH, 1, l = 1, r = 1)
                more.put(row(context) {
                    add(Icon(context, I.plus, 20f, c.act), r = 10)
                    add(text(context, "Weitere Nummer", 17f, c.act))
                }, MATCH, 56, l = 16, r = 16)
                more.tap("Weitere Nummer", false) { d.numbers.add(Num("", "Mobil", 2)); drawNums(true) }
                box.add(more, MATCH, 56)
            }
            drawNums(false)
            add(box, MATCH, b = 16)
            add(line(field(context, "Notiz", d.note, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).apply { onText { d.note = it } }, 0, 1), MATCH, 56)
            val k = d.contact
            if (k != null) add(rows(context, listOf(Item("Kontakt löschen", color = c.not) {
                ask("${k.person.name} löschen?", "Der Kontakt wird vom Handy gelöscht. Das geht nicht rückgängig.", "Löschen") { editing = false; h.delete(k); home() }
            })), MATCH, t = 16)
        }
    }

    /* ---------- Einstellungen ---------- */

    private fun cap(s: String) = text(context, s, 15f, c.mut, 500).apply { pad(12, 0, 12, 0) }

    private fun settings(): View = scroll {
        add(bar(), MATCH)
        add(text(context, "Einstellungen", 35f, w = 500), MATCH, t = 16, b = 20)
        fun choice(title: String, a: String, b: String, k: String) {
            add(cap(title), MATCH, b = 8)
            val f = FrameLayout(context)
            fun draw() {
                f.removeAllViews()
                f.put(segment(context, a, b, h.flag(k, true)) { h.setFlag(k, it); if (k == "notch" && it && !h.notchOn()) askNotch() })
            }
            draw()
            add(f, MATCH, 50, b = 20)
        }
        choice("Anruf kommt rein als", "Pop-up", "Vollbild", "popup")
        choice("Pop-up sitzt", "In der Notch", "Darunter", "notch")
        choice("Am Sperrbildschirm annehmen", "Wischen", "Tippen", "swipe")
        val sw = listOf("Unbekannte lautlos" to "unknown", "Vibrieren beim Verbinden" to "buzz", "Blitz bei Anruf" to "flash", "Umdrehen macht lautlos" to "flip")
        for ((i, x) in sw.withIndex()) {
            val s = Switch(context, h.flag(x.second, false))
            val r = FrameLayout(context)
            r.background = tapShape(c.gl, c.st, 26f, i > 0, i < sw.size - 1)
            if (i > 0) r.put(View(context).apply { setBackgroundColor(c.hair) }, MATCH, 1, l = 1, r = 1)
            r.put(row(context) { add(text(context, x.first, 17.5f), 0, WRAP, 1f); add(s, l = 10) }, MATCH, 58, l = 16, r = 14)
            fun say() { r.contentDescription = "${x.first}, ${if (s.on) "ein" else "aus"}" }
            r.tap(null, false) { s.on = !s.on; h.setFlag(x.second, s.on); say() }
            say()
            add(r, MATCH, 58, b = if (i == sw.size - 1) 20 else 0)
        }
        val m = h.remindMinutes()
        val open = h.setup().count { !it.done && !it.optional }
        add(rows(context, listOf(
            Item("Schnellantworten", value = h.quick().size.toString()) { push { quickEdit() } },
            Item("Erinnern nach", value = span(m)) { remindSheet() },
            Item("Gesperrte Nummern", value = h.blocked().size.toString()) { push { blockedList() } },
            Item("Einrichtung", value = if (open == 0) "Fertig" else "$open offen") { push { setup() } },
            Item("App-Symbol", value = h.iconNames[h.icon()]) { push { iconPage() } },
            Item("Testanruf") { testSheet() }
        ), chevron = true), MATCH, b = 20)
        val state = text(context, "", 15f, c.act, 500)
        val up = FrameLayout(context)
        up.background = tapShape(c.gl, c.st, 26f)
        up.put(row(context) {
            add(col(context) {
                add(text(context, "Nach Updates suchen", 17.5f), MATCH)
                add(text(context, "Version ${h.version}", 14.5f, c.mut), MATCH, t = 2)
            }, 0, WRAP, 1f)
            add(state, l = 10)
        }, MATCH, 64, l = 16, r = 16)
        up.tap("Nach Updates suchen", false) { h.update { state.text = it } }
        add(up, MATCH, 64)
    }

    private fun iconPage(): View = scroll {
        add(bar(), MATCH)
        add(text(context, "App-Symbol", 35f, w = 500), MATCH, t = 16, b = 8)
        add(text(context, "Der Startbildschirm braucht nach dem Wechsel ein paar Sekunden. Liegt das Symbol dort fest, musst du es eventuell neu hinziehen.", 15f, c.mut, lines = 4), MATCH, b = 20)
        val box = col(context)
        fun draw() {
            box.removeAllViews()
            val now = h.icon()
            for ((k, line) in h.iconNames.indices.chunked(3).withIndex()) box.add(row(context, Gravity.TOP) {
                for ((j, i) in line.withIndex()) add(col(context, Gravity.CENTER) {
                    val on = i == now
                    background = tapShape(if (on) c.thick else c.gl, if (on) c.ac else c.st, 26f)
                    val pic = View(context)
                    pic.background = h.iconPicture(i)
                    add(pic, 72, 72)
                    add(text(context, h.iconNames[i], 14.5f, if (on) c.act else c.ink, if (on) 500 else 400, center = true), MATCH, t = 10)
                    tap(if (on) "${h.iconNames[i]}, ausgewählt" else h.iconNames[i]) { if (!on) { h.setIcon(i); draw() } }
                }, 0, 132, 1f, l = if (j == 0) 0 else 10)
            }, MATCH, t = if (k == 0) 0 else 10)
        }
        draw()
        add(box, MATCH)
    }

    private var asking = false

    /** Android hat für diese Erlaubnis kein eigenes Fenster, deshalb erklärt und öffnet die App den Schalter selbst. */
    fun askNotch() {
        if (over.childCount > 0) return
        sheet("Anrufe ganz oben zeigen", col(context) {
            add(say("Damit der Anruf die Statusleiste verdeckt, braucht die App deine Erlaubnis als Bedienungshilfe. Sie liest dabei nichts mit."), MATCH, b = 12)
            add(say("Tippe gleich auf „Telefon: Ganz oben in der Notch“ und schalte es ein."), MATCH, b = 16)
            add(pill(context, "Jetzt erlauben", 17f, fill = c.ac, stroke = 0, color = c.aci, w = 500) { h.notchOpen() }, MATCH, 52, b = 12)
            add(rows(context, listOf(
                Item("Schalter ist grau oder gesperrt", I.info) { h.notchHelp() },
                Item("Nicht mehr fragen", I.block) { h.notchNever(); close() }
            ), true), MATCH)
        })
        asking = true
    }

    /** Nach dem Einschalten schließt sich die Frage von selbst. */
    fun notchDone() { if (asking && over.childCount > 0) close(); asking = false }

    private fun testSheet() = sheet("Testanruf", col(context) {
        add(say("Niemand wird wirklich angerufen. Sperr das Handy in der Zwischenzeit oder öffne eine andere App."), MATCH, b = 14)
        val e = field(context, "", h.testSecs().toString(), InputType.TYPE_CLASS_NUMBER)
        add(row(context) {
            background = Shape(c.inPop, c.inPopSt, 22f)
            pad(16, 0, 16, 0)
            add(text(context, "Klingelt in", 17f, c.mut), r = 12)
            add(e, 0, MATCH, 1f)
            add(text(context, "Sek.", 15f, c.mut), l = 8)
        }, MATCH, 56, b = 10)
        fun go(kind: Int) {
            val s = (e.text.toString().toIntOrNull() ?: 0).coerceIn(0, 3600)
            close()
            h.test(kind, s)
        }
        for ((k, pair) in TestCall.kinds.withIndex().chunked(2).withIndex()) add(row(context) {
            for ((j, it) in pair.withIndex()) add(col(context, Gravity.CENTER_VERTICAL) {
                pad(14, 0, 10, 0)
                background = tapShape(c.inPop, c.inPopSt, 22f)
                add(text(context, it.value.first, 16f, w = 500), MATCH)
                add(text(context, it.value.second.name, 14f, c.mut), MATCH, t = 3)
                tap("Testanruf: ${it.value.first}", false) { go(it.index) }
            }, 0, 60, 1f, l = if (j == 0) 0 else 8)
        }, MATCH, t = if (k == 0) 0 else 8)
        val r = Math.round(Ui.cornerTop)
        add(text(context, if (r > 0) "Erkannte Ecken dieses Handys: $r dp oben, ${Math.round(Ui.cornerBottom)} dp unten" else "Dieses Handy meldet keine runden Ecken", 13f, c.mut, center = true, lines = 2), MATCH, t = 12)
    })

    private fun span(m: Int) = if (m >= 60 && m % 60 == 0) "${m / 60} Std." else if (m > 60) "${m / 60} Std. ${m % 60} Min." else "$m Min."

    private fun remindSheet() = sheet("Erinnern nach", col(context) {
        val e0 = h.remindMinutes()
        val hh = field(context, "Std.", if (e0 >= 60) (e0 / 60).toString() else "", InputType.TYPE_CLASS_NUMBER)
        val mm = field(context, "Min.", if (e0 % 60 > 0 || e0 == 0) (e0 % 60).toString() else "", InputType.TYPE_CLASS_NUMBER)
        fun box(e: EditText, s: String) = row(context) {
            background = Shape(c.inPop, c.inPopSt, 22f)
            pad(16, 0, 16, 0)
            e.hint = ""
            add(e, 0, MATCH, 1f)
            add(text(context, s, 15f, c.mut), l = 8)
        }
        add(row(context) {
            add(box(hh, "Std."), 0, 56, 1f)
            add(box(mm, "Min."), 0, 56, 1f, l = 8)
        }, MATCH, b = 12)
        add(pill(context, "Sichern", 17f, fill = c.ac, stroke = 0, color = c.aci, w = 500) {
            val v = (hh.text.toString().toIntOrNull() ?: 0).coerceAtMost(999) * 60 + (mm.text.toString().toIntOrNull() ?: 0).coerceAtMost(9999)
            if (v > 0) h.setRemindMinutes(v)
            close()
            show(stack.lastOrNull()?.invoke() ?: tabs())
        }, MATCH, 52)
    })

    private fun quickEdit(): View {
        val l = h.quick().toMutableList()
        editing = true
        return scroll {
            add(bar { h.setQuick(l.map { it.trim() }.filter { it.isNotEmpty() }); back() }, MATCH)
            add(text(context, "Schnellantworten", 35f, w = 500), MATCH, t = 16, b = 8)
            add(text(context, "Damit lehnst du einen Anruf ab und schickst gleich eine SMS.", 15f, c.mut, lines = 3), MATCH, b = 20)
            val box = col(context)
            fun draw(focus: Boolean) {
                box.removeAllViews()
                for (i in l.indices) box.add(line(row(context) {
                    val e = field(context, "Antwort", l[i], InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
                    e.onText { l[i] = it; h.setQuick(l.map { s -> s.trim() }.filter { s -> s.isNotEmpty() }) }
                    add(e, 0, MATCH, 1f)
                    add(iconBtn(context, I.minus, 44, 20f, "Antwort entfernen", 0, 0, c.not) {
                        l.removeAt(i)
                        h.setQuick(l.map { s -> s.trim() }.filter { s -> s.isNotEmpty() })
                        draw(false)
                    }, 44, 44)
                    if (focus && i == l.size - 1) h.showKeyboard(e)
                }, i, l.size + 1), MATCH, 56)
                val more = FrameLayout(context)
                more.background = tapShape(c.gl, c.st, 26f, l.isNotEmpty(), false)
                if (l.isNotEmpty()) more.put(View(context).apply { setBackgroundColor(c.hair) }, MATCH, 1, l = 1, r = 1)
                more.put(row(context) {
                    add(Icon(context, I.plus, 20f, c.act), r = 10)
                    add(text(context, "Neue Antwort", 17f, c.act))
                }, MATCH, 56, l = 16, r = 16)
                more.tap("Neue Antwort", false) { l.add(""); draw(true) }
                box.add(more, MATCH, 56)
            }
            draw(false)
            add(box, MATCH)
        }
    }

    private fun blockedList(): View = scroll {
        add(bar(), MATCH)
        add(text(context, "Gesperrte Nummern", 35f, w = 500), MATCH, t = 16, b = 20)
        val l = h.blocked()
        if (l.isEmpty()) add(text(context, "Keine Nummer ist gesperrt.", 17f, c.mut), MATCH, l = 4)
        else add(rows(context, l.map { n ->
            val who = h.contacts.firstOrNull { k -> k.numbers.any { numKey(it.number) == numKey(n) } }?.person?.name
            Item(who ?: n, value = "Freigeben", sub = if (who != null) n else "") {
                ask("${who ?: n} freigeben?", "Anrufe von dieser Nummer kommen wieder durch.", "Freigeben") { h.block(n, false); show(topPage()) }
            }
        }), MATCH)
    }

    private fun setup(): View = scroll {
        add(bar(), MATCH)
        add(text(context, "Einrichtung", 35f, w = 500), MATCH, t = 16, b = 8)
        add(text(context, "Damit Anrufe über diese App laufen und das Pop-up überall erscheint.", 15f, c.mut, lines = 3), MATCH, b = 20)
        val steps = h.setup()
        for ((i, s) in steps.withIndex()) {
            val r = FrameLayout(context)
            r.background = if (s.done) Shape(c.gl, c.st, 26f, i > 0, i < steps.size - 1) else tapShape(c.gl, c.st, 26f, i > 0, i < steps.size - 1)
            if (i > 0) r.put(View(context).apply { setBackgroundColor(c.hair) }, MATCH, 1, l = 1, r = 1)
            r.put(row(context) {
                pad(16, 14, 14, 14)
                add(col(context) {
                    add(text(context, s.title, 17f, w = 500, lines = 2), MATCH)
                    add(text(context, s.sub, 14.5f, c.mut, lines = 6), MATCH, t = 3)
                }, 0, WRAP, 1f)
                if (s.done) add(Icon(context, I.check, 24f, c.okt), l = 12, r = 6)
                else add(text(context, "Erlauben", 15f, c.aci, 500, center = true).apply { background = Shape(c.ac, 0, PILL); pad(14, 0, 14, 0) }, WRAP, 36, l = 12)
            }, MATCH, WRAP)
            if (!s.done) r.tap(null, false, s.go)
            add(r, MATCH)
        }
        if (steps.any { !it.done }) add(text(context, "Sagt Android „Eingeschränkte Einstellung“ oder „Zugriff verweigert“? Dann öffne in den Einstellungen „Apps“ und dort „Telefon“, tippe oben rechts auf die drei Punkte und wähle „Eingeschränkte Einstellungen zulassen“. Danach geht es hier weiter.", 14f, c.mut, lines = 12), MATCH, l = 12, t = 16, r = 12)
    }

    /* ---------- Menüs ---------- */

    private fun close() {
        if (over.childCount == 0) return
        h.hideKeyboard(over)
        // Menü gleitet nach unten weg. Bis dahin liegt es in einer eigenen Ebene und nimmt keine Tipps mehr an.
        val scrim = over.getChildAt(0)
        val box = over.getChildAt(1)
        over.removeAllViews()
        if (scrim != null && box != null) {
            val away = object : FrameLayout(context), Pane { override val back: Bitmap? get() = null }
            away.clipToPadding = false
            away.setPadding(0, top0, 0, bot0)
            away.put(scrim)
            (scrim.layoutParams as LayoutParams).setMargins(0, -top0, 0, -bot0)
            away.put(box, MATCH, WRAP, Gravity.BOTTOM, 12, 12, 12, 12)
            away.off()
            addView(away, LayoutParams(MATCH, MATCH, 0))
            scrim.animate().alpha(0f).setDuration(220).start()
            box.animate().translationY(box.height + px(40f)).setDuration(260).setInterpolator(ease).withEndAction { removeView(away) }.start()
        }
        over.isClickable = false
        asking = false
    }

    private fun sheet(title: String, body: View) {
        h.hideKeyboard(this)
        over.removeAllViews()
        over.clipToPadding = false
        val scrim = View(context)
        scrim.setBackgroundColor(0x66000000)
        over.put(scrim)
        (scrim.layoutParams as LayoutParams).setMargins(0, -top0, 0, -bot0)
        scrim.tap("Schließen", false) { close() }
        val box = panel(context, title, body) { listOf(waves, page) }
        over.put(box, MATCH, WRAP, Gravity.BOTTOM, 12, 12, 12, 12)
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(250).start()
        box.translationY = px(420f)
        box.animate().translationY(0f).setDuration(450).setInterpolator(ease).start()
    }

    private fun menu(title: String, items: List<Item>) = sheet(title, rows(context, items, true))

    private fun say(s: String) = text(context, s, 17f, lines = 6).apply { pad(4, 0, 4, 0) }

    private fun message(title: String, s: String) = sheet(title, col(context) {
        add(say(s), MATCH, b = 18)
        add(pill(context, "OK", 17f, fill = c.ac, stroke = 0, color = c.aci, w = 500) { close() }, MATCH, 52)
    })

    private fun ask(title: String, s: String, yes: String, go: () -> Unit) = sheet(title, col(context) {
        add(say(s), MATCH, b = 18)
        add(row(context) {
            add(pill(context, "Abbrechen", 17f, fill = c.inPop, stroke = c.inPopSt) { close() }, 0, 52, 1f)
            add(pill(context, yes, 17f, fill = if (yes == "Freigeben") c.ac else c.no, stroke = 0, color = if (yes == "Freigeben") c.aci else c.white, w = 500) { close(); go() }, 0, 52, 1f, l = 8)
        }, MATCH)
    })

    private fun noteSheet(p: Person, number: String) = sheet("Notiz zu ${p.name}", col(context) {
        val e = field(context, "Schreib etwas auf …", h.note(number), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 5)
        e.background = Shape(c.inPop, c.inPopSt, 22f)
        e.pad(16, 14, 16, 14)
        add(e, MATCH, 128, b = 12)
        add(pill(context, "Sichern", 17f, fill = c.ac, stroke = 0, color = c.aci, w = 500) { h.setNote(number, e.text.toString().trim()); close(); refresh() }, MATCH, 52)
    })

    private companion object { const val NAV = 74 }
}

/** Nummer lesbar gruppieren, ohne beim Wählen etwas zu verändern. */
fun pretty(n: String): String {
    if (n.isEmpty() || n.any { it == '*' || it == '#' } || n.lastIndexOf('+') > 0) return n
    val head = when {
        n.startsWith("+") -> minOf(3, n.length)
        n.startsWith("00") -> minOf(4, n.length)
        n.startsWith("0") -> minOf(4, n.length)
        else -> 0
    }
    val rest = n.drop(head)
    val parts = ArrayList<String>()
    if (head > 0) parts.add(n.take(head))
    if (rest.isNotEmpty()) parts.add(rest.take(3))
    if (rest.length > 3) parts.addAll(rest.drop(3).chunked(if (rest.length > 9) 4 else 2))
    return parts.joinToString(" ")
}
