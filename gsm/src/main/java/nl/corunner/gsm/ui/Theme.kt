package nl.corunner.gsm.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
    primary = Color(0xFFB03A0A), onPrimary = Color.White, primaryContainer = Color(0xFFFFDBCE), onPrimaryContainer = Color(0xFF380C00),
    secondary = Color(0xFF75584D), onSecondary = Color.White, secondaryContainer = Color(0xFFFFD3C2), onSecondaryContainer = Color(0xFF2B160E), tertiary = Color(0xFF5B4A9E),
    background = Color(0xFFFFF8F5), surface = Color(0xFFFFF8F5), surfaceContainerLow = Color(0xFFFBF1ED), surfaceContainer = Color(0xFFF6EBE6), surfaceContainerHigh = Color(0xFFF0E4DF), surfaceContainerHighest = Color(0xFFEADED9),
    surfaceVariant = Color(0xFFEFDFD8), outline = Color(0xFF85736C), outlineVariant = Color(0xFFD8C2BA), onSurface = Color(0xFF221A16), onSurfaceVariant = Color(0xFF53433D),
)
private val Dark: ColorScheme = darkColorScheme(
    primary = Color(0xFFFFB59A), onPrimary = Color(0xFF5B1A00), primaryContainer = Color(0xFF7F2A05), onPrimaryContainer = Color(0xFFFFDBCE),
    secondary = Color(0xFFE6BEB0), onSecondary = Color(0xFF432A21), secondaryContainer = Color(0xFF5C4036), onSecondaryContainer = Color(0xFFFFDBCE), tertiary = Color(0xFFCBBEFF),
    background = Color(0xFF16110F), surface = Color(0xFF16110F), surfaceContainerLow = Color(0xFF1D1714), surfaceContainer = Color(0xFF231C19), surfaceContainerHigh = Color(0xFF2E2623), surfaceContainerHighest = Color(0xFF39302D),
    surfaceVariant = Color(0xFF53433D), outline = Color(0xFFA08D85), outlineVariant = Color(0xFF53433D), onSurface = Color(0xFFF0DFD9), onSurfaceVariant = Color(0xFFD8C2BA),
)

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
