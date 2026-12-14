package sheridan.dheripu.fitnutrition.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import sheridan.dheripu.fitnutrition.AuthManager
import sheridan.dheripu.fitnutrition.data.ProfileViewModel
import sheridan.dheripu.fitnutrition.data.TasteProfileViewModel
import sheridan.dheripu.fitnutrition.data.TrainingSettingsViewModel
import sheridan.dheripu.fitnutrition.model.User
import sheridan.dheripu.fitnutrition.model.quizTaken
import sheridan.dheripu.fitnutrition.ui.components.ScreenHeader

private val fitnessGoals = listOf("Weight Loss", "Muscle Gain", "Maintenance", "General Fitness")
internal val activityLevels = listOf("Sedentary", "Lightly Active", "Moderately Active", "Very Active")
internal val dietaryPreferences = listOf("No preference", "Vegetarian", "Vegan", "Pescatarian", "Gluten-free")

@Composable
fun ProfileScreen(
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
    startEditing: Boolean = false,
    onStartEditingHandled: () -> Unit = {},
    profileViewModel: ProfileViewModel = viewModel(),
    tasteViewModel: TasteProfileViewModel = viewModel(),
    trainingSettingsViewModel: TrainingSettingsViewModel = viewModel()
) {
    val currentUser = AuthManager.currentUser
    val uiState by profileViewModel.uiState.collectAsStateWithLifecycle()
    val tasteState by tasteViewModel.state.collectAsStateWithLifecycle()
    val strictSplit by trainingSettingsViewModel.strictSplit.collectAsStateWithLifecycle()
    var isEditing by rememberSaveable { mutableStateOf(false) }
    var showQuiz by rememberSaveable { mutableStateOf(false) }
    // Set while a profile that did not exist yet is being saved, so the quiz can follow it.
    var savingNewProfile by rememberSaveable { mutableStateOf(false) }

    var name by rememberSaveable { mutableStateOf("") }
    var weight by rememberSaveable { mutableStateOf("") }
    var height by rememberSaveable { mutableStateOf("") }
    var fitnessGoal by rememberSaveable { mutableStateOf(fitnessGoals.first()) }
    var activityLevel by rememberSaveable { mutableStateOf(activityLevels.first()) }
    var calorieTarget by rememberSaveable { mutableStateOf("") }
    var proteinTarget by rememberSaveable { mutableStateOf("") }
    var dietaryPreference by rememberSaveable { mutableStateOf(dietaryPreferences.first()) }
    var dietaryRestrictions by rememberSaveable { mutableStateOf("") }
    var availableEquipment by rememberSaveable { mutableStateOf("") }

    fun populateForm(profile: User?) {
        name = profile?.name.orEmpty()
        weight = profile?.weight.orEmpty()
        height = profile?.height.orEmpty()
        fitnessGoal = profile?.fitnessGoal?.takeIf { it in fitnessGoals } ?: fitnessGoals.first()
        activityLevel = profile?.activityLevel?.takeIf { it in activityLevels } ?: activityLevels.first()
        calorieTarget = profile?.dailyCalorieTarget.orEmpty()
        proteinTarget = profile?.dailyProteinTarget.orEmpty()
        dietaryPreference = profile?.dietaryPreference?.takeIf { it in dietaryPreferences }
            ?: dietaryPreferences.first()
        dietaryRestrictions = profile?.dietaryRestrictions.orEmpty().joinToString(", ")
        availableEquipment = profile?.availableEquipment.orEmpty().joinToString(", ")
    }

    LaunchedEffect(currentUser?.uid) {
        profileViewModel.loadProfile()
    }

    LaunchedEffect(uiState.profile?.id, uiState.isProfileMissing) {
        if (!isEditing) {
            populateForm(uiState.profile)
            if (uiState.isProfileMissing) isEditing = true
        }
    }

    // A "Complete profile" button elsewhere asked for the editor, not the summary.
    LaunchedEffect(startEditing, uiState.isLoading) {
        if (startEditing && !uiState.isLoading) {
            populateForm(uiState.profile)
            showQuiz = false
            isEditing = true
            onStartEditingHandled()
        }
    }

    LaunchedEffect(uiState.saveMessage) {
        if (uiState.saveMessage != null) {
            isEditing = false
            // Reason: a user whose profile was missing never reached the quiz, because it only
            // shows once a profile exists. Their first save leads straight into it.
            showQuiz = savingNewProfile && uiState.profile?.quizTaken == false
            savingNewProfile = false
            profileViewModel.clearSaveMessage()
        }
    }

    // Recompute the learned profile whenever the saved profile (quiz, reset) changes.
    LaunchedEffect(uiState.profile) {
        if (uiState.profile != null) tasteViewModel.refresh()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        ScreenHeader(
            title = "Profile",
            subtitle = "Your account, nutrition and fitness preferences"
        )

        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = androidx.compose.ui.Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            showQuiz && uiState.profile != null -> {
                TasteQuiz(
                    profile = uiState.profile,
                    isSaving = uiState.isSaving,
                    onSave = { answers -> profileViewModel.saveQuiz(answers) },
                    onCancel = { showQuiz = false }
                )
            }

            isEditing -> {
                if (uiState.isProfileMissing) MissingProfileNotice()
                ProfileEditor(
                    name = name,
                    onNameChange = { name = it },
                    weight = weight,
                    onWeightChange = { weight = it },
                    height = height,
                    onHeightChange = { height = it },
                    fitnessGoal = fitnessGoal,
                    onFitnessGoalChange = { fitnessGoal = it },
                    activityLevel = activityLevel,
                    onActivityLevelChange = { activityLevel = it },
                    calorieTarget = calorieTarget,
                    onCalorieTargetChange = { calorieTarget = it },
                    proteinTarget = proteinTarget,
                    onProteinTargetChange = { proteinTarget = it },
                    dietaryPreference = dietaryPreference,
                    onDietaryPreferenceChange = { dietaryPreference = it },
                    dietaryRestrictions = dietaryRestrictions,
                    onDietaryRestrictionsChange = { dietaryRestrictions = it },
                    availableEquipment = availableEquipment,
                    onAvailableEquipmentChange = { availableEquipment = it },
                    isSaving = uiState.isSaving,
                    onCancel = {
                        populateForm(uiState.profile)
                        isEditing = false
                    },
                    onSave = {
                        savingNewProfile = uiState.isProfileMissing
                        profileViewModel.saveProfile(
                            name = name,
                            weight = weight,
                            height = height,
                            fitnessGoal = fitnessGoal,
                            activityLevel = activityLevel,
                            dailyCalorieTarget = calorieTarget,
                            dailyProteinTarget = proteinTarget,
                            dietaryPreference = dietaryPreference,
                            dietaryRestrictions = dietaryRestrictions,
                            availableEquipment = availableEquipment
                        )
                    }
                )
            }

            uiState.errorMessage != null && uiState.profile == null -> {
                ProfileErrorCard(
                    message = uiState.errorMessage ?: "Unable to load your profile",
                    onRetry = profileViewModel::loadProfile
                )
            }

            else -> {
                ProfileSummary(
                    profile = uiState.profile,
                    email = currentUser?.email.orEmpty(),
                    onEdit = {
                        populateForm(uiState.profile)
                        isEditing = true
                    }
                )
                if (uiState.profile != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    TasteProfileSection(
                        state = tasteState,
                        quizTaken = uiState.profile?.quizTaken == true,
                        onTakeQuiz = { showQuiz = true },
                        onReset = { profileViewModel.resetTaste() }
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    TrainingSettingsCard(
                        strictSplit = strictSplit,
                        onStrictSplitChange = trainingSettingsViewModel::setStrictSplit
                    )
                }
            }
        }

        uiState.errorMessage?.takeIf { isEditing || uiState.profile != null }?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 12.dp)
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                profileViewModel.clearProfile()
                AuthManager.logout()
                onLogout()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            )
        ) {
            Icon(
                Icons.Default.ExitToApp,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text("Sign Out")
        }
    }
}

@Composable
private fun ProfileSummary(profile: User?, email: String, onEdit: () -> Unit) {
    val displayValue = { value: String -> value.ifBlank { "Not set" } }
    // The stored word is the one the engines match on, which is not always the one
    // the user tapped — they chose Dumbbells and Peanuts, and the profile holds dumbbell and
    // peanut. Reading back the label keeps the summary honest about what was picked.
    val listValue = { values: List<String>?, options: List<ChipOption>, ifEmpty: String ->
        values.orEmpty().filter(String::isNotBlank)
            .joinToString(", ") { stored ->
                options.firstOrNull { it.value.equals(stored, ignoreCase = true) }?.label
                    ?: stored.replaceFirstChar(Char::uppercase)
            }
            .ifBlank { ifEmpty }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = profile?.name?.ifBlank { "Your profile" } ?: "Finish setting up your profile",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = email.ifBlank { "Not signed in" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                modifier = Modifier.padding(top = 4.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            ProfileValue("Fitness goal", displayValue(profile?.fitnessGoal.orEmpty()))
            ProfileValue("Activity level", displayValue(profile?.activityLevel.orEmpty()))
            ProfileValue("Weight", profile?.weight?.takeIf { it.isNotBlank() }?.plus(" kg") ?: "Not set")
            ProfileValue("Height", profile?.height?.takeIf { it.isNotBlank() }?.plus(" cm") ?: "Not set")
            ProfileValue(
                "Equipment",
                listValue(profile?.availableEquipment, WORKOUT_EQUIPMENT, "Not set")
            )
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "Nutrition preferences",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            // This card held nothing but its own heading. Every value in it is asked
            // for in the editor and used by the meal engine, so there was no way to check
            // what the suggestions were being ranked against without opening the editor.
            Spacer(modifier = Modifier.height(12.dp))
            ProfileValue("Dietary preference", displayValue(profile?.dietaryPreference.orEmpty()))
            ProfileValue(
                "Avoids",
                listValue(profile?.dietaryRestrictions, DIETARY_RESTRICTIONS, "Nothing")
            )
            ProfileValue(
                "Daily calories",
                profile?.dailyCalorieTarget?.takeIf { it.isNotBlank() }?.plus(" kcal") ?: "Not set"
            )
            ProfileValue(
                "Daily protein",
                profile?.dailyProteinTarget?.takeIf { it.isNotBlank() }?.plus(" g") ?: "Not set"
            )
        }
    }

    Button(
        onClick = onEdit,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.size(8.dp))
        Text(if (profile == null) "Set Up Profile" else "Edit Profile")
    }
}

@Composable
private fun ProfileValue(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ProfileEditor(
    name: String,
    onNameChange: (String) -> Unit,
    weight: String,
    onWeightChange: (String) -> Unit,
    height: String,
    onHeightChange: (String) -> Unit,
    fitnessGoal: String,
    onFitnessGoalChange: (String) -> Unit,
    activityLevel: String,
    onActivityLevelChange: (String) -> Unit,
    calorieTarget: String,
    onCalorieTargetChange: (String) -> Unit,
    proteinTarget: String,
    onProteinTargetChange: (String) -> Unit,
    dietaryPreference: String,
    onDietaryPreferenceChange: (String) -> Unit,
    dietaryRestrictions: String,
    onDietaryRestrictionsChange: (String) -> Unit,
    availableEquipment: String,
    onAvailableEquipmentChange: (String) -> Unit,
    isSaving: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = "Your health profile",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "These preferences are saved to your account.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                modifier = Modifier.padding(top = 4.dp)
            )

            Spacer(modifier = Modifier.height(20.dp))
            OutlinedTextField(
                value = name,
                onValueChange = onNameChange,
                label = { Text("Full name") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = weight,
                    onValueChange = onWeightChange,
                    label = { Text("Weight (kg)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Spacer(modifier = Modifier.size(12.dp))
                OutlinedTextField(
                    value = height,
                    onValueChange = onHeightChange,
                    label = { Text("Height (cm)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            ProfileDropdown(
                label = "Fitness goal",
                value = fitnessGoal,
                options = fitnessGoals,
                onSelected = onFitnessGoalChange
            )

            Spacer(modifier = Modifier.height(12.dp))
            ProfileDropdown(
                label = "Activity level",
                value = activityLevel,
                options = activityLevels,
                onSelected = onActivityLevelChange
            )

            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "Nutrition targets",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = calorieTarget,
                onValueChange = onCalorieTargetChange,
                label = { Text("Daily calorie target (kcal)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = proteinTarget,
                onValueChange = onProteinTargetChange,
                label = { Text("Daily protein target (g)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(12.dp))
            ProfileDropdown(
                label = "Dietary preference",
                value = dietaryPreference,
                options = dietaryPreferences,
                onSelected = onDietaryPreferenceChange
            )
            Spacer(modifier = Modifier.height(16.dp))
            MultiSelectField(
                label = "Dietary restrictions",
                help = "Anything here is excluded from meal suggestions.",
                options = DIETARY_RESTRICTIONS,
                selected = dietaryRestrictions,
                onChange = onDietaryRestrictionsChange
            )
            Spacer(modifier = Modifier.height(16.dp))
            MultiSelectField(
                label = "Available workout equipment",
                help = "Exercises needing anything else are left out.",
                options = WORKOUT_EQUIPMENT,
                selected = availableEquipment,
                onChange = onAvailableEquipmentChange
            )

            Spacer(modifier = Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                    enabled = !isSaving
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = onSave,
                    modifier = Modifier.weight(1f),
                    enabled = !isSaving
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Save")
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileDropdown(
    label: String,
    value: String,
    options: List<String>,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            label = { Text(label) },
            readOnly = true,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true }
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth()
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = {
                        onSelected(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

/**
 * Says why the editor opened by itself. Without it a user with no saved profile saw an empty
 * form, no taste quiz and no suggestions, and nothing said that saving would unlock them.
 */
@Composable
private fun MissingProfileNotice() {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                "Set up your profile first",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Meal and workout suggestions and the taste quiz need a saved profile. " +
                    "Fill in the details below and save. The quiz opens next.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun ProfileErrorCard(message: String, onRetry: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text("Profile unavailable", style = MaterialTheme.typography.titleMedium)
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 8.dp)
            )
            OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 12.dp)) {
                Text("Try again")
            }
        }
    }
}

/**
 * One choice in a [MultiSelectField]: what the user reads, and what gets stored.
 *
 * The two differ where the stored word has to match a vocabulary the user does not
 * see. "Resistance band" reads better than "band", but the exercise API calls it band and the
 * equipment filter matches on that; storing the label would quietly exclude every band
 * exercise. Same for "Jump rope" against rope, and "Full gym", which the filter treats as
 * owning everything.
 */
private data class ChipOption(val label: String, val value: String = label)

/**
 * A comma-separated field the user picks from instead of typing.
 *
 * These fed the recommendation engines directly, and a typo or a plural the vocabulary did not
 * know simply failed to match, with nothing on screen to say so: "dumbells" excluded every
 * dumbbell exercise exactly as if the user owned none. Picking from a list cannot be spelled
 * wrong.
 *
 * Anything already saved that is not on the list is kept and shown as a selected chip, so a
 * profile filled in before this existed does not quietly lose what it had.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiSelectField(
    label: String,
    help: String,
    options: List<ChipOption>,
    selected: String,
    onChange: (String) -> Unit
) {
    val chosen = selected.split(",").map(String::trim).filter(String::isNotEmpty)
    val known = options.map { it.value.lowercase() }
    val extras = chosen.filterNot { it.lowercase() in known }

    fun toggle(value: String) {
        val isOn = chosen.any { it.equals(value, ignoreCase = true) }
        val next = if (isOn) {
            chosen.filterNot { it.equals(value, ignoreCase = true) }
        } else {
            chosen + value
        }
        onChange(next.joinToString(", "))
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(
            text = help,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = chosen.any { it.equals(option.value, ignoreCase = true) },
                    onClick = { toggle(option.value) },
                    label = { Text(option.label) }
                )
            }
            extras.forEach { extra ->
                FilterChip(
                    selected = true,
                    onClick = { toggle(extra) },
                    label = { Text(extra) }
                )
            }
        }
    }
}

/** Matches the vocabulary MealRules maps onto Spoonacular's intolerances. */
private val DIETARY_RESTRICTIONS = listOf(
    ChipOption("Dairy"),
    ChipOption("Eggs", "egg"),
    ChipOption("Gluten"),
    ChipOption("Grain"),
    ChipOption("Peanuts", "peanut"),
    ChipOption("Seafood"),
    ChipOption("Sesame"),
    ChipOption("Shellfish"),
    ChipOption("Soy"),
    ChipOption("Sulfites", "sulfite"),
    ChipOption("Tree nuts", "tree nut"),
    ChipOption("Wheat")
).map { ChipOption(it.label, it.value.lowercase()) }

/** The words the exercise API uses, so WorkoutRules.hasEquipment can match them. */
private val WORKOUT_EQUIPMENT = listOf(
    ChipOption("Body weight", "body weight"),
    ChipOption("Dumbbells", "dumbbell"),
    ChipOption("Barbell", "barbell"),
    ChipOption("Kettlebell", "kettlebell"),
    ChipOption("Resistance band", "band"),
    ChipOption("Cable machine", "cable"),
    ChipOption("Leverage machine", "leverage machine"),
    ChipOption("Smith machine", "smith machine"),
    ChipOption("Stability ball", "stability ball"),
    ChipOption("Medicine ball", "medicine ball"),
    ChipOption("Jump rope", "rope"),
    ChipOption("Stationary bike", "stationary bike"),
    ChipOption("Full gym", "gym")
)
