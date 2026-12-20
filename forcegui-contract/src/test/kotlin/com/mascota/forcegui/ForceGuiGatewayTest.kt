package com.mascota.forcegui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class FakeEngine : ForceGuiEngine {
    val calls = mutableListOf<String>()
    override fun renderSprite(sprite: ValidatedSprite) { calls += "sprite:${sprite.state}:${sprite.frame.origin}" }
    override fun renderEmotion(emotion: ValidatedEmotion) { calls += "emotion:${emotion.emotion}" }
    override fun renderInfoCard(card: ValidatedInfoCard) { calls += "card:${card.title}" }
    override fun renderToastOverlay(toast: ValidatedToast) { calls += "toast:${toast.kind}" }
    override fun clearCard() { calls += "clear" }
    override fun setMicPaused(paused: Boolean) { calls += "mic:$paused" }
}

class ForceGuiGatewayTest {
    @Test
    fun `schema violation renders only the system fallback`() {
        val engine = FakeEngine()
        val gw = ForceGuiGateway(engine)
        val r = gw.submitRaw("""{"speech":"x","image":"data:image/png;base64,AAAA"}""")
        assertTrue(r.usedFallback)
        assertEquals(listOf("sprite:ALERT:SYSTEM", "toast:ERROR"), engine.calls)
        assertFalse(r.renderedCard)
    }

    @Test
    fun `valid payload goes through the engine in order`() {
        val engine = FakeEngine()
        val gw = ForceGuiGateway(engine)
        val raw = """{"speech":"Listo","expression":{"emotion":"happy"},"card":{"title":"Dólar","rows":[{"label":"Venta","value":"1"}]}}"""
        val r = gw.submitRaw(raw)
        assertFalse(r.usedFallback)
        assertEquals(listOf("sprite:SPEAKING:AI", "emotion:HAPPY", "card:Dólar"), engine.calls)
    }

    @Test
    fun `card rate limit blocks floods`() {
        val engine = FakeEngine()
        val gw = ForceGuiGateway(engine, maxAiCardsPerMinute = 2, nowMs = { 5_000L })
        val env = AssistantEnvelope("x", card = InfoCardProposal(title = "t"))
        gw.submit(env); gw.submit(env)
        val third = gw.submit(env)
        assertFalse(third.renderedCard)
        assertTrue(third.issues.any { it.code == "rate_limited" })
        assertEquals(2, engine.calls.count { it.startsWith("card:") })
    }

    @Test
    fun `system gui never goes through ai rules`() {
        val engine = FakeEngine()
        val gw = ForceGuiGateway(engine)
        gw.state(MascotState.LISTENING)
        assertEquals(listOf("sprite:LISTENING:SYSTEM"), engine.calls)
    }
}
