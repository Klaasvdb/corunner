package nl.corunner.plan

import nl.corunner.shared.Phase
import nl.corunner.shared.PhaseType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Stelt het schema op met vaste, bekende regels: rustig opbouwen (hoogstens zo'n 8% per week), elke vierde week minder,
 * een lange loop per week, hoogstens een of twee snelle trainingen met rust ertussen, en afbouwen voor de wedstrijd.
 *
 * Rustige en lange lopen gaan op tijd en hartslag; kilometers zijn er enkel om mee te rekenen. Geen training duurt meer dan 10%
 * langer dan je langste van de 30 dagen ervoor: daarboven stijgt het risico op een blessure (BJSM 2025, 5205 lopers).
 */
class Planner(private val setup: Setup, private val level: Level) {
    private val days = setup.days.sorted()
    private val longDay = if (setup.longDay in days) setup.longDay else days.last()
    private val race = setup.race.takeIf { setup.aim == Aim.RACE }
    private val racePace: Int? = race?.let { (it.targetSec ?: Vdot.predict(level.vdot, it.effortM)) * 1000 / it.effortM }?.roundToInt()

    private val hilly = race?.course == Course.HILLY
    private lateinit var made: LocalDate

    /** Wat er al gepland is, om de opbouw te bewaken. */
    private val earlier = ArrayList<Session>()

    private class Week(val km: Double, val long: Double, val stage: Int?)

    fun build(from: LocalDate): List<Session> {
        made = from
        earlier.clear()
        val first = from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val count = if (race != null) (ChronoUnit.WEEKS.between(first, race.date).toInt() + 1).coerceAtLeast(1) else OPEN_WEEKS
        val weeks = volumes(count)
        val out = ArrayList<Session>()
        weeks.forEachIndexed { i, w ->
            val new = week(first.plusWeeks(i.toLong()), i, count, w)
            out += new
            earlier += new.filter { it.kind != Kind.RACE && it.date >= from }
        }
        return out.filter { it.date >= from }.sortedBy { it.date }
    }

    // --- Hoeveel per week ---

    private fun volumes(count: Int): List<Week> {
        val stage = firstStage()
        val rw = if (stage == null) 0 else STAGES.size - stage
        val taper = race?.let { taper(it.distanceM) }.orEmpty()
        val low = days.size * 2.5
        var km = if (stage != null) days.size * 3.0 else maxOf(level.weekKm, low)
        val share = when (days.size) { in 0..2 -> 0.60; 3 -> 0.46; 4 -> 0.40; else -> 0.34 }
        // Nooit verder beginnen dan net voorbij wat je al liep, ook niet als je veel kilometers in weinig dagen doet.
        var long = maxOf(minOf(level.longestKm, km * share), minOf(km / days.size, maxOf(level.longestKm * 1.1, 3.0)))
        val top = maxOf(peak(), minOf(km, 100.0))
        val longTop = longest()
        val out = ArrayList<Week>()
        var reached = km
        var reachedLong = long
        for (i in 0 until count) {
            if (stage != null && i < rw) {
                out += Week(0.0, 0.0, stage + i)
                continue
            }
            val left = count - 1 - i
            if (left < taper.size) {
                val f = taper[taper.size - 1 - left]
                out += Week(reached * f, minOf(reachedLong * f, reached * f * share), null)
                continue
            }
            val step = i - rw
            if (step > 0 && setup.aim != Aim.KEEP) {
                km = minOf(top, maxOf(km * 1.08, km + 0.8))
                long = minOf(longTop, maxOf(long, minOf(maxOf(long * 1.1, long + 0.7), km * share)))
            }
            reached = km
            reachedLong = long
            // Elke vierde week herstellen; de opbouw gaat daarna verder waar ze was.
            val rest = step % 4 == 3
            out += Week(if (rest) km * 0.75 else km, if (rest) long * 0.75 else long, null)
        }
        return out
    }

    private fun peak(): Double {
        val perDay: Double
        val goal: Double
        when (val d = race?.distanceM ?: 0) {
            0 -> { goal = level.weekKm * 1.5 + 5; perDay = 10.0 }
            in 1..6000 -> { goal = 25.0; perDay = 8.0 }
            in 6001..12_000 -> { goal = 35.0; perDay = 10.0 }
            in 12_001..25_000 -> { goal = 48.0; perDay = 13.0 }
            else -> { goal = if (d > 0) 65.0 else 0.0; perDay = 16.0 }
        }
        return minOf(goal, perDay * days.size)
    }

    private fun longest(): Double {
        val km = when (race?.distanceM ?: 0) {
            0 -> 16.0
            in 1..6000 -> 9.0
            in 6001..12_000 -> 14.0
            in 12_001..25_000 -> 19.0
            else -> 32.0
        }
        // Langer dan drie uur trainen kost meer dan het oplevert.
        return minOf(maxOf(km, minOf(level.longestKm, 32.0)), 3 * 3600.0 / (level.easy * (race?.let { it.effortM / it.distanceM } ?: 1.0)))
    }

    // --- Een week ---

    private fun week(monday: LocalDate, i: Int, count: Int, w: Week): List<Session> {
        fun date(d: DayOfWeek) = monday.plusDays(d.value - 1L)
        val sunday = monday.plusDays(6)
        val main = race?.takeIf { it.date in monday..sunday }
        val tune = setup.tune.filter { it.date in monday..sunday && (race == null || it.date < race.date) }
        val races = tune + listOfNotNull(main)
        val out = ArrayList<Session>()
        for (r in races) out += race(r, r === main)

        if (w.stage != null) {
            for (d in days) if (races.none { near(date(d), it.date) }) out += runWalk(date(d), w.stage)
            return out
        }
        if (main != null) {
            // Wedstrijdweek: enkel nog kort en rustig, en de dag ervoor niets.
            val rest = days.map(::date).filter { it < main.date.minusDays(1) }
            rest.forEach { out += easy(it, (w.km / maxOf(2, rest.size)).coerceIn(2.5, 7.0) * level.easy) }
            return out
        }
        val afterRace = setup.tune.any { it.date in monday.minusDays(7)..monday.minusDays(1) }
        val free = days.filter { d -> races.none { near(date(d), it.date) } }
        var km = w.km - tune.sumOf { it.distanceM / 1000.0 }
        val long = free.firstOrNull { it == longDay }?.takeIf { races.isEmpty() }
        if (long != null) {
            out += long(date(long), w.long)
            km -= w.long
        }
        val quality = if (races.isNotEmpty() || afterRace || !ready(i, w)) emptyList() else fastDays(free.filter { it != long }, count - 1 - i)
        quality.forEachIndexed { n, d ->
            val s = fast(date(d), i + n, i.toDouble() / maxOf(1, count - 1), count - 1 - i, w.km)
            out += s
            km -= s.distanceM / 1000.0
        }
        val others = free.filter { it != long && it !in quality }
        others.forEach { out += easy(date(it), minOf(km / others.size, w.long.takeIf { l -> l > 3 } ?: 99.0) * level.easy) }
        return out
    }

    private fun near(a: LocalDate, race: LocalDate) = a == race || a == race.minusDays(1) || a == race.plusDays(1)

    /** Snel lopen pas als er een basis is, en in de eerste week nog niet. Op peil blijven kan met om de week. */
    private fun ready(i: Int, w: Week) = i >= 1 && w.km >= 12 && firstStage() == null && (setup.aim != Aim.KEEP || i % 2 == 1)

    private fun fastDays(free: List<DayOfWeek>, left: Int): List<DayOfWeek> {
        fun gap(a: DayOfWeek, b: DayOfWeek) = abs(a.value - b.value).let { minOf(it, 7 - it) }
        val ok = free.filter { gap(it, longDay) >= 2 }.ifEmpty { return emptyList() }
        // Met twee dagen per week blijft er naast de lange loop een over: om de week snel.
        if (days.size < 3 && left % 2 == 0) return emptyList()
        val one = ok.maxBy { gap(it, longDay) * 10 - it.value }
        val two = if (days.size >= 5 && level.weekKm >= 30 && left > 1) ok.filter { gap(it, one) >= 2 }.maxByOrNull { gap(it, one) } else null
        return listOfNotNull(one, two)
    }

    // --- Trainingen ---

    private fun id(d: LocalDate) = d.toString()
    private fun hr(part: Double) = (setup.maxHr * part).roundToInt()

    /** Hoeveel langer een rustige loop duurt door het klimmen dat erbij hoort. */
    private fun slow(kind: Kind, date: LocalDate): Double {
        val goal = if (race == null || !::made.isInitialized) null else Hills.goal(setup, kind, false, date, made)
        val perKm = goal?.takeIf { it.low > 0 }?.let { (it.low + it.high) / 2 } ?: 0.0
        return 1 + Hills.extraM(1000, perKm.roundToInt()) / 1000
    }

    /** Het langste dat op [date] verantwoord is, in seconden. */
    private fun cap(date: LocalDate): Double {
        val monday = date.minusDays(date.dayOfWeek.value - 1L)
        val recent = earlier.filter { it.date < monday && it.date >= date.minusDays(30) }.maxOfOrNull { it.durationSec } ?: 0
        // Wat je voor het schema al liep, telt de eerste weken mee. Wie van nul komt, begint met een kwartier.
        val before = if (!::made.isInitialized || ChronoUnit.DAYS.between(made, date) < 30) maxOf(level.baseSec, 15 * 60) else 0
        return maxOf(recent, before).let { if (it == 0) level.baseSec else it } * 1.1
    }

    /** Naar vijf minuten. Zou de opbouw daardoor stilvallen, dan naar een hele minuut. */
    private fun round(sec: Double, most: Double): Int {
        val near = (sec / 300).roundToInt().coerceAtLeast(3) * 300
        if (near <= most) return near
        val five = (most / 300).toInt() * 300
        return if (most - five > most * 0.05) (most / 60).toInt() * 60 else five
    }

    private fun timed(date: LocalDate, kind: Kind, sec: Int, slow: Double, note: String) = Session(
        id(date), date, kind, (sec * 2.0 / (level.easy * slow)).roundToInt().coerceAtLeast(2) * 500, sec, hrLow = hr(0.62), hrHigh = hr(0.70), note = note, hrWarn = hr(0.75),
    )

    /** Een rustige loop van ongeveer [sec] seconden op vlakke grond, binnen de tijd die je hebt en wat verantwoord is. */
    fun easy(date: LocalDate, sec: Double): Session {
        val slow = slow(Kind.EASY, date)
        return timed(date, Kind.EASY, round(sec * slow, minOf(setup.maxMin * 60.0, cap(date))), slow, "Zo rustig dat je nog vlot kunt praten.")
    }

    private fun long(date: LocalDate, km: Double): Session {
        val slow = slow(Kind.LONG, date)
        return timed(date, Kind.LONG, round(km * level.easy * slow, minOf(cap(date), MAX_LONG)), slow, "Rustig, je moet nog kunnen praten. De tijd op je benen telt, niet de snelheid.")
    }

    /** Korter dan gepland, bijvoorbeeld na pijn of een zware week. */
    fun shorter(s: Session, part: Double): Session = ((s.durationSec * part / 300).toInt() * 300).coerceAtLeast(900).coerceAtMost(maxOf(s.durationSec, 900)).let {
        timed(s.date, if (s.kind == Kind.LONG) Kind.LONG else Kind.EASY, it, 1.0, "Zo rustig dat je nog vlot kunt praten.").copy(id = s.id)
    }

    /** Zet een rustige of lange loop uit een ouder schema om naar minuten en de lagere hartslag. */
    fun onTime(s: Session): Session = if (!s.timed) s else s.copy(durationSec = (s.durationSec / 300.0).roundToInt().coerceAtLeast(3) * 300, hrLow = hr(0.62), hrHigh = hr(0.70), hrWarn = hr(0.75))

    private fun race(r: Race, main: Boolean) = Session(
        id(r.date), r.date, Kind.RACE, r.distanceM, r.targetSec ?: Vdot.predict(level.vdot, r.effortM),
        paceSec = (r.targetSec ?: Vdot.predict(level.vdot, r.effortM)) * 1000 / r.distanceM,
        note = r.name.ifBlank { if (main) "Je wedstrijd" else "Tussenwedstrijd" } + ". Start rustiger dan je denkt te kunnen." + if (r.course == Course.HILLY) " Loop bergop op gevoel, niet op tempo." else "",
    )

    private fun fast(date: LocalDate, n: Int, progress: Double, left: Int, weekKm: Double): Session {
        val weekSec = weekKm * level.easy
        val far = (race?.distanceM ?: 10_000) > 12_000
        if (hilly && progress < 0.25) return built(date, Kind.INTERVAL, 6, 30, 90, null, "Korte stukken bergop: vlot, met kleine passen. Loop telkens rustig terug naar beneden.", true)
        if (progress < 0.25) return built(date, Kind.INTERVAL, 6, 30, 90, level.interval, "Korte versnellingen: vlot en ontspannen, geen sprint.")
        if (racePace != null && left in 1..4 && n % 2 == 0) {
            val sec = if (far) 600 else 300
            return built(date, Kind.TEMPO, times(weekSec * 0.15, sec, 2, 4), sec, 120, racePace, "Op wedstrijdtempo: zo voelt het straks.")
        }
        if (n % 2 == 0 || far && n % 3 != 1) {
            val sec = if (progress < 0.5) 360 else 480
            return built(date, Kind.TEMPO, times(weekSec * 0.12, sec, 2, 4), sec, 90, level.threshold, "Stevig maar beheerst: je kunt nog een paar woorden zeggen.")
        }
        if (hilly) return built(date, Kind.INTERVAL, times(weekSec * 0.08, 90, 4, 8), 90, 120, null, "Stevig bergop op gevoel, telkens dezelfde klim. Loop rustig terug naar beneden.", true)
        val sec = if (progress < 0.5) 120 else 180
        return built(date, Kind.INTERVAL, times(weekSec * 0.09, sec, 3, 6), sec, 120, level.interval, "Hard, maar de laatste herhaling moet even snel lukken als de eerste.")
    }

    private fun times(budgetSec: Double, sec: Int, min: Int, max: Int) = (budgetSec / sec).toInt().coerceIn(min, max)

    private fun built(date: LocalDate, kind: Kind, repeats: Int, sec: Int, rest: Int, pace: Int?, note: String, hills: Boolean = false): Session {
        val limit = minOf(setup.maxMin * 60.0, cap(date))
        var reps = repeats
        var warm = 600
        fun total() = warm * 2 - 120 + reps * (sec + rest) - rest
        while (total() > limit && reps > 2) reps--
        if (total() > limit) warm = 300
        // Wie nog maar korte lopen gewoon is, laat de snelle training nog even zitten.
        if (total() > limit) return easy(date, limit)
        val phases = buildList {
            add(Phase(PhaseType.WARMUP, warm))
            for (r in 1..reps) {
                add(Phase(PhaseType.RUN, sec, r, pace))
                if (r < reps) add(Phase(PhaseType.JOG, rest, r))
            }
            add(Phase(PhaseType.COOLDOWN, warm - 120))
        }
        val m = phases.sumOf { it.durationSec * 1000.0 / (it.paceSec ?: (level.easy * 1.05).toInt()) }
        return Session(id(date), date, kind, (m / 100).roundToInt() * 100, phases.sumOf { it.durationSec }, phases, paceSec = pace, note = note, hills = hills)
    }

    // --- Beginnen met lopen ---

    private fun firstStage(): Int? = when {
        level.longestKm >= 3 -> null
        level.longestKm >= 2 -> 4
        level.longestKm >= 1 -> 2
        else -> 0
    }

    private fun runWalk(date: LocalDate, stage: Int): Session {
        val (run, walk, reps) = STAGES[stage]
        val phases = buildList {
            add(Phase(PhaseType.WARMUP, 300))
            for (r in 1..reps) {
                add(Phase(PhaseType.RUN, run, r))
                if (r < reps) add(Phase(PhaseType.WALK, walk, r))
            }
            add(Phase(PhaseType.COOLDOWN, 180))
        }
        val m = phases.sumOf { it.durationSec * 1000.0 / if (it.type == PhaseType.RUN) level.easy else 660 }
        return Session(id(date), date, Kind.RUNWALK, (m / 100).roundToInt() * 100, phases.sumOf { it.durationSec }, phases, note = "Loop heel rustig en wandel stevig door. Warming-up en cooling-down zijn wandelen.")
    }

    companion object {
        private const val OPEN_WEEKS = 8
        private const val MAX_LONG = 3 * 3600.0

        /** Seconden lopen, seconden wandelen, aantal keer. */
        private val STAGES = listOf(Triple(60, 120, 8), Triple(120, 120, 6), Triple(180, 120, 5), Triple(240, 90, 5), Triple(300, 60, 4), Triple(480, 60, 3), Triple(720, 60, 2))

        private fun taper(distanceM: Int) = when {
            distanceM <= 12_000 -> listOf(0.5)
            distanceM <= 25_000 -> listOf(0.7, 0.45)
            else -> listOf(0.75, 0.55, 0.35)
        }

        /** Eerlijke kanttekeningen bij een doel dat (nog) niet past. */
        fun warnings(p: Plan): List<String> = buildList {
            val r = p.setup.race?.takeIf { p.setup.aim == Aim.RACE } ?: return@buildList
            val need = when {
                r.distanceM <= 6000 -> 4.0
                r.distanceM <= 12_000 -> 7.0
                r.distanceM <= 25_000 -> 14.0
                else -> 26.0
            }
            val long = p.sessions.filter { it.kind == Kind.LONG }.maxOfOrNull { it.distanceM / 1000.0 } ?: 0.0
            if (maxOf(long, p.level.longestKm) < need) {
                add("Dit is kort dag of te weinig trainingstijd: je langste loop komt niet boven ${maxOf(long, p.level.longestKm).roundToInt()} km uit. Neem een latere datum, een kortere afstand of meer trainingsdagen.")
            }
            if (r.targetSec != null) {
                val weeks = ChronoUnit.WEEKS.between(p.made, r.date).coerceIn(0, 24)
                val hope = Vdot.predict(p.level.vdot * (1 + weeks * 0.004), r.effortM)
                if (r.targetSec < hope * 0.97) add("Je streeftijd is erg scherp. Volgens je niveau nu en een goede voorbereiding lijkt ${nl.corunner.shared.Format.seconds(hope)} haalbaar.")
            }
        }
    }
}
