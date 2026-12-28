package nl.corunner.plan

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Hoe heuvelachtig je wedstrijd is, in meter stijgen per kilometer. */
enum class Course(val label: String) {
    FLAT("vlak"), ROLLING("glooiend"), HILLY("heuvelachtig");

    companion object {
        fun of(perKm: Double) = if (perKm < 8) FLAT else if (perKm < 15) ROLLING else HILLY
    }
}

/** Hoeveel meter stijgen per kilometer bij een training past; [avoidSteep] is geen steile klimmen. */
data class ClimbGoal(val low: Double, val high: Double, val avoidSteep: Boolean)

object Hills {
    /** Wat de hoogtemeters kosten, als extra vlakke meters. Hoe steiler het parcours, hoe minder je bergaf terugwint. Een schatting. */
    fun extraM(distanceM: Int, climbM: Int): Double = climbM * minOf(10.0, 2 + climbM * 1000.0 / distanceM / 5)

    /** Zo groeit het klimwerk naar de wedstrijd toe: van 40% twaalf weken vooraf tot alles twee weken vooraf, en nooit meteen vol. */
    private fun build(race: LocalDate, made: LocalDate, on: LocalDate): Double {
        val left = ChronoUnit.DAYS.between(on, race) / 7.0
        val since = ChronoUnit.DAYS.between(made, on) / 7.0
        return minOf(1 - 0.06 * (left - 2), 0.4 + 0.1 * since).coerceIn(0.4, 1.0)
    }

    /** Null als hoogte er niet toe doet. [made] is de dag waarop het schema gemaakt werd. */
    fun goal(setup: Setup, s: Session, made: LocalDate): ClimbGoal? = goal(setup, s.kind, s.hills, s.date, made)

    fun goal(setup: Setup, kind: Kind, hills: Boolean, date: LocalDate, made: LocalDate): ClimbGoal? {
        if (kind == Kind.RACE) return null
        if (hills) return ClimbGoal(10.0, 60.0, false)
        // Tempo's kloppen enkel op vlakke grond, en wie begint met lopen heeft aan de afstand genoeg.
        if (kind.hard) return ClimbGoal(0.0, 5.0, true)
        if (kind == Kind.RUNWALK) return ClimbGoal(0.0, 8.0, true)
        val race = setup.race?.takeIf { setup.aim == Aim.RACE } ?: return null
        val avoid = race.course != Course.HILLY && !setup.steep
        if (race.course == Course.FLAT) return if (avoid) ClimbGoal(0.0, 10.0, true) else null
        val want = race.climbPerKm * build(race.date, made, date)
        // De laatste week spaar je je benen.
        if (ChronoUnit.DAYS.between(date, race.date) < 7) return ClimbGoal(0.0, want / 2, true)
        return ClimbGoal(want * 0.7, want * 1.3, avoid)
    }
}
