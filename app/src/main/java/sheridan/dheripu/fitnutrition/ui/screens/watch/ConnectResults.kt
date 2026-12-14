package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.ConnectFailure
import sheridan.dheripu.fitnutrition.model.health.ConnectOutcome
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.ui.screens.SourceLineRow
import sheridan.dheripu.fitnutrition.ui.screens.HealthText

/** The words and buttons for each way a connection can fail. */
private data class FailureCopy(
    val icon: ImageVector,
    val title: String,
    val body: String,
    val fix: String
)

private fun copyFor(reason: ConnectFailure): FailureCopy = when (reason) {
    ConnectFailure.ACCESS_DENIED -> FailureCopy(
        Icons.Default.Block,
        "Couldn't connect your watch",
        "Health Connect didn't allow FitNutrition to read your steps, heart rate and sleep.",
        "Show me how"
    )
    ConnectFailure.NO_HEALTH_CONNECT -> FailureCopy(
        Icons.Default.GetApp,
        "Health Connect isn't on this phone",
        "Your watch's data reaches FitNutrition through Health Connect, so install it first.",
        "Get Health Connect"
    )
    ConnectFailure.READ_FAILED -> FailureCopy(
        Icons.Default.SyncProblem,
        "Your watch isn't responding",
        "Health Connect didn't answer, so open your watch's app to let it sync and try again.",
        "Try again"
    )
    ConnectFailure.NO_WATCH_DATA -> FailureCopy(
        Icons.Default.WatchOff,
        "Connected, but no watch found",
        "Health Connect is linked, but your watch's app hasn't shared anything with it today.",
        "Show me how"
    )
}

/** One sentence on what went wrong and one button that fixes it. */
@Composable
internal fun FailedResult(failure: ConnectOutcome.Failed, actions: ConnectFlowActions) {
    val copy = copyFor(failure.reason)
    ResultBadge(copy.icon, MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)
    FlowTitle(copy.title, copy.body, centered = true)
    PrimaryAction(copy.fix) { actions.onFix(failure) }
    TextButton(onClick = actions.onClose, modifier = Modifier.fillMaxWidth()) {
        Text("Not now")
    }
}

@Composable
internal fun ConnectedResult(data: ConnectFlowData, actions: ConnectFlowActions) {
    val watch = data.sources.firstOrNull { it.deviceKind == SourceDeviceKind.WATCH }
        ?: data.sources.firstOrNull()
    val name = watch?.deviceName ?: watch?.appName ?: "Your watch"
    ResultBadge(Icons.Default.Check, MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.onPrimary)
    FlowTitle("$name connected", "Here is today so far.", centered = true)
    TodayStrip(data.metrics)
    SourceLineRow(data.sourceLine, data.sampleData, actions.onViewProvider)
    PrimaryAction("Done", actions.onClose)
    TextButton(onClick = actions.onViewProvider, modifier = Modifier.fillMaxWidth()) {
        Text("View data provider")
    }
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
