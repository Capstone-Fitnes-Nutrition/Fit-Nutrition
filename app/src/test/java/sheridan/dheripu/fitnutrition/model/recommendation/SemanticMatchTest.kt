package sheridan.dheripu.fitnutrition.model.recommendation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.Ingredient
import sheridan.dheripu.fitnutrition.model.MealRecommendationContext
import sheridan.dheripu.fitnutrition.model.Nutrient
import sheridan.dheripu.fitnutrition.model.Nutrition
import sheridan.dheripu.fitnutrition.model.Recipe
import sheridan.dheripu.fitnutrition.model.WorkoutRecommendationContext
import java.time.ZoneOffset

/**
 * The on-device model is replaced by a bag-of-words embedder: texts that share words point the
 * same way. That is enough to test how the engine combines similarity with its own weights.
 */
class SemanticMatchTest {

    private val words = WordEmbedder()
    private val matcher = SemanticMatcher(words)

    @Test
    fun `a text sharing the goal's words scores higher than one that shares none`() {
        val taste = requireNotNull(matcher.taste("high protein chicken", emptyList()))

        val close = requireNotNull(matcher.similarity(taste, "grilled chicken with protein"))
        val far = requireNotNull(matcher.similarity(taste, "sweet berry dessert"))

        assertTrue("close=$close far=$far", close > far)
        assertTrue(close in 0.0..1.0 && far in 0.0..1.0)
    }

    @Test
    fun `a liked item pulls the taste toward it and a dismissed one pushes it away`() {
        val liked = listOf(TasteExample(RecommendationType.MEAL, "salmon rice", 1.0))
        val disliked = listOf(TasteExample(RecommendationType.MEAL, "salmon rice", -1.0))

        val withLike = requireNotNull(matcher.taste("dinner", liked))
        val withDislike = requireNotNull(matcher.taste("dinner", disliked))

        val towardLike = requireNotNull(matcher.similarity(withLike, "salmon rice bowl"))
        val towardDislike = requireNotNull(matcher.similarity(withDislike, "salmon rice bowl"))
        assertTrue("like=$towardLike dislike=$towardDislike", towardLike > towardDislike)
    }

    @Test
    fun `no taste is built when the model returns nothing`() {
        val broken = SemanticMatcher { null }

        assertNull(broken.taste("high protein", emptyList()))
    }

    @Test
    fun `the meal engine ranks the recipe closer to the user's taste first`() {
        val engine = MealRecommendationEngine(zone = ZoneOffset.UTC, embedder = words)
        // Identical nutrition, so only the semantic feature can separate them.
        val candidates = listOf(
            recipe(1, "Berry Sponge Cake", listOf("flour", "berries", "sugar")),
            recipe(2, "Salmon Rice Bowl", listOf("salmon", "rice", "spinach"))
        )
        val preferences = UserPreferenceProfile(
            tasteExamples = listOf(
                TasteExample(RecommendationType.MEAL, "salmon, rice, spinach", 1.0)
            )
        )

        val result = engine.recommend(mealContext(), candidates, preferences, NOW)

        val top = result.recommendations.first()
        assertEquals(2, top.item.recipe.id)
        assertNotNull(top.score.features[SemanticMatcher.SEMANTIC_MATCH])
    }

    @Test
    fun `the meal engine ranks exactly as before when no model is available`() {
        val candidates = listOf(
            recipe(1, "Berry Sponge Cake", listOf("flour"), calories = 700.0),
            recipe(2, "Salmon Rice Bowl", listOf("salmon"), calories = 600.0),
            recipe(3, "Lentil Soup", listOf("lentil"), calories = 400.0)
        )
        val plain = MealRecommendationEngine(zone = ZoneOffset.UTC)
        val broken = MealRecommendationEngine(zone = ZoneOffset.UTC, embedder = { null })

        val expected = plain.recommend(mealContext(), candidates, UserPreferenceProfile(), NOW)
        val actual = broken.recommend(mealContext(), candidates, UserPreferenceProfile(), NOW)

        assertEquals(
            expected.recommendations.map { it.itemId to it.score.total },
            actual.recommendations.map { it.itemId to it.score.total }
        )
        assertFalse(
            actual.recommendations.any {
                SemanticMatcher.SEMANTIC_MATCH in it.score.features
            }
        )
    }

    @Test
    fun `workout taste comes only from workout feedback, not meal feedback`() {
        val engine = WorkoutRecommendationEngine(embedder = words)
        val candidates = listOf(
            Exercise(id = "a", name = "push up", bodyPart = "chest", target = "pectorals",
                equipment = "body weight"),
            Exercise(id = "b", name = "squat", bodyPart = "upper legs", target = "quads",
                equipment = "body weight")
        )
        val preferences = UserPreferenceProfile(
            tasteExamples = listOf(
                // A meal the user liked that happens to share words with the push up.
                TasteExample(RecommendationType.MEAL, "chest pectorals push", 1.0),
                TasteExample(RecommendationType.WORKOUT, "upper legs, quads", 1.0)
            )
        )

        val result = engine.recommend(workoutContext(), candidates, preferences, NOW)

        assertEquals("b", result.recommendations.first().itemId)
    }

    @Test
    fun `the closest item in the batch is given the AI reason and the furthest is not`() {
        val engine = MealRecommendationEngine(zone = ZoneOffset.UTC, embedder = words)
        val preferences = UserPreferenceProfile(
            tasteExamples = listOf(
                TasteExample(RecommendationType.MEAL, "salmon rice bowl salmon rice", 1.0)
            )
        )

        val result = engine.recommend(
            mealContext(),
            listOf(
                recipe(1, "Berry Sponge Cake", listOf("flour", "sugar")),
                recipe(2, "Salmon Rice Bowl", listOf("salmon", "rice"))
            ),
            preferences,
            NOW
        )

        val byId = result.recommendations.associateBy { it.item.recipe.id }
        assertTrue(byId.getValue(2).reasons.toString(),
            byId.getValue(2).reasons.contains(SemanticMatcher.REASON))
        assertFalse(byId.getValue(1).reasons.contains(SemanticMatcher.REASON))
        fun match(id: Int) =
            byId.getValue(id).score.features.getValue(SemanticMatcher.SEMANTIC_MATCH)
        assertEquals(1.0, match(2), 1e-9)
        assertEquals(0.0, match(1), 1e-9)
    }

    @Test
    fun `near identical similarities stay near each other instead of being stretched to 0 and 1`() {
        // Two items the model rates 0.900 and 0.901 alike: noise, not a preference.
        val vectors = mapOf(
            "goal" to floatArrayOf(1f, 0f),
            "a" to unitAt(0.900),
            "b" to unitAt(0.901)
        )
        val scorer = requireNotNull(
            TasteScorer.create(
                { vectors[it] }, RecommendationType.MEAL, "goal", UserPreferenceProfile()
            )
        )

        val scores = scorer.scoreAll(mapOf("1" to "a", "2" to "b"))

        assertTrue(scores.toString(), scores.values.all { it < 0.1 })
    }

    @Test
    fun `if the model fails on any item the feature is dropped for the whole batch`() {
        // Reason: an item with no semantic score would count as 0 and lose to the rest.
        val vectors = mapOf(
            "goal" to floatArrayOf(1f, 0f),
            "a" to floatArrayOf(1f, 0f),
            "b" to floatArrayOf(0f, 1f)
        )
        val scorer = requireNotNull(
            TasteScorer.create(
                { vectors[it] }, RecommendationType.MEAL, "goal", UserPreferenceProfile()
            )
        )

        assertTrue(scorer.scoreAll(mapOf("1" to "a", "2" to "b", "3" to "missing")).isEmpty())
    }

    @Test
    fun `a model that cannot load at all does not stop the meal engine`() {
        val engine = MealRecommendationEngine(
            zone = ZoneOffset.UTC,
            embedder = { throw UnsatisfiedLinkError("no native library") }
        )

        val result = engine.recommend(
            mealContext(), listOf(recipe(1, "Soup", listOf("water"))), UserPreferenceProfile(), NOW
        )

        assertEquals(1, result.recommendations.size)
    }

    /** A unit vector whose cosine with (1, 0) is [cosine]. */
    private fun unitAt(cosine: Double) =
        floatArrayOf(cosine.toFloat(), Math.sqrt(1 - cosine * cosine).toFloat())

    private fun mealContext() = MealRecommendationContext(
        fitnessGoal = "Muscle Gain",
        dailyCalorieTarget = 1800,
        dailyProteinTarget = 120,
        dietaryPreference = "No preference",
        dietaryRestrictions = emptyList(),
        recentMeals = emptyList()
    )

    private fun workoutContext() = WorkoutRecommendationContext(
        fitnessGoal = "General Fitness",
        activityLevel = "Moderately Active",
        availableEquipment = listOf("Body weight"),
        recentWorkouts = emptyList()
    )

    private fun recipe(
        id: Int,
        title: String,
        ingredients: List<String>,
        calories: Double = 600.0
    ) = Recipe(
        id = id,
        title = title,
        image = "",
        readyInMinutes = 20,
        servings = 1,
        sourceUrl = null,
        summary = "",
        extendedIngredients = ingredients.mapIndexed { index, name ->
            Ingredient(index, name, 1.0, "g", null)
        },
        nutrition = Nutrition(
            listOf(
                Nutrient("Calories", calories, "kcal"),
                Nutrient("Protein", 40.0, "g"),
                Nutrient("Fat", 20.0, "g"),
                Nutrient("Carbohydrates", 60.0, "g")
            )
        ),
        diets = emptyList(),
        dishTypes = listOf("main course")
    )

    /** Counts words into hashed buckets, so texts with shared words have a high cosine. */
    private class WordEmbedder : TextEmbedder {
        override fun embed(text: String): FloatArray {
            val vector = FloatArray(DIMENSIONS)
            Regex("[a-z]+").findAll(text.lowercase()).forEach {
                vector[Math.floorMod(it.value.hashCode(), DIMENSIONS)] += 1f
            }
            return vector
        }
    }

    companion object {
        private const val NOW = 1_792_756_800_000L
        private const val DIMENSIONS = 512
    }
}
