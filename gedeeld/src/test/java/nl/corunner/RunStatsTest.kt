package nl.corunner

import nl.corunner.link.RunLink
import nl.corunner.shared.DemoData
import nl.corunner.shared.RunPace
import nl.corunner.shared.RunStats
import nl.corunner.shared.WorkoutSummary
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RunStatsTest {
    private val zone = ZoneId.of("Europe/Brussels")
    private val today = LocalDate.of(2026, 12, 26) // zaterdag
    private fun run(day: LocalDate, km: Double, pace: Double = 360.0, demo: Boolean = false) =
        DemoData.workout(day.atTime(23, 30).atZone(zone).toInstant().toEpochMilli()).copy(distanceM = km * 1000, activeMs = (km * pace * 1000).toLong(), demo = demo)

    @Test fun `week begint op maandag en demo telt niet mee`() {
        val s = RunStats(
            listOf(run(today, 5.0), run(LocalDate.of(2026, 12, 21), 4.0), run(LocalDate.of(2026, 12, 20), 3.0), run(LocalDate.of(2026, 11, 30), 9.0), run(today, 50.0, demo = true)),
            today, zone,
        )
        assertEquals(9000.0, s.week.distanceM, 0.1)
        assertEquals(12_000.0, s.month.distanceM, 0.1)
        assertEquals(4, s.total.count)
        assertEquals(9000.0, s.longest!!.distanceM, 0.1)
        val weeks = s.weeks(4)
        assertEquals(listOf(9.0, 0.0, 3.0, 9.0), weeks.map { it.second })
        assertEquals(LocalDate.of(2026, 12, 21), weeks.last().first)
    }

    @Test fun `tempo negeert stilgevallen metingen`() {
        val broken = run(today, 0.06).copy(activeMs = 1_817_608)
        assertFalse(RunPace.learn(listOf(broken)).learned)
        val p = RunPace.learn(listOf(broken, run(today, 5.0, 360.0), run(today, 5.0, 400.0)))
        assertTrue(p.learned)
        assertEquals(380.0, p.secPerKm, 0.1)
        assertEquals(380_000L * 5 + 380 * 800, p.timeMs(5000.0, 100.0))
    }

    @Test fun `demo blijft herkenbaar en gewone trainingen houden hun formaat`() {
        val w = run(today, 5.0)
        assertFalse(w.toJson().has("demo"))
        assertTrue(WorkoutSummary.fromJson(JSONObject(w.copy(demo = true).toJson().toString())).demo)
    }

    @Test fun `lijst van gekende trainingen`() = assertEquals(setOf(1L, 1798116510465L), RunLink.known("[1,1798116510465]".toByteArray()))
}
