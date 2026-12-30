package nl.corunner.gsm.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import nl.corunner.shared.Format
import nl.corunner.shared.PaceTrack
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** Van traag naar snel, een tint van licht naar donker; ook te onderscheiden als je geen kleuren ziet. */
val PACE_COLORS = listOf("#F29BC1", "#DE6A9F", "#C2186B", "#8E0F4E", "#570A31")

@Composable
fun PaceLegend(p: PaceTrack, modifier: Modifier = Modifier) = Row(
    modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    val rim = if (isSystemInDarkTheme()) Color.White else Color.Transparent
    Text("Traag ${Format.pace(p.slow)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    // Op een donkere achtergrond heeft de donkerste stap een lichte rand nodig, zoals de lijn op de kaart.
    Row(Modifier.background(rim).padding(1.dp)) {
        PACE_COLORS.forEach { c -> Box(Modifier.size(24.dp, 8.dp).background(Color(android.graphics.Color.parseColor(c)))) }
    }
    Text("snel ${Format.pace(p.fast)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Een punt in een grafiek: [x] van 0 tot 1; [value] null maakt een gat. */
class Dot(val x: Float, val value: Double?)

/** Ronde getallen langs de as. Tempo telt in seconden, dus daar horen halve minuten bij. */
private fun ticks(low: Double, high: Double, seconds: Boolean): List<Double> {
    val span = (high - low).coerceAtLeast(1e-6)
    val step = if (seconds) listOf(5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0).firstOrNull { span / it <= 4 } ?: 600.0 else {
        val p = 10.0.pow(floor(log10(span / 3)))
        listOf(1.0, 2.0, 5.0, 10.0).map { it * p }.first { span / it <= 4 }
    }
    return generateSequence(ceil(low / step) * step) { it + step }.takeWhile { it <= high + 1e-9 }.toList()
}

/**
 * Een reeks in de tijd. Tik of veeg erover om een punt af te lezen; wat je kiest staat boven de grafiek, niet eronder je vinger.
 * [dots] worden als losse punten getekend, [line] als lijn. [flip]: laag staat bovenaan, voor tempo.
 */
@Composable
fun Plot(
    line: List<Dot>, description: String, show: (Double) -> String, modifier: Modifier = Modifier,
    dots: List<Dot> = emptyList(), flip: Boolean = false, minSpan: Double = 1.0, ends: Pair<String, String>? = null, chosen: Int? = null, choose: (Int) -> Unit = {},
) {
    val all = remember(line, dots) { (line + dots).mapNotNull { it.value } }
    if (all.isEmpty()) return
    val (low, high) = remember(all, minSpan) {
        val mid = (all.min() + all.max()) / 2
        val half = maxOf(all.max() - all.min(), minSpan) * 0.56
        (mid - half) to (mid + half)
    }
    val pick = dots.ifEmpty { line }
    val choice by rememberUpdatedState(choose)
    val now by rememberUpdatedState(pick)
    val ink = MaterialTheme.colorScheme.primary
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val back = MaterialTheme.colorScheme.surface
    val text = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = soft)
    val lines = remember(low, high, flip) { ticks(low, high, flip) }

    fun nearest(px: Float, left: Float, width: Float) {
        val at = (px - left) / width
        now.indices.filter { now[it].value != null }.minByOrNull { abs(now[it].x - at) }?.let { choice(it) }
    }
    Canvas(
        modifier.fillMaxWidth().height(190.dp).semantics { contentDescription = description }
            .pointerInput(Unit) { detectTapGestures { nearest(it.x, LEFT.toPx(), size.width - LEFT.toPx() - RIGHT.toPx()) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> nearest(c.position.x, LEFT.toPx(), size.width - LEFT.toPx() - RIGHT.toPx()) } },
    ) {
        val left = LEFT.toPx()
        val wide = size.width - left - RIGHT.toPx()
        val top = 8.dp.toPx()
        val tall = size.height - top - (if (ends == null) 6 else 22).dp.toPx()
        fun at(d: Dot, v: Double) = Offset(left + d.x * wide, (((v - low) / (high - low)).let { if (flip) it else 1 - it } * tall).toFloat() + top)
        for (v in lines) {
            val y = at(Dot(0f, v), v).y
            drawLine(soft.copy(alpha = 0.22f), Offset(left, y), Offset(left + wide, y), 1.dp.toPx())
            val t = text.measure(show(v), style)
            drawText(t, topLeft = Offset(left - 6.dp.toPx() - t.size.width, y - t.size.height / 2))
        }
        if (ends != null) {
            val b = text.measure(ends.second, style)
            drawText(text.measure(ends.first, style), topLeft = Offset(left, size.height - b.size.height))
            drawText(b, topLeft = Offset(left + wide - b.size.width, size.height - b.size.height))
        }
        for (d in dots) d.value?.let { drawCircle(ink.copy(alpha = 0.45f), 4.dp.toPx(), at(d, it)) }
        stroke(line, ink, 2.dp.toPx(), ::at)
        chosen?.let { pick.getOrNull(it) }?.let { d ->
            val p = at(d, d.value ?: return@let)
            drawLine(soft.copy(alpha = 0.6f), Offset(p.x, top), Offset(p.x, top + tall), 1.dp.toPx())
            drawCircle(back, 7.dp.toPx(), p)
            drawCircle(ink, 5.dp.toPx(), p)
        }
    }
}

private val LEFT = 44.dp
private val RIGHT = 10.dp

private fun DrawScope.stroke(line: List<Dot>, color: Color, width: Float, at: (Dot, Double) -> Offset) {
    val path = Path()
    var pen = false
    line.forEachIndexed { i, d ->
        val v = d.value
        if (v == null) {
            pen = false
            return@forEachIndexed
        }
        val p = at(d, v)
        if (pen) path.lineTo(p.x, p.y) else path.moveTo(p.x, p.y)
        // Een los punt tussen twee gaten zou anders onzichtbaar zijn.
        if (!pen && line.getOrNull(i + 1)?.value == null) drawCircle(color, width, p)
        pen = true
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Klein lijntje zonder assen, om in een oogopslag te zien waar het heen gaat. */
@Composable
fun Spark(values: List<Double>, flip: Boolean, minSpan: Double, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val mid = (values.min() + values.max()) / 2
        val span = maxOf(values.max() - values.min(), minSpan)
        val edge = 4.dp.toPx()
        fun at(d: Dot, v: Double) = Offset(edge + d.x * (size.width - 2 * edge), edge + (((v - mid) / span + 0.5).let { if (flip) it else 1 - it } * (size.height - 2 * edge)).toFloat())
        val line = values.mapIndexed { i, v -> Dot(i / (values.size - 1f), v) }
        stroke(line, ink, 2.dp.toPx(), ::at)
        drawCircle(ink, 4.dp.toPx(), at(line.last(), values.last()))
    }
}
