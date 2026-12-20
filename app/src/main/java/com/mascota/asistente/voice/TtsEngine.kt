package com.mascota.asistente.voice

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Envoltorio suspendible de TextToSpeech. Crear SIEMPRE en el hilo principal. */
class TtsEngine(context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val engine = tts
            if (status != TextToSpeech.SUCCESS || engine == null) {
                ready.complete(false)
                return@TextToSpeech
            }
            val candidates = listOf("es-AR", "es-US", "es-MX", "es-ES", "es")
            val langOk = candidates.any {
                val r = engine.setLanguage(Locale.forLanguageTag(it))
                r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            }
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) { finish(utteranceId, true) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { finish(utteranceId, false) }
                override fun onError(utteranceId: String?, errorCode: Int) { finish(utteranceId, false) }
                override fun onStop(utteranceId: String?, interrupted: Boolean) { finish(utteranceId, false) }
            })
            ready.complete(langOk)
        }
    }

    private fun finish(id: String?, ok: Boolean) {
        if (id != null) pending.remove(id)?.complete(ok)
    }

    /** Suspende hasta que termina de hablar. Devuelve false si falló o se interrumpió. */
    suspend fun speak(text: String, rate: Float = 1f): Boolean {
        if (withTimeoutOrNull(5_000) { ready.await() } != true) return false
        val engine = tts ?: return false
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Boolean>()
        pending[id] = done
        engine.setSpeechRate(rate.coerceIn(0.6f, 1.6f))
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            pending.remove(id)
            return false
        }
        try {
            return done.await()
        } finally {
            pending.remove(id)
            if (!done.isCompleted) engine.stop() // coroutine cancelada (barge-in)
        }
    }

    fun stop() {
        tts?.stop()
        pending.values.forEach { it.complete(false) }
        pending.clear()
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
    }
}
