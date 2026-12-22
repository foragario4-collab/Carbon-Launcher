package at.carbonos.launcher

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Alle Einstellungen des Launchers. Jede Änderung wird sofort gespeichert und neu gezeichnet. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("carbon", Context.MODE_PRIVATE)

    /** 0 = wie System, 1 = Hell, 2 = Dunkel */
    var themeMode: Int by mutableStateOf(sp.getInt("themeMode", 0))
        private set
    var accentLight: Int by mutableStateOf(sp.getInt("accentLight", 0))
        private set
    var accentDark: Int by mutableStateOf(sp.getInt("accentDark", 1))
        private set
    var columns: Int by mutableStateOf(sp.getInt("columns", 4))
        private set
    var dockLabels: Boolean by mutableStateOf(sp.getBoolean("dockLabels", false))
        private set
    /** 0 = Carbon-Stil, 1 = Original-Icons */
    var iconStyle: Int by mutableStateOf(sp.getInt("iconStyle", 0))
        private set
    /** 0 = Carbon-Wellen, 1 = System-Hintergrundbild */
    var wallpaper: Int by mutableStateOf(sp.getInt("wallpaper", 0))
        private set
    /** Welche Carbon-Wellen zuletzt als System-Hintergrund gesetzt wurden ("hell"/"dunkel"). */
    var appliedWallpaper: String by mutableStateOf(sp.getString("appliedWallpaper", "").orEmpty())
        private set
    var home: List<String> by mutableStateOf(readList("home"))
        private set
    var dock: List<String> by mutableStateOf(readList("dock"))
        private set
    var initialized: Boolean by mutableStateOf(sp.getBoolean("initialized", false))
        private set

    private fun readList(key: String): List<String> =
        sp.getString(key, "").orEmpty().split('\n').filter { it.isNotBlank() }

    private fun writeList(key: String, list: List<String>) {
        sp.edit().putString(key, list.joinToString("\n")).apply()
    }

    fun updateThemeMode(v: Int) { themeMode = v; sp.edit().putInt("themeMode", v).apply() }
    fun updateAccent(dark: Boolean, v: Int) {
        if (dark) { accentDark = v; sp.edit().putInt("accentDark", v).apply() }
        else { accentLight = v; sp.edit().putInt("accentLight", v).apply() }
    }
    fun updateColumns(v: Int) { columns = v; sp.edit().putInt("columns", v).apply() }
    fun updateDockLabels(v: Boolean) { dockLabels = v; sp.edit().putBoolean("dockLabels", v).apply() }
    fun updateIconStyle(v: Int) { iconStyle = v; sp.edit().putInt("iconStyle", v).apply() }
    fun updateWallpaper(v: Int) {
        wallpaper = v
        sp.edit().putInt("wallpaper", v).apply()
        if (v != 0) markWallpaperApplied("")
    }
    fun markWallpaperApplied(key: String) { appliedWallpaper = key; sp.edit().putString("appliedWallpaper", key).apply() }

    fun setLayout(newHome: List<String>, newDock: List<String>) {
        home = newHome.distinct()
        dock = newDock.distinct().take(DOCK_SIZE)
        writeList("home", home)
        writeList("dock", dock)
        initialized = true
        sp.edit().putBoolean("initialized", true).apply()
    }

    fun addToHome(key: String) {
        if (key in home) return
        setLayout(home + key, dock - key)
    }

    fun removeFromHome(key: String) = setLayout(home - key, dock)

    /** Gibt false zurück, wenn das Dock schon voll ist. */
    fun addToDock(key: String): Boolean {
        if (key in dock) return true
        if (dock.size >= DOCK_SIZE) return false
        setLayout(home - key, dock + key)
        return true
    }

    fun removeFromDock(key: String) = setLayout(if (key in home) home else home + key, dock - key)

    companion object {
        const val DOCK_SIZE = 4
    }
}
