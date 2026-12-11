package sheridan.dheripu.fitnutrition.model

/** Shared, provider-independent context and request/response contracts for recommendation work. */
data class MealRecommendationContext(
    val fitnessGoal: String?,
    val dailyCalorieTarget: Int?,
    val dailyProteinTarget: Int?,
    val dietaryPreference: String?,
    val dietaryRestrictions: List<String>,
    val recentMeals: List<MealHistoryItem>,
    val historyNote: String? = null,
    /** Quiz answers: flavour attribute keys liked and disliked. */
    val likedFlavours: List<String> = emptyList(),
    val dislikedFlavours: List<String> = emptyList(),
    /** Feedback and meals before this time no longer shape the taste profile. */
    val tasteResetAt: Long = 0L
)

data class MealHistoryItem(
    val name: String,
    val calories: Int,
    val proteinGrams: Double,
    val loggedAtEpochMillis: Long,
    /** 0 when the meal was logged by hand rather than from a recipe. */
    val recipeId: Int = 0
)

data class WorkoutRecommendationContext(
    val fitnessGoal: String?,
    val activityLevel: String?,
    val availableEquipment: List<String>,
    val recentWorkouts: List<WorkoutHistoryItem>,
    val historyNote: String? = null,
    val daysPerWeek: Int? = null,
    val sessionMinutes: Int? = null,
    val injuries: List<String> = emptyList(),
    val favouriteEquipment: List<String> = emptyList(),
    /** Feedback before this time no longer shapes the training-style profile. */
    val tasteResetAt: Long = 0L
)

data class WorkoutHistoryItem(
    val exerciseName: String,
    val sets: Int,
    val repetitions: Int,
    val durationMinutes: Int,
    val completedAtEpochMillis: Long,
    val bodyPart: String = "",
    val exerciseId: String = "",
    val loadKg: Double = 0.0,
    /** Reps in reserve; -1 when not recorded. */
    val rir: Int = -1
)

data class RecommendationRequest<T>(
    val schemaVersion: Int = 1,
    val recommendationType: String,
    val context: T,
    val instruction: String
)

data class RecommendationResponse<T>(
    val schemaVersion: Int = 1,
    val recommendations: List<T>,
    val rationale: String,
    /**
     * Something the user should know even though suggestions were produced, such as candidates
     * their profile excluded. Shown alongside the results; [rationale] only surfaces when there
     * are none.
     */
    val advisory: String? = null,
    /**
     * The next best candidates, ranked, that did not make the shown list.
     *
     * Reason: dismissing a suggestion used to leave a gap, and five dismissals left none at
     * all, with a refresh offering nothing because the same page came back and everything on
     * it was suppressed. Keeping the remainder means a dismissal can be filled from what the
     * engine already ranked, with no second request.
     */
    val reserves: List<T> = emptyList()
)

data class MealSuggestion(
    val name: String,
    val description: String,
    val ingredients: List<String>,
    val estimatedCalories: Int?,
    val estimatedProteinGrams: Double?
)

data class WorkoutSuggestion(
    val name: String,
    val exercises: List<WorkoutExerciseSuggestion>,
    val rationale: String
)

data class WorkoutExerciseSuggestion(
    val name: String,
    val sets: Int?,
    val repetitions: Int?,
    val durationMinutes: Int?
)

sealed interface ContextPreparation<out T> {
    data class Ready<T>(val value: T) : ContextPreparation<T>
    data class NeedsProfile(val missingFields: List<String>) : ContextPreparation<Nothing>
}

/** Builds validated sample-ready contexts; live AI integration is deliberately out of scope. */
object RecommendationContextFactory {
    fun meal(
        profile: User?,
        history: List<NutritionLog>,
        historyWarning: String? = null
    ): ContextPreparation<RecommendationRequest<MealRecommendationContext>> {
        if (profile == null) return ContextPreparation.NeedsProfile(listOf("nutrition profile"))

        val missing = buildList {
            if (profile.dietaryPreference.isBlank()) add("dietary preference")
            if (profile.dailyCalorieTarget.isNotBlank() &&
                profile.dailyCalorieTarget.toIntOrNull()?.let { it > 0 } != true
            ) add("valid daily calorie target")
            if (profile.dailyProteinTarget.isNotBlank() &&
                profile.dailyProteinTarget.toIntOrNull()?.let { it > 0 } != true
            ) add("valid daily protein target")
        }
        if (missing.isNotEmpty()) return ContextPreparation.NeedsProfile(missing)

        val context = MealRecommendationContext(
            fitnessGoal = profile.fitnessGoal.takeIf(String::isNotBlank),
            dailyCalorieTarget = profile.dailyCalorieTarget.toIntOrNull(),
            dailyProteinTarget = profile.dailyProteinTarget.toIntOrNull(),
            dietaryPreference = profile.dietaryPreference,
            dietaryRestrictions = profile.dietaryRestrictions,
            recentMeals = history.sortedByDescending { it.loggedAt }
                .take(MAX_HISTORY_ITEMS).map {
                MealHistoryItem(
                    name = it.mealName,
                    calories = it.calories,
                    proteinGrams = it.proteinGrams,
                    loggedAtEpochMillis = it.loggedAt,
                    recipeId = it.recipeId
                )
            },
            historyNote = historyWarning ?: history.takeIf { it.isEmpty() }
                ?.let { "No meal history yet; use profile preferences and targets only." },
            likedFlavours = profile.likedFlavours,
            dislikedFlavours = profile.dislikedFlavours,
            tasteResetAt = profile.tasteResetAt
        )
        return ContextPreparation.Ready(
            RecommendationRequest(
                recommendationType = "meal",
                context = context,
                instruction = "Suggest balanced meals that respect the user's dietary needs."
            )
        )
    }

    fun workout(
        profile: User?,
        history: List<WorkoutItem>,
        historyWarning: String? = null
    ): ContextPreparation<RecommendationRequest<WorkoutRecommendationContext>> {
        if (profile == null) return ContextPreparation.NeedsProfile(listOf("fitness profile"))

        val missing = buildList {
            if (profile.fitnessGoal.isBlank()) add("fitness goal")
            if (profile.activityLevel.isBlank()) add("activity level")
            if (profile.availableEquipment.isEmpty()) add("available equipment")
        }
        if (missing.isNotEmpty()) return ContextPreparation.NeedsProfile(missing)

        val context = WorkoutRecommendationContext(
            fitnessGoal = profile.fitnessGoal,
            activityLevel = profile.activityLevel,
            availableEquipment = profile.availableEquipment,
            recentWorkouts = history.sortedByDescending { it.completedAt }
                .take(MAX_HISTORY_ITEMS).map {
                WorkoutHistoryItem(
                    exerciseName = it.exercise.name,
                    sets = it.sets,
                    repetitions = it.reps,
                    durationMinutes = it.time,
                    completedAtEpochMillis = it.completedAt,
                    bodyPart = it.exercise.bodyPart,
                    exerciseId = it.exercise.id,
                    loadKg = it.loadKg,
                    rir = it.rir
                )
            },
            historyNote = historyWarning ?: history.takeIf { it.isEmpty() }
                ?.let { "No workout history yet; use goals, activity level, and equipment only." },
            daysPerWeek = profile.daysPerWeek.toIntOrNull(),
            sessionMinutes = profile.sessionMinutes.toIntOrNull(),
            injuries = profile.injuries,
            favouriteEquipment = profile.favouriteEquipment,
            tasteResetAt = profile.tasteResetAt
        )
        return ContextPreparation.Ready(
            RecommendationRequest(
                recommendationType = "workout",
                context = context,
                instruction = "Suggest a safe plan matched to the user's goals, ability, equipment, and history."
            )
        )
    }

    private const val MAX_HISTORY_ITEMS = 10
}
