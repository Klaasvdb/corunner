package nl.corunner.shared

import kotlin.math.roundToInt

/** Tempo uit meetikken: gemiddelde van de laatste 8 tikken, na 2 seconden stilte opnieuw. */
class TapTempo {
    private val taps = ArrayDeque<Long>()

    fun tap(nowMs: Long): Int? {
        if (taps.isNotEmpty() && nowMs - taps.last() > 2000) taps.clear()
        taps.addLast(nowMs)
        while (taps.size > 8) taps.removeFirst()
        val span = taps.last() - taps.first()
        if (taps.size < 3 || span <= 0) return null
        return (60_000.0 * (taps.size - 1) / span).roundToInt()
    }
}
