package no.synth.batterymon.bms

/**
 * Counts the net charge that goes in while the BMS shows 100 %. Its counter stops at 100 %, so
 * this shows how far off it was.
 */
class OverchargeCounter {
    private var milliampHours: Double? = null
    private var lastAt = 0L

    /** Adds a reading. Returns the Ah counted since the BMS reached 100 %, or null below 100 %. */
    fun update(status: BmsStatus, at: Long): Double? {
        val counted = milliampHours
        milliampHours = when {
            status.socPercent < 100 -> null
            counted == null -> 0.0
            // After a gap, such as a reconnect, the current in between is not known.
            at - lastAt > MAX_GAP_MS -> counted
            else -> counted + status.currentMilliamps * (at - lastAt) / 3_600_000.0
        }
        lastAt = at
        return milliampHours?.let { it / 1000.0 }
    }

    private companion object {
        const val MAX_GAP_MS = 10_000L
    }
}
