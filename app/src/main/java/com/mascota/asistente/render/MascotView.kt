package com.mascota.asistente.render

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mascota.forcegui.Emotion
import com.mascota.forcegui.MascotState
import com.mascota.forcegui.SpriteId
import com.mascota.forcegui.ValidatedEmotion
import com.mascota.forcegui.ValidatedSprite
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Parámetros de cara derivados de (estado, emoción). Pura: se puede testear. */
internal data class Face(
    val eyeOpen: Float = 1f,
    val eyeHappy: Boolean = false,
    val mouthOpen: Float = 0f,
    val smile: Float = 0.35f,
    val brow: Float = 0f,
    val body: Color = Color(0xFF7FD6C2),
    val ring: Color? = null,
    val thinkingDots: Boolean = false,
    val talking: Boolean = false,
    val badge: String? = null,
)

internal object FaceMapper {
    fun map(state: MascotState, emotion: Emotion?): Face {
        var f = when (state) {
            MascotState.IDLE -> Face()
            MascotState.LISTENING -> Face(eyeOpen = 1.25f, mouthOpen = 0.15f, smile = 0.1f, body = Color(0xFF8EC5FF), ring = Color(0xFF3B82F6))
            MascotState.THINKING -> Face(eyeOpen = 0.8f, smile = 0f, brow = -0.3f, body = Color(0xFFC9B6FF), thinkingDots = true)
            MascotState.SPEAKING -> Face(smile = 0.3f, talking = true, body = Color(0xFF7FD6C2))
            MascotState.ALERT -> Face(eyeOpen = 1.3f, mouthOpen = 0.5f, smile = -0.2f, body = Color(0xFFFFB38A), ring = Color(0xFFEF4444), badge = "!")
            MascotState.HAPPY -> Face(eyeHappy = true, smile = 0.9f, mouthOpen = 0.3f, body = Color(0xFFFFE08A))
        }
        when (emotion) {
            Emotion.HAPPY -> f = f.copy(eyeHappy = true, smile = max(f.smile, 0.8f))
            Emotion.SAD -> f = f.copy(smile = -0.6f, brow = 0.4f)
            Emotion.SURPRISED -> f = f.copy(eyeOpen = 1.4f, mouthOpen = 0.7f)
            Emotion.CURIOUS -> f = f.copy(brow = 0.4f)
            Emotion.FOCUSED -> f = f.copy(eyeOpen = 0.7f, brow = -0.3f)
            Emotion.ALERT -> f = f.copy(eyeOpen = 1.3f, smile = -0.2f, ring = Color(0xFFEF4444))
            Emotion.NEUTRAL, null -> Unit
        }
        return f
    }
}

/** Mascota dentro de su marco Force GUI. `collapsed` = versión reducida. */
@Composable
fun MascotBubble(
    sprite: ValidatedSprite,
    emotion: ValidatedEmotion?,
    micPaused: Boolean,
    collapsed: Boolean,
) {
    val face = FaceMapper.map(sprite.state, emotion?.emotion)
    val t = rememberInfiniteTransition(label = "mascot")
    val slow by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "slow")
    val fast by t.animateFloat(0f, 1f, infiniteRepeatable(tween(420, easing = LinearEasing), RepeatMode.Restart), label = "fast")
    val blink by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart), label = "blink")

    val outer = if (collapsed) 56.dp else 96.dp
    val body = outer * 0.72f
    val bobPx = (sin(slow * 2 * PI) * if (sprite.state == MascotState.IDLE) 3.0 else 1.0).toFloat()
    val shakePx = if (sprite.state == MascotState.ALERT) (sin(fast * 4 * PI) * 4.0).toFloat() else 0f

    Box(Modifier.size(outer), contentAlignment = Alignment.Center) {
        face.ring?.let { ring ->
            Canvas(Modifier.matchParentSize()) {
                val r = size.minDimension / 2f
                drawCircle(
                    color = ring.copy(alpha = (1f - slow) * 0.55f),
                    radius = r * (0.72f + 0.28f * slow),
                    style = Stroke(width = 3.dp.toPx()),
                )
            }
        }
        val shape = if (sprite.spriteId == SpriteId.ROBOT) RoundedCornerShape(26) else CircleShape
        ForceGuiFrame(
            stamp = sprite.frame,
            modifier = Modifier
                .size(body)
                .offset { IntOffset((shakePx * density).roundToInt(), (bobPx * density).roundToInt()) },
            shape = shape,
            description = "Mascota, estado ${sprite.state.name.lowercase()}",
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawFace(face, sprite.spriteId, mouthAnim = if (face.talking) (0.2f + 0.8f * abs01(fast)) else face.mouthOpen, blink = blink, phase = slow)
            }
        }
        if (face.badge != null) {
            Text("❗", fontSize = 16.sp, modifier = Modifier.align(Alignment.TopEnd))
        }
        if (micPaused) {
            Text("🔇", fontSize = 16.sp, modifier = Modifier.align(Alignment.BottomEnd))
        }
    }
}

private fun abs01(x: Float): Float = (sin(x * 2 * PI).toFloat() + 1f) / 2f

private fun DrawScope.drawFace(f: Face, sprite: SpriteId, mouthAnim: Float, blink: Float, phase: Float) {
    val w = size.width
    val h = size.height
    val dark = Color(0xFF1B1B2F)

    // cuerpo
    if (sprite == SpriteId.ROBOT) {
        drawRoundRect(f.body, cornerRadius = CornerRadius(w * 0.2f))
        drawLine(dark, Offset(w * 0.5f, 0f), Offset(w * 0.5f, h * 0.1f), strokeWidth = w * 0.025f)
        drawCircle(Color(0xFFEF4444), radius = w * 0.04f, center = Offset(w * 0.5f, h * 0.1f))
    } else {
        drawCircle(f.body)
    }

    // ojos
    val eyeR = w * 0.07f * f.eyeOpen
    val eyeY = h * 0.42f
    val squash = if (blink > 0.965f && !f.eyeHappy) 0.12f else 1f
    for (cx in listOf(w * 0.33f, w * 0.67f)) {
        if (f.eyeHappy) {
            drawArc(
                color = dark, startAngle = 200f, sweepAngle = 140f, useCenter = false,
                topLeft = Offset(cx - eyeR, eyeY - eyeR), size = Size(eyeR * 2, eyeR * 2),
                style = Stroke(width = w * 0.03f, cap = StrokeCap.Round),
            )
        } else {
            drawOval(dark, topLeft = Offset(cx - eyeR, eyeY - eyeR * squash), size = Size(eyeR * 2, eyeR * 2 * squash))
        }
    }

    // cejas
    if (f.brow != 0f) {
        val by = eyeY - eyeR * 2.0f
        val tilt = f.brow * eyeR
        drawLine(dark, Offset(w * 0.33f - eyeR, by + tilt), Offset(w * 0.33f + eyeR, by - tilt), strokeWidth = w * 0.025f, cap = StrokeCap.Round)
        drawLine(dark, Offset(w * 0.67f - eyeR, by - tilt), Offset(w * 0.67f + eyeR, by + tilt), strokeWidth = w * 0.025f, cap = StrokeCap.Round)
    }

    // boca
    val mx = w * 0.5f
    val my = h * 0.68f
    val mw = w * 0.26f
    if (mouthAnim > 0.05f) {
        val mh = h * 0.14f * min(mouthAnim, 1f) + 2f
        drawOval(dark, topLeft = Offset(mx - mw / 2, my - mh / 2), size = Size(mw, mh))
    } else {
        val path = Path().apply {
            moveTo(mx - mw / 2, my)
            quadraticTo(mx, my + f.smile * h * 0.14f, mx + mw / 2, my)
        }
        drawPath(path, dark, style = Stroke(width = w * 0.03f, cap = StrokeCap.Round))
    }

    // puntos de "pensando"
    if (f.thinkingDots) {
        for (i in 0 until 3) {
            val a = phase * 2 * PI + i * 2 * PI / 3
            drawCircle(dark.copy(alpha = 0.7f), radius = w * 0.035f, center = Offset(w * 0.5f + (cos(a) * w * 0.14f).toFloat(), h * 0.14f + (sin(a) * h * 0.05f).toFloat()))
        }
    }
}
