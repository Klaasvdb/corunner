package nl.corunner.shared

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Hoe ver je arm heen en weer zwaait, in graden, uit de gyroscoop. Een zwaai duurt twee stappen; uit hoe snel je pols draait
 * en hoe lang een zwaai duurt, volgt hoe ver.
 */
class ArmSwing {
    private var cadence = 0.0
    private var lastT = Double.NaN
    private var period = 0.0
    private var filters = emptyList<Filter>()
    private val sum = DoubleArray(3)
    private val square = DoubleArray(3)
    private var n = 0
    private var settle = 0.0
    private var total = 0.0
    private var windows = 0
    private var fresh: Double? = null

    fun clear() {
        cadence = 0.0
        total = 0.0
        windows = 0
        fresh = null
        pause()
    }

    fun pause() {
        lastT = Double.NaN
        settle = 0.0
        restart()
    }

    private fun restart() {
        sum.fill(0.0)
        square.fill(0.0)
        n = 0
    }

    fun expect(stepsPerMin: Double) {
        cadence = stepsPerMin
    }

    /** Draaisnelheid in rad/s. */
    fun add(sec: Double, x: Float, y: Float, z: Float) {
        val dt = sec - lastT
        lastT = sec
        if (dt.isNaN() || dt <= 0 || dt > 0.2) {
            settle = 0.0
            return restart()
        }
        if (period == 0.0 || dt !in period * 0.6..period * 1.4) {
            period = dt
            // De schokken van je landing eruit; een zwaai blijft onder de 2 Hz.
            filters = if (LOW_HZ * dt > 0.4) emptyList() else List(3) { Filter(false, LOW_HZ * dt) }
            settle = 0.0
            return restart()
        }
        if (filters.isEmpty()) return
        val v = doubleArrayOf(x.toDouble(), y.toDouble(), z.toDouble())
        for (i in 0..2) v[i] = filters[i].next(v[i])
        settle += dt
        if (settle < 1) return
        for (i in 0..2) {
            sum[i] += v[i]
            square[i] += v[i] * v[i]
        }
        if (++n * period < WINDOW_SEC) return
        if (cadence in RUNNING) {
            val rms = sqrt((0..2).sumOf { square[it] / n - (sum[it] / n).pow(2) }.coerceAtLeast(0.0))
            val swings = cadence / 120
            val degrees = Math.toDegrees(2 * sqrt(2.0) * rms / (2 * PI * swings))
            if (degrees in 2.0..200.0) {
                total += degrees
                windows++
                fresh = degrees
            }
        }
        restart()
    }

    fun degrees(): Double? = if (windows < 6) null else total / windows

    fun recent(): Double? = fresh.also { fresh = null }

    private companion object {
        const val LOW_HZ = 4.0
        const val WINDOW_SEC = 10.0
        val RUNNING = 125.0..225.0
    }
}

/** Klimmen en dalen uit de luchtdruk. Die voelt een verschil van enkele decimeters; gps zit er al snel tien meter naast. */
class Barometer {
    private var lastT = Double.NaN
    private var smooth = Double.NaN
    private var start = Double.NaN
    private var turn = Double.NaN

    var up = 0.0
        private set
    var down = 0.0
        private set

    /** Meter boven of onder waar je vertrok; null zonder metingen. */
    val height: Double? get() = if (start.isNaN()) null else smooth - start

    fun clear() {
        lastT = Double.NaN
        smooth = Double.NaN
        start = Double.NaN
        turn = Double.NaN
        up = 0.0
        down = 0.0
    }

    /** Luchtdruk in hPa. */
    fun add(sec: Double, pressure: Float) {
        if (pressure !in 300f..1100f) return
        val h = 44_330 * (1 - (pressure / 1013.25).pow(0.190295))
        if (start.isNaN()) {
            smooth = h
            start = h
            turn = h
        } else smooth += (h - smooth) * (1 - exp(-(sec - lastT).coerceIn(0.0, 60.0) / SMOOTH_SEC))
        lastT = sec
        // Wind en je armzwaai geven kleine rimpels: enkel echte hoogteverschillen tellen.
        if (smooth - turn >= STEP_M) {
            up += smooth - turn
            turn = smooth
        } else if (turn - smooth >= STEP_M) {
            down += turn - smooth
            turn = smooth
        }
    }

    private companion object {
        const val SMOOTH_SEC = 4.0
        const val STEP_M = 1.5
    }
}
