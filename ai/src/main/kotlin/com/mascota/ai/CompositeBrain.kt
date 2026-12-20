package com.mascota.ai

import com.mascota.forcegui.AssistantEnvelope
import com.mascota.forcegui.ExpressionProposal
import com.mascota.forcegui.ToastProposal
import kotlinx.coroutines.CancellationException

/**
 * Orquesta: datos duros por conector + código; conversación libre por LLM (si está configurado).
 * Nunca lanza: ante cualquier error devuelve un envelope de error amable.
 */
class CompositeBrain(
    private val router: IntentRouter = IntentRouter(),
    private val dollar: DollarConnector,
    /** Devuelve null si no hay LLM configurado. Se evalúa en cada consulta (lee Ajustes). */
    private val llm: suspend () -> AssistantBrain?,
) : AssistantBrain {

    override suspend fun respond(utterance: String, ctx: ConversationContext): AssistantEnvelope = try {
        when (val intent = router.route(utterance)) {
            is Intent.Dollar -> DollarEnvelopeBuilder.build(dollar.fetch(), intent.house)
            Intent.General -> llm()?.respond(utterance, ctx) ?: offline()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        friendlyError("No pude consultar eso ahora. Revisá tu conexión e intentá de nuevo.")
    }

    private fun offline() = AssistantEnvelope(
        speech = "Todavía no tengo un cerebro conversacional configurado. Puedo contarte cotizaciones del dólar.",
        expression = ExpressionProposal(state = "idle", emotion = "curious"),
    )

    private fun friendlyError(msg: String) = AssistantEnvelope(
        speech = msg,
        expression = ExpressionProposal(state = "alert", emotion = "sad"),
        toast = ToastProposal("warning", "Sin datos en este momento"),
    )
}
