package sheridan.dheripu.fitnutrition.model.recommendation

import sheridan.dheripu.fitnutrition.model.RecommendationResponse

/** Each feature score for an item plus the weighted total. */
data class ScoreBreakdown(val total: Double, val features: Map<String, Double>)

/** How much each feature counts. The defaults were tuned by hand. */
data class ScoringWeights(val weights: Map<String, Double>) {
    fun combine(features: Map<String, Double>): ScoreBreakdown {
        val totalWeight = weights.values.sum()
        val total = if (totalWeight == 0.0) 0.0 else
            weights.entries.sumOf { (name, weight) -> weight * (features[name] ?: 0.0) } /
                totalWeight
        return ScoreBreakdown(total, features)
    }
}

/** Hard rule. If an item fails it, it is never shown. */
fun interface CandidateFilter<C, T> {
    fun keep(context: C, candidate: T): Boolean
}

/** A ranked suggestion with its reasons and tags. */
data class ScoredRecommendation<R>(
    val recommendationId: String,
    val itemId: String,
    val item: R,
    val score: ScoreBreakdown,
    val reasons: List<String>,
    val tags: List<String>
)

interface RecommendationEngine<C, T, R> {
    fun recommend(
        context: C,
        candidates: List<T>,
        preferences: UserPreferenceProfile,
        nowMillis: Long
    ): RecommendationResponse<ScoredRecommendation<R>>
}

/**
 * Picks [count] items from [ranked], at most [maxPerGroup] from each group at first so the
 * list isn't all the same kind.
 */
internal fun <R> pickVaried(
    ranked: List<ScoredRecommendation<R>>,
    count: Int,
    maxPerGroup: Int,
    groupOf: (ScoredRecommendation<R>) -> String
): List<ScoredRecommendation<R>> {
    val picked = mutableListOf<ScoredRecommendation<R>>()
    val perGroup = mutableMapOf<String, Int>()
    for (candidate in ranked) {
        if (picked.size == count) break
        val group = groupOf(candidate)
        if ((perGroup[group] ?: 0) < maxPerGroup) {
            picked += candidate
            perGroup[group] = (perGroup[group] ?: 0) + 1
        }
    }
    // fill leftover slots from the group with the fewest picks, otherwise one group
    // (like cardio for weight loss) takes the whole list
    while (picked.size < count) {
        val next = ranked.filterNot { it in picked }.minWithOrNull(
            compareBy<ScoredRecommendation<R>> { perGroup[groupOf(it)] ?: 0 }
                .thenByDescending { it.score.total }
                .thenBy { it.itemId }
        ) ?: break
        picked += next
        val group = groupOf(next)
        perGroup[group] = (perGroup[group] ?: 0) + 1
    }
    return picked
}

/** Sort by score, ties broken by id so the order is always the same. */
internal fun <R> List<ScoredRecommendation<R>>.ranked(): List<ScoredRecommendation<R>> =
    sortedWith(compareByDescending<ScoredRecommendation<R>> { it.score.total }.thenBy { it.itemId })

/** Lowercases and drops a plural "s" so "Peanuts" matches "peanut butter". */
internal fun singular(word: String): String {
    val lower = word.trim().lowercase()
    return if (lower.length > 3 && lower.endsWith("s") && !lower.endsWith("ss")) {
        lower.dropLast(1)
    } else {
        lower
    }
}

internal const val DAY_MILLIS = 86_400_000L
