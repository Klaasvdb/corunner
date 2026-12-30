package nl.corunner.shared

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Nep-training van een kleine 5 km met een route, om de schermen te bekijken zonder te lopen. */
object DemoData {
    fun workout(startEpochMs: Long = System.currentTimeMillis() - 45 * 60_000, seed: Int = 1): WorkoutSummary {
        val random = Random(seed)
        fun ruis() = random.nextDouble(-1.5e-5, 1.5e-5)
        fun speed(at: Double) = 2.75 + 0.55 * sin(at * PI) + 0.2 * sin(at * 9 * PI)
        val path = (0..900).map {
            val a = it * 2 * PI / 900
            val r = 1 + sin(3 * a) * 0.08 + cos(5 * a) * 0.05
            doubleArrayOf(52.358 + sin(a) * 0.0045 * r + ruis(), 4.8686 + cos(a) * 0.014 * r + ruis())
        }
        val distance = RouteGeometry(path, path.size).totalM
        // Rustig vertrekken, in het midden versnellen, op het einde wat moe.
        var sec = 0.0
        val route = path.mapIndexed { i, p ->
            if (i > 0) sec += RouteGeometry.haversine(path[i - 1], p) / speed(i / 900.0)
            doubleArrayOf(p[0], p[1], (sec * 10).roundToInt() / 10.0)
        }
        val activeMs = (sec * 1000).toLong()
        val log = TrackLog()
        for (s in 0 until sec.toInt() step 5) {
            val at = s / sec
            val v = speed(at)
            log.add(Measure.SPEED, s * 1000L, v + random.nextDouble(-0.08, 0.08))
            log.add(Measure.HEART, s * 1000L, 128 + 38 * (1 - exp(-at * 6)) + 6 * at + random.nextDouble(-2.0, 2.0))
            log.add(Measure.CADENCE, s * 1000L, 154 + (v - 2.6) * 24 + random.nextDouble(-2.0, 2.0))
            log.add(Measure.LANDING, s * 1000L, 1.05 + (v - 2.6) * 0.3 + random.nextDouble(-0.05, 0.05))
            log.add(Measure.ARM, s * 1000L, 54 + (v - 2.6) * 10 + random.nextDouble(-2.0, 2.0))
            log.add(Measure.HEIGHT, s * 1000L, 12 + 6 * sin(at * 2 * PI))
        }
        for (m in 0 until (sec / 60).toInt()) log.spread(Measure.BALANCE, m * 60_000L, (m + 1) * 60_000L, 1.4 + 1.2 * m * 60 / sec + random.nextDouble(-0.3, 0.3))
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
            imbalance = 2.1,
            armDeg = 58.0,
            landingG = 1.24,
            rhythm = 2.6,
            descentM = 12.0,
            recovery = 27,
            track = log.build(),
        )
    }
}
