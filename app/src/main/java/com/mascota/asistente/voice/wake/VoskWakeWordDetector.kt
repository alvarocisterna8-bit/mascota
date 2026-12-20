package com.mascota.asistente.voice.wake

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Wake word offline con Vosk y gramática restringida: el reconocedor solo conoce
 * [nombre configurado, alias, "[unk]"], así que corre liviano y el nombre se cambia en runtime
 * sin reentrenar nada.
 *
 * Requiere el modelo en `app/src/main/assets/<modelAssetDir>/` (ej. vosk-model-small-es-0.42) más un
 * archivo `uuid` (cualquier texto) en esa carpeta. Ver README.
 *
 * Limitación conocida: la gramática solo admite palabras del vocabulario del modelo. Si el nombre
 * elegido no está (Vosk lo avisa en logcat como "missing in vocabulary"), agregá alias que sí lo estén.
 */
class VoskWakeWordDetector(
    private val context: Context,
    private val modelAssetDir: String = "model-es",
) : WakeWordDetector {

    private val main = Handler(Looper.getMainLooper())
    private val _status = MutableStateFlow(WakeStatus.UNINITIALIZED)
    override val status: StateFlow<WakeStatus> = _status.asStateFlow()

    private var model: Model? = null
    private var recognizer: Recognizer? = null
    private var service: SpeechService? = null

    override suspend fun prepare() {
        if (model != null) return
        _status.value = WakeStatus.LOADING
        try {
            model = suspendCancellableCoroutine { cont ->
                StorageService.unpack(
                    context, modelAssetDir, "model",
                    StorageService.Callback<Model> { m -> if (cont.isActive) cont.resume(m) },
                    StorageService.Callback<java.io.IOException> { e -> if (cont.isActive) cont.resumeWithException(e) },
                )
            }
            _status.value = WakeStatus.READY
        } catch (e: Exception) {
            _status.value = WakeStatus.ERROR
            throw e
        }
    }

    override fun start(config: WakeConfig, onDetected: (WakeEvent) -> Unit) {
        stop()
        val m = model ?: run { _status.value = WakeStatus.ERROR; return }
        val matcher = WakeWordMatcher(config)
        try {
            val grammar = JSONArray().apply {
                matcher.grammarTokens.forEach { put(it) }
                put("[unk]")
            }.toString()
            val rec = Recognizer(m, SAMPLE_RATE, grammar).apply { setWords(true) }
            val svc = SpeechService(rec, SAMPLE_RATE)
            recognizer = rec
            service = svc

            val listener = object : RecognitionListener {
                override fun onResult(hypothesis: String?) = handleFinal(hypothesis)
                override fun onFinalResult(hypothesis: String?) = handleFinal(hypothesis)
                override fun onPartialResult(hypothesis: String?) {
                    // Menor latencia solo si el usuario pidió máxima sensibilidad (no trae confianza por palabra).
                    if (config.sensitivity < 85 || hypothesis == null) return
                    val partial = runCatching { JSONObject(hypothesis).optString("partial") }.getOrDefault("")
                    val words = partial.split(' ').filter { it.isNotBlank() }.map { HeardWord(it, 1f) }
                    deliver(matcher.match(words), onDetected)
                }
                override fun onError(exception: Exception?) {
                    Log.e(TAG, "Vosk error", exception)
                    _status.value = WakeStatus.ERROR
                }
                override fun onTimeout() = Unit

                private fun handleFinal(h: String?) {
                    if (h == null) return
                    deliver(matcher.match(parseWords(h)), onDetected)
                }
            }
            svc.startListening(listener)
            _status.value = WakeStatus.LISTENING
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo iniciar el wake word", e)
            stop()
            _status.value = WakeStatus.ERROR
        }
    }

    private fun deliver(event: WakeEvent?, cb: (WakeEvent) -> Unit) {
        if (event != null) main.post { cb(event) }
    }

    private fun parseWords(json: String): List<HeardWord> {
        val arr = runCatching { JSONObject(json).optJSONArray("result") }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).map {
            val w = arr.getJSONObject(it)
            HeardWord(w.optString("word"), w.optDouble("conf", 0.0).toFloat())
        }
    }

    /** Libera el micrófono de forma SÍNCRONA (SpeechRecognizer lo necesita enseguida). */
    override fun stop() {
        service?.let {
            runCatching { it.stop() }
            runCatching { it.shutdown() }
        }
        service = null
        recognizer?.let { runCatching { it.close() } }
        recognizer = null
        if (_status.value == WakeStatus.LISTENING) _status.value = WakeStatus.STOPPED
    }

    override fun release() {
        stop()
        model?.let { runCatching { it.close() } }
        model = null
        _status.value = WakeStatus.UNINITIALIZED
    }

    private companion object {
        const val TAG = "VoskWake"
        const val SAMPLE_RATE = 16_000f
    }
}
