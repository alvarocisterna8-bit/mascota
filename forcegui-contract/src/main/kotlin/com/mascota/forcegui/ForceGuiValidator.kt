package com.mascota.forcegui

import java.net.URI
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * Único "fabricante" de objetos renderizables. Dos puertas:
 *  - `system*`  -> estados/toasts que genera la propia app (origen SYSTEM).
 *  - `validate` -> payload de la IA (origen AI), tratado como hostil.
 */
class ForceGuiValidator(
    private val policy: ForceGuiPolicy = ForceGuiPolicy(),
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private fun stamp(origin: Origin) = FrameStamp(FrameIds.next(), nowMs(), origin)

    // ------------------------------------------------------------------ puerta SYSTEM

    fun systemSprite(state: MascotState, sprite: SpriteId = SpriteId.BLOB): ValidatedSprite =
        ValidatedSprite(stamp(Origin.SYSTEM), sprite, state)

    fun systemEmotion(emotion: Emotion, durationMs: Long = 2_500): ValidatedEmotion =
        ValidatedEmotion(stamp(Origin.SYSTEM), emotion, durationMs.coerceIn(300, policy.maxEmotionMs))

    fun systemToast(kind: ToastKind, text: String, durationMs: Long = policy.defaultToastMs): ValidatedToast {
        val t = TextSanitizer.clean(text, policy.maxToast).text.ifBlank { "…" }
        return ValidatedToast(stamp(Origin.SYSTEM), kind, t, durationMs.coerceIn(800, policy.maxToastMs))
    }

    // ------------------------------------------------------------------ puerta AI

    fun validate(env: AssistantEnvelope, skin: SpriteId): ValidatedReply {
        val issues = mutableListOf<Issue>()
        val speech = cleanSpeech(env.speech, issues)

        // (c) expresión: la IA elige entre estados permitidos; LISTENING/THINKING son del sistema.
        val expr = env.expression
        val requested = parseEnum<MascotState>(expr?.state)
        if (requested != null && requested !in policy.aiAllowedStates) {
            issues += Issue("state_not_allowed", "La IA pidió el estado ${requested.name}; reservado al sistema")
        }
        val state = requested?.takeIf { it in policy.aiAllowedStates }
            ?: if (speech.isNotBlank()) MascotState.SPEAKING else MascotState.IDLE
        val sprite = ValidatedSprite(stamp(Origin.AI), skin, state)

        val emotionValue = parseEnum<Emotion>(expr?.emotion)
        if (expr?.emotion != null && emotionValue == null) {
            issues += Issue("emotion_unknown", "Emoción desconocida: ${expr.emotion.take(20)}")
        }
        val emotion = emotionValue?.takeIf { it != Emotion.NEUTRAL }?.let {
            ValidatedEmotion(
                stamp(Origin.AI), it,
                (expr?.durationMs ?: 2_500).coerceIn(300, policy.maxEmotionMs),
            )
        }

        val card = env.card?.let { validateCard(it, issues) }
        val toast = env.toast?.let { validateToast(it, issues) }
        return ValidatedReply(speech, sprite, emotion, card, toast, issues)
    }

    // ------------------------------------------------------------------ internos

    private val urlInText = Regex("https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE)
    private val multiSpace = Regex("\\s+")

    private fun cleanSpeech(raw: String, issues: MutableList<Issue>): String {
        val c = TextSanitizer.clean(raw, policy.maxSpeechChars * 2)
        var t = c.text
        if (c.flagged) issues += Issue("speech_markup_stripped", "El texto hablado traía markup o imagen embebida")
        if (urlInText.containsMatchIn(t)) {
            t = multiSpace.replace(urlInText.replace(t, ""), " ").trim()
            issues += Issue("speech_url_removed", "Las URLs no se leen en voz alta")
        }
        if (t.length > policy.maxSpeechChars) t = t.take(policy.maxSpeechChars - 1).trimEnd() + "…"
        if (t.isBlank()) {
            issues += Issue("speech_empty", "Sin texto hablado; se usa el mensaje por defecto")
            t = policy.fallbackSpeech
        }
        return t
    }

    private fun validateToast(p: ToastProposal, issues: MutableList<Issue>): ValidatedToast? {
        val c = TextSanitizer.clean(p.text, policy.maxToast)
        if (c.flagged) issues += Issue("image_or_markup_stripped", "toast.text contenía markup/imagen embebida")
        if (c.text.isBlank()) {
            issues += Issue("toast_empty", "Toast sin texto", fatal = true)
            return null
        }
        val kind = parseEnum<ToastKind>(p.kind) ?: ToastKind.INFO
        val ms = (p.durationMs ?: policy.defaultToastMs).coerceIn(800, policy.maxToastMs)
        return ValidatedToast(stamp(Origin.AI), kind, c.text, ms)
    }

    private fun validateCard(p: InfoCardProposal, issues: MutableList<Issue>): ValidatedInfoCard? {
        fun txt(field: String, v: String?, max: Int, multiline: Boolean = false): String? {
            if (v == null) return null
            val c = TextSanitizer.clean(v, max, multiline)
            if (c.flagged) issues += Issue("image_or_markup_stripped", "$field contenía markup/imagen embebida")
            return c.text.ifBlank { null }
        }

        val title = txt("title", p.title, policy.maxTitle)
        if (title == null) {
            issues += Issue("card_no_title", "Tarjeta sin título: descartada", fatal = true)
            return null
        }

        val rows = p.rows.take(20).mapNotNull { r ->
            val l = txt("row.label", r.label, policy.maxLabel)
            val v = txt("row.value", r.value, policy.maxValue)
            if (l != null && v != null) ValidatedRow(l, v, r.emphasis) else null
        }.take(policy.maxRows)
        if (p.rows.size > policy.maxRows) issues += Issue("rows_truncated", "Más de ${policy.maxRows} filas")

        val steps = p.steps.take(20).mapNotNull { txt("step", it, policy.maxStepChars) }.take(policy.maxSteps)

        val links = p.links.take(20).mapNotNull { l ->
            val label = txt("link.label", l.label, policy.maxLinkLabel)
            val checked = checkUrl(l.url)
            if (label == null || checked == null) {
                issues += Issue("link_dropped", "Enlace descartado (no https, imagen, host no permitido o inválido)")
                null
            } else {
                ValidatedLink(label, checked.first, checked.second)
            }
        }.take(policy.maxLinks)

        val spark: List<Float> =
            if (p.sparkline.size >= 2 && p.sparkline.all { it.isFinite() }) {
                p.sparkline.takeLast(policy.maxSparkPoints).map { it.toFloat() }
            } else {
                if (p.sparkline.isNotEmpty()) issues += Issue("sparkline_dropped", "Serie inválida (<2 puntos o no finita)")
                emptyList()
            }

        val icon = parseEnum<IconId>(p.icon)
        if (p.icon != null && icon == null) issues += Issue("icon_unknown", "Ícono fuera del catálogo: ${p.icon.take(20)}")

        val asOf = p.asOf?.let { parseInstantMs(it) }
        if (p.asOf != null && asOf == null) issues += Issue("asof_invalid", "asOf no es ISO-8601")

        return ValidatedInfoCard(
            frame = stamp(Origin.AI),
            kind = parseEnum<CardKind>(p.kind) ?: CardKind.INFO,
            icon = icon,
            title = title,
            subtitle = txt("subtitle", p.subtitle, policy.maxSubtitle),
            rows = rows,
            steps = steps,
            body = txt("body", p.body, policy.maxBody, multiline = true),
            links = links,
            sparkline = spark,
            trend = parseEnum<Trend>(p.trend),
            source = txt("source", p.source, policy.maxSource),
            asOfEpochMs = asOf,
            ttlMs = (p.ttlMs ?: policy.defaultCardTtlMs).coerceIn(3_000, policy.maxCardTtlMs),
        )
    }

    /** @return (urlOriginal, hostSinWww) o null si no pasa. */
    private fun checkUrl(raw: String): Pair<String, String>? {
        val s = raw.trim()
        if (s.isEmpty() || s.length > policy.maxUrlLength) return null
        if (s.any { it.isWhitespace() || it.isISOControl() }) return null
        val uri = try { URI(s) } catch (_: Exception) { return null }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.userInfo != null) return null
        val host = uri.host?.lowercase() ?: return null
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) return null
        if (host.contains(':') || IPV4.matches(host)) return null
        if (!host.contains('.')) return null
        val path = uri.path?.lowercase().orEmpty()
        if (policy.blockedLinkExtensions.any { path.endsWith(it) }) return null
        val shown = host.removePrefix("www.")
        policy.allowedLinkHosts?.let { allowed ->
            if (allowed.none { shown == it || shown.endsWith(".$it") }) return null
        }
        return s to shown
    }

    private fun parseInstantMs(s: String): Long? {
        val t = s.trim()
        return try {
            OffsetDateTime.parse(t).toInstant().toEpochMilli()
        } catch (_: DateTimeParseException) {
            try { Instant.parse(t).toEpochMilli() } catch (_: DateTimeParseException) { null }
        }
    }

    private inline fun <reified E : Enum<E>> parseEnum(raw: String?): E? {
        val s = raw?.trim() ?: return null
        return enumValues<E>().firstOrNull { it.name.equals(s, ignoreCase = true) }
    }

    private companion object {
        val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    }
}
