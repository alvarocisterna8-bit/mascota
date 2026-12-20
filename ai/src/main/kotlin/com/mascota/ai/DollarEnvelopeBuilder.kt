package com.mascota.ai

import com.mascota.forcegui.AssistantEnvelope
import com.mascota.forcegui.ExpressionProposal
import com.mascota.forcegui.InfoCardProposal
import com.mascota.forcegui.LinkProposal
import com.mascota.forcegui.RowProposal
import com.mascota.forcegui.ToastProposal
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale
import kotlin.math.abs

/**
 * Arma, por código (sin LLM), los tres canales de respuesta para una consulta de dólar:
 *   (a) speech  -> frase corta para TTS
 *   (b) card    -> ficha con cotización, variación, brecha, fuente y fecha
 *   (c) expression -> expresión de la mascota
 */
object DollarEnvelopeBuilder {
    private val ar: Locale = Locale.forLanguageTag("es-AR")
    private val default = listOf(DollarHouse.OFICIAL, DollarHouse.BLUE, DollarHouse.BOLSA)

    fun build(snapshot: DollarSnapshot, requested: DollarHouse?): AssistantEnvelope {
        val houses = if (requested != null) listOf(requested) else default
        val quotes = houses.mapNotNull { h -> snapshot.byHouse(h)?.takeIf { it.sell != null } }
        if (quotes.isEmpty()) return notFound(requested)

        val oficial = snapshot.byHouse(DollarHouse.OFICIAL)
        val rows = mutableListOf<RowProposal>()

        if (quotes.size == 1) {
            val q = quotes.first()
            q.buy?.let { rows += RowProposal("Compra", money(it)) }
            rows += RowProposal("Venta", money(q.sell!!), emphasis = true)
            q.variationPct?.let { rows += RowProposal("Variación del día", variation(it)) }
            gapRow(q, oficial)?.let { rows += it }
        } else {
            quotes.forEachIndexed { i, q ->
                val v = q.variationPct?.let { " ${arrow(it)} ${pct(abs(it))}" }.orEmpty()
                rows += RowProposal(q.house!!.label, money(q.sell!!) + v, emphasis = i == 0)
            }
            val blue = quotes.firstOrNull { it.house == DollarHouse.BLUE }
            if (blue != null) gapRow(blue, oficial)?.let { rows += it }
        }
        if (snapshot.stale) rows += RowProposal("Estado", "Sin conexión: dato guardado")

        val lead = quotes.first()
        val title = if (quotes.size == 1) "Dólar ${lead.house!!.label}" else "Dólar hoy"
        val asOf = quotes.mapNotNull { it.updatedAtIso }.maxByOrNull { epoch(it) ?: 0L }

        val card = InfoCardProposal(
            kind = "quote",
            icon = "dollar",
            title = title,
            subtitle = if (quotes.size == 1) "Cotización de venta" else "Precio de venta",
            rows = rows,
            body = "Valores de referencia. El precio final varía según banco o casa de cambio.",
            links = listOf(LinkProposal("Fuente: DolarApi", snapshot.sourceUrl)),
            trend = lead.variationPct?.let { if (abs(it) < 0.05) "flat" else if (it > 0) "up" else "down" },
            source = snapshot.sourceName,
            asOf = asOf,
            ttlMs = 30_000,
        )

        return AssistantEnvelope(
            speech = speech(quotes, snapshot.stale),
            card = card,
            expression = ExpressionProposal(state = "speaking", emotion = "focused", durationMs = 2_500),
            toast = if (snapshot.stale) ToastProposal("warning", "Sin conexión: muestro el último dato guardado") else null,
        )
    }

    fun notFound(requested: DollarHouse?): AssistantEnvelope = AssistantEnvelope(
        speech = "No encontré la cotización" + (requested?.let { " del dólar ${it.label}" } ?: "") + " en este momento.",
        expression = ExpressionProposal(state = "alert", emotion = "sad"),
        toast = ToastProposal("warning", "Cotización no disponible"),
    )

    // ------------------------------------------------------------------ helpers

    private fun speech(quotes: List<DollarQuote>, stale: Boolean): String {
        val parts = quotes.map { q -> "el ${q.house!!.label} a ${spoken(q.sell!!)} pesos" }
        val core = when (parts.size) {
            1 -> "El dólar ${quotes[0].house!!.label} está a ${spoken(quotes[0].sell!!)} pesos"
            2 -> "Dólar: ${parts[0]} y ${parts[1]}"
            else -> "Dólar: " + parts.dropLast(1).joinToString(", ") + " y " + parts.last()
        }
        val lead = quotes.first()
        val change = lead.variationPct?.let { v ->
            when {
                abs(v) < 0.05 -> ", sin cambios en el día"
                v > 0 -> ", y el ${lead.house!!.label} subió ${pct(v)} hoy"
                else -> ", y el ${lead.house!!.label} bajó ${pct(abs(v))} hoy"
            }
        }.orEmpty()
        return core + change + "." + if (stale) " Ojo: es el último dato guardado, sin conexión." else ""
    }

    private fun gapRow(q: DollarQuote, oficial: DollarQuote?): RowProposal? {
        if (q.house == DollarHouse.OFICIAL) return null
        val base = oficial?.sell ?: return null
        val sell = q.sell ?: return null
        if (base <= 0.0) return null
        return RowProposal("Brecha vs oficial", pct((sell / base - 1.0) * 100.0))
    }

    private fun money(v: Double) = "$" + (if (v >= 100) String.format(ar, "%,.0f", v) else String.format(ar, "%,.2f", v))
    private fun spoken(v: Double) = if (v >= 100) String.format(ar, "%,.0f", v) else String.format(ar, "%,.2f", v)
    private fun pct(v: Double) = String.format(ar, "%.1f", v) + "%"
    private fun arrow(v: Double) = if (abs(v) < 0.05) "•" else if (v > 0) "▲" else "▼"
    private fun variation(v: Double) = "${arrow(v)} ${pct(abs(v))}"

    private fun epoch(iso: String): Long? = try {
        OffsetDateTime.parse(iso).toInstant().toEpochMilli()
    } catch (_: Exception) {
        try { Instant.parse(iso).toEpochMilli() } catch (_: Exception) { null }
    }
}
