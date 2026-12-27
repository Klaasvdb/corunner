package nl.corunner.plan

import nl.corunner.shared.Feeling
import nl.corunner.shared.WorkoutSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Wat je na afloop zei. */
data class Verdict(val feeling: Feeling?, val pain: Boolean = false)

/** Een voorstel om het schema bij te sturen. Er verandert niets tot je het goedkeurt. [key] zorgt dat een afgewezen voorstel niet terugkomt. */
data class Proposal(val key: String, val title: String, val why: String, val plan: Plan)

/** Legt je trainingen naast het schema en stelt aanpassingen voor. */
class Coach(private val plan: Plan, all: List<WorkoutSummary>, verdicts: Map<Long, Verdict>, private val today: LocalDate, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val runs = all.filter { !it.demo && it.distanceM >= 500 && it.activeMs / it.distanceM < 1200 }.sortedBy { it.startEpochMs }
    private val said = runs.associate { it.startEpochMs to (verdicts[it.startEpochMs] ?: Verdict(it.feeling, it.pain)) }

    private fun day(w: WorkoutSummary): LocalDate = Instant.ofEpochMilli(w.startEpochMs).atZone(zone).toLocalDate()

    /** Welke training bij welke afspraak hoort: eerst wat het horloge zegt, dan dezelfde dag, dan een dag ernaast. */
    val done: Map<String, WorkoutSummary> = buildMap {
        val left = runs.toMutableList()
        fun give(s: Session, w: WorkoutSummary?) {
            if (w != null) {
                put(s.id, w)
                left.remove(w)
            }
        }
        fun fits(s: Session, w: WorkoutSummary) = w.distanceM >= s.distanceM * 0.35
        val past = plan.sessions.filter { it.date <= today.plusDays(1) }
        for (s in past) give(s, left.lastOrNull { it.sessionId == s.id && abs(ChronoUnit.DAYS.between(day(it), s.date)) <= 7 })
        for (s in past) if (s.id !in this) give(s, left.filter { it.sessionId == null && day(it) == s.date && fits(s, it) }.maxByOrNull { it.distanceM })
        for (s in past) if (s.id !in this) give(s, left.filter { it.sessionId == null && abs(ChronoUnit.DAYS.between(day(it), s.date)) == 1L && fits(s, it) }.maxByOrNull { it.distanceM })
    }

    fun missed(s: Session) = s.date < today && s.id !in done

    /** De eerstvolgende training die nog niet gelopen is. */
    val next: Session? = plan.sessions.firstOrNull { it.date >= today && it.id !in done }

    private val open = plan.sessions.filter { it.date >= today && it.id !in done }
    private val fixed = plan.sessions - open.toSet()
    private val planner = Planner(plan.setup, plan.level)

    private fun with(changed: List<Session>, level: Level = plan.level, made: LocalDate = plan.made) = plan.copy(level = level, made = made, sessions = (fixed + changed).sortedBy { it.date })

    private fun rebuilt(level: Level): Plan {
        val busy = fixed.filter { it.date >= today }.map { it.date }.toSet()
        // Wie vandaag al liep, begint morgen verder.
        val from = if (runs.any { day(it) == today }) today.plusDays(1) else today
        return with(Planner(plan.setup, level).build(from).filter { it.date !in busy }, level, today)
    }

    private fun gentler(s: Session, part: Double): Session = if (s.kind == Kind.RACE || s.kind == Kind.RUNWALK) s
    else planner.easy(s.date, s.distanceM / 1000.0 * part).copy(id = s.id, kind = if (s.kind == Kind.LONG) Kind.LONG else Kind.EASY)

    fun proposal(closed: Set<String> = emptySet()): Proposal? = all().firstOrNull { it.key !in closed }

    private fun all(): Sequence<Proposal> = sequence {
        val recent = runs.filter { day(it) > today.minusDays(10) && day(it) <= today }
        val last = recent.lastOrNull()

        if (last != null && said[last.startEpochMs]?.pain == true && open.isNotEmpty()) {
            val until = maxOf(today, day(last)).plusDays(3)
            val new = open.filter { it.date > until || it.kind == Kind.RACE }.map { if (it.date <= until.plusDays(7)) gentler(it, 0.7) else if (it.date <= until.plusDays(14)) gentler(it, 0.85) else it }
            if (new != open) yield(Proposal("pijn-${last.startEpochMs}", "Eerst rust", "Je had pijn. Ik stel drie dagen zonder lopen voor en daarna twee rustige, kortere weken. Blijft het pijn doen of wordt het erger, stop dan en ga langs bij een dokter of kinesist.", with(new)))
        }

        val gone = plan.sessions.filter { it.date in today.minusDays(14)..today.minusDays(1) && missed(it) && it.date >= plan.made }
        if (gone.size >= 3 && recent.none { day(it) >= gone[gone.size - 3].date }) {
            val now = Level.learn(runs, plan.setup.maxHr, today, zone) ?: plan.level
            val level = now.copy(weekKm = minOf(now.weekKm, plan.level.weekKm), longestKm = minOf(now.longestKm, maxOf(plan.level.longestKm, now.longestKm)))
            yield(Proposal("gemist-${gone.last().id}", "Opnieuw oppikken", "Je miste ${gone.size} trainingen. Inhalen is niet slim; ik bouw het schema opnieuw op vanaf wat je nu aankunt.", rebuilt(level)))
        }

        val rated = recent.filter { said[it.startEpochMs]?.feeling != null }.takeLast(3)
        val heavy = rated.filter { said[it.startEpochMs]?.feeling == Feeling.HEAVY }
        val byRun = done.entries.associate { it.value.startEpochMs to it.key }
        // Een rustige loop die toch veel tijd in de hoogste zones kostte, was niet rustig.
        val hot = recent.takeLast(2).filter { w ->
            val s = plan.sessions.firstOrNull { it.id == byRun[w.startEpochMs] }
            s != null && !s.kind.hard && s.kind != Kind.RUNWALK && w.zoneMs.size == 5 && w.zoneMs.sum() > 0 && (w.zoneMs[3] + w.zoneMs[4]).toDouble() / w.zoneMs.sum() > 0.35
        }
        if (heavy.size >= 2 && last != null || hot.size >= 2) {
            val until = today.plusDays(7)
            val new = open.map { if (it.date <= until) gentler(it, 0.85) else it }
            val why = if (heavy.size >= 2) "Je vond ${heavy.size} van je laatste ${rated.size} trainingen zwaar." else "Je hartslag bleef bij twee rustige lopen lang te hoog."
            if (new != open) yield(Proposal("zwaar-${last!!.startEpochMs}", "Een rustigere week", "$why Ik stel een week voor zonder snelle trainingen en met wat minder kilometers.", with(new)))
        }

        // Een gemiste lange loop mag nog een of twee dagen opschuiven, als er geen zware training tegenaan ligt.
        val long = plan.sessions.lastOrNull { it.kind == Kind.LONG && it.date in today.minusDays(2)..today.minusDays(1) && missed(it) }
        if (long != null) {
            val day = listOf(today, today.plusDays(1)).firstOrNull { d ->
                open.none { it.date == d } && runs.none { day(it) == d } && open.none { it.kind.hard && abs(ChronoUnit.DAYS.between(it.date, d)) <= 1 }
            }
            if (day != null) yield(
                Proposal(
                    "lang-${long.id}", "Lange loop opschuiven", "Je lange duurloop ging niet door. Hij kan nog ${if (day == today) "vandaag" else "morgen"}; andere gemiste trainingen laat je gewoon vallen.",
                    plan.copy(sessions = (plan.sessions - long + long.copy(date = day)).sortedBy { it.date }),
                ),
            )
        }

        if (rated.size == 3 && rated.all { said[it.startEpochMs]?.feeling == Feeling.LIGHT && said[it.startEpochMs]?.pain != true } && gone.isEmpty() && open.size > 2) {
            val v = plan.level.copy(vdot = (plan.level.vdot * 1.03).coerceAtMost(Level.MAX), weekKm = now().weekKm * 1.05, longestKm = now().longestKm)
            yield(Proposal("licht-${last!!.startEpochMs}", "Een stapje erbij", "Je laatste drie trainingen waren licht. Ik stel iets snellere tempo's en iets meer kilometers voor.", rebuilt(v)))
        }

        val since = runs.filter { day(it) > plan.made }
        if (since.size >= 4 && open.size > 2) Level.learn(since, plan.setup.maxHr, today, zone)?.let { seen ->
            val change = seen.vdot - plan.level.vdot
            if (abs(change) >= 1.5) yield(
                Proposal(
                    "niveau-${plan.made}-${since.size / 4}", if (change > 0) "Je wordt sneller" else "Tempo's bijstellen",
                    "Uit je laatste trainingen blijkt een ${if (change > 0) "hoger" else "lager"} niveau dan waarmee dit schema gemaakt is. Ik pas de tempo's aan.",
                    rebuilt(now().copy(vdot = plan.level.vdot + change.coerceIn(-3.0, 3.0))),
                ),
            )
        }
    }

    /** Je huidige omvang volgens het schema, zodat een nieuwe berekening niet terugvalt naar het begin. */
    private fun now(): Level {
        val seen = Level.learn(runs, plan.setup.maxHr, today, zone) ?: return plan.level
        return Level(maxOf(seen.weekKm, plan.level.weekKm * 0.9), maxOf(seen.longestKm, plan.level.longestKm * 0.9), plan.level.vdot, seen.runs)
    }
}
