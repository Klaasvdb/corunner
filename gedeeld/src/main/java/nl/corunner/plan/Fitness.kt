package nl.corunner.plan

import nl.corunner.shared.WorkoutSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/** De formules van Daniels en Gilbert: hoeveel zuurstof een tempo kost, en hoe lang je dat volhoudt. */
object Vdot {
    /** Zuurstofkost bij [v] meter per minuut. */
    fun cost(v: Double) = -4.60 + 0.182258 * v + 0.000104 * v * v

    /** Welk deel van je maximum je [min] minuten volhoudt. */
    fun share(min: Double) = 0.8 + 0.1894393 * exp(-0.012778 * min) + 0.2989558 * exp(-0.1932605 * min)

    fun of(distanceM: Double, sec: Double) = cost(distanceM / (sec / 60)) / share(sec / 60)

    /** Seconden per km bij [part] van je maximum. */
    fun pace(vdot: Double, part: Double): Int {
        val v = (-0.182258 + sqrt(0.182258 * 0.182258 + 4 * 0.000104 * (4.60 + vdot * part))) / (2 * 0.000104)
        return (60_000 / v).toInt()
    }

    /** Verwachte tijd in seconden op [distanceM]. */
    fun predict(vdot: Double, distanceM: Double): Int {
        var lo = distanceM / 8
        var hi = distanceM / 0.8
        repeat(50) {
            val mid = (lo + hi) / 2
            if (of(distanceM, mid) > vdot) lo = mid else hi = mid
        }
        return hi.toInt()
    }
}

/** Waar je nu staat. [runs] is het aantal trainingen waaruit dit komt; 0 als je het zelf invulde. */
data class Level(val weekKm: Double, val longestKm: Double, val vdot: Double, val runs: Int = 0, /** Je langste loop van de laatste 30 dagen; 0 als die niet bekend is. */ val longestSec: Int = 0) {
    /** Wat bij een lage hartslag past; trager dan de meeste schema's, en dat is de bedoeling. */
    val easy get() = Vdot.pace(vdot, 0.60)

    /** Waarvan de opbouw vertrekt. */
    val baseSec get() = if (longestSec > 0) longestSec else (longestKm * easy).toInt()
    val threshold get() = Vdot.pace(vdot, 0.88)
    val interval get() = Vdot.pace(vdot, 0.975)

    companion object {
        /** Zonder trainingen: wat je zelf invult. Een recente tijd is beter dan een gok op basis van je kilometers. */
        fun told(weekKm: Double, longestKm: Double, distanceM: Double? = null, sec: Int? = null) = Level(
            weekKm, longestKm,
            (if (distanceM != null && sec != null && sec > 0) Vdot.of(distanceM, sec.toDouble()) else 27 + minOf(weekKm, 40.0) * 0.3).coerceIn(MIN, MAX),
        )

        /**
         * Schat je niveau uit je trainingen; null als er geen bruikbare zijn. Afstand, tijd en hartslag tellen mee, en hoe
         * verser een training, hoe zwaarder ze weegt. Na tien dagen zonder lopen gaat er conditie af.
         */
        fun learn(all: List<WorkoutSummary>, maxHr: Int, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Level? {
            fun age(w: WorkoutSummary) = ChronoUnit.DAYS.between(Instant.ofEpochMilli(w.startEpochMs).atZone(zone).toLocalDate(), today).toInt()
            // Een meting die geen loper kan zijn (0.1 viel soms stil) zegt niets.
            val runs = all.filter { !it.demo && it.distanceM >= 1000 && it.activeMs / it.distanceM in 150.0..900.0 && age(it) in 0..WINDOW }
            if (runs.isEmpty()) return null
            val off = runs.minOf { age(it) }

            val windows = minOf(6, runs.maxOf { age(it) } / 7 + 1)
            val km = DoubleArray(windows)
            for (r in runs) if (age(r) / 7 < windows) km[age(r) / 7] += r.distanceM / 1000
            val weights = DoubleArray(windows) { 0.8.pow(it) }
            val weekKm = km.indices.sumOf { km[it] * weights[it] } / weights.sum()
            // Een lange loop van maanden geleden mag je niet zomaar overdoen.
            val longest = runs.maxOf { it.distanceM / 1000 * (1 - ((age(it) - 14).coerceAtLeast(0) / 120.0)).coerceAtLeast(0.2) }

            var sum = 0.0
            var weight = 0.0
            var best = 0.0
            for (r in runs) {
                val sec = r.activeMs / 1000.0
                if (sec < 600) continue
                // Zo hard liep je minstens; wie rustig liep, kan meer. Daarom telt ook de hartslag.
                if (age(r) <= 42) best = maxOf(best, Vdot.of(r.distanceM, sec))
                val part = r.avgHr?.takeIf { !r.intervals }?.let { (it * 100.0 / maxHr - 37) / 64 } ?: continue
                if (part !in 0.4..1.05) continue
                val w = 0.5.pow(age(r) / 21.0) * (sec / 1800).coerceAtMost(1.5)
                sum += w * (Vdot.cost(r.distanceM / (sec / 60)) / part.coerceAtMost(1.0))
                weight += w
            }
            val base = if (weight > 0) maxOf(sum / weight, best) else if (best > 0) best * 1.1 else 27 + weekKm * 0.3
            val loss = ((off - 10).coerceAtLeast(0) * 0.0025).coerceAtMost(0.25)
            return Level(weekKm, longest, (base * (1 - loss)).coerceIn(MIN, MAX), runs.size, runs.filter { age(it) <= 30 }.maxOfOrNull { (it.activeMs / 1000).toInt() } ?: 0)
        }

        const val MIN = 20.0
        const val MAX = 75.0
        private const val WINDOW = 120
    }
}
