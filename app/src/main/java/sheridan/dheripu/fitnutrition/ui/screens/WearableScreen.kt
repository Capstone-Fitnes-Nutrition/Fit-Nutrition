package sheridan.dheripu.fitnutrition.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import sheridan.dheripu.fitnutrition.BuildConfig
import sheridan.dheripu.fitnutrition.data.HealthViewModel
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.ConnectFailure
import sheridan.dheripu.fitnutrition.model.health.ConnectOutcome
import sheridan.dheripu.fitnutrition.model.health.ConnectOutcomes
import sheridan.dheripu.fitnutrition.model.health.DataSourceLine
import sheridan.dheripu.fitnutrition.model.health.DeviceOverview
import sheridan.dheripu.fitnutrition.model.health.ForcedOutcome
import sheridan.dheripu.fitnutrition.model.health.HealthAlert
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.model.health.WatchBrand
import sheridan.dheripu.fitnutrition.ui.screens.watch.ConnectFlowActions
import sheridan.dheripu.fitnutrition.ui.screens.watch.ConnectFlowData
import sheridan.dheripu.fitnutrition.ui.screens.watch.ConnectFlowPosition
import sheridan.dheripu.fitnutrition.ui.screens.watch.ConnectStep
import sheridan.dheripu.fitnutrition.ui.screens.watch.ConnectWatchFlow
import sheridan.dheripu.fitnutrition.ui.screens.watch.DevPanelChip
import sheridan.dheripu.fitnutrition.ui.screens.watch.DevPanelSheet
import sheridan.dheripu.fitnutrition.ui.screens.watch.DevicesSection
import sheridan.dheripu.fitnutrition.ui.screens.watch.WalkthroughActions
import sheridan.dheripu.fitnutrition.ui.screens.watch.WalkthroughStep

/**
 * The Health tab. For the user it is one card (connect, or the connected watch) and a line
 * saying where the data comes from; the demo tools sit in a debug-only dev panel.
 */
@Composable
fun WearableScreen(padding: Modifier = Modifier) {
    val viewModel: HealthViewModel = viewModel()
    val context = LocalContext.current

    var flowStep by rememberSaveable { mutableStateOf<ConnectStep?>(null) }
    var guideStep by rememberSaveable { mutableStateOf(WalkthroughStep.WATCH_APP) }
    var brand by rememberSaveable { mutableStateOf(WatchBrand.FITBIT) }
    var failure by rememberSaveable { mutableStateOf<ConnectFailure?>(null) }
    var deniedBefore by rememberSaveable { mutableStateOf(false) }
    var forced by rememberSaveable { mutableStateOf(ForcedOutcome.AS_IT_HAPPENS) }
    // the walkthrough step to show when the user comes back from another app
    var resumeAt by rememberSaveable { mutableStateOf<WalkthroughStep?>(null) }
    var showProvider by rememberSaveable { mutableStateOf(false) }
    var showDevPanel by rememberSaveable { mutableStateOf(false) }

    val isAuthenticated by viewModel.isAuthenticated.collectAsStateWithLifecycle()
    val hasAccess by viewModel.hasAccess.collectAsStateWithLifecycle()
    val healthMetrics by viewModel.healthMetrics.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val useMockData by viewModel.useMockData.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val weeklyMetrics by viewModel.weeklyMetrics.collectAsStateWithLifecycle()
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val devices by viewModel.devices.collectAsStateWithLifecycle()
    val devPanel by viewModel.devPanel.collectAsStateWithLifecycle()
    val devMessage by viewModel.devMessage.collectAsStateWithLifecycle()

    // this also syncs if we're already connected
    LaunchedEffect(Unit) { viewModel.checkAuthentication() }

    fun showOutcome(outcome: ConnectOutcome) {
        failure = (outcome as? ConnectOutcome.Failed)?.reason
        // a forced outcome is for one run; a retry goes the real way
        forced = ForcedOutcome.AS_IT_HAPPENS
        flowStep = ConnectStep.RESULT
    }

    fun openWalkthrough(at: WalkthroughStep) {
        guideStep = at
        flowStep = ConnectStep.WALKTHROUGH
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        // sample data needs no grant, so only a real read cares what came back
        if (!useMockData) viewModel.onPermissionResult(granted)
        val denied = ConnectOutcomes.afterPermission(granted.size)
        if (denied != null && !useMockData) showOutcome(denied)
        else openWalkthrough(WalkthroughStep.CHECKING)
    }

    fun startConnect(replay: Boolean = false) {
        failure = null
        deniedBefore = false
        forced = viewModel.takeForcedOutcome()
        val missing = !useMockData && !viewModel.isHealthConnectInstalled
        when {
            forced == ForcedOutcome.NO_HEALTH_CONNECT || (missing && forced.failure == null) ->
                showOutcome(ConnectOutcome.Failed(ConnectFailure.NO_HEALTH_CONNECT))
            // already allowed: nothing to walk through, read straight away
            !replay && hasAccess && forced == ForcedOutcome.AS_IT_HAPPENS ->
                flowStep = ConnectStep.SYNC
            else -> openWalkthrough(WalkthroughStep.WATCH_APP)
        }
    }

    // Step 2's button: ask Health Connect, or open FitNutrition's page there after a refusal.
    fun allowAccess() {
        when {
            forced == ForcedOutcome.DENIED ->
                showOutcome(ConnectOutcome.Failed(ConnectFailure.ACCESS_DENIED))
            !viewModel.isHealthConnectInstalled -> openWalkthrough(WalkthroughStep.CHECKING)
            deniedBefore -> {
                resumeAt = WalkthroughStep.CHECKING
                openHealthConnectAccess(context)
            }
            else -> permissionLauncher.launch(viewModel.healthConnectPermissions)
        }
    }

    fun walkthroughAction() {
        when (guideStep) {
            WalkthroughStep.WATCH_APP -> {
                resumeAt = WalkthroughStep.ALLOW_ACCESS
                openWatchApp(context, brand)
            }
            WalkthroughStep.ALLOW_ACCESS -> allowAccess()
            WalkthroughStep.CHECKING -> flowStep = ConnectStep.SYNC
        }
    }

    fun skipStep() {
        when (guideStep) {
            WalkthroughStep.WATCH_APP -> guideStep = WalkthroughStep.ALLOW_ACCESS
            WalkthroughStep.ALLOW_ACCESS -> if (forced == ForcedOutcome.DENIED) {
                showOutcome(ConnectOutcome.Failed(ConnectFailure.ACCESS_DENIED))
            } else {
                guideStep = WalkthroughStep.CHECKING
            }
            WalkthroughStep.CHECKING -> flowStep = ConnectStep.SYNC
        }
    }

    fun backStep() {
        when (guideStep) {
            WalkthroughStep.WATCH_APP -> flowStep = null
            WalkthroughStep.ALLOW_ACCESS -> guideStep = WalkthroughStep.WATCH_APP
            WalkthroughStep.CHECKING -> guideStep = WalkthroughStep.ALLOW_ACCESS
        }
    }

    fun fix(failed: ConnectOutcome.Failed) {
        when (failed.reason) {
            ConnectFailure.ACCESS_DENIED -> {
                deniedBefore = true
                openWalkthrough(WalkthroughStep.ALLOW_ACCESS)
            }
            ConnectFailure.NO_WATCH_DATA -> openWalkthrough(WalkthroughStep.WATCH_APP)
            ConnectFailure.READ_FAILED -> flowStep = ConnectStep.SYNC
            ConnectFailure.NO_HEALTH_CONNECT -> openPlayListing(context, HEALTH_CONNECT_PACKAGE)
        }
    }

    // back from the watch's app or Health Connect: carry on without another tap
    val onReturn by rememberUpdatedState {
        val next = resumeAt
        if (next != null && flowStep == ConnectStep.WALKTHROUGH) openWalkthrough(next)
        resumeAt = null
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) onReturn()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // step 3 starts the check by itself
    LaunchedEffect(flowStep, guideStep) {
        if (flowStep == ConnectStep.WALKTHROUGH && guideStep == WalkthroughStep.CHECKING) {
            delay(CHECKING_PAUSE_MILLIS)
            flowStep = ConnectStep.SYNC
        }
    }

    val simulated = DataSourceLine.isSimulated(useMockData, sources)
    val sourceLine = DataSourceLine.text(useMockData, sources)
    val syncState = if (isAuthenticated) {
        WatchSyncState.Connected(
            watchName = (sources.firstOrNull { it.deviceKind != SourceDeviceKind.PHONE }
                ?.let { it.deviceName ?: it.appName } ?: "Your watch")
                // the devices list below names the rest
                .let { name ->
                    if (devices.hasMultipleDevices) "${devices.devices.size} devices" else name
                },
            sources = sources,
            lastSync = healthMetrics?.lastSyncTime.orEmpty(),
            sampleData = simulated,
            syncing = isLoading
        )
    } else {
        WatchSyncState.NotConnected(available = viewModel.isHealthConnectInstalled)
    }

    Box(modifier = padding.fillMaxSize()) {
        val step = flowStep
        when {
            step != null -> ConnectWatchFlow(
                position = ConnectFlowPosition(
                    step = step,
                    walkthrough = guideStep,
                    brand = brand,
                    outcome = failure?.let { ConnectOutcome.Failed(it) }
                        ?: ConnectOutcome.Connected,
                    deniedBefore = deniedBefore,
                    forced = forced
                ),
                data = ConnectFlowData(
                    sampleData = simulated,
                    isLoading = isLoading,
                    readFailed = errorMessage != null,
                    hasAccess = hasAccess,
                    sources = sources,
                    metrics = healthMetrics,
                    alerts = alerts,
                    sourceLine = sourceLine
                ),
                actions = ConnectFlowActions(
                    walkthrough = WalkthroughActions(
                        onBrand = { brand = it },
                        onAction = { walkthroughAction() },
                        onBack = { backStep() },
                        onSkip = { skipStep() }
                    ),
                    onStartSync = { viewModel.reconnect() },
                    onOutcome = { showOutcome(it) },
                    onFix = { fix(it) },
                    onClose = { flowStep = null },
                    onViewProvider = {
                        flowStep = null
                        showProvider = true
                    }
                )
            )
            showProvider -> DataProviderScreen(
                state = syncState,
                devices = devices,
                metrics = healthMetrics,
                onBack = { showProvider = false },
                onSync = { if (isAuthenticated) viewModel.fetchHealthMetrics() else startConnect() },
                onOpenHealthConnect = { openHealthConnect(context) }
            )
            else -> HealthHome(
                state = syncState,
                content = HealthHomeContent(
                    sourceLine = sourceLine,
                    simulated = simulated,
                    devices = devices,
                    errorMessage = errorMessage,
                    alerts = alerts,
                    metrics = healthMetrics,
                    week = weeklyMetrics,
                    isLoading = isLoading
                ),
                onConnect = { startConnect() },
                onSync = { viewModel.fetchHealthMetrics() },
                onShowProvider = { showProvider = true },
                onChangePriority = { openHealthConnect(context) },
                onDisconnect = { viewModel.logout() },
                onDismissError = { viewModel.clearError() }
            )
        }

        // debug builds only: release builds never show the dev tools.
        // Reason: top right sits beside the title, so it never covers a metric card.
        if (BuildConfig.DEBUG && flowStep == null && !showProvider) {
            DevPanelChip(
                onClick = { showDevPanel = true },
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
            )
        }
        if (BuildConfig.DEBUG && showDevPanel) {
            DevPanelSheet(
                sampleData = useMockData,
                state = devPanel,
                message = devMessage,
                onSampleData = { viewModel.setUseMockData(it) },
                onWatch = { viewModel.setSimulatedWatch(it) },
                onSecondDevice = { viewModel.setSecondDevice(it) },
                onScenario = { viewModel.setScenario(it) },
                onOutcome = { viewModel.setForcedOutcome(it) },
                onRevoke = { viewModel.revokeAccess() },
                onClear = { viewModel.clearDemoData() },
                onReplay = {
                    showDevPanel = false
                    showProvider = false
                    startConnect(replay = true)
                },
                onDismiss = { showDevPanel = false }
            )
        }
    }
}

/** What the Health tab shows below the watch card. */
private data class HealthHomeContent(
    val sourceLine: String,
    val simulated: Boolean,
    val devices: DeviceOverview,
    val errorMessage: String?,
    val alerts: List<HealthAlert>,
    val metrics: HealthMetrics?,
    val week: List<HealthMetrics>,
    val isLoading: Boolean
)

@Composable
private fun HealthHome(
    state: WatchSyncState,
    content: HealthHomeContent,
    onConnect: () -> Unit,
    onSync: () -> Unit,
    onShowProvider: () -> Unit,
    onChangePriority: () -> Unit,
    onDisconnect: () -> Unit,
    onDismissError: () -> Unit
) {
    val connected = state is WatchSyncState.Connected
    Column(
        modifier = Modifier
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
        WatchSyncCard(state, onConnect, onSync, onShowProvider, onDisconnect)
        if (!connected) return@Column
        SourceLineRow(content.sourceLine, content.simulated, onShowProvider)
        DevicesSection(content.devices, onChangePriority)
        content.errorMessage?.let { ErrorCard(it, onDismissError) }
        if (content.alerts.isNotEmpty()) HealthAlertsSection(content.alerts)
        when {
            content.isLoading -> LoadingSection()
            content.metrics != null -> HealthMetricsSection(metrics = content.metrics)
            else -> EmptyMetricsSection(onFetch = onSync)
        }
        WeeklyTrendsSection(content.week)
    }
}

@Composable
private fun ErrorCard(error: String, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Dismiss",
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}

private fun openPlayListing(context: Context, packageName: String) {
    val listing = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(listing) }.isFailure) {
        Toast.makeText(context, "Google Play isn't available.", Toast.LENGTH_SHORT).show()
    }
}

private const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"
private const val CHECKING_PAUSE_MILLIS = 1_200L

/**
 * Opens the chosen watch's own app, where its Health Connect switch is. Not installed: its
 * Play listing. No single app (another watch): Health Connect itself.
 */
private fun openWatchApp(context: Context, brand: WatchBrand) {
    val pkg = brand.packageName ?: return openHealthConnect(context)
    val launch = context.packageManager.getLaunchIntentForPackage(pkg)
    if (launch != null) context.startActivity(launch) else openPlayListing(context, pkg)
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
