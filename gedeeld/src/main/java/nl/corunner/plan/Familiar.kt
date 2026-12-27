package nl.corunner.plan

import kotlin.math.cos
import kotlin.math.floor

/** Onthoudt waar je de laatste tijd liep, om lussen voor te stellen die je nog niet kent. */
class Familiar(routes: List<List<DoubleArray>>) {
    private val seen = HashSet<Long>()

    init {
        routes.forEach { r -> walk(r) { seen.add(it) } }
    }

    /** Welk deel van deze lijn je al kent, 0..1. */
    fun share(line: List<DoubleArray>): Double {
        var all = 0
        var known = 0
        walk(line) { k ->
            all++
            // Gps wijkt af: de vakjes ernaast tellen ook.
            if ((-1..1).any { dy -> (-1..1).any { dx -> (k + (dy.toLong() shl 32) + dx) in seen } }) known++
        }
        return if (all == 0) 0.0 else known.toDouble() / all
    }

    private fun walk(line: List<DoubleArray>, each: (Long) -> Unit) {
        var last = Long.MIN_VALUE
        fun cell(la: Double, lo: Double) {
            val y = floor(la * 111_195 / CELL).toLong()
            // De breedtegraad afronden, anders verschuift de rij per punt.
            val x = floor(lo * 111_195 * cos(Math.toRadians(floor(la * 10) / 10)) / CELL).toLong() + 0x40000000L
            val k = (y shl 32) + x
            if (k != last) each(k)
            last = k
        }
        line.zipWithNext { a, b ->
            val n = (maxOf(Math.abs(a[0] - b[0]), Math.abs(a[1] - b[1])) * 111_195 / (CELL / 2)).toInt().coerceIn(1, 2000)
            for (i in 0..n) cell(a[0] + (b[0] - a[0]) * i / n, a[1] + (b[1] - a[1]) * i / n)
        }
    }

    private companion object {
        const val CELL = 30.0
    }
}
