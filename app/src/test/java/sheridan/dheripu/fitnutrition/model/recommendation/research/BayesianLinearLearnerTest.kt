package sheridan.dheripu.fitnutrition.model.recommendation.research

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.recommendation.FeedbackAction
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationFeedback
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationType
import kotlin.random.Random

class BayesianLinearLearnerTest {
    private fun prior() = BayesianLinearLearner.fromPrior(doubleArrayOf(0.5, -0.2), doubleArrayOf(4.0, 4.0))

    @Test
    fun meanStartsAtThePrior() {
        assertArrayEquals(doubleArrayOf(0.5, -0.2), prior().mean(), 1e-9)
    }

    @Test
    fun updateMatchesTheClosedFormPosterior() {
        val learner = prior()
        learner.update(doubleArrayOf(1.0, 0.0), 1.0)
        // P = 4 + 1/0.25 = 8, b = 4*0.5 + 1/0.25 = 6 -> mean 0.75 on the first weight
        assertEquals(0.75, learner.mean()[0], 1e-9)
        assertEquals(-0.2, learner.mean()[1], 1e-9)
    }

    @Test
    fun repeatedRewardsPullTheWeightTowardTheData() {
        val learner = prior()
        repeat(200) { learner.update(doubleArrayOf(0.0, 1.0), 1.0) }
        assertTrue(learner.mean()[1] > 0.95)
    }

    @Test
    fun samplingIsDeterministicForASeed() {
        val a = prior().sample(Random(42), 1.0)
        val b = prior().sample(Random(42), 1.0)
        assertArrayEquals(a, b, 0.0)
    }

    @Test
    fun zeroExplorationReturnsTheMean() {
        assertArrayEquals(prior().mean(), prior().sample(Random(1), 0.0), 1e-12)
    }

    @Test
    fun samplesSpreadWithThePosteriorVariance() {
        val learner = BayesianLinearLearner.fromPrior(doubleArrayOf(0.0), doubleArrayOf(4.0))
        val draws = (0 until 4000).map { learner.sample(Random(it), 1.0)[0] }
        val variance = draws.sumOf { it * it } / draws.size
        assertEquals(0.25, variance, 0.03) // 1 / precision
    }

    @Test
    fun stateRoundTripsThroughAnArray() {
        val learner = prior().also { it.update(doubleArrayOf(1.0, 2.0), 0.3) }
        val copy = BayesianLinearLearner.fromArray(learner.toArray(), 2)
        assertArrayEquals(learner.mean(), copy.mean(), 1e-12)
    }

    @Test
    fun replayIgnoresAWithdrawnDismissal() {
        val keys = listOf("a", "b")
        fun event(action: FeedbackAction, at: Long) = RecommendationFeedback(
            type = RecommendationType.MEAL, itemId = "7", action = action,
            scoreSnapshot = mapOf("a" to 1.0, "b" to 0.0), createdAt = at
        )
        val replayed = LearnerReplay.replay(
            prior(), keys, RecommendationType.MEAL,
            listOf(event(FeedbackAction.DISMISSED, 10), event(FeedbackAction.RESTORED, 20))
        )
        assertArrayEquals(prior().mean(), replayed.mean(), 1e-12)
        val dismissed = LearnerReplay.replay(prior(), keys, RecommendationType.MEAL, listOf(event(FeedbackAction.DISMISSED, 10)))
        assertTrue(dismissed.mean()[0] < 0.5)
    }
}
