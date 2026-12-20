package com.mascota.asistente.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mascota.forcegui.SpriteId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class LlmProvider {
    GEMINI,
    ANTHROPIC,
}

data class AssistantSettings(
    val wakeWord: String = "nexo",
    /** Variantes fonéticas/ortográficas que también disparan (ej. "necso"). */
    val wakeAliases: List<String> = emptyList(),
    /** 0..100. Más alto = más sensible (más falsos positivos). */
    val sensitivity: Int = 60,
    /** Tiempo muerto tras una activación, anti-falsos positivos / rebotes. */
    val cooldownMs: Long = 4_000,
    val continuousListening: Boolean = true,
    /** Botón rápido: pausa la escucha continua (batería/privacidad). */
    val listeningPaused: Boolean = false,
    val ttsRate: Float = 1.0f,
    val spriteId: SpriteId = SpriteId.BLOB,
    val mascotX: Int = -1,
    val mascotY: Int = -1,
    /** Proveedor de IA conversacional (Gemini por defecto, Anthropic/proxy compatible). */
    val llmProvider: LlmProvider = LlmProvider.GEMINI,
    /** Modelo opcional (ej. "gemini-2.5-flash"). Vacío = default del proveedor. */
    val llmModel: String = "",
    /** URL de proxy opcional (o obligatoria en Anthropic /v1/messages). */
    val llmEndpoint: String = "",
    /** SOLO DESARROLLO / USO PERSONAL. En producción la key vive en tu backend, nunca en el dispositivo. */
    val llmApiKey: String = "",
)

private val Context.dataStore by preferencesDataStore(name = "assistant_settings")

class SettingsStore(private val context: Context) {
    private object K {
        val wake = stringPreferencesKey("wake_word")
        val aliases = stringPreferencesKey("wake_aliases")
        val sens = intPreferencesKey("sensitivity")
        val cooldown = longPreferencesKey("cooldown_ms")
        val continuous = booleanPreferencesKey("continuous")
        val paused = booleanPreferencesKey("paused")
        val rate = floatPreferencesKey("tts_rate")
        val sprite = stringPreferencesKey("sprite")
        val x = intPreferencesKey("mascot_x")
        val y = intPreferencesKey("mascot_y")
        val llmProvider = stringPreferencesKey("llm_provider")
        val llmModel = stringPreferencesKey("llm_model")
        val llmUrl = stringPreferencesKey("llm_endpoint")
        val llmKey = stringPreferencesKey("llm_key")
    }

    val flow: Flow<AssistantSettings> = context.dataStore.data.map(::read)

    suspend fun current(): AssistantSettings = flow.first()

    suspend fun update(block: (AssistantSettings) -> AssistantSettings) {
        context.dataStore.edit { p -> write(p, block(read(p))) }
    }

    private fun read(p: Preferences): AssistantSettings {
        val d = AssistantSettings()
        val endpoint = p[K.llmUrl] ?: d.llmEndpoint
        val provider = p[K.llmProvider]?.let { n -> LlmProvider.entries.firstOrNull { it.name == n } }
            ?: if (endpoint.isNotBlank()) LlmProvider.ANTHROPIC else d.llmProvider
        return AssistantSettings(
            wakeWord = p[K.wake] ?: d.wakeWord,
            wakeAliases = p[K.aliases]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: d.wakeAliases,
            sensitivity = (p[K.sens] ?: d.sensitivity).coerceIn(0, 100),
            cooldownMs = (p[K.cooldown] ?: d.cooldownMs).coerceIn(1_000, 15_000),
            continuousListening = p[K.continuous] ?: d.continuousListening,
            listeningPaused = p[K.paused] ?: d.listeningPaused,
            ttsRate = (p[K.rate] ?: d.ttsRate).coerceIn(0.6f, 1.6f),
            spriteId = p[K.sprite]?.let { n -> SpriteId.entries.firstOrNull { it.name == n } } ?: d.spriteId,
            mascotX = p[K.x] ?: d.mascotX,
            mascotY = p[K.y] ?: d.mascotY,
            llmProvider = provider,
            llmModel = p[K.llmModel] ?: d.llmModel,
            llmEndpoint = endpoint,
            llmApiKey = p[K.llmKey] ?: d.llmApiKey,
        )
    }

    private fun write(p: androidx.datastore.preferences.core.MutablePreferences, s: AssistantSettings) {
        p[K.wake] = s.wakeWord
        p[K.aliases] = s.wakeAliases.joinToString(",")
        p[K.sens] = s.sensitivity
        p[K.cooldown] = s.cooldownMs
        p[K.continuous] = s.continuousListening
        p[K.paused] = s.listeningPaused
        p[K.rate] = s.ttsRate
        p[K.sprite] = s.spriteId.name
        p[K.x] = s.mascotX
        p[K.y] = s.mascotY
        p[K.llmProvider] = s.llmProvider.name
        p[K.llmModel] = s.llmModel
        p[K.llmUrl] = s.llmEndpoint
        p[K.llmKey] = s.llmApiKey
    }
}
