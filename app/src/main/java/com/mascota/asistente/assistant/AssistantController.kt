package com.mascota.asistente.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.mascota.ai.AssistantBrain
import com.mascota.ai.ConversationContext
import com.mascota.ai.InputSource
import com.mascota.ai.Turn
import com.mascota.asistente.data.AssistantSettings
import com.mascota.asistente.data.SettingsStore
import com.mascota.asistente.voice.AudioFocusHelper
import com.mascota.asistente.voice.SttEngine
import com.mascota.asistente.voice.SttError
import com.mascota.asistente.voice.SttResult
import com.mascota.asistente.voice.TtsEngine
import com.mascota.asistente.voice.wake.WakeConfig
import com.mascota.asistente.voice.wake.WakeEvent
import com.mascota.asistente.voice.wake.WakeStatus
import com.mascota.asistente.voice.wake.WakeWordDetector
import com.mascota.forcegui.AssistantEnvelope
import com.mascota.forcegui.Emotion
import com.mascota.forcegui.ExpressionProposal
import com.mascota.forcegui.ForceGuiGateway
import com.mascota.forcegui.MascotState
import com.mascota.forcegui.ToastKind
import com.mascota.forcegui.ToastProposal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.time.OffsetDateTime

/**
 * Orquestador. Máquina de estados con UN solo dueño del micrófono a la vez:
 *
 *   IDLE ──(wake | long-press | texto)──▶ CAPTURING ──▶ THINKING ──▶ SPEAKING ──▶ IDLE
 *
 * Reglas:
 *  - Mientras la sesión no está IDLE, el detector de wake word está APAGADO (libera el mic para STT
 *    y evita que la propia voz del TTS dispare la palabra clave).
 *  - Al volver a IDLE se reevalúa si hay que reanudar la escucha continua.
 *  - Un nuevo long-press durante THINKING/SPEAKING hace barge-in (cancela y escucha de nuevo).
 *  - Solo habla con la GUI a través de [gateway]; lo que viene de la IA se entrega con `submit`.
 */
class AssistantController(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    private val gateway: ForceGuiGateway,
    private val brain: AssistantBrain,
    private val stt: SttEngine,
    private val tts: TtsEngine,
    private val wake: WakeWordDetector,
    private val focus: AudioFocusHelper,
    private val onNeedTextInput: () -> Unit,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private enum class Phase { IDLE, CAPTURING, THINKING, SPEAKING }

    private data class WakeKey(val word: String, val aliases: List<String>, val sensitivity: Int)

    @Volatile private var phase = Phase.IDLE
    private var session = 0
    private var sessionJob: Job? = null
    private var wakeJob: Job? = null
    private var settingsJob: Job? = null
    private var latest = AssistantSettings()
    private var lastWakeAt = 0L
    private var wakeKey: WakeKey? = null
    private var wakePrepared = false
    private val history = ArrayDeque<Turn>()

    // ------------------------------------------------------------------ ciclo de vida

    fun start() {
        settingsJob = scope.launch {
            settings.flow.collect { s ->
                latest = s
                gateway.setMicPaused(s.listeningPaused)
                refreshWake()
            }
        }
    }

    fun stop() {
        settingsJob?.cancel()
        sessionJob?.cancel()
        wakeJob?.cancel()
        wake.release()
        tts.shutdown()
    }

    // ------------------------------------------------------------------ entradas

    /** Long-press empezó: grabar. */
    fun onPttPress() = runSession(InputSource.PUSH_TO_TALK) { listen(InputSource.PUSH_TO_TALK, pushToTalk = true) }

    /** Soltó el dedo. `cancelled` = el sistema canceló el gesto (no procesar). */
    fun onPttRelease(cancelled: Boolean) {
        if (cancelled) cancelSession() else stt.requestStop()
    }

    /** Entrada por teclado (fallback o QuickInputActivity). */
    fun submitText(text: String) {
        if (text.isBlank()) return
        runSession(InputSource.TEXT) { answer(text.trim(), InputSource.TEXT) }
    }

    fun toggleListeningPaused() {
        scope.launch { settings.update { it.copy(listeningPaused = !it.listeningPaused) } }
    }

    fun dismissCard() = gateway.dismissCard()

    // ------------------------------------------------------------------ wake word

    private fun hasMic() =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun refreshWake() {
        val s = latest
        val should = phase == Phase.IDLE && s.continuousListening && !s.listeningPaused && hasMic()
        if (!should) {
            stopWake()
            return
        }
        val key = WakeKey(s.wakeWord, s.wakeAliases, s.sensitivity)
        if (wake.status.value == WakeStatus.LISTENING && key == wakeKey) return
        wakeJob?.cancel()
        wakeJob = scope.launch { startWake(s, key) }
    }

    private suspend fun startWake(s: AssistantSettings, key: WakeKey) {
        if (!wakePrepared) {
            try {
                wake.prepare()
                wakePrepared = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Modelo de wake word no disponible", e)
                gateway.toast(ToastKind.ERROR, "Falta el modelo de voz para la palabra clave")
                return
            }
        }
        wakeKey = key
        wake.start(WakeConfig(s.wakeWord, s.wakeAliases, s.sensitivity)) { ev -> onWake(ev) }
    }

    private fun stopWake() {
        wakeJob?.cancel()
        wake.stop()
        wakeKey = null
    }

    private fun onWake(ev: WakeEvent) {
        if (phase != Phase.IDLE) return
        val now = nowMs()
        if (now - lastWakeAt < latest.cooldownMs) return // anti-falsos positivos / rebote
        lastWakeAt = now
        Log.d(TAG, "wake conf=${ev.confidence}")
        runSession(InputSource.WAKE_WORD) { listen(InputSource.WAKE_WORD, pushToTalk = false) }
    }

    // ------------------------------------------------------------------ sesión

    private fun runSession(source: InputSource, block: suspend () -> Unit) {
        sessionJob?.cancel()
        tts.stop()
        stt.prepareForNewSession()
        val id = ++session
        phase = Phase.CAPTURING
        stopWake()
        sessionJob = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Sesión ${source.name} falló", e)
                gateway.toast(ToastKind.ERROR, "Algo salió mal. Probá de nuevo.")
                gateway.state(MascotState.ALERT)
                delay(1_200)
                gateway.state(MascotState.IDLE)
            } finally {
                if (id == session) {
                    phase = Phase.IDLE
                    refreshWake()
                }
            }
        }
    }

    private fun cancelSession() {
        sessionJob?.cancel()
        tts.stop()
        session++
        phase = Phase.IDLE
        gateway.state(MascotState.IDLE)
        refreshWake()
    }

    private suspend fun listen(source: InputSource, pushToTalk: Boolean) {
        if (!hasMic()) {
            gateway.toast(ToastKind.ERROR, "Falta el permiso de micrófono")
            gateway.state(MascotState.ALERT)
            return
        }
        if (!stt.isAvailable()) {
            gateway.toast(ToastKind.WARNING, "Sin reconocimiento de voz: escribí tu pregunta")
            onNeedTextInput()
            gateway.state(MascotState.IDLE)
            return
        }
        gateway.state(MascotState.LISTENING)
        delay(150) // darle tiempo a Vosk de soltar el micrófono
        when (val r = stt.listenOnce(pushToTalk)) {
            is SttResult.Text -> answer(r.text, source)
            is SttResult.Failure -> handleSttFailure(r, source)
        }
    }

    private suspend fun answer(text: String, source: InputSource) {
        phase = Phase.THINKING
        gateway.state(MascotState.THINKING)

        val ctx = ConversationContext(
            nowIso = OffsetDateTime.now().toString(),
            assistantName = latest.wakeWord,
            source = source,
            history = history.toList(),
        )
        val envelope = try {
            withTimeout(15_000) { brain.respond(text, ctx) }
        } catch (e: TimeoutCancellationException) {
            errorEnvelope("Tardé demasiado en responder.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorEnvelope("Tuve un problema para responder.")
        }

        // Única vía a la pantalla: validar + renderizar por Force GUI. Devuelve el texto saneado para el TTS.
        val report = gateway.submit(envelope)

        phase = Phase.SPEAKING
        focus.request()
        try {
            tts.speak(report.speech, latest.ttsRate)
        } finally {
            focus.abandon()
        }
        history.addLast(Turn(text, report.speech))
        while (history.size > 4) history.removeFirst()
        gateway.state(MascotState.IDLE)
    }

    private suspend fun handleSttFailure(f: SttResult.Failure, source: InputSource) {
        // Falsa activación del wake word sin voz posterior: volver a dormir sin alboroto.
        val silent = source == InputSource.WAKE_WORD && f.error in setOf(SttError.NO_SPEECH, SttError.NO_MATCH)
        if (silent) {
            gateway.state(MascotState.IDLE)
            return
        }
        val msg = when (f.error) {
            SttError.NO_SPEECH, SttError.NO_MATCH -> "No te escuché. Probá de nuevo."
            SttError.PERMISSION -> "Falta el permiso de micrófono."
            SttError.NETWORK -> "Sin conexión para reconocer la voz."
            SttError.BUSY -> "El micrófono está ocupado por otra app."
            SttError.UNAVAILABLE -> "Reconocimiento de voz no disponible."
            SttError.OTHER -> "No pude escucharte (código ${f.code})."
        }
        gateway.toast(ToastKind.WARNING, msg)
        gateway.state(MascotState.ALERT, Emotion.SAD)
        if (f.error == SttError.UNAVAILABLE) onNeedTextInput()
        delay(1_300)
        gateway.state(MascotState.IDLE)
    }

    private fun errorEnvelope(msg: String) = AssistantEnvelope(
        speech = msg,
        expression = ExpressionProposal(state = "alert", emotion = "sad"),
        toast = ToastProposal("warning", msg),
    )

    private companion object {
        const val TAG = "AssistantCtl"
    }
}
