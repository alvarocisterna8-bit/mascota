package com.mascota.forcegui

internal data class Cleaned(val text: String, val flagged: Boolean)

/**
 * Deja solo texto plano. Elimina todo lo que podría convertirse en una imagen o en contenido
 * invisible/engañoso: HTML, markdown de imagen, data-URIs, blobs base64, caracteres de control
 * y de dirección bidi.
 */
internal object TextSanitizer {
    private val invisible = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2064\\u2066-\\u2069\\uFEFF]")
    private val control = Regex("[\\p{Cntrl}&&[^\\n]]")
    private val mdImage = Regex("!\\[[^\\]]*]\\([^)]*\\)")
    private val dataUri = Regex("data:[a-zA-Z]+/[a-zA-Z0-9.+-]+[;,]", RegexOption.IGNORE_CASE)
    private val htmlTag = Regex("<[^>]{0,200}>")
    private val blob = Regex("[A-Za-z0-9+/=]{80,}")
    private val spaces = Regex("[ \\t]+")

    fun clean(input: String, max: Int, multiline: Boolean = false): Cleaned {
        var flagged = false
        var s = input

        fun strip(r: Regex, flag: Boolean) {
            if (r.containsMatchIn(s)) {
                if (flag) flagged = true
                s = r.replace(s, "")
            }
        }

        strip(invisible, flag = false)
        strip(control, flag = false)
        strip(mdImage, flag = true)
        strip(dataUri, flag = true)
        strip(htmlTag, flag = true)
        strip(blob, flag = true)

        s = if (multiline) {
            s.lines().joinToString("\n") { spaces.replace(it, " ").trim() }.trim()
        } else {
            spaces.replace(s.replace('\n', ' '), " ").trim()
        }

        if (s.length > max) {
            var cut = s.take(max - 1)
            if (cut.isNotEmpty() && Character.isHighSurrogate(cut.last())) cut = cut.dropLast(1)
            s = cut.trimEnd() + "…"
        }
        return Cleaned(s, flagged)
    }
}
