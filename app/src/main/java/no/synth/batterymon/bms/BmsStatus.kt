package no.synth.batterymon.bms

import kotlin.math.abs

data class BmsStatus(
    val cellMillivolts: List<Int>,
    val chargeMilliamps: Int,
    val dischargeMilliamps: Int,
    val temperatureC: Int,
    val stateCode: Int,
    val heaterOn: Boolean,
    val cycles: Int,
    val socPercent: Int,
    val remainingDeciAh: Int,
    val fullDeciAh: Int,
    val nominalDeciAh: Int,
    val raw: String,
) {
    val packMillivolts: Int get() = cellMillivolts.sum()

    /** Positive while charging, negative while discharging. */
    val currentMilliamps: Int get() = chargeMilliamps - dischargeMilliamps

    val powerWatts: Double get() = packMillivolts / 1000.0 * currentMilliamps / 1000.0

    val mode: Mode
        get() = when {
            currentMilliamps > 0 -> Mode.CHARGING
            currentMilliamps < 0 -> Mode.DISCHARGING
            else -> Mode.IDLE
        }

    val alarm: Alarm? get() = Alarm.entries.find { it.code == stateCode }

    val cellSpreadMillivolts: Int
        get() = if (cellMillivolts.isEmpty()) 0 else cellMillivolts.max() - cellMillivolts.min()

    /** Hours until empty or full at the present current, or null when idle or the BMS shows full or empty. */
    val hoursLeft: Double?
        get() {
            val amps = abs(currentMilliamps) / 1000.0
            if (amps < 0.05) return null
            val ah = when (mode) {
                Mode.DISCHARGING -> remainingDeciAh / 10.0
                Mode.CHARGING -> (fullDeciAh - remainingDeciAh).coerceAtLeast(0) / 10.0
                Mode.IDLE -> return null
            }
            return if (ah > 0) ah / amps else null
        }

    enum class Mode { CHARGING, DISCHARGING, IDLE }

    /** State codes the original app reports as alarms. */
    enum class Alarm(val code: Int) {
        LOW_TEMP_DISCHARGE(0x5800),
        HIGH_TEMP_DISCHARGE(0x5400),
        LOW_TEMP_CHARGE(0xA200),
        HIGH_TEMP_CHARGE(0xA100),
        OVER_DISCHARGE(0x5080),
        SHORT_CIRCUIT(0x5020),
        OVER_CHARGE(0xA010),
        OVER_CURRENT(0x5008),
        OVER_VOLTAGE(0xA004),
    }
}
