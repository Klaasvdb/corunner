package nl.corunner.shared

import kotlin.math.PI
import kotlin.math.tan

/** Tweede orde Butterworth; [ratio] is de grens gedeeld door de meetfrequentie. */
internal class Filter(high: Boolean, ratio: Double) {
    private val k = tan(PI * ratio)
    private val n = 1 / (1 + SQRT2 * k + k * k)
    private val b0 = if (high) n else k * k * n
    private val b1 = if (high) -2 * n else 2 * k * k * n
    private val a1 = 2 * (k * k - 1) * n
    private val a2 = (1 - SQRT2 * k + k * k) * n
    private var s1 = 0.0
    private var s2 = 0.0

    fun next(x: Double): Double {
        val y = b0 * x + s1
        s1 = b1 * x - a1 * y + s2
        s2 = b0 * x - a2 * y
        return y
    }

    private companion object {
        const val SQRT2 = 1.4142135623730951
    }
}
