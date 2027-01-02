package nl.corunner.gsm.ui

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import nl.corunner.plan.Motion
import nl.corunner.plan.Pt
import nl.corunner.plan.Side
import kotlin.math.floor
import kotlin.math.roundToInt

/** Een figuurtje dat de oefening voordoet. Tikken zet het stil of weer aan. [rest]: begint stil, bijvoorbeeld als je klaar bent. */
@Composable
fun MotionView(motion: Motion, name: String, rest: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Wie animaties uitzet op de telefoon, krijgt een stil prentje.
    val still = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    var playing by remember(rest) { mutableStateOf(!rest && !still) }
    var round by remember(motion) { mutableDoubleStateOf(0.3) }
    var seen by remember { mutableStateOf(false) }
    // Buiten beeld beweegt er niets: dat spaart batterij.
    LaunchedEffect(motion, playing, seen) {
        var last = 0L
        while (playing && seen) withFrameNanos { now ->
            if (last > 0) round += (now - last).coerceAtMost(100_000_000) / 1e9 / motion.seconds
            last = now
        }
    }
    val c = MaterialTheme.colorScheme
    val near = c.primary
    val far = lerp(c.primary, c.surfaceContainerLow, 0.5f)
    Canvas(
        modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainerLow)
            .clickable(onClickLabel = if (playing) "Zet stil" else "Speel af") { playing = !playing }.semantics { contentDescription = "$name, voorgedaan" }
            .onGloballyPositioned { seen = it.boundsInWindow().height > 0 },
    ) { figure(motion, round, near, far, c.outlineVariant, c.onSurface) }
}

private fun DrawScope.figure(m: Motion, round: Double, near: Color, far: Color, decor: Color, dark: Color) {
    val p = m.at(round)
    val (left, bottom, width, height) = m.frame
    val s = minOf(size.width / width, size.height / height).toFloat()
    val eye = if (m.ahead > 0) p.hip.x else 0.0
    val middle = eye + left + width / 2
    fun on(q: Pt) = Offset(size.width / 2 + ((q.x - middle) * s).toFloat(), size.height - ((q.y - bottom) * s).toFloat())
    fun line(a: Pt, b: Pt, thick: Double, color: Color) = drawLine(color, on(a), on(b), (thick * s).toFloat(), StrokeCap.Round)
    fun dot(q: Pt, r: Double, color: Color) = drawCircle(color, (r * s).toFloat(), on(q))

    val half = size.width / s / 2 + 8
    line(Pt(middle - half, -1.0), Pt(middle + half, -1.0), 1.6, decor)
    if (m.ahead > 0) {
        // Streepjes die een geheel aantal keer in een ronde passen: zo zie je geen sprong als het opnieuw begint.
        val step = m.ahead / maxOf(1, (m.ahead / 24).roundToInt())
        var x = floor((middle - half) / step) * step
        while (x < middle + half) {
            line(Pt(x, -4.5), Pt(x + 6, -4.5), 1.6, decor)
            x += step
        }
    }
    m.poles.forEach { (x0, y0, x1, y1) -> line(Pt(x0, y0), Pt(x1, y1), 3.0, decor) }
    m.blocks.forEach { (x, y, w, h) -> drawRoundRect(decor, on(Pt(x, y + h)), Size((w * s).toFloat(), (h * s).toFloat()), CornerRadius(2 * s)) }

    fun arm(l: Side, color: Color, weight: Boolean) {
        line(l.shoulder, l.elbow, 6.0, color)
        line(l.elbow, l.hand, 5.0, color)
        if (weight) dot(l.hand - Pt(0.0, 6.0), 5.0, dark)
    }
    fun leg(l: Side, color: Color) {
        line(l.hip, l.knee, 8.5, color)
        line(l.knee, l.ankle, 6.5, color)
        line(l.heel, l.toe, 4.5, color)
    }
    arm(p.right, far, m.weightRight)
    leg(p.right, if (m.sameLegs) near else far)
    line(p.hip, p.shoulder, if (m.wide > 0) m.wide * 0.95 else 12.0, near)
    dot(p.head, 7.5, near)
    leg(p.left, near)
    m.band?.let { f -> line(p.left.hip + (p.left.knee - p.left.hip) * f, p.right.hip + (p.right.knee - p.right.hip) * f, 3.5, dark) }
    arm(p.left, if (m.wide > 0) far else near, m.weightLeft)
}
