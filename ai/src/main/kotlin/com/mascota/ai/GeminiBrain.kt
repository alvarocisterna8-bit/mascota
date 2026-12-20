package com.mascota.ai

import com.mascota.forcegui.AssistantEnvelope
import com.mascota.forcegui.ForceGuiSchema
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Configuración para la API de Gemini (`generateContent`).
 *
 * @param endpoint URL completa compatible con `POST .../models/{model}:generateContent`.
 *                 Si es null o está vacía, se usa el endpoint oficial de Google AI Studio.
 *                 En producción conviene apuntar a TU backend/proxy que guarde la API key.
 * @param apiKey   Solo para uso personal o desarrollo local. Se envía por header `x-goog-api-key`.
 * @param model    Modelo de Gemini a usar cuando [endpoint] no se personaliza.
 */
data class GeminiConfig(
    val endpoint: String? = null,
    val apiKey: String? = null,
    val model: String = DEFAULT_MODEL,
    val maxOutputTokens: Int = 700,
) {
    fun resolvedEndpoint(): String {
        val custom = endpoint?.trim()?.takeIf { it.isNotEmpty() }
        if (custom != null) return custom
        val cleanModel = model.trim().ifEmpty { DEFAULT_MODEL }
        return "$BASE_URL/$cleanModel:generateContent"
    }

    companion object {
        const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    }
}

/**
 * Implementación de [AssistantBrain] que conversa usando la API REST de Gemini.
 * Todas las respuestas pasan por [ForceGuiSchema.decode] antes de devolverse.
 */
class GeminiBrain(
    private val http: HttpFetcher,
    private val config: GeminiConfig,
) : AssistantBrain {

    override suspend fun respond(utterance: String, ctx: ConversationContext): AssistantEnvelope {
        val body = buildJsonObject {
            putJsonObject("systemInstruction") {
                putJsonArray("parts") {
                    add(part(systemPrompt(ctx)))
                }
            }
            putJsonArray("contents") {
                ctx.history.takeLast(4).forEach {
                    add(content("user", it.user))
                    add(content("model", it.assistant))
                }
                add(content("user", utterance))
            }
            putJsonObject("generationConfig") {
                put("maxOutputTokens", config.maxOutputTokens)
                put("responseMimeType", "application/json")
            }
        }.toString()

        val headers = buildMap {
            put("content-type", "application/json")
            config.apiKey?.trim()?.takeIf { it.isNotEmpty() }?.let { put("x-goog-api-key", it) }
        }

        val text = extractText(http.postJson(config.resolvedEndpoint(), headers, body))
        if (text.isBlank()) {
            return AssistantEnvelope(speech = "Perdón, no obtuve respuesta de la IA.")
        }

        return ForceGuiSchema.decode(text).getOrElse {
            if (ForceGuiSchema.extractJson(text) != null) {
                // Intentó JSON pero violó el esquema (p. ej. campo de imagen): NO se muestra ni se lee.
                AssistantEnvelope(speech = "Perdón, no pude armar bien esa respuesta.")
            } else {
                // Prosa plana: se habla (el validador la sanea igual).
                AssistantEnvelope(speech = text.take(300))
            }
        }
    }

    private fun part(text: String): JsonObject = buildJsonObject {
        put("text", text)
    }

    private fun content(role: String, text: String): JsonObject = buildJsonObject {
        put("role", role)
        putJsonArray("parts") {
            add(part(text))
        }
    }

    private fun systemPrompt(ctx: ConversationContext) = buildString {
        appendLine("Sos \"${ctx.assistantName}\", una mascota asistente que vive flotando sobre las apps del usuario.")
        appendLine("Hablás en español (${ctx.locale}), tono cálido y breve. Fecha y hora actual: ${ctx.nowIso}.")
        appendLine("Entrada recibida por: ${ctx.source}. Respondé corto: el usuario está usando otra app.")
        appendLine()
        append(ForceGuiSchema.PROMPT_CONTRACT)
    }

    private fun extractText(raw: String): String {
        val root = Json.parseToJsonElement(raw).jsonObject
        val candidates = root["candidates"]?.jsonArray ?: return ""
        val first = candidates.firstOrNull()?.jsonObject ?: return ""
        val parts = first["content"]?.jsonObject?.get("parts")?.jsonArray ?: return ""
        return parts
            .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }
            .joinToString(separator = "\n")
            .trim()
    }
}
