package com.mascota.ai

import com.mascota.forcegui.AssistantEnvelope

enum class InputSource { PUSH_TO_TALK, WAKE_WORD, TEXT }

data class Turn(val user: String, val assistant: String)

data class ConversationContext(
    val locale: String = "es-AR",
    val nowIso: String,
    val assistantName: String,
    val source: InputSource,
    val history: List<Turn> = emptyList(),
)

/**
 * El "cerebro" solo DEVUELVE DATOS ([AssistantEnvelope]). No recibe engine, gateway, Context ni
 * nada que dibuje. Lo que devuelve es una propuesta no confiable que el orquestador entrega a
 * ForceGuiGateway.
 */
interface AssistantBrain {
    suspend fun respond(utterance: String, ctx: ConversationContext): AssistantEnvelope
}
