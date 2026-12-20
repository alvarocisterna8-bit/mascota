package com.mascota.ai

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.IOException

@Serializable
private data class DolarDto(
    val casa: String,
    val nombre: String = "",
    val compra: Double? = null,
    val venta: Double? = null,
    val variacion: Double? = null,
    val fechaActualizacion: String? = null,
)

data class DollarQuote(
    val house: DollarHouse?,
    val name: String,
    val buy: Double?,
    val sell: Double?,
    /** Variación diaria en %, tal cual la informa la fuente (null si el endpoint no la trae). */
    val variationPct: Double?,
    val updatedAtIso: String?,
)

data class DollarSnapshot(
    val quotes: List<DollarQuote>,
    val fetchedAtMs: Long,
    val sourceName: String,
    val sourceUrl: String,
    /** true = no hubo red y se devuelve el último dato guardado. */
    val stale: Boolean = false,
) {
    fun byHouse(h: DollarHouse): DollarQuote? = quotes.firstOrNull { it.house == h }
}

/**
 * Conector de datos en vivo (Argentina) sobre DolarApi.com.
 *  - Primario: /v1/ambito/dolares  -> trae `variacion` y `fechaActualizacion`.
 *  - Respaldo: /v1/dolares         -> sin variación.
 * Para otro país, cambiá baseUrl/paths (hay subdominios por país) o implementá otro conector con la misma forma.
 */
class DollarConnector(
    private val http: HttpFetcher,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val baseUrl: String = "https://dolarapi.com",
) {
    private val json = Json { ignoreUnknownKeys = true } // API externa: tolerante (a diferencia del esquema de la IA)
    @Volatile private var cache: DollarSnapshot? = null

    suspend fun fetch(maxAgeMs: Long = 60_000): DollarSnapshot {
        cache?.takeIf { nowMs() - it.fetchedAtMs < maxAgeMs }?.let { return it }
        return try {
            val quotes = try {
                parse(http.get("$baseUrl/v1/ambito/dolares"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                parse(http.get("$baseUrl/v1/dolares"))
            }
            if (quotes.isEmpty()) throw IOException("La fuente no devolvió cotizaciones")
            DollarSnapshot(quotes, nowMs(), "DolarApi · Ámbito", "https://dolarapi.com").also { cache = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cache?.copy(stale = true) ?: throw e
        }
    }

    private fun parse(body: String): List<DollarQuote> =
        json.decodeFromString(ListSerializer(DolarDto.serializer()), body).map { d ->
            DollarQuote(
                house = DollarHouse.entries.firstOrNull { it.apiCasa == d.casa },
                name = d.nombre.ifBlank { d.casa },
                buy = d.compra,
                sell = d.venta,
                variationPct = d.variacion,
                updatedAtIso = d.fechaActualizacion,
            )
        }
}
