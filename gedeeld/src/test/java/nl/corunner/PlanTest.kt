package nl.corunner

import app.haaik.core.Line
import app.haaik.core.Mix
import nl.corunner.plan.Aim
import nl.corunner.plan.Air
import nl.corunner.plan.Alerts
import nl.corunner.plan.ClimbGoal
import nl.corunner.plan.Coach
import nl.corunner.plan.Course
import nl.corunner.plan.Exercise
import nl.corunner.plan.Familiar
import nl.corunner.plan.Hills
import nl.corunner.plan.Kind
import nl.corunner.plan.Level
import nl.corunner.plan.Motion
import nl.corunner.plan.Plan
import nl.corunner.plan.Planner
import nl.corunner.plan.Pt
import nl.corunner.plan.Race
import nl.corunner.plan.Routine
import nl.corunner.plan.Session
import nl.corunner.plan.Setup
import nl.corunner.plan.Traffic
import nl.corunner.plan.Vdot
import nl.corunner.plan.Verdict
import nl.corunner.plan.WatchPlan
import nl.corunner.plan.Weather
import nl.corunner.shared.part
import nl.corunner.shared.Feeling
import nl.corunner.shared.Pacer
import nl.corunner.shared.WorkoutSummary
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

class PlanTest {
    private val monday = LocalDate.of(2027, 1, 4)
    private val zone = ZoneOffset.UTC

    private fun run(day: LocalDate, km: Double, pace: Int = 390, hr: Int? = 140, session: String? = null, feeling: Feeling? = null, pain: Boolean = false, zones: List<Long> = List(5) { 0L }) = WorkoutSummary(
        day.atTime(18, 0).toInstant(zone).toEpochMilli(), false, (km * pace * 1000).toLong(), km * 1000, 0.0, hr, null, null, 0, 0.0, emptyList(), zones, emptyList(), sessionId = session, feeling = feeling, pain = pain,
    )

    private fun plan(setup: Setup, level: Level, from: LocalDate = monday) = Plan(setup, level, from, Planner(setup, level).build(from))

    @Test
    fun formulesKloppenMetDeTabellen() {
        // Daniels: 20:00 op 5 km is ongeveer 49,8 en geeft zo'n 41:30 op 10 km.
        val v = Vdot.of(5000.0, 1200.0)
        assertEquals(49.8, v, 0.3)
        assertEquals(41.5 * 60, Vdot.predict(v, 10_000.0).toDouble(), 20.0)
        assertEquals(1200.0, Vdot.predict(v, 5000.0).toDouble(), 2.0)
        assertTrue(Vdot.pace(v, 0.66) > Vdot.pace(v, 0.88) && Vdot.pace(v, 0.88) > Vdot.pace(v, 0.975))
    }

    private fun toRace(climb: Int?, steep: Boolean = false, m: Int = 10_000) = plan(Setup(Aim.RACE, Race("", monday.plusWeeks(12).plusDays(6), m, climbM = climb), steep = steep), Level(25.0, 9.0, 42.0))
    private fun Plan.goals(k: Kind) = sessions.filter { it.kind == k && !it.hills }.map { Hills.goal(setup, it, made) }

    @Test
    fun vlakkeWedstrijdVermijdtSteileKlimmen() {
        for (p in listOf(toRace(null), toRace(30))) {
            assertEquals(Course.FLAT, p.setup.race!!.course)
            assertTrue((p.goals(Kind.EASY) + p.goals(Kind.LONG)).all { it == ClimbGoal(0.0, 10.0, true) })
            assertTrue((p.goals(Kind.TEMPO) + p.goals(Kind.INTERVAL)).all { it!!.high == 5.0 && it.avoidSteep })
            assertTrue(p.sessions.none { it.hills })
        }
        // Toegelaten: rustig mag overal, snel blijft vlak.
        val free = toRace(30, steep = true)
        assertTrue((free.goals(Kind.EASY) + free.goals(Kind.LONG)).all { it == null })
        assertTrue(free.goals(Kind.TEMPO).all { it!!.avoidSteep })
        assertTrue(toRace(100).goals(Kind.LONG).all { it!!.avoidSteep && it.high > 0 })
        assertFalse(toRace(100, steep = true).goals(Kind.LONG).first()!!.avoidSteep)
    }

    @Test
    fun heuvelwedstrijdBouwtKlimwerkOp() {
        val p = toRace(300)
        assertTrue(p.sessions.any { it.hills } && p.sessions.filter { it.hills }.all { it.paceSec == null && it.kind == Kind.INTERVAL && it.phases.all { f -> f.paceSec == null } })
        val g = p.goals(Kind.LONG).map { it!! }
        assertTrue(g.none { it.avoidSteep })
        g.zipWithNext().forEach { (a, b) -> assertTrue(b.high >= a.high - 1e-9) }
        assertTrue("${g.first()} ${g.last()}", g.first().high < 20 && g.last().high > 30)
        assertTrue(p.goals(Kind.EASY).last()!!.let { it.low == 0.0 && it.avoidSteep })
        // Op tijd blijven, ook als klimmen langer duurt.
        assertTrue(p.sessions.filter { it.kind == Kind.EASY }.all { it.durationSec <= 61 * 60 })
        val flat = toRace(null)
        assertTrue(p.sessions.last().durationSec > flat.sessions.last().durationSec * 1.05)
        // De tempo's zelf blijven gelijkwaardig: het parcours is trager, niet jij.
        assertEquals(10_000 + 300 * 8.0, p.setup.race!!.effortM, 1.0)
    }

    @Test
    fun hoogteBlijftBewaardEnOudeSchemasLezen() {
        val p = toRace(300, steep = true)
        assertEquals(p, Plan.fromJson(JSONObject(p.toJson().toString())))
        val old = p.toJson()
        old.getJSONObject("keuzes").apply { remove("steil"); getJSONObject("wedstrijd").remove("stijgen") }
        old.getJSONArray("sessies").let { a -> for (i in 0 until a.length()) a.getJSONObject(i).remove("bergop") }
        val read = Plan.fromJson(JSONObject(old.toString()))
        assertNull(read.setup.race!!.climbM)
        assertFalse(read.setup.steep || read.sessions.any { it.hills })
    }

    /** De regels moeten voor elke combinatie gelden, niet enkel voor een voorbeeld. */
    @Test
    fun elkSchemaIsVeilig() {
        val weekdays = listOf(setOf(WEDNESDAY, SUNDAY), setOf(TUESDAY, THURSDAY, SUNDAY), setOf(MONDAY, TUESDAY, WEDNESDAY), setOf(MONDAY, WEDNESDAY, FRIDAY, SATURDAY), setOf(MONDAY, TUESDAY, THURSDAY, FRIDAY, SUNDAY), DayOfWeek.entries.toSet() - FRIDAY)
        val levels = listOf(Level(0.0, 0.0, 26.0), Level(4.0, 2.0, 28.0), Level(9.0, 5.0, 32.0), Level(20.0, 9.0, 40.0), Level(45.0, 18.0, 52.0))
        var n = 0
        for (m in listOf(5000, 10_000, 21_098, 42_195)) for (weeks in listOf(1, 3, 8, 16, 26)) for (d in weekdays) for (l in levels) for (offset in listOf(0L, 3L)) {
            val from = monday.plusDays(offset)
            val race = Race("", monday.plusWeeks(weeks - 1L).plusDays(6), m)
            val s = Setup(Aim.RACE, race, days = d, longDay = d.max(), maxMin = 60)
            val p = plan(s, l, from)
            val name = "$m m, $weeks weken, $d, $l, vanaf $from"
            n++
            assertEquals(name, race.date, p.sessions.last().date)
            assertEquals(name, 1, p.sessions.count { it.kind == Kind.RACE })
            assertEquals(name, p.sessions.size, p.sessions.map { it.date }.toSet().size)
            assertTrue(name, p.sessions.all { it.date >= from && (it.date.dayOfWeek in d || it.kind == Kind.RACE) })
            assertTrue(name, p.sessions.none { it.date == race.date.minusDays(1) })
            assertTrue(name, p.sessions.all { it.distanceM > 0 && it.durationSec > 0 })
            assertTrue(name, p.sessions.filter { it.kind != Kind.LONG && it.kind != Kind.RACE }.all { it.durationSec <= 61 * 60 })
            assertTrue(name, p.sessions.filter { it.kind == Kind.LONG }.all { it.durationSec <= 3 * 3600 + 300 })
            p.sessions.zipWithNext().forEach { (a, b) -> assertFalse("$name: ${a.date}", a.kind.hard && b.kind.hard && ChronoUnit.DAYS.between(a.date, b.date) == 1L) }
            // Per week nooit meer dan een kleine stap boven het hoogste tot dan toe.
            var most = maxOf(l.weekKm, d.size * 3.0, 6.0)
            for (w in p.sessions.filter { it.kind != Kind.RACE }.groupBy { ChronoUnit.WEEKS.between(monday, it.date) }.toSortedMap().values) {
                val km = w.sumOf { it.distanceM } / 1000.0
                assertTrue("$name: $km na $most", km <= most * 1.15 + 3.5)
                most = maxOf(most, km)
            }
            // Nooit meer dan 10% langer dan de langste van de 30 dagen ervoor.
            val timed = p.sessions.filter { it.kind != Kind.RACE && it.kind != Kind.RUNWALK }
            for (x in timed) {
                val before = p.sessions.filter { it.kind != Kind.RACE && it.date < x.date && it.date >= x.date.minusDays(30) }.maxOfOrNull { it.durationSec } ?: 0
                val start = if (ChronoUnit.DAYS.between(from, x.date) < 30) maxOf(l.baseSec, 900) else 0
                assertTrue("$name: ${x.date} ${x.durationSec} na $before en $start", x.durationSec <= maxOf(before, start) * 1.1 + 1)
                if (x.timed) assertTrue(name, x.durationSec % 60 == 0 && x.durationSec >= 600 && x.hrHigh!! <= 133 && x.hrWarn!! <= 143)
            }
        }
        assertEquals(1200, n)
    }

    @Test
    fun afbouwenNaarDeWedstrijd() {
        val p = plan(Setup(Aim.RACE, Race("", monday.plusWeeks(11).plusDays(6), 10_000)), Level(18.0, 8.0, 40.0))
        val weeks = p.sessions.filter { it.kind != Kind.RACE }.groupBy { ChronoUnit.WEEKS.between(monday, it.date) }.mapValues { e -> e.value.sumOf { it.distanceM } }
        assertTrue(weeks.getValue(11) < weeks.getValue(10) * 0.7)
        assertTrue(weeks.getValue(3) < weeks.getValue(2)) // herstelweek
        assertTrue(weeks.values.max() > weeks.getValue(0) * 1.3)
        assertTrue(p.sessions.any { it.kind == Kind.TEMPO } && p.sessions.any { it.kind == Kind.INTERVAL })
        assertTrue(Planner.warnings(p).isEmpty())
    }

    @Test
    fun beginnerWisseltLopenEnWandelenAf() {
        val p = plan(Setup(Aim.BUILD), Level(0.0, 0.0, 26.0))
        assertEquals(Kind.RUNWALK, p.sessions.first().kind)
        assertEquals(60, p.sessions.first().phases[1].durationSec)
        assertTrue(p.sessions.last().kind == Kind.LONG || p.sessions.last().kind == Kind.EASY)
        assertTrue(p.sessions.none { it.kind.hard })
    }

    @Test
    fun tussenwedstrijdKrijgtRustErrond() {
        val t = Race("Testloop", monday.plusWeeks(5).plusDays(5), 5000) // een zaterdag
        val p = plan(Setup(Aim.RACE, Race("", monday.plusWeeks(11).plusDays(6), 10_000), listOf(t)), Level(18.0, 8.0, 40.0))
        assertEquals(Kind.RACE, p.sessions.single { it.date == t.date }.kind)
        assertTrue(p.sessions.none { it.date == t.date.minusDays(1) || it.date == t.date.plusDays(1) })
        assertTrue(p.sessions.none { it.kind.hard && it.date > t.date && it.date <= t.date.plusDays(8) })
    }

    @Test
    fun waarschuwtBijTeWeinigTijd() {
        assertEquals(1, Planner.warnings(plan(Setup(Aim.RACE, Race("", monday.plusWeeks(4), 42_195)), Level(10.0, 6.0, 35.0))).size)
        assertTrue(Planner.warnings(plan(Setup(Aim.RACE, Race("", monday.plusWeeks(10), 10_000, 35 * 60)), Level(20.0, 9.0, 40.0))).single().contains("streeftijd"))
    }

    @Test
    fun schemaInMinuten() {
        val p = plan(Setup(Aim.RACE, Race("", monday.plusWeeks(11).plusDays(6), 10_000)), Level(18.0, 8.0, 40.0, longestSec = 50 * 60))
        val easy = p.sessions.first { it.kind == Kind.EASY }
        assertEquals("${easy.durationSec / 60} min rustig", easy.title)
        assertTrue(easy.detail, Regex("± \\d+(,5)? km").matches(easy.detail))
        assertTrue(p.sessions.first { it.kind == Kind.LONG }.durationSec <= 55 * 60)
        val fast = p.sessions.first { it.kind == Kind.INTERVAL }
        assertTrue(fast.detail, Regex("\\d+ min · \\d × 30 s snel").matches(fast.detail))
        assertEquals("Intervallen", fast.title)
        assertEquals("10 km", p.sessions.last().detail)
        // De lange loop groeit echt, ook met de grens van 10%.
        assertTrue(p.sessions.filter { it.kind == Kind.LONG }.maxOf { it.durationSec } >= 75 * 60)
    }

    @Test
    fun oudSchemaGaatNaarMinuten() {
        val p = plan(Setup(Aim.BUILD), Level(18.0, 8.0, 40.0))
        val old = p.toJson().apply { remove("versie") }
        old.getJSONArray("sessies").let { a -> for (i in 0 until a.length()) a.getJSONObject(i).apply { if (getJSONArray("stukken").length() == 0) put("duur", 2475).put("hrHoog", 148).remove("hrGrens") } }
        val s = Plan.fromJson(JSONObject(old.toString())).sessions.filter { it.timed }
        assertTrue(s.isNotEmpty() && s.all { it.durationSec == 2400 && it.hrHigh == 133 && it.hrWarn == 143 })
    }

    @Test
    fun tempoWaarschuwing() {
        val g = Pacer()
        assertNull(g.check(20_000, 20_000, 270.0, 320)) // de gps is nog aan het bijbenen
        assertNull(g.check(31_000, 31_000, 270.0, 320))
        assertEquals(Pacer.Advice.SLOWER, g.check(44_000, 44_000, 270.0, 320))
        assertNull(g.check(60_000, 60_000, 270.0, 320)) // niet zeuren
        assertEquals(Pacer.Advice.SLOWER, g.check(90_000, 90_000, 270.0, 320))
        assertNull(g.check(140_000, 140_000, 330.0, 320))
        g.reset()
        assertNull(g.check(200_000, 40_000, 360.0, 320))
        assertEquals(Pacer.Advice.FASTER, g.check(213_000, 53_000, 360.0, 320))
        // Stilstaan of geen tempo is geen advies waard.
        assertNull(g.check(300_000, 100_000, null, 320))
        assertNull(g.check(400_000, 200_000, 900.0, 320))
    }

    @Test
    fun niveauUitTrainingen() {
        assertNull(Level.learn(emptyList(), 190, monday, zone))
        // De foute meting van 0.1: 60 m in 30 minuten.
        assertNull(Level.learn(listOf(run(monday.minusDays(2), 0.06, 30_000)), 190, monday, zone))
        val steady = (0..11).map { run(monday.minusDays(1L + it * 3), 6.0) }
        val l = Level.learn(steady, 190, monday, zone)!!
        assertEquals(14.0, l.weekKm, 2.5)
        assertEquals(6.0, l.longestKm, 0.01)
        // Zelfde trainingen, maar twee maanden geleden: minder conditie, minder omvang, kortere langste loop.
        val old = Level.learn(steady, 190, monday.plusDays(60), zone)!!
        assertTrue(old.vdot < l.vdot * 0.95 && old.weekKm < l.weekKm * 0.2 && old.longestKm < 4.5)
        // Zelfde tempo bij lagere hartslag is een betere conditie.
        assertTrue(Level.learn(steady.map { it.copy(avgHr = 125) }, 190, monday, zone)!!.vdot > l.vdot + 3)
    }

    @Test
    fun json() {
        val p = plan(Setup(Aim.RACE, Race("Loop", monday.plusWeeks(9), 10_000, 3000), listOf(Race("", monday.plusWeeks(4), 5000))), Level(18.0, 8.0, 40.0))
        assertEquals(p, Plan.fromJson(JSONObject(p.toJson().toString())))
        val w = WatchPlan(188, p.sessions.take(9), setOf(p.sessions[0].id), mapOf(p.sessions[1].id to "abc12345"), Alerts(pace = false, perKm = true))
        assertEquals(w, WatchPlan.read(w.write()))
        assertEquals(p.sessions[1], w.next(p.sessions[0].date))
        assertEquals(3, w.week(monday.plusDays(4)).size)
        // Wat 0.4 stuurde, blijft leesbaar.
        assertEquals(Alerts(), WatchPlan.read("{\"maxHr\":188,\"sessies\":[]}").alerts)
        val r = run(monday, 5.0, session = "x", feeling = Feeling.HEAVY, pain = true)
        assertEquals(r, WorkoutSummary.fromJson(JSONObject(r.toJson().toString())))
    }

    private val base = plan(Setup(Aim.RACE, Race("", monday.plusWeeks(11).plusDays(6), 10_000)), Level(18.0, 8.0, 38.0))
    private fun coach(today: LocalDate, runs: List<WorkoutSummary>, v: Map<Long, Verdict> = emptyMap()) = Coach(base, runs, v, today, zone)
    private fun follow(until: LocalDate, feeling: Feeling? = Feeling.GOOD) = base.sessions.filter { it.date < until }.map { run(it.date, it.distanceM / 1000.0, feeling = feeling) }

    @Test
    fun wieHetSchemaVolgtKrijgtGeenVoorstel() {
        val today = monday.plusDays(8)
        val c = coach(today, follow(today))
        assertTrue(base.sessions.filter { it.date < today }.all { it.id in c.done })
        assertNull(c.proposal())
        assertEquals(today, c.next!!.date)
    }

    @Test
    fun trainingEenDagLaterTeltMee() {
        val s = base.sessions[0]
        assertNotNull(coach(s.date.plusDays(1), listOf(run(s.date.plusDays(1), s.distanceM / 1000.0))).done[s.id])
        assertFalse(s.id in coach(s.date.plusDays(1), listOf(run(s.date, 0.6))).done)
    }

    @Test
    fun pijnGeeftRust() {
        val today = monday.plusDays(8)
        val r = follow(today)
        val p = coach(today, r, mapOf(r.last().startEpochMs to Verdict(Feeling.GOOD, true))).proposal()!!
        assertTrue(p.key.startsWith("pijn"))
        assertTrue(p.plan.sessions.none { it.date in today..today.plusDays(3) })
        assertTrue(p.plan.sessions.none { it.kind.hard && it.date <= today.plusDays(16) })
        assertNull(coach(today, r, mapOf(r.last().startEpochMs to Verdict(Feeling.GOOD, true))).proposal(setOf(p.key)))
    }

    @Test
    fun tweeKeerZwaarGeeftRustigereWeek() {
        val today = monday.plusDays(14)
        val p = coach(today, follow(today, Feeling.HEAVY)).proposal()!!
        assertTrue(p.key.startsWith("zwaar"))
        val week = today..today.plusDays(7)
        assertTrue(p.plan.sessions.filter { it.date in week }.none { it.kind.hard })
        assertTrue(p.plan.sessions.filter { it.date in week }.sumOf { it.distanceM } < base.sessions.filter { it.date in week }.sumOf { it.distanceM })
        assertEquals(base.sessions.filter { it.date > today.plusDays(7) }, p.plan.sessions.filter { it.date > today.plusDays(7) })
    }

    @Test
    fun drieGemistHerbouwtZonderInhalen() {
        val today = monday.plusDays(28)
        val p = coach(today, follow(monday.plusDays(14))).proposal()!!
        assertTrue(p.key.startsWith("gemist"))
        fun week(l: List<nl.corunner.plan.Session>) = l.filter { it.date in today..today.plusDays(6) }.sumOf { it.distanceM }
        assertTrue(week(p.plan.sessions) <= week(base.sessions))
        assertEquals(base.sessions.last().date, p.plan.sessions.last().date)
        assertEquals(p.plan.sessions.size, p.plan.sessions.map { it.id }.toSet().size)
    }

    @Test
    fun langeLoopSchuiftOp() {
        val today = monday.plusDays(7) // maandag na de gemiste zondag, dinsdag is rustig
        val p = coach(today, follow(monday.plusDays(6))).proposal()
        if (base.sessions.any { it.kind.hard && it.date == today.plusDays(1) }) assertNull(p) else {
            assertTrue(p!!.key.startsWith("lang"))
            assertEquals(today, p.plan.sessions.single { it.id == base.sessions.last { s -> s.date < today }.id }.date)
        }
    }

    @Test
    fun drieKeerLichtVraagtMeer() {
        val today = monday.plusDays(8)
        val p = coach(today, follow(today, Feeling.LIGHT)).proposal()!!
        assertTrue(p.key.startsWith("licht"))
        assertTrue(p.plan.level.vdot > base.level.vdot)
        assertTrue(p.plan.sessions.first { it.date >= today }.distanceM <= 12_000)
    }

    @Test
    fun bekendTerrein() {
        val a = listOf(doubleArrayOf(50.85, 4.69), doubleArrayOf(50.86, 4.69), doubleArrayOf(50.86, 4.71))
        val f = Familiar(listOf(a))
        assertEquals(1.0, f.share(a), 0.01)
        assertEquals(1.0, f.share(a.map { doubleArrayOf(it[0] + 0.0001, it[1]) }), 0.05)
        assertEquals(0.0, f.share(a.map { doubleArrayOf(it[0] + 0.05, it[1]) }), 0.01)
        assertEquals(0.0, Familiar(emptyList()).share(a), 0.0)
    }

    @Test
    fun weer() {
        val hours = (0..23).map { "2027-01-04T%02d:00".format(it) }
        fun a(f: (Int) -> Number) = JSONArray(hours.indices.map(f))
        val o = JSONObject().put("hourly", JSONObject().put("time", JSONArray(hours)).put("temperature_2m", a { it }).put("apparent_temperature", a { if (it in 13..16) 30 else 15 })
            .put("precipitation_probability", a { 40 }).put("precipitation", a { 0 }).put("weather_code", a { if (it == 18) 95 else 1 }).put("wind_gusts_10m", a { 20 }))
        val w = Weather.read(o, monday)!!
        assertEquals(7, w.low)
        assertEquals(listOf("Kans op onweer tussen 18 en 19 uur. Loop dan niet buiten", "Hitte tussen 13 en 17 uur. Loop vroeg of laat, trager, en drink genoeg"), w.warnings)
        assertNull(Weather.read(o, monday.plusDays(1)))
        assertTrue(Weather.url(50.8796, 4.7009).contains("latitude=50.9&longitude=4.7"))
    }

    /** Zwaaien met de armen, en stappen van 40 waarbij elke voet een halve ronde blijft staan. */
    private val wave = """{"duur":2,"beelden":[{"op":0,"heup":[0,53],"vl":[0,5],"vr":[0,5],"hl":[2,-30],"hr":[2,-30]},{"op":0.5,"heup":[0,45],"vl":[0,5],"vr":[0,5],"hl":[25,5],"hr":[25,5]}]}"""
    private val steps = """{"duur":1.5,"vooruit":80,"spiegel":true,"beelden":[{"op":0,"heup":[0,47],"vl":[20,5],"vr":[-20,5],"hl":[0,-30],"hr":[5,-28]},{"op":0.5,"heup":[20,50],"vl":[20,5],"vr":[20,15],"hl":[2,-30],"hr":[2,-30]}]}"""

    @Test
    fun figuurtjeBeweegtZonderSprongen() {
        for (m in listOf(Motion.of(wave)!!, Motion.of(steps)!!)) for (i in 0 until 400) {
            val a = m.at(i / 400.0)
            val b = m.at((i + 1) / 400.0)
            val jump = Pt(if (i == 399) m.ahead else 0.0, 0.0)
            for ((l, n) in listOf(a.left to b.left, a.right to b.right)) {
                assertEquals(Motion.THIGH, (l.knee - l.hip).length, 0.02)
                assertEquals(Motion.SHIN, (l.ankle - l.knee).length, 0.02)
                assertEquals(Motion.UPPER, (l.elbow - l.shoulder).length, 0.02)
                assertEquals(Motion.FORE, (l.hand - l.elbow).length, 0.02)
                assertTrue("$i", (n.ankle + jump - l.ankle).length < 1.5 && (n.hand + jump - l.hand).length < 1.5)
            }
        }
        // Een voet op de grond glijdt niet weg, en na een halve ronde wisselen links en rechts.
        val m = Motion.of(steps)!!
        for (i in 0..10) assertEquals(20.0, m.at(i / 40.0).left.ankle.x, 1e-6)
        assertEquals(m.at(0.1).left.knee.x + 40, m.at(0.6).right.knee.x, 1e-6)
    }

    @Test
    fun figuurtjeBlijftBijDeOefening() {
        val e = Exercise.fromJson(JSONObject(Exercise("Zwaaien", motion = wave).toJson().toString()))
        assertNotNull(Motion.of(e.motion))
        assertEquals(e, Exercise.fromJson(JSONObject(e.toJson().toString())))
        assertFalse(Exercise("Zwaaien").toJson().has("beeld"))
        // Onzin mag de app niet laten vastlopen.
        for (bad in listOf(null, "", "{}", "[]", wave.replace("0.5", "0"), wave.replace("\"duur\":2", "\"duur\":0"), wave.replace("[0,45]", "[0]"), wave.replace("\"beelden\"", "\"rekker\":4,\"beelden\""))) assertNull(bad, Motion.of(bad))
    }

    @Test
    fun lucht() {
        val hours = (0..23).map { "2027-01-04T%02d:00".format(it) }
        fun read(ozone: (Int) -> Any, dust: (Int) -> Any = { 8 }, index: (Int) -> Any = { 30 }, day: LocalDate = monday): Air? {
            fun a(f: (Int) -> Any) = JSONArray(hours.indices.map(f))
            return Air.read(JSONObject().put("hourly", JSONObject().put("time", JSONArray(hours)).put("ozone", a(ozone)).put("pm2_5", a(dust)).put("european_aqi", a(index))), day)
        }
        assertEquals(Air("vrij goed", emptyList()), read({ 60 }))
        assertEquals("goed", read({ 60 }, index = { 19 })!!.label)
        assertEquals("slecht", read({ 60 }, index = { if (it == 15) 79 else 10 })!!.label)
        // 's Nachts telt niet.
        assertEquals(Air("vrij goed", emptyList()), read({ if (it == 3) 200 else 60 }, { if (it == 23) 90 else 8 }, { if (it == 2) 90 else 30 }))
        assertEquals(listOf("Veel ozon tussen 13 en 18 uur. Loop liever 's ochtends"), read({ if (it in 13..17) 155 else 90 })!!.warnings)
        assertEquals(listOf("Zeer veel ozon tussen 11 en 22 uur. Loop liever 's ochtends"), read({ if (it >= 11) 191 else 90 })!!.warnings)
        assertEquals(listOf("Veel ozon de hele dag. Loop rustig en kort"), read({ 150 })!!.warnings)
        assertEquals(listOf("Veel fijn stof tussen 7 en 10 uur. Loop liever op een ander uur"), read({ 60 }, { if (it < 10) 35 else 20 })!!.warnings)
        assertEquals(listOf("Veel fijn stof de hele dag. Loop rustig en kort, of verzet je loop"), read({ 60 }, { 50 })!!.warnings)
        // Een dag die nog niet of maar half bekend is, is niet "goed".
        assertNull(read({ if (it > 13) JSONObject.NULL else 60 }))
        assertNull(read({ 60 }, day = monday.plusDays(1)))
        assertTrue(Air.url(50.8796, 4.7009).contains("latitude=50.9&longitude=4.7&"))
    }

    @Test
    fun verkeerLangsDeLus() {
        fun mix(noise: Double, busy: Double, built: Double = 0.5) = Mix(0.0, 0.0, 0.0, 0.0, busy, built, 0.0, noise)
        assertEquals(Traffic.LITTLE, Traffic.of(mix(0.05, 0.02)))
        assertEquals(Traffic.SOME, Traffic.of(mix(0.17, 0.0)))
        assertEquals(Traffic.MUCH, Traffic.of(mix(0.1, 0.4)))
        // Zonder kaart van de omgeving weten we enkel iets als de weg zelf druk is.
        assertNull(Traffic.of(mix(0.0, 0.0, 0.0)))
        assertEquals(Traffic.MUCH, Traffic.of(mix(0.0, 0.4, 0.0)))
    }

    @Test
    fun `een valse start telt niet als gelopen`() {
        val s = Session("a", LocalDate.of(2027, 1, 4), Kind.EASY, 6000, 2400)
        assertFalse(s.counts(47_000, 110.0))
        assertTrue(s.counts(1_500_000, 3500.0))
    }

    @Test
    fun `oefeningen staan op hun vaste dagen, en een andere dag telt ook`() {
        val r = Routine(setOf(THURSDAY, SUNDAY), listOf(Exercise("Squat", "3 × 12", "Traag zakken", "Meer gewicht")), "Stop bij pijn")
        val thu = monday.plusDays(3)
        val sun = monday.plusDays(6)
        assertEquals(listOf(thu, sun), r.week(monday, monday))
        assertTrue(r.open(thu))
        assertFalse(r.open(monday))
        assertFalse(r.toggle(thu).open(thu))
        assertEquals(listOf(thu, sun), r.toggle(thu).week(monday, sun))
        // Dinsdag gedaan in plaats van donderdag: zondag blijft over.
        val tue = r.toggle(monday.plusDays(1))
        assertEquals(listOf(monday.plusDays(1), sun), tue.week(monday, monday))
        assertFalse(tue.open(thu))
        assertTrue(tue.open(sun))
        // Voorbij en niet gedaan: geen verwijt in de lijst. Zonder oefeningen staat er niets.
        assertEquals(listOf(sun), r.week(monday, monday.plusDays(4)))
        assertEquals(emptyList<LocalDate>(), Routine(setOf(MONDAY)).week(monday, monday))
        assertEquals(tue, Routine.fromJson(JSONObject(tue.toJson().toString())))
    }

    @Test
    fun `de voorgestelde dagen passen bij je loopweek`() {
        fun s(d: DayOfWeek, k: Kind) = Session("$d", monday.plusDays(d.value - 1L), k, 5000, 1800)
        assertEquals(setOf(THURSDAY, SUNDAY), Routine.suggest(listOf(s(MONDAY, Kind.EASY), s(WEDNESDAY, Kind.INTERVAL), s(SATURDAY, Kind.LONG))))
        assertEquals(2, Routine.suggest(emptyList()).size)
        assertEquals(2, Routine.suggest(DayOfWeek.entries.map { s(it, Kind.EASY) }).size)
    }

    @Test
    fun `een stuk van een lus houdt zijn bochten`() {
        val loop = Line(doubleArrayOf(50.0, 50.01, 50.01, 50.0, 50.0), doubleArrayOf(4.0, 4.0, 4.01, 4.01, 4.0))
        val done = loop.part(0.0, 500.0)
        val ahead = loop.part(500.0, loop.length)
        assertEquals(500.0, done.length, 1.0)
        assertEquals(loop.length - 500, ahead.length, 1.0)
        assertEquals(5, ahead.size)
    }
}
