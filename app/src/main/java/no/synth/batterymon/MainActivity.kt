package no.synth.batterymon

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import no.synth.batterymon.ui.BatteryViewModel
import no.synth.batterymon.ui.DashboardScreen
import no.synth.batterymon.ui.MessageScreen
import no.synth.batterymon.ui.ScanScreen
import timber.log.Timber

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (BuildConfig.DEBUG && Timber.treeCount == 0) Timber.plant(Timber.DebugTree())
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val scheme = if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            MaterialTheme(colorScheme = scheme) {
                Surface { App() }
            }
        }
    }
}

private val permissions = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

@Composable
private fun App(vm: BatteryViewModel = viewModel()) {
    val context = LocalContext.current
    fun granted() = permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

    var hasPermission by remember { mutableStateOf(granted()) }
    // Bumped to re-check Bluetooth after the user returns from the enable dialog.
    var recheck by remember { mutableIntStateOf(0) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = granted()
    }
    val enableLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        recheck++
    }

    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        hasPermission = granted()
        recheck++
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.stop() }

    val state by vm.state.collectAsStateWithLifecycle()
    val bluetoothOn = remember(recheck, hasPermission) { vm.isBluetoothOn }

    // The demo needs no Bluetooth.
    val demo = state.battery?.isDemo == true

    when {
        !demo && !hasPermission -> MessageScreen(
            title = "Bluetooth access",
            text = "The app needs Nearby devices access to find and read the battery.",
            action = "Allow",
            onAction = { permissionLauncher.launch(permissions) },
            onDemo = vm::startDemo,
        )

        !demo && !bluetoothOn -> MessageScreen(
            title = "Bluetooth is off",
            text = "Turn on Bluetooth to read the battery.",
            action = "Turn on",
            onAction = { enableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) },
            onDemo = vm::startDemo,
        )

        else -> {
            LaunchedEffect(recheck, demo) { vm.start() }
            if (state.battery == null) {
                ScanScreen(state, onChoose = vm::choose, onScan = vm::startScan, onDemo = vm::startDemo)
            } else {
                DashboardScreen(state, onForget = vm::forget)
            }
        }
    }
}
