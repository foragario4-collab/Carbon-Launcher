package at.carbonos.telefon

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.view.View
import android.view.WindowManager

@Suppress("DEPRECATION")
fun Activity.edgeToEdge() {
    window.statusBarColor = 0
    window.navigationBarColor = 0
    var f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    if (!Ui.c.dark) f = f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    window.decorView.systemUiVisibility = f
}

/** Anruf im Vollbild, auch über dem Sperrbildschirm. */
class CallActivity : Activity() {
    private lateinit var view: FullView
    private var visible = false
    private val changed = { render() }
    private val close = Runnable { if (Hub.sheet.isEmpty()) Hub.act(this, A.DONE) }
    private val tick = object : Runnable {
        override fun run() {
            view.tick()
            Hub.main.postDelayed(this, 500)
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this)
        Ui.setup(this)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        edgeToEdge()
        view = FullView(this) { a, x -> Hub.act(this, a, x) }
        view.setOnApplyWindowInsetsListener { _, i ->
            view.insets(i.systemWindowInsetTop, i.systemWindowInsetBottom)
            val cam = camera()
            view.camera(cam)
            // Auf dem Schwarz rund um die Kamera braucht die Statusleiste helle Zeichen.
            if (!Ui.c.dark) window.decorView.systemUiVisibility = window.decorView.systemUiVisibility.let {
                if (cam != null) it and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv() else it or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            }
            i
        }
        setContentView(view)
        Hub.listen(changed)
        render()
    }

    /** Wo die Kamera im Bildschirm sitzt. null = keine da oder das Handy liegt quer. */
    private fun camera(): FloatArray? {
        val m = resources.displayMetrics
        if (m.widthPixels > m.heightPixels || isInMultiWindowMode) return null
        val cut = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.cutout ?: return null
        val b = RectF()
        cut.cutoutPath?.computeBounds(b, true)
        if (b.isEmpty || b.top > cut.safeInsetTop) b.set(cut.boundingRectTop)
        // Eine breite Notch gehört zum Rand, dort würde ein runder Verlauf nicht passen.
        if (b.isEmpty || b.width() > px(70f)) return null
        // Reicht die Angabe bis zur Oberkante, ist nur die Breite verlässlich.
        val r = b.width() / 2
        return floatArrayOf(b.centerX(), if (b.top > px(2f)) b.centerY() else maxOf(r, cut.safeInsetTop / 2f), r)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        render()
    }

    override fun onStart() {
        super.onStart()
        visible = true
        Hub.onScreen = true
        if (Hub.calls.isNotEmpty()) {
            Hub.form = Form.FULL
            Hub.svc?.update()
        }
        Hub.main.post(tick)
        render()
    }

    override fun onStop() {
        super.onStop()
        visible = false
        Hub.onScreen = false
        Hub.main.removeCallbacks(tick)
        if (!isChangingConfigurations) {
            if (Hub.calls.isEmpty()) { Hub.ended = null; finish() }
            else Hub.svc?.left()
        }
    }

    override fun onDestroy() {
        Hub.forget(changed)
        Hub.main.removeCallbacks(close)
        super.onDestroy()
    }

    private fun render() {
        if (isFinishing) return
        val v = Hub.vm()
        if (v == null) {
            finishAndRemoveTask()
            return
        }
        if (visible && (Hub.form == Form.POP || Hub.form == Form.MINI)) {
            moveTaskToBack(true)
            return
        }
        view.show(v, Hub.sheet)
        Hub.main.removeCallbacks(close)
        if (v.phase == Phase.END) Hub.main.postDelayed(close, 6000)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val v = Hub.vm()
        when {
            Hub.sheet.isNotEmpty() -> Hub.act(this, A.SHEET, "")
            v == null || v.phase == Phase.END -> Hub.act(this, A.DONE)
            v.canPop && v.phase != Phase.SIM && v.second == null -> Hub.act(this, A.POP)
            v.phase != Phase.RING && v.phase != Phase.SIM -> moveTaskToBack(true)
        }
    }

    companion object {
        fun intent(c: Context): Intent = Intent(c, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
    }
}
