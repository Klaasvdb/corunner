package nl.corunner.shared

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.pow
import kotlin.math.roundToLong

/** Wat er tijdens een training gemeten wordt. [key] staat in het bestand, dus niet hernoemen. */
enum class Measure(val key: String, val digits: Int) {
    SPEED("snelheid", 2),
    HEART("hartslag", 0),
    CADENCE("cadans", 0),
    HEIGHT("hoogte", 1),
    CONTACT("contact", 0),
    BOUNCE("opneer", 1),
    BALANCE("verschil", 1),
    LANDING("landing", 2),
    ARM("arm", 0),
}

/** Het verloop van een training: per meting een waarde per [stepSec] seconden sinds de start, null waar niets kwam. */
data class Track(val stepSec: Int, val series: Map<Measure, List<Double?>>) {
    operator fun get(m: Measure): List<Double?>? = series[m]

    fun toJson(): JSONObject = JSONObject().put("stap", stepSec).also { o ->
        series.forEach { (m, v) -> o.put(m.key, JSONArray().also { a -> v.forEach { a.put(it ?: JSONObject.NULL) } }) }
    }

    companion object {
        fun fromJson(o: JSONObject): Track? {
            val step = o.optInt("stap").takeIf { it > 0 } ?: return null
            val series = Measure.entries.mapNotNull { m ->
                o.optJSONArray(m.key)?.let { a -> m to List(a.length()) { i -> if (a.isNull(i)) null else a.getDouble(i) } }
            }
            return if (series.isEmpty()) null else Track(step, series.toMap())
        }
    }
}

/** Verzamelt metingen in vakjes. Tijden zijn milliseconden sinds de start; metingen mogen gebundeld en te laat binnenkomen. */
class TrackLog(private val stepSec: Int = 10) {
    private class Cell(var sum: Double = 0.0, var n: Int = 0)

    private val cells = Measure.entries.associateWith { HashMap<Int, Cell>() }

    fun clear() = cells.values.forEach { it.clear() }

    fun add(m: Measure, atMs: Long, value: Double) {
        if (atMs < 0 || !value.isFinite()) return
        val i = (atMs / 1000 / stepSec).toInt()
        if (i >= MAX_CELLS) return
        cells.getValue(m).getOrPut(i) { Cell() }.let {
            it.sum += value
            it.n++
        }
    }

    /** Een waarde die voor een hele periode geldt. */
    fun spread(m: Measure, fromMs: Long, toMs: Long, value: Double) {
        val step = stepSec * 1000L
        var at = fromMs.coerceAtLeast(0)
        while (at < toMs) {
            add(m, at, value)
            at = (at / step + 1) * step
        }
    }

    /** Gemiddelde over de vakjes, zodat een drukke periode niet zwaarder weegt. */
    fun mean(m: Measure): Double? = cells.getValue(m).values.takeIf { it.isNotEmpty() }?.let { all -> all.sumOf { it.sum / it.n } / all.size }

    fun build(): Track? {
        val series = cells.filterValues { it.isNotEmpty() }.mapValues { (m, c) ->
            val k = 10.0.pow(m.digits)
            List(c.keys.max() + 1) { i -> c[i]?.let { (it.sum / it.n * k).roundToLong() / k } }
        }
        return if (series.isEmpty()) null else Track(stepSec, series)
    }

    private companion object {
        const val MAX_CELLS = 8640 // een dag
    }
}

/** Stappen per minuut uit getelde stappen. De kant-en-klare waarde van Health Services klopte op de OnePlus Watch 3 niet. */
class StepRate {
    private class Part(val from: Long, val to: Long, val steps: Long)

    private val parts = ArrayDeque<Part>()

    fun clear() = parts.clear()

    /** Geeft het tempo over de laatste twintig seconden, of null als dat nog niet te zeggen is. */
    fun add(fromMs: Long, toMs: Long, steps: Long): Double? {
        if (toMs <= fromMs || steps < 0) return null
        parts.addLast(Part(fromMs, toMs, steps))
        while (parts.size > 1 && toMs - parts.first().to >= WINDOW_MS) parts.removeFirst()
        val span = parts.sumOf { it.to - it.from }
        if (span < MIN_MS) return null
        return (parts.sumOf { it.steps } * 60_000.0 / span).takeIf { it in 0.0..MAX }
    }

    private companion object {
        const val WINDOW_MS = 20_000L
        const val MIN_MS = 5_000L
        const val MAX = 260.0
    }
}
