package no.synth.batterymon.ui

import android.app.Application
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
import no.synth.batterymon.bms.DemoBms
import no.synth.batterymon.bms.FoundDevice
import no.synth.batterymon.bms.LinkFailedException
import no.synth.batterymon.bms.OverchargeCounter
import no.synth.batterymon.bms.SessionEvent
import no.synth.batterymon.data.BatteryStore
import no.synth.batterymon.data.Reading
import no.synth.batterymon.data.SavedBattery
import no.synth.batterymon.widget.AppVisibility
import no.synth.batterymon.widget.BatteryWidget
import timber.log.Timber

enum class Link { CONNECTING, CONNECTED, RETRYING }

data class UiState(
    val battery: SavedBattery? = null,
    val link: Link = Link.CONNECTING,
    val error: String? = null,
    val status: BmsStatus? = null,
    val updatedAt: Long = 0,
    /** Ah charged since the BMS reached 100 %, or null below 100 %. */
    val overchargeAh: Double? = null,
    val scanning: Boolean = false,
    val found: List<FoundDevice> = emptyList(),
)

class BatteryViewModel(app: Application) : AndroidViewModel(app) {
    private val client = BmsClient(app)
    private val store = BatteryStore(app)

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var sessionJob: Job? = null
    private var scanJob: Job? = null
    private var overcharge = store.overcharge

    val isBluetoothOn: Boolean get() = client.isBluetoothOn

    /** Called when the screen is visible. */
    fun start() {
        AppVisibility.visible = true
        if (_state.value.battery == null) startScan() else connect()
    }

    /** Called when the screen is hidden. Nothing runs in the background. */
    fun stop() {
        AppVisibility.visible = false
        sessionJob?.cancel()
        _state.value.status?.let { persist(it, _state.value.updatedAt) }
        scanJob?.cancel()
        _state.update { it.copy(scanning = false) }
    }

    fun choose(device: FoundDevice) {
        val battery = SavedBattery(device.address, device.name ?: device.address)
        store.battery = battery
        overcharge = OverchargeCounter()
        scanJob?.cancel()
        _state.update { UiState(battery = battery) }
        connect()
    }

    /** Shows a made-up battery. Needs no Bluetooth. */
    fun startDemo() {
        scanJob?.cancel()
        val battery = SavedBattery(DemoBms.ADDRESS, DemoBms.NAME)
        store.battery = battery
        overcharge = OverchargeCounter()
        _state.update { UiState(battery = battery) }
        connect()
    }

    fun forget() {
        sessionJob?.cancel()
        store.battery = null
        overcharge = OverchargeCounter()
        refreshWidget()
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
                    val session = if (battery.isDemo) DemoBms.session() else client.session(battery.address)
                    session.collect { event ->
                        when (event) {
                            SessionEvent.Connecting -> _state.update { it.copy(link = if (failures == 0) Link.CONNECTING else Link.RETRYING) }
                            SessionEvent.Ready -> Unit
                            is SessionEvent.Status -> {
                                failures = 0
                                val now = System.currentTimeMillis()
                                val overchargeAh = overcharge.update(event.status, now)
                                _state.update {
                                    it.copy(
                                        link = Link.CONNECTED,
                                        error = null,
                                        status = event.status,
                                        updatedAt = now,
                                        overchargeAh = overchargeAh,
                                    )
                                }
                                saveStatus(event.status, now)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LinkFailedException) {
                    // Common at the edge of range. Each try is short, so try again at once.
                    Timber.d("Link failed (%d)", e.status)
                    failures++
                    _state.update { it.copy(link = Link.RETRYING, error = null) }
                    delay(1_000L)
                    continue
                } catch (e: Exception) {
                    Timber.w(e, "Session ended")
                    failures++
                    _state.update { it.copy(link = Link.RETRYING, error = e.message) }
                }
                delay((1_000L shl failures.coerceAtMost(4)).coerceAtMost(10_000L))
            }
        }
    }

    private fun loadState(): UiState {
        val battery = store.battery ?: return UiState()
        val reading = store.reading
        return UiState(
            battery = battery,
            status = reading?.status,
            updatedAt = reading?.at ?: 0,
            overchargeAh = store.overcharge.ampHours,
        )
    }

    private var savedAt = 0L

    /** Keeps the last reading for the next start and the widget. At most every 30 s, to spare the disk. */
    private fun saveStatus(status: BmsStatus, at: Long) {
        if (at - savedAt >= 30_000L) persist(status, at)
    }

    private fun persist(status: BmsStatus, at: Long) {
        savedAt = at
        store.save(Reading(status, at), overcharge)
        refreshWidget()
    }

    private fun refreshWidget() {
        viewModelScope.launch { BatteryWidget.refresh(getApplication()) }
    }

    private companion object {
        // Likely batteries first, then named devices. Not by signal, so the list stays still.
        val deviceOrder = compareByDescending<FoundDevice> { it.hasUart }
            .thenByDescending { it.name != null }
            .thenBy { it.name ?: it.address }
    }
}
