package nl.corunner.gsm.ui

import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.haaik.core.Fmt
import app.haaik.core.Line
import java.time.LocalDate

private val Light: ColorScheme = lightColorScheme(
    primary = Color(0xFFC2186B), onPrimary = Color.White, primaryContainer = Color(0xFFFFE3EE), onPrimaryContainer = Color(0xFF3E0020),
    secondary = Color(0xFF8A4A66), onSecondary = Color.White, secondaryContainer = Color(0xFFFFD0E3), onSecondaryContainer = Color(0xFF3A0B22), tertiary = Color(0xFFC2186B),
    background = Color(0xFFFFF7FA), surface = Color(0xFFFFF7FA), surfaceContainerLow = Color(0xFFFFEFF5), surfaceContainer = Color(0xFFFDEAF1), surfaceContainerHigh = Color(0xFFF8E1EA), surfaceContainerHighest = Color(0xFFF2D9E3),
    surfaceVariant = Color(0xFFF4DCE6), outline = Color(0xFF8B717C), outlineVariant = Color(0xFFDDC0CC), onSurface = Color(0xFF22171C), onSurfaceVariant = Color(0xFF5B4650),
)
private val Dark: ColorScheme = darkColorScheme(
    primary = Color(0xFFFF8FBF), onPrimary = Color(0xFF4A0026), primaryContainer = Color(0xFF6B1F42), onPrimaryContainer = Color(0xFFFFD9E6),
    secondary = Color(0xFFE7B7CA), onSecondary = Color(0xFF45202F), secondaryContainer = Color(0xFF5E3547), onSecondaryContainer = Color(0xFFFFD9E6), tertiary = Color(0xFFFF8FBF),
    background = Color(0xFF161013), surface = Color(0xFF161013), surfaceContainerLow = Color(0xFF1E161A), surfaceContainer = Color(0xFF251B20), surfaceContainerHigh = Color(0xFF30242A), surfaceContainerHighest = Color(0xFF3C2E35),
    surfaceVariant = Color(0xFF54414A), outline = Color(0xFFA28995), outlineVariant = Color(0xFF54414A), onSurface = Color(0xFFF1DEE6), onSurfaceVariant = Color(0xFFD9BFCA),
)

private val BAND = listOf(Color(0x00FFB3A7), Color(0x99FFB3A7), Color(0x99FFE0A3), Color(0x99BFEBC0), Color(0x99B5D8FF), Color(0x99D6C2FF), Color(0x00D6C2FF))

/** Een zachte regenboog die een keer voorbijglijdt. Enkel als versiering, dus nooit om iets te vertellen. */
@Composable
fun Modifier.glow(shape: Shape): Modifier {
    val at = remember { Animatable(0f) }
    LaunchedEffect(Unit) { at.animateTo(1f, tween(1800, delayMillis = 400, easing = LinearEasing)) }
    return clip(shape).drawWithContent {
        drawContent()
        val t = at.value
        if (t <= 0f || t >= 1f) return@drawWithContent
        val wide = size.width * 0.5f
        drawImage(Band, dstOffset = IntOffset((-wide + (size.width + wide) * t).roundToInt(), 0), dstSize = IntSize(wide.roundToInt(), size.height.roundToInt()))
    }
}

/** Een keer vooraf getekend; daarna schuift enkel het plaatje nog. */
private val Band by lazy {
    val n = 96
    val px = IntArray(n) { i ->
        val at = i / (n - 1f) * (BAND.size - 1)
        val k = at.toInt().coerceAtMost(BAND.size - 2)
        lerp(BAND[k], BAND[k + 1], at - k).toArgb()
    }
    Bitmap.createBitmap(px, n, 1, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** De hoofdknop van een scherm. */
@Composable
fun GlowButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Button(onClick, modifier.fillMaxWidth().glow(ButtonDefaults.shape)) { Text(text) }

@Composable
fun CorunnerTheme(content: @Composable () -> Unit) = MaterialTheme(if (isSystemInDarkTheme()) Dark else Light, content = content)

@Composable
fun Glyph(@DrawableRes id: Int, description: String?, modifier: Modifier = Modifier) = Icon(painterResource(id), description, modifier)

@Composable
fun Soft(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
fun Title(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(top = 20.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

/** Rij kerncijfers met hun opschrift. */
@Composable
fun Figures(vararg f: Pair<String, String>, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    f.forEach { (value, label) ->
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** Hoogteprofiel; minstens 30 m bereik, zodat een vlakke streek ook vlak oogt. */
@Composable
fun Heights(line: Line, modifier: Modifier = Modifier) {
    val v = remember(line) {
        if (!line.hasElevation || line.length < 50) return@remember null
        var last = line.ele.first { !it.isNaN() }
        FloatArray(160) { k -> line.ele[line.indexAt(line.length * k / 159)].let { if (!it.isNaN()) last = it; last } }
    } ?: return
    val low = v.min()
    val high = v.max()
    val ink = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = "Hoogteprofiel van ${low.toInt()} tot ${high.toInt()} meter" }) {
        Text("${high.toInt()} m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Canvas(Modifier.fillMaxWidth().height(80.dp)) {
            val span = maxOf(30f, high - low)
            fun x(i: Int) = size.width * i / (v.size - 1)
            fun y(e: Float) = size.height - 2.dp.toPx() - (e - low) / span * (size.height - 4.dp.toPx())
            val path = Path().apply { v.forEachIndexed { i, e -> if (i == 0) moveTo(x(i), y(e)) else lineTo(x(i), y(e)) } }
            val area = Path().apply {
                addPath(path)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(area, ink.copy(alpha = 0.12f))
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            drawPath(path, ink, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text("${low.toInt()} m · 0 km", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(Fmt.dist(line.length), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Kilometers per week; elke staaf met een waarde krijgt haar getal. */
@Composable
fun WeekBars(weeks: List<Pair<LocalDate, Double>>, modifier: Modifier = Modifier) {
    val top = weeks.maxOf { it.second }.coerceAtLeast(0.1)
    val ink = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    Row(modifier.fillMaxWidth().height(130.dp), Arrangement.spacedBy(6.dp), Alignment.Bottom) {
        weeks.forEach { (d, km) ->
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }, horizontalAlignment = Alignment.CenterHorizontally) {
                if (km > 0) Text(Fmt.one(km), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Canvas(Modifier.fillMaxWidth().height((km / top * 84).coerceAtLeast(2.0).dp)) {
                    val w = minOf(size.width, 24.dp.toPx())
                    val left = (size.width - w) / 2
                    val c = if (km > 0) ink else rest
                    drawRoundRect(c, Offset(left, 0f), Size(w, size.height), CornerRadius(4.dp.toPx()))
                    if (size.height > 10.dp.toPx()) drawRect(c, Offset(left, size.height / 2), Size(w, size.height / 2))
                }
                Text("${d.dayOfMonth}/${d.monthValue}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
