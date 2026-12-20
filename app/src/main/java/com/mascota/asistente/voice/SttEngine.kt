package com.mascota.asistente.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

enum class SttError { NO_SPEECH, NO_MATCH, PERMISSION, NETWORK, BUSY, UNAVAILABLE, OTHER }

sealed interface SttResult {
    data class Text(val text: String) : SttResult
    data class Failure(val error: SttError, val code: Int) : SttResult
}

/**
 * STT con SpeechRecognizer del sistema (preferencia: on-device en Android 12+).
 *  - Wake word: `listenOnce(pushToTalk = false)` -> el motor detecta el fin de frase por silencio.
 *  - Push-to-talk: `listenOnce(pushToTalk = true)` + `requestStop()` al soltar el dedo.
 *
 * SpeechRecognizer exige hilo principal. Nunca debe correr a la vez que el detector de wake word
 * (ambos quieren el micrófono): el AssistantController los serializa.
 */
class SttEngine(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    @Volatile private var stopRequested = false
    @Volatile private var ready = false

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /** Llamar (síncrono) al empezar una sesión: limpia un requestStop() viejo. */
    fun prepareForNewSession() {
        stopRequested = false
        ready = false
    }

    /** Soltaste la mascota: cerrar la captura. Si el motor aún no está listo, se aplica al estarlo. */
    fun requestStop() {
        stopRequested = true
        if (ready) main.post { recognizer?.stopListening() }
    }

    suspend fun listenOnce(pushToTalk: Boolean): SttResult = withContext(Dispatchers.Main.immediate) {
        val first = run(pushToTalk, preferOnDevice = true)
        // 12/13 = LANGUAGE_NOT_SUPPORTED / LANGUAGE_UNAVAILABLE (sin modelo es-AR offline): reintento con el reconocedor por defecto.
        if (first is SttResult.Failure && first.code in setOf(12, 13)) run(pushToTalk, preferOnDevice = false) else first
    }

    private suspend fun run(ptt: Boolean, preferOnDevice: Boolean): SttResult =
        suspendCancellableCoroutine { cont ->
            val sr = create(preferOnDevice)
            if (sr == null) {
                cont.resume(SttResult.Failure(SttError.UNAVAILABLE, -1))
                return@suspendCancellableCoroutine
            }
            recognizer = sr
            val done = AtomicBoolean(false)
            var lastPartial = ""

            fun finish(r: SttResult) {
                if (!done.compareAndSet(false, true)) return
                ready = false
                sr.destroy()
                if (recognizer === sr) recognizer = null
                if (cont.isActive) cont.resume(r)
            }

            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    ready = true
                    if (stopRequested) sr.stopListening()
                }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { lastPartial = it }
                }

                override fun onResults(results: Bundle?) {
                    val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    val text = best.ifBlank { lastPartial }
                    finish(if (text.isBlank()) SttResult.Failure(SttError.NO_MATCH, 7) else SttResult.Text(text))
                }

                override fun onError(error: Int) {
                    finish(SttResult.Failure(map(error), error))
                }
            })

            cont.invokeOnCancellation {
                // La cancelación puede venir de cualquier hilo; SpeechRecognizer solo admite el principal.
                main.post {
                    if (done.compareAndSet(false, true)) {
                        runCatching { sr.cancel(); sr.destroy() }
                        if (recognizer === sr) recognizer = null
                    }
                }
            }

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-AR")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, preferOnDevice)
                // Mantener apretado = el usuario manda: silencios largos no deben cortar la captura.
                val silence = if (ptt) 20_000L else 1_600L
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silence)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silence)
            }
            sr.startListening(intent)
        }

    private fun create(preferOnDevice: Boolean): SpeechRecognizer? {
        if (preferOnDevice && Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        ) {
            return SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        }
        return if (SpeechRecognizer.isRecognitionAvailable(context)) SpeechRecognizer.createSpeechRecognizer(context) else null
    }

    private fun map(code: Int): SttError = when (code) {
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SttError.NO_SPEECH
        SpeechRecognizer.ERROR_NO_MATCH -> SttError.NO_MATCH
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SttError.PERMISSION
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> SttError.NETWORK
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, 10 /* TOO_MANY_REQUESTS */ -> SttError.BUSY
        11 /* SERVER_DISCONNECTED */ -> SttError.NETWORK
        12, 13 -> SttError.UNAVAILABLE
        else -> SttError.OTHER
    }
}
