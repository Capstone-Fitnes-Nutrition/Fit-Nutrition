package sheridan.dheripu.fitnutrition.model.recommendation.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import sheridan.dheripu.fitnutrition.model.MealRecommendationContext
import sheridan.dheripu.fitnutrition.model.recommendation.UserPreferenceProfile
import java.io.StringReader

/**
 * The avoid list in the research meal engine.
 *
 * Reason: on the first emulator run, two quinoa recipes came through a "grain" avoid. The
 * restriction filter only knew the literal word "grain", and the research engine shares it, so
 * the same leak was there. These pin the fix on the engine the app actually uses.
 */
class MealAvoidFilterTest {

    @Test
    fun grainAvoidBlocksQuinoaAndRiceRecipes() {
        val ids = offeredIds(avoid = listOf("grain"))

        assertTrue("quinoa in the ingredients got through", "-1" !in ids)
        assertTrue("quinoa in the title got through", "-2" !in ids)
        assertTrue("brown rice got through", "-3" !in ids)
        assertEquals(setOf("-4", "-5"), ids)
    }

    @Test
    fun withoutTheAvoidTheGrainRecipesAreOffered() {
        // Control: the recipes above are blocked by the avoid, not by any other filter.
        assertEquals(setOf("-1", "-2", "-3", "-4", "-5"), offeredIds(avoid = emptyList()))
    }

    @Test
    fun grainsSpelledInThePluralAreStillBlocked() {
        val ids = offeredIds(avoid = listOf("Grains"))
        assertTrue("-1" !in ids && "-2" !in ids && "-3" !in ids)
    }

    @Test
    fun goatCheeseIsNotMistakenForOats() {
        assertTrue("-5" in offeredIds(avoid = listOf("grain")))
    }

    private fun offeredIds(avoid: List<String>): Set<String> {
        val result = MealEngineV2(catalogue(), exploreScale = 0.0).recommend(
            MealRecommendationContext(
                fitnessGoal = "Maintenance", dailyCalorieTarget = 2100, dailyProteinTarget = 90,
                dietaryPreference = "No preference", dietaryRestrictions = avoid,
                recentMeals = emptyList()
            ),
            emptyList(), UserPreferenceProfile(), NOW
        )
        return (result.recommendations + result.reserves).map { it.itemId }.toSet()
    }

    private companion object {
        const val NOW = 1_800_000_000_000L

        private const val RECIPES = """[
          {"id":1,"title":"Lemon herb salad","servings":2,"kcal":420,"protein":14,"carbs":50,"fat":15,"satFat":2,"sugar":5,"sodiumMg":300,"servingGrams":300,"fsaPoints":6,"logPop":2.5,"attrs":[0],"ingredients":["quinoa","cucumber","lemon juice"],"url":"u1"},
          {"id":2,"title":"Quinoa stuffed peppers","servings":2,"kcal":430,"protein":16,"carbs":48,"fat":12,"satFat":3,"sugar":8,"sodiumMg":400,"servingGrams":320,"fsaPoints":7,"logPop":2.5,"attrs":[0],"ingredients":["bell peppers","black beans"],"url":"u2"},
          {"id":3,"title":"Black bean bowl","servings":2,"kcal":480,"protein":18,"carbs":70,"fat":10,"satFat":2,"sugar":4,"sodiumMg":500,"servingGrams":350,"fsaPoints":7,"logPop":2.5,"attrs":[0],"ingredients":["black beans","brown rice","salsa"],"url":"u3"},
          {"id":4,"title":"Grilled salmon with asparagus","servings":2,"kcal":450,"protein":35,"carbs":8,"fat":28,"satFat":5,"sugar":3,"sodiumMg":350,"servingGrams":300,"fsaPoints":8,"logPop":2.5,"attrs":[0],"ingredients":["salmon","asparagus","olive oil"],"url":"u4"},
          {"id":5,"title":"Beet and goat cheese plate","servings":2,"kcal":380,"protein":15,"carbs":25,"fat":22,"satFat":10,"sugar":14,"sodiumMg":450,"servingGrams":250,"fsaPoints":9,"logPop":2.5,"attrs":[0],"ingredients":["beets","goat cheese","walnuts"],"url":"u5"}
        ]"""
        private const val VOCAB = """{"attributes":[
          {"key":"tag:main-dish","kind":"tag","label":"Main dish"}],
          "baseRates":[0.3]}"""
        private const val MODEL = """{"weights":{"knn":0.25,"profile":0.0,"log_pop":1.0,"health":0.5},
          "scaling":{"logPopMean":2.5,"logPopStd":0.7,"fsaMean":7.7,"fsaStd":2.3},
          "quizWeight":0.0,"profileSmoothing":5.0,"dislikePenalty":0.5}"""

        fun catalogue(): MealCatalogue = MealCatalogue(
            MealCatalogue.parseRecipes(StringReader(RECIPES)),
            NeighbourTable.parse(MealEngineV2Test.neighbourBytes(List(5) { emptyList() })),
            MealCatalogue.parseVocab(StringReader(VOCAB)),
            MealCatalogue.parseModel(StringReader(MODEL))
        )
    }
}
