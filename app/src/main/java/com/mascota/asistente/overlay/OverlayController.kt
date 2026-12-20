package com.mascota.asistente.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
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
import com.mascota.forcegui.MascotState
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
 * Dos ventanas TYPE_APPLICATION_OVERLAY con comportamiento tipo Siri:
 *  - En reposo (`IDLE`, sin tarjeta ni toast) la mascota permanece OCULTA (fuera de la pantalla).
 *  - Cuando la llamás o está respondiendo, sube suavemente desde abajo centrada.
 *  - Cuando termina de responder (vuelve a `IDLE` y se cierra la tarjeta/toast), baja y se oculta.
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
    private var slideAnimator: ValueAnimator? = null
    private var mascotVisible = false
    private var watchJob: Job? = null
    private var cardWatchJob: Job? = null
    private var collapseJob: Job? = null

    private fun dp(v: Int) = (v * density).roundToInt()
    private fun sizePx() = dp(if (collapsed.value) COLLAPSED_DP else EXPANDED_DP)

    // ------------------------------------------------------------------ mostrar / ocultar

    suspend fun show() {
        // Solo inicializamos el ciclo de vida; la mascota aparece únicamente cuando la invocás.
        owner.create()
        owner.resume()

        // Mostrar/ocultar mascota según si está activa o mostrando tarjeta/toast.
        watchJob = scope.launch {
            state
                .map { it.sprite.state != MascotState.IDLE || it.card != null || it.toast != null }
                .distinctUntilChanged()
                .collect { active ->
                    if (active) showMascotFromBottom() else hideMascotToBottom()
                }
        }

        // La ventana de tarjeta aparece/desaparece según haya card o toast.
        cardWatchJob = scope.launch {
            state
                .map { it.card != null || it.toast != null }
                .distinctUntilChanged()
                .collect { visible ->
                    if (visible) showCardWindow() else hideCardWindow()
                }
        }

        collapseJob = scope.launch { collapsed.collect { if (mascotVisible) applyMascotLayout() } }
    }

    fun hide() {
        watchJob?.cancel()
        cardWatchJob?.cancel()
        collapseJob?.cancel()
        slideAnimator?.cancel()
        slideAnimator = null
        hideCardWindow()
        removeMascotWindow()
        mascotVisible = false
        owner.destroy()
    }

    /** Rotación / cambio de pantalla. */
    fun onScreenChanged() {
        if (!mascotVisible) return
        val (w, h) = screenSize()
        val size = sizePx()
        posX = (w - size) / 2f
        posY = h - size - dp(BOTTOM_MARGIN_DP).toFloat()
        clamp()
        applyMascotLayout()
    }

    private fun showMascotFromBottom() {
        val (w, h) = screenSize()
        val size = sizePx()
        val targetX = (w - size) / 2f
        val targetY = (h - size - dp(BOTTOM_MARGIN_DP)).toFloat()
        val offscreenY = (h + dp(24)).toFloat()

        posX = targetX
        if (mascotRoot == null) {
            posY = offscreenY
            addMascotWindow(posX.roundToInt(), posY.roundToInt())
        }
        mascotVisible = true
        animateY(from = posY, to = targetY, durationMs = 260, decelerate = true, onEnd = null)
    }

    private fun hideMascotToBottom() {
        if (!mascotVisible && mascotRoot == null) return
        val (_, h) = screenSize()
        val offscreenY = (h + dp(24)).toFloat()
        mascotVisible = false
        animateY(from = posY, to = offscreenY, durationMs = 220, decelerate = false) {
            if (!mascotVisible) removeMascotWindow()
        }
    }

    private fun animateY(from: Float, to: Float, durationMs: Long, decelerate: Boolean, onEnd: (() -> Unit)?) {
        slideAnimator?.cancel()
        slideAnimator = ValueAnimator.ofFloat(from, to).apply {
            duration = durationMs
            interpolator = if (decelerate) DecelerateInterpolator() else AccelerateInterpolator()
            addUpdateListener {
                posY = it.animatedValue as Float
                applyRawMascotPosition()
            }
            if (onEnd != null) {
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) = onEnd()
                })
            }
            start()
        }
    }

    private fun addMascotWindow(x: Int, y: Int) {
        val params = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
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
    }

    private fun removeMascotWindow() {
        mascotRoot?.let { runCatching { wm.removeView(it) } }
        mascotRoot = null
        mascotParams = null
    }

    // ------------------------------------------------------------------ gestos

    private val gestures = object : MascotTouchHandler.Listener {
        override fun onTap() {
            val s = state.value
            if (s.card != null || s.toast != null) callbacks.onDismissCard() else collapsed.value = !collapsed.value
        }

        override fun onDoubleTap() = callbacks.onTogglePause()

        override fun onDrag(dx: Float, dy: Float) {
            slideAnimator?.cancel()
            posX += dx
            posY += dy
            clamp()
            applyMascotLayout()
        }

        override fun onDragEnd() = Unit
        override fun onLongPressStart() = callbacks.onPttPress()
        override fun onLongPressEnd(cancelled: Boolean) = callbacks.onPttRelease(cancelled)
    }

    // ------------------------------------------------------------------ layout

    private fun clamp() {
        val (w, h) = screenSize()
        val size = sizePx()
        posX = posX.coerceIn(0f, (w - size).coerceAtLeast(0).toFloat())
        posY = posY.coerceIn(0f, (h - size).coerceAtLeast(0).toFloat())
    }

    private fun applyRawMascotPosition() {
        val p = mascotParams ?: return
        val v = mascotRoot ?: return
        p.x = posX.roundToInt()
        p.y = posY.roundToInt()
        if (v.isAttachedToWindow) wm.updateViewLayout(v, p)
        updateCardLayout()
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
        val gap = dp(6)
        val cardW = min(w - 2 * margin, dp(CARD_WIDTH_DP))
        p.width = cardW
        val centerX = posX + size / 2f
        p.x = (centerX - cardW / 2f).roundToInt().coerceIn(margin, (w - cardW - margin).coerceAtLeast(margin))
        val visiblePosY = posY.coerceIn(0f, (h - size).coerceAtLeast(0).toFloat())
        val mascotInTopHalf = visiblePosY + size / 2f < h / 2f
        if (mascotInTopHalf) {
            p.gravity = Gravity.TOP or Gravity.START
            p.y = (visiblePosY + size + gap).roundToInt()
        } else {
            p.gravity = Gravity.BOTTOM or Gravity.START
            p.y = (h - visiblePosY + gap).roundToInt()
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
        const val BOTTOM_MARGIN_DP = 32
    }
}
