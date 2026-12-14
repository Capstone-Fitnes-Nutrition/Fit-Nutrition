package sheridan.dheripu.fitnutrition.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/** The strict split rules switch on the Profile screen. */
@Composable
fun TrainingSettingsCard(
    strictSplit: Boolean,
    onStrictSplitChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Strict split rules", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Max 3 muscle groups per workout and push/pull kept to the coach programs' " +
                        "ratio. Turn off to get workouts closer to what lifters actually do.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = strictSplit, onCheckedChange = onStrictSplitChange)
        }
    }
}

@Preview
@Composable
private fun TrainingSettingsCardPreview() {
    TrainingSettingsCard(strictSplit = true, onStrictSplitChange = {})
}
