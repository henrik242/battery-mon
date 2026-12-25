package no.synth.batterymon.widget

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import no.synth.batterymon.bms.BmsClient
import no.synth.batterymon.bms.BmsStatus
import no.synth.batterymon.bms.DemoBms
import no.synth.batterymon.bms.LinkFailedException
import no.synth.batterymon.bms.SessionEvent
import no.synth.batterymon.data.BatteryStore
import no.synth.batterymon.data.Reading
import timber.log.Timber
import java.util.concurrent.TimeUnit

/** Reads the battery once in the background, so the widget stays current. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = BatteryStore(applicationContext)
        val battery = store.battery
        val client = BmsClient(applicationContext)
        if (battery?.isDemo == true) {
            store.save(Reading(DemoBms.status(System.currentTimeMillis()), System.currentTimeMillis()))
        } else if (battery != null && !AppVisibility.visible && hasPermission() && client.isBluetoothOn) {
            // The app has its own connection while it is open, and the BMS takes only one.
            val status = withTimeoutOrNull(READ_TIMEOUT_MS) { readOnce(client, battery.address) }
            if (status != null) {
                store.save(Reading(status, System.currentTimeMillis()))
            } else {
                Timber.i("No reading from the battery")
            }
        }
        BatteryWidget.refresh(applicationContext)
        return Result.success()
    }

    private suspend fun readOnce(client: BmsClient, address: String): BmsStatus {
        while (true) {
            try {
                return client.session(address).filterIsInstance<SessionEvent.Status>().first().status
            } catch (e: LinkFailedException) {
                // Common at the edge of range. Try again until the timeout.
                Timber.d("Link failed (%d)", e.status)
                delay(1_000L)
            }
        }
    }

    private fun hasPermission() = ContextCompat.checkSelfPermission(
        applicationContext,
        Manifest.permission.BLUETOOTH_CONNECT,
    ) == PackageManager.PERMISSION_GRANTED

    companion object {
        private const val NAME = "widget-refresh"
        private const val READ_TIMEOUT_MS = 45_000L

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}

/** True while the app's screen is visible. */
object AppVisibility {
    @Volatile
    var visible = false
}
