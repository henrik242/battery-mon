package no.synth.batterymon.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import no.synth.batterymon.bms.BmsStatus
import no.synth.batterymon.bms.DemoBms
import no.synth.batterymon.bms.MeritsunProtocol
import no.synth.batterymon.bms.OverchargeCounter

data class SavedBattery(val address: String, val name: String) {
    val isDemo: Boolean get() = address == DemoBms.ADDRESS
}

data class Reading(val status: BmsStatus, val at: Long)

/** The chosen battery and its last reading. Shared by the app and the widget. */
class BatteryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("battery", Context.MODE_PRIVATE)

    var battery: SavedBattery?
        get() {
            val address = prefs.getString(KEY_ADDRESS, null) ?: return null
            return SavedBattery(address, prefs.getString(KEY_NAME, null) ?: address)
        }
        set(value) {
            prefs.edit {
                clear()
                if (value != null) {
                    putString(KEY_ADDRESS, value.address)
                    putString(KEY_NAME, value.name)
                }
            }
            changes.update { it + 1 }
        }

    val reading: Reading?
        get() {
            val status = prefs.getString(KEY_FRAME, null)?.let(MeritsunProtocol::parseStatus) ?: return null
            return Reading(status, prefs.getLong(KEY_FRAME_AT, 0))
        }

    /** The overcharge counter, kept with the reading so it lasts across restarts. */
    val overcharge: OverchargeCounter
        get() = OverchargeCounter(
            milliampHours = if (prefs.contains(KEY_OVERCHARGE)) prefs.getFloat(KEY_OVERCHARGE, 0f).toDouble() else null,
            lastAt = prefs.getLong(KEY_OVERCHARGE_AT, 0),
        )

    fun save(reading: Reading, overcharge: OverchargeCounter? = null) {
        prefs.edit {
            putString(KEY_FRAME, reading.status.raw)
            putLong(KEY_FRAME_AT, reading.at)
            if (overcharge != null) {
                val mah = overcharge.milliampHours
                if (mah == null) remove(KEY_OVERCHARGE) else putFloat(KEY_OVERCHARGE, mah.toFloat())
                putLong(KEY_OVERCHARGE_AT, overcharge.lastAt)
            }
        }
        changes.update { it + 1 }
    }

    companion object {
        /** Bumped on each change, so a running widget session reads the store again. */
        val changes = MutableStateFlow(0)


        private const val KEY_ADDRESS = "address"
        private const val KEY_NAME = "name"
        private const val KEY_FRAME = "frame"
        private const val KEY_FRAME_AT = "frame_at"
        private const val KEY_OVERCHARGE = "overcharge_mah"
        private const val KEY_OVERCHARGE_AT = "overcharge_at"
    }
}
