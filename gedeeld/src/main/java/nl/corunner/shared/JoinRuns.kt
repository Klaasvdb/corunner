package nl.corunner.shared

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Plakt twee stukken van dezelfde loop aan elkaar, bijvoorbeeld als regen of een mouw de training te vroeg stopte. */
object JoinRuns {
    /** Langer ertussen is een andere loop. */
    private const val MAX_GAP_MS = 2 * 3_600_000L

    /** Een stuk met een gelijkmatig tempo, om de kilometers over de naad heen opnieuw te tellen. */
    private class Piece(val m: Double, val ms: Double, val hr: Int?)

    /** Wanneer de training eindigde, pauzes inbegrepen voor zover we dat weten. */
    private fun end(w: WorkoutSummary) = w.startEpochMs + maxOf(w.activeMs, ((w.route.lastOrNull()?.getOrNull(2) ?: 0.0) * 1000).toLong())

    /** Horen deze twee bij elkaar? De volgorde maakt niet uit. */
    fun fits(x: WorkoutSummary, y: WorkoutSummary): Boolean {
        val (a, b) = listOf(x, y).sortedBy { it.startEpochMs }
        return a.startEpochMs != b.startEpochMs && !a.demo && !b.demo && b.startEpochMs - end(a) in -60_000..MAX_GAP_MS
    }

    /** Het andere stuk van [w], als er een is: het vorige of het volgende dat er dicht genoeg bij ligt. */
    fun partner(w: WorkoutSummary, all: List<WorkoutSummary>): WorkoutSummary? = all.filter { fits(w, it) }.minByOrNull { kotlin.math.abs(it.startEpochMs - w.startEpochMs) }

    /** Het geheel krijgt de start van het eerste stuk. De tijd ertussen telt niet als looptijd. */
    fun join(x: WorkoutSummary, y: WorkoutSummary): WorkoutSummary {
        val (a, b) = listOf(x, y).sortedBy { it.startEpochMs }
        val ms = a.activeMs + b.activeMs
        val shift = (b.startEpochMs - a.startEpochMs) / 1000.0

        fun mean(get: (WorkoutSummary) -> Double?): Double? = listOf(a, b).mapNotNull { w -> get(w)?.let { it to w.activeMs } }
            .takeIf { it.isNotEmpty() }?.let { l -> l.sumOf { it.first * it.second } / l.sumOf { it.second }.coerceAtLeast(1) }
        fun Double.to(digits: Int) = (if (digits == 0) 1.0 else if (digits == 1) 10.0 else 100.0).let { (this * it).roundToLong() / it }

        return WorkoutSummary(
            startEpochMs = a.startEpochMs,
            intervals = a.intervals || b.intervals,
            activeMs = ms,
            distanceM = a.distanceM + b.distanceM,
            calories = a.calories + b.calories,
            avgHr = mean { it.avgHr?.toDouble() }?.roundToInt(),
            maxHr = listOfNotNull(a.maxHr, b.maxHr).maxOrNull(),
            avgCadence = WorkoutSummary.perMinute(a.steps + b.steps, ms),
            steps = a.steps + b.steps,
            elevationGainM = a.elevationGainM + b.elevationGainM,
            splits = kilometres(pieces(a) + pieces(b)),
            zoneMs = List(maxOf(a.zoneMs.size, b.zoneMs.size)) { (a.zoneMs.getOrNull(it) ?: 0) + (b.zoneMs.getOrNull(it) ?: 0) },
            route = a.route + b.route.map { p -> if (p.size < 3) p else p.copyOf().also { it[2] = (it[2] + shift).to(1) } },
            sessionId = a.sessionId ?: b.sessionId,
            feeling = b.feeling ?: a.feeling,
            pain = a.pain || b.pain,
            contactMs = mean { it.contactMs }?.to(0),
            bounceCm = mean { it.bounceCm }?.to(1),
            imbalance = mean { it.imbalance }?.to(1),
            armDeg = mean { it.armDeg }?.to(0),
            landingG = mean { it.landingG }?.to(2),
            rhythm = mean { it.rhythm }?.to(1),
            descentM = if (a.descentM == null && b.descentM == null) null else (a.descentM ?: 0.0) + (b.descentM ?: 0.0),
            // Wat na de echte laatste meter gemeten is, telt.
            recovery = b.recovery ?: a.recovery,
            vo2 = b.vo2 ?: a.vo2,
            track = track(a.track, b.track, shift),
            parts = a.parts.ifEmpty { listOf(a.startEpochMs) } + b.parts.ifEmpty { listOf(b.startEpochMs) },
        )
    }

    /** De bewaarde kilometers, en wat er na de laatste nog kwam. */
    private fun pieces(w: WorkoutSummary): List<Piece> {
        val whole = w.splits.map { Piece(1000.0, it.durationMs.toDouble(), it.avgHr) }
        val m = w.distanceM - whole.sumOf { it.m }
        val ms = w.activeMs - whole.sumOf { it.ms }
        // Kloppen de kilometers niet met het totaal, dan verdelen we de tijd gelijk.
        if (m < 0 || ms < 0) return listOf(Piece(w.distanceM, w.activeMs.toDouble(), w.avgHr))
        val beats = w.avgHr?.let { avg -> avg.toDouble() * w.activeMs - whole.sumOf { (it.hr ?: avg) * it.ms } }
        val hr = if (beats == null || ms < 1) null else (beats / ms).roundToInt().takeIf { it in 40..230 } ?: w.avgHr
        return whole + Piece(m, ms, hr)
    }

    private fun kilometres(all: List<Piece>): List<Split> {
        val out = ArrayList<Split>()
        var m = 0.0
        var ms = 0.0
        var beats = 0.0
        var known = 0.0
        for (p in all) {
            var left = p.m
            if (left <= 0) {
                ms += p.ms
                continue
            }
            while (left > 0) {
                val take = minOf(left, 1000 - m)
                val part = p.ms * take / p.m
                m += take
                ms += part
                left -= take
                if (p.hr != null) {
                    beats += p.hr * part
                    known += part
                }
                if (m >= 1000 - 1e-6) {
                    out.add(Split(out.size + 1, ms.roundToLong(), if (known > 0) (beats / known).roundToInt() else null))
                    m = 0.0
                    ms = 0.0
                    beats = 0.0
                    known = 0.0
                }
            }
        }
        return out
    }

    private fun track(a: Track?, b: Track?, shift: Double): Track? {
        if (b == null) return a
        if (a != null && a.stepSec != b.stepSec) return a
        val by = (shift / b.stepSec).roundToInt()
        val series = (a?.series?.keys.orEmpty() + b.series.keys).associateWith { m ->
            val first = a?.get(m).orEmpty()
            val second = b[m] ?: return@associateWith first
            List(maxOf(first.size, by + second.size)) { i -> second.getOrNull(i - by) ?: first.getOrNull(i) }
        }
        return Track(b.stepSec, series)
    }
}
