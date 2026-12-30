package nl.corunner

import nl.corunner.workout.Silence
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceTest {
    @Test
    fun `een sensor die stilvalt wordt opnieuw aangemeld, maar niet aan een stuk door`() {
        val s = Silence()
        assertFalse(s.retry(0)) // niets aangemeld
        s.expect(1, 0)
        s.expect(6, 0)
        for (t in 1_000L..300_000L step 1_000) {
            s.heard(1, t)
            s.heard(6, t)
            assertFalse(s.retry(t))
        }
        // Sensor 6 valt weg, sensor 1 loopt door.
        s.heard(1, 314_000)
        assertFalse(s.retry(314_000))
        assertTrue(s.fresh(6, 314_000))
        s.heard(1, 315_000)
        assertTrue(s.retry(315_000))
        assertFalse(s.fresh(6, 315_000))
        assertTrue(s.fresh(1, 315_000))
        // Opnieuw aangemeld, maar er komt nog niets.
        s.expect(6, 315_000)
        s.heard(1, 344_000)
        assertFalse(s.retry(344_000))
        s.heard(1, 345_000)
        assertTrue(s.retry(345_000))
        // Hij is terug.
        s.heard(6, 346_000)
        s.heard(1, 346_000)
        assertFalse(s.retry(360_000))
        assertTrue(s.fresh(6, 360_000))
    }
}
