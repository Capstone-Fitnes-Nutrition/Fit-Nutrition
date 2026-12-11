package sheridan.dheripu.fitnutrition.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import sheridan.dheripu.fitnutrition.data.TasteProfileUiState
import sheridan.dheripu.fitnutrition.model.QuizAnswers
import sheridan.dheripu.fitnutrition.model.User
import sheridan.dheripu.fitnutrition.model.needsActivityLevel
import sheridan.dheripu.fitnutrition.model.needsAvailableEquipment
import sheridan.dheripu.fitnutrition.model.needsDietaryPreference

/** Food.com tags offered in the quiz (keys of assets/recsys/flavour_vocab.json). */
private val quizFlavours = listOf(
    "tag:italian", "tag:mexican", "tag:asian", "tag:chinese", "tag:indian", "tag:greek",
    "tag:middle-eastern", "tag:french", "tag:southern-united-states", "tag:spicy",
    "tag:comfort-food", "tag:low-carb", "tag:high-protein", "tag:chicken", "tag:beef",
    "tag:pork", "tag:seafood", "tag:fish", "tag:pasta", "tag:rice", "tag:potatoes",
    "tag:beans", "tag:eggs", "tag:cheese", "tag:mushrooms", "tag:tomatoes", "tag:vegetables",
    "tag:salads", "tag:soups-stews", "tag:casseroles"
)
private val quizEquipment = listOf(
    "barbell", "dumbbell", "kettlebell", "cable", "body weight", "band", "leverage machine"
)
private val quizInjuries = listOf(
    "shoulders", "back", "upper legs", "lower legs", "chest", "upper arms", "waist", "neck"
)
private val quizDays = listOf("2", "3", "4", "5", "6")
private val quizMinutes = listOf("20", "30", "45", "60", "90")

private fun labelOf(key: String): String =
    key.substringAfter(':').replace('-', ' ').replaceFirstChar(Char::uppercase)

/** The quiz's two steps, food first, then training. */
private enum class QuizStep { FOOD, FITNESS }

/**
 * The onboarding quiz, in two steps: food first, then training.
 *
 * Food: tap a food once to like it, twice to avoid it, three times to clear. Liked and avoided
 * foods seed the flavour profile. Training: session size, injuries to keep out, and the
 * equipment the training-style profile starts from.
 *
 * Reason: a brand-new user's profile has no dietary preference, activity level or equipment,
 * and both engines refuse to run without them. Each step also asks for whichever of those is
 * still blank, so finishing the quiz is enough to get suggestions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasteQuiz(
    profile: User?,
    isSaving: Boolean,
    onSave: (QuizAnswers) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    cancelLabel: String = "Cancel"
) {
    var step by rememberSaveable { mutableStateOf(QuizStep.FOOD) }
    var liked by remember { mutableStateOf(profile?.likedFlavours.orEmpty().toSet()) }
    var disliked by remember { mutableStateOf(profile?.dislikedFlavours.orEmpty().toSet()) }
    var days by remember { mutableStateOf(profile?.daysPerWeek.orEmpty().ifBlank { "3" }) }
    var minutes by remember { mutableStateOf(profile?.sessionMinutes.orEmpty().ifBlank { "45" }) }
    var injuries by remember { mutableStateOf(profile?.injuries.orEmpty().toSet()) }
    var equipment by remember { mutableStateOf(profile?.favouriteEquipment.orEmpty().toSet()) }

    // Profile fields the engines need, asked only while they are blank.
    val askDiet = profile?.needsDietaryPreference ?: true
    val askActivity = profile?.needsActivityLevel ?: true
    val askOwned = profile?.needsAvailableEquipment ?: true
    var diet by remember { mutableStateOf(dietaryPreferences.first()) }
    var activity by remember { mutableStateOf(activityLevels[1]) }
    var owned by remember { mutableStateOf(setOf("body weight")) }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                when (step) {
                    QuizStep.FOOD -> "Step 1 of 2: What do you like to eat?"
                    QuizStep.FITNESS -> "Step 2 of 2: How do you like to train?"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            when (step) {
                QuizStep.FOOD -> {
                    Text(
                        "Tap a food once if you like it, twice if you'd rather avoid it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        quizFlavours.forEach { key ->
                            val state = when (key) { in liked -> "♥ "; in disliked -> "✕ "; else -> "" }
                            FilterChip(
                                selected = key in liked || key in disliked,
                                onClick = {
                                    when (key) {
                                        in liked -> { liked = liked - key; disliked = disliked + key }
                                        in disliked -> disliked = disliked - key
                                        else -> liked = liked + key
                                    }
                                },
                                label = { Text(state + labelOf(key)) }
                            )
                        }
                    }
                    if (askDiet) QuizSingleChoice("Dietary preference", dietaryPreferences, diet) { diet = it }
                }
                QuizStep.FITNESS -> {
                    if (askActivity) QuizSingleChoice("How active are you?", activityLevels, activity) { activity = it }
                    if (askOwned) QuizMultiChoice("Equipment you have", quizEquipment, owned) { owned = it }
                    QuizSingleChoice("Training days per week", quizDays, days) { days = it }
                    QuizSingleChoice("Minutes per session", quizMinutes, minutes) { minutes = it }
                    QuizMultiChoice("Equipment you enjoy", quizEquipment, equipment) { equipment = it }
                    QuizMultiChoice("Injuries to work around", quizInjuries, injuries) { injuries = it }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (step) {
                    QuizStep.FOOD -> {
                        OutlinedButton(onClick = onCancel, enabled = !isSaving) { Text(cancelLabel) }
                        Button(onClick = { step = QuizStep.FITNESS }) { Text("Next") }
                    }
                    QuizStep.FITNESS -> {
                        OutlinedButton(onClick = { step = QuizStep.FOOD }, enabled = !isSaving) { Text("Back") }
                        Button(
                            onClick = {
                                onSave(
                                    QuizAnswers(
                                        likedFlavours = liked.toList(),
                                        dislikedFlavours = disliked.toList(),
                                        daysPerWeek = days,
                                        sessionMinutes = minutes,
                                        injuries = injuries.toList(),
                                        favouriteEquipment = equipment.toList(),
                                        dietaryPreference = diet.takeIf { askDiet },
                                        activityLevel = activity.takeIf { askActivity },
                                        availableEquipment = owned.toList().takeIf { askOwned }
                                    )
                                )
                            },
                            enabled = !isSaving
                        ) { Text("Save answers") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuizSingleChoice(title: String, options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { option ->
                FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(option) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuizMultiChoice(title: String, options: List<String>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option in selected,
                    onClick = { onChange(if (option in selected) selected - option else selected + option) },
                    label = { Text(option.replaceFirstChar(Char::uppercase)) }
                )
            }
        }
    }
}

/**
 * "Your flavour profile" and "Your training style": what the trained engines have learned,
 * so the recommender is not a black box. Each comes with the quiz and a reset.
 */
@Composable
fun TasteProfileSection(
    state: TasteProfileUiState,
    quizTaken: Boolean,
    onTakeQuiz: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Your flavour profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            when {
                !state.available -> Text("The trained recommender is switched off in this build.")
                state.loading -> Text("Working it out…")
                state.likes.isEmpty() && state.avoids.isEmpty() -> Text(
                    "Nothing learned yet. Take the quiz, or log and dismiss a few meals.",
                    style = MaterialTheme.typography.bodyMedium
                )
                else -> {
                    if (state.likes.isNotEmpty()) ProfileLine("Likes", state.likes)
                    if (state.avoids.isNotEmpty()) ProfileLine("Avoids", state.avoids)
                }
            }
            Text("Your training style", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp))
            if (state.styleLikes.isEmpty() && state.styleAvoids.isEmpty()) {
                Text("Nothing learned yet. Complete or skip a few suggested exercises.", style = MaterialTheme.typography.bodyMedium)
            } else {
                if (state.styleLikes.isNotEmpty()) ProfileLine("Leans toward", state.styleLikes)
                if (state.styleAvoids.isNotEmpty()) ProfileLine("Leans away from", state.styleAvoids)
            }
            Text(
                "Learned from what you log and dismiss, on top of a model trained on Food.com ratings and published coach programs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onTakeQuiz) { Text(if (quizTaken) "Retake quiz" else "Take the quiz") }
                OutlinedButton(onClick = onReset) { Text("Reset") }
            }
        }
    }
}

@Composable
private fun ProfileLine(label: String, values: List<String>) {
    Text(
        text = "$label: ${values.joinToString(", ")}",
        style = MaterialTheme.typography.bodyMedium
    )
}
