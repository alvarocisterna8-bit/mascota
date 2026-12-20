package com.mascota.forcegui

import java.util.concurrent.atomic.AtomicLong

/**
 * Vocabulario visual CERRADO de Force GUI.
 *
 * Todo lo que se puede ver en pantalla es una combinación de estos enums + texto saneado.
 * No existe ningún tipo "imagen", "url de imagen", "bitmap" ni "base64" en el contrato:
 * la IA no puede pedir un gráfico que no esté en el catálogo.
 */
enum class Origin { SYSTEM, AI }

enum class MascotState { IDLE, LISTENING, THINKING, SPEAKING, ALERT, HAPPY }

enum class Emotion { NEUTRAL, HAPPY, CURIOUS, FOCUSED, SURPRISED, SAD, ALERT }

/** Catálogo de skins. Los dibuja el renderer (procedural), nunca se cargan por URL. */
enum class SpriteId { BLOB, ROBOT }

/** Íconos permitidos en tarjetas (glifos de texto; no son bitmaps). */
enum class IconId(val glyph: String) {
    INFO("ℹ️"), DOLLAR("💵"), CLOCK("🕒"), WEATHER("⛅"),
    CHECK("✅"), WARNING("⚠️"), LIST("📋"), LINK("🔗"),
}

enum class CardKind { INFO, QUOTE, STEPS, SUMMARY }
enum class Trend { UP, DOWN, FLAT }
enum class ToastKind { INFO, SUCCESS, WARNING, ERROR }

internal object FrameIds {
    private val seq = AtomicLong(0)
    fun next(): Long = seq.incrementAndGet()
}

/**
 * Sello de marco. Solo el validador/gateway puede emitirlo (constructor internal).
 * Todo renderer debe envolver su contenido en un marco construido con este sello.
 */
class FrameStamp internal constructor(
    val id: Long,
    val issuedAtMs: Long,
    val origin: Origin,
)

// ---------------------------------------------------------------------------------------------
// Tipos VALIDADOS. Constructores `internal`: fuera de este módulo (ai, app) es IMPOSIBLE
// fabricar uno. La única forma de obtenerlos es pasar por ForceGuiValidator.
// ---------------------------------------------------------------------------------------------

class ValidatedSprite internal constructor(
    val frame: FrameStamp,
    val spriteId: SpriteId,
    val state: MascotState,
)

class ValidatedEmotion internal constructor(
    val frame: FrameStamp,
    val emotion: Emotion,
    val durationMs: Long,
)

class ValidatedRow internal constructor(
    val label: String,
    val value: String,
    val emphasis: Boolean,
)

class ValidatedLink internal constructor(
    val label: String,
    val url: String,
    val host: String,
)

class ValidatedInfoCard internal constructor(
    val frame: FrameStamp,
    val kind: CardKind,
    val icon: IconId?,
    val title: String,
    val subtitle: String?,
    val rows: List<ValidatedRow>,
    val steps: List<String>,
    val body: String?,
    val links: List<ValidatedLink>,
    val sparkline: List<Float>,
    val trend: Trend?,
    val source: String?,
    val asOfEpochMs: Long?,
    val ttlMs: Long,
)

class ValidatedToast internal constructor(
    val frame: FrameStamp,
    val kind: ToastKind,
    val text: String,
    val durationMs: Long,
)

data class Issue(val code: String, val detail: String, val fatal: Boolean = false)

/** Resultado de validar un [AssistantEnvelope]: lo único que el gateway entrega al engine. */
class ValidatedReply internal constructor(
    val speech: String,
    val sprite: ValidatedSprite,
    val emotion: ValidatedEmotion?,
    val card: ValidatedInfoCard?,
    val toast: ValidatedToast?,
    val issues: List<Issue>,
)
