package nl.corunner.map

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import app.haaik.core.Kind
import app.haaik.core.Line
import app.haaik.core.Mercator
import kotlinx.coroutines.delay
import nl.corunner.corunner
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

class MapCamera(lat: Double, lon: Double, zoom: Double = 16.0) {
    var lat by mutableDoubleStateOf(lat)
    var lon by mutableDoubleStateOf(lon)
    var zoom by mutableDoubleStateOf(zoom)

    fun move(lat: Double, lon: Double) {
        this.lat = lat
        this.lon = lon
    }

    /** Verschuift over beeldpunten; [heading] is hoeveel graden de kaart gedraaid staat. */
    fun pan(dx: Float, dy: Float, heading: Float) {
        val a = Math.toRadians(heading.toDouble())
        val x = dx * cos(a) - dy * sin(a)
        val y = dx * sin(a) + dy * cos(a)
        val nx = Mercator.x(lon, zoom) - x
        val ny = Mercator.y(lat, zoom) - y
        move(Mercator.lat(ny, zoom), Mercator.lon(nx, zoom))
    }

    fun zoomBy(d: Double) {
        zoom = (zoom + d).coerceIn(9.0, 18.5)
    }

    fun fit(line: Line, size: Int) {
        val b = line.bounds
        val w = Mercator.x(b.east, 0.0) - Mercator.x(b.west, 0.0)
        val h = Mercator.y(b.south, 0.0) - Mercator.y(b.north, 0.0)
        // Rond scherm: de diagonaal van het gebied moet erin passen.
        val d = hypot(w, h).coerceAtLeast(1e-7)
        zoom = (Math.log(size * 0.82 / d) / Math.log(2.0)).coerceIn(9.0, 17.0)
        move(b.centerLat, b.centerLon)
    }
}

class MapLine(val line: Line, val color: Int, val width: Float, val casing: Boolean = false, val arrows: Boolean = false)

const val PINK = 0xFFFF5FA2.toInt()
const val PINK_DONE = 0xFF7A3357.toInt()

/**
 * De kaart van Haaik, ingekort tot wat je bij het lopen nodig hebt. Tekent enkel als er iets verandert: het kaartbeeld wordt
 * pas opnieuw gemaakt als je er bijna af loopt of zoomt. De kroon zoomt.
 */
@Composable
fun RunMap(
    camera: MapCamera,
    modifier: Modifier = Modifier,
    lines: List<MapLine> = emptyList(),
    position: Pair<Double, Double>? = null,
    start: Pair<Double, Double>? = null,
    /** Looprichting; bepaalt ook hoe de kaart gedraaid staat. */
    heading: Float? = null,
    crownZoom: Boolean = true,
    online: Boolean = false,
) {
    val context = LocalContext.current
    val renderer = remember { TileRenderer(context.corunner.maps) }
    var frame by remember { mutableStateOf<MapFrame?>(null) }
    val rotation = heading ?: 0f
    var m = modifier.fillMaxSize()
    if (crownZoom) m = m.requestFocusOnHierarchyActive().onRotaryScrollEvent {
        camera.zoomBy(it.verticalScrollPixels / 260.0)
        true
    }.focusable()

    BoxWithConstraints(m) {
        val screen = maxOf(constraints.maxWidth, constraints.maxHeight)
        val size = (screen * 1.7).toInt()
        // Zolang het scherm binnen het getekende beeld valt, hoeft er niets te gebeuren.
        val f = frame
        val drift = if (f == null) Double.MAX_VALUE else hypot(
            Mercator.x(camera.lon, f.zoom) - Mercator.x(f.lon, f.zoom), Mercator.y(camera.lat, f.zoom) - Mercator.y(f.lat, f.zoom),
        )
        val stale = f == null || abs(f.zoom - camera.zoom) > 0.3 || drift > (size - screen) / 2.0 * 0.8
        val zoomKey = if (stale) camera.zoom else f.zoom
        LaunchedEffect(stale, zoomKey, online, frame) {
            if (!stale) return@LaunchedEffect
            if (frame != null) delay(120) // wachten tot de kroon even stilstaat
            frame = renderer.render(camera.lat, camera.lon, camera.zoom, size, light = false, online = online)
        }

        val cache = remember { PathCache() }
        val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND } }
        val text = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD } }
        Canvas(Modifier.fillMaxSize()) {
            val style = MapStyle.DARK
            val w = this.size.width
            val h = this.size.height
            val cosR = cos(Math.toRadians(-rotation.toDouble()))
            val sinR = sin(Math.toRadians(-rotation.toDouble()))
            val camX = Mercator.x(camera.lon, camera.zoom)
            val camY = Mercator.y(camera.lat, camera.zoom)

            /** Wereld naar scherm, met de draaiing van de kaart. */
            fun screen(lat: Double, lon: Double): Pair<Float, Float> {
                val dx = Mercator.x(lon, camera.zoom) - camX
                val dy = Mercator.y(lat, camera.zoom) - camY
                return (w / 2 + dx * cosR - dy * sinR).toFloat() to (h / 2 + dx * sinR + dy * cosR).toFloat()
            }
            drawIntoCanvas { target ->
                val c = target.nativeCanvas
                c.drawColor(style.background)
                val shown = frame
                c.save()
                c.translate(w / 2, h / 2)
                c.rotate(-rotation)
                if (shown != null) {
                    val k = 2.0.pow(camera.zoom - shown.zoom).toFloat()
                    c.save()
                    c.translate((Mercator.x(shown.lon, camera.zoom) - camX).toFloat(), (Mercator.y(shown.lat, camera.zoom) - camY).toFloat())
                    c.scale(k, k)
                    c.drawBitmap(shown.bitmap, -shown.bitmap.width / 2f, -shown.bitmap.height / 2f, null)
                    c.restore()
                }
                for (l in lines) {
                    val path = cache.get(l.line, camera.zoom)
                    c.save()
                    val k = 2.0.pow(camera.zoom - path.zoom).toFloat()
                    c.translate((path.x * k - camX).toFloat(), (path.y * k - camY).toFloat())
                    c.scale(k, k)
                    paint.style = Paint.Style.STROKE
                    if (l.casing) {
                        paint.color = style.halo
                        paint.strokeWidth = (l.width + 5) / k
                        c.drawPath(path.path, paint)
                    }
                    paint.color = l.color
                    paint.strokeWidth = l.width / k
                    c.drawPath(path.path, paint)
                    c.restore()
                }
                c.restore()

                if (shown != null) for (l in shown.labels) {
                    val k = 2.0.pow(camera.zoom - shown.zoom)
                    val dx = Mercator.x(shown.lon, camera.zoom) - camX + (l.x - shown.bitmap.width / 2.0) * k
                    val dy = Mercator.y(shown.lat, camera.zoom) - camY + (l.y - shown.bitmap.height / 2.0) * k
                    val x = (w / 2 + dx * cosR - dy * sinR).toFloat()
                    val y = (h / 2 + dx * sinR + dy * cosR).toFloat()
                    if (x < -60 || y < -60 || x > w + 60 || y > h + 60) continue
                    label(c, text, style, l, x, y)
                }
                for (l in lines) if (l.arrows) arrows(c, paint, l, ::screen, w, h, camera)
                if (start != null) dot(c, paint, screen(start.first, start.second), 0xFFFFFFFF.toInt(), 8f, style.halo)
                if (position != null) {
                    val p = screen(position.first, position.second)
                    if (heading != null) {
                        val cone = Path().apply {
                            moveTo(p.first, p.second - 32)
                            lineTo(p.first - 14, p.second - 8)
                            lineTo(p.first + 14, p.second - 8)
                            close()
                        }
                        paint.style = Paint.Style.FILL
                        paint.color = PINK
                        c.drawPath(cone, paint)
                    }
                    dot(c, paint, p, 0xFFFFFFFF.toInt(), 9f, PINK)
                }
            }
        }
    }
}

private fun dot(c: android.graphics.Canvas, p: Paint, at: Pair<Float, Float>, color: Int, r: Float, rim: Int) {
    p.style = Paint.Style.FILL
    p.color = rim
    c.drawCircle(at.first, at.second, r + 4, p)
    p.color = color
    c.drawCircle(at.first, at.second, r, p)
}

private fun halo(c: android.graphics.Canvas, p: Paint, s: MapStyle, t: String, x: Float, y: Float, size: Float) {
    p.textSize = size
    p.style = Paint.Style.STROKE
    p.strokeWidth = 5f
    p.color = s.halo
    c.drawText(t, x, y, p)
    p.style = Paint.Style.FILL
    p.color = s.text
    c.drawText(t, x, y, p)
}

private val poiNames = mapOf("w" to "water", "t" to "wc", "s" to "schuilhut", "h" to "horeca", "v" to "uitzicht", "p" to "picknick", "c" to "camping", "e" to "ingang", "b" to "bank", "T" to "station", "k" to "kapel")

private fun label(c: android.graphics.Canvas, p: Paint, s: MapStyle, l: MapLabel, x: Float, y: Float) {
    if (l.kind == Kind.POI) {
        val t = if (l.text == "a") "★" else poiNames[l.text] ?: l.text
        p.textSize = 15f
        val half = p.measureText(t) / 2 + 6
        p.style = Paint.Style.FILL
        p.color = if (l.text == "w") 0xFF1E6FB8.toInt() else 0xFF5A3F8C.toInt()
        c.drawRoundRect(x - half, y - 11, x + half, y + 11, 9f, 9f, p)
        p.color = 0xFFFFFFFF.toInt()
        c.drawText(t, x, y + 5.5f, p)
    } else halo(c, p, s, l.text, x, y + l.size * 0.35f, l.size)
}

/** Kleine pijltjes op de route, zodat je bij een lus ziet welke kant je uit moet. */
private fun arrows(c: android.graphics.Canvas, p: Paint, l: MapLine, screen: (Double, Double) -> Pair<Float, Float>, w: Float, h: Float, camera: MapCamera) {
    val step = 110 * Mercator.metersPerPixel(camera.lat, camera.zoom)
    val n = (l.line.length / step).toInt()
    if (n > 400) return
    p.style = Paint.Style.STROKE
    p.strokeWidth = 3f
    p.color = 0xFFFFFFFF.toInt()
    for (i in 1..n) {
        val m = i * step - step / 2
        val (la, lo) = l.line.at(m)
        val (x, y) = screen(la, lo)
        if (x < 0 || y < 0 || x > w || y > h) continue
        val (lb, lp) = l.line.at(m + step / 12)
        val (x2, y2) = screen(lb, lp)
        val d = hypot(x2 - x, y2 - y)
        if (d < 0.5f) continue
        val ux = (x2 - x) / d
        val uy = (y2 - y) / d
        c.drawLine(x + ux * 5, y + uy * 5, x - ux * 2 - uy * 5, y - uy * 2 + ux * 5, p)
        c.drawLine(x + ux * 5, y + uy * 5, x - ux * 2 + uy * 5, y - uy * 2 - ux * 5, p)
    }
}

/** Bewaart de getekende vorm van lijnen, zodat schuiven niet telkens alle punten omrekent. */
private class PathCache {
    class Entry(val path: Path, val x: Double, val y: Double, val zoom: Double)

    private val map = LinkedHashMap<Line, Entry>()

    fun get(line: Line, zoom: Double): Entry {
        val z = Math.round(zoom).toDouble()
        map[line]?.let { if (it.zoom == z) return it }
        val simple = if (line.size > 300) line.simplify(Mercator.metersPerPixel(line.lat[0], z) * 0.7) else line
        val ox = if (line.size > 0) Mercator.x(line.lon[0], z) else 0.0
        val oy = if (line.size > 0) Mercator.y(line.lat[0], z) else 0.0
        val path = Path()
        for (i in 0 until simple.size) {
            val x = (Mercator.x(simple.lon[i], z) - ox).toFloat()
            val y = (Mercator.y(simple.lat[i], z) - oy).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        if (map.size > 6) map.remove(map.keys.first())
        return Entry(path, ox, oy, z).also { map[line] = it }
    }
}

