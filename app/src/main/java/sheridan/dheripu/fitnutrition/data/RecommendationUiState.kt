package sheridan.dheripu.fitnutrition.data

import sheridan.dheripu.fitnutrition.model.health.Readiness
import sheridan.dheripu.fitnutrition.model.recommendation.MealPick
import sheridan.dheripu.fitnutrition.model.recommendation.PrescribedExercise
import sheridan.dheripu.fitnutrition.model.recommendation.ScoredRecommendation

/** What a recommendation card shows. */
sealed interface RecommendationUiState {
    data object Idle : RecommendationUiState
    data object Loading : RecommendationUiState
    data object SignedOut : RecommendationUiState
    data class NeedsProfile(val missingFields: List<String>) : RecommendationUiState
    data class Error(val message: String) : RecommendationUiState

    /** Shared fields for the meal and workout states. */
    sealed interface Suggestions : RecommendationUiState {
        val note: String?
        val handledIds: Set<String>
        val notice: String?

        /** Dismissed items, newest first. */
        val dismissedIds: List<String>

        /** Item the undo button would bring back. */
        val undoableId: String?

        /** True if there are spare ranked items to fill a dismissed slot. */
        val hasReserves: Boolean
    }

    /** [handledIds] are already logged items, [dismissed] are kept so they can be restored. */
    data class Meals(
        val items: List<ScoredRecommendation<MealPick>>,
        override val note: String?,
        override val handledIds: Set<String> = emptySet(),
        override val notice: String? = null,
        val dismissed: List<ScoredRecommendation<MealPick>> = emptyList(),
        override val undoableId: String? = null,
        val reserves: List<ScoredRecommendation<MealPick>> = emptyList()
    ) : Suggestions {
        override val dismissedIds: List<String> get() = dismissed.map { it.recommendationId }
        override val hasReserves: Boolean get() = reserves.isNotEmpty()
    }

    data class Workout(
        val items: List<ScoredRecommendation<PrescribedExercise>>,
        override val note: String?,
        override val handledIds: Set<String> = emptySet(),
        override val notice: String? = null,
        val dismissed: List<ScoredRecommendation<PrescribedExercise>> = emptyList(),
        override val undoableId: String? = null,
        val reserves: List<ScoredRecommendation<PrescribedExercise>> = emptyList(),
        /** What the watch said about today; null when it was not checked. */
        val readiness: Readiness? = null
    ) : Suggestions {
        override val dismissedIds: List<String> get() = dismissed.map { it.recommendationId }
        override val hasReserves: Boolean get() = reserves.isNotEmpty()
    }
}
