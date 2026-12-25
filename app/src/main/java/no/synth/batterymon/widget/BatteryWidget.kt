package no.synth.batterymon.widget

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import no.synth.batterymon.MainActivity
import no.synth.batterymon.bms.BmsStatus
import no.synth.batterymon.data.BatteryStore
import no.synth.batterymon.data.Reading
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/** Shows the last saved reading. Tapping it opens the app. */
class BatteryWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val store = BatteryStore(context)
        provideContent {
            // A session can outlive one update, so read the store again on each change.
            val version by BatteryStore.changes.collectAsState()
            val name = remember(version) { store.battery?.name }
            val reading = remember(version) { store.reading }
            GlanceTheme { Content(name, reading) }
        }
    }

    companion object {
        suspend fun refresh(context: Context) = BatteryWidget().updateAll(context)
    }
}

@Composable
private fun Content(name: String?, reading: Reading?) {
    val context = LocalContext.current
    val compact = LocalSize.current.height < 100.dp
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(16.dp)
            .padding(12.dp)
            .clickable(actionStartActivity<MainActivity>()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.Start,
    ) {
        val muted = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)
        if (reading == null) {
            Text(name ?: "Battery", style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp))
            Text(if (name == null) "Open the app to choose a battery" else "No reading yet", style = muted)
            return@Column
        }
        val status = reading.status
        val soc = status.socPercent.coerceIn(0, 100)
        Text(
            "$soc %",
            style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = if (compact) 24.sp else 34.sp,
                fontWeight = FontWeight.Bold,
            ),
        )
        if (!compact) Spacer(GlanceModifier.height(4.dp))
        LinearProgressIndicator(
            progress = soc / 100f,
            modifier = GlanceModifier.fillMaxWidth().height(6.dp),
            color = socColor(soc),
            backgroundColor = GlanceTheme.colors.surfaceVariant,
        )
        Spacer(GlanceModifier.height(4.dp))
        Text(status.summary(), style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp), maxLines = 1)
        Text(readingTime(context, reading.at), style = muted, maxLines = 1)
    }
}

private fun socColor(soc: Int): ColorProvider = ColorProvider(
    when {
        soc <= 15 -> Color(0xFFD32F2F)
        soc <= 30 -> Color(0xFFE0A000)
        else -> Color(0xFF2E9D5B)
    }
)

private fun BmsStatus.summary(): String {
    alarm?.let { return "Alarm" }
    val amps = String.format(Locale.getDefault(), "%.1f A", abs(currentMilliamps) / 1000.0)
    return when (mode) {
        BmsStatus.Mode.CHARGING -> "Charging $amps"
        BmsStatus.Mode.DISCHARGING -> "Using $amps"
        BmsStatus.Mode.IDLE -> "Idle"
    }
}

/** A clock time, as relative text would not count up in a widget. */
private fun readingTime(context: Context, at: Long): String {
    val time = DateFormat.getTimeFormat(context).format(Date(at))
    return if (DateUtils.isToday(at)) time else DateFormat.getMediumDateFormat(context).format(Date(at)) + " " + time
}
