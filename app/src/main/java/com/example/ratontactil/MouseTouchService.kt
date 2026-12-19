package com.example.ratontactil

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Pone una capa transparente a pantalla completa que recibe los clics del ratón
 * y los reenvía al juego como gestos táctiles (toque, mantener y arrastrar).
 * Clic derecho = botón Atrás (en Hearthstone cancela acciones).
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
    private lateinit var wm: WindowManager
    private var overlay: View? = null
    private var lastPkg: String? = null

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
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        refresh()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui" || pkg.contains("inputmethod")) return
        lastPkg = pkg
        refresh()
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        hideOverlay()
        instance = null
        return super.onUnbind(intent)
    }

    /** Se llama al cambiar de app o al tocar los ajustes en la pantalla principal. */
    fun refresh() {
        val p = getSharedPreferences(PREFS, MODE_PRIVATE)
        val enabled = p.getBoolean(KEY_ENABLED, true)
        val always = p.getBoolean(KEY_ALWAYS, false)
        if (enabled && (always || lastPkg == HEARTHSTONE)) showOverlay() else hideOverlay()
    }

    private fun showOverlay() {
        if (overlay != null) return
        val v = object : View(this) {
            override fun onTouchEvent(e: MotionEvent): Boolean {
                handleTouch(e)
                return true
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        try {
            wm.addView(v, lp)
            overlay = v
        } catch (_: Exception) {
        }
    }

    private fun hideOverlay() {
        overlay?.let {
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        overlay = null
    }

    private fun handleTouch(e: MotionEvent) {
        val mouse = e.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (mouse && (e.buttonState and MotionEvent.BUTTON_PRIMARY) == 0) {
                    // botón derecho / central: Atrás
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
