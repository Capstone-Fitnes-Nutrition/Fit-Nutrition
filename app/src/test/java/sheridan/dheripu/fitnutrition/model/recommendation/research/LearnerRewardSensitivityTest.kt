package sheridan.dheripu.fitnutrition.model.recommendation.research

import org.junit.Assert.assertEquals
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.recommendation.FeedbackAction
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationFeedback
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationType
import sheridan.dheripu.fitnutrition.model.recommendation.UserPreferenceProfile

/** The 0.7 reward for a like is a design choice; the meal ranking must not depend on it. */
class LearnerRewardSensitivityTest {

    @Test
    fun mealRankingIsTheSameForALikeRewardOfHalfSevenTenthsOrNineTenths() {
        val catalogue = MealEngineV2Test.catalogue()
        val engine = MealEngineV2(catalogue)
        val shown = engine.recommend(MealEngineV2Test.context(), emptyList(), UserPreferenceProfile(), MealEngineV2Test.NOW)
        val options = shown.recommendations + shown.reserves
        // The user likes the first suggestion three times and skips the last one twice.
        val events = (0 until 3).map { like(options.first().itemId, options.first().score.features, it.toLong()) } +
            (3 until 5).map { skip(options.last().itemId, options.last().score.features, it.toLong()) }

        val orders = listOf(0.5, 0.7, 0.9).map { reward ->
            val w = LearnerReplay.replay(engine.prior(), MealEngineV2.FEATURES, RecommendationType.MEAL, events, reward).mean()
            options.sortedByDescending { o -> MealEngineV2.FEATURES.indices.sumOf { w[it] * (o.score.features[MealEngineV2.FEATURES[it]] ?: 0.0) } }
                .map { it.itemId }
        }
        assertEquals(orders[1], orders[0])
        assertEquals(orders[1], orders[2])
    }

    @Test
    fun completedAndSkippedFollowTheDidOrDidNotReward() {
        assertEquals(1.0, LearnerReplay.rewardOf(FeedbackAction.COMPLETED) ?: -1.0, 0.0)
        assertEquals(0.0, LearnerReplay.rewardOf(FeedbackAction.DISMISSED) ?: -1.0, 0.0)
        assertEquals(LearnerReplay.LIKED_REWARD, LearnerReplay.rewardOf(FeedbackAction.ACCEPTED) ?: -1.0, 0.0)
    }

    private fun like(id: String, x: Map<String, Double>, t: Long) = RecommendationFeedback(
        type = RecommendationType.MEAL, itemId = id, action = FeedbackAction.ACCEPTED,
        scoreSnapshot = x, createdAt = MealEngineV2Test.NOW + t
    )

    private fun skip(id: String, x: Map<String, Double>, t: Long) = RecommendationFeedback(
        type = RecommendationType.MEAL, itemId = id, action = FeedbackAction.DISMISSED,
        scoreSnapshot = x, createdAt = MealEngineV2Test.NOW + t
    )
}
