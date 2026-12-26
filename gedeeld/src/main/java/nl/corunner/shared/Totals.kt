package nl.corunner.shared

import kotlin.math.roundToInt

/** Totalen van een deel van de training. Na een herstart telt Health Services weer vanaf nul; de delen worden opgeteld. */
data class Totals(
    val activeMs: Long = 0,
    val distanceM: Double = 0.0,
    val steps: Long = 0,
    val calories: Double = 0.0,
    val elevationGainM: Double = 0.0,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
    val avgCadence: Int? = null,
) {
    operator fun plus(o: Totals) = Totals(
        activeMs + o.activeMs,
        distanceM + o.distanceM,
        steps + o.steps,
        calories + o.calories,
        elevationGainM + o.elevationGainM,
        average(avgHr, o.avgHr, o.activeMs),
        listOfNotNull(maxHr, o.maxHr).maxOrNull(),
        average(avgCadence, o.avgCadence, o.activeMs),
    )

    /** Gemiddelde, gewogen naar hoe lang elk deel duurde. */
    private fun average(a: Int?, b: Int?, otherMs: Long): Int? = when {
        a == null -> b
        b == null -> a
        activeMs + otherMs <= 0 -> b
        else -> ((a.toDouble() * activeMs + b.toDouble() * otherMs) / (activeMs + otherMs)).roundToInt()
    }
}
