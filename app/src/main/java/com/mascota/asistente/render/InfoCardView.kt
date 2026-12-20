package com.mascota.asistente.render

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mascota.forcegui.ToastKind
import com.mascota.forcegui.Trend
import com.mascota.forcegui.ValidatedInfoCard
import com.mascota.forcegui.ValidatedToast
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun InfoCardView(
    card: ValidatedInfoCard,
    onDismiss: () -> Unit,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    ForceGuiFrame(card.frame, modifier.fillMaxWidth(), description = "Tarjeta: ${card.title}") {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                card.icon?.let {
                    Text(it.glyph, fontSize = 22.sp)
                    Spacer(Modifier.width(8.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(card.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    card.subtitle?.let { Text(it, fontSize = 12.sp, color = Muted) }
                }
                card.trend?.let { TrendChip(it) }
                Text(
                    "✕",
                    fontSize = 16.sp,
                    modifier = Modifier.clickable(onClick = onDismiss).padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
                )
            }

            card.rows.forEach { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(r.label, fontSize = 13.sp, color = Muted, modifier = Modifier.weight(1f))
                    Text(r.value, fontSize = if (r.emphasis) 17.sp else 14.sp, fontWeight = if (r.emphasis) FontWeight.Bold else FontWeight.Medium)
                }
            }

            if (card.sparkline.size >= 2) Sparkline(card.sparkline, card.trend)

            card.steps.forEachIndexed { i, s -> Text("${i + 1}. $s", fontSize = 13.sp) }
            card.body?.let { Text(it, fontSize = 12.sp, color = Muted) }

            card.links.forEach { l ->
                Text(
                    "🔗 ${l.label} · ${l.host}",
                    fontSize = 12.sp,
                    color = Color(0xFF2563EB),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenLink(l.url) }
                        .background(Color(0xFFEFF4FF))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            val footer = listOfNotNull(
                card.source?.let { "Fuente: $it" },
                card.asOfEpochMs?.let { "actualizado ${formatAsOf(it)}" },
            ).joinToString(" · ")
            if (footer.isNotEmpty()) Text(footer, fontSize = 10.sp, color = Muted)
        }
    }
}

@Composable
private fun TrendChip(t: Trend) {
    val (txt, color) = when (t) {
        Trend.UP -> "▲" to Color(0xFF16A34A)
        Trend.DOWN -> "▼" to Color(0xFFDC2626)
        Trend.FLAT -> "•" to Muted
    }
    Text(txt, color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Sparkline(values: List<Float>, trend: Trend?) {
    val color = when (trend) {
        Trend.UP -> Color(0xFF16A34A)
        Trend.DOWN -> Color(0xFFDC2626)
        else -> Color(0xFF5B8DEF)
    }
    Canvas(Modifier.fillMaxWidth().height(36.dp)) {
        val lo = values.min()
        val hi = values.max()
        val span = (hi - lo).takeIf { it > 1e-6f } ?: 1f
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = size.width * i / (values.size - 1)
            val y = size.height * (1f - (v - lo) / span)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(color, 3.dp.toPx(), Offset(size.width, size.height * (1f - (values.last() - lo) / span)))
    }
}

@Composable
fun ToastView(toast: ValidatedToast, modifier: Modifier = Modifier) {
    val (glyph, tint) = when (toast.kind) {
        ToastKind.INFO -> "ℹ️" to Color(0xFF5B8DEF)
        ToastKind.SUCCESS -> "✅" to Color(0xFF16A34A)
        ToastKind.WARNING -> "⚠️" to Color(0xFFF59E0B)
        ToastKind.ERROR -> "⛔" to Color(0xFFDC2626)
    }
    ForceGuiFrame(toast.frame, modifier, shape = RoundedCornerShape(24.dp), description = "Aviso: ${toast.text}") {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(glyph, fontSize = 14.sp, color = tint)
            Spacer(Modifier.width(8.dp))
            Text(toast.text, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun formatAsOf(epochMs: Long): String {
    val zone = ZoneId.systemDefault()
    val dt = Instant.ofEpochMilli(epochMs).atZone(zone)
    val pattern = if (dt.toLocalDate() == LocalDate.now(zone)) "HH:mm" else "dd/MM HH:mm"
    return DateTimeFormatter.ofPattern(pattern).format(dt)
}
