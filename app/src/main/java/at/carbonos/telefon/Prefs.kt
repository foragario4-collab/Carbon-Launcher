package at.carbonos.telefon

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.RoundedCorner

/** Farben, Schrift und Dichte einmal laden bzw. bei Hell/Dunkel-Wechsel erneuern. */
fun Ui.setup(ctx: Context) {
    val r = ctx.resources
    d = r.displayMetrics.density
    h = r.displayMetrics.heightPixels / d
    w = r.displayMetrics.widthPixels / d
    // Jede Ecke einzeln erfragen, die größere zählt (manche Handys sind unten anders gerundet als oben).
    val screen = ctx.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    fun round(vararg at: Int) = at.maxOf { screen?.getRoundedCorner(it)?.radius ?: 0 } / d
    cornerTop = round(RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT)
    cornerBottom = round(RoundedCorner.POSITION_BOTTOM_LEFT, RoundedCorner.POSITION_BOTTOM_RIGHT)
    val dark = (r.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    if (c.dark != dark) c = Colors(dark)
    if (light === Typeface.DEFAULT) {
        val a = ctx.applicationContext.assets
        light = Typeface.createFromAsset(a, "sans300.ttf")
        reg = Typeface.createFromAsset(a, "sans400.ttf")
        med = Typeface.createFromAsset(a, "sans500.ttf")
    }
}

object Prefs {
    private lateinit var p: SharedPreferences
    fun init(ctx: Context) {
        if (!::p.isInitialized) p = ctx.applicationContext.getSharedPreferences("telefon", Context.MODE_PRIVATE)
    }
    fun flag(k: String, def: Boolean) = p.getBoolean(k, def)
    fun setFlag(k: String, v: Boolean) = p.edit().putBoolean(k, v).apply()
    var remind: Int
        get() = p.getInt("remind", 60)
        set(v) = p.edit().putInt("remind", v).apply()
    var testSecs: Int
        get() = p.getInt("test", 5)
        set(v) = p.edit().putInt("test", v).apply()
    var quick: List<String>
        get() = p.getString("quick", null)?.split('\n')?.filter { it.isNotEmpty() }
            ?: listOf("Ich rufe gleich zurück.", "Kann gerade nicht. Worum geht es?", "Bin im Auto, melde mich später.")
        set(v) = p.edit().putString("quick", v.joinToString("\n") { it.replace('\n', ' ') }).apply()
    fun note(n: String): String = if (n.isEmpty()) "" else p.getString("note_" + numKey(n), "") ?: ""
    fun setNote(n: String, s: String) {
        if (n.isEmpty()) return
        if (s.isEmpty()) p.edit().remove("note_" + numKey(n)).apply() else p.edit().putString("note_" + numKey(n), s).apply()
    }
}
