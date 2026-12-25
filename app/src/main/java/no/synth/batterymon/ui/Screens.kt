package no.synth.batterymon.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import no.synth.batterymon.bms.BmsStatus
import no.synth.batterymon.bms.FoundDevice
import java.util.Locale
import kotlin.math.abs

@Composable
fun MessageScreen(title: String, text: String, action: String, onAction: () -> Unit, onDemo: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAction) { Text(action) }
        Spacer(Modifier.height(32.dp))
        DemoOffer(onDemo)
    }
}

/** Lets people without a Meritsun battery see what the app does. */
@Composable
private fun DemoOffer(onDemo: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "No battery nearby? The demo shows made-up values and needs no Bluetooth.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onDemo) { Text("Try without a battery") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(state: UiState, onChoose: (FoundDevice) -> Unit, onScan: () -> Unit, onDemo: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Choose battery") },
                actions = { if (!state.scanning) TextButton(onClick = onScan) { Text("Scan") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
            if (state.found.isEmpty() && state.scanning) {
                Text("Looking for Bluetooth devices. Keep the phone near the battery.", Modifier.padding(16.dp))
            }
            LazyColumn(Modifier.weight(1f)) {
                items(state.found, key = { it.address }) { device ->
                    ListItem(
                        headlineContent = { Text(device.name ?: "Unnamed") },
                        supportingContent = {
                            Text(device.address + if (device.hasUart) "  ·  BMS service" else "")
                        },
                        trailingContent = { Text("${device.rssi} dBm") },
                        modifier = Modifier.clickable { onChoose(device) },
                    )
                }
            }
            DemoOffer(onDemo, Modifier.fillMaxWidth().padding(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(state: UiState, onForget: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.battery?.name ?: "Battery") },
                actions = { TextButton(onClick = onForget) { Text("Change") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LinkLine(state)
            val status = state.status
            if (status == null) {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                status.alarm?.let { AlarmCard(it) }
                SocGauge(status)
                state.overchargeAh?.takeIf { it >= 0.1 }?.let { OverchargeLine(it, status) }
                Readings(status)
                Cells(status)
                Details(status)
            }
        }
    }
}

@Composable
private fun LinkLine(state: UiState) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    val age = formatAge(now - state.updatedAt)
    val text = if (state.battery?.isDemo == true) "Demo with made-up values" else when (state.link) {
        Link.CONNECTING, Link.RETRYING -> buildString {
            append(if (state.link == Link.CONNECTING) "Connecting…" else "Reconnecting…")
            state.error?.let { append(" ($it)") }
            if (state.status != null) append(" Values are from $age ago.")
        }
        Link.CONNECTED -> "Live, updated $age ago"
    }
    val color = if (state.link == Link.CONNECTED) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.tertiary
    Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
}

@Composable
private fun AlarmCard(alarm: BmsStatus.Alarm) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Text(
            alarm.label(),
            Modifier.fillMaxWidth().padding(16.dp),
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun SocGauge(status: BmsStatus) {
    val soc = status.socPercent.coerceIn(0, 100)
    val arc = when {
        soc <= 15 -> MaterialTheme.colorScheme.error
        soc <= 30 -> Color(0xFFE0A000)
        else -> MaterialTheme.colorScheme.primary
    }
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(220.dp)) {
            val stroke = Stroke(width = 18.dp.toPx(), cap = StrokeCap.Round)
            drawArc(track, startAngle = 135f, sweepAngle = 270f, useCenter = false, style = stroke)
            drawArc(arc, startAngle = 135f, sweepAngle = 270f * soc / 100f, useCenter = false, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$soc %", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.SemiBold)
            Text(status.mode.label(), style = MaterialTheme.typography.titleMedium)
            status.hoursLeft?.let {
                val what = if (status.mode == BmsStatus.Mode.CHARGING) "to full" else "left"
                Text("${formatHours(it)} $what", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Charge the BMS did not count: it was at most (full - counted) / full when it showed 100 %. */
@Composable
private fun OverchargeLine(ah: Double, status: BmsStatus) {
    val full = status.fullDeciAh / 10.0
    // Below 1 % of full the percentage rounds to 100 and says nothing.
    val text = if (ah >= full / 100 && full > ah) {
        "+%.1f Ah since 100 %%, so it was at most %.0f %%".fmt(ah, 100 * (full - ah) / full)
    } else {
        "+%.1f Ah since 100 %%".fmt(ah)
    }
    Text(
        text,
        Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun Readings(status: BmsStatus) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Reading("Voltage", "%.2f V".fmt(status.packMillivolts / 1000.0), Modifier.weight(1f))
        Reading("Current", "%+.1f A".fmt(status.currentMilliamps / 1000.0), Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Reading("Power", "%+.0f W".fmt(status.powerWatts), Modifier.weight(1f))
        Reading("Temperature", "${status.temperatureC} °C", Modifier.weight(1f))
    }
}

@Composable
private fun Reading(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier) {
        Column(Modifier.padding(16.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
private fun Cells(status: BmsStatus) {
    val cells = status.cellMillivolts
    if (cells.isEmpty()) return
    val low = cells.min()
    val high = cells.max()
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                Text("Cells", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text("spread ${status.cellSpreadMillivolts} mV", style = MaterialTheme.typography.bodyMedium)
            }
            cells.forEachIndexed { index, mv ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}", Modifier.width(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // LiFePO4 cells: 2.5 V empty to 3.65 V full.
                    LinearProgressIndicator(
                        progress = { ((mv - 2500) / 1150f).coerceIn(0f, 1f) },
                        modifier = Modifier.weight(1f).height(8.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    val mark = when {
                        cells.size > 1 && mv == high && high != low -> " ▲"
                        cells.size > 1 && mv == low && high != low -> " ▼"
                        else -> "  "
                    }
                    Text("%.3f V$mark".fmt(mv / 1000.0), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun Details(status: BmsStatus) {
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Detail("Remaining", "%.1f Ah".fmt(status.remainingDeciAh / 10.0))
            Detail("Full charge", "%.1f Ah".fmt(status.fullDeciAh / 10.0))
            Detail("Rated", "%.1f Ah".fmt(status.nominalDeciAh / 10.0))
            Detail("Cycles", status.cycles.toString())
            Detail("Heater", if (status.heaterOn) "On" else "Off")
            Detail("State code", "%04X".fmt(status.stateCode))
        }
    }
}

@Composable
private fun Detail(label: String, value: String) {
    Row {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

private fun String.fmt(vararg args: Any): String = String.format(Locale.getDefault(), this, *args)

private fun formatAge(millis: Long): String {
    val seconds = (millis / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> "${seconds / 60} min"
        else -> "${seconds / 3600} h"
    }
}

private fun formatHours(hours: Double): String {
    val minutes = (abs(hours) * 60).toLong()
    return when {
        minutes >= 99 * 60 -> "99+ h"
        minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"
        else -> "$minutes min"
    }
}

private fun BmsStatus.Mode.label() = when (this) {
    BmsStatus.Mode.CHARGING -> "Charging"
    BmsStatus.Mode.DISCHARGING -> "Discharging"
    BmsStatus.Mode.IDLE -> "Idle"
}

private fun BmsStatus.Alarm.label() = when (this) {
    BmsStatus.Alarm.LOW_TEMP_DISCHARGE -> "Too cold to discharge"
    BmsStatus.Alarm.HIGH_TEMP_DISCHARGE -> "Too hot to discharge"
    BmsStatus.Alarm.LOW_TEMP_CHARGE -> "Too cold to charge"
    BmsStatus.Alarm.HIGH_TEMP_CHARGE -> "Too hot to charge"
    BmsStatus.Alarm.OVER_DISCHARGE -> "Over-discharge protection"
    BmsStatus.Alarm.SHORT_CIRCUIT -> "Short circuit protection"
    BmsStatus.Alarm.OVER_CHARGE -> "Over-charge protection"
    BmsStatus.Alarm.OVER_CURRENT -> "Over-current protection"
    BmsStatus.Alarm.OVER_VOLTAGE -> "Over-voltage protection"
}
