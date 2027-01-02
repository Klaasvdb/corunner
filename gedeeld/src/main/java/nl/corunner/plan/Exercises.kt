package nl.corunner.plan

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Een oefening: hoeveel ([dose], bv. "3 × 12 per been"), waar je op let ([how]) en hoe je ze later zwaarder maakt ([harder]). [motion]: het bewegende figuurtje erbij, als JSON voor [Motion]. */
data class Exercise(val name: String, val dose: String = "", val how: String = "", val harder: String = "", val motion: String? = null) {
    fun toJson(): JSONObject = JSONObject().put("naam", name).put("hoeveel", dose).put("hoe", how).put("zwaarder", harder).also { o -> motion?.let { o.put("beeld", JSONObject(it)) } }

    companion object {
        fun fromJson(o: JSONObject) = Exercise(o.getString("naam"), o.optString("hoeveel"), o.optString("hoe"), o.optString("zwaarder"), o.optJSONObject("beeld")?.toString())
    }
}

/** Je oefeningen naast het lopen, bijvoorbeeld van je kinesist, op vaste dagen van de week. [done]: de dagen waarop je ze deed. */
data class Routine(val days: Set<DayOfWeek> = emptySet(), val list: List<Exercise> = emptyList(), val tip: String = "", val done: Set<LocalDate> = emptySet()) {
    /** Staan ze op [d] nog op het programma? */
    fun open(d: LocalDate) = d !in done && d in week(monday(d), d)

    /** Wat er in deze week te zien is: de dagen waarop je ze deed, en vanaf [today] wat nog komt. Deed je ze al op een andere dag, dan valt de eerste vaste dag weg. */
    fun week(monday: LocalDate, today: LocalDate): List<LocalDate> {
        val all = (0L..6L).map(monday::plusDays)
        val did = all.filter { it in done }
        val next = if (list.isEmpty()) emptyList() else all.filter { it.dayOfWeek in days && it !in done && it >= today }
        return (did + next.takeLast((days.size - did.size).coerceAtLeast(0))).sorted()
    }

    fun toggle(d: LocalDate) = copy(done = if (d in done) done - d else done + d)

    fun toJson(): JSONObject = JSONObject().put("dagen", JSONArray(days.map { it.value }.sorted())).put("lijst", JSONArray().also { a -> list.forEach { a.put(it.toJson()) } })
        .put("tip", tip).put("gedaan", JSONArray(done.sorted().map { "$it" }))

    companion object {
        fun fromJson(o: JSONObject): Routine {
            val d = o.getJSONArray("dagen")
            val l = o.getJSONArray("lijst")
            val g = o.getJSONArray("gedaan")
            return Routine(
                List(d.length()) { DayOfWeek.of(d.getInt(it)) }.toSet(), List(l.length()) { Exercise.fromJson(l.getJSONObject(it)) },
                o.optString("tip"), List(g.length()) { LocalDate.parse(g.getString(it)) }.toSet(),
            )
        }

        /**
         * Twee dagen die bij je loopweek passen: liefst geen loopdag, niet de dag voor een snelle of lange loop, want dan loop je
         * met zware benen, en goed gespreid.
         */
        fun suggest(runs: List<Session>): Set<DayOfWeek> {
            val busy = runs.map { it.date.dayOfWeek }.toSet()
            val before = runs.filter { it.kind.hard || it.kind == Kind.LONG }.map { it.date.dayOfWeek.minus(1) }.toSet()
            fun cost(d: DayOfWeek) = (if (d in busy) 3 else 0) + (if (d in before) 2 else 0)
            return DayOfWeek.entries.flatMap { a -> DayOfWeek.entries.filter { it > a }.map { a to it } }.minBy { (a, b) ->
                val gap = b.value - a.value
                cost(a) + cost(b) + if (minOf(gap, 7 - gap) < 2) 5 else if (minOf(gap, 7 - gap) == 2) 1 else 0
            }.toList().toSet()
        }

        fun monday(d: LocalDate): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }
}
