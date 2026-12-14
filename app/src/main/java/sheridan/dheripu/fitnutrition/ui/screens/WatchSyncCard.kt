package sheridan.dheripu.fitnutrition.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.model.health.WatchSource
import sheridan.dheripu.fitnutrition.model.health.WatchSources
import sheridan.dheripu.fitnutrition.model.health.DeviceOverview
import sheridan.dheripu.fitnutrition.ui.screens.watch.DeviceGlance
import sheridan.dheripu.fitnutrition.ui.screens.watch.PairingAnimation

/** What the watch card shows. */
sealed interface WatchSyncState {
    /** Nothing granted yet. [available] is false when Health Connect is missing. */
    data class NotConnected(val available: Boolean) : WatchSyncState

    data class Connected(
        val watchName: String,
        val sources: List<WatchSource>,
        val lastSync: String,
        val sampleData: Boolean,
        val syncing: Boolean = false,
        /** Every device with data this week, shown as one line each. */
        val devices: DeviceOverview = DeviceOverview.EMPTY
    ) : WatchSyncState
}

/** Top of the Health tab: either the way into the connect walkthrough, or the watch. */
@Composable
fun WatchSyncCard(
    state: WatchSyncState,
    onConnect: () -> Unit,
    onSync: () -> Unit,
    onShowProvider: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (state) {
        is WatchSyncState.NotConnected -> ConnectPrompt(state, onConnect, modifier)
        is WatchSyncState.Connected ->
            ConnectedWatch(state, onSync, onShowProvider, onDisconnect, modifier)
    }
}

@Composable
private fun ConnectPrompt(
    state: WatchSyncState.NotConnected,
    onConnect: () -> Unit,
    modifier: Modifier
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PairingAnimation(active = false, nodeColor = MaterialTheme.colorScheme.surface)
            Text(
                "Connect your watch",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Fitbit, Pixel Watch, Galaxy Watch, Garmin and more. Your watch's app shares " +
                    "with Health Connect, and FitNutrition reads it from there.",
                style = MaterialTheme.typography.bodyLarge
            )
            Button(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) { Text("Connect your watch", style = MaterialTheme.typography.titleMedium) }
            if (!state.available) {
                Text(
                    "Health Connect isn't on this phone yet. We'll show you where to get it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun ConnectedWatch(
    state: WatchSyncState.Connected,
    onSync: () -> Unit,
    onShowProvider: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WatchBadge(if (state.sampleData) Icons.Default.Science else Icons.Default.Watch)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        state.watchName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (state.sampleData) {
                            "Simulated, not a real watch"
                        } else {
                            "Connected via Health Connect · " +
                                state.lastSync.substringBefore(",").ifEmpty { "now" }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDisconnect) {
                    Icon(Icons.Default.LinkOff, contentDescription = "Disconnect watch")
                }
            }
            DeviceGlance(state.devices)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CardAction("Sync", Icons.Default.Sync, onSync, Modifier.weight(1f), state.syncing)
                CardAction("Data provider", Icons.Default.Favorite, onShowProvider,
                    Modifier.weight(1f))
            }
        }
    }
}

/**
 * Where the numbers on screen come from, such as "Data provided by Health Connect · from
 * Pixel Watch 2 via Fitbit". Tapping it opens the Data provider page.
 */
@Composable
fun SourceLineRow(
    text: String,
    simulated: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (simulated) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (simulated) Icons.Default.Science else Icons.Default.Favorite,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Open data provider",
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** Two of these sit side by side, so they share one height and one line of text. */
@Composable
private fun CardAction(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false
) {
    FilledTonalButton(onClick = onClick, enabled = !busy, modifier = modifier.height(48.dp)) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun WatchBadge(icon: ImageVector) {
    Box {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
        // live dot
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.surfaceContainerHigh),
            modifier = Modifier.size(16.dp).align(Alignment.BottomEnd)
        ) {}
    }
}

@Composable
internal fun SourceRow(source: WatchSource) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = source.deviceKind.icon(source.packageName),
            contentDescription = null,
            modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text(source.deviceName ?: source.appName, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = if (source.deviceName != null) "via ${source.appName}" else source.packageName,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

private fun SourceDeviceKind.icon(packageName: String): ImageVector = when {
    packageName == WatchSources.SAMPLE_PACKAGE -> Icons.Default.Science
    this == SourceDeviceKind.PHONE -> Icons.Default.PhoneAndroid
    this == SourceDeviceKind.UNKNOWN -> Icons.Default.Apps
    else -> Icons.Default.Watch
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SupportedWatches() {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WatchSources.SUPPORTED_WATCHES.forEach { name ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.padding(bottom = 6.dp)
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun WatchSyncCardNotConnectedPreview() {
    WatchSyncCard(WatchSyncState.NotConnected(available = true), {}, {}, {}, {})
}

@Preview(showBackground = true)
@Composable
private fun WatchSyncCardConnectedPreview() {
    val sources = listOf(
        WatchSource("com.fitbit.FitbitMobile", "Fitbit", "Google Pixel Watch 2",
            SourceDeviceKind.WATCH)
    )
    WatchSyncCard(
        WatchSyncState.Connected("Google Pixel Watch 2", sources, "Dec 11", false),
        {}, {}, {}, {}
    )
}
