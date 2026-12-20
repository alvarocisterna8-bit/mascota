package com.mascota.asistente.voice.wake

import java.text.Normalizer
import java.util.Locale
import kotlin.math.min

data class HeardWord(val word: String, val confidence: Float)

object WakeText {
    private val marks = Regex("\\p{M}+")
    private val nonAlnum = Regex("[^a-z0-9 ]")
    private val spaces = Regex("\\s+")

    fun normalize(s: String): String =
        spaces.replace(
            nonAlnum.replace(marks.replace(Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD), ""), " "),
            " ",
        ).trim()
}

/** Reglas para el nombre elegido por el usuario: evita nombres que disparan falsos positivos. */
object WakeNameRules {
    private val common = setOf("hola", "casa", "telefono", "ok google", "gracias", "buenas", "dale", "si", "no")

    /** @return mensaje de error o null si el nombre es aceptable. */
    fun validate(raw: String): String? {
        val n = WakeText.normalize(raw)
        return when {
            n.length < 4 -> "Muy corto: usá al menos 4 letras (ideal 2 o 3 sílabas)"
            n.length > 24 -> "Muy largo: máximo 24 caracteres"
            n.split(' ').size > 3 -> "Máximo 3 palabras"
            n in common -> "Es una palabra demasiado común y se activaría sola"
            else -> null
        }
    }
}

/**
 * Decide si lo que oyó el reconocedor es la palabra clave. Lógica pura (testeable en JVM).
 *
 * Sensibilidad (0..100):
 *  - umbral de confianza: 0.90 (sens 0) -> 0.45 (sens 100)
 *  - tolerancia fonética (distancia de Levenshtein por palabra): 0 por debajo de 40;
 *    hasta 1 entre 40 y 74 (palabras de 7+ letras); y 1 o 2 desde 75 según el largo.
 */
class WakeWordMatcher(private val config: WakeConfig) {
    private val sens = config.sensitivity.coerceIn(0, 100)
    private val minConfidence = 0.90f - 0.45f * (sens / 100f)

    private val targets: List<List<String>> = (listOf(config.phrase) + config.aliases)
        .map { WakeText.normalize(it).split(' ').filter(String::isNotEmpty) }
        .filter { it.isNotEmpty() }

    /** Palabras distintas de la gramática (para el reconocedor restringido). */
    val grammarTokens: List<String> = targets.flatMap { it + it.joinToString(" ") }.distinct()

    fun match(words: List<HeardWord>): WakeEvent? {
        val heard = words
            .map { HeardWord(WakeText.normalize(it.word), it.confidence) }
            .filter { it.word.isNotEmpty() && it.word != "unk" }
        for (target in targets) {
            for (start in 0..(heard.size - target.size)) {
                var ok = true
                var conf = 1f
                for (i in target.indices) {
                    val h = heard[start + i]
                    if (!wordMatches(h.word, target[i])) { ok = false; break }
                    conf = min(conf, h.confidence)
                }
                if (ok && conf >= minConfidence) {
                    return WakeEvent(heard.joinToString(" ") { it.word }, conf)
                }
            }
        }
        return null
    }

    private fun wordMatches(heard: String, target: String): Boolean {
        if (heard == target) return true
        val allowed = maxDistance(target.length)
        return allowed > 0 && levenshtein(heard, target) <= allowed
    }

    private fun maxDistance(len: Int): Int = when {
        sens < 40 -> 0
        sens < 75 -> if (len >= 7) 1 else 0
        else -> if (len >= 9) 2 else if (len >= 5) 1 else 0
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length]
    }
}
