package nl.corunner.shared

import kotlin.math.abs

/**
 * Zegt tijdens een snel stuk of je tempo klopt. Pas na een halve minuut, want zo lang doet gps erover om bij te benen, en
 * enkel als je er een tijdje aan een stuk naast zit.
 */
class Pacer {
    enum class Advice(val title: String) { SLOWER("Iets trager"), FASTER("Iets sneller") }

    private var side = 0
    private var since = 0L
    private var last = Long.MIN_VALUE / 2

    /** Een nieuw stuk begint met een schone lei. */
    fun reset() {
        side = 0
    }

    /** [inPhaseMs] is hoe lang dit stuk al duurt, [activeMs] de tijd van de hele training. */
    fun check(activeMs: Long, inPhaseMs: Long, pace: Double?, goal: Int): Advice? {
        val off = if (pace == null) 0.0 else pace / goal - 1
        val now = if (inPhaseMs < SETTLE_MS || abs(off) < MARGIN || off > 1) 0 else if (off < 0) -1 else 1
        if (now != side) {
            side = now
            since = activeMs
        }
        if (now == 0 || activeMs - since < HOLD_MS || activeMs - last < REPEAT_MS) return null
        last = activeMs
        return if (now < 0) Advice.SLOWER else Advice.FASTER
    }

    private companion object {
        /** Zo'n 20 seconden per km bij 5:00. */
        const val MARGIN = 0.07
        const val SETTLE_MS = 30_000L
        const val HOLD_MS = 12_000L
        const val REPEAT_MS = 45_000L
    }
}
