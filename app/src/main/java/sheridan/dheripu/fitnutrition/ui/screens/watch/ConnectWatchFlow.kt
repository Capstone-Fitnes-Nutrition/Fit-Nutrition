package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.ConnectFailure
import sheridan.dheripu.fitnutrition.model.health.ConnectOutcome
import sheridan.dheripu.fitnutrition.model.health.ConnectOutcomes
import sheridan.dheripu.fitnutrition.model.health.DemoScenario
import sheridan.dheripu.fitnutrition.model.health.WatchSource

/** The flow's pages. Regular mode starts at [PAIRING], right after Health Connect closes. */
enum class ConnectStep { DEMO_SETUP, PAIRING, RESULT, GUIDE }

private const val PAIRING_MIN_MILLIS = 3_000L

/** What the flow reads from the Health view model. */
data class ConnectFlowData(
    val demoMode: Boolean,
    val isLoading: Boolean,
    val readFailed: Boolean,
    val hasAccess: Boolean,
    /** Button that opens the watch's app in the walkthrough, such as "Open Demo Watch Sync". */
    val watchAppLabel: String,
    val sources: List<WatchSource>,
    val metrics: HealthMetrics?
)

/** Everything the flow can ask the screen to do. */
class ConnectFlowActions(
    val onStep: (ConnectStep) -> Unit,
    val onScenario: (DemoScenario) -> Unit,
    val onStartSync: () -> Unit,
    val onOutcome: (ConnectOutcome) -> Unit,
    val onRetry: (ConnectOutcome.Failed) -> Unit,
    val onClose: () -> Unit,
    val onViewProvider: () -> Unit,
    val onOpenHealthConnect: () -> Unit,
    /** Opens the other app for a walkthrough; the screen checks again when the user returns. */
    val onGuideAction: (WatchGuide) -> Unit
)

/**
 * Full-screen part of connecting a watch: the demo scenario picker, the "connecting to your
 * watch data provider" animation, and the connected or failed result.
 */
@Composable
fun ConnectWatchFlow(
    step: ConnectStep,
    scenario: DemoScenario,
    outcome: ConnectOutcome?,
    data: ConnectFlowData,
    actions: ConnectFlowActions,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = step != ConnectStep.PAIRING) { actions.onClose() }
    PairingEffect(step, scenario, data, actions)

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text(
                text = if (data.demoMode) "Connect your watch · demo mode" else "Connect your watch",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            if (step != ConnectStep.PAIRING) {
                IconButton(onClick = actions.onClose) { Icon(Icons.Default.Close, "Close") }
            }
        }
        AnimatedContent(
            targetState = step to outcome,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "connectStep",
            modifier = Modifier.weight(1f)
        ) { (shown, result) ->
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Spacer(Modifier.height(8.dp))
                when (shown) {
                    ConnectStep.DEMO_SETUP -> DemoSetup(scenario, actions)
                    ConnectStep.PAIRING -> PairingStep()
                    ConnectStep.GUIDE -> {
                        val guide = guideFor(result)
                        WatchGuideStep(
                            guide = guide,
                            actionLabel = if (guide == WatchGuide.ALLOW_ACCESS) {
                                "Open Health Connect"
                            } else {
                                data.watchAppLabel
                            },
                            onAction = { actions.onGuideAction(guide) },
                            onCheckAgain = {
                                actions.onRetry(
                                    result as? ConnectOutcome.Failed
                                        ?: ConnectOutcome.Failed(ConnectFailure.NO_WATCH_DATA)
                                )
                            }
                        )
                    }
                    ConnectStep.RESULT -> when (result) {
                        is ConnectOutcome.Failed -> FailedResult(result, data.demoMode, actions)
                        else -> ConnectedResult(data, actions)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * Plays the connecting animation for a beat, then settles the outcome: from the scenario in
 * demo mode, from what the sync actually found otherwise.
 */
@Composable
private fun PairingEffect(
    step: ConnectStep,
    scenario: DemoScenario,
    data: ConnectFlowData,
    actions: ConnectFlowActions
) {
    val latest by rememberUpdatedState(data)
    LaunchedEffect(step) {
        if (step != ConnectStep.PAIRING) return@LaunchedEffect
        val demo = latest.demoMode
        // a failing demo never touches data, so the watch stays disconnected afterwards
        if (!demo || scenario.outcome == ConnectOutcome.Connected) actions.onStartSync()
        delay(PAIRING_MIN_MILLIS)
        snapshotFlow { latest.isLoading }.first { !it }
        val result = if (demo) {
            scenario.outcome
        } else {
            ConnectOutcomes.afterSync(latest.readFailed, latest.sources.size, latest.hasAccess)
        }
        actions.onOutcome(result)
    }
}

/** Access problems get the Health Connect walkthrough; everything else, the watch app one. */
internal fun guideFor(outcome: ConnectOutcome?): WatchGuide =
    if ((outcome as? ConnectOutcome.Failed)?.reason == ConnectFailure.ACCESS_DENIED) {
        WatchGuide.ALLOW_ACCESS
    } else {
        WatchGuide.SHARE_WATCH
    }

@Composable
internal fun FlowTitle(title: String, body: String, centered: Boolean = false) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Text(
        title,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
        textAlign = align,
        modifier = Modifier.fillMaxWidth()
    )
    Text(
        body,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
internal fun PrimaryAction(text: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun SecondaryAction(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun DemoSetup(scenario: DemoScenario, actions: ConnectFlowActions) {
    FlowTitle(
        "Simulate a watch",
        "Demo mode stands in for a real watch. Pick what should happen, and the app plays " +
            "the same screens a user would see."
    )
    DemoScenario.entries.forEach { option ->
        ScenarioTile(option, option == scenario) { actions.onScenario(option) }
    }
    PrimaryAction("Start simulated connection") { actions.onStep(ConnectStep.PAIRING) }
}

@Composable
private fun ScenarioTile(option: DemoScenario, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = null)
            Column(Modifier.padding(start = 12.dp)) {
                Text(option.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    option.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PairingStep() {
    val message by produceState(PAIRING_MESSAGES.first()) {
        PAIRING_MESSAGES.forEach { value = it; delay(PAIRING_MIN_MILLIS / PAIRING_MESSAGES.size) }
    }
    Spacer(Modifier.height(32.dp))
    PairingAnimation(active = true)
    Spacer(Modifier.height(16.dp))
    FlowTitle("Connecting to your watch data provider", message, centered = true)
    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
}

private val PAIRING_MESSAGES = listOf(
    "Finding Health Connect…",
    "Checking FitNutrition's access…",
    "Reading today's steps, heart rate and sleep…"
)
