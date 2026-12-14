package sheridan.dheripu.fitnutrition.repository

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import sheridan.dheripu.fitnutrition.model.ContextPreparation
import sheridan.dheripu.fitnutrition.data.ExerciseApiService
import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.HealthMetrics
import sheridan.dheripu.fitnutrition.model.MealRecommendationContext
import sheridan.dheripu.fitnutrition.model.NutritionLog
import sheridan.dheripu.fitnutrition.model.Recipe
import sheridan.dheripu.fitnutrition.model.RecipeFilters
import sheridan.dheripu.fitnutrition.model.RecommendationRequest
import sheridan.dheripu.fitnutrition.model.WorkoutItem
import sheridan.dheripu.fitnutrition.model.WorkoutRecommendationContext
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationFeedback
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

typealias MealPreparation = ContextPreparation<RecommendationRequest<MealRecommendationContext>>
typealias WorkoutPreparation =
    ContextPreparation<RecommendationRequest<WorkoutRecommendationContext>>

/** Everything the recommendation screen reads or writes. Errors are thrown as exceptions. */
interface RecommendationDataSource {
    suspend fun mealContext(userId: String): MealPreparation
    suspend fun workoutContext(userId: String): WorkoutPreparation
    suspend fun recipeCandidates(filters: RecipeFilters): List<Recipe>
    suspend fun exerciseCandidates(bodyPart: String): List<Exercise>

    suspend fun exercisesForEquipment(equipment: String): List<Exercise>

    /** Today's synced activity level, or null if nothing synced today. */
    suspend fun latestActivityLevel(): String?

    /**
     * Today and the days before it, for the readiness rule (sleep and resting heart rate).
     * Empty when nothing is known.
     */
    suspend fun recentHealthDays(): List<HealthMetrics> = emptyList()
    suspend fun recentFeedback(userId: String): List<RecommendationFeedback>
    suspend fun recordFeedback(userId: String, events: List<RecommendationFeedback>)
    suspend fun logMeal(userId: String, log: NutritionLog)
    suspend fun logWorkout(userId: String, item: WorkoutItem)
}

class RecommendationDataException(message: String) : Exception(message)

/** Wraps the callback-based repositories as suspend functions. */
class FirebaseRecommendationDataSource(
    private val contextRepository: RecommendationContextRepository =
        RecommendationContextRepository(),
    private val recipeRepository: RecipeRepository = RecipeRepository(),
    private val fitnessRepository: FitnessRepository = FitnessRepository(),
    private val healthRepository: HealthRepository = HealthRepository(),
    private val feedbackRepository: RecommendationFeedbackRepository =
        RecommendationFeedbackRepository(),
    private val nutritionRepository: NutritionRepository = NutritionRepository(),
    private val workoutRepository: WorkoutRepository = WorkoutRepository()
) : RecommendationDataSource {

    override suspend fun mealContext(userId: String): MealPreparation = callback { done, fail ->
        contextRepository.prepareMeal(userId, done, fail)
    }

    override suspend fun workoutContext(userId: String): WorkoutPreparation =
        callback { done, fail -> contextRepository.prepareWorkout(userId, done, fail) }

    override suspend fun recipeCandidates(filters: RecipeFilters): List<Recipe> =
        recipeRepository.searchRecipes(filters)

    override suspend fun exerciseCandidates(bodyPart: String): List<Exercise> {
        // Reason: one page is 10 exercises, mostly gym machines. A body-weight user was left
        // with a single usable exercise, so read a few pages before ranking.
        val all = mutableListOf<Exercise>()
        for (page in 0 until EXERCISE_PAGES) {
            val offset = page * ExerciseApiService.PAGE_SIZE
            val batch: List<Exercise> = callback { done, fail ->
                fitnessRepository.getExercisesByBodyPart(bodyPart, done, fail, offset)
            }
            all += batch
            if (batch.size < ExerciseApiService.PAGE_SIZE) break
        }
        return all.distinctBy { it.id }
    }

    override suspend fun exercisesForEquipment(equipment: String): List<Exercise> =
        callback { done, fail -> fitnessRepository.getExercisesByEquipment(equipment, done, fail) }

    override suspend fun latestActivityLevel(): String? {
        val metrics = withTimeoutOrNull(HEALTH_TIMEOUT_MILLIS) {
            healthRepository.observeHealthMetrics().first()
        }?.getOrNull() ?: return null
        return metrics.activityLevel.takeIf { metrics.steps > 0 && it != "UNKNOWN" }
    }

    override suspend fun recentHealthDays(): List<HealthMetrics> {
        // Reason: the Health tab's week wins when it has one, so a dev-panel scenario or the
        // sample week shows up here without writing anything to Firestore.
        RecentHealthStore.days.takeIf { it.isNotEmpty() }?.let { return it }
        return withTimeoutOrNull(HEALTH_TIMEOUT_MILLIS) {
            callback { done, fail -> healthRepository.recentDays(HEALTH_DAYS, done, fail) }
        }.orEmpty()
    }

    override suspend fun recentFeedback(userId: String): List<RecommendationFeedback> =
        callback { done, fail -> feedbackRepository.loadRecent(userId, FEEDBACK_LIMIT, done, fail) }

    override suspend fun recordFeedback(userId: String, events: List<RecommendationFeedback>) =
        callback { done, fail -> feedbackRepository.record(userId, events, { done(Unit) }, fail) }

    override suspend fun logMeal(userId: String, log: NutritionLog) = callback { done, fail ->
        nutritionRepository.addNutritionLog(userId, log, { done(Unit) }, fail)
    }

    override suspend fun logWorkout(userId: String, item: WorkoutItem) = callback { done, fail ->
        workoutRepository.addWorkout(userId, item, { done(Unit) }, fail)
    }

    private suspend fun <T> callback(
        start: (onSuccess: (T) -> Unit, onError: (String) -> Unit) -> Unit
    ): T = suspendCancellableCoroutine { continuation ->
        start(
            { value -> if (continuation.isActive) continuation.resume(value) },
            { message ->
                if (continuation.isActive) {
                    continuation.resumeWithException(RecommendationDataException(message))
                }
            }
        )
    }

    companion object {
        private const val FEEDBACK_LIMIT = 300L
        private const val HEALTH_TIMEOUT_MILLIS = 3_000L

        // today plus the 7-day resting HR baseline
        private const val HEALTH_DAYS = 8L
        private const val EXERCISE_PAGES = 4
    }
}
