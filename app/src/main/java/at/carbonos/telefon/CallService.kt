package at.carbonos.telefon

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.os.PowerManager
import android.os.Vibrator
import android.provider.Settings
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.DisconnectCause
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.view.Display
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.Toast
import kotlin.math.abs

/** Wird vom System gestartet, sobald ein Anruf läuft. */
class CallService : InCallService() {
    private var pop: PopView? = null
    private var popWm: WindowManager? = null
    /** Hat Android die Statusleiste trotz Bitte nicht ausgeblendet? */
    private var barStays = false
    private var hiding = false
    private var near: PowerManager.WakeLock? = null
    private var flashing = false
    private var flat = false
    private var sensing = false
    private var wasRinging = false
    private val keyguard get() = getSystemService(KeyguardManager::class.java)
    private val power get() = getSystemService(PowerManager::class.java)
    private val nm get() = getSystemService(NotificationManager::class.java)

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // Beim Sperren liegt das Pop-up unter dem Sperrbildschirm – deshalb ins Vollbild wechseln.
            if (Hub.calls.isNotEmpty() && Hub.form != Form.FULL) full()
        }
    }

    private val cb = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (state == Call.STATE_ACTIVE) {
                if (!Hub.talked || call.details.connectTimeMillis > System.currentTimeMillis() - 1500) buzz()
                Hub.talked = true
            }
            if (state == Call.STATE_DIALING) Hub.talked = true
            refresh()
        }
        override fun onDetailsChanged(call: Call, details: Call.Details) { Hub.details(this@CallService, call); refresh() }
        override fun onPostDialWait(call: Call, rest: String) {
            Hub.wait = call to rest
            full()
            refresh()
        }
        override fun onConferenceableCallsChanged(call: Call, l: List<Call>) = refresh()
        override fun onParentChanged(call: Call, parent: Call?) = refresh()
        override fun onChildrenChanged(call: Call, children: List<Call>) = refresh()
    }

    private val tick = object : Runnable {
        override fun run() {
            pop?.tick()
            Hub.main.postDelayed(this, 500)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Ui.setup(this)
        Hub.svc = this
        nm.createNotificationChannel(NotificationChannel("ring", "Eingehende Anrufe", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) })
        nm.createNotificationChannel(NotificationChannel("call", "Laufendes Gespräch", NotificationManager.IMPORTANCE_LOW))
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF))
        if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
            near = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "carbon:telefon").apply { setReferenceCounted(false) }
    }

    override fun onDestroy() {
        Hub.calls.clear()
        hidePop()
        stopRingExtras()
        near(false)
        nm.cancel(1)
        nm.cancel(2)
        unregisterReceiver(screen)
        Hub.main.removeCallbacks(tick)
        Hub.main.removeCallbacks(check)
        if (Hub.svc === this) Hub.svc = null
        Hub.changed()
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        if (TestCall.foreign(call)) return
        Ui.setup(this)
        val first = Hub.calls.isEmpty()
        val ring = Hub.state(call) == Call.STATE_RINGING
        if (first) {
            before = null
            Hub.talked = !ring
            Hub.sheet = ""
            Hub.form = Form.NONE
        }
        Hub.audio = callAudioState
        Hub.add(this, call)
        call.registerCallback(cb)
        if (ring && first && !locked() && overlayOk() && Prefs.flag("popup", true)) Hub.form = Form.POP
        else if (call.parent == null) full()
        refresh()
    }

    override fun onCallRemoved(call: Call) {
        if (call !in Hub.calls) return
        call.unregisterCallback(cb)
        why(call)
        Hub.remove(call)
        refresh()
    }

    /** Kam der Anruf nicht zustande, sagt die App warum, statt einfach zu verschwinden. */
    private fun why(call: Call) {
        val c = call.details?.disconnectCause ?: return
        if (c.code != DisconnectCause.ERROR && c.code != DisconnectCause.BUSY && c.code != DisconnectCause.RESTRICTED) return
        val s = listOf(c.description, c.label).firstOrNull { !it.isNullOrBlank() }?.toString()
            ?: if (c.code == DisconnectCause.BUSY) "Besetzt" else "Anruf nicht möglich"
        Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        Hub.audio = audioState
        refresh()
    }

    /** Vom System: laufenden Anruf nach vorne holen. */
    override fun onBringToForeground(showDialpad: Boolean) {
        if (showDialpad) Hub.sheet = "keys"
        full()
    }

    override fun onSilenceRinger() = stopRingExtras()

    private fun refresh() {
        update()
        Hub.changed()
    }

    /* ---------- Darstellung ---------- */

    fun locked() = keyguard.isKeyguardLocked || !power.isInteractive
    fun overlayOk() = Settings.canDrawOverlays(this)

    /** Kamera-Ausschnitt oben in der Mitte. null = kein passender Ausschnitt oder ausgeschaltet. */
    private fun notch(): Notch? {
        if (!Prefs.flag("notch", true)) return null
        val w = resources.displayMetrics.widthPixels
        if (w > resources.displayMetrics.heightPixels) return null
        val cut = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.cutout
        val rect = cut?.boundingRectTop ?: Rect()
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        val bar = maxOf(cut?.safeInsetTop ?: 0, if (id != 0) resources.getDimensionPixelSize(id) else 0)
        fun d(v: Float) = (v / Ui.d + 0.5f).toInt()
        val width = d(w.toFloat())
        // Auf breiten Bildschirmen liegt das Pop-up nicht in der Ecke, dann gilt die normale Rundung.
        val r = if (width <= 460) Ui.nested(Ui.cornerTop, Notch.GAP.toFloat(), 40f) else 40f
        // Die genaue Form der Kamera. Das Rechteck reicht oft bis zur Oberkante und ist nur eine grobe Angabe.
        val b = RectF()
        cut?.cutoutPath?.computeBounds(b, true)
        if (b.isEmpty || b.top > bar || b.width() > w * 0.6f) b.set(rect)
        val touch = NotchService.on != null
        val dot = dotRoom(w)
        // Keine Kamera oder ganz in der Ecke: trotzdem ganz oben, Inhalt darunter.
        if (b.isEmpty || abs(b.centerX() - w / 2f) > w / 4f) return Notch(d(bar.toFloat()), 200, d(bar / 2f), touch, width / 2, r, dot)
        val mid = if (b.top > dp(2)) b.centerY() else bar / 2f
        return Notch(d(bar.toFloat()), d(b.width()).coerceIn(16, 200), d(mid), touch, d(b.centerX()), r, dot)
    }

    /** Wo der Zugriffspunkt (Mikrofon, Kamera, Standort) sitzt, sagt Android selbst. Er lässt sich nicht ausblenden. */
    private fun dotRoom(w: Int): Int {
        val right = try {
            val d = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            createDisplayContext(d).createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)
                .getSystemService(WindowManager::class.java).currentWindowMetrics.windowInsets.privacyIndicatorBounds?.right
        } catch (e: Exception) { null }
        val edge = if (right != null && right > w / 2) ((w - right) / Ui.d).toInt() else 28
        return edge.coerceIn(0, 44) + 16
    }

    /** Ist vom Anruf gerade gar nichts zu sehen, weder Pop-up noch Vollbild? Nur dann gibt es eine Android-Mitteilung. */
    private var stuck = false
    /** War das Vollbild seit der letzten Aufforderung schon offen? */
    private var opened = false
    private val check = Runnable {
        if (!Hub.onScreen && pop == null && Hub.calls.isNotEmpty()) { stuck = true; update() }
    }

    private fun checkSoon() {
        Hub.main.removeCallbacks(check)
        Hub.main.postDelayed(check, 1500)
    }

    fun full() {
        Hub.form = Form.FULL
        hidePop()
        stuck = false
        opened = false
        checkSoon()
        try { startActivity(CallActivity.intent(this)) } catch (e: Exception) { }
        Hub.changed()
    }

    fun pop(f: Form) {
        if (locked() || !overlayOk() || Hub.calls.isEmpty()) return
        Hub.form = f
        update()
        Hub.changed()
    }

    /** Vollbild wurde verlassen (z. B. Startbildschirm): Mini-Leiste zeigen. */
    fun left() {
        // SIM-Auswahl verlassen = doch nicht anrufen.
        if (Hub.vm()?.phase == Phase.SIM && !locked()) { Hub.act(this, A.HANG); return }
        if (Hub.form == Form.FULL && !locked()) pop(if (Hub.ringing != null && Hub.current == null) Form.POP else Form.MINI)
        // Ohne Pop-up (gesperrt oder nicht erlaubt) bleibt sonst kein Weg zurück ins Gespräch.
        if (pop == null) checkSoon()
    }

    fun update() {
        val v = Hub.vm()
        val ringing = v?.phase == Phase.RING
        if (v == null || v.phase == Phase.END) hidePop()
        else if (Hub.form == Form.POP || Hub.form == Form.MINI) {
            if (v.second != null || v.phase == Phase.SIM) full() else showPop(v)
        } else hidePop()
        if (ringing != wasRinging) {
            wasRinging = ringing
            if (ringing) startRingExtras() else stopRingExtras()
        }
        notice(v)
        val ear = Hub.audio?.route == CallAudioState.ROUTE_EARPIECE
        near(v != null && ear && (v.phase == Phase.ACTIVE || v.phase == Phase.DIAL || v.phase == Phase.HOLD))
    }

    private fun near(on: Boolean) {
        val w = near ?: return
        if (on && !w.isHeld) w.acquire(6 * 3600_000L)
        if (!on && w.isHeld) w.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
    }

    private fun showPop(v: CallVm) {
        val mode = when {
            v.phase == Phase.RING -> if (Hub.sheet == "quick") Pop.QUICK else Pop.RING
            Hub.form == Form.MINI -> Pop.MINI
            else -> Pop.CALL
        }
        val screenW = resources.displayMetrics.widthPixels
        // Beim Klingeln übernimmt das Pop-up kurz den Fokus und darf so die Statusleiste ausblenden, ganz ohne Bedienungshilfe.
        // Im Gespräch nicht, sonst könnte man in anderen Apps nichts mehr eintippen.
        fun hides(helper: Boolean, n: Notch?) = n != null && !helper && !barStays && (mode == Pop.RING || mode == Pop.QUICK)
        val calm = LayoutParams.FLAG_NOT_FOCUSABLE
        val w = if (mode == Pop.MINI) LayoutParams.WRAP_CONTENT else minOf(screenW, dp(460))
        var view = pop
        if (view == null) {
            barStays = false
            val n = notch()
            val helper = NotchService.on.takeIf { n != null }
            val wm = (helper ?: this).getSystemService(WindowManager::class.java)
            hiding = hides(helper != null, n)
            view = PopView(this, Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f, if (hiding) n?.copy(touch = true) else n) { a, x -> Hub.act(this, a, x) }
            val p = LayoutParams(w, LayoutParams.WRAP_CONTENT,
                if (helper != null) LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else LayoutParams.TYPE_APPLICATION_OVERLAY,
                (if (hiding) 0 else calm) or LayoutParams.FLAG_NOT_TOUCH_MODAL or LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSLUCENT)
            p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            p.x = shift(n, mode, helper != null)
            p.title = "Anruf"
            if (n != null) {
                p.flags = p.flags or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS
                p.setFitInsetsTypes(0)
                p.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
            view.show(v, mode)
            try { wm.addView(view, p) } catch (e: Exception) {
                full()
                return
            }
            pop = view
            popWm = wm
            if (hiding) hideBar(view)
            Hub.main.removeCallbacks(tick)
            Hub.main.post(tick)
        } else {
            val p = view.layoutParams as LayoutParams
            val helper = p.type == LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            val hide = hides(helper, view.notch)
            view.notch = view.notch?.copy(touch = helper || hide)
            view.show(v, mode)
            val x = shift(view.notch, mode, helper)
            if (p.width != w || p.x != x || hide != hiding) {
                p.width = w
                p.x = x
                p.flags = if (hide) p.flags and calm.inv() else p.flags or calm
                if (!hide && hiding) view.windowInsetsController?.show(WindowInsets.Type.statusBars())
                hiding = hide
                try { popWm?.updateViewLayout(view, p) } catch (e: Exception) { }
                if (hide) hideBar(view)
            }
        }
    }

    /** Die Mini-Leiste sitzt genau mittig um die Kamera, auch wenn die nicht in der Bildschirmmitte ist. */
    private fun shift(n: Notch?, m: Pop, touch: Boolean) = if (n != null && touch && m == Pop.MINI) dp(n.cx) - resources.displayMetrics.widthPixels / 2 else 0

    private fun hideBar(v: PopView) {
        val ask = Runnable {
            v.windowInsetsController?.let {
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(WindowInsets.Type.statusBars())
            }
        }
        v.post(ask)
        // Klappt es nicht, rückt der Inhalt unter die Statusleiste, damit alles antippbar bleibt.
        Hub.main.postDelayed({
            if (pop === v && hiding && v.rootWindowInsets?.isVisible(WindowInsets.Type.statusBars()) == true) { barStays = true; update() }
        }, 700)
    }

    private fun hidePop() {
        val v = pop ?: return
        pop = null
        if (hiding) { hiding = false; v.windowInsetsController?.show(WindowInsets.Type.statusBars()) }
        Hub.main.removeCallbacks(tick)
        val wm = popWm
        popWm = null
        v.leave()
        Hub.main.postDelayed({ try { wm?.removeViewImmediate(v) } catch (e: Exception) { } }, 230)
    }

    /* ---------- Mitteilung ---------- */

    private fun act(a: A) = PendingIntent.getBroadcast(this, a.ordinal, Intent(this, ActionReceiver::class.java).setAction(a.name), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private var shown = ""

    private fun notice(v: CallVm?) {
        if (Hub.onScreen) opened = true
        if (Hub.onScreen || pop != null) stuck = false
        if (v == null || v.phase == Phase.END || !stuck) {
            shown = ""
            nm.cancel(1)
            nm.cancel(2)
            return
        }
        val ring = v.phase == Phase.RING
        val loud = ring && !opened && Hub.form == Form.FULL && locked()
        val k = "${v.p.name}|${v.phase}|${v.since}|$loud"
        if (k == shown) return
        shown = k
        val open = PendingIntent.getActivity(this, 0, CallActivity.intent(this), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = Notification.Builder(this, if (loud) "ring" else "call")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(v.p.name)
            .setContentText(if (v.phase == Phase.ACTIVE) "Laufendes Gespräch" else if (v.phase == Phase.HOLD) "Pausiert" else statusOf(v))
            .setCategory(Notification.CATEGORY_CALL)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(Ui.c.ac)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
        if (v.phase == Phase.ACTIVE && v.since > 0) b.setShowWhen(true).setWhen(v.since).setUsesChronometer(true)
        if (ring) {
            b.addAction(Notification.Action.Builder(null, "Ablehnen", act(A.DECLINE)).build())
            b.addAction(Notification.Action.Builder(null, "Annehmen", act(A.ACCEPT)).build())
            if (loud) b.setFullScreenIntent(open, true)
        } else b.addAction(Notification.Action.Builder(null, "Auflegen", act(A.HANG)).build())
        nm.cancel(if (loud) 1 else 2)
        nm.notify(if (loud) 2 else 1, b.build())
    }

    /* ---------- Ton-Ausgabe und SIM ---------- */

    /** Wo der Ton vor dem Lautsprecher war, z. B. im Auto. Dorthin geht er danach zurück. */
    private var before: Pair<Int, BluetoothDevice?>? = null

    fun speaker() {
        val a = Hub.audio
        if (a?.route != CallAudioState.ROUTE_SPEAKER) {
            before = a?.let { it.route to try { it.activeBluetoothDevice } catch (e: Exception) { null } }
            setAudioRoute(CallAudioState.ROUTE_SPEAKER)
            return
        }
        val b = before
        before = null
        if (b != null && b.first == CallAudioState.ROUTE_BLUETOOTH && a.supportedRouteMask and CallAudioState.ROUTE_BLUETOOTH != 0) {
            val d = b.second
            if (d != null && d in devices()) requestBluetoothAudio(d) else setAudioRoute(CallAudioState.ROUTE_BLUETOOTH)
        } else setAudioRoute(CallAudioState.ROUTE_WIRED_OR_EARPIECE)
    }

    private fun devices(): List<BluetoothDevice> = try { Hub.audio?.supportedBluetoothDevices?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }

    fun routes(): List<Route> {
        val a = Hub.audio ?: return emptyList()
        val m = a.supportedRouteMask
        val out = ArrayList<Route>()
        if (m and CallAudioState.ROUTE_WIRED_HEADSET != 0) out.add(Route(CallAudioState.ROUTE_WIRED_HEADSET, "Kopfhörer", I.head, a.route == CallAudioState.ROUTE_WIRED_HEADSET))
        else if (m and CallAudioState.ROUTE_EARPIECE != 0) out.add(Route(CallAudioState.ROUTE_EARPIECE, "Telefon", I.ear, a.route == CallAudioState.ROUTE_EARPIECE))
        if (m and CallAudioState.ROUTE_SPEAKER != 0) out.add(Route(CallAudioState.ROUTE_SPEAKER, "Lautsprecher", I.spk, a.route == CallAudioState.ROUTE_SPEAKER))
        if (m and CallAudioState.ROUTE_BLUETOOTH != 0) {
            val on = a.route == CallAudioState.ROUTE_BLUETOOTH
            val l = devices()
            if (l.isEmpty() || !has("android.permission.BLUETOOTH_CONNECT")) out.add(Route(CallAudioState.ROUTE_BLUETOOTH, "Bluetooth", I.head, on))
            else l.forEachIndexed { i, d ->
                val name = try { d.name } catch (e: SecurityException) { null } ?: "Bluetooth"
                val car = try { d.bluetoothClass?.deviceClass.let { it == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || it == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE } } catch (e: SecurityException) { false }
                val cur = try { a.activeBluetoothDevice } catch (e: Exception) { null }
                out.add(Route(100 + i, name, if (car) I.car else I.head, on && (cur == null && i == 0 || cur == d)))
            }
        }
        return out
    }

    fun pickRoute(id: Int) {
        if (id >= 100) devices().getOrNull(id - 100)?.let { requestBluetoothAudio(it) } else setAudioRoute(id)
    }

    fun sims(): List<Pair<PhoneAccountHandle, String>> = try {
        val tm = getSystemService(TelecomManager::class.java)
        tm.callCapablePhoneAccounts.mapIndexed { i, h -> h to (tm.getPhoneAccount(h)?.label?.toString()?.ifEmpty { null } ?: "SIM ${i + 1}") }
    } catch (e: SecurityException) { emptyList() }

    /* ---------- Blitz, Umdrehen, Vibrieren ---------- */

    private fun buzz() {
        if (Prefs.flag("buzz", false)) @Suppress("DEPRECATION") getSystemService(Vibrator::class.java).vibrate(60)
    }

    private val blink = object : Runnable {
        var on = false
        override fun run() {
            on = !on
            torch(on)
            Hub.main.postDelayed(this, if (on) 120 else 380)
        }
    }

    private fun torch(on: Boolean) = try {
        val cm = getSystemService(CameraManager::class.java)
        cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }?.let { cm.setTorchMode(it, on) } ?: Unit
    } catch (e: Exception) { }

    private val flip = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val z = e.values[2]
            if (z > -4f) flat = true
            if (flat && z < -8.5f) { flat = false; Hub.silence(this@CallService); stopRingExtras() }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    private fun startRingExtras() {
        // „Unbekannte lautlos“ gilt auch für den Blitz.
        val quiet = Prefs.flag("unknown", false) && Hub.ringing?.let { !TestCall.isTest(it) && !Hub.person(it).known } == true
        if (Prefs.flag("flash", false) && !quiet) { flashing = true; blink.on = false; Hub.main.post(blink) }
        if (Prefs.flag("flip", false)) {
            val sm = getSystemService(SensorManager::class.java)
            sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { flat = false; sensing = true; sm.registerListener(flip, it, SensorManager.SENSOR_DELAY_UI) }
        }
    }

    private fun stopRingExtras() {
        if (flashing) { flashing = false; Hub.main.removeCallbacks(blink); torch(false) }
        if (sensing) { sensing = false; getSystemService(SensorManager::class.java).unregisterListener(flip) }
    }
}
