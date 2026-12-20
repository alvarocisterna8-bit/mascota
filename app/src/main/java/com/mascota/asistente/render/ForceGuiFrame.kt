package com.mascota.asistente.render

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mascota.forcegui.FrameStamp
import com.mascota.forcegui.Origin

val Ink = Color(0xFF1B1B2F)
val Muted = Color(0xFF667085)

/**
 * MARCO OBLIGATORIO de Force GUI. Todo composable visible (mascota, tarjeta, toast) se dibuja
 * dentro de uno. Solo se puede construir con un [FrameStamp], y ese sello solo lo emite el
 * validador => no hay forma de pintar algo "fuera del sistema".
 *
 * El borde indica el origen: verde = generado por el sistema, azul = respuesta de la IA.
 */
@Composable
fun ForceGuiFrame(
    stamp: FrameStamp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    description: String? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val accent = if (stamp.origin == Origin.AI) Color(0xFF5B8DEF) else Color(0xFF3DBE8B)
    Box(
        modifier = modifier
            .shadow(6.dp, shape)
            .clip(shape)
            .background(Color(0xF5FFFFFF))
            .border(1.5.dp, accent.copy(alpha = 0.85f), shape)
            .semantics { if (description != null) contentDescription = description },
    ) {
        CompositionLocalProvider(LocalContentColor provides Ink) { content() }
    }
}
