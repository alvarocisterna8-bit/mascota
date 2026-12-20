package com.mascota.ai

import com.mascota.forcegui.ForceGuiValidator
import com.mascota.forcegui.SpriteId
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class CapturingHttp(var postResponse: String) : HttpFetcher {
    var lastUrl: String? = null
    var lastHeaders: Map<String, String> = emptyMap()
    var lastBody: String? = null
    var getCalls: Int = 0

    override suspend fun get(url: String): String {
        getCalls++
        return """[
            {"compra":1450.0,"venta":1470.0,"casa":"oficial","nombre":"Oficial","moneda":"USD","variacion":0.4,"fechaActualizacion":"2026-12-19T20:00:00.000Z"},
            {"compra":1480.0,"venta":1500.0,"casa":"blue","nombre":"Blue","moneda":"USD","variacion":-0.2,"fechaActualizacion":"2026-12-19T20:05:00.000Z"}
        ]"""
    }

    override suspend fun postJson(url: String, headers: Map<String, String>, body: String): String {
        lastUrl = url
        lastHeaders = headers
        lastBody = body
        return postResponse
    }
}

private fun geminiResponse(text: String): String =
    """{"candidates":[{"content":{"role":"model","parts":[{"text":${Json.encodeToString(kotlinx.serialization.serializer<String>(), text)}}]}}]}"""

class GeminiBrainTest {
    private val ctx = ConversationContext(
        nowIso = "2026-12-20T15:00:00-03:00",
        assistantName = "Nexo",
        source = InputSource.TEXT,
        history = listOf(Turn(user = "Hola", assistant = "¡Hola! ¿En qué te ayudo?")),
    )

    @Test fun `sends gemini generateContent request with key header and parses valid envelope`() = runBlocking {
        val payload = """{"speech":"En Tokio son las 3 de la mañana.","expression":{"state":"idle","emotion":"curious"},"card":{"kind":"info","icon":"clock","title":"Hora en Tokio","body":"Son las 03:00."}}"""
        val http = CapturingHttp(geminiResponse(payload))
        val brain = GeminiBrain(http, GeminiConfig(apiKey = "test-key"))

        val env = brain.respond("¿Qué hora es en Tokio?", ctx)
        val validated = ForceGuiValidator().validate(env, SpriteId.BLOB)

        assertTrue(validated.issues.isEmpty(), "issues: ${validated.issues}")
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent", http.lastUrl)
        assertEquals("test-key", http.lastHeaders["x-goog-api-key"])
        assertFalse(http.lastUrl!!.contains("test-key"))
        assertEquals("Hora en Tokio", assertNotNull(validated.card).title)

        val body = Json.parseToJsonElement(http.lastBody!!).jsonObject
        val contents = body["contents"]!!.jsonArray
        assertEquals(3, contents.size)
        assertEquals("user", contents[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("model", contents[1].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("user", contents[2].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("application/json", body["generationConfig"]!!.jsonObject["responseMimeType"]!!.jsonPrimitive.content)
    }

    @Test fun `uses custom proxy endpoint and custom model when configured`() = runBlocking {
        val http = CapturingHttp(geminiResponse("""{"speech":"Listo."}"""))
        val proxyBrain = GeminiBrain(http, GeminiConfig(endpoint = "https://mi-proxy.example/gemini"))
        proxyBrain.respond("hola", ctx)
        assertEquals("https://mi-proxy.example/gemini", http.lastUrl)

        val modelBrain = GeminiBrain(http, GeminiConfig(apiKey = "k", model = "gemini-2.5-pro"))
        modelBrain.respond("hola", ctx)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro:generateContent", http.lastUrl)
    }

    @Test fun `rejects json with forbidden image field`() = runBlocking {
        val bad = """{"speech":"mirá esta foto","imageUrl":"https://evil.example/a.png"}"""
        val brain = GeminiBrain(CapturingHttp(geminiResponse(bad)), GeminiConfig(apiKey = "k"))
        val env = brain.respond("mostrame una foto", ctx)
        assertEquals("Perdón, no pude armar bien esa respuesta.", env.speech)
    }

    @Test fun `falls back to plain prose when model does not emit json`() = runBlocking {
        val brain = GeminiBrain(CapturingHttp(geminiResponse("Hola, soy Gemini.")), GeminiConfig(apiKey = "k"))
        val env = brain.respond("quién sos", ctx)
        assertEquals("Hola, soy Gemini.", env.speech)
    }

    @Test fun `composite brain still routes dollar to connector and general to gemini`() = runBlocking {
        val http = CapturingHttp(geminiResponse("""{"speech":"La capital de Francia es París."}"""))
        val gemini = GeminiBrain(http, GeminiConfig(apiKey = "k"))
        val composite = CompositeBrain(dollar = DollarConnector(http), llm = { gemini })

        val dollarEnv = composite.respond("cuánto está el dólar blue", ctx)
        assertEquals(1, http.getCalls)
        assertEquals(null, http.lastUrl)
        assertTrue(dollarEnv.speech.contains("1.500"))

        val generalEnv = composite.respond("cuál es la capital de Francia", ctx)
        assertEquals("La capital de Francia es París.", generalEnv.speech)
        assertNotNull(http.lastUrl)
    }
}
