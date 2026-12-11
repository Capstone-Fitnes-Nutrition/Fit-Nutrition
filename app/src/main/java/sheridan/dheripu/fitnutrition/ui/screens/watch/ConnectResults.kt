package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GetApp
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material.icons.filled.WatchOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.ConnectFailure
import sheridan.dheripu.fitnutrition.model.health.ConnectOutcome
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.model.health.WatchBrand
import sheridan.dheripu.fitnutrition.ui.screens.HealthText

/** The words and buttons for each way a connection can fail. */
private data class FailureCopy(
    val icon: ImageVector,
    val title: String,
    val body: String,
    val retry: String,
    val dismiss: String
)

private fun copyFor(reason: ConnectFailure): FailureCopy = when (reason) {
    ConnectFailure.ACCESS_DENIED -> FailureCopy(
        Icons.Default.Block,
        "Couldn't connect your watch",
        "Health Connect access wasn't allowed. FitNutrition needs it to read your watch's " +
            "steps, heart rate and sleep.",
        "Try again",
        "Not now"
    )
    ConnectFailure.NO_HEALTH_CONNECT -> FailureCopy(
        Icons.Default.GetApp,
        "Health Connect isn't on this phone",
        "Your watch's data reaches FitNutrition through Health Connect. Install it from " +
            "Google Play, then try again.",
        "Get Health Connect",
        "Not now"
    )
    ConnectFailure.READ_FAILED -> FailureCopy(
        Icons.Default.SyncProblem,
        "Your watch isn't responding",
        "FitNutrition couldn't read your data from Health Connect. Open your watch's app " +
            "so it syncs, then try again.",
        "Try again",
        "Not now"
    )
    ConnectFailure.NO_WATCH_DATA -> FailureCopy(
        Icons.Default.WatchOff,
        "Connected, but no watch found",
        "Health Connect is linked, but no watch has sent it data today. Your watch's app " +
            "needs to share with Health Connect first. We'll show you where to tap.",
        "Check again",
        "Finish for now"
    )
}

@Composable
internal fun FailedResult(
    failure: ConnectOutcome.Failed,
    demoMode: Boolean,
    actions: ConnectFlowActions
) {
    val copy = copyFor(failure.reason)
    ResultBadge(copy.icon, MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)
    FlowTitle(copy.title, copy.body, centered = true)
    if (demoMode) {
        Text(
            "Simulated failure, demo mode",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
    if (failure.reason == ConnectFailure.NO_HEALTH_CONNECT) {
        PrimaryAction(copy.retry) { actions.onRetry(failure) }
    } else {
        // after two refusals Android stops showing the request, so the walkthrough is the
        // dependable route; a plain retry stays for anyone who already fixed it
        PrimaryAction("Show me how") { actions.onStep(ConnectStep.GUIDE) }
        SecondaryAction(copy.retry) { actions.onRetry(failure) }
    }
    TextButton(onClick = actions.onClose, modifier = Modifier.fillMaxWidth()) {
        Text(copy.dismiss)
    }
}

/** Pick a watch, see the three steps that make its app share with Health Connect. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WatchHelp() {
    var brand by rememberSaveable { mutableStateOf(WatchBrand.FITBIT) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WatchBrand.entries.forEach { option ->
            FilterChip(
                selected = option == brand,
                onClick = { brand = option },
                label = { Text(option.displayName) }
            )
        }
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            brand.shareSteps.forEachIndexed { index, step ->
                Text("${index + 1}. $step", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

@Composable
internal fun ConnectedResult(data: ConnectFlowData, actions: ConnectFlowActions) {
    val watch = data.sources.firstOrNull { it.deviceKind == SourceDeviceKind.WATCH }
        ?: data.sources.firstOrNull()
    val name = watch?.deviceName ?: watch?.appName ?: "Your watch"
    ResultBadge(Icons.Default.Check, MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.onPrimary)
    FlowTitle(
        "$name connected",
        when {
            data.demoMode -> "Simulated in demo mode. No real watch is involved."
            watch != null -> "Data comes from ${watch.appName} through Health Connect."
            else -> "Connected through Health Connect."
        },
        centered = true
    )
    TodayStrip(data.metrics)
    PrimaryAction("Done", actions.onClose)
    SecondaryAction("View data provider", actions.onViewProvider)
}

/** Big round icon that pops in. */
@Composable
private fun ResultBadge(icon: ImageVector, color: Color, onColor: Color) {
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
    }
    Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = CircleShape,
            color = color,
            modifier = Modifier.size(112.dp).graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = onColor, modifier = Modifier.size(60.dp))
            }
        }
    }
}

@Composable
private fun TodayStrip(metrics: HealthMetrics?) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Steps", metrics?.steps?.let(HealthText::count) ?: "--", Modifier.weight(1f))
        StatTile(
            "Resting HR",
            metrics?.heartRate?.takeIf { it > 0 }?.toString() ?: "--",
            Modifier.weight(1f)
        )
        StatTile("Sleep", HealthText.sleep(metrics?.sleepMinutes ?: 0), Modifier.weight(1f))
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        }
    }
}
