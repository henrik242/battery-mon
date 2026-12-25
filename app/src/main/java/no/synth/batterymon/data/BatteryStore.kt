package no.synth.batterymon.data

import android.content.Context
import androidx.core.content.edit
import no.synth.batterymon.bms.BmsStatus
import no.synth.batterymon.bms.MeritsunProtocol

data class SavedBattery(val address: String, val name: String)

data class Reading(val status: BmsStatus, val at: Long)

/** The chosen battery and its last reading. Shared by the app and the widget. */
class BatteryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("battery", Context.MODE_PRIVATE)

    var battery: SavedBattery?
        get() {
            val address = prefs.getString(KEY_ADDRESS, null) ?: return null
            return SavedBattery(address, prefs.getString(KEY_NAME, null) ?: address)
        }
        set(value) = prefs.edit {
            clear()
            if (value != null) {
                putString(KEY_ADDRESS, value.address)
                putString(KEY_NAME, value.name)
            }
        }

    val reading: Reading?
        get() {
            val status = prefs.getString(KEY_FRAME, null)?.let(MeritsunProtocol::parseStatus) ?: return null
            return Reading(status, prefs.getLong(KEY_FRAME_AT, 0))
        }

    fun save(reading: Reading) = prefs.edit {
        putString(KEY_FRAME, reading.status.raw)
        putLong(KEY_FRAME_AT, reading.at)
    }

    private companion object {
        const val KEY_ADDRESS = "address"
        const val KEY_NAME = "name"
        const val KEY_FRAME = "frame"
        const val KEY_FRAME_AT = "frame_at"
    }
}
