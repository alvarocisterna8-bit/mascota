package com.mascota.forcegui

import kotlinx.serialization.Serializable

/**
 * Lo ÚNICO que el módulo de IA puede emitir. Es dato crudo y NO CONFIABLE:
 * se valida en [ForceGuiValidator] antes de tocar la pantalla.
 *
 * Fijate que no hay ningún campo de imagen. El decodificador es estricto
 * (ver [ForceGuiSchema.json]): una clave desconocida (imageUrl, base64, html...) invalida TODO el payload.
 *
 * Las respuestas se separan en tres canales independientes:
 *  (a) [speech]      -> TTS, respuesta corta hablada
 *  (b) [card]/[toast]-> ficha visual estructurada
 *  (c) [expression]  -> estado/emoción de la mascota
 */
@Serializable
data class AssistantEnvelope(
    val speech: String,
    val card: InfoCardProposal? = null,
    val expression: ExpressionProposal? = null,
    val toast: ToastProposal? = null,
)

@Serializable
data class ExpressionProposal(
    val state: String? = null,
    val emotion: String? = null,
    val durationMs: Long? = null,
)

@Serializable
data class InfoCardProposal(
    val kind: String = "info",
    val icon: String? = null,
    val title: String,
    val subtitle: String? = null,
    val rows: List<RowProposal> = emptyList(),
    val steps: List<String> = emptyList(),
    val body: String? = null,
    val links: List<LinkProposal> = emptyList(),
    val sparkline: List<Double> = emptyList(),
    val trend: String? = null,
    val source: String? = null,
    val asOf: String? = null,
    val ttlMs: Long? = null,
)

@Serializable
data class RowProposal(val label: String, val value: String, val emphasis: Boolean = false)

@Serializable
data class LinkProposal(val label: String, val url: String)

@Serializable
data class ToastProposal(val kind: String = "info", val text: String, val durationMs: Long? = null)
