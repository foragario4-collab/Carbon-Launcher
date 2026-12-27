package at.carbonos.telefon

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable

/** App-Symbol wechseln: jedes Symbol ist ein eigener Eintrag im Manifest, eingeschaltet ist immer einer. */
object AppIcon {
    val names = listOf("Glas Hell", "Glas Dunkel", "Glas Farbe", "Glas Grün", "Schwarz", "Weiß", "Titan", "Linie", "Carbon", "Papier", "Terrakotta", "Pflaume")
    private val pics = intArrayOf(R.mipmap.ic_launcher0, R.mipmap.ic_launcher1, R.mipmap.ic_launcher2, R.mipmap.ic_launcher3, R.mipmap.ic_launcher4, R.mipmap.ic_launcher5, R.mipmap.ic_launcher6, R.mipmap.ic_launcher7, R.mipmap.ic_launcher8, R.mipmap.ic_launcher9, R.mipmap.ic_launcher10, R.mipmap.ic_launcher11)

    private fun part(c: Context, i: Int) = ComponentName(c.packageName, "at.carbonos.telefon.Icon$i")

    fun picture(c: Context, i: Int): Drawable? = c.getDrawable(pics[i])

    fun current(c: Context): Int {
        val pm = c.packageManager
        return names.indices.firstOrNull { pm.getComponentEnabledSetting(part(c, it)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED } ?: 0
    }

    fun set(c: Context, i: Int) {
        val pm = c.packageManager
        // Erst das neue ein, dann die anderen aus, damit nie keines da ist.
        pm.setComponentEnabledSetting(part(c, i), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (k in names.indices) if (k != i) pm.setComponentEnabledSetting(part(c, k), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
    }
}
