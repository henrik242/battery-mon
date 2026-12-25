package no.synth.batterymon.bms

import java.util.UUID

/**
 * Meritsun BMS protocol over the Nordic UART service.
 *
 * Frames are ASCII hex between ':' and '~'. The two characters before '~' are a checksum:
 * the low byte of the inverted sum of the characters between ':' and the checksum.
 */
object MeritsunProtocol {
    val SERVICE: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
    val WRITE: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    val NOTIFY: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    /** Asks for one status frame. The original app sends it every 2 seconds. */
    val STATUS_REQUEST: ByteArray = ":000250000E03~".toByteArray(Charsets.US_ASCII)

    const val STATUS_FRAME_LENGTH = 140

    fun checksum(body: CharSequence): Int = body.sumOf { it.code }.inv() and 0xFF

    fun hasValidChecksum(frame: String): Boolean {
        if (frame.length < 4 || frame.first() != ':' || frame.last() != '~') return false
        val sent = frame.substring(frame.length - 3, frame.length - 1).toIntOrNull(16) ?: return false
        return checksum(frame.subSequence(1, frame.length - 3)) == sent
    }

    /** Parses a status frame, or returns null if it is not a valid one. */
    fun parseStatus(frame: String): BmsStatus? {
        if (frame.length != STATUS_FRAME_LENGTH || !hasValidChecksum(frame)) return null
        return try {
            fun hex(from: Int, length: Int) = frame.substring(from, from + length).toInt(16)

            val cells = (0 until 16).map { hex(25 + it * 4, 4) }.filter { it > 0 }
            BmsStatus(
                cellMillivolts = cells,
                chargeMilliamps = hex(89, 4) * 10,
                dischargeMilliamps = hex(93, 4) * 10,
                temperatureC = hex(97, 2) - 40,
                stateCode = hex(105, 4),
                heaterOn = hex(109, 2) != 0,
                cycles = hex(115, 4),
                socPercent = hex(123, 2),
                remainingDeciAh = hex(125, 4),
                fullDeciAh = hex(129, 4),
                nominalDeciAh = hex(133, 4),
                raw = frame,
            )
        } catch (_: NumberFormatException) {
            null
        }
    }
}

/** Joins notification chunks into whole frames. */
class FrameAssembler {
    private val buffer = StringBuilder()

    fun feed(chunk: ByteArray): List<String> {
        val frames = mutableListOf<String>()
        for (byte in chunk) {
            val c = (byte.toInt() and 0xFF).toChar()
            when {
                c == ':' -> {
                    buffer.setLength(0)
                    buffer.append(c)
                }
                buffer.isEmpty() -> Unit
                else -> {
                    buffer.append(c)
                    if (c == '~') {
                        frames += buffer.toString()
                        buffer.setLength(0)
                    } else if (buffer.length > MAX_FRAME) {
                        buffer.setLength(0)
                    }
                }
            }
        }
        return frames
    }

    private companion object {
        const val MAX_FRAME = 512
    }
}
