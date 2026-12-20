package com.mascota.ai

import com.mascota.forcegui.AssistantEnvelope
import com.mascota.forcegui.ForceGuiSchema
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * @param endpoint URL compatible con POST /v1/messages de Anthropic. En producción apuntá a TU backend/proxy
 *                 (que guarda la API key); no distribuyas la key dentro del APK.
 * @param apiKey   Solo para desarrollo local.
 */
data class LlmConfig(
    val endpoint: String,
    val apiKey: String? = null,
    val model: String = "claude-sonnet-5-5",
    val maxTokens: Int = 700,
)

class LlmBrain(
    private val http: HttpFetcher,
    private val config: LlmConfig,
) : AssistantBrain {

    override suspend fun respond(utterance: String, ctx: ConversationContext): AssistantEnvelope {
        val body = buildJsonObject {
            put("model", config.model)
            put("max_tokens", config.maxTokens)
            put("system", systemPrompt(ctx))
            putJsonArray("messages") {
                ctx.history.takeLast(4).forEach {
                    add(msg("user", it.user))
                    add(msg("assistant", it.assistant))
                }
                add(msg("user", utterance))
            }
        }.toString()

        val headers = buildMap {
            put("anthropic-version", "2023-06-01")
            put("content-type", "application/json")
            config.apiKey?.takeIf { it.isNotBlank() }?.let { put("x-api-key", it) }
        }

        val text = extractText(http.postJson(config.endpoint, headers, body))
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

    private fun msg(role: String, content: String): JsonObject = buildJsonObject {
        put("role", role)
        put("content", content)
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
        val block = root["content"]?.jsonArray
            ?.firstOrNull { it.jsonObject["type"]?.jsonPrimitive?.content == "text" }
        return block?.jsonObject?.get("text")?.jsonPrimitive?.content.orEmpty()
    }
}
