package nl.corunner.shared

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Tempo langs de route, om de lijn op de kaart te kleuren. [step] geeft per punt een van de [STEPS] stappen, van traag (0) naar
 * snel; [slow] en [fast] zijn seconden per km aan de uiteinden. [rough] als er enkel kilometertijden bekend zijn.
 */
class PaceTrack private constructor(val step: IntArray, val slow: Double, val fast: Double, val rough: Boolean) {
    /** Stukken met dezelfde kleur: eerste en laatste punt. Opeenvolgende stukken delen een punt, zodat de lijn sluit. */
    val parts: List<Triple<Int, Int, Int>> = buildList {
        var from = 0
        for (i in 1 until step.size) if (step[i] != step[from] || i == step.lastIndex) {
            add(Triple(step[from], from, i))
            from = i
        }
    }

    companion object {
        const val STEPS = 5
        private const val HALF_SEC = 12.0
        private const val GAP_SEC = 20.0
        private const val STILL = 0.6

        fun of(w: WorkoutSummary, points: List<DoubleArray> = w.route): PaceTrack? {
            if (points.size < 3) return null
            val at = DoubleArray(points.size)
            for (i in 1 until points.size) at[i] = at[i - 1] + RouteGeometry.haversine(points[i - 1], points[i])
            if (at.last() < 100) return null
            val timed = points.all { it.size > 2 }
            val time = if (timed) DoubleArray(points.size) { points[it][2] } else fromSplits(w, at) ?: return null

            // Meter per seconde over een venster rond elk punt, zonder over een pauze heen te kijken.
            val speed = DoubleArray(points.size)
            var lo = 0
            var hi = 0
            for (i in points.indices) {
                if (!timed) {
                    val j = if (i == points.lastIndex) i - 1 else i
                    val dt = time[j + 1] - time[j]
                    speed[i] = if (dt > 0) (at[j + 1] - at[j]) / dt else speed[max(0, i - 1)]
                    continue
                }
                hi = max(hi, i)
                while (hi < points.lastIndex && time[hi + 1] - time[hi] < GAP_SEC && (time[hi + 1] - time[i] <= HALF_SEC || hi == i)) hi++
                while (lo < i && time[i] - time[lo] > HALF_SEC && lo < i - 1) lo++
                for (k in i downTo lo + 1) if (time[k] - time[k - 1] >= GAP_SEC) {
                    lo = k
                    break
                }
                val dt = time[hi] - time[lo]
                speed[i] = if (dt > 0) (at[hi] - at[lo]) / dt else 0.0
            }

            val moving = speed.filter { it >= STILL }.sorted()
            if (moving.isEmpty()) return null
            var low = moving[(moving.lastIndex * 0.05).roundToInt()]
            var high = moving[(moving.lastIndex * 0.95).roundToInt()]
            // Wie heel gelijkmatig loopt, krijgt geen kaart vol schijnverschillen.
            val mid = (1000 / low + 1000 / high) / 2
            if (1000 / low - 1000 / high < MIN_RANGE) {
                low = 1000 / (mid + MIN_RANGE / 2)
                high = 1000 / (mid - MIN_RANGE / 2)
            }
            val step = IntArray(points.size) { ((speed[it] - low) / (high - low) * STEPS).toInt().coerceIn(0, STEPS - 1) }
            return PaceTrack(step, 1000 / low, 1000 / high, !timed)
        }

        private const val MIN_RANGE = 40.0

        /** Oude trainingen bewaarden geen tijd per punt. De kilometertijden geven dan toch een idee. */
        private fun fromSplits(w: WorkoutSummary, at: DoubleArray): DoubleArray? {
            if (w.splits.isEmpty() || w.distanceM < 1000) return null
            val k = w.distanceM / at.last()
            val m = ArrayList<Double>().apply { add(0.0) }
            val t = ArrayList<Double>().apply { add(0.0) }
            for (s in w.splits) {
                m.add(s.km * 1000.0)
                t.add(t.last() + s.durationMs / 1000.0)
            }
            // Van de laatste, onvolledige kilometer tellen we enkel wat lang genoeg is om iets te zeggen.
            if (w.distanceM - m.last() > 100 && w.activeMs / 1000.0 > t.last()) {
                m.add(w.distanceM)
                t.add(w.activeMs / 1000.0)
            } else {
                val pace = (t.last() - t[t.size - 2]) / (m.last() - m[m.size - 2])
                m.add(m.last() + 1000)
                t.add(t.last() + 1000 * pace)
            }
            var i = 0
            return DoubleArray(at.size) { p ->
                val d = at[p] * k
                while (i < m.size - 2 && d > m[i + 1]) i++
                t[i] + (d - m[i]) / (m[i + 1] - m[i]) * (t[i + 1] - t[i])
            }
        }
    }
}
