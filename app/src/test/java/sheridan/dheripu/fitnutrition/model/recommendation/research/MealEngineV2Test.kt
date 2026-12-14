package sheridan.dheripu.fitnutrition.model.recommendation.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.MealHistoryItem
import sheridan.dheripu.fitnutrition.model.MealRecommendationContext
import sheridan.dheripu.fitnutrition.model.recommendation.FeedbackAction
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationFeedback
import sheridan.dheripu.fitnutrition.model.recommendation.RecommendationType
import sheridan.dheripu.fitnutrition.model.recommendation.UserPreferenceProfile
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MealEngineV2Test {

    @Test
    fun neighbourTableRoundTrips() {
        val table = NeighbourTable.parse(neighbourBytes(listOf(listOf(1 to 0.5f, 2 to 0.25f), emptyList(), listOf(0 to 0.1f))))
        assertEquals(3, table.size)
        assertEquals(listOf(1 to 0.5f, 2 to 0.25f), table.neighbours(0))
        assertEquals(emptyList<Pair<Int, Float>>(), table.neighbours(1))
    }

    @Test
    fun likedRecipePullsItsNeighbourToTheTop() {
        val engine = MealEngineV2(catalogue(), exploreScale = 0.0)
        val context = context(recent = listOf(MealHistoryItem("Chicken curry", 500, 30.0, NOW - 5 * DAY, recipeId = -1)))
        val result = engine.recommend(context, emptyList(), UserPreferenceProfile(), NOW)
        assertEquals("-2", result.recommendations.first().itemId)
        assertTrue(result.recommendations.first().reasons.any { it.startsWith("Similar to Chicken curry") })
    }

    @Test
    fun dessertsAndDrinksAreNotMealSuggestions() {
        val result = MealEngineV2(catalogue(), exploreScale = 0.0)
            .recommend(context(), emptyList(), UserPreferenceProfile(), NOW)
        val ids = (result.recommendations + result.reserves).map { it.itemId }
        assertFalse("-5" in ids)
    }

    @Test
    fun vegetarianPreferenceKeepsOnlyVegetarianRecipes() {
        val result = MealEngineV2(catalogue(), exploreScale = 0.0)
            .recommend(context(preference = "Vegetarian"), emptyList(), UserPreferenceProfile(), NOW)
        val ids = (result.recommendations + result.reserves).map { it.itemId }.toSet()
        assertEquals(setOf("-3", "-4"), ids)
    }

    @Test
    fun recentlyDismissedRecipesAreHidden() {
        val result = MealEngineV2(catalogue(), exploreScale = 0.0)
            .recommend(context(), emptyList(), UserPreferenceProfile(dismissedItemIds = setOf("-2")), NOW)
        assertFalse("-2" in (result.recommendations + result.reserves).map { it.itemId })
    }

    @Test
    fun quizAnswersShowInTheFlavourProfile() {
        val engine = MealEngineV2(catalogue(), exploreScale = 0.0)
        val profile = engine.profileFor(context(liked = listOf("tag:indian")), UserPreferenceProfile())
        assertEquals("Indian", profile.topLikes(1).single().first)
    }

    @Test
    fun aQuizLikeIsNeverShownAsAnAvoid() {
        // Main dish is a common tag; liking it among other quiz likes and skipping one
        // main dish must not list it under "Avoids".
        val engine = MealEngineV2(catalogue(), exploreScale = 0.0)
        val skip = RecommendationFeedback(
            type = RecommendationType.MEAL, itemId = "-3", action = FeedbackAction.DISMISSED, createdAt = NOW - 1000
        )
        val profile = engine.profileFor(
            context(liked = listOf("tag:main-dish", "tag:indian", "tag:chicken", "tag:vegetarian")),
            UserPreferenceProfile(events = listOf(skip))
        )
        assertFalse(profile.topAvoids(5).any { it.first == "Main dish" })
    }

    @Test
    fun dismissalsLowerTheFlavourProfile() {
        val engine = MealEngineV2(catalogue(), exploreScale = 0.0)
        val events = listOf(
            RecommendationFeedback(type = RecommendationType.MEAL, itemId = "-1", action = FeedbackAction.DISMISSED, createdAt = NOW - 1000),
            RecommendationFeedback(type = RecommendationType.MEAL, itemId = "-2", action = FeedbackAction.DISMISSED, createdAt = NOW - 900)
        )
        val profile = engine.profileFor(context(), UserPreferenceProfile(events = events))
        assertEquals("Indian", profile.topAvoids(1).single().first)
    }

    @Test
    fun healthierSwapIsTheClosestNeighbourWithFewerFsaPoints() {
        assertEquals(2, catalogue().healthierSwap(-1)?.recipe?.id)
        assertEquals(null, catalogue().healthierSwap(-4)?.recipe?.id)
    }

    @Test
    fun mealPicksCarryTheirHealthierSwap() {
        val result = MealEngineV2(catalogue()).recommend(context(), emptyList(), UserPreferenceProfile(), NOW)
        val curry = (result.recommendations + result.reserves).single { it.itemId == "-1" }
        assertEquals(-2, curry.item.swap?.recipeId)
        assertTrue(curry.item.swap?.line.orEmpty().startsWith("Similar, healthier:"))
    }

    @Test
    fun theSwapOnlyComesFromRecipesTheUsersDietAllows() {
        // Curry's healthier neighbours are butter chicken (closer) and lentil dal.
        assertEquals(2, catalogue().healthierSwapAt(0)?.recipe?.id)
        assertEquals(3, catalogue().healthierSwapAt(0) { it.id == 3 }?.recipe?.id)
        assertEquals(null, catalogue().healthierSwapAt(0) { false })
    }

    @Test
    fun defaultEngineDoesNotExploreSoSeedsDoNotChangeThePicks() {
        val a = MealEngineV2(catalogue(), randomFor = { kotlin.random.Random(1) })
            .recommend(context(), emptyList(), UserPreferenceProfile(), NOW)
        val b = MealEngineV2(catalogue(), randomFor = { kotlin.random.Random(99) })
            .recommend(context(), emptyList(), UserPreferenceProfile(), NOW)
        assertEquals(0.0, MealEngineV2.EXPLORE_SCALE, 0.0)
        assertEquals(a.recommendations.map { it.itemId }, b.recommendations.map { it.itemId })
    }

    @Test
    fun highProteinMeansAFifthOfTheEnergyFromProtein() {
        // Curry: 35 g of 600 kcal is 23% protein energy. Dal: 20 g of 450 kcal is 18%.
        val result = MealEngineV2(catalogue(), exploreScale = 0.0)
            .recommend(context(), emptyList(), UserPreferenceProfile(), NOW)
        val reasons = (result.recommendations + result.reserves).associate { it.itemId to it.reasons }
        assertTrue("High in protein" in reasons.getValue("-1"))
        assertFalse("High in protein" in reasons.getValue("-3"))
    }

    @Test
    fun scoreSnapshotCarriesTheLearnerFeatures() {
        val pick = MealEngineV2(catalogue(), exploreScale = 0.0)
            .recommend(context(), emptyList(), UserPreferenceProfile(), NOW).recommendations.first()
        assertTrue(MealEngineV2.FEATURES.all { it in pick.score.features })
    }

    companion object {
        const val DAY = 86_400_000L
        const val NOW = 1_800_000_000_000L

        fun context(
            recent: List<MealHistoryItem> = emptyList(),
            preference: String = "No preference",
            liked: List<String> = emptyList()
        ) = MealRecommendationContext(
            fitnessGoal = "Maintenance", dailyCalorieTarget = 2100, dailyProteinTarget = 90,
            dietaryPreference = preference, dietaryRestrictions = emptyList(), recentMeals = recent,
            likedFlavours = liked
        )

        private const val RECIPES = """[
          {"id":1,"title":"Chicken curry","servings":4,"kcal":600,"protein":35,"carbs":40,"fat":20,"satFat":6,"sugar":8,"sodiumMg":900,"servingGrams":350,"fsaPoints":9,"logPop":2.5,"attrs":[0,1,2],"ingredients":["chicken","curry paste"],"url":"u1"},
          {"id":2,"title":"Butter chicken","servings":4,"kcal":650,"protein":32,"carbs":30,"fat":30,"satFat":12,"sugar":9,"sodiumMg":1000,"servingGrams":350,"fsaPoints":8,"logPop":2.5,"attrs":[0,1,2],"ingredients":["chicken","butter"],"url":"u2"},
          {"id":3,"title":"Lentil dal","servings":4,"kcal":450,"protein":20,"carbs":60,"fat":12,"satFat":4,"sugar":6,"sodiumMg":700,"servingGrams":300,"fsaPoints":8,"logPop":2.5,"attrs":[0,2,3],"ingredients":["lentils"],"url":"u3"},
          {"id":4,"title":"Chickpea salad","servings":2,"kcal":400,"protein":18,"carbs":45,"fat":8,"satFat":1,"sugar":5,"sodiumMg":300,"servingGrams":300,"fsaPoints":8,"logPop":2.5,"attrs":[2,3],"ingredients":["chickpeas"],"url":"u4"},
          {"id":5,"title":"Brownies","servings":12,"kcal":300,"protein":3,"carbs":40,"fat":15,"satFat":8,"sugar":30,"sodiumMg":100,"servingGrams":60,"fsaPoints":11,"logPop":4.0,"attrs":[4],"ingredients":["chocolate"],"url":"u5"}
        ]"""
        private const val VOCAB = """{"attributes":[
          {"key":"tag:indian","kind":"tag","label":"Indian"},
          {"key":"tag:chicken","kind":"tag","label":"Chicken"},
          {"key":"tag:main-dish","kind":"tag","label":"Main dish"},
          {"key":"tag:vegetarian","kind":"tag","label":"Vegetarian"},
          {"key":"tag:desserts","kind":"tag","label":"Desserts"}],
          "baseRates":[0.05,0.2,0.3,0.1,0.15]}"""
        private const val MODEL = """{"weights":{"knn":0.25,"profile":0.0,"log_pop":1.0,"health":0.5},
          "scaling":{"logPopMean":2.5,"logPopStd":0.7,"fsaMean":7.7,"fsaStd":2.3},
          "quizWeight":0.0,"profileSmoothing":5.0,"dislikePenalty":0.5}"""

        fun catalogue(): MealCatalogue = MealCatalogue(
            MealCatalogue.parseRecipes(StringReader(RECIPES)),
            NeighbourTable.parse(
                neighbourBytes(
                    listOf(
                        listOf(1 to 0.9f, 2 to 0.3f),
                        listOf(0 to 0.9f),
                        listOf(3 to 0.6f, 0 to 0.3f),
                        listOf(2 to 0.6f),
                        emptyList()
                    )
                )
            ),
            MealCatalogue.parseVocab(StringReader(VOCAB)),
            MealCatalogue.parseModel(StringReader(MODEL))
        )

        fun neighbourBytes(lists: List<List<Pair<Int, Float>>>): ByteArray {
            val out = ByteArrayOutputStream()
            fun write(n: Int, block: ByteBuffer.() -> Unit) =
                out.write(ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN).apply(block).array())
            write(12) { put("NBR1".toByteArray()); putInt(lists.size); putInt(30) }
            lists.forEach { list ->
                write(2) { putShort(list.size.toShort()) }
                list.forEach { (j, w) -> write(8) { putInt(j); putFloat(w) } }
            }
            return out.toByteArray()
        }
    }
}
