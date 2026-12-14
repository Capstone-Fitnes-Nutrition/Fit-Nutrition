package sheridan.dheripu.fitnutrition.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.model.health.Readiness
import sheridan.dheripu.fitnutrition.model.health.ReadinessText
import sheridan.dheripu.fitnutrition.data.RecommendationUiState
import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.recommendation.MealPick
import sheridan.dheripu.fitnutrition.model.recommendation.SwapSuggestion
import sheridan.dheripu.fitnutrition.model.recommendation.PrescribedExercise
import sheridan.dheripu.fitnutrition.model.recommendation.ScoreBreakdown
import sheridan.dheripu.fitnutrition.model.recommendation.ScoredRecommendation
import sheridan.dheripu.fitnutrition.model.recommendation.SwipeDirection

/** One row on the card, same for meals and workouts. */
private data class SuggestionRow(
    val id: String,
    val title: String,
    val metric: SuggestionMetric,
    val summary: String,
    val reasons: List<String>,
    val handled: Boolean,
    /** Meals only: a similar, healthier recipe and what it saves. */
    val swap: SwapSuggestion? = null
)

/** The suggestions card. Has no outer padding so it lines up with the other cards. */
@Composable
fun RecommendationCard(
    title: String,
    state: RecommendationUiState,
    acceptLabel: String,
    onGenerate: () -> Unit,
    onAccept: (String) -> Unit,
    onDismiss: (String) -> Unit,
    modifier: Modifier = Modifier,
    onRestore: (String) -> Unit = {},
    onDismissUndo: () -> Unit = {},
    onNavigateToProfile: () -> Unit = {},
    onOpen: ((String) -> Unit)? = null,
    icon: ImageVector? = null,
    onSwipe: ((String, SwipeDirection) -> Unit)? = null
) {
    // Reason: same container and header pattern as the Health tab's metric cards, so the
    // suggestion cards read as part of one app.
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    icon?.let {
                        Icon(it, contentDescription = null, modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                TextButton(
                    onClick = onGenerate,
                    enabled = state != RecommendationUiState.Loading
                ) {
                    Text(if (state is RecommendationUiState.Idle) "Suggest" else "Refresh")
                }
            }
            RecommendationBody(
                state, acceptLabel, onAccept, onDismiss, onRestore, onDismissUndo,
                onNavigateToProfile, onOpen, onSwipe
            )
        }
    }
}

@Composable
private fun RecommendationBody(
    state: RecommendationUiState,
    acceptLabel: String,
    onAccept: (String) -> Unit,
    onDismiss: (String) -> Unit,
    onRestore: (String) -> Unit,
    onDismissUndo: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onOpen: ((String) -> Unit)?,
    onSwipe: ((String, SwipeDirection) -> Unit)?
) {
    val bodyModifier = Modifier.padding(top = 8.dp)
    when (state) {
        RecommendationUiState.Idle -> Text(
            text = "Ranked against your goal, targets, history and past feedback.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = bodyModifier
        )
        RecommendationUiState.Loading -> CircularProgressIndicator(modifier = bodyModifier)
        RecommendationUiState.SignedOut ->
            Text("Sign in to get personalized suggestions.", modifier = bodyModifier)
        is RecommendationUiState.Error -> Text(
            state.message,
            color = MaterialTheme.colorScheme.error,
            modifier = bodyModifier
        )
        is RecommendationUiState.NeedsProfile -> Column(modifier = bodyModifier) {
            Text("Your profile needs a few details first:")
            state.missingFields.forEach { Text("• ${RecommendationText.missingField(it)}") }
            OutlinedButton(onClick = onNavigateToProfile, modifier = Modifier.padding(top = 8.dp)) {
                Text("Complete profile")
            }
        }
        is RecommendationUiState.Meals -> SuggestionList(
            rows = state.items.map { it.mealRow(state.handledIds) },
            dismissedRows = state.dismissed.map { it.mealRow(state.handledIds) },
            onOpen = onOpen,
            undoableId = state.undoableId,
            note = state.note,
            notice = state.notice,
            acceptLabel = acceptLabel,
            onAccept = onAccept,
            onDismiss = onDismiss,
            onRestore = onRestore,
            onDismissUndo = onDismissUndo,
            onSwipe = onSwipe
        )
        is RecommendationUiState.Workout -> SuggestionList(
            rows = state.items.map { it.workoutRow(state.handledIds) },
            dismissedRows = state.dismissed.map { it.workoutRow(state.handledIds) },
            onOpen = onOpen,
            undoableId = state.undoableId,
            note = state.note,
            notice = state.notice,
            acceptLabel = acceptLabel,
            onAccept = onAccept,
            onDismiss = onDismiss,
            onRestore = onRestore,
            onDismissUndo = onDismissUndo,
            onSwipe = onSwipe,
            readiness = state.readiness
        )
    }
}

private fun ScoredRecommendation<MealPick>.mealRow(handledIds: Set<String>) = SuggestionRow(
    id = recommendationId,
    title = item.recipe.title,
    metric = RecommendationText.metric(item),
    summary = RecommendationText.summary(item),
    reasons = reasons,
    handled = recommendationId in handledIds,
    swap = item.swap
)

private fun ScoredRecommendation<PrescribedExercise>.workoutRow(handledIds: Set<String>) =
    SuggestionRow(
        id = recommendationId,
        title = item.exercise.name.replaceFirstChar(Char::uppercase),
        metric = RecommendationText.metric(item),
        summary = RecommendationText.summary(item),
        reasons = reasons,
        handled = recommendationId in handledIds
    )

@Composable
private fun SuggestionList(
    rows: List<SuggestionRow>,
    dismissedRows: List<SuggestionRow>,
    undoableId: String?,
    note: String?,
    notice: String?,
    acceptLabel: String,
    onAccept: (String) -> Unit,
    onDismiss: (String) -> Unit,
    onRestore: (String) -> Unit,
    onDismissUndo: () -> Unit,
    onOpen: ((String) -> Unit)?,
    onSwipe: ((String, SwipeDirection) -> Unit)?,
    readiness: Readiness? = null
) {
    val hint = rememberSwipeHintState()
    Column(
        modifier = Modifier.padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        readiness?.let { ReadinessLine(it) }
        if (note != null || notice != null) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                notice?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
                note?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        dismissedRows.firstOrNull { it.id == undoableId }?.let { undoable ->
            UndoRow(
                title = undoable.title,
                onUndo = { onRestore(undoable.id) },
                onHide = onDismissUndo
            )
        }
        // Reason: spacing separates these, not rules. A divider between every suggestion drew
        // more lines than there were suggestions, and the card already bounds the group.
        if (onSwipe != null && hint.show && rows.any { !it.handled }) SwipeHint()
        rows.forEach { row ->
            // Reason: the key makes a swiped-away card's offset leave with it, so the
            // replacement starts centred instead of inheriting the slide.
            key(row.id) {
                SwipeableSuggestion(
                    enabled = onSwipe != null && !row.handled,
                    onSwipe = { direction ->
                        hint.swiped()
                        onSwipe?.invoke(row.id, direction)
                    }
                ) { SuggestionItem(row, acceptLabel, onAccept, onDismiss, onOpen) }
            }
        }
        if (dismissedRows.isNotEmpty()) {
            HorizontalDivider()
            DismissedSection(dismissedRows, onRestore)
        }
    }
}

/** Undo bar shown right after a dismissal. */
@Composable
private fun UndoRow(title: String, onUndo: () -> Unit, onHide: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Hid $title.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onUndo) { Text("Undo") }
            TextButton(onClick = onHide) { Text("OK") }
        }
    }
}

/** List of dismissed items so they can be restored. */
@Composable
private fun DismissedSection(rows: List<SuggestionRow>, onRestore: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        TextButton(
            onClick = { expanded = !expanded },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = 0.dp, vertical = 8.dp
            )
        ) {
            Text(if (expanded) "Hide dismissed (${rows.size})" else "Dismissed (${rows.size})")
        }
        if (expanded) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(row.title, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            row.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { onRestore(row.id) }) { Text("Restore") }
                }
            }
        }
    }
}

/** One suggestion in its own tile with the buttons at the bottom. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionItem(
    row: SuggestionRow,
    acceptLabel: String,
    onAccept: (String) -> Unit,
    onDismiss: (String) -> Unit,
    onOpen: ((String) -> Unit)?
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SuggestionHeader(row, onOpen, Modifier.padding(end = 8.dp))
            if (row.reasons.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    row.reasons.forEach { reason -> ReasonTag(reason) }
                }
            }
            row.swap?.let { HealthierSwapLine(it, Modifier.padding(end = 8.dp)) }
            SuggestionActions(row, acceptLabel, onAccept, onDismiss)
        }
    }
}

@Composable
private fun SuggestionHeader(
    row: SuggestionRow,
    onOpen: ((String) -> Unit)?,
    modifier: Modifier = Modifier
) {
    // only meals have a detail page, workouts pass null
    val openable = if (onOpen == null) Modifier else Modifier.clickable { onOpen(row.id) }
    Row(
        modifier = modifier.fillMaxWidth().then(openable),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = row.metric.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Text(
            text = row.metric.lead,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun SuggestionActions(
    row: SuggestionRow,
    acceptLabel: String,
    onAccept: (String) -> Unit,
    onDismiss: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (row.handled) {
            Text(
                text = "Logged",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
            )
        } else {
            TextButton(onClick = { onDismiss(row.id) }) {
                Text("Not for me", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { onAccept(row.id) }) {
                Text(acceptLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun RecommendationCardPreview() {
    val pushUp = PrescribedExercise(
        Exercise(id = "1", name = "push up", bodyPart = "chest", equipment = "body weight"),
        sets = 3, reps = 12, durationMinutes = 0
    )
    RecommendationCard(
        title = "Workout recommendation",
        state = RecommendationUiState.Workout(
            items = listOf(
                ScoredRecommendation(
                    "workout-1", "1", pushUp, ScoreBreakdown(0.8, emptyMap()),
                    listOf("Your chest is rested", "Matched to your current level"), emptyList()
                )
            ),
            note = "Using today's synced activity level (MODERATE)."
        ),
        acceptLabel = "Done",
        onGenerate = {},
        onAccept = {},
        onDismiss = {},
        modifier = Modifier.padding(16.dp)
    )
}

/** What the watch said about today, above the workout suggestions. */
@Composable
private fun ReadinessLine(readiness: Readiness, modifier: Modifier = Modifier) {
    val easing = readiness.eases
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = if (easing) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
    ) {
        Text(
            ReadinessText.line(readiness),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (easing) FontWeight.Medium else FontWeight.Normal,
            color = if (easing) {
                MaterialTheme.colorScheme.onTertiaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

/** The healthier swap under a meal: the recipe's name and what it saves per 100 g. */
@Composable
private fun HealthierSwapLine(swap: SwapSuggestion, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            "Healthier swap: ${swap.title}",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            swap.line,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
    }
}
