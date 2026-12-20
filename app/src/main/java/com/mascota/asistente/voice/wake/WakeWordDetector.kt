package com.mascota.asistente.voice.wake

import kotlinx.coroutines.flow.StateFlow

data class WakeConfig(
    val phrase: String,
    val aliases: List<String>,
    /** 0..100 */
    val sensitivity: Int,
)

data class WakeEvent(val heard: String, val confidence: Float)

enum class WakeStatus { UNINITIALIZED, LOADING, READY, LISTENING, STOPPED, ERROR }

/**
 * Detector de palabra clave en segundo plano. Implementaciones posibles:
 *  - [VoskWakeWordDetector]: offline, nombre configurable en runtime (gramática restringida).
 *  - Porcupine / openWakeWord: más precisos pero requieren entrenar/generar el keyword por nombre.
 *
 * Contrato: `start` y `stop` se llaman desde el hilo principal; `onDetected` se invoca en el hilo principal.
 * `stop()` DEBE liberar el micrófono de forma síncrona (lo necesita SpeechRecognizer a continuación).
 */
interface WakeWordDetector {
    val status: StateFlow<WakeStatus>

    /** Carga el modelo (puede tardar). Lanza excepción si falta. */
    suspend fun prepare()

    fun start(config: WakeConfig, onDetected: (WakeEvent) -> Unit)
    fun stop()
    fun release()
}
