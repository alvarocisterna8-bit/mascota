package com.mascota.forcegui

/** Lo que puede hacer el código CONFIABLE de la app (orquestador de voz) sobre la GUI. */
interface SystemGui {
    fun state(state: MascotState, emotion: Emotion? = null)
    fun toast(kind: ToastKind, text: String, durationMs: Long? = null)
    fun setMicPaused(paused: Boolean)
    fun dismissCard()
}

data class GateReport(
    /** Texto ya saneado que debe decir el TTS. */
    val speech: String,
    val renderedCard: Boolean,
    val renderedEmotion: Boolean,
    val renderedToast: Boolean,
    val issues: List<Issue>,
    /** true si el payload de la IA se rechazó y se mostró el fallback del sistema. */
    val usedFallback: Boolean,
)

/**
 * Puerta única entre la salida de la IA y la pantalla.
 *
 *   texto del LLM ─▶ ForceGuiSchema.decode (estricto) ─▶ ForceGuiValidator ─▶ [rate-limit] ─▶ ForceGuiEngine
 *
 * El módulo `ai` NUNCA recibe una referencia al engine ni al gateway: devuelve un
 * [AssistantEnvelope] (dato) y el orquestador de la app lo entrega acá.
 */
class ForceGuiGateway(
    private val engine: ForceGuiEngine,
    private val validator: ForceGuiValidator = ForceGuiValidator(),
    private val skin: () -> SpriteId = { SpriteId.BLOB },
    private val audit: (GateReport) -> Unit = {},
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val maxAiCardsPerMinute: Int = 12,
) : SystemGui {

    private val recentCards = ArrayDeque<Long>()

    /** Entrada para texto crudo del LLM. Cualquier violación de esquema => fallback. */
    fun submitRaw(raw: String): GateReport {
        val env = ForceGuiSchema.decode(raw).getOrElse { e ->
            return fallback("schema_violation: ${e.message?.take(120)}")
        }
        return submit(env)
    }

    fun submit(env: AssistantEnvelope): GateReport {
        val reply = validator.validate(env, skin())
        var issues = reply.issues
        var card = reply.card
        if (card != null && !allowCard()) {
            issues = issues + Issue("rate_limited", "Demasiadas tarjetas por minuto", fatal = true)
            card = null
        }

        engine.renderSprite(reply.sprite)
        reply.emotion?.let(engine::renderEmotion)
        card?.let(engine::renderInfoCard)
        reply.toast?.let(engine::renderToastOverlay)

        return GateReport(
            speech = reply.speech,
            renderedCard = card != null,
            renderedEmotion = reply.emotion != null,
            renderedToast = reply.toast != null,
            issues = issues,
            usedFallback = false,
        ).also(audit)
    }

    private fun allowCard(): Boolean = synchronized(recentCards) {
        val now = nowMs()
        while (recentCards.isNotEmpty() && now - recentCards.first() > 60_000) recentCards.removeFirst()
        if (recentCards.size >= maxAiCardsPerMinute) {
            false
        } else {
            recentCards.addLast(now)
            true
        }
    }

    private fun fallback(reason: String): GateReport {
        engine.renderSprite(validator.systemSprite(MascotState.ALERT, skin()))
        engine.renderToastOverlay(validator.systemToast(ToastKind.ERROR, "Respuesta bloqueada por Force GUI"))
        return GateReport(
            speech = "Perdón, no pude armar bien esa respuesta.",
            renderedCard = false,
            renderedEmotion = false,
            renderedToast = true,
            issues = listOf(Issue("schema_violation", reason, fatal = true)),
            usedFallback = true,
        ).also(audit)
    }

    // ---------------------------------------------------------------- SystemGui

    override fun state(state: MascotState, emotion: Emotion?) {
        engine.renderSprite(validator.systemSprite(state, skin()))
        emotion?.let { engine.renderEmotion(validator.systemEmotion(it)) }
    }

    override fun toast(kind: ToastKind, text: String, durationMs: Long?) {
        engine.renderToastOverlay(
            if (durationMs == null) validator.systemToast(kind, text) else validator.systemToast(kind, text, durationMs),
        )
    }

    override fun setMicPaused(paused: Boolean) = engine.setMicPaused(paused)

    override fun dismissCard() = engine.clearCard()
}
