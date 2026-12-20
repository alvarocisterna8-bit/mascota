package com.mascota.forcegui

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * Decodificación ESTRICTA de lo que emite el LLM.
 *
 * `ignoreUnknownKeys = false` es el guardarraíl clave: si el modelo inventa un campo
 * (`imageUrl`, `imageBase64`, `html`, `svg`...) el payload completo se rechaza y el gateway
 * muestra el fallback del sistema. No hay "ignorar lo raro y renderizar el resto".
 */
@OptIn(ExperimentalSerializationApi::class)
object ForceGuiSchema {
    val json: Json = Json {
        ignoreUnknownKeys = false
        isLenient = false
        explicitNulls = false
        encodeDefaults = false
    }

    /** Extrae el primer objeto JSON aunque el modelo lo haya envuelto en ```json ... ``` o en prosa. */
    fun extractJson(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        return if (start in 0 until end) raw.substring(start, end + 1) else null
    }

    fun decode(raw: String): Result<AssistantEnvelope> = runCatching {
        val body = extractJson(raw) ?: error("sin objeto JSON")
        json.decodeFromString(AssistantEnvelope.serializer(), body)
    }

    fun encode(env: AssistantEnvelope): String = json.encodeToString(AssistantEnvelope.serializer(), env)

    /** Se inyecta tal cual en el system prompt del LLM. */
    val PROMPT_CONTRACT: String = """
Respondé SIEMPRE con un único objeto JSON (sin texto fuera del JSON, sin bloques de código) con este esquema:
{
  "speech": "texto corto para decir en voz alta (máx 300 caracteres, sin URLs, sin markdown)",
  "expression": { "state": "idle|speaking|alert|happy", "emotion": "neutral|happy|curious|focused|surprised|sad|alert", "durationMs": 2500 },
  "card": {
    "kind": "info|quote|steps|summary", "icon": "info|dollar|clock|weather|check|warning|list|link",
    "title": "máx 60", "subtitle": "máx 80",
    "rows": [ { "label": "máx 32", "value": "máx 48", "emphasis": false } ],
    "steps": [ "máx 6 pasos de 90 caracteres" ],
    "body": "máx 240", "links": [ { "label": "máx 32", "url": "https://..." } ],
    "sparkline": [ 1.0, 2.0 ], "trend": "up|down|flat", "source": "máx 40", "asOf": "ISO-8601", "ttlMs": 25000
  },
  "toast": { "kind": "info|success|warning|error", "text": "máx 90" }
}
"expression", "card" y "toast" son opcionales. "speech" es obligatorio.
Reglas duras (las hace cumplir el sistema; si las violás se descarta TODA la respuesta):
1. Todo lo visual pasa por Force GUI. No existen imágenes: no envíes URLs de imagen, base64, HTML, SVG ni markdown de imagen.
2. No agregues claves fuera del esquema.
3. Solo enlaces https a páginas (nunca a archivos de imagen).
4. No inventes cifras ni fechas. Si un dato en vivo no está en los DATOS provistos, decí que no lo tenés.
5. Máximo 6 filas, 6 pasos, 3 enlaces.
""".trimIndent()
}
