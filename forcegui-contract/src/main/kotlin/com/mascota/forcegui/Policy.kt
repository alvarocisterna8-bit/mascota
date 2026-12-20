package com.mascota.forcegui

/** Límites y listas blancas del pipeline. Todo configurable, todo con defaults conservadores. */
data class ForceGuiPolicy(
    val maxSpeechChars: Int = 300,
    val maxTitle: Int = 60,
    val maxSubtitle: Int = 80,
    val maxRows: Int = 6,
    val maxLabel: Int = 32,
    val maxValue: Int = 48,
    val maxSteps: Int = 6,
    val maxStepChars: Int = 90,
    val maxBody: Int = 240,
    val maxLinks: Int = 3,
    val maxLinkLabel: Int = 32,
    val maxUrlLength: Int = 300,
    val maxSparkPoints: Int = 30,
    val maxSource: Int = 40,
    val maxToast: Int = 90,
    val defaultCardTtlMs: Long = 25_000,
    val maxCardTtlMs: Long = 120_000,
    val defaultToastMs: Long = 3_000,
    val maxToastMs: Long = 8_000,
    val maxEmotionMs: Long = 6_000,
    /** LISTENING y THINKING son del sistema: la IA no puede fingirlos. */
    val aiAllowedStates: Set<MascotState> = setOf(
        MascotState.IDLE, MascotState.SPEAKING, MascotState.ALERT, MascotState.HAPPY,
    ),
    /** Un enlace directo a una imagen es una imagen por la puerta de atrás. */
    val blockedLinkExtensions: Set<String> = setOf(
        ".png", ".jpg", ".jpeg", ".gif", ".webp", ".svg", ".bmp", ".avif", ".ico", ".heic",
    ),
    /** null = cualquier host https. Poné un set para modo "solo fuentes aprobadas". */
    val allowedLinkHosts: Set<String>? = null,
    val fallbackSpeech: String = "Listo, te lo muestro en pantalla.",
)
