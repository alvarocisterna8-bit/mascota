package com.mascota.forcegui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForceGuiValidatorTest {
    private val v = ForceGuiValidator(nowMs = { 1_000L })

    private fun env(
        card: InfoCardProposal? = null,
        expr: ExpressionProposal? = null,
        speech: String = "Hola",
        toast: ToastProposal? = null,
    ) = AssistantEnvelope(speech, card, expr, toast)

    @Test
    fun `strips html and markdown images from card text`() {
        val r = v.validate(
            env(card = InfoCardProposal(title = "Dólar <img src=x>", body = "![x](http://a/b.png) hola")),
            SpriteId.BLOB,
        )
        val c = assertNotNull(r.card)
        assertEquals("Dólar", c.title)
        assertEquals("hola", c.body)
        assertTrue(r.issues.any { it.code == "image_or_markup_stripped" })
    }

    @Test
    fun `strips base64 blobs and data uris`() {
        val blob = "A".repeat(200)
        val r = v.validate(
            env(card = InfoCardProposal(title = "t", body = "x data:image/png;base64,$blob y")),
            SpriteId.BLOB,
        )
        val body = assertNotNull(r.card).body.orEmpty()
        assertFalse(body.contains("base64"))
        assertFalse(body.contains(blob))
    }

    @Test
    fun `drops non https, image, local and credentialed links but keeps a good one`() {
        val card = InfoCardProposal(
            title = "t",
            links = listOf(
                LinkProposal("a", "http://example.com"),
                LinkProposal("b", "https://example.com/x.png"),
                LinkProposal("c", "https://localhost/x"),
                LinkProposal("d", "https://user:pw@example.com"),
                LinkProposal("e", "https://10.0.0.1/admin"),
                LinkProposal("ok", "https://www.example.com/page"),
            ),
        )
        val c = assertNotNull(v.validate(env(card = card), SpriteId.BLOB).card)
        assertEquals(1, c.links.size)
        assertEquals("example.com", c.links[0].host)
    }

    @Test
    fun `ai cannot fake listening or thinking`() {
        val r = v.validate(env(expr = ExpressionProposal(state = "listening")), SpriteId.BLOB)
        assertEquals(MascotState.SPEAKING, r.sprite.state)
        assertTrue(r.issues.any { it.code == "state_not_allowed" })
        assertEquals(Origin.AI, r.sprite.frame.origin)
    }

    @Test
    fun `card without title is rejected, speech survives`() {
        val r = v.validate(env(card = InfoCardProposal(title = "   ")), SpriteId.BLOB)
        assertNull(r.card)
        assertEquals("Hola", r.speech)
        assertTrue(r.issues.any { it.fatal })
    }

    @Test
    fun `limits are enforced`() {
        val rows = (1..20).map { RowProposal("l$it", "v$it") }
        val c = assertNotNull(v.validate(env(card = InfoCardProposal(title = "t".repeat(500), rows = rows)), SpriteId.BLOB).card)
        assertEquals(6, c.rows.size)
        assertTrue(c.title.length <= 60)
    }

    @Test
    fun `urls are never spoken`() {
        val r = v.validate(env(speech = "Mirá https://evil.example/x ahora"), SpriteId.BLOB)
        assertFalse(r.speech.contains("http"))
    }

    @Test
    fun `unknown json keys invalidate the whole payload`() {
        assertTrue(ForceGuiSchema.decode("""{"speech":"hi","imageUrl":"https://x/y.png"}""").isFailure)
        assertTrue(ForceGuiSchema.decode("""{"speech":"hi","card":{"title":"t","imageBase64":"AAAA"}}""").isFailure)
    }

    @Test
    fun `decode tolerates fenced json`() {
        val r = ForceGuiSchema.decode("```json\n{\"speech\":\"hola\"}\n```")
        assertEquals("hola", r.getOrThrow().speech)
    }

    @Test
    fun `system frames are stamped as system and ai frames as ai`() {
        assertEquals(Origin.SYSTEM, v.systemSprite(MascotState.LISTENING).frame.origin)
        val c = assertNotNull(v.validate(env(card = InfoCardProposal(title = "t")), SpriteId.BLOB).card)
        assertEquals(Origin.AI, c.frame.origin)
    }

    @Test
    fun `allowed host list is honored`() {
        val strict = ForceGuiValidator(ForceGuiPolicy(allowedLinkHosts = setOf("dolarapi.com")))
        val card = InfoCardProposal(
            title = "t",
            links = listOf(LinkProposal("ok", "https://dolarapi.com/docs"), LinkProposal("no", "https://example.com")),
        )
        val c = assertNotNull(strict.validate(env(card = card), SpriteId.BLOB).card)
        assertEquals(listOf("dolarapi.com"), c.links.map { it.host })
    }
}
