package com.mascota.asistente.overlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * Máquina de gestos sobre coordenadas RAW de pantalla (la ventana se mueve mientras arrastrás,
 * así que las coordenadas locales de la vista saltarían).
 *
 *   DOWN ─ 350 ms sin mover ─▶ long-press  (push-to-talk mientras siga apretado)
 *   DOWN ─ mover > slop ─────▶ drag        (reposicionar)
 *   DOWN ─ UP rápido ────────▶ tap / doble tap
 */
class MascotTouchHandler(
    context: Context,
    private val listener: Listener,
    private val longPressMs: Long = 350L,
) : View.OnTouchListener {

    interface Listener {
        fun onTap()
        fun onDoubleTap()
        fun onDrag(dx: Float, dy: Float)
        fun onDragEnd()
        fun onLongPressStart()
        fun onLongPressEnd(cancelled: Boolean)
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val doubleTapMs = ViewConfiguration.getDoubleTapTimeout().toLong()
    private val handler = Handler(Looper.getMainLooper())

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private var longPressed = false
    private var lastTapAt = 0L
    private var view: View? = null

    private val longPressRunnable = Runnable {
        if (!dragging) {
            longPressed = true
            view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            listener.onLongPressStart()
        }
    }
    private val singleTapRunnable = Runnable {
        lastTapAt = 0L
        listener.onTap()
    }

    override fun onTouch(v: View, e: MotionEvent): Boolean {
        view = v
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY
                lastX = downX; lastY = downY
                dragging = false
                longPressed = false
                handler.postDelayed(longPressRunnable, longPressMs)
            }

            MotionEvent.ACTION_MOVE -> {
                if (longPressed) return true // push-to-talk activo: ignorar movimiento
                if (!dragging && hypot(e.rawX - downX, e.rawY - downY) > slop) {
                    dragging = true
                    handler.removeCallbacks(longPressRunnable)
                    handler.removeCallbacks(singleTapRunnable)
                }
                if (dragging) listener.onDrag(e.rawX - lastX, e.rawY - lastY)
                lastX = e.rawX; lastY = e.rawY
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                when {
                    longPressed -> listener.onLongPressEnd(cancelled = false)
                    dragging -> listener.onDragEnd()
                    else -> {
                        v.performClick()
                        val now = e.eventTime
                        if (lastTapAt != 0L && now - lastTapAt <= doubleTapMs) {
                            handler.removeCallbacks(singleTapRunnable)
                            lastTapAt = 0L
                            listener.onDoubleTap()
                        } else {
                            lastTapAt = now
                            handler.postDelayed(singleTapRunnable, doubleTapMs)
                        }
                    }
                }
                longPressed = false; dragging = false
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                if (longPressed) listener.onLongPressEnd(cancelled = true)
                if (dragging) listener.onDragEnd()
                longPressed = false; dragging = false
            }
        }
        return true
    }
}
