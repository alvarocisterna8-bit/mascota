package com.mascota.forcegui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Contrato del motor Force GUI. Los parámetros son tipos *Validated*: no se pueden fabricar
 * fuera de este módulo, así que nadie puede llamar al engine con datos sin validar.
 */
interface ForceGuiEngine {
    fun renderSprite(sprite: ValidatedSprite)
    fun renderEmotion(emotion: ValidatedEmotion)
    fun renderInfoCard(card: ValidatedInfoCard)
    fun renderToastOverlay(toast: ValidatedToast)

    /** Acciones del sistema sin payload (no hay nada que validar). */
    fun clearCard()
    fun setMicPaused(paused: Boolean)
}

/** Estado inmutable que consumen los renderers (Compose). */
data class ForceGuiState(
    val sprite: ValidatedSprite,
    val emotion: ValidatedEmotion? = null,
    val card: ValidatedInfoCard? = null,
    val toast: ValidatedToast? = null,
    val micPaused: Boolean = false,
) {
    companion object {
        fun initial(nowMs: Long = System.currentTimeMillis()): ForceGuiState = ForceGuiState(
            sprite = ValidatedSprite(
                FrameStamp(FrameIds.next(), nowMs, Origin.SYSTEM), SpriteId.BLOB, MascotState.IDLE,
            ),
        )
    }
}

/**
 * Engine "headless": mantiene el estado y los vencimientos (emoción, toast, tarjeta).
 * Es Kotlin puro => testeable en JVM. Los renderers Compose observan [state].
 */
class StateForceGuiEngine(
    private val scope: CoroutineScope,
    nowMs: () -> Long = System::currentTimeMillis,
) : ForceGuiEngine {

    private val _state = MutableStateFlow(ForceGuiState.initial(nowMs()))
    val state: StateFlow<ForceGuiState> = _state.asStateFlow()

    private val lock = Any()
    private var emotionJob: Job? = null
    private var toastJob: Job? = null
    private var cardJob: Job? = null

    private fun expireAfter(ms: Long, block: () -> Unit): Job = scope.launch {
        delay(ms)
        block()
    }

    override fun renderSprite(sprite: ValidatedSprite) {
        _state.update { it.copy(sprite = sprite) }
    }

    override fun renderEmotion(emotion: ValidatedEmotion) {
        synchronized(lock) {
            emotionJob?.cancel()
            _state.update { it.copy(emotion = emotion) }
            emotionJob = expireAfter(emotion.durationMs) {
                _state.update { s -> if (s.emotion === emotion) s.copy(emotion = null) else s }
            }
        }
    }

    override fun renderInfoCard(card: ValidatedInfoCard) {
        synchronized(lock) {
            cardJob?.cancel()
            _state.update { it.copy(card = card) }
            cardJob = expireAfter(card.ttlMs) {
                _state.update { s -> if (s.card === card) s.copy(card = null) else s }
            }
        }
    }

    override fun renderToastOverlay(toast: ValidatedToast) {
        synchronized(lock) {
            toastJob?.cancel()
            _state.update { it.copy(toast = toast) }
            toastJob = expireAfter(toast.durationMs) {
                _state.update { s -> if (s.toast === toast) s.copy(toast = null) else s }
            }
        }
    }

    override fun clearCard() {
        synchronized(lock) {
            cardJob?.cancel()
            _state.update { it.copy(card = null) }
        }
    }

    override fun setMicPaused(paused: Boolean) {
        _state.update { it.copy(micPaused = paused) }
    }
}
