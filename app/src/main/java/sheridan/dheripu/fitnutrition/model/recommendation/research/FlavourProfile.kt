package sheridan.dheripu.fitnutrition.model.recommendation.research

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A readable taste profile: for each flavour attribute (Food.com tag or ingredient), how much
 * more often it appears in the recipes this user liked than in recipes people like in general.
 * Content-based user profile after Pazzani & Billsus (2007).
 *
 *   lift(a) = ln( ((liked with a + s·base(a)) / (liked + s)) / base(a) )
 *
 * with smoothing s = 5 (pulls a sparse profile toward the population). The same is computed
 * for dislikes, and [dislikePenalty] × the positive part of the dislike lift is subtracted.
 * Quiz answers count as [QUIZ_PSEUDO_COUNT] pseudo-recipes that carry just that attribute.
 *
 * This is the same maths as profile_scores in ml/meals/train.py.
 */
class FlavourProfile private constructor(
    private val vocab: FlavourVocab,
    val weights: DoubleArray,
    val likedCount: Double,
    val dislikedCount: Double,
    private val evidence: DoubleArray
) {
    /** Match between this profile and a recipe's attributes. */
    fun score(attrs: IntArray): Double {
        var sum = 0.0
        for (a in attrs) sum += weights[a]
        return sum / sqrt(attrs.size + 1.0)
    }

    /** The attribute of [attrs] that contributes most to the match, if it is a real like. */
    fun strongestLike(attrs: IntArray): Int? =
        attrs.filter { weights[it] > MIN_SHOWN_LIFT && evidence[it] > 0 }.maxByOrNull { weights[it] }

    /** Top liked attributes, strongest first, as (label, lift). */
    fun topLikes(n: Int): List<Pair<String, Double>> =
        weights.indices
            .filter { weights[it] > MIN_SHOWN_LIFT && evidence[it] > 0 }
            .sortedByDescending { weights[it] }
            .take(n)
            .map { vocab.labels[it] to weights[it] }

    /** Top avoided attributes, most avoided first, as (label, lift). */
    fun topAvoids(n: Int): List<Pair<String, Double>> =
        weights.indices
            .filter { weights[it] < -MIN_SHOWN_LIFT && evidence[it] > 0 }
            .sortedBy { weights[it] }
            .take(n)
            .map { vocab.labels[it] to weights[it] }

    val isEmpty: Boolean get() = likedCount == 0.0 && dislikedCount == 0.0

    companion object {
        const val QUIZ_PSEUDO_COUNT = 3.0
        private const val MIN_SHOWN_LIFT = 0.05
        private const val EPS = 1e-9

        fun build(
            vocab: FlavourVocab,
            liked: List<IntArray>,
            disliked: List<IntArray>,
            quizLiked: Collection<Int> = emptyList(),
            quizDisliked: Collection<Int> = emptyList(),
            smoothing: Double = 5.0,
            dislikePenalty: Double = 0.5
        ): FlavourProfile {
            val n = vocab.size
            val likeCounts = DoubleArray(n)
            val dislikeCounts = DoubleArray(n)
            val evidence = DoubleArray(n)
            liked.forEach { attrs -> attrs.forEach { likeCounts[it] += 1.0; evidence[it] += 1.0 } }
            disliked.forEach { attrs -> attrs.forEach { dislikeCounts[it] += 1.0; evidence[it] += 1.0 } }
            quizLiked.forEach { likeCounts[it] += QUIZ_PSEUDO_COUNT; evidence[it] += 1.0 }
            quizDisliked.forEach { dislikeCounts[it] += QUIZ_PSEUDO_COUNT; evidence[it] += 1.0 }
            val nLiked = liked.size + QUIZ_PSEUDO_COUNT * quizLiked.size
            val nDisliked = disliked.size + QUIZ_PSEUDO_COUNT * quizDisliked.size
            val weights = DoubleArray(n) { a ->
                val base = vocab.baseRates[a]
                val lift = ln(((likeCounts[a] + smoothing * base) / (nLiked + smoothing)) / (base + EPS))
                val dislikeLift = ln(((dislikeCounts[a] + smoothing * base) / (nDisliked + smoothing)) / (base + EPS))
                val w = lift - if (nDisliked > 0) dislikePenalty * max(0.0, dislikeLift) else 0.0
                // Reason: lift is measured against how common a tag is, so liking a very common
                // tag (vegetables) among many quiz likes can score below its base rate. What the
                // user said in the quiz sets the sign; the data only sets how strong it is.
                when (a) {
                    in quizLiked -> max(w, 0.0)
                    in quizDisliked -> min(w, 0.0)
                    else -> w
                }
            }
            return FlavourProfile(vocab, weights, nLiked, nDisliked, evidence)
        }
    }
}
