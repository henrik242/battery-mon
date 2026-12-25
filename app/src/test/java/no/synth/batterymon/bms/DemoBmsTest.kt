package no.synth.batterymon.bms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoBmsTest {
    @Test
    fun framesParseOverAWholeCycle() {
        val start = 1_798_200_000_000L
        val modes = mutableSetOf<BmsStatus.Mode>()
        for (minute in 0 until 6 * 60 step 5) {
            val frame = DemoBms.frame(start + minute * 60_000L)
            assertEquals(MeritsunProtocol.STATUS_FRAME_LENGTH, frame.length)
            val status = MeritsunProtocol.parseStatus(frame) ?: error("not parsed at minute $minute")
            assertEquals(4, status.cellMillivolts.size)
            assertTrue(status.socPercent in 55..85)
            assertTrue(status.cellMillivolts.all { it in 3000..3500 })
            assertEquals(2000, status.nominalDeciAh)
            modes += status.mode
        }
        assertTrue(BmsStatus.Mode.CHARGING in modes)
        assertTrue(BmsStatus.Mode.DISCHARGING in modes)
    }
}
