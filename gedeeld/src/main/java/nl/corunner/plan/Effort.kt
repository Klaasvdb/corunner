package nl.corunner.plan

import nl.corunner.shared.Measure
import nl.corunner.shared.Track
import nl.corunner.shared.WorkoutSummary

/** Wat je uit het verloop van een training kunt afleiden over je inspanning. */
object Effort {
    /** Energie per meter op een helling, vergeleken met vlak (Minetti, 2002). */
    fun slope(grade: Double): Double = grade.coerceIn(-0.3, 0.3).let { i ->
        ((((155.4 * i - 30.4) * i - 43.3) * i + 46.3) * i + 19.5) * i + 3.6
    } / 3.6

    /** Snelheid per vakje, omgerekend naar vlak; null waar je stilstond of iets ontbreekt. */
    fun flat(t: Track): List<Double?>? {
        val v = t[Measure.SPEED] ?: return null
        val h = t[Measure.HEIGHT] ?: return null
        return v.indices.map { i ->
            val here = v[i]?.takeIf { it > 0.8 } ?: return@map null
            // Over een halve minuut: korter is de helling vooral meetruis.
            val a = (i - 2..i).firstOrNull { h.getOrNull(it) != null } ?: return@map null
            val b = (i + 2 downTo i).firstOrNull { h.getOrNull(it) != null } ?: return@map null
            if (b <= a) return@map here
            val far = (a until b).sumOf { (v.getOrNull(it) ?: here) * t.stepSec }
            here * slope(if (far < 10) 0.0 else (h[b]!! - h[a]!!) / far)
        }
    }

    /** Je tempo alsof alles vlak was, in seconden per km. */
    fun flatPace(w: WorkoutSummary): Double? {
        val v = w.track?.let(::flat)?.filterNotNull()?.takeIf { it.size >= 12 } ?: return null
        val raw = w.track[Measure.SPEED].orEmpty().filterNotNull().filter { it > 0.8 }.average()
        // Enkel de verhouding telt: zo klopt het met het tempo dat je elders ziet.
        return w.avgPaceSecPerKm?.let { it * raw / v.average() }
    }

    /**
     * Hoeveel meer je hart in de tweede helft moet doen voor dezelfde snelheid, in procent. Onder 5% houdt je conditie de
     * afstand goed vol. De eerste vijf minuten tellen niet: dan komt je hart nog op gang.
     */
    fun drift(w: WorkoutSummary): Double? {
        val t = w.track ?: return null
        if (w.intervals) return null
        val v = flat(t) ?: t[Measure.SPEED] ?: return null
        val hr = t[Measure.HEART] ?: return null
        val both = (300 / t.stepSec until minOf(v.size, hr.size)).mapNotNull { i ->
            val a = v[i]?.takeIf { it > 0.8 } ?: return@mapNotNull null
            hr[i]?.takeIf { it > 60 }?.let { a to it }
        }
        if (both.size * t.stepSec < 15 * 60) return null
        fun beat(l: List<Pair<Double, Double>>) = l.sumOf { it.first } / l.sumOf { it.second }
        val half = both.size / 2
        return (beat(both.take(half)) / beat(both.drop(half)) - 1) * 100
    }

    /** Belasting volgens Edwards: elke minuut telt zo zwaar als haar hartslagzone. */
    fun load(w: WorkoutSummary): Int? = if (w.zoneMs.size != 5 || w.zoneMs.sum() <= 0) null else w.zoneMs.withIndex().sumOf { (i, ms) -> ms / 60_000.0 * (i + 1) }.toInt()
}
