package no.synth.batterymon.bms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OverchargeCounterTest {
    private val base = MeritsunProtocol.parseStatus(DemoBms.frame(0)) ?: error("not parsed")

    private fun status(soc: Int, milliamps: Int) =
        base.copy(socPercent = soc, chargeMilliamps = milliamps.coerceAtLeast(0), dischargeMilliamps = (-milliamps).coerceAtLeast(0))

    @Test
    fun countsChargeAt100Percent() {
        val counter = OverchargeCounter()
        assertNull(counter.update(status(99, 30_000), 0))
        assertEquals(0.0, counter.update(status(100, 30_000), 2_000) ?: -1.0, 0.0)
        var ah = 0.0
        // 30 A for one hour, in 2 s steps.
        for (t in 4_000L..3_602_000L step 2_000) ah = counter.update(status(100, 30_000), t) ?: -1.0
        assertEquals(30.0, ah, 0.001)
    }

    @Test
    fun skipsGapsAndResetsBelow100() {
        val counter = OverchargeCounter()
        counter.update(status(100, 30_000), 0)
        counter.update(status(100, 30_000), 2_000)
        assertEquals(0.0167, counter.update(status(100, 30_000), 60_000) ?: -1.0, 0.001)
        assertNull(counter.update(status(99, -5_000), 62_000))
    }

    @Test
    fun resumesFromSavedState() {
        // Saved 5 Ah an hour ago; the hour in between is not known, so it is not added.
        val counter = OverchargeCounter(milliampHours = 5_000.0, lastAt = 0)
        assertEquals(5.0, counter.update(status(100, 30_000), 3_600_000) ?: -1.0, 0.0)
        assertEquals(5.0167, counter.update(status(100, 30_000), 3_602_000) ?: -1.0, 0.001)
    }
}
