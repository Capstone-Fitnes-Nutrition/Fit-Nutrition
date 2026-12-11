package sheridan.dheripu.fitnutrition.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.model.health.WatchSource
import sheridan.dheripu.fitnutrition.model.health.WatchSources

/** What the watch card shows. */
sealed interface WatchSyncState {
    /** Nothing granted yet. [available] is false when Health Connect is missing. */
    data class NotConnected(val available: Boolean) : WatchSyncState

    /** The "connecting to your provider" step; [waitingOnHealthConnect] once it is open. */
    data class Connecting(val waitingOnHealthConnect: Boolean) : WatchSyncState

    data class Connected(
        val sources: List<WatchSource>,
        val lastSync: String,
        val sampleData: Boolean
    ) : WatchSyncState
}

/**
 * The one place on the Health tab that answers "which watch does the app use": the watch's
 * own app writes to Health Connect, and FitNutrition reads Health Connect.
 */
@Composable
fun WatchSyncCard(
    state: WatchSyncState,
    onSync: () -> Unit,
    onOpenHealthConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onShowProvider: () -> Unit,
    modifier: Modifier = Modifier
) {
    val connected = state is WatchSyncState.Connected
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (connected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            }
        )
    ) {
        AnimatedContent(targetState = state, label = "watchSync") { shown ->
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (shown) {
                    is WatchSyncState.NotConnected -> NotConnectedBody(shown.available, onSync)
                    is WatchSyncState.Connecting -> ConnectingBody(shown.waitingOnHealthConnect)
                    is WatchSyncState.Connected ->
                        ConnectedBody(shown, onSync, onOpenHealthConnect, onDisconnect,
                            onShowProvider)
                }
            }
        }
    }
}

@Composable
private fun NotConnectedBody(available: Boolean, onSync: () -> Unit) {
    ProviderChain(active = false)
    Text("Sync your watch", style = MaterialTheme.typography.titleLarge)
    Text(
        text = "Your watch's own app writes steps, heart rate and sleep to Health Connect, " +
            "Android's shared health store. FitNutrition reads them from there, so any " +
            "watch that syncs to Health Connect works.",
        style = MaterialTheme.typography.bodyMedium
    )
    SupportedWatches()
    Button(onClick = onSync, enabled = available, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.Watch, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("Sync your watch")
    }
    if (!available) {
        Text(
            text = "Health Connect is not on this phone. Install it from Play, or switch on " +
                "sample data below.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}

@Composable
private fun ConnectingBody(waitingOnHealthConnect: Boolean) {
    ProviderChain(active = true)
    Text(
        text = "Connecting to your watch data provider",
        style = MaterialTheme.typography.titleLarge
    )
    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    Text(
        text = if (waitingOnHealthConnect) {
            "Health Connect is open. Allow FitNutrition to read your activity, heart rate " +
                "and sleep, then come back here."
        } else {
            "Opening Health Connect, where your watch's app keeps its data."
        },
        style = MaterialTheme.typography.bodyMedium
    )
}

@Composable
private fun ConnectedBody(
    state: WatchSyncState.Connected,
    onSync: () -> Unit,
    onOpenHealthConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onShowProvider: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Default.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                text = if (state.sampleData) "Showing sample watch data" else "Watch connected",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = if (state.sampleData) {
                    "Generated in the app, not read from Health Connect"
                } else {
                    "Through Health Connect, last synced ${state.lastSync.ifEmpty { "just now" }}"
                },
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
    HorizontalDivider()
    Text("Data source", style = MaterialTheme.typography.labelLarge)
    if (state.sources.isEmpty()) {
        Text(
            text = "No app has written steps, heart rate or sleep today. Open your watch's " +
                "app so it syncs into Health Connect, then sync again.",
            style = MaterialTheme.typography.bodyMedium
        )
    } else {
        state.sources.forEach { SourceRow(it) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSync, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Sync, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Sync again")
        }
        if (!state.sampleData) {
            OutlinedButton(onClick = onOpenHealthConnect, modifier = Modifier.weight(1f)) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Health Connect")
            }
        }
    }
    FilledTonalButton(onClick = onShowProvider, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.Favorite, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("View data provider")
    }
    if (!state.sampleData) {
        TextButton(onClick = onDisconnect) {
            Icon(Icons.Default.LinkOff, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Disconnect")
        }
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

/** Watch, then Health Connect, then the phone; the links pulse while connecting. */
@Composable
private fun ProviderChain(active: Boolean) {
    val pulse = rememberInfiniteTransition(label = "chain")
    val alpha by pulse.animateFloat(
        initialValue = if (active) 0.3f else 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "chainAlpha"
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChainNode(Icons.Default.Watch, "Your watch")
        ChainLink(alpha)
        ChainNode(Icons.Default.Favorite, "Health Connect")
        ChainLink(alpha)
        ChainNode(Icons.Default.PhoneAndroid, "FitNutrition")
    }
}

@Composable
private fun ChainNode(icon: ImageVector, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(36.dp)
        )
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ChainLink(alpha: Float) {
    Text(
        text = "• • •",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.graphicsLayer { this.alpha = alpha }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SupportedWatches() {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WatchSources.SUPPORTED_WATCHES.forEach { name ->
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.padding(bottom = 6.dp)
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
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
private fun WatchSyncCardConnectingPreview() {
    WatchSyncCard(WatchSyncState.Connecting(waitingOnHealthConnect = true), {}, {}, {}, {})
}

@Preview(showBackground = true)
@Composable
private fun WatchSyncCardConnectedPreview() {
    val sources = listOf(
        WatchSource("com.fitbit.FitbitMobile", "Fitbit", "Google Pixel Watch 2",
            SourceDeviceKind.WATCH)
    )
    WatchSyncCard(WatchSyncState.Connected(sources, "Dec 11, 2026", false), {}, {}, {}, {})
}
