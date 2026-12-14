package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.model.health.DeviceOverview
import sheridan.dheripu.fitnutrition.model.health.DeviceReading
import sheridan.dheripu.fitnutrition.model.health.MetricSource
import sheridan.dheripu.fitnutrition.model.health.SimulatedWatch
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.model.health.TrackedDevice
import sheridan.dheripu.fitnutrition.model.health.TrackedMetric
import sheridan.dheripu.fitnutrition.model.health.WatchSource
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Every device that sent data this week, what each one sends, and which device each of
 * today's numbers comes from. When two apps record the same number, Health Connect counts the
 * one higher in its data priority list, and [onChangePriority] opens that list.
 */
@Composable
fun DevicesSection(
    overview: DeviceOverview,
    onChangePriority: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (overview.devices.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            if (overview.hasMultipleDevices) "Your devices (${overview.devices.size})"
            else "Your device",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 4.dp)) {
                overview.devices.forEachIndexed { index, device ->
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    DeviceRow(device, overview.todayStartMillis)
                }
            }
        }
        if (overview.today.isNotEmpty()) {
            Text(
                "Where today's numbers come from",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    overview.today.forEach { MetricSourceRow(it) }
                    if (overview.today.any { it.hasOverlap }) {
                        Text(
                            "When two devices record the same thing, Health Connect counts " +
                                "the app higher in its data priority list.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = onChangePriority) {
                            Text("Change priority in Health Connect")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceRow(device: TrackedDevice, todayStart: Long) {
    val source = device.source
    Row(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            iconFor(source.deviceKind),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp)
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                source.deviceName ?: source.appName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                buildString {
                    append("via ${source.appName}")
                    if (device.simulated) append(" · simulated (dev)")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Sends " + device.metrics.joinToString(", ") { it.label.lowercase() },
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                lastDataText(device, todayStart),
                style = MaterialTheme.typography.bodySmall,
                color = if (device.quietToday(todayStart)) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MetricSourceRow(source: MetricSource) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            iconFor(source.metric),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(source.metric.label, style = MaterialTheme.typography.labelLarge)
            Text(
                "from " + source.counted.joinToString(" and ") { it.shortName() },
                style = MaterialTheme.typography.bodyMedium
            )
            val skipped = source.devices - source.counted.toSet()
            if (skipped.isNotEmpty()) {
                Text(
                    "Also recorded by ${skipped.joinToString { it.shortName() }}, not counted",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * One line per device for the watch card: what it is, what it sends as small icons, and when
 * it last sent data. A number two devices recorded gets one line on which one counted.
 */
@Composable
fun DeviceGlance(overview: DeviceOverview, modifier: Modifier = Modifier) {
    if (overview.devices.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        overview.devices.forEach { device ->
            GlanceRow(device, overview.todayStartMillis)
        }
        overview.today.filter { it.hasOverlap }.forEach { source ->
            val skipped = source.devices - source.counted.toSet()
            Text(
                "${source.metric.label} counted from " +
                    source.counted.joinToString(" and ") { it.shortName() } +
                    ", not " + skipped.joinToString { it.shortName() },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun GlanceRow(device: TrackedDevice, todayStart: Long) {
    val quiet = device.quietToday(todayStart)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            iconFor(device.source.deviceKind),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            device.source.shortName(),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TrackedMetric.entries.filter { it in device.metrics }.forEach { metric ->
            Icon(
                iconFor(metric),
                contentDescription = metric.label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            glanceTime(device, todayStart),
            style = MaterialTheme.typography.labelMedium,
            color = if (quiet) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun glanceTime(device: TrackedDevice, todayStart: Long): String {
    val at = Instant.ofEpochMilli(device.lastDataMillis).atZone(ZoneId.systemDefault())
    return if (device.quietToday(todayStart)) at.format(DAY_FORMAT) else at.format(TIME_FORMAT)
}

private fun WatchSource.shortName(): String = deviceName ?: appName

private fun lastDataText(device: TrackedDevice, todayStart: Long): String {
    val at = Instant.ofEpochMilli(device.lastDataMillis).atZone(ZoneId.systemDefault())
    return if (device.quietToday(todayStart)) {
        "Nothing yet today · last data ${at.format(DAY_FORMAT)}"
    } else {
        "Last data today at ${at.format(TIME_FORMAT)}"
    }
}

private fun iconFor(kind: SourceDeviceKind): ImageVector = when (kind) {
    SourceDeviceKind.WATCH, SourceDeviceKind.BAND -> Icons.Default.Watch
    SourceDeviceKind.RING -> Icons.Default.RadioButtonUnchecked
    SourceDeviceKind.PHONE -> Icons.Default.PhoneAndroid
    SourceDeviceKind.OTHER, SourceDeviceKind.UNKNOWN -> Icons.Default.FitnessCenter
}

@Suppress("DEPRECATION")
private fun iconFor(metric: TrackedMetric): ImageVector = when (metric) {
    TrackedMetric.STEPS -> Icons.Default.DirectionsWalk
    TrackedMetric.RESTING_HEART_RATE -> Icons.Default.Favorite
    TrackedMetric.SLEEP -> Icons.Default.Bedtime
}

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")

@Preview(showBackground = true)
@Composable
private fun DevicesSectionPreview() {
    val today = LocalDate.of(2026, 12, 13).atStartOfDay(ZoneId.systemDefault())
        .toInstant().toEpochMilli()
    val watch = SimulatedWatch.PIXEL_WATCH.sampleSource()
    val ring = SimulatedWatch.OURA.sampleSource()
    val phone = WatchSource("com.google.android.apps.fitness", "Google Fit", "Pixel 9a",
        SourceDeviceKind.PHONE)
    val overview = DeviceOverview.build(
        listOf(
            DeviceReading(watch, TrackedMetric.STEPS, today + 60_000_000),
            DeviceReading(phone, TrackedMetric.STEPS, today + 50_000_000),
            DeviceReading(ring, TrackedMetric.SLEEP, today + 20_000_000),
            DeviceReading(ring, TrackedMetric.RESTING_HEART_RATE, today + 20_000_000)
        ),
        today,
        countedApps = mapOf(TrackedMetric.STEPS to setOf(watch.packageName))
    )
    DevicesSection(overview, onChangePriority = {})
}
