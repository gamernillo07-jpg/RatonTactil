package com.example.ratontactil

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * Observa los eventos del ratón (Android 14+) y los reenvía como toques simulados.
 * No usa ninguna capa sobre la pantalla, así que no puede bloquear el dispositivo.
 * Clic derecho = botón Atrás.
 */
class MouseTouchService : AccessibilityService() {

    companion object {
        const val PREFS = "prefs"
        const val KEY_ENABLED = "enabled"
        const val KEY_ALWAYS = "always"
        const val HEARTHSTONE = "com.blizzard.wtcg.hearthstone"
        private const val SEG = 40L // ms por segmento de arrastre

        @Volatile
        var instance: MouseTouchService? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastPkg: String? = null
    private var announced = false

    // --- estado del gesto ---
    private var stroke: GestureDescription.StrokeDescription? = null
    private var lastX = 0f
    private var lastY = 0f
    private var targetX = 0f
    private var targetY = 0f
    private var active = false
    private var releasing = false
    private var pend: FloatArray? = null
    private var pendEnded = false
    private var ignoring = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        if (Build.VERSION.SDK_INT >= 34) {
            val info = serviceInfo
            info.motionEventSources = InputDevice.SOURCE_MOUSE
            serviceInfo = info
        }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui" || pkg.contains("inputmethod")) return
        lastPkg = pkg
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    /** Se mantiene para que la pantalla principal pueda llamarla. */
    fun refresh() {}

    private fun shouldAct(): Boolean {
        val p = getSharedPreferences(PREFS, MODE_PRIVATE)
        val enabled = p.getBoolean(KEY_ENABLED, true)
        val always = p.getBoolean(KEY_ALWAYS, false)
        return enabled && (always || lastPkg == HEARTHSTONE)
    }

    override fun onMotionEvent(e: MotionEvent) {
        if (!announced) {
            announced = true
            handler.post {
                Toast.makeText(this, "Ratón detectado ✔", Toast.LENGTH_SHORT).show()
            }
        }
        if (!shouldAct()) return
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if ((e.buttonState and MotionEvent.BUTTON_PRIMARY) == 0) {
                    if ((e.buttonState and MotionEvent.BUTTON_SECONDARY) != 0) {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }
                    ignoring = true
                    return
                }
                ignoring = false
                begin(e.rawX, e.rawY)
            }
            MotionEvent.ACTION_MOVE -> if (!ignoring) move(e.rawX, e.rawY)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!ignoring) end(e.rawX, e.rawY)
                ignoring = false
            }
        }
    }

    // ---------- cadena de gestos continuos ----------

    private fun begin(x: Float, y: Float) {
        if (active) { pend = floatArrayOf(x, y); pendEnded = false; return }
        active = true
        releasing = false
        stroke = null
        lastX = x; lastY = y; targetX = x; targetY = y
        sendSegment()
    }

    private fun move(x: Float, y: Float) {
        if (pend != null) { pend = floatArrayOf(x, y); return }
        if (active && !releasing) { targetX = x; targetY = y }
    }

    private fun end(x: Float, y: Float) {
        if (pend != null) { pend = floatArrayOf(x, y); pendEnded = true; return }
        if (active && !releasing) { targetX = x; targetY = y; releasing = true }
    }

    private fun finish() {
        active = false
        stroke = null
        val p = pend
        if (p != null) {
            val ended = pendEnded
            pend = null
            pendEnded = false
            begin(p[0], p[1])
            if (ended) end(p[0], p[1])
        }
    }

    private fun sendSegment() {
        val path = Path().apply {
            moveTo(lastX, lastY)
            if (targetX != lastX || targetY != lastY) lineTo(targetX, targetY)
        }
        val willContinue = !releasing
        val s = stroke?.continueStroke(path, 0, SEG, willContinue)
            ?: GestureDescription.StrokeDescription(path, 0, SEG, willContinue)
        stroke = s
        lastX = targetX; lastY = targetY
        val isFinal = !willContinue
        val ok = dispatchGesture(
            GestureDescription.Builder().addStroke(s).build(),
            object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    if (isFinal) finish() else sendSegment()
                }
                override fun onCancelled(g: GestureDescription?) {
                    finish()
                }
            },
            handler
        )
        if (!ok) finish()
    }
}
