package nl.corunner.shared

import kotlin.math.ceil

enum class PhaseType(val label: String) {
    WARMUP("Warming-up"),
    RUN("Lopen"),
    WALK("Wandelen"),
    JOG("Rustig"),
    COOLDOWN("Cooling-down"),
}

/** [round] is 0 voor warming-up en cooling-down. [paceSec] is het streeftempo in seconden per km. */
data class Phase(val type: PhaseType, val durationSec: Int, val round: Int = 0, val paceSec: Int? = null)

data class PhasePosition(val index: Int, val phase: Phase, val remainingSec: Int, val progress: Float)

class IntervalPlan(val phases: List<Phase>, val repeats: Int) {
    val totalSec = phases.sumOf { it.durationSec }

    /** Waar je zit na [activeSec] seconden training, of null als het schema klaar is. */
    fun positionAt(activeSec: Double): PhasePosition? {
        var start = 0.0
        phases.forEachIndexed { index, phase ->
            val end = start + phase.durationSec
            if (activeSec < end) {
                val progress = ((activeSec - start) / phase.durationSec).toFloat().coerceIn(0f, 1f)
                return PhasePosition(index, phase, ceil(end - activeSec).toInt(), progress)
            }
            start = end
        }
        return null
    }

    companion object {
        /** De laatste keer wandelen vervalt als er een cooling-down volgt. */
        fun build(warmupSec: Int, runSec: Int, walkSec: Int, repeats: Int, cooldownSec: Int) = IntervalPlan(
            buildList {
                if (warmupSec > 0) add(Phase(PhaseType.WARMUP, warmupSec))
                for (round in 1..repeats) {
                    if (runSec > 0) add(Phase(PhaseType.RUN, runSec, round))
                    if (walkSec > 0 && (round < repeats || cooldownSec <= 0)) add(Phase(PhaseType.WALK, walkSec, round))
                }
                if (cooldownSec > 0) add(Phase(PhaseType.COOLDOWN, cooldownSec))
            },
            repeats,
        )
    }
}
