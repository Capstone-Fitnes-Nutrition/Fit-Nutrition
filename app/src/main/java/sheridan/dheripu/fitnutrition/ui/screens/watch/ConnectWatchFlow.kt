package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.SourceDeviceKind
import sheridan.dheripu.fitnutrition.model.health.WatchBrand
import sheridan.dheripu.fitnutrition.model.health.WatchSource
import sheridan.dheripu.fitnutrition.ui.screens.HealthText

/** The walkthrough's pages, in order. */
enum class ConnectStep { CHOOSE, SHARE, ALLOW, PAIRING, DONE }

private const val PAIRING_MIN_MILLIS = 3_000L

/** Everything the walkthrough shows that comes from the Health view model. */
data class ConnectFlowData(
    val selected: WatchBrand?,
    val hasAccess: Boolean,
    val accessDenied: Boolean,
    val isLoading: Boolean,
    val sources: List<WatchSource>,
    val metrics: HealthMetrics?
)

/**
 * Full-screen "Connect your watch" walkthrough: pick the watch, have its app share with
 * Health Connect, allow FitNutrition in Health Connect (with an animated hint of what to
 * tap), then watch it connect.
 */
@Composable
fun ConnectWatchFlow(
    step: ConnectStep,
    data: ConnectFlowData,
    onStep: (ConnectStep) -> Unit,
    onSelect: (WatchBrand) -> Unit,
    onRequestAccess: () -> Unit,
    onStartSync: () -> Unit,
    onClose: () -> Unit,
    onViewProvider: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler {
        when (step) {
            ConnectStep.CHOOSE, ConnectStep.DONE -> onClose()
            ConnectStep.SHARE -> onStep(ConnectStep.CHOOSE)
            ConnectStep.ALLOW -> onStep(ConnectStep.SHARE)
            ConnectStep.PAIRING -> Unit
        }
    }
    PairingEffect(step, data.isLoading, onStartSync) { onStep(ConnectStep.DONE) }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        FlowHeader(step, onClose)
        AnimatedContent(
            targetState = step,
            transitionSpec = {
                (slideInHorizontally { it / 3 } + fadeIn()) togetherWith
                    (slideOutHorizontally { -it / 3 } + fadeOut())
            },
            label = "connectStep",
            modifier = Modifier.weight(1f)
        ) { shown ->
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (shown) {
                    ConnectStep.CHOOSE -> ChooseStep(data.selected, onSelect) {
                        val brand = data.selected ?: return@ChooseStep
                        onStep(if (brand.isSample) ConnectStep.PAIRING else ConnectStep.SHARE)
                    }
                    ConnectStep.SHARE -> ShareStep(data.selected ?: WatchBrand.OTHER) {
                        onStep(ConnectStep.ALLOW)
                    }
                    ConnectStep.ALLOW -> AllowStep(data, onRequestAccess) {
                        onStep(ConnectStep.PAIRING)
                    }
                    ConnectStep.PAIRING -> PairingStep()
                    ConnectStep.DONE -> DoneStep(data, onClose, onViewProvider)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** Starts the sync, keeps the animation up for a beat, then moves on once data is in. */
@Composable
private fun PairingEffect(
    step: ConnectStep,
    isLoading: Boolean,
    onStartSync: () -> Unit,
    onFinished: () -> Unit
) {
    val loading by rememberUpdatedState(isLoading)
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(step) {
        if (step != ConnectStep.PAIRING) return@LaunchedEffect
        onStartSync()
        delay(PAIRING_MIN_MILLIS)
        snapshotFlow { loading }.first { !it }
        finished()
    }
}

@Composable
private fun FlowHeader(step: ConnectStep, onClose: () -> Unit) {
    val progress by animateFloatAsState(
        targetValue = (step.ordinal + 1f) / ConnectStep.entries.size,
        label = "stepProgress"
    )
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Text(
            text = "Connect your watch",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f)
        )
        if (step != ConnectStep.PAIRING) {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Close") }
        }
    }
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp)
    )
}

@Composable
private fun StepTitle(title: String, body: String) {
    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    Text(
        body,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun PrimaryAction(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(56.dp)
    ) { Text(text, style = MaterialTheme.typography.titleMedium) }
}

@Composable
private fun SecondaryAction(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ChooseStep(selected: WatchBrand?, onSelect: (WatchBrand) -> Unit, onNext: () -> Unit) {
    StepTitle(
        "Which watch do you wear?",
        "FitNutrition reads your watch through Health Connect, so most watches work."
    )
    WatchBrand.entries.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            pair.forEach { brand ->
                BrandTile(brand, brand == selected, Modifier.weight(1f)) { onSelect(brand) }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    PrimaryAction("Continue", enabled = selected != null, onClick = onNext)
}

@Composable
private fun BrandTile(
    brand: WatchBrand,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier.height(112.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(
                imageVector = when (brand) {
                    WatchBrand.SAMPLE -> Icons.Default.Science
                    WatchBrand.OTHER -> Icons.Default.Apps
                    else -> Icons.Default.Watch
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Column {
                Text(brand.displayName, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (brand.isSample) "Demo data" else brand.companionApp,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ShareStep(brand: WatchBrand, onNext: () -> Unit) {
    StepTitle(
        "Let ${brand.companionApp} share with Health Connect",
        "Your ${brand.displayName} syncs to its own app first. That app passes the data " +
            "to Health Connect, Android's health store."
    )
    PairingAnimation(active = false, modifier = Modifier.padding(vertical = 8.dp))
    brand.shareSteps.forEachIndexed { index, text -> NumberedTile(index + 1, text) }
    PrimaryAction("Done, next step", onClick = onNext)
}

@Composable
private fun NumberedTile(number: Int, text: String) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        number.toString(),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(start = 14.dp)
            )
        }
    }
}

@Composable
private fun AllowStep(data: ConnectFlowData, onRequestAccess: () -> Unit, onNext: () -> Unit) {
    if (data.hasAccess) {
        StepTitle(
            "FitNutrition already has access",
            "Health Connect has already allowed FitNutrition to read your data."
        )
        PrimaryAction("Connect", onClick = onNext)
        return
    }
    StepTitle(
        "Now allow FitNutrition in Health Connect",
        "Health Connect opens next. Turn on Allow all, then tap Allow, like this:"
    )
    HealthConnectCoach(appName = "FitNutrition")
    if (data.accessDenied) {
        Text(
            "Access wasn't allowed. Try again and tap Allow at the bottom.",
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium
        )
    }
    PrimaryAction("Open Health Connect", onClick = onRequestAccess)
}

@Composable
private fun PairingStep() {
    val message by produceState(PAIRING_MESSAGES.first()) {
        PAIRING_MESSAGES.forEach { value = it; delay(PAIRING_MIN_MILLIS / PAIRING_MESSAGES.size) }
    }
    Spacer(Modifier.height(24.dp))
    PairingAnimation(active = true)
    Spacer(Modifier.height(16.dp))
    Text(
        "Connecting to your watch data provider",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    Text(
        message,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
}

private val PAIRING_MESSAGES = listOf(
    "Finding Health Connect…",
    "Checking FitNutrition's access…",
    "Reading today's steps, heart rate and sleep…"
)

@Composable
private fun DoneStep(data: ConnectFlowData, onClose: () -> Unit, onViewProvider: () -> Unit) {
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
    }
    val watch = data.sources.firstOrNull { it.deviceKind == SourceDeviceKind.WATCH }
    val brand = data.selected ?: WatchBrand.OTHER
    val name = watch?.deviceName ?: brand.displayName
    Spacer(Modifier.height(24.dp))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(112.dp)
                .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(64.dp)
                )
            }
        }
    }
    Text(
        "$name connected",
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    Text(
        text = when {
            brand.isSample -> "Showing generated data. No real watch is involved."
            data.sources.isNotEmpty() ->
                "Data comes from ${data.sources.first().appName} through Health Connect."
            else -> "Health Connect is connected. Today's numbers appear once " +
                "${brand.companionApp} writes them."
        },
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    TodayStrip(data.metrics)
    PrimaryAction("Done", onClick = onClose)
    SecondaryAction("View data provider", onClick = onViewProvider)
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
