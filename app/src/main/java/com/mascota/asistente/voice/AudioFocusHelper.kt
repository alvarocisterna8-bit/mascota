package com.mascota.asistente.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * La mascota flota sobre otras apps (música, videos...). Pedimos foco transitorio con "ducking"
 * mientras habla, para que el audio de fondo baje en lugar de taparla.
 */
class AudioFocusHelper(context: Context) {
    private val am = context.getSystemService(AudioManager::class.java)
    private var request: AudioFocusRequest? = null

    fun request() {
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener { }
            .build()
        am.requestAudioFocus(r)
        request = r
    }

    fun abandon() {
        request?.let { am.abandonAudioFocusRequest(it) }
        request = null
    }
}
