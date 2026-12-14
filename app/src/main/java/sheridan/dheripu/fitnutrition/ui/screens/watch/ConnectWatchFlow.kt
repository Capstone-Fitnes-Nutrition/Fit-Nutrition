package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.ConnectOutcome
import sheridan.dheripu.fitnutrition.model.health.ConnectOutcomes
import sheridan.dheripu.fitnutrition.model.health.ForcedOutcome
import sheridan.dheripu.fitnutrition.model.health.HealthAlert
import sheridan.dheripu.fitnutrition.model.health.WatchBrand
import sheridan.dheripu.fitnutrition.model.health.WatchSource

/** The flow's pages: the walkthrough, reading the data, and how it ended. */
enum class ConnectStep { WALKTHROUGH, SYNC, RESULT }

/** What the flow reads from the Health view model. */
data class ConnectFlowData(
    val sampleData: Boolean,
    val isLoading: Boolean,
    val readFailed: Boolean,
    val hasAccess: Boolean,
    val sources: List<WatchSource>,
    val metrics: HealthMetrics?,
    val alerts: List<HealthAlert>,
    val sourceLine: String
)

/** Where the flow is, kept by the screen so it survives leaving for another app. */
data class ConnectFlowPosition(
    val step: ConnectStep,
    val walkthrough: WalkthroughStep,
    val brand: WatchBrand,
    val outcome: ConnectOutcome,
    /** Set after a refusal: Android may not show the request again, so step 2 differs. */
    val deniedBefore: Boolean,
    /** Forced from the dev panel for this run, or [ForcedOutcome.AS_IT_HAPPENS]. */
    val forced: ForcedOutcome
)

/** Everything the flow can ask the screen to do. */
class ConnectFlowActions(
    val walkthrough: WalkthroughActions,
    val onStartSync: () -> Unit,
    val onOutcome: (ConnectOutcome) -> Unit,
    val onFix: (ConnectOutcome.Failed) -> Unit,
    val onClose: () -> Unit,
    val onViewProvider: () -> Unit
)

/** Full-screen part of connecting a watch: walkthrough, pull-and-digest, then the result. */
@Composable
fun ConnectWatchFlow(
    position: ConnectFlowPosition,
    data: ConnectFlowData,
    actions: ConnectFlowActions,
    modifier: Modifier = Modifier
) {
    // not keyed on the step: the sync page keeps its last beat while it fades out
    var phase by remember { mutableStateOf(DigestPhase.CHAIN) }
    var skipped by remember { mutableStateOf(false) }
    BackHandler(enabled = position.step != ConnectStep.SYNC) {
        if (position.step == ConnectStep.WALKTHROUGH) actions.walkthrough.onBack()
        else actions.onClose()
    }
    SyncEffect(position, data, actions, {
        if (it == DigestPhase.CHAIN) skipped = false
        phase = it
    }, { skipped })

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Text(
                "Connect your watch",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            if (position.step != ConnectStep.SYNC) {
                IconButton(onClick = actions.onClose) { Icon(Icons.Default.Close, "Close") }
            }
        }
        AnimatedContent(
            targetState = position.step,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "connectStep",
            modifier = Modifier.weight(1f)
        ) { shown ->
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Spacer(Modifier.height(8.dp))
                when (shown) {
                    ConnectStep.WALKTHROUGH -> Walkthrough(
                        position.walkthrough,
                        position.brand,
                        position.deniedBefore,
                        actions.walkthrough
                    )
                    ConnectStep.SYNC ->
                        PullAndDigest(phase, data.metrics, data.alerts) { skipped = true }
                    ConnectStep.RESULT -> when (val result = position.outcome) {
                        is ConnectOutcome.Failed -> FailedResult(result, actions)
                        ConnectOutcome.Connected -> ConnectedResult(data, actions)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * Runs the read behind [PullAndDigest] and settles the outcome from what it actually found,
 * unless the dev panel forced one. Each beat waits its time or until the user skips, but the
 * outcome always waits for the read itself.
 */
@Composable
private fun SyncEffect(
    position: ConnectFlowPosition,
    data: ConnectFlowData,
    actions: ConnectFlowActions,
    onPhase: (DigestPhase) -> Unit,
    skipped: () -> Boolean
) {
    val latest by rememberUpdatedState(data)
    LaunchedEffect(position.step) {
        if (position.step != ConnectStep.SYNC) return@LaunchedEffect
        val forced = position.forced
        onPhase(DigestPhase.CHAIN)
        // a forced read failure never touches data, so the watch stays disconnected
        if (!forced.failsTheRead) actions.onStartSync()
        // the read has to start before "loading" means anything
        delay(READ_START_MILLIS)
        beat(CHAIN_MILLIS - READ_START_MILLIS, skipped)
        snapshotFlow { latest.isLoading }.first { !it }
        val natural = ConnectOutcomes.afterSync(
            latest.readFailed,
            latest.sources.size,
            latest.hasAccess || latest.sampleData
        )
        val outcome = forced.resolve(natural)
        if (outcome is ConnectOutcome.Failed) {
            actions.onOutcome(outcome)
            return@LaunchedEffect
        }
        onPhase(DigestPhase.DIGEST)
        beat(DIGEST_MILLIS, skipped)
        onPhase(DigestPhase.HAND_OFF)
        beat(HAND_OFF_MILLIS, skipped)
        actions.onOutcome(outcome)
    }
}

/** Waits [millis], or less once [skipped] turns true. */
private suspend fun beat(millis: Long, skipped: () -> Boolean) {
    withTimeoutOrNull(millis) { snapshotFlow { skipped() }.first { it } }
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

private const val READ_START_MILLIS = 500L
private const val CHAIN_MILLIS = 1_200L
private const val DIGEST_MILLIS = 1_300L
private const val HAND_OFF_MILLIS = 1_100L
