package com.mascota.ai

import com.mascota.forcegui.ForceGuiValidator
import com.mascota.forcegui.SpriteId
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// OJO: valores inventados para tests (no son cotizaciones reales).
private const val FIXTURE = """[
 {"compra":1450.0,"venta":1470.0,"casa":"oficial","nombre":"Oficial","moneda":"USD","variacion":0.4,"fechaActualizacion":"2026-12-19T20:00:00.000Z"},
 {"compra":1480.0,"venta":1500.0,"casa":"blue","nombre":"Blue","moneda":"USD","variacion":-0.2,"fechaActualizacion":"2026-12-19T20:05:00.000Z"},
 {"compra":1470.0,"venta":1475.0,"casa":"bolsa","nombre":"Bolsa","moneda":"USD","variacion":0.0,"fechaActualizacion":"2026-12-19T20:00:00.000Z"},
 {"compra":1.0,"venta":2.0,"casa":"bna","nombre":"BNA","moneda":"USD"}
]"""

private class FakeHttp(var body: String? = FIXTURE, var primaryFails: Boolean = false) : HttpFetcher {
    val urls = mutableListOf<String>()
    override suspend fun get(url: String): String {
        urls += url
        if (primaryFails && url.contains("ambito")) throw java.io.IOException("boom")
        return body ?: throw java.io.IOException("offline")
    }
    override suspend fun postJson(url: String, headers: Map<String, String>, body: String): String = error("no usado")
}

class IntentRouterTest {
    private val r = IntentRouter()

    @Test fun `detects dollar and house`() {
        assertEquals(Intent.Dollar(null), r.route("no sé cuánto está el dólar"))
        assertEquals(Intent.Dollar(DollarHouse.BLUE), r.route("¿A cuánto está el dólar blue?"))
        assertEquals(Intent.Dollar(DollarHouse.BOLSA), r.route("dolar MEP hoy"))
        assertEquals(Intent.Dollar(DollarHouse.TARJETA), r.route("cuanto sale el dólar tarjeta"))
    }

    @Test fun `other questions go to general`() {
        assertEquals(Intent.General, r.route("qué hora es en Tokio"))
    }
}

class DollarTest {
    @Test fun `connector parses and falls back to the plain endpoint`() = runBlocking {
        val http = FakeHttp(primaryFails = true)
        val snap = DollarConnector(http).fetch()
        assertEquals(2, http.urls.size)
        assertEquals(1470.0, snap.byHouse(DollarHouse.OFICIAL)?.sell)
    }

    @Test fun `serves stale cache when offline`() = runBlocking {
        var now = 0L
        val http = FakeHttp()
        val c = DollarConnector(http, nowMs = { now })
        c.fetch()
        http.body = null
        now = 10 * 60_000
        val snap = c.fetch(maxAgeMs = 1_000)
        assertTrue(snap.stale)
    }

    @Test fun `fails when offline and nothing cached`() {
        val c = DollarConnector(FakeHttp(body = null))
        assertFailsWith<java.io.IOException> { runBlocking { c.fetch() } }
    }

    @Test fun `built envelope passes the Force GUI validator cleanly`() = runBlocking {
        val snap = DollarConnector(FakeHttp()).fetch()
        val env = DollarEnvelopeBuilder.build(snap, requested = null)
        val reply = ForceGuiValidator().validate(env, SpriteId.BLOB)
        assertTrue(reply.issues.isEmpty(), "issues: ${reply.issues}")

        val card = assertNotNull(reply.card)
        assertEquals("Dólar hoy", card.title)
        assertEquals(listOf("Oficial", "Blue", "MEP", "Brecha vs oficial"), card.rows.map { it.label })
        assertEquals("$1.470 ▲ 0,4%", card.rows[0].value)
        assertEquals("2,0%", card.rows.last().value)
        assertNotNull(card.asOfEpochMs)
        assertTrue(reply.speech.contains("1.470"))
    }

    @Test fun `single house card shows buy sell variation and gap`() = runBlocking {
        val snap = DollarConnector(FakeHttp()).fetch()
        val card = assertNotNull(
            ForceGuiValidator().validate(DollarEnvelopeBuilder.build(snap, DollarHouse.BLUE), SpriteId.BLOB).card,
        )
        assertEquals(listOf("Compra", "Venta", "Variación del día", "Brecha vs oficial"), card.rows.map { it.label })
    }
}
