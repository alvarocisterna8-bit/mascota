package com.mascota.ai

import java.text.Normalizer
import java.util.Locale

enum class DollarHouse(val apiCasa: String, val label: String) {
    OFICIAL("oficial", "Oficial"),
    BLUE("blue", "Blue"),
    BOLSA("bolsa", "MEP"),
    CCL("contadoconliqui", "CCL"),
    MAYORISTA("mayorista", "Mayorista"),
    TARJETA("tarjeta", "Tarjeta"),
    CRIPTO("cripto", "Cripto"),
}

sealed interface Intent {
    /** @param house null = el usuario no especificó (se muestran oficial + blue + MEP). */
    data class Dollar(val house: DollarHouse?) : Intent
    data object General : Intent
}

/**
 * Enrutador determinista. Los datos duros (cotizaciones) NO pasan por el LLM:
 * se piden al conector y se arma la tarjeta por código, así los números nunca se alucinan.
 */
class IntentRouter {
    fun route(text: String): Intent {
        val n = normalize(text)
        val dollar = "dolar" in n || Regex("\\b(blue|mep|ccl|contado con liqui|cotizacion del? (usd|verde))\\b").containsMatchIn(n)
        if (!dollar) return Intent.General
        val house = when {
            "blue" in n -> DollarHouse.BLUE
            Regex("\\b(mep|bolsa)\\b").containsMatchIn(n) -> DollarHouse.BOLSA
            "ccl" in n || "liqui" in n -> DollarHouse.CCL
            "mayorista" in n -> DollarHouse.MAYORISTA
            "tarjeta" in n || "turista" in n || "solidario" in n -> DollarHouse.TARJETA
            "cripto" in n -> DollarHouse.CRIPTO
            "oficial" in n -> DollarHouse.OFICIAL
            else -> null
        }
        return Intent.Dollar(house)
    }

    private fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
}
