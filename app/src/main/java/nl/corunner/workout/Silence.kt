package nl.corunner.workout

/**
 * Merkt dat een sensor stilviel die wel aangemeld is. Dat gebeurt als de sensordienst van het horloge herstart:
 * die vergeet dan wie er luisterde en meldt niets.
 */
class Silence(private val limitMs: Long = 15_000, private val retryMs: Long = 30_000) {
    private val last = HashMap<Int, Long>()
    private var tried = Long.MIN_VALUE / 2

    fun clear() {
        last.clear()
        tried = Long.MIN_VALUE / 2
    }

    /** Vanaf nu verwachten we metingen van [type]. */
    fun expect(type: Int, now: Long) {
        last[type] = now
    }

    fun heard(type: Int, now: Long) {
        last[type] = now
    }

    fun fresh(type: Int, now: Long): Boolean = last[type]?.let { now - it < limitMs } == true

    /** Tijd om opnieuw aan te melden? Hoogstens om de [retryMs], want een sensor kan ook echt weg zijn. */
    fun retry(now: Long): Boolean {
        if (now - tried < retryMs || last.values.none { now - it >= limitMs }) return false
        tried = now
        return true
    }
}
