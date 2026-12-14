package sheridan.dheripu.fitnutrition.model.recommendation.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealthierSwapTest {

    private fun recipe(id: Int, fsa: Int?, satFat: Double = 5.0, sugar: Double = 10.0, sodiumMg: Double = 800.0) =
        CatalogueRecipe(
            id = id, title = "r$id", minutes = null, servings = 1.0, ingredients = emptyList(),
            steps = emptyList(), kcal = 500.0, protein = 20.0, carbs = 50.0, fat = 15.0,
            satFat = satFat, sugar = sugar, sodiumMg = sodiumMg, fiber = null, servingGrams = 300.0,
            fsaPoints = fsa, whoScore = null, nutriScore = null, logPop = 1.0, attrs = IntArray(0), url = ""
        )

    private val meal: (CatalogueRecipe) -> Boolean = { true }

    @Test
    fun picksTheHealthiestOfTheFiveMostSimilar() {
        val pick = recipe(0, 10)
        val nbrs = listOf(recipe(1, 9) to 0.9f, recipe(2, 6) to 0.5f, recipe(3, 8) to 0.8f)
        assertEquals(2, HealthierSwaps.find(pick, nbrs, meal)?.recipe?.id)
    }

    @Test
    fun aHealthierRecipeOutsideTheSimilarityFloorIsIgnored() {
        val pick = recipe(0, 10)
        val nbrs = (1..5).map { recipe(it, 10) to (1f - it / 10f) } + (recipe(6, 4) to 0.1f)
        assertNull(HealthierSwaps.find(pick, nbrs, meal))
        assertEquals(5, HealthierSwaps.SIMILARITY_FLOOR_K)
    }

    @Test
    fun needsAtLeastOneFsaPointFewer() {
        assertNull(HealthierSwaps.find(recipe(0, 8), listOf(recipe(1, 8) to 0.9f), meal))
        assertEquals(1, HealthierSwaps.find(recipe(0, 8), listOf(recipe(1, 7) to 0.9f), meal)?.fsaPointsSaved)
    }

    @Test
    fun tiesGoToTheMoreSimilarRecipe() {
        val nbrs = listOf(recipe(1, 6) to 0.4f, recipe(2, 6) to 0.7f, recipe(3, 9) to 0.9f)
        assertEquals(2, HealthierSwaps.find(recipe(0, 10), nbrs, meal)?.recipe?.id)
    }

    @Test
    fun nonMealsAndUnknownScoresAreSkipped() {
        val nbrs = listOf(recipe(1, 5) to 0.9f, recipe(2, null) to 0.8f, recipe(3, 7) to 0.5f)
        assertEquals(3, HealthierSwaps.find(recipe(0, 10), nbrs) { it.id != 1 }?.recipe?.id)
        assertNull(HealthierSwaps.find(recipe(0, null), nbrs, meal))
    }

    @Test
    fun likeDropIsRelativeToTheClosestNeighbour() {
        val nbrs = listOf(recipe(1, 10) to 0.8f, recipe(2, 6) to 0.6f)
        assertEquals(0.25, HealthierSwaps.find(recipe(0, 10), nbrs, meal)?.likeDrop ?: -1.0, 1e-6)
    }

    @Test
    fun lineListsTheNutrientsThatDropPer100g() {
        val pick = recipe(0, 10, satFat = 10.0, sugar = 10.0, sodiumMg = 1000.0)
        val swap = recipe(1, 7, satFat = 4.0, sugar = 12.0, sodiumMg = 750.0)
        val result = HealthierSwaps.find(pick, listOf(swap to 0.9f), meal)
        assertEquals("Similar, healthier: −60% sat fat, −25% salt", result?.line)
    }

    @Test
    fun lineFallsBackToFsaPointsWhenNoListedNutrientDrops() {
        val pick = recipe(0, 10, satFat = 4.0, sugar = 5.0, sodiumMg = 500.0)
        val swap = recipe(1, 8, satFat = 4.0, sugar = 5.0, sodiumMg = 500.0)
        assertEquals("Similar, healthier: 2 fewer FSA points", HealthierSwaps.find(pick, listOf(swap to 0.9f), meal)?.line)
    }
}
