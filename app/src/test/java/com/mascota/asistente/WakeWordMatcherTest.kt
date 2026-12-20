package com.mascota.asistente

import com.mascota.asistente.voice.wake.HeardWord
import com.mascota.asistente.voice.wake.WakeConfig
import com.mascota.asistente.voice.wake.WakeNameRules
import com.mascota.asistente.voice.wake.WakeWordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class WakeWordMatcherTest {
    private fun m(phrase: String, sens: Int, aliases: List<String> = emptyList()) =
        WakeWordMatcher(WakeConfig(phrase, aliases, sens))

    private fun w(vararg p: Pair<String, Float>) = p.map { HeardWord(it.first, it.second) }

    @Test fun `exact match above threshold fires`() {
        assertNotNull(m("nexo", 60).match(w("nexo" to 0.9f)))
    }

    @Test fun `accents and case are ignored`() {
        assertNotNull(m("Nexó", 60).match(w("NEXO" to 0.9f)))
    }

    @Test fun `low confidence is rejected at low sensitivity but accepted at high`() {
        assertNull(m("nexo", 20).match(w("nexo" to 0.7f)))   // umbral 0.81
        assertNotNull(m("nexo", 90).match(w("nexo" to 0.5f))) // umbral ~0.495
    }

    @Test fun `unknown words never fire`() {
        assertNull(m("nexo", 100).match(w("[unk]" to 1f, "hola" to 1f)))
    }

    @Test fun `fuzzy match only at high sensitivity`() {
        assertNull(m("mochi", 50).match(w("mochy" to 0.9f)))
        assertNotNull(m("mochi", 80).match(w("mochy" to 0.9f)))
    }

    @Test fun `multi word phrase needs the whole sequence`() {
        val matcher = m("hey mochi", 60)
        assertNotNull(matcher.match(w("eh" to 1f, "hey" to 0.9f, "mochi" to 0.9f)))
        assertNull(matcher.match(w("hey" to 0.9f)))
    }

    @Test fun `aliases also fire`() {
        assertNotNull(m("nexo", 60, listOf("necso")).match(w("necso" to 0.9f)))
    }

    @Test fun `name rules reject short and common names`() {
        assertNotNull(WakeNameRules.validate("ok"))
        assertNotNull(WakeNameRules.validate("hola"))
        assertNull(WakeNameRules.validate("Nexo"))
        assertEquals(listOf("nexo", "necso"), m("nexo", 60, listOf("necso")).grammarTokens)
    }
}
