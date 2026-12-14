package sheridan.dheripu.fitnutrition.model.recommendation

enum class RecommendationType { MEAL, WORKOUT }

/** What the user did with a suggestion. RESTORED is the undo for DISMISSED. */
enum class FeedbackAction { SHOWN, ACCEPTED, DISMISSED, COMPLETED, RESTORED }

/**
 * One feedback event, saved in users/{uid}/recommendationFeedback.
 * Defaults are needed for Firestore's toObject. [scoreSnapshot] keeps the scores the user saw.
 */
data class RecommendationFeedback(
    val id: String = "",
    val recommendationId: String = "",
    val type: RecommendationType = RecommendationType.MEAL,
    val itemId: String = "",
    val action: FeedbackAction = FeedbackAction.SHOWN,
    val tags: List<String> = emptyList(),
    val reason: String = "",
    val scoreSnapshot: Map<String, Double> = emptyMap(),
    val createdAt: Long = 0L
)

/**
 * What we learned about a user from their feedback.
 * [affinities]: how much they like each tag, from -1 to 1.
 * [dismissedItemIds]: recently dismissed items, which get hidden.
 * [tasteExamples]: their latest reactions as text, for the on-device model.
 */
data class UserPreferenceProfile(
    val affinities: Map<String, Double> = emptyMap(),
    val dismissedItemIds: Set<String> = emptySet(),
    val tasteExamples: List<TasteExample> = emptyList(),
    /**
     * The explicit reactions (accepted, completed, dismissed, restored), newest first. The
     * research engines replay these into their learners and taste profiles.
     */
    val events: List<RecommendationFeedback> = emptyList()
) {
    /** Average affinity of the tags we know about. */
    fun affinityFor(tags: Collection<String>): Double {
        val known = tags.mapNotNull { affinities[normalizeTag(it)] }
        return if (known.isEmpty()) 0.0 else known.average()
    }
}

/** Builds a [UserPreferenceProfile] from feedback events. */
object PreferenceLearner {
    // so one accept on a new tag doesn't count too much
    private const val PRIOR_EVENTS = 2.0
    private const val MAX_TASTE_EXAMPLES = 30

    /** How long a dismissed item stays hidden (10 minutes). */
    const val DISMISSAL_WINDOW_MILLIS = 10 * 60 * 1000L

    fun build(
        events: List<RecommendationFeedback>,
        nowMillis: Long = System.currentTimeMillis()
    ): UserPreferenceProfile {
        val totals = mutableMapOf<String, Pair<Double, Int>>()
        events.forEach { event ->
            val signal = signalOf(event.action) ?: return@forEach
            event.tags.map(::normalizeTag).distinct().forEach { tag ->
                val (sum, count) = totals[tag] ?: (0.0 to 0)
                totals[tag] = (sum + signal) to (count + 1)
            }
        }
        return UserPreferenceProfile(
            affinities = totals.mapValues { (_, value) ->
                value.first / (value.second + PRIOR_EVENTS)
            },
            dismissedItemIds = suppressedItemIds(events, nowMillis),
            tasteExamples = tasteExamples(events),
            events = events.filter { it.action != FeedbackAction.SHOWN }
                .sortedByDescending { it.createdAt }
        )
    }

    // newest reactions as text, capped per type so workouts don't push out all the meals
    private fun tasteExamples(events: List<RecommendationFeedback>): List<TasteExample> = events
        .sortedByDescending { it.createdAt }
        .mapNotNull { event ->
            val signal = signalOf(event.action) ?: return@mapNotNull null
            val text = event.tags.map(::normalizeTag).filter(String::isNotBlank).distinct()
                .joinToString(", ")
            text.takeIf(String::isNotBlank)?.let { TasteExample(event.type, it, signal) }
        }
        .groupBy { it.type }
        .values
        .flatMap { it.take(MAX_TASTE_EXAMPLES) }

    // Hide items dismissed in the last 10 minutes, unless they were restored after.
    // A restore at the same millisecond counts as restored.
    private fun suppressedItemIds(
        events: List<RecommendationFeedback>,
        nowMillis: Long
    ): Set<String> = events
        .filter { it.action == FeedbackAction.DISMISSED || it.action == FeedbackAction.RESTORED }
        .groupBy { it.itemId }
        .filterValues { perItem ->
            val dismissed = perItem.filter { it.action == FeedbackAction.DISMISSED }
                .maxByOrNull { it.createdAt }
                ?: return@filterValues false
            if (!dismissed.isRecent(nowMillis)) return@filterValues false
            val restored = perItem.filter { it.action == FeedbackAction.RESTORED }
                .maxOfOrNull { it.createdAt }
            restored == null || restored < dismissed.createdAt
        }
        .keys

    // no timestamp counts as expired so it can't hide an item forever
    private fun RecommendationFeedback.isRecent(nowMillis: Long): Boolean =
        createdAt > 0L && nowMillis - createdAt in 0 until DISMISSAL_WINDOW_MILLIS

    // RESTORED is +1 so it cancels out the -1 from the dismissal
    private fun signalOf(action: FeedbackAction): Double? = when (action) {
        FeedbackAction.SHOWN -> null
        FeedbackAction.ACCEPTED, FeedbackAction.COMPLETED, FeedbackAction.RESTORED -> 1.0
        FeedbackAction.DISMISSED -> -1.0
    }
}

internal fun normalizeTag(tag: String): String = tag.trim().lowercase()
