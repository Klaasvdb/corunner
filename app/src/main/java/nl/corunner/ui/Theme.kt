package nl.corunner.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import kotlin.math.roundToInt

val Pink = Color(0xFFFF5FA2)
val SoftPink = Color(0xFFFF8FBF)
val OnPink = Color(0xFF2B0014)

/** Knoppen en de lege rest van een ring. */
val Plum = Color(0xFF38222D)
val Quiet = Color(0xFFCDB7C1)

private val Colors = ColorScheme(
    primary = Pink, primaryDim = Color(0xFFE04C8B), primaryContainer = Color(0xFF6B1F42), onPrimary = OnPink, onPrimaryContainer = Color(0xFFFFD9E6),
    secondary = SoftPink, secondaryDim = Color(0xFFD9769F), secondaryContainer = Color(0xFF4F2A3A), onSecondary = OnPink, onSecondaryContainer = Color(0xFFFFD9E6),
    surfaceContainerLow = Color(0xFF261820), surfaceContainer = Plum, surfaceContainerHigh = Color(0xFF482D3A), onSurface = Color.White, onSurfaceVariant = Quiet,
    outline = Color(0xFF9A808B), outlineVariant = Color(0xFF5E4752),
)

@Composable
fun CorunnerTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Colors, content = content)

private val BAND = listOf(
    Color(0x00FFB3A7), Color(0x99FFB3A7), Color(0x99FFE0A3), Color(0x99BFEBC0), Color(0x99B5D8FF), Color(0x99D6C2FF), Color(0x00D6C2FF),
)

/** Een keer vooraf getekend; daarna schuift enkel het plaatje nog. Dat is lichter dan elk beeld een nieuw kleurverloop. */
private val Band by lazy {
    val n = 96
    val px = IntArray(n) { i ->
        val at = i / (n - 1f) * (BAND.size - 1)
        val k = at.toInt().coerceAtMost(BAND.size - 2)
        lerp(BAND[k], BAND[k + 1], at - k).toArgb()
    }
    Bitmap.createBitmap(px, n, 1, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Een zachte regenboog die een keer voorbijglijdt. Enkel als versiering, dus nooit om iets te vertellen. */
@Composable
fun Modifier.glow(strength: Float = 1f): Modifier {
    val at = remember { Animatable(0f) }
    LaunchedEffect(Unit) { at.animateTo(1f, tween(1800, delayMillis = 500, easing = LinearEasing)) }
    return drawWithContent {
        drawContent()
        val t = at.value
        if (t <= 0f || t >= 1f) return@drawWithContent
        val wide = size.width * 0.55f
        val left = -wide + (size.width + wide) * t
        clipRect { drawImage(Band, dstOffset = IntOffset(left.roundToInt(), 0), dstSize = IntSize(wide.roundToInt(), size.height.roundToInt()), alpha = strength) }
    }
}
