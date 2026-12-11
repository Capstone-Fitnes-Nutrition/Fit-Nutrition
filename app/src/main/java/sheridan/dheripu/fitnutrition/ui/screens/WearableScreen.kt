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
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import sheridan.dheripu.fitnutrition.model.health.ConnectFailure
import sheridan.dheripu.fitnutrition.model.health.ConnectOutcome
import sheridan.dheripu.fitnutrition.model.health.ConnectOutcomes
import sheridan.dheripu.fitnutrition.model.health.DemoScenario
import sheridan.dheripu.fitnutrition.ui.screens.watch.ConnectFlowActions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.ui.screens.watch.ConnectFlowData
import sheridan.dheripu.fitnutrition.ui.screens.watch.ConnectStep
import sheridan.dheripu.fitnutrition.ui.screens.watch.ConnectWatchFlow
import sheridan.dheripu.fitnutrition.ui.screens.watch.WatchGuide
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import androidx.lifecycle.viewmodel.compose.viewModel
import sheridan.dheripu.fitnutrition.data.HealthViewModel

@Composable
fun WearableScreen(padding: Modifier = Modifier) {
    val viewModel: HealthViewModel = viewModel()

    val context = LocalContext.current
    var flowStep by rememberSaveable { mutableStateOf<ConnectStep?>(null) }
    var failure by rememberSaveable { mutableStateOf<ConnectFailure?>(null) }
    var scenario by rememberSaveable { mutableStateOf(DemoScenario.CONNECTS) }
    var showProvider by rememberSaveable { mutableStateOf(false) }
    // set when a walkthrough sends the user to another app, so we check again on their return
    var awaitingReturn by rememberSaveable { mutableStateOf(false) }
    val watchApp = remember { installedWatchApp(context) }

    fun showOutcome(outcome: ConnectOutcome) {
        failure = (outcome as? ConnectOutcome.Failed)?.reason
        flowStep = ConnectStep.RESULT
    }

    // opens the Health Connect permission screen and gives back what was granted
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        viewModel.onPermissionResult(granted)
        val denied = ConnectOutcomes.afterPermission(granted.size)
        if (denied != null) showOutcome(denied) else flowStep = ConnectStep.PAIRING
    }

    val isAuthenticated by viewModel.isAuthenticated.collectAsStateWithLifecycle()
    val hasAccess by viewModel.hasAccess.collectAsStateWithLifecycle()
    val healthMetrics by viewModel.healthMetrics.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val useMockData by viewModel.useMockData.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val weeklyMetrics by viewModel.weeklyMetrics.collectAsStateWithLifecycle()
    val sources by viewModel.sources.collectAsStateWithLifecycle()

    // this also syncs if we're already connected
    LaunchedEffect(Unit) { viewModel.checkAuthentication() }

    // Regular mode goes straight to Health Connect: allowing access there is the one real
    // step. Demo mode first asks which scenario to simulate.
    fun startConnect() {
        failure = null
        when {
            useMockData -> flowStep = ConnectStep.DEMO_SETUP
            !viewModel.isHealthSourceConfigured ->
                showOutcome(ConnectOutcome.Failed(ConnectFailure.NO_HEALTH_CONNECT))
            hasAccess -> flowStep = ConnectStep.PAIRING
            else -> permissionLauncher.launch(viewModel.requiredPermissions)
        }
    }

    fun retry(failed: ConnectOutcome.Failed) {
        when {
            // demo: back to the picker, so a failure can be followed by a success
            useMockData -> flowStep = ConnectStep.DEMO_SETUP
            // back from Health Connect settings: the pairing step re-reads access itself
            failed.reason == ConnectFailure.ACCESS_DENIED && flowStep == ConnectStep.GUIDE ->
                flowStep = ConnectStep.PAIRING
            failed.reason == ConnectFailure.ACCESS_DENIED ->
                permissionLauncher.launch(viewModel.requiredPermissions)
            failed.reason == ConnectFailure.NO_HEALTH_CONNECT -> openHealthConnectListing(context)
            else -> flowStep = ConnectStep.PAIRING
        }
    }

    fun openForGuide(guide: WatchGuide) {
        awaitingReturn = true
        when {
            guide == WatchGuide.ALLOW_ACCESS -> openHealthConnectAccess(context)
            watchApp != null -> context.startActivity(watchApp.second)
            else -> openHealthConnect(context)
        }
    }

    val onReturn by rememberUpdatedState {
        if (awaitingReturn && flowStep == ConnectStep.GUIDE) {
            awaitingReturn = false
            failure?.let { retry(ConnectOutcome.Failed(it)) }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) onReturn()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val syncState = if (isAuthenticated) {
        WatchSyncState.Connected(
            watchName = sources.firstOrNull { it.deviceKind == SourceDeviceKind.WATCH }
                ?.deviceName ?: "Your watch",
            sources = sources,
            lastSync = healthMetrics?.lastSyncTime.orEmpty(),
            sampleData = useMockData,
            syncing = isLoading
        )
    } else {
        WatchSyncState.NotConnected(
            available = viewModel.isHealthSourceConfigured,
            demoMode = useMockData
        )
    }

    flowStep?.let { step ->
        ConnectWatchFlow(
            step = step,
            scenario = scenario,
            outcome = failure?.let { ConnectOutcome.Failed(it) } ?: ConnectOutcome.Connected,
            data = ConnectFlowData(
                demoMode = useMockData,
                isLoading = isLoading,
                readFailed = errorMessage != null,
                hasAccess = hasAccess,
                watchAppLabel = watchApp?.let { "Open ${it.first}" } ?: "Open Health Connect",
                sources = sources,
                metrics = healthMetrics
            ),
            actions = ConnectFlowActions(
                onStep = { flowStep = it },
                onScenario = { scenario = it },
                onStartSync = { viewModel.reconnect() },
                onOutcome = { showOutcome(it) },
                onRetry = { retry(it) },
                onClose = { flowStep = null },
                onViewProvider = {
                    flowStep = null
                    showProvider = true
                },
                onOpenHealthConnect = { openHealthConnect(context) },
                onGuideAction = { openForGuide(it) }
            ),
            modifier = padding
        )
        return
    }

    if (showProvider) {
        DataProviderScreen(
            state = syncState,
            metrics = healthMetrics,
            onBack = { showProvider = false },
            onSync = { if (isAuthenticated) viewModel.fetchHealthMetrics() else startConnect() },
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
        Text(
            text = "Your watch",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 4.dp)
        )

        WatchSyncCard(
            state = syncState,
            onConnect = { startConnect() },
            onSync = { viewModel.fetchHealthMetrics() },
            onShowProvider = { showProvider = true },
            onDisconnect = { viewModel.logout() }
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

        DemoModeToggle(
            enabled = useMockData,
            onToggle = { viewModel.setUseMockData(it) }
        )
    }
}

/** Health Connect's Play listing, for phones that don't have it yet. */
private fun openHealthConnectListing(context: Context) {
    val listing = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("market://details?id=$HEALTH_CONNECT_PACKAGE")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(listing) }.isFailure) {
        Toast.makeText(context, "Google Play isn't available.", Toast.LENGTH_SHORT).show()
    }
}

private const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"

/** Companion apps in the order the walkthrough prefers them; the simulated watch first. */
private val WATCH_APPS = listOf(
    "Demo Watch Sync" to "sheridan.dheripu.fitnutrition.demowearable",
    "Google Health" to "com.fitbit.FitbitMobile",
    "Pixel Watch" to "com.google.android.apps.wear.companion",
    "Samsung Health" to "com.sec.android.app.shealth",
    "Garmin Connect" to "com.garmin.android.apps.connectmobile",
    "Oura" to "com.ouraring.oura"
)

/** The first watch app installed on this phone, with the intent that opens it. */
private fun installedWatchApp(context: Context): Pair<String, Intent>? =
    WATCH_APPS.firstNotNullOfOrNull { (name, pkg) ->
        context.packageManager.getLaunchIntentForPackage(pkg)?.let { name to it }
    }

/** Opens FitNutrition's own page in Health Connect, where Allow all is. */
private fun openHealthConnectAccess(context: Context) {
    val intent = Intent("android.health.connect.action.MANAGE_HEALTH_PERMISSIONS")
        .putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
    if (runCatching { context.startActivity(intent) }.isFailure) openHealthConnect(context)
}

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
private fun DemoModeToggle(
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
                Text("Demo mode", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (enabled) {
                        "A simulated watch stands in for a real one. Connect it to pick a " +
                            "scenario, including failed connections."
                    } else {
                        "Simulate a watch, including failed connections, for demos with no " +
                            "real watch."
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
