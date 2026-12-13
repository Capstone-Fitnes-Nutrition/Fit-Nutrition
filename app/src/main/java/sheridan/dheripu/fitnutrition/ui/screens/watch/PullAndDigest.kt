package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.health.HealthAlert
import java.util.Locale

/** The three beats of reading a watch's data, in order. */
enum class DigestPhase { CHAIN, DIGEST, HAND_OFF }

/**
 * What happens after access is allowed, shown as it happens: data travels from the watch
 * through Health Connect into FitNutrition, the real numbers that were read count up, the
 * BR4/BR5 check runs on them, and the AI picks them up. [onSkip] cuts the pauses short.
 */
@Composable
internal fun PullAndDigest(
    phase: DigestPhase,
    metrics: HealthMetrics?,
    alerts: List<HealthAlert>,
    onSkip: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onSkip) { Text("Skip") }
    }
    PairingAnimation(active = phase == DigestPhase.CHAIN)
    ChainLabels()
    Text(
        text = when (phase) {
            DigestPhase.CHAIN -> "Reading steps, heart rate and sleep from Health Connect…"
            DigestPhase.DIGEST -> "Checking your week…"
            DigestPhase.HAND_OFF -> "Done."
        },
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
    if (phase == DigestPhase.CHAIN) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    AnimatedVisibility(phase != DigestPhase.CHAIN, enter = fadeIn() + slideInVertically()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Counters(metrics)
            AlertCheck(alerts)
        }
    }
    AnimatedVisibility(phase == DigestPhase.HAND_OFF, enter = fadeIn() + slideInVertically()) {
        Note(
            Icons.Default.AutoAwesome,
            "Your activity level and sleep now shape your workout suggestions.",
            MaterialTheme.colorScheme.primaryContainer
        )
    }
}

@Composable
private fun ChainLabels() {
    Row(Modifier.fillMaxWidth()) {
        listOf("Your watch", "Health Connect", "FitNutrition").forEachIndexed { index, label ->
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = when (index) {
                    0 -> TextAlign.Start
                    1 -> TextAlign.Center
                    else -> TextAlign.End
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** Steps, resting heart rate and sleep tick up from zero to what was actually read. */
@Composable
private fun Counters(metrics: HealthMetrics?) {
    val steps by animateIntAsState(metrics?.steps ?: 0, tween(COUNT_MILLIS), label = "steps")
    val heart by animateIntAsState(metrics?.heartRate ?: 0, tween(COUNT_MILLIS), label = "hr")
    val sleep by animateIntAsState(
        metrics?.sleepMinutes ?: 0, tween(COUNT_MILLIS), label = "sleep"
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Counter("Steps", "%,d".format(Locale.getDefault(), steps), Modifier.weight(1f))
        Counter("Resting HR", if (heart > 0) "$heart bpm" else "--", Modifier.weight(1f))
        Counter(
            "Sleep",
            if (sleep > 0) "%.1f h".format(Locale.getDefault(), sleep / 60f) else "--",
            Modifier.weight(1f)
        )
    }
}

@Composable
private fun Counter(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/** The BR4/BR5 result for the numbers above. */
@Composable
private fun AlertCheck(alerts: List<HealthAlert>) {
    if (alerts.isEmpty()) {
        Note(
            Icons.Default.CheckCircle,
            "Heart rate and sleep look fine: no alerts.",
            MaterialTheme.colorScheme.surfaceContainerHigh
        )
    } else {
        alerts.forEach { alert ->
            Note(Icons.Default.Warning, alert.title, MaterialTheme.colorScheme.errorContainer)
        }
    }
}

@Composable
private fun Note(icon: ImageVector, text: String, color: Color) {
    Surface(shape = RoundedCornerShape(16.dp), color = color, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(12.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private const val COUNT_MILLIS = 900
