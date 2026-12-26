package nl.corunner.shared

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class WorldPoint(val x: Double, val y: Double)

/** Route (paren breedte/lengte) omgerekend naar kaartpixels (Web Mercator) en afstanden. */
class RouteGeometry(route: List<DoubleArray>, maxPoints: Int = 600) {
    val points: List<DoubleArray> = downsample(route, maxPoints)
    private val cumulativeM = DoubleArray(points.size).also {
        for (i in 1 until points.size) it[i] = it[i - 1] + haversine(points[i - 1], points[i])
    }
    val totalM: Double get() = cumulativeM.lastOrNull() ?: 0.0
    val isDrawable: Boolean get() = points.size >= 2

    /** Grootste zoom waarbij de route binnen [fill] van het scherm past. */
    fun fitZoom(sizePx: Double, fill: Double = 0.75, maxZoom: Int = 17): Int {
        if (!isDrawable) return maxZoom
        val p = points.map { project(it, 0) }
        val width = p.maxOf { it.x } - p.minOf { it.x }
        val height = p.maxOf { it.y } - p.minOf { it.y }
        return floor(log2(sizePx * fill / maxOf(width, height, 1e-9))).coerceAtMost(maxZoom.toDouble()).toInt().coerceAtLeast(1)
    }

    fun center(zoom: Int): WorldPoint {
        val p = points.map { project(it, zoom) }
        return WorldPoint((p.minOf { it.x } + p.maxOf { it.x }) / 2, (p.minOf { it.y } + p.maxOf { it.y }) / 2)
    }

    /** Plek op [fraction] (0..1) van de afstand, met de index van het laatste gepasseerde punt. */
    fun positionAt(fraction: Double): Pair<DoubleArray, Int> {
        if (points.isEmpty()) return doubleArrayOf(0.0, 0.0) to 0
        if (points.size == 1 || totalM <= 0) return points.first() to 0
        val target = fraction.coerceIn(0.0, 1.0) * totalM
        var lo = 0
        var hi = cumulativeM.lastIndex
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (cumulativeM[mid] <= target) lo = mid else hi = mid
        }
        val segment = cumulativeM[hi] - cumulativeM[lo]
        val t = if (segment > 0) (target - cumulativeM[lo]) / segment else 0.0
        val a = points[lo]
        val b = points[hi]
        return doubleArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t) to lo
    }

    companion object {
        const val TILE_SIZE = 256

        fun downsample(route: List<DoubleArray>, maxPoints: Int): List<DoubleArray> {
            if (route.size <= maxPoints) return route
            val step = route.size.toDouble() / (maxPoints - 1)
            return List(maxPoints - 1) { route[min((it * step).toInt(), route.lastIndex)] } + route.last()
        }

        fun haversine(a: DoubleArray, b: DoubleArray): Double {
            val h = sin(Math.toRadians(b[0] - a[0]) / 2).pow(2) +
                cos(Math.toRadians(a[0])) * cos(Math.toRadians(b[0])) * sin(Math.toRadians(b[1] - a[1]) / 2).pow(2)
            return 2 * 6_371_000.0 * atan2(sqrt(h), sqrt(max(0.0, 1 - h)))
        }

        fun project(latLon: DoubleArray, zoom: Int): WorldPoint {
            val size = TILE_SIZE * 2.0.pow(zoom)
            val lat = Math.toRadians(latLon[0].coerceIn(-85.0511, 85.0511))
            return WorldPoint((latLon[1] + 180) / 360 * size, (1 - ln(tan(lat) + 1 / cos(lat)) / PI) / 2 * size)
        }
    }
}
