package sheridan.dheripu.fitnutrition.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import sheridan.dheripu.fitnutrition.AuthManager
import sheridan.dheripu.fitnutrition.model.ContextPreparation
import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.MealRecommendationContext
import sheridan.dheripu.fitnutrition.model.Recipe
import sheridan.dheripu.fitnutrition.model.WorkoutRecommendationContext
import sheridan.dheripu.fitnutrition.model.NutritionLog
import sheridan.dheripu.fitnutrition.model.RecipeFilters
import sheridan.dheripu.fitnutrition.model.RecommendationResponse
import sheridan.dheripu.fitnutrition.model.WorkoutItem
import sheridan.dheripu.fitnutrition.model.recommendation.FeedbackAction
import sheridan.dheripu.fitnutrition.model.recommendation.SwipeDirection
import sheridan.dheripu.fitnutrition.model.recommendation.MealPick
import sheridan.dheripu.fitnutrition.model.recommendation.MealRecommendationEngine
import sheridan.dheripu.fitnutrition.model.recommendation.MealRules
import sheridan.dheripu.fitnutrition.model.recommendation.PreferenceLearner
import sheridan.dheripu.fitnutrition.model.recommendation.PrescribedExercise
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationEngine
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationFeedback
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationType
import sheridan.dheripu.fitnutrition.model.recommendation.ScoredRecommendation
import sheridan.dheripu.fitnutrition.model.recommendation.UserPreferenceProfile
import sheridan.dheripu.fitnutrition.model.recommendation.WorkoutRecommendationEngine
import sheridan.dheripu.fitnutrition.model.recommendation.WorkoutRules
import sheridan.dheripu.fitnutrition.model.recommendation.WorkoutTargetPlanner
import sheridan.dheripu.fitnutrition.repository.FirebaseRecommendationDataSource
import sheridan.dheripu.fitnutrition.repository.RecommendationDataException
import sheridan.dheripu.fitnutrition.repository.RecommendationDataSource
import sheridan.dheripu.fitnutrition.repository.TrainingSettings
import java.time.Instant
import java.time.ZoneId
import sheridan.dheripu.fitnutrition.model.health.Readiness
import sheridan.dheripu.fitnutrition.model.health.ReadinessRule
import sheridan.dheripu.fitnutrition.model.recommendation.ReadinessAdjustment
import sheridan.dheripu.fitnutrition.model.recommendation.research.Acsm2026

/**
 * Loads the context and candidates, ranks them with the engines, and logs what was shown
 * and what the user did with it.
 */
class RecommendationViewModel(
    private val dataSource: RecommendationDataSource = FirebaseRecommendationDataSource(),
    private val mealEngine: MealRecommendationEngine =
        MealRecommendationEngine(),
    private val workoutEngine: WorkoutRecommendationEngine =
        WorkoutRecommendationEngine(),
    /**
     * The trained research engines (ml/, assets/recsys/). Null means "use the rule-based
     * engine above": the flag is off, the assets did not load, or this is a unit test.
     * Called on [rankingDispatcher] because the first call loads the recipe catalogue.
     */
    private val researchMealEngine: () -> RecommendationEngine<MealRecommendationContext, Recipe, MealPick>? =
        { if (ResearchAssets.enabled) ResearchAssets.mealEngine else null },
    private val researchWorkoutEngine: (strictSplit: Boolean) -> RecommendationEngine<WorkoutRecommendationContext, Exercise, PrescribedExercise>? =
        { strict -> if (ResearchAssets.enabled) ResearchAssets.workoutEngine(strict) else null },
    /** The Profile screen's strict split rules switch (on by default). */
    private val strictSplit: () -> Boolean = { TrainingSettings.store.strictSplit.value },
    /** Where ranking runs: the on-device model is too slow for the main thread. */
    private val rankingDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = System::currentTimeMillis,
    private val userIdProvider: () -> String? = { AuthManager.currentUser?.uid }
) : ViewModel() {

    private val _state = MutableStateFlow<RecommendationUiState>(RecommendationUiState.Idle)
    val state: StateFlow<RecommendationUiState> = _state.asStateFlow()

    // dismissals from this session, so a refresh hides them even before Firestore saves
    private val sessionDismissals = mutableMapOf<String, Long>()

    // next recipe page, so refresh gets new recipes
    private var mealPage = 0

    fun loadMeals() = load { userId, previous ->
        when (val preparation = dataSource.mealContext(userId)) {
            is ContextPreparation.NeedsProfile ->
                RecommendationUiState.NeedsProfile(preparation.missingFields)
            is ContextPreparation.Ready -> {
                val context = preparation.value.context
                val research = withContext(rankingDispatcher) { researchMealEngine() }
                // Reason: the research engine ranks its own offline Food.com catalogue, so it
                // needs no Spoonacular page (and is not rate limited).
                val candidates = if (research != null) emptyList() else {
                    dataSource.recipeCandidates(filtersFor(context)).also {
                        mealPage = (mealPage + 1) % RECIPE_PAGES
                    }
                }
                val preferences = preferencesFor(userId)
                val response = withContext(rankingDispatcher) {
                    (research ?: mealEngine).recommend(context, candidates, preferences, clock())
                }
                recordShown(userId, RecommendationType.MEAL, response.recommendations)
                RecommendationUiState.Meals(
                    items = response.recommendations,
                    note = noteOf(context.historyNote, null, response),
                    dismissed = (previous as? RecommendationUiState.Meals)?.dismissed.orEmpty(),
                    reserves = response.reserves
                )
            }
        }
    }

    fun loadWorkout() = load { userId, previous ->
        when (val preparation = dataSource.workoutContext(userId)) {
            is ContextPreparation.NeedsProfile ->
                RecommendationUiState.NeedsProfile(preparation.missingFields)
            is ContextPreparation.Ready -> {
                val profileContext = preparation.value.context
                val syncedLevel = attempt { dataSource.latestActivityLevel() }
                val level = WorkoutRules.higherActivityLevel(
                    profileContext.activityLevel,
                    syncedLevel
                )
                val raisedBySync = syncedLevel != null && level != profileContext.activityLevel
                val context = profileContext.copy(activityLevel = level)
                val candidates = withEquipmentFallback(
                    context,
                    exercisesFor(WorkoutTargetPlanner.bodyPartsFor(context))
                )
                val preferences = preferencesFor(userId)
                val ranked = withContext(rankingDispatcher) {
                    (researchWorkoutEngine(strictSplit()) ?: workoutEngine)
                        .recommend(context, candidates, preferences, clock())
                }
                val readiness = readinessToday()
                val goal = Acsm2026.goalOf(context.fitnessGoal)
                val response = ranked.copy(
                    recommendations = ReadinessAdjustment.apply(readiness, goal, ranked.recommendations)
                )
                recordShown(userId, RecommendationType.WORKOUT, response.recommendations)
                val syncedNote = level.takeIf { raisedBySync }
                    ?.let { "Using today's synced activity level ($it), above your profile's." }
                RecommendationUiState.Workout(
                    items = response.recommendations,
                    note = noteOf(context.historyNote, syncedNote, response),
                    dismissed = (previous as? RecommendationUiState.Workout)?.dismissed
                        .orEmpty(),
                    reserves = ReadinessAdjustment.apply(readiness, goal, response.reserves),
                    readiness = readiness
                )
            }
        }
    }

    /** Sleep and resting heart rate from the watch, judged by the readiness rule. */
    private suspend fun readinessToday(): Readiness {
        val days = attempt { dataSource.recentHealthDays() }.orEmpty()
        val today = Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()).toLocalDate()
        return ReadinessRule.evaluate(today.toString(), days)
    }

    /** Logs the meal or exercise and saves it as positive feedback. */
    fun accept(recommendationId: String) {
        val userId = userIdProvider() ?: return
        when (val current = _state.value) {
            is RecommendationUiState.Meals -> current.items
                .firstOrNull { it.recommendationId == recommendationId }
                ?.let { acceptMeal(userId, it) }
            is RecommendationUiState.Workout -> current.items
                .firstOrNull { it.recommendationId == recommendationId }
                ?.let { completeExercise(userId, it) }
            else -> Unit
        }
    }

    /** Hides the suggestion (it can be undone) and saves negative feedback. */
    fun dismiss(recommendationId: String, reason: String = "") {
        val userId = userIdProvider() ?: return
        val dismissed = swapOut(recommendationId, keepForUndo = true) ?: return
        sessionDismissals[dismissed.item.itemId] = clock()
        record(userId, dismissed, FeedbackAction.DISMISSED, reason)
    }

    /**
     * A swipe right: the user likes the look of it but is not logging it yet. Records an
     * ACCEPTED event, which the research learner reads as a 0.7 reward, and moves the next
     * ranked suggestion into the freed slot. Nothing is logged to the diary.
     */
    fun like(recommendationId: String) {
        val userId = userIdProvider() ?: return
        val liked = swapOut(recommendationId, keepForUndo = false) ?: return
        record(userId, liked, FeedbackAction.ACCEPTED)
    }

    /** Routes a swipe to the matching feedback. */
    fun swipe(recommendationId: String, direction: SwipeDirection) = when (direction) {
        SwipeDirection.RIGHT -> like(recommendationId)
        SwipeDirection.LEFT -> dismiss(recommendationId)
    }

    private class SwappedOut(
        val item: ScoredRecommendation<*>,
        val type: RecommendationType,
        val replacement: ScoredRecommendation<*>?
    )

    /**
     * Takes a suggestion off the card and fills the slot from the reserves.
     *
     * Reason: a dismissal used to leave a gap, and enough of them emptied the card with nothing
     * to refill it. The engine already ranked more than it showed, so the next best one takes
     * the freed slot without another request.
     */
    private fun swapOut(recommendationId: String, keepForUndo: Boolean): SwappedOut? {
        return when (val current = _state.value) {
            is RecommendationUiState.Meals -> {
                val item = current.items.firstOrNull { it.recommendationId == recommendationId }
                    ?: return null
                val replacement = current.reserves.firstOrNull()
                _state.value = current.copy(
                    items = current.items - item + listOfNotNull(replacement),
                    reserves = current.reserves.drop(1),
                    dismissed = if (keepForUndo) listOf(item) + current.dismissed
                        else current.dismissed,
                    undoableId = if (keepForUndo) recommendationId else current.undoableId,
                    notice = refilledNotice(replacement?.item?.recipe?.title, current.reserves)
                )
                SwappedOut(item, RecommendationType.MEAL, replacement)
            }
            is RecommendationUiState.Workout -> {
                val item = current.items.firstOrNull { it.recommendationId == recommendationId }
                    ?: return null
                val replacement = current.reserves.firstOrNull()
                _state.value = current.copy(
                    items = current.items - item + listOfNotNull(replacement),
                    reserves = current.reserves.drop(1),
                    dismissed = if (keepForUndo) listOf(item) + current.dismissed
                        else current.dismissed,
                    undoableId = if (keepForUndo) recommendationId else current.undoableId,
                    notice = refilledNotice(
                        replacement?.item?.exercise?.name?.replaceFirstChar(Char::uppercase),
                        current.reserves
                    )
                )
                SwappedOut(item, RecommendationType.WORKOUT, replacement)
            }
            else -> null
        }
    }

    /**
     * Logs the reaction, and that a replacement was shown, in one coroutine. Logging is a
     * suspend call, so the swap itself happens first in [swapOut].
     */
    private fun record(
        userId: String,
        out: SwappedOut,
        action: FeedbackAction,
        reason: String = ""
    ) {
        viewModelScope.launch {
            attempt {
                dataSource.recordFeedback(userId, listOf(event(out.item, out.type, action, reason)))
            }
            out.replacement?.let { attempt { recordShown(userId, out.type, listOf(it)) } }
        }
    }

    private fun refilledNotice(replacementName: String?, reservesBefore: List<*>): String? =
        when {
            replacementName != null -> "Swapped in $replacementName."
            reservesBefore.isEmpty() -> "That was the last ranked suggestion. Refresh for more."
            else -> null
        }

    /** Undo for dismiss. Puts the item back and logs RESTORED. */
    fun restore(recommendationId: String) {
        val userId = userIdProvider() ?: return
        val (restored, type) = when (val current = _state.value) {
            is RecommendationUiState.Meals -> {
                val item = current.dismissed
                    .firstOrNull { it.recommendationId == recommendationId } ?: return
                _state.value = current.copy(
                    items = (current.items + item).sortedByDescending { it.score.total },
                    dismissed = current.dismissed - item,
                    undoableId = current.undoableId.takeIf { it != recommendationId },
                    notice = null
                )
                item to RecommendationType.MEAL
            }
            is RecommendationUiState.Workout -> {
                val item = current.dismissed
                    .firstOrNull { it.recommendationId == recommendationId } ?: return
                _state.value = current.copy(
                    items = (current.items + item).sortedByDescending { it.score.total },
                    dismissed = current.dismissed - item,
                    undoableId = current.undoableId.takeIf { it != recommendationId },
                    notice = null
                )
                item to RecommendationType.WORKOUT
            }
            else -> return
        }
        sessionDismissals.remove(restored.itemId)
        viewModelScope.launch {
            attempt {
                dataSource.recordFeedback(
                    userId, listOf(event(restored, type, FeedbackAction.RESTORED))
                )
            }
        }
    }

    fun clearUndo() {
        _state.update { state ->
            when (state) {
                is RecommendationUiState.Meals -> state.copy(undoableId = null)
                is RecommendationUiState.Workout -> state.copy(undoableId = null)
                else -> state
            }
        }
    }

    private fun acceptMeal(userId: String, pick: ScoredRecommendation<MealPick>) {
        viewModelScope.launch {
            val meal = pick.item
            val logged = attempt {
                dataSource.logMeal(
                    userId,
                    NutritionLog(
                        recipeId = meal.recipe.id,
                        mealName = meal.recipe.title,
                        calories = meal.calories,
                        proteinGrams = meal.proteinGrams,
                        carbohydratesGrams = meal.carbohydratesGrams,
                        fatGrams = meal.fatGrams,
                        loggedAt = clock()
                    )
                )
            } != null
            if (logged) {
                attempt {
                    dataSource.recordFeedback(
                        userId,
                        listOf(event(pick, RecommendationType.MEAL, FeedbackAction.ACCEPTED))
                    )
                }
            }
            _state.update { state ->
                if (state !is RecommendationUiState.Meals) return@update state
                if (logged) {
                    state.copy(handledIds = state.handledIds + pick.recommendationId,
                        notice = "Logged ${meal.recipe.title}.")
                } else {
                    state.copy(notice = "Couldn't log ${meal.recipe.title}. Try again.")
                }
            }
        }
    }

    private fun completeExercise(userId: String, pick: ScoredRecommendation<PrescribedExercise>) {
        viewModelScope.launch {
            val prescription = pick.item
            val logged = attempt {
                dataSource.logWorkout(
                    userId,
                    WorkoutItem(
                        exercise = prescription.exercise,
                        sets = prescription.sets,
                        reps = prescription.reps,
                        time = prescription.durationMinutes,
                        // Logged as prescribed; a "how hard was it" prompt for the real RIR
                        // is the next step (see ml/ANDROID_INTEGRATION.md).
                        loadKg = prescription.loadKg ?: 0.0,
                        rir = prescription.targetRir ?: -1,
                        completedAt = clock()
                    )
                )
            } != null
            if (logged) {
                attempt {
                    dataSource.recordFeedback(
                        userId,
                        listOf(event(pick, RecommendationType.WORKOUT, FeedbackAction.COMPLETED))
                    )
                }
            }
            _state.update { state ->
                if (state !is RecommendationUiState.Workout) return@update state
                val name = prescription.exercise.name
                if (logged) {
                    state.copy(handledIds = state.handledIds + pick.recommendationId,
                        notice = "Logged $name.")
                } else {
                    state.copy(notice = "Couldn't log $name. Try again.")
                }
            }
        }
    }

    // passes the old state to the block, since the flow is already Loading by then
    private fun load(block: suspend (String, RecommendationUiState) -> RecommendationUiState) {
        val userId = userIdProvider()
        if (userId == null) {
            _state.value = RecommendationUiState.SignedOut
            return
        }
        val previous = _state.value
        _state.value = RecommendationUiState.Loading
        viewModelScope.launch {
            _state.value = try {
                block(userId, previous)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                RecommendationUiState.Error(error.message ?: "Unable to load recommendations")
            }
        }
    }

    private suspend fun exercisesFor(bodyParts: List<String>): List<Exercise> {
        var lastError: Exception? = null
        val loaded = bodyParts.mapNotNull { bodyPart ->
            try {
                dataSource.exerciseCandidates(bodyPart)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                lastError = error
                null
            }
        }
        if (loaded.isEmpty()) {
            throw RecommendationDataException(
                lastError?.message ?: "Exercise library unavailable. Try again."
            )
        }
        return loaded.flatten()
    }

    // if no body part exercise passes the filters, search by the user's equipment instead
    private suspend fun withEquipmentFallback(
        context: WorkoutRecommendationContext,
        candidates: List<Exercise>
    ): List<Exercise> {
        val usable = candidates.any { exercise ->
            WorkoutRules.all.all { rule -> rule.keep(context, exercise) }
        }
        if (usable) return candidates
        val extra = WorkoutRules.fallbackEquipment(context).flatMap { equipment ->
            attempt { dataSource.exercisesForEquipment(equipment) }.orEmpty()
        }
        return candidates + extra
    }

    // learned preferences plus this session's dismissals
    private suspend fun preferencesFor(userId: String): UserPreferenceProfile {
        val now = clock()
        sessionDismissals.entries
            .removeAll { now - it.value >= PreferenceLearner.DISMISSAL_WINDOW_MILLIS }
        val learned = PreferenceLearner.build(
            attempt { dataSource.recentFeedback(userId) }.orEmpty(), now
        )
        return learned.copy(
            dismissedItemIds = learned.dismissedItemIds + sessionDismissals.keys
        )
    }

    private suspend fun recordShown(
        userId: String,
        type: RecommendationType,
        shown: List<ScoredRecommendation<*>>
    ) {
        if (shown.isEmpty()) return
        attempt {
            dataSource.recordFeedback(userId, shown.map { event(it, type, FeedbackAction.SHOWN) })
        }
    }

    private fun event(
        recommendation: ScoredRecommendation<*>,
        type: RecommendationType,
        action: FeedbackAction,
        reason: String = ""
    ) = RecommendationFeedback(
        recommendationId = recommendation.recommendationId,
        type = type,
        itemId = recommendation.itemId,
        action = action,
        tags = recommendation.tags,
        reason = reason,
        scoreSnapshot = recommendation.score.features + (TOTAL_SCORE to recommendation.score.total),
        createdAt = clock()
    )

    /**
     * Filters for the Spoonacular search (diet, intolerances, max calories) so the API
     * filters too. The page moves on each load so refresh shows new recipes.
     */
    private fun filtersFor(context: MealRecommendationContext): RecipeFilters {
        val preference = context.dietaryPreference.orEmpty().trim()
        val diet = when {
            preference.isBlank() ||
                preference.equals(MealRules.NO_PREFERENCE, ignoreCase = true) -> null
            else -> preference.lowercase().replace("-", " ")
        }
        val mealCalories = MealRules.targets(context, clock(), ZoneId.systemDefault()).calories
        return RecipeFilters(
            maxCalories = mealCalories * CALORIE_HEADROOM,
            diet = diet,
            intolerances = MealRules.spoonacularIntolerances(context.dietaryRestrictions),
            offset = mealPage * RECIPE_PAGE_SIZE
        )
    }

    private fun noteOf(
        historyNote: String?,
        sourceNote: String?,
        response: RecommendationResponse<*>
    ): String? = listOfNotNull(
        historyNote,
        sourceNote,
        response.advisory,
        response.rationale.takeIf { response.recommendations.isEmpty() }
    ).joinToString(" ").ifBlank { null }

    // for optional steps, returns null on failure instead of failing everything
    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val TOTAL_SCORE = "total"

        // search up to 2x the meal target so we still get enough recipes
        const val CALORIE_HEADROOM = 2
        const val RECIPE_PAGE_SIZE = 20
        const val RECIPE_PAGES = 5
    }
}
