package sheridan.dheripu.fitnutrition.model.recommendation.research

import sheridan.dheripu.fitnutrition.model.recommendation.FeedbackAction
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationFeedback
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationType

/**
 * Rebuilds a user's learner from their feedback log.
 *
 * Every suggestion stores the feature values the user saw (RecommendationFeedback
 * .scoreSnapshot), so the posterior can be recomputed from the prior plus the log at any time.
 * That keeps the learner consistent across devices with nothing extra to store.
 */
object LearnerReplay {
    /**
     * Reward for a like or right swipe. Completed = 1 and skipped = 0 follow HeartSteps'
     * did/didn't reward (Liao et al. 2020). 0.7 for a like is a **design choice**: the real logs
     * hold only completions, so it cannot be estimated. LearnerRewardSensitivityTest shows the
     * picks are the same at 0.5, 0.7 and 0.9.
     */
    const val LIKED_REWARD = 0.7

    /** Reward per reaction (HeartSteps-style bandit reward). */
    fun rewardOf(action: FeedbackAction, likedReward: Double = LIKED_REWARD): Double? = when (action) {
        FeedbackAction.COMPLETED -> 1.0
        FeedbackAction.ACCEPTED -> likedReward
        FeedbackAction.DISMISSED -> 0.0
        FeedbackAction.SHOWN, FeedbackAction.RESTORED -> null
    }

    fun replay(
        prior: BayesianLinearLearner,
        featureKeys: List<String>,
        type: RecommendationType,
        events: List<RecommendationFeedback>,
        likedReward: Double = LIKED_REWARD
    ): BayesianLinearLearner {
        val learner = prior.copy()
        val restoredAfter = events.filter { it.action == FeedbackAction.RESTORED }
            .groupBy { it.itemId }
            .mapValues { (_, list) -> list.maxOf { it.createdAt } }
        events.asSequence()
            .filter { it.type == type }
            .sortedBy { it.createdAt }
            .forEach { event ->
                val reward = rewardOf(event.action, likedReward) ?: return@forEach
                // A dismissal the user took back says nothing about the item.
                if (event.action == FeedbackAction.DISMISSED &&
                    (restoredAfter[event.itemId] ?: Long.MIN_VALUE) >= event.createdAt
                ) return@forEach
                if (featureKeys.none { it in event.scoreSnapshot }) return@forEach
                val x = DoubleArray(featureKeys.size) { event.scoreSnapshot[featureKeys[it]] ?: 0.0 }
                learner.update(x, reward)
            }
        return learner
    }
}
