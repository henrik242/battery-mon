package no.synth.batterymon.bms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeritsunProtocolTest {
    // From the test code in the original app.
    private val sample = ":008231008C000000000000000CCF0CD20CD80CCF00000000000000000000000000000000" +
        "00000000000000000000000041282828F0000000000001000056035203E803E8F7~"

    @Test
    fun checksumMatchesRequestAndSample() {
        assertTrue(MeritsunProtocol.hasValidChecksum(String(MeritsunProtocol.STATUS_REQUEST)))
        assertTrue(MeritsunProtocol.hasValidChecksum(sample))
    }

    @Test
    fun parsesSample() {
        val status = MeritsunProtocol.parseStatus(sample) ?: error("not parsed")
        assertEquals(listOf(3279, 3282, 3288, 3279), status.cellMillivolts)
        assertEquals(13128, status.packMillivolts)
        assertEquals(0, status.currentMilliamps)
        assertEquals(BmsStatus.Mode.IDLE, status.mode)
        assertEquals(25, status.temperatureC)
        assertEquals(0xF000, status.stateCode)
        assertNull(status.alarm)
        assertFalse(status.heaterOn)
        assertEquals(1, status.cycles)
        assertEquals(86, status.socPercent)
        assertEquals(850, status.remainingDeciAh)
        assertEquals(1000, status.fullDeciAh)
        assertEquals(1000, status.nominalDeciAh)
        assertEquals(9, status.cellSpreadMillivolts)
        assertNull(status.hoursLeft)
    }

    @Test
    fun parsesDischargeCurrent() {
        val status = MeritsunProtocol.parseStatus(withField(93, "01F4")) ?: error("not parsed")
        assertEquals(-5000, status.currentMilliamps)
        assertEquals(BmsStatus.Mode.DISCHARGING, status.mode)
        assertEquals(17.0, status.hoursLeft ?: 0.0, 0.001)
    }

    @Test
    fun rejectsBadChecksum() {
        val broken = sample.replaceRange(30, 31, "F")
        assertNull(MeritsunProtocol.parseStatus(broken))
    }

    @Test
    fun assemblesFramesFromChunks() {
        val assembler = FrameAssembler()
        val bytes = ("junk" + sample + sample.take(10)).toByteArray()
        val frames = bytes.toList().chunked(20).flatMap { assembler.feed(it.toByteArray()) }
        assertEquals(listOf(sample), frames)
    }

    /** Puts [value] at [index] and fixes the checksum. */
    private fun withField(index: Int, value: String): String {
        val body = sample.substring(1, sample.length - 3).replaceRange(index - 1, index - 1 + value.length, value)
        return ":" + body + "%02X".format(MeritsunProtocol.checksum(body)) + "~"
    }
}
