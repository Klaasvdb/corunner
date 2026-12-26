package nl.corunner

import nl.corunner.shared.DemoData
import nl.corunner.shared.Format
import nl.corunner.shared.HeartRateZones
import nl.corunner.shared.IntervalPlan
import nl.corunner.shared.PhaseType
import nl.corunner.shared.RouteGeometry
import nl.corunner.shared.SensorWatch
import nl.corunner.shared.TapTempo
import nl.corunner.shared.Totals
import nl.corunner.shared.WorkoutSummary
import nl.corunner.workout.SessionStatus
import nl.corunner.workout.WorkoutState
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedTest {
    private val plan = IntervalPlan.build(300, 120, 60, 8, 300)

    @Test fun `standaardschema is 33 minuten in 17 blokken`() {
        assertEquals(33 * 60, plan.totalSec)
        assertEquals(17, plan.phases.size)
        assertEquals(PhaseType.RUN, plan.phases[15].type) // laatste keer wandelen vervalt voor de cooling-down
        assertEquals(PhaseType.COOLDOWN, plan.phases[16].type)
    }

    @Test fun `zonder cooling-down eindigt het schema met wandelen`() {
        assertEquals(listOf(PhaseType.RUN, PhaseType.WALK), IntervalPlan.build(0, 60, 30, 1, 0).phases.map { it.type })
    }

    @Test fun `positie in het schema`() {
        assertEquals(300, plan.positionAt(0.0)!!.remainingSec)
        assertEquals(1, plan.positionAt(299.5)!!.remainingSec)
        plan.positionAt(300.0)!!.let {
            assertEquals(PhaseType.RUN, it.phase.type)
            assertEquals(1, it.phase.round)
            assertEquals(120, it.remainingSec)
        }
        assertEquals(0.5f, plan.positionAt(150.0)!!.progress, 0.001f)
        assertNull(plan.positionAt(33 * 60.0))
    }

    @Test fun `tijd, afstand en tempo`() {
        assertEquals("0:00", Format.duration(-5))
        assertEquals("27:08", Format.duration(1_628_900))
        assertEquals("1:00:05", Format.seconds(3605))
        assertEquals("4,93", Format.km(4934.0))
        assertEquals("5:30", Format.pace(330.0))
        assertEquals("--:--", Format.pace(null))
        assertEquals("--:--", Format.pace(1801.0))
        assertEquals("1 minuten 30 seconden", Format.spokenDuration(90_000))
        assertEquals("2 minuten", Format.spokenDuration(120_000))
    }

    @Test fun `hartslagzones`() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5), listOf(94, 95, 114, 133, 152, 171).map { HeartRateZones.zoneFor(it, 190) })
        assertEquals(95, HeartRateZones.lowerBpm(1, 190))
    }

    @Test fun `tempo meetikken`() {
        val taps = TapTempo()
        assertNull(taps.tap(1000))
        assertNull(taps.tap(1500))
        assertEquals(120, taps.tap(2000))
        assertNull(taps.tap(9000)) // te lang gewacht: opnieuw beginnen
        assertNull(TapTempo().run { tap(5); tap(5); tap(5) })
    }

    @Test fun `demoroute past op het scherm`() {
        val w = DemoData.workout()
        val g = RouteGeometry(w.route)
        assertEquals(600, g.points.size)
        assertEquals(4900.0, w.distanceM, 100.0)
        val zoom = g.fitZoom(400.0)
        val xs = g.points.map { RouteGeometry.project(it, zoom).x }
        assertTrue(xs.max() - xs.min() <= 300)
        assertEquals(g.points.last()[0], g.positionAt(1.0).first[0], 1e-9)
        assertEquals(17, RouteGeometry(emptyList()).fitZoom(400.0))
    }

    @Test fun `training heen en terug naar json`() {
        val w = DemoData.workout()
        val back = WorkoutSummary.fromJson(JSONObject(w.toJson().toString()))
        assertEquals(w.copy(route = emptyList()), back.copy(route = emptyList()))
        assertEquals(w.route.map { it.toList() }, back.route.map { it.toList() })
    }

    @Test fun `geschiedenis van versie 0_1 blijft leesbaar`() {
        val old = """{"start":1760000000000,"intervals":true,"activeMs":1817608,"distanceM":60.5,"calories":4.2,"avgHr":128,
            "maxHr":143,"avgCadence":null,"steps":121,"elevationGainM":0,"splits":[{"km":1,"ms":330000,"hr":null}],
            "zoneMs":[1,2,3,4,5],"route":[[50.1,4.1],[50.2,4.2]]}"""
        val w = WorkoutSummary.fromJson(JSONObject(old))
        assertEquals(128, w.avgHr)
        assertNull(w.avgCadence)
        assertNull(w.splits.single().avgHr)
        assertEquals(4.2, w.route[1][1], 0.0)
    }

    @Test fun `klok loopt alleen door tijdens een actieve training`() {
        val s = WorkoutState(status = SessionStatus.ACTIVE, activeMsAtCheckpoint = 5000, checkpointWallMs = 100_000, distanceM = 100.0)
        assertEquals(7000, s.activeMs(102_000))
        assertEquals(5000, s.copy(status = SessionStatus.PAUSED).activeMs(102_000))
        assertEquals(70.0, s.avgPaceSecPerKm(102_000)!!, 1e-9)
    }

    @Test fun `stilte leidt tot steeds zwaardere stappen`() {
        val w = SensorWatch().apply { start(0) }
        assertNull(w.check(14_999))
        assertEquals(SensorWatch.Action.FLUSH, w.check(15_000))
        assertNull(w.check(16_000))
        assertEquals(SensorWatch.Action.REREGISTER, w.check(25_000))
        assertEquals(SensorWatch.Action.RESTART, w.check(40_000))
    }

    @Test fun `metingen en pauze zetten de bewaking terug`() {
        val w = SensorWatch().apply { start(0) }
        w.check(15_000)
        w.heard(20_000)
        assertNull(w.check(34_000))
        assertEquals(SensorWatch.Action.FLUSH, w.check(35_000))
        w.rest(600_000)
        assertNull(w.check(610_000))
    }

    @Test fun `na een vergeefse herstart wordt langer gewacht, na herstel niet meer`() {
        val w = SensorWatch().apply { start(0) }
        listOf(15_000L, 25_000L, 40_000L).forEach { w.check(it) }
        w.heard(41_000)
        assertNull(w.check(70_000))
        assertEquals(SensorWatch.Action.FLUSH, w.check(71_000))
        w.heard(120_000)
        assertEquals(SensorWatch.Action.FLUSH, w.check(135_000))
    }

    @Test fun `delen van een training worden opgeteld`() {
        val a = Totals(60_000, 100.0, 150, 5.0, 1.0, 120, 140, 160)
        val b = Totals(180_000, 500.0, 500, 30.0, 2.0, 140, 155, null)
        val all = a + b
        assertEquals(240_000, all.activeMs)
        assertEquals(600.0, all.distanceM, 0.0)
        assertEquals(650, all.steps)
        assertEquals(135, all.avgHr)
        assertEquals(155, all.maxHr)
        assertEquals(160, all.avgCadence)
        assertEquals(b.avgHr, (Totals() + b).avgHr)
    }
}
