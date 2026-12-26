package nl.corunner.shared

/**
 * Bewaakt of er tijdens een actieve training nog metingen binnenkomen. Blijft het stil, dan volgen drie stappen: vragen om
 * wat klaarligt, opnieuw aanmelden, en ten slotte een nieuwe opname beginnen. Helpt ook dat niet, dan wordt er telkens
 * langer gewacht; wie zijn horloge even afdoet, krijgt dus geen eindeloze reeks herstarts.
 */
class SensorWatch {
    enum class Action { FLUSH, REREGISTER, RESTART }

    private var lastHeardMs = 0L
    private var lastRestartMs: Long? = null
    private var taken = 0
    private var factor = 1

    fun start(now: Long) {
        lastHeardMs = now
        lastRestartMs = null
        taken = 0
        factor = 1
    }

    /** Er kwam een echte meting binnen. */
    fun heard(now: Long) {
        lastHeardMs = now
        taken = 0
        if (lastRestartMs?.let { now - it > STABLE_MS } == true) factor = 1
    }

    /** Pauze: stilte is dan normaal. */
    fun rest(now: Long) {
        lastHeardMs = now
        taken = 0
    }

    fun silentMs(now: Long) = now - lastHeardMs

    fun check(now: Long): Action? {
        if (taken >= Action.entries.size || silentMs(now) < LIMITS_MS[taken] * factor) return null
        return Action.entries[taken++].also { if (it == Action.RESTART) restarted(now) }
    }

    /** Ook aan te roepen als de opname om een andere reden opnieuw begint. */
    fun restarted(now: Long) {
        lastRestartMs = now
        lastHeardMs = now
        taken = 0
        factor = (factor * 2).coerceAtMost(MAX_FACTOR)
    }

    private companion object {
        val LIMITS_MS = longArrayOf(15_000, 25_000, 40_000)
        const val STABLE_MS = 60_000L
        const val MAX_FACTOR = 8
    }
}
