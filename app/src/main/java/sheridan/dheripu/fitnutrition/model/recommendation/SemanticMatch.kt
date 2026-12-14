package sheridan.dheripu.fitnutrition.model.recommendation

import kotlin.math.sqrt

/** Turns text into a vector. The app uses an on-device model, tests use a fake. */
fun interface TextEmbedder {
    fun embed(text: String): FloatArray?
}

/** An item the user reacted to, as text. signal is +1 for liked, -1 for dismissed. */
data class TasteExample(
    val type: RecommendationType,
    val text: String,
    val signal: Double
)

/**
 * The AI part of the engine. Scores how close an item's text is to the user's goal and to
 * things they liked or dismissed, so a liked "salmon bowl" also helps a "tuna poke".
 */
class SemanticMatcher(embedder: TextEmbedder) {

    // if the native library is missing we get a LinkageError, treat it as no model
    private val embedder = TextEmbedder { text ->
        try {
            embedder.embed(text)
        } catch (error: LinkageError) {
            null
        }
    }

    /** The user's taste as one vector: their goal plus their liked/disliked items. */
    fun taste(goalText: String, examples: List<TasteExample>): FloatArray? {
        val goal = embedder.embed(goalText)?.normalized() ?: return null
        val taste = goal.copyOf()
        val used = examples.take(MAX_EXAMPLES)
        if (used.isNotEmpty()) {
            // averaged so the goal still matters when there is lots of feedback
            val share = EXAMPLE_SHARE / used.size
            used.forEach { example ->
                val vector = embedder.embed(example.text)?.normalized() ?: return@forEach
                if (vector.size == taste.size) taste.addScaled(vector, example.signal * share)
            }
        }
        return taste.normalized()
    }

    /** Cosine similarity between 0 and 1, or null if the model fails. */
    fun similarity(taste: FloatArray, text: String): Double? {
        val vector = embedder.embed(text)?.normalized() ?: return null
        if (vector.size != taste.size) return null
        var dot = 0.0
        for (i in taste.indices) dot += taste[i] * vector[i]
        return dot.coerceIn(0.0, 1.0)
    }

    companion object {
        const val SEMANTIC_MATCH = "semanticMatch"

        const val WEIGHT = 0.25

        const val REASON_THRESHOLD = 0.8
        const val REASON = "AI match for your goal and taste"

        private const val MAX_EXAMPLES = 30
        private const val EXAMPLE_SHARE = 1.0

        /** The goal written as a sentence, for the model to compare against. */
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

/** A matcher plus the user's taste, made once per ranking run. */
internal class TasteScorer private constructor(
    private val matcher: SemanticMatcher,
    private val taste: FloatArray
) {
    /**
     * Scores every item, rescaled so the worst in the batch is 0. The raw scores are all
     * around 0.8-0.9 so they need stretching, but we divide by at least [MIN_RANGE] so tiny
     * differences stay tiny. If any item fails we return nothing for the whole batch.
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

/** Adds the semantic weight, only used when the model is loaded. */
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
