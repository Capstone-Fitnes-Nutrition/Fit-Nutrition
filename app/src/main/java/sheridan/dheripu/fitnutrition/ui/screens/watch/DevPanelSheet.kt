package sheridan.dheripu.fitnutrition.ui.screens.watch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.model.health.DevPanelState
import sheridan.dheripu.fitnutrition.model.health.ForcedOutcome
import sheridan.dheripu.fitnutrition.model.health.HealthScenario
import sheridan.dheripu.fitnutrition.model.health.SimulatedWatch

/** The small corner chip that opens the dev panel. Only shown in debug builds. */
@Composable
fun DevPanelChip(onClick: () -> Unit, modifier: Modifier = Modifier) {
    AssistChip(
        onClick = onClick,
        label = { Text("Dev") },
        leadingIcon = {
            Icon(Icons.Default.Build, contentDescription = null, Modifier.padding(2.dp))
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        ),
        modifier = modifier
    )
}

/**
 * Demo tools, out of the user's way: where the data comes from, which watch it claims to be,
 * which week it shows, how the next connect ends, and resets for filming. Debug builds only.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevPanelSheet(
    sampleData: Boolean,
    state: DevPanelState,
    message: String?,
    onSampleData: (Boolean) -> Unit,
    onWatch: (SimulatedWatch) -> Unit,
    onSecondDevice: (SimulatedWatch?) -> Unit,
    onScenario: (HealthScenario) -> Unit,
    onOutcome: (ForcedOutcome) -> Unit,
    onRevoke: () -> Unit,
    onClear: () -> Unit,
    onReplay: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                "Dev panel",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            message?.let { StatusNote(it) }
            Section("Data source")
            DataSourcePicker(sampleData, onSampleData)
            Section("Simulated watch")
            Choices(SimulatedWatch.entries, state.watch, { it.label }, onWatch)
            Section("Second device (takes sleep and heart rate)")
            Choices(
                listOf<SimulatedWatch?>(null) + SimulatedWatch.entries.filter { it != state.watch },
                state.secondDevice,
                { it?.label ?: "None" },
                onSecondDevice
            )
            Section(
                if (sampleData) "Scenario (sample data)"
                else "Scenario (written to Health Connect by Demo Watch Sync)"
            )
            Choices(HealthScenario.entries, state.scenario, { it.title }, onScenario)
            Section("Connect outcome (next run)")
            Choices(ForcedOutcome.entries, state.outcome, { it.title }, onOutcome)
            Section("Reset")
            ResetButtons(onRevoke, onClear, onReplay)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DataSourcePicker(sampleData: Boolean, onSampleData: (Boolean) -> Unit) {
    val options = listOf("Real Health Connect" to false, "Sample data" to true)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (label, value) ->
            SegmentedButton(
                selected = sampleData == value,
                onClick = { onSampleData(value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size)
            ) { Text(label) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResetButtons(onRevoke: () -> Unit, onClear: () -> Unit, onReplay: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onRevoke) { Text("Revoke access") }
        OutlinedButton(onClick = onClear) { Text("Clear demo data") }
        OutlinedButton(onClick = onReplay) { Text("Replay walkthrough") }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp)
    )
}

@Composable
private fun StatusNote(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
