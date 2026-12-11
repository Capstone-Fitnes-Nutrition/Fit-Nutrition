package sheridan.dheripu.fitnutrition.model.recommendation.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.Exercise
import sheridan.dheripu.fitnutrition.model.MealHistoryItem
import sheridan.dheripu.fitnutrition.model.WorkoutRecommendationContext
import sheridan.dheripu.fitnutrition.model.recommendation.UserPreferenceProfile
import java.io.File
import java.util.zip.GZIPInputStream

/** Loads the real trained assets (skipped when they are not on disk) and runs both engines. */
class ShippedAssetsTest {
    private val dir: File? = listOfNotNull(
        System.getProperty("recsys.assets"), "src/main/assets/recsys", "app/src/main/assets/recsys"
    ).map(::File).firstOrNull { File(it, "recipes.json.gzip").exists() }

    private fun catalogue(d: File) = MealCatalogue(
        GZIPInputStream(File(d, "recipes.json.gzip").inputStream()).reader().use(MealCatalogue::parseRecipes),
        NeighbourTable.parse(File(d, "recipe_neighbours.bin").readBytes()),
        File(d, "flavour_vocab.json").reader().use(MealCatalogue::parseVocab),
        File(d, "meal_model.json").reader().use(MealCatalogue::parseModel)
    )

    @Test
    fun mealCatalogueLoadsAndRanks() {
        assumeTrue(dir != null)
        val catalogue = catalogue(dir!!)
        assertEquals(catalogue.recipes.size, catalogue.neighbours.size)
        assertEquals(300, catalogue.vocab.size)
        val engine = MealEngineV2(catalogue, exploreScale = 0.0)
        val curry = catalogue.recipes.first { it.title.contains("curry", ignoreCase = true) }
        val context = MealEngineV2Test.context(
            recent = listOf(MealHistoryItem(curry.title, 500, 30.0, MealEngineV2Test.NOW - 5 * MealEngineV2Test.DAY, -curry.id))
        )
        val start = System.nanoTime()
        val result = engine.recommend(context, emptyList(), UserPreferenceProfile(), MealEngineV2Test.NOW)
        val millis = (System.nanoTime() - start) / 1_000_000
        assertEquals(3, result.recommendations.size)
        println("Liked: ${curry.title}; picks: " + result.recommendations.joinToString { "${it.item.recipe.title} ${it.reasons}" } + " in $millis ms")
    }

    @Test
    fun workoutModelLoadsAndBuildsASession() {
        assumeTrue(dir != null)
        val model = File(dir!!, "workout_model.json").reader().use { m ->
            File(dir, "exercise_attributes.json").reader().use { a -> WorkoutModel.parse(m, a) }
        }
        assertTrue(model.pairs.size > 100)
        val exercises = listOf(
            Exercise("0025", "barbell bench press", "chest", "pectorals", equipment = "barbell"),
            Exercise("0043", "barbell full squat", "upper legs", "glutes", equipment = "barbell"),
            Exercise("0027", "barbell bent over row", "back", "upper back", equipment = "barbell"),
            Exercise("0032", "barbell deadlift", "upper legs", "glutes", equipment = "barbell"),
            Exercise("0308", "dumbbell fly", "chest", "pectorals", equipment = "dumbbell")
        )
        val context = WorkoutRecommendationContext("Muscle Gain", "Very active", listOf("barbell", "dumbbell"), emptyList(), daysPerWeek = 3)
        val result = WorkoutEngineV2(model, exploreScale = 0.0).recommend(context, exercises, UserPreferenceProfile(), 0L)
        assertTrue(result.recommendations.isNotEmpty())
        println("Session: " + result.recommendations.joinToString { "${it.item.exercise.name} ${it.reasons}" })
    }
}
