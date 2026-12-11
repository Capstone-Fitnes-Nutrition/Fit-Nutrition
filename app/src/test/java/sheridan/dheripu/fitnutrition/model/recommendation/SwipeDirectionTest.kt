package sheridan.dheripu.fitnutrition.model.recommendation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SwipeDirectionTest {

    @Test
    fun `a short drag springs back instead of counting as a swipe`() {
        assertNull(SwipeDirection.of(dragX = 100f, cardWidth = 1000f))
        assertNull(SwipeDirection.of(dragX = -349f, cardWidth = 1000f))
    }

    @Test
    fun `past the threshold right is a like and left is a skip`() {
        assertEquals(SwipeDirection.RIGHT, SwipeDirection.of(dragX = 350f, cardWidth = 1000f))
        assertEquals(SwipeDirection.LEFT, SwipeDirection.of(dragX = -600f, cardWidth = 1000f))
    }

    @Test
    fun `a card with no measured width never swipes`() {
        assertNull(SwipeDirection.of(dragX = 500f, cardWidth = 0f))
    }

    @Test
    fun `a like feeds the learner as accepted and a skip as dismissed`() {
        assertEquals(FeedbackAction.ACCEPTED, SwipeDirection.RIGHT.feedbackAction)
        assertEquals(FeedbackAction.DISMISSED, SwipeDirection.LEFT.feedbackAction)
    }
}
