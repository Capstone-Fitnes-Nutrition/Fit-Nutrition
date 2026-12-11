package sheridan.dheripu.fitnutrition.model.recommendation

import kotlin.math.abs

/** Which way a recommendation card was swiped. Right means "looks good", left "not for me". */
enum class SwipeDirection {
    LEFT, RIGHT;

    /** The feedback a swipe records: a like (0.7 reward) or a dismissal (0). */
    val feedbackAction: FeedbackAction
        get() = when (this) {
            RIGHT -> FeedbackAction.ACCEPTED
            LEFT -> FeedbackAction.DISMISSED
        }

    companion object {
        /** Share of the card's width a drag has to cover to count as a swipe. */
        const val THRESHOLD = 0.35f

        /**
         * Decides what a finished drag means: a swipe once it passes [THRESHOLD] of the card's
         * width, otherwise null so the card springs back.
         */
        fun of(dragX: Float, cardWidth: Float): SwipeDirection? = when {
            cardWidth <= 0f || abs(dragX) < cardWidth * THRESHOLD -> null
            dragX > 0f -> RIGHT
            else -> LEFT
        }
    }
}
