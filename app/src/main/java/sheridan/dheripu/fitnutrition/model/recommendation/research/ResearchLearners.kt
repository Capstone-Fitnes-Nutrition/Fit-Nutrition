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
    /** Reward per reaction (HeartSteps-style bandit reward). */
    fun rewardOf(action: FeedbackAction): Double? = when (action) {
        FeedbackAction.COMPLETED -> 1.0
        FeedbackAction.ACCEPTED -> 0.7
        FeedbackAction.DISMISSED -> 0.0
        FeedbackAction.SHOWN, FeedbackAction.RESTORED -> null
    }

    fun replay(
        prior: BayesianLinearLearner,
        featureKeys: List<String>,
        type: RecommendationType,
        events: List<RecommendationFeedback>
    ): BayesianLinearLearner {
        val learner = prior.copy()
        val restoredAfter = events.filter { it.action == FeedbackAction.RESTORED }
            .groupBy { it.itemId }
            .mapValues { (_, list) -> list.maxOf { it.createdAt } }
        events.asSequence()
            .filter { it.type == type }
            .sortedBy { it.createdAt }
            .forEach { event ->
                val reward = rewardOf(event.action) ?: return@forEach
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
