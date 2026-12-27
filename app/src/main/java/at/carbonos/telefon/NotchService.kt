package at.carbonos.telefon

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Nur dafür da, dass das Pop-up über der Statusleiste liegen und dort angetippt werden darf.
 * Bekommt keine Ereignisse und keinen Zugriff auf Bildschirminhalte (siehe res/xml/notch.xml).
 */
class NotchService : AccessibilityService() {
    override fun onServiceConnected() { on = this }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(i: Intent?): Boolean { on = null; return false }
    override fun onDestroy() { on = null; super.onDestroy() }

    companion object {
        var on: NotchService? = null
            private set
    }
}
