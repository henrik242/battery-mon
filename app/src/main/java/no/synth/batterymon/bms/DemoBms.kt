package no.synth.batterymon.bms

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * A made-up battery for trying the app without one, for example in Play review. It builds real
 * status frames, so they go through the same parser as frames from a battery.
 */
object DemoBms {
    const val ADDRESS = "demo"
    const val NAME = "Demo battery"

    private const val FULL_DECI_AH = 2100
    private const val NOMINAL_DECI_AH = 2000
    private const val PERIOD_MS = 6 * 3600_000.0

    fun session(): Flow<SessionEvent> = flow {
        emit(SessionEvent.Connecting)
        delay(800)
        emit(SessionEvent.Ready)
        while (true) {
            emit(SessionEvent.Status(status(System.currentTimeMillis())))
            delay(2_000)
        }
    }

    /** The demo battery at [atMillis]: it charges and discharges over a 6 hour cycle. */
    fun status(atMillis: Long): BmsStatus = MeritsunProtocol.parseStatus(frame(atMillis))
        ?: error("Demo frame does not parse")

    fun frame(atMillis: Long): String {
        val phase = 2 * PI * atMillis / PERIOD_MS
        val noise = Random(atMillis / 2_000)
        val socFraction = 0.70 + 0.15 * sin(phase)
        // The slope of the charge curve, in amps, with some noise so it looks live.
        val amps = 0.15 * FULL_DECI_AH / 10.0 * 2 * PI / (PERIOD_MS / 3600_000.0) * cos(phase) +
            noise.nextDouble(-0.4, 0.4)
        val centiAmps = (amps * 100).roundToInt()
        val cellBase = 3200 + ((socFraction - 0.2) / 0.8 * 150).roundToInt() + (amps * 0.5).roundToInt()
        val cells = listOf(0, 4, 9, 2).map { cellBase + it + noise.nextInt(-1, 2) }

        val body = buildString {
            append("008231008C00000000000000")
            (cells + List(16 - cells.size) { 0 }).forEach { append(hex(it, 4)) }
            append(hex(centiAmps.coerceAtLeast(0), 4))
            append(hex((-centiAmps).coerceAtLeast(0), 4))
            append(hex(21 + 40 + if (amps > 20) 2 else 0, 2))
            append("282828")
            append("F000")
            append("00")
            append("0000")
            append(hex(114, 4))
            append("0000")
            append(hex((socFraction * 100).roundToInt(), 2))
            append(hex((socFraction * FULL_DECI_AH).roundToInt(), 4))
            append(hex(FULL_DECI_AH, 4))
            append(hex(NOMINAL_DECI_AH, 4))
        }
        return ":" + body + hex(MeritsunProtocol.checksum(body), 2) + "~"
    }

    private fun hex(value: Int, digits: Int) = value.toString(16).uppercase().padStart(digits, '0')
}
