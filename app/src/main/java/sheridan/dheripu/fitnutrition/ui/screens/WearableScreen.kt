package sheridan.dheripu.fitnutrition.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import androidx.lifecycle.viewmodel.compose.viewModel
import sheridan.dheripu.fitnutrition.data.HealthViewModel

@Composable
fun WearableScreen(padding: Modifier = Modifier) {
    val viewModel: HealthViewModel = viewModel()

    val context = LocalContext.current
    var syncPhase by rememberSaveable { mutableStateOf(SyncPhase.IDLE) }
    var showProvider by rememberSaveable { mutableStateOf(false) }

    // opens the Health Connect permission screen and gives back what was granted
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        syncPhase = SyncPhase.IDLE
        viewModel.onPermissionResult(granted)
        // land on the big provider page so it is obvious where the data now comes from
        if (granted.isNotEmpty()) showProvider = true
    }

    val isAuthenticated by viewModel.isAuthenticated.collectAsStateWithLifecycle()
    val healthMetrics by viewModel.healthMetrics.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val useMockData by viewModel.useMockData.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val weeklyMetrics by viewModel.weeklyMetrics.collectAsStateWithLifecycle()

    val sources by viewModel.sources.collectAsStateWithLifecycle()

    // this also syncs if we're already connected
    LaunchedEffect(Unit) { viewModel.checkAuthentication() }

    // Hold the "connecting" step on screen briefly so it reads, then hand over to Health
    // Connect. Once permission is granted a sync skips the hand-over and just reads.
    LaunchedEffect(syncPhase) {
        if (syncPhase != SyncPhase.CONNECTING) return@LaunchedEffect
        delay(CONNECTING_HOLD_MILLIS)
        if (isAuthenticated) {
            viewModel.fetchHealthMetrics()
            syncPhase = SyncPhase.IDLE
        } else {
            syncPhase = SyncPhase.WAITING_ON_HEALTH_CONNECT
            permissionLauncher.launch(viewModel.requiredPermissions)
        }
    }

    val syncState = when {
        syncPhase != SyncPhase.IDLE -> WatchSyncState.Connecting(
            waitingOnHealthConnect = syncPhase == SyncPhase.WAITING_ON_HEALTH_CONNECT
        )
        isAuthenticated -> WatchSyncState.Connected(
            sources = sources,
            lastSync = healthMetrics?.lastSyncTime.orEmpty(),
            sampleData = useMockData
        )
        else -> WatchSyncState.NotConnected(available = viewModel.isHealthSourceConfigured)
    }

    if (showProvider) {
        DataProviderScreen(
            state = syncState,
            metrics = healthMetrics,
            onBack = { showProvider = false },
            onSync = { syncPhase = SyncPhase.CONNECTING },
            onOpenHealthConnect = { openHealthConnect(context) },
            modifier = padding
        )
        return
    }

    Column(
        modifier = padding
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Text(
            text = "Your watch",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(bottom = 8.dp)
        )

        WatchSyncCard(
            state = syncState,
            onSync = { syncPhase = SyncPhase.CONNECTING },
            onOpenHealthConnect = { openHealthConnect(context) },
            onDisconnect = { viewModel.logout() },
            onShowProvider = { showProvider = true }
        )

        // Error Message
        errorMessage?.let { error ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { viewModel.clearError() }) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Dismiss",
                            tint = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }

        if (alerts.isNotEmpty()) {
            HealthAlertsSection(alerts)
        }

        MockDataToggle(
            enabled = useMockData,
            onToggle = { viewModel.setUseMockData(it) }
        )

        if (isAuthenticated) {
            // Health Metrics Section
            if (isLoading) {
                LoadingSection()
            } else {
                healthMetrics?.let { metrics ->
                    HealthMetricsSection(metrics = metrics)
                } ?: run {
                    EmptyMetricsSection(
                        onFetch = { viewModel.fetchHealthMetrics() }
                    )
                }
            }
            WeeklyTrendsSection(weeklyMetrics)
        }
    }
}

private enum class SyncPhase { IDLE, CONNECTING, WAITING_ON_HEALTH_CONNECT }

private const val CONNECTING_HOLD_MILLIS = 1_200L

/** Opens Health Connect's data screen, where the watch's app shows up as a source. */
private fun openHealthConnect(context: Context) {
    val opened = runCatching {
        context.startActivity(HealthConnectClient.getHealthConnectManageDataIntent(context))
    }
    if (opened.isFailure) {
        Toast.makeText(context, "Could not open Health Connect.", Toast.LENGTH_SHORT).show()
    }
}

/** Switch between Health Connect and mock data, for demos without a watch. */
@Composable
private fun MockDataToggle(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Use sample health data", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (enabled) {
                        "Showing seven days of generated metrics."
                    } else {
                        "Turn on to try the Health tab with no watch and no Health Connect."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
                if (enabled) {
                    // not a link, the panel runs on the computer, not the phone
                    Text(
                        text = "Set any day from the demo panel at localhost:8777, " +
                            "on the computer running adb.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun LoadingSection() {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                CircularProgressIndicator()
                Text(
                    "Reading your health data",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HealthMetricsSection(
    metrics: HealthMetrics
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "Today's metrics",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = 8.dp)
        )

        // steps shown big, the rest in a grid
        LeadMetricCard(
            icon = Icons.AutoMirrored.Filled.DirectionsWalk,
            title = "Steps today",
            value = HealthText.count(metrics.steps),
            supporting = HealthText.activityLevel(metrics.activityLevel)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricCard(
                icon = Icons.Default.MonitorHeart,
                title = "Resting heart rate",
                value = metrics.heartRate.takeIf { it > 0 }?.toString() ?: "--",
                unit = "bpm",
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                icon = Icons.Default.Bedtime,
                title = "Sleep",
                value = HealthText.sleep(metrics.sleepMinutes),
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricCard(
                icon = Icons.Default.LocalFireDepartment,
                title = "Calories",
                value = HealthText.count(metrics.calories),
                unit = "kcal",
                modifier = Modifier.weight(1f)
            )
            MetricCard(
                icon = Icons.Default.Straighten,
                title = "Distance",
                value = HealthText.distance(metrics.distance),
                unit = "km",
                modifier = Modifier.weight(1f)
            )
        }

        MetricCard(
            icon = Icons.Default.Bolt,
            title = "Active minutes",
            value = HealthText.count(metrics.activeMinutes),
            unit = "min",
            modifier = Modifier.fillMaxWidth()
        )

        // Last Sync Info
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "Last sync",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = metrics.lastSyncTime.ifEmpty { "Just now" },
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                Icon(
                    imageVector = Icons.Default.CloudDone,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/** Big card for the steps. */
@Composable
private fun LeadMetricCard(
    icon: ImageVector,
    title: String,
    value: String,
    supporting: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(40.dp))
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge)
                Text(value, style = MaterialTheme.typography.displaySmall)
                Text(supporting, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun MetricCard(
    icon: ImageVector,
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String = ""
) {
    Card(
        modifier = modifier.heightIn(min = 112.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(title, style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (unit.isNotEmpty()) {
                    Text(
                        text = " $unit",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyMetricsSection(onFetch: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.CloudOff,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                "No data synced yet",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = onFetch) {
                Text("Fetch Data")
            }
        }
    }
}
