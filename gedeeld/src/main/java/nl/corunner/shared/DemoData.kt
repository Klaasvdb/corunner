package nl.corunner.shared

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Nep-training van een kleine 5 km met een route, om de schermen te bekijken zonder te lopen. */
object DemoData {
    fun workout(startEpochMs: Long = System.currentTimeMillis() - 45 * 60_000, seed: Int = 1): WorkoutSummary {
        val random = Random(seed)
        fun ruis() = random.nextDouble(-1.5e-5, 1.5e-5)
        val route = (0..900).map {
            val a = it * 2 * PI / 900
            val r = 1 + sin(3 * a) * 0.08 + cos(5 * a) * 0.05
            doubleArrayOf(52.358 + sin(a) * 0.0045 * r + ruis(), 4.8686 + cos(a) * 0.014 * r + ruis())
        }
        val distance = RouteGeometry(route, route.size).totalM
        val activeMs = (distance / 1000 * 330_000).toLong()
        return WorkoutSummary(
            startEpochMs = startEpochMs,
            intervals = false,
            activeMs = activeMs,
            distanceM = distance,
            calories = distance / 1000 * 68,
            avgHr = 152,
            maxHr = 171,
            avgCadence = 166,
            steps = activeMs / 60_000 * 166,
            elevationGainM = 12.0,
            splits = (1..(distance / 1000).toInt()).map { Split(it, 320_000 + random.nextLong(-15_000, 15_000), 145 + it * 3) },
            zoneMs = listOf(60_000, 240_000, 900_000, 420_000, 60_000),
            route = route,
            demo = true,
        )
    }
}
