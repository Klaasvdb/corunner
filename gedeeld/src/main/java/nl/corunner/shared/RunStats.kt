package nl.corunner.shared

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Totalen over alle trainingen; een demo-training telt niet mee. */
class RunStats(all: List<WorkoutSummary>, today: LocalDate = LocalDate.now(), private val zone: ZoneId = ZoneId.systemDefault()) {
    class Sum(runs: List<WorkoutSummary>) {
        val count = runs.size
        val distanceM = runs.sumOf { it.distanceM }
        val activeMs = runs.sumOf { it.activeMs }
    }

    private val runs = all.filter { !it.demo }
    private val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    private fun day(w: WorkoutSummary): LocalDate = Instant.ofEpochMilli(w.startEpochMs).atZone(zone).toLocalDate()

    val week = Sum(runs.filter { day(it) >= monday })
    val month = Sum(runs.filter { day(it) >= today.withDayOfMonth(1) })
    val total = Sum(runs)
    val longest: WorkoutSummary? = runs.maxByOrNull { it.distanceM }

    /** Kilometers per week, oudste eerst; elke week staat erin, ook zonder training. */
    fun weeks(n: Int = 8): List<Pair<LocalDate, Double>> {
        val per = runs.groupBy { day(it).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
        return (n - 1 downTo 0).map { monday.minusWeeks(it.toLong()) }.map { d -> d to per[d].orEmpty().sumOf { it.distanceM } / 1000 }
    }
}

/** Jouw looptempo, om te schatten hoe lang een route duurt. */
data class RunPace(val secPerKm: Double = USUAL, val learned: Boolean = false) {
    /** Een meter klimmen kost ongeveer evenveel tijd als acht meter vlak (de regel van Scarf). */
    fun timeMs(distanceM: Double, climbM: Double): Long = ((distanceM + climbM.coerceAtLeast(0.0) * 8) * secPerKm).toLong()

    companion object {
        private const val USUAL = 390.0
        private const val MIN_RUN_M = 1500.0

        /** Uit de laatste tien trainingen van minstens 1,5 km. Metingen die niet van een loper kunnen zijn, vallen weg. */
        fun learn(all: List<WorkoutSummary>): RunPace {
            val good = all.filter { !it.demo && it.distanceM >= MIN_RUN_M && it.activeMs / it.distanceM in 150.0..720.0 }.sortedByDescending { it.startEpochMs }.take(10)
            return if (good.isEmpty()) RunPace() else RunPace(good.sumOf { it.activeMs } / good.sumOf { it.distanceM }, true)
        }
    }
}
