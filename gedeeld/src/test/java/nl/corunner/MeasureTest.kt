package nl.corunner

import nl.corunner.plan.Effort
import nl.corunner.plan.Trend
import nl.corunner.plan.TrendChange
import nl.corunner.plan.TrendPoint
import nl.corunner.plan.Vo2
import nl.corunner.plan.smooth
import nl.corunner.shared.ArmSwing
import nl.corunner.shared.Barometer
import nl.corunner.shared.DemoData
import nl.corunner.shared.JoinRuns
import nl.corunner.shared.Measure
import nl.corunner.shared.PaceTrack
import nl.corunner.shared.Split
import nl.corunner.shared.StepBalance
import nl.corunner.shared.StepRate
import nl.corunner.shared.TrackLog
import nl.corunner.shared.UpdateInfo
import nl.corunner.shared.WorkoutSummary
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class MeasureTest {
    @Test
    fun `twee stukken van een loop worden een geheel`() {
        val base = DemoData.workout(1_000_000_000_000L).copy(demo = false, sessionId = null, feeling = null)
        val a = base.copy(
            activeMs = 900_000, distanceM = 2500.0, steps = 2250, avgHr = 140, maxHr = 160, splits = listOf(Split(1, 360_000, 138), Split(2, 360_000, 141)),
            zoneMs = listOf(0, 900_000, 0, 0, 0), route = listOf(doubleArrayOf(50.0, 4.0, 0.0), doubleArrayOf(50.01, 4.0, 900.0)),
            track = nl.corunner.shared.Track(10, mapOf(Measure.HEART to List(90) { 140.0 })), descentM = 5.0, landingG = null, armDeg = 60.0, recovery = 20, sessionId = "x",
        )
        val b = base.copy(
            startEpochMs = a.startEpochMs + 1_200_000, activeMs = 300_000, distanceM = 1000.0, steps = 750, avgHr = 150, maxHr = 170, splits = listOf(Split(1, 300_000, 150)),
            zoneMs = listOf(0, 0, 300_000, 0, 0), route = listOf(doubleArrayOf(50.01, 4.0, 1.0), doubleArrayOf(50.02, 4.0, 300.0)),
            track = nl.corunner.shared.Track(10, mapOf(Measure.HEART to List(30) { 150.0 }, Measure.SPEED to List(30) { 3.3 })), descentM = null, landingG = 0.5, armDeg = 80.0, recovery = 30,
        )
        assertTrue(JoinRuns.fits(b, a))
        assertFalse(JoinRuns.fits(a, b.copy(startEpochMs = a.startEpochMs + 4 * 3_600_000)))
        assertFalse(JoinRuns.fits(a, a))
        assertFalse(JoinRuns.fits(a, b.copy(demo = true)))
        assertEquals(b, JoinRuns.partner(a, listOf(a, b, b.copy(startEpochMs = a.startEpochMs - 86_400_000))))

        val w = JoinRuns.join(b, a)
        assertEquals(a.startEpochMs, w.startEpochMs)
        assertEquals(1_200_000L, w.activeMs)
        assertEquals(3500.0, w.distanceM, 1e-9)
        assertEquals(3000L, w.steps)
        assertEquals(150, w.cadence)
        assertEquals(143, w.avgHr) // 140 en 150, naar looptijd
        assertEquals(170, w.maxHr)
        assertEquals("x", w.sessionId)
        assertEquals(30, w.recovery)
        assertEquals(5.0, w.descentM!!, 1e-9)
        assertEquals(0.5, w.landingG!!, 1e-9)
        assertEquals(65.0, w.armDeg!!, 1e-9)
        assertEquals(listOf(0L, 900_000L, 300_000L, 0L, 0L), w.zoneMs)
        // Kilometer 3: 500 m van het eerste stuk (180 s) en 500 m van het tweede (150 s).
        assertEquals(listOf(360_000L, 360_000L, 330_000L), w.splits.map { it.durationMs })
        assertEquals(listOf(1, 2, 3), w.splits.map { it.km })
        assertEquals(listOf(0.0, 900.0, 1201.0, 1500.0), w.route.map { it[2] })
        val hr = w.track!![Measure.HEART]!!
        assertEquals(150, hr.size)
        assertEquals(140.0, hr[89]!!, 0.0)
        assertNull(hr[100])
        assertEquals(150.0, hr[120]!!, 0.0)
        assertNull(w.track!![Measure.SPEED]!![0])
        assertEquals(listOf(a.startEpochMs, b.startEpochMs), w.parts)
        val back = WorkoutSummary.fromJson(JSONObject(w.toJson().toString()))
        assertEquals(w.parts, back.parts)
        assertEquals(w.splits, back.splits)
        // Het derde stuk kan er ook nog bij.
        assertEquals(3, JoinRuns.join(w, b.copy(startEpochMs = b.startEpochMs + 600_000)).parts.size)
    }

    @Test
    fun `bijwerken neemt enkel een kloppend bestand van de eigen pagina`() {
        val repo = "https://github.com/x/updates"
        fun text(apk: String = "$repo/releases/download/v0.7.0/corunner.apk", sum: String = "AB".repeat(32), size: Long = 4_000_000, code: Int = 10) =
            JSONObject().put("versionCode", code).put("versionName", "0.7.0").put("apk", apk).put("size", size).put("sha256", sum).toString()
        val info = UpdateInfo.parse(text(), repo)
        assertEquals(10L, info?.code)
        assertEquals("ab".repeat(32), info?.sha256)
        assertNull(UpdateInfo.parse(text(apk = "https://github.com/iemand/anders/releases/download/v1/x.apk"), repo))
        assertNull(UpdateInfo.parse(text(apk = "$repo/releases/download/../../../anders/x.apk"), repo))
        assertNull(UpdateInfo.parse(text(apk = "http://github.com/x/updates/releases/download/v1/x.apk"), repo))
        assertNull(UpdateInfo.parse(text(sum = "abc"), repo))
        assertNull(UpdateInfo.parse(text(size = 0), repo))
        assertNull(UpdateInfo.parse(text(size = 5_000_000_000), repo))
        assertNull(UpdateInfo.parse(text(code = 0), repo))
        assertNull(UpdateInfo.parse("<html>", repo))
        // De gsm leest haar eigen deel, en neemt nooit de horloge-app.
        assertNull(UpdateInfo.parse(text(), repo, "gsm"))
        val both = JSONObject(text()).put("gsm", JSONObject(text(code = 100_010))).toString()
        assertEquals(10L, UpdateInfo.parse(both, repo)?.code)
        assertEquals(100_010L, UpdateInfo.parse(both, repo, "gsm")?.code)
    }

    /** Een pols die zwaait (halve stapfrequentie) met een uitdovend schokje per landing, plus ruis. */
    private fun run(balance: StepBalance, percent: Double, spm: Double = 165.0, minutes: Double = 10.0, seed: Int = 1, jitter: Double = 0.008, hz: Double = 100.0, weakFoot: Double = 0.75) {
        val r = Random(seed)
        fun gauss() = (1..12).sumOf { r.nextDouble() } - 6
        val t = 60 / spm
        val steps = ArrayList<Double>()
        var at = 0.5
        var left = true
        while (at < minutes * 60) {
            steps.add(at + gauss() * jitter)
            at += t * (1 + (if (left) 1 else -1) * percent / 200)
            left = !left
        }
        var k = 0
        val n = (minutes * 60 * hz).toInt()
        for (i in 0 until n) {
            val s = i / hz
            while (k + 1 < steps.size && steps[k + 1] <= s) k++
            val since = s - steps[k]
            val hit = if (since < 0) 0.0 else (if (k % 2 == 0) 1.0 else weakFoot) * 9 * exp(-since / 0.03) * sin(2 * PI * 14 * since)
            val swing = sin(PI * s / t)
            balance.add(s, (7 * swing + gauss() * 0.4).toFloat(), (4 * sin(2 * PI * s / t + 1) + hit + gauss() * 0.4).toFloat(), (9.8 + 0.6 * hit + gauss() * 0.4).toFloat())
        }
    }

    @Test fun `armzwaai in graden`() {
        for ((want, spm) in listOf(40.0 to 150.0, 70.0 to 180.0)) {
            val a = ArmSwing().apply { expect(spm) }
            val f = spm / 120
            val r = java.util.Random(5)
            // Hoek = helft van de zwaai maal sinus; de draaisnelheid is daar de afgeleide van, verdeeld over twee assen, met schokken.
            for (i in 0 until 120 * 50) {
                val t = i / 50.0
                val w = Math.toRadians(want / 2) * 2 * PI * f * kotlin.math.cos(2 * PI * f * t)
                a.add(t, (0.6 * w + 0.3 + r.nextGaussian() * 0.2).toFloat(), (0.8 * w).toFloat(), (2 * sin(2 * PI * 13 * t)).toFloat())
            }
            assertEquals(want, a.degrees()!!, want * 0.12)
        }
        val still = ArmSwing()
        for (i in 0 until 6000) still.add(i / 50.0, 1f, 0f, 0f)
        assertNull(still.degrees())
    }

    @Test fun `klimmen en dalen uit luchtdruk`() {
        val b = Barometer()
        val r = java.util.Random(6)
        assertNull(b.height)
        fun pressure(h: Double) = 1013.25 * Math.pow(1 - h / 44_330, 1 / 0.190295)
        // Een heuvel van 20 m op en af, met rimpels van twee decimeter.
        for (i in 0 until 6000) b.add(i / 5.0, pressure(50 + 10 * (1 - kotlin.math.cos(2 * PI * i / 6000)) + r.nextGaussian() * 0.2).toFloat())
        assertEquals(20.0, b.up, 2.5)
        assertEquals(20.0, b.down, 2.5)
        assertEquals(0.0, b.height!!, 1.0)
        val flat = Barometer()
        for (i in 0 until 18_000) flat.add(i / 5.0, pressure(50 + r.nextGaussian() * 0.3).toFloat())
        assertEquals(0.0, flat.up + flat.down, 0.1)
    }

    @Test fun `landing en regelmaat`() {
        fun of(jitter: Double, percent: Double = 0.0) = StepBalance().apply { expect(165.0) }.also { run(it, percent, minutes = 5.0, jitter = jitter) }
        val calm = of(0.004)
        val wild = of(0.014)
        assertTrue("${calm.rhythm()} en ${wild.rhythm()}", wild.rhythm()!! > calm.rhythm()!! * 1.5)
        // Mank lopen is niet hetzelfde als onregelmatig lopen.
        assertEquals(calm.rhythm()!!, of(0.004, 8.0).rhythm()!!, 1.0)
        assertTrue(calm.landing()!! in 0.05..3.0)
    }

    private fun track(speed: (Int) -> Double, hr: (Int) -> Double, height: (Int) -> Double, n: Int = 180) = TrackLog().also { l ->
        for (i in 0 until n) {
            l.add(Measure.SPEED, i * 10_000L, speed(i))
            l.add(Measure.HEART, i * 10_000L, hr(i))
            l.add(Measure.HEIGHT, i * 10_000L, height(i))
        }
    }.build()!!

    @Test fun `tempo op vlak, drift en belasting`() {
        val base = DemoData.workout().copy(activeMs = 1_800_000, distanceM = 5400.0)
        val flat = base.copy(track = track({ 3.0 }, { 150.0 }, { 40.0 }))
        assertEquals(flat.avgPaceSecPerKm!!, Effort.flatPace(flat)!!, 0.5)
        assertEquals(0.0, Effort.drift(flat)!!, 0.01)
        // 4% omhoog kost een kwart meer dan vlak.
        val hill = base.copy(track = track({ 3.0 }, { 150.0 }, { it * 1.2 }))
        assertEquals(flat.avgPaceSecPerKm!! / Effort.slope(0.04), Effort.flatPace(hill)!!, 3.0)
        assertEquals(1.24, Effort.slope(0.04), 0.03)
        assertEquals(1.0, Effort.slope(0.0), 1e-9)
        assertTrue(Effort.slope(-0.05) < 1)
        val tired = base.copy(track = track({ 3.0 }, { if (it < 105) 150.0 else 156.0 }, { 40.0 }))
        assertEquals(4.0, Effort.drift(tired)!!, 0.1)
        assertNull(Effort.drift(base.copy(track = track({ 3.0 }, { 150.0 }, { 40.0 }, 60))))
        assertNull(Effort.drift(base.copy(track = null)))
        assertEquals(4, Effort.load(base.copy(zoneMs = listOf(60_000, 0, 60_000, 0, 0))))
        assertNull(Effort.load(base.copy(zoneMs = emptyList())))
    }

    @Test fun `gelijke passen geven geen verschil, ongelijke wel`() {
        for (spm in listOf(150.0, 165.0, 182.0)) for (want in listOf(0.0, 3.0, 6.0, 10.0)) {
            val b = StepBalance().apply { expect(spm) }
            run(b, want, spm)
            val got = b.percent()
            println("spm $spm, echt $want %, gemeten $got")
            assertNotNull(got)
            assertEquals("spm $spm", want, got!!, 1.3)
        }
    }

    @Test fun `verschil werkt ook met een trage sensor en zonder hulp`() {
        val b = StepBalance()
        run(b, 6.0, 170.0, hz = 50.0)
        assertEquals(6.0, b.percent()!!, 1.6)
    }

    @Test fun `wandelen en stilstaan geven geen verschil`() {
        val b = StepBalance()
        run(b, 6.0, 105.0)
        assertNull(b.percent())
        val still = StepBalance()
        val r = Random(3)
        for (i in 0 until 60_000) still.add(i / 100.0, r.nextFloat() * 0.1f, 0f, 9.8f + r.nextFloat() * 0.1f)
        val seen = still.percent()
        assertTrue("stilstaan gaf $seen", seen == null || seen < 1.5)
    }

    @Test fun `verschil van de laatste minuten`() {
        val b = StepBalance().apply { expect(165.0) }
        assertNull(b.recent())
        run(b, 5.0, minutes = 3.0)
        assertEquals(5.0, b.recent()!!, 1.5)
        assertNull(b.recent())
    }

    @Test fun `cadans uit getelde stappen`() {
        val s = StepRate()
        assertNull(s.add(0, 1000, 3))
        var last: Double? = null
        for (i in 1..30) last = s.add(i * 1000L, (i + 1) * 1000L, if (i % 2 == 0) 3 else 2)
        assertEquals(150.0, last!!, 5.0)
        // Gebundeld na een minuut met het scherm uit.
        assertEquals(160.0, s.add(31_000, 91_000, 160)!!, 1.0)
        for (i in 91..120) last = s.add(i * 1000L, (i + 1) * 1000L, 0)
        assertEquals(0.0, last!!, 0.0)
    }

    @Test fun `verloop in vakjes, met gaten en heen en terug`() {
        val log = TrackLog()
        assertNull(log.build())
        log.add(Measure.HEART, 1000, 140.0)
        log.add(Measure.HEART, 9000, 142.0)
        log.add(Measure.HEART, 35_000, 150.0)
        log.add(Measure.HEART, -5, 999.0)
        log.spread(Measure.CADENCE, 5000, 30_000, 160.0)
        val t = log.build()!!
        assertEquals(listOf(141.0, null, null, 150.0), t[Measure.HEART])
        assertEquals(listOf(160.0, 160.0, 160.0), t[Measure.CADENCE])
        assertEquals(145.5, log.mean(Measure.HEART)!!, 1e-9)
        assertNull(t[Measure.CONTACT])
        val w = DemoData.workout().copy(track = t)
        assertEquals(t, WorkoutSummary.fromJson(JSONObject(w.toJson().toString())).track)
    }

    @Test fun `cadans en paslengte van een echte loop`() {
        // Cijfers van het horloge: het gemiddelde van Health Services was 39.
        val w = DemoData.workout().copy(activeMs = 1_425_000, distanceM = 3519.0, steps = 3538, avgCadence = 39)
        assertEquals(149, w.cadence)
        assertEquals(0.995, w.stepLengthM!!, 0.001)
        val broken = w.copy(activeMs = 1_817_608, distanceM = 60.5, steps = 121, avgCadence = null)
        assertNull(broken.cadence)
        assertNull(broken.stepLengthM)
    }

    private fun line(speeds: List<Double>, timed: Boolean = true): List<DoubleArray> {
        var lat = 51.0
        return speeds.mapIndexed { i, v ->
            if (i > 0) lat += v / 111_195
            if (timed) doubleArrayOf(lat, 4.0, i.toDouble()) else doubleArrayOf(lat, 4.0)
        }
    }

    @Test fun `snelle stukken krijgen een andere kleur dan trage`() {
        val w = DemoData.workout().copy(route = line(List(300) { 2.5 } + List(300) { 3.6 }))
        val p = PaceTrack.of(w)!!
        assertFalse(p.rough)
        assertEquals(0, p.step[100])
        assertEquals(PaceTrack.STEPS - 1, p.step[500])
        assertEquals(400.0, p.slow, 5.0)
        assertEquals(278.0, p.fast, 5.0)
        assertEquals(0, p.parts.first().second)
        assertEquals(599, p.parts.last().third)
        p.parts.zipWithNext { a, b -> assertEquals(a.third, b.second) }
    }

    @Test fun `gelijkmatig lopen kleurt rustig, een pauze telt niet als traag`() {
        val even = PaceTrack.of(DemoData.workout().copy(route = line(List(600) { 3.0 })))!!
        assertEquals(setOf(2), even.step.toSet())
        val r = line(List(600) { 3.0 }).mapIndexed { i, p -> doubleArrayOf(p[0], p[1], p[2] + if (i >= 300) 180 else 0) }
        assertEquals(setOf(2), PaceTrack.of(DemoData.workout().copy(route = r))!!.step.toSet())
    }

    @Test fun `oude training kleurt per kilometer`() {
        val route = line(List(1201) { 2.5 }, timed = false)
        val w = DemoData.workout().copy(route = route, distanceM = 3000.0, activeMs = 1_050_000, splits = listOf(Split(1, 400_000, 140), Split(2, 300_000, 150), Split(3, 350_000, 150)))
        val p = PaceTrack.of(w)!!
        assertTrue(p.rough)
        assertEquals(0, p.step[100])
        assertEquals(PaceTrack.STEPS - 1, p.step[600])
        assertTrue(p.step[1100] in 1..3)
        assertNull(PaceTrack.of(w.copy(splits = emptyList())))
        assertNull(PaceTrack.of(w.copy(route = emptyList())))
    }

    @Test fun `vo2max uit tempo en hartslag`() {
        val w = DemoData.workout().copy(activeMs = 1_425_000, distanceM = 3519.0, avgHr = 141)
        assertEquals(42.0, Vo2.of(w, 190)!!, 1.5)
        assertTrue(Vo2.of(w.copy(avgHr = 130), 190)!! > Vo2.of(w, 190)!!)
        assertNull(Vo2.of(w.copy(avgHr = null), 190))
        assertNull(Vo2.of(w.copy(intervals = true), 190))
    }

    @Test fun `evolutie laat onbruikbare trainingen weg en vergelijkt vier weken`() {
        val now = Instant.parse("2026-12-29T12:00:00Z")
        fun w(days: Long, steps: Long) = DemoData.workout((now - Duration.ofDays(days)).toEpochMilli()).copy(demo = false, activeMs = 1_800_000, distanceM = 5000.0, steps = steps)
        val all = listOf(w(3, 4800), w(10, 4860), w(35, 4500), w(40, 4560), w(100, 3000), w(5, 9000).copy(demo = true), w(6, 5000).copy(intervals = true), w(7, 5000).copy(distanceM = 60.0))
        val p = Trend.CADENCE.points(all, 190)
        assertEquals(listOf(100.0, 152.0, 150.0, 162.0, 160.0), p.map { it.value })
        val c = TrendChange.of(p, now)!!
        assertEquals(161.0, c.now, 0.01)
        assertEquals(151.0, c.before, 0.01)
        assertFalse(c.steady(Trend.CADENCE.noise))
        assertTrue(TrendChange(2.1, 2.0).steady(Trend.BALANCE.noise))
        assertFalse(TrendChange(4.0, 2.0).steady(Trend.BALANCE.noise))
        assertNull(TrendChange.of(p.take(3), now))
        assertEquals(listOf(1.0, 1.5, 2.5), listOf(1.0, 2.0, 3.0).mapIndexed { i, v -> TrendPoint(i.toLong(), v) }.smooth(2).map { it.value })
        assertEquals(6, Trend.BALANCE.points(all.map { it.copy(imbalance = 2.0) }, 190).size)
    }
}
