package no.synth.batterymon.bms

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import timber.log.Timber

data class FoundDevice(val address: String, val name: String?, val rssi: Int, val hasUart: Boolean)

sealed interface SessionEvent {
    data object Connecting : SessionEvent
    data object Ready : SessionEvent
    data class Status(val status: BmsStatus) : SessionEvent
}

open class BmsException(message: String) : Exception(message)

/** The link was never set up, usually because the signal is weak. */
class LinkFailedException(val status: Int) : BmsException("Could not connect ($status)")

/** Talks to the BMS. Callers must hold BLUETOOTH_SCAN and BLUETOOTH_CONNECT. */
@SuppressLint("MissingPermission")
class BmsClient(private val context: Context) {
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    val isBluetoothOn: Boolean get() = adapter?.isEnabled == true

    fun scan(): Flow<FoundDevice> = callbackFlow {
        val scanner = adapter?.bluetoothLeScanner ?: throw BmsException("Bluetooth is off")
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val uuids = result.scanRecord?.serviceUuids.orEmpty()
                trySend(
                    FoundDevice(
                        address = result.device.address,
                        name = result.scanRecord?.deviceName ?: result.device.name,
                        rssi = result.rssi,
                        hasUart = ParcelUuid(MeritsunProtocol.SERVICE) in uuids,
                    )
                )
            }

            override fun onScanFailed(errorCode: Int) {
                close(BmsException("Scan failed ($errorCode)"))
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, callback)
        awaitClose { scanner.stopScan(callback) }
    }

    /**
     * Connects, polls the BMS and emits what it reports. The connection closes when collection
     * stops. The flow fails when the link drops or the BMS goes quiet.
     */
    fun session(address: String): Flow<SessionEvent> = callbackFlow {
        val device = adapter?.takeIf { it.isEnabled }?.getRemoteDevice(address)
            ?: throw BmsException("Bluetooth is off")
        val assembler = FrameAssembler()
        val ready = CompletableDeferred<BluetoothGattCharacteristic>()
        var lastStatusAt = System.currentTimeMillis()
        var linked = false

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                Timber.d("Connection state %d, status %d", newState, status)
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        linked = true
                        gatt.discoverServices()
                    }
                    BluetoothProfile.STATE_DISCONNECTED ->
                        close(if (linked) BmsException("Disconnected ($status)") else LinkFailedException(status))
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val service = gatt.getService(MeritsunProtocol.SERVICE)
                val write = service?.getCharacteristic(MeritsunProtocol.WRITE)
                val notify = service?.getCharacteristic(MeritsunProtocol.NOTIFY)
                val cccd = notify?.getDescriptor(MeritsunProtocol.CCCD)
                if (write == null || notify == null || cccd == null) {
                    close(BmsException("Not a Meritsun BMS"))
                    return
                }
                gatt.setCharacteristicNotification(notify, true)
                gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                ready.complete(write)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                for (frame in assembler.feed(value)) {
                    val status = MeritsunProtocol.parseStatus(frame)
                    if (status == null) {
                        Timber.w("Bad frame: %s", frame)
                    } else {
                        lastStatusAt = System.currentTimeMillis()
                        trySend(SessionEvent.Status(status))
                    }
                }
            }
        }

        send(SessionEvent.Connecting)
        val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw BmsException("Could not connect")

        val poller = launch {
            val write = ready.await()
            send(SessionEvent.Ready)
            // Let the notification subscription finish before the first request.
            delay(300)
            lastStatusAt = System.currentTimeMillis()
            while (true) {
                gatt.writeCharacteristic(
                    write,
                    MeritsunProtocol.STATUS_REQUEST,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
                )
                delay(POLL_MS)
                if (System.currentTimeMillis() - lastStatusAt > SILENCE_MS) {
                    throw BmsException("No data from the battery")
                }
            }
        }

        awaitClose {
            poller.cancel()
            gatt.disconnect()
            gatt.close()
        }
    }

    private companion object {
        const val POLL_MS = 2_000L
        const val SILENCE_MS = 15_000L
    }
}
