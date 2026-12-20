package com.mascota.asistente.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import com.mascota.asistente.data.SettingsStore
import com.mascota.asistente.render.ForceGuiLayer
import com.mascota.asistente.render.MascotBubble
import com.mascota.forcegui.ForceGuiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Dos ventanas TYPE_APPLICATION_OVERLAY:
 *  1) Ventana de la mascota (pequeña, recibe gestos con coordenadas raw).
 *  2) Ventana de tarjeta/toast (solo existe mientras hay algo que mostrar; se ancla arriba o abajo de
 *     la mascota según en qué mitad de la pantalla esté). Así nunca tapa toda la app que hay debajo.
 *
 * Todo el contenido visible sale de [state] (Force GUI); este controlador no dibuja nada por su cuenta.
 */
class OverlayController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val state: StateFlow<ForceGuiState>,
    private val settings: SettingsStore,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onPttPress()
        fun onPttRelease(cancelled: Boolean)
        fun onTogglePause()
        fun onDismissCard()
        fun onOpenLink(url: String)
    }

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private val owner = OverlayLifecycleOwner()
    private val collapsed = MutableStateFlow(false)

    private var mascotRoot: View? = null
    private var cardView: View? = null
    private var mascotParams: WindowManager.LayoutParams? = null
    private var cardParams: WindowManager.LayoutParams? = null
    private var posX = 0f
    private var posY = 0f
    private var watchJob: Job? = null

    private fun dp(v: Int) = (v * density).roundToInt()
    private fun sizePx() = dp(if (collapsed.value) COLLAPSED_DP else EXPANDED_DP)

    // ------------------------------------------------------------------ mostrar / ocultar

    suspend fun show() {
        val s = settings.current()
        val (w, h) = screenSize()
        posX = if (s.mascotX >= 0) s.mascotX.toFloat() else (w - dp(EXPANDED_DP) - dp(8)).toFloat()
        posY = if (s.mascotY >= 0) s.mascotY.toFloat() else h * 0.55f
        clamp()

        owner.create()
        owner.resume()

        val params = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = posX.roundToInt()
            y = posY.roundToInt()
        }
        val root = TouchRoot(context)
        val compose = ComposeView(context).apply {
            setContent { OverlayTheme { MascotHost() } }
        }
        root.addView(compose)
        root.setOnTouchListener(MascotTouchHandler(context, gestures))
        owner.attachTo(root)
        wm.addView(root, params)
        mascotRoot = root
        mascotParams = params

        // La ventana de tarjeta aparece/desaparece según haya card o toast.
        watchJob = scope.launch {
            state.map { it.card != null || it.toast != null }.distinctUntilChanged().collect { visible ->
                if (visible) showCardWindow() else hideCardWindow()
            }
        }
        scope.launch { collapsed.collect { applyMascotLayout() } }
    }

    fun hide() {
        watchJob?.cancel()
        hideCardWindow()
        mascotRoot?.let { runCatching { wm.removeView(it) } }
        mascotRoot = null
        owner.destroy()
    }

    /** Rotación / cambio de pantalla. */
    fun onScreenChanged() {
        clamp()
        applyMascotLayout()
    }

    // ------------------------------------------------------------------ gestos

    private val gestures = object : MascotTouchHandler.Listener {
        override fun onTap() {
            // Con tarjeta visible, tocar la mascota la cierra; si no, colapsa/expande.
            val s = state.value
            if (s.card != null || s.toast != null) callbacks.onDismissCard() else collapsed.value = !collapsed.value
        }

        override fun onDoubleTap() = callbacks.onTogglePause()

        override fun onDrag(dx: Float, dy: Float) {
            posX += dx
            posY += dy
            clamp()
            applyMascotLayout()
        }

        override fun onDragEnd() = snapToEdge()
        override fun onLongPressStart() = callbacks.onPttPress()
        override fun onLongPressEnd(cancelled: Boolean) = callbacks.onPttRelease(cancelled)
    }

    private fun snapToEdge() {
        val (w, _) = screenSize()
        val size = sizePx()
        val target = if (posX + size / 2f < w / 2f) dp(4).toFloat() else (w - size - dp(4)).toFloat()
        ValueAnimator.ofFloat(posX, target).apply {
            duration = 180
            addUpdateListener {
                posX = it.animatedValue as Float
                applyMascotLayout()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) = persistPosition()
            })
            start()
        }
    }

    private fun persistPosition() {
        val x = posX.roundToInt()
        val y = posY.roundToInt()
        scope.launch { settings.update { it.copy(mascotX = x, mascotY = y) } }
    }

    // ------------------------------------------------------------------ layout

    private fun clamp() {
        val (w, h) = screenSize()
        val size = sizePx()
        posX = posX.coerceIn(0f, (w - size).coerceAtLeast(0).toFloat())
        posY = posY.coerceIn(0f, (h - size).coerceAtLeast(0).toFloat())
    }

    private fun applyMascotLayout() {
        val p = mascotParams ?: return
        val v = mascotRoot ?: return
        clamp()
        p.x = posX.roundToInt()
        p.y = posY.roundToInt()
        if (v.isAttachedToWindow) wm.updateViewLayout(v, p)
        updateCardLayout()
    }

    private fun showCardWindow() {
        if (cardView != null) return
        val params = overlayParams(dp(CARD_WIDTH_DP), WindowManager.LayoutParams.WRAP_CONTENT)
        val view = ComposeView(context).apply {
            setContent {
                OverlayTheme {
                    val s by state.collectAsState()
                    ForceGuiLayer(s, onDismissCard = callbacks::onDismissCard, onOpenLink = callbacks::onOpenLink)
                }
            }
        }
        owner.attachTo(view)
        cardParams = params
        cardView = view
        updateCardLayout(addIfNeeded = true)
    }

    private fun hideCardWindow() {
        cardView?.let { runCatching { wm.removeView(it) } }
        cardView = null
        cardParams = null
    }

    private fun updateCardLayout(addIfNeeded: Boolean = false) {
        val p = cardParams ?: return
        val v = cardView ?: return
        val (w, h) = screenSize()
        val size = sizePx()
        val margin = dp(8)
        val gap = dp(4)
        val cardW = min(w - 2 * margin, dp(CARD_WIDTH_DP))
        p.width = cardW
        val centerX = posX + size / 2f
        p.x = (centerX - cardW / 2f).roundToInt().coerceIn(margin, (w - cardW - margin).coerceAtLeast(margin))
        val mascotInTopHalf = posY + size / 2f < h / 2f
        if (mascotInTopHalf) {
            p.gravity = Gravity.TOP or Gravity.START
            p.y = (posY + size + gap).roundToInt()
        } else {
            p.gravity = Gravity.BOTTOM or Gravity.START
            p.y = (h - posY + gap).roundToInt()
        }
        if (addIfNeeded && !v.isAttachedToWindow) wm.addView(v, p) else if (v.isAttachedToWindow) wm.updateViewLayout(v, p)
    }

    private fun overlayParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width, height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    )

    @Suppress("DEPRECATION")
    private fun screenSize(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= 30) {
            wm.currentWindowMetrics.bounds.let { it.width() to it.height() }
        } else {
            val dm = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }

    // ------------------------------------------------------------------ composables

    @Composable
    private fun MascotHost() {
        val s by state.collectAsState()
        val c by collapsed.collectAsState()
        MascotBubble(sprite = s.sprite, emotion = s.emotion, micPaused = s.micPaused, collapsed = c)
    }

    @Composable
    private fun OverlayTheme(content: @Composable () -> Unit) =
        MaterialTheme(colorScheme = lightColorScheme(), content = content)

    /** Intercepta todos los toques: los gestos se resuelven en MascotTouchHandler. */
    private class TouchRoot(context: Context) : FrameLayout(context) {
        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true
        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }

    private companion object {
        const val EXPANDED_DP = 96
        const val COLLAPSED_DP = 56
        const val CARD_WIDTH_DP = 320
    }
}
