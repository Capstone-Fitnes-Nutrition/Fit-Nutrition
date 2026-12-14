package sheridan.dheripu.fitnutrition.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.DeviceOverview
import sheridan.dheripu.fitnutrition.ui.screens.watch.DevicesSection
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.model.health.WatchSource

/**
 * Full page that says, in big type, where the Health tab's numbers come from: the watch's
 * app writes to Health Connect, Health Connect is the data provider, FitNutrition reads it.
 */
@Composable
fun DataProviderScreen(
    state: WatchSyncState,
    devices: DeviceOverview = DeviceOverview.EMPTY,
    metrics: HealthMetrics?,
    onBack: () -> Unit,
    onSync: () -> Unit,
    onOpenHealthConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    val connected = state as? WatchSyncState.Connected
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Data provider", style = MaterialTheme.typography.titleLarge)
        }

        ProviderHero(state)
        FlowDiagram(connected?.sources.orEmpty(), sampleData = connected?.sampleData == true)

        if (connected != null) {
            if (devices.devices.isNotEmpty()) {
                DevicesSection(devices, onChangePriority = onOpenHealthConnect)
            } else if (connected.sources.isEmpty()) {
                SectionTitle("Writing to Health Connect today")
                Text(
                    text = "No watch app has written data yet today. Open your watch's app " +
                        "so it syncs, then sync again.",
                    style = MaterialTheme.typography.bodyLarge
                )
            } else {
                SectionTitle("Writing to Health Connect today")
                connected.sources.forEach { source ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Box(Modifier.padding(16.dp)) { SourceRow(source) }
                    }
                }
            }
            SectionTitle("What FitNutrition reads")
            ReadingsGrid(metrics)
        }

        SectionTitle("Works with")
        SupportedWatches()

        Button(onClick = onSync, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Sync, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (connected != null) "Sync now" else "Sync your watch")
        }
        if (connected?.sampleData != true) {
            OutlinedButton(onClick = onOpenHealthConnect, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open Health Connect")
            }
        }
    }
}

@Composable
private fun ProviderHero(state: WatchSyncState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(120.dp)
                    .background(MaterialTheme.colorScheme.surface, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Favorite,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(72.dp)
                )
            }
            Text(
                text = "YOUR WATCH DATA PROVIDER",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Health Connect",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Android's shared health store on this phone. Your watch's app " +
                    "writes to it, FitNutrition reads from it.",
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
            StatusPill(state)
        }
    }
}

@Composable
private fun StatusPill(state: WatchSyncState) {
    val (text, color) = when (state) {
        is WatchSyncState.Connected -> if (state.sampleData) {
            "Simulated data (dev)" to MaterialTheme.colorScheme.tertiary
        } else {
            "Connected" to MaterialTheme.colorScheme.primary
        }
        is WatchSyncState.NotConnected -> "Not connected" to MaterialTheme.colorScheme.error
    }
    Surface(shape = RoundedCornerShape(50), color = color) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
    }
}

/** Watch, down to Health Connect, down to FitNutrition. */
@Composable
private fun FlowDiagram(sources: List<WatchSource>, sampleData: Boolean) {
    val watchLabel = when {
        sampleData && sources.isNotEmpty() -> "${sources.first().label} (simulated, dev)"
        sampleData -> "Simulated watch (dev)"
        sources.isNotEmpty() -> sources.first().label
        else -> "Fitbit, Pixel Watch, Galaxy Watch…"
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FlowStep(Icons.Default.Watch, "Your watch", watchLabel)
        FlowArrow("writes steps, heart rate, sleep")
        FlowStep(Icons.Default.Favorite, "Health Connect", "the data provider", highlight = true)
        FlowArrow("FitNutrition reads with your permission")
        FlowStep(Icons.Default.PhoneAndroid, "FitNutrition", "alerts and recommendations")
    }
}

@Composable
private fun FlowStep(
    icon: ImageVector,
    title: String,
    subtitle: String,
    highlight: Boolean = false
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            contentColor = if (highlight) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun FlowArrow(caption: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Default.ArrowDownward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(6.dp))
        Text(
            caption,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ReadingsGrid(metrics: HealthMetrics?) {
    val readings = listOf(
        Reading(Icons.AutoMirrored.Filled.DirectionsWalk, "Steps",
            metrics?.steps?.let(HealthText::count) ?: "--"),
        Reading(Icons.Default.MonitorHeart, "Resting HR",
            metrics?.heartRate?.takeIf { it > 0 }?.let { "$it bpm" } ?: "--"),
        Reading(Icons.Default.Bedtime, "Sleep", HealthText.sleep(metrics?.sleepMinutes ?: 0)),
        Reading(Icons.Default.LocalFireDepartment, "Calories",
            metrics?.calories?.let { "${HealthText.count(it)} kcal" } ?: "--"),
        Reading(Icons.Default.Straighten, "Distance",
            "${HealthText.distance(metrics?.distance ?: 0.0)} km")
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        readings.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { ReadingTile(it, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private data class Reading(val icon: ImageVector, val label: String, val value: String)

@Composable
private fun ReadingTile(reading: Reading, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(reading.icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(reading.label, style = MaterialTheme.typography.labelMedium)
            Text(reading.value, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Preview(showBackground = true, heightDp = 1600)
@Composable
private fun DataProviderScreenPreview() {
    val sources = listOf(
        WatchSource("com.fitbit.FitbitMobile", "Fitbit", "Google Pixel Watch 2",
            SourceDeviceKind.WATCH)
    )
    DataProviderScreen(
        state = WatchSyncState.Connected("Google Pixel Watch 2", sources, "Dec 11", false),
        metrics = HealthMetrics(steps = 7_542, heartRate = 61, sleepMinutes = 432),
        onBack = {},
        onSync = {},
        onOpenHealthConnect = {}
    )
}
