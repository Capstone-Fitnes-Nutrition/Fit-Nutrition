package sheridan.dheripu.fitnutrition.model.recommendation

import kotlin.math.sqrt

/**
 * Turns text into a vector. The app's implementation runs a small sentence-embedding model on
 * the phone; tests use a word-count stand-in. Returns null when the model cannot answer.
 */
fun interface TextEmbedder {
    fun embed(text: String): FloatArray?
}

/** One item the user reacted to, as text the model can read, with +1 liked or -1 dismissed. */
data class TasteExample(
    val type: RecommendationType,
    val text: String,
    val signal: Double
)

/**
 * The AI feature of the engine: how close a candidate is in meaning to the user's goal and to
 * the items they accepted or dismissed.
 *
 * Reason: tag affinity only credits a tag the user has already reacted to, so a liked "salmon
 * bowl" does nothing for an unseen "tuna poke". Sentence embeddings place those close together,
 * and the goal text gives a new user a signal before any feedback exists.
 */
class SemanticMatcher(embedder: TextEmbedder) {

    /**
     * Reason: a phone whose CPU has no build of the native library throws a LinkageError, an
     * Error rather than an Exception, which the ViewModel's error handling would not catch.
     * Treating it as "no answer" keeps recommendations working without the AI feature.
     */
    private val embedder = TextEmbedder { text ->
        try {
            embedder.embed(text)
        } catch (error: LinkageError) {
            null
        }
    }

    /** The user's taste as one unit vector, or null when the model returns nothing. */
    fun taste(goalText: String, examples: List<TasteExample>): FloatArray? {
        val goal = embedder.embed(goalText)?.normalized() ?: return null
        val taste = goal.copyOf()
        val used = examples.take(MAX_EXAMPLES)
        if (used.isNotEmpty()) {
            // Reason: averaged, so the goal keeps a fixed share however much feedback piles up.
            val share = EXAMPLE_SHARE / used.size
            used.forEach { example ->
                val vector = embedder.embed(example.text)?.normalized() ?: return@forEach
                if (vector.size == taste.size) taste.addScaled(vector, example.signal * share)
            }
        }
        return taste.normalized()
    }

    /** Cosine similarity of [text] to [taste], clamped to 0..1; null if the model fails. */
    fun similarity(taste: FloatArray, text: String): Double? {
        val vector = embedder.embed(text)?.normalized() ?: return null
        if (vector.size != taste.size) return null
        var dot = 0.0
        for (i in taste.indices) dot += taste[i] * vector[i]
        return dot.coerceIn(0.0, 1.0)
    }

    companion object {
        const val SEMANTIC_MATCH = "semanticMatch"

        /** Extra weight given to the semantic feature next to an engine's own weights. */
        const val WEIGHT = 0.25

        /** A rescaled match at or above this is shown to the user as a reason. */
        const val REASON_THRESHOLD = 0.8
        const val REASON = "AI match for your goal and taste"

        private const val MAX_EXAMPLES = 30
        private const val EXAMPLE_SHARE = 1.0

        /** Plain-language description of a meal goal, which is what the model compares to. */
        fun mealGoalText(goal: String?, dietaryPreference: String?): String {
            val normalized = goal.orEmpty().lowercase()
            val base = when {
                normalized.contains("loss") ->
                    "light low calorie meal with vegetables and lean protein"
                normalized.contains("gain") -> "hearty high protein meal for building muscle"
                else -> "balanced healthy meal"
            }
            val preference = dietaryPreference
                ?.takeIf { it.isNotBlank() && !it.equals("No preference", ignoreCase = true) }
            return if (preference == null) base else "$preference $base"
        }

        /** Plain-language description of a workout goal. */
        fun workoutGoalText(goal: String?): String {
            val normalized = goal.orEmpty().lowercase()
            return when {
                normalized.contains("loss") ->
                    "cardio exercise that burns fat and raises the heart rate"
                normalized.contains("gain") ->
                    "strength training exercise that builds muscle"
                else -> "exercise for general fitness, strength and mobility"
            }
        }
    }
}

/**
 * Wraps a matcher with the user's taste for one recommendation type, ready to score candidates.
 * Built once per ranking run so the taste is embedded only once.
 */
internal class TasteScorer private constructor(
    private val matcher: SemanticMatcher,
    private val taste: FloatArray
) {
    /**
     * Similarity of each item's text to the taste, rescaled within this batch: the furthest
     * item scores 0, and the closest scores 1 only when the gap is at least [MIN_RANGE].
     *
     * Reason: the sentence model rates almost any two food or exercise texts 0.8 to 0.9 alike,
     * so the raw cosine barely moves a weighted total, and the order within the batch is what
     * carries information. Stretching any gap to the full 0..1 would also stretch noise: two
     * items 0.001 apart would swing a fifth of the score. Dividing by at least [MIN_RANGE]
     * keeps a tiny gap tiny.
     *
     * All or nothing: if the model fails on any item the feature is dropped for the batch,
     * since a missing score would count as zero and rank that item down for no reason.
     */
    fun scoreAll(textsById: Map<String, String>): Map<String, Double> {
        val raw = textsById.mapValues { (_, text) ->
            matcher.similarity(taste, text) ?: return emptyMap()
        }
        val low = raw.values.minOrNull() ?: return emptyMap()
        val range = maxOf(raw.values.max() - low, MIN_RANGE)
        return raw.mapValues { (_, value) -> (value - low) / range }
    }

    companion object {
        /** Raw cosine gap that counts as a full-strength difference between two items. */
        private const val MIN_RANGE = 0.05

        fun create(
            embedder: TextEmbedder?,
            type: RecommendationType,
            goalText: String,
            preferences: UserPreferenceProfile
        ): TasteScorer? {
            val matcher = SemanticMatcher(embedder ?: return null)
            val examples = preferences.tasteExamples.filter { it.type == type }
            val taste = matcher.taste(goalText, examples) ?: return null
            return TasteScorer(matcher, taste)
        }
    }
}

/** The engine's weights plus the semantic weight, used only when the model is available. */
internal fun ScoringWeights.withSemantic(): ScoringWeights =
    ScoringWeights(weights + (SemanticMatcher.SEMANTIC_MATCH to SemanticMatcher.WEIGHT))

private fun FloatArray.normalized(): FloatArray {
    var sum = 0.0
    forEach { sum += it * it }
    val length = sqrt(sum)
    if (length == 0.0) return copyOf()
    return FloatArray(size) { (this[it] / length).toFloat() }
}

private fun FloatArray.addScaled(other: FloatArray, factor: Double) {
    for (i in indices) this[i] = (this[i] + other[i] * factor).toFloat()
}
