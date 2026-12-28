package at.carbonos.telefon

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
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
        wake(Hub.vm()?.phase == Phase.RING)
        edgeToEdge()
        view = FullView(this, { a, x -> Hub.act(this, a, x) }, android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f)
        view.keep = { Hub.keepNote(it) }
        view.setOnApplyWindowInsetsListener { _, i ->
            view.insets(i.systemWindowInsetTop, i.systemWindowInsetBottom)
            i
        }
        setContentView(view)
        Hub.listen(changed)
        render()
    }

    /** Nur beim Klingeln geht der Bildschirm von selbst an und bleibt an. Im Gespräch darf man ihn ausschalten. */
    private var awake: Boolean? = null
    private fun wake(on: Boolean) {
        if (awake == on) return
        awake = on
        setTurnScreenOn(on)
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        render()
    }

    override fun onStart() {
        super.onStart()
        visible = true
        shown = this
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
        // Eine neuere Ansicht ist schon da: deren Zustand nicht anfassen.
        val mine = shown === this
        if (mine) { shown = null; Hub.onScreen = false }
        Hub.main.removeCallbacks(tick)
        if (!isChangingConfigurations) {
            view.draft()?.let { if (Hub.calls.isEmpty()) Hub.keepNote(it) }
            if (Hub.calls.isEmpty()) { if (mine) { Hub.ended = null; Hub.sheet = "" }; finish() }
            else if (mine && !isFinishing) Hub.svc?.left()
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
            // Aufgelegt, aber noch nicht abgemeldet: gleich kommt „Beendet“.
            if (Hub.calls.isNotEmpty()) return
            finishAndRemoveTask()
            return
        }
        if (visible && (Hub.form == Form.POP || Hub.form == Form.MINI)) {
            moveTaskToBack(true)
            return
        }
        wake(v.phase == Phase.RING)
        view.show(v, Hub.sheet)
        Hub.main.removeCallbacks(close)
        if (v.phase == Phase.END) Hub.main.postDelayed(close, 6000)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val v = Hub.vm()
        when {
            Hub.sheet.isNotEmpty() -> Hub.act(this, A.SHEET, "")
            v?.phase == Phase.SIM -> Hub.act(this, A.HANG)
            v == null || v.phase == Phase.END -> Hub.act(this, A.DONE)
            v.canPop && v.second == null -> Hub.act(this, A.POP)
            v.phase != Phase.RING -> moveTaskToBack(true)
        }
    }

    companion object {
        private var shown: CallActivity? = null
        fun intent(c: Context): Intent = Intent(c, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
    }
}
