package nl.corunner.shared

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Meet uit de bewegingssensor hoe ongelijk je twee passen in tijd zijn: loop je mank of scheef, dan duurt de ene pas telkens
 * langer dan de andere. Een pols weet niet welke voet landt, dus dit zegt hoeveel verschil er is, niet aan welke kant. Ook
 * je armzwaai telt een beetje mee; vergelijk daarom met je eigen andere trainingen.
 *
 * Elke landing geeft een schokje. We nemen de tijd tussen schokjes en vergelijken de even met de oneven. Toeval zou altijd
 * een verschil tonen; daarom vermenigvuldigen we telkens twee opeenvolgende blokken: enkel een verschil dat blijft, telt dan.
 */
class StepBalance {
    private var expected = 0.36 // seconden per pas
    private var lastT = Double.NaN

    // Per as: je arm zwaait onder de 4 Hz, een landing trilt sneller. Eerst de zwaai weg, dan hoe hard het trilt.
    private var period = 0.0
    private var filters = emptyList<Filter>()
    private var soft = Filter(false, 0.1)

    private var settle = 0.0
    private var v1 = 0.0
    private var v2 = 0.0
    private var peakT = Double.NaN
    private var peakV = 0.0
    private var stepT = Double.NaN

    private val gaps = ArrayList<Double>()
    private var before: Double? = null

    private var forces = 0.0
    private val rhythm = Sum()
    private val landing = Sum()
    private val lately = Sum()
    private val total = Sum()
    private val recent = Sum()

    private class Sum {
        var product = 0.0
        var n = 0
        var gap = 0.0

        fun add(p: Double, mean: Double) {
            product += p
            gap += mean
            n++
        }

        fun mean(min: Int): Double? = if (n < min) null else product / n

        fun percent(min: Int): Double? = if (n < min) null else sqrt((product / n).coerceAtLeast(0.0)) / (gap / n) * 100

        fun clear() {
            product = 0.0
            gap = 0.0
            n = 0
        }
    }

    /** De cadans die het horloge zelf telde; helpt om armzwaai en stappen uit elkaar te houden. */
    fun expect(stepsPerMin: Double) {
        if (stepsPerMin in MIN_RATE..MAX_RATE) expected = 60 / stepsPerMin
    }

    fun clear() {
        expected = 0.36
        pause()
        listOf(total, recent, rhythm, landing, lately).forEach { it.clear() }
    }

    /** Na een onderbreking tellen we niet over het gat heen. */
    fun pause() {
        lastT = Double.NaN
        peakT = Double.NaN
        stepT = Double.NaN
        gaps.clear()
        forces = 0.0
        before = null
        settle = 0.0
        v1 = 0.0
        v2 = 0.0
    }

    /** Versnelling in m/s², [sec] op een klok die niet verspringt. */
    fun add(sec: Double, x: Float, y: Float, z: Float) {
        val dt = sec - lastT
        if (dt.isNaN() || dt <= 0 || dt > 0.1) {
            pause()
            lastT = sec
            return
        }
        // De filters hangen af van het ritme van de sensor; dat staat vast, op wat gewiebel na.
        if (period == 0.0 || abs(dt - period) > period * 0.4) {
            period = dt
            if (HIGH_HZ * period > 0.4) return // te trage sensor
            filters = List(6) { Filter(true, HIGH_HZ * period) }
            soft = Filter(false, LOW_HZ * period)
            pause()
            lastT = sec
            return
        }
        if (filters.isEmpty()) return
        if (settle < SETTLE_SEC) settle += dt
        val h = filters
        val hx = h[1].next(h[0].next(x.toDouble()))
        val hy = h[3].next(h[2].next(y.toDouble()))
        val hz = h[5].next(h[4].next(z.toDouble()))
        val shock = soft.next(sqrt(hx * hx + hy * hy + hz * hz))
        if (settle < SETTLE_SEC) {
            lastT = sec
            return
        }
        // v1 was een top: de juiste plek ligt tussen de metingen in.
        if (v1 > v2 && v1 >= shock) {
            val bend = v2 - 2 * v1 + shock
            val shift = if (bend < 0) (0.5 * (v2 - shock) / bend).coerceIn(-0.5, 0.5) else 0.0
            val t = lastT + shift * dt
            if (peakT.isNaN() || v1 > peakV) {
                peakT = t
                peakV = v1
            }
        }
        if (!peakT.isNaN() && sec - peakT > expected * 0.55) {
            step(peakT, peakV)
            peakT = Double.NaN
            peakV = 0.0
        }
        v2 = v1
        v1 = shock
        lastT = sec
    }

    private fun step(t: Double, force: Double) {
        val gap = t - stepT
        stepT = t
        // Een gemiste of dubbele stap zou even en oneven omwisselen: dan beginnen we opnieuw.
        if (gap.isNaN() || abs(gap - expected) > expected * 0.3) {
            gaps.clear()
            forces = 0.0
            before = null
            return
        }
        gaps.add(gap)
        forces += force
        if (gaps.size < BLOCK) return
        val mean = gaps.average()
        val diff = gaps.indices.sumOf { if (it % 2 == 0) gaps[it] else -gaps[it] } * 2 / BLOCK
        before?.let {
            total.add(it * diff, mean)
            recent.add(it * diff, mean)
        }
        before = diff
        // Spreiding rond de eigen voet, zodat mank lopen niet als onregelmatig telt.
        val spread = sqrt(gaps.indices.sumOf { i -> (gaps[i] - mean - (if (i % 2 == 0) diff else -diff) / 2).let { it * it } } / (BLOCK - 2)) / mean * 100
        rhythm.add(spread, 1.0)
        landing.add(forces / BLOCK, 1.0)
        lately.add(forces / BLOCK, 1.0)
        forces = 0.0
        gaps.clear()
        // Traag bijstellen, ook zonder hulp van het horloge.
        expected += (mean - expected) * 0.3
    }

    /** Verschil tussen je twee passen in procent van een gemiddelde pas; null als er te weinig gelopen is. */
    fun percent(): Double? = total.percent(12)

    /** Hetzelfde over wat er sinds de vorige vraag bijkwam. */
    fun recent(): Double? = recent.percent(5)?.also { recent.clear() }

    /** Hoeveel de tijd tussen je stappen schommelt, in procent van een stap. Lager is regelmatiger. */
    fun rhythm(): Double? = rhythm.mean(12)

    /** Hoe hard de landing tot in je pols trilt, in g. Zegt enkel iets naast je eigen andere trainingen. */
    fun landing(): Double? = landing.mean(12)?.let { it / G }

    fun recentLanding(): Double? = lately.mean(1)?.let { it / G }?.also { lately.clear() }

    private companion object {
        const val G = 9.81

        const val HIGH_HZ = 8.0
        const val LOW_HZ = 5.0
        const val SETTLE_SEC = 1.0

        /** Even aantal, zodat elk blok met dezelfde voet begint. */
        const val BLOCK = 20

        // Enkel lopen: wandelen is trager.
        const val MIN_RATE = 125.0
        const val MAX_RATE = 225.0
    }
}
