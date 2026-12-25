package no.synth.batterymon.ui

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import no.synth.batterymon.bms.BmsClient
import no.synth.batterymon.bms.BmsStatus
import no.synth.batterymon.bms.FoundDevice
import no.synth.batterymon.bms.SessionEvent
import timber.log.Timber

data class SavedBattery(val address: String, val name: String)

enum class Link { CONNECTING, CONNECTED, RETRYING }

data class UiState(
    val battery: SavedBattery? = null,
    val link: Link = Link.CONNECTING,
    val error: String? = null,
    val status: BmsStatus? = null,
    val updatedAt: Long = 0,
    val scanning: Boolean = false,
    val found: List<FoundDevice> = emptyList(),
)

class BatteryViewModel(app: Application) : AndroidViewModel(app) {
    private val client = BmsClient(app)
    private val prefs = app.getSharedPreferences("battery", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(UiState(battery = loadBattery()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var sessionJob: Job? = null
    private var scanJob: Job? = null

    val isBluetoothOn: Boolean get() = client.isBluetoothOn

    /** Called when the screen is visible. */
    fun start() {
        if (_state.value.battery == null) startScan() else connect()
    }

    /** Called when the screen is hidden. Nothing runs in the background. */
    fun stop() {
        sessionJob?.cancel()
        scanJob?.cancel()
        _state.update { it.copy(scanning = false) }
    }

    fun choose(device: FoundDevice) {
        val battery = SavedBattery(device.address, device.name ?: device.address)
        prefs.edit {
            putString(KEY_ADDRESS, battery.address)
            putString(KEY_NAME, battery.name)
        }
        scanJob?.cancel()
        _state.update { UiState(battery = battery) }
        connect()
    }

    fun forget() {
        sessionJob?.cancel()
        prefs.edit { clear() }
        _state.update { UiState() }
        startScan()
    }

    fun startScan() {
        scanJob?.cancel()
        _state.update { it.copy(scanning = true, found = emptyList(), error = null) }
        scanJob = viewModelScope.launch {
            try {
                client.scan().collect { device ->
                    _state.update { state ->
                        val others = state.found.filterNot { it.address == device.address }
                        val known = state.found.find { it.address == device.address }
                        val merged = device.copy(name = device.name ?: known?.name, hasUart = device.hasUart || known?.hasUart == true)
                        state.copy(found = (others + merged).sortedWith(deviceOrder))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Scan failed")
                _state.update { it.copy(error = e.message) }
            } finally {
                _state.update { it.copy(scanning = false) }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
    }

    private fun connect() {
        val battery = _state.value.battery ?: return
        sessionJob?.cancel()
        sessionJob = viewModelScope.launch {
            var failures = 0
            while (isActive) {
                try {
                    client.session(battery.address).collect { event ->
                        when (event) {
                            SessionEvent.Connecting -> _state.update { it.copy(link = if (failures == 0) Link.CONNECTING else Link.RETRYING) }
                            SessionEvent.Ready -> Unit
                            is SessionEvent.Status -> {
                                failures = 0
                                _state.update {
                                    it.copy(link = Link.CONNECTED, error = null, status = event.status, updatedAt = System.currentTimeMillis())
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Session ended")
                    failures++
                    _state.update { it.copy(link = Link.RETRYING, error = e.message) }
                }
                // Failed links (status 133) are common at range and often work on the next try.
                delay((1_000L shl failures.coerceAtMost(4)).coerceAtMost(10_000L))
            }
        }
    }

    private fun loadBattery(): SavedBattery? {
        val address = prefs.getString(KEY_ADDRESS, null) ?: return null
        return SavedBattery(address, prefs.getString(KEY_NAME, null) ?: address)
    }

    private companion object {
        const val KEY_ADDRESS = "address"
        const val KEY_NAME = "name"

        // Likely batteries first, then named devices. Not by signal, so the list stays still.
        val deviceOrder = compareByDescending<FoundDevice> { it.hasUart }
            .thenByDescending { it.name != null }
            .thenBy { it.name ?: it.address }
    }
}
