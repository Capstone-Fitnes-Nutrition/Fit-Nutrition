package sheridan.dheripu.fitnutrition.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sheridan.dheripu.fitnutrition.AuthManager
import sheridan.dheripu.fitnutrition.model.ContextPreparation
import sheridan.dheripu.fitnutrition.model.recommendation.PreferenceLearner
import sheridan.dheripu.fitnutrition.repository.FirebaseRecommendationDataSource
import sheridan.dheripu.fitnutrition.repository.RecommendationDataSource

/** What the profile screen shows about the trained engines' view of the user. */
data class TasteProfileUiState(
    val available: Boolean = false,
    val loading: Boolean = false,
    val likes: List<String> = emptyList(),
    val avoids: List<String> = emptyList(),
    val styleLikes: List<String> = emptyList(),
    val styleAvoids: List<String> = emptyList()
)

/**
 * Makes the research engines visible: the flavour profile (what the meal engine thinks the
 * user likes and avoids) and the training style (the workout learner's equipment and
 * body-part weights). Both are recomputed from the same feedback log the engines use.
 */
class TasteProfileViewModel(
    private val dataSource: RecommendationDataSource = FirebaseRecommendationDataSource()
) : ViewModel() {
    private val _state = MutableStateFlow(TasteProfileUiState())
    val state: StateFlow<TasteProfileUiState> = _state.asStateFlow()

    fun refresh() {
        val userId = AuthManager.currentUser?.uid ?: return
        if (!ResearchAssets.enabled) {
            _state.value = TasteProfileUiState(available = false)
            return
        }
        _state.value = _state.value.copy(loading = true)
        viewModelScope.launch {
            _state.value = try {
                val meal = (dataSource.mealContext(userId) as? ContextPreparation.Ready)?.value?.context
                val workout = (dataSource.workoutContext(userId) as? ContextPreparation.Ready)?.value?.context
                val preferences = PreferenceLearner.build(
                    runCatching { dataSource.recentFeedback(userId) }.getOrDefault(emptyList())
                )
                withContext(Dispatchers.Default) {
                    val flavour = meal?.let { ResearchAssets.mealEngine?.profileFor(it, preferences) }
                    val style = workout?.let { ResearchAssets.workoutEngine(strictSplit = true)?.styleOf(it, preferences) }.orEmpty()
                    TasteProfileUiState(
                        available = ResearchAssets.mealEngine != null || ResearchAssets.workouts != null,
                        likes = flavour?.topLikes(TOP).orEmpty().map { it.first },
                        avoids = flavour?.topAvoids(TOP).orEmpty().map { it.first },
                        styleLikes = style.filter { it.second > MIN_STYLE }.take(TOP).map { it.first.cap() },
                        styleAvoids = style.filter { it.second < -MIN_STYLE }.takeLast(TOP).reversed().map { it.first.cap() }
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                TasteProfileUiState(available = true)
            }
        }
    }

    private fun String.cap() = replaceFirstChar(Char::uppercase)

    private companion object {
        const val TOP = 5
        const val MIN_STYLE = 0.01
    }
}
